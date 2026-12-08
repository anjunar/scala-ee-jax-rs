package com.anjunar.scalaee.rs.tests.server.rs11

import java.io.{ByteArrayInputStream, InputStream}
import java.nio.charset.StandardCharsets.UTF_8

import scala.annotation.StaticAnnotation
import scala.collection.mutable

import com.anjunar.scalaee.reflection.annotation.reflect
import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.common.Streams
import com.anjunar.scalaee.rs.container.*
import com.anjunar.scalaee.rs.core.*
import com.anjunar.scalaee.rs.ext.{ExceptionMapper, Provider}
import com.anjunar.scalaee.rs.tests.server.rs3.Trace

// 1.1's conformance resources and providers for the Anjunar Stack (ANJUNAR-STACK-PLAN.md section 3). A-RS1 (Q-AS10):
// request filters run before the body is read, unless one of them carries @ReadsEntity, so that a filter refuses a
// request without waiting for its body and an upload behind the application's global filters reads as it arrives.

@reflect @NameBinding final class Guarded  extends StaticAnnotation
@reflect @NameBinding final class Peeks    extends StaticAnnotation
@reflect @NameBinding final class Counts   extends StaticAnnotation
@reflect @NameBinding final class Replaces extends StaticAnnotation

/** Global, before matching: notes the request without reading its body. */
@Provider @PreMatching class Note extends ContainerRequestFilter:
  def filter(c: ContainerRequestContext): Unit = Trace(s"pre-matching: ${c.method}, entity ${c.hasEntity}")

/** Bound: refuses a request without `X-Key`, before its body is read. */
@Provider @Guarded class Guard extends ContainerRequestFilter:
  def filter(c: ContainerRequestContext): Unit =
    val key = c.getHeaderString("X-Key")
    Trace(s"guard: ${key.getOrElse("no key")}")
    if key.isEmpty then c.abortWith(Response.status(401).build())

/** Bound: reads the body without saying so. */
@Provider @Peeks class Peek extends ContainerRequestFilter:
  def filter(c: ContainerRequestContext): Unit = Trace(s"peek: ${Streams.readText(c.entityStream, null)}")

/** Bound, and says that it reads the body: the body is read whole before every request filter of its method. */
@Provider @Counts @ReadsEntity class Count extends ContainerRequestFilter:
  def filter(c: ContainerRequestContext): Unit =
    val bytes = Streams.readBytes(c.entityStream)
    Trace(s"count: ${bytes.length} bytes")
    c.entityStream = new ByteArrayInputStream(bytes)

/** Bound: replaces the body without reading it. */
@Provider @Replaces class Replace extends ContainerRequestFilter:
  def filter(c: ContainerRequestContext): Unit = c.entityStream = new ByteArrayInputStream("replaced".getBytes(UTF_8))

@Path("rs11/upload")
class UploadResource:
  @POST @Guarded def upload(in: InputStream): String = read(in)

  @POST @Path("counted") @Guarded @Counts def counted(in: InputStream): String = read(in)

  @POST @Path("text") @Guarded def text(body: String): String = body

  @POST @Path("peeked") @Peeks def peeked(body: String): String = body

  @POST @Path("replaced") @Replaces def replaced(body: String): String = body

  private def read(in: InputStream): String =
    val chunk = new Array[Byte](64)
    val parts = mutable.ArrayBuffer.empty[String]
    var n     = in.read(chunk)
    while n >= 0 do
      val part = new String(chunk, 0, n, UTF_8)
      Trace(s"read '$part'")
      parts += part
      n = in.read(chunk)
    parts.mkString("|")

// A-RS2: the stages a unit of work needs (Scala EE ORM's docs/uow/design.md 5): the resource method in the request
// filter, a stage before the response is written that may still replace it, an end for every response, and the response
// filters for an exception that no mapper answers.

/** On a resource method: it writes, so the unit of work holds a transaction and commits before the body. */
@reflect final class Writes extends StaticAnnotation

/** A commit that failed before the body; mapped to 409. */
final class CommitFailed(message: String) extends RuntimeException(message)

@Provider class CommitFailedMapper extends ExceptionMapper[CommitFailed]:
  def toResponse(e: CommitFailed): Response = Response.status(409).entity(s"commit failed: ${e.getMessage}").mediaType("text/plain").build()

/** A unit of work as a provider would hold one: the mode chosen by the resource method, committed or rolled back before
  * the body, ended after it. `X-Commit: fails` makes the commit fail with a mapped exception, `X-Commit: lost` with one
  * that no mapper answers.
  */
@Provider class Work extends ContainerRequestFilter, RequestCompletion:
  def filter(c: ContainerRequestContext): Unit =
    val mode = c.resourceInfo match
      case None    => "none"
      case Some(i) => if i.resource.annotations.exists(_.instance.exists(_.isInstanceOf[Writes])) then "write" else "read"
    c.setProperty("work", mode)
    Trace(s"work begins: ${c.resourceInfo.fold("no method")(i => i.resourceMethod.name)}, $mode")

  override def beforeWrite(c: ContainerRequestContext, r: ContainerResponseContext): Unit =
    val mode = c.property("work").getOrElse("none")
    Trace(s"work before write: ${r.status}, entity ${r.hasEntity}, $mode")
    if mode == "write" && c.property("committed").isEmpty then
      c.setProperty("committed", true)
      if r.status >= 400 then Trace("work rolls back")
      else
        c.getHeaderString("X-Commit") match
          case Some("fails") => throw new CommitFailed("a constraint")
          case Some("lost")  => throw new IllegalStateException("the connection was lost")
          case _             => Trace("work commits")

  override def afterCompletion(c: ContainerRequestContext, failure: Option[Throwable]): Unit =
    Trace(s"work ends: ${c.property("work").getOrElse("never began")}, ${failure.fold("no failure")(e => s"${e.getClass.getSimpleName}: ${e.getMessage}")}")

/** Global: sees every response, an unmapped exception's 500 too. */
@Provider class Seen extends ContainerResponseFilter:
  def filter(c: ContainerRequestContext, r: ContainerResponseContext): Unit = Trace(s"response filter: ${r.status}")

/** Bound by name: ends only the requests of the methods it is bound to. */
@reflect @NameBinding final class Audited extends StaticAnnotation

@Provider @Audited class Audit extends RequestCompletion:
  override def afterCompletion(c: ContainerRequestContext, failure: Option[Throwable]): Unit = Trace("audit ends")

/** Before matching: no resource method yet. */
@Provider @PreMatching class Early extends ContainerRequestFilter:
  def filter(c: ContainerRequestContext): Unit = Trace(s"pre-matching: method ${c.resourceInfo.fold("unknown")(_.resourceMethod.name)}")

@Path("rs11/work")
class WorkResource:
  @GET def read(): String = "r" * 10000

  @POST @Writes @Audited def write(): String = "saved"

  @DELETE @Writes def remove(): Unit = ()

  @GET @Path("throws") def throws(): String = throw new IllegalArgumentException("the method failed")

// A-RS4: parameters in java.util's containers and of the java.time types (scala-ee-jax-rs-time).

@Path("rs11/params")
class JavaParamsResource:
  @GET @Path("day/{day}")
  def day(
      @PathParam day: java.time.LocalDate,
      @QueryParam at: java.util.Optional[java.time.LocalTime],
      @QueryParam tag: java.util.List[String],
      @QueryParam n: java.util.Set[Int],
      @QueryParam limit: java.util.Optional[Int],
      @HeaderParam("X-Within") within: Option[java.time.Duration],
      @QueryParam since: Option[java.time.Instant]
  ): String =
    s"day $day (${day.getDayOfWeek}), at ${at.map(_.toString).orElse("none")}, tags $tag, n $n, limit ${limit.map(_.toString).orElse("none")}, within ${within.fold("none")(_.toString)}, since ${since.fold("none")(_.toString)}"
