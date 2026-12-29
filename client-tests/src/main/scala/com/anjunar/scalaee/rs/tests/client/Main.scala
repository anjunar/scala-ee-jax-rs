package com.anjunar.scalaee.rs.tests.client

import scala.concurrent.duration.*
import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.util.control.NonFatal

import com.anjunar.scalaee.json.*
import com.anjunar.scalaee.json.mapper.JsonMapper
import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.client.*
import com.anjunar.scalaee.rs.client.internal.Proxies
import com.anjunar.scalaee.rs.client.spi.{EngineFailure, EngineRequest}
import com.anjunar.scalaee.rs.common.Streams
import com.anjunar.scalaee.rs.core.{Link, Response}
import com.anjunar.scalaee.rs.json.JsonFeature
import com.anjunar.scalaee.rs.json.mapper.JsonMapperFeature
import com.anjunar.scalaee.rs.sse.{EventReader, EventStream, SseEvent}
import com.anjunar.scalaee.rs.time.JavaTimeParameters

/** The client's conformance program (docs/ARCHITECTURE.md 18.3), ported from RS0's experiment 8: the client against
  * client-tests/server.mjs. The same program on HotSpot and as a native image through the JDK's client, on Node.js (JavaScript, WebAssembly) and in a headless browser through
  * `fetch`. A scenario whose first line is `[per-platform]` has a golden log per host: those are the differences the
  * architecture's 11.5 names, measured. Its traits name no target in `@RestClient`; it makes their proxies itself.
  */
object Main:
  given ExecutionContext = Host.executionContext

  /** In a browser a target is relative to the page's origin (11.5); elsewhere it needs an absolute address. */
  private val base  = if Host.isBrowser then "" else "http://127.0.0.1:47811"
  private val other = "http://127.0.0.1:47812"

  private val mapper = JsonMapper.permitAll

  private def bare(): Client   = ClientBuilder.newBuilder.build()
  private def plain(): Client  = ClientBuilder.newBuilder.register(JsonFeature).build()
  private def mapped(): Client = ClientBuilder.newBuilder.register(JsonMapperFeature(mapper)).build()

  private val scenarios: Seq[(String, () => Future[Unit])] = Seq(
    "fluent"              -> fluent,
    "form"                -> form,
    "mapper"              -> withMapper,
    "merge"               -> merge,
    "status"              -> status,
    "cancel"              -> cancel,
    "timeout"             -> timeout,
    "network"             -> network,
    "waiting-filter"      -> waitingFilter,
    "chain-waiting-first" -> chainWaitingFirst,
    "chain-sync-first"    -> chainSyncFirst,
    "proxy"               -> proxy,
    "proxy-problems"      -> proxyProblems,
    "forbidden-headers"   -> forbiddenHeaders,
    "cookies"             -> cookies,
    "other-origin"        -> otherOrigin,
    "sync"                -> sync,
    "tls"                 -> tls,
    "connect-timeout"     -> connectTimeout,
    "response-limit"      -> responseLimit,
    "no-redirects"        -> noRedirects,
    "close"               -> closing,
    "links"               -> links,
    "proxy-converters"    -> proxyConverters,
    "proxy-beans"         -> proxyBeans,
    "deferred-calls"      -> deferredCalls,
    "streams"             -> streams,
    "http-proxy"          -> httpProxy,
    "trailing-slash"      -> trailingSlash,
    "events"              -> eventStreams,
    "end"                 -> (() => Future.unit)
  )

  def main(args: Array[String]): Unit =
    val program = scenarios.foldLeft(Future.unit) { case (before, (name, body)) =>
      before.flatMap { _ =>
        println(s"=== $name")
        val run =
          try body()
          catch case NonFatal(e) => Future.failed(e)
        run.recover { case NonFatal(e) => println(s"FAIL $name: ${e.getClass.getSimpleName}: ${e.getMessage}") }
      }
    }.map(_ => println("done"))
    Host.runMain(program)

  // --- Helpers

  private def show(p: BlogPost): String = s"BlogPost(${p.id}, ${p.title}, ${p.tags.mkString("[", ",", "]")}, v${p.version})"

  private def pick(json: Json, path: String*): String =
    path.foldLeft(Option(json)) { (j, name) => j.collect { case o: Json.Obj => o.get(name) }.flatten } match
      case Some(Json.Str(s)) => s
      case Some(found)       => found.render
      case None              => "-"

  /** How a call ended, in a line. */
  private def outcome[T](call: => Future[T])(shown: T => String): Future[String] =
    val started =
      try call
      catch case NonFatal(e) => Future.failed(e)
    started.map(shown).recover {
      case e: WebApplicationException => s"${e.getClass.getSimpleName} with status ${e.response.status}"
      case e: DeploymentException     => s"DeploymentException: ${e.problems.mkString("; ")}"
      case e: ProcessingException     => e.getClass.getSimpleName
      case NonFatal(e)                => s"${e.getClass.getSimpleName}: ${e.getMessage}"
    }

  private def line[T](label: String)(call: => Future[T])(shown: T => String): Future[Unit] =
    outcome(call)(shown).map(text => println(s"$label: $text"))

  /** [[line]] with every exception's message, which here says what was passed (A-RS3). */
  private def told[T](label: String)(call: => Future[T])(shown: T => String): Future[Unit] =
    val started =
      try call
      catch case NonFatal(e) => Future.failed(e)
    started.map(shown).recover {
      case e: WebApplicationException => s"${e.getClass.getSimpleName} with status ${e.response.status}"
      case NonFatal(e)                => s"${e.getClass.getSimpleName}: ${e.getMessage}"
    }.map(text => println(s"$label: $text"))

  private def expect(what: String, condition: Boolean): Unit = println(s"${if condition then "ok" else "FAIL"} $what")

  private def events(): Unit = println(s"  events: ${Events.take().mkString("; ")}")

  // --- The fluent API (11.2)

  private def fluent(): Future[Unit] =
    val t = plain().target(base + "/service")
    for
      _ <- line("get[Json]")(t.path("posts/1").request("application/json").rx().get[Json])(_.render)
      _ <- line("get[String], two query parameters")(t.path("posts").queryParam("limit", 2).queryParam("tag", "scala").request("application/json").rx().get[String])(identity)
      _ <- line("get[Response], a template resolved")(t.path("posts/{id}").resolveTemplate("id", "1").request().rx().get[Response]) { r =>
        s"status ${r.status}, content type ${r.mediaType.fold("-")(_.render)}, entity read twice ${r.readEntity[Json].render == r.readEntity[Json].render}"
      }
      _ <- line("post[Json], a text entity")(t.path("echo").queryParam("q", "a b&c").request().header("X-Token", "t1").rx().post[Json](Entity.text("hello"))) { e =>
        s"${pick(e, "method")} ${pick(e, "path")}${pick(e, "query")} x-token ${pick(e, "headers", "x-token")} content-type ${pick(e, "headers", "content-type")} body ${pick(e, "body")}"
      }
      _ <- line("delete[Unit]")(t.path("posts/1").request().rx().delete[Unit])(_ => "done")
      _ <- line("get[Option[Json]] on a 204")(t.path("posts/none").request().rx().get[Option[Json]])(_.fold("None")(_.render))
      _ <- line("get[Option[Json]] on a 200")(t.path("posts/3").request().rx().get[Option[Json]])(_.fold("None")(_.render))
      _ <- outcome(t.path("posts/1").request("application/json").rx().get[BlogPost])(show).map(text => println(s"get[BlogPost] without the mapper's feature: $text"))
      _ <- line("get[Json] from a client without features")(bare().target(base + "/service/posts/1").request("application/json").rx().get[Json])(_.render)
      _ = expect("a target is immutable: path gives a new one", t.address == base + "/service")
    yield ()

  // --- Forms (11.3): an entity of the fluent API and the parameters of a trait's method

  private def form(): Future[Unit] =
    val c = plain()
    def saw(e: Json): String = s"${pick(e, "method")} content-type ${pick(e, "headers", "content-type")} body ${pick(e, "body")}"
    val echo = c.target(base).proxy[EchoApi]
    for
      _ <- line("post[Json], Entity.form")(c.target(base + "/service/echo").request().rx().post[Json](Entity.form("name" -> "Ada L", "tag" -> "a&b", "tag" -> "ü")))(saw)
      _ <- line("a trait's method with @FormParam, a Seq and an Option")(echo.form("Ada L", Seq("x", "y"), Some("n=1")))(saw)
      _ <- line("the same, the Option empty and the Seq empty")(echo.form("Ada", Nil, None))(saw)
    yield ()
  // --- Objects through the mapper with permitAll (11.6)

  private def withMapper(): Future[Unit] =
    val t = mapped().target(base + "/service")
    for
      _ <- line("get[BlogPost]")(t.path("posts/1").request("application/json").rx().get[BlogPost])(show)
      _ <- line("get[Seq[BlogPost]]")(t.path("posts").request("application/json").rx().get[Seq[BlogPost]])(_.map(show).mkString(", "))
      _ <- line("put[BlogPost]")(t.path("posts/2").request("application/json").rx().put[BlogPost](Entity.json(new BlogPost("2", "Second, edited", Vector("scala", "client"), 4))))(show)
      _ <- line("get[Option[BlogPost]] on a 204")(t.path("posts/none").request("application/json").rx().get[Option[BlogPost]])(_.fold("None")(show))
      _ <- line("get[Json] beside the mapper")(t.path("posts/3").request("application/json").rx().get[Json])(_.render)
    yield ()

  private def merge(): Future[Unit] =
    val t      = mapped().target(base + "/service")
    val model  = new BlogPost("1", "First, edited", Vector("scala"), 1)
    val second = new BlogPost("3", "Third, edited", Vector("new"), 2)
    for
      r <- t.path("posts/1").request("application/json").mergeInto(model).rx().put[BlogPost](Entity.json(model))
      _ = expect("mergeInto: the call completes with the object it was given", r eq model)
      _ = println(s"  the model after the call: ${show(model)}")
      a <- t.path("posts/3").request("application/json").rx().put[Response](Entity.json(second))
      json = a.readEntity[Json]
      applied = mapper.merge(json, second)
      _ = expect("readEntity[Json], then the mapper's merge: the same object", applied.target eq second)
      _ = println(s"  the model after the merge: ${show(second)}")
    yield ()

  // --- A status as an exception whose entity is read (10.6, 11.6)

  private def status(): Future[Unit] =
    val t = mapped().target(base + "/service")
    def failed(label: String, call: => Future[Any]): Future[Unit] =
      call.map(v => println(s"FAIL $label: completed")).recover {
        case e: WebApplicationException =>
          val r = e.response
          println(s"$label: ${e.getClass.getSimpleName}, status ${r.status}, content type ${r.mediaType.fold("-")(_.render)}")
          println(s"  entity as Json: ${r.readEntity[Json].render}")
          println(s"  read again: ${pick(r.readEntity[Json], "detail")}; as String ${r.readEntity[String].length} characters")
      }
    for
      _ <- failed("get[BlogPost] on a 404", t.path("posts/999").request("application/json").rx().get[BlogPost])
      _ <- failed("delete[Unit] on a 404", t.path("posts/999").request().rx().delete[Unit])
      _ <- failed("put[BlogPost] on a 409", t.path("posts/2").request("application/json").rx().put[BlogPost](Entity.json(new BlogPost("2", "stale", Vector.empty, 1))))
      _ <- line("a status without a class of its own, 418")(t.path("status/418").request().rx().get[String])(identity)
      _ <- line("503")(t.path("status/503").request().rx().get[String])(identity)
      _ <- line("599")(t.path("status/599").request().rx().get[String])(identity)
      _ <- line("get[Response] on a 404 completes")(t.path("posts/999").request().rx().get[Response])(r => s"status ${r.status}, detail ${pick(r.readEntity[Json], "detail")}")
    yield ()

  // --- Cancellation and timeouts (11.4)

  private def cancel(): Future[Unit] =
    val t      = plain().target(base + "/service")
    val c      = new Cancellation
    val before = Host.nanoTime()
    val call   = t.path("slow").queryParam("ms", 3000).request().cancellation(c).rx().get[String]
    for
      _ <- Host.delay(150)
      _ = c.cancel()
      _ <- line("a call cancelled while the server works")(call)(identity)
      _ = expect("the future failed long before the server would have answered", (Host.nanoTime() - before) / 1e6 < 2000)
      early = new Cancellation
      _ = early.cancel()
      _ <- line("a call cancelled before it is made")(t.path("posts/1").request().cancellation(early).rx().get[String])(identity)
      _ <- line("a call that is not cancelled")(t.path("posts/1").request().cancellation(new Cancellation).rx().get[Response])(r => s"status ${r.status}")
    yield ()

  private def timeout(): Future[Unit] =
    val t      = plain().target(base + "/service")
    val strict = ClientBuilder.newBuilder.register(JsonFeature).readTimeout(300.millis).build().target(base + "/service")
    for
      _ <- line("readTimeout of the call, 300 ms, the server takes 3 s")(t.path("slow").queryParam("ms", 3000).request().readTimeout(300.millis).rx().get[String])(identity)
      _ <- line("readTimeout of the client")(strict.path("slow").queryParam("ms", 3000).request().rx().get[String])(identity)
      _ <- line("within the timeout")(strict.path("slow").queryParam("ms", 20).request().rx().get[String])(identity)
    yield ()

  private def network(): Future[Unit] =
    line("a port nobody listens on")(plain().target("http://127.0.0.1:47819/service/posts/1").request().rx().get[String])(identity)

  // --- A request filter that waits, between two that do not (8.2, 11.4)

  private def waitingFilter(): Future[Unit] =
    def client(source: () => Future[String]): Client =
      ClientBuilder.newBuilder
        .register(JsonFeature).register(new Last, 3000).register(new Token(source), 2000).register(new Abort, 1500).register(new First, 1000).register(new Seen)
        .build()
    def saw(e: Json): String = s"the server saw x-a ${pick(e, "headers", "x-a")}, authorization ${pick(e, "headers", "authorization")}, x-c ${pick(e, "headers", "x-c")}"
    val late  = client(() => Host.delay(40).map(_ => "t-late")).target(base + "/service/echo")
    val ready = client(() => Future.successful("t-ready")).target(base + "/service/echo")
    val fails = client(() => Future.failed(new IllegalStateException("no token"))).target(base + "/service/echo")
    for
      _ <- {
        Events.take()
        val call = late.request().rx().get[Json]
        Events.add("the call returned")
        line("the token arrives later")(call)(saw)
      }
      _ = events()
      _ <- {
        val call = ready.request().rx().get[Json]
        Events.add("the call returned")
        line("the token is there already")(call)(saw)
      }
      _ = events()
      _ <- line("a filter aborts")(late.request().header("X-Abort", "1").rx().get[Json])(saw)
      _ = events()
      _ <- line("the aborted call as a Response")(late.request().header("X-Abort", "1").rx().get[Response])(r => s"status ${r.status}, entity ${r.readEntity[Json].render}")
      _ = events()
      _ <- line("the token fails")(fails.request().rx().get[Json])(saw)
      _ = events()
    yield ()

  // --- A chain with a waiting member (8.2): writer interceptors

  private def chainCall(c: Client): Future[Json] =
    c.target(base + "/service/echo").request().rx().post[Json](Entity.text("entity"))

  private def chainWaitingFirst(): Future[Unit] =
    Events.take()
    val c = ClientBuilder.newBuilder.register(JsonFeature).register(new Stamp(() => Host.delay(20)), 1000).register(new Wrap, 2000).build()
    for
      _ <- {
        val call = chainCall(c)
        Events.add("the call returned")
        line("the waiting interceptor first, the synchronous one inside it")(call)(e => s"the server saw x-stamp ${pick(e, "headers", "x-stamp")}, body ${pick(e, "body")}")
      }
      _ = events()
    yield ()

  private def chainSyncFirst(): Future[Unit] =
    println("[per-platform]")
    Events.take()
    val built =
      try Right(ClientBuilder.newBuilder.register(JsonFeature).register(new Wrap, 1000).register(new Stamp(() => Host.delay(20)), 2000).build())
      catch case e: DeploymentException => Left(e)
    built match
      case Left(e) =>
        println(s"the synchronous interceptor first: the client is not built: ${e.problems.mkString("; ")}")
        Future.unit
      case Right(c) =>
        println(s"the synchronous interceptor first: the client is built, the engine can block ${c.engine.canBlock}")
        var call: Future[Json] | Null = null
        for
          _ <- Host.direct {
            call = chainCall(c)
            Events.add("the call returned")
          }
          _ <- line("the call")(call.nn)(e => s"the server saw x-stamp ${pick(e, "headers", "x-stamp")}, body ${pick(e, "body")}")
          _ = events()
        yield ()

  // --- Proxies over annotated traits (11.3)

  private def proxy(): Future[Unit] =
    val c   = mapped()
    val t   = c.target(base)
    val api = t.proxy[BlogPostApi]
    val echo = t.proxy[EchoApi]
    for d <- Seq(Proxies.describe(summon[TypeToken[BlogPostApi]].tpe), Proxies.describe(summon[TypeToken[EchoApi]].tpe)) do
      println(s"${d.name}: kind ${d.kind}, proxy shape ${Reflection.registry.proxies.shapeOf(d).fold("none")(s => s.interfaces.map(_.name).mkString(","))}")
      Proxies.plans(d, c) match
        case Right(plans)   => plans.values.toSeq.sortBy(_.name).foreach(p => println(s"  ${p.show}"))
        case Left(problems) => println(s"  FAIL ${problems.mkString("; ")}")
    val described = Reflection.registry.bySymbol(summon[TypeToken[BlogPost]].tpe.classSymbol.get)
    println(s"BlogPost, which only the trait's signatures reach: ${described.fold("not described")(d => s"described, ${d.properties.size} properties")}")
    val c2 = new Cancellation
    for
      _ <- line("read(\"1\")")(api.read("1"))(show)
      _ <- line("read(\"a b/c\"), the value encoded")(api.raw("a b/c"))(r => s"status ${r.status}, ${pick(r.readEntity[Json], "detail")}")
      _ <- line("list(2, Some(\"scala\"))")(api.list(2, Some("scala")))(_.map(show).mkString(", "))
      _ <- line("list(1, None), the empty Option left out")(api.list(1, None))(_.map(show).mkString(", "))
      _ <- line("update")(api.update("3", new BlogPost("3", "Third, by proxy", Vector("x"), 2)))(show)
      _ <- line("delete: Future[Unit]")(api.delete("1"))(_ => "done")
      _ <- line("find on a 204: Future[Option[BlogPost]]")(api.find("none"))(_.fold("None")(show))
      _ <- line("find on a 200")(api.find("2"))(_.fold("None")(show))
      _ <- line("raw on a 404: Future[Response]")(api.raw("999"))(r => s"status ${r.status}")
      _ <- line("read on a 404")(api.read("999"))(show)
      _ <- line("echo: a header, a repeated query parameter, a text entity")(echo.echo("t9", Seq("a", "b c"), "body"))(e =>
        s"${pick(e, "method")} ${pick(e, "path")}${pick(e, "query")} x-token ${pick(e, "headers", "x-token")} content-type ${pick(e, "headers", "content-type")} accept ${pick(e, "headers", "accept")} body ${pick(e, "body")}")
      _ <- line("listed: media types listed with commas in one string")(echo.listed("body"))(e =>
        s"content-type ${pick(e, "headers", "content-type")} accept ${pick(e, "headers", "accept")} body ${pick(e, "body")}")
      _ <- line("matrix: parameters on the path's last segment, a repeated one")(echo.matrix("red", Seq("s", "m l"), "body"))(e => s"${pick(e, "method")} ${pick(e, "path")}")
      _ <- {
        val call = echo.slow(3000, c2)
        Host.delay(150).flatMap { _ => c2.cancel(); line("slow, cancelled through its parameter")(call)(identity) }
      }
    yield ()

  private def proxyProblems(): Future[Unit] =
    val t = mapped().target(base)
    def problems(label: String)(make: => Any): Unit =
      try
        make
        println(s"FAIL $label: a proxy was made")
      catch
        case e: DeploymentException =>
          println(s"$label: ${e.problems.size} problem(s)")
          e.problems.foreach(p => println(s"  $p"))
    problems("WrongApi")(t.proxy[WrongApi])
    problems("PlainApi, without @RestClient")(t.proxy[PlainApi])
    problems("BlogPostApi without the mapper's feature")(plain().target(base).proxy[BlogPostApi])
    Future.unit

  // --- What a browser changes (11.5), measured

  private val probes: Seq[(String, String)] = Seq(
    "X-Custom" -> "probe", "Authorization" -> "probe", "Accept-Language" -> "de", "User-Agent" -> "probe", "Cookie" -> "probe=1", "Host" -> "probe.example",
    "Origin" -> "http://probe.example", "Referer" -> "http://probe.example/page", "Accept-Encoding" -> "identity", "Accept-Charset" -> "utf-8",
    "Date" -> "Mon, 07 Dec 2026 00:00:00 GMT", "DNT" -> "1", "Via" -> "1.1 probe", "Keep-Alive" -> "timeout=5", "Connection" -> "close",
    "Sec-Probe" -> "probe", "Proxy-Probe" -> "probe", "Access-Control-Request-Method" -> "PUT"
  )

  private def forbiddenHeaders(): Future[Unit] =
    println("[per-platform]")
    val c = plain()
    println(s"engine ${c.engine.name}; it knows the names a program cannot set: ${c.engine.forbidsHeaders}")
    println("the engine alone, one header per request, and what the server saw of it:")
    val raw = probes.foldLeft(Future.unit) { case (before, (name, value)) =>
      before.flatMap { _ =>
        val address = if Host.isBrowser then "/service/echo" else base + "/service/echo"
        c.engine.send(new EngineRequest("GET", address, Vector(name -> value), None, 5000, "same-origin")).response
          .map { r =>
            pick(Json.parse(com.anjunar.scalaee.rs.common.Text.decode(r.body)), "headers", name.toLowerCase) match
              case `value` => "sent"
              case "-"     => "not sent, without a word"
              case _       => "the platform sent its own value"
          }
          .recover { case e: EngineFailure => s"the call fails (${e.kind})" }
          .map(text => println(s"  $name: $text"))
      }
    }
    val filtered = ClientBuilder.newBuilder.register(JsonFeature).register(new SetCookie).build().target(base + "/service/echo")
    for
      _ <- raw
      _ <- line("the client, a request filter that sets Cookie")(filtered.request().rx().get[Json])(e => s"the server saw cookie ${pick(e, "headers", "cookie")}")
      _ <- line("the client, Accept-Language set by the caller")(c.target(base + "/service/echo").request().header("Accept-Language", "de").rx().get[Json])(e => s"the server saw accept-language ${pick(e, "headers", "accept-language")}")
    yield ()

  private def cookies(): Future[Unit] =
    println("[per-platform]")
    val t = plain().target(base + "/service")
    for
      _ <- line("a response that sets a cookie")(t.path("login").request().rx().get[Response])(r => s"status ${r.status}, set-cookie visible to the program: ${r.header("set-cookie").isDefined}")
      _ <- line("the next call, credentials same-origin (the default)")(t.path("echo").request().rx().get[Json])(e => s"the server saw cookie ${pick(e, "headers", "cookie")}")
      _ <- line("the next call, credentials omit")(t.path("echo").request().credentials("omit").rx().get[Json])(e => s"the server saw cookie ${pick(e, "headers", "cookie")}")
      _ <- line("another origin, credentials same-origin")(plain().target(other + "/service/echo").request().rx().get[Json])(e => s"the server saw cookie ${pick(e, "headers", "cookie")}")
      _ <-
        try
          val api = mapped().target(base).proxy[CookieApi]
          line("a trait's @CookieParam, two cookies")(api.echo("s1", Some("dark")))(e => s"the server saw cookie ${pick(e, "headers", "cookie")}")
        catch
          case e: DeploymentException =>
            println(s"a trait's @CookieParam: ${e.problems.mkString("; ")}")
            Future.unit
    yield ()

  private def otherOrigin(): Future[Unit] =
    println("[per-platform]")
    val c = mapped()
    val a = c.target(base + "/service")
    val b = c.target(other + "/service")
    def saw(e: Json): String = s"origin ${pick(e, "origin")} saw authorization ${pick(e, "headers", "authorization")}, x-token ${pick(e, "headers", "x-token")}"
    for
      _ <- line("get from another origin that allows it")(b.path("echo").request().header("X-Token", "t1").rx().get[Response]) { r =>
        s"${saw(r.readEntity[Json])}; response headers the program sees: x-visible ${r.header("x-visible").getOrElse("-")}, x-hidden ${r.header("x-hidden").getOrElse("-")}"
      }
      _ <- line("put with JSON to another origin")(b.path("posts/1").request("application/json").rx().put[BlogPost](Entity.json(new BlogPost("1", "Other origin", Vector.empty, 1))))(show)
      _ <- line("get from another origin that does not allow it")(b.path("no-cors").request().rx().get[String])(identity)
      _ <- line("a redirect to another origin, with Authorization and X-Token")(a.path("redirect-out").request().header("Authorization", "Bearer secret").header("X-Token", "t1").rx().get[Json])(saw)
      _ <- line("a redirect within the origin, with Authorization and X-Token")(a.path("redirect-in").request().header("Authorization", "Bearer secret").header("X-Token", "t1").rx().get[Json])(saw)
    yield ()

  // --- The synchronous invoker (Q-RS17), where the platform can wait

  private def sync(): Future[Unit] =
    println("[per-platform]")
    val c = mapped()
    Host.direct {
      println(s"the engine can block here: ${c.engine.canBlock}")
      try println(s"get[BlogPost] without rx(): ${show(c.target(base + "/service/posts/1").request("application/json").get[BlogPost])}")
      catch case e: IllegalStateException => println(s"get[BlogPost] without rx(): IllegalStateException: ${e.getMessage}")
      try println(s"a 404 without rx(): ${show(c.target(base + "/service/posts/999").request("application/json").get[BlogPost])}")
      catch
        case e: WebApplicationException => println(s"a 404 without rx(): ${e.getClass.getSimpleName} with status ${e.response.status}")
        case e: IllegalStateException   => println(s"a 404 without rx(): IllegalStateException")
      try
        val api = c.target(base).proxy[SyncApi]
        println(s"a trait whose method returns BlogPost: ${show(api.read("2"))}")
      catch case e: DeploymentException => println(s"a trait whose method returns BlogPost: no proxy: ${e.problems.mkString("; ")}")
    }

  // --- TLS: the JDK engine's option (11.2, A-RS12)

  private def tls(): Future[Unit] =
    println("[per-platform]")
    val secure = "https://127.0.0.1:47813/service/posts/1"
    plain().target(base + "/tls/cert.pem").request().rx().get[String].flatMap { pem =>
      Host.engineTrusting(pem) match
        case None =>
          println("TLS is the host's on this platform: the browser's, or Node's; the client has no option for it")
          Future.unit
        case Some(engine) =>
          val trusting = ClientBuilder.newBuilder.engine(engine).register(JsonMapperFeature(mapper)).build()
          for
            _ <- line("https, an engine that trusts the server's certificate")(trusting.target(secure).request("application/json").rx().get[BlogPost])(show)
            _ <- line("https, the default engine, which does not know the certificate")(mapped().target(secure).request("application/json").rx().get[BlogPost])(show)
          yield ()
    }

  // --- What 1.1 adds to the client (A-RS3)

  /** The JDK's engine bounds the connection; `fetch`, which has no stage of its own for it, the time to the headers. */
  private def connectTimeout(): Future[Unit] =
    println("[per-platform]")
    val c = ClientBuilder.newBuilder.connectTimeout(300.millis).build()
    println(s"the client's connect time-out: ${c.connectTimeoutMillis} ms")
    for
      _ <- told("the server takes 1 s for its answer")(c.target(base + "/service/slow").queryParam("ms", 1000).request().rx().get[String])(identity)
      _ <- told("the server answers at once")(c.target(base + "/service/slow").queryParam("ms", 10).request().rx().get[String])(identity)
    yield ()

  private def responseLimit(): Future[Unit] =
    val c = ClientBuilder.newBuilder.maxResponseBytes(1000).build()
    println(s"the client's limit: ${c.maxResponseBytes} bytes")
    val t = c.target(base + "/service/big")
    for
      _ <- told("1000 bytes with Content-Length")(t.queryParam("n", 1000).request().rx().get[String])(s => s"${s.length} bytes")
      _ <- told("1000 bytes in chunks")(t.queryParam("n", 1000).queryParam("chunked", 1).request().rx().get[String])(s => s"${s.length} bytes")
      _ <- told("1001 bytes with Content-Length")(t.queryParam("n", 1001).request().rx().get[String])(s => s"${s.length} bytes")
      _ <- told("5000 bytes in chunks, without Content-Length")(t.queryParam("n", 5000).queryParam("chunked", 1).request().rx().get[String])(s => s"${s.length} bytes")
      _ <- told("get[Response] on 5000 bytes")(t.queryParam("n", 5000).request().rx().get[Response])(r => s"status ${r.status}")
      _ <- told("a client without a limit, 5000 bytes")(plain().target(base + "/service/big").queryParam("n", 5000).request().rx().get[String])(s => s"${s.length} bytes")
    yield ()

  /** A client that follows no redirect (E-RS20): the call gets the redirect, or fails where a browser hides it. */
  private def noRedirects(): Future[Unit] =
    println("[per-platform]")
    val c = ClientBuilder.newBuilder.followRedirects(false).build()
    println(s"the client follows redirects: ${c.followsRedirects}; another one: ${plain().followsRedirects}")
    def call(path: String) = c.target(base + "/service").path(path).request().header("X-Token", "t1").rx()
    for
      _ <- told("a redirect to another origin")(call("redirect-out").get[Response])(r => s"status ${r.status}, Location ${r.header("Location").getOrElse("-")}")
      _ <- told("a redirect within the origin")(call("redirect-in").get[Response])(r => s"status ${r.status}, Location ${r.header("Location").getOrElse("-")}")
      _ <- told("read as a String")(call("redirect-in").get[String])(identity)
      _ <- told("no redirect")(call("echo").get[Response])(r => s"status ${r.status}")
    yield ()

  private def closing(): Future[Unit] =
    val c      = plain()
    val before = c.target(base + "/service/posts/1")
    expect("a client is open until it is closed", !c.isClosed)
    c.close()
    c.close()
    expect("closed, and a second close does nothing", c.isClosed)
    try
      c.target(base + "/service")
      println("FAIL a target after close: made")
    catch case e: IllegalStateException => println(s"a target after close: IllegalStateException: ${e.getMessage}")
    for
      _ <- told("a call on a target made before close")(before.request().rx().get[String])(identity)
      _ <- told("a proxy made after close")(c.target(base).proxy[BlogPostApi].read("1"))(show)
    yield ()

  private def links(): Future[Unit] =
    val c = plain()
    for
      r <- c.target(base + "/service/links").request().rx().get[Response]
      _    = println(s"links: ${r.links.map(_.render).mkString(" | ")}")
      next = r.link("next")
      _    = println(s"link(\"next\"): uri ${next.fold("-")(_.uri.toString)}, title ${next.flatMap(_.title).getOrElse("-")}")
      _    = println(s"link(\"none\"): ${r.link("none").fold("None")(_.render)}")
      _ <- line("target(link): the next page")(c.target(next.get).request("application/json").rx().get[String])(identity)
      _ <- line("invocation(link): the link's type accepted")(c.invocation(r.link("echo").get).rx().get[Json])(e => s"${pick(e, "method")} ${pick(e, "path")} accept ${pick(e, "headers", "accept")}")
    yield
      val parsed = Link.valueOf("<https://example.org/a?b=1>; rel=\"next prev\"; title=\"A \\\"quoted\\\", title; here\"")
      println(s"Link.valueOf: uri ${parsed.uri}, rels ${parsed.rels.mkString(",")}, title ${parsed.title.getOrElse("-")}")
      println(s"  printed again: ${parsed.render}; parsed again, equal: ${Link.valueOf(parsed.render) == parsed}")
      println(s"Link.fromUri(...).build(): ${Link.fromUri("/posts?page=3").rel("next").title("Third").mediaType("application/json").build()}")
      try Link.valueOf("no link")
      catch case e: IllegalArgumentException => println(s"Link.valueOf(\"no link\"): IllegalArgumentException: ${e.getMessage}")
      val built = Response.ok().links(Link.of("/a", "first"), Link.of("/b", "last")).build()
      println(s"ResponseBuilder.links: ${built.links.map(_.render).mkString(" | ")}")

  private def proxyConverters(): Future[Unit] =
    val c   = ClientBuilder.newBuilder.register(JsonFeature).register(JavaTimeParameters).register(SlugConverters).build()
    val api = c.target(base).proxy[TypedApi]
    def saw(e: Json): String = s"query ${pick(e, "query")}, x-shades ${pick(e, "headers", "x-shades")}"
    val day = java.time.LocalDate.of(2026, 12, 8)
    for
      _ <- line("every parameter given")(api.typed(
        day, Some(java.time.Instant.parse("2026-12-08T14:00:00Z")), new Slug("a b"), List(new Slug("x"), new Slug("y")), Shade.Dark, 0.5, 'q',
        BigDecimal("12.50"), java.util.Optional.of("n"), java.util.Arrays.asList(1, 2), Set(Shade.Light)
      ))(saw)
      _ <- line("the optional ones and the collections empty")(api.typed(
        day, None, new Slug("z"), Nil, Shade.Light, 2.25, 'w', BigDecimal("0"), java.util.Optional.empty[String](), java.util.Collections.emptyList[Int](), Set.empty
      ))(saw)
    yield
      try
        plain().target(base).proxy[TypedApi]
        println("FAIL the trait on a client without its converters: a proxy was made")
      catch
        case e: DeploymentException =>
          println(s"the trait on a client without its converters: ${e.problems.size} problem(s)")
          e.problems.foreach(p => println(s"  $p"))

  /** Bean parameters in a call (since 1.1, the stack plan's A-RS9): the parts of a bean, a nested one's too, as the
    * server binds them; a bean that is null sends none; and what a client cannot send.
    */
  private def proxyBeans(): Future[Unit] =
    val c   = mapped()
    val api = c.target(base).proxy[BeanApi]
    Proxies.plans(Proxies.describe(summon[TypeToken[BeanApi]].tpe), c) match
      case Right(plans)   => plans.values.toSeq.sortBy(_.name).foreach(p => println(s"  ${p.show}"))
      case Left(problems) => println(s"  FAIL ${problems.mkString("; ")}")
    val paging = new Paging(2, Some(20))
    paging.sort = "title"
    def saw(e: Json): String =
      s"${pick(e, "method")} ${pick(e, "path")}${pick(e, "query")} x-sort ${pick(e, "headers", "x-sort")} content-type ${pick(e, "headers", "content-type")} body ${pick(e, "body")}"
    for
      _ <- line("search: a path variable, matrix parameters, a nested bean's query parameters and header")(api.search(new Filter("echo", Seq("red", "m l"), paging), "body"))(saw)
      _ <- line("search with the nested bean null and no matrix parameter")(api.search(new Filter("echo", Nil, null), "body"))(saw)
      _ <- line("signup: a bean's form parameters beside the method's own")(api.signup(new Signup("Ada L", Seq("a&b", "c")), Some("n")))(saw)
    yield
      try
        c.target(base).proxy[WrongBeanApi]
        println("FAIL WrongBeanApi: a proxy was made")
      catch
        case e: DeploymentException =>
          println(s"WrongBeanApi: ${e.problems.size} problem(s)")
          e.problems.foreach(p => println(s"  $p"))

  /** Deferred calls (since 1.1, the stack plan's A-RS10): a service's trait without `Future` called on every host, a
    * browser's too, each call's result a `Future`; a `Cancellation` beside the lambda; what the macro refuses where the
    * call is written, and a trait whose calls are refused.
    */
  private def deferredCalls(): Future[Unit] =
    val c     = mapped()
    val posts = c.target(base).calls[PostService]
    val slow  = c.target(base).calls[SlowService]
    val stop  = new Cancellation
    val refused = scala.compiletime.testing.typeCheckErrors("posts(_.read(\"1\").title)")
    refused.foreach(e => println(s"refused where it is written: ${e.message}"))
    for
      _ <- line("find(\"x\"), the String overload")(slow(_.find("x")))(e => pick(e, "query"))
      _ <- line("find(7), the Int overload")(slow(_.find(7)))(e => pick(e, "query"))
      _ <- line("read(\"2\"), a method without Future")(posts(_.read("2")))(show)
      _ <- line("list(1, None)")(posts(_.list(1, None)))(_.map(show).mkString(", "))
      _ <- line("raw on a 404: Response")(posts(_.raw("999")))(r => s"status ${r.status}")
      _ <- line("delete: Unit")(posts(_.delete("2")))(_ => "done")
      _ <- line("later, a method whose result is a Future, called as it is")(posts(_.later("2")))(show)
      _ <- line("read on a 404")(posts(_.read("999")))(show)
      _ <- line("describe, no call of the service")(posts(_.describe("2")))(identity)
      _ <- {
        val call = slow(_.slow(3000), stop)
        Host.delay(150).flatMap { _ => stop.cancel(); line("slow, cancelled through the Cancellation beside the lambda")(call)(identity) }
      }
    yield
      try
        c.target(base).calls[WrongService]
        println("FAIL WrongService: its calls were made")
      catch
        case e: DeploymentException =>
          println(s"WrongService: ${e.problems.size} problem(s)")
          e.problems.foreach(p => println(s"  $p"))

  /** A final `/` of a trait's path is sent as declared (since 1.1, F-C4-16, from the stack's port: Mixcloud's
    * `{username}/cloudcasts/`), by a proxy and by deferred calls; the server answers with the path it got.
    */
  private def trailingSlash(): Future[Unit] =
    val c     = mapped()
    val api   = c.target(base).proxy[SlashApi]
    val root  = c.target(base + "/").proxy[SlashRootApi]
    val calls = c.target(base).calls[SlashService]
    def got(e: Json): String = s"${pick(e, "path")}${pick(e, "query")}"
    for d <- Seq(Proxies.describe(summon[TypeToken[SlashApi]].tpe), Proxies.describe(summon[TypeToken[SlashRootApi]].tpe)) do
      Proxies.plans(d, c) match
        case Right(plans)   => plans.values.toSeq.sortBy(_.name).foreach(p => println(s"  ${p.show}"))
        case Left(problems) => println(s"  FAIL ${problems.mkString("; ")}")
    for
      _ <- line("casts(\"ada\"), {user}/casts/")(api.casts("ada"))(got)
      _ <- line("plain(\"ada\"), {user}/casts")(api.plain("ada"))(got)
      _ <- line("slash(), the method's path /")(api.slash())(got)
      _ <- line("none(), no method path")(api.none())(got)
      _ <- line("doubled(\"a b\"), //{user}//casts//")(api.doubled("a b"))(got)
      _ <- line("matrix(\"ada\", 2, 10)")(api.matrix("ada", 2, 10))(got)
      _ <- line("root(), the class's final /, a target with one")(root.root())(got)
      _ <- line("user(\"ada\") below it")(root.user("ada"))(got)
      _ <- line("calls: casts(\"ada\")")(calls(_.casts("ada")))(got)
      _ <- line("the target's path keeps it too")(c.target(base).path("service/paths/ada/casts/").request().rx().get[Json])(got)
    yield ()

  /** The JDK's engine sends an `InputStream` as it reads it and gives one as the body arrives; `fetch` has both whole. */
  private def streams(): Future[Unit] =
    println("[per-platform]")
    val c = plain()
    println(s"the engine ${c.engine.name} streams: ${c.engine.streams}")
    val body = new java.io.ByteArrayInputStream("a streamed body".getBytes("UTF-8"))
    def text(in: java.io.InputStream): String = new String(Streams.readBytes(in), "UTF-8").replace("\n", " / ")
    val api = c.target(base).proxy[StreamApi]
    for
      _ <- line("post an InputStream")(c.target(base + "/service/echo").request().rx().post[Json](Entity.entity[java.io.InputStream](body, "application/octet-stream")))(e =>
        s"the server saw content-length ${pick(e, "headers", "content-length")}, transfer-encoding ${pick(e, "headers", "transfer-encoding")}, body ${pick(e, "body")}")
      started = Host.nanoTime()
      in <- c.target(base + "/service/drip").queryParam("parts", 3).queryParam("ms", 500).request().rx().get[java.io.InputStream]
      _ = println(s"get[InputStream], three parts 500 ms apart: given before the body was whole ${(Host.nanoTime() - started) / 1e6 < 700}; read: ${text(in)}")
      _ <- told("a proxy's Future[InputStream]")(api.drip(2, 10))(text)
      limited = ClientBuilder.newBuilder.maxResponseBytes(10).build()
      _ <- told("get[InputStream] with a limit of 10 bytes, 14 come")(limited.target(base + "/service/drip").queryParam("parts", 2).queryParam("ms", 10).request().rx().get[java.io.InputStream])(text)
    yield ()

  /** Streams of events over every engine (since 1.2, 11.8): read as they come, resumed after the connection broke, noticed
    * where it is silent, refused, closed.
    */
  private def eventStreams(): Future[Unit] =
    val c   = mapped()
    val api = c.target(base).calls[EventApi]

    /** What a stream says until it is over, or until it is closed after `most` events. */
    def heard[T](label: String, stream: EventStream[T], most: Int = Int.MaxValue)(shown: T => String): Future[Unit] =
      val said = scala.collection.mutable.ArrayBuffer.empty[String]
      val done = Promise[Unit]()
      var open: AutoCloseable | Null = null
      var seen                       = 0
      def say(text: String): Unit    = said.synchronized { said += text }
      open = stream.open(new EventReader[T]:
        def onEvent(event: SseEvent[T]): Unit =
          say(s"${event.id.fold("")(_ + " ")}${shown(event.data)}")
          seen += 1
          if seen == most then
            open.nn.close()
            Host.delay(100).foreach(_ => done.trySuccess(()))
        override def onOpen(): Unit                 = say("open")
        override def onLost(cause: Throwable): Unit = say(s"lost (${cause.getMessage})")
        override def onEnd(): Unit =
          say("end")
          done.trySuccess(())
        override def onError(cause: Throwable): Unit =
          say(cause match
            case e: WebApplicationException => s"${e.getClass.getSimpleName}: ${e.response.readEntity[Json].render}"
            case e                          => s"${e.getClass.getSimpleName}: ${e.getMessage}")
          done.trySuccess(())
      )
      done.future.map(_ => println(s"$label: ${said.synchronized(said.mkString(", "))}"))

    val started = Host.nanoTime()
    var first   = 0.0
    val lines   = (t: String) => t.replace("\n", " / ")
    for
      _ <- heard("three posts, each JSON over several lines", api.events(_.posts(3, 0)))(show)
      _ <- heard("the connection breaks after two of four", api.events(_.texts(4, 1, 2, "t1")))(lines)
      _ <- heard("silence, though the server announced 100 ms at most", api.events(_.silent(1, 1, 100)))(lines)
      _ <- heard("404", api.events(_.refused(404)))(identity)
      _ <- heard("204", api.events(_.refused(204)))(identity)
      _ <- heard("no stream of events", c.target(base + "/service/posts").request().events[String])(identity)
      _ <- heard("closed after two of a thousand", api.events(_.posts(1000, 0)), 2)(_.id)
      _ <- heard("half a second between two events", c.target(base + "/service/events?text=1&until=2&ms=500").request().events[String].map { t =>
        if t.startsWith("event 1") then first = (Host.nanoTime() - started) / 1e6
        else expect("the first was given before the second was sent", (Host.nanoTime() - started) / 1e6 - first > 300)
        t
      })(lines)
      _ <- line("a call of the same contract")(api(_.read("1")))(show)
      open = api.events(_.posts(1000, 0)).foreach(_ => ())
      _ <- Host.delay(100)
    yield
      c.close()
      expect("closing the client closes its streams and does not wait for them", c.isClosed)

  /** A proxy: the JDK's engine's; `fetch` takes none, so that its client is not built. */
  private def httpProxy(): Future[Unit] =
    println("[per-platform]")
    val built =
      try Right(ClientBuilder.newBuilder.register(JsonFeature).proxy("127.0.0.1", 47814).build())
      catch case e: DeploymentException => Left(e)
    built match
      case Left(e) =>
        println(s"a client with a proxy: not built: ${e.problems.mkString("; ")}")
        Future.unit
      case Right(c) =>
        line("a call through the proxy")(c.target("http://service.invalid/service/echo").queryParam("a", 1).request().rx().get[Json])(e =>
          s"the proxy was asked for ${pick(e, "proxied")}, host ${pick(e, "host")}")
