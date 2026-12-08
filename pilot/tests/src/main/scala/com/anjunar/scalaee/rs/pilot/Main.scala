package com.anjunar.scalaee.rs.pilot

import java.nio.charset.StandardCharsets.UTF_8
import java.util.UUID

import scala.util.control.NonFatal

import com.anjunar.scalaee.cdi.context.RequestContextController
import com.anjunar.scalaee.cdi.inject.{Produces, Singleton}
import com.anjunar.scalaee.cdi.spi.CDI
import com.anjunar.scalaee.cdi.se.SeContainerInitializer
import com.anjunar.scalaee.http.testing.TestResponse
import com.anjunar.scalaee.json.mapper.WriteOptions
import com.anjunar.scalaee.reflection.{Reflection, Type, TypeToken}
import com.anjunar.scalaee.rs.cdi.{RestCdi, RestCdiExtension}
import com.anjunar.scalaee.rs.runtime.Links
import com.anjunar.scalaee.servlet.cdi.{ServerStartup, ServletCdi}
import com.anjunar.scalaee.servlet.container.Servlets
import com.anjunar.scalaee.servlet.testkit.{ServletTestKit, TestServer}
import com.anjunar.stack.blog.*
import com.anjunar.stack.blog.rest.*
import com.anjunar.stack.platform.Events
import com.anjunar.stack.platform.persistence.Repository
import com.anjunar.stack.platform.rest.PlatformMapper
import com.anjunar.stack.platform.rest.types.{DTO, Table}
import com.anjunar.stack.platform.security.RateLimits

/** The pilot's servers are built by hand on Servlet's test kit; the application would start one with Servlet's
  * automatic start, which this bean switches off, as cdi-tests does.
  */
@Singleton class StartupSettings:
  @Produces def startup: ServerStartup = ServerStartup.Disabled

/** RS7's pilot (docs/ARCHITECTURE.md 18.2, docs/rs7/report.md): the application's blog REST module, eleven of its
  * fourteen files moved onto this server (pilot/blog-rest, the patch pilot/blog-rest.patch), on stand-ins for the
  * platform and the domain (pilot/stand-ins), deployed by CDI and served through Servlet's test kit. The same log on
  * HotSpot, in a native image and on Node.js linked to JavaScript and to WebAssembly; `pilotCheck` compares it with
  * pilot/golden/.
  */
object Main:
  def main(args: Array[String]): Unit =
    val scenarios = Seq[(String, () => Unit)](
      "pilot-deployment"   -> deployment,
      "pilot-service-root" -> serviceRoot,
      "pilot-posts"        -> posts,
      "pilot-post"         -> post,
      "pilot-comments"     -> comments,
      "pilot-rate-limit"   -> rateLimit,
      "pilot-moderation"   -> moderation,
      "pilot-tags"         -> tags,
      "pilot-sections"     -> sections,
      "pilot-sync"         -> sync,
      "pilot-mcp"          -> mcp,
      "pilot-links"        -> links
    )
    for (name, body) <- scenarios do
      println(s"=== $name")
      try body()
      catch case NonFatal(t) => println(s"FAIL ${t.getClass.getSimpleName}: ${t.getMessage}")
      events()

  // --- The seed's ids, in the order BlogData.seed makes them

  private def id(n: Int): String = new UUID(0L, n.toLong).toString
  private val Ada = "ada;Administrator"
  private val Bob = "bob;Member"
  private val Cy  = "cy;Member"
  private val (scala, rest, unused)   = (id(4), id(5), id(6))
  private val (first, second, draft)  = (id(7), id(8), id(9))
  private val (c1, c2, r1, report1)   = (id(10), id(11), id(12), id(13))
  private val (content, section)      = (id(14), id(15))

  private def events(): Unit =
    val e = Events.take()
    if e.nonEmpty then println(s"  events: ${e.mkString("; ")}")

  private def withServer(body: TestServer => Unit): Unit =
    val ids = BlogData.seed()
    RateLimits.reset()
    val container = SeContainerInitializer().initialize()
    try
      val servlets = new ServletCdi(container)
      val info     = RestCdi(container).install(servlets.install(Servlets.deployment.setDeploymentName("blog")))
      val server   = ServletTestKit.deploy(info, autoRun = false)
      body(server)
      if server.errors.nonEmpty then println(s"server errors: ${server.errors.map(e => e.getClass.getSimpleName + ": " + e.getMessage).mkString("; ")}")
      server.stop()
    finally if container.isRunning then container.close()

  /** One request below `/service`; the answer's status, type and text, then what the platform noted. */
  private def call(server: TestServer, method: String, target: String, body: String = "", as: String = "", tenant: String = "blog-site"): TestResponse =
    val headers = Seq("X-Tenant" -> tenant) ++ (if as.isEmpty then Nil else Seq("X-User" -> as)) ++
      (if body.isEmpty then Nil else Seq("Content-Type" -> "application/json"))
    val r = server.request(method, "/service" + target, body.getBytes(UTF_8), headers)
    server.runAll()
    val who = if as.isEmpty then "" else s" [as ${as.takeWhile(_ != ';')}]"
    println(s"$method $target$who${if body.isEmpty then "" else " " + body}")
    val kind = r.header("Content-Type").fold("")(t => s" [$t]")
    println(s"  -> ${if r.complete then r.status.toString else "still open"}$kind${if r.body.size() > 0 then " " + r.text else ""}")
    events()
    r

  private def line(label: String)(value: => Any): Unit =
    val text =
      try String.valueOf(value)
      catch case NonFatal(t) => s"${t.getClass.getSimpleName}: ${t.getMessage}"
    println(s"$label -> $text")
    events()

  // --- Scenarios

  /** The moved module deployed by CDI: its resource methods with what supplies each parameter, its beans and their
    * scopes, problems and warnings.
    */
  private def deployment(): Unit =
    BlogData.seed()
    println(s"seed: users ada, bob, cy ${id(1)}..${id(3)}; tags scala, rest, unused ${scala}..${unused}; posts first, second, draft ${first}..${draft}; comments $c1, $c2; reply $r1; report $report1; section content $content in section $section")
    val container = SeContainerInitializer().initialize()
    try
      val rest = RestCdi(container)
      println(s"problems: ${if rest.deployment.problems.isEmpty then "none" else rest.deployment.problems.mkString("; ")}")
      rest.deployment.warnings.foreach(w => println(s"warning: $w"))
      for m <- rest.application.model.methods.sortBy(_.name) do
        println(s"  $m (${m.parameters.map(p => s"${p.name}: ${p.source.describe}").mkString(", ")})")
      val manager  = container.beanManager
      val registry = Reflection.registry
      for d <- RestCdiExtension.classes(registry).sortBy(_.name) ++ Seq(registry.forClass(classOf[BlogApplicationProvider]).get) do
        val bean = manager.getBeans(Type.Class(d.id)).find(_.beanClass.id == d.id)
        println(s"  ${d.name}: " + bean.fold("not a bean")(b => s"a bean, scope @${b.scope.simpleName}"))
    finally container.close()

  /** The service root: each feature's module for the tenant and the identity, its links by policy. */
  private def serviceRoot(): Unit = withServer { s =>
    call(s, "GET", "/")
    call(s, "GET", "/", as = Bob)
    call(s, "GET", "/", as = Ada)
    call(s, "GET", "/", tenant = "shop-site")
    // The application's position, Seq[DTO]: the generic Table is no candidate there (F-RS7-1, the mapper's 1.0), so
    // the modules above are written; a Table at that position, whose rows the position does not type, is refused.
    line("a Table at the application's position, Seq[DTO]") {
      PlatformMapper.mapper.write(Seq[DTO](new Table[DTO]()), summon[TypeToken[Seq[DTO]]].tpe, null, WriteOptions.default)
    }
  }

  /** The feed and the administration table: a bean parameter with an inherited sort, index and limit, an enum, the
    * rows' links by policy; the administration's actions on a list of ids.
    */
  private def posts(): Unit = withServer { s =>
    call(s, "GET", "/blog/posts")
    call(s, "GET", "/blog/posts?tag=rest")
    call(s, "GET", "/blog/posts?q=post&sort=-title&limit=1&index=1")
    call(s, "GET", "/blog/posts?locale=de", as = Ada)
    call(s, "GET", "/blog/posts?status=SOMETIMES")
    call(s, "GET", "/blog/posts/administration?status=DRAFT", as = Bob)
    call(s, "GET", "/blog/posts/administration?status=DRAFT", as = Ada)
    call(s, "POST", "/blog/posts/administration/actions", s"""{"action":"publish","ids":["$draft"]}""", as = Ada)
    call(s, "GET", "/blog/posts?sort=title")
    call(s, "POST", "/blog/posts/administration/actions", s"""{"action":"shred","ids":["$draft"]}""", as = Ada)
    call(s, "POST", "/blog/posts/administration/actions", """{"action":"publish","ids":["not an id"]}""", as = Ada)
  }

  /** One post: by id through the loader, by slug, a draft, the editor; a prepared change new and on the post the path
    * names, with the platform's version check; a delete.
    */
  private def post(): Unit = withServer { s =>
    call(s, "GET", s"/blog/posts/post/$first")
    call(s, "GET", s"/blog/posts/post/$draft")
    call(s, "GET", s"/blog/posts/post/$draft", as = Ada)
    call(s, "GET", s"/blog/posts/post/${id(99)}")
    call(s, "GET", "/blog/posts/post/not-an-id")
    call(s, "GET", s"/blog/posts/post/$c1")
    call(s, "GET", "/blog/posts/post/slug/second")
    call(s, "GET", s"/blog/posts/post/$first/editor", as = Bob)
    call(s, "POST", "/blog/posts/post", s"""{"title":"Third post","teaser":"New","tags":[{"id":"$scala"}]}""", as = Ada)
    call(s, "POST", "/blog/posts/post", """{"title":"Untagged","tags":[{"id":"nope"}]}""", as = Ada)
    call(s, "PUT", s"/blog/posts/post/$first", """{"title":"First post, changed","version":0}""", as = Ada)
    call(s, "PUT", s"/blog/posts/post/$first", """{"title":"Stale","version":0}""", as = Ada)
    call(s, "PUT", s"/blog/posts/post/$first", """{"title":"Without a version"}""", as = Ada)
    call(s, "PUT", s"/blog/posts/post/${id(99)}", """{"title":"Nobody's","version":0}""", as = Ada)
    call(s, "DELETE", s"/blog/posts/post/$second", as = Ada)
    call(s, "GET", s"/blog/posts/post/$second")
  }

  /** The discussion: rows by visibility with their actions; comments and replies below their post and comment, each
    * operation's parents checked; a closed discussion, an owner's rule, a moderation by an enum in the path, reports.
    */
  private def comments(): Unit = withServer { s =>
    call(s, "GET", s"/blog/posts/post/$first/comments")
    call(s, "GET", s"/blog/posts/post/$first/comments", as = Cy)
    call(s, "GET", s"/blog/posts/post/$first/comments?limit=1", as = Ada)
    call(s, "GET", s"/blog/posts/post/$draft/comments")
    call(s, "POST", s"/blog/posts/post/$first/comment", """{"editor":"Me too"}""")
    call(s, "POST", s"/blog/posts/post/$first/comment", """{"editor":"Me too"}""", as = Bob)
    call(s, "POST", s"/blog/posts/post/$second/comment", """{"editor":"Closed?"}""", as = Bob)
    call(s, "PUT", s"/blog/posts/post/$first/comment/$c1", """{"editor":"Nice post, edited","version":0}""", as = Bob)
    call(s, "PUT", s"/blog/posts/post/$first/comment/$c1", """{"editor":"Not mine","version":1}""", as = Cy)
    call(s, "PUT", s"/blog/posts/post/$second/comment/$c1", """{"editor":"Elsewhere","version":1}""", as = Bob)
    call(s, "POST", s"/blog/posts/post/$first/comment/$c1/reply", """{"editor":"Agreed"}""", as = Cy)
    call(s, "PUT", s"/blog/posts/post/$first/comment/$c1/reply/$r1", """{"editor":"Thanks a lot","version":0}""", as = Ada)
    call(s, "PUT", s"/blog/posts/post/$first/comment/$c2/reply/$r1", """{"editor":"Wrong parent","version":1}""", as = Ada)
    call(s, "POST", s"/blog/posts/post/$first/comment/$c2/moderation/APPROVED", as = Ada)
    call(s, "POST", s"/blog/posts/post/$first/comment/$c2/moderation/MAYBE", as = Ada)
    call(s, "POST", s"/blog/posts/post/$first/comment/$c1/reply/$r1/moderation/REJECTED", as = Ada)
    call(s, "POST", s"/blog/posts/post/$first/comment/$c1/report", """{"reason":"rude"}""", as = Cy)
    call(s, "POST", s"/blog/posts/post/$first/comment/$c1/reply/$r1/report", """{"reason":"off topic"}""", as = Bob)
    call(s, "DELETE", s"/blog/posts/post/$first/comment/$c1/reply/$r1", as = Bob)
    call(s, "DELETE", s"/blog/posts/post/$first/comment/$c1/reply/$r1", as = Ada)
    call(s, "DELETE", s"/blog/posts/post/$first/comment/$c2", as = Ada)
    call(s, "GET", s"/blog/posts/post/$first/comments", as = Ada)
  }

  /** `@RateLimited(bucket = "blog-comments", principal = 10)`, with the configuration's override of 2. */
  private def rateLimit(): Unit = withServer { s =>
    RateLimits.principal("blog-comments") = 2
    for n <- 1 to 3 do call(s, "POST", s"/blog/posts/post/$first/comment", s"""{"editor":"Comment $n"}""", as = Bob)
    call(s, "POST", s"/blog/posts/post/$first/comment/$c1/report", """{"reason":"another bucket's member"}""", as = Bob)
    call(s, "POST", s"/blog/posts/post/$first/comment", """{"editor":"Cy's first"}""", as = Cy)
  }

  /** The moderation queue: a bean parameter that is `null` in a link, items with their dismiss links. */
  private def moderation(): Unit = withServer { s =>
    call(s, "GET", "/blog/moderation", as = Bob)
    call(s, "GET", "/blog/moderation", as = Ada)
    call(s, "POST", s"/blog/moderation/reports/$report1/dismiss", as = Ada)
    call(s, "POST", s"/blog/moderation/reports/$c1/dismiss", as = Ada)
    call(s, "GET", "/blog/moderation", as = Ada)
  }

  /** Tags: a page, a command object validated by the mapper, a version in a command, a rejection of the domain
    * through the module's own exception mapper.
    */
  private def tags(): Unit = withServer { s =>
    call(s, "GET", "/blog/tags")
    call(s, "GET", "/blog/tags?sort=-slug&limit=2")
    call(s, "GET", "/blog/tags/slug/rest")
    call(s, "GET", "/blog/tags/slug/none")
    call(s, "POST", "/blog/tags", """{"slug":"new-tag","name":"New"}""", as = Ada)
    call(s, "POST", "/blog/tags", """{"slug":"Bad Slug","name":"x"}""", as = Ada)
    call(s, "POST", "/blog/tags", """{"slug":"rest","name":"REST again"}""", as = Ada)
    call(s, "POST", "/blog/tags", """{"slug":"mine","name":"Mine"}""", as = Bob)
    call(s, "PUT", s"/blog/tags/$rest", """{"version":0,"name":"Representational state"}""", as = Ada)
    call(s, "PUT", s"/blog/tags/$rest", """{"version":0,"name":"Stale"}""", as = Ada)
    call(s, "PUT", s"/blog/tags/$rest", """{"version":-4,"name":"Negative"}""", as = Ada)
    call(s, "DELETE", s"/blog/tags/$scala", as = Ada)
    call(s, "DELETE", s"/blog/tags/$unused", as = Ada)
    call(s, "GET", "/blog/tags")
  }

  /** The posts section of a structured page: an entity of another feature by its id, a prepared change of the content. */
  private def sections(): Unit = withServer { s =>
    call(s, "GET", s"/content/structured/blog-posts/slot/$section")
    call(s, "GET", s"/content/structured/blog-posts/slot/$first")
    call(s, "GET", s"/content/structured/blog-posts/slot/$section/editor", as = Bob)
    call(s, "PUT", s"/content/structured/blog-posts/$content", """{"heading":"Newest posts","pageSize":3,"version":0}""", as = Ada)
    call(s, "GET", s"/content/structured/blog-posts/slot/$section/editor", as = Ada)
  }

  /** The content sync: actions without a body, a `String` query parameter absent and present, `Option[Boolean]`. */
  private def sync(): Unit = withServer { s =>
    call(s, "POST", "/blog/content-sync/pull", as = Bob)
    call(s, "POST", "/blog/content-sync/pull", as = Ada)
    call(s, "POST", "/blog/content-sync/push", as = Ada)
    call(s, "POST", "/blog/content-sync/push?message=Spring%20cleaning", as = Ada)
    call(s, "POST", "/blog/content-sync/import", as = Ada)
    call(s, "POST", "/blog/content-sync/import?pull=true", as = Ada)
    call(s, "POST", "/blog/content-sync/import?pull=maybe", as = Ada)
    call(s, "POST", "/blog/content-sync/export?push=false", as = Ada)
  }

  /** MCP tools over the moved resource methods through the invoker (10.7 [E]), in a request of the MCP endpoint; and
    * the invoker outside every request, where the request-scoped identity is not active (A-RS7).
    */
  private def mcp(): Unit = withServer { s =>
    call(s, "POST", "/mcp/blog.tags.list", """{"limit":2}""")
    call(s, "POST", "/mcp/blog.tags.list", """{"limit":2}""", as = Bob)
    call(s, "POST", "/mcp/blog.post.read", s"""{"id":"$first"}""", as = Bob)
    call(s, "POST", "/mcp/blog.post.read", s"""{"id":"$draft"}""", as = Bob)
    call(s, "POST", "/mcp/blog.post.read", s"""{"id":"${id(99)}"}""", as = Bob)
    call(s, "POST", "/mcp/blog.tags.create", """{"slug":"mcp","name":"From MCP"}""", as = Bob)
    call(s, "POST", "/mcp/blog.tags.create", """{"slug":"mcp","name":"From MCP"}""", as = Ada)
    call(s, "POST", "/mcp/blog.tags.create", """{"slug":"Not a slug","name":"x"}""", as = Ada)
    call(s, "POST", "/mcp/blog.content-sync.import", """{"pull":true}""", as = Ada)
    call(s, "POST", "/mcp/blog.moderation.queue", "{}", as = Ada)
    call(s, "POST", "/mcp/blog.nothing", "{}", as = Ada)
    val app = com.anjunar.stack.platform.RuntimeContext.application
    def method(c: Class[?], name: String) =
      app.model.methods.find(m => m.method.name == name && m.resource.descriptor.name == c.getSimpleName).get
    println("outside every request:")
    line("  tags list")(app.invoker(method(classOf[BlogTagsController], "list")).invoke(new BlogTagSearch).asInstanceOf[com.anjunar.stack.platform.process.Page[BlogTag]].items.map(_.slug).mkString(", "))
    val read = app.invoker(method(classOf[BlogPostController], "read"))
    line("  read a draft")(read.invoke(Repository.find(UUID.fromString(draft)).get))
    // The caller activates a request context, as a scheduler would (CDI's RequestContextController); anonymous in it.
    val requests = CDI.current.select[RequestContextController].get
    def inRequest(value: => Any): Any =
      val _ = requests.activate()
      try value
      finally requests.deactivate()
    line("  read the first post in a request context of its own")(inRequest(read.invoke(Repository.find(UUID.fromString(first)).get).asInstanceOf[BlogPost].title))
    line("  read a draft in a request context of its own")(inRequest(read.invoke(Repository.find(UUID.fromString(draft)).get)))
  }

  /** Typed links to the moved controllers, as the platform's LinkBuilder resolves them (10.7 [E]). */
  private def links(): Unit = withServer { _ =>
    val app      = com.anjunar.stack.platform.RuntimeContext.application
    val p        = Repository.find(UUID.fromString(first)).get.asInstanceOf[BlogPost]
    val c        = Repository.find(UUID.fromString(c1)).get.asInstanceOf[BlogComment]
    val r        = Repository.find(UUID.fromString(r1)).get.asInstanceOf[BlogCommentReply]
    val slot     = Repository.find(UUID.fromString(section)).get.asInstanceOf[com.anjunar.stack.content.structured.StructuredSection]
    val search   = new BlogPostSearch
    search.tag = Some("scala")
    search.sort = Seq("-title", "slug")
    line("feed")(app.link(Links.to[BlogPostsController](_.list(new BlogPostSearch))))
    line("feed, a tag and two sorts")(app.link(Links.to[BlogPostsController](_.list(search))))
    line("read")(app.link(Links.to[BlogPostController](_.read(p))))
    line("by slug")(app.link(Links.to[BlogPostController](_.readBySlug("a b/c"))))
    line("update")(app.link(Links.to[BlogPostController](_.update(null)).variable("id", p)))
    line("comments")(app.link(Links.to[BlogCommentsController](_.list(p, null))))
    line("update a reply")(app.link(Links.to[BlogCommentController](_.updateReply(p, c, null)).variable("reply", r)))
    line("moderate")(app.link(Links.to[BlogCommentController](_.moderate(p, c, BlogCommentStatus.REMOVED))))
    line("queue")(app.link(Links.to[BlogModerationController](_.queue(null))))
    line("section")(app.link(Links.to[StructuredBlogPostsController](_.public(slot))))
    line("push")(app.link(Links.to[BlogContentSyncController](_.push(Some("a message & more")))))
    line("import")(app.link(Links.to[BlogContentSyncController](_.`import`(Some(true)))))
    line("tag update without the tag")(app.link(Links.to[BlogTagsController](_.update(null, null))))
  }

