package com.anjunar.scalaee.rs.rs0.exp4

import java.util.concurrent.{LinkedBlockingQueue, TimeoutException}
import java.util.concurrent.locks.ReentrantLock

import scala.concurrent.{Await, ExecutionContext, Future}
import scala.concurrent.duration.*

/** CDI's seam on the JVM (CDI 7.5) and the floor's current turn: per thread. */
object Seams:
  private val turns  = new ThreadLocal[Turn | Null]
  private val scopes = new ThreadLocal[RequestScope | Null]
  def turn: Turn | Null = turns.get()
  def enter(t: Turn | Null): Turn | Null =
    val outer = turns.get()
    turns.set(t)
    outer
  def scope: RequestScope | Null = scopes.get()
  def bind(s: RequestScope | Null): RequestScope | Null =
    val outer = scopes.get()
    scopes.set(s)
    outer

/** The turns that are queued or running, so that the scenario's next step waits until nothing runs. A turn that waits
  * does not count while it waits.
  */
object Quiet:
  private val monitor = new Object
  private var pending = 0
  def add(n: Int): Unit = monitor.synchronized(pending += n)
  def done(): Unit = monitor.synchronized {
    pending -= 1
    if pending == 0 then monitor.notifyAll()
  }
  def await(): Unit = monitor.synchronized(while pending > 0 do monitor.wait())

/** One turn at a time, as on Node.js, so that the log is the same on every platform; the scenario's steps take it too.
  * The property the experiment checks does not depend on it: each turn runs on its own request's virtual thread with its
  * own request context. A turn that waits gives the lock up while it waits.
  */
object TurnLock:
  private val lock = new ReentrantLock(true)
  def locked[T](body: => T): T =
    lock.lock()
    try body
    finally lock.unlock()
  def unlocked[T](body: => T): T =
    val held = lock.getHoldCount
    var i    = 0
    while i < held do
      lock.unlock()
      i += 1
    try body
    finally
      i = 0
      while i < held do
        lock.lock()
        i += 1

/** The JVM's floor (8.1; Servlet 7.1, its JvmEngine): a request runs on a virtual thread of its own, a later turn is a task
  * that thread takes from the request's queue. `await` runs the request's own turns while it waits. `selfWaiting` is
  * exp4-self-wait's counter-example: a wait that does not, `Await.result` on the request's thread.
  */
final class JvmFloor(selfWaiting: Boolean) extends TurnFloor:
  private final class Execution:
    val queue = new LinkedBlockingQueue[() => Unit]()

  private val Wake: () => Unit = () => ()

  def canBlock: Boolean = true

  def start(ex: Exchange, first: () => Unit): Unit =
    val e = new Execution
    ex.execution = e
    execute(ex, first)
    Thread.ofVirtual().name("request " + ex.name).start(() => loop(ex, e))

  private def loop(ex: Exchange, e: Execution): Unit =
    while !ex.ended do
      val task = e.queue.take()
      TurnLock.locked(runTurn(ex, task))
      Quiet.done()

  def execute(ex: Exchange, task: () => Unit): Unit =
    Quiet.add(1)
    ex.execution.asInstanceOf[Execution].queue.offer(task)

  def inTurnOf(ex: Exchange): Boolean =
    val t = Seams.turn
    t != null && (t.exchange eq ex)

  def await[T](ex: Exchange, waiting: Future[T]): T =
    val e = ex.execution.asInstanceOf[Execution]
    if selfWaiting then
      Quiet.done()
      try TurnLock.unlocked(Await.result(waiting, 1.second))
      catch
        case t: TimeoutException =>
          Trace.line(ex.name, "no progress within 1000 ms: the rest of the chain was handed to this request's execution, which is the one waiting")
          throw t
      finally Quiet.add(1)
    else
      // The wake counts as a turn; when the loop takes it, its count is this turn's again.
      waiting.onComplete { _ =>
        Quiet.add(1)
        e.queue.offer(Wake)
      }(using ExecutionContext.parasitic)
      Quiet.done()
      var woken = false
      while !woken do
        val task = TurnLock.unlocked(e.queue.take())
        if task eq Wake then woken = true
        else
          runTurn(ex, task)
          Quiet.done()
      waiting.value.get.get

  override protected def ended(ex: Exchange): Unit =
    val e    = ex.execution.asInstanceOf[Execution]
    var left = 0
    var task = e.queue.poll()
    while task != null do
      if task ne Wake then left += 1
      Quiet.done()
      task = e.queue.poll()
    if left > 0 then Trace.line(ex.name, s"turns left in the request's queue when it ended, never run: $left")

/** The scenario's steps: each runs when nothing else does, holding the turn lock. */
object Driver:
  def run(steps: Vector[() => Unit])(done: () => Unit): Unit =
    for s <- steps do
      Quiet.await()
      TurnLock.locked(s())
    Quiet.await()
    done()

object Platform:
  val kind: String = "jvm"
  val name: String = if System.getProperty("org.graalvm.nativeimage.imagecode") != null then "a native image" else "HotSpot"
  def arguments(main: Array[String]): Seq[String] = main.toSeq
  def floor(selfWaiting: Boolean): Floor          = new JvmFloor(selfWaiting)

  private lazy val threads: com.sun.management.ThreadMXBean | Null =
    try
      java.lang.management.ManagementFactory.getThreadMXBean match
        case t: com.sun.management.ThreadMXBean if t.isThreadAllocatedMemorySupported && t.isThreadAllocatedMemoryEnabled => t
        case _                                                                                                          => null
    catch case scala.util.control.NonFatal(_) => null

  /** The bytes this thread has allocated so far; -1 where it is not known (a native image may not count them). */
  def allocatedBytes(): Long =
    val t = threads
    if t == null then -1L
    else
      try t.getCurrentThreadAllocatedBytes
      catch case scala.util.control.NonFatal(_) => -1L
