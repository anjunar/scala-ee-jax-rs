package com.anjunar.scalaee.rs.tests.servlet

import java.io.{InputStream, OutputStream}
import java.nio.charset.StandardCharsets.UTF_8

import scala.annotation.StaticAnnotation
import scala.concurrent.{Future, Promise}
import scala.concurrent.duration.*

import com.anjunar.scalaee.reflection.annotation.reflect
import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.container.*
import com.anjunar.scalaee.rs.core.*
import com.anjunar.scalaee.rs.ext.*
import com.anjunar.scalaee.rs.sse.{EventSink, EventStream, SseEvent}

// RS4's conformance resources through the servlet adapter (docs/ARCHITECTURE.md 9.5, 12.2; docs/rs4/report.md): what
// the floor has a say in, sent over sockets by servlet-tests/probe.mjs to a server that SeBootstrap starts. Each answers
// in plain text, so that the log shows what the adapter gave the runtime: the path as sent, the query, the headers, the
// base URI, the body, the security context; and how the runtime's answers reach the client: whole, streamed, after a
// wait, after a timeout, failed after the commit.

@Path("echo")
class Echo:
  @GET @Path("{v}") @Produces("text/plain")
  def path(@PathParam("v") v: String, @Context uri: UriInfo): String =
    s"v=[$v] path=${uri.getPath(false)} base=${uri.baseUri}"

  @GET @Produces("text/plain")
  def query(@QueryParam("q") q: Option[String], @HeaderParam("X-Two") two: Seq[String], @HeaderParam("Accept-Language") lang: Option[String]): String =
    s"q=${q.getOrElse("-")} x-two=${two.mkString("|")} language=${lang.getOrElse("-")}"

  @POST @Consumes("text/plain") @Produces("text/plain")
  def post(body: String): String = s"got ${body.length} characters: ${body.take(40)}"

/** An application's principal of both APIs, which the adapter passes through unchanged (XR-RS1 point 1, RS6). */
final class AppUser(val name: String, val id: Int) extends com.anjunar.scalaee.servlet.UserPrincipal, UserPrincipal

@Path("security")
class Security:
  @GET @Produces("text/plain")
  def get(@Context security: SecurityContext): String =
    val principal = security.userPrincipal.fold("-") {
      case a: AppUser => s"the application's, id ${a.id}"
      case _          => "the adapter's"
    }
    s"secure=${security.isSecure} scheme=${security.authenticationScheme.getOrElse("-")} user=${security.userPrincipal.map(_.name).getOrElse("-")} admin=${security.isUserInRole("admin")} principal=$principal"

/** Results that wait for the platform's timer: a `Future`, and an `AsyncResponse` resumed later or left to time out. */
@Path("wait")
class Wait:
  @GET @Path("future/{ms}") @Produces("text/plain")
  def future(@PathParam("ms") ms: Int): Future[String] =
    if ms == 0 then Future.successful("waited 0")
    else
      val p = Promise[String]()
      Host.after(ms)(p.success(s"waited $ms"))
      p.future

  @GET @Path("suspended/{ms}") @Produces("text/plain")
  def suspended(@PathParam("ms") ms: Int, @Suspended response: AsyncResponse): Unit =
    Host.after(ms)(response.resume(s"resumed after $ms"))

  @GET @Path("timeout/{ms}") @Produces("text/plain")
  def timeout(@PathParam("ms") ms: Int, @Suspended response: AsyncResponse): Unit =
    val _ = response.setTimeout(ms.millis)

  @GET @Path("handled/{ms}") @Produces("text/plain")
  def handled(@PathParam("ms") ms: Int, @Suspended response: AsyncResponse): Unit =
    response.setTimeoutHandler(r => { val _ = r.resume(s"the handler answered after $ms") })
    val _ = response.setTimeout(ms.millis)

  /** Waits for nothing; the client goes away (servletCheck closes its side), and the connection callback hears it. */
  @GET @Path("disconnect") @Produces("text/plain")
  def disconnect(@Suspended response: AsyncResponse): Unit =
    response.registerDisconnect(r => Gone.note(s"onDisconnect, done=${r.isDone}"))
    response.register(failure => Gone.note(s"onComplete ${failure.fold("without a failure")(_.getClass.getSimpleName)}"))
    val _ = response.setTimeout(5.seconds)

  /** What the request before heard, after a moment. */
  @GET @Path("gone") @Produces("text/plain")
  def gone(): Future[String] =
    val p = Promise[String]()
    Host.after(200)(p.success(Gone.take()))
    p.future

  @GET @Path("failed/{ms}") @Produces("text/plain")
  def failed(@PathParam("ms") ms: Int): Future[String] =
    val p = Promise[String]()
    Host.after(ms)(p.failure(new NotFoundException(s"nothing after $ms")))
    p.future

/** What the connection callbacks heard. */
object Gone:
  private val heard = scala.collection.mutable.ArrayBuffer.empty[String]
  def note(s: String): Unit = synchronized { heard += s }
  def take(): String = synchronized:
    val s = if heard.isEmpty then "nothing" else heard.mkString("; ")
    heard.clear()
    s

/** Bodies that outgrow the runtime's buffer go through the adapter's `open`; one fails after the commit. */
@Path("streams")
class Streams:
  private def write(out: OutputStream, text: String): Unit = out.write(text.getBytes(UTF_8))

  @GET @Path("small") @Produces("text/plain")
  def small(): StreamingOutput = out => write(out, "small")

  @GET @Path("large") @Produces("text/plain")
  def large(): StreamingOutput = out => for i <- 1 to 4096 do write(out, f"line $i%05d of a body larger than the buffer\n")

  @GET @Path("fails-early") @Produces("text/plain")
  def failsEarly(): StreamingOutput = out =>
    write(out, "x")
    throw new IllegalStateException("failed before the commit")

  @GET @Path("fails-late") @Produces("text/plain")
  def failsLate(): StreamingOutput = out =>
    for i <- 1 to 4096 do write(out, f"line $i%05d before the failure\n")
    throw new IllegalStateException("failed after the commit")

/** As `fails-late`, in a later turn: the response is cut there too (XR-RS1 point 8). */
@Path("streams-later")
class StreamsLater:
  @GET @Produces("text/plain")
  def get(): Future[StreamingOutput] =
    val p = Promise[StreamingOutput]()
    Host.after(30)(p.success(out =>
      for i <- 1 to 4096 do out.write(f"line $i%05d before the late failure\n".getBytes(UTF_8))
      throw new IllegalStateException("failed after the commit, in a later turn")
    ))
    p.future

/** Streams of events (since 1.2, docs/ARCHITECTURE.md 8.6), whose events the platform's timer sends one at a time. */
@Path("events")
class EventStreams:
  /** `n` events, `ms` apart; then `after` the last: the end, a failure, or nothing more. */
  private def ticks(n: Int, ms: Int)(after: EventSink[String] => Unit): EventStream[String] = EventStream { sink =>
    def tick(i: Int): Unit =
      Host.after(ms) {
        if !sink.isClosed then
          sink.sendEvent(SseEvent(s"tick $i", Some(i.toString)))
          if i < n then tick(i + 1) else after(sink)
      }
    tick(1)
    () => Gone.note(s"closed the stream of $n")
  }

  @GET @Path("ending/{n}/{ms}")
  def ending(@PathParam("n") n: Int, @PathParam("ms") ms: Int): EventStream[String] = ticks(n, ms)(_.end())

  @GET @Path("failing/{n}/{ms}")
  def failing(@PathParam("n") n: Int, @PathParam("ms") ms: Int): EventStream[String] =
    ticks(n, ms)(sink => Host.after(ms)(sink.fail(new IllegalStateException("the source failed"))))

  @GET @Path("open/{n}/{ms}")
  def open(@PathParam("n") n: Int, @PathParam("ms") ms: Int): EventStream[String] = ticks(n, ms)(_ => ())

  /** As much as is asked for, at once, more than a connection's buffers hold. */
  @GET @Path("flood/{n}")
  def flood(@PathParam("n") n: Int): EventStream[String] = EventStream { sink =>
    val text = "x" * 65536
    def more(i: Int): Unit =
      Host.after(1) {
        if !sink.isClosed && i < n then
          sink.send(text)
          more(i + 1)
      }
    more(0)
    () => Gone.note("closed the flood")
  }

/** An upload read as the client sends it: only where a request may block (8.5), so only on the JVM's rows. */
@Path("upload")
class Upload:
  @POST @Produces("text/plain")
  def upload(in: InputStream): String =
    val buffer = new Array[Byte](4096)
    var total  = 0L
    var n      = in.read(buffer)
    while n >= 0 do
      total += n
      n = in.read(buffer)
    s"read $total bytes from the stream"

/** The one global filter, as in 15.2's request. */
@Provider
class NoSniff extends ContainerResponseFilter:
  def filter(request: ContainerRequestContext, response: ContainerResponseContext): Unit =
    response.headers.add("X-Content-Type-Options", "nosniff")

/** Servlet's parser review, F-4 (RS7, docs/rs7/report.md 4): Main puts a container filter on `/api/admin/` and below that answers
  * 403 in front of these. Every spelling the container takes for the admin path stops at the filter; what reaches this
  * layer is matched by its own canonical path, which must not be the admin's.
  */
@Path("admin")
class Admin:
  @GET @Path("users") @Produces("text/plain")
  def users(): String = "the admin's users"

/** A segment before `users` that is not `admin`, as this layer reads it, such as `admin;x` from `admin%3Bx`. */
@Path("{name}/users")
class Named:
  @GET @Produces("text/plain")
  def users(@PathParam("name") name: String, @Context uri: UriInfo): String =
    s"name=[$name] path=${uri.getPath(false)} absolute=${uri.absolutePath}"

// F-ORS-1 (the ORM's scala-ee-orm-rs, 1.1): behind the REST servlet a request's properties are the servlet request's
// attributes (Spec 6.2, `ContainerRequestContext.getProperty`). Main puts a servlet filter on `/api/properties` that sets
// two attributes before the chain and notes the attributes it sees after it, and a request attribute listener that notes
// every change of an attribute named `t.…`: `+` added, `~` replaced, `-` removed. The REST filter and the writer
// interceptor read and change them as properties; `/api/heard` answers what the previous request noted.

@reflect @NameBinding final class Attributed extends StaticAnnotation

/** What the listener and the servlet filter noted. */
object Noted:
  private val notes = scala.collection.mutable.ArrayBuffer.empty[String]
  def note(s: String): Unit = synchronized { notes += s }
  def take(): String = synchronized:
    val s = if notes.isEmpty then "nothing" else notes.mkString(" ")
    notes.clear()
    s

@Provider @Attributed
class PropertiesFilter extends ContainerRequestFilter:
  def filter(request: ContainerRequestContext): Unit =
    request.setProperty("t.rest", s"saw ${request.property("t.servlet").getOrElse("nothing")}")
    request.removeProperty("t.doomed")
    request.setProperty("t.nulled", "set")
    request.setProperty("t.nulled", null)

@Provider @Attributed
class PropertiesInterceptor extends WriterInterceptor:
  def aroundWriteTo(context: WriterInterceptorContext): Unit =
    context.setProperty("t.interceptor", "set")
    val names = context.propertyNames.filter(_.startsWith("t.")).sorted
    context.entity = s"${context.entity}: ${names.map(n => s"$n=${context.property(n).getOrElse("-")}").mkString(" ")}"
    context.proceed()

@Path("properties") @Attributed
class PropertiesResource:
  @GET @Produces("text/plain")
  def get(): String = "properties"

@Path("heard")
class HeardResource:
  /** After a moment, so that the previous request's filter has surely finished. */
  @GET @Produces("text/plain")
  def get(): Future[String] =
    val p = Promise[String]()
    Host.after(100)(p.success(Noted.take()))
    p.future
