package com.anjunar.scalaee.rs.client.internal

import scala.collection.mutable
import scala.concurrent.Future

import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.reflection.intercept.ProxyHandler
import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.client.*
import com.anjunar.scalaee.rs.common.*
import com.anjunar.scalaee.rs.core.{Form, MediaType, Response}

// Proxies over annotated traits (docs/ARCHITECTURE.md 11.3): one plan per method, made when the proxy is created; every
// problem found then, all together; a call fills in values.

/** The client's own types, compared by their class symbols. */
object ClientTypes:
  private def sym[T](using t: TypeToken[T]): SymbolId = t.tpe.classSymbol.getOrElse(sys.error("no class symbol: " + t.tpe.show))

  val ResponseSym: SymbolId     = sym[Response]
  val CancellationSym: SymbolId = sym[Cancellation]

  private val textualSyms: Set[SymbolId] = Set(
    Types.StringSym, Types.IntSym, Types.LongSym, Types.ShortSym, Types.ByteSym, Types.DoubleSym, Types.FloatSym,
    Types.BooleanSym, Types.CharSym, Types.BigIntSym, Types.BigDecimalSym, Types.UuidSym
  )

  /** A type a proxy sends as its `toString` without a converter (11.3, A-RS3): the server's built-in types (7.2) and a
    * described enum, whose case the server reads by its name.
    */
  def textual(tpe: Type): Boolean = tpe.classSymbol match
    case Some(s) =>
      textualSyms.contains(s) || Reflection.registry.bySymbol(s).exists { case _: EnumDescriptor[?] => true; case _ => false }
    case None => false

  private def javaItems(v: Any): Iterator[Any] =
    val out = mutable.ArrayBuffer.empty[Any]
    v.asInstanceOf[java.lang.Iterable[Any]].forEach(x => out += x)
    out.iterator

  private val containers: Seq[(SymbolId, Any => Iterator[Any])] = Seq(
    Types.OptionSym                           -> (v => v.asInstanceOf[Option[Any]].iterator),
    Types.SeqSym                              -> (v => v.asInstanceOf[Iterable[Any]].iterator),
    sym[List[Any]]                            -> (v => v.asInstanceOf[Iterable[Any]].iterator),
    sym[Vector[Any]]                          -> (v => v.asInstanceOf[Iterable[Any]].iterator),
    sym[Set[Any]]                             -> (v => v.asInstanceOf[Iterable[Any]].iterator),
    sym[java.util.Optional[Any]]              -> (v => { val o = v.asInstanceOf[java.util.Optional[Any]]; if o.isPresent then Iterator.single(o.get) else Iterator.empty }),
    sym[java.util.List[Any]]                  -> javaItems,
    sym[java.util.Set[Any]]                   -> javaItems,
    sym[java.util.Collection[Any]]            -> javaItems
  )

  /** The element type of a container a parameter may be declared as, and how its elements are listed (A-RS3). */
  def container(tpe: Type): Option[(Type, Any => Iterator[Any])] =
    containers.iterator.flatMap((s, items) => Types.argumentOf(tpe, s).map(_ -> items)).nextOption()

enum ArgumentKind:
  case Path, Query, Matrix, Header, Cookie, Form, Entity, Cancel, Bean

/** A parameter of a trait's method: where its value goes; for the entity, the annotations its writer is given: the
  * parameter's, then the method's, so that a method's `@UseView` applies to an entity that names none (11.6).
  */
final class ArgumentPlan(
    val kind: ArgumentKind,
    val name: String,
    val tpe: Type,
    val annotations: Seq[Annotation] = Nil,
    /** The strings the value is sent as (A-RS3): by the client's converters, else the built-in conversion. */
    val strings: Any => Seq[String] = Convert.toStrings,
    /** A `@BeanParam`'s parts (since 1.1, the stack plan's A-RS9): each with the reader of its property. */
    val parts: Array[BeanPart] = Array.empty
):
  /** The plans that send values: this one, or a bean's parts, through nested beans. */
  def leaves: Seq[ArgumentPlan] = if kind == ArgumentKind.Bean then parts.toSeq.flatMap(_.plan.leaves) else Seq(this)

/** A part of a bean parameter: what it sends, and how its value is read from the bean, by the property of its name. */
final class BeanPart(val plan: ArgumentPlan, val read: Any => Any)

final class MethodPlan(
    val name: String,
    val verb: String,
    val template: UriTemplate,
    val arguments: Array[ArgumentPlan],
    val accept: Seq[String],
    val contentType: MediaType,
    /** The method's annotations, which the reader of its result is given (11.6). */
    val annotations: Seq[Annotation],
    /** The type the response is turned into: the method's result type without its `Future`. */
    val result: Type,
    val waits: Boolean,
    /** The type of the events' data where the method gives an `EventStream` (since 1.2, 11.8); else null. */
    val events: Type | Null = null
):
  def show: String =
    def one(a: ArgumentPlan): String = a.kind match
      case ArgumentKind.Entity => s"entity: ${a.tpe.show}"
      case ArgumentKind.Cancel => "cancellation"
      case ArgumentKind.Bean   => s"bean '${a.name}': ${a.tpe.show} (${a.parts.map(p => one(p.plan)).mkString(", ")})"
      case k                   => s"${k.toString.toLowerCase} '${a.name}': ${a.tpe.show}"
    val args = arguments.map(one).mkString(", ")
    s"$name: $verb ${template.template} ($args) -> ${if waits then "Future of " else ""}${result.show}${if accept.isEmpty then "" else " accepts " + accept.mkString(",")}"

  /** Sends the call with the arguments' values. A proxy's call waits where the method's result is no `Future`; a deferred
    * call (A-RS10) never waits, and its `cancellation` is used where the method has no `Cancellation` of its own. A
    * method that gives a stream of events sends nothing yet: each opening of the stream makes the call.
    */
  def call(target: WebTarget, values: Seq[Any], cancellation: Cancellation | Null = null, deferred: Boolean = false): Any =
    val client                      = target.client
    val path                        = mutable.Map.empty[String, String]
    val query                       = mutable.ArrayBuffer.empty[(String, String)]
    val matrix                      = mutable.ArrayBuffer.empty[(String, String)]
    val headers                     = mutable.ArrayBuffer.empty[(String, String)]
    val cookies                     = mutable.ArrayBuffer.empty[(String, String)]
    val form                        = mutable.ArrayBuffer.empty[(String, String)]
    var entity: Entity | Null       = null
    var cancel: Cancellation | Null = null
    var hasForm                     = false
    def put(a: ArgumentPlan, v: Any): Unit =
      a.kind match
        case ArgumentKind.Path   => path(a.name) = a.strings(v).headOption.getOrElse("")
        case ArgumentKind.Query  => a.strings(v).foreach(s => query += a.name -> s)
        case ArgumentKind.Matrix => a.strings(v).foreach(s => matrix += a.name -> s)
        case ArgumentKind.Header => a.strings(v).foreach(s => headers += a.name -> s)
        case ArgumentKind.Cookie => a.strings(v).foreach(s => cookies += a.name -> Proxies.cookieValue(a.name, s))
        case ArgumentKind.Form =>
          hasForm = true
          a.strings(v).foreach(s => form += a.name -> s)
        case ArgumentKind.Entity => entity = new Entity(v, a.tpe, contentType, a.annotations)
        case ArgumentKind.Cancel => cancel = v.asInstanceOf[Cancellation]
        // A bean's parts, each read from its property; a bean that is null sends none of them.
        case ArgumentKind.Bean =>
          if v == null then
            // A form bean that is null still makes the call a form's, as its declaration does.
            if a.leaves.exists(_.kind == ArgumentKind.Form) then hasForm = true
          else
            var j = 0
            while j < a.parts.length do
              val p = a.parts(j)
              put(p.plan, p.read(v))
              j += 1
    var i = 0
    while i < arguments.length do
      put(arguments(i), values(i))
      i += 1
    if hasForm then entity = new Entity(Form(form.toVector), Proxies.FormType, MediaType.APPLICATION_FORM_TYPE)
    // Matrix parameters belong to the path's last segment (UriBuilder.matrixParam), each part percent-encoded.
    val segments = template.expand(path.toMap) + matrix.map((n, v) => ";" + Uris.encode(n) + "=" + Uris.encode(v)).mkString
    val builder  = client.target(target.uri.stripSuffix("/") + segments).withQuery(target.query ++ query).request(accept*)
    headers.foreach((n, v) => builder.header(n, v))
    // One Cookie header with every pair (RFC 6265 5.4).
    if cookies.nonEmpty then builder.header("Cookie", cookies.map((n, v) => n + "=" + v).mkString("; "))
    if cancel == null then cancel = cancellation
    if cancel != null then builder.cancellation(cancel.nn)
    if events != null then
      // Nothing is sent, and nothing waits, before the stream is opened (11.8).
      val stream = builder.eventsFor(verb, entity, events.nn, annotations)
      return if waits || deferred then Future.successful(stream) else stream
    val future = builder.callFor(verb, entity, result, annotations)
    if waits || deferred then future else client.engine.await(future)

object Proxies:
  val FormType: Type = summon[TypeToken[Form]].tpe

  private def isBinding(a: Any): Boolean = a match
    case _: PathParam | _: QueryParam | _: HeaderParam | _: CookieParam | _: MatrixParam | _: FormParam | _: BeanParam | _: core.Context | _: container.Suspended => true
    case _ => false

  /** A cookie's value as RFC 6265 4.1.1 lets a `Cookie` header carry it: printable ASCII without a space, `"`, `,`, `;`
    * or `\`, so that a value cannot add a cookie. Any other is refused, as a header value with a line break is (14).
    */
  def cookieValue(name: String, value: String): String =
    var i = 0
    while i < value.length do
      val c = value.charAt(i)
      if c < 0x21 || c > 0x7e || c == '"' || c == ',' || c == ';' || c == '\\' then
        throw new IllegalArgumentException(s"the cookie '$name' has a value a Cookie header cannot carry: '$value'")
      i += 1
    value

  /** The plans of a trait, or its problems (11.3). For deferred calls (A-RS10) a result without `Future` is no problem
    * where the platform cannot wait, since nothing waits.
    */
  def plans(descriptor: ClassDescriptor[?], client: Client, deferred: Boolean = false): Either[Vector[String], Map[String, MethodPlan]] =
    val problems      = mutable.ArrayBuffer.empty[String]
    val contracts = com.anjunar.scalaee.rs.model.ContractSource.discovered()
    val annotations = Annotated.classAnnotations(descriptor, contracts)
    val classPath = Annotated.instances(annotations) { case p: Path => p.value }.headOption.getOrElse("")
    val classProduces = Annotated.instances(annotations) { case p: Produces => p.value }.headOption.getOrElse(Seq.empty)
    val classConsumes = Annotated.instances(annotations) { case c: Consumes => c.value }.headOption.getOrElse(Seq.empty)
    // One string may list several types separated by commas, as on the server (3.5).
    def listed(values: Seq[String]): Seq[String] =
      values.flatMap(v => MediaType.splitOutsideQuotes(v, ',').map(_.trim)).filter(_.nonEmpty).distinct
    val plans = descriptor.methods.filter(_.modifiers.isAbstract).sortBy(m => (m.name, m.parameters.size)).flatMap { m =>
      val where = s"${descriptor.name}.${m.name}"
      val read  = Annotated.read(descriptor, m, contracts)
      Annotated.httpMethod(read.method) match
        case Seq() =>
          problems += s"$where: an abstract method without an HTTP method"
          None
        case Seq(verb) =>
          val methodPath = Annotated.instances(read.method) { case p: Path => p.value }.headOption.getOrElse("")
          val template   = new UriTemplate(UriTemplate.join(classPath, methodPath))
          val (result, waits) = Types.argumentOf(m.returnType, Types.FutureSym) match
            case Some(inner) => (inner, true)
            case None        => (m.returnType, false)
          val events = Types.argumentOf(result, Types.EventStreamSym).orNull
          // A stream of events is one whatever the trait produces (8.6).
          val produces   = listed(Annotated.instances(read.method) { case p: Produces => p.value }.headOption.getOrElse(if events != null then Seq(MediaType.SERVER_SENT_EVENTS) else classProduces))
          val consumes   = listed(Annotated.instances(read.method) { case c: Consumes => c.value }.headOption.getOrElse(classConsumes))
          def parsed(text: String, what: String): MediaType =
            try MediaType.parse(text)
            catch
              case e: IllegalArgumentException =>
                problems += s"$where: $what names a media type that does not parse: '$text'"
                MediaType.APPLICATION_JSON_TYPE
          val content = parsed(consumes.headOption.getOrElse(MediaType.APPLICATION_JSON), "@Consumes")
          // A value the call sends, by the parameter annotation of a method's parameter or of a bean's part; `what`
          // names it in a problem. A bean's class is planned once per method, and one that contains itself is refused.
          def bound(name: String, tpe: Type, annotations: Seq[Annotation], what: String, beans: List[SymbolId]): Option[ArgumentPlan] =
            def named(explicit: String): String = if explicit.isEmpty then name else explicit
            def converted(kind: ArgumentKind, name: String): ArgumentPlan =
              client.stringsOf(tpe, annotations) match
                case Some(strings) => new ArgumentPlan(kind, name, tpe, Nil, strings)
                case None =>
                  problems += s"$where: $what of type ${tpe.show} has no conversion to a string: register a ParamConverterProvider for it"
                  new ArgumentPlan(kind, name, tpe)
            // A value a client cannot send: a problem, and an inert plan, since the trait gets no proxy.
            def refused(annotation: String): ArgumentPlan =
              problems += s"$where: $what carries $annotation, which a client trait does not take"
              new ArgumentPlan(ArgumentKind.Cancel, name, tpe)
            annotations.flatMap(_.instance).collectFirst {
              case a: PathParam   => converted(ArgumentKind.Path, named(a.value))
              case a: QueryParam  => converted(ArgumentKind.Query, named(a.value))
              case a: MatrixParam => converted(ArgumentKind.Matrix, named(a.value))
              case a: FormParam   => converted(ArgumentKind.Form, named(a.value))
              case a: HeaderParam =>
                if client.engine.forbidsHeaders && Headers.isForbidden(named(a.value)) then
                  problems += s"$where: the header '${named(a.value)}' cannot be set in a browser"
                converted(ArgumentKind.Header, named(a.value))
              case a: CookieParam =>
                if client.engine.forbidsHeaders && Headers.isForbidden("Cookie") then
                  problems += s"$where: the cookie '${named(a.value)}' cannot be set in a browser, whose cookies are its own"
                converted(ArgumentKind.Cookie, named(a.value))
              case _: BeanParam          => bean(name, tpe, what, beans)
              case _: core.Context       => refused("@Context")
              case _: container.Suspended => refused("@Suspended")
            }
          // `@BeanParam` (A-RS9): the class's primary constructor's parameters and its members that carry a parameter
          // annotation, as the server binds them (7.2), each read from the bean by the property of its name, as
          // `Links` reads them (12.6).
          def bean(name: String, tpe: Type, what: String, beans: List[SymbolId]): ArgumentPlan =
            def inert = new ArgumentPlan(ArgumentKind.Cancel, name, tpe)
            tpe.classSymbol.flatMap(Reflection.registry.bySymbol) match
              case None =>
                problems += s"$where: $what is a bean parameter whose class ${tpe.show} is not described by Reflection"
                inert
              case Some(bd) if beans.contains(bd.id) =>
                problems += s"$where: $what is a bean parameter whose class ${bd.name} contains itself"
                inert
              case Some(bd) =>
                val members = bd.primaryConstructor.toSeq.flatMap(_.parameters).map(c => (c.name, c.tpe, c.declaredAnnotations, true)) ++
                  bd.properties.filter(q => q.constructorParameter.isEmpty && q.declaredAnnotations.exists(_.instance.exists(isBinding)))
                    .map(q => (q.name, q.tpe, q.declaredAnnotations, false))
                if bd.primaryConstructor.isEmpty && members.isEmpty then
                  problems += s"$where: $what is a bean parameter whose class ${bd.name} has no primary constructor"
                val parts = members.map { (n, t, annotations, constructor) =>
                  val partWhat = s"the ${if constructor then "constructor's parameter" else "member"} '$n' of the bean ${bd.name}"
                  val plan = bound(n, t, annotations, partWhat, bd.id :: beans).getOrElse {
                    problems += s"$where: $partWhat has no parameter annotation"
                    new ArgumentPlan(ArgumentKind.Cancel, n, t)
                  }
                  val read: Any => Any = bd.property(n).filter(_.isReadable) match
                    case Some(property) => v => property.asInstanceOf[Property[Any, Any]].get(v)
                    case None =>
                      problems += s"$where: $partWhat is no property the client can read: declare it a val"
                      _ => null
                  new BeanPart(plan, read)
                }
                new ArgumentPlan(ArgumentKind.Bean, name, tpe, Nil, Convert.toStrings, parts.toArray)
          val arguments = m.parameters.zip(read.parameters).map { (p, annotations) =>
            bound(p.name, p.tpe, annotations, s"the parameter '${p.name}'", Nil).getOrElse {
              if Types.is(p.tpe, ClientTypes.CancellationSym) then new ArgumentPlan(ArgumentKind.Cancel, p.name, p.tpe)
              else
                if !client.canWrite(p.tpe, content) then problems += s"$where: no registered provider writes ${p.tpe.show} as '${content.render}'"
                new ArgumentPlan(ArgumentKind.Entity, p.name, p.tpe, annotations ++ read.method)
            }
          }.toArray
          val leaves = arguments.toSeq.flatMap(_.leaves)
          val named  = leaves.filter(_.kind == ArgumentKind.Path).map(_.name)
          for v <- template.variables if !named.contains(v) do problems += s"$where: the template's variable '$v' has no parameter"
          for n <- named if !template.variables.contains(n) do problems += s"$where: the path parameter '$n' has no variable in ${template.template}"
          for n <- named.diff(named.distinct).distinct do problems += s"$where: more than one value for the path parameter '$n'"
          val entities = arguments.count(_.kind == ArgumentKind.Entity)
          if entities > 1 then problems += s"$where: more than one entity parameter"
          if entities > 0 && leaves.exists(_.kind == ArgumentKind.Form) then problems += s"$where: an entity parameter beside form parameters"
          if !waits && !deferred && events == null && !client.engine.canBlock then problems += s"$where: its result is not a Future, and this platform cannot wait for a call"
          val entityType = Types.argumentOf(result, Types.OptionSym).getOrElse(result)
          val readsText  = produces.headOption.getOrElse(MediaType.APPLICATION_JSON)
          val reads      = parsed(readsText, "@Produces")
          if events != null then
            if !Types.is(events.nn, Types.StringSym) && !client.canRead(events.nn, MediaType.APPLICATION_JSON_TYPE) then
              problems += s"$where: no registered provider reads the events of type ${events.nn.show} from '${MediaType.APPLICATION_JSON}'"
          else if !Types.is(entityType, Types.UnitSym) && !Types.is(entityType, ClientTypes.ResponseSym) && !client.canRead(entityType, reads) then
            problems += s"$where: no registered provider reads ${entityType.show} from '$readsText'"
          Some(m.id.value -> new MethodPlan(m.name, verb, template, arguments, produces, content, read.method, result, waits, events))
        case several =>
          problems += s"$where: more than one HTTP method (${several.mkString(", ")})"
          None
    }
    if problems.nonEmpty then Left(problems.toVector) else Right(plans.toMap)

  def describe(tpe: Type): ClassDescriptor[?] =
    tpe.classSymbol.flatMap(Reflection.registry.bySymbol)
      .getOrElse(throw new DeploymentException(Seq(s"${tpe.show} is not described: a client trait carries @RestClient")))

  def create[T](target: WebTarget, t: TypeToken[T]): T =
    val registry   = Reflection.registry
    val descriptor = describe(t.tpe)
    val shape = registry.proxies.proxyability(descriptor) match
      case Right(s)     => s
      // Without @RestClient a trait may still be described, for an annotation of a member (Reflection 1.1, its RR-V1).
      case Left(_) if !descriptor.isAnnotated[RestClient] =>
        throw new DeploymentException(Seq(s"${t.tpe.show}: no proxy: a client trait carries @RestClient"))
      case Left(reason) => throw new DeploymentException(Seq(s"${descriptor.name}: no proxy: $reason"))
    val byMember = plans(descriptor, target.client) match
      case Right(p)       => p
      case Left(problems) => throw new DeploymentException(problems)
    val handler = new ProxyHandler:
      def invoke(proxy: AnyRef, member: Member, arguments: Seq[Any]): Any =
        byMember.get(member.id.value) match
          case Some(plan) => plan.call(target, arguments)
          case None       => throw new UnsupportedOperationException(s"${descriptor.name}.${member.name} is not a call of the service")
    registry.proxies.newTargetless(shape, handler).asInstanceOf[T]
