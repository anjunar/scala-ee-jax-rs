package com.anjunar.scalaee.rs.tests.servlet

import scala.scalajs.js

/** Node's side of what servletCheck's server needs of its platform. */
object Host:
  private def process: js.Dynamic = js.Dynamic.global.process

  /** `body` in a later turn of the event loop after `ms` milliseconds. */
  def after(ms: Int)(body: => Unit): Unit =
    val _ = js.timers.setTimeout(ms.toDouble)(body)

  /** A Scala.js main gets no arguments: they are Node's, after the program's path. */
  def arguments(main: Array[String]): Seq[String] = process.argv.asInstanceOf[js.Array[String]].toSeq.drop(2)

  def flush(): Unit = ()

  def exit(code: Int): Nothing =
    process.exit(code)
    throw new IllegalStateException("process.exit returned")

  def onStdinEnd(f: () => Unit): Unit =
    val stdin = process.stdin
    stdin.on("end", (() => f()): js.Function0[Unit])
    stdin.resume()

  /** The listening server keeps Node's event loop alive. */
  def keepAlive(): Unit = ()
