package com.anjunar.scalaee.rs.runtime

import scala.collection.mutable
import scala.util.control.NonFatal

import com.anjunar.scalaee.annotation.Priority
import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.rs.{ApplicationPath, DeploymentException, Path}
import com.anjunar.scalaee.rs.core.{Application, Configuration, Feature}
import com.anjunar.scalaee.rs.ext.{ParamConverterProvider, Provider}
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
    dispatcher: Dispatcher
):
  /** The application's path: `/service`, or empty for the root. */
  def applicationPath: String = model.applicationPath

  /** Answers one request (7.1). The call returns when the response is sent or when the request waits; a request that
    * waits goes on in a later turn from the exchange's `execute` (8.1).
    */
  def handle(exchange: RestExchange): Unit = dispatcher.handle(exchange)

/** What a deployment gave: the model, every problem together, the warnings, the report, and the application where there
  * was no problem. A problem names its class and its method where it has them, so that CDI's module can add it as a
  * definition error of the class's bean (C54).
  */
final class Deployment private[runtime] (
    val model: ResourceModel,
    val problems: Seq[DeploymentProblem],
    val warnings: Seq[String],
    val report: String,
    app: RestApplication | Null
):
  def isValid: Boolean                     = problems.isEmpty
  def application: Option[RestApplication] = Option(app)

object RestApplication:
  /** A builder over the registry the runtime assembles. */
  def builder: RestApplicationBuilder = new RestApplicationBuilder(Reflection.registry)

  /** A builder over another registry. */
  def builder(registry: ClassRegistry): RestApplicationBuilder = new RestApplicationBuilder(registry)

  /** The priority of a provider without `@Priority`: Jakarta's `Priorities.USER`. */
  final val DefaultPriority = 5000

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
      if listed.nonEmpty then
        for d <- listed do
          if d.isAnnotated[Provider] then providerCandidates += d
          else if d.isAnnotated[Path] then
            resourceCandidates += d
            explicitResources += d
          else problem(s"${d.name}: listed by ${appDescriptor.nn.name}, and neither a resource class (@Path) nor a provider (@Provider)", d)
      else
        if discovering then
          resourceCandidates ++= registry.annotatedWith[Path]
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

      // Providers: those of classes, one instance each (9.3), and those registered; by priority, stable.
      val instances = mutable.ArrayBuffer.empty[(AnyRef, Int, String)]
      for d <- providers do
        if !concrete(d) then problem(s"${d.name}: a provider must be a concrete class", d)
        else
          val made = factory.provider(d) match
            case null => make(d, "a provider")
            case p    => p
          if made != null then instances += ((made.nn, priorityOf(d), d.name))
      def add(p: AnyRef, priority: Int): Unit = p match
        case f: Feature => f.providers.foreach(add(_, priority))
        case _ =>
          val d = registry.forClass(p.getClass).orNull.asInstanceOf[ClassDescriptor[?] | Null]
          instances += ((p, if priority >= 0 then priority else priorityOf(d), if d == null then p.getClass.getSimpleName else d.name))
      for (p, priority) <- registered do add(p, priority)
      val ordered    = instances.sortBy(_._2).toVector
      val converters = mutable.ArrayBuffer.empty[ParamConverterProvider]
      val validators = mutable.ArrayBuffer.empty[ModelValidator]
      for (p, _, name) <- ordered do
        var used = false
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
        if !used then problem(s"$name: a provider that implements no provider trait the runtime uses (ParamConverterProvider, ModelValidator)")

      // 5, 9.4: the model, checked while it is built.
      val builder = new ModelBuilder(registry, new Converters(registry, converters.toSeq), !factory.makesResources)
      for d <- explicitResources.distinctBy(_.id.value) if !builder.isRoot(d) do builder.notARoot(d)
      val built = builder.build(path, resources)
      problems ++= built.problems
      val model = built.model

      // 5.5: the plans; 6: the routes, each template compiled once, here.
      val plans    = new Plans(built, factory)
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

      // 9.4: the application's own checks, with the runtime's.
      for v <- validators do
        try problems ++= v.validate(model)
        catch case NonFatal(e) => problem(s"${v.getClass.getSimpleName}: the model validator failed: $e")

      val classes       = (resources ++ providers).distinctBy(_.id.value)
      val configuration = new ConfigurationValue((if application == null then Map.empty[String, Any] else application.nn.properties) ++ props, classes, registered.map(_._1).toSeq)
      val report        = Report(path, model, planned.toSeq, ordered.map(p => (p._3, p._2)), built, factory, problems.toSeq, ties, shadows)
      val deployed =
        if problems.nonEmpty then null
        else
          val dispatcher = new Dispatcher(new Tree(routes), configuration, if application == null then Report.NoApplication else application.nn, factory)
          new RestApplication(model, ties ++ shadows, report, configuration, dispatcher)
      new Deployment(model, problems.toSeq, ties ++ shadows, report, deployed)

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
      shadows: Seq[String]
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
      val instance =
        if factory.makesResources then "from the instance factory"
        else if rm.resource.constructorParameters.isEmpty then "one per request"
        else s"one per request, its constructor's ${rm.resource.constructorParameters.map(p => s"${p.name} = ${describe(p, built)}").mkString("; ")}"
      sb.append(s"    instance: $instance; call: ${if plan.caller == null then "Reflection's dispatcher" else plan.caller.nn.describe}\n")
      sb.append(s"    waits: ${if plan.waits.isEmpty then "no" else plan.waits.mkString(", ")}\n")
    section(sb, "Problems", problems.map(_.message))
    section(sb, "Ties under wildcards", ties)
    section(sb, "Shadowed templates", shadows)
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
