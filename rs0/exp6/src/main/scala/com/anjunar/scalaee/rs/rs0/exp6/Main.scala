package com.anjunar.scalaee.rs.rs0.exp6

import java.nio.charset.StandardCharsets.UTF_8

import scala.concurrent.ExecutionContext
import scala.util.{Failure, Success}

import com.anjunar.scalaee.http.{HttpServer, ServerOptions}
import com.anjunar.scalaee.json.mapper.{JsonMapper, WriteOptions}
import com.anjunar.scalaee.reflection.{Reflection, TypeToken}
import com.anjunar.scalaee.rs.rs0.server.RestApplication
import com.anjunar.scalaee.servlet.container.{DeploymentInfo, Servlets}
import com.anjunar.scalaee.servlet.http.{HttpServlet, HttpServletRequest, HttpServletResponse}

// Experiment 6's server: `serve <kind>` deploys on scala-ee-servlet's container, on the platform's engine (the JVM's,
// or Node's), binds a free port, prints `READY <port>` and serves until `GET /shutdown` or the end of standard input.
//   rest  the application behind RestServlet under /api/*, registered by an initializer
//   bare  a bare servlet under /api/* that writes the bytes of 15.2's request (GET /api/posts/{id}) for every request
//   all   both: the REST servlet under /api/*, the bare one under /bare/* (exp6/probe.mjs)

/** 15.2's entity as the mapper writes it: what the bare servlets write, and what `/posts/{id}/raw` returns. */
object Document:
  lazy val text: String       = JsonMapper.permitAll.write(Post.sample, summon[TypeToken[Post]].tpe, null, WriteOptions.default).render
  lazy val bytes: Array[Byte] = text.getBytes(UTF_8)

/** What every request gets from it: 15.2's response, written as the REST layer writes it. */
final class BareServlet extends HttpServlet:
  private val bytes = Document.bytes
  override protected def service(request: HttpServletRequest, response: HttpServletResponse): Unit =
    response.status = 200
    response.contentType = "application/json"
    response.setHeader("X-Content-Type-Options", "nosniff")
    response.contentLength = bytes.length.toLong
    response.outputStream.write(bytes)

final class ShutdownServlet(stop: () => Unit) extends HttpServlet:
  override protected def doGet(request: HttpServletRequest, response: HttpServletResponse): Unit =
    response.contentType = "text/plain"
    response.outputStream.write("bye".getBytes(UTF_8))
    response.flushBuffer()
    stop()

object Main:
  /** The adapter's limit for a body: 64 KiB. */
  val Limit = 64 * 1024

  def main(args: Array[String]): Unit =
    Platform.arguments(args) match
      case Seq("serve", kind @ ("rest" | "bare" | "all")) => serve(kind)
      case other =>
        System.err.println(s"usage: serve rest|bare|all (given: ${other.mkString(" ")})")
        Platform.exit(2)

  def deployment(kind: String, stop: () => Unit): DeploymentInfo =
    val info = Servlets.deployment
      .setDeploymentName("exp6")
      .setContextPath("/")
      .addServlet(Servlets.servlet("shutdown", new ShutdownServlet(stop)).addMapping("/shutdown"))
    if kind != "bare" then
      val app = new RestApplication(Reflection.registry, JsonMapper.permitAll)
      if app.deploymentProblems.nonEmpty || app.model.problems.nonEmpty then
        throw new IllegalStateException((app.model.problems ++ app.deploymentProblems).mkString("deployment problems: ", "; ", ""))
      info.addServletContainerInitializer(Servlets.initializer(new RestInitializer(app, Limit)))
    if kind == "bare" then info.addServlet(Servlets.servlet("bare", new BareServlet).addMapping("/api/*"))
    if kind == "all" then info.addServlet(Servlets.servlet("bare", new BareServlet).addMapping("/bare/*"))
    info

  private def serve(kind: String): Unit =
    // The document before the first request, so that no request pays for writing it.
    val _ = Document.bytes
    var server: HttpServer | Null = null
    def stop(): Unit =
      val s = server
      if s != null then
        server = null
        s.nn.stop().onComplete(_ => Platform.exit(0))(using ExecutionContext.parasitic)
    val manager = Servlets.newContainer().addDeployment(deployment(kind, () => stop()))
    manager.deploy()
    server = HttpServer.builder
      .addHttpListener(0, "127.0.0.1")
      .setOption(ServerOptions.RequestTimeout, 300000)
      .setOption(ServerOptions.IdleTimeout, 5000)
      .onError((_, _) => ())
      .setHandler(manager.start())
      .build()
    server.nn.start().onComplete {
      case Success(listeners) =>
        println(s"READY ${listeners.head.address.port}")
        Platform.flush()
        Platform.onStdinEnd(() => stop())
      case Failure(t) =>
        System.err.println(s"failed: ${t.getMessage}")
        Platform.exit(1)
    }(using ExecutionContext.parasitic)
    Platform.keepAlive()
