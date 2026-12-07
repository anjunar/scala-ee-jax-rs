package com.anjunar.scalaee.rs.servlet

import scala.concurrent.{ExecutionContext, Future}
import scala.scalajs.LinkingInfo
import scala.scalajs.js
import scala.scalajs.js.wasm.JSPI.allowOrphanJSAwait

import com.anjunar.scalaee.http.spi.Suspension

/** Node.js's side of the adapter. A request blocks only on WebAssembly with JSPI and `ServerOptions.DirectStyle`, where
  * Node's engine runs each of the exchange's turns in a block that may suspend (Servlet 7.1): the same loop as the
  * JVM's, with an orphan `js.await` inside `Suspension.run`, so that CDI's interceptor unbinds the request's contexts
  * while it waits. Linked to JavaScript, a deployment told it may block is refused by the engine before a request
  * arrives; `block` refuses as a last resort.
  */
private[servlet] object Platform:
  def block[T](exchange: ServletExchange, future: Future[T]): T =
    LinkingInfo.linkTimeIf[T](LinkingInfo.isWebAssembly) {
      var wake: () => Unit = () => ()
      exchange.waker = () => { val w = wake; wake = () => (); w() }
      future.onComplete(_ => exchange.wake())(using ExecutionContext.parasitic)
      try
        while !future.isCompleted do
          val task = exchange.next()
          if task != null then
            try task.nn()
            catch case scala.util.control.NonFatal(t) => exchange.report(t)
          else if !future.isCompleted then
            val p = new js.Promise[Unit]((resolve, _) => wake = () => resolve(()))
            Suspension.run(() => js.await(p))
      finally exchange.waker = () => ()
      future.value.get.get
    } {
      throw new IllegalStateException(
        "a request blocks on Node.js only in a program linked to WebAssembly with JSPI and ServerOptions.DirectStyle (8.1)")
    }

  val timers: Timers = new Timers:
    def schedule(millis: Long, task: () => Unit): () => Unit =
      val handle = js.timers.setTimeout(millis.toDouble)(task())
      () => js.timers.clearTimeout(handle)
