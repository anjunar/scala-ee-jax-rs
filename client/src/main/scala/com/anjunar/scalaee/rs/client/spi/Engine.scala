package com.anjunar.scalaee.rs.client.spi

import java.io.InputStream

import scala.concurrent.Future

// The client meets HTTP through one seam (docs/ARCHITECTURE.md 11.4), as the server meets its floor (9.5).

/** A request as the engine sends it: the URI absolute, or relative to the page in a browser; the headers as the
  * filters left them; the body as the writers wrote it.
  *
  * Since 1.1 (A-RS3): `bodyStream`, an `InputStream` entity sent as it is read, where the engine [[ClientEngine.streams]],
  * instead of `body`; `streamResponse`, the response's body given as a stream; `connectTimeoutMillis` and `proxy`, the
  * client's settings; `maxResponseBytes`, a limit on the response's body (0: none); `followRedirects`, false where the
  * caller gets the redirect itself.
  */
final class EngineRequest(
    val method: String,
    val uri: String,
    val headers: Vector[(String, String)],
    val body: Option[Array[Byte]],
    val readTimeoutMillis: Long,
    val credentials: String,
    val bodyStream: InputStream | Null,
    val streamResponse: Boolean,
    val connectTimeoutMillis: Long,
    val proxy: Option[ProxyAddress],
    val maxResponseBytes: Long,
    val followRedirects: Boolean
):
  def this(method: String, uri: String, headers: Vector[(String, String)], body: Option[Array[Byte]], readTimeoutMillis: Long, credentials: String) =
    this(method, uri, headers, body, readTimeoutMillis, credentials, null, false, 0, None, 0, true)

/** An HTTP proxy the client's calls go through (A-RS3). */
final case class ProxyAddress(host: String, port: Int)

/** Header names in lower case, sorted; the body whole, or, where the request asked for a stream, `stream` with an empty
  * `body`. `uri` is where the response came from, after redirects.
  */
final class EngineResponse(val status: Int, val headers: Vector[(String, String)], val body: Array[Byte], val uri: String, val stream: InputStream | Null):
  def this(status: Int, headers: Vector[(String, String)], body: Array[Byte], uri: String) = this(status, headers, body, uri, null)

/** What an engine fails a call with. `kind`: `timeout`, `connect-timeout`, `too-large` (the body passed the limit),
  * `cancelled`, `refused` (the platform did not take the request as it is) or `network` (everything else; a browser
  * gives no reason).
  */
final class EngineFailure(val kind: String, val detail: String) extends RuntimeException(s"$kind: $detail")

trait EngineCall:
  def response: Future[EngineResponse]
  def cancel(): Unit

trait ClientEngine:
  def name: String

  /** Whether a caller can wait for a call where it stands: the JVM, a native image, WebAssembly with JSPI. */
  def canBlock: Boolean

  /** A browser: the Fetch standard's forbidden request headers cannot be set (11.5). */
  def forbidsHeaders: Boolean

  /** Returns at once. */
  def send(request: EngineRequest): EngineCall

  /** Waits where the caller stands; only where `canBlock`, else an `IllegalStateException` that names `rx()`. */
  def await[T](future: Future[T]): T

  /** Whether it sends an `InputStream` entity as it is read and gives a response's body as a stream (A-RS3). */
  def streams: Boolean = false

  /** Whether it takes `EngineRequest.proxy` (A-RS3); a client with a proxy is not built on one that does not. */
  def proxies: Boolean = false

  /** Ends what it holds; a client closes the engine it made itself (A-RS3). */
  def close(): Unit = ()
