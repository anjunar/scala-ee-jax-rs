package com.anjunar.scalaee.rs.runtime.internal

import scala.collection.mutable
import scala.util.control.NonFatal

import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.common.{Annotated, EntityProblem, EntityProviders, Nearness, Types => Shared}
import com.anjunar.scalaee.rs.container.Suspended
import com.anjunar.scalaee.rs.core.{Context, Feature, MediaType}
import com.anjunar.scalaee.rs.ext.{AsyncMessageBodyReader, AsyncParameterBinder, DeclaredParameter, MessageBodyReader, MessageBodyWriter, MethodBinder, ParamConverterProvider, ParameterBinder}
import com.anjunar.scalaee.rs.model.*

// The resource model built from Reflection's registry (docs/ARCHITECTURE.md 5.2, 5.3) and checked while it is built
// (9.4): every problem is collected, with the class and the method it belongs to (C54), and none stops the others
// from being found.

/** The model with what deployment decided for it: each converted parameter's conversion, each bound parameter's
  * binder, the problems, and for those that a missing provider may cause, what they want (F-C2-2).
  */
final class BuiltModel(
    val model: ResourceModel,
    val problems: Vector[DeploymentProblem],
    val conversions: java.util.IdentityHashMap[ResourceParameter, Conversion],
    val binders: java.util.IdentityHashMap[ResourceParameter, AnyRef],
    val wanting: java.util.IdentityHashMap[DeploymentProblem, Wanted] = new java.util.IdentityHashMap()
)

/** A kind of provider whose absence a problem of the model may come from (F-C2-2): a parameter that no converter makes
  * or that is read as the entity, an entity that no reader reads, a result that no writer writes. CDI's validation
  * bootstrap leaves out a provider that it cannot make without the container, and with it what that provider serves.
  */
enum ProviderKind:
  case Reader, Writer, Converter, Binder

object ProviderKind:
  private def sym[T](using t: TypeToken[T]): SymbolId = t.tpe.classSymbol.getOrElse(sys.error("no class symbol: " + t.tpe.show))
  private val kinds: Seq[(SymbolId, Set[ProviderKind])] = Seq(
    sym[MessageBodyReader[Any]]      -> Set(Reader),
    sym[AsyncMessageBodyReader[Any]] -> Set(Reader),
    sym[MessageBodyWriter[Any]]      -> Set(Writer),
    sym[ParamConverterProvider]      -> Set(Converter),
    sym[ParameterBinder[Any]]        -> Set(Binder),
    sym[AsyncParameterBinder[Any]]   -> Set(Binder),
    // A feature registers providers of any kind.
    sym[Feature] -> ProviderKind.values.toSet
  )

  private val feature = sym[Feature]

  /** The kinds a provider class is, by its base types; a feature's only where `features`. */
  def of(d: ClassDescriptor[?], features: Boolean = true): Set[ProviderKind] =
    val symbols = d.baseTypes.flatMap(_.classSymbol).toSet
    kinds.collect { case (s, k) if symbols.contains(s) && (features || s != feature) => k }.flatten.toSet

/** What a problem that missing providers may cause wants (F-C2-2): for each of its uses, a provider of one of the
  * kinds; a body reader or writer only where its type is the entity's or the result's, or one of their base types, or
  * says nothing (7.3), as deployment chooses one. A converter or a binder answers by the type it is asked about, so any
  * may be the one. A feature may register any of them, but where `features` is false it does not count: a type the
  * JSON mapper cannot map is reported although the application's feature, which registers the mapper's, is left out.
  */
final class Wanted(uses: Seq[(Set[ProviderKind], Type | Null)], lookup: TypeLookup, features: Boolean = true):
  /** Whether the providers together may be all that is wanted: one may read what another writes. */
  def mayBe(providers: Iterable[ClassDescriptor[?]]): Boolean =
    uses.forall((kinds, entity) => providers.exists(serves(_, kinds, entity)))

  private def serves(provider: ClassDescriptor[?], kinds: Set[ProviderKind], entity: Type | Null): Boolean =
    def fits(arguments: Option[Seq[Type]]): Boolean =
      entity == null || arguments.flatMap(_.headOption).forall(t => Nearness.distance(entity.nn, t, lookup) != Nearness.No)
    ProviderKind.of(provider, features).exists { k =>
      kinds.contains(k) && (k match
        case ProviderKind.Reader => fits(provider.typeArgumentsOf[MessageBodyReader[Any]].orElse(provider.typeArgumentsOf[AsyncMessageBodyReader[Any]]))
        case ProviderKind.Writer => fits(provider.typeArgumentsOf[MessageBodyWriter[Any]])
        case _                   => true)
    }

object Wanted:
  /** What a problem of the types that are read and written wants (12.4, since 1.2): an entity's reader or binder, a
    * result's writer, for every use the problem stands for.
    */
  def of(problem: EntityProblem, lookup: TypeLookup): Wanted =
    new Wanted(problem.uses.map(u => (if u.reads then Set(ProviderKind.Reader, ProviderKind.Binder) else Set(ProviderKind.Writer), u.tpe)), lookup, features = false)

/** A parameter binder as deployment holds it (10.7): the instance, in either form, and its name for the report. */
final class BinderMember(val instance: AnyRef, val name: String):
  def binds(tpe: Type, annotations: Seq[Annotation]): Boolean = instance match
    case b: ParameterBinder[?]      => b.binds(tpe, annotations)
    case b: AsyncParameterBinder[?] => b.binds(tpe, annotations)
    case _                          => false

  /** A resource method's parameter (since 1.1): a [[MethodBinder]] sees the method, any other binder the parameter. */
  def binds(offer: Offer): Boolean = instance match
    case b: MethodBinder => b.binds(offer.httpMethod, offer.parameter, offer.parameters)
    case _               => binds(offer.parameter.tpe, offer.parameter.annotations)

/** A resource method's parameter as deployment offers it to the binders, with its method (10.7, since 1.1). */
final class Offer(val httpMethod: String, val parameter: DeclaredParameter, val parameters: Seq[DeclaredParameter])

final class ModelBuilder(registry: ClassRegistry, converters: Converters, entities: EntityProviders, runtimeMakesResources: Boolean, binders: Seq[BinderMember] = Nil):
  import Types.*

  private lazy val contracts = ContractSource.discovered(registry)

  private val problems    = mutable.ArrayBuffer.empty[DeploymentProblem]
  private val conversions = new java.util.IdentityHashMap[ResourceParameter, Conversion]()
  private val bound       = new java.util.IdentityHashMap[ResourceParameter, AnyRef]()
  private val wanting     = new java.util.IdentityHashMap[DeploymentProblem, Wanted]()

  private def problem(message: String, resource: ClassDescriptor[?] | Null = null, method: Method[?] | Null = null): Unit =
    problems += new DeploymentProblem(message, Option(resource), Option(method))

  /** A problem that a missing provider of one of the kinds may cause (F-C2-2). */
  private def lacking(kinds: Set[ProviderKind], entity: Type | Null, message: String, resource: ClassDescriptor[?], method: Method[?] | Null): Unit =
    val p = new DeploymentProblem(message, Option(resource), Option(method))
    problems += p
    wanting.put(p, new Wanted(Seq(kinds -> entity), registry))

  /** Whether the class is a root resource class: a concrete class that declares `@Path`, or inherits it from a base
    * class or, since 1.1, from a trait it implements (this project's additions to Spec 3.6, which inherits no annotation
    * of a class or an interface; 5.3, R-RS9; the stack plan's A-RS8): one trait declares a service for the server that
    * implements it and for a client that calls it. RESTEasy takes `@Path` from an interface too.
    */
  def isRoot(d: ClassDescriptor[?]): Boolean =
    val definitions = ContractSource.forClass(d, contracts)
    val concrete = d.kind == ClassKind.Class && !d.modifiers.isAbstract
    val suppliedContract = !runtimeMakesResources && definitions.exists(_.descriptor.id == d.id)
    (concrete || suppliedContract) && (d.annotations.exists(isPath) || definitions.nonEmpty)

  private def isPath(a: Annotation): Boolean = a.instance.exists(_.isInstanceOf[Path])

  /** A class with more than one path among the `@Path`s it declares and inherits (the stack plan's A-RS8): a deployment
    * problem, since a resource class has one path. The same path written twice is one.
    */
  private def onePath(d: ClassDescriptor[?]): Unit =
    val paths = Annotated.classAnnotations(d, contracts).flatMap(a => a.instance.collect { case p: Path => a -> p.value })
    if paths.map((_, v) => v.stripPrefix("/").stripSuffix("/")).distinct.size > 1 then
      def where(a: Annotation): String =
        if a.isInherited then a.source.simpleName else "the class"
      problem(s"${d.name}: more than one @Path, ${paths.map((a, v) => s"'$v' on ${where(a)}").mkString(", ")}; a resource class has one path, on itself or on one of its traits or base classes (5.3)", d)

  def build(applicationPath: String, candidates: Seq[ClassDescriptor[?]]): BuiltModel =
    val classes = candidates.filter(isRoot).map(resourceClass)
    new BuiltModel(new ResourceModel(applicationPath, classes), problems.toVector, conversions, bound, wanting)

  /** Problems of a class that the deployment lists as a resource but that is none. */
  def notARoot(d: ClassDescriptor[?]): Unit =
    problem(s"${d.name}: listed as a resource class, but it is no concrete class with @Path", d)

  private def instances[A](annotations: Seq[Annotation])(pick: PartialFunction[Any, A]): Seq[A] = Annotated.instances(annotations)(pick)

  // Each string may list several types separated by commas (3.5); a quoted parameter value may hold a comma.
  private def mediaTypes(values: Seq[String], what: String, d: ClassDescriptor[?], m: Method[?] | Null): Seq[MediaType] =
    values
      .flatMap(v => MediaType.splitOutsideQuotes(v, ',').map(_.trim))
      .flatMap { v =>
        try Seq(MediaType.parse(v))
        catch
          case e: IllegalArgumentException =>
            problem(s"${where(d, m)}: '$v' of $what is not a media type", d, m)
            Nil
      }
      .distinct

  private def where(d: ClassDescriptor[?], m: Method[?] | Null): String = if m == null then d.name else s"${d.name}.${m.nn.name}"

  private def template(text: String, d: ClassDescriptor[?], m: Method[?] | Null): PathTemplate =
    try PathTemplate.parse(text)
    catch
      case e: IllegalArgumentException =>
        problem(s"${where(d, m)}: ${e.getMessage}", d, m)
        PathTemplate.Empty

  private def resourceClass(d: ClassDescriptor[?]): ResourceClass =
    onePath(d)
    val annotations = Annotated.classAnnotations(d, contracts)
    val classPath = template(instances(annotations) { case p: Path => p.value }.headOption.getOrElse(""), d, null)
    val produces  = mediaTypes(instances(annotations) { case p: Produces => p.value }.headOption.getOrElse(Seq.empty), "@Produces", d, null)
    val consumes  = mediaTypes(instances(annotations) { case c: Consumes => c.value }.headOption.getOrElse(Seq.empty), "@Consumes", d, null)
    val classEncoded = d.isAnnotated[Encoded]
    // 10.4: no injection into fields or setters; @Context only on parameters (Q-RS7).
    for p <- d.properties if p.constructorParameter.isEmpty do
      val bindings = p.declaredAnnotations.filter(a => a.instance.exists(isBinding))
      if bindings.nonEmpty then
        problem(s"${d.name}: the member '${p.name}' carries ${bindings.map(a => "@" + a.annotationType.simpleName).mkString(", ")}; a resource class gets its values through parameters, and what CDI injects through its constructor (10.4)", d)
      // A def without a parameter list is a property to Reflection, not a method: the annotation would be lost.
      val verbs = Annotated.httpMethod(p.declaredAnnotations) ++ p.declaredAnnotations.flatMap(_.instance).collect { case _: Path => "Path" }
      if verbs.nonEmpty then
        problem(s"${d.name}: the member '${p.name}' carries ${verbs.distinct.map("@" + _).mkString(", ")} and has no parameter list; a resource method is written with one, def ${p.name}(): T (5.1)", d)
    val ctorParameters =
      if !runtimeMakesResources then Nil
      else
        d.primaryConstructor match
          case None =>
            problem(s"${d.name}: no primary constructor; without CDI the runtime makes a resource instance per request through it (9.3)", d)
            Nil
          case Some(c) =>
            c.parameters.map { p =>
              val rp = parameter(p.index, p.name, p.tpe, p.declaredAnnotations, classEncoded, d, null, constructor = true)
              if rp.source == ParameterSource.Entity then
                problem(s"${d.name}: the constructor's parameter '${p.name}' has no parameter annotation; without CDI the runtime makes the instance and binds only annotated parameters (9.3)", d)
              rp
            }
    for p <- ctorParameters do
      pathNames(p).foreach(n => if !classPath.variableNames.contains(n) then problem(s"${d.name}: the constructor's path parameter '$n' names no variable of the class's template '${classPath.text}'", d))
    new ResourceClass(d, classPath, consumes, produces, annotations, ctorParameters, rc => d.methods.flatMap { m =>
      try resourceMethod(rc, m, classEncoded)
      catch
        case e: IllegalArgumentException =>
          problem(s"${d.name}.${m.name}: ${e.getMessage}", d, m)
          None
    })

  private def isBinding(a: Any): Boolean = a match
    case _: PathParam | _: QueryParam | _: HeaderParam | _: CookieParam | _: MatrixParam | _: FormParam | _: BeanParam | _: Context | _: Suspended => true
    case _                                                                                                                                        => false

  private def resourceMethod(rc: ResourceClass, m: Method[?], classEncoded: Boolean): Option[ResourceMethod] =
    val d    = rc.descriptor
    val read = Annotated.read(d, m, contracts)
    val own  = read.method
    val verbs = Annotated.httpMethod(own).distinct
    val subPathText = instances(own) { case p: Path => p.value }.headOption
    if verbs.isEmpty then
      if subPathText.isDefined then problem(s"${d.name}.${m.name}: a sub-resource locator (@Path without an HTTP method); locators come after 1.0 (Q-RS9)", d, m)
      else
        // 10.4: no injection through a setter, which is a method without an HTTP method that carries a binding.
        val bindings = (own ++ read.parameters.flatten).filter(a => a.instance.exists(isBinding))
        if bindings.nonEmpty then
          problem(s"${d.name}.${m.name}: a method without an HTTP method carries ${bindings.map(a => "@" + a.annotationType.simpleName).distinct.mkString(", ")}; a resource class gets its values through parameters, and what CDI injects through its constructor (10.4)", d, m)
      None
    else if verbs.size > 1 then
      problem(s"${d.name}.${m.name}: more than one HTTP method (${verbs.mkString(", ")})", d, m)
      None
    else
      if m.visibility != Visibility.Public then problem(s"${d.name}.${m.name}: a resource method that is not public", d, m)
      if m.typeParameters.nonEmpty then problem(s"${d.name}.${m.name}: a generic resource method", d, m)
      val subPath  = subPathText.map(t => template(t, d, m))
      val result   = resultKind(m.returnType)
      // A stream of events is one whatever its class produces (8.6).
      val events   = eventsOf(result).isDefined
      val produces = instances(own) { case p: Produces => p.value }.headOption.map(mediaTypes(_, "@Produces", d, m))
        .getOrElse(if events then Seq(MediaType.SERVER_SENT_EVENTS_TYPE) else rc.produces)
      if events && !produces.contains(MediaType.SERVER_SENT_EVENTS_TYPE) then
        problem(s"${d.name}.${m.name}: returns ${result.describe}, which is answered as ${MediaType.SERVER_SENT_EVENTS}, and its @Produces names ${produces.map(_.render).mkString(", ")} (8.6)", d, m)
      val consumes = instances(own) { case c: Consumes => c.value }.headOption.map(mediaTypes(_, "@Consumes", d, m)).getOrElse(rc.consumes)
      val encoded  = classEncoded || own.exists(_.instance.exists(_.isInstanceOf[Encoded]))
      val declared = m.parameters.zip(read.parameters).map((p, anns) => new DeclaredParameter(p.index, p.name, p.tpe, anns))
      val params   = m.parameters.zip(read.parameters).zip(declared).map { case ((p, anns), dp) =>
        parameter(p.index, p.name, p.tpe, anns, encoded, d, m, constructor = false, new Offer(verbs.head, dp, declared))
      }
      val bindings = (own ++ rc.annotations).filter(_.metaAnnotations.exists(_.instance.exists(_.isInstanceOf[NameBinding])))
        .map(_.annotationType).distinct.flatMap(registry.bySymbol)
      val method = new ResourceMethod(rc, m, verbs.head, subPath, consumes, produces, params, result, own, bindings, read.inherited)
      check(method)
      Some(method)

  private def resultKind(tpe: Type): ResultKind =
    if is(tpe, UnitSym) then ResultKind.Empty
    else if is(tpe, ResponseSym) then ResultKind.Response
    else
      argumentOf(tpe, FutureSym) match
        case Some(inner) => ResultKind.Later(resultKind(inner))
        case None =>
          argumentOf(tpe, EventStreamSym) match
            case Some(data) => ResultKind.Events(data)
            case None       => argumentOf(tpe, OptionSym).fold(ResultKind.Entity(tpe))(ResultKind.Optional(_))

  /** The type of a stream's events (8.6). */
  private def eventsOf(result: ResultKind): Option[Type] = result match
    case ResultKind.Events(t) => Some(t)
    case ResultKind.Later(of) => eventsOf(of)
    case _                    => None

  /** A parameter's source from its annotations (7.2); its conversion where it is a converted string. */
  private def parameter(index: Int, name: String, tpe: Type, annotations: Seq[Annotation], encodedAround: Boolean, d: ClassDescriptor[?], m: Method[?] | Null, constructor: Boolean, offer: Offer | Null = null): ResourceParameter =
    val at       = if constructor then s"${d.name}: the constructor's parameter '$name'" else s"${where(d, m)}: the parameter '$name'"
    val values   = annotations.flatMap(_.instance)
    val bindings = values.filter(isBinding)
    if bindings.size > 1 then
      problem(s"$at carries ${annotations.filter(_.instance.exists(isBinding)).map("@" + _.annotationType.simpleName).mkString(" and ")}", d, m)
    def named(explicit: String): String = if explicit.isEmpty then name else explicit
    // 10.7: a binder takes the parameter before its annotations name a source; @Context, @BeanParam and @Suspended
    // are not offered.
    val offered = bindings.headOption match
      case Some(_: Context) | Some(_: BeanParam) | Some(_: Suspended) => false
      case _                                                          => true
    // A resource method's parameter is offered with its method, so that a MethodBinder sees the others (since 1.1).
    val binder =
      if !offered then null
      else if offer == null then binders.find(_.binds(tpe, annotations)).orNull
      else binders.find(_.binds(offer.nn)).orNull
    val source: ParameterSource = if binder != null then ParameterSource.Bound(binder.nn.name) else bindings.headOption match
      case Some(_: Suspended) =>
        if constructor then problem(s"$at carries @Suspended, which only a resource method's parameter may (7.5)", d, m)
        else if !is(tpe, AsyncResponseSym) then problem(s"$at carries @Suspended, and its type is ${tpe.show}, not AsyncResponse (7.5)", d, m)
        ParameterSource.Suspended
      case Some(p: PathParam)   => ParameterSource.Path(named(p.value))
      case Some(q: QueryParam)  => ParameterSource.Query(named(q.value))
      case Some(h: HeaderParam) => ParameterSource.Header(named(h.value))
      case Some(c: CookieParam) => ParameterSource.Cookie(named(c.value))
      case Some(x: MatrixParam) => ParameterSource.Matrix(named(x.value))
      case Some(f: FormParam)   => ParameterSource.Form(named(f.value))
      case Some(_: BeanParam)   => bean(tpe, at, d, m, encodedAround)
      case Some(_: Context)     =>
        if !contextTypes.exists(is(tpe, _)) then
          problem(s"$at: @Context gives UriInfo, HttpHeaders, Request, SecurityContext, ResourceInfo, Configuration or Application, not ${tpe.show}", d, m)
        ParameterSource.Context
      case _ => ParameterSource.Entity
    val cookieObject = source.isInstanceOf[ParameterSource.Cookie] && (is(tpe, CookieSym) || argumentOf(tpe, OptionSym).exists(is(_, CookieSym)))
    val default = values.collectFirst { case v: DefaultValue => v.value }
    val encoded = encodedAround || values.exists(_.isInstanceOf[Encoded])
    val rp      = new ResourceParameter(index, name, tpe, source, default, encoded, annotations)
    if binder != null then bound.put(rp, binder.nn.instance)
    source match
      case ParameterSource.Cookie(_) if cookieObject =>
        if default.isDefined then problem(s"$at: a Cookie has no default value", d, m)
      case ParameterSource.Path(_) | ParameterSource.Query(_) | ParameterSource.Header(_) | ParameterSource.Cookie(_) | ParameterSource.Matrix(_) | ParameterSource.Form(_) =>
        converters.plan(tpe, annotations) match
          case Left(why) => lacking(Set(ProviderKind.Converter, ProviderKind.Binder), null, s"$at (${source.describe}) is $why", d, m)
          case Right(c) =>
            conversions.put(rp, c)
            // A converter that waits is not asked at deployment: it loads what the value names (8.2).
            if !c.waits then
              default.foreach { v =>
                try c.convert(Seq(v))
                catch case NonFatal(e) => problem(s"$at (${source.describe}): its default value does not convert: ${e.getMessage}", d, m)
              }
      case _ =>
        if default.isDefined then problem(s"$at carries @DefaultValue, which only a converted parameter has", d, m)
    rp

  /** `@BeanParam`: the class's primary constructor's parameters and its `var` members that carry an annotation (7.2). */
  private def bean(tpe: Type, at: String, d: ClassDescriptor[?], m: Method[?] | Null, encoded: Boolean): ParameterSource =
    tpe.classSymbol.flatMap(registry.bySymbol) match
      case None =>
        problem(s"$at: the bean parameter's class ${tpe.show} is not described by Reflection", d, m)
        ParameterSource.Context
      case Some(bd) =>
        val ctor = bd.primaryConstructor
        if ctor.isEmpty then problem(s"$at: the bean parameter's class ${bd.name} has no primary constructor", d, m)
        val ps = ctor.toSeq.flatMap(_.parameters).map { p =>
          val rp = parameter(p.index, p.name, p.tpe, p.declaredAnnotations, encoded, bd, null, constructor = true)
          if rp.source == ParameterSource.Entity then problem(s"${bd.name}: the constructor's parameter '${p.name}' of a bean parameter's class has no parameter annotation", d, m)
          rp
        }
        val members = bd.properties.filter(p => p.constructorParameter.isEmpty && p.declaredAnnotations.exists(_.instance.exists(isBinding))).zipWithIndex.flatMap { (p, i) =>
          if !p.isWritable then
            problem(s"${bd.name}: the val '${p.name}' carries a parameter annotation, and only a var or a constructor's parameter can take a value (7.2)", d, m)
            None
          else Some(parameter(i, p.name, p.tpe, p.declaredAnnotations, encoded, bd, null, constructor = false))
        }
        ParameterSource.Bean(bd, ps, members)

  /** The names of the path parameters a parameter reads, through bean parameters too. */
  private def pathNames(p: ResourceParameter): Seq[String] = p.source match
    case ParameterSource.Path(n)          => Seq(n)
    case ParameterSource.Bean(_, ps, ms)  => (ps ++ ms).flatMap(pathNames)
    case _                                => Nil

  private def formNames(p: ResourceParameter): Seq[String] = p.source match
    case ParameterSource.Form(n)          => Seq(n)
    case ParameterSource.Bean(_, ps, ms)  => (ps ++ ms).flatMap(formNames)
    case _                                => Nil

  /** The checks of 9.4 that need the whole method. */
  private def check(rm: ResourceMethod): Unit =
    val d = rm.resource.descriptor
    val m = rm.method
    val names = rm.path.variableNames
    for p <- rm.parameters; n <- pathNames(p) if !names.contains(n) do
      problem(s"${rm.name}: the path parameter '$n' names no variable of the template '${rm.path.text}'", d, m)
    val bodies = rm.parameters.filter(_.source == ParameterSource.Entity)
    // A parameter without a binding annotation that no binder takes is the entity (7.2, 10.7).
    if bodies.size > 1 then lacking(Set(ProviderKind.Binder), null, s"${rm.name}: more than one entity parameter (${bodies.map(_.name).mkString(", ")})", d, m)
    val forms = rm.parameters.flatMap(formNames)
    if bodies.nonEmpty && forms.nonEmpty then
      lacking(Set(ProviderKind.Binder), null, s"${rm.name}: the entity parameter '${bodies.head.name}' beside form parameters (${forms.mkString(", ")})", d, m)
    // 7.5: an AsyncResponse answers instead of the result.
    val suspended = rm.parameters.filter(_.source == ParameterSource.Suspended)
    if suspended.size > 1 then problem(s"${rm.name}: more than one @Suspended parameter (${suspended.map(_.name).mkString(", ")})", d, m)
    if suspended.nonEmpty && rm.result != ResultKind.Empty then
      problem(s"${rm.name}: takes a @Suspended AsyncResponse and returns ${rm.result.describe}; it answers through the AsyncResponse and returns Unit (7.5)", d, m)
    // 7.3: a reader whose type the entity's conforms to; which one reads it decides the media type at the request.
    for e <- bodies.headOption if entities.readersFor(e.tpe).isEmpty do
      lacking(Set(ProviderKind.Reader, ProviderKind.Binder), e.tpe, s"${rm.name}: no body reader reads the entity parameter '${e.name}' of type ${e.tpe.show}${consumed(rm)}", d, m)
    def entityOf(k: ResultKind): Option[Type] = k match
      case ResultKind.Entity(t)   => Some(t)
      case ResultKind.Optional(t) => Some(t)
      case ResultKind.Later(of)   => entityOf(of)
      case _                      => None
    for t <- eventsOf(rm.result) if !Shared.isTop(t) && !is(t, StringSym) && entities.writer(t, rm.annotations, MediaType.APPLICATION_JSON_TYPE) == null do
      lacking(Set(ProviderKind.Writer), t, s"${rm.name}: no body writer writes the events of type ${t.show} as ${MediaType.APPLICATION_JSON} (8.6)", d, m)
    // A top type is written by the value's class (7.5), which only the request knows.
    for t <- entityOf(rm.result) if !Shared.isTop(t) && entities.writersFor(t).isEmpty do
      lacking(Set(ProviderKind.Writer), t, s"${rm.name}: no body writer writes the result of type ${t.show}${if rm.produces.isEmpty then "" else s", as ${rm.produces.map(_.render).mkString(", ")}"}", d, m)

  private def consumed(rm: ResourceMethod): String = if rm.consumes.isEmpty then "" else s", as ${rm.consumes.map(_.render).mkString(", ")}"
