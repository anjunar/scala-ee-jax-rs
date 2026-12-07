package com.anjunar.scalaee.rs.rs0.exp7

import scala.collection.mutable

import com.anjunar.scalaee.json.mapper.*
import com.anjunar.scalaee.json.mapper.spi.*
import com.anjunar.scalaee.property.path.{PathStep, PropertyPath}
import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.rs.rs0.api.*
import com.anjunar.scalaee.rs.rs0.server.*

// The application of experiment 7: a blog's posts in the shape of the application's BlogPostController (E-RS1), its
// views, a loader and a resolver over an in-memory store, and a resource class whose views are wrong.

// --- Entities: described because a resource method's signature reaches them. Identities through the mapper's builder.

final class User(var id: String = "", var name: String = "")

final class BlogPost(
    var id: String = "",
    var title: String = "",
    var text: String = "",
    var tags: Vector[String] = Vector.empty,
    var author: Option[User] = None,
    var version: Int = 0
)

final class Comment(var text: String = "")

// --- Views

object FullPost extends ViewSource:
  val name                 = "FullPost"
  val view: View[BlogPost] = View[BlogPost](_.title, _.text, _.tags, _.author, _.version)

object PostSummary extends ViewSource:
  val name                 = "PostSummary"
  val view: View[BlogPost] = View[BlogPost](_.title)

/** For a new post: the server sets the version. */
object NewPost extends ViewSource:
  val name                 = "NewPost"
  val view: View[BlogPost] = View[BlogPost](_.title, _.text, _.tags, _.author)

/** A path by name at run time, which no selector could write: it does not resolve. */
object NoSuchProperty extends ViewSource:
  val name                 = "NoSuchProperty"
  val view: View[BlogPost] = View.of[BlogPost](PropertyPath.fromSteps(summon[TypeToken[BlogPost]], PathStep.Member("subtitle")))

object UserNames extends ViewSource:
  val name             = "UserNames"
  val view: View[User] = View[User](_.name)

// --- State and events

object Store:
  val users: mutable.LinkedHashMap[String, User]     = mutable.LinkedHashMap.empty
  val posts: mutable.LinkedHashMap[String, BlogPost] = mutable.LinkedHashMap.empty
  def reset(): Unit =
    users.clear()
    posts.clear()
    users("u1") = new User("u1", "Ada")
    users("u2") = new User("u2", "Grace")
    posts("1") = new BlogPost("1", "First", "Hello", Vector("scala", "rest"), Some(users("u1")), 1)
    posts("2") = new BlogPost("2", "Second", "More", Vector("scala"), Some(users("u2")), 4)
    posts("3") = new BlogPost("3", "Third", "", Vector.empty, None, 2)

object Events:
  private val log = mutable.ArrayBuffer.empty[String]
  def add(event: String): Unit = log += event
  def take(): Seq[String] =
    val out = log.toVector
    log.clear()
    out

// --- The application's beans for the module's SPIs and the mapper's

final class StoreLoader extends EntityLoader:
  private val postSym = summon[TypeToken[BlogPost]].tpe.classSymbol
  private val userSym = summon[TypeToken[User]].tpe.classSymbol
  def handles(tpe: Type): Boolean = tpe.classSymbol == postSym || tpe.classSymbol == userSym
  def load(tpe: Type, id: String): AnyRef | Null =
    Events.add(s"load ${tpe.show} $id")
    if tpe.classSymbol == postSym then Store.posts.getOrElse(id, null) else Store.users.getOrElse(id, null)

/** The mapper's resolver (JM 9.4): users from the store, anything else held or new. */
final class StoreResolver extends EntityResolver:
  def resolve(requests: Seq[ReferenceRequest]): Seq[Resolution] =
    requests.map { r =>
      Events.add(s"resolve ${r.actual.name} ${r.id} at ${r.path.mkString("/", "/", "")}")
      if r.actual.name == "User" then Store.users.get(r.id.toString).fold(Resolution.Refused("no such user"))(Resolution.Existing(_))
      else r.held.fold(Resolution.New)(Resolution.Existing(_))
    }

final class LoggedPreparation extends CallPreparation:
  def prepare(context: RequestContext, before: String): Unit = Events.add(s"prepare before the $before")

object Plan:
  def log(change: PreparedChange[?]): Unit =
    Events.add(s"prepared: ${change.problems.all.size} problems, ${change.notes.size} notes, ${change.changes.size} changes")
    change.notes.foreach(n => Events.add(s"note $n"))
    change.changes.foreach(c => Events.add(s"planned $c"))

final class VersionConflict(val expected: Int, val sent: Any) extends RuntimeException(s"version $sent, expected $expected")

@Provider
final class VersionConflicts extends ExceptionMapper[VersionConflict]:
  def toResponse(exception: VersionConflict): Result = ProblemAnswers.document(409, "/problems/conflict", exception.getMessage)

// --- Resources

@Path("/posts") @Produces("application/json")
final class BlogPosts:
  @GET @UseView(PostSummary) def list(): Seq[BlogPost] = Store.posts.values.toVector

  @GET @Path("/{id}") @UseView(FullPost) def read(@PathParam("id") post: BlogPost): BlogPost = post

  @GET @Path("/{id}/summary") @UseView(PostSummary) def summary(@PathParam("id") post: BlogPost): BlogPost = post

  /** As the application's controller: checks and applies (12.4). The client's version is compared through the plan:
    * the view selects `version`, so a version other than the stored one is a planned change.
    */
  @PUT @Path("/{id}") @Consumes("application/json") @UseView(FullPost)
  def update(@PathParam("id") change: PreparedChange[BlogPost]): BlogPost =
    Plan.log(change)
    change.orThrow()
    change.changes.find(_.pathText == "/version").foreach(c => throw new VersionConflict(change.target.version, c.after))
    val post = change.apply().target
    post.version += 1
    post

  /** Another writer changes the title between the plan and its application; here the method itself stands in for it. */
  @PUT @Path("/{id}/raced") @Consumes("application/json") @UseView(FullPost)
  def raced(@PathParam("id") change: PreparedChange[BlogPost]): BlogPost =
    Plan.log(change)
    change.target.title = "Changed meanwhile"
    change.orThrow().apply().target

  @POST @Consumes("application/json") @UseView(NewPost)
  def create(change: PreparedChange[BlogPost]): Result =
    Plan.log(change)
    val post = change.orThrow().apply().target
    post.id = (Store.posts.size + 1).toString
    post.version = 1
    Store.posts(post.id) = post
    new Result(201, post, summon[TypeToken[BlogPost]].tpe, Seq("Location" -> s"/posts/${post.id}"))

  /** A plain entity, through the module's body reader with the view. */
  @POST @Path("/preview") @Consumes("application/json") @UseView(NewPost)
  def preview(post: BlogPost): BlogPost = post

/** Deployed alone: its views and parameters are wrong. */
@Path("/broken") @Produces("application/json")
final class BrokenViews:
  @GET @Path("/unresolved") @UseView(NoSuchProperty) def unresolved(): BlogPost = Store.posts("1")

  @GET @Path("/other-root") @UseView(UserNames) def otherRoot(): BlogPost = Store.posts("1")

  @PUT @Path("/comments/{id}") @Consumes("application/json")
  def edit(@PathParam("id") change: PreparedChange[Comment]): Unit = ()

  @GET @Path("/comments/{id}") def comment(@PathParam("id") comment: Comment): Comment = comment
