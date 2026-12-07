package com.anjunar.scalaee.rs.tests.servlet

import java.io.{InputStream, OutputStream}
import java.nio.charset.StandardCharsets.UTF_8

import scala.concurrent.{Future, Promise}
import scala.concurrent.duration.*

import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.container.*
import com.anjunar.scalaee.rs.core.*
import com.anjunar.scalaee.rs.ext.*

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

@Path("security")
class Security:
  @GET @Produces("text/plain")
  def get(@Context security: SecurityContext): String =
    s"secure=${security.isSecure} scheme=${security.authenticationScheme.getOrElse("-")} user=${security.userPrincipal.map(_.name).getOrElse("-")} admin=${security.isUserInRole("admin")}"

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

  @GET @Path("failed/{ms}") @Produces("text/plain")
  def failed(@PathParam("ms") ms: Int): Future[String] =
    val p = Promise[String]()
    Host.after(ms)(p.failure(new NotFoundException(s"nothing after $ms")))
    p.future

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
