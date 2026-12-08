package com.anjunar.scalaee.rs.json

import java.io.{InputStream, OutputStream}

import com.anjunar.scalaee.json.{Json, JsonSyntaxException}
import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.rs.common.{DeclaresMediaTypes, Streams, Text}
import com.anjunar.scalaee.rs.container.{ContainerRequestContext, ContainerResponseContext, ContainerResponseFilter}
import com.anjunar.scalaee.rs.core.{MediaType, MultivaluedMap, Response}
import com.anjunar.scalaee.rs.ext.*

// RFC 9457 problem details (docs/ARCHITECTURE.md 11.6, 12.4, 12.5): the one form in which this project's modules answer
// a request they cannot accept, and in which a client reads such an answer back. The application's contract has the
// same members (anjunar-stack, platform/rest/Problem.scala): `type`, `title`, `status`, `detail`, `instance`, and the
// field errors in the member `errors`, each in the mapper's form of a problem (JM 14.3), which is Validation's (Val. 7.3).

/** A problem document. `errors` holds the field errors as the mapper writes them (an array of objects with `path`,
  * `code`, `message`, and for a violation `template` and `constraint`, then `parameters`). `extensions` are further
  * members, written after the standard ones in their order. An empty `instance` is filled in by the server's
  * [[ProblemInstances]] filter with the request's path.
  */
final class ProblemDetails(
    val status: Int,
    val problemType: String = ProblemDetails.Blank,
    val title: String = "",
    val detail: Option[String] = None,
    val instance: Option[String] = None,
    val errors: Option[Json] = None,
    val extensions: Seq[(String, Json)] = Nil
):
  /** `title` as given, else the status's reason phrase. */
  def titleText: String = if title.nonEmpty then title else ProblemDetails.reasonOf(status)

  def withInstance(instance: String): ProblemDetails = new ProblemDetails(status, problemType, title, detail, Some(instance), errors, extensions)

  def toJson: Json =
    val members = Vector.newBuilder[(String, Json)]
    members += "type" -> Json.Str(problemType)
    members += "title" -> Json.Str(titleText)
    members += "status" -> Json.Num(status)
    detail.foreach(d => members += "detail" -> Json.Str(d))
    instance.foreach(i => members += "instance" -> Json.Str(i))
    errors.foreach(e => members += "errors" -> e)
    members ++= extensions
    new Json.Obj(members.result())

  /** The response: this status, `application/problem+json`, this document. */
  def response: Response =
    Response.status(status).mediaType(ProblemDetails.MediaTypeText).entity(this, ProblemDetails.ProblemType, Nil).build()

  /** The field errors, each a JSON object, in the document's order. */
  def errorList: Vector[Json] = errors match
    case Some(Json.Arr(items)) => items.toVector
    case _                     => Vector.empty

  override def toString: String = s"ProblemDetails($status $problemType${detail.fold("")(d => s": $d")})"

object ProblemDetails:
  final val MediaTypeText = MediaType.APPLICATION_PROBLEM_JSON
  final val Blank         = "about:blank"

  private[json] val ProblemType: Type = summon[TypeToken[ProblemDetails]].tpe

  /** A document read back: `None` where the JSON is no object or has no numeric `status`. Unknown members are kept as
    * extensions, so that a client sees what the server added (the application's `errorId`).
    */
  def fromJson(json: Json): Option[ProblemDetails] = json match
    case Json.Obj(members) =>
      val byName = members.toMap
      byName.get("status").collect { case Json.Num(n) => n }.flatMap(_.toIntOption) match
        case Some(n) =>
          def text(name: String): Option[String] = byName.get(name).collect { case Json.Str(s) => s }
          val standard = Set("type", "title", "status", "detail", "instance", "errors")
          Some(new ProblemDetails(
            n,
            text("type").getOrElse(Blank),
            text("title").getOrElse(""),
            text("detail"),
            text("instance"),
            byName.get("errors").filter(_ != Json.Null),
            members.filterNot((k, _) => standard.contains(k)).toSeq
          ))
        case _ => None
    case _ => None

  /** The reason phrase of a status, for `title`: Jakarta's, else RFC 9110's for 422 and 429, else `HTTP <status>`. */
  def reasonOf(status: Int): String = Response.Status.fromStatusCode(status) match
    case Some(s) => s.reasonPhrase
    case None =>
      status match
        case 422   => "Unprocessable Content"
        case 429   => "Too Many Requests"
        case other => s"HTTP $other"

  /** A syntax error of a body as one field error at the root, in the mapper's form (`Problems.of`, JM 14.4): `code`
    * `syntax`, its line and column as parameters.
    */
  def syntaxError(e: JsonSyntaxException): Json =
    Json.Arr(Vector(new Json.Obj(Vector(
      "path"       -> Json.Arr(Vector.empty),
      "code"       -> Json.Str("syntax"),
      "message"    -> Json.Str(e.getMessage),
      "parameters" -> new Json.Obj(Vector("column" -> Json.Num(e.column), "line" -> Json.Num(e.line)))
    ))))

/** Reads and writes [[ProblemDetails]] as `application/problem+json`, and as any JSON type. */
object ProblemDetailsProvider extends MessageBodyReader[ProblemDetails], MessageBodyWriter[ProblemDetails], DeclaresMediaTypes:
  override def produces: Seq[MediaType] = Seq(MediaType.parse(ProblemDetails.MediaTypeText), MediaType.WILDCARD_TYPE)

  private def mine(tpe: Type): Boolean = tpe.classSymbol == ProblemDetails.ProblemType.classSymbol

  def isReadable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean = mine(tpe) && MediaType.isJson(mediaType)

  def readFrom(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: InputStream): ProblemDetails =
    val json = Json.parse(Streams.readText(entityStream, mediaType))
    ProblemDetails.fromJson(json).getOrElse(throw new JsonSyntaxException("not a problem document: no numeric 'status'", 1, 1, 0))

  def isWriteable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean = mine(tpe) && MediaType.isJson(mediaType)

  def writeTo(value: ProblemDetails, tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: OutputStream): Unit =
    val bytes = Text.encode(value.toJson.render, mediaType)
    entityStream.write(bytes, 0, bytes.length)

/** The server's answer to a body that is no JSON (12.4): 400, a problem document with the syntax error as its one field
  * error, `/problems/validation-failed` by default, as the application answers it.
  */
final class SyntaxProblems(problemType: String = ProblemTypes.ValidationFailed) extends ExceptionMapper[JsonSyntaxException]:
  def toResponse(exception: JsonSyntaxException): Response =
    new ProblemDetails(400, problemType, "", Some(ProblemTypes.InvalidValues), None, Some(ProblemDetails.syntaxError(exception))).response

/** The problem types of the application's contract, the modules' defaults. */
object ProblemTypes:
  final val ValidationFailed = "/problems/validation-failed"
  final val Conflict         = "/problems/conflict"
  /** The `detail` of a document whose `errors` say what is wrong. */
  final val InvalidValues    = "The request contains invalid values"

/** Fills a problem document's empty `instance` with the request's path, as the application's documents carry it: an
  * exception mapper has no request at hand (7.6), a response filter has.
  */
object ProblemInstances extends ContainerResponseFilter:
  def filter(requestContext: ContainerRequestContext, responseContext: ContainerResponseContext): Unit =
    responseContext.entity match
      case Some(p: ProblemDetails) if p.instance.isEmpty =>
        val path = requestContext.uriInfo.requestUri.getRawPath
        responseContext.setEntity(p.withInstance(if path == null then "/" else path), ProblemDetails.ProblemType, responseContext.entityAnnotations, null)
      case _ =>
