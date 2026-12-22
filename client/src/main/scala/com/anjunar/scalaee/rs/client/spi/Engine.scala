package com.anjunar.scalaee.rs.client.spi

import java.io.InputStream

import scala.concurrent.Future

import com.anjunar.scalaee.rs.client.internal.Platform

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

/** What a response's body goes to as it arrives (since 1.2, 11.8): its pieces in order, then `ended` or `failed`, once,
  * unless the call was cancelled. One is called after the other, and the first may be called before the call's
  * `response` is complete.
  */
trait EngineBody:
  def piece(bytes: Array[Byte]): Unit
  def ended(): Unit

  /** The body broke off. */
  def failed(cause: EngineFailure): Unit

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

  /** Sends a request whose answer's body does not end soon, a stream of events (since 1.2, 11.8): `response` completes
    * with the status and the headers and an empty body, the body goes to `body` as it arrives, and `cancel` ends it at
    * any time. `readTimeoutMillis` bounds the time until the status arrives; `maxResponseBytes` does not count here.
    * An engine that has not this fails the call with `refused`.
    */
  def follow(request: EngineRequest, body: EngineBody): EngineCall = new EngineCall:
    val response: Future[EngineResponse] =
      Future.failed(new EngineFailure("refused", s"the engine '$name' gives no body as it arrives, which a stream of events needs"))
    def cancel(): Unit = ()

  /** Runs `task` once after `millis`, unless the returned function cancels it first (since 1.2): how long a stream of
    * events waits before it connects again. The platform's timers by default.
    */
  def schedule(millis: Long, task: () => Unit): () => Unit = Platform.schedule(millis, task)

  /** Ends what it holds; a client closes the engine it made itself (A-RS3). */
  def close(): Unit = ()
