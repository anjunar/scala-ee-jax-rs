package com.anjunar.scalaee.rs.core

import java.io.OutputStream

import scala.collection.immutable.VectorMap
import scala.collection.mutable

import com.anjunar.scalaee.reflection.{Type, TypeToken}
import com.anjunar.scalaee.reflection.annotation.unreflected

// The value types of Jakarta REST's core package (docs/ARCHITECTURE.md 10.1, 10.3): they parse and render themselves,
// since there is no `RuntimeDelegate` (10.1). `Response` is in Response.scala, the configuration's types in
// Features.scala, the context types in Context.scala.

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

/** The media types by name, as strings (Jakarta's constants, `final` since 1.1 so that an annotation may name them, F-C2-1)
  * and as values (`…_TYPE`); parsing; the client's helpers for a type given as a string.
  */
object MediaType:
  final val APPLICATION_JSON         = "application/json"
  final val APPLICATION_PROBLEM_JSON = "application/problem+json"
  final val APPLICATION_FORM         = "application/x-www-form-urlencoded"
  final val APPLICATION_OCTET_STREAM = "application/octet-stream"
  final val TEXT_PLAIN               = "text/plain"
  final val TEXT_HTML                = "text/html"
  final val SERVER_SENT_EVENTS       = "text/event-stream"
  final val WILDCARD                 = "*/*"

  val WILDCARD_TYPE: MediaType                 = MediaType("*", "*")
  val APPLICATION_JSON_TYPE: MediaType         = MediaType("application", "json")
  val APPLICATION_FORM_TYPE: MediaType         = MediaType("application", "x-www-form-urlencoded")
  val APPLICATION_OCTET_STREAM_TYPE: MediaType = MediaType("application", "octet-stream")
  val TEXT_PLAIN_TYPE: MediaType               = MediaType("text", "plain")
  val TEXT_HTML_TYPE: MediaType                = MediaType("text", "html")
  val SERVER_SENT_EVENTS_TYPE: MediaType       = MediaType("text", "event-stream")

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

  /** `application/json` and every `+json` type. */
  def isJson(mediaType: MediaType): Boolean =
    mediaType.mainType == "application" && (mediaType.subtype == "json" || mediaType.subtype.endsWith("+json"))

  private[rs] def isToken(s: String): Boolean =
    s.nonEmpty && s.forall(c => c > ' ' && c < 127 && "()<>@,;:\\\"/[]?={}".indexOf(c.toInt) < 0)

  private[rs] def splitOutsideQuotes(s: String, sep: Char): Seq[String] =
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

/** A map of keys to several values (10.1), what Jakarta's `MultivaluedMap` is where it is written to: a response's
  * headers, an interceptor's, a form's fields. Keys in the order they were first added; [[MultivaluedMap.headers]] makes
  * one whose names compare without case, keeping the case they were first given in.
  */
@unreflected final class MultivaluedMap[K, V] private (private val caseless: Boolean):
  private val entries = mutable.LinkedHashMap.empty[Any, (K, mutable.ArrayBuffer[V])]

  private def norm(key: K): Any = if caseless then key.toString.toLowerCase else key

  /** The values of a key; none where it is absent. */
  def apply(key: K): Seq[V] = entries.get(norm(key)).fold(Nil)(_._2.toSeq)

  def get(key: K): Option[Seq[V]] = entries.get(norm(key)).map(_._2.toSeq)

  def getFirst(key: K): Option[V] = entries.get(norm(key)).flatMap(_._2.headOption)

  def containsKey(key: K): Boolean = entries.contains(norm(key))

  /** Adds a value after those the key has. */
  def add(key: K, value: V): Unit =
    entries.getOrElseUpdate(norm(key), (key, mutable.ArrayBuffer.empty[V]))._2 += value

  def addAll(key: K, values: V*): Unit = values.foreach(add(key, _))

  /** Adds a value before those the key has. */
  def addFirst(key: K, value: V): Unit =
    entries.getOrElseUpdate(norm(key), (key, mutable.ArrayBuffer.empty[V]))._2.prepend(value)

  /** The key's one value, replacing those it had. */
  def putSingle(key: K, value: V): Unit = entries(norm(key)) = (key, mutable.ArrayBuffer(value))

  /** The key's values, replacing those it had; an empty sequence removes the key. */
  def put(key: K, values: Seq[V]): Unit =
    if values.isEmpty then entries.remove(norm(key)) else entries(norm(key)) = (key, mutable.ArrayBuffer.from(values))

  /** Removes the key; its values. */
  def remove(key: K): Seq[V] = entries.remove(norm(key)).fold(Nil)(_._2.toSeq)

  def clear(): Unit = entries.clear()

  def keys: Seq[K] = entries.valuesIterator.map(_._1).toSeq

  def size: Int        = entries.size
  def isEmpty: Boolean = entries.isEmpty

  /** Each key with its values, in order. */
  def entrySeq: Seq[(K, Seq[V])] = entries.valuesIterator.map((k, vs) => k -> vs.toSeq).toSeq

  /** Each value with its key, in order: a header's values one pair each. */
  def pairs: Seq[(K, V)] = entries.valuesIterator.flatMap((k, vs) => vs.iterator.map(k -> _)).toSeq

  def toMap: Map[K, Seq[V]] = entries.valuesIterator.map((k, vs) => k -> vs.toSeq).toMap

  def copy(): MultivaluedMap[K, V] =
    val c = new MultivaluedMap[K, V](caseless)
    for (n, (k, vs)) <- entries do c.entries(n) = (k, mutable.ArrayBuffer.from(vs))
    c

  override def equals(other: Any): Boolean = other match
    case m: MultivaluedMap[?, ?] => m.caseless == caseless && m.entries.view.mapValues(_._2.toSeq).toMap == entries.view.mapValues(_._2.toSeq).toMap
    case _                       => false
  override def hashCode: Int    = entries.view.mapValues(_._2.toSeq).toMap.hashCode
  override def toString: String = entrySeq.map((k, vs) => s"$k=${vs.mkString("[", ", ", "]")}").mkString("{", ", ", "}")

object MultivaluedMap:
  def apply[K, V](): MultivaluedMap[K, V] = new MultivaluedMap[K, V](false)

  /** A map of header names: they compare without case. */
  def headers(): MultivaluedMap[String, String] = new MultivaluedMap[String, String](true)

  def headers(pairs: Iterable[(String, String)]): MultivaluedMap[String, String] =
    val m = headers()
    pairs.foreach((n, v) => m.add(n, v))
    m

/** An entity tag (RFC 9110 8.8.3): `"xyzzy"`, or weak, `W/"xyzzy"`. */
@unreflected final case class EntityTag(value: String, weak: Boolean = false):
  def render: String = (if weak then "W/\"" else "\"") + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

  /** RFC 9110 8.8.3.2: both strong and the same value. */
  def strongMatch(other: EntityTag): Boolean = !weak && !other.weak && value == other.value

  /** The same value, weak or not. */
  def weakMatch(other: EntityTag): Boolean = value == other.value

  override def toString: String = render

object EntityTag:
  /** `"x"` or `W/"x"`.
    * @throws IllegalArgumentException if the text is not an entity tag
    */
  def parse(text: String): EntityTag =
    val t    = text.trim
    val weak = t.startsWith("W/") || t.startsWith("w/")
    val rest = if weak then t.substring(2) else t
    if rest.length < 2 || !rest.startsWith("\"") || !rest.endsWith("\"") then throw new IllegalArgumentException(s"'$text' is not an entity tag")
    EntityTag(rest.substring(1, rest.length - 1).replace("\\\"", "\"").replace("\\\\", "\\"), weak)

  /** A list as `If-Match` and `If-None-Match` give it, `*` left to the caller. */
  def parseList(text: String): Seq[EntityTag] = MediaType.splitOutsideQuotes(text, ',').map(_.trim).filter(_.nonEmpty).map(parse)

/** A representation a resource can give, for `Request.selectVariant` (7.7): any of a media type, a language and a
  * content coding.
  */
@unreflected final case class Variant(mediaType: Option[MediaType], language: Option[LanguageTag], encoding: Option[String]):
  require(mediaType.isDefined || language.isDefined || encoding.isDefined, "a variant names at least one of a media type, a language and an encoding")

object Variant:
  def apply(mediaType: MediaType): Variant                        = Variant(Some(mediaType), None, None)
  def apply(mediaType: MediaType, language: LanguageTag): Variant = Variant(Some(mediaType), Some(language), None)

  def mediaTypes(types: MediaType*): VariantListBuilder  = new VariantListBuilder().mediaTypes(types*)
  def languages(languages: LanguageTag*): VariantListBuilder = new VariantListBuilder().languages(languages*)
  def encodings(encodings: String*): VariantListBuilder  = new VariantListBuilder().encodings(encodings*)

/** Builds the variants of every combination of the media types, languages and encodings given since the last `add()`. */
@unreflected final class VariantListBuilder:
  private val done  = mutable.ArrayBuffer.empty[Variant]
  private var types = Seq.empty[MediaType]
  private var langs = Seq.empty[LanguageTag]
  private var encs  = Seq.empty[String]

  def mediaTypes(types: MediaType*): VariantListBuilder =
    this.types ++= types
    this

  def languages(languages: LanguageTag*): VariantListBuilder =
    langs ++= languages
    this

  def encodings(encodings: String*): VariantListBuilder =
    encs ++= encodings
    this

  /** The combinations of what was given since the last `add()`. */
  def add(): VariantListBuilder =
    def opt[A](as: Seq[A]): Seq[Option[A]] = if as.isEmpty then Seq(None) else as.map(Some(_))
    if types.nonEmpty || langs.nonEmpty || encs.nonEmpty then
      for t <- opt(types); l <- opt(langs); e <- opt(encs) do done += Variant(t, l, e)
    types = Nil
    langs = Nil
    encs = Nil
    this

  def build(): Seq[Variant] =
    add()
    done.toSeq

/** `Cache-Control` of a response (RFC 9111 5.2.2), as Jakarta's class has it, `no-transform` set by default. */
@unreflected final class CacheControl:
  var isPrivate: Boolean                      = false
  val privateFields: mutable.ArrayBuffer[String] = mutable.ArrayBuffer.empty
  var noCache: Boolean                        = false
  val noCacheFields: mutable.ArrayBuffer[String] = mutable.ArrayBuffer.empty
  var noStore: Boolean                        = false
  var noTransform: Boolean                    = true
  var mustRevalidate: Boolean                 = false
  var proxyRevalidate: Boolean                = false
  /** Seconds; -1 for none. */
  var maxAge: Int = -1
  /** Seconds; -1 for none. */
  var sMaxAge: Int = -1
  val cacheExtension: mutable.LinkedHashMap[String, String] = mutable.LinkedHashMap.empty

  /** As the header writes it: `private, no-transform, max-age=60`. */
  def render: String =
    val parts = mutable.ArrayBuffer.empty[String]
    def fields(name: String, fs: Seq[String]): String = if fs.isEmpty then name else s"""$name="${fs.mkString(", ")}""""
    if isPrivate then parts += fields("private", privateFields.toSeq)
    if noCache then parts += fields("no-cache", noCacheFields.toSeq)
    if noStore then parts += "no-store"
    if noTransform then parts += "no-transform"
    if mustRevalidate then parts += "must-revalidate"
    if proxyRevalidate then parts += "proxy-revalidate"
    if maxAge >= 0 then parts += s"max-age=$maxAge"
    if sMaxAge >= 0 then parts += s"s-maxage=$sMaxAge"
    for (n, v) <- cacheExtension do parts += (if v.isEmpty then n else s"$n=$v")
    parts.mkString(", ")

  override def toString: String = render

object CacheControl:
  /** The directives of a `Cache-Control` header; unknown ones as extensions. */
  def parse(text: String): CacheControl =
    val c = new CacheControl
    c.noTransform = false
    for part <- MediaType.splitOutsideQuotes(text, ',').map(_.trim).filter(_.nonEmpty) do
      val eq    = part.indexOf('=')
      val name  = (if eq < 0 then part else part.substring(0, eq)).trim.toLowerCase
      val raw   = if eq < 0 then "" else part.substring(eq + 1).trim
      val value = if raw.length >= 2 && raw.startsWith("\"") && raw.endsWith("\"") then raw.substring(1, raw.length - 1) else raw
      def list  = value.split(',').map(_.trim).filter(_.nonEmpty)
      name match
        case "private"          => c.isPrivate = true; c.privateFields ++= list
        case "no-cache"         => c.noCache = true; c.noCacheFields ++= list
        case "no-store"         => c.noStore = true
        case "no-transform"     => c.noTransform = true
        case "must-revalidate"  => c.mustRevalidate = true
        case "proxy-revalidate" => c.proxyRevalidate = true
        case "max-age"          => c.maxAge = value.toIntOption.getOrElse(-1)
        case "s-maxage"         => c.sMaxAge = value.toIntOption.getOrElse(-1)
        case other              => c.cacheExtension(other) = value
    c

/** A cookie a response sets (RFC 6265 4.1). `maxAge` in seconds, -1 for none; `expiry` in epoch milliseconds (10.1). */
@unreflected final case class NewCookie(
    name: String,
    value: String,
    path: Option[String] = None,
    domain: Option[String] = None,
    maxAge: Int = -1,
    expiry: Option[Long] = None,
    secure: Boolean = false,
    httpOnly: Boolean = false,
    sameSite: Option[NewCookie.SameSite] = None
):
  /** As `Set-Cookie` writes it. */
  def render: String =
    val sb = new StringBuilder(name).append('=').append(value)
    path.foreach(p => sb.append("; Path=").append(p))
    domain.foreach(d => sb.append("; Domain=").append(d))
    if maxAge >= 0 then sb.append("; Max-Age=").append(maxAge)
    expiry.foreach(e => sb.append("; Expires=").append(HttpDate.format(e)))
    if secure then sb.append("; Secure")
    if httpOnly then sb.append("; HttpOnly")
    sameSite.foreach(s => sb.append("; SameSite=").append(s.text))
    sb.toString

  override def toString: String = render

object NewCookie:
  @unreflected enum SameSite(val text: String):
    case NONE   extends SameSite("None")
    case LAX    extends SameSite("Lax")
    case STRICT extends SameSite("Strict")

  /** A `Set-Cookie` header's cookie; attributes it does not know are left out. */
  def parse(text: String): NewCookie =
    val parts = text.split(';').map(_.trim).filter(_.nonEmpty)
    if parts.isEmpty || parts.head.indexOf('=') <= 0 then throw new IllegalArgumentException(s"'$text' is not a cookie")
    val eq = parts.head.indexOf('=')
    var c  = NewCookie(parts.head.substring(0, eq).trim, parts.head.substring(eq + 1).trim)
    for p <- parts.tail do
      val i     = p.indexOf('=')
      val name  = (if i < 0 then p else p.substring(0, i)).trim.toLowerCase
      val value = if i < 0 then "" else p.substring(i + 1).trim
      name match
        case "path"     => c = c.copy(path = Some(value))
        case "domain"   => c = c.copy(domain = Some(value))
        case "max-age"  => c = c.copy(maxAge = value.toIntOption.getOrElse(-1))
        case "expires"  => c = c.copy(expiry = HttpDate.parse(value))
        case "secure"   => c = c.copy(secure = true)
        case "httponly" => c = c.copy(httpOnly = true)
        case "samesite" => c = c.copy(sameSite = SameSite.values.find(_.text.equalsIgnoreCase(value)))
        case _          =>
    c

/** An entity with its type, where the type the compiler sees is not the one to write (10.1): Jakarta's class, whose
  * type comes from a `TypeToken` instead of an anonymous subclass.
  */
final class GenericEntity[T](val entity: T)(using t: TypeToken[T]):
  def tpe: Type                 = t.tpe
  override def toString: String = s"GenericEntity(${tpe.show})"

/** An entity that writes itself to the response's stream (7.5, 8.5). */
trait StreamingOutput:
  def write(output: OutputStream): Unit

/** The fields of a form entity (`application/x-www-form-urlencoded`), in order, a name repeated as often as it is
  * given; on both sides (7.3, 11.2).
  */
final case class Form(fields: Vector[(String, String)]):
  /** A form with one more field. */
  def param(name: String, value: String): Form = Form(fields :+ (name -> value))

  /** The fields by name. */
  def asMap: Map[String, Seq[String]] = fields.groupMap(_._1)(_._2)

object Form:
  def apply(): Form = Form(Vector.empty)

/** HTTP's dates (RFC 9110 5.6.7) to and from epoch milliseconds, without `java.time` (10.1). */
object HttpDate:
  private val Days   = Array("Thu", "Fri", "Sat", "Sun", "Mon", "Tue", "Wed")
  private val Months = Array("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

  private def two(n: Long): String = if n < 10 then "0" + n else n.toString

  /** The IMF-fixdate: `Sun, 06 Nov 1994 08:49:37 GMT`. */
  def format(millis: Long): String =
    val secs    = Math.floorDiv(millis, 1000L)
    val days    = Math.floorDiv(secs, 86400L)
    val rem     = Math.floorMod(secs, 86400L)
    val date    = civil(days)
    val weekday = Math.floorMod(days, 7L).toInt
    s"${Days(weekday)}, ${two(date._3.toLong)} ${Months(date._2 - 1)} ${date._1} ${two(rem / 3600)}:${two(rem % 3600 / 60)}:${two(rem % 60)} GMT"

  /** Any of the three forms a recipient accepts: IMF-fixdate, RFC 850's, asctime's. */
  def parse(text: String): Option[Long] =
    // IMF-fixdate `Sun, 06 Nov 1994 08:49:37 GMT`, RFC 850 `Sunday, 06-Nov-94 08:49:37 GMT`: the day before the month,
    // the year after it. asctime `Sun Nov  6 08:49:37 1994`: the day after the month, the year last.
    val tokens = text.trim.split("[ ,\\-]+").filter(_.nonEmpty)
    val at     = tokens.indexWhere(t => Months.exists(_.equalsIgnoreCase(t)))
    val clock  = tokens.find(_.contains(':')).map(_.split(':').map(_.toIntOption))
    def number(i: Int): Option[Int] = if i >= 0 && i < tokens.length then tokens(i).toIntOption else None
    if at < 0 || clock.isEmpty || clock.get.length != 3 || clock.get.exists(_.isEmpty) then None
    else
      val month = Months.indexWhere(_.equalsIgnoreCase(tokens(at))) + 1
      val (day, yearText) =
        if number(at - 1).isDefined then (number(at - 1), if at + 1 < tokens.length then tokens(at + 1) else "")
        else (number(at + 1), tokens.last)
      val year = yearText.toIntOption.map(y => if yearText.length == 2 then (if y < 70 then 2000 + y else 1900 + y) else y)
      val hms = clock.get.map(_.get)
      val h   = hms(0)
      val mi  = hms(1)
      val s   = hms(2)
      (day, year) match
        case (Some(d), Some(y)) if d >= 1 && d <= 31 && h <= 23 && mi <= 59 && s <= 60 =>
          Some((fromCivil(y, month, d) * 86400L + h * 3600L + mi * 60L + s) * 1000L)
        case _ => None

  private def civil(daysSinceEpoch: Long): (Long, Int, Int) =
    val z   = daysSinceEpoch + 719468
    val era = Math.floorDiv(z, 146097L)
    val doe = z - era * 146097
    val yoe = (doe - doe / 1460 + doe / 36524 - doe / 146096) / 365
    val doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
    val mp  = (5 * doy + 2) / 153
    val d   = (doy - (153 * mp + 2) / 5 + 1).toInt
    val m   = (if mp < 10 then mp + 3 else mp - 9).toInt
    (yoe + era * 400 + (if m <= 2 then 1 else 0), m, d)

  private def fromCivil(year: Int, month: Int, day: Int): Long =
    val y   = (if month <= 2 then year - 1 else year).toLong
    val era = Math.floorDiv(y, 400L)
    val yoe = y - era * 400
    val doy = (153 * (if month > 2 then month - 3 else month + 9) + 2) / 5 + day - 1
    val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
    era * 146097 + doe - 719468
