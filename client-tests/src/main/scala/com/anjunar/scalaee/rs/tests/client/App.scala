package com.anjunar.scalaee.rs.tests.client

import scala.collection.mutable
import scala.concurrent.{ExecutionContext, Future}

import com.anjunar.scalaee.json.*
import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.client.*
import com.anjunar.scalaee.rs.core.Response
import com.anjunar.scalaee.rs.ext.*
import com.anjunar.scalaee.rs.sse.EventStream

// The application of the client's conformance program: an entity, the traits a frontend writes (docs/ARCHITECTURE.md
// 11.3), and the providers of its scenarios. Ported from RS0's experiment 8.

/** No annotation: described because a client trait's signature reaches it. */
final class BlogPost(var id: String = "", var title: String = "", var tags: Vector[String] = Vector.empty, var version: Int = 0)

// `@RestClient` without a target (11.7): this program makes each proxy on a target of its own, `client.target(…).proxy[T]`.
@RestClient @Path("/service/posts")
trait BlogPostApi:
  @GET @Path("/{id}") @Produces("application/json")
  def read(@PathParam id: String): Future[BlogPost]

  @GET @Produces("application/json")
  def list(@QueryParam limit: Int, @QueryParam tag: Option[String]): Future[Seq[BlogPost]]

  @PUT @Path("/{id}") @Consumes("application/json") @Produces("application/json")
  def update(@PathParam id: String, post: BlogPost): Future[BlogPost]

  @DELETE @Path("/{id}")
  def delete(@PathParam id: String): Future[Unit]

  @GET @Path("/{id}") @Produces("application/json")
  def find(@PathParam id: String): Future[Option[BlogPost]]

  @GET @Path("/{id}")
  def raw(@PathParam id: String): Future[Response]

@RestClient @Path("/service")
trait EchoApi:
  @POST @Path("/echo") @Consumes("text/plain") @Produces("application/json")
  def echo(@HeaderParam("X-Token") token: String, @QueryParam q: Seq[String], body: String): Future[Json]

  @GET @Path("/slow") @Produces("text/plain")
  def slow(@QueryParam ms: Int, cancel: Cancellation): Future[String]

  @POST @Path("/echo") @Produces("application/json")
  def form(@FormParam name: String, @FormParam("tag") tags: Seq[String], @FormParam note: Option[String]): Future[Json]

  @POST @Path("/echo") @Consumes("text/plain;charset=UTF-8, application/json") @Produces("application/json, text/plain")
  def listed(body: String): Future[Json]

  @POST @Path("/echo") @Consumes("text/plain") @Produces("application/json")
  def matrix(@MatrixParam color: String, @MatrixParam size: Seq[String], body: String): Future[Json]

/** A final `/` as declared (since 1.1, F-C4-16): a proxy sends the path as Jakarta's `UriBuilder.path` joins it,
  * the class's and the method's, so a final `/` of the method's path, or of the class's where the method has none,
  * stays, and empty segments go.
  */
@RestClient @Path("/service/paths")
trait SlashApi:
  @GET @Path("{user}/casts/") @Produces("application/json")
  def casts(@PathParam user: String): Future[Json]

  @GET @Path("{user}/casts") @Produces("application/json")
  def plain(@PathParam user: String): Future[Json]

  @GET @Path("/") @Produces("application/json")
  def slash(): Future[Json]

  @GET @Produces("application/json")
  def none(): Future[Json]

  @GET @Path("//{user}//casts//") @Produces("application/json")
  def doubled(@PathParam user: String): Future[Json]

  @GET @Path("{user}/casts/") @Produces("application/json")
  def matrix(@PathParam user: String, @MatrixParam page: Int, @QueryParam limit: Int): Future[Json]

/** The class's final `/`, where the method names no path. */
@RestClient @Path("/service/paths/root/")
trait SlashRootApi:
  @GET @Produces("application/json")
  def root(): Future[Json]

  @GET @Path("{user}") @Produces("application/json")
  def user(@PathParam user: String): Future[Json]

/** The same as deferred calls, a trait without `Future`. */
@Path("service/paths")
trait SlashService:
  @GET @Path("{user}/casts/") @Produces("application/json")
  def casts(@PathParam user: String): Json

/** A cookie on a trait (11.3): one `Cookie` header where the program may set it; a problem in a browser. */
@RestClient @Path("/service")
trait CookieApi:
  @GET @Path("/echo") @Produces("application/json")
  def echo(@CookieParam session: String, @CookieParam theme: Option[String]): Future[Json]

/** Every problem of 11.3 that does not depend on the platform. */
@RestClient @Path("/service/wrong")
trait WrongApi:
  def nothing(): Future[String]
  @GET @POST def both(): Future[String]
  @GET @Path("/{id}") def variable(): Future[String]
  @GET def parameter(@PathParam id: String): Future[String]
  @POST def entities(a: String, b: String): Future[Unit]
  @GET def unconvertible(@QueryParam post: BlogPost): Future[String]
  @GET @Produces("application/xml") def unreadable(): Future[BlogPost]
  @POST def formAndEntity(@FormParam name: String, body: String): Future[Unit]
  @GET def bean(@BeanParam post: BlogPost): Future[String]
  @GET def context(@com.anjunar.scalaee.rs.core.Context uri: com.anjunar.scalaee.rs.core.UriInfo): Future[String]
  @GET def suspended(@com.anjunar.scalaee.rs.container.Suspended response: com.anjunar.scalaee.rs.container.AsyncResponse): Future[Unit]

/** A result that is not a `Future`: where the platform can wait. */
@RestClient @Path("/service/posts")
trait SyncApi:
  @GET @Path("/{id}") @Produces("application/json")
  def read(@PathParam id: String): BlogPost

/** A trait without `@RestClient`. */
trait PlainApi:
  @GET @Path("/service/posts/1") def read(): Future[String]

object Events:
  private val log              = mutable.ArrayBuffer.empty[String]
  def add(event: String): Unit = synchronized(log += event)
  def take(): Seq[String] = synchronized {
    val out = log.toVector
    log.clear()
    out
  }

// --- The filters of the chain scenario: one that waits between two that do not.

final class First extends ClientRequestFilter:
  def filter(context: ClientRequestContext): Unit =
    Events.add("first")
    context.setHeader("X-A", "a")

final class Abort extends ClientRequestFilter:
  def filter(context: ClientRequestContext): Unit =
    if context.header("X-Abort").isDefined then
      Events.add("abort")
      context.abortWith(Response.status(401).entity("""{"title":"aborted"}""").mediaType("application/problem+json").build())

final class Token(source: () => Future[String]) extends AsyncClientRequestFilter:
  def filter(context: ClientRequestContext): Future[Unit] =
    Events.add(s"token asked, sees X-A ${context.header("X-A").getOrElse("-")}")
    source().map { token =>
      Events.add("token here")
      context.setHeader("Authorization", "Bearer " + token)
    }(using ExecutionContext.parasitic)

final class Last extends ClientRequestFilter:
  def filter(context: ClientRequestContext): Unit =
    Events.add(s"last sees ${context.header("Authorization").getOrElse("-")}")
    context.setHeader("X-C", "c")

final class Seen extends ClientResponseFilter:
  def filter(request: ClientRequestContext, response: ClientResponseContext): Unit = Events.add(s"response ${response.status}")

final class SetCookie extends ClientRequestFilter:
  def filter(context: ClientRequestContext): Unit = context.setHeader("Cookie", "session=abc")

// --- The interceptors of the chain scenarios: one that waits and one that does not.

/** Whether the writer has written to the client's stream over memory. */
private def written(out: java.io.OutputStream): Boolean = out match
  case b: java.io.ByteArrayOutputStream => b.size > 0
  case _                                => false

final class Stamp(waitFor: () => Future[Unit]) extends AsyncWriterInterceptor:
  def aroundWriteTo(context: AsyncWriterInterceptorContext): Future[Unit] =
    Events.add("stamp before")
    waitFor().flatMap { _ =>
      context.headers.add("X-Stamp", "stamped")
      context.proceed().map(_ => Events.add(s"stamp after, body written ${written(context.outputStream)}"))(using ExecutionContext.parasitic)
    }(using ExecutionContext.parasitic)

final class Wrap extends WriterInterceptor:
  def aroundWriteTo(context: WriterInterceptorContext): Unit =
    Events.add("wrap before")
    context.proceed()
    Events.add(s"wrap after, body written ${written(context.outputStream)}")

// --- What 1.1 adds to proxies (A-RS3): parameters through the client's converters, and wider containers.

/** An enum: its case is sent by name, without a converter. */
enum Shade:
  case Light, Dark

/** A type of the program's own, sent through the converter it registers. */
final class Slug(val value: String)

object SlugConverters extends ParamConverterProvider:
  private val slug = summon[com.anjunar.scalaee.reflection.TypeToken[Slug]].tpe.classSymbol

  def getConverter(tpe: com.anjunar.scalaee.reflection.Type, annotations: Seq[com.anjunar.scalaee.reflection.Annotation]): Option[ParamConverter[?]] =
    if tpe.classSymbol == slug then
      Some(new ParamConverter[Slug]:
        def fromString(value: String): Slug = new Slug(value.stripPrefix("slug-"))
        def toString(value: Slug): String   = "slug-" + value.value
      )
    else None

@RestClient @Path("/service")
trait TypedApi:
  @GET @Path("/echo") @Produces("application/json")
  def typed(
      @QueryParam day: java.time.LocalDate,
      @QueryParam at: Option[java.time.Instant],
      @QueryParam slug: Slug,
      @QueryParam("slug") more: List[Slug],
      @QueryParam shade: Shade,
      @QueryParam ratio: Double,
      @QueryParam letter: Char,
      @QueryParam amount: BigDecimal,
      @QueryParam note: java.util.Optional[String],
      @QueryParam ids: java.util.List[Int],
      @HeaderParam("X-Shades") shades: Set[Shade]
  ): Future[Json]

// --- Bean parameters in a call (since 1.1, the stack plan's A-RS9): the server's binding, read back from the bean.

/** Two query parameters by the constructor, a header by a member. */
final class Paging(@QueryParam val page: Int, @QueryParam("size") val limit: Option[Int]):
  @HeaderParam("X-Sort") var sort: String = "date"

/** A path variable, matrix parameters and a nested bean. */
final class Filter(@PathParam val kind: String, @MatrixParam val color: Seq[String], @BeanParam val paging: Paging)

/** Form parameters. */
final class Signup(@FormParam val name: String, @FormParam("tag") val tags: Seq[String])

@RestClient @Path("/service")
trait BeanApi:
  @POST @Path("/{kind}") @Consumes("text/plain") @Produces("application/json")
  def search(@BeanParam filter: Filter, body: String): Future[Json]

  @POST @Path("/echo") @Produces("application/json")
  def signup(@BeanParam signup: Signup, @FormParam note: Option[String]): Future[Json]

/** A constructor's parameter that is no val: the server binds it, the client cannot read it. */
final class Unreadable(@QueryParam page: Int):
  override def toString: String = s"page $page"

final class WithContext(@QueryParam val page: Int, @com.anjunar.scalaee.rs.core.Context val uri: com.anjunar.scalaee.rs.core.UriInfo)
final class Unannotated(@QueryParam val page: Int, val size: Int)
final class Loop(@QueryParam val page: Int, @BeanParam val again: Loop)
final class Keyed(@PathParam val id: String)

/** Bean parameters a client cannot send. */
@RestClient @Path("/service/wrong")
trait WrongBeanApi:
  @GET def unreadable(@BeanParam bean: Unreadable): Future[String]
  @GET def context(@BeanParam bean: WithContext): Future[String]
  @GET def unannotated(@BeanParam bean: Unannotated): Future[String]
  @GET def loop(@BeanParam bean: Loop): Future[String]
  @GET @Path("/{id}") def twice(@BeanParam bean: Keyed, @PathParam id: String): Future[String]

// --- Deferred calls (since 1.1, the stack plan's A-RS10): a service's trait as its server implements it, with @Path,
// without @RestClient and without Future, called where nothing waits.

@Path("/service/posts")
trait PostService:
  @GET @Path("/{id}") @Produces("application/json")
  def read(@PathParam id: String): BlogPost

  @GET @Produces("application/json")
  def list(@QueryParam limit: Int, @QueryParam tag: Option[String]): Seq[BlogPost]

  @GET @Path("/{id}")
  def raw(@PathParam id: String): Response

  @DELETE @Path("/{id}")
  def delete(@PathParam id: String): Unit

  /** A method whose result is a `Future` itself: its deferred call gives that `Future`. */
  @GET @Path("/{id}") @Produces("application/json")
  def later(@PathParam id: String): Future[BlogPost]

  /** Not a call of the service. */
  def describe(id: String): String = s"post $id"

@Path("/service")
trait SlowService:
  @GET @Path("/slow") @Produces("text/plain")
  def slow(@QueryParam ms: Int): String

  @GET @Path("/echo") @Produces("application/json")
  def find(@QueryParam q: String): Json

  @GET @Path("/echo") @Produces("application/json")
  def find(@QueryParam n: Int): Json

/** A service's trait with a problem: its calls are refused as a proxy is. */
@Path("/service")
trait WrongService:
  @GET @Path("/echo") def where(@com.anjunar.scalaee.rs.core.Context uri: com.anjunar.scalaee.rs.core.UriInfo): String

/** A body read as it arrives, where the engine streams (A-RS3). */
@RestClient @Path("/service")
trait StreamApi:
  @GET @Path("/drip") @Produces("text/plain")
  def drip(@QueryParam parts: Int, @QueryParam ms: Int): Future[java.io.InputStream]

/** Streams of events (since 1.2, 11.8), in one contract with a call. */
@Path("/service") @Produces("application/json")
trait EventApi:
  @GET @Path("/events")
  def posts(@QueryParam until: Int, @QueryParam cut: Int): EventStream[BlogPost]

  @GET @Path("/events")
  def texts(@QueryParam until: Int, @QueryParam text: Int, @QueryParam cut: Int, @HeaderParam("X-Token") token: String): EventStream[String]

  @GET @Path("/events")
  def silent(@QueryParam silent: Int, @QueryParam text: Int, @QueryParam silence: Int): EventStream[String]

  @GET @Path("/status/{status}")
  def refused(@PathParam status: Int): EventStream[String]

  @GET @Path("/posts/{id}")
  def read(@PathParam id: String): BlogPost
