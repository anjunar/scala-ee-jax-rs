package com.anjunar.scalaee.rs.tests.cdi

import scala.util.control.NonFatal

import com.anjunar.scalaee.cdi.se.{SeContainer, SeContainerInitializer}
import com.anjunar.scalaee.http.testing.TestResponse
import com.anjunar.scalaee.reflection.{Reflection, Type}
import com.anjunar.scalaee.rs.cdi.{RestCdi, RestCdiExtension}
import com.anjunar.scalaee.rs.client.Client
import com.anjunar.scalaee.rs.client.cdi.{ContextEngine, RestClientCdiExtension}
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
      "cdi-client-gone" -> Scenarios.clientGone,
      "cdi-auto-start"  -> AutoStart.on,
      "cdi-rest-client" -> Scenarios.restClient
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

  /** B waits for a future that A's request completes; B goes on in its own turn, with its own request bean. */
  def interleaved(): Unit =
    withServer { (_, server) =>
      val b = server.request("GET", "/api/posts/slow", headers = Seq("X-Request" -> "B"))
      server.runAll()
      show("B GET /api/posts/slow", b)
      val a = server.request("POST", "/api/posts/gate", headers = Seq("X-Request" -> "A"))
      show("A POST /api/posts/gate, before the turns", a)
      println(s"the server ran ${server.runAll()} turns")
      show("A", a)
      show("B", b)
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
      println(s"server errors: ${server.errors.size}")
    }
