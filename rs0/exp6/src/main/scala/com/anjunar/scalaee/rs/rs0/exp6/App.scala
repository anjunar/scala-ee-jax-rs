package com.anjunar.scalaee.rs.rs0.exp6

import java.util.UUID

import scala.concurrent.{Future, Promise}

import com.anjunar.scalaee.rs.rs0.api.*
import com.anjunar.scalaee.rs.rs0.server.*

// The application of experiment 6 (ARCHITECTURE.md 18.1, item 6): the request of 15.2's budgets, `GET` with one path
// parameter, one global filter and a JSON entity of about a kilobyte, as an entity the JSON provider writes and as the
// same document in a String; and the requests the floor has a say in (C36, A-RS9). exp6-resteasy holds the same
// application for RESTEasy, method for method.

final class Author(val id: String, val name: String, val url: String)

/** About a kilobyte as JSON: ASCII only, so that every writer writes the same bytes. */
final class Post(
    val id: String,
    val title: String,
    val slug: String,
    val summary: String,
    val body: String,
    val tags: Seq[String],
    val author: Author,
    val published: Boolean,
    val version: Long,
    val created: String
)

object Post:
  val sample: Post = new Post(
    "3f2b8c4e-1d6a-4e5b-9c7d-2a1b0c9d8e7f",
    "Experiment six: the floor under the REST layer",
    "experiment-six-the-floor-under-the-rest-layer",
    "A request of the application's kind through a servlet on the family's container, against RESTEasy on Undertow.",
    "The request has one path parameter, one global filter and an entity of about a kilobyte. It runs through the " +
      "servlet adapter on the container's engine, on the JVM and on Node.js, and through RESTEasy on Undertow's servlet " +
      "module on the JVM. A bare servlet on each container writes the same bytes, which tells the container's share " +
      "from the share of matching, binding and the pipeline. The same application answers the requests whose path a " +
      "container may change before the REST layer sees it: dot segments, an encoded slash and escapes in lower case.",
    Seq("rest", "servlet", "floor", "benchmark"),
    new Author("7c1e2d3f-4a5b-4c6d-8e7f-9a0b1c2d3e4f", "RS0", "https://example.org/authors/rs0"),
    true,
    3L,
    "2026-12-07T10:00:00Z"
  )

@Path("/posts")
final class Posts:
  @GET @Path("{id}") @Produces("application/json")
  def read(@PathParam("id") id: UUID): Post = Post.sample

  @GET @Path("{id}/raw") @Produces("application/json")
  def raw(@PathParam("id") id: UUID): String = Document.text

  @POST @Consumes("application/json") @Produces("application/json")
  def create(post: Post): Post =
    new Post(post.id, post.title, post.slug, post.summary, post.body, post.tags, post.author, post.published, post.version + 1, post.created)

  @DELETE @Path("{id}")
  def delete(@PathParam("id") id: UUID): Unit = ()

/** C36's paths: a literal segment and a variable, each answering what it was given. */
@Path("/n")
final class Literal:
  @GET @Path("x") @Produces("text/plain") def x(): String = "literal x"

@Path("/p")
final class Variable:
  @GET @Path("{v}") @Produces("text/plain") def v(@PathParam("v") v: String): String = s"v=[$v]"

@Path("/")
final class Root:
  @GET @Produces("text/plain") def root(): String = "root"

@Path("/lang")
final class Lang:
  @GET @Produces("text/plain")
  def lang(@HeaderParam("Accept-Language") language: Option[String], @QueryParam("q") q: Option[String]): String =
    s"language=${language.getOrElse("-")} q=${q.getOrElse("-")}"

/** A result that waits: completed by a timer of the platform's after `ms` milliseconds, or at once for 0. */
@Path("/async")
final class Waits:
  @GET @Path("{ms}") @Produces("text/plain")
  def waited(@PathParam("ms") ms: Int): Future[String] =
    if ms == 0 then Future.successful("waited 0")
    else
      val p = Promise[String]()
      Platform.after(ms)(p.success(s"waited $ms"))
      p.future

/** The one global filter of 15.2's request. */
@Provider
final class NoSniff extends ContainerResponseFilter:
  def filter(context: RequestContext, response: ResponseContext): Unit =
    response.headers += "X-Content-Type-Options" -> "nosniff"
