package com.anjunar.scalaee.rs.bench

import java.util.UUID

import com.anjunar.scalaee.reflection.annotation.reflect
import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.container.{ContainerRequestContext, ContainerResponseContext, ContainerResponseFilter}
import com.anjunar.scalaee.rs.ext.Provider

// The application of B-RS1, B-RS2 and B-RS7 (docs/ARCHITECTURE.md 17), RS0's experiment 6 on the product: the request of
// the budgets, `GET` with one path parameter, one global filter and a JSON entity of about a kilobyte, as an entity the
// mapper writes and as the same document in a String. rs0/exp6-resteasy holds the same application for RESTEasy.

@reflect final class Author(val id: String, val name: String, val url: String)

/** About a kilobyte as JSON: ASCII only, so that every writer writes the same bytes. */
@reflect final class Post(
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

/** The one global filter of the request. */
@Provider
final class NoSniff extends ContainerResponseFilter:
  def filter(context: ContainerRequestContext, response: ContainerResponseContext): Unit =
    response.headers.add("X-Content-Type-Options", "nosniff")
