package com.anjunar.scalaee.rs.tests.client

import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.scalajs.js
import scala.util.control.NonFatal

import com.anjunar.scalaee.rs.client.engine.FetchEngine
import com.anjunar.scalaee.rs.client.spi.ClientEngine

/** What the program needs of its host beside the client: Node.js (JavaScript, WebAssembly) and a browser. */
object Host:
  val isBrowser: Boolean = js.typeOf(js.Dynamic.global.document) != "undefined"

  val executionContext: ExecutionContext = scala.scalajs.concurrent.JSExecutionContext.queue

  def delay(millis: Int): Future[Unit] =
    val p = Promise[Unit]()
    js.Dynamic.global.setTimeout((() => { p.success(()); () }): js.Function0[Unit], millis)
    p.future

  /** Runs `body` in a turn that may suspend, where the program is linked to WebAssembly with JSPI; else at once. */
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
