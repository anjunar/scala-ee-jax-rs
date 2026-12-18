package com.anjunar.scalaee.rs.tests.cdi

import scala.util.control.NonFatal

import com.anjunar.scalaee.cdi.se.{SeContainer, SeContainerInitializer}
import com.anjunar.scalaee.http.testing.TestResponse
import com.anjunar.scalaee.reflection.{Reflection, Type}
import com.anjunar.scalaee.rs.cdi.{RestCdi, RestCdiExtension}
import com.anjunar.scalaee.rs.client.{Client, DeferredCalls}
import com.anjunar.scalaee.rs.client.cdi.{ContextEngine, RestClientCdiExtension}
import com.anjunar.scalaee.rs.runtime.memory.MemoryResponse
import com.anjunar.scalaee.rs.testkit.RestTestKit
import com.anjunar.scalaee.servlet.cdi.ServletCdi
import com.anjunar.scalaee.servlet.container.Servlets
import com.anjunar.scalaee.servlet.testkit.{ServletTestKit, TestServer}

/** RS4's CDI conformance (docs/ARCHITECTURE.md 12.3, 18.2 RS4): RS0's experiment 3 on the product, through Servlet's
  * test kit and its CDI integration. The same log on HotSpot, in a native image without metadata and on Node.js linked
  * to JavaScript and to WebAssembly; `cdiCheck` compares it with cdi-tests/golden/.
  */
object Main:
  def main(args: Array[String]): Unit =
    val scenarios = Seq[(String, () => Unit)](
      "cdi-discovery"   -> Scenarios.discovery,
      "cdi-lifecycle"   -> Scenarios.lifecycle,
      "cdi-interleaved" -> Scenarios.interleaved,
      "cdi-every-order" -> Scenarios.everyOrder,
      "cdi-client-gone" -> Scenarios.clientGone,
      "cdi-auto-start"  -> AutoStart.on,
      "cdi-rest-client" -> Scenarios.restClient,
      "cdi-rest-client-browser" -> Scenarios.restClientInBrowser,
      "cdi-test-kit"    -> Scenarios.testKit
    )
    for (name, body) <- scenarios do
      println(s"=== $name")
      try body()
      catch case NonFatal(t) => println(s"FAIL ${t.getClass.getSimpleName}: ${t.getMessage}")
      Log.take().foreach(l => println(s"  log: $l"))

object Scenarios:
  private def withServer(body: (SeContainer, TestServer) => Unit): Unit =
    Ledger.reset()
    Gate.reset()
    val container = SeContainerInitializer().initialize()
    try
      val servlets = new ServletCdi(container)
      val info     = RestCdi(container).install(servlets.install(Servlets.deployment.setDeploymentName("blog")))
      val server   = ServletTestKit.deploy(info, autoRun = false)
      body(container, server)
      server.stop()
    finally if container.isRunning then container.close()

  private def show(label: String, r: TestResponse): Unit =
    println(s"$label -> ${if r.complete then r.status.toString else "still open"}${if r.body.size() > 0 then s" '${r.text}'" else ""}")
    Log.take().foreach(l => println(s"  log: $l"))

  private def send(server: TestServer, who: String, method: String, target: String): TestResponse =
    val r = server.request(method, target, headers = Seq("X-Request" -> who))
    server.runAll()
    r

  /** Which classes are beans, with which scope; the invokers; the routes and who calls them. */
  def discovery(): Unit =
    val container = SeContainerInitializer().initialize()
    try
      val manager  = container.beanManager
      val registry = Reflection.registry
      for d <- RestCdiExtension.classes(registry) ++ Seq(registry.forClass(classOf[Stats]).get) do
        val bean = manager.getBeans(Type.Class(d.id)).find(_.beanClass.id == d.id)
        println(s"  ${d.name}: " + bean.fold("not a bean")(b => s"a bean, scope @${b.scope.simpleName}"))
      println(s"  invokers: ${manager.getExtension[RestCdiExtension].invokerCount}")
      for t <- Seq("UriInfo", "HttpHeaders", "Request", "SecurityContext") do
        val tpe = t match
          case "UriInfo"     => Reflection.typeOf[com.anjunar.scalaee.rs.core.UriInfo]
          case "HttpHeaders" => Reflection.typeOf[com.anjunar.scalaee.rs.core.HttpHeaders]
          case "Request"     => Reflection.typeOf[com.anjunar.scalaee.rs.core.Request]
          case _             => Reflection.typeOf[com.anjunar.scalaee.rs.core.SecurityContext]
        println(s"  $t: " + manager.getBeans(tpe).toSeq.map(b => s"a synthetic bean, scope @${b.scope.simpleName}").mkString("; "))
      val rest = RestCdi(container)
      println(s"  problems: ${if rest.deployment.problems.isEmpty then "none" else rest.deployment.problems.mkString("; ")}")
      for m <- rest.application.model.methods do println(s"  $m")
      rest.application.report.linesIterator.filter(_.contains("call:")).foreach(l => println(s"  ${l.trim}"))
    finally container.close()

  /** A dependent resource instance per request, destroyed with its dependent object; none for an aborted request; the
    * context types in a singleton mapper and filter; an interceptor; a singleton resource made once.
    */
  def lifecycle(): Unit =
    withServer { (container, server) =>
      show("L1 GET /api/posts/1", send(server, "L1", "GET", "/api/posts/1"))
      show("L2 GET /api/posts/1", send(server, "L2", "GET", "/api/posts/1"))
      show("L3 GET /api/posts/1, blocked", server.request("GET", "/api/posts/1", headers = Seq("X-Request" -> "L3", "X-Block" -> "yes")))
      show("L4 GET /api/posts/9", send(server, "L4", "GET", "/api/posts/9"))
      show("L5 PUT /api/posts/2?title=Renamed", send(server, "L5", "PUT", "/api/posts/2?title=Renamed"))
      show("L6 GET /api/posts/2", send(server, "L6", "GET", "/api/posts/2"))
      show("L7 GET /api/stats", send(server, "L7", "GET", "/api/stats"))
      show("L8 GET /api/stats", send(server, "L8", "GET", "/api/stats"))
      println(s"server errors: ${server.errors.size}")
    }

  /** The start in a browser (11.7): it plans no trait and no contract, the first use does; elsewhere the start does. */
  def restClientInBrowser(): Unit =
    def planned[T](body: => T): (T, Boolean) =
      val before = Planned.parameters
      val result = body
      (result, Planned.parameters > before)
    for browser <- Seq(false, true) do
      ServiceEngine.inBrowser = browser
      try
        val (container, atStart) = planned(SeContainerInitializer().initialize())
        try
          val (_, proxy) = planned(container.select[PostsClient].get)
          val (shelf, calls) = planned(container.select[DeferredCalls[ShelfApi]].get)
          val (_, first)     = planned(shelf(_.title("2")))
          val (_, second)    = planned(shelf(_.title("2")))
          println(s"browser $browser: planned at the start $atStart, for the proxy $proxy, for the calls' bean $calls, for the first call $first, for the second $second")
        finally container.close()
      finally ServiceEngine.inBrowser = false
    ServiceEngine.forget()

  /** RestTestKit with CDI's contexts (A-RS6): the container's application on the test kit's in-memory floor, without a
    * servlet container, CDI's request context around each request's turns. A request-scoped bean per request, destroyed
    * in the turn that answers it; one that waits for another request keeps its own across its turns; the kit's client.
    */
  def testKit(): Unit =
    Ledger.reset()
    Gate.reset()
    val container = SeContainerInitializer().initialize()
    try
      val rest   = RestCdi(container)
      val server = RestTestKit.serve(rest.application, rest.turns)
      def answered(label: String, r: MemoryResponse): Unit =
        println(s"$label -> ${r.status}${if r.body.nonEmpty then s" '${r.text}'" else ""}")
        Log.take().foreach(l => println(s"  log: $l"))
      answered("K1 GET /api/posts/1", server.get("/api/posts/1", "X-Request" -> "K1"))
      answered("K2 GET /api/posts/9", server.get("/api/posts/9", "X-Request" -> "K2"))
      answered("K3 PUT /api/posts/2?title=Kit", server.call("PUT", "/api/posts/2?title=Kit", headers = Seq("X-Request" -> "K3")).result.get)
      val b = server.call("GET", "/api/posts/slow", headers = Seq("X-Request" -> "B"))
      println(s"B GET /api/posts/slow -> ${b.result.fold("still waiting")(_.status.toString)}")
      Log.take().foreach(l => println(s"  log: $l"))
      answered("A POST /api/posts/gate", server.post("/api/posts/gate", "", "text/plain", "X-Request" -> "A"))
      answered("B", b.result.get)
      val text = server.client.target(server.baseUri).path("posts/2").request().header("X-Request", "K4").get[String]
      println(s"K4 through the kit's client: '$text'")
      Log.take().foreach(l => println(s"  log: $l"))
      answered("K5 GET /api/shelf/1, a resource through its trait's @Path", server.get("/api/shelf/1", "X-Request" -> "K5"))
      println(s"reports: ${server.reports.size}")
    finally container.close()
    Log.take().foreach(l => println(s"  log: $l"))

  /** A suspended request whose client goes away (XR-RS1 point 10): the connection callback, then stage 11 releases the
    * dependent instance and the request context ends.
    */
  def clientGone(): Unit =
    withServer { (_, server) =>
      val g = send(server, "G1", "GET", "/api/posts/held")
      show("G1 GET /api/posts/held", g)
      println(s"the client goes away: ${server.disconnect(g)}")
      server.runAll()
      show("G1", g)
      show("G2 GET /api/posts/1", send(server, "G2", "GET", "/api/posts/1"))
      println(s"server errors: ${server.errors.size}")
    }

  /** B and C wait for a future that A's request completes, B through a snapshot and C through CDI's capturing execution
    * context; each goes on in its own turn, with its own request bean.
    */
  def interleaved(): Unit =
    withServer { (_, server) =>
      val b = server.request("GET", "/api/posts/slow", headers = Seq("X-Request" -> "B"))
      server.runAll()
      show("B GET /api/posts/slow", b)
      val c = server.request("GET", "/api/posts/slow-captured", headers = Seq("X-Request" -> "C"))
      server.runAll()
      show("C GET /api/posts/slow-captured", c)
      val a = server.request("POST", "/api/posts/gate", headers = Seq("X-Request" -> "A"))
      show("A POST /api/posts/gate, before the turns", a)
      println(s"the server ran ${server.runAll()} turns")
      show("A", a)
      show("B", b)
      show("C", c)
    }

  /** RS3's interleaving with CDI (RS4's leftover): two requests through five stages that wait, every member a bean that
    * injects the request-scoped Work, the ten gates opened in each of the 252 orders, one after the other on
    * the same server; a member that sees another request's Work, or none, is counted.
    */
  def everyOrder(): Unit =
    val stages = Seq("filter", "converter", "result", "response", "writer")
    def orders(a: Int, b: Int): Seq[List[String]] =
      if a == 0 && b == 0 then Seq(Nil)
      else (if a > 0 then orders(a - 1, b).map("a" :: _) else Nil) ++ (if b > 0 then orders(a, b - 1).map("b" :: _) else Nil)
    val all = orders(stages.size, stages.size)
    var first: Map[String, String] = Map.empty
    var same      = 0
    var unended   = 0
    var made      = 0
    var destroyed = 0
    var wrong     = Vector.empty[String]
    var seen      = 0
    var errors    = 0
    withServer { (container, server) =>
      val work = container.select[Work].get
      for order <- all do
        Turnstiles.reset()
        Sightings.reset()
        val exchanges = Map(
          "a" -> server.request("GET", "/api/turns/a", headers = Seq("X-Request" -> "a")),
          "b" -> server.request("GET", "/api/turns/b", headers = Seq("X-Request" -> "b"))
        )
        server.runAll()
        var next = Map("a" -> 0, "b" -> 0)
        for who <- order do
          val at = next(who)
          next = next.updated(who, at + 1)
          Turnstiles.open(s"$who ${stages(at)}")
          server.runAll()
          if at == stages.size - 1 && !exchanges(who).complete then unended += 1
        val shown = exchanges.map((who, r) => who -> (if r.complete then s"${r.status} X-Flushed=${r.header("X-Flushed").getOrElse("-")} '${r.text}'" else "still open"))
        if first.isEmpty then first = shown
        if shown == first then same += 1
        val lines = Log.take()
        made += lines.count(l => l.startsWith("Work of ") && l.endsWith(" made"))
        destroyed += lines.count(l => l.startsWith("Work of ") && l.endsWith(" destroyed"))
        wrong ++= Sightings.wrong
        seen += Sightings.seen
        errors = server.errors.size
      val outside = try s"the Work of ${work.owner}" catch case NonFatal(t) => s"none (${t.getClass.getSimpleName})"
      println(s"${all.size} orders of 2 requests through ${stages.size} stages that wait, every member a bean")
      for (who, r) <- first.toSeq.sorted do println(s"  $who -> $r")
      println(s"  the same responses in $same of ${all.size} orders; still open after the last gate: $unended")
      println(s"  members that compared the Work they saw: $seen; saw another request's or none: ${wrong.size}")
      wrong.distinct.take(5).foreach(w => println(s"    $w"))
      println(s"  Work made $made times, destroyed $destroyed times; outside the requests: $outside")
      println(s"  server errors: $errors")
    }

  /** The client with CDI (11.7, Q-RS18): the Client bean from the customizer, with the client filters that are beans;
    * the @RestClient trait a bean on the target the TestTargets bean names; a call outside any request; a resource
    * method that calls the service while its request waits, whose client response filter runs in that request's
    * contexts although the answer arrives later, outside every request.
    */
  def restClient(): Unit =
    withServer { (container, server) =>
      ServiceEngine.server = server
      val manager = container.beanManager
      val client  = container.select[Client].get
      client.engine match
        case e: ContextEngine => println(s"the Client bean: ${e.getClass.getSimpleName} over ${e.engine.name}")
        case e                => println(s"the Client bean: ${e.name}")
      for b <- manager.getBeans(Reflection.typeOf[PostsClient]) do println(s"PostsClient: a synthetic bean, scope @${b.scope.simpleName}")
      println(s"skipped in validation: ${manager.getExtension[RestClientCdiExtension].skippedInValidation.size}")
      Log.take().foreach(l => println(s"  log: $l"))
      val posts = container.select[PostsClient].get
      println(s"S1 read(1) outside a request -> ${posts.read("1")}")
      Log.take().foreach(l => println(s"  log: $l"))
      println(s"S2 read(9) outside a request -> ${try posts.read("9") catch case NonFatal(t) => s"${t.getClass.getSimpleName}: ${t.getMessage}"}")
      Log.take().foreach(l => println(s"  log: $l"))
      val r = server.request("GET", "/api/relay/1", headers = Seq("X-Request" -> "R"))
      server.runAll()
      show("R GET /api/relay/1, before the service answers", r)
      println(s"the engine answered ${ServiceEngine.pump()} calls")
      show("R", r)
      // The one API (A-RS10): a contract's calls, a bean, outside a request and from a resource method.
      println(s"contracts with calls: ${RestClientCdiExtension.contracts.map(_.name).mkString(", ")}")
      for b <- manager.getBeans(Reflection.typeOf[DeferredCalls[ShelfApi]]) do println(s"DeferredCalls[ShelfApi]: a synthetic bean, scope @${b.scope.simpleName}")
      val shelf = container.select[DeferredCalls[ShelfApi]].get
      val title = shelf(_.title("2"))
      println(s"the engine answered ${ServiceEngine.pump()} calls")
      println(s"S3 title(2) through DeferredCalls[ShelfApi] outside a request -> ${title.value.fold("open")(_.fold(t => s"${t.getClass.getSimpleName}: ${t.getMessage}", identity))}")
      Log.take().foreach(l => println(s"  log: $l"))
      val b = server.request("GET", "/api/borrow/1", headers = Seq("X-Request" -> "B2"))
      server.runAll()
      show("B2 GET /api/borrow/1, before the shelf answers", b)
      println(s"the engine answered ${ServiceEngine.pump()} calls")
      show("B2", b)
      println(s"server errors: ${server.errors.size}")
    }
