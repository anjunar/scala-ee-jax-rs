package com.anjunar.scalaee.rs.json.mapper

import java.io.{InputStream, OutputStream}

import scala.concurrent.{ExecutionContext, Future}
import scala.util.control.NonFatal

import com.anjunar.scalaee.json.Json
import com.anjunar.scalaee.json.mapper.*
import com.anjunar.scalaee.json.mapper.spi.CallKind
import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.rs.{BeanParam, CookieParam, FormParam, HeaderParam, MatrixParam, NotFoundException, NotSupportedException, PathParam, QueryParam}
import com.anjunar.scalaee.rs.client.InvocationBuilder
import com.anjunar.scalaee.rs.common.{DeclaresMediaTypes, EntityProblem, EntityProviders, EntityUse, EntityValidator, EventPreparation, Streams, Text, Types}
import com.anjunar.scalaee.rs.container.*
import com.anjunar.scalaee.rs.core.*
import com.anjunar.scalaee.rs.ext.*
import com.anjunar.scalaee.rs.json.{JsonTreeProvider, ProblemDetails, ProblemDetailsProvider, ProblemInstances, ProblemTypes, SyntaxProblems}
import com.anjunar.scalaee.rs.model.*

/** The glue between the mapper and HTTP (docs/ARCHITECTURE.md 11.6, 12.4, Q-RS3), one feature for both sides: what
  * belongs to the side it is registered with is added there (`configuration.runtimeType`).
  *
  * Both sides: objects read and written through the mapper as JSON, with the view `@UseView` names; problem documents.
  * The client: an answer merged into the object a call names with `mergeInto`. The server: prepared changes as
  * parameters (`PreparedChange[T]`, new or on the entity a path parameter names), entities loaded by their ids through
  * the application's [[EntityLoader]]s, the mapper's exceptions answered as RFC 9457 problem documents, the views
  * preloaded and checked at deployment, and the hooks [[ChangeCheck]] and [[CallPreparation]].
  *
  * The client, since 1.1 (the stack plan's A-RS12): an object of a class with an identity, as a path, query or other
  * parameter of a trait, is sent as its identity, which the server's loader loads it by, so that one trait serves both
  * sides with `@PathParam("id") post: BlogPost`.
  *
  * The client, since 1.1 (F-ER-1, the owner's decision of 2026-12-08): each object it reads, an answer or an element of
  * one, keeps the view it was read under, and a body under a view that selects more than that one is refused before it
  * is sent, since what the read did not carry would go as the client's values and the server would write them.
  *
  * The server, since 1.1 (A-RS11): an entity parameter of a loaded type, in a method with exactly one path or query
  * parameter of the same type, is the stored object that parameter names with the document applied, under strict input
  * rules, `save(@PathParam("id") user: User, body: User)`; a document the mapper finds `stale` is a conflict (409).
  *
  * The server, since 1.1 (Property's XR-PP-C2, JM 11.6 point 9): where the mapper's access control takes a turn
  * before a call that may wait (`JsonMapper.preparesAsync`, asked within the request), the feature awaits
  * `prepareAsync` before the writer and before a merge into a loaded object, so that the call's own turn finds the
  * facts loaded, as the Property Policy's loaders need on Node.js.
  *
  * The mapper's policy is the application's: the feature takes the mapper as it is built, in a browser
  * `JsonMapper.permitAll` (JM Q-J4). Registers the JSON tree's provider too, which nearness puts first for `Json`
  * itself (7.3).
  */
final class JsonMapperFeature private (
    mapper: JsonMapper,
    loaders: Vector[EntityLoader],
    asyncLoaders: Vector[AsyncEntityLoader],
    checks: Vector[ChangeCheck],
    asyncChecks: Vector[AsyncChangeCheck],
    preparations: Vector[CallPreparation],
    asyncPreparations: Vector[AsyncCallPreparation],
    validationFailed: String,
    conflict: String,
    rules: InputRules,
    standsIn: Boolean
) extends Feature:
  import JsonMapperFeature.*

  private def copy(
      loaders: Vector[EntityLoader] = loaders,
      asyncLoaders: Vector[AsyncEntityLoader] = asyncLoaders,
      checks: Vector[ChangeCheck] = checks,
      asyncChecks: Vector[AsyncChangeCheck] = asyncChecks,
      preparations: Vector[CallPreparation] = preparations,
      asyncPreparations: Vector[AsyncCallPreparation] = asyncPreparations,
      validationFailed: String = validationFailed,
      conflict: String = conflict,
      rules: InputRules = rules,
      standsIn: Boolean = standsIn
  ): JsonMapperFeature =
    new JsonMapperFeature(mapper, loaders, asyncLoaders, checks, asyncChecks, preparations, asyncPreparations, validationFailed, conflict, rules, standsIn)

  /** Loads entities for path and query parameters and for the targets of prepared changes (server). */
  def loader(loader: EntityLoader): JsonMapperFeature           = copy(loaders = loaders :+ loader)
  def loader(loader: AsyncEntityLoader): JsonMapperFeature      = copy(asyncLoaders = asyncLoaders :+ loader)
  /** Checks a change against its loaded target before it is prepared (server; C47). */
  def check(check: ChangeCheck): JsonMapperFeature              = copy(checks = checks :+ check)
  def check(check: AsyncChangeCheck): JsonMapperFeature         = copy(asyncChecks = asyncChecks :+ check)
  /** Prepares the calls of the mapper a request makes (server; 12.6). */
  def preparation(p: CallPreparation): JsonMapperFeature        = copy(preparations = preparations :+ p)
  def preparation(p: AsyncCallPreparation): JsonMapperFeature   = copy(asyncPreparations = asyncPreparations :+ p)
  /** The `type` of the problem documents for a document the mapper refuses (400) and for a stale change (409); the
    * application's by default, `/problems/validation-failed` and `/problems/conflict`.
    */
  def problemTypes(validationFailed: String, conflict: String): JsonMapperFeature =
    copy(validationFailed = validationFailed, conflict = conflict)
  /** The input rules a body is applied to its stored object with (server; since 1.1, A-RS11): `InputRules.strict`
    * unless set, since the method does not see the mapper's notes, and a property the view does not take would be lost
    * without a word.
    */
  def inputRules(rules: InputRules): JsonMapperFeature = copy(rules = rules)

  /** This feature in the place of the application's, which a validation bootstrap cannot make (`cdiValidate`, 12.3,
    * 12.4; since 1.2): it checks views and types, and leaves out what only the application's own feature knows, its
    * entity loaders.
    */
  private[rs] def standingIn: JsonMapperFeature = copy(standsIn = true)

  private def handles(tpe: Type, mediaType: MediaType): Boolean = MediaType.isJson(mediaType) && throughMapper(tpe)

  private def viewOrNull(source: ViewOf[?] | Null): View[Any] | Null = if source == null then null else source.view.asInstanceOf[View[Any]]

  // --- Both sides

  private object Reader extends MessageBodyReader[Any]:
    def isReadable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean = handles(tpe, mediaType)

    def readFrom(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: InputStream): Any =
      val json = Json.parse(Streams.readText(entityStream, mediaType))
      given TypeToken[Any] = new TypeToken[Any](tpe)
      viewOrNull(Views.of(annotations)) match
        case null => mapper.read[Any](json)
        case v    => mapper.read[Any](json, v.nn)

  private object Writer extends MessageBodyWriter[Any], DeclaresMediaTypes:
    override def produces: Seq[MediaType] = JsonTreeProvider.JsonTypes

    def isWriteable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean = handles(tpe, mediaType)

    def writeTo(value: Any, tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: OutputStream): Unit =
      val bytes = Text.encode(mapper.write(value, tpe, viewOrNull(Views.of(annotations)), WriteOptions.default).render, mediaType)
      entityStream.write(bytes, 0, bytes.length)

  /** `mergeInto` (11.6): where the call names an object of the type being read, the answer is merged into it, and the
    * reader is not asked.
    */
  private object Merge extends ReaderInterceptor:
    private def conforms(target: Any, tpe: Type): Boolean = (target, tpe.classSymbol) match
      case (t: AnyRef, Some(s)) => Reflection.registry.forClass(t.getClass).exists(_.baseTypes.exists(_.classSymbol.contains(s)))
      case _                    => false

    def aroundReadFrom(context: ReaderInterceptorContext): Any =
      context.property(InvocationBuilder.MergeTarget) match
        case Some(target) if handles(context.tpe, context.mediaType) && conforms(target, context.tpe) =>
          val json = Json.parse(Streams.readText(context.inputStream, context.mediaType))
          mapper.prepare(json, target, context.tpe, viewOrNull(Views.of(context.annotations)), MergeOptions.default).orThrow().apply().target
        case _ => context.proceed()

  // --- The client

  /** The view each object read was read under (F-ER-1), weakly by the object's identity. */
  private val readViews = new ReadViews

  /** Marks what the mapper read, the answer itself or its elements, with the view it was read under; the outermost of
    * the reader interceptors, so that an answer merged into an object (`mergeInto`) marks that object.
    */
  private object MarkRead extends ReaderInterceptor:
    def aroundReadFrom(context: ReaderInterceptorContext): Any =
      val value = context.proceed()
      if handles(context.tpe, context.mediaType) then mark(value, new ReadView(Views.of(context.annotations)))
      value

  private def mark(value: Any, view: ReadView): Unit = value match
    case null           => ()
    case o: Option[?]   => o.foreach(mark(_, view))
    case m: Map[?, ?]   => m.valuesIterator.foreach(mark(_, view))
    case i: Iterable[?] => i.foreach(mark(_, view))
    case r: AnyRef if Reflection.registry.forClass(r.getClass).exists(_.kind == ClassKind.Class) => readViews.put(r, view)
    case _              => ()

  /** Refuses a body, or an element of one, read under a view that does not cover the view it is sent under (F-ER-1):
    * the mapper's `covers`, `null` for a class's default view on both sides. An object the client made has no mark and
    * goes as it is. The call fails before anything is sent.
    */
  private object CheckRead extends WriterInterceptor:
    def aroundWriteTo(context: WriterInterceptorContext): Unit =
      if handles(context.tpe, context.mediaType) then
        val writing = Views.of(context.annotations)
        refusal(context.entity, writing, context.tpe).foreach(m => throw new IllegalArgumentException(m))
      context.proceed()

  private def refusal(value: Any, writing: ViewOf[?] | Null, tpe: Type): Option[String] = value match
    case null           => None
    case o: Option[?]   => o.flatMap(refusal(_, writing, tpe))
    case m: Map[?, ?]   => m.valuesIterator.map(refusal(_, writing, tpe)).collectFirst { case Some(r) => r }
    case i: Iterable[?] => i.iterator.map(refusal(_, writing, tpe)).collectFirst { case Some(r) => r }
    case r: AnyRef =>
      val read = readViews.get(r)
      if read == null || covered(read.nn.source, writing, tpe) then None
      else
        def named(v: ViewOf[?] | Null): String = if v == null then "the default view" else v.nn.name
        Some(
          s"this ${r.getClass.getSimpleName} was read under ${named(read.nn.source)} and is sent under ${named(writing)}, which selects " +
            "more: what the read did not carry would go as the client's values, and the server would write them (F-ER-1). " +
            "Send it under the view it was read with or a narrower one, or read it under the wider view first"
        )
    case _ => None

  private def covered(reading: ViewOf[?] | Null, writing: ViewOf[?] | Null, tpe: Type): Boolean =
    if reading eq writing then true
    else
      try mapper.covers(tpe, if reading == null then null else reading.nn.view, if writing == null then null else writing.nn.view)
      catch case _: IllegalArgumentException => true // a view of another class: the call refuses it itself

  /** An object of a class with an identity as a parameter of a trait (since 1.1, A-RS12; 11.6): its identity, as the
    * mapper writes it in `{"id": …}` (`identityJson`), a string's text or a number's lexeme. An object without one
    * fails the call before it is sent. The server reads it through an `EntityLoader` (12.4).
    */
  private object Identities extends ParamConverterProvider:
    private def hasIdentity(tpe: Type): Boolean =
      try mapper.bindingOf(tpe).identity.isDefined
      catch case NonFatal(_) => false

    def getConverter(tpe: Type, annotations: Seq[Annotation]): Option[ParamConverter[?]] =
      if !throughMapper(tpe) || !hasIdentity(tpe) then None
      else
        Some(new ParamConverter[Any]:
          def fromString(value: String): Any =
            throw new UnsupportedOperationException(s"a client sends a ${tpe.show} as its identity and reads none from a parameter")
          def toString(value: Any): String = mapper.identityJson(value, tpe) match
            case Some(Json.Str(s)) => s
            case Some(n: Json.Num) => n.lexeme
            case Some(other)       => throw new IllegalArgumentException(s"the identity of a ${tpe.show} is no string or number: ${other.render}")
            case None              => throw new IllegalArgumentException(s"a ${tpe.show} without an identity cannot be sent as a parameter"))

  // --- The server

  /** A document the mapper refuses, 400; one it finds `stale`, a declared version that is not the object's (JM 6.8),
    * a conflict, 409, with the problems as `errors` (since 1.1, A-RS11).
    */
  private object MappingProblems extends ExceptionMapper[JsonMappingException]:
    def toResponse(exception: JsonMappingException): Response =
      if exception.problems.all.exists(_.code == "stale") then
        new ProblemDetails(409, conflict, "", Some(StaleDocument), None, Some(exception.problems.toJson)).response
      else new ProblemDetails(400, validationFailed, "", Some(ProblemTypes.InvalidValues), None, Some(exception.problems.toJson)).response

  private object StaleChanges extends ExceptionMapper[StaleChangeException]:
    def toResponse(exception: StaleChangeException): Response =
      new ProblemDetails(409, conflict, "", Some(exception.getMessage)).response

  /** Path and query parameters of an entity's type, through the loaders (12.4): no entity is 404. */
  private object Loaded extends ParamConverterProvider:
    def getConverter(tpe: Type, annotations: Seq[Annotation]): Option[ParamConverter[?]] =
      loaders.find(_.handles(tpe)).map { l =>
        new ParamConverter[Any]:
          def fromString(value: String): Any   = l.load(tpe, value).getOrElse(throw missing(tpe, value))
          def toString(value: Any): String     = l.id(value)
      }

    override def getAsyncConverter(tpe: Type, annotations: Seq[Annotation]): Option[AsyncParamConverter[?]] =
      asyncLoaders.find(_.handles(tpe)).map { l =>
        new AsyncParamConverter[Any]:
          def fromString(value: String): Future[Any] = l.load(tpe, value).map(_.getOrElse(throw missing(tpe, value)))(using ExecutionContext.parasitic)
          def toString(value: Any): String           = l.id(value)
      }

  private def pathOf(annotations: Seq[Annotation]): Option[String] =
    annotations.iterator.flatMap(_.instance).collectFirst { case p: PathParam => p.value }

  /** Whether a prepared change on a path parameter's entity has to wait: its loader or a check does. */
  private def waits(tpe: Type, annotations: Seq[Annotation]): Boolean =
    pathOf(annotations).isDefined && {
      val element = tpe.typeArguments.headOption
      asyncChecks.nonEmpty || element.exists(e => !loaders.exists(_.handles(e)) && asyncLoaders.exists(_.handles(e)))
    }

  /** The body as JSON, only where the request says it is (415, as a reader answers): a form of another site's page can
    * send any text as `text/plain` without the browser asking this server first, and JSON is what it cannot send.
    */
  private def document(context: BindingContext): Json =
    if !context.mediaType.exists(MediaType.isJson) then throw new NotSupportedException()
    val bytes = context.entity
    Json.parse(Text.decode(bytes, 0, bytes.length, context.mediaType.orNull))

  private def viewOf(context: BindingContext): View[Any] | Null =
    viewOrNull(Views.of(context.parameter.annotations) match
      case null => Views.of(context.resourceInfo.resource.annotations)
      case v    => v)

  private def idOf(context: BindingContext, explicit: String): String =
    val name = if explicit.isEmpty then context.parameter.name else explicit
    context.uriInfo.pathParameters.get(name).flatMap(_.headOption).getOrElse("")

  /** `PreparedChange[T]`: without a binding annotation `mapper.prepareNew`; with `@PathParam` the target through a
    * loader, a missing one 404 before the body is read, then the checks, then `mapper.prepare` (12.4, C46, C47).
    */
  private object Changes extends ParameterBinder[Any]:
    def binds(tpe: Type, annotations: Seq[Annotation]): Boolean = isChange(tpe) && !waits(tpe, annotations)

    def bind(context: BindingContext): Any =
      val element = context.parameter.tpe.typeArguments.head
      pathOf(context.parameter.annotations) match
        case None => mapper.prepareNew(document(context), element, viewOf(context), MergeOptions.default)
        case Some(explicit) =>
          val id     = idOf(context, explicit)
          val loader = loaders.find(_.handles(element)).getOrElse(throw new IllegalStateException(s"no EntityLoader loads ${element.show}"))
          val target = loader.load(element, id).getOrElse(throw missing(element, id))
          val json   = document(context)
          checks.foreach(_.check(target, json, context))
          turnNow(target, element, viewOf(context))
          mapper.prepare(json, target, element, viewOf(context), MergeOptions.default)

  private object WaitingChanges extends AsyncParameterBinder[Any]:
    private given ExecutionContext = ExecutionContext.parasitic

    def binds(tpe: Type, annotations: Seq[Annotation]): Boolean = isChange(tpe) && waits(tpe, annotations)

    def bind(context: BindingContext): Future[Any] =
      val element = context.parameter.tpe.typeArguments.head
      val id      = idOf(context, pathOf(context.parameter.annotations).getOrElse(""))
      loadLater(element, id).flatMap { t =>
        val json = document(context)
        checks.foreach(_.check(t, json, context))
        asyncChecks.foldLeft(Future.unit)((f, c) => f.flatMap(_ => c.check(t, json, context)))
          .flatMap(_ => turn(t, element, viewOf(context), CallKind.Merge))
          .map(_ => mapper.prepare(json, t, element, viewOf(context), MergeOptions.default))
      }

  /** The target through a loader that answers now, else one that waits; none is 404. */
  private def loadLater(tpe: Type, id: String): Future[Any] =
    given ExecutionContext = ExecutionContext.parasitic
    loaders.find(_.handles(tpe)) match
      case Some(l) => Future.fromTry(scala.util.Try(l.load(tpe, id).getOrElse(throw missing(tpe, id))))
      case None =>
        asyncLoaders.find(_.handles(tpe)) match
          case Some(l) => l.load(tpe, id).map(_.getOrElse(throw missing(tpe, id)))
          case None    => Future.failed(new IllegalStateException(s"no EntityLoader loads ${tpe.show}"))

  // --- A body applied to the stored object another parameter names (since 1.1, A-RS11; 12.4)

  private def loadsNow(tpe: Type): Boolean   = asyncChecks.isEmpty && loaders.exists(_.handles(tpe))
  private def loadsLater(tpe: Type): Boolean = !loadsNow(tpe) && (loaders.exists(_.handles(tpe)) || asyncLoaders.exists(_.handles(tpe)))

  /** Whether the model's parameter is such a body, bound by [[Entities]] or [[WaitingEntities]]. */
  private def changesStored(p: ResourceParameter, method: ResourceMethod): Boolean =
    p.source.isInstanceOf[ParameterSource.Bound] && (loadsNow(p.tpe) || loadsLater(p.tpe)) &&
      namer(Declared.of(p), method.parameters.map(Declared.of)).isDefined

  /** The id of the stored object, from the parameter that names it. */
  private def storedId(context: BindingContext): String =
    val all = context.resourceInfo.resource.parameters.map(Declared.of)
    namer(Declared.of(context.parameter), all) match
      case Some(Left(name))  => context.uriInfo.pathParameters.get(name).flatMap(_.headOption).getOrElse("")
      case Some(Right(name)) => context.uriInfo.queryParameters.get(name).flatMap(_.headOption).getOrElse("")
      case None              => ""

  /** The document applied: the parameter's view, else the method's, the feature's input rules; problems are thrown. */
  private def applied(json: Json, target: Any, context: BindingContext): Any =
    mapper.prepare(json, target, context.parameter.tpe, viewOf(context), MergeOptions.default.withRules(rules)).orThrow().apply().target

  private object Entities extends ParameterBinder[Any], MethodBinder:
    def binds(tpe: Type, annotations: Seq[Annotation]): Boolean = false

    def binds(httpMethod: String, parameter: DeclaredParameter, parameters: Seq[DeclaredParameter]): Boolean =
      loadsNow(parameter.tpe) && namer(Declared.of(parameter), parameters.map(Declared.of)).isDefined

    def bind(context: BindingContext): Any =
      val tpe    = context.parameter.tpe
      val id     = storedId(context)
      val loader = loaders.find(_.handles(tpe)).getOrElse(throw new IllegalStateException(s"no EntityLoader loads ${tpe.show}"))
      val target = loader.load(tpe, id).getOrElse(throw missing(tpe, id))
      val json   = document(context)
      checks.foreach(_.check(target, json, context))
      turnNow(target, tpe, viewOf(context))
      applied(json, target, context)

  private object WaitingEntities extends AsyncParameterBinder[Any], MethodBinder:
    private given ExecutionContext = ExecutionContext.parasitic

    def binds(tpe: Type, annotations: Seq[Annotation]): Boolean = false

    def binds(httpMethod: String, parameter: DeclaredParameter, parameters: Seq[DeclaredParameter]): Boolean =
      loadsLater(parameter.tpe) && namer(Declared.of(parameter), parameters.map(Declared.of)).isDefined

    def bind(context: BindingContext): Future[Any] =
      loadLater(context.parameter.tpe, storedId(context)).flatMap { t =>
        val json = document(context)
        checks.foreach(_.check(t, json, context))
        asyncChecks.foldLeft(Future.unit)((f, c) => f.flatMap(_ => c.check(t, json, context)))
          .flatMap(_ => turn(t, context.parameter.tpe, viewOf(context), CallKind.Merge))
          .map(_ => applied(json, t, context))
      }

  // --- The access control's turn before a call (since 1.1, Property's XR-PP-C2; JM 11.6 point 9)

  /** The access control's turn where it may wait, with the root, the type and the view the call will get, so that the
    * call's own turn finds nothing left to load; nothing for `permitAll` or an access control that never waits. Asked
    * within the request: behind CDI's client proxy a request-scoped access control is the request's. A creation
    * without a root loads nothing, so a body read new has no turn here.
    */
  private def turn(root: Any, tpe: Type, view: View[?] | Null, call: CallKind): Future[Unit] =
    if mapper.preparesAsync then mapper.prepareAsync(root, tpe, view, call) else Future.unit

  /** The merge's turn in a binder that cannot wait: one already done goes on, as with synchronous loaders on the JVM,
    * its failure thrown; one that waits is refused, since only the binder that waits can await it.
    */
  private def turnNow(target: Any, tpe: Type, view: View[?] | Null): Unit =
    turn(target, tpe, view, CallKind.Merge).value match
      case Some(done) => done.get
      case None =>
        throw new IllegalStateException(
          s"the access control waits before a merge into ${tpe.show}; with a loader or a check that waits (AsyncEntityLoader, AsyncChangeCheck) the binder that waits takes the body and awaits it"
        )

  /** Before the writer, the turn for the value it writes, last among the response filters, so that it sees the entity,
    * the type and the view the writer gets: the type given, unless it says nothing, then the value's class (7.5).
    */
  private object WriteTurn extends AsyncContainerResponseFilter, EventPreparation:
    /** The same before each event of a stream (since 1.2, 8.6). */
    def prepareEvent(data: Any, tpe: Type, annotations: Seq[Annotation]): Future[Unit] =
      if mapper.preparesAsync && data != null && throughMapper(tpe) then mapper.prepareAsync(data, tpe, viewOrNull(Views.of(annotations)), CallKind.Write)
      else Future.unit

    def filter(requestContext: ContainerRequestContext, responseContext: ContainerResponseContext): Future[Unit] =
      responseContext.entity match
        case Some(value) if responseContext.mediaType.forall(MediaType.isJson) && mapper.preparesAsync =>
          val declared = responseContext.entityType.getOrElse(EntityProviders.AnyType)
          val tpe = if !Types.isTop(declared) && declared.classSymbol.exists(s => Reflection.registry.typeInfo(s).isDefined) then declared
            else EntityProviders.typeOfValue(value, Reflection.registry) match
              case null => declared
              case t    => t.nn
          if throughMapper(tpe) then mapper.prepareAsync(value, tpe, viewOrNull(Views.of(responseContext.entityAnnotations)), CallKind.Write)
          else Future.unit
        case _ => Future.unit

  /** Per resource method (7.4): the method's view for an entity parameter that names none, since a reader is given
    * the parameter's annotations (Spec 4.2.1); and the preparation of the mapper's calls, where there is any.
    */
  private object PerMethod extends DynamicFeature:
    def configure(resourceInfo: ResourceInfo, context: FeatureContext): Unit =
      val rm         = resourceInfo.resource
      val methodView = rm.annotations.find(a => a.instance.exists(_.isInstanceOf[UseView]))
      val entity     = rm.parameters.find(p => p.source == ParameterSource.Entity && throughMapper(p.tpe))
      for a <- methodView; p <- entity if Views.of(p.annotations) == null do context.register(new MethodView(a))
      if preparations.nonEmpty || asyncPreparations.nonEmpty then
        val read = entity.map(p => (p.tpe, Views.of(p.annotations)))
          .orElse(rm.parameters.find(p => changesStored(p, rm)).map(p => (p.tpe, Views.of(p.annotations))))
          .orElse(rm.parameters.find(p => isChange(p.tpe)).map(p => (p.tpe.typeArguments.head, Views.of(p.annotations))))
        for (tpe, own) <- read do
          val call = (request: ContainerRequestContext) =>
            new MapperCall(request, rm, true, tpe, Option(if own != null then own else Views.of(rm.annotations)).map(_.view))
          if asyncPreparations.isEmpty then context.register(new PrepareRead(call)) else context.register(new PrepareReadLater(call))
        if resultElement(rm.result).nonEmpty then
          val view = Option(Views.of(rm.annotations)).map(_.view)
          val call = (request: ContainerRequestContext, tpe: Type) => new MapperCall(request, rm, false, tpe, view)
          if asyncPreparations.isEmpty then context.register(new PrepareWrite(call)) else context.register(new PrepareWriteLater(call))

  private final class MethodView(annotation: Annotation) extends ReaderInterceptor:
    def aroundReadFrom(context: ReaderInterceptorContext): Any =
      if Views.of(context.annotations) == null then context.annotations = context.annotations :+ annotation
      context.proceed()

  private final class PrepareRead(call: ContainerRequestContext => MapperCall) extends ContainerRequestFilter:
    def filter(requestContext: ContainerRequestContext): Unit =
      val c = call(requestContext)
      preparations.foreach(_.prepare(c))

  private final class PrepareReadLater(call: ContainerRequestContext => MapperCall) extends AsyncContainerRequestFilter:
    def filter(requestContext: ContainerRequestContext): Future[Unit] = prepareAll(call(requestContext))

  /** Before the writer: only for an entity the mapper writes; for a stream of events, once, before the first (8.6). */
  private def written(response: ContainerResponseContext): Option[Type] =
    if !response.hasEntity then None
    else if response.entityType.exists(Types.is(_, Types.EventStreamSym)) then response.entityType.flatMap(Types.argumentOf(_, Types.EventStreamSym)).filter(throughMapper)
    else response.entityType.filter(t => throughMapper(t) && response.mediaType.forall(MediaType.isJson))

  private final class PrepareWrite(call: (ContainerRequestContext, Type) => MapperCall) extends ContainerResponseFilter:
    def filter(requestContext: ContainerRequestContext, responseContext: ContainerResponseContext): Unit =
      for t <- written(responseContext) do
        val c = call(requestContext, t)
        preparations.foreach(_.prepare(c))

  private final class PrepareWriteLater(call: (ContainerRequestContext, Type) => MapperCall) extends AsyncContainerResponseFilter:
    def filter(requestContext: ContainerRequestContext, responseContext: ContainerResponseContext): Future[Unit] =
      written(responseContext).fold(Future.unit)(t => prepareAll(call(requestContext, t)))

  private def prepareAll(call: MapperCall): Future[Unit] =
    given ExecutionContext = ExecutionContext.parasitic
    try
      preparations.foreach(_.prepare(call))
      asyncPreparations.foldLeft(Future.unit)((f, p) => f.flatMap(_ => p.prepare(call)))
    catch case NonFatal(e) => Future.failed(e)

  /** At deployment (9.4): every view preloaded, so that one that does not resolve fails the deployment; its root
    * compared with the entities it applies to, through collections, `Option`, `Future` and `PreparedChange`, since the
    * mapper's forms that take a `Type` accept a view of any class (C45); a loader for every prepared change on a path
    * parameter. Since 1.2 (C171) every type the mapper would read or write for a method has a JSON form, with
    * everything its view reaches, so that one without a form fails the deployment, not the first call (500).
    */
  private object Check extends ModelValidator, EntityValidator:
    def validate(model: ResourceModel): Seq[DeploymentProblem] =
      val problems = Vector.newBuilder[DeploymentProblem]
      val preloaded = scala.collection.mutable.Set.empty[ViewOf[?]]
      for m <- model.methods do
        def problem(message: String): Unit = problems += new DeploymentProblem(s"${m.name}: $message", Some(m.resource.descriptor), Some(m.method))
        def resolves(v: ViewOf[?]): Boolean =
          if preloaded.contains(v) then true
          else
            try
              mapper.preload(v.view)
              preloaded += v
              true
            catch
              case NonFatal(e) =>
                problem(s"the view ${v.name} does not resolve: ${e.getMessage}")
                false
        def fits(v: ViewOf[?], tpe: Type, what: String): Unit =
          if !conforms(tpe, v.view.root.tpe) then problem(s"the view ${v.name} is a view of ${v.view.root.tpe.show}, $what a ${tpe.show}")
        val mv = Views.of(m.annotations)
        if mv != null && resolves(mv) then resultElement(m.result).foreach(fits(mv, _, "its result"))
        for p <- m.parameters if (p.source == ParameterSource.Entity && throughMapper(p.tpe)) || isChange(p.tpe) || changesStored(p, m) do
          val own     = Views.of(p.annotations)
          val element = if isChange(p.tpe) then p.tpe.typeArguments.head else elementOf(p.tpe).getOrElse(p.tpe)
          val v       = if own != null then own else mv
          if v != null && (own == null || resolves(own)) then fits(v, element, s"its parameter '${p.name}'")
          if !standsIn && isChange(p.tpe) && pathOf(p.annotations).isDefined && !loaders.exists(_.handles(element)) && !asyncLoaders.exists(_.handles(element)) then
            problem(s"no EntityLoader loads the target ${element.show} of '${p.name}'")
      problems.result()

    /** The types the mapper's own reader and writer get (since 1.2, C171): one problem for each thing the mapper cannot
      * map, at the first method that meets it, with the others named. The mapper's schema of a type (JM 13.1) asks for
      * the forms of everything a call under the view reaches, generic and polymorphic positions included.
      */
    def validateEntities(model: ResourceModel, entities: EntityProviders): Seq[EntityProblem] =
      val asked = scala.collection.mutable.Map.empty[(Type, ViewOf[?] | Null, SchemaFor), Option[String]]
      def unmapped(tpe: Type, view: ViewOf[?] | Null, use: SchemaFor): Option[String] =
        asked.getOrElseUpdate(
          (tpe, view, use),
          if view != null && !elementOf(tpe).forall(e => resolves(view.nn) && conforms(e, view.nn.view.root.tpe)) then None // `validate` reports it
          else
            try
              val _ = mapper.schema(tpe, viewOrNull(view), use, null)
              None
            catch
              case e: BindingException => Some(String.valueOf(e.getMessage))
              case NonFatal(_)         => None // of the schema alone, a codec's or a validator's: the call may still go well
        )
      val found = scala.collection.mutable.LinkedHashMap.empty[String, Vector[Unmapped]]
      for m <- model.methods; u <- uses(m, entities); reason <- unmapped(u.tpe, u.view, u.use) do
        found.updateWith(reason)(known => Some(known.getOrElse(Vector.empty) :+ new Unmapped(m, u)))
      found.toVector.map { (reason, all) =>
        val first  = all.head
        val others = all.map(_.method.name).distinct.filter(_ != first.method.name)
        val also =
          if others.isEmpty then ""
          else others.take(NamedMethods).mkString("; the same in ", ", ", if others.size > NamedMethods then s" and ${others.size - NamedMethods} more" else "")
        val text = s"${first.method.name}: the mapper cannot ${first.use.what} (${first.use.tpe.show}): $reason$also"
        new EntityProblem(new DeploymentProblem(text, Some(first.method.resource.descriptor), Some(first.method.method)), all.map(u => new EntityUse(u.use.tpe, u.use.reads)))
      }

    private def resolves(v: ViewOf[?]): Boolean =
      try
        mapper.preload(v.view)
        true
      catch case NonFatal(_) => false

    /** What a method gives the mapper: its result and its body, each with the view its call gets. */
    private def uses(m: ResourceMethod, entities: EntityProviders): Seq[Use] =
      val mv = Views.of(m.annotations)
      val written = writtenAs(m.result).filter(t => mapped(t) && writes(t, m, entities)).map(t => new Use(t, mv, SchemaFor.Output, "write its result", false))
      val read = m.parameters.flatMap { p =>
        val v = Views.of(p.annotations) match
          case null => mv
          case own  => own
        val what = s"read its parameter '${p.name}'"
        if p.source == ParameterSource.Entity && mapped(p.tpe) && reads(p, m, entities) then
          // Without the application's loaders a body that changes a stored object looks like one read new.
          val stored = standsIn && namer(Declared.of(p), m.parameters.map(Declared.of)).isDefined
          Some(new Use(p.tpe, v, if stored then SchemaFor.Update else SchemaFor.Create, what, true))
        else if isChange(p.tpe) && mapped(p.tpe.typeArguments.head) then
          Some(new Use(p.tpe.typeArguments.head, v, if pathOf(p.annotations).isDefined then SchemaFor.Update else SchemaFor.Create, what, true))
        else if changesStored(p, m) then Some(new Use(p.tpe, v, SchemaFor.Update, what, true))
        else None
      }
      written.toVector ++ read

    /** A type that says nothing is written as the value's class (7.5), which deployment does not know. */
    private def mapped(tpe: Type): Boolean = throughMapper(tpe) && !Types.isTop(tpe)

    /** Whether the mapper's writer writes the result: in a JSON type of the method's `@Produces`; without one where no
      * other writer writes the type, since the request then chooses among all of them.
      */
    private def writes(tpe: Type, m: ResourceMethod, entities: EntityProviders): Boolean =
      if streams(m.result) then entities.writer(tpe, m.annotations, MediaType.APPLICATION_JSON_TYPE).asInstanceOf[AnyRef] eq Writer
      else if m.produces.nonEmpty then m.produces.exists(t => MediaType.isJson(t) && (entities.writer(tpe, m.annotations, t).asInstanceOf[AnyRef] eq Writer))
      else
        entities.writersFor(tpe).providers.forall { p =>
          (p.instance eq Writer) || !p.types.exists(t => open(t) || p.instance.asInstanceOf[MessageBodyWriter[?]].isWriteable(tpe, m.annotations, t))
        }

    /** The same for a body: a JSON type of `@Consumes`, or no other reader. */
    private def reads(p: ResourceParameter, m: ResourceMethod, entities: EntityProviders): Boolean =
      val candidates = entities.readersFor(p.tpe)
      if m.consumes.nonEmpty then
        m.consumes.exists { t =>
          MediaType.isJson(t) && (entities.chosenReader(candidates, p.tpe, p.annotations, t) match
            case null => false
            case r    => r.instance eq Reader)
        }
      else
        candidates.providers.forall { r =>
          (r.instance eq Reader) || !r.types.exists { t =>
            open(t) || (r.instance match
              case now: MessageBodyReader[?]        => now.isReadable(p.tpe, p.annotations, t)
              case later: AsyncMessageBodyReader[?] => later.isReadable(p.tpe, p.annotations, t)
              case _                                => true)
          }
        }

    /** A provider that names a wildcard decides when it is asked with a type: it may be the one. */
    private def open(t: MediaType): Boolean = t.isWildcardType || t.isWildcardSubtype

  def configure(context: FeatureContext): Boolean =
    context.register(JsonTreeProvider)
    context.register(ProblemDetailsProvider)
    context.register(Reader)
    context.register(Writer)
    if context.configuration.runtimeType == RuntimeType.CLIENT then
      context.register(MarkRead, MarkReadPriority)
      context.register(Merge)
      context.register(Identities)
      context.register(CheckRead)
    else
      context.register(new SyntaxProblems(validationFailed))
      context.register(ProblemInstances)
      context.register(MappingProblems)
      context.register(StaleChanges)
      if loaders.nonEmpty || asyncLoaders.nonEmpty then context.register(Loaded)
      context.register(WaitingChanges)
      context.register(Changes)
      if loaders.nonEmpty || asyncLoaders.nonEmpty then
        context.register(WaitingEntities)
        context.register(Entities)
      context.register(PerMethod)
      context.register(Check)
      context.register(WriteTurn, WriteTurnPriority)
    true

object JsonMapperFeature:
  def apply(mapper: JsonMapper): JsonMapperFeature =
    new JsonMapperFeature(mapper, Vector.empty, Vector.empty, Vector.empty, Vector.empty, Vector.empty, Vector.empty, ProblemTypes.ValidationFailed, ProblemTypes.Conflict, InputRules.strict, false)

  /** The write's turn runs last among the response filters, which run by descending priority (7.4). */
  private final val WriteTurnPriority = Int.MinValue + 1

  /** The client's mark of what it read is the outermost of the reader interceptors, which run by ascending priority. */
  private final val MarkReadPriority = Int.MinValue + 1

  /** The `detail` of a conflict the mapper found: a declared version that is not the object's (JM 6.8). */
  private final val StaleDocument = "The document was written against an older state"

  /** How many other methods a problem of a type names (C171). */
  private final val NamedMethods = 3

  /** A type a method gives the mapper, with its view, and a method whose use of it the mapper cannot serve (C171). */
  private final class Use(val tpe: Type, val view: ViewOf[?] | Null, val use: SchemaFor, val what: String, val reads: Boolean)
  private final class Unmapped(val method: ResourceMethod, val use: Use)

  /** Whether a method gives a stream of events, whose data is written as JSON whatever it produces (8.6). */
  private def streams(result: ResultKind): Boolean = result match
    case ResultKind.Events(_) => true
    case ResultKind.Later(of) => streams(of)
    case _                    => false

  /** The type a result is written as (7.5), its collections and `Option`s kept, which the mapper writes too; the type of
    * a stream's events.
    */
  private def writtenAs(result: ResultKind): Option[Type] = result match
    case ResultKind.Events(t)   => Some(t)
    case ResultKind.Entity(t)   => Some(t)
    case ResultKind.Optional(t) => Some(t)
    case ResultKind.Later(of)   => writtenAs(of)
    case _                      => None

  /** A parameter as the rule of A-RS11 reads it: deployment's `DeclaredParameter` or the model's `ResourceParameter`. */
  private final class Declared(val index: Int, val name: String, val tpe: Type, val annotations: Seq[Annotation])
  private object Declared:
    def of(p: DeclaredParameter): Declared = new Declared(p.index, p.name, p.tpe, p.annotations)
    def of(p: ResourceParameter): Declared = new Declared(p.index, p.name, p.tpe, p.annotations)

  private def isBinding(a: Any): Boolean = a match
    case _: PathParam | _: QueryParam | _: HeaderParam | _: CookieParam | _: MatrixParam | _: FormParam | _: BeanParam | _: Context | _: Suspended => true
    case _                                                                                                                                        => false

  /** What names the stored object a body changes (A-RS11; 12.4): for an entity parameter without a binding annotation,
    * read by the mapper, the one path or query parameter of the same type its method has; `Left` a path's variable,
    * `Right` a query's name. None with no such parameter or with more than one.
    */
  private def namer(p: Declared, all: Seq[Declared]): Option[Either[String, String]] =
    if !throughMapper(p.tpe) || p.annotations.exists(_.instance.exists(isBinding)) then None
    else
      val named = all.filter(o => o.index != p.index && o.tpe == p.tpe).flatMap { o =>
        o.annotations.iterator.flatMap(_.instance).collectFirst {
          case a: PathParam  => Left(if a.value.isEmpty then o.name else a.value)
          case a: QueryParam => Right(if a.value.isEmpty then o.name else a.value)
        }
      }
      if named.size == 1 then named.headOption else None

  private def missing(tpe: Type, id: String): NotFoundException = new NotFoundException(s"no ${tpe.show} '$id'")

  private def sym[T](using t: TypeToken[T]): SymbolId = t.tpe.classSymbol.getOrElse(sys.error("no class symbol: " + t.tpe.show))

  private val ChangeSym        = sym[PreparedChange[Any]]
  private val ProblemSym       = sym[ProblemDetails]
  private val JsonSym          = sym[Json]
  /** The types an element is unwrapped from: collections, `Option`, `Future`, `PreparedChange` (C45). */
  private val Wrappers: Set[SymbolId] = Set(
    sym[Seq[Any]], sym[Vector[Any]], sym[List[Any]], sym[IndexedSeq[Any]], sym[Iterable[Any]], sym[Set[Any]],
    Types.OptionSym, Types.FutureSym, ChangeSym
  )
  /** What the mapper does not read or write: text, bytes, streams, forms, responses, the tree, problem documents. */
  private val NotMapped: Set[SymbolId] = Set(
    Types.StringSym, Types.UnitSym, Types.InputStreamSym, Types.StreamingOutputSym, Types.FormSym, Types.ResponseSym, ProblemSym
  )

  private def isChange(tpe: Type): Boolean = Types.is(tpe, ChangeSym) && tpe.typeArguments.size == 1

  /** Whether the mapper reads or writes the type (12.4): not text, bytes, a stream, a form, a response, a JSON tree or
    * a problem document.
    */
  private def throughMapper(tpe: Type): Boolean = tpe.classSymbol match
    case Some(s) => !NotMapped.contains(s) && !Types.isBytes(tpe) && !JsonTreeProvider.isTree(tpe) && !isChange(tpe)
    case None    => false

  /** The class a view applies to: through collections, `Option`, `Future` and `PreparedChange`; none for what the
    * mapper does not write.
    */
  private def elementOf(tpe: Type): Option[Type] = tpe.classSymbol match
    case Some(s) if Wrappers.contains(s) && tpe.typeArguments.size == 1 => elementOf(tpe.typeArguments.head)
    case Some(s) if s == JsonSym || NotMapped.contains(s) || Types.isTop(tpe) || Types.isBytes(tpe) => None
    case Some(_) if JsonTreeProvider.isTree(tpe) => None
    case Some(_) => Some(tpe)
    case None    => None

  private def resultElement(result: ResultKind): Option[Type] = result match
    case ResultKind.Events(t)   => elementOf(t)
    case ResultKind.Entity(t)   => elementOf(t)
    case ResultKind.Optional(t) => elementOf(t)
    case ResultKind.Later(of)   => resultElement(of)
    case _                      => None

  /** The view's root is the class or one of its superclasses (C45). */
  private def conforms(tpe: Type, root: Type): Boolean =
    tpe.classSymbol == root.classSymbol || (tpe.classSymbol.flatMap(Reflection.registry.bySymbol) match
      case Some(d) => d.baseTypes.exists(_.classSymbol == root.classSymbol)
      case None    => false)

/** The view an object was read under, its `@UseView`'s object, `null` for the class's default view (F-ER-1). */
private[mapper] final class ReadView(val source: ViewOf[?] | Null)

/** `@UseView` among annotations. */
private[mapper] object Views:
  def of(annotations: Seq[Annotation]): ViewOf[?] | Null =
    val it = annotations.iterator
    while it.hasNext do
      it.next().instance match
        case Some(u: UseView) => return u.value
        case _                =>
    null
