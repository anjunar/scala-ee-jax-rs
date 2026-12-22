package com.anjunar.scalaee.rs.runtime.internal

import java.io.{InputStream, OutputStream}
import java.net.URI

import scala.annotation.switch
import scala.collection.immutable.ArraySeq
import scala.collection.mutable
import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.util.{Failure, Success, Try}
import scala.util.control.NonFatal

import com.anjunar.scalaee.reflection.{Annotation, Constructor, Method, Property, Type}
import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.common.{BodyInput, BuiltIns, Candidates, EventPreparation, ReaderChain, Streams, Text, WriterChain, Types => Shared}
import com.anjunar.scalaee.rs.container.*
import com.anjunar.scalaee.rs.core.*
import com.anjunar.scalaee.rs.ext.{AsyncParameterBinder, ExceptionMapper, ParameterBinder, ParameterValidator, Providers}
import com.anjunar.scalaee.rs.model.*
import com.anjunar.scalaee.rs.runtime.spi.*
import com.anjunar.scalaee.rs.sse.EventStream

// The pipeline of docs/ARCHITECTURE.md 7.1: the pre-matching filters (stage 1), matching (2), the bound request filters
// (3), the resource instance (4), the parameters with the entity through the reader interceptors and a reader (5),
// their object validation where a validator checks them (6), the call (7), the result as a response (8), the response
// filters (9), the writer interceptors and a writer (10), completion (11); an exception at any stage is answered by
// 7.6, its response passing stages 9 and 10 once. The stages follow each other in one method, each entered when the
// call is at it (C38); a stage whose future is not complete records where the call is, the member or the parameter,
// and ends the turn, and the floor's `execute` enters the same method there in a later turn (8.1). What may wait (8.2):
// the body; a request filter, a parameter's converter, binder or body reader, a response filter and a writer
// interceptor that is one of the counterparts that wait; a result that is a `Future`; an `AsyncResponse`. What a
// method's plan has is decided at deployment (5.5): each member in the array of its form, so that a request tests no
// member's type, and a plan whose parameters do not wait binds them as RS1 did.

/** How one argument comes from the request (7.2), chosen at deployment. One that waits (8.2) gives its `Future`
  * through `bindLater`, and its outcome is taken in the request's later turn through `resumed`.
  */
abstract class Binder(val waits: Boolean = false):
  def bind(call: Call): Any

  def bindLater(call: Call): Future[Any] = Future.successful(bind(call))

  def resumed(outcome: Try[Any], call: Call): Any = outcome.get

/** Where a converted string comes from. */
object Source:
  final val Path   = 0
  final val Query  = 1
  final val Header = 2
  final val Cookie = 3
  final val Matrix = 4
  final val Form   = 5

/** A converted string, or several (7.2). `name` is in lower case for a header. A value that does not convert is 404 for
  * a path, query or matrix parameter and 400 for the others; a required value that is absent is 400; both with the
  * parameter's name. A `WebApplicationException` of a converter is answered as it is.
  */
final class Converted(kind: Int, name: String, conversion: Conversion, encoded: Boolean, default: String | Null, label: String) extends Binder(conversion.waits):
  private val notFound = kind == Source.Path || kind == Source.Query || kind == Source.Matrix
  private val lastOnly = kind == Source.Path && !conversion.isMany

  private def strings(call: Call): Seq[String] =
    var values = call.values(kind, name, !encoded)
    if values.isEmpty && default != null then values = default.nn :: Nil
    // A variable that occurs twice in the templates: the method's value, the last one.
    if lastOnly && values.lengthCompare(1) > 0 then values = values.last :: Nil
    values

  def bind(call: Call): Any =
    val value =
      try conversion.convert(strings(call))
      catch case NonFatal(e) => throw failure(e, call)
    required(value, call)

  override def bindLater(call: Call): Future[Any] = conversion.convertLater(strings(call))

  override def resumed(outcome: Try[Any], call: Call): Any = outcome match
    case Success(v) => required(v, call)
    case Failure(e) => throw failure(e, call)

  private def failure(e: Throwable, call: Call): Throwable = e match
    case w: WebApplicationException => w
    case _                          => call.own(if notFound then 404 else 400, s"$label: ${e.getMessage}")

  private def required(value: Any, call: Call): Any =
    if value == null then throw call.own(400, s"$label is required, and the request has none")
    value

/** `@CookieParam` of type `Cookie` or `Option[Cookie]`. */
final class CookieValue(name: String, optional: Boolean, label: String) extends Binder:
  def bind(call: Call): Any =
    val c = call.cookies.get(name)
    if optional then c else c.getOrElse(throw call.own(400, s"$label is required, and the request has none"))

/** `@BeanParam` (7.2): the primary constructor with its parameters bound, then the `var` members that carry an
  * annotation.
  */
final class BeanValue(constructor: Constructor[Any], arguments: Array[Binder], members: Array[Property[Any, Any]], memberBinders: Array[Binder]) extends Binder:
  def bind(call: Call): Any =
    val bean = constructor.newInstance(ArraySeq.unsafeWrapArray(Binders.all(arguments, call))*)
    var i    = 0
    while i < members.length do
      members(i).set(bean, memberBinders(i).bind(call))
      i += 1
    bean

/** `@Context` (7.2), by the parameter's type, in the order of `Types.contextTypes`. */
final class ContextValue(kind: Int) extends Binder:
  def bind(call: Call): Any = (kind: @switch) match
    case 0 => call.uriInfo
    case 1 => call.httpHeaders
    case 2 => call.request
    case 3 => call.securityContext
    case 4 => call.plan.nn.info
    case 5 => call.dispatcher.configuration
    case 6 => call.dispatcher.application
    case _ => call.dispatcher.providersView

/** The entity, through the reader interceptors and a reader (7.3); its readers' candidates found at deployment. It
  * waits where one of them is a reader that waits (8.2).
  */
final class EntityValue(tpe: Type, annotations: Seq[Annotation], readers: Candidates) extends Binder(readers.waits):
  def bind(call: Call): Any = call.readEntity(tpe, annotations, readers)

  override def bindLater(call: Call): Future[Any] = call.readEntityLater(tpe, annotations, readers)

  override def resumed(outcome: Try[Any], call: Call): Any = outcome match
    case Success(v)                          => v
    case Failure(e)                          => throw call.unread(e, tpe)

/** A parameter binder's value (10.7); its exception is answered as one the method threw (7.6). */
final class BoundValue(binder: ParameterBinder[Any], parameter: ResourceParameter) extends Binder:
  def bind(call: Call): Any = binder.bind(new BindingView(call, parameter))

/** A value of a parameter binder that waits (8.2). */
final class WaitingBound(binder: AsyncParameterBinder[Any], parameter: ResourceParameter) extends Binder(true):
  def bind(call: Call): Any = throw new IllegalStateException(s"the parameter '${parameter.name}' waits, and is bound without waiting")

  override def bindLater(call: Call): Future[Any] = binder.bind(new BindingView(call, parameter))

/** `@Suspended AsyncResponse` (7.5): the request's, made when it is bound. */
object SuspendedValue extends Binder:
  def bind(call: Call): Any = call.suspendResponse()

/** A parameter that deployment could not plan; deployment failed with its problem, so no request reaches it. */
final class Unplanned(why: String) extends Binder:
  def bind(call: Call): Any = throw new IllegalStateException(why)

object Binders:
  def all(binders: Array[Binder], call: Call): Array[Any] =
    if binders.length == 0 then Call.NoArgs
    else
      val out = new Array[Any](binders.length)
      var i   = 0
      while i < binders.length do
        out(i) = binders(i).bind(call)
        i += 1
      out

/** Stage 6 (7.1, 12.5): one parameter of a method and the validators that check its value. */
final class ArgumentCheck(val index: Int, val method: ResourceMethod, val parameter: ResourceParameter, val validators: Array[ParameterValidator]):
  def check(args: Array[Any]): Unit =
    val value = args(index)
    var i     = 0
    while i < validators.length do
      validators(i).validate(value, method, parameter)
      i += 1

object ArgumentCheck:
  def all(checks: Array[ArgumentCheck], args: Array[Any]): Unit =
    var i = 0
    while i < checks.length do
      checks(i).check(args)
      i += 1

/** What a resource method's result is, as the plan holds it (7.5). */
object Results:
  final val Empty    = 0
  final val Entity   = 1
  final val Optional = 2
  final val Response = 3
  final val Events   = 4

/** A media type a response is given, parsed once, with the text it is sent as. */
final class ChosenType(val text: String, val tpe: MediaType, val rendered: String)

/** A resource method's plan (5.5): how its instance is made, how each argument is bound, how it is called, what its
  * result becomes and how it is written, its filters and interceptors, and which of its stages may wait.
  */
final class MethodPlan(
    val method: ResourceMethod,
    val info: ResourceInfo,
    /** Null where the instance factory makes the instances. */
    val constructor: Constructor[Any] | Null,
    val constructorBinders: Array[Binder],
    val binders: Array[Binder],
    /** Null for Reflection's dispatcher. */
    val caller: Caller | Null,
    val target: Method[Any],
    val needsBody: Boolean,
    val later: Boolean,
    val result: Int,
    /** The type an entity result is written as (7.5); null for a `Response`, `Unit` or nothing. */
    val entityType: Type | Null,
    /** The writers of `entityType`, found at deployment; null where the value's class decides (7.3). */
    val entityWriters: Candidates | Null,
    /** The method's annotations, which its entity's writer is given (7.3). */
    val annotations: Seq[Annotation],
    /** Whether the method or its class names `@Produces`, so that matching chose the response's type (3.8). */
    val hasProduces: Boolean,
    val providers: MethodProviders,
    /** Whether a parameter waits (8.2): then stage 5 binds them one by one, each one that waits ending the turn. */
    val paramsWait: Boolean = false,
    /** Whether the method takes a `@Suspended AsyncResponse` (7.5). */
    val suspends: Boolean = false,
    /** Whether its `InputStream` entity reads the body as the client sends it (8.5). */
    val streams: Boolean = false,
    /** The stages of this plan that may wait, for the deployment report (9.4). */
    val waits: Seq[String] = Nil,
    /** Stage 6 (12.5): the checks of its arguments; null where nothing checks them. */
    val checks: Array[ArgumentCheck] | Null = null,
    /** What is done before an event of a stream is written (8.6, 12.4). */
    val eventPreparations: Array[EventPreparation] = MethodPlan.NoPreparations
):
  /** The last type matching chose for a response: a request parses `Accept`'s choice once per change. */
  private var lastType: ChosenType = new ChosenType("", MediaType.WILDCARD_TYPE, "")

  /** The type matching chose, with `charset=UTF-8` for a text type (C60). */
  def chosen(text: String): ChosenType =
    val last = lastType
    if last.text == text then last
    else
      val t = Call.withCharset(MediaType.parse(text))
      val c = new ChosenType(text, t, t.render)
      lastType = c
      c

  def construct(call: Call): Any =
    val c = constructor
    if c == null then throw new IllegalStateException(s"the instance factory gave no instance of ${method.resource.descriptor.name}")
    c.newInstance(ArraySeq.unsafeWrapArray(Binders.all(constructorBinders, call))*)

  /** The instance outside a request (10.7, the invoker): by its constructor, where that takes no parameter. */
  def constructOutside(): Any =
    val c = constructor
    if c == null then throw new IllegalStateException(s"the instance factory gave no instance of ${method.resource.descriptor.name}")
    if constructorBinders.length > 0 then
      throw new IllegalStateException(s"the constructor of ${method.resource.descriptor.name} takes parameters from a request; outside one it cannot be called")
    c.newInstance()

  def invoke(instance: Any, args: Array[Any]): Any =
    val c = caller
    if c != null then c.call(instance, args) else target.invoke(instance, ArraySeq.unsafeWrapArray(args)*)

object MethodPlan:
  val NoPreparations: Array[EventPreparation] = new Array[EventPreparation](0)

/** What one deployment dispatches with. `responseBuffer` is the threshold past which a response body is committed and
  * streamed (8.5); `eventBuffer` how many events may wait for a client, and `eventSilence` how long its stream is silent
  * at most, in milliseconds (8.6).
  */
final class Dispatcher(
    val tree: Tree,
    val configuration: Configuration,
    val application: Application,
    val factory: InstanceFactory,
    val providers: ServerProviders,
    val responseBuffer: Int = Dispatcher.DefaultResponseBuffer,
    val maxFormFields: Int = Dispatcher.DefaultFormFields,
    val eventBuffer: Int = Dispatcher.DefaultEventBuffer,
    val eventSilence: Int = Dispatcher.DefaultEventSilence
):
  val providersView: Providers = new ProvidersView(providers)

  /** The streams of events that are open (8.6). */
  val streams: OpenStreams = new OpenStreams

  def handle(exchange: RestExchange): Unit = new Call(this, exchange).start()

  /** No reader takes the entity: 415 (7.3). */
  val noReader: (Type, MediaType) => Throwable = (_, _) => new NotSupportedException()

  /** The `block` of a writer chain in which nothing waits: never called. */
  val noBlocking: Future[Unit] => Unit = _ => throw new IllegalStateException("a writer chain without a member that waits does not block")

object Dispatcher:
  /** Jersey's buffer for `Content-Length` (`jersey.config.contentLength.buffer`): 8 KiB. */
  final val DefaultResponseBuffer = 8192
  /** The servlet container's `maxParameters`. */
  final val DefaultFormFields     = 1000
  final val DefaultEventBuffer    = 1024
  /** Below the time after which proxies close a silent connection, a minute with nginx. */
  final val DefaultEventSilence   = 15000

object Stage:
  final val PreMatch   = 0
  final val Match      = 1
  final val Filters    = 2
  final val Instance   = 4
  final val Params     = 5
  final val Invoke     = 7
  final val Later      = 8
  final val Suspended  = 9
  final val Result     = 10
  final val Responding = 11
  final val Writing    = 12
  final val Streaming  = 13
  final val Done       = 14

/** What a call keeps while one of its stages waits (8.2), and what only a call that waits or streams needs: made the
  * first time it is needed, so that a request that waits for nothing allocates none of it, and its call is no larger
  * than one of a runtime without the counterparts (B-RS4).
  */
final class WaitState:
  /** What the call waits for, where a stage ended its turn; taken in the later turn. */
  var pending: Future[Any] | Null = null
  /** The member or parameter of the stage that waits, where it goes on. */
  var position: Int = 0
  /** The response and its providers, where stage 9 or 10 waits. */
  var out: Outgoing | Null                 = null
  var outProviders: MethodProviders | Null = null
  /** The writer chain where it waits, and the type it began with. */
  var chain: WriterChain | Null   = null
  var chainType: MediaType | Null = null
  /** The method's `AsyncResponse` (7.5), and the exception no mapper answered, for its completion callbacks. */
  var async: SuspendedResponse | Null = null
  var unmapped: Throwable | Null      = null
  /** The floor's stream, where the response was committed (8.5). */
  var floor: OutputStream | Null = null

/** One request on its way through the stages (8.4: one object, carried from stage to stage, no thread-local). */
final class Call(val dispatcher: Dispatcher, val exchange: RestExchange) extends RequestContextTypes:
  var stage: Int              = Stage.PreMatch
  var outcome: Outcome | Null = null
  var plan: MethodPlan | Null = null
  var instance: Any           = null

  /** The request's method and URI, which a pre-matching filter may change (7.1, stage 1). */
  var method: String           = exchange.method
  var rawPath: String          = exchange.rawPath
  var rawQuery: Option[String] = exchange.rawQuery

  // RS6 (B-RS7's profile): asked for only by UriInfo, links, a relative location and a pre-matching filter, so not
  // parsed for a request that needs none of them.
  private var base: URI | Null = null

  def baseUri: URI =
    if base == null then base = exchange.baseUri
    base.nn

  def baseUri_=(uri: URI): Unit = base = uri

  /** `Vary` from `Request.selectVariant`, given to the response (7.7). */
  var vary: String | Null = null

  /** The body as it arrived, whole (8.5); the bytes of a stream a filter set where form parameters read it. */
  var body: Array[Byte] = Call.NoBody

  private var lease: Lease | Null         = null
  private var args: Array[Any]            = Call.NoArgs
  private var result: Any                 = null
  /** What the call keeps while a stage waits; null until one does (8.2, B-RS4). */
  private var waitState: WaitState | Null = null
  /** 0: not asked for, 1: arriving, 2: in `body`. */
  private var bodyState: Int              = 0
  /** The response was sent whole, or committed (8.5). */
  private var sent: Boolean               = false
  /** An exception is being answered (7.6): another one is not answered again. */
  private var answering: Boolean          = false
  /** The exception the runtime made for a parameter or a malformed header: its message is the body (7.2, C76). */
  private var ownError: Throwable | Null  = null

  private def state: WaitState =
    if waitState == null then waitState = new WaitState
    waitState.nn

  // ---------------------------------------------------------------------------------------------------------------
  // The stages

  /** The first turn: the instance factory sees the request's context types (12.3), then the stages run. */
  def start(): Unit =
    try
      dispatcher.factory.entered(this)
      pipeline()
    catch case NonFatal(e) => failed(e)

  /** Runs the stages from where the call is until it waits or is done; an exception becomes its response (7.6). */
  def run(): Unit =
    try pipeline()
    catch case NonFatal(e) => failed(e)

  private def pipeline(): Unit =
    if stage >= Stage.Responding then
      if stage < Stage.Streaming then
        val s = waitState.nn
        respondOn(s.out.nn, s.outProviders.nn)
      return
    val d = dispatcher
    if stage == Stage.PreMatch then
      val pre = d.providers.preMatching
      if pre.length > 0 then
        if d.providers.preMatchingRead && !bodyReady() then return
        if !filterRequest(pre, d.providers.preMatchingWaiting, preMatching = true) then return
      stage = Stage.Match
    if stage == Stage.Match then
      val o = d.tree(MatchRequest(method, rawPath, header("accept"), header("content-type")))
      outcome = o
      if o.chosen == null then return unmatched(o)
      plan = o.chosen.nn.spec.payload.asInstanceOf[MethodPlan]
      stage = Stage.Filters
    val p = plan.nn
    if stage == Stage.Filters then
      val filters = p.providers.requestFilters
      if filters.length > 0 then
        if p.providers.requestFiltersRead && !bodyReady() then return
        if !filterRequest(filters, p.providers.waitingRequestFilters, preMatching = false) then return
      stage = Stage.Instance
    if stage == Stage.Instance then
      // The body for the entity and form parameters: after the filters, unless one that reads it had it read (A-RS1).
      if p.needsBody && !bodyReady() then return
      val l = d.factory.lease(p.method)
      if l != null then
        lease = l
        instance = l.instance
      else instance = p.construct(this)
      stage = Stage.Params
    if stage == Stage.Params then
      if !p.paramsWait then args = Binders.all(p.binders, this)
      else if !bindWaiting(p.binders) then return
      val checks = p.checks
      if checks != null then ArgumentCheck.all(checks, args)
      stage = Stage.Invoke
    if stage == Stage.Invoke then
      result = p.invoke(instance, args)
      if p.later then
        val f = result.asInstanceOf[Future[Any]]
        if !f.isCompleted then
          stage = Stage.Later
          state.pending = f
          return suspend(f)
        stage = Stage.Result
        result = f.value.get.get
      else if p.suspends then
        // The AsyncResponse's answer queues the turn that goes on (7.5).
        stage = Stage.Suspended
        return
      else stage = Stage.Result
    if stage == Stage.Later then
      val s = waitState.nn
      val f = s.pending.nn
      s.pending = null
      stage = Stage.Result
      result = f.value.get.get
    if stage == Stage.Suspended then
      val a = waitState.nn.async.nn
      if !a.answered then return
      stage = Stage.Result
      val failure = a.failureOrNull
      if failure != null then throw failure
      return resumed(a.valueGiven)
    if stage == Stage.Result then respond(result)

  /** Ends the turn; the call goes on where it is in a later turn of the request's own, from the floor's `execute`,
    * never in the callback of whoever completed the future (8.1, C42).
    */
  private def suspend(f: Future[Any]): Unit =
    f.onComplete(_ => exchange.execute(() => run()))(using ExecutionContext.parasitic)

  /** Ends the turn at the member or parameter `at` of a stage, which waits for `f` (8.2). */
  private def waitAt(f: Future[Any], at: Int): Unit =
    val s = state
    s.position = at
    s.pending = f
    suspend(f)

  /** Whether the body is in memory, read whole (7.3, 8.5): before the first filter where one reads it (`@ReadsEntity`),
    * else after the filters, for the entity and for form parameters. Where it is still arriving, the call waits for it
    * and this answers false.
    */
  private def bodyReady(): Boolean =
    if bodyState == 2 then true
    else if bodyState == 1 then
      val s = waitState.nn
      val f = s.pending.nn
      s.pending = null
      bodyState = 2
      body = f.value.get.get.asInstanceOf[Array[Byte]]
      true
    else if !exchange.body.present then
      bodyState = 2
      true
    else
      val f = exchange.body.bytes
      if f.isCompleted then
        bodyState = 2
        body = f.value.get.get
        true
      else
        bodyState = 1
        val waiting = f.asInstanceOf[Future[Any]]
        state.pending = waiting
        suspend(waiting)
        false

  /** Stages 1 and 3 (7.1): the request filters in their order, from where the call is. One that answers ends them, and
    * its response is written as the method's would be (Spec 6.2). One that waits and is not done ends the turn, and the
    * next turn goes on after it (8.2). True where the stage is through, false where it answered or waits.
    */
  private def filterRequest(sync: Array[ContainerRequestFilter | Null], waiting: Array[AsyncContainerRequestFilter | Null] | Null, preMatching: Boolean): Boolean =
    val c = requestContext
    c.preMatching = preMatching
    var answered: Response | Null = null
    try
      var i    = 0
      val held = waitState
      val f    = if held == null then null else held.pending
      if f != null then
        held.nn.pending = null
        i = held.nn.position + 1
        f.value.get.get
        requestChanged()
        answered = c.aborted
      while i < sync.length && answered == null do
        val s = sync(i)
        if s != null then
          c.filter = s
          s.filter(c)
        else
          val a = waiting.nn(i).nn
          c.filter = a
          val w = a.filter(c).asInstanceOf[Future[Any]]
          if !w.isCompleted then
            waitAt(w, i)
            return false
          w.value.get.get
        requestChanged()
        answered = c.aborted
        i += 1
    finally
      c.preMatching = false
      c.filter = null
    if answered == null then true
    else
      c.aborted = null
      finish(outgoing(answered.nn, if plan == null then Nil else plan.nn.annotations), false)
      false

  /** Stage 5 where a parameter waits (8.2): the binders in order, from where the call is; one whose future is not
    * complete ends the turn. True where all are bound.
    */
  private def bindWaiting(binders: Array[Binder]): Boolean =
    var i    = 0
    val held = waitState
    val f    = if held == null then null else held.pending
    if f == null then args = new Array[Any](binders.length)
    else
      held.nn.pending = null
      i = held.nn.position
      args(i) = binders(i).resumed(f.value.get, this)
      i += 1
    while i < binders.length do
      val b = binders(i)
      if !b.waits then args(i) = b.bind(this)
      else
        val later = b.bindLater(this)
        if later.isCompleted then args(i) = b.resumed(later.value.get, this)
        else
          waitAt(later, i)
          return false
      i += 1
    true

  /** The `AsyncResponse` of a suspended method (7.5), made when its parameter is bound. */
  def suspendResponse(): AsyncResponse =
    val s = state
    if s.async == null then
      s.async = new SuspendedResponse(this)
      exchange.onClientGone(() => disconnected())
    s.async.nn

  /** The client went away (Spec 8.2.1): the connection callbacks, then stage 11, which the floor gives no other turn
    * for. Nothing is sent.
    */
  private def disconnected(): Unit =
    if stage != Stage.Done then
      val s = waitState
      if s != null && s.async != null then s.async.nn.disconnected(e => exchange.report(e))
      complete()

  /** A timeout of the `AsyncResponse` came due, in a turn of the request's own (7.5). */
  def timedOut(a: SuspendedResponse, generation: Int): Unit =
    if stage == Stage.Suspended then a.timeoutPassed(generation)

  /** Matching's answers without a method (7.1, stage 2). */
  private def unmatched(o: Outcome): Unit =
    o.status match
      case 200 =>
        val r = Outgoing(200)
        r.headers.putSingle("Allow", o.allow.mkString(", "))
        finish(r, false)
      case 405 => throw new NotAllowedException(Response.status(405).header("Allow", o.allow.mkString(", ")).build())
      case 406 => throw new NotAcceptableException()
      case 415 => throw new NotSupportedException()
      case 400 => throw own(400, o.notes.lastOption.getOrElse("a malformed request"))
      case _   => throw new NotFoundException()

  /** Stage 8 (7.5). */
  private def respond(value: Any): Unit =
    val p = plan.nn
    val r = (p.result: @switch) match
      case Results.Empty  => Outgoing(204)
      case Results.Entity => if value == null then Outgoing(204) else Outgoing(200).set(value, p.entityType, p.annotations)
      case Results.Events =>
        val declared = p.method.method.returnType
        if value == null then Outgoing(204) else Outgoing(200).set(value, if p.later then declared.typeArguments.head else declared, p.annotations)
      case Results.Optional =>
        val o = value.asInstanceOf[Option[Any]]
        if o.isEmpty then Outgoing(204) else Outgoing(200).set(o.get, p.entityType, p.annotations)
      case _ =>
        if value == null then Outgoing(204) else outgoing(value.asInstanceOf[Response], p.annotations)
    finish(r, false)

  /** Stage 8 for what an `AsyncResponse` resumed with (7.5): a `Response` as built, null as 204, any other value as
    * the entity, written as the type of its class.
    */
  private def resumed(value: Any): Unit =
    val p = plan.nn
    val r = value match
      case null        => Outgoing(204)
      case r: Response => outgoing(r, p.annotations)
      case v           => Outgoing(200).set(v, null, p.annotations)
    finish(r, false)

  /** A response a program built; a relative URI given to `location` resolved against the base URI, as RESTEasy
    * resolves it, a leading '/' as relative too (Jakarta's `ResponseBuilder.location`).
    */
  private def outgoing(r: Response, annotations: Seq[Annotation]): Outgoing =
    val o = Outgoing.of(r, annotations)
    if r.relativeLocation then
      o.headers.getFirst("location") match
        case Some(l) =>
          val b    = baseUri.toString
          val base = if b.endsWith("/") then baseUri else new URI(b + "/")
          o.headers.putSingle("Location", base.resolve(l.stripPrefix("/")).toString)
        case None =>
    o

  /** Stages 8 to 11 (7.1, 7.5): the type of 3.8 for an entity whose response names none, then [[respondOn]]. With the
    * method's filters and interceptors where one was matched, else the global ones.
    */
  private def finish(o: Outgoing, error: Boolean): Unit =
    val p  = plan
    val mp = if p == null then dispatcher.providers.global else p.providers
    if o.hasEntity then
      val named = o.headers.getFirst("content-type")
      if named.isEmpty then
        // Without a charset, which the type's text always is in (8.6): a browser's `EventSource` compares the type alone.
        if o.entityValue.isInstanceOf[EventStream[?]] then o.choose(MediaType.SERVER_SENT_EVENTS_TYPE, MediaType.SERVER_SENT_EVENTS)
        else if p != null && p.hasProduces && !error && outcome != null && outcome.nn.mediaType.nonEmpty then
          val c = p.chosen(outcome.nn.mediaType)
          o.choose(c.tpe, c.rendered)
        else
          val t = negotiate(o, error)
          o.choose(t, t.render)
      else
        // The program's type gets the charset too, before the response filters, as RESTEasy gives it (C60).
        val t = Try(MediaType.parse(named.get)).getOrElse(null)
        if t != null then
          val c = Call.withCharset(t)
          if c ne t then o.choose(c, c.render)
    val v = vary
    if v != null && !o.headers.containsKey("vary") then o.headers.putSingle("Vary", v)
    o.owner = this
    stage = Stage.Responding
    respondOn(o, mp)

  /** Stages 9 to 11 from where the response is: the response filters, the writer interceptors and one writer, the
    * response sent or ended, completion. A filter or an interceptor that waits ends the turn, and the response and its
    * providers are kept for the next (8.2).
    */
  private def respondOn(o: Outgoing, mp: MethodProviders): Unit =
    if stage == Stage.Responding then
      val filters = mp.responseFilters
      if filters.length > 0 && !filterResponse(filters, mp.waitingResponseFilters, o, mp) then return
      val completions = mp.completions
      if completions.length > 0 then beforeWrite(completions, o)
      stage = Stage.Writing
      if o.hasEntity then
        o.entityValue match
          case s: EventStream[?] => if !stream(o, s, completions) then return
          case _                 => if !write(o, mp) then return
      else send(o.status, o.pairs, Call.NoBody)
    else if stage == Stage.Writing then
      val s = waitState.nn
      val f = s.pending.nn
      val c = s.chain.nn
      s.pending = null
      s.chain = null
      f.value.get.get
      written(o, c, s.chainType.nn)
    complete()

  /** Stage 10 for a stream of events (8.6): the response lasts as long as the stream, so the request completions run as
    * soon as it is open, and what they hold for the request, such as a database session, is not held for it. False where
    * the stream goes on; then [[eventsOver]] ends the call.
    */
  private def stream(o: Outgoing, s: EventStream[Any], completions: Array[RequestCompletion]): Boolean =
    if !o.headers.containsKey("cache-control") then o.headers.putSingle("Cache-Control", "no-cache")
    // nginx holds a response back until its buffer is full, unless the response says no.
    o.headers.putSingle("X-Accel-Buffering", "no")
    if exchange.method.equalsIgnoreCase("HEAD") then
      commit(o).close()
      true
    else
      val p    = plan
      val own  = p != null && p.result == Results.Events
      val tpe  = if own then p.nn.entityType else o.declaredType match
        case null => null
        case t    => Shared.argumentOf(t.nn, Shared.EventStreamSym).orNull
      val d    = dispatcher
      val open = new EventResponse(
        this, o, s, tpe, if own then p.nn.entityWriters else null, if p == null then MethodPlan.NoPreparations else p.nn.eventPreparations,
        d.eventBuffer, d.eventSilence)
      if open.start() then
        val cause = open.cause
        if cause != null then unmappedBy(cause.nn)
        true
      else
        stage = Stage.Streaming
        exchange.onClientGone(() => open.gone())
        completed(completions, None)
        false

  /** The end of a stream of events: it ended or was cut with `cause`, or the client went away. */
  def eventsOver(cause: Throwable | Null): Unit =
    if cause != null then unmappedBy(cause.nn)
    complete()

  /** Keeps the response and its providers while stage 9 or 10 waits (8.2). */
  private def keep(o: Outgoing, mp: MethodProviders): Unit =
    val s = state
    s.out = o
    s.outProviders = mp

  /** Stage 9 (7.4): the response filters in their order, from where the call is; one that waits and is not done ends
    * the turn. True where all have run.
    */
  private def filterResponse(sync: Array[ContainerResponseFilter | Null], waiting: Array[AsyncContainerResponseFilter | Null] | Null, o: Outgoing, mp: MethodProviders): Boolean =
    val c = requestContext
    c.responding = true
    var i    = 0
    val held = waitState
    val f    = if held == null then null else held.pending
    if f != null then
      held.nn.pending = null
      i = held.nn.position + 1
      f.value.get.get
    while i < sync.length do
      val s = sync(i)
      if s != null then s.filter(c, o)
      else
        val w = waiting.nn(i).nn.filter(c, o).asInstanceOf[Future[Any]]
        if !w.isCompleted then
          keep(o, mp)
          waitAt(w, i)
          return false
        w.value.get.get
      i += 1
    true

  /** The request completions' last look at the response before it is written (7.1, A-RS2); an exception is answered
    * by [[failed]] as one of the method.
    */
  private def beforeWrite(completions: Array[RequestCompletion], o: Outgoing): Unit =
    val c = requestContext
    c.responding = true
    var i = 0
    while i < completions.length do
      completions(i).beforeWrite(c, o)
      i += 1

  /** 3.8 over the writers (7.5), where neither the method nor its class names `@Produces`: the producible types are
    * those of the writers of the entity's type, the wildcard type where it has none; combined with `Accept` in 3.8's order, the
    * first concrete one that a writer writes; application/octet-stream where only a wildcard remains, else 406. An
    * error's response (7.6) takes a type the writers write where `Accept` allows none. A text type gets
    * `charset=UTF-8` (C60).
    */
  private def negotiate(o: Outgoing, error: Boolean): MediaType =
    val e          = dispatcher.providers.entities
    val tpe        = e.writtenType(o.entityValue, o.declaredType)
    val c          = writersOf(tpe)
    val ann        = o.entityAnnotations
    val found      = e.producible(c, tpe, ann)
    val producible = if found.isEmpty then Call.AnyTypes else found
    val m          = Step3.ordered(producible, acceptable)
    var i          = 0
    while i < m.length do
      val x = m(i)
      if x.concrete then
        val t = MediaType(x.tpe, x.sub)
        if e.writer(c, tpe, ann, t) != null then return Call.withCharset(t)
      i += 1
    if m.exists(Step3.octets) then MediaType.APPLICATION_OCTET_STREAM_TYPE
    else if error then
      producible.find(t => !t.isWildcardType && !t.isWildcardSubtype && e.writer(c, tpe, ann, t) != null).fold(MediaType.APPLICATION_OCTET_STREAM_TYPE)(Call.withCharset)
    else throw new NotAcceptableException()

  /** The writers of a type: those the plan found for its declared type, else those of the registry's cache. */
  private def writersOf(tpe: Type): Candidates =
    val p = plan
    if p != null && p.entityWriters != null && (tpe eq p.entityType) then p.entityWriters.nn
    else dispatcher.providers.entities.writersFor(tpe)

  /** `Accept` as matching parsed it, else as the request has it (an exception before matching). */
  private def acceptable: Seq[MediaType] =
    val o = outcome
    if o != null && o.accept.nonEmpty then o.accept
    else
      val text = header("accept")
      val types = if text.isEmpty then Nil else Try(MediaType.parseList(text)).getOrElse(Nil)
      if types.isEmpty then Call.AnyTypes else types

  /** Stage 10 (7.3): the entity through the writer interceptors and one writer, into the response's stream (8.5). A
    * chain with a member that waits runs in its waiting form (8.2); where its future is not complete the turn ends, and
    * false says so.
    */
  private def write(o: Outgoing, mp: MethodProviders): Boolean =
    val e      = dispatcher.providers.entities
    val tpe    = e.writtenType(o.entityValue, o.declaredType)
    val mt     = o.chosenType
    val w      = mp.writing
    val stream = o.entityStream
    val value  = o.entityValue
    // No writer writes it: 500, through the floor's report (7.3); a type that says nothing is named by the value's class.
    val noWriter: (Type, MediaType) => Throwable = (t, m) =>
      new IllegalStateException(s"no body writer writes ${if Shared.isTop(t) then s"the class ${value.getClass.getName}" else t.show} as ${m.render}")
    val waits = w.lastWaiting >= 0
    val c =
      if !waits then new WriterChain(w.sync, w.waiting, w.lastWaiting, e, value, tpe, o.entityAnnotations, mt, o.headers, stream, properties, noWriter, dispatcher.noBlocking)
      else new WriterChain(w.sync, w.waiting, w.lastWaiting, e, value, tpe, o.entityAnnotations, mt, o.headers, stream, properties, noWriter, f => exchange.block(f), hop)
    c.withCandidates(writersOf(tpe))
    if !waits then
      c.write()
      written(o, c, mt)
      true
    else
      val f = c.writeWaiting().asInstanceOf[Future[Any]]
      if f.isCompleted then
        f.value.get.get
        written(o, c, mt)
        true
      else
        keep(o, mp)
        val s = state
        s.chain = c
        s.chainType = mt
        s.pending = f
        suspend(f)
        false

  /** After the writer chain: the streams an interceptor or a filter put around the body closed, so that they write what
    * they hold; then the response sent whole, or ended where it was committed (8.5).
    */
  private def written(o: Outgoing, c: WriterChain, began: MediaType): Unit =
    val out = o.body
    if c.mediaType ne began then o.headers.putSingle("Content-Type", c.mediaType.render)
    if c.outputStream ne out then c.outputStream.close()
    val stream = o.entityStream
    if (stream ne out) && (stream ne c.outputStream) then stream.close()
    if out.committed then out.end() else send(o.status, o.pairs, out.bytes)

  /** The rest of a writer chain, where a member that waits calls `proceed()` after it returned: in a turn of the
    * request's own (8.1).
    */
  private def hop(rest: () => Future[Unit]): Future[Unit] =
    val p = Promise[Unit]()
    exchange.execute(() => p.completeWith(try rest() catch case NonFatal(e) => Future.failed(e)))
    p.future

  /** The floor's stream of a response that was committed (8.5); null before. */
  def floor: OutputStream | Null =
    val s = waitState
    if s == null then null else s.floor

  /** Commits the response where its body outgrows the buffer (8.5): the status and the headers as they are now. */
  def commit(o: Outgoing): OutputStream =
    sent = true
    val opened = exchange.response.open(o.status, o.pairs)
    val f      = if exchange.method.equalsIgnoreCase("HEAD") then new Discarding(opened) else opened
    state.floor = f
    f

  /** Writes the response once (8.5). `Content-Length` where the status has a body and the application set none; a `HEAD`
    * gets the headers of the `GET` and no body (7.1).
    */
  private def send(status: Int, headers: Seq[(String, String)], bytes: Array[Byte]): Unit =
    val all =
      if status >= 200 && status != 204 && status != 304 && !headers.exists(_._1 == "content-length") then headers :+ ("content-length" -> bytes.length.toString)
      else headers
    sent = true
    exchange.response.send(status, all, if exchange.method.equalsIgnoreCase("HEAD") then Call.NoBody else bytes)

  /** 7.6: a `WebApplicationException` whose response has an entity is answered with it; one without, and any other
    * exception, by the mapper of the nearest class; one of the runtime's own without a mapper with its message as a
    * `text/plain` body (C76); a `WebApplicationException` without a mapper with its response; anything else goes to the
    * floor's report and is a 500 without an entity. The response passes the response filters, the request completions
    * and the writers once, an unmapped exception's 500 too, so that work a filter began always ends (A-RS2); an
    * exception there, or of a mapper, is a 500 without an entity and is not mapped again. After the response was
    * committed, the floor ends it unfinished (8.5).
    */
  private def failed(e: Throwable): Unit =
    val held = waitState
    if held != null then
      held.pending = null
      held.chain = null
    if sent then
      exchange.report(e)
      unmappedBy(e)
      if floor != null then exchange.response.abort(e)
      complete()
    else if answering then
      exchange.report(e)
      unmappedBy(e)
      bare(500)
      complete()
    else
      answering = true
      try
        val r = answer(e)
        if r == null then finish(Outgoing(500), true)
        else finish(outgoing(r.nn, Nil), true)
      catch
        case NonFatal(again) =>
          exchange.report(again)
          unmappedBy(again)
          if !sent then bare(500)
          else if floor != null then exchange.response.abort(again)
          complete()

  /** The exception no mapper answered, or that ended the response, kept for an `AsyncResponse`'s completion callbacks
    * (7.5) and the request completions (A-RS2).
    */
  private def unmappedBy(e: Throwable): Unit = state.unmapped = e

  private def answer(e: Throwable): Response | Null =
    val providers = dispatcher.providers
    e match
      case w: WebApplicationException =>
        if w.response.hasEntity then w.response
        else
          val m = providers.mapperFor(w)
          if m != null then mapped(m, w)
          else if w eq ownError then Response.fromResponse(w.response).entity(String.valueOf(w.getMessage)).mediaType(Call.TextPlain).build()
          else w.response
      case other =>
        val m = providers.mapperFor(other)
        if m != null then mapped(m, other)
        else
          exchange.report(other)
          unmappedBy(other)
          null

  /** A mapper's response; none is 204, as Jakarta REST has it for null. */
  private def mapped(m: ExceptionMapper[Throwable], e: Throwable): Response =
    val r = m.toResponse(e)
    if r == null then Response.noContent().build() else r

  private def bare(status: Int): Unit = send(status, Nil, Call.NoBody)

  /** Stage 11: the instance is released, after the response; the completion callbacks of an `AsyncResponse` run, then
    * the request completions (A-RS2), of the method where one was matched, else the global ones; those of a stream have
    * run when it was opened.
    */
  private def complete(): Unit =
    val streamed = stage == Stage.Streaming
    stage = Stage.Done
    val l = lease
    if l != null then
      lease = null
      try l.release()
      catch case NonFatal(e) => exchange.report(e)
    val s = waitState
    if s != null then
      val a = s.async
      if a != null then a.complete(s.unmapped, e => exchange.report(e))
    if !streamed then
      val p = plan
      completed((if p == null then dispatcher.providers.global else p.providers).completions, if s == null then None else Option(s.unmapped))

  private def completed(completions: Array[RequestCompletion], failure: Option[Throwable]): Unit =
    if completions.length > 0 then
      val c = requestContext
      var i = 0
      while i < completions.length do
        try completions(i).afterCompletion(c, failure)
        catch case NonFatal(e) => exchange.report(e)
        i += 1

  /** An exception of the runtime's own for a parameter or a header, with its message as the body. */
  def own(status: Int, message: String): WebApplicationException =
    val e = status match
      case 400 => new BadRequestException(message)
      case 404 => new NotFoundException(message)
      case 406 => new NotAcceptableException(message)
      case 415 => new NotSupportedException(message)
      case _   => new WebApplicationException(status, message)
    ownError = e
    e

  // ---------------------------------------------------------------------------------------------------------------
  // The entity (7.3)

  /** Stage 5's entity: the body's stream through the reader interceptors and a reader. A request without
    * `Content-Type` is read as application/octet-stream; no reader is 415; a reader's failure: see [[unread]].
    */
  def readEntity(tpe: Type, annotations: Seq[Annotation], readers: Candidates): Any =
    if Shared.is(tpe, Shared.FormSym) || BuiltIns.isFormMap(tpe) then checkForm()
    val ct    = contentType
    val mt    = if ct == null then MediaType.APPLICATION_OCTET_STREAM_TYPE else ct
    val chain = new ReaderChain(plan.nn.providers.readerInterceptors, dispatcher.providers.entities, tpe, annotations, mt, requestHeaders, entityStream, properties, dispatcher.noReader)
    chain.withCandidates(readers)
    try chain.read()
    catch case NonFatal(e) => throw unread(e, tpe)

  /** A reader's failure (7.3, 7.6): a `WebApplicationException` as it is; an exception an exception mapper answers,
    * such as the mapper's `JsonMappingException`, to that mapper (Spec 3.3.4); any other a 400 the client caused,
    * `the entity does not read as T` (C84).
    */
  def unread(e: Throwable, tpe: Type): Throwable = e match
    case w: WebApplicationException                          => w
    case other if dispatcher.providers.mapperFor(other) != null => other
    case _                                                   => own(400, s"the entity does not read as ${tpe.show}")

  /** The entity where its reader may wait (8.2): the reader's future, or, behind reader interceptors, the entity once
    * the interceptors' `proceed()` waited for it where the platform blocks (C41). A failure is in the future, which
    * the binder answers as [[readEntity]] does.
    */
  def readEntityLater(tpe: Type, annotations: Seq[Annotation], readers: Candidates): Future[Any] =
    val ct    = contentType
    val mt    = if ct == null then MediaType.APPLICATION_OCTET_STREAM_TYPE else ct
    try
      if Shared.is(tpe, Shared.FormSym) || BuiltIns.isFormMap(tpe) then checkForm()
      val chain = new ReaderChain(plan.nn.providers.readerInterceptors, dispatcher.providers.entities, tpe, annotations, mt, requestHeaders, entityStream, properties, dispatcher.noReader, f => exchange.block(f))
      chain.withCandidates(readers)
      chain.readWaiting()
    catch case NonFatal(e) => Future.failed(e)

  private var stream: InputStream | Null = null
  private var streamReplaced: Boolean    = false

  /** The body as a stream over memory; a filter may replace it for the reader (7.4). Where the method's `InputStream`
    * entity streams and nothing has read the body before, the floor's stream, which reads as the client sends (8.5).
    */
  def entityStream: InputStream =
    if stream == null then
      val p = plan
      stream = if bodyState == 0 && p != null && p.streams then exchange.body.stream else new BodyInput(body)
    stream.nn

  def entityStream_=(s: InputStream): Unit =
    stream = s
    streamReplaced = true

  /** Whether the body is in memory, or a filter set a stream of its own (7.4). */
  def entityAvailable: Boolean = bodyState == 2 || streamReplaced

  /** Whether the request filters run, before or after matching (7.1). */
  def filtering: Boolean = stage == Stage.PreMatch || stage == Stage.Filters

  /** Before the body is read, whether the request announces one (A-RS1). */
  def hasEntity: Boolean =
    if stream != null then stream.nn.available() > 0
    else if bodyState != 2 then exchange.body.present
    else body.length > 0

  /** Refuses a form with more fields than `RestApplication.MaxFormFields`, 400, before its names become the keys of a
    * map: a client chooses them, and 32,768 of one hash code, 1 MiB, took seconds (the security review's RS-4).
    */
  private def checkForm(): Array[Byte] =
    val b = formBody
    val t = contentType
    if t != null && t.essence == MediaType.APPLICATION_FORM then
      var fields = 1
      var i      = 0
      while i < b.length do
        if b(i) == '&' then fields += 1
        i += 1
      if fields > dispatcher.maxFormFields then throw own(400, s"the form has more than ${dispatcher.maxFormFields} fields")
    b

  /** The body's bytes for form parameters: those of a stream a filter set, read once. */
  private def formBody: Array[Byte] =
    if streamReplaced then
      body = Streams.readBytes(stream.nn)
      stream = new BodyInput(body)
      streamReplaced = false
    body

  private var props: mutable.Map[String, Any] | Null = null

  /** The request's properties, shared by its filters and interceptors (Spec 6.2): the floor's attributes where it keeps
    * them (`ExchangeKey.Attributes`, a servlet request's; F-ORS-1), else a map of the request's own.
    */
  def properties: mutable.Map[String, Any] =
    if props == null then
      props = exchange.attribute(ExchangeKey.Attributes) match
        case Some(a) => new FloorProperties(a)
        case None    => mutable.HashMap.empty
    props.nn

  // ---------------------------------------------------------------------------------------------------------------
  // The request as the binders, the filters and the context types read it

  private var headerMap: MultivaluedMap[String, String] | Null = null
  private var headerSnapshot: Map[String, Seq[String]] | Null  = null

  /** The request's headers as a filter or a reader sees them; a filter's changes are seen by what comes after it. */
  def requestHeaders: MultivaluedMap[String, String] =
    if headerMap == null then
      val m = MultivaluedMap.headers()
      for (n, vs) <- exchange.headers; v <- vs do m.add(n, v)
      headerMap = m
    headerMap.nn

  /** The headers by name in lower case. */
  def headers: Map[String, Seq[String]] =
    val m = headerMap
    if m == null then exchange.headers
    else
      if headerSnapshot == null then headerSnapshot = m.entrySeq.map((k, vs) => k.toLowerCase -> vs).toMap
      headerSnapshot.nn

  /** A header's values; `name` in lower case. */
  def headerValues(name: String): Seq[String] =
    val m = headerMap
    if m == null then exchange.headers.getOrElse(name, Nil) else m(name)

  /** A header's values joined by `,`; empty where the request does not have it. */
  def header(name: String): String =
    val vs = headerValues(name)
    if vs.isEmpty then "" else if vs.lengthCompare(1) == 0 then vs.head else vs.mkString(",")

  /** What a filter changed is read again. */
  private def requestChanged(): Unit =
    contentTypeRead = false
    parsedContentType = null
    cookieMap = null
    headerSnapshot = null

  /** A pre-matching filter's new URI (Spec 6.2): the path below the base URI, and the query. */
  def setRequestUri(base: URI, uri: URI): Unit =
    val b    = if base.getRawPath != null && base.getRawPath.endsWith("/") then base else new URI(base.toString + "/")
    val full = b.resolve(uri)
    val bp   = b.getRawPath
    val fp   = if full.getRawPath == null || full.getRawPath.isEmpty then "/" else full.getRawPath
    rawPath = if fp.startsWith(bp) then "/" + fp.substring(bp.length) else fp
    rawQuery = Option(full.getRawQuery)
    baseUri = b
    queryMaps = null
    matrixMaps = null

  private var parsedContentType: MediaType | Null = null
  private var contentTypeRead: Boolean            = false

  /** `Content-Type`, null where the request has none (matching answered 400 to one that does not parse). */
  def contentType: MediaType | Null =
    if !contentTypeRead then
      contentTypeRead = true
      val text = header("content-type")
      parsedContentType = if text.isEmpty then null else Try(MediaType.parse(text)).getOrElse(null)
    parsedContentType

  private var queryMaps: Array[Map[String, Seq[String]] | Null] | Null  = null
  private var matrixMaps: Array[Map[String, Seq[String]] | Null] | Null = null
  private var formMaps: Array[Map[String, Seq[String]] | Null] | Null   = null

  private def cached(maps: Array[Map[String, Seq[String]] | Null], decoded: Boolean)(make: => Map[String, Seq[String]]): Map[String, Seq[String]] =
    val i = if decoded then 0 else 1
    val m = maps(i)
    if m != null then m
    else
      val made = make
      maps(i) = made
      made

  /** The query's parameters; `+` is a space where decoded (C59). */
  def query(decoded: Boolean): Map[String, Seq[String]] =
    if queryMaps == null then queryMaps = new Array(2)
    cached(queryMaps.nn, decoded)(PathText.grouped(PathText.pairs(rawQuery.getOrElse("")), decoded))

  /** The matrix parameters of the path's last segment. */
  def matrix(decoded: Boolean): Map[String, Seq[String]] =
    if matrixMaps == null then matrixMaps = new Array(2)
    cached(matrixMaps.nn, decoded)(PathText.grouped(PathText.matrix(PathText.segments(rawPath).last), decoded, plusIsSpace = false))

  /** The fields of a form entity, decoded in the request's charset by the platform's decoder (C69); none where the
    * request's type is not application/x-www-form-urlencoded.
    */
  def form(decoded: Boolean): Map[String, Seq[String]] =
    if formMaps == null then formMaps = new Array(2)
    cached(formMaps.nn, decoded) {
      val t = contentType
      if t == null || t.essence != MediaType.APPLICATION_FORM then Map.empty
      else
        val b = checkForm()
        PathText.grouped(PathText.pairs(Text.decode(b, 0, b.length, t)), decoded)
    }

  /** The values of a template's variable, as many as the templates have. */
  def pathValues(name: String, decoded: Boolean): Seq[String] =
    val vars = outcome.nn.rawVars
    var out  = List.empty[String]
    var i    = vars.length - 1
    while i >= 0 do
      val (n, v) = vars(i)
      if n == name then out = (if decoded then PathText.decode(v) else v) :: out
      i -= 1
    out

  def values(kind: Int, name: String, decoded: Boolean): Seq[String] = (kind: @switch) match
    case Source.Path   => pathValues(name, decoded)
    case Source.Query  => query(decoded).getOrElse(name, Nil)
    case Source.Header => headerValues(name)
    case Source.Cookie => cookies.get(name).fold(Nil)(_.value :: Nil)
    case Source.Matrix => matrix(decoded).getOrElse(name, Nil)
    case _             => form(decoded).getOrElse(name, Nil)

  private var cookieMap: Map[String, Cookie] | Null = null

  /** The request's cookies (RFC 6265; RFC 2109's `$Path` and `$Domain` belong to the cookie before them). */
  def cookies: Map[String, Cookie] =
    if cookieMap == null then cookieMap = Call.parseCookies(headerValues("cookie"))
    cookieMap.nn

  private var uriInfoView: UriInfo | Null          = null
  private var headersView: HttpHeaders | Null      = null
  private var requestView: Request | Null          = null
  private var securityView: SecurityContext | Null = null
  private var context: RequestContext | Null       = null

  def uriInfo: UriInfo =
    if uriInfoView == null then uriInfoView = new UriInfoView(this)
    uriInfoView.nn

  def httpHeaders: HttpHeaders =
    if headersView == null then headersView = new HttpHeadersView(this)
    headersView.nn

  def request: Request =
    if requestView == null then requestView = new RequestView(this)
    requestView.nn

  def securityContext: SecurityContext =
    if securityView == null then
      securityView = exchange.attribute(ExchangeKey.Security).getOrElse(new NoSecurity(exchange.baseUri.getScheme == "https"))
    securityView.nn

  def securityContext_=(c: SecurityContext): Unit = securityView = c

  def resourceInfo: ResourceInfo =
    val p = plan
    if p == null then throw new IllegalStateException("the request is not matched yet: ResourceInfo names the matched method")
    p.nn.info

  /** What the request's filters see of it. */
  def requestContext: RequestContext =
    if context == null then context = new RequestContext(this)
    context.nn

object Call:
  val NoBody: Array[Byte]       = new Array[Byte](0)
  val NoArgs: Array[Any]        = new Array[Any](0)
  val AnyTypes: Seq[MediaType]  = Seq(MediaType.WILDCARD_TYPE)
  val TextPlain: MediaType      = MediaType.TEXT_PLAIN_TYPE.withCharset("UTF-8")

  /** A type of text that names no charset is sent with `charset=UTF-8`, as RESTEasy 7 sends it (C60): every text type and
    * application/xml and its kin, whether the program or 3.8 chose it; the same type where it names one or is not text.
    */
  def withCharset(t: MediaType): MediaType =
    if t.charset.isEmpty && (t.mainType == "text" || (t.mainType == "application" && t.subtype.startsWith("xml"))) then t.withCharset("UTF-8") else t

  def parseCookies(headers: Seq[String]): Map[String, Cookie] =
    val out                 = mutable.LinkedHashMap.empty[String, Cookie]
    var last: String | Null = null
    for h <- headers; part <- h.split(';') do
      val p  = part.trim
      val eq = p.indexOf('=')
      if eq > 0 then
        val name  = p.substring(0, eq).trim
        val raw   = p.substring(eq + 1).trim
        val value = if raw.length >= 2 && raw.startsWith("\"") && raw.endsWith("\"") then raw.substring(1, raw.length - 1) else raw
        if name.startsWith("$") then
          if last != null then
            val c = out(last.nn)
            if name.equalsIgnoreCase("$Path") then out(last.nn) = c.copy(path = Some(value))
            else if name.equalsIgnoreCase("$Domain") then out(last.nn) = c.copy(domain = Some(value))
        else
          if !out.contains(name) then out(name) = Cookie(name, value)
          last = name
    out.toMap

/** The request's properties where the floor keeps them (`ExchangeKey.Attributes`; F-ORS-1): every read and write goes
  * to the floor, so that what the floor's own code sets is a property and a property is the floor's attribute.
  */
final class FloorProperties(attributes: RequestAttributes) extends mutable.AbstractMap[String, Any]:
  def get(key: String): Option[Any]     = attributes.get(key)
  def iterator: Iterator[(String, Any)] = attributes.names.iterator.flatMap(n => attributes.get(n).map(n -> _))

  def addOne(elem: (String, Any)): this.type =
    if elem._2 == null then attributes.remove(elem._1) else attributes.set(elem._1, elem._2)
    this

  def subtractOne(key: String): this.type =
    attributes.remove(key)
    this
