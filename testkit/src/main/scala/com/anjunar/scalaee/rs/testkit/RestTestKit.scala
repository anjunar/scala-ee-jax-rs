package com.anjunar.scalaee.rs.testkit

import java.net.URI

import scala.collection.mutable
import scala.concurrent.{Future, Promise}

import com.anjunar.scalaee.rs.client.{Client, ClientBuilder}
import com.anjunar.scalaee.rs.client.spi.{ClientEngine, EngineBody, EngineCall, EngineFailure, EngineRequest, EngineResponse}
import com.anjunar.scalaee.rs.runtime.{RestApplication, RestApplicationBuilder}
import com.anjunar.scalaee.rs.runtime.memory.{InMemoryFloor, MemoryExchange, MemoryRequest, MemoryResponse, TurnScope}

/** The test kit (docs/ARCHITECTURE.md 18.2 RS4): an application on the in-memory floor of 9.5, requests and responses as
  * values, and a client whose engine sends to that floor in the same process. No socket, no thread and no test
  * framework, so a test gives the same result on the JVM, in a native image and on Node.js.
  *
  * {{{
  * val server = RestTestKit.deploy(RestApplication.builder.resources(Reflection.registry.forClass(classOf[Hello]).get))
  * assert(server.get("/hello").text == "Hello")
  * assert(server.client.target(server.baseUri).path("hello").request().get[String] == "Hello")
  * }}}
  *
  * The floor runs a request's turns when the test lets it: `autoRun` (the default) runs them before a call returns, and a
  * client's synchronous call runs them while it waits, on every platform, since nothing here waits for a thread. Without
  * `autoRun` the test runs them with [[RestTestServer.runQueued]] and moves the clock with [[RestTestServer.advance]].
  *
  * An application of a CDI container runs on it with CDI's request context around each request's turns (A-RS6):
  *
  * {{{
  * val container = SeContainerInitializer().initialize()
  * val rest      = RestCdi(container)
  * val server    = RestTestKit.serve(rest.application, rest.turns)
  * }}}
  */
object RestTestKit:
  /** Builds the application (throwing with every problem) and puts it on a floor. */
  def deploy(builder: RestApplicationBuilder, canBlock: Boolean = true, autoRun: Boolean = true): RestTestServer =
    new RestTestServer(builder.blocking(canBlock).build(), canBlock, autoRun)

  /** An application already built. */
  def serve(application: RestApplication, canBlock: Boolean = true, autoRun: Boolean = true): RestTestServer =
    new RestTestServer(application, canBlock, autoRun)

  /** An application already built, each turn of a request inside `turns`: `RestCdi(container).turns` for CDI's
    * request context (A-RS6).
    */
  def serve(application: RestApplication, turns: TurnScope): RestTestServer = serve(application, turns, true, true)

  def serve(application: RestApplication, turns: TurnScope, canBlock: Boolean, autoRun: Boolean): RestTestServer =
    new RestTestServer(application, canBlock, autoRun, turns)

  /** The authority of the floor's base URI; a request to another one fails with `refused`. */
  final val Origin = "http://localhost"

/** An application on the in-memory floor. One execution: a test drives it from one thread. */
final class RestTestServer private[testkit] (val application: RestApplication, canBlock: Boolean, autoRun: Boolean, turns: TurnScope):
  private[testkit] def this(application: RestApplication, canBlock: Boolean, autoRun: Boolean) =
    this(application, canBlock, autoRun, TurnScope.Plain)

  val floor: InMemoryFloor = new InMemoryFloor(application, RestTestKit.Origin, canBlock, turns)

  private final class Pending(val exchange: MemoryExchange, val promise: Promise[EngineResponse], val uri: String):
    var cancelled = false

  private val pending = mutable.ArrayBuffer.empty[Pending]

  /** A client's stream of events (11.8): what its connection has got of the response, handed on after the turns. */
  private final class Followed(val exchange: MemoryExchange, val promise: Promise[EngineResponse], val body: EngineBody, val uri: String):
    private var seen = 0
    var over          = false

    def settle(): Unit =
      for r <- exchange.partial if !over do
        if !promise.isCompleted then promise.success(new EngineResponse(r.status, headersOf(r), Array.emptyByteArray, uri))
        if !over && r.body.length > seen then
          val piece = java.util.Arrays.copyOfRange(r.body, seen, r.body.length)
          seen = r.body.length
          body.piece(piece)
        if !over && exchange.result.isDefined then
          over = true
          r.aborted match
            case Some(cause) => body.failed(new EngineFailure("network", s"the response ended unfinished: $cause"))
            case None        => body.ended()

  private val followed = mutable.ArrayBuffer.empty[Followed]

  /** The application's base URI, ending in `/`: `http://localhost/api/`. */
  def baseUri: URI = URI.create(RestTestKit.Origin + application.applicationPath + "/")

  /** Runs every queued turn and settles the client's calls that were answered; the number of turns run. */
  def runQueued(): Int =
    val n = floor.runQueued()
    settle()
    // What a stream's reader does with an event may queue turns again.
    if autoRun && floor.hasQueued then n + runQueued() else n

  /** Moves the floor's clock: timers that come due queue their turns, which run if `autoRun`. */
  def advance(millis: Long): Int =
    val n = floor.advance(millis)
    if autoRun then runQueued()
    n

  /** What the runtime reported to the floor (7.6): exceptions no mapper answered. */
  def reports: Seq[Throwable] = floor.reports

  /** Serves one request; with `autoRun` its turns have run, and a request still waiting is an error of the test. */
  def call(method: String, target: String, body: Array[Byte] | Null = null, headers: Seq[(String, String)] = Nil): MemoryExchange =
    val exchange = floor.start(new MemoryRequest(method, target, headers, body))
    if autoRun then runQueued()
    exchange

  /** `GET` answered whole. */
  def get(target: String, headers: (String, String)*): MemoryResponse = answer(call("GET", target, null, headers))

  /** `POST` with a text body, answered whole. */
  def post(target: String, body: String, contentType: String, headers: (String, String)*): MemoryResponse =
    answer(call("POST", target, body.getBytes("UTF-8"), ("content-type" -> contentType) +: headers))

  private def answer(exchange: MemoryExchange): MemoryResponse =
    if !autoRun then runQueued()
    exchange.result.getOrElse(throw new IllegalStateException("the request is still waiting: complete what it waits for, or advance the clock"))

  /** The engine of a client that calls this floor (11.4). */
  val engine: ClientEngine = new ClientEngine:
    def name: String             = "the test kit's in-memory floor"
    def canBlock: Boolean        = true
    def forbidsHeaders: Boolean  = false
    def send(request: EngineRequest): EngineCall = RestTestServer.this.send(request)

    /** A stream of events, whose client gets what was written each time the turns have run; the time it waits before it
      * connects again passes with [[advance]] (since 1.2).
      */
    override def follow(request: EngineRequest, body: EngineBody): EngineCall = RestTestServer.this.follow(request, body)

    override def schedule(millis: Long, task: () => Unit): () => Unit = floor.later(millis, task)

    def await[T](future: Future[T]): T =
      while !future.isCompleted && (floor.hasQueued || pending.exists(_.exchange.result.isDefined)) do runQueued()
      future.value match
        case Some(v) => v.get
        case None    => throw new IllegalStateException("the call waits for something no queued turn completes: advance the clock, or complete it")

  /** A client on [[engine]]; register features on [[clientBuilder]] for another. */
  def client: Client = clientBuilder.build()

  def clientBuilder: ClientBuilder = ClientBuilder.newBuilder.engine(engine)

  private def send(request: EngineRequest): EngineCall =
    val promise = Promise[EngineResponse]()
    if !request.uri.startsWith(RestTestKit.Origin + "/") then
      promise.failure(new EngineFailure("refused", s"${request.uri} is not on ${RestTestKit.Origin}"))
      return new EngineCall:
        def response: Future[EngineResponse] = promise.future
        def cancel(): Unit                   = ()
    val target   = request.uri.substring(RestTestKit.Origin.length)
    val exchange = floor.start(new MemoryRequest(request.method, target, request.headers, request.body.orNull))
    val p        = new Pending(exchange, promise, request.uri)
    pending += p
    if autoRun then runQueued()
    new EngineCall:
      def response: Future[EngineResponse] = promise.future
      def cancel(): Unit =
        if !promise.isCompleted then
          p.cancelled = true
          pending -= p
          promise.failure(new EngineFailure("cancelled", request.uri))

  private def follow(request: EngineRequest, body: EngineBody): EngineCall =
    val promise = Promise[EngineResponse]()
    if !request.uri.startsWith(RestTestKit.Origin + "/") then
      promise.failure(new EngineFailure("refused", s"${request.uri} is not on ${RestTestKit.Origin}"))
      new EngineCall:
        def response: Future[EngineResponse] = promise.future
        def cancel(): Unit                   = ()
    else
      val exchange = floor.start(new MemoryRequest(request.method, request.uri.substring(RestTestKit.Origin.length), request.headers, request.body.orNull))
      val f        = new Followed(exchange, promise, body, request.uri)
      followed += f
      if autoRun then runQueued()
      new EngineCall:
        def response: Future[EngineResponse] = promise.future
        def cancel(): Unit =
          if !f.over then
            f.over = true
            exchange.disconnect()
          promise.tryFailure(new EngineFailure("cancelled", request.uri))

  private def headersOf(r: MemoryResponse): Vector[(String, String)] = r.headers.map((n, v) => n.toLowerCase -> v).sortBy(_._1).toVector

  private def settle(): Unit =
    followed.toSeq.foreach(_.settle())
    followed.filterInPlace(!_.over)
    val done = pending.filter(_.exchange.result.isDefined).toSeq
    pending --= done
    for p <- done do
      val r = p.exchange.result.get
      r.aborted match
        case Some(cause) => p.promise.failure(new EngineFailure("network", s"the response ended unfinished: $cause"))
        case None =>
          p.promise.success(new EngineResponse(r.status, headersOf(r), r.body, p.uri))
