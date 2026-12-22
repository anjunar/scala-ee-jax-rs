package com.anjunar.scalaee.rs.tests.mapper

import scala.annotation.StaticAnnotation
import scala.collection.mutable
import scala.concurrent.{Future, Promise}

import com.anjunar.scalaee.json.Json
import com.anjunar.scalaee.json.mapper.*
import com.anjunar.scalaee.json.mapper.spi.{AccessControl, CallKind, EntityResolver, ObjectAccess, ObjectState, ReferenceRequest, Resolution}
import com.anjunar.scalaee.property.resolution.{LogicalProperty, PropertyModel}
import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.reflection.annotation.{reflect, unreflected}
import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.container.*
import com.anjunar.scalaee.rs.core.*
import com.anjunar.scalaee.rs.ext.*
import com.anjunar.scalaee.rs.json.{ProblemDetails, ProblemTypes}
import com.anjunar.scalaee.rs.json.mapper.*
import com.anjunar.scalaee.rs.model.*
import com.anjunar.scalaee.rs.sse.{EventHub, EventStream}
import com.anjunar.scalaee.validation.Valid
import com.anjunar.scalaee.validation.constraints.{Max, Min, NotBlank, Size}

// RS5's application (docs/ARCHITECTURE.md 18.2): the application's BlogPostController (anjunar-stack at 52314401,
// features/blog/rest) as a test, its @EntityGraph("BlogPost.full") as @UseView(FullPost), its BlogPostProcess and
// EntityChanges reduced to what the controller needs, a loader and a resolver over maps; besides, a command object and
// a bean parameter with @Valid, the application's policy annotations with their filter and their model check.

// --- Entities

final class User(var id: String = "", var name: String = "")

final class BlogPost(
    var id: String = "",
    @NotBlank @Size(max = 40) var title: String = "",
    var slug: String = "",
    var text: String = "",
    var tags: Vector[String] = Vector.empty,
    var author: Option[User] = None,
    var version: Int = 0
)

// --- Views: objects that hold them (12.1, F-RS0-1)

object FullPost extends ViewOf[BlogPost]:
  val view: View[BlogPost] = View[BlogPost](_.id, _.title, _.slug, _.text, _.tags, _.author, _.version)

/** For a new post: the server sets the id, the slug and the version. */
object NewPost extends ViewOf[BlogPost]:
  val view: View[BlogPost] = View[BlogPost](_.title, _.text, _.tags, _.author)

object PostSummary extends ViewOf[BlogPost]:
  val view: View[BlogPost] = View[BlogPost](_.id, _.title)

object UserNames extends ViewOf[User]:
  val view: View[User] = View[User](_.name)

// --- State

object Store:
  val users: mutable.LinkedHashMap[String, User]     = mutable.LinkedHashMap.empty
  val posts: mutable.LinkedHashMap[String, BlogPost] = mutable.LinkedHashMap.empty
  private var next = 0

  def reset(): Unit =
    users.clear()
    posts.clear()
    users("u1") = new User("u1", "Ada")
    users("u2") = new User("u2", "Grace")
    posts("1") = new BlogPost("1", "First", "first", "Hello", Vector("scala", "rest"), Some(users("u1")), 1)
    posts("2") = new BlogPost("2", "Second", "second", "More", Vector("scala"), Some(users("u2")), 4)
    next = 2

  def add(post: BlogPost): BlogPost =
    next += 1
    post.id = next.toString
    post.slug = post.title.toLowerCase.replace(' ', '-')
    post.version = 1
    posts(post.id) = post
    post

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
  def load(tpe: Type, id: String): Option[Any] =
    Events.add(s"load ${tpe.show} $id")
    if tpe.classSymbol == postSym then Store.posts.get(id) else Store.users.get(id)
  def id(entity: Any): String = entity match
    case p: BlogPost => p.id
    case u: User     => u.id
    case other       => String.valueOf(other)

/** The store's loader in the form that waits, so that the binders that wait take the bodies (XR-PP-C2's scenario). */
final class LaterLoader extends AsyncEntityLoader:
  private val now = new StoreLoader
  def handles(tpe: Type): Boolean                      = now.handles(tpe)
  def load(tpe: Type, id: String): Future[Option[Any]] = Future.successful(now.load(tpe, id))
  def id(entity: Any): String                          = now.id(entity)

/** An access control that permits everything and takes the turn before a call (since 1.1, Property's XR-PP-C2; JM
  * 11.6 point 9). Its turns are events; `prepareAsync` answers by `mode`: "now" done at once, as the Property Policy's
  * bridge with synchronous loaders on the JVM, "held" until the test releases it, as its loaders on Node.js, "fails"
  * failed, as a fact that cannot be loaded.
  */
final class TurnAccess extends AccessControl:
  var mode: String = "now"
  private val held = mutable.ArrayBuffer.empty[Promise[Unit]]

  private object Everything extends ObjectAccess:
    def mayRead(property: LogicalProperty[?]): Boolean  = true
    def mayWrite(property: LogicalProperty[?]): Boolean = true
    def nested(property: LogicalProperty[?], value: AnyRef | Null, model: PropertyModel[?], state: ObjectState): ObjectAccess = this

  def root(target: AnyRef, model: PropertyModel[?], state: ObjectState): ObjectAccess = Everything

  override def prepare(root: Any, reach: Reach, call: CallKind): Unit = Events.add(s"the mapper's turn $call ${TurnAccess.describe(root)}")

  override def prepareAsync(root: Any, reach: Reach, call: CallKind): Future[Unit] =
    Events.add(s"the awaited turn $call ${TurnAccess.describe(root)}, $mode")
    mode match
      case "held" =>
        val p = Promise[Unit]()
        held += p
        p.future
      case "fails" => Future.failed(new IllegalStateException("a fact could not be loaded"))
      case _       => Future.unit

  override def preparesAsync: Boolean = true

  /** Completes the turns held; how many. */
  def release(): Int =
    val n = held.size
    held.foreach(_.success(()))
    held.clear()
    n

object TurnAccess:
  def describe(root: Any): String = root match
    case null           => "without a root"
    case p: BlogPost    => s"post ${p.id}"
    case s: Iterable[?] => s"${s.size} objects"
    case other          => other.getClass.getSimpleName

/** The mapper's resolver (JM 9.4): users from the store, posts as held or new. */
final class StoreResolver extends EntityResolver:
  def resolve(requests: Seq[ReferenceRequest]): Seq[Resolution] =
    requests.map { r =>
      Events.add(s"resolve ${r.actual.name} ${r.id}")
      if r.actual.name == "User" then Store.users.get(r.id.toString).fold(Resolution.Refused("no such user"))(Resolution.Existing(_))
      else r.held.fold(Resolution.New)(Resolution.Existing(_))
    }

/** The application's `EntityChanges` (C47): the client's `version` against the stored one, before the mapper prepares. */
final class VersionCheck extends ChangeCheck:
  def check(target: Any, document: Json, context: BindingContext): Unit = (target, document) match
    case (post: BlogPost, Json.Obj(members)) =>
      members.toMap.get("version") match
        case Some(Json.Num(v)) if v != post.version.toString => throw new VersionConflict(post.version, v)
        case Some(_)                                         => Events.add(s"version ${post.version} checked")
        case None                                            => throw new BadRequestException(new ProblemDetails(400, ProblemTypes.ValidationFailed, "", Some("a change names the version it was made on")).response)
    case _ =>

final class VersionConflict(val expected: Int, val sent: String) extends RuntimeException(s"version $sent, expected $expected")

@Provider
final class VersionConflicts extends ExceptionMapper[VersionConflict]:
  def toResponse(exception: VersionConflict): Response = new ProblemDetails(409, ProblemTypes.Conflict, "", Some(exception.getMessage)).response

final class LoggedPreparation extends CallPreparation:
  def prepare(call: MapperCall): Unit = Events.add(s"prepare $call")

// --- The application's policy annotations (12.6): one per method, a filter, a model check

@reflect final class Public extends StaticAnnotation
@reflect final class AdminOnly extends StaticAnnotation

/** Authentication: `X-User: name;role,role` as the security context (12.6, Q-RS10). */
@Provider @com.anjunar.scalaee.annotation.Priority(Priorities.AUTHENTICATION)
final class HeaderAuthentication extends ContainerRequestFilter:
  def filter(request: ContainerRequestContext): Unit =
    request.headers.get("X-User").flatMap(_.headOption) match
      case None =>
      case Some(value) =>
        val name  = value.takeWhile(_ != ';')
        val roles = value.dropWhile(_ != ';').drop(1).split(',').filter(_.nonEmpty).toSet
        request.securityContext = new SecurityContext:
          def userPrincipal: Option[UserPrincipal]   = Some(new UserPrincipal { def name: String = value.takeWhile(_ != ';') })
          def isUserInRole(role: String): Boolean    = roles.contains(role)
          def isSecure: Boolean                      = false
          def authenticationScheme: Option[String]   = Some("header")

/** The application's `SecurityInterceptor` in the form of 12.6: a filter for each `@AdminOnly` method. */
@Provider
final class Policies extends DynamicFeature:
  def configure(resourceInfo: ResourceInfo, context: FeatureContext): Unit =
    if resourceInfo.resource.annotations.exists(_.instance.exists(_.isInstanceOf[AdminOnly])) then context.register(AdminFilter)

object AdminFilter extends ContainerRequestFilter:
  def filter(request: ContainerRequestContext): Unit =
    if !request.securityContext.isUserInRole("admin") then
      request.abortWith(new ProblemDetails(403, "/problems/forbidden", "", Some("this needs an administrator")).response)

/** "Every resource method carries exactly one policy annotation" (12.6): a failure of the deployment. */
@Provider
final class OnePolicy extends ModelValidator:
  def validate(model: ResourceModel): Seq[DeploymentProblem] =
    model.methods.flatMap { m =>
      val n = m.annotations.count(a => a.instance.exists(i => i.isInstanceOf[Public] || i.isInstanceOf[AdminOnly]))
      if n == 1 then None else Some(new DeploymentProblem(s"${m.name}: $n policy annotations, not one", Some(m.resource.descriptor), Some(m.method)))
    }

// --- The application's process and controller

object BlogPostProcess:
  def read(post: BlogPost): BlogPost = post
  def readBySlug(slug: String): BlogPost =
    Store.posts.values.find(_.slug == slug).getOrElse(throw new NotFoundException(s"no post '$slug'"))
  def editor(post: BlogPost): BlogPost = post

  def create(change: PreparedChange[BlogPost]): BlogPost =
    Events.add(s"prepared: ${change.problems.all.size} problems, ${change.changes.size} changes")
    Store.add(change.orThrow().apply().target)

  def update(change: PreparedChange[BlogPost]): BlogPost =
    Events.add(s"prepared: ${change.problems.all.size} problems, ${change.changes.map(_.pathText).mkString(", ")}")
    val post = change.orThrow().apply().target
    post.version += 1
    post

  def delete(post: BlogPost): Unit =
    Store.posts.remove(post.id)
    Events.add(s"deleted ${post.id}")

/** HTTP contracts only; BlogPostProcess owns the rest. As the application's, with `@UseView(FullPost)` for
  * `@EntityGraph("BlogPost.full")` and the `Array(…)` of its annotations dropped.
  */
@Path("/blog/posts/post")
class BlogPostController:
  @GET @Path("/{id}") @Produces("application/json") @Public @UseView(FullPost)
  def read(@PathParam("id") post: BlogPost): BlogPost = BlogPostProcess.read(post)

  @GET @Path("/slug/{slug}") @Produces("application/json") @Public @UseView(FullPost)
  def readBySlug(@PathParam("slug") slug: String): BlogPost = BlogPostProcess.readBySlug(slug)

  @GET @Path("/{id}/editor") @Produces("application/json") @AdminOnly @UseView(FullPost)
  def editor(@PathParam("id") post: BlogPost): BlogPost = BlogPostProcess.editor(post)

  /** A create reads the narrower view and answers with the full one (C50). */
  @POST @Produces("application/json") @Consumes("application/json") @AdminOnly @UseView(FullPost)
  def create(@UseView(NewPost) change: PreparedChange[BlogPost]): BlogPost = BlogPostProcess.create(change)

  @PUT @Path("/{id}") @Produces("application/json") @Consumes("application/json") @AdminOnly @UseView(FullPost)
  def update(@PathParam("id") change: PreparedChange[BlogPost]): BlogPost = BlogPostProcess.update(change)

  @DELETE @Path("/{id}") @AdminOnly
  def delete(@PathParam("id") post: BlogPost): Unit = BlogPostProcess.delete(post)

/** Lists, a plain entity through the body reader, a result that waits. */
@Path("/blog/posts")
class BlogPostsController:
  @GET @Produces("application/json") @Public @UseView(PostSummary)
  def list(@QueryParam("tag") tag: Option[String], @QueryParam("limit") @DefaultValue("10") limit: Int): Seq[BlogPost] =
    Store.posts.values.filter(p => tag.forall(p.tags.contains)).take(limit).toVector

  @POST @Path("/preview") @Consumes("application/json") @Produces("application/json") @Public @UseView(NewPost)
  def preview(post: BlogPost): BlogPost = post

  @GET @Path("/later/{id}") @Produces("application/json") @Public @UseView(PostSummary)
  def later(@PathParam("id") post: BlogPost): Future[BlogPost] = Future.successful(post)

  /** Another writer changes the title between the plan and its application. */
  @PUT @Path("/raced/{id}") @Consumes("application/json") @Produces("application/json") @Public @UseView(FullPost)
  def raced(@PathParam("id") change: PreparedChange[BlogPost]): BlogPost =
    change.target.title = "Changed meanwhile"
    change.orThrow().apply().target

/** A prepared change on a method that does not say what it consumes: what the body is called is the module's to check. */
@Path("/loose")
class LooseResource:
  @PUT @Path("/{id}") @Produces("application/json") @Public @UseView(FullPost)
  def update(@PathParam("id") change: PreparedChange[BlogPost]): BlogPost = BlogPostProcess.update(change)

// --- Validation (12.5): a command object and a bean parameter that never pass the mapper

final class Invitation(@NotBlank var email: String = "", @Min(1) @Max(5) var seats: Int = 1)

final class Paging(@QueryParam("page") @Min(1) val page: Int, @QueryParam("size") @Max(50) val size: Int)

// --- One trait on both sides (since 1.1, the stack plan's A-RS12): the contract the resource class implements and a
// client calls, written without Future and without @RestClient, its path and media type on a parent trait.

@Path("/one/posts") @Produces(MediaType.APPLICATION_JSON)  // a constant since 1.1 (F-C2-1)
trait PostPaths

trait PostContract extends PostPaths:
  /** An entity as path parameter: the server loads it, the client sends its identity. */
  @GET @Path("/{id}") @Public @UseView(FullPost)
  def read(@PathParam("id") post: BlogPost): BlogPost

  /** A query parameter and a bean parameter. */
  @GET @Public @UseView(PostSummary)
  def list(@QueryParam("tag") tag: Option[String], @BeanParam paging: Paging): Seq[BlogPost]

  /** Plain parameters. */
  @GET @Path("/{id}/title") @Produces("text/plain") @Public
  def title(@PathParam("id") id: String, @QueryParam("upper") upper: Boolean): String

  /** A method whose result is a Future on both sides. */
  @GET @Path("/{id}/later") @Public @UseView(PostSummary)
  def later(@PathParam("id") post: BlogPost): Future[BlogPost]

  /** A new post: no path parameter of its type, so the body is read new, as in 1.0. */
  @POST @Consumes(MediaType.APPLICATION_JSON) @Public @UseView(FullPost)
  def create(@UseView(NewPost) post: BlogPost): BlogPost

  /** The owner's form (A-RS11): the stored post the path names, the body applied to it under strict rules. */
  @PUT @Path("/{id}") @Consumes(MediaType.APPLICATION_JSON) @Public @UseView(FullPost)
  def save(@PathParam("id") post: BlogPost, body: BlogPost): Future[BlogPost]

  @DELETE @Path("/{id}") @AdminOnly
  def delete(@PathParam("id") post: BlogPost): Unit

/** The server's side: the class implements the contract and carries no annotation of its own. */
class PostResource extends PostContract:
  def read(post: BlogPost): BlogPost = post
  def list(tag: Option[String], paging: Paging): Seq[BlogPost] =
    Events.add(s"list tag ${tag.getOrElse("-")}, page ${paging.page} of ${paging.size}")
    Store.posts.values.toSeq.sortBy(_.id).filter(p => tag.forall(p.tags.contains)).slice((paging.page - 1) * paging.size, paging.page * paging.size)
  def title(id: String, upper: Boolean): String =
    val t = Store.posts.get(id).fold(throw new NotFoundException(s"no post '$id'"))(_.title)
    if upper then t.toUpperCase else t
  def later(post: BlogPost): Future[BlogPost] = Future.successful(post)
  def create(post: BlogPost): BlogPost = Store.add(post)
  def save(post: BlogPost, body: BlogPost): Future[BlogPost] =
    Events.add(s"save post ${body.id}, the path's object: ${post eq body}")
    body.version += 1
    Future.successful(body)
  def delete(post: BlogPost): Unit = BlogPostProcess.delete(post)

// --- Streams of events (since 1.2, 8.6): a contract whose events the mapper writes and reads, under the method's view.

@Path("/feed")
trait PostFeed:
  @GET @Path("/posts") @Public @UseView(PostSummary)
  def posts(): EventStream[BlogPost]

class PostFeedResource extends PostFeed:
  def posts(): EventStream[BlogPost] = PostFeedResource.hub.events

object PostFeedResource:
  var hub: EventHub[BlogPost] = new EventHub[BlogPost]

/** Events the mapper cannot map (C171). */
@Path("/unmapped/events")
class UnmappedEvents:
  @GET @Public
  def notebooks(): EventStream[Notebook] = EventStream.empty

  @GET @Path("/later") @Public
  def later(): Future[EventStream[Seq[Fountain]]] = Future.successful(EventStream.empty)

  @GET @Path("/view") @Public @UseView(NotebookId)
  def underView(): EventStream[Notebook] = EventStream.empty

@Path("/commands")
class Commands:
  @POST @Path("/invite") @Consumes("application/json") @Produces("text/plain") @Public
  def invite(@Valid invitation: Invitation): String = s"invited ${invitation.email} with ${invitation.seats} seats"

  @GET @Path("/page") @Produces("text/plain") @Public
  def page(@Valid @BeanParam paging: Paging): String = s"page ${paging.page} of size ${paging.size}"

  /** The application's own `violations.orThrow()`, answered as stage 6's are. */
  @POST @Path("/check") @Consumes("application/json") @Produces("text/plain") @Public
  def check(invitation: Invitation): String =
    Main.validator.validate(invitation).orThrow()
    "checked"

// --- Deployed alone: what the deployment refuses

/** A view of another class, a prepared change without a loader, `@Valid` on a query parameter, no policy. */
@Path("/broken")
class BrokenResource:
  @GET @Path("/other-root") @Produces("application/json") @Public @UseView(UserNames)
  def otherRoot(): BlogPost = Store.posts("1")

  @PUT @Path("/comments/{id}") @Consumes("application/json") @Public
  def edit(@PathParam("id") change: PreparedChange[Invitation]): Unit = ()

  @GET @Path("/query") @Produces("text/plain") @Public
  def query(@Valid @QueryParam("q") q: String): String = q

  @GET @Path("/unguarded") @Produces("text/plain")
  def unguarded(): String = "open"

/** What the mapper has no form for (C171): a class without a descriptor. */
@unreflected final class Fountain(val pages: Int)

/** With such a member. */
final class Notebook(var id: String = "", var ink: Option[Fountain] = None)

/** With a class of that kind two steps down. */
final class Shelf(var name: String = "", var notebooks: Map[String, Vector[Notebook]] = Map.empty)

final case class Shelved[T](items: Seq[T], total: Int)

object NotebookId extends ViewOf[Notebook]:
  val view: View[Notebook] = View[Notebook](_.id)

/** Results and bodies the mapper cannot map (C171), and the same types where it is not the mapper that is asked. */
@Path("/unmapped")
class UnmappedResource:
  @GET @Path("/result") @Produces("application/json") @Public
  def result(): Notebook = new Notebook()

  @GET @Path("/undeclared") @Public
  def undeclared(): Future[Option[Shelf]] = Future.successful(None)

  @GET @Path("/element") @Produces("application/problem+json") @Public
  def element(): Shelved[Notebook] = Shelved(Nil, 0)

  @GET @Path("/bare") @Produces("application/json") @Public
  def bare(): Fountain = new Fountain(1)

  @GET @Path("/bare/other") @Produces("application/json") @Public
  def bareAgain(): Seq[Fountain] = Nil

  @GET @Path("/view") @Produces("application/json") @Public @UseView(NotebookId)
  def underView(): Notebook = new Notebook()

  @POST @Path("/body") @Consumes("application/json") @Public
  def body(notebook: Notebook): Unit = ()

  @PUT @Path("/change") @Consumes("application/json") @Public
  def change(notebook: PreparedChange[Notebook]): Unit = ()

  @GET @Path("/text") @Produces("text/plain") @Public
  def asText(): String = "written by another writer"

  @GET @Path("/anything") @Produces("application/json") @Public
  def anything(): Any = "of the value's class"

/** The types [[NotebookText]] reads and writes: never the mapper's. */
@Path("/other-writer")
class OtherWriterResource:
  @GET @Path("/declared") @Produces("text/plain") @Public
  def declared(): Notebook = new Notebook("1")

  @GET @Path("/undeclared") @Public
  def undeclared(): Notebook = new Notebook("2")

  @PUT @Public
  def body(notebook: Notebook): Unit = ()

/** The one that is asked for JSON all the same, and the mapper would answer. */
@Path("/both-writers")
class BothWritersResource:
  @GET @Produces("text/plain", "application/json") @Public
  def both(): Notebook = new Notebook("3")

@Consumes("text/plain") @Produces("text/plain")
class NotebookText extends MessageBodyReader[Notebook], MessageBodyWriter[Notebook]:
  def isReadable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean = true
  def readFrom(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: java.io.InputStream): Notebook =
    new Notebook(new String(entityStream.readAllBytes(), "UTF-8"))
  def isWriteable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean = true
  def writeTo(value: Notebook, tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: java.io.OutputStream): Unit =
    entityStream.write(value.id.getBytes("UTF-8"))

/** Inherited methods of a generic class (C171): what `T` is, the class below says. */
abstract class Shelves[T]:
  @GET @Produces("application/json") @Public
  def all(): Seq[T] = Nil
  @GET @Path("/page") @Produces("application/json") @Public
  def page(): Shelved[T] = Shelved(Nil, 0)
  @POST @Consumes("application/json") @Public
  def add(value: T): Unit = ()

@Path("/shelves/users")
class UserShelves extends Shelves[User]

@Path("/shelves/notebooks")
class NotebookShelves extends Shelves[Notebook]

/** A resource whose constructor takes the request: the invoker cannot make it outside one. */
@Path("/scoped")
class Scoped(@HeaderParam("X-Tenant") tenant: String):
  @GET @Produces("text/plain") @Public
  def tenantName(): String = tenant
