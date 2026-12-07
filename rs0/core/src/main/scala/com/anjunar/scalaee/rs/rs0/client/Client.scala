package com.anjunar.scalaee.rs.rs0.client

import scala.collection.mutable
import scala.concurrent.duration.FiniteDuration
import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.util.control.NonFatal
import scala.util.{Failure, Success}

import com.anjunar.scalaee.json.*
import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.rs.rs0.common.*

// RS0's client (ARCHITECTURE.md 11), reduced to what experiment 8 uses: the fluent API, filters with their waiting
// counterparts, writer interceptors as a chain, body readers and writers, cancellation, a timeout, the status as an
// exception, and the engine seam. Proxies are in Proxies.scala; the engines are per platform.

// ---------------------------------------------------------------------------------------------------------------------
// The engine seam (11.4)

final class EngineRequest(
    val method: String,
    val uri: String,
    val headers: Vector[(String, String)],
    val body: Option[String],
    val readTimeoutMillis: Long,
    val credentials: String
)

/** Header names are in lower case, as `fetch` gives them. `uri` is where the response came from, after redirects. */
final class EngineResponse(val status: Int, val headers: Vector[(String, String)], val body: String, val uri: String)

/** What an engine fails a call with: `timeout`, `cancelled`, `refused` (the platform did not take the request as it
  * is) or `network` (everything else; a browser gives no reason).
  */
final class EngineFailure(val kind: String, val detail: String) extends RuntimeException(s"$kind: $detail")

trait EngineCall:
  def response: Future[EngineResponse]
  def cancel(): Unit

trait ClientEngine:
  def name: String

  /** Whether a caller can wait for a call where it stands. */
  def canBlock: Boolean

  /** A browser: the names of the Fetch standard's forbidden request headers cannot be set (11.5, MATERIAL W1). */
  def forbidsHeaders: Boolean

  /** Returns at once. */
  def send(request: EngineRequest): EngineCall

  /** Waits where the caller stands; only where `canBlock`. */
  def await[T](future: Future[T]): T

// ---------------------------------------------------------------------------------------------------------------------
// Exceptions (10.6)

class ProcessingException(message: String, cause: Throwable | Null = null) extends RuntimeException(message, cause)
final class CancelledException(message: String) extends ProcessingException(message)
final class CallTimeoutException(message: String) extends ProcessingException(message)

class WebApplicationException(val response: Response) extends RuntimeException(s"HTTP ${response.status}")
class RedirectionException(response: Response) extends WebApplicationException(response)
class ClientErrorException(response: Response) extends WebApplicationException(response)
final class BadRequestException(response: Response) extends ClientErrorException(response)
final class NotAuthorizedException(response: Response) extends ClientErrorException(response)
final class ForbiddenException(response: Response) extends ClientErrorException(response)
final class NotFoundException(response: Response) extends ClientErrorException(response)
class ServerErrorException(response: Response) extends WebApplicationException(response)
final class InternalServerErrorException(response: Response) extends ServerErrorException(response)
final class ServiceUnavailableException(response: Response) extends ServerErrorException(response)

object WebApplicationException:
  /** The exception of a status: its own class where Jakarta REST has one, else its family's (MATERIAL C5). */
  def of(response: Response): WebApplicationException = response.status match
    case 400                      => new BadRequestException(response)
    case 401                      => new NotAuthorizedException(response)
    case 403                      => new ForbiddenException(response)
    case 404                      => new NotFoundException(response)
    case 500                      => new InternalServerErrorException(response)
    case 503                      => new ServiceUnavailableException(response)
    case s if s >= 300 && s < 400 => new RedirectionException(response)
    case s if s >= 400 && s < 500 => new ClientErrorException(response)
    case s if s >= 500            => new ServerErrorException(response)
    case _                        => new WebApplicationException(response)

final class DeploymentException(val problems: Seq[String]) extends RuntimeException(problems.mkString("; "))

// ---------------------------------------------------------------------------------------------------------------------
// Entities and providers

final class Entity(val value: Any, val tpe: Type, val mediaType: String)

object Entity:
  def json[T](value: T)(using t: TypeToken[T]): Entity = new Entity(value, t.tpe, "application/json")
  def text(value: String): Entity                     = new Entity(value, summon[TypeToken[String]].tpe, "text/plain")

/** What a reader is told beside the type: the properties of the call, among them the object to merge into (11.6). */
final class ReadContext(val properties: collection.Map[String, Any])

trait MessageBodyReader:
  def isReadable(tpe: Type, mediaType: String): Boolean
  def readFrom(tpe: Type, mediaType: String, body: String, context: ReadContext): Any

trait MessageBodyWriter:
  def isWriteable(tpe: Type, mediaType: String): Boolean
  def writeTo(value: Any, tpe: Type, mediaType: String): String

/** Several providers under one registration, as Jakarta's `Feature` adds them. */
trait Feature:
  def providers: Seq[AnyRef]

object ClientTypes:
  private def sym[T](using t: TypeToken[T]): SymbolId = t.tpe.classSymbol.getOrElse(sys.error("no class symbol: " + t.tpe.show))
  val ResponseSym: SymbolId     = sym[Response]
  val JsonSym: SymbolId         = sym[Json]
  val CancellationSym: SymbolId = sym[Cancellation]

  def isJsonMedia(mediaType: String): Boolean =
    val m = mediaType.takeWhile(_ != ';').trim.toLowerCase
    m == "application/json" || m.endsWith("+json")

/** `String` as it is, whatever the media type. */
object StringProvider extends MessageBodyReader, MessageBodyWriter:
  def isReadable(tpe: Type, mediaType: String): Boolean                                 = Types.is(tpe, Types.StringSym)
  def readFrom(tpe: Type, mediaType: String, body: String, context: ReadContext): Any   = body
  def isWriteable(tpe: Type, mediaType: String): Boolean                                = Types.is(tpe, Types.StringSym)
  def writeTo(value: Any, tpe: Type, mediaType: String): String                         = value.asInstanceOf[String]

/** The JSON tree (`scala-ee-jax-rs-json` of 4): `application/json` and every `+json` type, problem documents included. */
object JsonTreeProvider extends MessageBodyReader, MessageBodyWriter:
  def isReadable(tpe: Type, mediaType: String): Boolean                                 = Types.is(tpe, ClientTypes.JsonSym)
  def readFrom(tpe: Type, mediaType: String, body: String, context: ReadContext): Any   = Json.parse(body)
  def isWriteable(tpe: Type, mediaType: String): Boolean                                = Types.is(tpe, ClientTypes.JsonSym)
  def writeTo(value: Any, tpe: Type, mediaType: String): String                         = value.asInstanceOf[Json].render

// ---------------------------------------------------------------------------------------------------------------------
// Filters and interceptors, each with a counterpart that returns a Future (8.2)

final class ClientRequestContext(
    var method: String,
    var uri: String,
    val headers: mutable.ArrayBuffer[(String, String)],
    var entity: Entity | Null,
    val properties: mutable.Map[String, Any]
):
  private[client] var aborted: Response | Null = null

  def header(name: String): Option[String] = headers.collectFirst { case (n, v) if n.equalsIgnoreCase(name) => v }

  def setHeader(name: String, value: String): Unit =
    val kept = headers.filterNot(_._1.equalsIgnoreCase(name))
    headers.clear()
    headers ++= kept
    headers += name -> value

  /** Answers without a call. The response then passes the response filters (MATERIAL C2). */
  def abortWith(response: Response): Unit = aborted = response

final class ClientResponseContext(var status: Int, val headers: mutable.ArrayBuffer[(String, String)], var body: String):
  def header(name: String): Option[String] = headers.collectFirst { case (n, v) if n.equalsIgnoreCase(name) => v }

trait ClientRequestFilter:
  def filter(context: ClientRequestContext): Unit

trait AsyncClientRequestFilter:
  def filter(context: ClientRequestContext): Future[Unit]

trait ClientResponseFilter:
  def filter(request: ClientRequestContext, response: ClientResponseContext): Unit

trait AsyncClientResponseFilter:
  def filter(request: ClientRequestContext, response: ClientResponseContext): Future[Unit]

/** What the writer chain works on: the entity until the writer has run, the body after it. */
final class WriterState(var entity: Any, var tpe: Type, var mediaType: String, val headers: mutable.ArrayBuffer[(String, String)]):
  var body: String | Null = null

final class WriterInterceptorContext(val state: WriterState, next: () => Unit):
  def proceed(): Unit = next()

final class AsyncWriterInterceptorContext(val state: WriterState, next: () => Future[Unit]):
  def proceed(): Future[Unit] = next()

trait WriterInterceptor:
  def aroundWriteTo(context: WriterInterceptorContext): Unit

trait AsyncWriterInterceptor:
  def aroundWriteTo(context: AsyncWriterInterceptorContext): Future[Unit]

// ---------------------------------------------------------------------------------------------------------------------
// The response

/** A response whose entity is in memory and can be read more than once (11.6). */
final class Response(val status: Int, val headers: Vector[(String, String)], val body: String):
  private[client] var client: Client | Null                       = null
  private[client] var properties: collection.Map[String, Any]     = Map.empty

  def header(name: String): Option[String] = headers.collectFirst { case (n, v) if n.equalsIgnoreCase(name) => v }
  def mediaType: String                    = header("content-type").getOrElse("")
  def hasEntity: Boolean                   = body.nonEmpty

  def readEntity[T](using t: TypeToken[T]): T = readEntity(t.tpe).asInstanceOf[T]

  def readEntity(tpe: Type): Any =
    val c = client
    if c == null then throw new IllegalStateException("a response that no client has processed")
    c.read(tpe, mediaType, body, new ReadContext(properties))

object Response:
  def of(status: Int, body: String = "", headers: Seq[(String, String)] = Nil): Response =
    new Response(status, headers.map((n, v) => n.toLowerCase -> v).toVector, body)

// ---------------------------------------------------------------------------------------------------------------------
// Cancellation (11.4)

/** A Scala `Future` cannot be cancelled; this stops the call through its engine. */
final class Cancellation:
  private var call: EngineCall | Null = null
  private var requested               = false

  def isCancelled: Boolean = synchronized(requested)

  def cancel(): Unit =
    val c = synchronized { requested = true; call }
    if c != null then c.cancel()

  private[client] def bind(c: EngineCall): Unit =
    val now = synchronized { call = c; requested }
    if now then c.cancel()

// ---------------------------------------------------------------------------------------------------------------------
// The client

final class Registration(val provider: AnyRef, val priority: Int)

final class ClientBuilder:
  private val registrations                = mutable.ArrayBuffer.empty[Registration]
  private var timeout: Long                = 0
  private var chosen: ClientEngine | Null  = null

  def register(provider: AnyRef, priority: Int = 5000): ClientBuilder =
    provider match
      case f: Feature => f.providers.foreach(p => registrations += new Registration(p, priority))
      case p          => registrations += new Registration(p, priority)
    this

  def readTimeout(duration: FiniteDuration): ClientBuilder =
    timeout = duration.toMillis
    this

  def engine(engine: ClientEngine): ClientBuilder =
    chosen = engine
    this

  def build(): Client = new Client(if chosen == null then Platform.defaultEngine() else chosen.nn, registrations.toVector, timeout)

object ClientBuilder:
  def newBuilder: ClientBuilder = new ClientBuilder

final class Client(val engine: ClientEngine, registrations: Vector[Registration], val readTimeoutMillis: Long):
  private def sorted(pick: AnyRef => Boolean, descending: Boolean = false): Array[AnyRef] =
    val found = registrations.filter(r => pick(r.provider)).sortBy(_.priority)
    (if descending then found.reverse else found).map(_.provider).toArray

  private val requestFilters  = sorted(p => p.isInstanceOf[ClientRequestFilter] || p.isInstanceOf[AsyncClientRequestFilter])
  private val responseFilters = sorted(p => p.isInstanceOf[ClientResponseFilter] || p.isInstanceOf[AsyncClientResponseFilter], descending = true)
  // Writer interceptors by ascending priority, as on the server (MATERIAL C1).
  private val interceptors    = sorted(p => p.isInstanceOf[WriterInterceptor] || p.isInstanceOf[AsyncWriterInterceptor])
  private val lastWaiting     = interceptors.lastIndexWhere(_.isInstanceOf[AsyncWriterInterceptor])

  private val readers: Vector[MessageBodyReader] =
    registrations.map(_.provider).collect { case r: MessageBodyReader => r } ++ Vector(StringProvider, JsonTreeProvider)
  private val writers: Vector[MessageBodyWriter] =
    registrations.map(_.provider).collect { case w: MessageBodyWriter => w } ++ Vector(StringProvider, JsonTreeProvider)

  // The chain rule (8.2), narrowed by this experiment: a synchronous interceptor that comes before a waiting one has
  // to wait for it inside its own `proceed()`. That works where the platform blocks, and is a problem found here where
  // it does not. A synchronous interceptor after the last waiting one needs nothing.
  locally {
    val problems = interceptors.zipWithIndex.collect {
      case (s: WriterInterceptor, i) if i < lastWaiting && !engine.canBlock =>
        s"the writer interceptor ${s.getClass.getSimpleName} is synchronous and comes before ${interceptors(lastWaiting).getClass.getSimpleName}, which waits: this platform cannot wait inside proceed()"
    }
    if problems.nonEmpty then throw new DeploymentException(problems.toVector)
  }

  def target(uri: String): WebTarget = new WebTarget(this, uri, Vector.empty)

  def canRead(tpe: Type, mediaType: String): Boolean  = readers.exists(_.isReadable(tpe, mediaType))
  def canWrite(tpe: Type, mediaType: String): Boolean = writers.exists(_.isWriteable(tpe, mediaType))

  private[client] def read(tpe: Type, mediaType: String, body: String, context: ReadContext): Any =
    readers.find(_.isReadable(tpe, mediaType)) match
      case Some(r) => r.readFrom(tpe, mediaType, body, context)
      case None    => throw new ProcessingException(s"no reader for ${tpe.show} and '$mediaType'")

  // --- The writer chain

  private def writeNow(state: WriterState, from: Int): Unit =
    if from == interceptors.length then
      writers.find(_.isWriteable(state.tpe, state.mediaType)) match
        case Some(w) => state.body = w.writeTo(state.entity, state.tpe, state.mediaType)
        case None    => throw new ProcessingException(s"no writer for ${state.tpe.show} and '${state.mediaType}'")
    else interceptors(from).asInstanceOf[WriterInterceptor].aroundWriteTo(new WriterInterceptorContext(state, () => writeNow(state, from + 1)))

  private def writeWaiting(state: WriterState, from: Int): Future[Unit] =
    try
      if from > lastWaiting then
        writeNow(state, from)
        Future.unit
      else
        interceptors(from) match
          case a: AsyncWriterInterceptor => a.aroundWriteTo(new AsyncWriterInterceptorContext(state, () => writeWaiting(state, from + 1)))
          case s =>
            s.asInstanceOf[WriterInterceptor].aroundWriteTo(new WriterInterceptorContext(state, () => engine.await(writeWaiting(state, from + 1))))
            Future.unit
    catch case NonFatal(e) => Future.failed(e)

  // --- A call (11.4)

  /** Stages 1 to 6: completes with the response whatever its status, fails with a `ProcessingException`. */
  private[client] def invoke(context: ClientRequestContext, cancellation: Cancellation | Null, credentials: String, timeoutMillis: Long): Future[Response] =
    val promise = Promise[Response]()

    def fail(e: Throwable): Unit = promise.tryFailure(e match
      case f: EngineFailure =>
        f.kind match
          case "cancelled" => new CancelledException("the call was cancelled")
          case "timeout"   => new CallTimeoutException(s"no response within $timeoutMillis ms")
          case "refused"   => new ProcessingException(s"the platform refused the request: ${f.detail}", f)
          case _           => new ProcessingException("no response: the network, the other side, or in a browser the rules for other origins", f)
      case p: ProcessingException => p
      case other                  => new ProcessingException(String.valueOf(other.getMessage), other)
    )

    /** Continues at once when the future is complete, as a synchronous stage would; else when it completes (8.2). */
    def after(future: Future[Unit])(next: => Unit): Unit = future.value match
      case Some(Success(_)) => next
      case Some(Failure(e)) => fail(e)
      case None =>
        future.onComplete {
          case Success(_) =>
            try next
            catch case NonFatal(e) => fail(e)
          case Failure(e) => fail(e)
        }(using ExecutionContext.parasitic)

    def requestStage(from: Int): Unit =
      var i = from
      while i < requestFilters.length && context.aborted == null do
        requestFilters(i) match
          case f: ClientRequestFilter =>
            f.filter(context)
            i += 1
          case f =>
            val waiting = f.asInstanceOf[AsyncClientRequestFilter].filter(context)
            if waiting.value.exists(_.isSuccess) then i += 1
            else
              val next = i + 1
              after(waiting)(requestStage(next))
              return
      if context.aborted != null then responseStage(context.aborted.nn.status, context.aborted.nn.headers, context.aborted.nn.body)
      else writeStage()

    def writeStage(): Unit =
      val entity = context.entity
      if entity == null then sendStage(None)
      else
        val state = new WriterState(entity.value, entity.tpe, entity.mediaType, context.headers)
        if lastWaiting < 0 then
          writeNow(state, 0)
          sendStage(Some(state))
        else after(writeWaiting(state, 0))(sendStage(Some(state)))

    def sendStage(written: Option[WriterState]): Unit =
      if cancellation != null && cancellation.isCancelled then throw new EngineFailure("cancelled", "before the request was sent")
      if engine.forbidsHeaders then
        context.headers.find((n, _) => Headers.isForbidden(n)).foreach { (n, _) =>
          throw new ProcessingException(s"the header '$n' cannot be set in a browser")
        }
      written.foreach(s => if context.header("Content-Type").isEmpty then context.headers += "Content-Type" -> s.mediaType)
      val call = engine.send(new EngineRequest(context.method, context.uri, context.headers.toVector, written.map(_.body.nn), timeoutMillis, credentials))
      if cancellation != null then cancellation.bind(call)
      call.response.onComplete {
        case Success(r) =>
          try responseStage(r.status, r.headers, r.body)
          catch case NonFatal(e) => fail(e)
        case Failure(e) => fail(e)
      }(using ExecutionContext.parasitic)

    def responseStage(status: Int, headers: Vector[(String, String)], body: String): Unit =
      val response = new ClientResponseContext(status, mutable.ArrayBuffer.from(headers), body)
      def run(from: Int): Unit =
        var i = from
        while i < responseFilters.length do
          responseFilters(i) match
            case f: ClientResponseFilter =>
              f.filter(context, response)
              i += 1
            case f =>
              val waiting = f.asInstanceOf[AsyncClientResponseFilter].filter(context, response)
              if waiting.value.exists(_.isSuccess) then i += 1
              else
                val next = i + 1
                after(waiting)(run(next))
                return
        val result = new Response(response.status, response.headers.toVector, response.body)
        result.client = this
        result.properties = context.properties
        promise.trySuccess(result)
      run(0)

    try requestStage(0)
    catch case NonFatal(e) => fail(e)
    promise.future

  /** Stage 7: the result a caller asked for, by the table of 11.3. */
  private[client] def result(response: Response, tpe: Type): Any =
    if Types.is(tpe, ClientTypes.ResponseSym) then response
    else if response.status < 200 || response.status >= 300 then throw WebApplicationException.of(response)
    else if Types.is(tpe, Types.UnitSym) then ()
    else
      Types.argumentOf(tpe, Types.OptionSym) match
        case Some(inner) => if response.status == 204 || !response.hasEntity then None else Some(response.readEntity(inner))
        case None        => response.readEntity(tpe)

/** The names a browser's program cannot set (MATERIAL W1). */
object Headers:
  private val forbidden = Set(
    "accept-charset", "accept-encoding", "access-control-request-headers", "access-control-request-method", "connection", "content-length",
    "cookie", "cookie2", "date", "dnt", "expect", "host", "keep-alive", "origin", "referer", "set-cookie", "te", "trailer", "transfer-encoding",
    "upgrade", "via"
  )
  def isForbidden(name: String): Boolean =
    val n = name.toLowerCase
    forbidden.contains(n) || n.startsWith("proxy-") || n.startsWith("sec-")

// ---------------------------------------------------------------------------------------------------------------------
// The fluent API (11.2)

/** A target: immutable, every method gives a new one (MATERIAL C3). */
final class WebTarget(val client: Client, val uri: String, val query: Vector[(String, String)]):
  def path(segment: String): WebTarget =
    new WebTarget(client, uri.stripSuffix("/") + "/" + segment.stripPrefix("/"), query)

  def resolveTemplate(name: String, value: Any): WebTarget =
    new WebTarget(client, uri.replace("{" + name + "}", Uris.encode(value.toString)), query)

  def queryParam(name: String, values: Any*): WebTarget =
    new WebTarget(client, uri, query ++ values.flatMap(Convert.toStrings).map(name -> _))

  def address: String =
    if query.isEmpty then uri else uri + "?" + query.map((n, v) => Uris.encode(n) + "=" + Uris.encode(v)).mkString("&")

  def request(accept: String*): InvocationBuilder =
    val b = new InvocationBuilder(client, address)
    if accept.nonEmpty then b.header("Accept", accept.mkString(", "))
    b

  /** A proxy over a trait that carries `@RestClient` (11.3). */
  def proxy[T](using t: TypeToken[T]): T = Proxies.create(this, t)

final class InvocationBuilder(client: Client, uri: String):
  private val headers                            = mutable.ArrayBuffer.empty[(String, String)]
  private val properties                         = mutable.LinkedHashMap.empty[String, Any]
  private var cancel: Cancellation | Null        = null
  private var credentialsMode                    = "same-origin"
  private var timeout                            = client.readTimeoutMillis

  def header(name: String, value: String): InvocationBuilder =
    headers += name -> value
    this

  def property(name: String, value: Any): InvocationBuilder =
    properties(name) = value
    this

  def cancellation(c: Cancellation): InvocationBuilder =
    cancel = c
    this

  /** `omit`, `same-origin` or `include`: what a browser sends of its cookies. No effect elsewhere (11.5). */
  def credentials(mode: String): InvocationBuilder =
    credentialsMode = mode
    this

  def readTimeout(duration: FiniteDuration): InvocationBuilder =
    timeout = duration.toMillis
    this

  /** The answer is merged into this object instead of read into a new one, and the call completes with it (11.6). */
  def mergeInto(target: AnyRef): InvocationBuilder = property(InvocationBuilder.MergeTarget, target)

  private[client] def call(method: String, entity: Entity | Null): Future[Response] =
    client.invoke(new ClientRequestContext(method, uri, mutable.ArrayBuffer.from(headers), entity, properties), cancel, credentialsMode, timeout)

  /** The invoker whose methods return a `Future`: works on every platform. */
  def rx(): RxInvoker = new RxInvoker(client, this)

  // The synchronous invoker (Q-RS17): where the engine can block.
  def get[T](using TypeToken[T]): T                    = client.engine.await(rx().get[T])
  def post[T](entity: Entity)(using TypeToken[T]): T   = client.engine.await(rx().post[T](entity))
  def put[T](entity: Entity)(using TypeToken[T]): T    = client.engine.await(rx().put[T](entity))
  def delete[T](using TypeToken[T]): T                 = client.engine.await(rx().delete[T])

object InvocationBuilder:
  val MergeTarget = "rs0.merge.target"

final class RxInvoker(client: Client, builder: InvocationBuilder):
  def method[T](name: String, entity: Entity | Null)(using t: TypeToken[T]): Future[T] =
    builder.call(name, entity).map(r => client.result(r, t.tpe).asInstanceOf[T])(using ExecutionContext.parasitic)

  def get[T](using TypeToken[T]): Future[T]                  = method[T]("GET", null)
  def post[T](entity: Entity)(using TypeToken[T]): Future[T] = method[T]("POST", entity)
  def put[T](entity: Entity)(using TypeToken[T]): Future[T]  = method[T]("PUT", entity)
  def delete[T](using TypeToken[T]): Future[T]               = method[T]("DELETE", null)
