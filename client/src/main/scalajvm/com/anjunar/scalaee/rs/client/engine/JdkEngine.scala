package com.anjunar.scalaee.rs.client.engine

import java.io.{ByteArrayOutputStream, FilterInputStream, IOException, InputStream}
import java.net.{InetSocketAddress, ProxySelector, URI}
import java.net.http.{HttpClient, HttpConnectTimeoutException, HttpRequest, HttpResponse, HttpTimeoutException}
import java.nio.ByteBuffer
import java.time.Duration
import java.util.concurrent.{CancellationException, CompletableFuture, CompletionException, CompletionStage, Executors, Flow}
import javax.net.ssl.SSLContext

import scala.collection.mutable
import scala.concurrent.duration.Duration as ScalaDuration
import scala.concurrent.{Await, Future, Promise}
import scala.jdk.CollectionConverters.*
import scala.util.control.NonFatal

import com.anjunar.scalaee.rs.client.spi.*

/** The engine on the JDK's client (docs/ARCHITECTURE.md 11.4): `sendAsync`, its executor a virtual thread per task,
  * redirects followed unless the client says otherwise. TLS is this engine's option, not the shared builder's. Since
  * 1.1 (A-RS3) it takes the client's connect time-out and proxy, with one JDK client for each combination of them and
  * of following redirects, limits a response's body, sends an
  * `InputStream` entity as it reads it and gives a body as a stream where the call asks for one.
  */
final class JdkEngine(sslContext: Option[SSLContext] = None) extends ClientEngine:
  private val clients = mutable.HashMap.empty[(Long, Option[ProxyAddress], Boolean), HttpClient]

  private def http(connectTimeoutMillis: Long, proxy: Option[ProxyAddress], follow: Boolean): HttpClient = clients.synchronized {
    clients.getOrElseUpdate(
      (connectTimeoutMillis, proxy, follow), {
        val b = HttpClient.newBuilder()
          .version(HttpClient.Version.HTTP_1_1)
          .followRedirects(if follow then HttpClient.Redirect.NORMAL else HttpClient.Redirect.NEVER)
          .executor(Executors.newVirtualThreadPerTaskExecutor())
        sslContext.foreach(b.sslContext)
        if connectTimeoutMillis > 0 then b.connectTimeout(Duration.ofMillis(connectTimeoutMillis))
        proxy.foreach(p => b.proxy(ProxySelector.of(InetSocketAddress.createUnresolved(p.host, p.port))))
        b.build()
      }
    )
  }

  val name: String                     = "jdk"
  val canBlock: Boolean                = true
  val forbidsHeaders: Boolean          = false
  override def streams: Boolean        = true
  override def proxies: Boolean        = true

  override def close(): Unit =
    val all = clients.synchronized {
      val c = clients.values.toVector
      clients.clear()
      c
    }
    all.foreach(c => try c.close() catch case NonFatal(_) => ())

  def await[T](future: Future[T]): T =
    try Await.result(future, ScalaDuration.Inf)
    catch case e: java.util.concurrent.ExecutionException if e.getCause != null => throw e.getCause.nn

  def send(request: EngineRequest): EngineCall =
    val promise = Promise[EngineResponse]()
    try
      val b = HttpRequest.newBuilder(URI.create(request.uri))
      request.headers.foreach((n, v) => b.header(n, v))
      if request.readTimeoutMillis > 0 then b.timeout(Duration.ofMillis(request.readTimeoutMillis))
      val publisher =
        val s = request.bodyStream
        if s != null then HttpRequest.BodyPublishers.ofInputStream(() => s.nn)
        else request.body.fold(HttpRequest.BodyPublishers.noBody())(HttpRequest.BodyPublishers.ofByteArray(_))
      b.method(request.method, publisher)
      val limit = request.maxResponseBytes
      val client = http(request.connectTimeoutMillis, request.proxy, request.followRedirects)
      val sent: CompletableFuture[?] =
        if request.streamResponse then
          val handler: HttpResponse.BodyHandler[InputStream] = info =>
            if limit > 0 && declared(info) > limit then JdkEngine.refusing(limit)
            else
              HttpResponse.BodySubscribers.mapping(HttpResponse.BodySubscribers.ofInputStream(), (in: InputStream) => if limit > 0 then new JdkEngine.Capped(in, limit) else in)
          client.sendAsync(b.build(), handler).whenComplete { (response, error) =>
            if error != null then promise.tryFailure(failure(error))
            else promise.trySuccess(new EngineResponse(response.statusCode(), headersOf(response), Array.emptyByteArray, response.uri().toString, response.body()))
          }
        else
          val handler: HttpResponse.BodyHandler[Array[Byte]] = info =>
            if limit > 0 then new JdkEngine.Limited(limit, declared(info)) else HttpResponse.BodySubscribers.ofByteArray()
          client.sendAsync(b.build(), handler).whenComplete { (response, error) =>
            if error != null then promise.tryFailure(failure(error))
            else promise.trySuccess(new EngineResponse(response.statusCode(), headersOf(response), response.body(), response.uri().toString))
          }
      new EngineCall:
        def response: Future[EngineResponse] = promise.future
        def cancel(): Unit =
          promise.tryFailure(new EngineFailure("cancelled", "by the caller"))
          sent.cancel(true)
    catch
      case NonFatal(e) =>
        // The JDK's client refuses some names itself (`Host`, `Connection`, `Content-Length`, `Expect`, `Upgrade`).
        promise.tryFailure(new EngineFailure("refused", e.getClass.getSimpleName + ": " + e.getMessage))
        new EngineCall:
          def response: Future[EngineResponse] = promise.future
          def cancel(): Unit                   = ()

  /** Since 1.2 (11.8): a subscriber whose body is there at once completes the call with the headers, and hands on the
    * body's pieces as they come, asking for one at a time, so that a reader that is slow holds up the server and not the
    * memory. The JDK's own time-out covers the body from JDK 26 on, so the time until the headers is kept here.
    */
  override def follow(request: EngineRequest, body: EngineBody): EngineCall =
    val promise = Promise[EngineResponse]()
    val pieces  = new JdkEngine.Pieces(body)
    try
      val b = HttpRequest.newBuilder(URI.create(request.uri))
      request.headers.foreach((n, v) => b.header(n, v))
      b.method(request.method, request.body.fold(HttpRequest.BodyPublishers.noBody())(HttpRequest.BodyPublishers.ofByteArray(_)))
      val handler: HttpResponse.BodyHandler[Unit] = _ => pieces
      val sent = http(request.connectTimeoutMillis, request.proxy, request.followRedirects).sendAsync(b.build(), handler)
      def stop(why: EngineFailure): Unit =
        promise.tryFailure(why)
        pieces.cancel()
        sent.cancel(true)
      val timer = if request.readTimeoutMillis > 0 then schedule(request.readTimeoutMillis, () => stop(new EngineFailure("timeout", "no response in time"))) else () => ()
      sent.whenComplete { (response, error) =>
        timer()
        if error != null then promise.tryFailure(failure(error))
        else promise.trySuccess(new EngineResponse(response.statusCode(), headersOf(response), Array.emptyByteArray, response.uri().toString))
      }
      new EngineCall:
        def response: Future[EngineResponse] = promise.future
        def cancel(): Unit                   = stop(new EngineFailure("cancelled", "by the caller"))
    catch
      case NonFatal(e) =>
        promise.tryFailure(new EngineFailure("refused", e.getClass.getSimpleName + ": " + e.getMessage))
        new EngineCall:
          def response: Future[EngineResponse] = promise.future
          def cancel(): Unit                   = ()

  private def headersOf(r: HttpResponse[?]): Vector[(String, String)] =
    r.headers().map().asScala.toVector.flatMap((n, vs) => vs.asScala.map(v => n.toLowerCase -> v)).sortBy(_._1)

  /** `Content-Length`, -1 where the response gives none. */
  private def declared(info: HttpResponse.ResponseInfo): Long = info.headers().firstValueAsLong("content-length").orElse(-1L)

  private def failure(error: Throwable): EngineFailure = error match
    case e: CompletionException if e.getCause != null => failure(e.getCause.nn)
    case e: JdkEngine.TooLarge                        => new EngineFailure("too-large", e.getMessage)
    case _: HttpConnectTimeoutException               => new EngineFailure("connect-timeout", "no connection in time")
    case _: HttpTimeoutException                      => new EngineFailure("timeout", "no response in time")
    case _: CancellationException                     => new EngineFailure("cancelled", "by the caller")
    case e: IOException if e.getCause.isInstanceOf[JdkEngine.TooLarge] => failure(e.getCause.nn)
    case other                                        => new EngineFailure("network", other.getClass.getName + ": " + other.getMessage)

object JdkEngine:
  /** An engine that trusts the certificates given in PEM form, and nothing else: for a test server's own certificate. */
  def trusting(pem: String): JdkEngine =
    val factory = java.security.cert.CertificateFactory.getInstance("X.509")
    val store   = java.security.KeyStore.getInstance(java.security.KeyStore.getDefaultType)
    store.load(null, null)
    factory.generateCertificates(new java.io.ByteArrayInputStream(pem.getBytes(java.nio.charset.StandardCharsets.US_ASCII))).asScala.zipWithIndex.foreach {
      (c, i) => store.setCertificateEntry("trusted-" + i, c)
    }
    val trust = javax.net.ssl.TrustManagerFactory.getInstance(javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm)
    trust.init(store)
    val context = SSLContext.getInstance("TLS")
    context.init(null, trust.getTrustManagers, null)
    new JdkEngine(Some(context))

  /** A body past the limit (A-RS3). */
  final class TooLarge(limit: Long) extends IOException(s"the response's body passes the limit of $limit bytes")

  /** A subscriber that refuses a body whose `Content-Length` is past the limit, before reading it. */
  private[engine] def refusing[T](limit: Long): HttpResponse.BodySubscriber[T] = new HttpResponse.BodySubscriber[T]:
    private val result                              = new CompletableFuture[T]()
    def getBody: CompletionStage[T]                 = result
    def onSubscribe(s: Flow.Subscription): Unit =
      s.cancel()
      result.completeExceptionally(new TooLarge(limit))
    def onNext(items: java.util.List[ByteBuffer]): Unit = ()
    def onError(t: Throwable): Unit                 = result.completeExceptionally(t)
    def onComplete(): Unit                          = ()

  /** The body whole, refused as soon as it passes the limit: by its `Content-Length`, else while it arrives. */
  private[engine] final class Limited(limit: Long, declared: Long) extends HttpResponse.BodySubscriber[Array[Byte]]:
    private val result                         = new CompletableFuture[Array[Byte]]()
    private val parts                          = new ByteArrayOutputStream()
    private var seen                           = 0L
    private var subscription: Flow.Subscription | Null = null

    def getBody: CompletionStage[Array[Byte]] = result

    def onSubscribe(s: Flow.Subscription): Unit =
      subscription = s
      if declared > limit then
        s.cancel()
        result.completeExceptionally(new TooLarge(limit))
      else s.request(Long.MaxValue)

    def onNext(items: java.util.List[ByteBuffer]): Unit =
      if !result.isDone then
        val it = items.iterator()
        while it.hasNext do
          val b = it.next()
          seen += b.remaining
          if seen <= limit then
            val a = new Array[Byte](b.remaining)
            b.get(a)
            parts.write(a)
        if seen > limit then
          subscription.nn.cancel()
          result.completeExceptionally(new TooLarge(limit))

    def onError(t: Throwable): Unit = result.completeExceptionally(t)
    def onComplete(): Unit          = result.complete(parts.toByteArray)

  /** A body handed on as it arrives (11.8). */
  private[engine] final class Pieces(body: EngineBody) extends HttpResponse.BodySubscriber[Unit]:
    private var subscription: Flow.Subscription | Null = null
    private var cancelled                              = false

    val getBody: CompletionStage[Unit] = CompletableFuture.completedFuture(())

    private def live: Boolean = synchronized(!cancelled)

    def cancel(): Unit =
      val s = synchronized {
        cancelled = true
        subscription
      }
      if s != null then s.nn.cancel()

    def onSubscribe(s: Flow.Subscription): Unit =
      synchronized { subscription = s }
      if live then s.request(1) else s.cancel()

    def onNext(items: java.util.List[ByteBuffer]): Unit =
      items.forEach { b =>
        val bytes = new Array[Byte](b.remaining)
        b.get(bytes)
        if live then body.piece(bytes)
      }
      if live then subscription.nn.request(1)

    def onError(t: Throwable): Unit = if live then body.failed(new EngineFailure("network", t.getClass.getName + ": " + t.getMessage))
    def onComplete(): Unit          = if live then body.ended()

  /** A streamed body that fails with [[TooLarge]] when more than the limit is read (A-RS3). */
  private[engine] final class Capped(in: InputStream, limit: Long) extends FilterInputStream(in):
    private var seen = 0L

    private def count(n: Long): Unit =
      if n > 0 then
        seen += n
        if seen > limit then
          in.close()
          throw new TooLarge(limit)

    override def read(): Int =
      val b = super.read()
      if b >= 0 then count(1)
      b

    override def read(buffer: Array[Byte], offset: Int, length: Int): Int =
      val n = super.read(buffer, offset, length)
      count(n.toLong)
      n
