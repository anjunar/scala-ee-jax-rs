package com.anjunar.scalaee.rs.runtime.internal

import java.nio.charset.StandardCharsets.UTF_8

import scala.annotation.switch
import scala.collection.immutable.ArraySeq
import scala.collection.mutable
import scala.concurrent.{ExecutionContext, Future}
import scala.util.control.NonFatal

import com.anjunar.scalaee.reflection.{Constructor, Method, Property, Type}
import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.container.ResourceInfo
import com.anjunar.scalaee.rs.core.*
import com.anjunar.scalaee.rs.model.*
import com.anjunar.scalaee.rs.runtime.spi.*

// The pipeline of docs/ARCHITECTURE.md 7.1 as far as RS1 has it: matching (stage 2), the resource instance (4), the
// parameters (5), the call (7), the result as a response (8), the built-in writers (10), completion (11). The filters,
// the interceptors, the providers' readers and writers and the exception mappers come with RS2; the counterparts that
// wait with RS3. What RS1 has of 8.2 is the shape: the stages follow each other in one method, each entered when the
// call is at it (C38); a stage whose future is not complete records where the call is and ends the turn, and the floor's
// `execute` enters the same method there in a later turn (8.1). Two stages may wait in RS1: the body, and a result that
// is a `Future`. Whether a method's plan has them is decided at deployment (5.5); a request tests no member's type.

/** How one argument comes from the request (7.2), chosen at deployment. */
abstract class Binder:
  def bind(call: Call): Any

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
final class Converted(kind: Int, name: String, conversion: Conversion, encoded: Boolean, default: String | Null, label: String) extends Binder:
  private val notFound = kind == Source.Path || kind == Source.Query || kind == Source.Matrix
  private val lastOnly = kind == Source.Path && !conversion.isMany

  def bind(call: Call): Any =
    var values = call.values(kind, name, !encoded)
    if values.isEmpty && default != null then values = default.nn :: Nil
    // A variable that occurs twice in the templates: the method's value, the last one.
    if lastOnly && values.lengthCompare(1) > 0 then values = values.last :: Nil
    val value =
      try conversion.convert(values)
      catch
        case e: WebApplicationException => throw e
        case NonFatal(e)                => throw call.own(if notFound then 404 else 400, s"$label: ${e.getMessage}")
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
    case _ => call.dispatcher.application

/** The entity, through the built-in readers (7.3). */
final class EntityValue(tpe: Type) extends Binder:
  def bind(call: Call): Any = Entities.read(tpe, call.body, call.contentType)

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

/** What a resource method's result is, as the plan holds it (7.5). */
object Results:
  final val Empty    = 0
  final val Entity   = 1
  final val Optional = 2
  final val Response = 3

/** A resource method's plan (5.5): how its instance is made, how each argument is bound, how it is called, what its
  * result becomes, and which of its stages may wait.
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
    /** The types the entity's writer produces where they differ from what matching chose by the method's `@Produces`
      * (numbers as text/plain); null where matching's type is the answer.
      */
    val ownTypes: Seq[MediaType] | Null,
    /** `Any` or `AnyRef`: the writer is chosen by the value's class (5.5). */
    val byValue: Boolean
):
  /** The last media type parsed for a response, with its text: a request parses `Accept`'s choice once per change. */
  private var lastType: (String, MediaType) = ("", MediaType.WILDCARD_TYPE)

  def mediaType(text: String): MediaType =
    val last = lastType
    if last._1 == text then last._2
    else
      val parsed = MediaType.parse(text)
      lastType = (text, parsed)
      parsed

  def construct(call: Call): Any =
    val c = constructor
    if c == null then throw new IllegalStateException(s"the instance factory gave no instance of ${method.resource.descriptor.name}")
    c.newInstance(ArraySeq.unsafeWrapArray(Binders.all(constructorBinders, call))*)

  def invoke(instance: Any, args: Array[Any]): Any =
    val c = caller
    if c != null then c.call(instance, args) else target.invoke(instance, ArraySeq.unsafeWrapArray(args)*)

  /** The stages of this plan that may wait, for the deployment report (9.4). */
  def waits: Seq[String] = (if needsBody then Seq("the body") else Nil) ++ (if later then Seq("the result, a Future") else Nil)

/** What one deployment dispatches with. */
final class Dispatcher(val tree: Tree, val configuration: Configuration, val application: Application, val factory: InstanceFactory):
  def handle(exchange: RestExchange): Unit = new Call(this, exchange).run()

object Stage:
  final val Match    = 0
  final val Body     = 1
  final val BodyRead = 2
  final val Instance = 4
  final val Params   = 5
  final val Invoke   = 7
  final val Later    = 8
  final val Result   = 9
  final val Done     = 12

/** One request on its way through the stages (8.4: one object, carried from stage to stage, no thread-local). */
final class Call(val dispatcher: Dispatcher, val exchange: RestExchange):
  var stage: Int                    = Stage.Match
  var outcome: Outcome | Null       = null
  var plan: MethodPlan | Null       = null
  var body: Array[Byte]             = Call.NoBody
  var instance: Any                 = null
  private var lease: Lease | Null   = null
  private var args: Array[Any]      = Call.NoArgs
  private var result: Any           = null
  private var pending: Future[Any] | Null = null
  private var sent: Boolean         = false
  /** The exception the runtime made for a parameter or a malformed header: its message is the body (7.2). */
  private var ownError: Throwable | Null = null

  // ---------------------------------------------------------------------------------------------------------------
  // The stages

  /** Runs the stages from where the call is until it waits or is done; an exception becomes its response (7.6). */
  def run(): Unit =
    try pipeline()
    catch case NonFatal(e) => failed(e)

  private def pipeline(): Unit =
    if stage == Stage.Match then
      val o = dispatcher.tree(MatchRequest(exchange.method, exchange.rawPath, header("accept"), header("content-type")))
      outcome = o
      if o.chosen == null then return unmatched(o)
      plan = o.chosen.nn.spec.payload.asInstanceOf[MethodPlan]
      stage = Stage.Body
    val p = plan.nn
    if stage == Stage.Body then
      if p.needsBody && exchange.body.present then
        stage = Stage.BodyRead
        val f = exchange.body.bytes
        pending = f
        if !f.isCompleted then return suspend(f)
      else stage = Stage.Instance
    if stage == Stage.BodyRead then
      val f = pending.nn
      pending = null
      stage = Stage.Instance
      body = f.value.get.get.asInstanceOf[Array[Byte]]
    if stage == Stage.Instance then
      val l = dispatcher.factory.lease(p.method)
      if l != null then
        lease = l
        instance = l.instance
      else instance = p.construct(this)
      stage = Stage.Params
    if stage == Stage.Params then
      args = Binders.all(p.binders, this)
      stage = Stage.Invoke
    if stage == Stage.Invoke then
      result = p.invoke(instance, args)
      if p.later then
        stage = Stage.Later
        val f = result.asInstanceOf[Future[Any]]
        pending = f
        if !f.isCompleted then return suspend(f)
      else stage = Stage.Result
    if stage == Stage.Later then
      val f = pending.nn
      pending = null
      stage = Stage.Result
      result = f.value.get.get
    if stage == Stage.Result then
      respond(result)
      complete()

  /** Ends the turn; the call goes on where it is in a later turn of the request's own, from the floor's `execute`,
    * never in the callback of whoever completed the future (8.1, C42).
    */
  private def suspend(f: Future[Any]): Unit =
    f.onComplete(_ => exchange.execute(() => run()))(using ExecutionContext.parasitic)

  /** Matching's answers without a method (7.1, stage 2). */
  private def unmatched(o: Outcome): Unit =
    o.status match
      case 200 =>
        send(200, mutable.ArrayBuffer("allow" -> o.allow.mkString(", ")), Call.NoBody)
        complete()
      case 405 => throw new NotAllowedException(Response.of(405, "", Seq("allow" -> o.allow.mkString(", "))), null)
      case 406 => throw new NotAcceptableException()
      case 415 => throw new NotSupportedException()
      case 400 => throw own(400, o.notes.lastOption.getOrElse("a malformed request"))
      case _   => throw new NotFoundException()

  /** 7.5. */
  private def respond(value: Any): Unit =
    (plan.nn.result: @switch) match
      case Results.Empty  => send(204, mutable.ArrayBuffer.empty, Call.NoBody)
      case Results.Entity => entity(value)
      case Results.Optional =>
        val o = value.asInstanceOf[Option[Any]]
        if o.isEmpty then send(204, mutable.ArrayBuffer.empty, Call.NoBody) else entity(o.get)
      case _ =>
        if value == null then send(204, mutable.ArrayBuffer.empty, Call.NoBody) else response(value.asInstanceOf[Response])

  /** An entity in the type of 3.8, through the built-in writers. */
  private def entity(value: Any): Unit =
    if value == null then return send(204, mutable.ArrayBuffer.empty, Call.NoBody)
    val p     = plan.nn
    val o     = outcome.nn
    val types = if p.byValue then Entities.producibleOf(value) else p.ownTypes
    if types != null && types.isEmpty then throw new IllegalStateException(s"no body writer writes the class ${value.getClass.getName}")
    val chosen = if types == null then o.mediaType else Step3.responseType(types, o.accept)
    // 3.8: no acceptable type is 406 without an entity, as in matching.
    if chosen == null || chosen.isEmpty then throw new NotAcceptableException()
    Entities.write(value, p.mediaType(chosen.nn)) match
      case null      => throw new IllegalStateException(s"no body writer writes the class ${value.getClass.getName}")
      case (bytes, t) => send(200, mutable.ArrayBuffer("content-type" -> t.render), bytes)

  /** A `Response` as built; a body without a type gets the type matching chose. */
  private def response(r: Response): Unit =
    val headers = mutable.ArrayBuffer.from(r.headers)
    val bytes   = if r.body.isEmpty then Call.NoBody else r.body.getBytes(UTF_8)
    if bytes.length > 0 && !headers.exists(_._1.equalsIgnoreCase("content-type")) then
      val o    = outcome
      // The type matching chose; one left open there is 3.8 over the writers of a string, which write any type.
      val text =
        if o == null then MediaType.APPLICATION_OCTET_STREAM
        else if o.mediaType.nonEmpty then o.mediaType
        else
          Step3.responseType(Seq(MediaType.WILDCARD_TYPE), o.accept) match
            case null => throw new NotAcceptableException()
            case tpe  => tpe.nn
      val t    = MediaType.parse(text)
      headers += "content-type" -> (if t.mainType == "text" && t.charset.isEmpty then t.withCharset("UTF-8") else t).render
    send(r.status, headers, bytes)

  /** Writes the response once (8.5: RS1 writes it whole). `Content-Length` where the status has a body; a `HEAD` gets
    * the headers of the `GET` and no body (7.1).
    */
  private def send(status: Int, headers: mutable.ArrayBuffer[(String, String)], bytes: Array[Byte]): Unit =
    if status >= 200 && status != 204 && status != 304 && !headers.exists(_._1.equalsIgnoreCase("content-length")) then
      headers += "content-length" -> bytes.length.toString
    sent = true
    exchange.response.send(status, headers.toSeq, if exchange.method.equalsIgnoreCase("HEAD") then Call.NoBody else bytes)

  /** 7.6 without mappers, which come with RS2: a `WebApplicationException` is answered with its response, one of the
    * runtime's own with its message as the body; any other exception goes to the floor's report and is a 500 without
    * an entity.
    */
  private def failed(e: Throwable): Unit =
    if sent then exchange.report(e)
    else
      try
        e match
          case w: WebApplicationException =>
            if w eq ownError then
              val headers = mutable.ArrayBuffer.from(w.response.headers)
              headers += "content-type" -> "text/plain;charset=UTF-8"
              send(w.response.status, headers, String.valueOf(w.getMessage).getBytes(UTF_8))
            else response(w.response)
          case other =>
            exchange.report(other)
            send(500, mutable.ArrayBuffer.empty, Call.NoBody)
      catch
        case NonFatal(again) =>
          exchange.report(again)
          if !sent then send(500, mutable.ArrayBuffer.empty, Call.NoBody)
    complete()

  /** Stage 11: the instance is released, after the response. */
  private def complete(): Unit =
    stage = Stage.Done
    val l = lease
    if l != null then
      lease = null
      try l.release()
      catch case NonFatal(e) => exchange.report(e)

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
  // The request as the binders and the context types read it

  /** A header's values joined by `,`; empty where the request does not have it. */
  def header(name: String): String =
    exchange.headers.get(name) match
      case Some(vs) => if vs.lengthCompare(1) == 0 then vs.head else vs.mkString(",")
      case None     => ""

  private var parsedContentType: MediaType | Null = null
  private var contentTypeRead: Boolean            = false

  /** `Content-Type`, null where the request has none (matching answered 400 to one that does not parse). */
  def contentType: MediaType | Null =
    if !contentTypeRead then
      contentTypeRead = true
      val text = header("content-type")
      parsedContentType = if text.isEmpty then null else MediaType.parse(text)
    parsedContentType

  private var queryMaps: Array[Map[String, Seq[String]] | Null] | Null = null
  private var matrixMaps: Array[Map[String, Seq[String]] | Null] | Null = null
  private var formMaps: Array[Map[String, Seq[String]] | Null] | Null = null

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
    cached(queryMaps.nn, decoded)(PathText.grouped(PathText.pairs(exchange.rawQuery.getOrElse("")), decoded))

  /** The matrix parameters of the path's last segment. */
  def matrix(decoded: Boolean): Map[String, Seq[String]] =
    if matrixMaps == null then matrixMaps = new Array(2)
    cached(matrixMaps.nn, decoded)(PathText.grouped(PathText.matrix(PathText.segments(exchange.rawPath).last), decoded, plusIsSpace = false))

  /** The fields of a form entity; none where the request's type is not application/x-www-form-urlencoded. */
  def form(decoded: Boolean): Map[String, Seq[String]] =
    if formMaps == null then formMaps = new Array(2)
    cached(formMaps.nn, decoded) {
      val t = contentType
      if t == null || t.essence != MediaType.APPLICATION_FORM then Map.empty
      else PathText.grouped(PathText.pairs(new String(body, UTF_8)), decoded)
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
    case Source.Header => exchange.headers.getOrElse(name, Nil)
    case Source.Cookie => cookies.get(name).fold(Nil)(_.value :: Nil)
    case Source.Matrix => matrix(decoded).getOrElse(name, Nil)
    case _             => form(decoded).getOrElse(name, Nil)

  private var cookieMap: Map[String, Cookie] | Null = null

  /** The request's cookies (RFC 6265; RFC 2109's `$Path` and `$Domain` belong to the cookie before them). */
  def cookies: Map[String, Cookie] =
    if cookieMap == null then cookieMap = Call.parseCookies(exchange.headers.getOrElse("cookie", Nil))
    cookieMap.nn

  private var uriInfoView: UriInfo | Null         = null
  private var headersView: HttpHeaders | Null     = null
  private var requestView: Request | Null         = null
  private var securityView: SecurityContext | Null = null

  def uriInfo: UriInfo =
    if uriInfoView == null then uriInfoView = new UriInfoView(this)
    uriInfoView.nn

  def httpHeaders: HttpHeaders =
    if headersView == null then headersView = new HttpHeadersView(this)
    headersView.nn

  def request: Request =
    if requestView == null then requestView = new RequestView(exchange.method)
    requestView.nn

  def securityContext: SecurityContext =
    if securityView == null then
      securityView = exchange.attribute(ExchangeKey.Security).getOrElse(new NoSecurity(exchange.baseUri.getScheme == "https"))
    securityView.nn

object Call:
  val NoBody: Array[Byte] = new Array[Byte](0)
  val NoArgs: Array[Any]  = new Array[Any](0)

  def parseCookies(headers: Seq[String]): Map[String, Cookie] =
    val out                  = mutable.LinkedHashMap.empty[String, Cookie]
    var last: String | Null  = null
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
