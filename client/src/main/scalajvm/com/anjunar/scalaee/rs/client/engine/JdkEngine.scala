package com.anjunar.scalaee.rs.client.engine

import java.net.URI
import java.net.http.{HttpClient, HttpRequest, HttpResponse, HttpTimeoutException}
import java.time.Duration
import java.util.concurrent.{CancellationException, CompletionException, Executors}
import javax.net.ssl.SSLContext

import scala.concurrent.duration.Duration as ScalaDuration
import scala.concurrent.{Await, Future, Promise}
import scala.jdk.CollectionConverters.*
import scala.util.control.NonFatal

import com.anjunar.scalaee.rs.client.spi.*

/** The engine on the JDK's client (docs/ARCHITECTURE.md 11.4): `sendAsync`, its executor a virtual thread per task,
  * redirects followed. TLS is this engine's option, not the shared builder's.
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
      b.method(request.method, request.body.fold(HttpRequest.BodyPublishers.noBody())(HttpRequest.BodyPublishers.ofByteArray(_)))
      val sent = http.sendAsync(b.build(), HttpResponse.BodyHandlers.ofByteArray())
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
