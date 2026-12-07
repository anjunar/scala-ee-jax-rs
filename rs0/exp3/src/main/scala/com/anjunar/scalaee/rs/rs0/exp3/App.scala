package com.anjunar.scalaee.rs.rs0.exp3

import scala.annotation.StaticAnnotation
import scala.collection.mutable
import scala.concurrent.{ExecutionContext, Future, Promise}

import com.anjunar.scalaee.annotation.{PostConstruct, PreDestroy, Priority as CdiPriority}
import com.anjunar.scalaee.cdi.context.{Contexts, Dependent, RequestScoped}
import com.anjunar.scalaee.cdi.inject.Singleton
import com.anjunar.scalaee.cdi.interceptor.{AroundInvoke, Interceptor, InterceptorBinding, InvocationContext}
import com.anjunar.scalaee.json.Json
import com.anjunar.scalaee.rs.rs0.api.*
import com.anjunar.scalaee.rs.rs0.server.*

// The application of experiment 3: a blog's posts as a @Path class that is a @Dependent bean through the stereotype,
// a @Singleton resource class, providers that inject the context types and a request-scoped bean, an interceptor on a
// resource method, and a method whose Future waits for another request.

// --- Beans

@Singleton
class Store:
  private val titles = mutable.LinkedHashMap("1" -> "First post", "2" -> "Second post")
  def title(id: String): Option[String]      = titles.get(id)
  def rename(id: String, title: String): Unit = titles(id) = title

/** A dependent object of whoever injects it: destroyed with it. */
@Dependent
class Clock:
  val number: Int = Ledger.next("Clock")
  private var ticks = 0
  def now(): Int =
    ticks += 1
    ticks
  @PreDestroy def destroyed(): Unit = Trace.event(s"Clock#$number destroyed")

/** The request bean the trace reads (`[A]`): made on first use in a request context, owned by the request whose headers
  * it read, destroyed with the context. Its client proxy implements this trait.
  */
trait Work:
  def owner: String

@RequestScoped
class RequestWork(headers: HttpHeaders) extends Work:
  val owner: String = headers.header("X-Request").getOrElse("?")
  @PostConstruct def made(): Unit       = Ledger.made += owner
  @PreDestroy def destroyed(): Unit     = Ledger.destroyed += owner

// --- An interceptor on a resource method

@InterceptorBinding final class Audited extends StaticAnnotation

@Interceptor @Audited @CdiPriority(Interceptor.Priority.Application)
class AuditInterceptor(work: Work):
  @AroundInvoke def around(ctx: InvocationContext): Any =
    Trace.event(s"interceptor Audit: ${ctx.member.fold("-")(_.name)}(${ctx.parameters.mkString(", ")}), work of ${work.owner}")
    ctx.proceed()

// --- Resources

/** What B's future waits for: completed by A's request. */
object Gate:
  private var promise: Promise[String] = Promise()
  def reset(): Unit          = promise = Promise()
  def future: Future[String] = promise.future
  def open(value: String): Unit =
    val _ = promise.success(value)

/** Not final, with a public constructor: an interceptor binding on a method makes its bean an intercepted subclass. */
@Path("/posts")
class BlogPosts(store: Store, clock: Clock, work: Work):
  val number: Int   = Ledger.next("BlogPosts")
  private var owner = "-"

  @PostConstruct def created(): Unit =
    owner = Trace.seen
    Trace.event(s"resource instance BlogPosts#$number created with Clock#${clock.number}")

  @PreDestroy def destroyed(): Unit = Trace.line(owner, s"resource instance BlogPosts#$number destroyed")

  @GET @Path("{id}")
  def read(@PathParam("id") id: String): String =
    Trace.event(s"resource method read($id) on BlogPosts#$number, tick ${clock.now()}, work of ${work.owner}")
    store.title(id).getOrElse(throw new NotFound(id))

  @PUT @Path("{id}") @Audited
  def rename(@PathParam("id") id: String, @QueryParam("title") title: String): String =
    Trace.event(s"resource method rename($id, $title) on BlogPosts#$number")
    store.rename(id, title)
    s"post $id is called $title"

  /** Waits for the gate. `how` chooses where the callback of the future runs; `who` is the request whose code it is. */
  @GET @Path("slow/{how}")
  def slow(@PathParam("how") how: String, @HeaderParam("X-Request") who: String): Future[String] =
    Trace.line(who, s"resource method slow($how) waits for the gate")
    def callback(value: String): String =
      val seen = Trace.seen
      Trace.line(who, s"the callback ($how) runs")
      s"$value; the callback saw $seen"
    how match
      case "parasitic"   => Gate.future.map(callback)(using ExecutionContext.parasitic)
      case "propagating" => Gate.future.map(callback)(using Contexts.propagating(ExecutionContext.parasitic))
      case "floor"       => Gate.future.map(callback)(using Contexts.propagating(Floor.executionContext))
      case _ =>
        val snapshot = Contexts.snapshot()
        Gate.future.map(v => snapshot.run(callback(v)))(using ExecutionContext.parasitic)

  @POST @Path("gate")
  def open(@HeaderParam("X-Request") who: String): String =
    Trace.line(who, "resource method open() opens the gate")
    Gate.open(s"opened by $who")
    Trace.line(who, "the gate is open")
    "opened"

/** A resource class that declares its scope: one instance for every request. */
@Singleton @Path("/stats")
class Stats(clock: Clock):
  val number: Int   = Ledger.next("Stats")
  private var calls = 0
  @PostConstruct def created(): Unit = Trace.event(s"resource instance Stats#$number created with Clock#${clock.number}")
  @PreDestroy def destroyed(): Unit  = Trace.event(s"resource instance Stats#$number destroyed")
  @GET def count(): String =
    calls += 1
    s"Stats#$number answered $calls times"

// --- Providers: singletons through the stereotype, with the context types injected

final class NotFound(val id: String) extends RuntimeException(s"no post $id")

/** The problem's `instance` comes from the request's UriInfo, through the singleton's client proxy. */
@Provider
final class NotFoundProblems(uri: UriInfo) extends ExceptionMapper[NotFound]:
  def toResponse(exception: NotFound): Result =
    Trace.event(s"mapper NotFoundProblems: instance ${uri.path}")
    Result.of(404, Json.Obj("title" -> Json.Str("not found"), "detail" -> Json.Str(s"no post ${exception.id}"), "instance" -> Json.Str(uri.path)): Json)

/** `who` from the server's context, which the filter is given; the path and the header through the client proxies. */
@Provider @Priority(1000)
final class RequestLog(uri: UriInfo, headers: HttpHeaders) extends ContainerRequestFilter, ContainerResponseFilter:
  def filter(context: RequestContext): Unit =
    val who = context.header("X-Request").getOrElse("?")
    Trace.line(who, s"request filter: ${uri.path}, X-Request ${headers.header("X-Request").getOrElse("-")}")
    if context.header("X-Block").isDefined then
      Trace.line(who, "request filter aborts with 403")
      context.abortWith(Result.status(403))
  def filter(context: RequestContext, response: ResponseContext): Unit =
    val who = context.header("X-Request").getOrElse("?")
    Trace.line(who, s"response filter: ${response.status} for ${uri.path}")
