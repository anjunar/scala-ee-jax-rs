package com.anjunar.scalaee.rs.rs0.exp7

import scala.annotation.StaticAnnotation
import scala.collection.mutable

import com.anjunar.scalaee.json.*
import com.anjunar.scalaee.json.mapper.*
import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.reflection.annotation.reflect
import com.anjunar.scalaee.rs.rs0.api.*
import com.anjunar.scalaee.rs.rs0.common.*
import com.anjunar.scalaee.rs.rs0.server.*

// Experiment 7's stand-in for the server's half of scala-ee-jax-rs-json-mapper (ARCHITECTURE.md 12.4), against the
// mapper as built: @UseView read once at deployment and preloaded; the parameters the module supplies (a converter over
// its SPI EntityLoader, binders for PreparedChange[T], a body reader with the view); the method's view for the writer;
// the hook CallPreparation; exception mappers that answer the mapper's exceptions with problem documents.

/** The view of a resource method's entities, given by an object that holds it (12.4, F-RS0-1). */
trait ViewSource:
  def name: String
  def view: View[?]

@reflect final class UseView(val source: ViewSource) extends StaticAnnotation

/** The module's SPI for the target of a converter or a binder (12.4). Synchronous only here: its waiting form is
  * experiment 4's mechanism, which this server does not have.
  */
trait EntityLoader:
  def handles(tpe: Type): Boolean
  def load(tpe: Type, id: String): AnyRef | Null

/** The module's hook (12.4): before a binder or a reader calls the mapper, and before the writer. */
trait CallPreparation:
  def prepare(context: RequestContext, before: String): Unit

final class MapperGlue(mapper: JsonMapper, loader: EntityLoader, preparations: Seq[CallPreparation]) extends Glue:
  private def symbol(tpe: Type): SymbolId = tpe.classSymbol.getOrElse(sys.error("no class symbol: " + tpe.show))
  private val changeSym = symbol(summon[TypeToken[PreparedChange[Any]]].tpe)
  private val resultSym = symbol(summon[TypeToken[Result]].tpe)
  private val jsonSym   = symbol(summon[TypeToken[Json]].tpe)

  /** Each method's @UseView, read once (the server asks for the view on every response). */
  private val sources = new java.util.IdentityHashMap[ResourceMethod, Option[ViewSource]]()

  private def source(method: ResourceMethod): Option[ViewSource] =
    if !sources.containsKey(method) then
      sources.put(method, method.annotations.flatMap(_.instance).collectFirst { case u: UseView => u.source })
    sources.get(method)

  private def named(s: Option[ViewSource]): String = s.fold("no view")(v => s"the view ${v.name}")
  private def viewOf(s: Option[ViewSource]): View[?] | Null = s.fold(null)(_.view)

  override def view(method: ResourceMethod): View[?] | Null = viewOf(source(method))

  override def supplier(method: ResourceMethod, parameter: ResourceParameter): ParameterSupplier | Null =
    val s   = source(method)
    val tpe = parameter.tpe
    parameter.source match
      case ParameterSource.Path if Types.is(tpe, changeSym)                          => new ChangeBinder(parameter.name, tpe.typeArguments.head, s)
      case ParameterSource.Path if !Convert.supports(tpe) && loader.handles(tpe)     => new EntityConverter(parameter.name, tpe)
      case ParameterSource.Entity if Types.is(tpe, changeSym)                        => new NewChangeBinder(tpe.typeArguments.head, s)
      case ParameterSource.Entity if !Types.is(tpe, Types.StringSym)                 => new BodyReader(tpe, s)
      case _                                                                         => null

  /** At deployment: every view preloaded, so that one that does not resolve fails the deployment (12.4); its root
    * compared with the entities it applies to; a loader for every target a binder loads.
    */
  override def deploy(application: RestApplication): Seq[String] =
    val problems = mutable.ArrayBuffer.empty[String]
    for m <- application.model.methods do
      val where = s"${m.resource.name}.${m.method.name}"
      source(m).foreach { s =>
        try mapper.preload(s.view)
        catch case e: BindingException => problems += s"$where: the view ${s.name} does not resolve: ${e.getMessage}"
        for t <- entityTypes(m) if t.classSymbol != s.view.root.tpe.classSymbol do
          problems += s"$where: the view ${s.name} is a view of ${s.view.root.tpe.show}, its entity a ${t.show}"
      }
      for p <- m.parameters if p.source == ParameterSource.Path && Types.is(p.tpe, changeSym) && !loader.handles(p.tpe.typeArguments.head) do
        problems += s"$where: no EntityLoader loads the target ${p.tpe.typeArguments.head.show} of '${p.name}'"
    problems.toSeq

  override def beforeWrite(context: RequestContext, response: ResponseContext): Unit = prepare(context, "writer")

  private def prepare(context: RequestContext, before: String): Unit = preparations.foreach(_.prepare(context, before))

  /** The classes a method's view applies to: its result's and its entities', through `Seq`, `Option` and
    * `PreparedChange`; nothing the mapper does not write.
    */
  private def entityTypes(m: ResourceMethod): Seq[Type] =
    val read = m.parameters.filter(p => p.source == ParameterSource.Entity || (p.source == ParameterSource.Path && Types.is(p.tpe, changeSym)))
    (element(m.method.returnType).toSeq ++ read.flatMap(p => element(p.tpe))).distinctBy(_.classSymbol)

  private def element(tpe: Type): Option[Type] =
    Types.argumentOf(tpe, Types.SeqSym).orElse(Types.argumentOf(tpe, Types.OptionSym)).orElse(Types.argumentOf(tpe, changeSym)) match
      case Some(inner) => element(inner)
      case None =>
        if Seq(Types.UnitSym, Types.StringSym, resultSym, jsonSym).exists(Types.is(tpe, _)) then None else Some(tpe)

  private def target(tpe: Type, name: String, variables: Map[String, String]): AnyRef =
    val id    = variables.getOrElse(name, "")
    val found = loader.load(tpe, id)
    if found == null then throw new RestException(404, s"no ${tpe.show} $id") else found.nn

  /** A syntax error is the module's mapper's (Problems.of), not the server's own 400. */
  private def document(context: RequestContext): Json = Json.parse(context.request.body)

  private final class EntityConverter(name: String, tpe: Type) extends ParameterSupplier:
    def describe: String = s"converter over the EntityLoader for ${tpe.show}"
    def supply(context: RequestContext, variables: Map[String, String]): Any = target(tpe, name, variables)

  private final class ChangeBinder(name: String, tpe: Type, s: Option[ViewSource]) extends ParameterSupplier:
    def describe: String = s"binder: the target through the EntityLoader by '$name', then mapper.prepare with ${named(s)}"
    def supply(context: RequestContext, variables: Map[String, String]): Any =
      val t    = target(tpe, name, variables)
      val json = document(context)
      prepare(context, "binder")
      mapper.prepare(json, t, tpe, viewOf(s), MergeOptions.default)

  private final class NewChangeBinder(tpe: Type, s: Option[ViewSource]) extends ParameterSupplier:
    def describe: String = s"binder: mapper.prepareNew with ${named(s)}"
    def supply(context: RequestContext, variables: Map[String, String]): Any =
      val json = document(context)
      prepare(context, "binder")
      mapper.prepareNew(json, tpe, viewOf(s), MergeOptions.default)

  private final class BodyReader(tpe: Type, s: Option[ViewSource]) extends ParameterSupplier:
    def describe: String = s"body reader: mapper.read with ${named(s)}"
    def supply(context: RequestContext, variables: Map[String, String]): Any =
      val json = document(context)
      prepare(context, "reader")
      mapper.prepareNew(json, tpe, viewOf(s), MergeOptions.default).orThrow().apply().target

/** The answers of the module's exception mappers. RFC 9457 as the application's contract has it (anjunar-stack,
  * platform/rest/Problem.scala: `application/problem+json`, the field errors in the member `errors`), or the form 12.4
  * wrote, the bare array of `problems.toJson`, while `bareArray` is set.
  */
object ProblemAnswers:
  var bareArray: Boolean = false

  def validationFailed(problems: Problems): Result =
    if bareArray then new Result(400, problems.toJson, null, Nil)
    else document(400, "/problems/validation-failed", "The request contains invalid values", Some(problems.toJson))

  def document(status: Int, problemType: String, detail: String, errors: Option[Json] = None): Result =
    val members = Vector[(String, Json)]("type" -> Json.Str(problemType), "title" -> Json.Str(title(status)), "status" -> Json.Num(status),
      "detail" -> Json.Str(detail)) ++ errors.map("errors" -> _)
    new Result(status, new Json.Obj(members), null, Seq("Content-Type" -> "application/problem+json"))

  private def title(status: Int): String = status match
    case 400   => "Bad Request"
    case 404   => "Not Found"
    case 405   => "Method Not Allowed"
    case 409   => "Conflict"
    case 415   => "Unsupported Media Type"
    case other => s"HTTP $other"

@Provider
final class MappingProblems extends ExceptionMapper[JsonMappingException]:
  def toResponse(exception: JsonMappingException): Result = ProblemAnswers.validationFailed(exception.problems)

@Provider
final class SyntaxProblems extends ExceptionMapper[JsonSyntaxException]:
  def toResponse(exception: JsonSyntaxException): Result = ProblemAnswers.validationFailed(Problems.of(exception))

@Provider
final class StaleChanges extends ExceptionMapper[StaleChangeException]:
  def toResponse(exception: StaleChangeException): Result = ProblemAnswers.document(409, "/problems/conflict", exception.getMessage)

/** The server's own failures in the same form: the application answers every failure with a problem document. */
@Provider
final class RestProblems extends ExceptionMapper[RestException]:
  def toResponse(exception: RestException): Result = ProblemAnswers.document(exception.status, "about:blank", exception.getMessage)
