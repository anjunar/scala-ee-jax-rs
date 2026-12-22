package com.anjunar.scalaee.rs.tests.testkit

import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.util.control.NonFatal

import com.anjunar.scalaee.reflection.Reflection
import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.client.Entity
import com.anjunar.scalaee.rs.core.Response
import com.anjunar.scalaee.rs.runtime.RestApplication
import com.anjunar.scalaee.rs.testkit.RestTestKit

// RS4's test kit (18.2): a small application on the in-memory floor, called directly and through a client whose engine
// is the floor; the same log on HotSpot, a native image, Node.js and WebAssembly (testkitCheck).

object Gate:
  var promise: Promise[String] = Promise()

@Path("greetings")
class Greetings:
  @GET @Path("hello") def hello(@QueryParam("name") name: String): String = s"Hello, $name"
  @POST @Path("echo") def echo(body: String): String                      = s"echo: $body"
  @GET @Path("missing") def missing(): Response                          = Response.status(404).build()
  @GET @Path("later") def later(): Future[String]                         = Gate.promise.future
  @POST @Path("open") def open(): String =
    Gate.promise.success("opened")
    "done"

object Main:
  private def line(label: String)(body: => Any): Unit =
    val text = try body.toString catch case NonFatal(t) => s"${t.getClass.getSimpleName}: ${t.getMessage}"
    println(s"$label -> $text")

  def main(args: Array[String]): Unit =
    val builder = RestApplication.builder.path("api").resources(Reflection.registry.forClass(classOf[Greetings]).get)
    println("=== testkit-direct")
    val server = RestTestKit.deploy(builder)
    line("base URI")(server.baseUri)
    line("GET hello")(server.get("/api/greetings/hello?name=Ada"))
    line("POST echo")(server.post("/api/greetings/echo", "abc", "text/plain"))
    line("GET missing")(server.get("/api/greetings/missing").status)
    line("GET outside the application")(server.get("/other").status)

    println("=== testkit-client")
    val target = server.client.target(server.baseUri.toString).path("greetings")
    line("get[String]")(target.path("hello").queryParam("name", "Bob").request().get[String])
    line("post[String]")(target.path("echo").request().post[String](Entity.text("xyz")))
    line("get[Response] on a 404")(target.path("missing").request().get[Response].status)
    line("get[String] on a 404")(target.path("missing").request().get[String])
    line("another origin")(server.client.target("http://example.org/api").request().get[String])

    println("=== testkit-waiting")
    Gate.promise = Promise()
    val manual = RestTestKit.serve(builder.build(), autoRun = false)
    val t      = manual.client.target(manual.baseUri.toString).path("greetings")
    val waiting = t.path("later").request().rx().get[String]
    line("turns run")(manual.runQueued())
    line("later, before the gate")(waiting.value)
    line("open")(t.path("open").request().post[String](Entity.text("")))
    line("later, after the gate")(manual.engine.await(waiting))
    line("reports")(manual.reports.size)

    Events.all()
