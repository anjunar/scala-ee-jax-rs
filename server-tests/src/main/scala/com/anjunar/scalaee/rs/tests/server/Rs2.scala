package com.anjunar.scalaee.rs.tests.server.rs2

import java.io.{ByteArrayInputStream, InputStream, OutputStream}
import java.net.URI
import java.nio.charset.StandardCharsets.UTF_8

import scala.annotation.StaticAnnotation
import scala.concurrent.Future

import com.anjunar.scalaee.annotation.Priority
import com.anjunar.scalaee.reflection.{Annotation, Type}
import com.anjunar.scalaee.reflection.annotation.reflect
import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.common.Streams
import com.anjunar.scalaee.rs.container.*
import com.anjunar.scalaee.rs.core.*
import com.anjunar.scalaee.rs.ext.*

// RS2's conformance resources and providers (docs/ARCHITECTURE.md 7.3 to 7.7, 9.4): entity providers chosen by
// nearness, media type and priority; filters before and after matching, bound by name and by a dynamic feature;
// interceptors; exception mappers by the nearest class; 3.8 over the writers; variants and preconditions; responses and
// URIs a program builds. Each scenario deploys a few of them on the in-memory floor.

// ---------------------------------------------------------------------------------------------------------------------
// Entities and their providers (7.3)

final case class Point(x: Int, y: Int)

class Shape(val name: String)
final class Circle(val radius: Int) extends Shape("circle")

final case class Tag(value: String)

/** Makes the writer of the first priority decline a tag. */
@reflect final class Plain extends StaticAnnotation

private def text(out: OutputStream, s: String): Unit =
  val b = s.getBytes(UTF_8)
  out.write(b, 0, b.length)

@Provider @Consumes("text/x-point") @Produces("text/x-point")
class PointText extends MessageBodyReader[Point], MessageBodyWriter[Point]:
  def isReadable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean = true

  def readFrom(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: InputStream): Point =
    val s = Streams.readText(entityStream, mediaType)
    if s == "teapot" then throw new WebApplicationException(418)
    s.split(',') match
      case Array(x, y) => Point(x.trim.toInt, y.trim.toInt)
      case _           => throw new IllegalArgumentException(s"'$s' is no point")

  def isWriteable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean = true

  def writeTo(value: Point, tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: OutputStream): Unit =
    text(entityStream, s"${value.x},${value.y}")

@Provider @Produces("application/x-point+json")
class PointJson extends MessageBodyWriter[Point]:
  def isWriteable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean = true

  def writeTo(value: Point, tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: OutputStream): Unit =
    headers.putSingle("X-Writer", "PointJson")
    text(entityStream, s"""{"x":${value.x},"y":${value.y}}""")

@Provider class ShapeWriter extends MessageBodyWriter[Shape]:
  def isWriteable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean = true

  def writeTo(value: Shape, tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: OutputStream): Unit =
    text(entityStream, s"shape ${value.name}")

@Provider class CircleWriter extends MessageBodyWriter[Circle]:
  def isWriteable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean = true

  def writeTo(value: Circle, tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: OutputStream): Unit =
    text(entityStream, s"circle r=${value.radius}")

@Provider @Priority(100) class TagFirst extends MessageBodyWriter[Tag]:
  def isWriteable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean =
    !annotations.exists(_.instance.exists(_.isInstanceOf[Plain]))

  def writeTo(value: Tag, tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: OutputStream): Unit =
    text(entityStream, s"first ${value.value}")

@Provider class TagSecond extends MessageBodyWriter[Tag]:
  def isWriteable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean = true

  def writeTo(value: Tag, tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: OutputStream): Unit =
    text(entityStream, s"second ${value.value}")

@Path("rs2/entities") class EntityResource:
  // 3.8 over the writers: neither the method nor its class names @Produces.
  @GET @Path("point") def point(): Point = Point(1, 2)
  @GET @Path("shape") def shape(): Shape = Circle(2)
  @GET @Path("circle") def circle(): Circle = Circle(3)
  @GET @Path("anything") def anything(): Any = Circle(4)
  @GET @Path("built") def built(): Response = Response.ok(Circle(5)).build()
  @GET @Path("built-shape") def builtShape(): Response = Response.ok[Shape](Circle(6)).build()
  @GET @Path("tag") def tag(): Tag = Tag("t")
  @GET @Path("tag-plain") @Plain def tagPlain(): Tag = Tag("p")
  @POST @Path("point") @Consumes("text/x-point") def add(p: Point): Int = p.x + p.y
  @POST @Path("point-any") def addAny(p: Point): String = s"${p.x}+${p.y}"
  @POST @Path("number") def number(n: Int): Int = n + 1
  @POST @Path("form") def form(f: Form): String = f.asMap.toSeq.sortBy(_._1).map((k, vs) => s"$k=${vs.mkString("|")}").mkString(" ")
  @GET @Path("html") @Produces("text/html") def html(): String = "<b/>"
  @GET @Path("explicit") def explicit(): Response = Response.ok("a,b", "text/csv").build()
  @GET @Path("explicit-text") def explicitText(): Response = Response.ok("plain", "text/plain").build()

/** What a client writes as long as it likes: a form's fields and a number's text. */
@Path("limits") class LimitResource:
  @POST @Path("form") def form(f: Form): String = s"${f.asMap.map(_._2.size).sum} fields"
  @POST @Path("decimal") def decimal(n: BigDecimal): String = s"precision ${n.precision} scale ${n.scale}"
  @POST @Path("integer") def integer(n: BigInt): String = s"${n.bitLength} bits"
  @POST @Path("fields") @Consumes("application/x-www-form-urlencoded") def fields(@FormParam name: String, @FormParam("t") tags: Seq[String]): String = s"$name, ${tags.size} tags"
  @GET @Path("number") def number(@QueryParam big: Option[BigDecimal]): String = s"big=${big.getOrElse("-")}"

// ---------------------------------------------------------------------------------------------------------------------
// Filters and interceptors (7.4)

@NameBinding final class Audited extends StaticAnnotation
@NameBinding final class Shout extends StaticAnnotation
@NameBinding final class Bracketed extends StaticAnnotation
@NameBinding final class Trimmed extends StaticAnnotation
@NameBinding final class Unused extends StaticAnnotation

/** Before matching: the method from `X-HTTP-Method-Override`, and the old paths moved to the new ones. */
@Provider @PreMatching class Rewrite extends ContainerRequestFilter:
  def filter(c: ContainerRequestContext): Unit =
    c.getHeaderString("X-HTTP-Method-Override").foreach(m => c.method = m)
    val p = c.uriInfo.path
    if p.startsWith("rs2/old/") then c.setRequestUri(URI.create("rs2/new/" + p.stripPrefix("rs2/old/")))

/** Global, first: a request for a secret without `Authorization` is answered here. */
@Provider @Priority(1000) class Guard extends ContainerRequestFilter:
  def filter(c: ContainerRequestContext): Unit =
    if c.uriInfo.path.contains("secret") && c.getHeaderString("Authorization").isEmpty then
      c.abortWith(Response.status(401).entity("who are you?").mediaType("text/plain").build())

/** Global, at 2000: marks the request on the way in, the response on the way out. */
@Provider @Priority(2000) class TraceA extends ContainerRequestFilter, ContainerResponseFilter:
  def filter(c: ContainerRequestContext): Unit = c.headers.add("X-Trace-In", "A")
  def filter(c: ContainerRequestContext, r: ContainerResponseContext): Unit = r.headers.add("X-Trace", "A")

/** Global, at 3000: after A on the way in, before it on the way out. */
@Provider @Priority(3000) class TraceB extends ContainerRequestFilter, ContainerResponseFilter:
  def filter(c: ContainerRequestContext): Unit = c.headers.add("X-Trace-In", "B")
  def filter(c: ContainerRequestContext, r: ContainerResponseContext): Unit = r.headers.add("X-Trace", "B")

@Provider @Audited class Audit extends ContainerResponseFilter:
  def filter(c: ContainerRequestContext, r: ContainerResponseContext): Unit =
    r.headers.putSingle("X-Audited", s"${c.method} ${r.status}")
    if r.status == 202 then
      r.status = 200
      r.setEntity(s"audited: ${r.entity.getOrElse("")}")

/** Bound: the body upper-cased, through a stream the filter sets; it reads the entity, so it says so (A-RS1). */
@Provider @Shout @ReadsEntity class Upper extends ContainerRequestFilter:
  def filter(c: ContainerRequestContext): Unit =
    if c.hasEntity then
      val s = Streams.readText(c.entityStream, c.mediaType.orNull)
      c.entityStream = new ByteArrayInputStream(s.toUpperCase.getBytes(UTF_8))

@Provider @Bracketed class Brackets extends WriterInterceptor:
  def aroundWriteTo(c: WriterInterceptorContext): Unit =
    c.outputStream.write('[')
    c.proceed()
    c.outputStream.write(']')

@Provider @Trimmed class Trim extends ReaderInterceptor:
  def aroundReadFrom(c: ReaderInterceptorContext): Any = c.proceed() match
    case s: String => s.trim
    case other     => other

@Provider @Unused class NeverRuns extends ContainerResponseFilter:
  def filter(c: ContainerRequestContext, r: ContainerResponseContext): Unit = r.headers.add("X-Never", "ran")

/** Upper-cases what is written through it. */
final class UpperStream(inner: OutputStream) extends OutputStream:
  def write(b: Int): Unit = inner.write(Character.toUpperCase(b.toChar).toInt)
  override def close(): Unit = inner.close()

final class Loud extends WriterInterceptor:
  def aroundWriteTo(c: WriterInterceptorContext): Unit =
    c.outputStream = new UpperStream(c.outputStream)
    c.proceed()

final class Named(name: String) extends ContainerResponseFilter:
  def filter(c: ContainerRequestContext, r: ContainerResponseContext): Unit = r.headers.putSingle("X-Dynamic", name)

/** For each method whose name begins with "loud": a writer interceptor and a response filter of its own (Spec 6.5.3). */
@Provider class Loudness extends DynamicFeature:
  def configure(info: ResourceInfo, context: FeatureContext): Unit =
    if info.resourceMethod.name.startsWith("loud") then
      context.register(new Loud)
      context.register(new Named(info.resourceMethod.name))

@Path("rs2/filters") class FilterResource:
  @GET @Path("trace") def trace(@HeaderParam("X-Trace-In") in: Seq[String]): String = s"in ${in.mkString(",")}"
  @GET @Path("secret") def secret(): String = "the secret"
  @GET @Path("audited") @Audited def audited(): String = "audited"
  @GET @Path("accepted") @Audited def accepted(): Response = Response.status(202).entity("later").build()
  @POST @Path("shout") @Shout @Consumes("text/plain") def shout(body: String): String = body
  @GET @Path("bracketed") @Bracketed def bracketed(): String = "inside"
  @GET @Path("loud") def loudly(): String = "quiet words"
  @POST @Path("trimmed") @Trimmed @Consumes("text/plain") def trimmed(body: String): String = s"[$body]"

@Path("rs2/audited") @Audited class AuditedResource:
  @GET def get(): String = "every method audited"

@Path("rs2/new") class NewResource:
  @GET @Path("{x}") def get(@PathParam("x") x: String, @Context uri: UriInfo): String = s"new $x at ${uri.path}"
  @DELETE @Path("{x}") def delete(@PathParam("x") x: String): String = s"deleted $x"

// ---------------------------------------------------------------------------------------------------------------------
// Exception mappers (7.6)

@Provider class ArgumentMapper extends ExceptionMapper[IllegalArgumentException]:
  def toResponse(e: IllegalArgumentException): Response = Response.status(400).entity(s"bad argument: ${e.getMessage}").mediaType("text/plain").build()

@Provider class RuntimeMapper extends ExceptionMapper[RuntimeException]:
  def toResponse(e: RuntimeException): Response = Response.status(500).entity(s"runtime: ${e.getClass.getSimpleName}").build()

@Provider class NotFoundMapper extends ExceptionMapper[NotFoundException]:
  def toResponse(e: NotFoundException): Response = Response.status(404).entity("nothing here").mediaType("text/plain").build()

@Provider class BrokenMapper extends ExceptionMapper[ArithmeticException]:
  def toResponse(e: ArithmeticException): Response = throw new IllegalStateException("the mapper broke")

@Provider class NullMapper extends ExceptionMapper[UnsupportedOperationException]:
  def toResponse(e: UnsupportedOperationException): Response = null

@Provider class Stamp extends ContainerResponseFilter:
  def filter(c: ContainerRequestContext, r: ContainerResponseContext): Unit = r.headers.putSingle("X-Stamp", r.status.toString)

@Path("rs2/mappers") class MapperResource:
  @GET @Path("argument") def argument(): String = throw new IllegalArgumentException("no")
  @GET @Path("state") def state(): String = throw new IllegalStateException("off")
  @GET @Path("checked") def checked(): String = throw new java.io.IOException("disk")
  @GET @Path("arithmetic") def arithmetic(): String = throw new ArithmeticException("zero")
  @GET @Path("null") def nothing(): String = throw new UnsupportedOperationException("none")
  @GET @Path("entity") def entity(): String = throw new WebApplicationException(Response.status(409).entity("taken").mediaType("text/plain").build())
  @GET @Path("forbidden") def forbidden(): String = throw new ForbiddenException()
  @GET @Path("number/{n}") def number(@PathParam("n") n: Int): String = s"number $n"
  @GET @Path("later") def later(): Future[String] = Future.failed(new IllegalArgumentException("later"))

// ---------------------------------------------------------------------------------------------------------------------
// Variants, preconditions, responses and URIs (7.5, 7.7)

@Path("rs2/variants") class VariantResource:
  private val all =
    Variant.mediaTypes(MediaType.TEXT_PLAIN_TYPE, MediaType.APPLICATION_JSON_TYPE).languages(LanguageTag.parse("en"), LanguageTag.parse("de")).add().build()

  @GET def get(@Context request: Request): Response =
    request.selectVariant(all) match
      case Some(v) => Response.ok(s"${v.mediaType.fold("-")(_.render)} ${v.language.fold("-")(_.tag)}", v).build()
      case None    => Response.notAcceptable(all).build()

object DocResource:
  /** Tue, 14 Nov 2023 22:13:20 GMT. */
  final val Modified = 1700000000000L

@Path("rs2/doc") class DocResource:
  @GET def get(@Context request: Request): Response =
    request.evaluatePreconditions(DocResource.Modified, EntityTag("v1")) match
      case Some(b) => b.build()
      case None    => Response.ok("doc").tag(EntityTag("v1")).lastModified(DocResource.Modified).build()

  @PUT @Consumes("text/plain") def put(@Context request: Request, body: String): Response =
    request.evaluatePreconditions(EntityTag("v1")).fold(Response.noContent().build())(_.build())

  @DELETE @Path("gone") def deleteGone(@Context request: Request): Response =
    request.evaluatePreconditions().fold(Response.noContent().build())(_.build())

@Path("rs2/items") class ItemResource:
  @POST def create(): Response = Response.created(UriBuilder.fromPath("rs2/items/{id}").build(5)).build()
  @POST @Path("rooted") def rooted(): Response = Response.created(URI.create("/rs2/items/6")).build()
  @POST @Path("absolute") def absolute(): Response = Response.created(URI.create("http://other.example/items/7")).build()
  @POST @Path("header") def header(): Response = Response.status(201).header("Location", "rs2/items/8").build()
  @GET @Path("{id}") def get(@PathParam("id") id: Int, @Context uri: UriInfo): Response =
    Response
      .ok(s"item $id")
      .header("X-Self", uri.baseUriBuilder.path("rs2/items/{id}").queryParam("v", 1, 2).build(id))
      .cacheControl(CacheControl.parse("no-cache, max-age=60"))
      .language("de-CH")
      .build()
  @GET @Path("template") def template(): String =
    UriBuilder.fromUri("http://example.com/{a}/x").path("{b}").queryParam("q", "{c}").resolveTemplate("a", "one two").buildFromMap(Map("b" -> "b/c", "c" -> "&")).toString

// ---------------------------------------------------------------------------------------------------------------------
// Deployment problems of RS2 (9.4)

@Provider class RegistersAMapper extends DynamicFeature:
  def configure(info: ResourceInfo, context: FeatureContext): Unit = context.register(new NullMapper)
