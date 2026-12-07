package com.anjunar.scalaee.rs.rs0.bench

import scala.concurrent.{ExecutionContext, Future}

import com.anjunar.scalaee.json.mapper.JsonMapper
import com.anjunar.scalaee.rs.rs0.api.*
import com.anjunar.scalaee.rs.rs0.client.*
import com.anjunar.scalaee.rs.rs0.client.mapper.JsonMapperFeature

final class BlogPost(var id: String = "", var title: String = "", var tags: Vector[String] = Vector.empty, var version: Int = 0)

@RestClient @Path("/service/posts")
trait BlogPostApi:
  @GET @Path("/{id}") @Produces("application/json")
  def read(@PathParam id: String): Future[BlogPost]

  @GET @Produces("application/json")
  def list(@QueryParam limit: Int, @QueryParam tag: Option[String]): Future[Seq[String]]

  @GET @Path("/{id}")
  def raw(@PathParam id: String): Future[Response]

/** An engine that answers at once, with a completed future: what remains is the client's own time. */
final class Scripted(body: String) extends ClientEngine:
  val name           = "scripted"
  val canBlock       = false
  val forbidsHeaders = false
  private val answer = Future.successful(new EngineResponse(200, Vector("content-type" -> "application/json"), body, ""))
  def await[T](future: Future[T]): T = future.value.get.get
  def send(request: EngineRequest): EngineCall = new EngineCall:
    def response = answer
    def cancel() = ()

final class Header extends ClientRequestFilter:
  def filter(context: ClientRequestContext): Unit = context.setHeader("Accept-Language", "de")

/** B-RS9 (ARCHITECTURE.md 15): the client's own time for a call through a proxy, without an engine: the plan, the
  * filters, the conversions, the reader. Microseconds per call, the median of rounds after warming up.
  */
object Main:
  private def measure(label: String, calls: Int)(call: () => Future[Any]): Unit =
    def round(): Double =
      val t0 = Platform.nanoTime()
      var i  = 0
      var last: Future[Any] = null
      while i < calls do
        last = call()
        i += 1
      if last.value.isEmpty then throw new IllegalStateException("the scripted engine did not complete at once")
      (Platform.nanoTime() - t0) / calls / 1000.0
    for _ <- 1 to 20 do round()
    val rounds = (1 to 15).map(_ => round()).sorted
    println(f"$label%-62s median ${rounds(rounds.size / 2)}%8.2f µs, best ${rounds.head}%8.2f µs")

  def main(args: Array[String]): Unit =
    println(s"B-RS9 on ${Platform.name}")
    val post   = """{"id":"1","title":"First","tags":["scala","rest"],"version":1}"""
    val mapper = JsonMapper.permitAll
    val one    = ClientBuilder.newBuilder.engine(new Scripted(post)).register(JsonMapperFeature(mapper)).build()
    val filtered = ClientBuilder.newBuilder.engine(new Scripted(post)).register(JsonMapperFeature(mapper)).register(new Header).build()
    val list   = ClientBuilder.newBuilder.engine(new Scripted("""["a","b","c"]""")).register(JsonMapperFeature(mapper)).build()
    val api    = one.target("http://h").proxy[BlogPostApi]
    val api2   = filtered.target("http://h").proxy[BlogPostApi]
    val api3   = list.target("http://h").proxy[BlogPostApi]
    measure("proxy, Future[Response], no entity read", 2000)(() => api.raw("1"))
    measure("proxy, Future[BlogPost], the mapper reads the entity", 2000)(() => api.read("1"))
    measure("proxy, Future[BlogPost], one request filter", 2000)(() => api2.read("1"))
    measure("proxy, Future[Seq[String]], two query parameters", 2000)(() => api3.list(2, Some("scala")))
    measure("fluent, rx().get[Response]", 2000)(() => one.target("http://h/service/posts/1").request("application/json").rx().get[Response])
    measure("proxy creation (plans of three methods)", 200)(() => Future.successful(one.target("http://h").proxy[BlogPostApi]))
