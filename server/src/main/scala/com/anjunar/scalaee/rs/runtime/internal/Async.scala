package com.anjunar.scalaee.rs.runtime.internal

import java.io.{ByteArrayOutputStream, InputStream, OutputStream}

import scala.concurrent.duration.FiniteDuration
import scala.util.control.NonFatal

import com.anjunar.scalaee.rs.ServiceUnavailableException
import com.anjunar.scalaee.rs.common.BodyInput
import com.anjunar.scalaee.rs.container.{AsyncResponse, CompletionCallback, ConnectionCallback, ResourceInfo, TimeoutHandler}
import com.anjunar.scalaee.rs.core.*
import com.anjunar.scalaee.rs.ext.{BindingContext, Providers}
import com.anjunar.scalaee.rs.model.ResourceParameter

// What a request needs where it waits or streams (docs/ARCHITECTURE.md 7.5, 8.2, 8.5): the AsyncResponse of a suspended
// method, the stream a response body is written to, and what a parameter binder sees.

/** The `AsyncResponse` of one suspended request (7.5; Spec 8.2.1). Its members may be called from any thread; the state
  * is guarded by the object's monitor, and every answer is written in a turn of the request's own, which `resume`
  * queues through the floor's `execute` (8.1). A timeout comes due in such a turn too.
  */
final class SuspendedResponse(call: Call) extends AsyncResponse:
  import SuspendedResponse.*

  private var state: Int                      = Waiting
  private var value: Any                      = null
  private var failure: Throwable | Null       = null
  private var handler: TimeoutHandler | Null  = null
  private var timer: (() => Unit) | Null      = null
  /** Which timeout is the current one: a timer of an earlier one finds a newer number and does nothing. */
  private var generation: Int                 = 0
  private var callbacks: List[CompletionCallback] = Nil
  private var connection: List[ConnectionCallback] = Nil
  private var finished: Boolean               = false

  def resume(response: Any): Boolean = answer(Resumed, response, null)

  def resume(failure: Throwable): Boolean = answer(Resumed, null, failure)

  def cancel(): Boolean = answer(Cancelled, Response.status(503).build(), null)

  def cancel(retryAfterSeconds: Int): Boolean = answer(Cancelled, Response.status(503).header("Retry-After", retryAfterSeconds.toString).build(), null)

  def isSuspended: Boolean = synchronized(state == Waiting)
  def isCancelled: Boolean = synchronized(state == Cancelled)
  def isDone: Boolean      = synchronized(state != Waiting)

  def setTimeout(time: FiniteDuration): Boolean =
    val (set, old) = synchronized:
      if state != Waiting then (false, null)
      else
        generation += 1
        val g      = generation
        val before = timer
        timer = call.exchange.schedule(time.toMillis, () => call.timedOut(this, g))
        (true, before)
    if old != null then old.nn()
    set

  def setTimeoutHandler(handler: TimeoutHandler): Unit = synchronized { this.handler = handler }

  def register(callback: CompletionCallback): Unit = synchronized { callbacks = callbacks :+ callback }

  def registerDisconnect(callback: ConnectionCallback): Unit = synchronized { connection = connection :+ callback }

  /** The first answer wins; its turn is queued (8.1). */
  private def answer(next: Int, v: Any, f: Throwable | Null): Boolean =
    val (won, t) = synchronized:
      if state != Waiting then (false, null)
      else
        state = next
        value = v
        failure = f
        val t = timer
        timer = null
        (true, t)
    if won then
      if t != null then t.nn()
      call.exchange.execute(() => call.run())
    won

  /** Whether an answer has come: then the turn that `resume` queued takes it with [[failureOrNull]] and [[valueGiven]]. */
  def answered: Boolean = synchronized(state != Waiting && state != Ended)

  def failureOrNull: Throwable | Null = synchronized(failure)
  def valueGiven: Any                 = synchronized(value)

  /** A timeout came due in a turn of the request's own: the handler, then 503 where it neither answered nor set a new
    * timeout (Spec 8.2.1, C26). A handler that throws is answered as an exception (7.6).
    */
  def timeoutPassed(g: Int): Unit =
    val h = synchronized(if state == Waiting && g == generation then handler else Absent)
    if h ne Absent then
      try if h != null then h.handleTimeout(this)
      catch case NonFatal(e) => resume(e)
      val still = synchronized(state == Waiting && g == generation)
      if still then resume(new ServiceUnavailableException())

  /** The floor saw the client go away (`RestExchange.onClientGone`): no answer is taken any more; the connection
    * callbacks run, once, before stage 11.
    */
  def disconnected(report: Throwable => Unit): Unit =
    val (cs, t) = synchronized:
      if finished then (Nil, null)
      else
        if state == Waiting then state = Ended
        val t = timer
        timer = null
        val cs = connection
        connection = Nil
        (cs, t)
    if t != null then t.nn()
    for c <- cs do
      try c.onDisconnect(this)
      catch case NonFatal(e) => report(e)

  /** Stage 11: the request is answered, whether through this or otherwise; the callbacks run, once. */
  def complete(unmapped: Throwable | Null, report: Throwable => Unit): Unit =
    val (cs, t) = synchronized:
      if finished then (Nil, null)
      else
        finished = true
        if state == Waiting then state = Ended
        val t = timer
        timer = null
        (callbacks, t)
    if t != null then t.nn()
    for c <- cs do
      try c.onComplete(Option(unmapped))
      catch case NonFatal(e) => report(e)

object SuspendedResponse:
  private final val Waiting   = 0
  private final val Resumed   = 1
  private final val Cancelled = 2
  /** Answered otherwise: the method threw, or the request ended. */
  private final val Ended     = 3

  private val Absent: TimeoutHandler = _ => ()

/** The stream a response body is written to (7.3, 8.5): in memory up to the deployment's threshold, so that
  * `Content-Length` is known and a writer that fails can still become an error response; past it the response is
  * committed and the rest goes through the floor's stream, which the call keeps. One object of the buffer's size, as
  * the buffer before it was (B-RS4); `close` does not end the response, which the call ends after the writer chain.
  */
final class ResponseOutput(response: Outgoing) extends ByteArrayOutputStream(256):
  private def call: Call = response.owner.nn

  def committed: Boolean = call.floor != null

  /** The bytes in memory, without a copy where the buffer is full; only before the commit. */
  def bytes: Array[Byte] = if count == buf.length then buf else toByteArray

  override def write(b: Int): Unit =
    val c = call
    val f = c.floor
    if f != null then f.write(b)
    else if count + 1 > c.dispatcher.responseBuffer then spill(c).write(b)
    else super.write(b)

  override def write(b: Array[Byte], off: Int, len: Int): Unit =
    val c = call
    val f = c.floor
    if f != null then f.write(b, off, len)
    else if count + len > c.dispatcher.responseBuffer then spill(c).write(b, off, len)
    else super.write(b, off, len)

  private def spill(c: Call): OutputStream =
    val f = c.commit(response)
    if count > 0 then f.write(buf, 0, count)
    reset()
    f

  override def flush(): Unit =
    val f = call.floor
    if f != null then f.flush()

  override def close(): Unit = ()

  /** Ends a committed response. */
  def end(): Unit = call.floor.nn.close()

/** A stream that takes what it is given and keeps none of it: a committed `HEAD` response's body (7.1). */
final class Discarding(floor: OutputStream) extends OutputStream:
  def write(b: Int): Unit                                      = ()
  override def write(b: Array[Byte], off: Int, len: Int): Unit = ()
  override def close(): Unit                                   = floor.close()

/** What a parameter binder sees of the call (10.7). */
final class BindingView(call: Call, val parameter: ResourceParameter) extends BindingContext:
  def resourceInfo: ResourceInfo          = call.plan.nn.info
  def uriInfo: UriInfo                    = call.uriInfo
  def headers: HttpHeaders                = call.httpHeaders
  def securityContext: SecurityContext    = call.securityContext
  def mediaType: Option[MediaType]        = Option(call.contentType)
  def hasEntity: Boolean                  = call.body.length > 0
  def entity: Array[Byte]                 = call.body
  def entityStream: InputStream           = new BodyInput(call.body)
  def providers: Providers                = call.dispatcher.providersView
  def property(name: String): Option[Any] = call.properties.get(name)
