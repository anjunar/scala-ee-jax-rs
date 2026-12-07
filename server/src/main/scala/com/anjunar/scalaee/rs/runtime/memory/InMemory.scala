package com.anjunar.scalaee.rs.runtime.memory

import java.net.URI
import java.nio.charset.StandardCharsets.UTF_8

import scala.collection.mutable
import scala.concurrent.Future

import com.anjunar.scalaee.rs.runtime.RestApplication
import com.anjunar.scalaee.rs.runtime.spi.*

// The seam's implementation in memory (docs/ARCHITECTURE.md 9.5, 18.3): a floor without a socket for the conformance
// programs and the interleaving tests. Its execution is a queue of turns that the caller runs, so that a test decides
// when a request's later turn runs and what runs between; every turn of every request runs on the caller's thread.

/** A request: a method, a target with the path from the server's root and the query, headers, a body. */
final class MemoryRequest(val method: String, val target: String, val headers: Seq[(String, String)], val body: Array[Byte] | Null)

object MemoryRequest:
  def apply(method: String, target: String, headers: (String, String)*): MemoryRequest = new MemoryRequest(method, target, headers, null)

  def withBody(method: String, target: String, body: String, headers: (String, String)*): MemoryRequest =
    new MemoryRequest(method, target, headers, body.getBytes(UTF_8))

/** The response as the floor received it. */
final class MemoryResponse(val status: Int, val headers: Seq[(String, String)], val body: Array[Byte]):
  def header(name: String): Option[String] = headers.collectFirst { case (n, v) if n.equalsIgnoreCase(name) => v }
  def text: String                         = new String(body, UTF_8)
  override def toString: String            = s"$status ${headers.map((n, v) => s"$n: $v").mkString("; ")} | $text"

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
    attributes: Map[ExchangeKey[?], Any]
) extends RestExchange:
  private var answer: MemoryResponse | Null = null
  private var turnCount: Int                = 0

  /** The response, once the request is answered. */
  def result: Option[MemoryResponse] = Option(answer)

  /** The turns the request has run. */
  def turns: Int = turnCount

  def canBlock: Boolean = floor.canBlock

  val body: RequestBody = new RequestBody:
    def present: Boolean = bodyFuture != null || (bodyBytes != null && bodyBytes.nn.length > 0)
    def bytes: Future[Array[Byte]] =
      if bodyFuture != null then bodyFuture.nn else Future.successful(if bodyBytes == null then new Array[Byte](0) else bodyBytes.nn)

  val response: ResponseSink = new ResponseSink:
    def send(status: Int, headers: Seq[(String, String)], body: Array[Byte]): Unit =
      if answer != null then throw new IllegalStateException("the response was sent before")
      answer = new MemoryResponse(status, headers, body)

  def execute(task: () => Unit): Unit = floor.enqueue(this, task)

  def attribute[T](key: ExchangeKey[T]): Option[T] = attributes.get(key).map(_.asInstanceOf[T])

  def report(cause: Throwable): Unit = floor.reported(cause)

  private[memory] def turn(task: () => Unit): Unit =
    turnCount += 1
    task()

/** A floor in memory for one application. `base` is the scheme and the authority; the application's path is the
  * application's own. A target outside the application's path is answered 404 by the floor, as a servlet container
  * does for a path no servlet is mapped to.
  */
final class InMemoryFloor(val application: RestApplication, base: String = "http://localhost", val canBlock: Boolean = true):
  private val queue    = mutable.Queue.empty[(MemoryExchange, () => Unit)]
  private val problems = mutable.ArrayBuffer.empty[Throwable]

  /** The exceptions the runtime gave to the floor's report (7.6), in order. */
  def reports: Seq[Throwable] = synchronized(problems.toSeq)

  def clearReports(): Unit = synchronized(problems.clear())

  private[memory] def reported(cause: Throwable): Unit = synchronized(problems += cause)

  private[memory] def enqueue(exchange: MemoryExchange, task: () => Unit): Unit = synchronized(queue.enqueue((exchange, task)))

  /** Starts a request: its first turn is queued. `body` gives a body that arrives later, which the test completes. */
  def start(request: MemoryRequest, body: Future[Array[Byte]] | Null = null, attributes: Map[ExchangeKey[?], Any] = Map.empty): MemoryExchange =
    val q        = request.target.indexOf('?')
    val path     = if q < 0 then request.target else request.target.substring(0, q)
    val query    = if q < 0 then None else Some(request.target.substring(q + 1))
    val prefix   = application.applicationPath
    val inside   = prefix.isEmpty || path == prefix || path.startsWith(prefix + "/")
    val below    = if !inside then path else path.substring(prefix.length) match
      case "" => "/"
      case p  => p
    val headers = request.headers.groupMap(_._1.toLowerCase)(_._2)
    val exchange = new MemoryExchange(this, request.method, below, query, URI.create(base + prefix + "/"), headers, request.body, body, attributes)
    if inside then enqueue(exchange, () => application.handle(exchange))
    else exchange.response.send(404, Seq("content-length" -> "0"), new Array[Byte](0))
    exchange

  /** Runs the queued turns, those they queue included, until none is left; the number of turns run. */
  def runQueued(): Int =
    var n = 0
    var next = synchronized(if queue.isEmpty then null else queue.dequeue())
    while next != null do
      next._1.turn(next._2)
      n += 1
      next = synchronized(if queue.isEmpty then null else queue.dequeue())
    n

  /** Whether turns are queued. */
  def hasQueued: Boolean = synchronized(queue.nonEmpty)

  /** A request answered whole: started, its turns run. */
  def call(request: MemoryRequest): MemoryResponse =
    val exchange = start(request)
    runQueued()
    exchange.result.getOrElse(throw new IllegalStateException(s"${request.method} ${request.target} is still waiting"))
