package com.anjunar.scalaee.rs.json.mapper

import scala.util.Try

import com.anjunar.scalaee.json.Json
import com.anjunar.scalaee.json.mapper.{Problem, Problems}
import com.anjunar.scalaee.rs.WebApplicationException
import com.anjunar.scalaee.rs.core.Response
import com.anjunar.scalaee.rs.json.ProblemDetails

/** The mapper's problems read back from an answer (11.6, 12.9): the inverse of `Problems.toJson`, which the mapper does
  * not have (XR-RS3), so that a form can show each message at its member. A path element is a string or a number, since
  * the mapper writes a list's index as a number (C49).
  */
object MappedProblems:
  /** The field errors of a problem document. */
  def of(document: ProblemDetails): Problems = new Problems(document.errorList.flatMap(problem))

  /** The problems of a JSON answer: a problem document's `errors`, or an array of problems, as Validation's form and the
    * mapper's are written bare (Val. 7.3); none for anything else.
    */
  def of(json: Json): Problems = json match
    case Json.Arr(items) => new Problems(items.flatMap(problem))
    case o: Json.Obj     => ProblemDetails.fromJson(o).fold(Problems.none)(of)
    case _               => Problems.none

  /** The problems a failed call's response carries, where its entity is JSON. */
  def of(response: Response): Problems =
    if !response.hasEntity || !response.mediaType.exists(com.anjunar.scalaee.rs.core.MediaType.isJson) then Problems.none
    else Try(response.readEntity[Json]).toOption.fold(Problems.none)(of)

  /** The problems of the exception a call failed with (10.6): its response, buffered, read as JSON. */
  def of(exception: WebApplicationException): Problems = of(exception.response)

  /** One problem in the form of JM 14.3; `None` where the object has no `message`. */
  def problem(json: Json): Option[Problem] = json match
    case Json.Obj(members) =>
      val byName = members.toMap
      byName.get("message").collect { case Json.Str(m) => m }.map { message =>
        val path = byName.get("path") match
          case Some(Json.Arr(elements)) => elements.map(value)
          case _                        => Vector.empty
        val code       = byName.get("code").collect { case Json.Str(c) => c }.getOrElse(if byName.contains("constraint") then "constraint" else "invalid")
        val parameters = byName.get("parameters") match
          case Some(Json.Obj(ps)) => ps.map((k, v) => k -> value(v)).toMap
          case _                  => Map.empty[String, Any]
        def text(name: String): String | Null = byName.get(name).collect { case Json.Str(s) => s }.orNull
        new Problem(path, code, message, parameters, text("template"), text("constraint"))
      }
    case _ => None

  /** A JSON scalar as a value: a string, an `Int` or a `Long` where the number is whole and fits, else a `BigDecimal`;
    * `true`, `false`, `null`; anything else as its text.
    */
  private def value(json: Json): Any = json match
    case Json.Str(s)  => s
    case Json.Num(n)  => n.toIntOption.orElse(n.toLongOption).getOrElse(BigDecimal(n))
    case Json.Bool(b) => b
    case Json.Null    => null
    case other        => other.render
