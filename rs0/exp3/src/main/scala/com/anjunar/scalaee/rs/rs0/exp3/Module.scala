package com.anjunar.scalaee.rs.rs0.exp3

import scala.annotation.StaticAnnotation
import scala.collection.mutable

import com.anjunar.scalaee.cdi.context.{Dependent, RequestScoped}
import com.anjunar.scalaee.cdi.event.Observes
import com.anjunar.scalaee.cdi.inject.Singleton
import com.anjunar.scalaee.cdi.se.SeContainer
import com.anjunar.scalaee.cdi.spi.{AfterBeanDiscovery, AfterDeploymentValidation, Bean, BeanManager, BeforeBeanDiscovery, Extension, Invoker, ProcessManagedBean}
import com.anjunar.scalaee.reflection.{ClassDescriptor, ClassKind, ClassRegistry, Reflection, Type}
import com.anjunar.scalaee.reflection.annotation.{notInherited, reflect}
import com.anjunar.scalaee.rs.rs0.api.{Path, Provider}
import com.anjunar.scalaee.rs.rs0.common.Convert
import com.anjunar.scalaee.rs.rs0.server.*

// The stand-in for scala-ee-jax-rs-cdi (ARCHITECTURE.md 9.3, 12.3), on CDI's API as built (1.0.0-SNAPSHOT): a portable
// extension that declares the stereotypes of 12.3, adds the resource and provider classes to discovery, builds an
// invoker per resource method, adds the context types as request-scoped synthetic beans and reports the model's problems
// to the bootstrap; and the glue through which the server takes its instances and calls from the container.

/** Makes a trait a root of `reflectionScope := Annotated`, so that it is described and its client proxy can be
  * generated; not inherited, so its implementations are not described for it. Servlet's S5 marker, repeated.
  */
@reflect @notInherited final class Described extends StaticAnnotation

/** The request's URI, as Jakarta REST's `UriInfo` (10.4): a request-scoped synthetic bean behind a client proxy. */
@Described
trait UriInfo:
  def path: String
  def matched: String
  def query: Seq[(String, String)]

/** The request's headers, as Jakarta REST's `HttpHeaders` (10.4). */
@Described
trait HttpHeaders:
  def header(name: String): Option[String]

/** The server's context of the active request context's request, set at stage 1 (`Glue.entered`): the source of the
  * context types. A request-scoped synthetic bean, as Servlet's `CurrentRequest` (S5).
  */
@Described
trait CurrentRequest:
  def context: RequestContext
  def context_=(value: RequestContext): Unit

final class CurrentRequestSlot extends CurrentRequest:
  private var current: RequestContext | Null = null
  def context: RequestContext =
    val c = current
    if c == null then throw new IllegalStateException("no request is bound to the active request context") else c
  def context_=(value: RequestContext): Unit = current = value

final class RequestUriInfo(context: RequestContext) extends UriInfo:
  def path: String                = context.path
  def matched: String             = if context.matched == null then "-" else context.matched.nn.template.template
  def query: Seq[(String, String)] = context.query

final class RequestHeaders(context: RequestContext) extends HttpHeaders:
  def header(name: String): Option[String] = context.header(name)

/** How the extension makes the resource and provider classes beans: the stereotypes alone, or also `addAnnotatedType`. */
enum Discovery:
  case Stereotypes, Added

/** Where the extension reports the model's problems: on each resource class's bean (`ProcessManagedBean`, a definition
  * error, C199), or at the end (`AfterDeploymentValidation`, a deployment problem, C299).
  */
enum Reporting:
  case PerBean, AfterValidation

/** A problem of the resource model (9.4), as a throwable for the bootstrap. */
final class RestProblem(message: String) extends RuntimeException(message)

/** The module's portable extension (12.3). One instance per container. */
final class RestExtension extends Extension:
  private var model: ResourceModel = new ResourceModel(Vector.empty, Vector.empty)
  private val invokers             = mutable.LinkedHashMap.empty[String, Invoker[Any, Any]]

  def beforeDiscovery(@Observes event: BeforeBeanDiscovery): Unit =
    // 12.3: a resource class is @Dependent, a provider @Singleton, unless the class declares a scope.
    event.addStereotype[Path](new Dependent)
    event.addStereotype[Provider](new Singleton)
    val registry = Reflection.registry
    model = ResourceModel.build(registry)
    if RestExtension.discovery == Discovery.Added then
      RestExtension.classes(registry).filterNot(d => RestExtension.leftOut(d.name)).foreach(d => event.addAnnotatedType(d))

  /** An invoker per resource method of the bean's class (10.6, S §22.2); the class's problems on its bean. */
  def managedBean(@Observes event: ProcessManagedBean[?]): Unit =
    val d       = event.annotatedBeanClass.descriptor
    val members = event.annotatedBeanClass.methods
    for m <- model.methods if m.resource.id == d.id do
      members.find(_.member.id == m.method.id) match
        case Some(member) => invokers(RestExtension.key(m)) = event.createInvoker(member).build().asInstanceOf[Invoker[Any, Any]]
        case None         => event.addDefinitionError(new RestProblem(s"${d.name}.${m.method.name}: CDI does not list the resource method"))
    if RestExtension.reporting == Reporting.PerBean then
      RestExtension.problemsOf(model, d).foreach(p => event.addDefinitionError(new RestProblem(p)))

  /** The context types as request-scoped synthetic beans (10.4, 12.3), as Servlet's built-in beans (S5). */
  def afterDiscovery(@Observes event: AfterBeanDiscovery): Unit =
    event
      .addBean[CurrentRequest]()
      .types(Reflection.typeOf[CurrentRequest])
      .scope[RequestScoped]
      .createWith[CurrentRequest](_ => new CurrentRequestSlot)
    event
      .addBean[UriInfo]()
      .types(Reflection.typeOf[UriInfo])
      .scope[RequestScoped]
      .produceWith[UriInfo](i => new RequestUriInfo(i.select[CurrentRequest].get.context))
    event
      .addBean[HttpHeaders]()
      .types(Reflection.typeOf[HttpHeaders])
      .scope[RequestScoped]
      .produceWith[HttpHeaders](i => new RequestHeaders(i.select[CurrentRequest].get.context))

  def afterValidation(@Observes event: AfterDeploymentValidation): Unit =
    if RestExtension.reporting == Reporting.AfterValidation then
      RestExtension.problems(model).foreach(p => event.addDeploymentProblem(new RestProblem(p)))

  def invoker(method: ResourceMethod): Option[Invoker[Any, Any]] = invokers.get(RestExtension.key(method))
  def invokerCount: Int                                           = invokers.size

object RestExtension:
  /** Set by the program before a container starts; the validation run at build time takes the defaults. */
  @volatile var discovery: Discovery = Discovery.Added
  @volatile var reporting: Reporting = Reporting.PerBean
  /** The simple names of classes the extension does not add: exp3-broken's deployment without CDI's own error. */
  @volatile var leftOut: Set[String] = Set.empty

  def key(method: ResourceMethod): String = method.resource.id.value + " " + method.method.id.value

  /** The concrete classes that carry `@Path` or `@Provider`. */
  def classes(registry: ClassRegistry): Seq[ClassDescriptor[?]] =
    (registry.annotatedWith[Path] ++ registry.annotatedWith[Provider])
      .filter(d => d.kind == ClassKind.Class && !d.modifiers.isAbstract)
      .distinctBy(_.id.value)
      .sortBy(_.fullName)

  private def unconverted(model: ResourceModel, keep: ResourceMethod => Boolean): Vector[String] =
    for
      m <- model.methods if keep(m)
      p <- m.parameters
      if (p.source == ParameterSource.Path || p.source == ParameterSource.Query || p.source == ParameterSource.Header) && !Convert.supports(p.tpe)
    yield s"${m.resource.name}.${m.method.name}: the ${p.source.toString.toLowerCase} parameter '${p.name}' is a ${p.tpe.show}, which no converter supplies"

  /** The problems of one resource class (9.4): the model's, and the parameters no converter supplies. */
  def problemsOf(model: ResourceModel, d: ClassDescriptor[?]): Vector[String] =
    model.problemsOf(d) ++ unconverted(model, _.resource.id == d.id)

  /** Every problem of the deployment. */
  def problems(model: ResourceModel): Vector[String] = model.problems ++ unconverted(model, _ => true)

/** The glue of 9.3 and 12.3 on the server's seams: providers and resource instances are the container's references,
  * a resource instance per request leased with a creational context of its own and released at stage 11; resource
  * methods called through the extension's invokers; the server's context bound to the request context at stage 1.
  */
final class CdiGlue(container: SeContainer) extends Glue:
  private val manager: BeanManager = container.beanManager
  private val extension            = manager.getExtension[RestExtension]
  private val current              = container.select[CurrentRequest].get
  private val beans                = mutable.HashMap.empty[String, Option[Bean[Any]]]

  /** The bean whose class is `d`, if the class is a bean. */
  def beanOf(d: ClassDescriptor[?]): Option[Bean[Any]] =
    beans.getOrElseUpdate(d.id.value, manager.getBeans(Type.Class(d.id)).find(_.beanClass.id == d.id).map(_.asInstanceOf[Bean[Any]]))

  override def provider(descriptor: ClassDescriptor[?]): AnyRef | Null =
    beanOf(descriptor) match
      case Some(bean) => manager.getReference(bean, Type.Class(descriptor.id), manager.createCreationalContext(Some(bean))).asInstanceOf[AnyRef]
      case None       => null

  override def lease(method: ResourceMethod): Lease | Null =
    beanOf(method.resource) match
      case Some(bean) =>
        val context   = manager.createCreationalContext(Some(bean))
        val reference = manager.getReference(bean, Type.Class(method.resource.id), context)
        new Lease:
          def instance: Any   = reference
          def release(): Unit = context.release()
      case None => null

  override def caller(method: ResourceMethod): Caller | Null =
    extension.invoker(method) match
      case Some(invoker) =>
        new Caller:
          def describe: String                              = "CDI's invoker"
          def call(instance: Any, arguments: Seq[Any]): Any = invoker.invoke(Some(instance), arguments)
      case None => null

  override def entered(context: RequestContext): Unit = current.context = context
