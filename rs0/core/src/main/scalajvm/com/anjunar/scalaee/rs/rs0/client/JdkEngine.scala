package com.anjunar.scalaee.rs.rs0.client

import java.net.URI
import java.net.http.{HttpClient, HttpRequest, HttpResponse, HttpTimeoutException}
import java.time.Duration
import java.util.concurrent.{CancellationException, CompletionException, Executors}
import javax.net.ssl.SSLContext

import scala.concurrent.duration.Duration as ScalaDuration
import scala.concurrent.{Await, ExecutionContext, Future, Promise}
import scala.jdk.CollectionConverters.*
import scala.util.control.NonFatal

/** The engine on the JDK's client (11.4): `sendAsync`, its executor a virtual thread per task, redirects followed. TLS
  * is this engine's option, not the shared builder's.
  */
final class JdkEngine(sslContext: Option[SSLContext] = None) extends ClientEngine:
  private val http =
    val b = HttpClient.newBuilder()
      .version(HttpClient.Version.HTTP_1_1)
      .followRedirects(HttpClient.Redirect.NORMAL)
      .executor(Executors.newVirtualThreadPerTaskExecutor())
    sslContext.foreach(b.sslContext)
    b.build()

  val name: String            = "jdk"
  val canBlock: Boolean       = true
  val forbidsHeaders: Boolean = false

  def await[T](future: Future[T]): T =
    try Await.result(future, ScalaDuration.Inf)
    catch case e: java.util.concurrent.ExecutionException if e.getCause != null => throw e.getCause.nn

  def send(request: EngineRequest): EngineCall =
    val promise = Promise[EngineResponse]()
    try
      val b = HttpRequest.newBuilder(URI.create(request.uri))
      request.headers.foreach((n, v) => b.header(n, v))
      if request.readTimeoutMillis > 0 then b.timeout(Duration.ofMillis(request.readTimeoutMillis))
      b.method(request.method, request.body.fold(HttpRequest.BodyPublishers.noBody())(HttpRequest.BodyPublishers.ofString(_)))
      val sent = http.sendAsync(b.build(), HttpResponse.BodyHandlers.ofString())
      sent.whenComplete { (response, error) =>
        if error != null then promise.tryFailure(failure(error))
        else
          val headers = response.headers().map().asScala.toVector.flatMap((n, vs) => vs.asScala.map(v => n.toLowerCase -> v)).sortBy(_._1)
          promise.trySuccess(new EngineResponse(response.statusCode(), headers, response.body(), response.uri().toString))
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

  private def failure(error: Throwable): EngineFailure = error match
    case e: CompletionException if e.getCause != null => failure(e.getCause.nn)
    case _: HttpTimeoutException                      => new EngineFailure("timeout", "no response in time")
    case _: CancellationException                     => new EngineFailure("cancelled", "by the caller")
    case other                                        => new EngineFailure("network", other.getClass.getName + ": " + other.getMessage)

object Platform:
  val name: String       = "jvm"
  val isBrowser: Boolean = false

  def defaultEngine(): ClientEngine = new JdkEngine()

  private val virtual = Executors.newVirtualThreadPerTaskExecutor()

  /** Where a program's own continuations run. */
  val executionContext: ExecutionContext = ExecutionContext.fromExecutor(virtual)

  def delay(millis: Int): Future[Unit] = Future(Thread.sleep(millis))(using executionContext)

  /** Runs `body` where a call can be waited for, if the platform has such a place. */
  def direct(body: => Unit): Future[Unit] = Future(body)(using executionContext)

  /** A program's end: waits for it. */
  def runMain(program: Future[Unit]): Unit = Await.result(program, ScalaDuration.Inf)

  /** Monotonic time in nanoseconds. */
  def nanoTime(): Double = System.nanoTime().toDouble

  /** An engine that trusts the one certificate given in PEM form, beside nothing else. */
  def engineTrusting(pem: String): Option[ClientEngine] =
    val certificate = java.security.cert.CertificateFactory.getInstance("X.509")
      .generateCertificate(new java.io.ByteArrayInputStream(pem.getBytes(java.nio.charset.StandardCharsets.US_ASCII)))
    val store = java.security.KeyStore.getInstance(java.security.KeyStore.getDefaultType)
    store.load(null, null)
    store.setCertificateEntry("rs0", certificate)
    val trust = javax.net.ssl.TrustManagerFactory.getInstance(javax.net.ssl.TrustManagerFactory.getDefaultAlgorithm)
    trust.init(store)
    val context = SSLContext.getInstance("TLS")
    context.init(null, trust.getTrustManagers, null)
    Some(new JdkEngine(Some(context)))
