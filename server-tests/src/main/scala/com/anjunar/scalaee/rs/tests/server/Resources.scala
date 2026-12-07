package com.anjunar.scalaee.rs.tests.server

import java.util.UUID

import scala.annotation.StaticAnnotation
import scala.concurrent.{Future, Promise}

import com.anjunar.scalaee.annotation.Priority
import com.anjunar.scalaee.reflection.{Annotation, Reflection, Type, TypeToken}
import com.anjunar.scalaee.reflection.annotation.reflect
import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.container.ResourceInfo
import com.anjunar.scalaee.rs.core.*
import com.anjunar.scalaee.rs.ext.*

// The resource classes of the server's conformance program (docs/ARCHITECTURE.md 18.3), each named after the part of
// the specification or of the architecture it shows. The classes that deployment must refuse are in Problems.scala.

// --- 3.3, 3.7, 7.1, 7.5: resource methods, their results, matching's answers

@Path("widgets")
class Widgets:
  @GET def list(@QueryParam page: Option[Int], @QueryParam("tag") tags: Seq[String], @QueryParam @DefaultValue("10") limit: Int): String =
    s"list page=${page.fold("-")(_.toString)} tags=${tags.mkString(",")} limit=$limit"

  @GET @Path("{id}") @Produces("text/plain") def get(@PathParam id: Int): String = s"widget $id"

  @GET @Path("{id}/name") @Produces("text/plain") def name(@PathParam id: Int): Option[String] = if id == 1 then Some("one") else None

  @POST @Consumes("text/plain") def create(body: String): Response = Response.status(201).header("Location", s"widgets/${body.length}").build()

  @PUT @Path("{id}") @Consumes("text/plain") def update(@PathParam id: Int, body: String): Unit = Widgets.updated = s"$id=$body"

  @DELETE @Path("{id}") def delete(@PathParam id: Int): Unit = if id != 1 then throw new NotFoundException()

  @GET @Path("count") def count(): Int = 3

  @GET @Path("ratio") def ratio(): BigDecimal = BigDecimal("0.5")

  @GET @Path("flag") def flag(): Boolean = true

  @GET @Path("bytes") @Produces("application/octet-stream") def bytes(): Array[Byte] = Array[Byte](1, 2, 3)

  @GET @Path("json") @Produces("application/json", "text/plain") def json(): String = "{\"a\":1}"

  @GET @Path("plain") def plain(): String = "text"

  @GET @Path("any") def any(@QueryParam kind: String): Any = kind match
    case "int"  => 7
    case "text" => "seven"
    case _      => Widgets

object Widgets:
  var updated: String = ""

// --- 6, C33: a class template that step 1 orders first takes every path of another class's method

@Path("users/{id}")
class UserResource:
  @GET def get(@PathParam id: String): String                        = s"user $id"
  @GET @Path("settings") def settings(@PathParam id: String): String = s"settings $id"

@Path("users")
class UsersResource:
  @GET def list(): String                                             = "users"
  @GET @Path("{id}/profile") def profile(@PathParam id: String): String = s"profile $id"

// --- 7.2: converted strings, in the order of C19

/** Rule 3: a constructor of one String. */
@reflect final class Slug(val text: String):
  override def toString: String = s"Slug($text)"

/** Rule 3: a companion's valueOf. */
@reflect final class Code private (val text: String):
  override def toString: String = s"Code($text)"

@reflect object Code:
  def valueOf(s: String): Code = new Code(s.toUpperCase)

/** Rule 3, this project's addition: a companion's parse. */
@reflect final class Span private (val from: Int, val to: Int):
  override def toString: String = s"Span($from..$to)"

@reflect object Span:
  def parse(s: String): Span =
    val dash = s.indexOf('-')
    if dash < 0 then throw new IllegalArgumentException(s"no dash in $s")
    new Span(s.substring(0, dash).toInt, s.substring(dash + 1).toInt)

/** Rule 3: a Scala enum's cases by name. */
@reflect enum Color:
  case Red, Green

/** Rule 3: an enum's fromString comes before its cases. */
@reflect enum Size:
  case Small, Large

@reflect object Size:
  def fromString(s: String): Size = if s.equalsIgnoreCase("s") then Size.Small else Size.Large

/** Rule 1: the application's provider. */
final class Money(val cents: Long):
  override def toString: String = s"Money($cents)"

@Provider @Priority(100)
class MoneyConverters extends ParamConverterProvider:
  private val money = summon[TypeToken[Money]].tpe.classSymbol

  def getConverter(tpe: Type, annotations: Seq[Annotation]): Option[ParamConverter[?]] =
    if tpe.classSymbol != money then None
    else
      Some(new ParamConverter[Money]:
        def fromString(value: String): Money =
          if value == "free" then throw new WebApplicationException(Response.status(402).entity("pay first").mediaType("text/plain").build())
          if !value.endsWith("EUR") then throw new IllegalArgumentException(s"no currency in $value")
          new Money((BigDecimal(value.stripSuffix("EUR")) * 100).toLongExact)
        def toString(value: Money): String = s"${value.cents / 100}EUR"
      )

/** A later provider for the same type: never asked, because the first answers. */
@Provider @Priority(200)
class OtherMoneyConverters extends ParamConverterProvider:
  private val money = summon[TypeToken[Money]].tpe.classSymbol

  def getConverter(tpe: Type, annotations: Seq[Annotation]): Option[ParamConverter[?]] =
    Option.when(tpe.classSymbol == money)(new ParamConverter[Any]:
      def fromString(value: String): Any   = throw new IllegalStateException("the later provider was asked")
      def toString(value: Any): String     = ""
    )

@Path("params")
class Params:
  @GET @Path("path/{n}/{l}/{u}/{s}") def path(@PathParam n: Int, @PathParam l: Long, @PathParam u: UUID, @PathParam s: String): String =
    s"n=$n l=$l u=$u s=$s"

  @GET @Path("encoded/{s}") def encoded(@PathParam s: String, @Encoded @PathParam("s") raw: String, @QueryParam q: Option[String], @Encoded @QueryParam("q") rawQ: Option[String]): String =
    s"s=$s raw=$raw q=${q.getOrElse("-")} rawQ=${rawQ.getOrElse("-")}"

  @GET @Path("query") def query(
      @QueryParam n: Option[Int],
      @QueryParam("t") list: List[String],
      @QueryParam("t") set: Set[String],
      @QueryParam("t") vector: Vector[String],
      @QueryParam @DefaultValue("x y") d: String,
      @QueryParam b: Option[Boolean],
      @QueryParam c: Option[Char],
      @QueryParam big: Option[BigDecimal]
  ): String = s"n=${n.getOrElse("-")} list=${list.mkString(",")} set=${set.toSeq.sorted.mkString(",")} vector=${vector.mkString(",")} d=$d b=${b.getOrElse("-")} c=${c.getOrElse("-")} big=${big.getOrElse("-")}"

  @GET @Path("required") def required(@QueryParam n: Int): String = s"n=$n"

  @GET @Path("header") def header(@HeaderParam("X-Count") count: Int, @HeaderParam("X-Tag") tags: Seq[String], @HeaderParam("X-None") none: Option[String]): String =
    s"count=$count tags=${tags.mkString("|")} none=${none.getOrElse("-")}"

  @GET @Path("cookie") def cookie(@CookieParam session: String, @CookieParam("theme") theme: Cookie, @CookieParam n: Option[Int], @CookieParam other: Option[Cookie]): String =
    s"session=$session theme=${theme.value} path=${theme.path.getOrElse("-")} n=${n.getOrElse("-")} other=${other.fold("-")(_.value)}"

  @GET @Path("matrix/{name}") def matrix(@PathParam name: String, @MatrixParam color: Option[String], @MatrixParam("n") n: Seq[Int]): String =
    s"name=$name color=${color.getOrElse("-")} n=${n.mkString(",")}"

  @POST @Path("form") @Consumes("application/x-www-form-urlencoded") def form(@FormParam name: String, @FormParam n: Option[Int], @FormParam("t") tags: Seq[String]): String =
    s"name=$name n=${n.getOrElse("-")} tags=${tags.mkString(",")}"

  @GET @Path("described") def described(@QueryParam slug: Option[Slug], @QueryParam code: Option[Code], @QueryParam span: Option[Span], @QueryParam color: Option[Color], @QueryParam size: Option[Size]): String =
    s"slug=${slug.getOrElse("-")} code=${code.getOrElse("-")} span=${span.getOrElse("-")} color=${color.getOrElse("-")} size=${size.getOrElse("-")}"

  @GET @Path("money") def money(@QueryParam price: Money): String = s"price=$price"

// --- 7.2: bean parameters

final class Search(@QueryParam("q") val q: Option[String], @QueryParam @DefaultValue("1") val page: Int, @HeaderParam("X-Trace") val trace: Option[String]):
  @QueryParam("sort") var sort: Seq[String] = Nil

@Path("beans")
class Beans:
  @GET def search(@BeanParam search: Search): String =
    s"q=${search.q.getOrElse("-")} page=${search.page} trace=${search.trace.getOrElse("-")} sort=${search.sort.mkString(",")}"

// --- 7.2: context values

@Path("context/{a}")
class ContextResource:
  @GET @Path("{b}")
  def all(
      @Context uri: UriInfo,
      @Context headers: HttpHeaders,
      @Context request: Request,
      @Context security: SecurityContext,
      @Context info: ResourceInfo,
      @Context configuration: Configuration,
      @Context application: Application
  ): String =
    val lines = Seq(
      s"path=${uri.path} raw=${uri.getPath(false)}",
      s"pathParameters=${uri.pathParameters.toSeq.sortBy(_._1).map((k, v) => s"$k:${v.mkString("|")}").mkString(",")}",
      s"queryParameters=${uri.queryParameters.toSeq.sortBy(_._1).map((k, v) => s"$k:${v.mkString("|")}").mkString(",")}",
      s"matchedUris=${uri.matchedUris.mkString(",")} matchedResources=${uri.matchedResources.size}",
      s"requestUri=${uri.requestUri} absolutePath=${uri.absolutePath} baseUri=${uri.baseUri}",
      s"pathSegments=${uri.pathSegments.mkString(",")}",
      s"header X-A=${headers.getHeaderString("X-A").getOrElse("-")} X-Missing=${headers.getHeaderString("X-Missing").getOrElse("-")} values=${headers.getRequestHeader("x-a").mkString("|")}",
      s"accept=${headers.acceptableMediaTypes.map(_.render).mkString(",")} languages=${headers.acceptableLanguages.mkString(",")}",
      s"mediaType=${headers.mediaType.fold("-")(_.render)} language=${headers.language.getOrElse("-")} length=${headers.length} cookies=${headers.cookies.keys.toSeq.sorted.mkString(",")}",
      s"method=${request.method} user=${security.userPrincipal.fold("-")(_.name)} admin=${security.isUserInRole("admin")} secure=${security.isSecure} scheme=${security.authenticationScheme.getOrElse("-")}",
      s"resource=${info.resourceClass.name}.${info.resourceMethod.name} template=${info.resource.path.text}",
      s"property color=${configuration.property("color").getOrElse("-")} classes=${configuration.classes.map(_.name).sorted.mkString(",")} application=${application.properties.toSeq.sortBy(_._1).mkString(",")}"
    )
    lines.mkString("\n")

// --- 9.3: an instance per request through the primary constructor, its parameters bound

@Path("made/{id}")
class Made(@PathParam id: Int, @QueryParam("v") verbose: Option[Boolean], @Context uri: UriInfo):
  Made.count += 1

  @GET def get(): String = s"made $id verbose=${verbose.getOrElse("-")} path=${uri.path} instances=${Made.count}"

object Made:
  var count: Int = 0

// --- 7.5: results, 7.6: exceptions without mappers

@Path("results")
class ResultsResource:
  @GET @Path("unit") def unit(): Unit = ()

  @GET @Path("none") def none(): Option[String] = None

  @GET @Path("some") @Produces("text/plain") def some(): Option[String] = Some("here")

  @GET @Path("response") def response(): Response = Response.accepted("accepted").header("x-kind", "response").build()

  @GET @Path("typed") def typed(): Response = Response.ok("<p/>", "text/html").build()

  @GET @Path("now") @Produces("text/plain") def now(): Future[String] = Future.successful("now")

  @GET @Path("later") @Produces("text/plain") def later(@QueryParam which: String): Future[String] = ResultsResource.promise(which).future

  @GET @Path("later-none") def laterNone(): Future[Option[String]] = Future.successful(None)

  @GET @Path("failed") def failed(): Future[String] = Future.failed(new ForbiddenException())

  @GET @Path("broken") def broken(): Future[String] = Future.failed(new IllegalStateException("broken"))

  @GET @Path("null") def nullValue(): String = null

  @GET @Path("not-found") def notFound(): String = throw new NotFoundException("no such thing")

  @GET @Path("with-entity") def withEntity(): String =
    throw new WebApplicationException(Response.status(409).entity("conflict!").mediaType("text/plain").build())

  @GET @Path("crash") def crash(): String = throw new IllegalStateException("crash")

object ResultsResource:
  private val promises = scala.collection.mutable.Map.empty[String, Promise[String]]
  def promise(which: String): Promise[String] = promises.getOrElseUpdate(which, Promise[String]())
  def reset(): Unit = promises.clear()

// --- 7.3: the built-in readers

@Path("body")
class BodyResource:
  @POST @Path("text") def text(body: String): String = s"${body.length} chars: $body"

  @POST @Path("bytes") def bytes(body: Array[Byte]): String = s"${body.length} bytes"

// --- 9.1: an Application that lists its classes and names its path

@ApplicationPath("/api")
class TestApplication extends Application:
  override def classes: Seq[com.anjunar.scalaee.reflection.ClassDescriptor[?]] =
    Seq(Reflection.registry.resolve[Widgets], Reflection.registry.resolve[ContextResource], Reflection.registry.resolve[MoneyConverters])
  override def properties: Map[String, Any] = Map("color" -> "blue")

/** A user the floor authenticated (9.5). */
final class FloorSecurity extends SecurityContext:
  def userPrincipal: Option[UserPrincipal] = Some(new UserPrincipal { def name = "ada" })
  def isUserInRole(role: String): Boolean  = role == "admin"
  def isSecure: Boolean                    = true
  def authenticationScheme: Option[String] = Some("BASIC")
