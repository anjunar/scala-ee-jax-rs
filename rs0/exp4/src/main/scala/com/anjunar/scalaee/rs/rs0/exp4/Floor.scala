package com.anjunar.scalaee.rs.rs0.exp4

import scala.collection.mutable
import scala.concurrent.Future
import scala.util.control.NonFatal

/** One piece of a request's work, started by the floor on the request's execution (8.1). */
final class Turn(val exchange: Exchange, val number: Int)

/** The stand-in for CDI's request context (CDI 7.5): one per request, its bean made on first use. The floor binds it
  * around every turn through the platform's seam (`Seams`): a ThreadLocal on the JVM and a single variable on Scala.js,
  * as CDI's own seam. Experiment 3 repeats the check with CDI's request context.
  */
final class RequestScope(val owner: String):
  private var made: RequestBean | Null = null
  def bean(): RequestBean =
    if made == null then
      made = new RequestBean(owner)
      Ledger.made += owner
    made.nn
  def isMade: Boolean = made != null
  def destroy(): Unit =
    if made != null then
      made = null
      Ledger.destroyed += owner

final class RequestBean(val owner: String)

/** What a scenario made and destroyed. */
object Ledger:
  val made: mutable.ArrayBuffer[String]      = mutable.ArrayBuffer.empty
  val destroyed: mutable.ArrayBuffer[String] = mutable.ArrayBuffer.empty
  def reset(): Unit =
    made.clear()
    destroyed.clear()

object Names:
  def of(p: Any): String = p match
    case n: Named => n.label
    case other    => other.getClass.getSimpleName

trait Named:
  def label: String

/** The log. A line of a request's code reads `B.3 [B] text`: request B's code, in B's third turn, seeing B's request
  * bean. `B@A.1` is B's code running in A's first turn, `B@-` outside every turn, `[-]` without a request context.
  */
object Trace:
  /** Lines whose code saw another request's bean, or none. */
  var others: Int = 0

  def reset(): Unit =
    others = 0
    Ledger.reset()

  def line(who: String, text: String): Unit =
    val t     = Seams.turn
    val where =
      if t == null then s"$who@-"
      else if t.exchange.name == who then s"$who.${t.number}"
      else s"$who@${t.exchange.name}.${t.number}"
    val s    = Seams.scope
    val bean = if s == null then "-" else s.bean().owner
    if bean != who then others += 1
    println(s"$where [$bean] $text")

  def plain(text: String): Unit = println(text)

/** The floor of 8.1 as the experiment needs it: Servlet's exchange reduced to its execution (Servlet 7.1, 7.4). */
trait Floor:
  /** Whether a turn may wait (8.1): the JVM and WebAssembly with JSPI, not JavaScript. */
  def canBlock: Boolean

  /** Starts the request on an execution of its own, with `first` as its first turn. */
  def start(ex: Exchange, first: () => Unit): Unit

  /** A later turn of the request, on its execution, its request context bound (Servlet 7.1, 12.2). */
  def execute(ex: Exchange, task: () => Unit): Unit

  /** Whether the caller runs in a turn of this request. */
  def inTurnOf(ex: Exchange): Boolean

  /** Where `canBlock`: waits for the future on the request's execution. Other turns run meanwhile, the request's own
    * among them, since what it waits for may be one of them (exp4-self-wait).
    */
  def await[T](ex: Exchange, waiting: Future[T]): T

  /** The response is complete: the floor writes it, and the request ends in a turn of its own execution. */
  def finish(ex: Exchange): Unit

/** What the platforms' floors share: a turn binds the request's turn and request context, and the turn in which the
  * request finished ends it, where its context is destroyed (Servlet 12.2).
  */
abstract class TurnFloor extends Floor:
  protected final def runTurn(ex: Exchange, task: () => Unit): Unit =
    ex.turns += 1
    val turn       = new Turn(ex, ex.turns)
    val outerTurn  = Seams.enter(turn)
    val outerScope = Seams.bind(ex.scope)
    try task()
    catch case NonFatal(e) => Trace.line(ex.name, s"a turn ended with ${Names.of(e)}")
    finally
      if ex.finished && !ex.ended then end(ex)
      Seams.bind(outerScope)
      Seams.enter(outerTurn)

  def finish(ex: Exchange): Unit =
    ex.finished = true
    Trace.line(ex.name, "response " + ex.response.nn.describe)
    // Finished outside the request's turns (the counter-example): it ends in a turn of its own.
    if !inTurnOf(ex) then execute(ex, () => ())

  private def end(ex: Exchange): Unit =
    ex.ended = true
    ended(ex)
    // Logged while the context is still bound, then destroyed: nothing of the request logs after this line.
    val scope = ex.scope.nn
    Trace.line(ex.name, "request context destroyed: " + (if scope.isMade then s"bean of ${scope.owner} destroyed" else "no bean was made"))
    scope.destroy()

  /** The platform's part of a request's end, before its context is destroyed. */
  protected def ended(ex: Exchange): Unit = ()

/** B-RS4: no turns and no waits, the response only counted. */
final class BenchFloor extends Floor:
  var sink: Long = 0L
  def canBlock: Boolean                              = false
  def start(ex: Exchange, first: () => Unit): Unit   = first()
  def execute(ex: Exchange, task: () => Unit): Unit  = task()
  def inTurnOf(ex: Exchange): Boolean                = true
  def await[T](ex: Exchange, waiting: Future[T]): T  = throw new IllegalStateException("B-RS4 does not wait")
  def finish(ex: Exchange): Unit =
    val r = ex.response.nn
    sink += r.status + (if r.body == null then 0 else r.body.nn.length)
