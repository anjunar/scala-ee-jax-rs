package com.anjunar.scalaee.rs.tests.server.rs6

import java.nio.charset.StandardCharsets.{ISO_8859_1, UTF_8}

import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.runtime.memory.{MemoryRequest, MemoryResponse}

// RS6's hardening (docs/rs6/report.md 3): templates and media types at the edge of their grammars at deployment, and a
// seeded corpus of malformed requests (paths, queries, headers, bodies) against the conformance program's resources.
// The same seed gives the same requests on every host; the scenario prints what the runtime answered, counted, and
// every answer that breaks one of the rules below.

// --- templates and media types at the edge of their grammars (3.7.3, RFC 9110 8.3)

@Path("t/{}") class EmptyVariable:
  @GET def get(): String = "empty"

@Path("t/{id}/{id}") class RepeatedVariable:
  @GET def get(@PathParam id: String): String = s"id=$id"

@Path("t/{id: [0-9]{3}}") class BracesInPattern:
  @GET def get(@PathParam id: String): String = s"id=$id"

@Path("t/{ id : [a-z]+ }") class SpacesInVariable:
  @GET def get(@PathParam id: String): String = s"id=$id"

@Path("t/{id: (a|b)(c)}") class GroupsInPattern:
  @GET def get(@PathParam id: String): String = s"id=$id"
  @GET @Path("{rest}") def more(@PathParam id: String, @PathParam rest: String): String = s"id=$id rest=$rest"

@Path("t/{id:}") class EmptyPattern:
  @GET def get(@PathParam id: String): String = s"id=$id"

@Path("t/a%zz") class BadEscape:
  @GET def get(): String = "escaped"

@Path("t/a%20b") class GoodEscape:
  @GET def get(): String = "a space"

@Path("t/q?x") class QueryInTemplate:
  @GET def get(): String = "query"

@Path("t/list") class MediaLists:
  @GET @Produces("text/plain, application/json") def get(): String = "listed"
  @POST @Consumes("text/plain;charset=UTF-8, application/x-www-form-urlencoded") def post(body: String): String = s"posted $body"

@Path("t/wild") class WildSubtype:
  @GET @Produces("*/plain") def get(): String = "wild"

@Path("t/param") class BadParameter:
  @GET @Produces("text/plain;q=") def get(): String = "param"

/** Servlet's parser review, F-2 and F-4 (RS7): empty segments, dot segments and parameters on a path. */
@Path("t/seg") class Segments:
  @GET @Path("{a}/{b}") def two(@PathParam a: String, @PathParam b: String, @MatrixParam("m") m: Option[String]): String = s"a=$a b=$b m=${m.getOrElse("-")}"
  @GET @Path("admin/users") def admin(): String = "the admin resource"

// --- the request corpus

/** xorshift64*: the same numbers on every platform. */
final class Dice(seed: Long):
  private var s = if seed == 0 then 0x9e3779b97f4a7c15L else seed

  def next(): Int =
    s ^= s >>> 12
    s ^= s << 25
    s ^= s >>> 27
    ((s * 0x2545f4914f6cdd1dL) >>> 33).toInt

  def below(n: Int): Int     = java.lang.Integer.remainderUnsigned(next(), n)
  def pick[A](xs: Seq[A]): A = xs(below(xs.size))
  def chance(percent: Int): Boolean = below(100) < percent

object Hardening:
  val seed     = 20261208L
  val requests = 4000

  private val uuid = "123e4567-e89b-12d3-a456-426614174000"

  val bases: Seq[String] = Seq(
    "/widgets", "/widgets/7", "/widgets/7/name", "/widgets/count", "/widgets/json", "/widgets/plain", s"/params/path/1/2/$uuid/s",
    "/params/encoded/a", "/params/query", "/params/required", "/params/header", "/params/cookie", "/params/matrix/car", "/params/form",
    "/params/described", "/params/money", "/beans", "/made/5", "/body/text", "/body/bytes", "/rs2/doc", "/rs2/doc/gone", "/rs2/variants"
  )

  private val segments = Seq(
    "", ".", "..", "%", "%z", "%zz", "%2F", "%2f", "%00", "%c3", "%c3%28", "%ff%fe", "a%20b", "~", "ä", "%E2%82%AC", "x" * 2000, ";",
    ";a", ";=", ";a=1;a=2", "{id}", "*", "%25", "+", "7;n=one", "-1", "2147483648", "1.5"
  )

  private val queries = Seq(
    "a", "a=", "=b", "n=%", "n=%zz", "n=1", "n=-0", "n=1e3", "n=+1", "n=99999999999999999999", "n=0x10", "t=", "t=a&t=b", "b=TRUE", "b=yes",
    "c=", "c=zz", "c=%c3%a4", "big=1e400", "big=NaN", "big=-.5", "slug=", "code=%c3%a4", "span=1-", "span=-", "span=9-99999999999", "color=green",
    "size=", "price=EUR", "price=1.005EUR", "price=free", "price=%", "q=%2B", "page=", "page=-1", "&&", "v=maybe", "kind=x", "sort=&sort=",
    "x=" + "y" * 3000
  )

  private val methods = Seq("GET", "GET", "GET", "GET", "HEAD", "POST", "POST", "PUT", "DELETE", "OPTIONS", "PATCH", "TRACE", "get", "BREW")

  private val longAccept = (1 to 60).map(i => s"application/x-$i;q=0.$i").mkString(", ")

  private val headerValues: Seq[(String, Seq[String])] = Seq(
    "Accept" -> Seq(
      "", "*", "*/*", "*/", "/*", "text", "text/", "text/plain;q=", "text/plain;q=abc", "text/plain;q=2", "text/plain;q=-1", "text/plain;q=0",
      "text/*;q=0.5, */*;q=0", "application/json;;", "a/b;c", "a/b;c=\"open", ",,,", "text/plain, text/plain", longAccept, "TEXT/PLAIN",
      "text/plain; charset=\"utf-8\"", "*/*;q=0.001", "image/*", "text/plain;q=0.5;level=1"
    ),
    "Content-Type" -> Seq(
      "", "text", "text/plain", "text/plain;charset=", "text/plain;charset=nope", "text/plain;charset=UTF-16", "application/x-www-form-urlencoded",
      "application/x-www-form-urlencoded;charset=ISO-8859-1", "application/octet-stream", "multipart/form-data; boundary=", "*/*", "text/*",
      "a/b;c=\"open", "text/plain;;charset=UTF-8"
    ),
    "Accept-Language" -> Seq("", "*", "de-", "-de", "de;q=x", "en-US-x-private", "12345678901", "de-CH, en;q=0.5", "fr;q=0", "de-CH-1996"),
    "If-None-Match"   -> Seq("\"", "W/", "*, \"a\"", "\"a\" \"b\"", "W/\"a", "\"v1\"", "*", "W/\"v1\", \"v2\""),
    "If-Match"        -> Seq("\"v1\"", "garbage", "*", "", "W/\"v1\""),
    "If-Modified-Since" -> Seq(
      "garbage", "Mon, 32 Foo 2023 99:99:99 GMT", "0", "Wed, 15 Nov 2023 00:00:00 GMT", "Sunday, 06-Nov-94 08:49:37 GMT", "Sun Nov  6 08:49:37 1994"
    ),
    "If-Unmodified-Since" -> Seq("garbage", "Mon, 13 Nov 2023 00:00:00 GMT", "Thu, 01 Jan 1970 00:00:00 GMT", "Fri, 31 Dec 9999 23:59:59 GMT"),
    "Cookie" -> Seq("=", ";;", "a", "a=\"", "$Version=1", "session=s1; theme=", "session=; n=", "theme=\"dark; n=2", "session=s1; theme=x; $Path"),
    "X-Count" -> Seq("", "1e3", "3", "-", "0x1", "99999999999"),
    "X-Tag"   -> Seq("", ",", "a,b"),
    "X-HTTP-Method-Override" -> Seq("DELETE", "get", "")
  )

  private val bodies: Seq[Array[Byte]] = Seq(
    Array.emptyByteArray, "hello".getBytes(UTF_8), Array[Byte](-1, -2, 0, 65), "name=%zz".getBytes(UTF_8), "=&=".getBytes(UTF_8),
    "name=a&name=b&n=1e9999".getBytes(UTF_8), "%".getBytes(UTF_8), ("a" * 2048).getBytes(UTF_8), "héllo".getBytes(ISO_8859_1),
    Array[Byte](-61, 40)
  )

  /** The corpus: the same requests on every host. */
  def corpus(): Seq[MemoryRequest] =
    val dice = new Dice(seed)
    (1 to requests).map { _ =>
      val base  = dice.pick(bases)
      val parts = base.split('/').toBuffer
      if dice.chance(50) then parts(1 + dice.below(parts.size - 1)) = dice.pick(segments)
      if dice.chance(15) then parts += dice.pick(segments)
      var path = parts.mkString("/")
      if dice.chance(10) then path += "/"
      if dice.chance(60) then path += "?" + (1 to 1 + dice.below(3)).map(_ => dice.pick(queries)).mkString("&")
      val method  = dice.pick(methods)
      val headers = headerValues.flatMap((name, values) => if dice.chance(25) then Seq(name -> dice.pick(values)) else Nil)
      val body    = if Set("POST", "PUT", "PATCH")(method) && dice.chance(80) then dice.pick(bodies) else null
      new MemoryRequest(method, path, headers, body)
    }

  /** The rules every answer keeps, whatever was asked; the reasons an answer breaks them. */
  def broken(request: MemoryRequest, response: MemoryResponse, reported: Seq[Throwable]): Seq[String] =
    val out = Seq.newBuilder[String]
    if response.status < 100 || response.status > 599 then out += s"status ${response.status}"
    if response.status >= 500 then out += s"status ${response.status}"
    reported.foreach(e => out += s"reported ${e.getClass.getSimpleName}: ${e.getMessage}")
    if request.method == "HEAD" && response.body.nonEmpty then out += s"a body of ${response.body.length} bytes for HEAD"
    if response.status == 405 && !response.headers.exists(_._1.equalsIgnoreCase("allow")) then out += "405 without Allow"
    if (response.status == 204 || response.status == 304) && response.body.nonEmpty then out += s"a body with ${response.status}"
    response.headers.find(_._1.equalsIgnoreCase("content-type")).foreach { (_, value) =>
      try { val _ = core.MediaType.parse(value) }
      catch case scala.util.control.NonFatal(_) => out += s"a Content-Type that does not parse: $value"
    }
    out.result()

  /** FNV-1a over the lines, so that four hosts can be compared on every answer through one number. */
  def digest(lines: Iterator[String]): String =
    var h = 0x811c9dc5
    for line <- lines; b <- line.getBytes(UTF_8) do h = (h ^ (b & 0xff)) * 16777619
    f"$h%08x"
