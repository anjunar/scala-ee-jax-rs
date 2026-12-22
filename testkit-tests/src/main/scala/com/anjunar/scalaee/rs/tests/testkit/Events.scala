package com.anjunar.scalaee.rs.tests.testkit

import java.io.{InputStream, OutputStream}

import scala.collection.mutable
import scala.concurrent.{Future, Promise}
import scala.util.control.NonFatal

import com.anjunar.scalaee.reflection.{Annotation, Reflection, Type, TypeToken}
import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.client.{ClientBuilder, RestClient}
import com.anjunar.scalaee.rs.client.spi.*
import com.anjunar.scalaee.rs.container.{ContainerRequestContext, ContainerResponseContext, RequestCompletion}
import com.anjunar.scalaee.rs.core.{MediaType, MultivaluedMap, Response}
import com.anjunar.scalaee.rs.ext.{MessageBodyReader, MessageBodyWriter}
import com.anjunar.scalaee.rs.runtime.{RestApplication, RestApplicationBuilder}
import com.anjunar.scalaee.rs.runtime.memory.MemoryExchange
import com.anjunar.scalaee.rs.sse.*
import com.anjunar.scalaee.rs.testkit.RestTestKit

// Server-sent events (docs/ARCHITECTURE.md 8.6, 11.8; since 1.2) in the test kit: the stream as text, its beginning, its
// end and its failures on the server; a client of the same contract that loses its connection and comes back; the text
// of other servers. The clock is the floor's, so the log is the same on every platform.

/** What the events of the test carry; written and read as JSON by [[StepJson]], as the JSON mapper would. */
final case class Step(number: Int)

/** Without a provider: a deployment problem. */
final case class Unwritten(number: Int)

object StepJson extends MessageBodyWriter[Step], MessageBodyReader[Step]:
  private def json(tpe: Type, mediaType: MediaType) = tpe.classSymbol == summon[TypeToken[Step]].tpe.classSymbol && MediaType.isJson(mediaType)

  def isWriteable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean = json(tpe, mediaType)
  def isReadable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean  = json(tpe, mediaType)

  def writeTo(value: Step, tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: OutputStream): Unit =
    if value.number == 13 then throw new IllegalStateException("13 is not written")
    entityStream.write(s"{\"number\": ${value.number}}".getBytes("UTF-8"))

  def readFrom(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: InputStream): Step =
    val text = new String(entityStream.readAllBytes(), "UTF-8")
    text match
      case s"{\"number\": $n}" => Step(n.toInt)
      case _                   => throw new IllegalArgumentException(s"no step: $text")

/** The contract, which the resource class implements and the client calls: the class's `@Produces` is not the stream's. */
@Path("steps") @Produces("application/json")
trait StepsApi:
  @GET @Path("changes") def changes(): EventStream[Step]
  @GET @Path("resumed") def resumed(@HeaderParam("Last-Event-ID") last: Option[String]): EventStream[Step]
  @GET @Path("of/{who}") def of(@PathParam("who") who: String): EventStream[String]
  @GET @Path("later") def later(): Future[EventStream[Step]]

/** The same calls through a proxy. */
@RestClient @Path("steps")
trait StepsProxy:
  @GET @Path("changes") def changes(): EventStream[Step]

@Path("steps")
class Steps extends StepsApi:
  def changes(): EventStream[Step]                      = World.hub.events
  def later(): Future[EventStream[Step]]                = World.gate.future

  /** The hub's, on a connection that the test can cut. */
  def resumed(last: Option[String]): EventStream[Step] = EventStream[Step] { sink =>
    World.cut = () => sink.fail(new IllegalStateException("cut"))
    val events = World.hub.eventsAfter(last, Some(Step(0))).open(new EventReader[Step]:
      def onEvent(event: SseEvent[Step]): Unit  = sink.sendEvent(event)
      override def onPosition(id: String): Unit = sink.position(id)
      override def onEnd(): Unit                = sink.end()
    )
    () => events.close()
  }

  def of(who: String): EventStream[String] = who match
    case "nobody" => throw new NotFoundException("nobody by this name")
    case "nothing" => null
    case "empty"  => EventStream.empty
    case "early"  => EventStream[String](_ => throw new NotFoundException("not found while it was opened"))
    case "late" =>
      EventStream[String] { sink =>
        sink.send("one")
        sink.fail(new IllegalStateException("the source broke"))
        () => World.note("late: closed")
      }
    case "two" =>
      EventStream[String] { sink =>
        sink.sendEvent(SseEvent("first\nsecond\r\nthird", Some("7"), Some("greeting")))
        sink.sendEvent(SseEvent(""))
        World.note("two: sent")
        sink.end()
        sink.send("after the end")
        () => World.note("two: closed")
      }
    case other => EventStream.of(s"hello $other")

/** What the resources and the completions of the test share with it. */
object World:
  var hub: EventHub[Step]                  = new EventHub[Step](3, "e")
  var gate: Promise[EventStream[Step]]     = Promise()
  var cut: () => Unit                      = () => ()
  private val notes                        = mutable.ArrayBuffer.empty[String]

  def note(text: String): Unit = notes += text
  def taken: String =
    val all = notes.mkString("; ")
    notes.clear()
    all

/** A unit of work: what it holds for a request is free again once a stream is open. */
object Session extends RequestCompletion:
  override def beforeWrite(request: ContainerRequestContext, response: ContainerResponseContext): Unit = World.note(s"commit (${response.entityType.fold("no entity")(_.show)})")
  override def afterCompletion(request: ContainerRequestContext, failure: Option[Throwable]): Unit     = World.note(s"close${failure.fold("")(e => s" after ${e.getMessage}")}")

/** Wrong on purpose. */
@Path("broken")
class BrokenStreams:
  @GET @Path("unwritten") def unwritten(): EventStream[Unwritten]                                  = EventStream.empty
  @GET @Path("json") @Produces("application/json") def json(): EventStream[String]          = EventStream.empty

/** A server of its own, whose text and whose connections a test scripts. */
final class ScriptedEngine extends ClientEngine:
  val calls                                 = mutable.ArrayBuffer.empty[(EngineRequest, EngineBody, Promise[EngineResponse])]
  private val timers                        = mutable.ArrayBuffer.empty[(Long, () => Unit)]
  private var clock                         = 0L
  var cancelled                             = 0
  def name: String                          = "scripted"
  def canBlock: Boolean                     = false
  def forbidsHeaders: Boolean               = false
  def send(request: EngineRequest): EngineCall = throw new IllegalStateException("follow only")
  def await[T](future: Future[T]): T           = throw new IllegalStateException("follow only")

  override def follow(request: EngineRequest, body: EngineBody): EngineCall =
    val p = Promise[EngineResponse]()
    calls += ((request, body, p))
    new EngineCall:
      def response: Future[EngineResponse] = p.future
      def cancel(): Unit                   = cancelled += 1

  override def schedule(millis: Long, task: () => Unit): () => Unit =
    val t = (clock + millis, task)
    timers += t
    () => { timers -= t; () }

  def advance(millis: Long): Unit =
    clock += millis
    val due = timers.filter(_._1 <= clock).toSeq
    timers --= due
    due.foreach(_._2())

  def answer(status: Int, contentType: String): Unit =
    val (r, _, p) = calls.last
    p.success(new EngineResponse(status, Vector("content-type" -> contentType), Array.emptyByteArray, r.uri))

  def text(pieces: String*): Unit = pieces.foreach(t => calls.last._2.piece(t.getBytes("UTF-8")))

object Events:
  private def line(label: String)(body: => Any): Unit =
    val text = try String.valueOf(body) catch case NonFatal(t) => s"${t.getClass.getSimpleName}: ${t.getMessage}"
    val plain = text.flatMap(c => if c == '\r' then "\\r" else if c == '\n' then "\\n" else if c > 126 then f"\\u${c.toInt}%04x" else c.toString)
    println(s"${label.replace("\n", "\\n")} -> $plain")

  private def shown(e: MemoryExchange): String =
    e.partial.fold("nothing yet") { r =>
      val state = if e.result.isEmpty then "open" else if r.aborted.isDefined then "cut" else "ended"
      s"$state, $r"
    }

  /** A reader that keeps what it hears. */
  final class Heard[T] extends EventReader[T]:
    private val all = mutable.ArrayBuffer.empty[String]
    def onEvent(event: SseEvent[T]): Unit        = all += s"${event.data}${event.id.fold("")(" #" + _)}${event.name.fold("")(" " + _)}"
    override def onOpen(): Unit                  = all += "open"
    override def onLost(cause: Throwable): Unit  = all += s"lost (${cause.getClass.getSimpleName}: ${cause.getMessage})"
    override def onEnd(): Unit                   = all += "end"
    override def onError(cause: Throwable): Unit = all += s"error (${cause.getClass.getSimpleName}: ${cause.getMessage})"
    def taken: String =
      val t = all.mkString(", ")
      all.clear()
      if t.isEmpty then "nothing" else t

  private def builder: RestApplicationBuilder =
    RestApplication.builder.path("api").resources(Reflection.registry.forClass(classOf[Steps]).get).register(StepJson).register(Session)

  def server(): Unit =
    println("=== events-server")
    World.hub = new EventHub[Step](3, "e")
    val s = RestTestKit.deploy(builder)
    line("the model")(s.application.model.methods.map(m => s"${m.name}: ${m.result.describe} as ${m.produces.map(_.render).mkString(",")}").sorted.mkString("; "))
    line("a stream that ends at once")(shown(s.call("GET", "/api/steps/of/Ada")))
    line("the unit of work")(World.taken)
    line("lines, an id, a name, no data")(shown(s.call("GET", "/api/steps/of/two")))
    line("the unit of work")(World.taken)
    line("an empty stream")(shown(s.call("GET", "/api/steps/of/empty")))
    line("null")(shown(s.call("GET", "/api/steps/of/nothing")))
    line("HEAD")(shown(s.call("HEAD", "/api/steps/of/two")))
    line("Accept: application/json")(shown(s.call("GET", "/api/steps/of/Ada", headers = Seq("accept" -> "application/json"))))
    line("the method throws")(shown(s.call("GET", "/api/steps/of/nobody")))
    line("the stream throws before its first event")(shown(s.call("GET", "/api/steps/of/early")))
    World.taken
    line("the stream fails after its first event")(shown(s.call("GET", "/api/steps/of/late")))
    line("the unit of work")(World.taken)
    line("reports")(s.reports.map(_.getMessage).mkString("; "))

    val open = s.call("GET", "/api/steps/changes")
    line("open")(shown(open))
    line("the unit of work")(World.taken)
    line("streams")(World.hub.readers)
    World.hub.publish(Step(1))
    line("published, no turn yet")(shown(open))
    s.runQueued()
    line("after the turn")(shown(open))
    World.hub.publish(Step(2), Some("two"))
    World.hub.publish(Step(3))
    s.runQueued()
    line("two in one turn")(open.partial.get.text)
    def silent(seconds: Int): Any =
      (1 to seconds).foreach(_ => s.advance(1000))
      open.partial.get.text.linesIterator.count(_ == ":")
    line("heartbeats after 8 s of silence")(silent(8))
    line("after 15 s")(silent(7))
    line("after a minute")(silent(45))
    open.disconnect()
    s.runQueued()
    line("the client is gone")(shown(open).takeWhile(_ != ','))
    line("streams")(World.hub.readers)
    line("the unit of work")(World.taken)

    val unread = s.call("GET", "/api/steps/changes")
    unread.disconnect()
    World.hub.publish(Step(4))
    s.runQueued()
    line("gone while an event waited")(s"${World.hub.readers} streams, ${s.reports.size} reports")

    val broken = s.call("GET", "/api/steps/changes")
    World.hub.publish(Step(13))
    s.runQueued()
    line("an event that is not written")(shown(broken))
    line("streams, reports")(s"${World.hub.readers}, ${s.reports.last.getMessage}")

    World.gate = Promise()
    val later = s.call("GET", "/api/steps/later")
    line("a Future of a stream, waiting")(shown(later))
    World.gate.success(World.hub.events)
    s.runQueued()
    World.hub.publish(Step(5))
    s.runQueued()
    line("a Future of a stream")(shown(later))
    World.hub.close()
    s.runQueued()
    line("the hub is closed")(shown(later).takeWhile(_ != ','))
    line("a stream of a closed hub")(shown(s.call("GET", "/api/steps/changes")))

    World.hub = new EventHub[Step](0, "s")
    val two     = Seq.fill(2)(s.call("GET", "/api/steps/changes"))
    val reports = s.reports.size
    World.hub.publish(Step(6))
    s.application.stopStreams()
    line("the application stops its streams, no turn yet")(two.map(shown(_).takeWhile(_ != ',')).mkString(", "))
    s.runQueued()
    line("after the turns")(two.map(shown(_).split(',').head).mkString(", "))
    line("what waited was sent before")(two.forall(_.partial.get.text.contains("id: s-1")))
    line("streams, reports")(s"${World.hub.readers}, ${s.reports.size - reports} new")
    line("one opened after it")(shown(s.call("GET", "/api/steps/changes")).takeWhile(_ != ','))

    World.hub = new EventHub[Step](0, "f")
    val small = RestTestKit.deploy(builder.property(RestApplication.EventBuffer, 2).property(RestApplication.EventSilence, 0))
    val slow  = small.call("GET", "/api/steps/changes")
    line("without heartbeats")({ small.advance(60000); shown(slow) })
    (1 to 3).foreach(n => World.hub.publish(Step(n)))
    small.runQueued()
    line("a client that is too slow")(shown(slow))
    line("streams, reports")(s"${World.hub.readers}, ${small.reports.map(_.getMessage).mkString("; ")}")
    World.taken
    line("wrong streams")(RestTestKit.deploy(RestApplication.builder.resources(Reflection.registry.forClass(classOf[BrokenStreams]).get)))

  def client(): Unit =
    println("=== events-client")
    World.hub = new EventHub[Step](3, "e")
    val s      = RestTestKit.deploy(builder)
    val client = s.clientBuilder.register(StepJson).build()
    val steps  = client.target(s.baseUri.toString).calls[StepsApi]
    val heard  = new Heard[Step]
    val stream = steps.events(_.changes())
    line("nothing is sent before it is opened")(World.hub.readers)
    val open = stream.open(heard)
    World.hub.publish(Step(1))
    World.hub.publish(Step(2), Some("two"))
    s.runQueued()
    line("heard")(heard.taken)
    line("a second opening")({ stream.foreach(_ => ()); World.hub.readers })
    line("30 minutes of silence")({ (1 to 1800).foreach(_ => s.advance(1000)); heard.taken })
    open.close()
    open.close()
    s.runQueued()
    World.hub.publish(Step(3))
    s.runQueued()
    line("closed")(s"${heard.taken}, ${World.hub.readers} open")

    // The connection breaks, twice, and the hub knows what was missed.
    val last = steps.events(_.resumed(None)).open(heard)
    World.hub.publish(Step(4))
    s.runQueued()
    line("before the break")(heard.taken)
    World.cut()
    s.runQueued()
    line("the server cuts")(heard.taken)
    World.hub.publish(Step(5))
    World.hub.publish(Step(6))
    s.advance(700)
    line("not at once")(heard.taken)
    s.advance(300)
    line("back within a second, and nothing is missed")(heard.taken)
    World.cut()
    s.advance(1000)
    line("again")(heard.taken)
    World.cut()
    s.runQueued()
    World.hub.publish(Step(7))
    World.hub.publish(Step(8))
    s.advance(1000)
    line("cut before the first event of a connection")(heard.taken)
    last.close()
    s.runQueued()
    val first = steps.events(_.resumed(None)).open(heard)
    World.cut()
    World.hub.publish(Step(7))
    s.runQueued()
    s.advance(1000)
    line("cut before the first event of all")(heard.taken)
    first.close()
    s.runQueued()

    val old = steps.events(_.resumed(Some("e-1"))).open(heard)
    line("an id the hub no longer has")(heard.taken)
    old.close()
    s.runQueued()
    val from = steps.events(_.resumed(Some(World.hub.lastId))).open(heard)
    World.hub.publish(Step(9))
    s.runQueued()
    line("from the last id on")(heard.taken)
    World.hub.close()
    s.runQueued()
    line("the server ends it")(heard.taken)

    val texts = new Heard[String]
    steps.events(_.of("Ada")).open(texts)
    line("text")(texts.taken)
    steps.events(_.of("two")).open(texts)
    line("lines, an id, a name, no data")(texts.taken)
    steps.events(_.of("nobody")).open(texts)
    line("404")(texts.taken)
    steps.events(_.of("nothing")).open(texts)
    line("204")(texts.taken)
    line("map and filter")({ steps.events(_.of("Ada")).map(_.length).filter(_ > 3).open(new Heard[Int]) ; steps.events(_.of("Ada")).map(_.toUpperCase).open(texts); texts.taken })
    line("map throws")({ steps.events(_.of("Ada")).map(_.toInt).map(_.toString).open(texts); texts.taken })

    World.hub = new EventHub[Step](3, "g")
    val seen = mutable.ArrayBuffer.empty[String]
    val picky = client.target(s.baseUri.toString).proxy[StepsProxy].changes().open(new EventReader[Step]:
      def onEvent(event: SseEvent[Step]): Unit     = if event.data.number == 2 then throw new IllegalStateException("not 2") else seen += event.data.toString
      override def onError(cause: Throwable): Unit = seen += s"error (${cause.getMessage})"
    )
    (1 to 3).foreach(n => World.hub.publish(Step(n)))
    s.runQueued()
    line("a proxy's stream, whose reader throws")(s"${seen.mkString(", ")}; ${World.hub.readers} open")

    World.gate = Promise.successful(World.hub.events)
    val fut = steps(_.later())
    line("a Future of a stream")(fut.value.map(_.map(_ => "there")))
    fut.value.get.get.open(heard)
    World.hub.publish(Step(4))
    s.runQueued()
    line("heard")(heard.taken)
    client.close()
    s.runQueued()
    line("the client is closed")(s"${heard.taken}; ${World.hub.readers} open")
    stream.open(heard)
    line("opened on a closed client")(heard.taken)
    line("without a reader for the events")(s.client.target(s.baseUri.toString).calls[StepsApi])
    line("reports")(s.reports.map(_.getMessage).distinct.mkString("; "))

  /** What other servers send, and connections that end in every way. */
  def text(): Unit =
    println("=== events-text")
    val engine = new ScriptedEngine
    val client = ClientBuilder.newBuilder.engine(engine).register(StepJson).maxResponseBytes(40).build()
    val heard  = new Heard[String]
    def last   = engine.calls.last._1
    val open   = client.target("http://test/feed").request().header("X-Tenant", "blue").events[String].open(heard)
    line("the request")(s"${last.method} ${last.uri} ${last.headers.sortBy(_._1.toLowerCase).mkString(" ")}")
    engine.text("data: before the headers\n\n")
    line("before the headers")(heard.taken)
    engine.answer(200, "text/event-stream;charset=utf-8")
    line("after them")(heard.taken)
    engine.text("data:no space\n\ndata:  two spaces\n\n", ": a comment\n\n", "data\n\n", "unknown: x\ndata: y\n\n")
    line("fields")(heard.taken)
    engine.text("data: a\r", "\ndata: b\r\n\r", "\n", "data: c\r\r", "data: d\n", "\n")
    line("CR, LF and both")(heard.taken)
    engine.text("id: 5\nevent: named\ndata: x\n\ndata: without an id\n\nevent: nothing\n\ndata: z\n\n")
    line("ids and names")(heard.taken)
    val e = "data: Grüße ✓\n\n".getBytes("UTF-8")
    e.foreach(b => engine.calls.last._2.piece(Array(b)))
    line("byte by byte")(heard.taken)
    engine.text("retry: 5000\n\nretry: soon\n\nid: 6\n\n")
    engine.calls.last._2.failed(new EngineFailure("network", "reset"))
    line("the connection breaks")(heard.taken)
    engine.advance(3500)
    line("connections after 3.5 s")(engine.calls.size)
    engine.advance(1500)
    line("after 5 s, the server's time")(s"${engine.calls.size}, ${last.headers.filter(_._1 == "Last-Event-ID").mkString}")
    engine.answer(503, "text/plain")
    engine.text("starting")
    engine.calls.last._2.ended()
    line("503 is passing")(heard.taken)
    engine.advance(10000)
    engine.calls.last._3.failure(new EngineFailure("network", "refused"))
    line("no connection is passing")(heard.taken)
    engine.advance(20000)
    engine.answer(200, "text/event-stream")
    engine.text(": silence at most 1000\n\n")
    line("back")(s"${heard.taken}; ${engine.calls.size} connections")
    (1 to 5).foreach { _ =>
      engine.advance(1000)
      engine.advance(1000)
      engine.text(":\n\n")
    }
    line("heartbeats")(heard.taken)
    (1 to 3).foreach(_ => engine.advance(1000))
    line("silence")(heard.taken)
    engine.advance(5000)
    engine.answer(200, "text/event-stream")
    engine.text("id:\ndata: the id is taken away\n\n")
    engine.calls.last._2.failed(new EngineFailure("network", "reset"))
    engine.advance(5000)
    line("without an id again")(s"${heard.taken}; ${last.headers.filter(_._1 == "Last-Event-ID").mkString}")
    val stale = engine.calls(engine.calls.size - 2)._2
    engine.answer(200, "text/event-stream")
    stale.piece("data: of the connection before\n\n".getBytes("UTF-8"))
    stale.ended()
    line("a connection that is gone says nothing")(heard.taken)
    engine.text("data: 0123456789012345678901234567890123456789\n\n")
    line("an event past the client's limit")(heard.taken)
    engine.advance(100000)
    line("connections, cancelled")(s"${engine.calls.size}, ${engine.cancelled}")
    open.close()

    def one(status: Int, contentType: String, pieces: String*): Unit =
      val h = new Heard[Step]
      client.target("http://test/feed").request().events[Step].open(h)
      engine.answer(status, contentType)
      engine.text(pieces*)
      engine.calls.last._2.ended()
      line(s"$status $contentType${pieces.map(" " + _).mkString}")(h.taken)
    one(200, "text/event-stream", "data: {\"number\": 3}\n\n")
    one(200, "text/event-stream", "data: {\"number\": 3}\n")
    one(200, "text/event-stream", "data: no json\n\n")
    one(200, "application/json", "[]")
    one(204, "text/plain")
    one(401, "text/plain", "who?")
    one(500, "text/plain", "oops")
    line("an id with a line break")(SseEvent("x", id = Some("1\n2")))

  def all(): Unit =
    server()
    client()
    text()
