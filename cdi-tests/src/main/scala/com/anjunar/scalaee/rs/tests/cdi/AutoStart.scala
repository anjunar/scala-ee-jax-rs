package com.anjunar.scalaee.rs.tests.cdi

import com.anjunar.scalaee.cdi.inject.{Produces, Singleton}
import com.anjunar.scalaee.cdi.se.SeContainerInitializer
import com.anjunar.scalaee.http.HttpServer
import com.anjunar.scalaee.http.testing.{InMemoryEngine, TestRequest, TestResponse}
import com.anjunar.scalaee.servlet.cdi.{HttpServerCustomizer, ServerStartup, ServletCdiExtension}

// Servlet's automatic start with this project's CDI module (XR-RS1 point 7; docs/xr-rs1/report.md): off for the
// program's other scenarios, which build their servers by hand, as an application that switches it off does.

object StartupSwitch:
  var settings: ServerStartup = ServerStartup.Disabled
  /** The engine the server customizer gives the builder: the in-memory one, so that the program opens no socket. */
  var engine: InMemoryEngine | Null = null

/** The off switch, and the settings of the automatic start. */
@Singleton class StartupSettings:
  @Produces def startup: ServerStartup = StartupSwitch.settings

/** Gives the server builder the in-memory engine. */
@Singleton class InMemoryServer extends HttpServerCustomizer:
  def customize(builder: HttpServer.Builder): HttpServer.Builder =
    val e = StartupSwitch.engine
    if e == null then builder else builder.engine(e.nn)

object AutoStart:
  private def show(label: String, r: TestResponse): Unit =
    println(s"$label -> ${r.status}${if r.body.size() > 0 then s" '${r.text}'" else ""}")
    Log.take().foreach(l => println(s"  log: $l"))

  /** `initialize` deploys and serves, the REST servlet added by this module's `DeploymentCustomizer`; `close` stops. */
  def on(): Unit =
    Ledger.reset()
    val engine = new InMemoryEngine()
    StartupSwitch.engine = engine
    // Discovery in a package without servlets: the REST servlet is the customizer's.
    StartupSwitch.settings = ServerStartup(port = 0, packages = Seq("com.anjunar.scalaee.rs.tests.cdi.none"))
    try
      val container = SeContainerInitializer().initialize()
      val running   = container.beanManager.getExtension[ServletCdiExtension].running
      println(s"initialize() returned; running: ${running.isDefined}")
      println(s"servlets: ${running.map(_.deployment.servletContext.servletRegistrations.keys.toSeq.sorted.mkString(", ")).getOrElse("-")}")
      show("GET /api/posts/1", engine.send(TestRequest.get("/api/posts/1", "X-Request" -> "S1")))
      show("GET /api/stats", engine.send(TestRequest.get("/api/stats", "X-Request" -> "S2")))
      // A stream that never ends by itself does not hold the server's stop up: this module cuts it before (8.6).
      val ticks = engine.send(TestRequest.get("/api/ticks", "X-Request" -> "S3"))
      show("GET /api/ticks", ticks)
      container.close()
      println("close() returned")
      println(s"GET /api/ticks: ${if ticks.aborted.isDefined then "cut" else if ticks.complete then "ended" else "still open"}")
      Log.take().foreach(l => println(s"  log: $l"))
      println(s"running after close: ${container.beanManager.getExtension[ServletCdiExtension].running.isDefined}")
    finally
      StartupSwitch.settings = ServerStartup.Disabled
      StartupSwitch.engine = null
