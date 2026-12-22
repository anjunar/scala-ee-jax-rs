package com.anjunar.scalaee.rs.tests.cdi

import scala.annotation.StaticAnnotation
import scala.collection.mutable
import scala.concurrent.{ExecutionContext, Future, Promise}

import com.anjunar.scalaee.annotation.{PostConstruct, PreDestroy, Priority as CdiPriority}
import com.anjunar.scalaee.cdi.context.{Contexts, Dependent, RequestScoped}
import com.anjunar.scalaee.cdi.inject.Singleton
import com.anjunar.scalaee.cdi.interceptor.{AroundInvoke, Interceptor, InterceptorBinding, InvocationContext}
import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.container.{AsyncResponse, ContainerRequestContext, ContainerRequestFilter, ContainerResponseContext, ContainerResponseFilter, ResourceInfo, Suspended}
import com.anjunar.scalaee.rs.core.{Application, HttpHeaders, Response, SecurityContext, UriInfo}
import com.anjunar.scalaee.rs.ext.{ExceptionMapper, Provider}
import com.anjunar.scalaee.rs.sse.EventStream

// The application of RS4's CDI conformance (docs/ARCHITECTURE.md 12.3, 18.2 RS4), on RS0's experiment 3: a blog's posts
// as a @Path class that is a @Dependent bean through the stereotype, a @Singleton resource class, providers that inject
// the context types and are singletons through the stereotype, a request-scoped bean, an interceptor on a resource method,
// and a method whose Future waits for another request.

/** What happened, in order; the program prints it after each step. */
object Log:
  private val lines = mutable.ArrayBuffer.empty[String]
  def add(line: String): Unit = lines += line
  def take(): Seq[String] =
    val out = lines.toSeq
    lines.clear()
    out

/** A number per kind of object, so that the log shows which instance acted. */
object Ledger:
  private val counts = mutable.HashMap.empty[String, Int]
  def next(kind: String): Int =
    val n = counts.getOrElse(kind, 0) + 1
    counts(kind) = n
    n
  def reset(): Unit = counts.clear()

@ApplicationPath("api")
class Blog extends Application

// --- Beans

@Singleton
class Store:
  private val titles = mutable.LinkedHashMap("1" -> "First post", "2" -> "Second post")
  def title(id: String): Option[String]       = titles.get(id)
  def rename(id: String, title: String): Unit = titles(id) = title

/** A dependent object of whoever injects it: destroyed with it. */
@Dependent
class Clock:
  val number: Int = Ledger.next("Clock")
  private var ticks = 0
  def now(): Int =
    ticks += 1
    ticks
  @PreDestroy def destroyed(): Unit = Log.add(s"Clock#$number destroyed")

/** The request's own bean, made on first use and destroyed with the request context. Its client proxy implements this
  * trait.
  */
trait Work:
  def owner: String

@RequestScoped
class RequestWork(headers: HttpHeaders) extends Work:
  val owner: String                 = headers.getHeaderString("x-request").getOrElse("?")
  @PostConstruct def made(): Unit   = Log.add(s"Work of $owner made")
  @PreDestroy def destroyed(): Unit = Log.add(s"Work of $owner destroyed")

// --- An interceptor on a resource method

@InterceptorBinding final class Audited extends StaticAnnotation

@Interceptor @Audited @CdiPriority(Interceptor.Priority.Application)
class AuditInterceptor(work: Work):
  @AroundInvoke def around(ctx: InvocationContext): Any =
    Log.add(s"interceptor: ${ctx.member.fold("-")(_.name)}(${ctx.parameters.mkString(", ")}), work of ${work.owner}")
    ctx.proceed()

// --- Resources

/** What B's future waits for: completed by A's request. */
object Gate:
  private var promise: Promise[String] = Promise()
  def reset(): Unit          = promise = Promise()
  def future: Future[String] = promise.future
  def open(value: String): Unit =
    val _ = promise.success(value)

final class NotFound(val id: String) extends RuntimeException(s"no post $id")

/** Not final, with a public constructor: an interceptor binding on a method makes its bean an intercepted subclass. */
@Path("posts")
class BlogPosts(store: Store, clock: Clock, work: Work):
  val number: Int = Ledger.next("BlogPosts")

  @PostConstruct def created(): Unit = Log.add(s"BlogPosts#$number created with Clock#${clock.number}")
  @PreDestroy def destroyed(): Unit  = Log.add(s"BlogPosts#$number destroyed")

  @GET @Path("{id}")
  def read(@PathParam("id") id: String): String =
    Log.add(s"read($id) on BlogPosts#$number, tick ${clock.now()}, work of ${work.owner}")
    store.title(id).getOrElse(throw new NotFound(id))

  @PUT @Path("{id}") @Audited
  def rename(@PathParam("id") id: String, @QueryParam("title") title: String): String =
    Log.add(s"rename($id, $title) on BlogPosts#$number")
    store.rename(id, title)
    s"post $id is called $title"

  /** Waits for the gate; the callback runs inside the contexts of the request that registered it (12.3, XR-RS2). */
  @GET @Path("slow")
  def slow(): Future[String] =
    Log.add(s"slow() of ${work.owner} waits for the gate")
    val snapshot = Contexts.snapshot()
    Gate.future.map(v => snapshot.run(s"$v; the callback saw the work of ${work.owner}"))(using ExecutionContext.parasitic)

  /** The same with CDI's capturing execution context, made in the request: every callback on it runs in the snapshot
    * taken when it was made (CDI draft 0.40, XR-RS2).
    */
  @GET @Path("slow-captured")
  def slowCaptured(): Future[String] =
    Log.add(s"slowCaptured() of ${work.owner} waits for the gate")
    Gate.future.map(v => s"$v; the callback saw the work of ${work.owner}")(using Contexts.capturing(ExecutionContext.parasitic))

  /** Suspends and is never answered: the client goes away (XR-RS1 point 10), the connection callback hears it, and the
    * instance is released (stage 11).
    */
  @GET @Path("held")
  def held(@Suspended response: AsyncResponse): Unit =
    Log.add(s"held() of ${work.owner} suspends on BlogPosts#$number")
    response.registerDisconnect(r => Log.add(s"onDisconnect of ${work.owner}, done=${r.isDone}"))
    response.register(failure => Log.add(s"onComplete ${failure.fold("without a failure")(_.getClass.getSimpleName)}"))

  @POST @Path("gate")
  def open(): String =
    Log.add(s"open() of ${work.owner} opens the gate")
    Gate.open(s"opened by ${work.owner}")
    "opened"

/** The stack plan's A-RS8: a service declared on a trait, its path and its method, for the server and for a client. */
@Path("shelf") trait ShelfApi:
  @GET @Path("{id}") def title(@PathParam("id") id: String): String

/** The server's side, without an annotation of its own: a dependent bean through the trait's @Path, its method called
  * through CDI's invoker.
  */
class Shelf(store: Store, clock: Clock) extends ShelfApi:
  val number: Int = Ledger.next("Shelf")

  @PostConstruct def created(): Unit = Log.add(s"Shelf#$number created with Clock#${clock.number}")
  @PreDestroy def destroyed(): Unit  = Log.add(s"Shelf#$number destroyed")

  def title(id: String): String =
    Log.add(s"title($id) on Shelf#$number, tick ${clock.now()}")
    store.title(id).getOrElse("none")

/** A resource class that declares its scope: one instance for every request. */
@Singleton @Path("stats")
class Stats(clock: Clock):
  val number: Int   = Ledger.next("Stats")
  private var calls = 0
  @PostConstruct def created(): Unit = Log.add(s"Stats#$number created with Clock#${clock.number}")
  @PreDestroy def destroyed(): Unit  = Log.add(s"Stats#$number destroyed")
  @GET def count(): String =
    calls += 1
    s"Stats#$number answered $calls times"

// --- Providers: singletons through the stereotype, with the context types injected

/** The path comes from the request's UriInfo, through the singleton's client proxy. */
@Provider
final class NotFoundMapper(uri: UriInfo) extends ExceptionMapper[NotFound]:
  def toResponse(exception: NotFound): Response =
    Log.add(s"mapper: no post ${exception.id} at ${uri.path}")
    Response.status(404).entity(s"no post ${exception.id}").build()

@Provider @CdiPriority(1000)
final class RequestLog(uri: UriInfo, headers: HttpHeaders, security: SecurityContext, resource: ResourceInfo) extends ContainerRequestFilter, ContainerResponseFilter:
  val number: Int = Ledger.next("RequestLog")
  def filter(context: ContainerRequestContext): Unit =
    Log.add(s"request filter RequestLog#$number: ${uri.path}, X-Request ${headers.getHeaderString("x-request").getOrElse("-")}, secure ${security.isSecure}")
    if context.getHeaderString("x-block").isDefined then
      Log.add("request filter aborts with 403")
      context.abortWith(Response.status(403).build())
  def filter(context: ContainerRequestContext, response: ContainerResponseContext): Unit =
    val matched = try resource.resource.name catch case scala.util.control.NonFatal(_) => "nothing matched"
    Log.add(s"response filter: ${response.status} for ${uri.path}, $matched")

/** A stream of events of a resource that is a bean (since 1.2, 8.6): it, and the request's own beans, last as long as the
  * stream.
  */
@Path("ticks")
class Ticks(work: Work):
  @PreDestroy def destroyed(): Unit = Log.add("Ticks destroyed")

  @GET
  def ticks(): EventStream[String] = EventStream { sink =>
    sink.send(s"for ${work.owner}")
    () => Log.add(s"the stream is closed, work of ${work.owner}")
  }
