package com.anjunar.scalaee.rs.client.spi

import scala.concurrent.Future

// The client meets HTTP through one seam (docs/ARCHITECTURE.md 11.4), as the server meets its floor (9.5).

/** A request as the engine sends it: the URI absolute, or relative to the page in a browser; the headers as the
  * filters left them; the body as the writers wrote it.
  */
final class EngineRequest(
    val method: String,
    val uri: String,
    val headers: Vector[(String, String)],
    val body: Option[Array[Byte]],
    val readTimeoutMillis: Long,
    val credentials: String
)

/** Header names in lower case, sorted; the body whole. `uri` is where the response came from, after redirects. */
final class EngineResponse(val status: Int, val headers: Vector[(String, String)], val body: Array[Byte], val uri: String)

/** What an engine fails a call with. `kind`: `timeout`, `cancelled`, `refused` (the platform did not take the request
  * as it is) or `network` (everything else; a browser gives no reason).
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
