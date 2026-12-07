package com.anjunar.scalaee.rs.client

import scala.collection.mutable
import scala.concurrent.duration.FiniteDuration
import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.util.control.NonFatal
import scala.util.{Failure, Success}

import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.client.internal.{BuiltIn, ClientTypes, Platform, Proxies}
import com.anjunar.scalaee.rs.client.spi.*
import com.anjunar.scalaee.rs.common.*
import com.anjunar.scalaee.rs.core.{EntityReading, Feature, Response}
import com.anjunar.scalaee.rs.ext.*

// The client (docs/ARCHITECTURE.md 11): the builder, the client with its pipeline, targets and invocations.

final class Registration(val provider: AnyRef, val priority: Int)

/** Builds a client. Nothing is looked up: a program contains what it registers (11.6). */
final class ClientBuilder:
  private val registrations               = mutable.ArrayBuffer.empty[Registration]
  private var timeout: Long               = 0
  private var chosen: ClientEngine | Null = null

  /** A provider, a filter, an interceptor or a [[com.anjunar.scalaee.rs.core.Feature]]; smaller priorities first (request filters, writer
    * interceptors), last for response filters. Jakarta's default is 5000.
    */
  def register(provider: AnyRef, priority: Int = 5000): ClientBuilder =
    provider match
      case f: Feature => f.providers.foreach(p => registrations += new Registration(p, priority))
      case p          => registrations += new Registration(p, priority)
    this

  /** Bounds every call on every engine; a call may set its own. */
  def readTimeout(duration: FiniteDuration): ClientBuilder =
    timeout = duration.toMillis
    this

  /** The engine; by default `fetch` on Scala.js and the JDK's client on the JVM. */
  def engine(engine: ClientEngine): ClientBuilder =
    chosen = engine
    this

  def build(): Client = new Client(if chosen == null then Platform.defaultEngine() else chosen.nn, registrations.toVector, timeout)

object ClientBuilder:
  def newBuilder: ClientBuilder = new ClientBuilder
  def newClient(): Client       = newBuilder.build()

/** A client: its providers in order and its engine. Immutable; targets are made from it. */
final class Client private[client] (val engine: ClientEngine, registrations: Vector[Registration], val readTimeoutMillis: Long) extends EntityReading:
  private def sorted(pick: AnyRef => Boolean, descending: Boolean = false): Array[AnyRef] =
    val found = registrations.filter(r => pick(r.provider)).sortBy(_.priority)
    (if descending then found.reverse else found).map(_.provider).toArray

  private val requestFilters  = sorted(p => p.isInstanceOf[ClientRequestFilter] || p.isInstanceOf[AsyncClientRequestFilter])
  private val responseFilters = sorted(p => p.isInstanceOf[ClientResponseFilter] || p.isInstanceOf[AsyncClientResponseFilter], descending = true)
  private val interceptors    = sorted(p => p.isInstanceOf[WriterInterceptor] || p.isInstanceOf[AsyncWriterInterceptor])
  private val lastWaiting     = interceptors.lastIndexWhere(_.isInstanceOf[AsyncWriterInterceptor])

  private val readers: Vector[MessageBodyReader] = registrations.map(_.provider).collect { case r: MessageBodyReader => r } ++ BuiltIn.readers
  private val writers: Vector[MessageBodyWriter] = registrations.map(_.provider).collect { case w: MessageBodyWriter => w } ++ BuiltIn.writers

  // The chain rule (8.2, RS0 F-RS0-8): a synchronous interceptor before the last waiting one waits inside its own
  // proceed(); a platform that cannot block refuses that here, when the client is built.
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

  def read(tpe: Type, mediaType: String, body: String, properties: collection.Map[String, Any]): Any =
    readers.find(_.isReadable(tpe, mediaType)) match
      case Some(r) => r.readFrom(tpe, mediaType, body, new ReadContext(properties))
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

  /** Stages 1 to 6: completes with the response whatever its status; fails with a `ProcessingException`. */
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
      val aborted = context.aborted
      if aborted != null then responseStage(aborted.status, aborted.headers, aborted.body)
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
      if cancellation != null then cancellation.onCancel(() => call.cancel())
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
        promise.trySuccess(new Response(response.status, response.headers.toVector, response.body).withReading(this, context.properties))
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

// ---------------------------------------------------------------------------------------------------------------------
// The fluent API (11.2)

/** A target: immutable, every method gives a new one (MATERIAL C3). */
final class WebTarget private[client] (val client: Client, val uri: String, val query: Vector[(String, String)]):
  def path(segment: String): WebTarget =
    new WebTarget(client, uri.stripSuffix("/") + "/" + segment.stripPrefix("/"), query)

  /** Replaces `{name}` in the address, the value percent-encoded as a path segment. */
  def resolveTemplate(name: String, value: Any): WebTarget =
    new WebTarget(client, uri.replace("{" + name + "}", Uris.encode(value.toString)), query)

  /** Adds a query parameter: an empty `Option` adds none, a collection one per element. */
  def queryParam(name: String, values: Any*): WebTarget =
    new WebTarget(client, uri, query ++ values.flatMap(Convert.toStrings).map(name -> _))

  private[client] def withQuery(pairs: Vector[(String, String)]): WebTarget = new WebTarget(client, uri, pairs)

  def address: String =
    if query.isEmpty then uri else uri + "?" + query.map((n, v) => Uris.encode(n) + "=" + Uris.encode(v)).mkString("&")

  def request(accept: String*): InvocationBuilder =
    val b = new InvocationBuilder(client, address)
    if accept.nonEmpty then b.header("Accept", accept.mkString(", "))
    b

  /** A proxy over a trait that carries `@RestClient` (11.3); every problem of the trait in one `DeploymentException`. */
  def proxy[T](using t: TypeToken[T]): T = Proxies.create(this, t)

final class InvocationBuilder private[client] (client: Client, uri: String):
  private val headers                     = mutable.ArrayBuffer.empty[(String, String)]
  private val properties                  = mutable.LinkedHashMap.empty[String, Any]
  private var cancel: Cancellation | Null = null
  private var credentialsMode             = "same-origin"
  private var timeout                     = client.readTimeoutMillis

  def header(name: String, value: String): InvocationBuilder =
    headers += name -> value
    this

  def property(name: String, value: Any): InvocationBuilder =
    properties(name) = value
    this

  def cancellation(c: Cancellation): InvocationBuilder =
    cancel = c
    this

  /** `omit`, `same-origin` (the default) or `include`: what a browser sends of its cookies. No effect elsewhere (11.5). */
  def credentials(mode: String): InvocationBuilder =
    credentialsMode = mode
    this

  def readTimeout(duration: FiniteDuration): InvocationBuilder =
    timeout = duration.toMillis
    this

  /** The answer is merged into this object instead of read into a new one, and the call completes with it (11.6). A
    * reader that can merge, the mapper's, honours it.
    */
  def mergeInto(target: AnyRef): InvocationBuilder = property(InvocationBuilder.MergeTarget, target)

  private[client] def call(method: String, entity: Entity | Null): Future[Response] =
    client.invoke(new ClientRequestContext(method, uri, mutable.ArrayBuffer.from(headers), entity, properties), cancel, credentialsMode, timeout)

  /** The invoker whose methods return a `Future`: works on every platform. */
  def rx(): RxInvoker = new RxInvoker(client, this)

  // The synchronous invoker (Q-RS17): where the engine can block; elsewhere an IllegalStateException naming rx().
  def get[T](using TypeToken[T]): T                                = client.engine.await(rx().get[T])
  def post[T](entity: Entity)(using TypeToken[T]): T               = client.engine.await(rx().post[T](entity))
  def put[T](entity: Entity)(using TypeToken[T]): T                = client.engine.await(rx().put[T](entity))
  def delete[T](using TypeToken[T]): T                             = client.engine.await(rx().delete[T])
  def method[T](name: String, entity: Entity | Null)(using TypeToken[T]): T = client.engine.await(rx().method[T](name, entity))

object InvocationBuilder:
  /** The property that names the object an answer is merged into. */
  val MergeTarget = "com.anjunar.scalaee.rs.client.mergeInto"

final class RxInvoker private[client] (client: Client, builder: InvocationBuilder):
  def method[T](name: String, entity: Entity | Null)(using t: TypeToken[T]): Future[T] =
    builder.call(name, entity).map(r => client.result(r, t.tpe).asInstanceOf[T])(using ExecutionContext.parasitic)

  def get[T](using TypeToken[T]): Future[T]                    = method[T]("GET", null)
  def post[T](entity: Entity)(using TypeToken[T]): Future[T]   = method[T]("POST", entity)
  def put[T](entity: Entity)(using TypeToken[T]): Future[T]    = method[T]("PUT", entity)
  def patch[T](entity: Entity)(using TypeToken[T]): Future[T]  = method[T]("PATCH", entity)
  def delete[T](using TypeToken[T]): Future[T]                 = method[T]("DELETE", null)
