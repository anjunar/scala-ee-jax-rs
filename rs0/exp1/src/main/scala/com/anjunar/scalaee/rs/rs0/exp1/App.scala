package com.anjunar.scalaee.rs.rs0.exp1

import java.util.UUID

import scala.annotation.StaticAnnotation
import scala.collection.mutable

import com.anjunar.scalaee.json.*
import com.anjunar.scalaee.json.mapper.View
import com.anjunar.scalaee.reflection.annotation.reflect
import com.anjunar.scalaee.rs.rs0.api.*
import com.anjunar.scalaee.rs.rs0.server.*

// The application of experiments 1 and 2: a few resource classes in the shape of the application's controllers
// (ARCHITECTURE.md 2.2), its providers, and the annotations an application writes itself.

// --- Entities. None carries an annotation: they are described because a resource method's signature reaches them.

final class BlogPost(var id: String = "", var title: String = "", var tags: Vector[String] = Vector.empty, var version: Int = 0)
final class Comment(var author: String = "", var text: String = "")

/** A bean parameter class (7.2): no annotation on the class, annotations on its constructor's parameters. */
final class PageQuery(@QueryParam val index: Int, @QueryParam("limit") val size: Option[Int])

/** Used inside a method body only: no signature of a described class reaches it. */
final class Unreached(var note: String = "")

// --- The application's own annotations. None of the first three is marked @reflect: each carries an annotation of the
// API instead, as an application's annotation does in Jakarta REST.

@NameBinding final class Logged extends StaticAnnotation

@HttpMethod("PURGE") final class PURGE extends StaticAnnotation

@reflect final class Requires(val role: String) extends StaticAnnotation
@Requires("editor") final class EditorsOnly extends StaticAnnotation

/** A view as an annotation's argument (12.4). Draft 0.2 wrote `@UseView(BlogViews.summary)` with a `val` of an object
  * as the argument: Reflection refuses that for an annotation class marked @reflect (error R102, see
  * docs/rs0/evidence/exp2-view-argument-R102.txt). A stable object is in its supported subset, so the view is given by
  * an object that holds it.
  */
trait ViewSource:
  def view: View[?]

@reflect final class UseView(val source: ViewSource) extends StaticAnnotation

/** The same with the refused form, on an annotation class without @reflect: what does the generator do then? */
final class PlainView(val view: View[?]) extends StaticAnnotation

object BlogViews:
  val summary: View[BlogPost] = View.all[BlogPost]

object BlogSummary extends ViewSource:
  val view: View[BlogPost] = View[BlogPost](_.id, _.title)

// --- State and events

object Store:
  val posts: mutable.LinkedHashMap[String, BlogPost] = mutable.LinkedHashMap.empty
  def reset(): Unit =
    posts.clear()
    posts("1") = new BlogPost("1", "First", Vector("scala", "rest"), 1)
    posts("2") = new BlogPost("2", "Second", Vector("scala"), 4)
    posts("3") = new BlogPost("3", "Third", Vector.empty, 2)

object Events:
  private val log = mutable.ArrayBuffer.empty[String]
  def add(event: String): Unit = log += event
  def take(): Seq[String] =
    val out = log.toVector
    log.clear()
    out

class Conflict(val expected: Int, val actual: Int) extends RuntimeException(s"version $actual, expected $expected")
final class StaleConflict(expected: Int, actual: Int) extends Conflict(expected, actual)

// --- Resources

@Path("/posts") @Produces("application/json")
final class BlogPosts:
  @GET def list(@QueryParam limit: Option[Int], @QueryParam tag: Seq[String]): Seq[BlogPost] =
    val all = Store.posts.values.toVector.filter(p => tag.forall(p.tags.contains))
    limit.fold(all)(all.take)

  @GET @Path("/{id}") def read(@PathParam id: String): BlogPost =
    Store.posts.getOrElse(id, throw new RestException(404, s"no post $id"))

  @GET @Path("/latest") @PlainView(BlogViews.summary) def latest(): BlogPost = Store.posts.values.last

  @GET @Path("/{id}/comments/{index: [0-9]+}") def comment(@PathParam id: String, @PathParam index: Int): Comment =
    new Comment(s"author-$index", s"comment $index on $id")

  @GET @Path("/page") def page(@BeanParam query: PageQuery): Seq[BlogPost] =
    val unreached = new Unreached("")
    Store.posts.values.toVector.slice(query.index, query.index + query.size.getOrElse(2)).map(p => { unreached.note = p.id; p })

  @GET @Path("/by-key/{key}") @Produces("text/plain")
  def byKey(@PathParam key: UUID, @HeaderParam("X-Trace") trace: Option[String]): String =
    s"key ${key.toString} version ${key.version()} trace ${trace.getOrElse("-")}"

  @POST @Consumes("application/json") @Logged def create(post: BlogPost): Result =
    post.id = (Store.posts.size + 1).toString
    post.version = 1
    Store.posts(post.id) = post
    new Result(201, post, summon[com.anjunar.scalaee.reflection.TypeToken[BlogPost]].tpe, Seq("Location" -> s"/posts/${post.id}"))

  @PUT @Path("/{id}") @Consumes("application/json") @EditorsOnly @UseView(BlogSummary)
  def update(@PathParam id: String, post: BlogPost): BlogPost =
    val current = Store.posts.getOrElse(id, throw new RestException(404, s"no post $id"))
    if post.version == 0 then throw new IllegalArgumentException("a version is required")
    if post.version < current.version - 1 then throw new StaleConflict(current.version, post.version)
    if post.version != current.version then throw new Conflict(current.version, post.version)
    current.title = post.title
    current.tags = post.tags
    current.version += 1
    current

  @DELETE @Path("/{id}") def delete(@PathParam id: String): Unit =
    if Store.posts.remove(id).isEmpty then throw new RestException(404, s"no post $id")

  @PURGE @Path("/cache") def purge(): Unit = Events.add("purged")

/** Annotations on a trait's methods (5.3), as the application's client traits have them. */
trait Greeting:
  @GET @Path("/hello/{name}") @Produces("text/plain") def hello(@PathParam name: String): String
  @GET @Path("/bye") def bye(): String

@Path("/greetings")
final class Greetings extends Greeting:
  /** No annotation of its own: the trait's count. */
  def hello(name: String): String = s"hello $name"

  /** An annotation of its own: by the specification none of the trait's counts, so this is no resource method. */
  @Produces("text/plain") def bye(): String = "bye"

// --- Providers

@Provider @Priority(1000)
final class TraceFilter extends ContainerRequestFilter, ContainerResponseFilter:
  def filter(context: RequestContext): Unit = Events.add(s"trace in ${context.request.method} ${context.path}")
  def filter(context: RequestContext, response: ResponseContext): Unit =
    Events.add(s"trace out ${response.status}")
    response.headers += "X-Trace" -> "seen"

@Provider @Priority(2000)
final class GateFilter extends ContainerRequestFilter:
  def filter(context: RequestContext): Unit =
    Events.add("gate")
    if context.header("X-Deny").isDefined then context.abortWith(Result.status(401))

@Provider @Priority(3000) @Logged
final class LoggedFilter extends ContainerRequestFilter:
  def filter(context: RequestContext): Unit = Events.add(s"logged ${context.matched.nn.method.name}")

@Provider
final class ConflictMapper extends ExceptionMapper[Conflict]:
  def toResponse(exception: Conflict): Result =
    Result.of(409, Json.Obj("title" -> Json.Str("conflict"), "expected" -> Json.Num(exception.expected), "actual" -> Json.Num(exception.actual)): Json)

@Provider
final class StaleMapper extends ExceptionMapper[StaleConflict]:
  def toResponse(exception: StaleConflict): Result = Result.of(410, Json.Obj("title" -> Json.Str("stale")): Json)

/** A mapper for a class of the JDK, which no module describes. */
@Provider
final class ArgumentMapper extends ExceptionMapper[IllegalArgumentException]:
  def toResponse(exception: IllegalArgumentException): Result = Result.of(422, Json.Obj("title" -> Json.Str(exception.getMessage)): Json)
