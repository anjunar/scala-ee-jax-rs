package com.anjunar.scalaee.rs.runtime.internal

import scala.collection.mutable
import scala.util.control.NonFatal

import com.anjunar.scalaee.reflection.{ClassRegistry, Constructor, Method, Property}
import com.anjunar.scalaee.rs.common.{EventPreparation, Types => Shared}
import com.anjunar.scalaee.rs.core.Configuration
import com.anjunar.scalaee.rs.ext.{AsyncParameterBinder, ParameterBinder, ParameterValidator}
import com.anjunar.scalaee.rs.model.*
import com.anjunar.scalaee.rs.runtime.spi.InstanceFactory

/** Makes each resource method's plan (5.5) from the model, the conversions and binders deployment chose and the
  * providers: its filters and interceptors, the readers of its entity and the writers of its result, found once here;
  * which of its stages may wait, and whether what waits would have to block where the deployment cannot (8.2).
  */
final class Plans(
    built: BuiltModel,
    factory: InstanceFactory,
    providers: ServerProviders,
    configuration: Configuration,
    registry: ClassRegistry,
    problem: (String, ResourceMethod) => Unit,
    /** Whether the platform the deployment is for may block (8.1). */
    blocking: Boolean = true,
    /** The validators of stage 6 (12.5), in their order. */
    validators: Seq[ParameterValidator] = Nil
):
  import Types.*

  private def entities = providers.entities

  /** The method being planned, for a problem of a bean parameter's member. */
  private var currentMethod: ResourceMethod | Null = null

  def plan(rm: ResourceMethod): MethodPlan =
    currentMethod = rm
    val rc     = rm.resource
    val result = unwrap(rm.result)
    val (kind, entityType) = result match
      case ResultKind.Empty       => (Results.Empty, null)
      case ResultKind.Entity(t)   => (Results.Entity, t)
      case ResultKind.Optional(t) => (Results.Optional, t)
      case ResultKind.Events(t)   => (Results.Events, t)
      case _                      => (Results.Response, null)
    // The writers of a declared type the registry knows are found now; a top type or an unknown one is the value's.
    val writers =
      if entityType == null || Shared.isTop(entityType) || !entities.knows(entityType) then null
      else entities.writersFor(entityType)
    val constructor =
      if factory.makesResources then null
      else rc.descriptor.primaryConstructor.orNull.asInstanceOf[Constructor[Any] | Null]
    val info      = new ResourceInfoValue(rm)
    val mp        = providersOf(rm, info)
    val binders   = rm.parameters.map(binder).toArray
    val ctor      = rc.constructorParameters.map(binder).toArray
    // A filter that reads the entity has the body read whole before it (A-RS1): then the stream reads memory.
    val streams   = blocking && rm.parameters.exists(streamed) && !mp.requestFiltersRead && !providers.preMatchingRead
    val needsBody = rm.parameters.exists(p => readsBody(p) && !(streams && streamed(p)))
    val later     = rm.result.isInstanceOf[ResultKind.Later]
    val suspends  = rm.parameters.exists(_.source == ParameterSource.Suspended)
    // Once per class: its constructor is planned again for each of its methods.
    for (p, b) <- rc.constructorParameters.zip(ctor) if b.waits && rc.methods.headOption.contains(rm) do
      problem(s"${rm.name}: the constructor's parameter '${p.name}' waits (${p.source.describe}); a resource instance's constructor is called without waiting (8.2)", rm)
    if !blocking then
      val wb = mp.writerBlocks
      if wb != null && wb != providers.global.writerBlocks then
        problem(s"${rm.name}: ${wb}; it would have to wait inside its proceed(), and this platform cannot block (8.2)", rm)
      for e <- rm.parameters.find(_.source == ParameterSource.Entity) if mp.readerNames.nonEmpty && entities.readersFor(e.tpe).waits do
        val n = mp.readerNames
        problem(s"${rm.name}: the reader interceptor${if n.size > 1 then "s" else ""} ${n.mkString(", ")} come${if n.size == 1 then "s" else ""} before a body reader of ${e.tpe.show} that waits; ${if n.size == 1 then "it" else "each"} would have to wait inside ${if n.size == 1 then "its" else "their"} proceed(), and this platform cannot block (8.2, C41)", rm)
    val waitingParameters = rm.parameters.zip(binders).collect { case (p, b) if b.waits => p.name }
    val waits =
      (if needsBody || mp.requestFiltersRead then Seq("the body") else Nil) ++
        (if providers.preMatchingWaits.nonEmpty then Seq(s"pre-matching filters (${providers.preMatchingWaits.mkString(", ")})") else Nil) ++
        (if mp.requestWaits.nonEmpty then Seq(s"request filters (${mp.requestWaits.mkString(", ")})") else Nil) ++
        (if waitingParameters.nonEmpty then Seq(s"parameters (${waitingParameters.mkString(", ")})") else Nil) ++
        (if later then Seq("the result, a Future") else Nil) ++
        (if suspends then Seq("the response, through an AsyncResponse") else Nil) ++
        (if mp.responseWaits.nonEmpty then Seq(s"response filters (${mp.responseWaits.mkString(", ")})") else Nil) ++
        (if mp.writerWaits.nonEmpty then Seq(s"writer interceptors (${mp.writerWaits.mkString(", ")})") else Nil) ++
        (if kind == Results.Events then Seq("the events, each until it happens") else Nil)
    new MethodPlan(
      rm,
      info,
      constructor,
      ctor,
      binders,
      factory.caller(rm),
      rm.method.asInstanceOf[Method[Any]],
      needsBody,
      later,
      kind,
      entityType,
      writers,
      rm.annotations,
      hasProduces = rm.produces.nonEmpty,
      mp,
      paramsWait = binders.exists(_.waits),
      suspends,
      streams,
      waits,
      checksOf(rm),
      (mp.responseFilters ++ Option(mp.waitingResponseFilters).toSeq.flatten).collect { case p: EventPreparation => p }
    )

  /** An `InputStream` entity: read as the client sends where the platform blocks, else a stream over memory (8.5). */
  private def streamed(p: ResourceParameter): Boolean = p.source == ParameterSource.Entity && is(p.tpe, InputStreamSym)

  /** The filters and interceptors of the method (7.4): the global ones, those bound by name, and those each dynamic
    * feature registers when it is shown the method, once, here.
    */
  private def providersOf(rm: ResourceMethod, info: ResourceInfoValue): MethodProviders =
    val extra = mutable.ArrayBuffer.empty[(Int, ProviderMember)]
    var start = ServerProviders.DynamicStart
    for df <- providers.dynamicFeatures do
      val name = df.getClass.getSimpleName.stripSuffix("$")
      val ctx  = new DynamicFeatureContext(configuration, registry, name, rm.name, start, problem(_, rm))
      try df.configure(info, ctx)
      catch case NonFatal(e) => problem(s"$name: the dynamic feature failed for ${rm.name}: $e", rm)
      extra ++= ctx.registered
      start += ServerProviders.DynamicStep
    providers.forMethod(rm.nameBindings.map(_.id.value).toSet, extra.toSeq)

  private def unwrap(k: ResultKind): ResultKind = k match
    case ResultKind.Later(of) => unwrap(of)
    case other                => other

  private def readsBody(p: ResourceParameter): Boolean = p.source match
    case ParameterSource.Entity | ParameterSource.Form(_) | ParameterSource.Bound(_) => true
    case ParameterSource.Bean(_, ps, ms)                   => (ps ++ ms).exists(readsBody)
    case _                                                 => false

  private def binder(p: ResourceParameter): Binder =
    def converted(kind: Int, name: String, what: String): Binder =
      built.conversions.get(p) match
        case null => new Unplanned(s"the $what '$name' has no conversion")
        case c    => new Converted(kind, name, c, p.encoded, p.defaultValue.orNull, s"the $what '$name'")
    p.source match
      case ParameterSource.Path(n)   => converted(Source.Path, n, "path parameter")
      case ParameterSource.Query(n)  => converted(Source.Query, n, "query parameter")
      case ParameterSource.Header(n) =>
        built.conversions.get(p) match
          case null => new Unplanned(s"the header '$n' has no conversion")
          case c    => new Converted(Source.Header, n.toLowerCase, c, true, p.defaultValue.orNull, s"the header '$n'")
      case ParameterSource.Cookie(n) =>
        if is(p.tpe, CookieSym) then new CookieValue(n, false, s"the cookie '$n'")
        else if argumentOf(p.tpe, OptionSym).exists(is(_, CookieSym)) then new CookieValue(n, true, s"the cookie '$n'")
        else converted(Source.Cookie, n, "cookie")
      case ParameterSource.Matrix(n) => converted(Source.Matrix, n, "matrix parameter")
      case ParameterSource.Form(n)   => converted(Source.Form, n, "form parameter")
      case ParameterSource.Bean(d, ps, ms) =>
        d.primaryConstructor match
          case None => new Unplanned(s"${d.name} has no primary constructor")
          case Some(c) =>
            val props = ms.map(m => d.properties.find(_.name == m.name))
            if props.exists(_.isEmpty) then new Unplanned(s"a member of ${d.name} is not described")
            else
              val args    = ps.map(binder).toArray
              val members = ms.map(binder).toArray
              for (q, b) <- (ps ++ ms).zip(args ++ members) if b.waits do
                problem(s"${d.name}: the bean parameter's '${q.name}' waits (${q.source.describe}); a bean parameter is made without waiting (8.2)", currentMethod.nn)
              new BeanValue(c.asInstanceOf[Constructor[Any]], args, props.map(_.get.asInstanceOf[Property[Any, Any]]).toArray, members)
      case ParameterSource.Context =>
        val i = contextTypes.indexWhere(is(p.tpe, _))
        if i < 0 then new Unplanned(s"no context value of type ${p.tpe.show}") else new ContextValue(i)
      case ParameterSource.Entity => new EntityValue(p.tpe, p.annotations, entities.readersFor(p.tpe))
      case ParameterSource.Suspended => SuspendedValue
      case ParameterSource.Bound(name) =>
        built.binders.get(p) match
          case b: ParameterBinder[?]      => new BoundValue(b.asInstanceOf[ParameterBinder[Any]], p)
          case b: AsyncParameterBinder[?] => new WaitingBound(b.asInstanceOf[AsyncParameterBinder[Any]], p)
          case _                          => new Unplanned(s"the parameter binder $name is not one")

  /** Stage 6 (7.1, 12.5): per parameter, the validators that check it; null where none checks any. */
  private def checksOf(rm: ResourceMethod): Array[ArgumentCheck] | Null =
    if validators.isEmpty then null
    else
      val checks = rm.parameters.zipWithIndex.flatMap { (p, i) =>
        val vs =
          try validators.filter(_.validates(rm, p))
          catch
            case NonFatal(e) =>
              problem(s"${rm.name}: a parameter validator failed for '${p.name}': $e", rm)
              Nil
        if vs.isEmpty then None else Some(new ArgumentCheck(i, rm, p, vs.toArray))
      }
      if checks.isEmpty then null else checks.toArray
