package com.anjunar.scalaee.rs.rs0.exp4

import scala.annotation.switch
import scala.collection.mutable
import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.reflect.ClassTag
import scala.util.{Failure, Success, Try}
import scala.util.control.NonFatal

/** A request as the experiment sends it. Matching is experiment 5's, so a request names its plan. */
final class Request(val name: String, val method: String, val path: String, val pathParams: Map[String, String],
                    val headers: Map[String, String], val body: String | Null)

/** A resource method as its plan holds it (5.5): how the instance is made, how the method is called, what it returns. */
final class ResourceMethod(val label: String, val http: String, val template: String, val make: RequestContext => AnyRef,
                           val invoke: (AnyRef, Array[Any]) => Any, val returnsFuture: Boolean = false,
                           val suspended: Boolean = false, val produces: String = "text/plain")

final class Param(val name: String, val converter: AnyRef)

/** A resource method's plan (5.5), made at deployment: its providers in order, each synchronous or a counterpart that
  * waits (8.2). The arguments are the parameters, then the entity or the `AsyncResponse`.
  */
final class Plan(val method: ResourceMethod, val requestFilters: Array[AnyRef], val params: Array[Param],
                 val readerInterceptors: Array[ReaderInterceptor], val reader: AnyRef | Null,
                 val responseFilters: Array[AnyRef], val writerInterceptors: Array[AnyRef], val writer: MessageBodyWriter,
                 val mappers: Array[ExceptionMapper]):
  val slots: Int             = params.length + (if reader != null || method.suspended then 1 else 0)
  val lastWaitingWriter: Int = writerInterceptors.lastIndexWhere(_.isInstanceOf[AsyncWriterInterceptor])
  val readerWaits: Boolean   = reader.isInstanceOf[AsyncMessageBodyReader]
  def describe: String       = s"${method.http} ${method.template}"

  // 8.2 as data, decided here at deployment: each member in the array of its form and null in the other's, so that the
  // pipeline tests an element for null where it would test the member's type. On Scala.js a type test against a trait
  // looks the trait up among the class's ancestors, which V8 cannot keep monomorphic (B-RS4).
  val (syncRequestFilters, waitingRequestFilters) =
    Forms.split[ContainerRequestFilter, AsyncContainerRequestFilter](requestFilters, "request filter")
  val (syncConverters, waitingConverters) =
    Forms.split[ParamConverter, AsyncParamConverter](params.map(_.converter), "converter")
  val syncReader: MessageBodyReader | Null          = reader match { case r: MessageBodyReader => r; case _ => null }
  val waitingReader: AsyncMessageBodyReader | Null  = reader match { case r: AsyncMessageBodyReader => r; case _ => null }
  val (syncResponseFilters, waitingResponseFilters) =
    Forms.split[ContainerResponseFilter, AsyncContainerResponseFilter](responseFilters, "response filter")
  val (syncWriterInterceptors, waitingWriterInterceptors) =
    Forms.split[WriterInterceptor, AsyncWriterInterceptor](writerInterceptors, "writer interceptor")

  /** 9.4: the stages that may wait, known at deployment. */
  def waitingStages: Vector[String] =
    val b = Vector.newBuilder[String]
    requestFilters.foreach { case f: AsyncContainerRequestFilter => b += "request filter " + Names.of(f); case _ => () }
    params.foreach(p => if p.converter.isInstanceOf[AsyncParamConverter] then b += s"converter of ${p.name} (${Names.of(p.converter)})")
    if readerWaits then b += "body reader " + Names.of(reader)
    if method.returnsFuture then b += "the result, a Future"
    if method.suspended then b += "the result, by AsyncResponse"
    responseFilters.foreach { case f: AsyncContainerResponseFilter => b += "response filter " + Names.of(f); case _ => () }
    writerInterceptors.foreach { case w: AsyncWriterInterceptor => b += "writer interceptor " + Names.of(w); case _ => () }
    b.result()

  /** The chain rule of 8.2: each synchronous member before a chain's last waiting member, with that member. Reader
    * interceptors have no counterpart, so in a chain whose reader waits every one of them is such a member.
    */
  def blockingMembers: Vector[(String, String)] =
    val readers =
      if !readerWaits then Vector.empty
      else readerInterceptors.toVector.map(r => ("reader interceptor " + Names.of(r), "body reader " + Names.of(reader)))
    val writers =
      if lastWaitingWriter < 0 then Vector.empty
      else
        val last = "writer interceptor " + Names.of(writerInterceptors(lastWaitingWriter))
        writerInterceptors.toVector.take(lastWaitingWriter).collect { case w: WriterInterceptor => ("writer interceptor " + Names.of(w), last) }
    readers ++ writers

private object Forms:
  /** Each member in the array of its form, null in the other's; a member of neither form is a deployment error. */
  def split[S <: AnyRef, W <: AnyRef](members: Array[AnyRef], what: String)(using s: ClassTag[S], w: ClassTag[W]): (Array[S], Array[W]) =
    val sync    = s.newArray(members.length)
    val waiting = w.newArray(members.length)
    var i       = 0
    while i < members.length do
      members(i) match
        case m: S => sync(i) = m
        case m: W => waiting(i) = m
        case m    => throw new IllegalArgumentException(s"$what ${Names.of(m)} is neither synchronous nor a counterpart that waits")
      i += 1
    (sync, waiting)

/** The request as it goes through the stages (8.4: one object, carried from stage to stage, no thread-local). */
final class Exchange(val request: Request, val plan: Plan) extends RequestContext:
  // The runtime's: where the request is (7.1), so that a later turn continues there.
  var stage: Int                = 0
  var index: Int                = 0
  val args: Array[Any]          = new Array[Any](plan.slots)
  var instance: AnyRef | Null   = null
  var result: Any               = null
  var response: Response | Null = null
  var aborted: Response | Null  = null
  var mapped: Boolean           = false
  private var properties: mutable.HashMap[String, Any] | Null = null
  // The floor's (8.1).
  var execution: AnyRef | Null  = null
  var scope: RequestScope | Null = null
  var turns: Int                = 0
  var finished: Boolean         = false
  var ended: Boolean            = false

  def name: String                       = request.name
  def method: String                     = request.method
  def path: String                       = request.path
  def header(name: String): String | Null = request.headers.getOrElse(name, null)
  def property(name: String): Any        = if properties == null then null else properties.nn.getOrElse(name, null)
  def setProperty(name: String, value: Any): Unit =
    if properties == null then properties = mutable.HashMap.empty
    properties.nn(name) = value
  def abortWith(response: Response): Unit = aborted = response

object Stage:
  final val RequestFilters  = 3
  final val Instance        = 4
  final val Params          = 5
  final val Entity          = 6
  final val Call            = 7
  final val Result          = 8
  final val ResponseFilters = 9
  final val Write           = 10
  final val Complete        = 11
  final val Done            = 12

/** 7.5: the result becomes a response. */
object Results:
  def toResponse(ex: Exchange, result: Any): Response = result match
    case r: Response => r
    case ()          => new Response(204, null, null)
    case None        => new Response(204, null, null)
    case Some(v)     => new Response(200, v, ex.plan.method.produces)
    case v           => new Response(200, v, ex.plan.method.produces)

/** 7.6: the first mapper that handles the exception, else a 500 without an entity; a mapper that throws gives the same. */
object Mapping:
  def map(ex: Exchange, e: Throwable, trace: Boolean): Response =
    val mappers = ex.plan.mappers
    var i       = 0
    while i < mappers.length && !mappers(i).handles(e) do i += 1
    val written = ex.response != null && ex.response.nn.body != null
    val r =
      if i == mappers.length then new Response(500, null, null)
      else
        try mappers(i).toResponse(ex, e)
        catch case NonFatal(_) => new Response(500, null, null)
    if trace then
      Trace.line(ex.name, s"exception ${Names.of(e)}: ${if i == mappers.length then "no mapper" else "mapped"}, ${r.status}${if written then "; the body written before is dropped" else ""}")
    r

/** The pipeline of 7.1 with the waiting of 8.2. A synchronous stage is called and the pipeline goes on; a stage's future
  * that is complete is continued at once; one that is not ends the turn, and the request goes on from the floor's
  * `execute` in a later turn on its own execution (8.1). The synchronous path tests one element of the plan's arrays for
  * null per member, not the member's type, and allocates nothing for the mechanism (B-RS4).
  *
  * `viaFloor = false` is the counter-example of exp4-counterexample: it continues in the callback of whoever completed
  * the future, as `onComplete` with a parasitic context does.
  */
final class Runtime(val floor: Floor, val viaFloor: Boolean = true, val trace: Boolean = true):
  import Stage.*

  /** The deployment's problems on this floor: the chain rule of 8.2. */
  def problems(plans: Seq[Plan]): Vector[String] =
    if floor.canBlock then Vector.empty
    else
      for p <- plans.toVector; (member, waiting) <- p.blockingMembers
      yield s"${p.describe}: $member is synchronous and comes before $waiting, which waits; this platform cannot wait inside proceed()"

  /** The deployment report's notes on this floor: the members that wait inside their proceed(). */
  def notes(plans: Seq[Plan]): Vector[String] =
    if !floor.canBlock then Vector.empty
    else
      for p <- plans.toVector; (member, waiting) <- p.blockingMembers
      yield s"${p.describe}: $member waits inside its proceed() for $waiting; this platform blocks"

  def handle(ex: Exchange): Unit =
    ex.stage = RequestFilters
    ex.index = 0
    run(ex)

  /** Runs the pipeline from where the exchange is until the request waits or is done. An exception is mapped (7.6), and
    * the pipeline goes on from where `failed` put the exchange.
    */
  private def run(ex: Exchange): Unit =
    var again = true
    while again do
      again =
        try
          pipeline(ex)
          false
        catch
          case NonFatal(e) =>
            failed(ex, e)
            true

  /** The stages of 7.1 in order, in one method: each is entered when the exchange is at it, so that a later turn enters
    * here where the request waited (8.2). A wait records the stage and the position, and returns. B-RS4: on V8, a loop
    * that dispatched to a method per stage cost the synchronous path more than a tenth of its throughput; stages that
    * follow each other in one method cost what the code without the mechanism costs.
    */
  private def pipeline(ex: Exchange): Unit =
    val plan = ex.plan
    if ex.stage == RequestFilters then
      val sync = plan.syncRequestFilters
      while ex.index < sync.length && ex.aborted == null do
        val f = sync(ex.index)
        if f != null then f.filter(ex)
        else
          val waiting = plan.waitingRequestFilters(ex.index).filter(ex)
          if !waiting.isCompleted then return suspend(ex, waiting, "request filter " + Names.of(plan.requestFilters(ex.index)))
          waiting.value.get.get
        ex.index += 1
      ex.index = 0
      if ex.aborted != null then
        ex.response = ex.aborted
        ex.stage = ResponseFilters
      else ex.stage = Instance
    if ex.stage == Instance then
      ex.instance = plan.method.make(ex)
      ex.stage = Params
    if ex.stage == Params then
      val params = plan.params
      while ex.index < params.length do
        val raw = ex.request.pathParams(params(ex.index).name)
        val c   = plan.syncConverters(ex.index)
        if c != null then ex.args(ex.index) = c.fromString(ex, raw)
        else
          val waiting = plan.waitingConverters(ex.index).fromString(ex, raw)
          if !waiting.isCompleted then return suspend(ex, waiting, "converter of " + params(ex.index).name)
          ex.args(ex.index) = waiting.value.get.get
        ex.index += 1
      ex.index = 0
      ex.stage = Entity
    if ex.stage == Entity then
      if plan.reader != null then
        if !plan.readerWaits then ex.args(plan.params.length) = readNow(ex, 0)
        else
          val waiting = readWaiting(ex, 0)
          if !waiting.isCompleted then return suspend(ex, waiting, "the entity")
          ex.args(plan.params.length) = waiting.value.get.get
      ex.stage = Call
    if ex.stage == Call then
      val m = plan.method
      if m.suspended then
        ex.args(plan.params.length) = new Suspension(this, ex)
        m.invoke(ex.instance.nn, ex.args)
        if trace then Trace.line(ex.name, "waits for AsyncResponse.resume")
        return
      val r = m.invoke(ex.instance.nn, ex.args)
      // Whether the method returns a Future is known at deployment (9.4); the synchronous path does not test the result.
      if !m.returnsFuture then ex.result = r
      else
        val waiting = r.asInstanceOf[Future[Any]]
        if !waiting.isCompleted then return suspend(ex, waiting, "the result")
        ex.result = waiting.value.get.get
      ex.stage = Result
    if ex.stage == Result then
      ex.response = Results.toResponse(ex, ex.result)
      ex.stage = ResponseFilters
    if ex.stage == ResponseFilters then
      val sync = plan.syncResponseFilters
      while ex.index < sync.length do
        val f = sync(ex.index)
        if f != null then f.filter(ex, ex.response.nn)
        else
          val waiting = plan.waitingResponseFilters(ex.index).filter(ex, ex.response.nn)
          if !waiting.isCompleted then return suspend(ex, waiting, "response filter " + Names.of(plan.responseFilters(ex.index)))
          waiting.value.get.get
        ex.index += 1
      ex.index = 0
      ex.stage = Write
    if ex.stage == Write then
      if ex.response.nn.entity != null then
        if plan.lastWaitingWriter < 0 then writeNow(ex, 0)
        else
          val waiting = writeWaiting(ex, 0)
          if !waiting.isCompleted then return suspend(ex, waiting, "the writer chain")
          waiting.value.get.get
      ex.stage = Complete
    if ex.stage == Complete then
      // 7.1 stage 11: the instance is released when the response is complete, for a `Future` result too (8.3).
      ex.stage = Done
      if ex.instance != null then
        if trace then Trace.line(ex.name, "resource instance released")
        ex.instance = null
      floor.finish(ex)

  private def failed(ex: Exchange, e: Throwable): Unit =
    if ex.stage >= Complete then
      if trace then Trace.line(ex.name, s"exception ${Names.of(e)} after the response was complete")
    else if ex.mapped then
      // 7.6: the response of a mapper passes 9 and 10 once; what fails there is a 500 without an entity.
      if trace then Trace.line(ex.name, s"exception ${Names.of(e)} while the error response passes 9 and 10: 500 without an entity")
      ex.response = new Response(500, null, null)
      ex.stage = Complete
    else
      ex.mapped = true
      ex.response = Mapping.map(ex, e, trace)
      ex.stage = ResponseFilters
      ex.index = 0

  // --- Waiting (8.1, 8.2)

  /** The stage's future is not complete: the turn ends. When it completes, the request goes on in a later turn that
    * the floor's `execute` starts on the request's execution, never in the callback of whoever completed the future.
    */
  private def suspend(ex: Exchange, waiting: Future[Any], what: String): Unit =
    if trace then Trace.line(ex.name, "waits: " + what)
    waiting.onComplete { r =>
      if viaFloor then floor.execute(ex, () => resume(ex, r, what)) else resume(ex, r, what)
    }(using ExecutionContext.parasitic)

  private[exp4] def resume(ex: Exchange, r: Try[Any], what: String): Unit =
    r match
      case Success(v) =>
        if trace then Trace.line(ex.name, "continues after " + what)
        deliver(ex, v)
      case Failure(e) =>
        if trace then Trace.line(ex.name, s"continues after $what, which failed")
        failed(ex, e)
    run(ex)

  /** The value of the stage that waited, put where the stage would have put it. */
  private def deliver(ex: Exchange, v: Any): Unit = (ex.stage: @switch) match
    case RequestFilters | ResponseFilters => ex.index += 1
    case Params =>
      ex.args(ex.index) = v
      ex.index += 1
    case Entity =>
      ex.args(ex.plan.params.length) = v
      ex.stage = Call
    case Call =>
      ex.result = v
      ex.stage = Result
    case Write => ex.stage = Complete
    case _     => ()

  // --- The reader chain: reader interceptors, then one body reader (7.3)

  private[exp4] def readNow(ex: Exchange, from: Int): Any =
    val is = ex.plan.readerInterceptors
    if from == is.length then ex.plan.syncReader.nn.readFrom(ex, bodyOf(ex))
    else is(from).aroundReadFrom(new ReaderContext(this, ex, from, blocking = false))

  /** The chain whose reader waits: every reader interceptor comes before it and waits inside its proceed() (8.2). */
  private[exp4] def readWaiting(ex: Exchange, from: Int): Future[Any] =
    try
      val is = ex.plan.readerInterceptors
      if from == is.length then ex.plan.waitingReader.nn.readFrom(ex, bodyOf(ex))
      else Future.successful(is(from).aroundReadFrom(new ReaderContext(this, ex, from, blocking = true)))
    catch case NonFatal(e) => Future.failed(e)

  private def bodyOf(ex: Exchange): String = if ex.request.body == null then "" else ex.request.body.nn

  // --- The writer chain: writer interceptors, then the body writer (7.3)

  private[exp4] def writeNow(ex: Exchange, from: Int): Unit =
    val ws = ex.plan.syncWriterInterceptors
    if from == ws.length then ex.response.nn.body = ex.plan.writer.writeTo(ex, ex.response.nn)
    else ws(from).aroundWriteTo(new WriterContext(this, ex, from, blocking = false))

  /** Up to the last waiting member the chain runs in its waiting form; after it, as it would without one (8.2). */
  private[exp4] def writeWaiting(ex: Exchange, from: Int): Future[Unit] =
    try
      if from > ex.plan.lastWaitingWriter then
        writeNow(ex, from)
        Future.unit
      else
        val a = ex.plan.waitingWriterInterceptors(from)
        if a != null then a.aroundWriteTo(new AsyncWriterContext(this, ex, from))
        else
          ex.plan.syncWriterInterceptors(from).aroundWriteTo(new WriterContext(this, ex, from, blocking = true))
          Future.unit
    catch case NonFatal(e) => Future.failed(e)

private final class ReaderContext(rt: Runtime, ex: Exchange, from: Int, blocking: Boolean) extends ReaderInterceptorContext:
  def request: RequestContext = ex
  def proceed(): Any =
    if !blocking then rt.readNow(ex, from + 1)
    else
      // The rest of the chain runs first; only a future that is not complete makes proceed() wait (8.2).
      val rest = rt.readWaiting(ex, from + 1)
      if rest.isCompleted then rest.value.get.get
      else
        val member = Names.of(ex.plan.readerInterceptors(from))
        if rt.trace then Trace.line(ex.name, s"proceed() of $member waits for the rest of the chain")
        val v = rt.floor.await(ex, rest)
        if rt.trace then Trace.line(ex.name, s"proceed() of $member returns")
        v

private final class WriterContext(rt: Runtime, ex: Exchange, from: Int, blocking: Boolean) extends WriterInterceptorContext:
  def request: RequestContext = ex
  def response: Response      = ex.response.nn
  def proceed(): Unit =
    if !blocking then rt.writeNow(ex, from + 1)
    else
      val rest = rt.writeWaiting(ex, from + 1)
      if rest.isCompleted then rest.value.get.get
      else
        val member = Names.of(ex.plan.writerInterceptors(from))
        if rt.trace then Trace.line(ex.name, s"proceed() of $member waits for the rest of the chain")
        rt.floor.await(ex, rest)
        if rt.trace then Trace.line(ex.name, s"proceed() of $member returns")

private final class AsyncWriterContext(rt: Runtime, ex: Exchange, from: Int) extends AsyncWriterInterceptorContext:
  def request: RequestContext = ex
  def response: Response      = ex.response.nn
  def proceed(): Future[Unit] =
    if !rt.viaFloor || rt.floor.inTurnOf(ex) then rt.writeWaiting(ex, from + 1)
    else
      // Called from the callback of something the interceptor waited for: the rest of the chain is a later turn of the
      // request on its execution (8.1).
      val member = Names.of(ex.plan.writerInterceptors(from))
      val done   = Promise[Unit]()
      rt.floor.execute(ex, () => {
        if rt.trace then Trace.line(ex.name, s"continues the writer chain after $member")
        done.completeWith(rt.writeWaiting(ex, from + 1))
      })
      done.future

/** `@Suspended AsyncResponse`: `resume` from anywhere continues the request in a turn of its own execution. */
private final class Suspension(rt: Runtime, ex: Exchange) extends AsyncResponse:
  private var settled = false
  def resume(value: Any): Boolean         = settle(Success(value))
  def resume(failure: Throwable): Boolean = settle(Failure(failure))
  private def settle(r: Try[Any]): Boolean =
    if settled then false
    else
      settled = true
      if rt.viaFloor then rt.floor.execute(ex, () => rt.resume(ex, r, "AsyncResponse.resume"))
      else rt.resume(ex, r, "AsyncResponse.resume")
      true

/** A plan of synchronous members only, in the arrays of their traits; built for B-RS4. */
final class SyncPlan(val plan: Plan):
  val requestFilters: Array[ContainerRequestFilter]   = plan.requestFilters.map(_.asInstanceOf[ContainerRequestFilter])
  val converters: Array[ParamConverter]               = plan.params.map(_.converter.asInstanceOf[ParamConverter])
  val names: Array[String]                            = plan.params.map(_.name)
  val reader: MessageBodyReader | Null                = plan.reader.asInstanceOf[MessageBodyReader | Null]
  val responseFilters: Array[ContainerResponseFilter] = plan.responseFilters.map(_.asInstanceOf[ContainerResponseFilter])
  val writerInterceptors: Array[WriterInterceptor]    = plan.writerInterceptors.map(_.asInstanceOf[WriterInterceptor])

/** B-RS4's other side: the same stages for a plan without waiting members, as a runtime without the counterparts would
  * run them: arrays of the synchronous traits, straight-line code, no type test and no position kept in the exchange.
  */
final class SyncRuntime(floor: Floor):
  def prepare(plan: Plan): SyncPlan = new SyncPlan(plan)

  def handle(ex: Exchange, p: SyncPlan): Unit =
    try
      val rf = p.requestFilters
      var i  = 0
      while i < rf.length && ex.aborted == null do
        rf(i).filter(ex)
        i += 1
      if ex.aborted != null then ex.response = ex.aborted
      else
        val m = ex.plan.method
        ex.instance = m.make(ex)
        val cs = p.converters
        i = 0
        while i < cs.length do
          ex.args(i) = cs(i).fromString(ex, ex.request.pathParams(p.names(i)))
          i += 1
        if p.reader != null then ex.args(cs.length) = readNow(ex, p, 0)
        ex.result = m.invoke(ex.instance.nn, ex.args)
        ex.response = Results.toResponse(ex, ex.result)
      respond(ex, p)
    catch
      case NonFatal(e) =>
        ex.response = Mapping.map(ex, e, trace = false)
        try respond(ex, p)
        catch case NonFatal(_) => ex.response = new Response(500, null, null)
    ex.instance = null
    floor.finish(ex)

  private def respond(ex: Exchange, p: SyncPlan): Unit =
    val rs = p.responseFilters
    var i  = 0
    while i < rs.length do
      rs(i).filter(ex, ex.response.nn)
      i += 1
    if ex.response.nn.entity != null then writeNow(ex, p, 0)

  private[exp4] def readNow(ex: Exchange, p: SyncPlan, from: Int): Any =
    val is = ex.plan.readerInterceptors
    if from == is.length then p.reader.nn.readFrom(ex, if ex.request.body == null then "" else ex.request.body.nn)
    else is(from).aroundReadFrom(new SyncReaderContext(this, ex, p, from))

  private[exp4] def writeNow(ex: Exchange, p: SyncPlan, from: Int): Unit =
    val ws = p.writerInterceptors
    if from == ws.length then ex.response.nn.body = ex.plan.writer.writeTo(ex, ex.response.nn)
    else ws(from).aroundWriteTo(new SyncWriterContext(this, ex, p, from))

private final class SyncReaderContext(rt: SyncRuntime, ex: Exchange, p: SyncPlan, from: Int) extends ReaderInterceptorContext:
  def request: RequestContext = ex
  def proceed(): Any          = rt.readNow(ex, p, from + 1)

private final class SyncWriterContext(rt: SyncRuntime, ex: Exchange, p: SyncPlan, from: Int) extends WriterInterceptorContext:
  def request: RequestContext = ex
  def response: Response      = ex.response.nn
  def proceed(): Unit         = rt.writeNow(ex, p, from + 1)
