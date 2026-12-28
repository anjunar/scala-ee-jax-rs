package com.anjunar.scalaee.rs.runtime

import scala.collection.mutable
import scala.util.control.NonFatal

import com.anjunar.scalaee.annotation.Priority
import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.rs.{ApplicationPath, DeploymentException, Path}
import com.anjunar.scalaee.rs.common.{Annotated, Blocking, EntityProviders, EntityValidator}
import com.anjunar.scalaee.rs.container.{DynamicFeature, PreMatching, ReadsEntity}
import com.anjunar.scalaee.rs.core.{Application, Configuration, Context, Feature, FeatureContext}
import com.anjunar.scalaee.rs.ext.*
import com.anjunar.scalaee.rs.model.*
import com.anjunar.scalaee.rs.runtime.internal.*
import com.anjunar.scalaee.rs.runtime.spi.{InstanceFactory, RestExchange}

// Deployment (docs/ARCHITECTURE.md 9): a closed set of resource classes and providers, found through Reflection's
// registry or listed, built into the model of 5 and checked by 9.4, every problem reported together. What deploys is a
// RestApplication, which a floor gives its requests through the seam of 9.5.

/** A deployed REST application (9.2): its model, its report, and the requests a floor gives it. */
final class RestApplication private[runtime] (
    val model: ResourceModel,
    /** The ties a wildcard leaves and the templates that shadow others (6); none stops the deployment. */
    val warnings: Seq[String],
    /** The routes with their plans, as text (9.4). */
    val report: String,
    val configuration: Configuration,
    /** Whether the platform may block, as the deployment was told (8.1, 9.2): a floor gives its requests this. */
    val blocking: Boolean,
    dispatcher: Dispatcher,
    plans: Seq[(ResourceMethod, MethodPlan)] = Nil,
    links: LinkResolver | Null = null
):
  /** The application's path: `/service`, or empty for the root. */
  def applicationPath: String = model.applicationPath

  /** Answers one request (7.1). The call returns when the response is sent or when the request waits; a request that
    * waits goes on in a later turn from the exchange's `execute` (8.1).
    */
  def handle(exchange: RestExchange): Unit = dispatcher.handle(exchange)

  /** Cuts the streams of events that are open (8.6; since 1.2), after what waits in them is sent. A server that stops
    * waits for the requests it is answering, and a stream may never end by itself, so who stops one calls this right
    * before; `SeBootstrap` and the CDI module do. A stream that is cut has not ended: its client connects again, and
    * reaches the server that takes over. Closing an `EventHub` instead tells every client that nothing more will come.
    */
  def stopStreams(): Unit = dispatcher.streams.stop()

  /** Calls the resource method outside HTTP (10.7); see [[ResourceInvoker]]. */
  def invoker(method: ResourceMethod): ResourceInvoker =
    plans.find(_._1 eq method) match
      case Some((_, plan)) => new ResourceInvoker(plan, dispatcher.factory)
      case None            => throw new IllegalArgumentException(s"${method.name} is not a resource method of this application")

  /** The link [[Links.to]] describes (10.7), `application.link(Links.to[Posts](_.read(post)))`. */
  def link(call: LinkCall): Link =
    val l = links
    if l == null then throw new IllegalStateException("this application was not deployed with links") else l.resolve(call)

/** What a deployment gave: the model, every problem together, the warnings, the report, and the application where there
  * was no problem. A problem names its class and its method where it has them, so that CDI's module can add it as a
  * definition error of the class's bean (C54).
  */
final class Deployment private[runtime] (
    val model: ResourceModel,
    val problems: Seq[DeploymentProblem],
    val warnings: Seq[String],
    val report: String,
    app: RestApplication | Null,
    wanting: java.util.IdentityHashMap[DeploymentProblem, Wanted] = new java.util.IdentityHashMap()
):
  def isValid: Boolean                     = problems.isEmpty
  def application: Option[RestApplication] = Option(app)

  /** Whether the problem may come from the provider class's absence (F-C2-2): a resource's parameter that no converter
    * makes or that is read as the entity, where the provider is a converter or a binder; an entity that no reader reads
    * or a result that no writer writes, where it is a reader or a writer whose type may be chosen for it; any of these,
    * where it is a feature, which may register providers of every kind. CDI's validation bootstrap leaves out a provider
    * that it cannot make without the container, and does not report what this says that provider may have served.
    */
  private[rs] def mayLack(problem: DeploymentProblem, provider: ClassDescriptor[?]): Boolean =
    mayLack(problem, Seq(provider))

  /** The same of several providers, which together may have served all that the problem stands for (since 1.2). */
  private[rs] def mayLack(problem: DeploymentProblem, providers: Iterable[ClassDescriptor[?]]): Boolean =
    val wanted = wanting.get(problem)
    wanted != null && wanted.mayBe(providers)

object RestApplication:
  /** A builder over the registry the runtime assembles. */
  def builder: RestApplicationBuilder = new RestApplicationBuilder(Reflection.registry)

  /** A builder over another registry. */
  def builder(registry: ClassRegistry): RestApplicationBuilder = new RestApplicationBuilder(registry)

  /** The priority of a provider without `@Priority`: Jakarta's `Priorities.USER`. */
  final val DefaultPriority = 5000

  /** The provider traits the server's runtime used in 1.0, for the problem of a provider that implements none. A constant
    * of the frozen API, kept as it was; since 1.1 the problem names `RequestCompletion` too.
    */
  final val ProviderTraits =
    "MessageBodyReader, MessageBodyWriter, ContainerRequestFilter, ContainerResponseFilter, ReaderInterceptor, WriterInterceptor, ExceptionMapper, DynamicFeature, Feature, ParamConverterProvider, ModelValidator, ParameterBinder, ParameterValidator and the counterparts that wait"

  /** The provider traits the runtime uses since 1.1, as the problem names them. */
  private[runtime] val providerTraits: String =
    ProviderTraits.replace("WriterInterceptor, ", "WriterInterceptor, RequestCompletion, ")

  /** The property that sets the threshold past which a response body is committed and streamed (8.5), in bytes. */
  final val ResponseBuffer = "com.anjunar.scalaee.rs.response.buffer"

  /** The property that sets how many fields a form entity may have (7.2): 1,000 by default, as the servlet container's
    * `maxParameters`. A form with more is answered 400.
    */
  final val MaxFormFields = "com.anjunar.scalaee.rs.form.maxFields"

  /** The property that sets how long a stream of events is silent at most (8.6), in milliseconds: 15,000 by default. Where
    * no event is sent, a comment is, so that a client that is gone is noticed and a proxy does not close the connection;
    * this family's client takes twice the time without either as a lost connection. 0 sends none.
    */
  final val EventSilence = "com.anjunar.scalaee.rs.events.silence"

  /** The property that sets how many events may wait for a client that reads them more slowly than they come (8.6): 1,024
    * by default. Its stream is cut when one more comes, and it may come back.
    */
  final val EventBuffer = "com.anjunar.scalaee.rs.events.buffer"

  /** A provider's members and methods that carry `@Context` (10.4, A-RS5): a provider is made once and nothing is
    * injected into it, so such a member would stay empty. A member of its primary constructor is left to the check of
    * the constructor without parameters.
    */
  private[runtime] def contextInjection(d: ClassDescriptor[?]): Seq[String] =
    def context(as: Seq[Annotation]): Boolean = as.exists(_.instance.exists(_.isInstanceOf[Context]))
    val members = d.properties.filter(p => p.constructorParameter.isEmpty && context(p.declaredAnnotations)).map(p => s"the member '${p.name}'")
    val setters = d.methods.filter { m =>
      val r = Annotated.read(m)
      context(r.method) || r.parameters.exists(context)
    }.map(m => s"the method '${m.name}'")
    (members ++ setters).map(_ + " carries @Context; a provider is made once and nothing is injected into it: the request's context types come to it through the context its method is given, and what CDI makes through @Inject (10.4, 12.3)")

/** 9.2. Discovery and lists may be combined; an `Application` whose `classes` is not empty replaces both (9.1). */
final class RestApplicationBuilder private[runtime] (registry: ClassRegistry):
  private var discovering                      = false
  private val resourceList                     = mutable.ArrayBuffer.empty[ClassDescriptor[?]]
  private val providerList                     = mutable.ArrayBuffer.empty[ClassDescriptor[?]]
  private val registered                       = mutable.ArrayBuffer.empty[(AnyRef, Int)]
  private var app: Application | Null          = null
  private var appPath: String | Null           = null
  private val props                            = mutable.LinkedHashMap.empty[String, Any]
  private var factory: InstanceFactory         = InstanceFactory.default
  private var blockingPossible: Boolean        = Blocking.possible

  /** The classes with `@Path`, the classes with `@Provider` and the `Application` with `@ApplicationPath` of the
    * registry (9.1).
    */
  def discover(): this.type =
    discovering = true
    this

  def resources(descriptors: ClassDescriptor[?]*): this.type =
    resourceList ++= descriptors
    this

  def providers(descriptors: ClassDescriptor[?]*): this.type =
    providerList ++= descriptors
    this

  /** The application's `Application`: its `@ApplicationPath`, its properties, and its classes where it lists any. */
  def application(application: Application): this.type =
    app = application
    this

  /** A provider instance, or a `Feature`'s providers; its priority from its class's `@Priority`. */
  def register(provider: AnyRef): this.type =
    registered += provider -> -1
    this

  def register(provider: AnyRef, priority: Int): this.type =
    registered += provider -> priority
    this

  /** The application's path; before `@ApplicationPath`. */
  def path(path: String): this.type =
    appPath = path
    this

  def property(name: String, value: Any): this.type =
    props(name) = value
    this

  /** Where resource instances and providers come from (9.3); CDI's module gives its own. */
  def instances(factory: InstanceFactory): this.type =
    this.factory = factory
    this

  /** Whether the platform the application runs on may block (8.1, 8.2): the JVM's and a native image's default is yes,
    * Node.js's no. A floor that blocks on Node.js, WebAssembly with JSPI, says yes; a test says what its floor does.
    * Where it may not, a synchronous member that would have to wait for one that waits is a problem of the
    * deployment, and an `InputStream` entity reads the buffered body.
    */
  def blocking(possible: Boolean): this.type =
    blockingPossible = possible
    this

  /** Builds and checks; throws `DeploymentException` with every problem. */
  def build(): RestApplication =
    val d = deploy()
    d.application.getOrElse(throw new DeploymentException(d.problems.map(_.message)))

  /** Builds and checks; the problems are in the answer. */
  def deploy(): Deployment = new Deployer().run()

  private final class Deployer:
    private val problems = mutable.ArrayBuffer.empty[DeploymentProblem]

    private def problem(message: String, d: ClassDescriptor[?] | Null = null, m: Method[?] | Null = null): Unit =
      problems += new DeploymentProblem(message, Option(d), Option(m))

    private def concrete(d: ClassDescriptor[?]): Boolean = d.kind == ClassKind.Class && !d.modifiers.isAbstract

    /** An instance through a constructor without parameters. */
    private def make(d: ClassDescriptor[?], what: String): AnyRef | Null =
      d.constructors.find(_.parameters.isEmpty) match
        case None =>
          problem(s"${d.name}: $what needs a constructor without parameters", d)
          null
        case Some(c) =>
          try c.newInstance().asInstanceOf[AnyRef]
          catch
            case NonFatal(e) =>
              problem(s"${d.name}: $what could not be made: $e", d)
              null

    private def priorityOf(d: ClassDescriptor[?] | Null): Int =
      if d == null then RestApplication.DefaultPriority else d.annotation[Priority].fold(RestApplication.DefaultPriority)(_.value)

    def run(): Deployment =
      // 9.1: the Application.
      var application: Application | Null      = app
      var appDescriptor: ClassDescriptor[?] | Null =
        if app != null then registry.forClass(app.getClass).orNull.asInstanceOf[ClassDescriptor[?] | Null] else null
      if application == null && discovering then
        val found = registry.annotatedWith[ApplicationPath].filter(concrete)
        if found.size > 1 then
          problem(s"more than one Application with @ApplicationPath (${found.map(_.name).mkString(", ")}); name the one to deploy with application(...)")
        for d <- found.headOption do
          make(d, "an Application") match
            case null           =>
            case a: Application =>
              application = a
              appDescriptor = d
            case _ => problem(s"${d.name}: carries @ApplicationPath and is no Application", d)
      val listed = if application == null then Nil else application.nn.classes

      // The candidates: an Application's list, else discovery and the builder's lists.
      val resourceCandidates = mutable.ArrayBuffer.empty[ClassDescriptor[?]]
      val providerCandidates = mutable.ArrayBuffer.empty[ClassDescriptor[?]]
      val explicitResources  = mutable.ArrayBuffer.empty[ClassDescriptor[?]]
      val contracts = ContractSource.discovered(registry)
      if listed.nonEmpty then
        for d <- listed do
          if d.isAnnotated[Provider] then providerCandidates += d
          else if d.isAnnotated[Path] || ContractSource.forClass(d, contracts).nonEmpty then
            resourceCandidates += d
            explicitResources += d
          else problem(s"${d.name}: listed by ${appDescriptor.nn.name}, and neither a resource class (@Path) nor a provider (@Provider)", d)
      else
        if discovering then
          resourceCandidates ++= registry.annotatedWith[Path]
          if factory.makesResources then
            resourceCandidates ++= contracts.map(_.descriptor).filterNot(d => resourceCandidates.exists(c => concrete(c) && c.isSubclassOf(d)))
          else
            resourceCandidates ++= registry.classes.filter(d => concrete(d) && ContractSource.forClass(d, contracts).nonEmpty)
          providerCandidates ++= registry.annotatedWith[Provider].filter(concrete)
        resourceCandidates ++= resourceList
        explicitResources ++= resourceList
        providerCandidates ++= providerList
      val resources = resourceCandidates.distinctBy(_.id.value).toVector
      val providers = providerCandidates.distinctBy(_.id.value).toVector

      // 9.1: the path, `/service` or empty.
      val pathText = Option(appPath).orElse(Option(appDescriptor).flatMap(_.nn.annotation[ApplicationPath]).map(_.value)).getOrElse("")
      val path     = pathText.stripPrefix("/").stripSuffix("/") match
        case ""    => ""
        case other => "/" + other

      // Providers (9.2, 9.3): those of classes, one instance each, then those registered, each once by identity. A
      // Feature registers its own through a context that is kept where its `configure` answers true.
      val found        = mutable.ArrayBuffer.empty[Found]
      val seen         = mutable.ArrayBuffer.empty[AnyRef]
      val instancesGiven        = mutable.ArrayBuffer.empty[AnyRef]
      val enabled      = mutable.ArrayBuffer.empty[Feature]
      val featureProps = mutable.LinkedHashMap.empty[String, Any]
      def appProps: Map[String, Any] = if application == null then Map.empty else application.nn.properties
      def add(p: AnyRef, priority: Int, known: ClassDescriptor[?] | Null): Unit =
        if !seen.exists(_ eq p) then
          seen += p
          if known == null then instancesGiven += p
          val d    = if known != null then known else registry.forClass(p.getClass).orNull.asInstanceOf[ClassDescriptor[?] | Null]
          val name = if d == null then p.getClass.getSimpleName.stripSuffix("$") else d.name
          if d != null then RestApplication.contextInjection(d).foreach(m => problem(s"$name: $m", d))
          p match
            case f: Feature =>
              val context = new DeployContext(new ConfigurationValue(appProps ++ props ++ featureProps, Nil, instancesGiven.toSeq, enabled.toSeq))
              val on =
                try f.configure(context)
                catch
                  case NonFatal(e) =>
                    problem(s"$name: the feature failed: $e", d)
                    false
              if on then
                enabled += f
                featureProps ++= context.properties
                for (c, cp) <- context.pending do add(c, cp, null)
            case _ => found += new Found(p, if priority >= 0 then priority else priorityOf(d), name, d, found.size)
      for d <- providers do
        if !concrete(d) then problem(s"${d.name}: a provider must be a concrete class", d)
        else
          val made = factory.provider(d) match
            case null => make(d, "a provider")
            case p    => p
          if made != null then add(made.nn, -1, d)
      for (p, priority) <- registered do add(p, priority, null)

      // 7.3, 7.4, 7.6: the providers by kind.
      val entityList  = mutable.ArrayBuffer.empty[(AnyRef, Int)]
      val preMatching = mutable.ArrayBuffer.empty[ProviderMember]
      val byKind      = Array.fill(5)(mutable.ArrayBuffer.empty[ProviderMember])
      val mapperList  = mutable.ArrayBuffer.empty[(ExceptionMapper[?], Int, Int)]
      val dynamic     = mutable.ArrayBuffer.empty[DynamicFeature]
      val converters  = mutable.ArrayBuffer.empty[ParamConverterProvider]
      val binders     = mutable.ArrayBuffer.empty[(BinderMember, Int, Int)]
      val validators  = mutable.ArrayBuffer.empty[ModelValidator]
      val checks      = mutable.ArrayBuffer.empty[(ParameterValidator, Int, Int)]
      for f <- found do
        val p    = f.instance
        var used = false
        p match
          case _: MessageBodyReader[?] | _: MessageBodyWriter[?] | _: AsyncMessageBodyReader[?] =>
            entityList += p -> f.priority
            used = true
          case _ =>
        p match
          case _: ParameterBinder[?] | _: AsyncParameterBinder[?] =>
            binders += ((new BinderMember(p, f.name), f.priority, f.index))
            used = true
          case _ =>
        val kinds = ServerProviders.kinds(p)
        if kinds.nonEmpty then
          used = true
          val d   = f.descriptor
          val pre = d != null && d.isAnnotated[PreMatching]
          val m   = new ProviderMember(p, f.priority, f.index, f.name, if d == null || pre then Set.empty else ServerProviders.bindingsOf(d.annotations), d != null && d.isAnnotated[ReadsEntity])
          for k <- kinds do if pre && k == ServerProviders.RequestFilter then preMatching += m else byKind(k) += m
        p match
          case m: ExceptionMapper[?] =>
            mapperList += ((m, f.priority, f.index))
            used = true
          case _ =>
        p match
          case df: DynamicFeature =>
            dynamic += df
            used = true
          case _ =>
        p match
          case c: ParamConverterProvider =>
            converters += c
            used = true
          case _ =>
        p match
          case v: ModelValidator =>
            validators += v
            used = true
          case _ =>
        p match
          case v: ParameterValidator =>
            checks += ((v, f.priority, f.index))
            used = true
          case _ =>
        if !used then problem(s"${f.name}: a provider that implements no provider trait the runtime uses (${RestApplication.providerTraits})", f.descriptor)
      val entities = EntityProviders(entityList.toSeq, registry, problem(_), waitingReaders = true)
      val preSorted                 = preMatching.sortBy(m => (m.priority, m.index)).toSeq
      val (preSync, preWaiting)     = ServerProviders.requestForms(preSorted.map(_.instance))
      val serverProviders = new ServerProviders(
        entities,
        preSync,
        preWaiting,
        preSorted.filter(m => ServerProviders.waits(m.instance)).map(_.name),
        preSorted.exists(_.readsEntity),
        byKind(ServerProviders.RequestFilter).toVector,
        byKind(ServerProviders.ResponseFilter).toVector,
        byKind(ServerProviders.ReaderInterceptor).toVector,
        byKind(ServerProviders.WriterInterceptor).toVector,
        byKind(ServerProviders.Completion).toVector,
        ServerProviders.orderMappers(mapperList.toSeq),
        dynamic.toVector,
        if appDescriptor == null then Set.empty else ServerProviders.bindingsOf(appDescriptor.nn.annotations)
      )

      // 5, 9.4: the model, checked while it is built.
      // 8.2: where a synchronous writer interceptor that applies to every response comes before one that waits.
      if !blockingPossible then
        val wb = serverProviders.global.writerBlocks
        if wb != null then problem(s"${wb}; it would have to wait inside its proceed(), and this platform cannot block (8.2)")
      val orderedBinders = binders.sortBy((_, priority, index) => (priority, index)).map(_._1).toSeq
      val builder = new ModelBuilder(registry, new Converters(registry, converters.toSeq), entities, !factory.makesResources, orderedBinders)
      for d <- explicitResources.distinctBy(_.id.value) if !builder.isRoot(d) do builder.notARoot(d)
      val built = builder.build(path, resources)
      problems ++= built.problems
      val model = built.model

      // 5.5: the plans, with each method's filters and interceptors; 6: the routes, each template compiled once, here.
      val classes       = (resources ++ providers).distinctBy(_.id.value)
      val configuration = new ConfigurationValue(appProps ++ props ++ featureProps, classes, instancesGiven.toSeq, enabled.toSeq)
      val plans         = new Plans(built, factory, serverProviders, configuration, registry, (message, rm) => problem(message, rm.resource.descriptor, rm.method), blockingPossible, checks.sortBy((_, priority, index) => (priority, index)).map(_._1).toSeq)
      val planned  = mutable.ArrayBuffer.empty[(ResourceMethod, MethodPlan)]
      val specs    = mutable.ArrayBuffer.empty[ClassSpec]
      def compiles(text: String, ofClass: Boolean, d: ClassDescriptor[?], m: Method[?] | Null): Boolean =
        try
          if ofClass then Template.ofClass(text) else Template.ofMethod(text)
          true
        catch
          case NonFatal(_) =>
            // The platform's own message differs between the JVM and JavaScript; the template says what is wrong.
            problem(s"${if m == null then d.name else s"${d.name}.${m.nn.name}"}: a pattern of the template '$text' is not one this platform's regular expressions take", d, m)
            false
      for rc <- model.resources if compiles(rc.path.text, true, rc.descriptor, null) do
        val methods = rc.methods.filter(rm => rm.subPath.forall(t => compiles(t.text, false, rc.descriptor, rm.method))).map { rm =>
          val plan = plans.plan(rm)
          planned += rm -> plan
          MethodSpec(rm.method.name, Some(rm.httpMethod), rm.subPath.map(_.text), rm.produces, rm.consumes, None, plan)
        }
        specs += ClassSpec(rc.descriptor.name, Some(rc.path.text), rc.produces, rc.consumes, methods)
      val routes = new Routes(specs.toSeq)
      for n <- routes.problems do
        val first = n.methods.headOption.map(_.spec.payload.asInstanceOf[MethodPlan].method)
        problems += new DeploymentProblem(n.message, first.map(_.resource.descriptor), first.map(_.method))
      val ties    = routes.warnings.map(_.message)
      val shadows = routes.shadows.map(_.message)
      val unbound = serverProviders.unbound

      // 9.4: the application's own checks, with the runtime's.
      for v <- validators do
        try
          problems ++= v.validate(model)
          v match
            case e: EntityValidator =>
              for p <- e.validateEntities(model, entities) do
                problems += p.problem
                built.wanting.put(p.problem, Wanted.of(p, registry))
            case _ =>
        catch case NonFatal(e) => problem(s"${v.getClass.getSimpleName}: the model validator failed: $e")

      val providerLines = found.sortBy(_.priority).map(f => (f.name, f.priority)).toSeq
      val report   = Report(path, model, planned.toSeq, providerLines, built, factory, problems.toSeq, ties, shadows, unbound)
      val warnings = ties ++ shadows ++ unbound
      val deployed =
        if problems.nonEmpty then null
        else
          def number(property: String, default: Int): Int = configuration.property(property) match
            case Some(n: Int)    => n
            case Some(s: String) => s.trim.toIntOption.getOrElse(default)
            case _               => default
          val dispatcher = new Dispatcher(
            new Tree(routes), configuration, if application == null then Report.NoApplication else application.nn, factory, serverProviders,
            number(RestApplication.ResponseBuffer, Dispatcher.DefaultResponseBuffer), number(RestApplication.MaxFormFields, Dispatcher.DefaultFormFields),
            math.max(1, number(RestApplication.EventBuffer, Dispatcher.DefaultEventBuffer)), math.max(0, number(RestApplication.EventSilence, Dispatcher.DefaultEventSilence)))
          new RestApplication(model, warnings, report, configuration, blockingPossible, dispatcher, planned.toSeq, new LinkResolver(model, converters.toSeq, registry))
      new Deployment(model, problems.toSeq, warnings, report, deployed, built.wanting)

  /** A provider as deployment found it: its priority, its place among the registrations, its class's descriptor. */
  private final class Found(val instance: AnyRef, val priority: Int, val name: String, val descriptor: ClassDescriptor[?] | Null, val index: Int)

  /** What a `Feature` registers with at deployment (9.2): kept only where its `configure` answers true. */
  private final class DeployContext(val configuration: Configuration) extends FeatureContext:
    val pending    = mutable.ArrayBuffer.empty[(AnyRef, Int)]
    val properties = mutable.LinkedHashMap.empty[String, Any]

    def property(name: String, value: Any): FeatureContext =
      properties(name) = value
      this

    def register(component: AnyRef): FeatureContext =
      pending += component -> -1
      this

    def register(component: AnyRef, priority: Int): FeatureContext =
      pending += component -> priority
      this

/** The deployment report (9.4). */
private object Report:
  val NoApplication: Application = new Application {}

  def apply(
      path: String,
      model: ResourceModel,
      plans: Seq[(ResourceMethod, MethodPlan)],
      providers: Seq[(String, Int)],
      built: BuiltModel,
      factory: InstanceFactory,
      problems: Seq[DeploymentProblem],
      ties: Seq[String],
      shadows: Seq[String],
      unbound: Seq[String]
  ): String =
    val sb = new StringBuilder
    sb.append(s"Deployment of ${if path.isEmpty then "/" else path}: ${model.resources.size} resource classes, ${model.methods.size} resource methods\n")
    if providers.nonEmpty then sb.append(s"Providers: ${providers.map((n, p) => s"$n ($p)").mkString(", ")}\n")
    sb.append("Routes\n")
    for (rm, plan) <- plans do
      sb.append(s"  ${rm.httpMethod} /${rm.path.text}  ${rm.name}\n")
      sb.append(s"    consumes ${types(rm.consumes)}; produces ${types(rm.produces)}\n")
      if rm.parameters.nonEmpty then sb.append(s"    parameters: ${rm.parameters.map(p => s"${p.name} = ${describe(p, built)}").mkString("; ")}\n")
      sb.append(s"    result: ${rm.result.describe}\n")
      // 8.5: an InputStream entity, read as the client sends where the platform blocks.
      if rm.parameters.exists(p => p.source == ParameterSource.Entity && Types.is(p.tpe, Types.InputStreamSym)) then
        sb.append(s"    body: ${if plan.streams then "read as the client sends" else "read whole first; the stream reads memory"}\n")
      val instance =
        if factory.makesResources then "from the instance factory"
        else if rm.resource.constructorParameters.isEmpty then "one per request"
        else s"one per request, its constructor's ${rm.resource.constructorParameters.map(p => s"${p.name} = ${describe(p, built)}").mkString("; ")}"
      sb.append(s"    instance: $instance; call: ${if plan.caller == null then "Reflection's dispatcher" else plan.caller.nn.describe}\n")
      for line <- plan.providers.described do sb.append(s"    $line\n")
      sb.append(s"    waits: ${if plan.waits.isEmpty then "no" else plan.waits.mkString(", ")}\n")
    section(sb, "Problems", problems.map(_.message))
    section(sb, "Ties under wildcards", ties)
    section(sb, "Shadowed templates", shadows)
    section(sb, "Providers that never run", unbound)
    sb.toString

  private def section(sb: StringBuilder, title: String, lines: Seq[String]): Unit =
    if lines.nonEmpty then
      sb.append(s"$title (${lines.size})\n")
      lines.foreach(l => sb.append("  ").append(l).append('\n'))

  private def types(ts: Seq[com.anjunar.scalaee.rs.core.MediaType]): String = if ts.isEmpty then "any" else ts.map(_.render).mkString(", ")

  private def describe(p: ResourceParameter, built: BuiltModel): String =
    val base = p.source match
      case ParameterSource.Bean(d, ps, ms) => s"bean ${d.name}(${(ps ++ ms).map(x => s"${x.name} = ${describe(x, built)}").mkString(", ")})"
      case other                           => s"${other.describe}: ${p.tpe.show}"
    val conversion = Option(built.conversions.get(p)).fold("")(c => s" by ${c.describe}")
    val default    = p.defaultValue.fold("")(v => s", default '$v'")
    val encoded    = if p.encoded then ", encoded" else ""
    base + conversion + default + encoded
