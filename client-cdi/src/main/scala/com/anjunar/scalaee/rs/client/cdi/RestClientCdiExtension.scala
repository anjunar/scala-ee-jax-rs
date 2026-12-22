package com.anjunar.scalaee.rs.client.cdi

import scala.collection.mutable
import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.util.control.NonFatal

import com.anjunar.scalaee.cdi.context.Contexts
import com.anjunar.scalaee.cdi.event.Observes
import com.anjunar.scalaee.cdi.inject.{Instance, Singleton}
import com.anjunar.scalaee.cdi.spi.*
import com.anjunar.scalaee.reflection.{ClassDescriptor, ClassKind, Reflection, Type, TypeToken}
import com.anjunar.scalaee.rs.{DeploymentException, Path}
import com.anjunar.scalaee.rs.client.{Client, ClientBuilder, ClientRequestFilter, ClientResponseFilter, DeferredCalls, RestClient}
import com.anjunar.scalaee.rs.client.internal.Proxies
import com.anjunar.scalaee.rs.client.spi.{ClientEngine, EngineBody, EngineCall, EngineFailure, EngineRequest, EngineResponse}

// scala-ee-jax-rs-client-cdi (docs/ARCHITECTURE.md 11.7, Q-RS18): the client with CDI. A program without a container
// leaves it out.

/** A bean that configures the application's client before it is built (11.7): its engine, its features and providers,
  * its timeout. Every `ClientCustomizer` bean is applied, in no promised order, as Servlet's server is built from its
  * customizers (Servlet 12.2).
  */
trait ClientCustomizer:
  def customize(builder: ClientBuilder): Unit

/** Where the proxy of a `@RestClient` trait is made (Q-RS18): by default the target its annotation names,
  * `@RestClient("/service")`, as it is: on Scala.js a path is resolved against the page's origin by the browser. A bean
  * of this type replaces it, for an outside service, for a test, or on the JVM where a path alone names no host. The
  * calls of a contract (since 1.1, A-RS10), a trait with `@Path` and no `@RestClient`, are made on the target it names
  * with `declared` empty, so that a frontend names its server's base address here once.
  */
trait ClientTargets:
  def target(descriptor: ClassDescriptor[?], declared: String): String

/** The portable extension of `scala-ee-jax-rs-client-cdi` (11.7):
  *
  *  - '''the client''': a `@Singleton` bean of type `Client`, built from the `ClientCustomizer` beans, with the client
  *    filters that are beans registered; its engine runs the stages after the answer in the contexts of the call;
  *  - '''the traits''': every `@RestClient` trait is a bean, `@Singleton` and without a client proxy of CDI's, since a
  *    REST proxy holds nothing of a request: `final class GalleryView(api: GalleryApi)`;
  *  - '''the calls''' (since 1.1, A-RS10): for every trait with `@Path`, a contract the server implements, a `@Singleton`
  *    bean `DeferredCalls[T]`: `final class TaskView(tasks: DeferredCalls[TaskApi])`;
  *  - '''the problems''' of a trait (11.3) are CDI deployment problems, so that `cdiValidate` fails a build with them;
  *    for the calls of a contract, those of a contract an injection point asks for.
  *    A validation bootstrap creates no instance, so the customizers do not run there and the problems that depend on
  *    them, a provider for an entity or a converter for a parameter, are left to the start (`skippedInValidation`). In a browser the start checks
  *    nothing: planning every trait and contract of an application costs each visitor's page as much as the rest of
  *    its start, and the build's validation and a server's start of the same beans have checked them. There a
  *    problem comes with the trait's bean or the contract's first call.
  */
final class RestClientCdiExtension extends Extension:
  @volatile private var skipped: Seq[String] = Nil
  private val injected = mutable.LinkedHashMap.empty[String, ClassDescriptor[?]]

  /** The contracts whose calls an injection point asks for, checked at deployment (A-RS10). */
  def injectionPoint(@Observes event: ProcessInjectionPoint[?, ?]): Unit =
    RestClientCdiExtension.contractOf(event.injectionPoint.tpe).foreach(d => injected.synchronized(injected(d.fullName) = d))

  def afterDiscovery(@Observes event: AfterBeanDiscovery): Unit =
    // The client is closed with the container, and with it the engine it made itself (A-RS3).
    event
      .addBean[Client]()
      .types(Reflection.typeOf[Client])
      .scope[Singleton]
      .produceWith[Client](i => RestClientCdiExtension.client(i))
      .destroyWith((client, _) => client.close())
    for d <- RestClientCdiExtension.traits do
      event
        .addBean[Any]()
        .types(d.tpe)
        .scope[Singleton]
        .produceWith[Any] { i =>
          val client  = i.select[Client].get
          val targets = i.select[ClientTargets]
          val uri     = if targets.isUnsatisfied then RestClientCdiExtension.declared(d) else targets.get.target(d, RestClientCdiExtension.declared(d))
          client.target(uri).proxy(using new TypeToken[Any](d.tpe))
        }
    for d <- RestClientCdiExtension.contracts do
      event
        .addBean[Any]()
        .types(RestClientCdiExtension.callsOf(d))
        .scope[Singleton]
        .produceWith[Any] { i =>
          val client  = i.select[Client].get
          val targets = i.select[ClientTargets]
          val uri     = if targets.isUnsatisfied then RestClientCdiExtension.declared(d) else targets.get.target(d, RestClientCdiExtension.declared(d))
          val target  = client.target(uri)
          val token   = new TypeToken[Any](d.tpe)
          if RestClientCdiExtension.inBrowser(client) then DeferredCalls.later(target, token) else target.calls(using token)
        }

  def afterValidation(@Observes event: AfterDeploymentValidation, manager: BeanManager): Unit =
    val traits    = RestClientCdiExtension.traits
    val contracts = injected.synchronized(injected.values.toVector).sortBy(_.fullName)
    val validating = manager.bootstrapMode == BootstrapMode.Validate
    val client: Option[Client] =
      if traits.isEmpty && contracts.isEmpty then None
      else if validating then Some(ClientBuilder.newBuilder.engine(RestClientCdiExtension.NoEngine).build())
      else Some(manager.createInstance().select[Client].get).filterNot(RestClientCdiExtension.inBrowser)
    for client <- client do
      val left = Vector.newBuilder[String]
      for d <- traits do
        Proxies.plans(d, client) match
          case Right(_) =>
          case Left(problems) =>
            val (later, now) = problems.partition(p => validating && RestClientCdiExtension.dependsOnProviders(p))
            left ++= later.map(p => s"${d.name}: $p")
            now.foreach(p => event.addDeploymentProblem(new DeploymentException(Seq(s"${d.name}: $p"))))
      for d <- contracts do
        Proxies.plans(d, client, deferred = true) match
          case Right(_) =>
          case Left(problems) =>
            val (later, now) = problems.partition(p => validating && RestClientCdiExtension.dependsOnProviders(p))
            left ++= later.map(p => s"${d.name}'s calls: $p")
            now.foreach(p => event.addDeploymentProblem(new DeploymentException(Seq(s"${d.name}'s calls: $p"))))
      skipped = left.result()

  /** What a validation bootstrap could not check: the problems of a trait that the customizers' providers may solve. */
  def skippedInValidation: Seq[String] = skipped

object RestClientCdiExtension:
  /** The `@RestClient` traits of the program, by name. */
  def traits: Seq[ClassDescriptor[?]] =
    Reflection.registry.annotatedWith[RestClient].filter(_.kind == ClassKind.Trait).sortBy(_.fullName)

  def declared(d: ClassDescriptor[?]): String = d.annotation[RestClient].fold("")(_.value)

  /** The contracts of the program (A-RS10): the traits with `@Path`, their own or a parent trait's, by name. */
  def contracts: Seq[ClassDescriptor[?]] =
    Reflection.registry.annotatedWith[Path].filter(_.kind == ClassKind.Trait).sortBy(_.fullName)

  private val callsSymbol = Reflection.typeOf[DeferredCalls[Any]].classSymbol.get

  /** `DeferredCalls[T]` for the contract `T`. */
  def callsOf(d: ClassDescriptor[?]): Type = Type.Applied(Type.Class(callsSymbol), Seq(d.tpe))

  /** The contract of a type `DeferredCalls[T]`. */
  def contractOf(tpe: Type): Option[ClassDescriptor[?]] = tpe match
    case Type.Applied(Type.Class(s), Seq(t)) if s == callsSymbol => t.classSymbol.flatMap(Reflection.registry.bySymbol).filter(_.kind == ClassKind.Trait)
    case _                                                        => None

  /** An engine that forbids headers is a browser's. */
  private def inBrowser(client: Client): Boolean = client.engine.forbidsHeaders

  /** A reader, a writer or a converter that a customizer's feature may register. */
  private def dependsOnProviders(problem: String): Boolean =
    problem.contains("no registered provider") || problem.contains("has no conversion to a string")

  /** The client of 11.7: the customizers, then the client filters that are beans, then the engine in the call's
    * contexts.
    */
  def client(beans: Instance[Any]): Client =
    val builder = ClientBuilder.newBuilder
    beans.select[ClientCustomizer].foreach(_.customize(builder))
    beans.select[ClientRequestFilter].foreach(f => builder.register(f))
    beans.select[ClientResponseFilter].foreach(f => builder.register(f))
    // Closing the client closes the wrapper and the platform's engine in it; an engine a customizer set is its owner's (A-RS3).
    builder.build(new ContextEngine(builder.engineOrDefault))

  /** The engine of the client a validation bootstrap plans the traits with: it sends nothing. */
  private object NoEngine extends ClientEngine:
    def name: String                             = "none: a validation bootstrap sends no request"
    def canBlock: Boolean                        = true
    def forbidsHeaders: Boolean                  = false
    def await[T](future: Future[T]): T           = throw new IllegalStateException(name)
    def send(request: EngineRequest): EngineCall = throw new IllegalStateException(name)

/** An engine that runs what follows the answer, the response filters, the reader and what the caller chains on the
  * result's future without an executor of its own, in the contexts that were active when the call was sent (11.7,
  * `Contexts.snapshot`), so that a response filter sees the request the call was made in. Without a container active
  * where the call is sent it adds nothing.
  */
final class ContextEngine(val engine: ClientEngine) extends ClientEngine:
  def name: String                   = engine.name
  def canBlock: Boolean              = engine.canBlock
  def forbidsHeaders: Boolean        = engine.forbidsHeaders
  def await[T](future: Future[T]): T = engine.await(future)
  override def streams: Boolean      = engine.streams
  override def proxies: Boolean      = engine.proxies
  override def close(): Unit         = engine.close()

  override def schedule(millis: Long, task: () => Unit): () => Unit = engine.schedule(millis, inContexts match
    case None    => task
    case Some(s) => () => s.run(task())
  )

  /** A stream's events too are heard in the contexts it was opened in (since 1.2, 11.8). */
  override def follow(request: EngineRequest, body: EngineBody): EngineCall =
    val snapshot = inContexts
    val heard = snapshot match
      case None => body
      case Some(s) =>
        new EngineBody:
          def piece(bytes: Array[Byte]): Unit    = s.run(body.piece(bytes))
          def ended(): Unit                      = s.run(body.ended())
          def failed(cause: EngineFailure): Unit = s.run(body.failed(cause))
    answered(engine.follow(request, heard), snapshot)

  def send(request: EngineRequest): EngineCall =
    val snapshot = inContexts
    answered(engine.send(request), snapshot)

  private def inContexts: Option[Contexts.Snapshot] =
    try Some(Contexts.snapshot())
    catch case NonFatal(_) => None

  private def answered(call: EngineCall, snapshot: Option[Contexts.Snapshot]): EngineCall =
    snapshot match
      case None => call
      case Some(s) =>
        val promise = Promise[EngineResponse]()
        call.response.onComplete(r => s.run(promise.complete(r)))(using ExecutionContext.parasitic)
        new EngineCall:
          def response: Future[EngineResponse] = promise.future
          def cancel(): Unit                   = call.cancel()
