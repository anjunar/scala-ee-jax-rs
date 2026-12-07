package com.anjunar.scalaee.rs.tests.server.brs4

import java.io.{ByteArrayInputStream, InputStream, OutputStream}
import java.net.URI

import scala.annotation.StaticAnnotation
import scala.concurrent.Future

import com.anjunar.scalaee.annotation.Priority
import com.anjunar.scalaee.reflection.{Annotation, ClassDescriptor, Reflection, Type, TypeToken}
import com.anjunar.scalaee.reflection.annotation.reflect
import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.container.*
import com.anjunar.scalaee.rs.core.*
import com.anjunar.scalaee.rs.ext.*
import com.anjunar.scalaee.rs.runtime.{RestApplication, RestApplicationBuilder}
import com.anjunar.scalaee.rs.runtime.spi.{ExchangeKey, RequestBody, ResponseSink, RestExchange}
import com.anjunar.scalaee.rs.tests.server.Host

// B-RS4 (docs/ARCHITECTURE.md 15.2): the synchronous path, timed per request and counted in bytes. The same file builds
// against RS2's runtime, which has no counterparts that wait: server-tests/bench-rs4.ps1 runs both, in turn, on the same
// processors, and compares them. Experiment 4's reference request (docs/rs0/exp4.md 4.1): a path parameter through a
// converter, two request filters, a response filter, a writer interceptor, a body of 1035 bytes; and a request through
// a method without providers, where the runtime's own work is all there is.

final case class OrderId(value: Int)

@reflect @NameBinding final class Measured extends StaticAnnotation

@Provider class OrderIds extends ParamConverterProvider:
  private val converter = new ParamConverter[OrderId]:
    def fromString(value: String): OrderId = OrderId(value.toInt)
    def toString(value: OrderId): String   = value.value.toString

  def getConverter(tpe: Type, annotations: Seq[Annotation]): Option[ParamConverter[?]] =
    if tpe.classSymbol.isDefined && tpe.classSymbol == summon[TypeToken[OrderId]].tpe.classSymbol then Some(converter) else None

@Provider @Measured @Priority(100) class Tenant extends ContainerRequestFilter:
  def filter(c: ContainerRequestContext): Unit =
    if c.getHeaderString("X-Tenant").isEmpty then c.abortWith(Response.status(400).build())

@Provider @Measured @Priority(200) class Language extends ContainerRequestFilter:
  def filter(c: ContainerRequestContext): Unit = c.setProperty("locale", c.getHeaderString("Accept-Language").getOrElse("en"))

@Provider @Measured class Served extends ContainerResponseFilter:
  def filter(request: ContainerRequestContext, response: ContainerResponseContext): Unit = response.headers.putSingle("X-Served", "bench")

@Provider @Measured class Passing extends WriterInterceptor:
  def aroundWriteTo(context: WriterInterceptorContext): Unit = context.proceed()

object Orders:
  /** 1035 bytes of JSON, as experiment 4's. */
  val body: String =
    val items = (1 to 13).map(i => s"""{"line":$i,"article":"A-${1000 + i}","quantity":${i % 4 + 1},"price":"${i * 3}.50"}""")
    val text  = items.mkString("""{"order":42,"tenant":"t1","items":[""", ",", "]}")
    text + " " * (1035 - text.length)

@Path("bench/orders/{id}") @Measured class Orders:
  @GET def get(@PathParam id: OrderId, @HeaderParam("X-Tenant") tenant: String): String = Orders.body

@Path("bench/nothing") class Bare:
  @GET def get(): String = "ok"

/** A request the bench sends again and again: the seam's three traits in one object, which keeps what the runtime
  * answers and allocates nothing per request, so that the bytes counted are the runtime's. It has the members RS3 adds to
  * the seam too; against RS2's seam they are members of its own.
  */
final class Repeated(val method: String, val rawPath: String, val headers: Map[String, Seq[String]]) extends RestExchange, RequestBody, ResponseSink:
  val rawQuery: Option[String] = None
  val baseUri: URI             = URI.create("http://localhost/")
  var status: Int              = 0
  var length: Int              = 0
  var sent: Seq[(String, String)] = Nil
  private val empty            = Future.successful(new Array[Byte](0))

  def canBlock: Boolean      = false
  def body: RequestBody      = this
  def response: ResponseSink = this

  def execute(task: () => Unit): Unit                      = task()
  def block[T](future: Future[T]): T                       = throw new IllegalStateException("the bench does not block")
  def schedule(millis: Long, task: () => Unit): () => Unit = throw new IllegalStateException("the bench sets no timer")
  def attribute[T](key: ExchangeKey[T]): Option[T]         = None
  def report(cause: Throwable): Unit                       = throw new IllegalStateException("the runtime reported", cause)

  def present: Boolean           = false
  def bytes: Future[Array[Byte]] = empty
  def stream: InputStream        = new ByteArrayInputStream(new Array[Byte](0))

  def send(status: Int, headers: Seq[(String, String)], body: Array[Byte]): Unit =
    this.status = status
    length = body.length
    sent = headers
  def open(status: Int, headers: Seq[(String, String)]): OutputStream = throw new IllegalStateException("the bench's bodies fit the buffer")
  def abort(cause: Throwable): Unit                                    = ()

object BenchRs4:
  private def d[T](using TypeToken[T]): ClassDescriptor[?] = Reflection.registry.resolve[T]

  /** The application of the reference request; `more` adds to it. */
  def application(more: RestApplicationBuilder => RestApplicationBuilder = identity): RestApplication =
    more(RestApplication.builder.resources(d[Orders], d[Bare]).providers(d[OrderIds], d[Tenant], d[Language], d[Served], d[Passing])).build()

  def reference(): Repeated = new Repeated("GET", "/bench/orders/42", Map("x-tenant" -> Seq("t1"), "accept-language" -> Seq("de")))

  def nothing(): Repeated = new Repeated("GET", "/bench/nothing", Map.empty)

  /** Checks what an application answers the two before anything is timed. */
  def check(app: RestApplication, reference: Repeated, nothing: Repeated): Unit =
    app.handle(reference)
    if reference.status != 200 || reference.length != 1035 || !reference.sent.exists(_._1.equalsIgnoreCase("X-Served")) then
      sys.error(s"the reference request answered ${reference.status}, ${reference.length} bytes, ${reference.sent}")
    app.handle(nothing)
    if nothing.status != 200 || nothing.length != 2 then sys.error(s"the request without providers answered ${nothing.status}, ${nothing.length} bytes")

  private var sink = 0L

  def batch(app: RestApplication, r: Repeated, n: Int): Unit =
    var i = 0
    while i < n do
      app.handle(r)
      sink += r.status
      i += 1

  /** Nanoseconds per request over `millis`, in batches of 1000. */
  def timed(app: RestApplication, r: Repeated, millis: Long): Double =
    val deadline = Host.nanoTime() + millis * 1000000L
    var n        = 0L
    val t0       = Host.nanoTime()
    while Host.nanoTime() < deadline do
      batch(app, r, 1000)
      n += 1000
    (Host.nanoTime() - t0).toDouble / n

  /** Bytes per request over `n` requests, from the thread's counter; -1 where the platform has none. */
  def bytes(app: RestApplication, r: Repeated, n: Int): Long =
    val before = Host.allocatedBytes()
    if before < 0 then -1L
    else
      batch(app, r, n)
      (Host.allocatedBytes() - before) / n

  def median(xs: Seq[Double]): Double =
    val s = xs.sorted
    if s.size % 2 == 1 then s(s.size / 2) else (s(s.size / 2 - 1) + s(s.size / 2)) / 2

  def f1(x: Double): String =
    val r = math.round(x * 10)
    s"${r / 10}.${r % 10}"

  /** `bench rs4 [rounds] [round millis]`: two seconds of warm-up over both, then the rounds, each request timed in turn;
    * one line with the medians, the rounds' ranges and the bytes per request.
    */
  def run(args: Seq[String]): Unit =
    val rounds = args.headOption.map(_.toInt).getOrElse(9)
    val millis = args.drop(1).headOption.map(_.toLong).getOrElse(500L)
    val app    = application()
    val (r, z) = (reference(), nothing())
    check(app, r, z)
    val warm = Host.nanoTime() + 2000L * 1000000L
    while Host.nanoTime() < warm do
      batch(app, r, 1000)
      batch(app, z, 1000)
    val times = (1 to rounds).map { i =>
      if i % 2 == 0 then (timed(app, r, millis), timed(app, z, millis))
      else
        val zt = timed(app, z, millis)
        (timed(app, r, millis), zt)
    }
    val (rb, zb) = (bytes(app, r, 200000), bytes(app, z, 200000))
    val (rt, zt) = (times.map(_._1), times.map(_._2))
    println(
      s"rs4 on ${Host.name}: reference ${f1(median(rt))} ns (${f1(rt.min)} to ${f1(rt.max)}), nothing ${f1(median(zt))} ns (${f1(zt.min)} to ${f1(zt.max)}); " +
        s"bytes per request ${if rb < 0 then "not counted" else s"$rb and $zb"}; rounds $rounds of $millis ms; checksum ${sink & 1}"
    )
