package com.anjunar.scalaee.rs.rs0.exp3

import scala.collection.mutable
import scala.concurrent.ExecutionContext
import scala.util.control.NonFatal

import com.anjunar.scalaee.cdi.context.{ContextNotActiveException, Contexts, RequestContextController}
import com.anjunar.scalaee.cdi.se.SeContainer
import com.anjunar.scalaee.rs.rs0.server.*

// The floor of 8.1 with CDI's request context (8.4): one execution, a queue of turns, run in order on every platform,
// so the logs are the same everywhere. Around each turn, the stand-in for Servlet's CDI set-up action (S5, 12.2): the
// request context activated in the request's first turn inside the empty snapshot, captured with Contexts.snapshot()
// when the turn ends before the request does, bound again in each later turn, deactivated at the end of the turn in
// which the request ended.

final class Turn(val exchange: Exchange, val number: Int)

final class Exchange(val name: String, val request: RsRequest):
  var turns: Int                             = 0
  var ended: Boolean                         = false
  var response: RsResponse | Null            = null
  var controller: RequestContextController | Null = null
  var snapshot: Contexts.Snapshot | Null     = null

/** `inline`: the counterexample, a runtime whose later stages run where the future completed. */
final class Floor(container: SeContainer, app: RestApplication, inline: Boolean = false):
  /** Taken where no context is active: its `run` unbinds what is bound and restores it afterwards. */
  private val none                 = Contexts.snapshot()
  private val queue                = mutable.Queue.empty[() => Unit]
  val exchanges: mutable.ArrayBuffer[Exchange] = mutable.ArrayBuffer.empty

  /** Runs a task in a turn of no request (`B@-`). */
  val executionContext: ExecutionContext = new ExecutionContext:
    def execute(runnable: Runnable): Unit     = queue.enqueue(() => free(() => runnable.run()))
    def reportFailure(cause: Throwable): Unit = Trace.plain(s"a task failed: ${Names.of(cause)}")

  def start(name: String, request: RsRequest): Exchange =
    val x = new Exchange(name, request)
    exchanges += x
    queue.enqueue(() => first(x))
    x

  def drain(): Unit = while queue.nonEmpty do queue.dequeue()()

  private def first(x: Exchange): Unit =
    Trace.plain(s"${x.name} arrives: ${x.request.method} ${x.request.uri}${x.request.headers.filter(_._1 != "X-Request").map((n, v) => s" [$n: $v]").mkString}")
    none.run {
      val controller = container.select[RequestContextController].get
      controller.activate()
      x.controller = controller
      inTurn(x) {
        try app.handle(x.request, task => later(x, task))(r => finished(x, r))
        finally
          if x.ended then end(x)
          else x.snapshot = Contexts.snapshot()
      }
    }

  /** A later turn of the request, its request context bound again (8.1, Servlet 12.2). */
  private def later(x: Exchange, task: () => Unit): Unit =
    if inline then task()
    else queue.enqueue(() => x.snapshot.nn.run(inTurn(x)(try task() finally if x.ended then end(x))))

  private def finished(x: Exchange, r: RsResponse): Unit =
    x.response = r
    x.ended = true
    Trace.line(x.name, s"response ${Names.esc(r.show)}")
    // Finished outside its own turns (the counterexample): the request ends in a turn of its own.
    val t = Trace.turn
    if t == null || (t.exchange ne x) then queue.enqueue(() => x.snapshot.nn.run(inTurn(x)(end(x))))

  private def end(x: Exchange): Unit =
    // Logged while the context is bound, then destroyed.
    Trace.line(x.name, "request context destroyed")
    x.controller.nn.deactivate()

  private def inTurn[T](x: Exchange)(body: => T): T =
    x.turns += 1
    val outer = Trace.turn
    Trace.turn = new Turn(x, x.turns)
    try body
    catch case NonFatal(e) => { Trace.line(x.name, s"a turn ended with ${Names.of(e)}"); throw e }
    finally Trace.turn = outer

  private def free(task: () => Unit): Unit =
    val outer = Trace.turn
    Trace.turn = null
    try task()
    finally Trace.turn = outer

  def summary(): Unit =
    Trace.plain(s"turns: ${exchanges.map(x => s"${x.name} ${x.turns}").mkString(", ")}; request beans made: ${Ledger.made.mkString(", ")}; destroyed: ${Ledger.destroyed.mkString(", ")}")
    Trace.plain(s"lines whose code saw another request's bean or none: ${Trace.others}")

object Floor:
  /** The running scenario's floor, for the resource method that hands its callback to it. */
  var current: Floor | Null = null
  def executionContext: ExecutionContext = current.nn.executionContext

/** What a scenario made and destroyed: numbers per class, the owners of the request beans. */
object Ledger:
  private val counters                       = mutable.HashMap.empty[String, Int]
  val made: mutable.ArrayBuffer[String]      = mutable.ArrayBuffer.empty
  val destroyed: mutable.ArrayBuffer[String] = mutable.ArrayBuffer.empty
  def next(kind: String): Int =
    val n = counters.getOrElse(kind, 0) + 1
    counters(kind) = n
    n
  def reset(): Unit =
    counters.clear()
    made.clear()
    destroyed.clear()

object Names:
  def of(t: Throwable): String = t.getClass.getSimpleName
  def esc(s: String): String   = s.flatMap(c => if c >= 32 && c < 127 then c.toString else "<" + Integer.toHexString(c.toInt) + ">")

/** The log, as experiment 4's. A line of a request's code reads `B.2 [B] text`: request B's code, in B's second turn,
  * seeing B's request bean, here CDI's request context through a request-scoped bean's client proxy. `B@A.1` is B's
  * code running in A's first turn, `B@-` outside every request's turns, `[-]` without an active request context. Code
  * that knows no request (a dependent object, a singleton, an interceptor) logs with the turn alone: `A.1 [A] text`.
  */
object Trace:
  var turn: Turn | Null = null
  /** Lines whose code saw another request's bean, or none. */
  var others: Int = 0
  private var work: Work | Null = null

  def install(w: Work | Null): Unit =
    work = w
    others = 0
    turn = null

  /** The owner of the request bean of the active request context: CDI's view. */
  def seen: String =
    val w = work
    if w == null then "-"
    else
      try w.owner
      catch case _: ContextNotActiveException => "-"

  private def where(who: String): String =
    val t = turn
    if t == null then s"$who@-"
    else if t.exchange.name == who then s"$who.${t.number}"
    else s"$who@${t.exchange.name}.${t.number}"

  def line(who: String, text: String): Unit =
    val s = seen
    if s != who then others += 1
    println(s"${where(who)} [$s] $text")

  def event(text: String): Unit =
    val t = turn
    println(s"${if t == null then "-" else s"${t.exchange.name}.${t.number}"} [$seen] $text")

  def plain(text: String): Unit = println(text)
