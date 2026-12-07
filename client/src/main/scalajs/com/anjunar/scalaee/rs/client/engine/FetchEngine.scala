package com.anjunar.scalaee.rs.client.engine

import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*
import scala.scalajs.js.typedarray.{ArrayBuffer, Int8Array, byteArray2Int8Array, int8Array2ByteArray}
import scala.util.control.NonFatal

import com.anjunar.scalaee.rs.client.internal.Platform
import com.anjunar.scalaee.rs.client.spi.*

/** The one suspension primitive a program linked to WebAssembly with JSPI gives the engine (docs/ARCHITECTURE.md 11.4;
  * Servlet 7.4). The client only declares it: the JavaScript backend cannot link an orphan `js.await`, so the program
  * that is linked to WebAssembly implements it and sets [[FetchEngine.direct]].
  */
trait DirectStyle:
  /** Runs `body` in a block of its own that may suspend; the promise settles when the body ends. */
  def turn(body: () => Unit): js.Promise[Unit]

  /** Suspends the calling turn until `promise` settles. Throws what the promise rejects with. */
  def await[T](promise: js.Promise[T]): T

/** The engine on the global `fetch`, looked up at every call (11.4): browsers and Node.js. */
final class FetchEngine extends ClientEngine:
  val name: String            = "fetch"
  def canBlock: Boolean       = FetchEngine.direct != null
  val forbidsHeaders: Boolean = Platform.isBrowser

  def await[T](future: Future[T]): T =
    val d = FetchEngine.direct
    if d == null then throw new IllegalStateException("this platform cannot wait for a call where the caller stands: use rx(), or a result typed Future")
    else d.await(future.toJSPromise(using ExecutionContext.parasitic))

  def send(request: EngineRequest): EngineCall =
    val promise                  = Promise[EngineResponse]()
    val controller               = js.Dynamic.newInstance(js.Dynamic.global.AbortController)()
    var reason                   = "network"
    var timer: js.Dynamic | Null = null
    def clear(): Unit            = if timer != null then js.Dynamic.global.clearTimeout(timer.nn)
    val rejected: js.Function1[Any, Unit] = e =>
      clear()
      promise.tryFailure(new EngineFailure(reason, String.valueOf(e)))
      ()
    try
      val headers = js.Array[js.Array[String]]()
      request.headers.foreach((n, v) => headers.push(js.Array(n, v)))
      val init = js.Dynamic.literal(method = request.method, headers = headers, signal = controller.signal, credentials = request.credentials, redirect = "follow")
      request.body.foreach(b => init.body = byteArray2Int8Array(b))
      if request.readTimeoutMillis > 0 then
        timer = js.Dynamic.global.setTimeout((() => { reason = "timeout"; controller.abort(); () }): js.Function0[Unit], request.readTimeoutMillis.toDouble)
      val received: js.Function1[js.Dynamic, Unit] = response =>
        val bytes: js.Function1[ArrayBuffer, Unit] = buffer =>
          clear()
          val body                                     = int8Array2ByteArray(new Int8Array(buffer))
          val seen                                     = Vector.newBuilder[(String, String)]
          val each: js.Function2[String, String, Unit] = (value, name) => seen += name.toLowerCase -> value
          response.headers.forEach(each)
          promise.trySuccess(new EngineResponse(response.status.asInstanceOf[Int], seen.result().sortBy(_._1), body, response.url.asInstanceOf[String]))
          ()
        // Dynamic calls: Reflection's TASTy inspector cannot read a call of js.Promise#then (RS0 F-RS0-10, R111).
        response.arrayBuffer().`then`(bytes, rejected)
        ()
      js.Dynamic.global.fetch(request.uri, init).`then`(received, rejected)
    catch
      case NonFatal(e) =>
        clear()
        promise.tryFailure(new EngineFailure("refused", String.valueOf(e)))
    new EngineCall:
      def response: Future[EngineResponse] = promise.future
      def cancel(): Unit =
        reason = "cancelled"
        controller.abort()

object FetchEngine:
  /** Set by a program linked to WebAssembly with JSPI; then the synchronous invoker and non-`Future` results work. */
  var direct: DirectStyle | Null = null
