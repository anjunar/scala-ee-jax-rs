package com.anjunar.scalaee.rs.rs0.server

import scala.collection.mutable
import scala.concurrent.{ExecutionContext, Future}
import scala.reflect.ClassTag
import scala.util.{Failure, Success}
import scala.util.control.NonFatal

import com.anjunar.scalaee.json.*
import com.anjunar.scalaee.json.mapper.{JsonMapper, View, WriteOptions}
import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.rs.rs0.api.*
import com.anjunar.scalaee.rs.rs0.common.*

// RS0's server side, reduced to what experiments 1, 2, 3 and 7 use (ARCHITECTURE.md 5 to 7, 9.5): the resource model
// built from Reflection's registry, a one-stage matcher, converted parameters, filters with name binding, exception
// mappers and JSON entities through the mapper, behind an in-memory call. The stages are synchronous; waiting stages are
// experiment 4's own runtime. Experiment 7 adds the seams of a module that supplies parameters and views (Glue);
// experiment 3 those of a CDI module: where instances come from, what calls a resource method, and a `Future` result
// that ends the turn, after which the request goes on in a turn the floor starts. Without a glue the server behaves as
// experiments 1 and 2 saw it.

enum ParameterSource:
  case Path, Query, Header, Entity, Bean

final class ResourceParameter(val name: String, val source: ParameterSource, val tpe: Type, val bean: Option[BeanPlan]):
  def show: String = source match
    case ParameterSource.Entity => s"entity: ${tpe.show}"
    case ParameterSource.Bean   => s"bean ${tpe.show}(${bean.fold("not described")(_.parameters.map(_.show).mkString(", "))})"
    case other                  => s"${other.toString.toLowerCase} '$name': ${tpe.show}"

final class BeanPlan(val descriptor: ClassDescriptor[?], val constructor: Constructor[?], val parameters: Vector[ResourceParameter])

final class ResourceMethod(
    val resource: ClassDescriptor[?],
    val method: Method[?],
    val inherited: Boolean,
    val httpMethod: String,
    val template: UriTemplate,
    val parameters: Vector[ResourceParameter],
    val produces: Seq[String],
    val consumes: Seq[String],
    val bindings: Set[String],
    val annotations: Seq[Annotation]
):
  def show: String =
    val media = (if consumes.isEmpty then "" else s" consumes ${consumes.mkString(",")}") + (if produces.isEmpty then "" else s" produces ${produces.mkString(",")}")
    val bound = if bindings.isEmpty then "" else s" bound ${bindings.toSeq.sorted.map(_.split('/').last.stripSuffix("#")).mkString(",")}"
    s"$httpMethod ${template.template} -> ${resource.name}.${method.name}(${parameters.map(_.show).mkString(", ")}): ${method.returnType.show}$media$bound"

/** `problemsByClass`: the same problems by the symbol of the resource class they belong to, for a module that reports
  * them on the class's bean (experiment 3, 12.3).
  */
final class ResourceModel(val methods: Vector[ResourceMethod], val problems: Vector[String], val problemsByClass: Map[String, Vector[String]] = Map.empty):
  def problemsOf(resource: ClassDescriptor[?]): Vector[String] = problemsByClass.getOrElse(resource.id.value, Vector.empty)

object ResourceModel:
  /** `classes` chooses the resource classes of one deployment among those the registry has (9.2); all by default. */
  def build(registry: ClassRegistry, classes: ClassDescriptor[?] => Boolean = _ => true): ResourceModel =
    val problems = mutable.ArrayBuffer.empty[String]
    val byClass  = mutable.LinkedHashMap.empty[String, Vector[String]]
    val roots = registry.annotatedWith[Path].filter(d => d.kind == ClassKind.Class && !d.modifiers.isAbstract && classes(d)).sortBy(_.fullName)
    val methods = roots.flatMap { d =>
      val before        = problems.size
      val classPath     = d.annotation[Path].fold("")(_.value)
      val classProduces = d.annotation[Produces].fold(Seq.empty[String])(_.value)
      val classConsumes = d.annotation[Consumes].fold(Seq.empty[String])(_.value)
      val classBindings = bindings(d.annotations)
      val found = d.methods.sortBy(m => (m.name, m.parameters.size)).flatMap { m =>
        val read = Annotated.read(m)
        val own  = read.method
        Annotated.httpMethod(own) match
          case Seq() => None
          case Seq(verb) =>
            val methodPath = Annotated.instances(own) { case p: Path => p.value }.headOption.getOrElse("")
            val template   = new UriTemplate(UriTemplate.join(classPath, methodPath))
            val params     = m.parameters.zip(read.parameters).map((mine, theirs) => parameter(registry, mine, theirs, problems, s"${d.name}.${m.name}")).toVector
            val named      = params.flatMap(p => if p.source == ParameterSource.Path then Seq(p.name) else p.bean.toSeq.flatMap(_.parameters.filter(_.source == ParameterSource.Path).map(_.name)))
            for v <- template.variables if !named.contains(v) do problems += s"${d.name}.${m.name}: the template's variable '$v' has no parameter"
            for n <- named if !template.variables.contains(n) do problems += s"${d.name}.${m.name}: the path parameter '$n' has no variable in ${template.template}"
            if params.count(_.source == ParameterSource.Entity) > 1 then problems += s"${d.name}.${m.name}: more than one entity parameter"
            val produces = Annotated.instances(own) { case p: Produces => p.value }.headOption.getOrElse(classProduces)
            val consumes = Annotated.instances(own) { case c: Consumes => c.value }.headOption.getOrElse(classConsumes)
            Some(new ResourceMethod(d, m, read.inherited, verb, template, params, produces, consumes, classBindings ++ bindings(own), own))
          case several =>
            problems += s"${d.name}.${m.name}: more than one HTTP method (${several.mkString(", ")})"
            None
      }
      if problems.size > before then byClass(d.id.value) = problems.drop(before).toVector
      found
    }
    new ResourceModel(methods.toVector, problems.toVector, byClass.toMap)

  /** The name-binding annotations among these: those whose class carries `@NameBinding`. */
  def bindings(annotations: Seq[Annotation]): Set[String] =
    annotations.filter(_.metaAnnotations.exists(_.instance.exists(_.isInstanceOf[NameBinding]))).map(_.annotationType.value).toSet

  private def parameter(registry: ClassRegistry, mine: Parameter, annotations: Seq[Annotation], problems: mutable.ArrayBuffer[String], where: String): ResourceParameter =
    def named(explicit: String): String = if explicit.isEmpty then mine.name else explicit
    val all = annotations.flatMap(_.instance)
    all.collectFirst {
      case p: PathParam   => new ResourceParameter(named(p.value), ParameterSource.Path, mine.tpe, None)
      case q: QueryParam  => new ResourceParameter(named(q.value), ParameterSource.Query, mine.tpe, None)
      case h: HeaderParam => new ResourceParameter(named(h.value), ParameterSource.Header, mine.tpe, None)
      case _: BeanParam =>
        val plan = mine.tpe.classSymbol.flatMap(registry.bySymbol).flatMap { d =>
          d.primaryConstructor.map(c => new BeanPlan(d, c, c.parameters.map(p => parameter(registry, p, p.declaredAnnotations, problems, s"$where, ${d.name}")).toVector))
        }
        if plan.isEmpty then problems += s"$where: the bean parameter class ${mine.tpe.show} is not described"
        new ResourceParameter(mine.name, ParameterSource.Bean, mine.tpe, plan)
    }.getOrElse(new ResourceParameter(mine.name, ParameterSource.Entity, mine.tpe, None))

// ---------------------------------------------------------------------------------------------------------------------
// The request side

final class RsRequest(val method: String, val uri: String, val headers: Seq[(String, String)] = Nil, val body: String = "")

final class RsResponse(val status: Int, val headers: Vector[(String, String)], val body: String):
  def show: String =
    s"$status${headers.map((n, v) => s" [$n: $v]").mkString}${if body.isEmpty then "" else " " + body}"

/** What a resource method or a mapper answers with when it sets more than an entity. */
final class Result(val status: Int, val entity: Any, val entityType: Type | Null, val headers: Seq[(String, String)])

object Result:
  def status(code: Int): Result = new Result(code, null, null, Nil)
  def of[T](code: Int, entity: T)(using t: TypeToken[T]): Result = new Result(code, entity, t.tpe, Nil)

class RestException(val status: Int, message: String) extends RuntimeException(message)

final class RequestContext(val request: RsRequest, val path: String, val query: Vector[(String, String)]):
  var aborted: Result | Null        = null
  var matched: ResourceMethod | Null = null
  val properties: mutable.Map[String, Any] = mutable.LinkedHashMap.empty
  def header(name: String): Option[String] = request.headers.collectFirst { case (n, v) if n.equalsIgnoreCase(name) => v }
  def abortWith(result: Result): Unit      = aborted = result

final class ResponseContext(var status: Int, val headers: mutable.ArrayBuffer[(String, String)], var entity: Any, var entityType: Type | Null)

trait ContainerRequestFilter:
  def filter(context: RequestContext): Unit

trait ContainerResponseFilter:
  def filter(context: RequestContext, response: ResponseContext): Unit

/** The class tag is given where a mapper class extends the trait with its exception class: the compiler writes it. */
trait ExceptionMapper[E <: Throwable](using val exceptionClass: ClassTag[E]):
  def toResponse(exception: E): Result

/** A parameter's value from the request as a whole (7.2, 10.7): a converter over one string, a binder, a body reader.
  * Chosen at deployment.
  */
trait ParameterSupplier:
  /** For the deployment report. */
  def describe: String
  def supply(context: RequestContext, variables: Map[String, String]): Any

/** The resource instance of one request (9.3), from stage 4 to stage 11 (7.1). */
trait Lease:
  def instance: Any
  def release(): Unit

/** What calls a resource method at stage 7 (7.1): Reflection's dispatcher, or CDI's invoker (12.3). */
trait Caller:
  /** For the deployment report. */
  def describe: String
  def call(instance: Any, arguments: Seq[Any]): Any

/** The seams experiment 7 needs of a module such as `scala-ee-jax-rs-json-mapper` (12.4): parameters it supplies,
  * chosen at deployment; the view a resource method's entities are read and written with; a step right before the
  * writer, after the response filters. Experiment 3 adds those of `scala-ee-jax-rs-cdi` (9.3, 12.3): the instances of
  * providers and resource classes, and the call. `Glue.none` leaves everything to the server's own rules.
  */
trait Glue:
  /** At deployment (9.3): a provider's one instance; null, and the server makes it through its constructor. */
  def provider(descriptor: ClassDescriptor[?]): AnyRef | Null = null

  /** At stage 4 of a request (7.1, 9.3): the resource instance, released at stage 11; null, and the server makes one
    * through the class's constructor and releases nothing.
    */
  def lease(method: ResourceMethod): Lease | Null = null

  /** At deployment: what calls this method at stage 7; null for Reflection's dispatcher. */
  def caller(method: ResourceMethod): Caller | Null = null

  /** At stage 1, once the request's context is made. */
  def entered(context: RequestContext): Unit = ()

  /** At deployment, once the model and the suppliers are made: the module's own problems (9.4). */
  def deploy(application: RestApplication): Seq[String] = Nil

  /** At deployment: what supplies this parameter, or null for the server's own rules. */
  def supplier(method: ResourceMethod, parameter: ResourceParameter): ParameterSupplier | Null = null

  /** The view this method's entities are written with; null for everything. */
  def view(method: ResourceMethod): View[?] | Null = null

  /** Right before the mapper writes the response's entity. */
  def beforeWrite(context: RequestContext, response: ResponseContext): Unit = ()

object Glue:
  val none: Glue = new Glue {}

/** A deployed application behind the in-memory seam (9.5): `call` is one request. */
final class RestApplication(registry: ClassRegistry, mapper: JsonMapper, glue: Glue = Glue.none, classes: ClassDescriptor[?] => Boolean = _ => true):
  val model: ResourceModel = ResourceModel.build(registry, classes)
  val notes: mutable.ArrayBuffer[String] = mutable.ArrayBuffer.empty

  private final class Bound[P](val provider: P, val priority: Int, val bindings: Set[String], val descriptor: ClassDescriptor[?])

  private val providers: Seq[Bound[Any]] =
    registry.annotatedWith[Provider].filter(_.kind == ClassKind.Class).sortBy(_.fullName).flatMap { d =>
      val made              = glue.provider(d)
      val instance: Option[Any] = if made != null then Some(made) else d.primaryConstructor.map(c => c.newInstance())
      instance.map(p => new Bound[Any](p, d.annotation[Priority].fold(5000)(_.value), ResourceModel.bindings(d.annotations), d))
    }

  private val requestFilters  = providers.filter(_.provider.isInstanceOf[ContainerRequestFilter]).sortBy(_.priority)
  private val responseFilters = providers.filter(_.provider.isInstanceOf[ContainerResponseFilter]).sortBy(-_.priority)

  /** The mappers with the class each maps, a subclass's before its superclass's (7.6). The class is read three ways and
    * the first two noted: from the provider's type argument and from `toResponse`'s parameter, both through Reflection,
    * which has a descriptor only for a described class; and from the class tag the mapper's trait takes.
    */
  private val mappers: Seq[(Class[?], ExceptionMapper[Throwable])] =
    val found = providers.filter(_.provider.isInstanceOf[ExceptionMapper[?]]).map { b =>
      val mapper     = b.provider.asInstanceOf[ExceptionMapper[Throwable]]
      val argument   = b.descriptor.typeArgumentsOf[ExceptionMapper[Throwable]].flatMap(_.headOption)
      val byArgument = argument.flatMap(_.classSymbol).flatMap(registry.bySymbol)
      val byMethod   = b.descriptor.methodsNamed("toResponse").flatMap(_.parameters.headOption).flatMap(_.tpe.classSymbol).flatMap(registry.bySymbol).headOption
      notes += s"${b.descriptor.name}: type argument ${argument.fold("unknown")(_.show)}, descriptor by type argument ${byArgument.fold("none")(_.name)}, by method ${byMethod.fold("none")(_.name)}, class tag ${mapper.exceptionClass.runtimeClass.getName.split('.').last}"
      (mapper.exceptionClass.runtimeClass: Class[?]) -> mapper
    }
    // A subclass's mapper first: fewer other mapped classes are assignable to it.
    found.sortBy((c, _) => found.count((other, _) => c.isAssignableFrom(other)))

  def providerNames: Seq[String] = providers.map(b => s"${b.descriptor.name} priority ${b.priority}${if b.bindings.isEmpty then "" else " bound"}")

  /** The glue's suppliers, per resource method one per parameter, null where the server's own rules apply. */
  private val suppliers: java.util.IdentityHashMap[ResourceMethod, Vector[ParameterSupplier | Null]] =
    val map = new java.util.IdentityHashMap[ResourceMethod, Vector[ParameterSupplier | Null]]()
    model.methods.foreach(m => map.put(m, m.parameters.map(p => glue.supplier(m, p))))
    map

  /** What supplies a parameter, for the deployment report: the glue's supplier, or the server's own rule. */
  def supplierOf(method: ResourceMethod, index: Int): String =
    val s = suppliers.get(method)(index)
    if s == null then "the server's own rules" else s.nn.describe

  /** The glue's callers, one per resource method, null where Reflection's dispatcher calls it. */
  private val callers: java.util.IdentityHashMap[ResourceMethod, Caller | Null] =
    val map = new java.util.IdentityHashMap[ResourceMethod, Caller | Null]()
    model.methods.foreach(m => map.put(m, glue.caller(m)))
    map

  /** What calls a resource method, for the deployment report. */
  def callerOf(method: ResourceMethod): String =
    val c = callers.get(method)
    if c == null then "Reflection's dispatcher" else c.nn.describe

  /** The deployment's problems beyond the model's (9.4): a path, query or header parameter whose type neither the
    * server's converters nor the glue supply; then the glue's own.
    */
  val deploymentProblems: Vector[String] =
    val unsupplied = for
      m      <- model.methods
      (p, i) <- m.parameters.zipWithIndex
      if suppliers.get(m)(i) == null && p.source != ParameterSource.Entity && p.source != ParameterSource.Bean && !Convert.supports(p.tpe)
    yield s"${m.resource.name}.${m.method.name}: the ${p.source.toString.toLowerCase} parameter '${p.name}' is a ${p.tpe.show}, which no converter supplies"
    unsupplied ++ glue.deploy(this)

  /** One request, answered in the caller's turn; a request whose `Future` result is not complete needs `handle`. */
  def call(request: RsRequest): RsResponse =
    var answer: RsResponse | Null = null
    handle(request, task => task())(r => answer = r)
    if answer == null then
      throw new IllegalStateException(s"${request.method} ${request.uri} waits for a Future that is not complete: handle it on a floor")
    answer.nn

  /** One request (9.5). A `Future` result that is not complete ends the turn (8.2): when it completes, stages 8 to 11
    * run in a turn that `execute` starts on the request's execution (8.1), never in the callback of whoever completed
    * it. `done` receives the response once it is written, after which the instance is released (stage 11).
    */
  def handle(request: RsRequest, execute: (() => Unit) => Unit)(done: RsResponse => Unit): Unit =
    val uri     = new java.net.URI(request.uri)
    val raw     = uri.getRawPath
    // A trailing slash matches as the path without it does (Spec 3.7.2: the final group may be '/').
    val context = new RequestContext(request, if raw.length > 1 && raw.endsWith("/") then raw.dropRight(1) else raw, Uris.parseQuery(uri.getRawQuery))
    glue.entered(context)
    val held = new Held
    def complete(result: Result): Unit =
      val response =
        try respond(context, result)
        finally held.release()
      done(response)
    val outcome =
      try process(context, held)
      catch case NonFatal(e) => mapped(e)
    outcome match
      case waiting: Future[?] =>
        waiting.onComplete { r =>
          execute { () =>
            val result =
              try
                r match
                  case Success(v) => toResult(context.matched.nn, v)
                  case Failure(e) => throw e
              catch case NonFatal(e) => mapped(e)
            complete(result)
          }
        }(using ExecutionContext.parasitic)
      case result: Result => complete(result)

  /** A request's resource instance once stage 4 has made it, released at stage 11 (7.1). */
  private final class Held:
    var lease: Lease | Null = null
    def release(): Unit =
      val l = lease
      lease = null
      if l != null then l.release()

  private def applies(b: Bound[Any], context: RequestContext): Boolean =
    b.bindings.isEmpty || (context.matched != null && b.bindings.subsetOf(context.matched.nn.bindings))

  private def process(context: RequestContext, held: Held): Result | Future[?] =
    val request  = context.request
    val byPath   = model.methods.flatMap(m => m.template.matches(context.path).map(m -> _)).sortBy(_._1.template.sortKey)
    if byPath.isEmpty then throw new RestException(404, "no resource for " + context.path)
    val best     = byPath.filter(_._1.template.sortKey == byPath.head._1.template.sortKey)
    val byMethod = best.filter(_._1.httpMethod == request.method)
    if byMethod.isEmpty then
      context.properties("allow") = best.map(_._1.httpMethod).distinct.sorted.mkString(", ")
      throw new RestException(405, "method not allowed")
    val contentType = context.header("Content-Type").map(_.takeWhile(_ != ';').trim)
    val byConsumes  = byMethod.filter((m, _) => m.consumes.isEmpty || contentType.forall(m.consumes.contains))
    if byConsumes.isEmpty then throw new RestException(415, "unsupported media type")
    val accept     = context.header("Accept").toSeq.flatMap(_.split(',')).map(_.takeWhile(_ != ';').trim).filter(_.nonEmpty)
    val byProduces = byConsumes.filter((m, _) => accept.isEmpty || accept.contains("*/*") || m.produces.isEmpty || m.produces.exists(accept.contains))
    if byProduces.isEmpty then throw new RestException(406, "not acceptable")
    val (method, variables) = byProduces.head
    context.matched = method

    for b <- requestFilters if context.aborted == null && applies(b, context) do b.provider.asInstanceOf[ContainerRequestFilter].filter(context)
    if context.aborted != null then return context.aborted.nn

    // Stage 4: the resource instance (9.3), before the parameters.
    val lease = glue.lease(method)
    held.lease = lease
    val instance =
      if lease != null then lease.instance
      else method.resource.primaryConstructor.getOrElse(throw new RestException(500, "no constructor")).newInstance()
    val supplied  = suppliers.get(method)
    val arguments = method.parameters.indices.map { i =>
      val s = supplied(i)
      if s == null then argument(method.parameters(i), context, variables) else s.nn.supply(context, variables)
    }
    // Stage 7: through the glue's caller, else Reflection's dispatcher.
    val caller = callers.get(method)
    val value  = if caller == null then method.method.asInstanceOf[Method[Any]].invoke(instance, arguments*) else caller.nn.call(instance, arguments)
    value match
      case f: Future[?] if Types.is(method.method.returnType, Types.FutureSym) =>
        f.value match
          case Some(Success(v)) => toResult(method, v)
          case Some(Failure(e)) => throw e
          case None             => f
      case v => toResult(method, v)

  /** Stage 8: the result becomes a response (7.5); a `Future`'s value as a value of its type argument. */
  private def toResult(method: ResourceMethod, value: Any): Result =
    val declared = method.method.returnType
    val tpe      = if Types.is(declared, Types.FutureSym) then declared.typeArguments.head else declared
    value match
      case r: Result                        => r
      case _ if Types.is(tpe, Types.UnitSym) => Result.status(204)
      case None                             => Result.status(204)
      case Some(v)                          => new Result(200, v, tpe.typeArguments.head, Nil)
      case v                                => new Result(200, v, tpe, Nil)

  private def argument(p: ResourceParameter, context: RequestContext, variables: Map[String, String]): Any =
    def converted(raw: Seq[String], status: Int): Any =
      try Convert.fromStrings(p.tpe, raw, p.name)
      catch
        case e: ConversionException => throw new RestException(status, s"${p.source.toString.toLowerCase} parameter '${p.name}': ${e.getMessage}")
        case e: MissingParameter    => throw new RestException(400, e.getMessage)
    p.source match
      case ParameterSource.Path   => converted(variables.get(p.name).toSeq, 404)
      case ParameterSource.Query  => converted(context.query.collect { case (n, v) if n == p.name => v }, 404)
      case ParameterSource.Header => converted(context.header(p.name).toSeq, 400)
      case ParameterSource.Bean =>
        val plan = p.bean.getOrElse(throw new RestException(500, "bean parameter class not described"))
        plan.constructor.asInstanceOf[Constructor[Any]].newInstance(plan.parameters.map(argument(_, context, variables))*)
      case ParameterSource.Entity =>
        val json =
          try Json.parse(context.request.body)
          catch case NonFatal(e) => throw new RestException(400, "the entity is not JSON")
        if Types.is(p.tpe, Types.StringSym) then context.request.body
        else mapper.read[Any](json)(using new TypeToken[Any](p.tpe))

  private def mapped(e: Throwable): Result =
    mappers.collectFirst { case (c, m) if c.isInstance(e) => m.toResponse(e) }.getOrElse {
      e match
        case r: RestException => Result.of(r.status, Json.Obj("status" -> Json.Num(r.status), "detail" -> Json.Str(r.getMessage)): Json)
        case other            => Result.status(500)
    }

  private def respond(context: RequestContext, result: Result): RsResponse =
    val response = new ResponseContext(result.status, mutable.ArrayBuffer.from(result.headers), result.entity, result.entityType)
    context.properties.get("allow").foreach(a => response.headers += "Allow" -> a.toString)
    for b <- responseFilters if applies(b, context) do b.provider.asInstanceOf[ContainerResponseFilter].filter(context, response)
    val body = response.entity match
      case null      => ""
      case s: String => s
      case j: Json   => j.render
      case other =>
        glue.beforeWrite(context, response)
        val view = if context.matched == null then null else glue.view(context.matched.nn)
        mapper.write(other, response.entityType.nn, view, WriteOptions.default).render
    val produced =
      if body.isEmpty then Nil
      // A type the result or a mapper set is kept (a problem document's, for one).
      else if response.headers.exists((n, _) => n.equalsIgnoreCase("Content-Type")) then Nil
      // Experiment 6: a String takes the matched method's first @Produces (Spec 3.8), text/plain without one.
      else if response.entity.isInstanceOf[String] then Seq("Content-Type" -> Option(context.matched).flatMap(_.nn.produces.headOption).getOrElse("text/plain"))
      else if response.entity.isInstanceOf[Json] then Seq("Content-Type" -> "application/json")
      else Seq("Content-Type" -> Option(context.matched).flatMap(_.nn.produces.headOption).getOrElse("application/json"))
    new RsResponse(response.status, (response.headers ++ produced).toVector, body)
