package com.anjunar.scalaee.rs.rs0.exp4

import scala.concurrent.{ExecutionContext, Future}
import scala.scalajs.js

/** The suspension primitive of Servlet's way 2 (7.4): given by the WebAssembly program (exp4-wasm), absent on JavaScript. */
trait DirectStyle:
  def turn(body: () => Unit): Unit
  def await[T](promise: js.Promise[T]): T

/** CDI's seam on Scala.js (CDI 7.5) and the floor's current turn: one variable each, for the whole program. */
object Seams:
  private var current: Turn | Null        = null
  private var bound: RequestScope | Null  = null
  def turn: Turn | Null = current
  def enter(t: Turn | Null): Turn | Null =
    val outer = current
    current = t
    outer
  def scope: RequestScope | Null = bound
  def bind(s: RequestScope | Null): RequestScope | Null =
    val outer = bound
    bound = s
    outer

/** The turns that are queued or running; a suspended turn does not count while it is suspended. */
object Quiet:
  private var pending = 0
  def add(n: Int): Unit   = pending += n
  def done(): Unit        = pending -= 1
  def isQuiet: Boolean    = pending == 0

/** "Later, on this request's execution": the next turn of Node's event loop, as Servlet's NodeEngine does it. */
object Later:
  def apply(task: () => Unit): Unit =
    js.Dynamic.global.setImmediate((() => task()): js.Function0[Unit])

/** Node.js's floor (8.1): every turn is a turn of the event loop; under JSPI each runs in a `js.async` block of its own,
  * and `await` suspends it, its turn and request context unbound while it is suspended (Servlet 7.4, way 2).
  */
final class JsFloor extends TurnFloor:
  def canBlock: Boolean = Platform.direct != null

  def start(ex: Exchange, first: () => Unit): Unit = execute(ex, first)

  def execute(ex: Exchange, task: () => Unit): Unit =
    Quiet.add(1)
    Later(() => turn(ex, task))

  private def turn(ex: Exchange, task: () => Unit): Unit =
    val direct = Platform.direct
    if direct == null then
      runTurn(ex, task)
      Quiet.done()
    else
      direct.nn.turn { () =>
        runTurn(ex, task)
        Quiet.done()
      }

  def inTurnOf(ex: Exchange): Boolean =
    val t = Seams.turn
    t != null && (t.exchange eq ex)

  def await[T](ex: Exchange, waiting: Future[T]): T =
    val direct = Platform.direct
    if direct == null then throw new IllegalStateException("Node.js with JavaScript cannot wait inside a turn")
    if !waiting.isCompleted then
      val turn  = Seams.enter(null)
      val scope = Seams.bind(null)
      Quiet.done()
      val promise = new js.Promise[Unit]((resolve: js.Function1[Unit | js.Thenable[Unit], ?], _: js.Function1[Any, ?]) =>
        waiting.onComplete(_ => resolve(()))(using ExecutionContext.parasitic)
      )
      try direct.nn.await(promise)
      finally
        Quiet.add(1)
        Seams.bind(scope)
        Seams.enter(turn)
    waiting.value.get.get

/** The scenario's steps: each runs in a turn of its own when nothing else is queued or running. */
object Driver:
  def run(steps: Vector[() => Unit])(done: () => Unit): Unit =
    def next(i: Int): Unit =
      if !Quiet.isQuiet then Later(() => next(i))
      else if i == steps.length then done()
      else
        steps(i)()
        Later(() => next(i + 1))
    Later(() => next(0))

object Platform:
  var direct: DirectStyle | Null = null
  def kind: String = if direct == null then "js" else "wasm"
  def name: String = if direct == null then "Node.js (JavaScript)" else "Node.js (WebAssembly)"
  def arguments(main: Array[String]): Seq[String] =
    js.Dynamic.global.process.argv.asInstanceOf[js.Array[String]].toSeq.drop(2)
  def floor(selfWaiting: Boolean): Floor = new JsFloor
  def allocatedBytes(): Long             = -1L
