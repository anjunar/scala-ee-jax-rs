package com.anjunar.scalaee.rs.rs0.client

import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.scalajs.js
import scala.scalajs.js.JSConverters.*
import scala.util.control.NonFatal

/** The one suspension primitive a program linked to WebAssembly with JSPI gives the engine (ARCHITECTURE.md 11.4;
  * Servlet 7.4). The core only declares it: the JavaScript backend cannot link an orphan `js.await`.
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
    val promise    = Promise[EngineResponse]()
    val controller = js.Dynamic.newInstance(js.Dynamic.global.AbortController)()
    var reason     = "network"
    var timer: js.Dynamic | Null = null
    def clear(): Unit = if timer != null then js.Dynamic.global.clearTimeout(timer.nn)
    val rejected: js.Function1[Any, Unit] = e =>
      clear()
      promise.tryFailure(new EngineFailure(reason, String.valueOf(e)))
      ()
    try
      val headers = js.Array[js.Array[String]]()
      request.headers.foreach((n, v) => headers.push(js.Array(n, v)))
      val init = js.Dynamic.literal(method = request.method, headers = headers, signal = controller.signal, credentials = request.credentials, redirect = "follow")
      request.body.foreach(b => init.body = b)
      if request.readTimeoutMillis > 0 then
        timer = js.Dynamic.global.setTimeout((() => { reason = "timeout"; controller.abort(); () }): js.Function0[Unit], request.readTimeoutMillis.toDouble)
      val received: js.Function1[js.Dynamic, Unit] = response =>
        val text: js.Function1[String, Unit] = body =>
          clear()
          val seen = Vector.newBuilder[(String, String)]
          val each: js.Function2[String, String, Unit] = (value, name) => seen += name.toLowerCase -> value
          response.headers.forEach(each)
          promise.trySuccess(new EngineResponse(response.status.asInstanceOf[Int], seen.result().sortBy(_._1), body, response.url.asInstanceOf[String]))
          ()
        // Dynamic calls: Reflection's TASTy inspector cannot read a call of js.Promise#then (RS0 finding).
        response.text().`then`(text, rejected)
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
  /** Set by a program linked to WebAssembly with JSPI. */
  var direct: DirectStyle | Null = null

object Platform:
  val isBrowser: Boolean = js.typeOf(js.Dynamic.global.document) != "undefined"
  val name: String       = if isBrowser then "browser" else if scala.scalajs.LinkingInfo.isWebAssembly then "wasm" else "js"

  def defaultEngine(): ClientEngine = new FetchEngine()

  val executionContext: ExecutionContext = scala.scalajs.concurrent.JSExecutionContext.queue

  def delay(millis: Int): Future[Unit] =
    val p = Promise[Unit]()
    js.Dynamic.global.setTimeout((() => { p.success(()); () }): js.Function0[Unit], millis)
    p.future

  def direct(body: => Unit): Future[Unit] =
    val d = FetchEngine.direct
    if d == null then
      try
        body
        Future.unit
      catch case NonFatal(e) => Future.failed(e)
    else d.turn(() => body).toFuture

  def runMain(program: Future[Unit]): Unit = ()

  def nanoTime(): Double = js.Dynamic.global.performance.now().asInstanceOf[Double] * 1000000.0

  /** TLS is the host's on this platform: a browser's, or Node's. */
  def engineTrusting(pem: String): Option[ClientEngine] = None
