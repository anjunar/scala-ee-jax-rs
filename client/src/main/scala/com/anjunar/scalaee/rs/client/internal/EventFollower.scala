package com.anjunar.scalaee.rs.client.internal

import scala.collection.mutable
import scala.concurrent.{ExecutionContext, Future}
import scala.util.{Failure, Random, Success}
import scala.util.control.NonFatal

import com.anjunar.scalaee.reflection.{Annotation, Type}
import com.anjunar.scalaee.rs.{ProcessingException, WebApplicationException}
import com.anjunar.scalaee.rs.client.{CallTimeoutException, CancelledException, Cancellation, Client}
import com.anjunar.scalaee.rs.client.spi.{EngineBody, EngineFailure, EngineResponse}
import com.anjunar.scalaee.rs.common.{EventParser, EventText}
import com.anjunar.scalaee.rs.core.{MediaType, Response}
import com.anjunar.scalaee.rs.sse.{EventReader, SseEvent}

// A stream of events as a client reads it (docs/ARCHITECTURE.md 11.8), on `fetch` and the JDK's client alike and not on a
// browser's `EventSource`, which sends no header of the caller's and exists in browsers alone.

/** The body of one connection. Where the answer is a stream of events its pieces go to `live`, once the response has
  * passed the client's filters; the body of any other answer, an error's, is gathered whole, as every call's is.
  */
private[client] final class EventBody(live: Array[Byte] => Unit, over: EngineFailure | Null => Unit) extends EngineBody:
  private val before                                = mutable.ArrayBuffer.empty[Array[Byte]]
  private var flowing: Boolean                      = false
  private var finished: Boolean                     = false
  private var failure: EngineFailure | Null         = null
  private var whole: (Array[Byte] => Unit) | Null   = null
  private var broken: (Throwable => Unit) | Null    = null

  def piece(bytes: Array[Byte]): Unit = synchronized { if flowing then live(bytes) else before += bytes }

  def ended(): Unit = finish(null)

  def failed(cause: EngineFailure): Unit = finish(cause)

  private def finish(cause: EngineFailure | Null): Unit = synchronized:
    if !finished then
      finished = true
      failure = cause
      if flowing then over(cause) else gathered()

  /** The status and the headers are there: `received` goes on with the body of the answer, none for a stream. */
  def answered(head: EngineResponse, received: Array[Byte] => Unit, fail: Throwable => Unit): Unit =
    if EventBody.isStream(head.status, head.headers.collectFirst { case ("content-type", v) => v }) then received(Array.emptyByteArray)
    else
      synchronized:
        whole = received
        broken = fail
        gathered()

  private def gathered(): Unit =
    if finished && whole != null then
      if failure != null then broken.nn(failure.nn)
      else
        val out = new java.io.ByteArrayOutputStream()
        before.foreach(b => out.write(b, 0, b.length))
        whole.nn(out.toByteArray)

  /** The reader is ready: the pieces that came before, then each as it comes. */
  def flow(): Unit = synchronized:
    before.foreach(live)
    before.clear()
    flowing = true
    if finished then over(failure)

private[client] object EventBody:
  def isStream(status: Int, contentType: Option[String]): Boolean =
    status == 200 && contentType.exists(t => MediaType.essence(t) == MediaType.SERVER_SENT_EVENTS)

/** One open stream (11.8). `call` makes a connection: with the id of the last event, where one is known, the body its
  * answer goes to and what cancels it; it gives the response and the call's properties.
  *
  * A connection that breaks off, cannot be made, is silent for twice the time the server announced or is answered with
  * 502, 503 or 504, a server that is starting again behind a proxy, is made again: after about a second, then twice as
  * long each time up to half a minute, or the time the server gave with `retry`. Any other answer ends the stream, as
  * does the end of the body: the server's stream is over.
  */
private[client] final class EventFollower(
    client: Client,
    reader: EventReader[Any],
    tpe: Type,
    annotations: Seq[Annotation],
    call: (Option[String], EventBody, Cancellation) => (Future[Response], mutable.Map[String, Any])
) extends AutoCloseable:
  import EventFollower.*

  // Guarded by the monitor. A connection has a number, so that what an earlier one still says is not heard.
  private var over: Boolean                    = false
  private var connection: Int                  = 0
  private var cancellation: Cancellation | Null = null
  private var timer: (() => Unit) | Null       = null
  private var lastId: String                   = ""
  private var retry: Long                      = FirstDelay
  private var failures: Int                    = 0
  private var told: Boolean                    = false
  private var silence: Long                    = 0
  private var quiet: Int                       = 0

  /** The reader's members are called one after the other, whichever thread has something to say. */
  private val telling = new Object

  def start(): Unit =
    client.follows(this)
    connect()

  def close(): Unit = if ends() then ()

  /** Ends the stream; true for the one call that did. */
  private def ends(): Boolean =
    val (first, c, t) = synchronized:
      if over then (false, null, null)
      else
        over = true
        val r = (true, cancellation, timer)
        cancellation = null
        timer = null
        r
    if first then
      if t != null then t.nn()
      if c != null then c.nn.cancel()
      client.unfollows(this)
    first

  private def current(number: Int): Boolean = synchronized(!over && number == connection)

  private def connect(): Unit =
    val stop = new Cancellation
    val (number, last) = synchronized:
      connection += 1
      timer = null
      quiet = 0
      silence = 0
      if !over then cancellation = stop
      (connection, if lastId.isEmpty then None else Some(lastId))
    if current(number) then
      val parsing = new Parsing(number)
      val body    = new EventBody(parsing.read, cause => if cause == null then end(number) else lost(number, unavailable(cause)))
      try
        val (response, properties) = call(last, body, stop)
        response.onComplete {
          case Success(r) => answered(number, r, properties, parsing, body)
          case Failure(e) => if passing(e) then lost(number, e) else fail(number, e)
        }(using ExecutionContext.parasitic)
      catch case NonFatal(e) => fail(number, e)

  private def answered(number: Int, response: Response, properties: mutable.Map[String, Any], parsing: Parsing, body: EventBody): Unit =
    if EventBody.isStream(response.status, response.getHeaderString("Content-Type")) then
      synchronized { failures = 0; told = false }
      parsing.response = response
      parsing.properties = properties
      tell(number)(reader.onOpen())
      body.flow()
    else
      response.status match
        case 204             => end(number)
        case 502 | 503 | 504 => lost(number, WebApplicationException.of(response))
        case s if s >= 200 && s < 300 =>
          fail(number, new ProcessingException(s"no stream of events: the answer is ${response.getHeaderString("Content-Type").getOrElse("without a type")}"))
        case _ => fail(number, WebApplicationException.of(response))

  /** Whether a call that failed may go well later: the network, a time-out. */
  private def passing(e: Throwable): Boolean = e match
    case _: CancelledException   => false
    case _: CallTimeoutException => true
    case p: ProcessingException =>
      p.getCause match
        case f: EngineFailure => f.kind == "network"
        case _                => false
    case _ => false

  private def unavailable(cause: EngineFailure): Throwable = new ProcessingException("the connection of the stream broke off", cause)

  /** The connection is gone, and is made again after a while. */
  private def lost(number: Int, cause: Throwable): Unit =
    val (now, stop, first) = synchronized:
      if over || number != connection then (false, null, false)
      else
        connection += 1
        val s = cancellation
        val f = !told
        cancellation = null
        told = true
        if timer != null then timer.nn()
        timer = null
        (true, s, f)
    if now then
      if stop != null then stop.nn.cancel()
      if first then tell(number + 1)(reader.onLost(cause))
      synchronized:
        if !over then
          // Up to a quarter less, so that the clients of a server that starts again do not all come at once.
          val delay = math.min(LongestDelay, retry << math.min(failures, 10))
          failures += 1
          timer = client.engine.schedule(math.max(1L, delay - (delay * Random.nextDouble() / 4).toLong), () => connect())

  private def end(number: Int): Unit = if current(number) then tell(number)(if ends() then reader.onEnd())

  private def fail(number: Int, cause: Throwable): Unit =
    if current(number) then telling.synchronized(if ends() then reader.onError(cause))

  /** Tells the reader something of this connection; what the reader throws ends the stream. */
  private def tell(number: Int)(what: => Unit): Unit =
    telling.synchronized:
      if current(number) then
        try what
        catch case NonFatal(e) => if ends() then reader.onError(e)

  /** The text of one connection, turned into events. */
  private final class Parsing(number: Int) extends EventParser.Listener:
    var response: Response | Null                   = null
    var properties: mutable.Map[String, Any]        = mutable.Map.empty
    private val parser                              = new EventParser(client.maxResponseBytes, this)

    def read(bytes: Array[Byte]): Unit =
      EventFollower.this.synchronized { quiet = 0 }
      if current(number) then
        try parser.read(bytes)
        catch case NonFatal(e) => fail(number, e)

    def event(data: Array[Byte], id: Option[String], name: Option[String]): Unit =
      if current(number) then
        val value = client.eventData(data, tpe, annotations, response.nn.stringHeaders, properties)
        tell(number)(reader.onEvent(SseEvent(value, id, name)))

    def lastId(id: String): Unit = EventFollower.this.synchronized { EventFollower.this.lastId = id }

    def retry(millis: Long): Unit = EventFollower.this.synchronized { EventFollower.this.retry = math.max(1L, math.min(millis, LongestDelay)) }

    def comment(text: String): Unit = EventText.announced(text).foreach { most =>
      EventFollower.this.synchronized:
        if !over && number == connection && silence == 0 then
          silence = most
          listen(number)
    }

  /** Counts the times nothing came in the time the server announced: a connection that nobody closed, of a computer that
    * slept or changed its network, is lost after the second.
    */
  private def listen(number: Int): Unit = synchronized:
    timer = client.engine.schedule(
      silence,
      () =>
        val dead = synchronized:
          quiet += 1
          quiet > 2
        if current(number) then
          if dead then lost(number, new ProcessingException(s"the stream of events has been silent for more than ${2 * silence} ms"))
          else listen(number)
    )

private[client] object EventFollower:
  /** The first wait before a lost connection is made again, in milliseconds, and the longest. */
  private final val FirstDelay   = 1000L
  private final val LongestDelay = 30000L
