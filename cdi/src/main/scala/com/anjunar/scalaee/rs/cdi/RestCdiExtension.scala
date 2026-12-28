package com.anjunar.scalaee.rs.cdi

import java.util.concurrent.ConcurrentHashMap

import scala.annotation.StaticAnnotation
import scala.jdk.CollectionConverters.*

import com.anjunar.scalaee.cdi.context.{ApplicationScoped, Dependent, RequestScoped, SessionScoped}
import com.anjunar.scalaee.cdi.event.{Observes, Shutdown}
import com.anjunar.scalaee.cdi.inject.{Instance, Singleton}
import com.anjunar.scalaee.cdi.spi.*
import com.anjunar.scalaee.reflection.{ClassDescriptor, ClassKind, ClassRegistry, Method, Reflection, Type}
import com.anjunar.scalaee.reflection.annotation.{notInherited, reflect}
import com.anjunar.scalaee.rs.{DeploymentException, Path}
import com.anjunar.scalaee.rs.common.Annotated
import com.anjunar.scalaee.rs.container.ResourceInfo
import com.anjunar.scalaee.rs.core.{Configuration, HttpHeaders, Request, SecurityContext, UriInfo}
import com.anjunar.scalaee.rs.ext.Provider
import com.anjunar.scalaee.rs.model.{ContractSource, DeploymentProblem, ResourceMethod}
import com.anjunar.scalaee.rs.runtime.{Deployment, RestApplication}
import com.anjunar.scalaee.rs.runtime.spi.{Caller, InstanceFactory, Lease, RequestContextTypes}
import com.anjunar.scalaee.rs.servlet.{RestServlet, RestServletOptions}
import com.anjunar.scalaee.servlet.cdi.{DeploymentCustomizer, ServletCdiExtension}
import com.anjunar.scalaee.servlet.container.DeploymentInfo

/** Makes a trait a root of `reflectionScope := Annotated`, so that it is described and its client proxy generated; not
  * inherited, so that its implementations are not described for it. Servlet's marker of S5, repeated.
  */
@reflect @notInherited final class Described extends StaticAnnotation

/** The context types of the request whose request context is active, set by [[RestInstances.entered]] in the request's
  * first turn: the source of the request-scoped context beans (12.3). A request-scoped synthetic bean behind this trait.
  */
@Described
trait CurrentRestRequest:
  def context: RequestContextTypes
  def context_=(value: RequestContextTypes): Unit

final class CurrentRestRequestSlot extends CurrentRestRequest:
  private var current: Option[RequestContextTypes] = None
  def context: RequestContextTypes =
    current.getOrElse(throw new IllegalStateException("no REST request is bound to the active request context"))
  def context_=(value: RequestContextTypes): Unit = current = Some(value)

/** The portable extension of `scala-ee-jax-rs-cdi` (docs/ARCHITECTURE.md 12.3):
  *
  *  - '''discovery''': `@Path` is a stereotype whose scope is `@Dependent`, `@Provider` one whose scope is `@Singleton`,
  *    and every concrete class that carries either and declares no scope of its own is added to discovery (A-RS8, C51);
  *  - '''invokers''': one CDI method invoker per method of a resource class's bean that names an HTTP method or a
  *    `@Path`, so that a resource method is called as a business method, intercepted and decorated (C52);
  *  - '''the context types''': `UriInfo`, `HttpHeaders`, `Request`, `SecurityContext` and `ResourceInfo` as
  *    request-scoped synthetic beans, produced from the request's context types, and the application's `Configuration`
  *    as a singleton;
  *  - '''the REST servlet''': a singleton `DeploymentCustomizer` of Servlet's CDI module, which adds the servlet of the
  *    deployed application to the deployment that Servlet's automatic start builds (XR-RS1 point 7), with the options
  *    of a `RestServletOptions` bean where the application produces one; at `Shutdown`, before that server stops, the
  *    streams of events are cut (8.6);
  *  - '''the deployment''', in `AfterDeploymentValidation`, where CDI gives provider instances: every problem of 9.4 is a
  *    CDI deployment problem, so that `cdiValidate` fails the application's build with it.
  *
  * In a validation bootstrap (`cdiValidate`) CDI creates no instance. The deployment then runs with the providers made
  * through their constructors without parameters, as the runtime makes them without CDI; a provider that is a bean
  * with injected dependencies is left out of that check, and the problems its absence may cause are not reported: its
  * own, and a resource's parameter that no converter makes or that is read as the entity, an entity that no reader
  * reads, a result that no writer writes, where the provider is of that kind or a feature (F-C2-2). They are in
  * [[skippedInValidation]]; the deployment at the application's start, with every provider, reports what is left. An
  * extension that can make a stand-in for such a provider says so with `standIn` (since 1.2), as
  * `scala-ee-jax-rs-json-mapper-cdi` does for the feature that takes the JSON mapper.
  */
final class RestCdiExtension extends Extension:
  private val invokers                      = new ConcurrentHashMap[String, Invoker[Any, Any]]
  @volatile private var deployed: Deployment | Null = null
  @volatile private var skipped: Seq[String]       = Nil
  @volatile private var standIns: Seq[ClassDescriptor[?] => AnyRef | Null] = Nil

  def beforeDiscovery(@Observes event: BeforeBeanDiscovery): Unit =
    event.addStereotype[Path](new Dependent)
    event.addStereotype[Provider](new Singleton)
    RestCdiExtension.classes(Reflection.registry).foreach(d => event.addAnnotatedType(d))

  /** An invoker for each method of a resource class's bean that names an HTTP method or a path (10.6, S §22.2). Besides
    * CDI's view of the class, the model's: `@Path` and a method's annotations taken from a trait or a base class (5.3,
    * the stack plan's A-RS8), which CDI's annotated type does not carry.
    */
  def managedBean(@Observes event: ProcessManagedBean[?]): Unit =
    val t = event.annotatedBeanClass
    val d = t.descriptor
    if t.annotations.exists(isPath) || d.annotations.exists(isPath) || ContractSource.forClass(d).nonEmpty then
      for m <- t.methods do
        m.member match
          case method: Method[?] if names(m.annotations) || names(Annotated.read(d, method).method) =>
            invokers.put(RestCdiExtension.key(d, method), event.createInvoker(m).build().asInstanceOf[Invoker[Any, Any]])
          case _ => ()

  private def isPath(a: com.anjunar.scalaee.reflection.Annotation): Boolean = a.instance.exists(_.isInstanceOf[Path])

  private def names(annotations: Seq[com.anjunar.scalaee.reflection.Annotation]): Boolean =
    Annotated.httpMethod(annotations).nonEmpty || annotations.exists(isPath)

  def afterDiscovery(@Observes event: AfterBeanDiscovery): Unit =
    event
      .addBean[CurrentRestRequest]()
      .types(Reflection.typeOf[CurrentRestRequest])
      .scope[RequestScoped]
      .createWith[CurrentRestRequest](_ => new CurrentRestRequestSlot)
    def context(i: Instance[Any]): RequestContextTypes = i.select[CurrentRestRequest].get.context
    event.addBean[UriInfo]().types(Reflection.typeOf[UriInfo]).scope[RequestScoped].produceWith[UriInfo](i => context(i).uriInfo)
    event.addBean[HttpHeaders]().types(Reflection.typeOf[HttpHeaders]).scope[RequestScoped].produceWith[HttpHeaders](i => context(i).httpHeaders)
    event.addBean[Request]().types(Reflection.typeOf[Request]).scope[RequestScoped].produceWith[Request](i => context(i).request)
    event
      .addBean[SecurityContext]()
      .types(Reflection.typeOf[SecurityContext])
      .scope[RequestScoped]
      .produceWith[SecurityContext](i => context(i).securityContext)
    event.addBean[ResourceInfo]().types(Reflection.typeOf[ResourceInfo]).scope[RequestScoped].produceWith[ResourceInfo](i => context(i).resourceInfo)
    event.addBean[Configuration]().types(Reflection.typeOf[Configuration]).scope[Singleton].produceWith[Configuration](_ => application.configuration)
    event
      .addBean[DeploymentCustomizer]()
      .types(Reflection.typeOf[DeploymentCustomizer])
      .scope[Singleton]
      .produceWith[DeploymentCustomizer] { i =>
        val options = i.select[RestServletOptions]
        new RestInstaller(this, if options.isUnsatisfied then RestServletOptions.default else options.get)
      }
    // Before Servlet's CDI module stops the server it started, which waits for the requests it is answering (since 1.2).
    event
      .addObserverMethod[Shutdown]()
      .observedType(Reflection.typeOf[Shutdown])
      .priority(ServletCdiExtension.ShutdownPriority - 1)
      .notifyWith((_, _) => Option(deployed).flatMap(_.application).foreach(_.stopStreams()))

  /** Who makes, in a validation bootstrap, a stand-in for a provider that is left out of it; null where it makes none
    * (since 1.2, C171). To be told before this extension's deployment, by an observer of `AfterDeploymentValidation` of a
    * lower priority. The provider counts as left out all the same: a stand-in serves less than the application's.
    */
  private[rs] def standIn(make: ClassDescriptor[?] => AnyRef | Null): Unit = standIns = standIns :+ make

  private[cdi] def standInFor(d: ClassDescriptor[?]): AnyRef | Null =
    standIns.iterator.map(_(d)).find(_ != null).orNull

  /** The deployment (9.2), with this module's instances; its problems as CDI deployment problems. */
  def afterValidation(@Observes event: AfterDeploymentValidation, manager: BeanManager): Unit =
    val validating = manager.bootstrapMode == BootstrapMode.Validate
    val instances  = new RestInstances(manager, this, validating)
    val deployment = RestApplication.builder.discover().instances(instances).deploy()
    val (left, kept) = deployment.problems.partition(p => validating && instances.leftOut(p, deployment))
    skipped = left.map(_.message)
    kept.foreach(p => event.addDeploymentProblem(new DeploymentException(Seq(RestCdiExtension.describe(p)))))
    deployment.application.foreach { application =>
      application.model.resources.filter(r => ContractSource.forClass(r.descriptor).nonEmpty).foreach { resource =>
        try
          if instances.beanOf(resource.descriptor).isEmpty then
            event.addDeploymentProblem(new IllegalArgumentException(s"${resource.descriptor.name}: no CDI bean provides the REST contract"))
        catch case e: Exception => event.addDeploymentProblem(e)
      }
    }
    deployed = deployment

  /** The deployment of this container. */
  def deployment: Deployment =
    val d = deployed
    if d == null then throw new IllegalStateException("the REST deployment runs when CDI's bootstrap validates the deployment; it has not yet") else d

  /** The deployed application; an `IllegalStateException` with the problems where there were some. */
  def application: RestApplication =
    deployment.application.getOrElse(throw new IllegalStateException(deployment.problems.map(_.message).mkString("the REST deployment failed: ", "; ", "")))

  /** What a validation bootstrap could not check: problems of providers CDI would have made. */
  def skippedInValidation: Seq[String] = skipped

  def invoker(method: ResourceMethod): Option[Invoker[Any, Any]] =
    Option(invokers.get(RestCdiExtension.key(method.resource.descriptor, method.method)))

  def invokerCount: Int = invokers.size

object RestCdiExtension:
  def key(d: ClassDescriptor[?], m: Method[?]): String = d.id.value + " " + m.id.value

  private val scopes: Seq[Class[?]] =
    Seq(classOf[Dependent], classOf[RequestScoped], classOf[ApplicationScoped], classOf[SessionScoped], classOf[Singleton])

  /** The concrete classes that carry `@Path` or `@Provider` and declare no scope; one that declares a scope is a bean
    * through it already.
    */
  def classes(registry: ClassRegistry): Seq[ClassDescriptor[?]] =
    (registry.annotatedWith[Path] ++ registry.annotatedWith[Provider])
      .filter(d => d.kind == ClassKind.Class && !d.modifiers.isAbstract)
      .filterNot(d => d.declaredAnnotations.exists(a => a.instance.exists(i => scopes.exists(_.isInstance(i)))))
      .distinctBy(_.id.value)
      .sortBy(_.fullName)

  /** A problem with its place: `BlogPosts.read: …` reads well without it; the class's name where the message lacks it. */
  def describe(p: DeploymentProblem): String =
    p.resource match
      case Some(d) if !p.message.startsWith(d.name) => s"${d.fullName}: ${p.message}"
      case _                                        => p.message

/** Adds the REST servlet to the deployment of Servlet's automatic start (XR-RS1 point 7). */
final class RestInstaller(extension: RestCdiExtension, options: RestServletOptions) extends DeploymentCustomizer:
  def customize(deployment: DeploymentInfo): Unit =
    val _ = deployment.addServlet(RestServlet.info(extension.application, options))

/** Where the runtime's instances come from with CDI (9.3, 12.3): providers and resource instances are the container's
  * references, a resource instance per request leased with a creational context of its own and released at stage 11;
  * resource methods are called through CDI's invokers; the request's context types go to the request-scoped slot.
  */
final class RestInstances(manager: BeanManager, extension: RestCdiExtension, validating: Boolean) extends InstanceFactory:
  private val beans   = new ConcurrentHashMap[String, Option[Bean[Any]]]
  private val omitted = new ConcurrentHashMap[String, ClassDescriptor[?]]
  @volatile private var current: CurrentRestRequest | Null = null

  def beanOf(d: ClassDescriptor[?]): Option[Bean[Any]] =
    beans.computeIfAbsent(d.id.value, _ => {
      val candidates = manager.getBeans(Type.Class(d.id))
      val bean = candidates.find(_.beanClass.id == d.id).orElse {
        if ContractSource.forClass(d).exists(_.descriptor.id == d.id) then manager.resolve(candidates.asInstanceOf[Set[Bean[? <: Any]]])
        else None
      }
      bean.map(_.asInstanceOf[Bean[Any]])
    })

  /** Whether the problem belongs to a provider that CDI would have made and a validation bootstrap could not. */
  def injectedProvider(p: DeploymentProblem): Boolean = p.resource.exists(d => omitted.containsKey(d.id.value))

  /** Whether the problem belongs to such a provider, or may come from its absence (F-C2-2). */
  private[cdi] def leftOut(p: DeploymentProblem, deployment: Deployment): Boolean =
    injectedProvider(p) || deployment.mayLack(p, omitted.values.asScala)

  override def provider(descriptor: ClassDescriptor[?]): AnyRef | Null =
    beanOf(descriptor) match
      case Some(bean) if validating =>
        if descriptor.constructors.exists(_.parameters.isEmpty) then null
        else
          omitted.put(descriptor.id.value, descriptor)
          extension.standInFor(descriptor)
      case Some(bean) => manager.getReference(bean, Type.Class(descriptor.id), manager.createCreationalContext(Some(bean))).asInstanceOf[AnyRef]
      case None       => null

  override def lease(method: ResourceMethod): Lease | Null =
    val d = method.resource.descriptor
    beanOf(d) match
      case Some(bean) =>
        val context   = manager.createCreationalContext(Some(bean))
        val reference = manager.getReference(bean, Type.Class(d.id), context)
        new Lease:
          def instance: Any   = reference
          def release(): Unit = context.release()
      case None => null

  override def caller(method: ResourceMethod): Caller | Null =
    extension.invoker(method) match
      case Some(invoker) =>
        new Caller:
          def describe: String                                = "CDI's invoker"
          def call(instance: Any, arguments: Array[Any]): Any = invoker.invoke(Some(instance), arguments.toSeq)
      case None => null

  override def makesResources: Boolean = true

  override def entered(context: RequestContextTypes): Unit =
    var c = current
    if c == null then
      val tpe  = Reflection.typeOf[CurrentRestRequest]
      val bean = manager.resolve(manager.getBeans(tpe).asInstanceOf[Set[Bean[? <: Any]]]).get
      c = manager.getReference(bean, tpe, manager.createCreationalContext(None)).asInstanceOf[CurrentRestRequest]
      current = c
    c.nn.context = context
