package com.anjunar.scalaee.rs.compare

import java.net.URI
import java.net.http.{HttpClient, HttpRequest, HttpResponse}

import scala.concurrent.duration.*
import scala.concurrent.{Await, Future}
import scala.util.control.NonFatal

import com.anjunar.scalaee.json.Json
import com.anjunar.scalaee.json.mapper.JsonMapper
import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.client.*
import com.anjunar.scalaee.rs.core.Response
import com.anjunar.scalaee.rs.json.mapper.JsonMapperFeature

// CL2's comparison of proxies with RESTEasy's (docs/ARCHITECTURE.md 18.3, docs/rs6/report.md 2.2): client-tests' traits
// BlogPostApi and EchoApi, and MoreApi with what they do not show, called in the order of
// spikes/resteasy-compare/src/main/java/rc/client/ClientCompare.java against spikes/resteasy-compare/client-record.mjs,
// which writes what arrives. On HotSpot with the JDK's engine; not published, not in the aggregate.

final class BlogPost(var id: String = "", var title: String = "", var tags: Vector[String] = Vector.empty, var version: Int = 0)

@RestClient @Path("/service/posts")
trait BlogPostApi:
  @GET @Path("/{id}") @Produces("application/json")
  def read(@PathParam id: String): Future[BlogPost]

  @GET @Produces("application/json")
  def list(@QueryParam limit: Int, @QueryParam tag: Option[String]): Future[Seq[BlogPost]]

  @PUT @Path("/{id}") @Consumes("application/json") @Produces("application/json")
  def update(@PathParam id: String, post: BlogPost): Future[BlogPost]

  @DELETE @Path("/{id}")
  def delete(@PathParam id: String): Future[Unit]

  @GET @Path("/{id}")
  def raw(@PathParam id: String): Future[Response]

@RestClient @Path("/service")
trait EchoApi:
  @POST @Path("/echo") @Consumes("text/plain") @Produces("application/json")
  def echo(@HeaderParam("X-Token") token: String, @QueryParam q: Seq[String], body: String): Future[Json]

  @GET @Path("/slow") @Produces("text/plain")
  def slow(@QueryParam ms: Int, cancel: Cancellation): Future[String]

  @POST @Path("/echo") @Produces("application/json")
  def form(@FormParam name: String, @FormParam("tag") tags: Seq[String], @FormParam note: Option[String]): Future[Json]

  @POST @Path("/echo") @Consumes("text/plain;charset=UTF-8, application/json") @Produces("application/json, text/plain")
  def listed(body: String): Future[Json]

/** What the conformance program's traits do not show: two variables, no media types, bytes, repeated headers, cookies,
  * matrix parameters, the other methods.
  */
@RestClient @Path("/service/more")
trait MoreApi:
  @GET @Path("/{a}/{b}") @Produces("text/plain")
  def two(@PathParam a: String, @PathParam b: Int): Future[String]

  @GET @Path("/bare")
  def bare(): Future[Response]

  @POST @Path("/json") @Produces("text/plain")
  def json(post: BlogPost): Future[String]

  @POST @Path("/bytes") @Consumes("application/octet-stream") @Produces("text/plain")
  def bytes(body: Array[Byte]): Future[String]

  @GET @Path("/headers") @Produces("text/plain")
  def headers(@HeaderParam("X-A") a: Seq[String], @HeaderParam("X-B") b: Option[String]): Future[String]

  @GET @Path("/cookies") @Produces("text/plain")
  def cookies(@CookieParam session: String, @CookieParam theme: Option[String]): Future[String]

  @GET @Path("/matrix") @Produces("text/plain")
  def matrix(@MatrixParam color: String, @MatrixParam size: Seq[String]): Future[String]

  @GET @Path("/{id}/matrix") @Produces("text/plain")
  def matrixAfter(@PathParam id: String, @MatrixParam color: String): Future[String]

  @PATCH @Path("/patch") @Consumes("text/plain") @Produces("text/plain")
  def patch(body: String): Future[String]

  @HEAD @Path("/head")
  def head(): Future[Response]

  @OPTIONS @Path("/options")
  def options(): Future[Response]

/** Media types on the trait, for every method. */
@RestClient @Path("/service/class") @Produces("text/plain") @Consumes("text/plain")
trait ClassApi:
  @POST def post(body: String): Future[String]

object ClientCompare:
  private val http = HttpClient.newHttpClient()
  private var base = ""

  private def control(path: String): Unit =
    val _ = http.send(HttpRequest.newBuilder(URI.create(base + path)).GET().build(), HttpResponse.BodyHandlers.discarding())

  /** One call, announced to the recorder; what it answers is not compared, and a failure only printed. */
  private def call(name: String)(f: => Future[Any]): Unit =
    control("/__case/" + java.net.URLEncoder.encode(name, java.nio.charset.StandardCharsets.UTF_8).replace("+", "%20"))
    try { val _ = Await.result(f, 10.seconds) }
    catch case NonFatal(e) => println(s"$name: ${e.getClass.getSimpleName}: ${e.getMessage}")

  def main(args: Array[String]): Unit =
    base = args.headOption.getOrElse("http://127.0.0.1:47820")
    val client = ClientBuilder.newBuilder.register(JsonMapperFeature(JsonMapper.permitAll)).build()
    val posts  = client.target(base).proxy[BlogPostApi]
    val echo   = client.target(base).proxy[EchoApi]
    val more   = client.target(base).proxy[MoreApi]
    val types  = client.target(base).proxy[ClassApi]
    control("/__begin/ours")
    call("read")(posts.read("1"))
    call("read, a space and a slash")(posts.read("a b/c"))
    call("read, beyond ASCII")(posts.read("ä€"))
    call("read, sub-delimiters")(posts.read("a+b:c@d!$&'()*,;="))
    call("list")(posts.list(2, Some("scala")))
    call("list, None")(posts.list(1, None))
    call("update")(posts.update("3", BlogPost("3", "Third", Vector("x", "ü"), 3)))
    call("delete")(posts.delete("1"))
    call("raw")(posts.raw("9"))
    call("echo")(echo.echo("t9", Seq("a", "b c"), "body"))
    call("echo, query characters")(echo.echo("t", Seq("a+b&c=d", "é/?#", ""), "ü"))
    call("slow")(echo.slow(5, new Cancellation))
    call("form")(echo.form("Ada L", Seq("x", "y"), Some("n=1")))
    call("form, None and nothing")(echo.form("a&b=c+d", Nil, None))
    call("listed")(echo.listed("body"))
    call("two variables")(more.two("x y", 7))
    call("no media types")(more.bare())
    call("an entity without @Consumes")(more.json(BlogPost("4", "Fourth")))
    call("bytes")(more.bytes(Array[Byte](0, 1, -1, 65)))
    call("repeated headers")(more.headers(Seq("1", "2"), None))
    call("cookies")(more.cookies("s1", Some("dark")))
    call("cookies, None")(more.cookies("s2", None))
    call("matrix")(more.matrix("red", Seq("s", "m l")))
    call("matrix after a variable")(more.matrixAfter("7", "blue"))
    call("patch")(more.patch("p"))
    call("head")(more.head())
    call("options")(more.options())
    call("media types of the trait")(types.post("c"))
    control("/__end")
    println("done")
