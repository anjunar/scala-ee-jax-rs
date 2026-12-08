package com.anjunar.scalaee.rs.bench

import java.nio.charset.StandardCharsets.UTF_8

import scala.concurrent.ExecutionContext
import scala.util.{Failure, Success}

import com.anjunar.scalaee.http.{HttpServer, ServerOptions}
import com.anjunar.scalaee.json.mapper.{JsonMapper, WriteOptions}
import com.anjunar.scalaee.reflection.{ClassDescriptor, Reflection, TypeToken}
import com.anjunar.scalaee.rs.json.mapper.JsonMapperFeature
import com.anjunar.scalaee.rs.runtime.RestApplication
import com.anjunar.scalaee.rs.servlet.{RestServlet, RestServletOptions}
import com.anjunar.scalaee.servlet.container.{DeploymentInfo, Servlets}
import com.anjunar.scalaee.servlet.http.{HttpServlet, HttpServletRequest, HttpServletResponse}

// The bench server of B-RS1, B-RS2 and B-RS7 (docs/rs4/report.md), RS0's experiment 6 on the product: `serve <kind>`
// deploys on scala-ee-servlet's container, on the platform's engine (the JVM's, or Node's), binds a free port, prints
// `READY <port>` and serves until `GET /shutdown` or the end of standard input. rs0's Bench drives it.
//   rest  the application behind the product's RestServlet under /api/*
//   bare  a bare servlet under /api/* that writes the bytes of the budgets' request for every request

/** The request's entity as the mapper writes it: what the bare servlet writes, and what `/posts/{id}/raw` returns. */
object Document:
  lazy val text: String       = JsonMapper.permitAll.write(Post.sample, summon[TypeToken[Post]].tpe, null, WriteOptions.default).render
  lazy val bytes: Array[Byte] = text.getBytes(UTF_8)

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
  private def d[T](using TypeToken[T]): ClassDescriptor[?] = Reflection.registry.resolve[T]

  def main(args: Array[String]): Unit =
    Platform.arguments(args) match
      case Seq("serve", kind @ ("rest" | "bare")) => serve(kind)
      case Seq("brs9", rest*)                     => Brs9.run(rest)
      case other =>
        System.err.println(s"usage: serve rest|bare, or brs9 <label> (given: ${other.mkString(" ")})")
        Platform.exit(2)

  def deployment(kind: String, stop: () => Unit): DeploymentInfo =
    val info = Servlets.deployment
      .setDeploymentName("bench")
      .setContextPath("/")
      .addServlet(Servlets.servlet("shutdown", new ShutdownServlet(stop)).addMapping("/shutdown"))
    if kind == "rest" then
      val app = RestApplication.builder
        .resources(d[Posts])
        .providers(d[NoSniff])
        .register(JsonMapperFeature(JsonMapper.permitAll))
        .path("api")
        .build()
      info.addServlet(RestServlet.info(app, RestServletOptions.default.withMaxBodySize(64 * 1024)))
    else info.addServlet(Servlets.servlet("bare", new BareServlet).addMapping("/api/*"))
    info

  private def serve(kind: String): Unit =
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
