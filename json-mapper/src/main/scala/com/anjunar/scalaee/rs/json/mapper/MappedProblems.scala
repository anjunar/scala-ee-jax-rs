package com.anjunar.scalaee.rs.json.mapper

import scala.util.Try

import com.anjunar.scalaee.json.Json
import com.anjunar.scalaee.json.mapper.{Problem, Problems}
import com.anjunar.scalaee.rs.WebApplicationException
import com.anjunar.scalaee.rs.core.Response
import com.anjunar.scalaee.rs.json.ProblemDetails

/** The mapper's problems read back from an answer (11.6, 12.9), so that a form can show each message at its member. Since
  * 1.1 the form is read by the mapper's own inverse of `Problems.toJson`, `Problems.fromJson` and `Problem.fromJson`
  * (XR-RS3, met in the mapper's 1.1); this object unwraps what HTTP wraps around it, RFC 9457's `errors`, and reads a
  * failed call's response.
  */
object MappedProblems:
  /** The field errors of a problem document. */
  def of(document: ProblemDetails): Problems = new Problems(document.errorList.flatMap(Problem.fromJson))

  /** The problems of a JSON answer: a problem document's `errors`, or an array of problems, as Validation's form and the
    * mapper's are written bare (Val. 7.3); none for anything else.
    */
  def of(json: Json): Problems = json match
    case a: Json.Arr => Problems.fromJson(a)
    case o: Json.Obj => ProblemDetails.fromJson(o).fold(Problems.none)(of)
    case _           => Problems.none

  /** The problems a failed call's response carries, where its entity is JSON. */
  def of(response: Response): Problems =
    if !response.hasEntity || !response.mediaType.exists(com.anjunar.scalaee.rs.core.MediaType.isJson) then Problems.none
    else Try(response.readEntity[Json]).toOption.fold(Problems.none)(of)

  /** The problems of the exception a call failed with (10.6): its response, buffered, read as JSON. */
  def of(exception: WebApplicationException): Problems = of(exception.response)

  /** One problem in the form of JM 14.3, or Validation's own form; `None` for anything else (`Problem.fromJson`). Since
    * 1.1 an object without `code` and without `constraint` is no problem, where 1.0 read it with the code `invalid`.
    */
  def problem(json: Json): Option[Problem] = Problem.fromJson(json)
