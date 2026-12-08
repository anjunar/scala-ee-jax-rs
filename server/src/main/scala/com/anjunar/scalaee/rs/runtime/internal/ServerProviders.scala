package com.anjunar.scalaee.rs.runtime.internal

import scala.collection.mutable
import scala.util.control.NonFatal

import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.rs.NameBinding
import com.anjunar.scalaee.rs.common.{EntityProviders, WriterChain}
import com.anjunar.scalaee.rs.container.*
import com.anjunar.scalaee.rs.core.{Configuration, FeatureContext}
import com.anjunar.scalaee.rs.ext.*

// The providers of a deployment (docs/ARCHITECTURE.md 7.3, 7.4, 7.6, 8.2, 9.2), sorted by what they are once, at
// deployment. The filters and interceptors of each resource method are chosen there and kept in its plan (5.5): global
// ones, those bound by name, and those a DynamicFeature registers for it. Each kind is held in the array of its form,
// the synchronous one and the one that waits, the other null at that place (C37). A request asks no map and tests no
// provider's type.

/** A filter or an interceptor as deployment holds it: its priority, its place among the registrations, the annotation
  * classes that bind it by name (none: it is global), and whether its class carries `@ReadsEntity` (7.4, A-RS1).
  */
final class ProviderMember(val instance: AnyRef, val priority: Int, val index: Int, val name: String, val bindings: Set[String], val readsEntity: Boolean = false)

/** The filters and interceptors of one resource method, or of a response without one, each in the order it runs (7.4):
  * request filters and interceptors by ascending priority, response filters and request completions by descending. A filter is at its place in
  * the synchronous array or in the waiting one; the waiting array is null where no filter of the kind waits (8.2).
  */
final class MethodProviders(
    val requestFilters: Array[ContainerRequestFilter | Null],
    val waitingRequestFilters: Array[AsyncContainerRequestFilter | Null] | Null,
    val responseFilters: Array[ContainerResponseFilter | Null],
    val waitingResponseFilters: Array[AsyncContainerResponseFilter | Null] | Null,
    val readerInterceptors: Array[ReaderInterceptor],
    val writing: WriterChain.Members,
    /** The members by kind, for the deployment report. */
    val described: Seq[String],
    /** The names of the request filters, response filters and writer interceptors that wait, for the report (9.4). */
    val requestWaits: Seq[String] = Nil,
    val responseWaits: Seq[String] = Nil,
    val writerWaits: Seq[String] = Nil,
    /** The names of the reader interceptors, which a body reader that waits would make wait (8.2, C41). */
    val readerNames: Seq[String] = Nil,
    /** Where a synchronous writer interceptor comes before one that waits, what says so; null where none does (8.2). */
    val writerBlocks: String | Null = null,
    /** Whether a request filter reads the entity (`@ReadsEntity`): then the body is read before the filters (7.4). */
    val requestFiltersRead: Boolean = false,
    /** The request completions, by descending priority (7.1, A-RS2). */
    val completions: Array[RequestCompletion] = MethodProviders.NoCompletions
):
  def isEmpty: Boolean = requestFilters.isEmpty && responseFilters.isEmpty && readerInterceptors.isEmpty && writing.isEmpty && completions.isEmpty

object MethodProviders:
  val NoCompletions: Array[RequestCompletion] = new Array[RequestCompletion](0)

/** A deployment's providers by kind. */
final class ServerProviders(
    val entities: EntityProviders,
    /** `@PreMatching` request filters, by ascending priority; global (7.4). */
    val preMatching: Array[ContainerRequestFilter | Null],
    /** Those of them that wait, at their places; null where none does (8.2). */
    val preMatchingWaiting: Array[AsyncContainerRequestFilter | Null] | Null,
    /** The names of those that wait, for the report. */
    val preMatchingWaits: Seq[String],
    /** Whether one of them reads the entity (`@ReadsEntity`): then the body is read before them (7.4). */
    val preMatchingRead: Boolean,
    requestFilters: Vector[ProviderMember],
    responseFilters: Vector[ProviderMember],
    readerInterceptors: Vector[ProviderMember],
    writerInterceptors: Vector[ProviderMember],
    completions: Vector[ProviderMember],
    /** Ordered so that the first whose class is that of the exception or one of its superclasses is the nearest (7.6). */
    val mappers: Array[ExceptionMapper[?]],
    val dynamicFeatures: Vector[DynamicFeature],
    /** The binding annotations of the `Application` subclass: providers bound by them are global (Spec 6.5.2). */
    applicationBindings: Set[String]
):
  /** The bound members that some resource method or the application binds; the others are reported. */
  private val used = mutable.Set.empty[ProviderMember]

  /** The members for a response without a resource method: the global ones (7.1). */
  val global: MethodProviders = choose(Set.empty, Nil)

  /** The members of a resource method: global, bound by the method's or its class's binding annotations, and those the
    * dynamic features register for it (`extra`, already in registration order after the others).
    */
  def forMethod(bindings: Set[String], extra: Seq[(Int, ProviderMember)]): MethodProviders = choose(bindings, extra)

  /** The bound members that nothing binds (Spec 6.5.2), as warnings for the report. */
  def unbound: Seq[String] =
    (requestFilters ++ responseFilters ++ readerInterceptors ++ writerInterceptors ++ completions).filter(m => m.bindings.nonEmpty && !used(m)).distinctBy(_.index).map { m =>
      s"${m.name}: bound by ${m.bindings.map(simple).mkString(", ")}, which no resource method and no Application carries; it never runs"
    }

  /** A symbol's simple name: `a/b/Name#` is `Name`. */
  private def simple(id: String): String =
    val s = id.stripSuffix("#").stripSuffix(".")
    s.substring(math.max(s.lastIndexOf('/'), s.lastIndexOf('.')) + 1)

  private def choose(bindings: Set[String], extra: Seq[(Int, ProviderMember)]): MethodProviders =
    val all = bindings ++ applicationBindings
    def applies(m: ProviderMember): Boolean =
      if m.bindings.isEmpty then true
      else if m.bindings.subsetOf(all) then
        if bindings.nonEmpty || applicationBindings.nonEmpty then synchronized(used += m)
        true
      else false
    def pick(members: Vector[ProviderMember], kind: Int): Vector[ProviderMember] = members.filter(applies) ++ extra.collect { case (`kind`, m) => m }
    val req  = pick(requestFilters, ServerProviders.RequestFilter).sortBy(m => (m.priority, m.index))
    val resp = pick(responseFilters, ServerProviders.ResponseFilter).sortBy(m => (-m.priority, m.index))
    val rd   = pick(readerInterceptors, ServerProviders.ReaderInterceptor).sortBy(m => (m.priority, m.index))
    val wr   = pick(writerInterceptors, ServerProviders.WriterInterceptor).sortBy(m => (m.priority, m.index))
    val done = pick(completions, ServerProviders.Completion).sortBy(m => (-m.priority, m.index))
    def names(what: String, ms: Vector[ProviderMember]): Seq[String] =
      if ms.isEmpty then Nil
      else
        def marks(m: ProviderMember): String =
          (if ServerProviders.waits(m.instance) then ", waits" else "") + (if m.readsEntity then ", reads the entity" else "")
        Seq(s"$what ${ms.map(m => s"${m.name} (${m.priority}${marks(m)})").mkString(", ")}")
    val (reqSync, reqWaiting)   = ServerProviders.requestForms(req.map(_.instance))
    val (respSync, respWaiting) = ServerProviders.responseForms(resp.map(_.instance))
    def waiting(ms: Vector[ProviderMember]): Seq[String] = ms.filter(m => ServerProviders.waits(m.instance)).map(_.name)
    val lastWaiting = wr.lastIndexWhere(m => ServerProviders.waits(m.instance))
    val before      = if lastWaiting < 0 then Vector.empty else wr.take(lastWaiting).filterNot(m => ServerProviders.waits(m.instance))
    val blocks =
      if before.isEmpty then null
      else s"the writer interceptor${if before.size > 1 then "s" else ""} ${before.map(_.name).mkString(", ")} come${if before.size == 1 then "s" else ""} before ${wr(lastWaiting).name}, which waits"
    new MethodProviders(
      reqSync,
      reqWaiting,
      respSync,
      respWaiting,
      rd.map(_.instance.asInstanceOf[ReaderInterceptor]).toArray,
      if wr.isEmpty then WriterChain.NoMembers else WriterChain.members(wr.map(_.instance)),
      names("request filters", req) ++ names("response filters", resp) ++ names("reader interceptors", rd) ++ names("writer interceptors", wr) ++ names("completions", done),
      waiting(req),
      waiting(resp),
      waiting(wr),
      rd.map(_.name),
      blocks,
      req.exists(_.readsEntity),
      if done.isEmpty then MethodProviders.NoCompletions else done.map(_.instance.asInstanceOf[RequestCompletion]).toArray
    )

  /** The mapper of the nearest class (7.6); null where none maps the exception. */
  def mapperFor(e: Throwable): ExceptionMapper[Throwable] | Null =
    var i = 0
    while i < mappers.length do
      val m = mappers(i)
      if m.exceptionClass.isInstance(e) then return m.asInstanceOf[ExceptionMapper[Throwable]]
      i += 1
    null

object ServerProviders:
  final val RequestFilter     = 0
  final val ResponseFilter    = 1
  final val ReaderInterceptor = 2
  final val WriterInterceptor = 3
  final val Completion        = 4

  /** The places of what dynamic features register: after every registration, each feature's after the one before. */
  final val DynamicStart = 1000000
  final val DynamicStep  = 10000

  /** The annotation classes that bind a provider's class or a method by name: those whose class carries `@NameBinding`. */
  def bindingsOf(annotations: Seq[Annotation]): Set[String] =
    annotations.filter(_.metaAnnotations.exists(_.instance.exists(_.isInstanceOf[NameBinding]))).map(_.annotationType.value).toSet

  /** The kinds of filter and interceptor a component is, as the constants above, in either form; a component may be
    * several.
    */
  def kinds(component: AnyRef): Seq[Int] =
    val out = mutable.ArrayBuffer.empty[Int]
    component match
      case _: ContainerRequestFilter | _: AsyncContainerRequestFilter => out += RequestFilter
      case _                                                          =>
    component match
      case _: ContainerResponseFilter | _: AsyncContainerResponseFilter => out += ResponseFilter
      case _                                                            =>
    component match
      case _: ReaderInterceptor => out += ReaderInterceptor
      case _                    =>
    component match
      case _: WriterInterceptor | _: AsyncWriterInterceptor => out += WriterInterceptor
      case _                                                =>
    component match
      case _: RequestCompletion => out += Completion
      case _                    =>
    out.toSeq

  /** Whether a filter or interceptor is one that waits (8.2); a provider of both forms of a kind is taken as the one
    * that waits, the form for platforms that cannot block.
    */
  def waits(component: AnyRef): Boolean = component match
    case _: AsyncContainerRequestFilter | _: AsyncContainerResponseFilter | _: AsyncWriterInterceptor => true
    case _                                                                                            => false

  /** Request filters, in their order, split into the two forms; the waiting array null where none waits. */
  def requestForms(filters: Seq[AnyRef]): (Array[ContainerRequestFilter | Null], Array[AsyncContainerRequestFilter | Null] | Null) =
    val sync    = new Array[ContainerRequestFilter | Null](filters.size)
    val waiting = new Array[AsyncContainerRequestFilter | Null](filters.size)
    var any     = false
    for (f, i) <- filters.zipWithIndex do
      f match
        case a: AsyncContainerRequestFilter =>
          waiting(i) = a
          any = true
        case s: ContainerRequestFilter => sync(i) = s
        case other                     => throw new IllegalArgumentException(s"${other.getClass.getName} is not a request filter")
    (sync, if any then waiting else null)

  /** Response filters, in their order, split into the two forms; the waiting array null where none waits. */
  def responseForms(filters: Seq[AnyRef]): (Array[ContainerResponseFilter | Null], Array[AsyncContainerResponseFilter | Null] | Null) =
    val sync    = new Array[ContainerResponseFilter | Null](filters.size)
    val waiting = new Array[AsyncContainerResponseFilter | Null](filters.size)
    var any     = false
    for (f, i) <- filters.zipWithIndex do
      f match
        case a: AsyncContainerResponseFilter =>
          waiting(i) = a
          any = true
        case s: ContainerResponseFilter => sync(i) = s
        case other                      => throw new IllegalArgumentException(s"${other.getClass.getName} is not a response filter")
    (sync, if any then waiting else null)

  /** Exception mappers ordered so that a subclass's mapper comes before its superclass's (7.6): by how many of the other
    * mappers' classes are superclasses of its own, the most first; then by priority, then by registration. Ordered once,
    * here, without walking a class's superclasses at a request.
    */
  def orderMappers(mappers: Seq[(ExceptionMapper[?], Int, Int)]): Array[ExceptionMapper[?]] =
    def depth(m: ExceptionMapper[?]): Int =
      mappers.count((o, _, _) => (o.exceptionClass ne m.exceptionClass) && o.exceptionClass.isAssignableFrom(m.exceptionClass))
    mappers.sortBy((m, priority, index) => (-depth(m), priority, index)).map(_._1).toArray

/** The context a `DynamicFeature` registers its providers with for one resource method (7.4): filters and interceptors
  * only, as Jakarta REST has it (Spec 6.5.3); anything else is a problem of the deployment.
  */
final class DynamicFeatureContext(
    val configuration: Configuration,
    registry: ClassRegistry,
    feature: String,
    method: String,
    start: Int,
    problem: String => Unit
) extends FeatureContext:
  val registered = mutable.ArrayBuffer.empty[(Int, ProviderMember)]
  private val seen = mutable.ArrayBuffer.empty[AnyRef]

  def property(name: String, value: Any): FeatureContext =
    problem(s"$feature: sets the property '$name' for $method; a dynamic feature registers filters and interceptors only")
    this

  def register(component: AnyRef): FeatureContext = add(component, -1)

  def register(component: AnyRef, priority: Int): FeatureContext = add(component, priority)

  private def add(component: AnyRef, priority: Int): FeatureContext =
    if !seen.exists(_ eq component) then
      seen += component
      val ks = ServerProviders.kinds(component)
      if ks.isEmpty then
        problem(s"$feature: registers ${component.getClass.getSimpleName.stripSuffix("$")} for $method, which is no filter or interceptor (Spec 6.5.3)")
      else
        val d = registry.forClass(component.getClass).orNull.asInstanceOf[ClassDescriptor[?] | Null]
        val p = if priority >= 0 then priority else EntityProviders.priorityOf(component, registry)
        val name = if d == null then component.getClass.getSimpleName.stripSuffix("$") else d.name
        val m    = new ProviderMember(component, p, start + seen.size, name, Set.empty, d != null && d.isAnnotated[ReadsEntity])
        ks.foreach(k => registered += k -> m)
    this
