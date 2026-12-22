package com.anjunar.scalaee.rs.tests.mapper

import scala.concurrent.Future
import scala.util.control.NonFatal

import com.anjunar.scalaee.json.Json
import com.anjunar.scalaee.json.mapper.JsonMapper
import com.anjunar.scalaee.json.mapper.spi.AccessControl
import com.anjunar.scalaee.json.mapper.validation.*
import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.client.{Client, Entity, RestClient}
import com.anjunar.scalaee.rs.core.Response
import com.anjunar.scalaee.rs.json.ProblemDetails
import com.anjunar.scalaee.rs.json.mapper.*
import com.anjunar.scalaee.rs.runtime.{Links, RestApplication, RestApplicationBuilder}
import com.anjunar.scalaee.rs.runtime.memory.MemoryResponse
import com.anjunar.scalaee.rs.sse.EventHub
import com.anjunar.scalaee.rs.testkit.{ClientContracts, RestTestKit, RestTestServer}
import com.anjunar.scalaee.rs.validation.ValidationFeature
import com.anjunar.scalaee.validation.{ValidatorFactory, Validator}

// RS5's conformance program (docs/ARCHITECTURE.md 18.2, mapperCheck): the mapper's glue and the validation module on
// the test kit, the application's BlogPostController as a test, the client's half with @UseView and problems read back,
// the invoker and typed links (10.7), the comparison of a client trait with the model, and a document of 10 MB.
// One section per scenario; the same log on HotSpot, in a native image and on Node.js (JavaScript, WebAssembly).

/** The client's copy of the controller's contract (11.3): the views it reads and writes with (11.6). */
@RestClient @Path("/blog/posts/post")
trait BlogPostApi:
  @GET @Path("/{id}") @Produces("application/json") @UseView(PostSummary)
  def summary(@PathParam("id") id: String): BlogPost

  @GET @Path("/{id}") @Produces("application/json") @UseView(FullPost)
  def read(@PathParam("id") id: String): BlogPost

  @POST @Consumes("application/json") @Produces("application/json") @UseView(FullPost)
  def create(@HeaderParam("X-User") user: String, @UseView(NewPost) post: BlogPost): BlogPost

/** A trait that has drifted from the server: a verb, a template, a query parameter and a media type the server does
  * not have.
  */
@RestClient @Path("/blog/posts")
trait DriftedApi:
  @GET @Produces("application/json")
  def list(@QueryParam("tag") tag: String, @QueryParam("sort") sort: String): Seq[BlogPost]

  @DELETE @Path("/preview")
  def preview(): Unit

  @GET @Path("/post/{id}/history") @Produces("application/json")
  def history(@PathParam("id") id: String): Seq[BlogPost]

  @GET @Path("/post/{id}") @Produces("application/xml")
  def asXml(@PathParam("id") id: String): String

object Main:
  // The mapper as the application builds it: validation per object through the bridge, its resolver over the store.
  private val builder = JsonMapper.builder.access(AccessControl.permitAll).resolver(new StoreResolver).identity[BlogPost](_.id).identity[User](_.id)
  private val factory = ValidatorFactory.builder.forMapper(builder).build()
  val mapper: JsonMapper = builder.validation(factory).build()
  /** Validation's own validator, for stage 6 and the application's `orThrow()` (12.5). */
  val validator: Validator = ValidatorFactory.default.validator

  private def descriptor[T](using t: TypeToken[T]): ClassDescriptor[?] =
    t.tpe.classSymbol.flatMap(Reflection.registry.bySymbol).getOrElse(sys.error("not described: " + t.tpe.show))

  private def feature: JsonMapperFeature =
    JsonMapperFeature(mapper).loader(new StoreLoader).check(new VersionCheck).preparation(new LoggedPreparation)

  private def application(resources: ClassDescriptor[?]*): RestApplicationBuilder =
    RestApplication.builder
      .path("api")
      .resources(resources*)
      .providers(descriptor[VersionConflicts], descriptor[HeaderAuthentication], descriptor[Policies], descriptor[OnePolicy])
      .register(feature)
      .register(ValidationFeature(validator))

  private def blog: RestApplicationBuilder =
    application(descriptor[BlogPostController], descriptor[BlogPostsController], descriptor[Commands], descriptor[Scoped])

  /** The commands behind a mapper that validates nothing, so that stage 6 validates them (12.5). */
  private def commands: RestApplicationBuilder =
    RestApplication.builder
      .path("api")
      .resources(descriptor[Commands])
      .providers(descriptor[HeaderAuthentication], descriptor[Policies], descriptor[OnePolicy])
      .register(JsonMapperFeature(JsonMapper.permitAll))
      .register(ValidationFeature(validator))

  private val Admin  = "X-User" -> "ada;admin"
  private val Reader = "X-User" -> "bob;reader"
  private val JsonType = "content-type" -> "application/json"

  private var timing = false

  def main(args: Array[String]): Unit =
    timing = ProgramArguments.of(args).contains("--timing")
    Seq(
      "rs5-deployment" -> (() => deployment()),
      "json-types"     -> (() => jsonTypes()),
      "rs5-read"       -> (() => read()),
      "rs5-create"     -> (() => create()),
      "rs5-update"     -> (() => update()),
      "rs5-validation" -> (() => validation()),
      "rs5-client"     -> (() => client()),
      "rs5-contracts"  -> (() => contracts()),
      "rs5-invoker"    -> (() => invoker()),
      "rs5-links"      -> (() => links()),
      "rs5-large"      -> (() => large()),
      "one-contract"   -> (() => oneContract()),
      "access-turn"    -> (() => accessTurn()),
      "read-view"      -> (() => readView()),
      "not-json"       -> (() => notJson()),
      "event-streams"  -> (() => eventStreams())
    ).foreach { (name, body) =>
      println(s"=== $name")
      Store.reset()
      Events.take()
      try body()
      catch case NonFatal(t) => println(s"FAIL ${t.getClass.getSimpleName}: ${t.getMessage}")
    }

  private def line(label: String)(body: => Any): Unit =
    val text =
      try String.valueOf(body)
      catch case NonFatal(t) => s"${t.getClass.getSimpleName}: ${t.getMessage}"
    println(s"$label -> $text")
    events()

  private def events(): Unit =
    val e = Events.take()
    if e.nonEmpty then println(s"  events: ${e.mkString("; ")}")

  private def show(r: MemoryResponse): String =
    val kind = r.header("content-type").fold("")(t => s" [$t]")
    s"${r.status}$kind${if r.body.isEmpty then "" else " " + r.text}"

  private def call(server: RestTestServer, method: String, target: String, body: String = "", headers: Seq[(String, String)] = Nil): MemoryResponse =
    val sent = if body.isEmpty then headers else JsonType +: headers
    val r    = server.call(method, target, if body.isEmpty then null else body.getBytes("UTF-8"), sent).result.get
    println(s"$method $target${headers.map((n, v) => s" [$n: $v]").mkString}${if body.isEmpty then "" else " " + body}")
    println(s"  -> ${show(r)}")
    events()
    r

  private def post(p: BlogPost): String =
    s"BlogPost(id=${p.id}, title=${p.title}, slug=${p.slug}, text=${p.text.take(20)}, tags=${p.tags.mkString("[", ",", "]")}, author=${p.author.fold("-")(_.name)}, version=${p.version})"

  // --- Scenarios

  /** What the module supplies per parameter, and what the deployment refuses: a view of another class, a prepared
    * change without a loader, `@Valid` where nothing validates, a method without one policy.
    */
  private def deployment(): Unit =
    val d = blog.deploy()
    for m <- d.model.methods do println(s"$m (${m.parameters.map(p => s"${p.name}: ${p.source.describe}").mkString(", ")})")
    println(s"problems: ${if d.problems.isEmpty then "none" else d.problems.mkString("; ")}")
    println("BrokenResource, deployed alone:")
    val broken = application(descriptor[BrokenResource]).deploy()
    broken.problems.foreach(p => println(s"  problem: $p"))

  /** Every type the mapper would read or write has a JSON form (C171): one problem for each cause, at the first method,
    * the others named; nothing where another provider reads or writes the type; a generic class's methods with the
    * type its subclass gives.
    */
  private def jsonTypes(): Unit =
    def problems(name: String, builder: com.anjunar.scalaee.rs.runtime.RestApplicationBuilder): Unit =
      val found = builder.deploy().problems
      println(s"$name: ${if found.isEmpty then "no problem" else ""}")
      found.foreach(p => println(s"  problem: $p"))
    problems("UnmappedResource", application(descriptor[UnmappedResource]))
    problems("OtherWriterResource", application(descriptor[OtherWriterResource]).register(new NotebookText))
    problems("OtherWriterResource without its writer", application(descriptor[OtherWriterResource]))
    problems("BothWritersResource", application(descriptor[BothWritersResource]).register(new NotebookText))
    problems("UserShelves", application(descriptor[UserShelves]))
    problems("NotebookShelves", application(descriptor[NotebookShelves]))

  /** Entities by their ids through the loader; the method's view, a collection's, a later result's; a policy. */
  private def read(): Unit =
    val s = RestTestKit.deploy(blog)
    call(s, "GET", "/api/blog/posts/post/1")
    call(s, "GET", "/api/blog/posts/post/9")
    call(s, "GET", "/api/blog/posts/post/slug/second")
    call(s, "GET", "/api/blog/posts/post/slug/none")
    call(s, "GET", "/api/blog/posts?tag=scala&limit=1")
    call(s, "GET", "/api/blog/posts")
    call(s, "GET", "/api/blog/posts/later/2")
    call(s, "GET", "/api/blog/posts/post/1/editor")
    call(s, "GET", "/api/blog/posts/post/1/editor", headers = Seq(Reader))
    call(s, "GET", "/api/blog/posts/post/1/editor", headers = Seq(Admin))
    line("reports")(s.reports.size)

  /** A prepared change of a new post: the narrower view read, the full one answered (C50); problems in the mapper's
    * form; a plain entity through the body reader with the method's view.
    */
  private def create(): Unit =
    val s = RestTestKit.deploy(blog)
    call(s, "POST", "/api/blog/posts/post", """{"id":"77","title":"Third post","text":"New","tags":["new"],"author":{"id":"u2"},"version":9}""", Seq(Admin))
    call(s, "GET", "/api/blog/posts/post/3")
    call(s, "POST", "/api/blog/posts/post", """{"title":"Fourth","author":{"id":"u9"}}""", Seq(Admin))
    call(s, "POST", "/api/blog/posts/post", """{"title":"","text":"blank"}""", Seq(Admin))
    call(s, "POST", "/api/blog/posts/post", """{"title":5,"tags":["a",null]}""", Seq(Admin))
    call(s, "POST", "/api/blog/posts/post", """{"title":""", Seq(Admin))
    call(s, "POST", "/api/blog/posts/post", """{"title":"Not mine"}""", Seq(Reader))
    call(s, "POST", "/api/blog/posts/preview", """{"title":"Draft","tags":["x"],"version":3}""")
    call(s, "POST", "/api/blog/posts/preview", """{"title":"A title that is far too long for the constraint on it"}""")
    line("posts")(Store.posts.values.map(post).mkString("; "))

  /** The security review's RS-2: a body for a prepared change that the request does not call JSON is refused, 415, as a
    * reader refuses it: a page of another site can send `text/plain` and a form without asking this server first.
    */
  private def notJson(): Unit =
    val s    = RestTestKit.deploy(application(descriptor[LooseResource], descriptor[BlogPostController]))
    val body = """{"id":"1","title":"From another site","version":1}"""
    def sent(method: String, target: String, kind: Option[String]): Unit =
      val r = s.call(method, target, body.getBytes("UTF-8"), Admin +: kind.map("content-type" -> _).toSeq).result.get
      println(s"$method $target, ${kind.fold("no content type")(k => s"as $k")} -> ${show(r)}")
      events()
    for kind <- Seq(Some("text/plain"), Some("application/x-www-form-urlencoded"), Some("multipart/form-data; boundary=x"), Some("*/*"), None) do
      sent("PUT", "/api/loose/1", kind)
    sent("PUT", "/api/blog/posts/post/1", Some("text/plain"))
    line("post 1")(post(Store.posts("1")))
    sent("PUT", "/api/loose/1", Some("application/merge-patch+json; charset=UTF-8"))
    line("post 1")(post(Store.posts("1")))

  /** A prepared change on the post a path parameter names: loaded first, 404 before the body; the version check of
    * the application (C47); a stale change 409; a delete.
    */
  private def update(): Unit =
    val s = RestTestKit.deploy(blog)
    call(s, "PUT", "/api/blog/posts/post/1", """{"id":"1","title":"First, changed","tags":["scala"],"author":{"id":"u2"},"version":1}""", Seq(Admin))
    call(s, "PUT", "/api/blog/posts/post/1", """{"title":"Stale","version":1}""", Seq(Admin))
    call(s, "PUT", "/api/blog/posts/post/1", """{"title":"Without a version"}""", Seq(Admin))
    call(s, "PUT", "/api/blog/posts/post/9", """{"title":"Nobody's","version":1}""", Seq(Admin))
    call(s, "PUT", "/api/blog/posts/post/1", """{"title":"","version":2}""", Seq(Admin))
    call(s, "PUT", "/api/blog/posts/raced/2", """{"title":"Mine","version":4}""")
    call(s, "GET", "/api/blog/posts/post/2")
    call(s, "DELETE", "/api/blog/posts/post/2", headers = Seq(Admin))
    call(s, "GET", "/api/blog/posts/post/2")
    line("posts")(Store.posts.values.map(post).mkString("; "))

  /** Stage 6 (12.5): `@Valid` on an entity and on a bean parameter; the application's own `orThrow()`; behind the
    * application's mapper, which validates what it reads before stage 6 (JM 10).
    */
  private def validation(): Unit =
    val s = RestTestKit.deploy(commands)
    call(s, "POST", "/api/commands/invite", """{"email":"ada@example.org","seats":2}""")
    call(s, "POST", "/api/commands/invite", """{"email":" ","seats":9}""")
    call(s, "GET", "/api/commands/page?page=2&size=10")
    call(s, "GET", "/api/commands/page?page=0&size=99")
    call(s, "POST", "/api/commands/check", """{"email":"","seats":0}""")
    val r = call(s, "POST", "/api/commands/invite", """{"seats":0}""")
    line("read back")(MappedProblems.of(Json.parse(r.text)).all.map(p => s"${p.pathText} ${p.code} ${p.constraint}: ${p.message}").mkString("; "))
    println("behind the application's mapper:")
    call(RestTestKit.deploy(blog), "POST", "/api/commands/invite", """{"email":" ","seats":9}""")

  /** The client's half (11.6): `@UseView` on a trait's methods and its entity, an answer merged into an object, and a
    * failure's problems read back.
    */
  private def client(): Unit =
    val s      = RestTestKit.deploy(blog)
    val client = s.clientBuilder.register(JsonMapperFeature(mapper)).build()
    val api    = client.target(s.baseUri.toString).proxy[BlogPostApi]
    line("summary(1)")(post(api.summary("1")))
    line("read(2)")(post(api.read("2")))
    val draft = new BlogPost("", "Client post", "", "From the client", Vector("client"), Some(Store.users("u1")), 7)
    line("create")(post(api.create("ada;admin", draft)))
    line("stored")(post(Store.posts("3")))
    val blank = new BlogPost("", "", "", "", Vector.empty, None, 0)
    try api.create("ada;admin", blank)
    catch
      case e: WebApplicationException =>
        line("failure")(s"${e.getClass.getSimpleName} ${e.response.status}")
        line("problems")(MappedProblems.of(e).all.map(p => s"${p.pathText} ${p.code}: ${p.message}").mkString("; "))
        line("document")(ProblemDetails.fromJson(e.response.readEntity[Json]).map(d => s"${d.status} ${d.problemType} ${d.instance.getOrElse("-")}"))
    val held = new BlogPost("1", "Old title", "", "old", Vector.empty, None, 0)
    val same = client.target(s.baseUri.toString).path("blog/posts/post/1").request().mergeInto(held).get[BlogPost]
    line("mergeInto")(s"${same eq held} ${post(held)}")
    val r = client.target(s.baseUri.toString).path("blog/posts/post/9").request().get[Response]
    line("404 as a response")(s"${r.status} ${MappedProblems.of(r).all.size} problems")

  /** A trait compared with the server's model (11.3 [E]). */
  private def contracts(): Unit =
    val s = RestTestKit.deploy(blog)
    val client = s.clientBuilder.register(JsonMapperFeature(mapper)).build()
    line("BlogPostApi")(ClientContracts.compare[BlogPostApi](s.application.model, client, "/api") match
      case Seq() => "matches"
      case ms    => ms.mkString("; "))
    ClientContracts.compare[DriftedApi](s.application.model, client, "/api").foreach(m => println(s"DriftedApi: $m"))

  /** One trait on both sides (since 1.1, the stack plan's A-RS12): `PostResource` implements `PostContract`, whose
    * path is on a parent trait, and a client calls the same trait through its deferred calls (A-RS10): an entity as path
    * parameter sent as its identity, a bean parameter, plain parameters, a Future, a policy, a 404; the server's model
    * and the client's plan of the trait side by side.
    */
  private def oneContract(): Unit =
    val s      = RestTestKit.deploy(application(descriptor[PostResource]))
    val client = s.clientBuilder.register(JsonMapperFeature(mapper)).build()
    val posts  = client.target(s.baseUri.toString).calls[PostContract]
    def done[T](f: Future[T]): T = client.engine.await(f)
    for m <- s.application.model.methods do println(s"server: $m (${m.parameters.map(p => s"${p.name}: ${p.source.describe}").mkString(", ")})")
    line("read(post 2), the entity as path parameter")(post(done(posts(_.read(Store.posts("2"))))))
    line("list(Some(scala), Paging(1, 1)), a bean parameter")(done(posts(_.list(Some("scala"), new Paging(1, 1)))).map(post).mkString("; "))
    line("list(None, Paging(2, 1))")(done(posts(_.list(None, new Paging(2, 1)))).map(post).mkString("; "))
    line("title(1, upper), plain parameters")(done(posts(_.title("1", true))))
    line("later(post 1), a Future on both sides")(post(done(posts(_.later(Store.posts("1"))))))
    line("title(9), no such post")(done(posts(_.title("9", false))))
    line("delete(post 1) without a user")(done(posts(_.delete(Store.posts("1")))))
    val unsaved = new BlogPost("", "Unsaved", "", "", Vector.empty, None, 0)
    line("read(an object without an identity)")(post(done(posts(_.read(unsaved)))))
    // A-RS11: a create, and a save in the owner's form, the client working on its own copy of what it read.
    line("create(a new post), the body read new")(post(done(posts(_.create(new BlogPost("", "Third", "", "New", Vector("rest"), None, 0))))))
    val copy = done(posts(_.read(Store.posts("2"))))
    line("read(post 2), the client's own copy")(post(copy))
    copy.title = "Second, edited"
    val saved = done(posts(_.save(copy, copy)))
    line("save(post 2, its title changed), the whole object")(post(saved))
    line("  stored")(post(Store.posts("2")))
    saved.author = None
    line("save(the answer, its author cleared)")(post(done(posts(_.save(saved, saved)))))
    line("save(the first copy again), a stale version")(done(posts(_.save(copy, copy))))
    val now = Store.posts("2").version
    call(s, "PUT", "/api/one/posts/2", s"""{"title":"Strict","version":$now,"rating":5}""")
    call(s, "PUT", "/api/one/posts/2", s"""{"id":"1","version":$now}""")
    line("  stored")(post(Store.posts("2")))
    // The mapper's own version (JM 6.8, Builder.version): a stale document is its problem stale, a conflict.
    val versioned = JsonMapper.builder.access(AccessControl.permitAll).resolver(new StoreResolver)
      .identity[BlogPost](_.id).identity[User](_.id).version[BlogPost](_.version).build()
    val v = RestTestKit.deploy(RestApplication.builder.path("api").resources(descriptor[PostResource])
      .providers(descriptor[HeaderAuthentication], descriptor[Policies], descriptor[OnePolicy])
      .register(JsonMapperFeature(versioned).loader(new StoreLoader)))
    call(v, "PUT", "/api/one/posts/2", """{"title":"Late","version":1}""")
    call(v, "PUT", "/api/one/posts/2", s"""{"title":"In time","version":$now}""")

  /** The access control's turn before a call (since 1.1, Property's XR-PP-C2; JM 11.6 point 9): the feature awaits
    * `prepareAsync` before the writer and before a merge into a loaded post, within the request, and the mapper's own
    * turn follows in the call. Held until the test releases it, as the Property Policy's loaders on Node.js; done at
    * once, as on the JVM; failed; and a binder that cannot wait refuses a turn that waits.
    */
  private def accessTurn(): Unit =
    val access  = new TurnAccess
    val turning = JsonMapper.builder.access(access).resolver(new StoreResolver).identity[BlogPost](_.id).identity[User](_.id).build()
    def deploy(f: JsonMapperFeature): RestTestServer =
      RestTestKit.deploy(RestApplication.builder.path("api").resources(descriptor[PostResource])
        .providers(descriptor[HeaderAuthentication], descriptor[Policies], descriptor[OnePolicy]).register(f))
    val waiting = deploy(JsonMapperFeature(turning).loader(new LaterLoader))
    val now     = deploy(JsonMapperFeature(turning).loader(new StoreLoader))
    for (label, s) <- Seq("waiting" -> waiting, "now" -> now); m <- s.application.model.methods if m.method.name == "save" do
      println(s"$label: $m (${m.parameters.map(p => s"${p.name}: ${p.source.describe}").mkString(", ")})")
    def held(server: RestTestServer, method: String, target: String, body: String = ""): Unit =
      val x = server.call(method, target, if body.isEmpty then null else body.getBytes("UTF-8"), if body.isEmpty then Nil else Seq(JsonType))
      println(s"$method $target${if body.isEmpty then "" else " " + body}")
      var rounds = 0
      while x.result.isEmpty && rounds < 5 do
        val e = Events.take()
        println(s"  waiting${if e.isEmpty then "" else s"; events: ${e.mkString("; ")}"}")
        println(s"  released ${access.release()}")
        server.runQueued()
        rounds += 1
      println(s"  -> ${x.result.fold("no answer")(show)}")
      events()
    def reported(server: RestTestServer): Unit =
      line("  reported")(server.reports.lastOption.fold("-")(t => s"${t.getClass.getSimpleName}: ${t.getMessage}"))
    access.mode = "held"
    held(waiting, "GET", "/api/one/posts/1")
    held(waiting, "GET", "/api/one/posts?page=1&size=2")
    held(waiting, "PUT", "/api/one/posts/2", s"""{"title":"Turned","version":${Store.posts("2").version}}""")
    access.mode = "now"
    call(now, "PUT", "/api/one/posts/2", s"""{"title":"Turned now","version":${Store.posts("2").version}}""")
    access.mode = "held"
    held(now, "PUT", "/api/one/posts/2", s"""{"title":"Refused","version":${Store.posts("2").version}}""")
    reported(now)
    access.release()
    access.mode = "fails"
    call(waiting, "GET", "/api/one/posts/1")
    reported(waiting)
    line("  stored")(post(Store.posts("2")))

  /** Streams of events (since 1.2, 8.6): each event written by the mapper under the method's view, after the access
    * control's turn for it, and read by the client's; a type the mapper cannot map refused at the deployment.
    */
  private def eventStreams(): Unit =
    val access  = new TurnAccess
    val turning = JsonMapper.builder.access(access).resolver(new StoreResolver).identity[BlogPost](_.id).identity[User](_.id).build()
    val s = RestTestKit.deploy(RestApplication.builder.path("api").resources(descriptor[PostFeedResource], descriptor[PostResource])
      .providers(descriptor[HeaderAuthentication], descriptor[Policies], descriptor[OnePolicy])
      .register(JsonMapperFeature(turning).loader(new StoreLoader)))
    PostFeedResource.hub = new EventHub[BlogPost]
    val hub  = PostFeedResource.hub
    val open = s.call("GET", "/api/feed/posts")
    /** What came since the last time, without the ids, which differ from run to run. */
    var seen = 0
    def came(): String =
      val text  = open.partial.fold("")(_.text)
      val since = text.drop(seen).linesIterator.filterNot(l => l.isEmpty || l.startsWith("id:")).mkString(" / ")
      seen = text.length
      if since.isEmpty then "nothing" else since
    line("GET /api/feed/posts")(came())
    hub.publish(Store.posts("1"))
    s.runQueued()
    line("post 1 published")(came())
    events()
    access.mode = "held"
    hub.publish(Store.posts("2"))
    hub.publish(Store.posts("1"), Some("again"))
    s.runQueued()
    line("two more, the first waits for its turn")(came())
    line("released")({ access.release(); s.runQueued(); came() })
    line("released")({ access.release(); s.runQueued(); came() })
    events()
    access.mode = "fails"
    hub.publish(Store.posts("2"))
    s.runQueued()
    line("a turn that fails")(s"${came()}; ${if open.result.isDefined then "the response is over" else "still open"}, ${hub.readers} open")
    line("  reported")(s.reports.lastOption.fold("-")(t => s"${t.getClass.getSimpleName}: ${t.getMessage}"))
    access.mode = "now"
    Events.take()

    val client = s.clientBuilder.register(JsonMapperFeature(mapper)).build()
    var heard  = Vector.empty[BlogPost]
    client.target(s.baseUri.toString).calls[PostFeed].events(_.posts()).foreach(p => heard = heard :+ p)
    hub.publish(Store.posts("2"))
    s.runQueued()
    line("the client's")(heard.map(post).mkString("; "))
    val posts = client.target(s.baseUri.toString).calls[PostContract]
    line("save(it), read under PostSummary, sent under FullPost")(post(client.engine.await(posts(_.save(heard.head, heard.head)))))
    client.close()
    s.runQueued()
    line("the client is closed")(s"${hub.readers} open")
    println("events the mapper cannot map:")
    application(descriptor[UnmappedEvents]).deploy().problems.foreach(p => println(s"  problem: $p"))

  /** A client's save under a wider view than its read's (since 1.1, F-ER-1, the owner's decision of 2026-12-08): each
    * object the client reads keeps its view, and a body under a view that selects more is refused before it is sent;
    * what the read carried, the answer of a save, and an object the client made itself are sent.
    */
  private def readView(): Unit =
    val s      = RestTestKit.deploy(application(descriptor[PostResource]))
    val client = s.clientBuilder.register(JsonMapperFeature(mapper)).build()
    val posts  = client.target(s.baseUri.toString).calls[PostContract]
    def done[T](f: Future[T]): T = client.engine.await(f)
    val row = done(posts(_.list(None, new Paging(2, 1)))).head
    line("list(page 2 of 1), a row under PostSummary")(post(row))
    line("save(the row), sent under FullPost")(post(done(posts(_.save(row, row)))))
    val later = done(posts(_.later(Store.posts("2"))))
    line("later(post 2), under PostSummary")(post(later))
    line("save(it), sent under FullPost")(post(done(posts(_.save(later, later)))))
    line("  stored")(post(Store.posts("2")))
    val whole = done(posts(_.read(Store.posts("2"))))
    whole.title = "Read whole"
    val saved = done(posts(_.save(whole, whole)))
    line("save(post 2 read under FullPost)")(post(saved))
    saved.title = "The answer"
    line("save(the answer, read under FullPost)")(post(done(posts(_.save(saved, saved)))))
    val made = new BlogPost("2", "Made here", "second", "Made", Vector("scala"), None, Store.posts("2").version)
    line("save(an object the client made)")(post(done(posts(_.save(made, made)))))
    line("  stored")(post(Store.posts("2")))

  /** A resource method called outside HTTP (10.7 [E]): by position, with stage 6, without filters or mappers. */
  private def invoker(): Unit =
    val app = blog.build()
    def method(name: String) = app.model.methods.find(_.method.name == name).get
    line("read")(post(app.invoker(method("read")).invoke(Store.posts("1")).asInstanceOf[BlogPost]))
    line("list")(app.invoker(method("list")).invoke(Some("scala"), 10).asInstanceOf[Seq[BlogPost]].map(_.title).mkString(", "))
    line("later")(app.invoker(method("later")).invoke(Store.posts("2")).asInstanceOf[scala.concurrent.Future[BlogPost]].value.map(_.map(post)))
    line("invite")(app.invoker(method("invite")).invoke(new Invitation("ada@example.org", 2)))
    line("invite, invalid")(app.invoker(method("invite")).invoke(new Invitation("", 9)))
    line("editor, no policy outside HTTP")(post(app.invoker(method("editor")).invoke(Store.posts("2")).asInstanceOf[BlogPost]))
    line("delete")(app.invoker(method("delete")).invoke(Store.posts("2")) match { case () => "no result"; case other => other })
    line("wrong arity")(app.invoker(method("read")).invoke())
    line("constructor from the request")(app.invoker(method("tenantName")).invoke())
    line("readBySlug, an exception")(app.invoker(method("readBySlug")).invoke("none"))

  /** Links typed by a method reference (10.7 [E]). */
  private def links(): Unit =
    val app  = blog.build()
    val post = Store.posts("1")
    line("read")(app.link(Links.to[BlogPostController](_.read(post))))
    line("readBySlug")(app.link(Links.to[BlogPostController](_.readBySlug("a b/c"))))
    line("editor")(app.link(Links.to[BlogPostController](_.editor(post))))
    line("list")(app.link(Links.to[BlogPostsController](_.list(Some("scala"), 5))))
    line("list, none")(app.link(Links.to[BlogPostsController](_.list(None, 10))))
    line("update without its target")(app.link(Links.to[BlogPostController](_.update(null))))
    line("update")(app.link(Links.to[BlogPostController](_.update(null)).variable("id", post)))
    line("delete")(app.link(Links.to[BlogPostController](_.delete(post))))
    line("page, a bean parameter")(app.link(Links.to[Commands](_.page(new Paging(2, 10)))))
    line("page, no bean")(app.link(Links.to[Commands](_.page(null))))
    line("not deployed")(app.link(Links.to[BrokenResource](_.unguarded())))
    line("policy of the link")(app.link(Links.to[BlogPostController](_.delete(post))).method.annotations.flatMap(_.instance).map(_.getClass.getSimpleName).mkString(", "))

  /** A document of 10 MB (18.2 RS5): read whole by the floor, parsed, read through the mapper with the method's view,
    * written back. Timings only with `--timing`, which the golden log does not have.
    */
  private def large(): Unit =
    val s    = RestTestKit.deploy(blog)
    val text = "x" * (10 * 1000 * 1000)
    val body = s"""{"title":"Large","text":"$text","tags":["big"]}"""
    line("document bytes")(body.length)
    val start = System.nanoTime()
    val r     = s.call("POST", "/api/blog/posts/preview", body.getBytes("UTF-8"), Seq(JsonType)).result.get
    val ms    = (System.nanoTime() - start) / 1000000
    line("answer")(s"${r.status} ${r.header("content-type").getOrElse("-")} ${r.body.length} bytes, streamed ${r.streamed}")
    line("same text")(Json.parse(r.text) match
      case Json.Obj(members) => members.toMap.get("text").collect { case Json.Str(t) => t == text }.getOrElse(false)
      case _                 => false)
    if timing then println(s"  timing: $ms ms for the request")
