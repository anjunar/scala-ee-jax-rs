package com.anjunar.scalaee.rs.client

import scala.collection.mutable
import scala.concurrent.duration.FiniteDuration
import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.util.control.NonFatal
import scala.util.{Failure, Success}

import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.client.internal.{ClientTypes, EventBody, EventFollower, Platform, Proxies}
import com.anjunar.scalaee.rs.client.spi.*
import com.anjunar.scalaee.rs.common.*
import com.anjunar.scalaee.rs.core.*
import com.anjunar.scalaee.rs.ext.*
import com.anjunar.scalaee.rs.sse.EventStream

// The client (docs/ARCHITECTURE.md 11): the builder, the client with its pipeline, targets and invocations.

/** A component as it was registered, with its priority. */
final class Registration(val component: AnyRef, val priority: Int)

/** What a client was configured with (9.2, 11.6): read-only. */
private[client] final class ClientConfiguration(
    val properties: Map[String, Any],
    components: Vector[AnyRef],
    enabled: Vector[Feature]
) extends Configuration:
  def runtimeType: RuntimeType               = RuntimeType.CLIENT
  def property(name: String): Option[Any]    = properties.get(name)
  def classes: Seq[ClassDescriptor[?]]       = Nil
  def instances: Seq[AnyRef]                 = components
  def isEnabled(feature: Feature): Boolean   = enabled.exists(_ eq feature)

/** Builds a client. Nothing is looked up: a program contains what it registers (11.6). Jakarta's `Configurable`: a
  * component registered twice counts once, and a feature's providers count when its `configure` answers `true`.
  */
final class ClientBuilder extends Configurable[ClientBuilder]:
  private val registrations               = mutable.ArrayBuffer.empty[Registration]
  private val components                  = mutable.ArrayBuffer.empty[AnyRef]
  private val features                    = mutable.ArrayBuffer.empty[Feature]
  private val props                       = mutable.LinkedHashMap.empty[String, Any]
  private var timeout: Long               = 0
  private var chosen: ClientEngine | Null = null
  private var connect: Long               = 0
  private var proxyAddress: Option[ProxyAddress] = None
  private var maxResponse: Long           = 0
  private var follow: Boolean             = true

  def configuration: Configuration = new ClientConfiguration(props.toMap, components.toVector, features.toVector)

  /** A property of the client and its calls; null removes it. */
  def property(name: String, value: Any): ClientBuilder =
    if value == null then props.remove(name) else props(name) = value
    this

  /** A provider, a filter, an interceptor or a [[Feature]], with its class's `@Priority`, else 5000: smaller first for
    * request filters and interceptors, last for response filters.
    */
  def register(component: AnyRef): ClientBuilder = add(component, -1)

  def register(component: AnyRef, priority: Int): ClientBuilder = add(component, priority)

  private def add(component: AnyRef, priority: Int): ClientBuilder =
    if !components.exists(_ eq component) then
      components += component
      component match
        case f: Feature =>
          val context = new BuilderContext
          if f.configure(context) then
            features += f
            context.commit()
        case _ =>
          registrations += new Registration(component, if priority >= 0 then priority else EntityProviders.priorityOf(component, Reflection.registry))
    this

  /** What a feature registers with: kept until its `configure` answers `true`. */
  private final class BuilderContext extends FeatureContext:
    private val pending    = mutable.ArrayBuffer.empty[(AnyRef, Int)]
    private val properties = mutable.ArrayBuffer.empty[(String, Any)]

    def configuration: Configuration = ClientBuilder.this.configuration

    def property(name: String, value: Any): FeatureContext =
      properties += name -> value
      this

    def register(component: AnyRef): FeatureContext =
      pending += component -> -1
      this

    def register(component: AnyRef, priority: Int): FeatureContext =
      pending += component -> priority
      this

    def commit(): Unit =
      properties.foreach((n, v) => ClientBuilder.this.property(n, v))
      pending.foreach((c, p) => add(c, p))

  /** Bounds every call on every engine; a call may set its own. */
  def readTimeout(duration: FiniteDuration): ClientBuilder =
    timeout = duration.toMillis
    this

  /** Bounds how long a call waits for its connection (A-RS3). The JDK's engine sets it on its client; `fetch` has no
    * stage of its own for the connection, so there it bounds the time until the response's headers arrive.
    */
  def connectTimeout(duration: FiniteDuration): ClientBuilder =
    connect = duration.toMillis
    this

  /** An HTTP proxy for every call (A-RS3). The JDK's engine takes one; on `fetch` the client is not built, since a
    * browser uses its own settings and Node.js its environment.
    */
  def proxy(host: String, port: Int): ClientBuilder =
    proxyAddress = Some(ProxyAddress(host, port))
    this

  /** A limit on a response's body in bytes (A-RS3): a larger one fails the call with a `ProcessingException`, by its
    * `Content-Length` before it is read, else as soon as it passes the limit; a body read as a stream fails its read
    * there. None by default.
    */
  def maxResponseBytes(bytes: Long): ClientBuilder =
    maxResponse = math.max(0L, bytes)
    this

  /** Whether a call follows a redirect, as it does by default. Every engine drops `Authorization` on the way to another
    * origin and keeps every other header, so a client whose calls carry a token or a tenant in a header of their own says
    * no here. The call then gets the redirect as its response, with its `Location`; a browser does not show it to the
    * program, so there the call fails.
    */
  def followRedirects(follow: Boolean): ClientBuilder =
    this.follow = follow
    this

  /** The engine; by default `fetch` on Scala.js and the JDK's client on the JVM. */
  def engine(engine: ClientEngine): ClientBuilder =
    chosen = engine
    this

  /** The engine [[build]] uses: the one set, else the platform's. The CDI module wraps it (11.7). */
  private[client] def engineOrDefault: ClientEngine = if chosen == null then Platform.defaultEngine() else chosen.nn

  /** The client; a `DeploymentException` with every problem of its providers and settings. A client built on the
    * platform's engine closes it when it is closed; an engine set with [[engine]] is its owner's to close.
    */
  def build(): Client = build(engineOrDefault)

  private[client] def build(engine: ClientEngine): Client =
    new Client(engine, registrations.toVector, timeout, configuration, new ClientSettings(connect, proxyAddress, maxResponse, follow, chosen == null))

object ClientBuilder:
  def newBuilder: ClientBuilder = new ClientBuilder
  def newClient(): Client       = newBuilder.build()

/** What a client was built with beside its providers and its read time-out (A-RS3). */
private[client] final class ClientSettings(
    val connectTimeoutMillis: Long,
    val proxy: Option[ProxyAddress],
    val maxResponseBytes: Long,
    val followRedirects: Boolean,
    val ownsEngine: Boolean
)

private[client] object ClientSettings:
  val Default = new ClientSettings(0, None, 0, true, false)

/** A client: its providers in order and its engine. Immutable; targets are made from it. Every problem of its
  * providers is found when it is built, together.
  */
final class Client private[client] (
    val engine: ClientEngine,
    registrations: Vector[Registration],
    val readTimeoutMillis: Long,
    val configuration: Configuration,
    settings: ClientSettings
) extends AutoCloseable:
  private[client] def this(engine: ClientEngine, registrations: Vector[Registration], readTimeoutMillis: Long, configuration: Configuration) =
    this(engine, registrations, readTimeoutMillis, configuration, ClientSettings.Default)

  @volatile private var closed = false

  /** Closes the client (Jakarta's `Client.close`, A-RS3): a target or a call made after it fails with an
    * `IllegalStateException`, and the platform's engine it was built on is closed with it. Calls under way end as the
    * engine ends them; streams of events are closed (since 1.2). Closing twice does nothing.
    */
  def close(): Unit =
    if !closed then
      closed = true
      followed.synchronized(followed.toVector).foreach(_.close())
      if settings.ownsEngine then engine.close()

  /** The streams of events that are open, which closing the client closes (11.8). */
  private val followed = mutable.LinkedHashSet.empty[AutoCloseable]

  private[client] def follows(stream: AutoCloseable): Unit = followed.synchronized { followed += stream }
  private[client] def unfollows(stream: AutoCloseable): Unit = followed.synchronized { followed -= stream }

  def isClosed: Boolean = closed

  /** The connect time-out in milliseconds, 0 for none (A-RS3). */
  def connectTimeoutMillis: Long = settings.connectTimeoutMillis

  /** The limit on a response's body in bytes, 0 for none (A-RS3). */
  def maxResponseBytes: Long = settings.maxResponseBytes

  /** Whether a call follows a redirect ([[ClientBuilder.followRedirects]]). */
  def followsRedirects: Boolean = settings.followRedirects

  private def ordered(pick: AnyRef => Boolean, descending: Boolean = false): Vector[AnyRef] =
    val found = registrations.filter(r => pick(r.component)).sortBy(_.priority)
    (if descending then found.reverse else found).map(_.component)

  // Each stage's members in two arrays, the synchronous and the waiting form, one of the two set at each place (8.2).
  private val requestOrder   = ordered(p => p.isInstanceOf[ClientRequestFilter] || p.isInstanceOf[AsyncClientRequestFilter])
  private val requestSync    = requestOrder.map { case f: ClientRequestFilter => f; case _ => null }.toArray[ClientRequestFilter | Null]
  private val requestWaiting = requestOrder.map { case _: ClientRequestFilter => null; case f => f.asInstanceOf[AsyncClientRequestFilter] }.toArray[AsyncClientRequestFilter | Null]

  private val responseOrder   = ordered(p => p.isInstanceOf[ClientResponseFilter] || p.isInstanceOf[AsyncClientResponseFilter], descending = true)
  private val responseSync    = responseOrder.map { case f: ClientResponseFilter => f; case _ => null }.toArray[ClientResponseFilter | Null]
  private val responseWaiting = responseOrder.map { case _: ClientResponseFilter => null; case f => f.asInstanceOf[AsyncClientResponseFilter] }.toArray[AsyncClientResponseFilter | Null]

  private val writing = WriterChain.members(ordered(p => p.isInstanceOf[WriterInterceptor] || p.isInstanceOf[AsyncWriterInterceptor]))
  private val reading = ordered(_.isInstanceOf[ReaderInterceptor]).map(_.asInstanceOf[ReaderInterceptor]).toArray

  private val problems  = mutable.ArrayBuffer.empty[String]
  private val providers = EntityProviders(registrations.map(r => r.component -> r.priority), Reflection.registry, problems += _)

  /** The parameter converters by priority: a proxy's parameter becomes text through them first (A-RS3). */
  private val converters = ordered(_.isInstanceOf[ParamConverterProvider]).map(_.asInstanceOf[ParamConverterProvider])

  /** How a proxy's parameter of this type becomes the strings it is sent as (11.3, 7.2's inverse; A-RS3): through the
    * converter of a registered `ParamConverterProvider`, else as a built-in type or a described enum's case is
    * written; alone, or in `Option`, `Seq`, `List`, `Vector`, `Set`, `java.util.Optional`, `java.util.List`,
    * `java.util.Set` or `java.util.Collection`. `None` where nothing converts it.
    */
  private[client] def stringsOf(tpe: Type, annotations: Seq[Annotation]): Option[Any => Seq[String]] =
    def single(t: Type): Option[Any => String] =
      converters.iterator.map(_.getConverter(t, annotations)).collectFirst { case Some(c) => c.asInstanceOf[ParamConverter[Any]] } match
        case Some(c) => Some(v => c.toString(v))
        case None    => if ClientTypes.textual(t) then Some(v => String.valueOf(v)) else None
    def each(inner: Type)(items: Any => Iterator[Any]): Option[Any => Seq[String]] =
      single(inner).map(s => (v: Any) => if v == null then Nil else items(v).filter(_ != null).map(s).toSeq)
    ClientTypes.container(tpe) match
      case Some((inner, items)) => each(inner)(items)
      case None                 => single(tpe).map(s => (v: Any) => if v == null then Nil else Seq(s(v)))

  // The chain rule (8.2, RS0 F-RS0-8): a synchronous interceptor before the last waiting one waits inside its own
  // proceed(); a platform that cannot block refuses that here, when the client is built.
  locally {
    if settings.proxy.isDefined && !engine.proxies then
      problems += s"the engine '${engine.name}' takes no proxy: a browser uses its own settings, Node.js its environment"
    if !engine.canBlock then
      for i <- 0 until writing.lastWaiting if writing.sync(i) != null do
        problems += s"the writer interceptor ${writing.sync(i).nn.getClass.getSimpleName} is synchronous and comes before ${writing.waiting(writing.lastWaiting).nn.getClass.getSimpleName}, which waits: this platform cannot wait inside proceed()"
    if problems.nonEmpty then throw new DeploymentException(problems.toVector)
  }

  def target(uri: String): WebTarget =
    if closed then throw new IllegalStateException("the client is closed")
    new WebTarget(this, uri, Vector.empty)

  /** A target at a URI (Jakarta's `target(URI)`), as its string. Since 1.1. */
  def target(uri: java.net.URI): WebTarget = target(uri.toString)

  /** A target at a link's URI (Jakarta's `target(Link)`, A-RS3). */
  def target(link: Link): WebTarget = target(link.uri.toString)

  /** A call along a link: to its URI, accepting its `type` where it names one (Jakarta's `invocation(Link)`, A-RS3). */
  def invocation(link: Link): InvocationBuilder = target(link).request(link.mediaType.toSeq*)

  /** Whether a registered or built-in reader may read the type in the media type. */
  def canRead(tpe: Type, mediaType: MediaType): Boolean = providers.reader(tpe, Nil, mediaType) != null

  /** Whether a registered or built-in writer may write the type in the media type. */
  def canWrite(tpe: Type, mediaType: MediaType): Boolean = providers.writer(tpe, Nil, mediaType) != null

  private val noReader: (Type, MediaType) => Throwable = (t, m) => new ProcessingException(s"no reader for ${t.show} and '${m.render}'")
  private val noWriter: (Type, MediaType) => Throwable = (t, m) => new ProcessingException(s"no writer for ${t.show} and '${m.render}'")

  /** Stage 6 (11.4): a received body read through the reader interceptors and a reader, with the call's properties;
    * again at each `readEntity`.
    */
  private final class CallReading(properties: mutable.Map[String, Any]) extends EntityReading:
    def read(response: Response, tpe: Type, annotations: Seq[Annotation]): Any =
      val body      = response.bytes
      val mediaType = response.mediaType.getOrElse(MediaType.APPLICATION_OCTET_STREAM_TYPE)
      val streamed  = response.stream
      val input     = if streamed != null then streamed.nn else new BodyInput(if body == null then Array.emptyByteArray else body.nn)
      new ReaderChain(reading, providers, tpe, annotations, mediaType, response.stringHeaders, input, properties, noReader).read()

  /** An event's data (11.8): text as it came, anything else JSON, read as an answer's body is. */
  private[client] def eventData(data: Array[Byte], tpe: Type, annotations: Seq[Annotation], headers: MultivaluedMap[String, String], properties: mutable.Map[String, Any]): Any =
    if Types.is(tpe, Types.StringSym) then Text.decode(data)
    else new ReaderChain(reading, providers, tpe, annotations, MediaType.APPLICATION_JSON_TYPE, headers, new BodyInput(data), properties, noReader).read()

  // --- A call (11.4)

  /** Stages 1 to 5: completes with the response whatever its status; fails with a `ProcessingException`. */
  private[client] def invoke(
      context: ClientRequestContext,
      cancellation: Cancellation | Null,
      credentials: String,
      timeoutMillis: Long,
      streamResponse: Boolean = false,
      events: EventBody | Null = null
  ): Future[Response] =
    val promise = Promise[Response]()

    def fail(e: Throwable): Unit = promise.tryFailure(e match
      case f: EngineFailure =>
        f.kind match
          case "cancelled"       => new CancelledException("the call was cancelled")
          case "timeout"         => new CallTimeoutException(s"no response within $timeoutMillis ms")
          case "connect-timeout" => new CallTimeoutException(s"no connection within ${settings.connectTimeoutMillis} ms")
          case "too-large"       => new ProcessingException(s"the response's body passes the limit of ${settings.maxResponseBytes} bytes", f)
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
      while i < requestSync.length && context.aborted == null do
        val f = requestSync(i)
        if f != null then
          f.filter(context)
          i += 1
        else
          val waiting = requestWaiting(i).nn.filter(context)
          if waiting.value.exists(_.isSuccess) then i += 1
          else
            val next = i + 1
            after(waiting)(requestStage(next))
            return
      val aborted = context.aborted
      if aborted != null then abortedStage(aborted.nn) else writeStage()

    /** A response made by `abortWith`: its entity written by the writers, so that it reads like a received one (11.4). */
    def abortedStage(aborted: Response): Unit =
      val headers = aborted.stringHeaders
      aborted.entity match
        case None => responseStage(aborted.status, headers, Array.emptyByteArray)
        case Some(value) =>
          val mediaType = aborted.mediaType.getOrElse(MediaType.APPLICATION_OCTET_STREAM_TYPE)
          val tpe       = providers.writtenType(value, aborted.entityType.orNull)
          val writer    = providers.writer(tpe, aborted.entityAnnotations, mediaType)
          if writer == null then throw noWriter(tpe, mediaType)
          val out = new BodyOutput()
          writer.asInstanceOf[MessageBodyWriter[Any]].writeTo(value, tpe, aborted.entityAnnotations, mediaType, headers, out)
          responseStage(aborted.status, headers, out.bytes)

    def writeStage(): Unit =
      val entity = context.entity
      if entity == null then sendStage(null)
      else if engine.streams && writing.sync.isEmpty && entity.nn.value.isInstanceOf[java.io.InputStream] then
        // An InputStream sent as the engine reads it, where no writer interceptor has to see it (A-RS3).
        val e = entity.nn
        if !context.headers.containsKey("Content-Type") then context.headers.putSingle("Content-Type", e.mediaType.render)
        sendStage(null, e.value.asInstanceOf[java.io.InputStream])
      else
        val e   = entity.nn
        val tpe = providers.writtenType(e.value, e.tpe)
        if !context.headers.containsKey("Content-Type") then context.headers.putSingle("Content-Type", e.mediaType.render)
        val out = new BodyOutput()
        val chain = new WriterChain(
          writing.sync, writing.waiting, writing.lastWaiting, providers, e.value, tpe, e.annotations, e.mediaType, context.headers, out,
          context.properties, noWriter, f => engine.await(f)
        )
        def written(): Unit =
          if chain.mediaType != e.mediaType then context.headers.putSingle("Content-Type", chain.mediaType.render)
          sendStage(out)
        if writing.lastWaiting < 0 then
          chain.write()
          written()
        else after(chain.writeWaiting())(written())

    def sendStage(body: BodyOutput | Null, stream: java.io.InputStream | Null = null): Unit =
      if cancellation != null && cancellation.isCancelled then throw new EngineFailure("cancelled", "before the request was sent")
      if engine.forbidsHeaders then
        context.headers.keys.find(Headers.isForbidden).foreach { n =>
          throw new ProcessingException(s"the header '$n' cannot be set in a browser")
        }
      val bytes = if body == null then None else Some(body.nn.bytes)
      val request = new EngineRequest(
        context.method, context.uri, context.headers.pairs.toVector, bytes, timeoutMillis, credentials, stream, streamResponse && engine.streams,
        settings.connectTimeoutMillis, settings.proxy, settings.maxResponseBytes, settings.followRedirects
      )
      val call = if events == null then engine.send(request) else engine.follow(request, events)
      if cancellation != null then cancellation.onCancel(() => call.cancel())
      call.response.onComplete {
        case Success(r) =>
          def received(body: Array[Byte]): Unit =
            try responseStage(r.status, MultivaluedMap.headers(r.headers), body, r.stream)
            catch case NonFatal(e) => fail(e)
          if events == null then received(r.body) else events.answered(r, received, fail)
        case Failure(e) => fail(e)
      }(using ExecutionContext.parasitic)

    def responseStage(status: Int, headers: MultivaluedMap[String, String], body: Array[Byte], streamed: java.io.InputStream | Null = null): Unit =
      val input: java.io.InputStream = if streamed != null then streamed.nn else new BodyInput(body)
      val response = new ClientResponseContext(status, headers, input)
      def run(from: Int): Unit =
        var i = from
        while i < responseSync.length do
          val f = responseSync(i)
          if f != null then
            f.filter(context, response)
            i += 1
          else
            val waiting = responseWaiting(i).nn.filter(context, response)
            if waiting.value.exists(_.isSuccess) then i += 1
            else
              val next = i + 1
              after(waiting)(run(next))
              return
        val heads = response.headers.pairs.map((n, v) => n.toLowerCase -> v).toVector
        if streamed != null && (response.entityStream eq input) then
          // A body asked for as a stream, which no filter replaced: read once, as it arrives (A-RS3).
          promise.trySuccess(Response.receivedStream(response.status, heads, input, new CallReading(context.properties)))
        else
          // The body as the filters left it: the one received where none read or replaced it.
          val kept =
            if streamed == null && (response.entityStream eq input) && input.available() == body.length then body
            else Streams.readBytes(response.entityStream)
          promise.trySuccess(Response.received(response.status, heads, kept, new CallReading(context.properties)))
      run(0)

    if closed then promise.tryFailure(new IllegalStateException("the client is closed"))
    else
      try requestStage(0)
      catch case NonFatal(e) => fail(e)
    promise.future

  /** Stage 7: the result a caller asked for, by the table of 11.3, read with the annotations of the method that asked. */
  private[client] def result(response: Response, tpe: Type, annotations: Seq[Annotation]): Any =
    if Types.is(tpe, ClientTypes.ResponseSym) then response
    else if response.status < 200 || response.status >= 300 then throw WebApplicationException.of(response)
    else if Types.is(tpe, Types.UnitSym) then ()
    else
      Types.argumentOf(tpe, Types.OptionSym) match
        case Some(inner) => if response.status == 204 || !response.hasEntity then None else Some(response.readEntity(inner, annotations))
        case None        => response.readEntity(tpe, annotations)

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

  /** The calls of a service's trait on this target, each one's result a `Future` (since 1.1, A-RS10; 11.3): the trait
    * carries `@Path`, needs no `@RestClient`, and its methods may be written without `Future`. Every problem of the trait
    * in one `DeploymentException`.
    */
  def calls[C](using t: TypeToken[C]): DeferredCalls[C] = DeferredCalls.of(this, t)

final class InvocationBuilder private[client] (client: Client, uri: String):
  private val headers                     = MultivaluedMap.headers()
  private val properties                  = mutable.LinkedHashMap.empty[String, Any]
  private var cancel: Cancellation | Null = null
  private var credentialsMode             = "same-origin"
  private var timeout                     = client.readTimeoutMillis

  def header(name: String, value: String): InvocationBuilder =
    headers.add(name, value)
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
    * reader interceptor that can merge, the mapper's, honours it.
    */
  def mergeInto(target: AnyRef): InvocationBuilder = property(InvocationBuilder.MergeTarget, target)

  private[client] def call(method: String, entity: Entity | Null): Future[Response] =
    val context = new ClientRequestContext(method, uri, headers.copy(), entity, mutable.LinkedHashMap.from(properties))
    client.invoke(context, cancel, credentialsMode, timeout)

  /** The call and its result as `tpe`, read with the annotations of the method that asked (11.3). */
  private[client] def callFor(method: String, entity: Entity | Null, tpe: Type, annotations: Seq[Annotation]): Future[Any] =
    val context = new ClientRequestContext(method, uri, headers.copy(), entity, mutable.LinkedHashMap.from(properties))
    // A result typed InputStream is given as the body arrives, where the engine streams (A-RS3).
    val streamed = Types.is(tpe, Types.InputStreamSym)
    client.invoke(context, cancel, credentialsMode, timeout, streamed).map(r => client.result(r, tpe, annotations))(using ExecutionContext.parasitic)

  /** The events of a method's stream (11.8): each opening is a call of its own, made again when its connection is lost. */
  private[client] def eventsFor(method: String, entity: Entity | Null, tpe: Type, annotations: Seq[Annotation]): EventStream[Any] =
    if !headers.containsKey("Accept") then headers.putSingle("Accept", MediaType.SERVER_SENT_EVENTS)
    val sent     = headers.copy()
    val kept   = properties.toVector
    val stop     = cancel
    val mode     = credentialsMode
    val patience = timeout
    reader =>
      val open = new EventFollower(client, reader, tpe, annotations, (last, body, cancellation) =>
        val h = sent.copy()
        last.foreach(id => h.putSingle("Last-Event-ID", id))
        val context = new ClientRequestContext(method, uri, h, entity, mutable.LinkedHashMap.from(kept))
        client.invoke(context, cancellation, mode, patience, false, body) -> context.properties
      )
      if stop != null then stop.onCancel(() => open.close())
      open.start()
      open

  /** The server-sent events of the address, asked for with `GET` (since 1.2, 11.8): the data as text for a `String`, else
    * JSON read as `T`. Nothing is sent before the stream is opened.
    */
  def events[T](using t: TypeToken[T]): EventStream[T] = eventsFor("GET", null, t.tpe, Nil).asInstanceOf[EventStream[T]]

  /** The invoker whose methods return a `Future`: works on every platform. */
  def rx(): RxInvoker = new RxInvoker(this)

  // The synchronous invoker (Q-RS17): where the engine can block; elsewhere an IllegalStateException naming rx().
  def get[T](using TypeToken[T]): T                                         = client.engine.await(rx().get[T])
  def post[T](entity: Entity)(using TypeToken[T]): T                        = client.engine.await(rx().post[T](entity))
  def put[T](entity: Entity)(using TypeToken[T]): T                         = client.engine.await(rx().put[T](entity))
  def delete[T](using TypeToken[T]): T                                      = client.engine.await(rx().delete[T])
  def method[T](name: String, entity: Entity | Null)(using TypeToken[T]): T = client.engine.await(rx().method[T](name, entity))

object InvocationBuilder:
  /** The property that names the object an answer is merged into. */
  val MergeTarget = "com.anjunar.scalaee.rs.client.mergeInto"

final class RxInvoker private[client] (builder: InvocationBuilder):
  def method[T](name: String, entity: Entity | Null)(using t: TypeToken[T]): Future[T] =
    builder.callFor(name, entity, t.tpe, Nil).asInstanceOf[Future[T]]

  def get[T](using TypeToken[T]): Future[T]                   = method[T]("GET", null)
  def post[T](entity: Entity)(using TypeToken[T]): Future[T]  = method[T]("POST", entity)
  def put[T](entity: Entity)(using TypeToken[T]): Future[T]   = method[T]("PUT", entity)
  def patch[T](entity: Entity)(using TypeToken[T]): Future[T] = method[T]("PATCH", entity)
  def delete[T](using TypeToken[T]): Future[T]                = method[T]("DELETE", null)
