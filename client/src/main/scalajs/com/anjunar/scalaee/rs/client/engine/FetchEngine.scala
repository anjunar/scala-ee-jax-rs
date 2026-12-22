package com.anjunar.scalaee.rs.client.engine

import scala.collection.mutable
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

/** The engine on the global `fetch`, looked up at every call (11.4): browsers and Node.js. Since 1.1 (A-RS3): the
  * client's connect time-out bounds the time until the response's headers arrive, since `fetch` has no stage of its own
  * for the connection; a limit on the body is checked against `Content-Length` and while the body arrives. It takes no
  * proxy, and gives no body as an `InputStream`: a body is whole in memory, but for a stream of events (11.8).
  */
final class FetchEngine extends ClientEngine:
  val name: String            = "fetch"
  def canBlock: Boolean       = FetchEngine.direct != null
  val forbidsHeaders: Boolean = Platform.isBrowser

  def await[T](future: Future[T]): T =
    val d = FetchEngine.direct
    if d == null then throw new IllegalStateException("this platform cannot wait for a call where the caller stands: use rx(), or a result typed Future")
    else d.await(future.toJSPromise(using ExecutionContext.parasitic))

  def send(request: EngineRequest): EngineCall =
    val promise                    = Promise[EngineResponse]()
    val controller                 = js.Dynamic.newInstance(js.Dynamic.global.AbortController)()
    var reason                     = "network"
    var timer: js.Dynamic | Null   = null
    var connect: js.Dynamic | Null = null
    def clearConnect(): Unit =
      if connect != null then js.Dynamic.global.clearTimeout(connect.nn)
      connect = null
    def clear(): Unit =
      clearConnect()
      if timer != null then js.Dynamic.global.clearTimeout(timer.nn)
    def tooLarge(): Unit =
      clear()
      reason = "too-large"
      promise.tryFailure(new EngineFailure("too-large", s"the response's body passes the limit of ${request.maxResponseBytes} bytes"))
      controller.abort()
    val rejected: js.Function1[Any, Unit] = e =>
      clear()
      promise.tryFailure(new EngineFailure(reason, String.valueOf(e)))
      ()
    try
      val headers = js.Array[js.Array[String]]()
      request.headers.foreach((n, v) => headers.push(js.Array(n, v)))
      val init = js.Dynamic.literal(method = request.method, headers = headers, signal = controller.signal, credentials = request.credentials, redirect = if request.followRedirects then "follow" else "manual")
      request.body.foreach(b => init.body = byteArray2Int8Array(b))
      if request.readTimeoutMillis > 0 then
        timer = js.Dynamic.global.setTimeout((() => { reason = "timeout"; controller.abort(); () }): js.Function0[Unit], request.readTimeoutMillis.toDouble)
      if request.connectTimeoutMillis > 0 then
        connect = js.Dynamic.global.setTimeout((() => { reason = "connect-timeout"; controller.abort(); () }): js.Function0[Unit], request.connectTimeoutMillis.toDouble)
      val limit = request.maxResponseBytes
      val received: js.Function1[js.Dynamic, Unit] = response =>
        clearConnect()
        def deliver(body: Array[Byte]): Unit =
          clear()
          val seen                                     = Vector.newBuilder[(String, String)]
          val each: js.Function2[String, String, Unit] = (value, name) => seen += name.toLowerCase -> value
          response.headers.forEach(each)
          promise.trySuccess(new EngineResponse(response.status.asInstanceOf[Int], seen.result().sortBy(_._1), body, response.url.asInstanceOf[String]))
          ()
        val declared = (response.headers.get("content-length"): Any) match
          case s: String => s.trim.toLongOption.getOrElse(-1L)
          case _         => -1L
        // What a browser gives instead of the redirect: no status, no header. Node.js gives the redirect.
        if response.`type`.asInstanceOf[Any] == "opaqueredirect" then
          clear()
          promise.tryFailure(new EngineFailure("refused", "the server redirects, which this client does not follow"))
        else if limit > 0 && declared > limit then tooLarge()
        else if limit > 0 && !js.isUndefined(response.body) && response.body != null then
          // The body piece by piece, so that one past the limit is cut where it passes it.
          val reader = response.body.getReader()
          val parts  = mutable.ArrayBuffer.empty[Array[Byte]]
          var total  = 0L
          def next(): Unit =
            val chunk: js.Function1[js.Dynamic, Unit] = r =>
              if r.done.asInstanceOf[Boolean] then
                val all = new Array[Byte](total.toInt)
                var at  = 0
                parts.foreach { p =>
                  System.arraycopy(p, 0, all, at, p.length)
                  at += p.length
                }
                deliver(all)
              else
                val v     = r.value
                val bytes = int8Array2ByteArray(new Int8Array(v.buffer.asInstanceOf[ArrayBuffer], v.byteOffset.asInstanceOf[Int], v.byteLength.asInstanceOf[Int]))
                total += bytes.length
                if total > limit then tooLarge()
                else
                  parts += bytes
                  next()
              ()
            reader.read().`then`(chunk, rejected)
            ()
          next()
        else
          val bytes: js.Function1[ArrayBuffer, Unit] = buffer =>
            deliver(int8Array2ByteArray(new Int8Array(buffer)))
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

  /** Since 1.2 (11.8): the body's pieces from the response's `ReadableStream`, one asked for after the other. */
  override def follow(request: EngineRequest, body: EngineBody): EngineCall =
    val promise                  = Promise[EngineResponse]()
    val controller               = js.Dynamic.newInstance(js.Dynamic.global.AbortController)()
    var cancelled                = false
    var timer: js.Dynamic | Null = null
    def clear(): Unit =
      if timer != null then js.Dynamic.global.clearTimeout(timer.nn)
      timer = null
    def stop(why: EngineFailure): Unit =
      clear()
      cancelled = true
      promise.tryFailure(why)
      controller.abort()
    val rejected: js.Function1[Any, Unit] = e =>
      clear()
      val why = new EngineFailure("network", String.valueOf(e))
      if !promise.tryFailure(why) && !cancelled then body.failed(why)
    val received: js.Function1[js.Dynamic, Unit] = response =>
      clear()
      if response.`type`.asInstanceOf[Any] == "opaqueredirect" then promise.tryFailure(new EngineFailure("refused", "the server redirects, which this client does not follow"))
      else
        val seen                                     = Vector.newBuilder[(String, String)]
        val each: js.Function2[String, String, Unit] = (value, name) => seen += name.toLowerCase -> value
        response.headers.forEach(each)
        promise.trySuccess(new EngineResponse(response.status.asInstanceOf[Int], seen.result().sortBy(_._1), Array.emptyByteArray, response.url.asInstanceOf[String]))
        if js.isUndefined(response.body) || response.body == null then body.ended()
        else
          val reader = response.body.getReader()
          def next(): Unit =
            val chunk: js.Function1[js.Dynamic, Unit] = r =>
              if !cancelled then
                if r.done.asInstanceOf[Boolean] then body.ended()
                else
                  val v = r.value
                  body.piece(int8Array2ByteArray(new Int8Array(v.buffer.asInstanceOf[ArrayBuffer], v.byteOffset.asInstanceOf[Int], v.byteLength.asInstanceOf[Int])))
                  if !cancelled then next()
            reader.read().`then`(chunk, rejected)
            ()
          next()
      ()
    try
      val headers = js.Array[js.Array[String]]()
      request.headers.foreach((n, v) => headers.push(js.Array(n, v)))
      // `no-store`: a browser that looks in its cache first waits there for the whole body of an earlier call.
      val init = js.Dynamic.literal(method = request.method, headers = headers, signal = controller.signal, credentials = request.credentials, cache = "no-store", redirect = if request.followRedirects then "follow" else "manual")
      request.body.foreach(b => init.body = byteArray2Int8Array(b))
      val (kind, patience) =
        if request.connectTimeoutMillis > 0 && (request.readTimeoutMillis <= 0 || request.connectTimeoutMillis < request.readTimeoutMillis) then ("connect-timeout", request.connectTimeoutMillis)
        else ("timeout", request.readTimeoutMillis)
      if patience > 0 then timer = js.Dynamic.global.setTimeout((() => stop(new EngineFailure(kind, "no response in time"))): js.Function0[Unit], patience.toDouble)
      js.Dynamic.global.fetch(request.uri, init).`then`(received, rejected)
    catch
      case NonFatal(e) =>
        clear()
        promise.tryFailure(new EngineFailure("refused", String.valueOf(e)))
    new EngineCall:
      def response: Future[EngineResponse] = promise.future
      def cancel(): Unit                   = stop(new EngineFailure("cancelled", "by the caller"))

object FetchEngine:
  /** Set by a program linked to WebAssembly with JSPI; then the synchronous invoker and non-`Future` results work. */
  var direct: DirectStyle | Null = null
