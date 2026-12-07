package com.anjunar.scalaee.rs.core

import scala.collection.immutable.VectorMap

import com.anjunar.scalaee.reflection.{Type, TypeToken}

/** A media type (RFC 9110 8.3.1): its type, its subtype and its parameters, all names in lower case, a parameter's
  * value as written. It parses and renders itself (10.1: no `RuntimeDelegate`). In an `Accept` header the parameter
  * `q` is the client's weight; in `@Produces`, `qs` is the server's (Spec 3.5, 3.8).
  */
final case class MediaType(mainType: String, subtype: String, parameters: VectorMap[String, String] = VectorMap.empty):
  def isWildcardType: Boolean    = mainType == "*"
  def isWildcardSubtype: Boolean = subtype == "*"

  /** `n/m` is concrete; a type with a wildcard is not. */
  def isConcrete: Boolean = !isWildcardType && !isWildcardSubtype

  /** Whether the two describe a common type: equal, or one of them a wildcard where they differ. */
  def isCompatible(other: MediaType): Boolean =
    (isWildcardType || other.isWildcardType || mainType == other.mainType) &&
      (isWildcardSubtype || other.isWildcardSubtype || subtype == other.subtype)

  /** The client's weight in `Accept`, 1 where none is given. */
  def q: Double = parameters.get("q").flatMap(_.toDoubleOption).getOrElse(1.0)

  /** The server's weight in `@Produces`, 1 where none is given. */
  def qs: Double = parameters.get("qs").flatMap(_.toDoubleOption).getOrElse(1.0)

  def charset: Option[String] = parameters.get("charset")

  def withCharset(charset: String): MediaType = copy(parameters = parameters.updated("charset", charset))

  /** The same type without parameters. */
  def withoutParameters: MediaType = if parameters.isEmpty then this else MediaType(mainType, subtype)

  /** `type/subtype` without parameters. */
  def essence: String = s"$mainType/$subtype"

  /** As a header writes it: `text/plain;charset=UTF-8`. */
  def render: String =
    if parameters.isEmpty then essence
    else
      val sb = new StringBuilder(essence)
      for (n, v) <- parameters do
        sb.append(';').append(n).append('=')
        if v.nonEmpty && v.forall(c => c > ' ' && c < 127 && "()<>@,;:\\\"/[]?={}".indexOf(c.toInt) < 0) then sb.append(v)
        else sb.append('"').append(v.replace("\\", "\\\\").replace("\"", "\\\"")).append('"')
      sb.toString

  override def toString: String = render

/** The media types by name, as strings (Jakarta's constants) and as values (`…_TYPE`); parsing; the client's helpers
  * for a type given as a string.
  */
object MediaType:
  val APPLICATION_JSON         = "application/json"
  val APPLICATION_PROBLEM_JSON = "application/problem+json"
  val APPLICATION_FORM         = "application/x-www-form-urlencoded"
  val APPLICATION_OCTET_STREAM = "application/octet-stream"
  val TEXT_PLAIN               = "text/plain"
  val TEXT_HTML                = "text/html"
  val WILDCARD                 = "*/*"

  val WILDCARD_TYPE: MediaType                 = MediaType("*", "*")
  val APPLICATION_JSON_TYPE: MediaType         = MediaType("application", "json")
  val APPLICATION_FORM_TYPE: MediaType         = MediaType("application", "x-www-form-urlencoded")
  val APPLICATION_OCTET_STREAM_TYPE: MediaType = MediaType("application", "octet-stream")
  val TEXT_PLAIN_TYPE: MediaType               = MediaType("text", "plain")

  /** `text/plain; charset=utf-8` and the like; `*` alone is the wildcard type. Names in lower case, quotes removed from values.
    * @throws IllegalArgumentException if the text is not a media type
    */
  def parse(text: String): MediaType =
    val semi  = text.indexOf(';')
    val head  = (if semi < 0 then text else text.substring(0, semi)).trim.toLowerCase
    val slash = head.indexOf('/')
    val (t, st) =
      if head == "*" then ("*", "*")
      else if slash <= 0 || slash == head.length - 1 then throw new IllegalArgumentException(s"'$text' is not a media type")
      else (head.substring(0, slash).trim, head.substring(slash + 1).trim)
    if !isToken(t) || !isToken(st) || (t == "*" && st != "*") then throw new IllegalArgumentException(s"'$text' is not a media type")
    var params = VectorMap.empty[String, String]
    if semi >= 0 then
      for p <- splitOutsideQuotes(text.substring(semi + 1), ';') do
        val eq = p.indexOf('=')
        if eq > 0 then
          val v = p.substring(eq + 1).trim
          params = params.updated(p.substring(0, eq).trim.toLowerCase, if v.length >= 2 && v.startsWith("\"") && v.endsWith("\"") then v.substring(1, v.length - 1).replace("\\\"", "\"") else v)
        else if p.trim.nonEmpty then throw new IllegalArgumentException(s"'$text' has a parameter without a value")
    MediaType(t, st, params)

  /** A list as `Accept` gives it, in its order; empty elements skipped. */
  def parseList(text: String): Seq[MediaType] =
    splitOutsideQuotes(text, ',').map(_.trim).filter(_.nonEmpty).map(parse)

  /** `application/json; charset=utf-8` as `application/json`, in lower case. */
  def essence(mediaType: String): String = mediaType.takeWhile(_ != ';').trim.toLowerCase

  /** `application/json` and every `+json` type, problem documents included. */
  def isJson(mediaType: String): Boolean =
    val m = essence(mediaType)
    m == APPLICATION_JSON || m.endsWith("+json")

  private def isToken(s: String): Boolean =
    s.nonEmpty && s.forall(c => c > ' ' && c < 127 && "()<>@,;:\\\"/[]?={}".indexOf(c.toInt) < 0)

  private def splitOutsideQuotes(s: String, sep: Char): Seq[String] =
    val out     = Seq.newBuilder[String]
    val current = new StringBuilder
    var quoted  = false
    var i       = 0
    while i < s.length do
      val c = s.charAt(i)
      if c == '"' then quoted = !quoted
      if c == sep && !quoted then
        out += current.toString
        current.clear()
      else current.append(c)
      i += 1
    out += current.toString
    out.result()

/** Reads an entity from a body; given to a response by the client that made it. */
trait EntityReading:
  def read(tpe: Type, mediaType: String, body: String, properties: collection.Map[String, Any]): Any

/** A response whose entity is in memory and can be read more than once (11.6). Header names are in lower case. */
final class Response(val status: Int, val headers: Vector[(String, String)], val body: String):
  private var reading: EntityReading | Null             = null
  private var callProperties: collection.Map[String, Any] = Map.empty

  /** Called by the client that processed the response. */
  def withReading(reading: EntityReading, properties: collection.Map[String, Any]): Response =
    this.reading = reading
    this.callProperties = properties
    this

  def header(name: String): Option[String] = headers.collectFirst { case (n, v) if n.equalsIgnoreCase(name) => v }
  def headerValues(name: String): Seq[String] = headers.collect { case (n, v) if n.equalsIgnoreCase(name) => v }
  def mediaType: String                    = header("content-type").getOrElse("")
  def hasEntity: Boolean                   = body.nonEmpty
  def statusFamily: Int                    = status / 100

  def readEntity[T](using t: TypeToken[T]): T = readEntity(t.tpe).asInstanceOf[T]

  def readEntity(tpe: Type): Any =
    val r = reading
    if r == null then throw new IllegalStateException("a response that no client has processed has no readers")
    r.read(tpe, mediaType, body, callProperties)

  override def toString: String = s"Response($status, ${mediaType})"

object Response:
  /** A response made by a request filter's `abortWith` (11.4). */
  def of(status: Int, body: String = "", headers: Seq[(String, String)] = Nil): Response =
    new Response(status, headers.map((n, v) => n.toLowerCase -> v).toVector, body)

/** Several providers under one registration, as Jakarta's `Feature` adds them (11.6). */
trait Feature:
  def providers: Seq[AnyRef]
