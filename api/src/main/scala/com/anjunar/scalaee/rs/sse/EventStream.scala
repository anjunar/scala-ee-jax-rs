package com.anjunar.scalaee.rs.sse

import scala.concurrent.ExecutionContext
import scala.util.control.NonFatal

// Server-sent events (docs/ARCHITECTURE.md 8.6, 11.8; since 1.2): one type for both sides. A resource method that
// returns an `EventStream[T]` answers with `text/event-stream`, each event sent when it happens; the same method of the
// contract, called by a client, gives an `EventStream[T]` that reads them. Jakarta's `Sse`, `SseEventSink` and
// `SseBroadcaster` belong to the server alone, so a contract that both sides have could not name them.

/** One event of a stream. `id` is what a client that lost the connection sends back as `Last-Event-ID`, so that the
  * stream can go on after it; `name` is the event's type for a reader other than this family's client, a browser's
  * `EventSource`. Neither may contain a line break.
  */
final case class SseEvent[+T](data: T, id: Option[String] = None, name: Option[String] = None):
  SseEvent.oneLine("id", id)
  SseEvent.oneLine("name", name)

  def map[U](f: T => U): SseEvent[U] = SseEvent(f(data), id, name)

object SseEvent:
  private[sse] def oneLine(what: String, value: Option[String]): Unit =
    for v <- value if v.exists(c => c == '\n' || c == '\r' || c == '\u0000') do
      throw new IllegalArgumentException(s"an event's $what contains a line break or a NUL character")

/** What reads a stream. Its members are called one after the other, `onEnd` or `onError` last and once; none is called
  * after the stream was closed. On the JVM they are called on the thread that has the event, so they do not block for
  * long.
  */
trait EventReader[-T]:
  def onEvent(event: SseEvent[T]): Unit

  /** Where the stream stands: what a client comes back with as `Last-Event-ID` if it loses the connection before the next
    * event, so that it misses nothing even then. For the runtime, which sends it; a client's reader is not told.
    */
  def onPosition(id: String): Unit = ()

  /** A client is connected, the first time and again after each [[onLost]]. What happened in between is lost unless the
    * server resumes the stream (`Last-Event-ID`), so a reader that keeps a state loads it again here.
    */
  def onOpen(): Unit = ()

  /** A client's connection was cut or could not be made; it is tried again by itself. */
  def onLost(cause: Throwable): Unit = ()

  /** The stream is over: the server ended it. */
  def onEnd(): Unit = ()

  /** The stream failed and is over: a client was refused (`NotFoundException`, `NotAuthorizedException`), or an event
    * could not be read, or [[onEvent]] threw. Printed by default, as a `Future`'s unseen failure is.
    */
  def onError(cause: Throwable): Unit = ExecutionContext.defaultReporter(cause)

/** Events that arrive over time. Nothing happens until it is opened, and each [[open]] is a stream of its own: on the
  * server the runtime opens it for the client that asked, on a client opening it makes the call.
  *
  * {{{
  * // the contract, which the resource class implements and the client calls
  * @Path("/tasks") trait TasksApi:
  *   @GET @Path("changes") def changes(): EventStream[TaskChange]
  *
  * // the server
  * val changes = new EventHub[TaskChange]
  * class TasksResource extends TasksApi:
  *   def changes(): EventStream[TaskChange] = hub.events
  *
  * // the client
  * val open = client.target("/api").calls[TasksApi].events(_.changes()).foreach(change => ...)
  * open.close()
  * }}}
  */
trait EventStream[+T]:
  /** Starts the stream for `reader` until it ends or the result is closed. Closing twice does nothing. */
  def open(reader: EventReader[T]): AutoCloseable

  /** Opens the stream for the events' data alone. */
  final def foreach(f: T => Unit): AutoCloseable =
    open(new EventReader[T]:
      def onEvent(event: SseEvent[T]): Unit = f(event.data)
    )

  /** The same events with other data; the names and ids stay. A failure of `f` ends the stream with it. */
  final def map[U](f: T => U): EventStream[U] = new Derived[T, U](this, (e, to) => to.onEvent(e.map(f)))

  /** The events whose data `keep` accepts. */
  final def filter(keep: T => Boolean): EventStream[T] = new Derived[T, T](this, (e, to) => if keep(e.data) then to.onEvent(e))

object EventStream:
  /** A stream from what sends the events. `start` is called once for each opening, with the sink its events go to, and
    * gives what to do when the stream is over, whoever ended it:
    *
    * {{{
    * EventStream[Price] { sink =>
    *   val listener = market.listen(price => sink.send(price))
    *   () => listener.remove()
    * }
    * }}}
    *
    * `start` may send at once, and end the stream too. On the server it runs in the request, so an exception it throws
    * before the first event is answered as one of the resource method.
    */
  def apply[T](start: EventSink[T] => (() => Unit)): EventStream[T] = new EventStream[T]:
    def open(reader: EventReader[T]): AutoCloseable =
      val source = new Source[T](reader)
      source.started(start(source))
      source

  /** These events, then the end. */
  def of[T](data: T*): EventStream[T] = from(data)

  /** An event for each element, then the end; the elements are asked for when the stream is opened. */
  def from[T](data: Iterable[T]): EventStream[T] = apply { sink =>
    val all = data.iterator
    while !sink.isClosed && all.hasNext do sink.send(all.next())
    sink.end()
    () => ()
  }

  /** A stream that ends at once: a client does not come back to it. */
  val empty: EventStream[Nothing] = of()

  /** A stream that fails with `cause` when it is opened. */
  def failed(cause: Throwable): EventStream[Nothing] = apply { sink =>
    sink.fail(cause)
    () => ()
  }

/** Where the events of a stream go ([[EventStream.apply]]). From any thread; after the stream is over nothing happens. */
trait EventSink[-T]:
  final def send(data: T): Unit = sendEvent(SseEvent(data))

  /** An event with its id or its name. */
  def sendEvent(event: SseEvent[T]): Unit

  /** Says where the stream stands without an event: the id a client comes back with if it loses the connection now. */
  def position(id: String): Unit

  /** The stream is over: a client does not come back. */
  def end(): Unit

  /** The stream failed. On the server the response is cut and `cause` goes to its report; a client comes back, with the
    * id of the last event it saw.
    */
  def fail(cause: Throwable): Unit

  def isClosed: Boolean

/** One opening of [[EventStream.apply]]: what `start` gave runs once, when the stream is over. */
private final class Source[T](reader: EventReader[T]) extends EventSink[T], AutoCloseable:
  private var over: Boolean               = false
  private var stop: (() => Unit) | Null   = null

  def started(stop: () => Unit): Unit =
    val now = synchronized:
      if !over then this.stop = stop
      over
    if now then stop()

  def sendEvent(event: SseEvent[T]): Unit =
    if !isClosed then
      try reader.onEvent(event)
      catch case NonFatal(e) => fail(e)

  def position(id: String): Unit =
    SseEvent.oneLine("id", Some(id))
    if !isClosed then
      try reader.onPosition(id)
      catch case NonFatal(e) => fail(e)

  def end(): Unit = finish(_.onEnd())

  def fail(cause: Throwable): Unit = finish(_.onError(cause))

  def isClosed: Boolean = synchronized(over)

  def close(): Unit = finish(_ => ())

  private def finish(tell: EventReader[T] => Unit): Unit =
    val (first, stop) = synchronized:
      val was = over
      over = true
      val s = this.stop
      this.stop = null
      (!was, s)
    if first then
      try tell(reader)
      finally if stop != null then stop.nn()

/** `map` and `filter`: a failure of the caller's function ends this stream and does not reach what sends the events,
  * which may be sending them to others too.
  */
private final class Derived[A, B](source: EventStream[A], step: (SseEvent[A], EventReader[B]) => Unit) extends EventStream[B]:
  def open(reader: EventReader[B]): AutoCloseable =
    val opened = new Opened(reader)
    opened.of(source.open(opened))
    opened

  private final class Opened(reader: EventReader[B]) extends EventReader[A], AutoCloseable:
    private var over: Boolean                = false
    private var source: AutoCloseable | Null = null

    def of(source: AutoCloseable): Unit =
      val now = synchronized:
        this.source = source
        over
      if now then source.close()

    private def first(): Boolean = synchronized:
      val was = over
      over = true
      !was

    def onEvent(event: SseEvent[A]): Unit =
      if !synchronized(over) then
        try step(event, reader)
        catch
          case NonFatal(e) =>
            if first() then
              try reader.onError(e)
              finally release()

    override def onPosition(id: String): Unit   = if !synchronized(over) then reader.onPosition(id)
    override def onOpen(): Unit                 = if !synchronized(over) then reader.onOpen()
    override def onLost(cause: Throwable): Unit = if !synchronized(over) then reader.onLost(cause)
    override def onEnd(): Unit                  = if first() then reader.onEnd()
    override def onError(cause: Throwable): Unit = if first() then reader.onError(cause)

    def close(): Unit = if first() then release()

    private def release(): Unit =
      val s = synchronized(source)
      if s != null then s.nn.close()
