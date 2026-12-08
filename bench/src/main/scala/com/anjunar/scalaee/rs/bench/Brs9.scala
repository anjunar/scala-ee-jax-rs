package com.anjunar.scalaee.rs.bench

import java.nio.charset.StandardCharsets.UTF_8

import scala.concurrent.Future

import com.anjunar.scalaee.json.mapper.JsonMapper
import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.client.*
import com.anjunar.scalaee.rs.client.spi.{ClientEngine, EngineCall, EngineRequest, EngineResponse}
import com.anjunar.scalaee.rs.core.Response
import com.anjunar.scalaee.rs.json.mapper.JsonMapperFeature

// B-RS9 (docs/ARCHITECTURE.md 15.2) on the product, RS0's rs0/bench on its prototype: the client's own time for a call
// through a proxy, without the engine's: the plan, the filters, the conversions, the reader. `brs9 <label>` on the JVM and
// on Node.js with JavaScript (bench's main), `Brs9` as the main of bench-wasm on WebAssembly.

final class BenchPost(var id: String = "", var title: String = "", var tags: Vector[String] = Vector.empty, var version: Int = 0)

@RestClient @Path("/service/posts")
trait BenchPostApi:
  @GET @Path("/{id}") @Produces("application/json")
  def read(@PathParam id: String): Future[BenchPost]

  @GET @Produces("application/json")
  def list(@QueryParam limit: Int, @QueryParam tag: Option[String]): Future[Seq[String]]

  @GET @Path("/{id}")
  def raw(@PathParam id: String): Future[Response]

/** An engine that answers at once, with a completed future: what remains is the client's own time. */
final class Scripted(body: String) extends ClientEngine:
  val name           = "scripted"
  val canBlock       = false
  val forbidsHeaders = false
  private val answer = Future.successful(new EngineResponse(200, Vector("content-type" -> "application/json"), body.getBytes(UTF_8), "http://h"))
  def await[T](future: Future[T]): T = future.value.get.get
  def send(request: EngineRequest): EngineCall = new EngineCall:
    def response: Future[EngineResponse] = answer
    def cancel(): Unit                   = ()

final class LanguageHeader extends ClientRequestFilter:
  def filter(context: ClientRequestContext): Unit = context.setHeader("Accept-Language", "de")

object Brs9:
  /** The main of bench-wasm. */
  def main(args: Array[String]): Unit = run(Platform.arguments(args))

  private def measure(label: String, calls: Int)(call: () => Future[Any]): Unit =
    def round(): Double =
      val t0 = System.nanoTime()
      var i  = 0
      var last: Future[Any] = null
      while i < calls do
        last = call()
        i += 1
      if last.value.isEmpty then throw new IllegalStateException("the scripted engine did not complete at once")
      val _ = last.value.get.get
      (System.nanoTime() - t0) / calls / 1000.0
    for _ <- 1 to 20 do round()
    val rounds = (1 to 15).map(_ => round()).sorted
    println(f"$label%-62s median ${rounds(rounds.size / 2)}%8.2f µs, best ${rounds.head}%8.2f µs")

  def run(args: Seq[String]): Unit =
    println(s"B-RS9 on ${args.headOption.getOrElse("?")}")
    val post     = """{"id":"1","title":"First","tags":["scala","rest"],"version":1}"""
    val mapper   = JsonMapper.permitAll
    val one      = ClientBuilder.newBuilder.engine(new Scripted(post)).register(JsonMapperFeature(mapper)).build()
    val filtered = ClientBuilder.newBuilder.engine(new Scripted(post)).register(JsonMapperFeature(mapper)).register(new LanguageHeader).build()
    val list     = ClientBuilder.newBuilder.engine(new Scripted("""["a","b","c"]""")).register(JsonMapperFeature(mapper)).build()
    val api      = one.target("http://h").proxy[BenchPostApi]
    val api2     = filtered.target("http://h").proxy[BenchPostApi]
    val api3     = list.target("http://h").proxy[BenchPostApi]
    measure("proxy, Future[Response], no entity read", 2000)(() => api.raw("1"))
    measure("proxy, Future[BenchPost], the mapper reads the entity", 2000)(() => api.read("1"))
    measure("proxy, Future[BenchPost], one request filter", 2000)(() => api2.read("1"))
    measure("proxy, Future[Seq[String]], two query parameters", 2000)(() => api3.list(2, Some("scala")))
    measure("fluent, rx().get[Response]", 2000)(() => one.target("http://h/service/posts/1").request("application/json").rx().get[Response])
    measure("proxy creation (plans of three methods)", 200)(() => Future.successful(one.target("http://h").proxy[BenchPostApi]))
