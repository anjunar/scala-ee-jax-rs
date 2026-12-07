package com.anjunar.scalaee.rs.runtime.internal

import scala.collection.mutable
import scala.util.control.NonFatal

import com.anjunar.scalaee.reflection.{ClassRegistry, Constructor, Method, Property}
import com.anjunar.scalaee.rs.common.{Types => Shared}
import com.anjunar.scalaee.rs.core.Configuration
import com.anjunar.scalaee.rs.model.*
import com.anjunar.scalaee.rs.runtime.spi.InstanceFactory

/** Makes each resource method's plan (5.5) from the model, the conversions deployment chose and the providers: its
  * filters and interceptors, the readers of its entity and the writers of its result, found once here.
  */
final class Plans(
    built: BuiltModel,
    factory: InstanceFactory,
    providers: ServerProviders,
    configuration: Configuration,
    registry: ClassRegistry,
    problem: (String, ResourceMethod) => Unit
):
  import Types.*

  private def entities = providers.entities

  def plan(rm: ResourceMethod): MethodPlan =
    val rc     = rm.resource
    val result = unwrap(rm.result)
    val (kind, entityType) = result match
      case ResultKind.Empty       => (Results.Empty, null)
      case ResultKind.Entity(t)   => (Results.Entity, t)
      case ResultKind.Optional(t) => (Results.Optional, t)
      case _                      => (Results.Response, null)
    // The writers of a declared type the registry knows are found now; a top type or an unknown one is the value's.
    val writers =
      if entityType == null || Shared.isTop(entityType) || !entities.knows(entityType) then null
      else entities.writersFor(entityType)
    val constructor =
      if factory.makesResources then null
      else rc.descriptor.primaryConstructor.orNull.asInstanceOf[Constructor[Any] | Null]
    val info = new ResourceInfoValue(rm)
    new MethodPlan(
      rm,
      info,
      constructor,
      rc.constructorParameters.map(binder).toArray,
      rm.parameters.map(binder).toArray,
      factory.caller(rm),
      rm.method.asInstanceOf[Method[Any]],
      needsBody = rm.parameters.exists(readsBody),
      later = rm.result.isInstanceOf[ResultKind.Later],
      kind,
      entityType,
      writers,
      rm.annotations,
      hasProduces = rm.produces.nonEmpty,
      providersOf(rm, info)
    )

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
    case ParameterSource.Entity | ParameterSource.Form(_) => true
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
              new BeanValue(c.asInstanceOf[Constructor[Any]], ps.map(binder).toArray, props.map(_.get.asInstanceOf[Property[Any, Any]]).toArray, ms.map(binder).toArray)
      case ParameterSource.Context =>
        val i = contextTypes.indexWhere(is(p.tpe, _))
        if i < 0 then new Unplanned(s"no context value of type ${p.tpe.show}") else new ContextValue(i)
      case ParameterSource.Entity => new EntityValue(p.tpe, p.annotations, entities.readersFor(p.tpe))
      case other                  => new Unplanned(s"${other.describe} comes after RS2")
