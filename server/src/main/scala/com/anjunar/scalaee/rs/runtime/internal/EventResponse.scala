package com.anjunar.scalaee.rs.runtime.internal

import java.io.{IOException, OutputStream}

import scala.collection.mutable
import scala.concurrent.{ExecutionContext, Future}
import scala.util.control.{NoStackTrace, NonFatal}

import com.anjunar.scalaee.reflection.Type
import com.anjunar.scalaee.rs.common.{BodyOutput, Candidates, EntityProviders, EventPreparation, EventText, Text, Types => Shared}
import com.anjunar.scalaee.rs.core.{MediaType, MultivaluedMap}
import com.anjunar.scalaee.rs.ext.MessageBodyWriter
import com.anjunar.scalaee.rs.sse.{EventReader, EventStream, SseEvent}

/** A reader that cannot keep up (docs/ARCHITECTURE.md 8.6): so many events wait for it that its stream is cut. */
final class SlowReaderException(limit: Int)
    extends RuntimeException(s"$limit events wait to be sent to a client that does not read them; its stream is cut, and it may come back")
    with NoStackTrace

/** Why the floor closes the connection of a stream that the application stops. A floor may report what it closes a
  * connection for: this is one line for each stream then, not a trace.
  */
private final class StreamsStopped extends IOException("the application stops its streams of events") with NoStackTrace

/** The response of a method that returns an `EventStream` (docs/ARCHITECTURE.md 8.6). It is the stream's reader: an event
  * may come from any thread, waits in a queue of at most `limit`, and is written and flushed in a turn of the request's
  * own (8.1), at once where it comes while the stream is being opened, which is in the request's turn. The head is sent
  * with the first event, or when the stream is open, so that a stream that fails before is answered as any method that
  * throws. Where nothing is sent for half of `silence`, a comment is, so that a client that is gone is noticed.
  *
  * The response ends with the stream; it is cut, so that the client comes back, where the stream fails, its reader is
  * too slow or the application stops its streams. A client that is gone closes the stream, and is no failure.
  */
private[internal] final class EventResponse(
    call: Call,
    response: Outgoing,
    stream: EventStream[Any],
    /** The declared type of the events' data, null where it says nothing. */
    elementType: Type | Null,
    writers: Candidates | Null,
    preparations: Array[EventPreparation],
    limit: Int,
    silence: Long
) extends EventReader[Any]:
  import EventResponse.*

  private val waiting = mutable.Queue.empty[SseEvent[Any]]
  // Guarded by the monitor, as `waiting` is.
  private var state: Int                  = Running
  private var failure: Throwable | Null   = null
  /** A turn that writes is queued. */
  private var asked: Boolean              = false
  /** The events are being written, or one of them waits for its preparation. */
  private var writing: Boolean            = false
  /** The thread that opens the stream, in the request's turn. */
  private var opening: Thread | Null      = null
  // In the request's turns only.
  /** Whether [[start]] has returned, so that the call has to be told of the end. */
  private var handed: Boolean             = false
  private var endedBy: Throwable | Null   = null
  private var out: OutputStream | Null    = null
  private var source: AutoCloseable | Null = null
  private var timer: (() => Unit) | Null  = null
  private var quiet: Boolean              = false
  /** What was sent waits for the client, where a write does not. */
  private var held: Boolean               = false

  // --- The stream's reader

  def onEvent(event: SseEvent[Any]): Unit =
    come {
      if state == Running then
        if waiting.size >= limit then
          waiting.clear()
          state = Failed
          failure = new SlowReaderException(limit)
        else waiting.enqueue(event)
    }

  override def onPosition(id: String): Unit =
    come(if state == Running then waiting.enqueue(SseEvent(Position, Some(id))))

  override def onEnd(): Unit = come(if state == Running then state = Ended)

  override def onError(cause: Throwable): Unit =
    come {
      if state == Running then
        state = Failed
        failure = cause
    }

  /** The application stops its streams: what waits is sent, then the response is cut, and nothing is reported. */
  def leave(): Unit = come(if state == Running then state = Left)

  /** Takes what has come, and has it written: here, where the stream is being opened, else in a turn of its own. */
  private def come(take: => Unit): Unit =
    val now = synchronized:
      take
      if state == Over || writing then false
      else if opening eq Thread.currentThread() then true
      else if asked then false
      else
        asked = true
        call.exchange.execute(() => turn())
        false
    if now then write()

  private def turn(): Unit =
    synchronized { asked = false }
    write()

  // --- In the request's turns

  /** Opens the stream, in the call's last turn of the pipeline. True where it is over already, [[cause]] saying why;
    * else the call hears of the end through `eventsOver`. Throws what the stream failed with before anything was sent.
    */
  def start(): Boolean =
    synchronized { opening = Thread.currentThread() }
    call.dispatcher.streams.add(this)
    try source = stream.open(this)
    catch case NonFatal(e) => onError(e)
    finally synchronized { opening = null }
    val early = synchronized:
      if state == Failed && out == null && !writing then
        state = Over
        failure
      else null
    if early != null then
      stop()
      throw early.nn
    if !over then sending(head())
    if over then stop()
    else beat()
    handed = true
    over

  /** What ended the response unfinished; null where the stream ended or the client went away. */
  def cause: Throwable | Null = endedBy

  private def over: Boolean = synchronized(state == Over)

  /** The status and the headers, sent once; the stream they open. */
  private def head(): OutputStream =
    if out == null then
      val opened = call.commit(response)
      out = opened
      if silence > 0 then opened.write(EventText.announcement(silence))
      opened.flush()
    out.nn

  /** Writes what waits, one event after the other. */
  private def write(): Unit =
    val mine = synchronized:
      val free = !writing && state != Over
      if free then writing = true
      free
    if mine then loop()

  private def loop(): Unit =
    var going = true
    while going do
      val next: SseEvent[Any] | Null = synchronized:
        if state != Over && waiting.nonEmpty then waiting.dequeue()
        else
          writing = false
          null
      if next == null then
        going = false
        finish()
      else
        val prepared = prepare(next.nn)
        prepared.value match
          case Some(done) =>
            send(next.nn, () => done.get)
            going = !holds()
          case None =>
            going = false
            prepared.onComplete { done =>
              call.exchange.execute { () =>
                send(next.nn, () => done.get)
                if !holds() then loop()
              }
            }(using ExecutionContext.parasitic)

  /** Whether the client has not taken what was sent; the loop then goes on once it has. */
  private def holds(): Boolean =
    if out != null && !over then
      held = true
      val waits = call.exchange.response.whenWritable { () =>
        held = false
        loop()
      }
      if !waits then held = false
    held

  /** What the preparations do before an event is written, one after the other (12.4). */
  private def prepare(event: SseEvent[Any]): Future[Unit] =
    if preparations.length == 0 || isPosition(event) then Future.unit
    else
      try
        val tpe = typeOf(event.data)
        preparations.foldLeft(Future.unit)((f, p) =>
          if f.value.exists(_.isSuccess) then p.prepareEvent(event.data, tpe, response.entityAnnotations)
          else f.flatMap(_ => p.prepareEvent(event.data, tpe, response.entityAnnotations))(using ExecutionContext.parasitic)
        )
      catch case NonFatal(e) => Future.failed(e)

  private def typeOf(data: Any): Type = call.dispatcher.providers.entities.writtenType(data, elementType)

  private def send(event: SseEvent[Any], prepared: () => Unit): Unit =
    val bytes =
      try
        prepared()
        if isPosition(event) then EventText.position(event.id.get) else EventText.event(event.id, event.name, encode(event.data))
      catch
        case NonFatal(e) =>
          synchronized {
            waiting.clear()
            state = Failed
            failure = e
          }
          null
    if bytes != null then
      sending {
        val to = head()
        to.write(bytes)
        to.flush()
        quiet = false
      }

  /** An event's data: text as it is, anything else as JSON through its type's writer, with the method's annotations, so
    * that its `@UseView` applies. The writer interceptors are for a whole body and do not run.
    */
  private def encode(data: Any): Array[Byte] =
    val tpe = typeOf(data)
    if Shared.is(tpe, Shared.StringSym) then Text.encode(if data == null then "" else data.asInstanceOf[String])
    else
      val e = call.dispatcher.providers.entities
      val w =
        if writers != null && (tpe eq elementType) then e.writer(writers.nn, tpe, response.entityAnnotations, Json)
        else e.writer(tpe, response.entityAnnotations, Json)
      if w == null then throw new IllegalStateException(s"no body writer writes an event of type ${tpe.show} as ${Json.render}")
      val to = new BodyOutput()
      w.asInstanceOf[MessageBodyWriter[Any]].writeTo(data, tpe, response.entityAnnotations, Json, MultivaluedMap.headers(), to)
      to.bytes

  /** Writes to the client; one that is gone closes the stream. */
  private def sending(body: => Unit): Unit =
    try body
    catch case e: IOException => gone()

  /** Ends the response where the stream has ended or failed. A failure before anything was sent, while the stream is
    * being opened, is [[start]]'s to throw.
    */
  private def finish(): Unit =
    val (how, cause) = synchronized:
      val early = opening != null && out == null && state == Failed
      if early || state == Running || state == Over then (Running, null)
      else
        val s = state
        state = Over
        (s, if s == Failed then failure else null)
    if how != Running then
      stop()
      if how == Ended then
        try head().close()
        catch case _: IOException => ()
      else
        if cause != null then call.exchange.report(cause.nn)
        head()
        call.exchange.response.abort(if cause == null then new StreamsStopped else cause.nn)
      ended(cause)

  /** The client went away: nothing more is sent, and the stream is closed. */
  def gone(): Unit =
    val now = synchronized:
      val first = state != Over
      state = Over
      waiting.clear()
      first
    if now then
      stop()
      if out != null then
        try out.nn.close()
        catch case _: IOException => ()
      ended(null)

  private def ended(cause: Throwable | Null): Unit =
    endedBy = cause
    if handed then call.eventsOver(cause)

  /** Closes the stream, once it is known, and the timer. */
  private def stop(): Unit =
    call.dispatcher.streams.remove(this)
    val t = timer
    timer = null
    if t != null then t.nn()
    val s = source
    source = null
    if s != null then
      try s.nn.close()
      catch case NonFatal(e) => call.exchange.report(e)

  /** Every half of `silence`: a comment, unless something was sent since the last time. */
  private def beat(): Unit =
    if silence > 0 && !over then
      if quiet && out != null && !held then
        sending {
          out.nn.write(EventText.Heartbeat)
          out.nn.flush()
        }
      quiet = true
      if !over then timer = call.exchange.schedule(math.max(1L, silence / 2), () => beat())

/** The open streams of events of one deployment. */
final class OpenStreams:
  private val open = mutable.HashSet.empty[EventResponse]

  private[internal] def add(r: EventResponse): Unit    = synchronized { open += r }
  private[internal] def remove(r: EventResponse): Unit = synchronized { open -= r }

  def size: Int = synchronized(open.size)

  /** Cuts them all, each in a turn of its own request. */
  def stop(): Unit = synchronized(open.toList).foreach(_.leave())

private[internal] object EventResponse:
  /** In the place of an event's data: only the id is sent. */
  private object Position

  private def isPosition(event: SseEvent[Any]): Boolean = event.data.asInstanceOf[AnyRef] eq Position

  private final val Running = 0
  private final val Ended   = 1
  private final val Failed  = 2
  private final val Left    = 3
  private final val Over    = 4

  private val Json: MediaType = MediaType.APPLICATION_JSON_TYPE
