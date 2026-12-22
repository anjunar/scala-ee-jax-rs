package com.anjunar.scalaee.rs.runtime.memory

import java.io.{InputStream, OutputStream}
import java.net.URI
import java.nio.charset.StandardCharsets.UTF_8

import scala.collection.mutable
import scala.concurrent.{Future, Promise}

import com.anjunar.scalaee.rs.runtime.RestApplication
import com.anjunar.scalaee.rs.runtime.spi.*

// The seam's implementation in memory (docs/ARCHITECTURE.md 9.5, 18.3): a floor without a socket for the conformance
// programs and the interleaving tests. Its execution is a queue of turns that the caller runs, so that a test decides
// when a request's later turn runs and what runs between; every turn of every request runs on the caller's thread. Its
// clock is the test's too: a timeout passes when the test advances it. A floor that can block waits by running the
// queued turns until what it waits for completes, on every platform alike, so that a test of blocking gives the same
// log on all of them.

/** A request: a method, a target with the path from the server's root and the query, headers, a body. */
final class MemoryRequest(val method: String, val target: String, val headers: Seq[(String, String)], val body: Array[Byte] | Null)

object MemoryRequest:
  def apply(method: String, target: String, headers: (String, String)*): MemoryRequest = new MemoryRequest(method, target, headers, null)

  def withBody(method: String, target: String, body: String, headers: (String, String)*): MemoryRequest =
    new MemoryRequest(method, target, headers, body.getBytes(UTF_8))

/** The response as the floor received it: whole, or opened and written through a stream, or aborted after it was
  * opened.
  */
final class MemoryResponse(
    val status: Int,
    val headers: Seq[(String, String)],
    val body: Array[Byte],
    /** Whether the response was committed and its body came through the floor's stream (8.5). */
    val streamed: Boolean = false,
    /** How many writes the stream took. */
    val writes: Int = 0,
    /** Why the response ended unfinished, after it was committed. */
    val aborted: Option[Throwable] = None
):
  def header(name: String): Option[String] = headers.collectFirst { case (n, v) if n.equalsIgnoreCase(name) => v }
  def text: String                         = new String(body, UTF_8)

  override def toString: String = s"$status ${headers.map((n, v) => s"$n: $v").mkString("; ")} | $text"

/** A body that arrives in parts, as the test writes them (8.5): for a parameter that reads the stream as the client
  * sends. `write` and `end` are what the network does; a test calls them from a turn it queues with `InMemoryFloor.later`.
  */
final class MemoryBody:
  private val parts            = mutable.Queue.empty[Array[Byte]]
  private val all              = new java.io.ByteArrayOutputStream()
  private var ended            = false
  private var arrival          = Promise[Unit]()
  private val whole            = Promise[Array[Byte]]()

  def write(text: String): Unit = write(text.getBytes(UTF_8))

  def write(bytes: Array[Byte]): Unit =
    parts.enqueue(bytes)
    all.write(bytes, 0, bytes.length)
    arrived()

  def end(): Unit =
    ended = true
    whole.trySuccess(all.toByteArray)
    arrived()

  private def arrived(): Unit =
    val a = arrival
    arrival = Promise[Unit]()
    a.trySuccess(())

  private[memory] def bytes: Future[Array[Byte]] = whole.future

  private[memory] def stream(floor: InMemoryFloor): InputStream = new InputStream:
    private var current: Array[Byte] = new Array[Byte](0)
    private var at: Int              = 0

    /** Waits for a part where none is left: false at the end of the body. */
    private def ready(): Boolean =
      while at == current.length && (parts.nonEmpty || !ended) do
        if parts.nonEmpty then
          current = parts.dequeue()
          at = 0
        else floor.block(arrival.future)
      at < current.length

    def read(): Int =
      if !ready() then -1
      else
        at += 1
        current(at - 1) & 0xff

    override def read(b: Array[Byte], off: Int, len: Int): Int =
      if len == 0 then 0
      else if !ready() then -1
      else
        val n = math.min(len, current.length - at)
        System.arraycopy(current, at, b, off, n)
        at += n
        n

/** One request on the in-memory floor. */
final class MemoryExchange private[memory] (
    floor: InMemoryFloor,
    val method: String,
    val rawPath: String,
    val rawQuery: Option[String],
    val baseUri: URI,
    val headers: Map[String, Seq[String]],
    bodyBytes: Array[Byte] | Null,
    bodyFuture: Future[Array[Byte]] | Null,
    bodyParts: MemoryBody | Null,
    attributes: Map[ExchangeKey[?], Any]
) extends RestExchange:
  private var answer: MemoryResponse | Null = null
  private var turnCount: Int                = 0
  private var opened: (Int, Seq[(String, String)]) | Null = null
  private var written: java.io.ByteArrayOutputStream | Null = null
  private var writeCount: Int = 0

  /** The response, once the request is answered. */
  def result: Option[MemoryResponse] = Option(answer)

  /** The response as far as it was written, while it is open or once it is complete: what a client of a stream of events
    * has got (8.6; since 1.2).
    */
  def partial: Option[MemoryResponse] =
    val o = opened
    if answer != null || o == null then result else Some(new MemoryResponse(o._1, o._2, written.nn.toByteArray, true, writeCount))

  /** The client goes away (since 1.2): the runtime hears it in a turn of the request's, if it asked, and what is written
    * after it fails as it does on a connection that is closed.
    */
  def disconnect(): Unit =
    if answer == null && !gone then
      gone = true
      val l = listener
      if l != null then floor.enqueue(this, l.nn)

  private var gone: Boolean                 = false
  private var listener: (() => Unit) | Null = null

  override def onClientGone(listener: () => Unit): Unit = this.listener = listener

  /** The turns the request has run. */
  def turns: Int = turnCount

  /** Whether the response was committed and is still being written. */
  def isOpen: Boolean = opened != null && answer == null

  def canBlock: Boolean = floor.canBlock

  val body: RequestBody = new RequestBody:
    def present: Boolean = bodyFuture != null || bodyParts != null || (bodyBytes != null && bodyBytes.nn.length > 0)
    def bytes: Future[Array[Byte]] =
      if bodyParts != null then bodyParts.nn.bytes
      else if bodyFuture != null then bodyFuture.nn
      else Future.successful(if bodyBytes == null then new Array[Byte](0) else bodyBytes.nn)
    def stream: InputStream =
      if bodyParts != null then bodyParts.nn.stream(floor)
      else if bodyFuture != null then new java.io.ByteArrayInputStream(floor.block(bodyFuture.nn))
      else new java.io.ByteArrayInputStream(if bodyBytes == null then new Array[Byte](0) else bodyBytes.nn)

  val response: ResponseSink = new ResponseSink:
    def send(status: Int, headers: Seq[(String, String)], body: Array[Byte]): Unit =
      if answer != null || opened != null then throw new IllegalStateException("the response was sent before")
      answer = new MemoryResponse(status, headers, body)

    def open(status: Int, headers: Seq[(String, String)]): OutputStream =
      if answer != null || opened != null then throw new IllegalStateException("the response was sent before")
      opened = (status, headers)
      val out = new java.io.ByteArrayOutputStream()
      written = out
      new OutputStream:
        def write(b: Int): Unit = write(Array(b.toByte), 0, 1)
        override def write(b: Array[Byte], off: Int, len: Int): Unit =
          if answer != null then throw new java.io.IOException("the response is closed")
          if gone then throw new java.io.IOException("the client is gone")
          writeCount += 1
          out.write(b, off, len)
        override def close(): Unit =
          if answer == null then answer = new MemoryResponse(status, headers, out.toByteArray, true, writeCount)

    def abort(cause: Throwable): Unit =
      val o = opened
      if o == null then throw new IllegalStateException("only a response that was opened is aborted")
      if answer == null then answer = new MemoryResponse(o._1, o._2, written.nn.toByteArray, true, writeCount, Some(cause))

  def execute(task: () => Unit): Unit = floor.enqueue(this, task)

  def block[T](future: Future[T]): T = floor.block(future)

  def schedule(millis: Long, task: () => Unit): () => Unit = floor.schedule(this, millis, task)

  def attribute[T](key: ExchangeKey[T]): Option[T] = attributes.get(key).map(_.asInstanceOf[T])

  def report(cause: Throwable): Unit = floor.reported(cause)

  private[memory] def turn(task: () => Unit): Unit =
    turnCount += 1
    floor.turns.turn(this, turnCount == 1)(task)

/** What runs around each turn of a request on the in-memory floor (A-RS6): CDI's request context, for one, which a
  * servlet container's CDI integration binds around a servlet request's turns. `first` is the request's first turn;
  * after a turn, `exchange.result` says whether the request was answered in it. A turn of the test's own
  * (`InMemoryFloor.later`) belongs to no request and runs without it.
  */
trait TurnScope:
  def turn(exchange: MemoryExchange, first: Boolean)(body: () => Unit): Unit

object TurnScope:
  /** Each turn as it is. */
  val Plain: TurnScope = new TurnScope:
    def turn(exchange: MemoryExchange, first: Boolean)(body: () => Unit): Unit = body()

/** A floor in memory for one application. `base` is the scheme and the authority; the application's path is the
  * application's own. A target outside the application's path is answered 404 by the floor, as a servlet container
  * does for a path no servlet is mapped to. `canBlock` says whether a request may wait where it stands (8.1); the
  * application decides at deployment what may block, and the two are meant to agree.
  */
final class InMemoryFloor(val application: RestApplication, base: String = "http://localhost", val canBlock: Boolean = true):
  private var scope: TurnScope = TurnScope.Plain

  /** A floor whose requests' turns run inside `turns` (A-RS6). */
  def this(application: RestApplication, base: String, canBlock: Boolean, turns: TurnScope) =
    this(application, base, canBlock)
    scope = turns

  /** What runs around each turn of a request (A-RS6); [[TurnScope.Plain]] unless the floor was made with one. */
  def turns: TurnScope = scope

  private val queue    = mutable.Queue.empty[(MemoryExchange | Null, () => Unit)]
  private val problems = mutable.ArrayBuffer.empty[Throwable]
  private val timers   = mutable.ArrayBuffer.empty[Timer]
  private var clock    = 0L
  private var timerSeq = 0
  private var blocked  = 0

  private final class Timer(val due: Long, val seq: Int, val exchange: MemoryExchange | Null, val task: () => Unit)

  /** The exceptions the runtime gave to the floor's report (7.6), in order. */
  def reports: Seq[Throwable] = synchronized(problems.toSeq)

  def clearReports(): Unit = synchronized(problems.clear())

  /** The floor's clock, in milliseconds since it was made. */
  def now: Long = clock

  /** How often a request has waited where it stood, by running the queued turns. */
  def blocks: Int = blocked

  private[memory] def reported(cause: Throwable): Unit = synchronized(problems += cause)

  private[memory] def enqueue(exchange: MemoryExchange | Null, task: () => Unit): Unit = synchronized(queue.enqueue((exchange, task)))

  /** Queues a turn of the test's own, which belongs to no request: what the network does between turns. */
  def later(task: () => Unit): Unit = enqueue(null, task)

  /** Queues a turn of the test's own once the clock has gone `millis` further, unless the function it returns cancels it
    * first (since 1.2).
    */
  def later(millis: Long, task: () => Unit): () => Unit = schedule(null, millis, task)

  private[memory] def schedule(exchange: MemoryExchange | Null, millis: Long, task: () => Unit): () => Unit =
    val t = synchronized:
      timerSeq += 1
      val made = new Timer(clock + math.max(0L, millis), timerSeq, exchange, task)
      timers += made
      made
    () => synchronized(timers -= t)

  /** Advances the clock: each timer that comes due queues its task as a turn of its request, in the order they come
    * due. The number of timers that came due.
    */
  def advance(millis: Long): Int =
    val due = synchronized:
      clock += millis
      val d = timers.filter(_.due <= clock).sortBy(t => (t.due, t.seq)).toSeq
      timers --= d
      d
    due.foreach(t => enqueue(t.exchange, t.task))
    due.size

  /** Waits by running the queued turns until the future completes (8.1, C40); a future that none of them completes
    * cannot complete while the caller's thread is held, and is a failure of the test.
    */
  private[memory] def block[T](future: Future[T]): T =
    if !canBlock then throw new IllegalStateException("this floor cannot block (8.1)")
    blocked += 1
    while !future.isCompleted && runOne() do ()
    future.value match
      case Some(v) => v.get
      case None    => throw new IllegalStateException("a request blocks on a future that none of the queued turns completes")

  private def runOne(): Boolean =
    val next = synchronized(if queue.isEmpty then null else queue.dequeue())
    if next == null then false
    else
      val (exchange, task) = next
      if exchange == null then task() else exchange.turn(task)
      true

  /** Starts a request: its first turn is queued. `body` gives a body that arrives later, which the test completes. */
  def start(request: MemoryRequest, body: Future[Array[Byte]] | Null = null, attributes: Map[ExchangeKey[?], Any] = Map.empty): MemoryExchange =
    begin(request, body, null, attributes)

  /** Starts a request whose body arrives in parts, as the test writes them. */
  def startStreaming(request: MemoryRequest, body: MemoryBody): MemoryExchange = begin(request, null, body, Map.empty)

  private def begin(request: MemoryRequest, body: Future[Array[Byte]] | Null, parts: MemoryBody | Null, attributes: Map[ExchangeKey[?], Any]): MemoryExchange =
    val q        = request.target.indexOf('?')
    val path     = if q < 0 then request.target else request.target.substring(0, q)
    val query    = if q < 0 then None else Some(request.target.substring(q + 1))
    val prefix   = application.applicationPath
    val inside   = prefix.isEmpty || path == prefix || path.startsWith(prefix + "/")
    val below    = if !inside then path else path.substring(prefix.length) match
      case "" => "/"
      case p  => p
    val headers = request.headers.groupMap(_._1.toLowerCase)(_._2)
    val exchange = new MemoryExchange(this, request.method, below, query, URI.create(base + prefix + "/"), headers, request.body, body, parts, attributes)
    if inside then enqueue(exchange, () => application.handle(exchange))
    else exchange.response.send(404, Seq("content-length" -> "0"), new Array[Byte](0))
    exchange

  /** Runs the queued turns, those they queue included, until none is left; the number of turns run. */
  def runQueued(): Int =
    var n = 0
    while runOne() do n += 1
    n

  /** Whether turns are queued. */
  def hasQueued: Boolean = synchronized(queue.nonEmpty)

  /** A request answered whole: started, its turns run. */
  def call(request: MemoryRequest): MemoryResponse =
    val exchange = start(request)
    runQueued()
    exchange.result.getOrElse(throw new IllegalStateException(s"${request.method} ${request.target} is still waiting"))
