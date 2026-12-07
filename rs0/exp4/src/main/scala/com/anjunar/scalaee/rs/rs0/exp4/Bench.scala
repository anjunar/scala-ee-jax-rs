package com.anjunar.scalaee.rs.rs0.exp4

import scala.concurrent.Future

/** B-RS4 (15.2): the synchronous path with and without the waiting mechanism, "no difference beyond noise; no allocation
  * by the mechanism"; 18.1's kill criterion: more than a tenth of the synchronous path's throughput.
  *
  * Without: SyncRuntime, the same stages as a runtime without the counterparts would run them. With: Runtime, the
  * pipeline of 8.2, on the same plan. Two workloads: the reference request of 15.2 (GET, a converted path parameter, two
  * request filters, a response filter, a writer interceptor, a JSON body of a kilobyte) and the same plan with providers
  * that do nothing, where the runtime's own work is all there is. Then the same after requests whose plans hold the
  * counterparts have gone through the same runtime, so that its call sites have seen both forms, as in an application
  * that has both.
  * Without and with are measured in alternating batches, so that a collection or a compilation falls on both alike.
  */
object Bench:
  private final class Post(val id: Int, val title: String, val text: String, val tags: Array[String]):
    def json: String =
      val sb = new java.lang.StringBuilder(1200)
      sb.append("{\"id\":").append(id).append(",\"title\":\"").append(title).append("\",\"text\":\"").append(text).append("\",\"tags\":[")
      var i = 0
      while i < tags.length do
        if i > 0 then sb.append(',')
        sb.append('"').append(tags(i)).append('"')
        i += 1
      sb.append("]}").toString

  private val posts = Array.tabulate(8)(i => new Post(i, s"Post number $i", "x" * 960 + i, Array("scala", "rest", "bench")))

  private final class PostResource:
    def get(p: Post): Post = p

  private val method = new ResourceMethod("get", "GET", "/posts/{id}", _ => new PostResource,
    (i, a) => i.asInstanceOf[PostResource].get(a(0).asInstanceOf[Post]), produces = "application/json")

  // The reference request's providers, each in both forms.
  private object Auth extends ContainerRequestFilter:
    def filter(c: RequestContext): Unit = if c.header("Authorization") == null then c.abortWith(new Response(401, null, null))
  private object TxBegin extends ContainerRequestFilter:
    def filter(c: RequestContext): Unit = c.setProperty("tx", "begun")
  private object TxBeginAsync extends AsyncContainerRequestFilter:
    def filter(c: RequestContext): Future[Unit] =
      c.setProperty("tx", "begun")
      Future.unit
  private object Load extends ParamConverter:
    def fromString(c: RequestContext, value: String): Any = posts(Integer.parseInt(value) & 7)
  private object LoadAsync extends AsyncParamConverter:
    private val loaded                                            = posts.map(p => Future.successful[Any](p))
    def fromString(c: RequestContext, value: String): Future[Any] = loaded(Integer.parseInt(value) & 7)
  private val flushed = ("X-Tx", "flushed")
  private object Flush extends ContainerResponseFilter:
    def filter(request: RequestContext, response: Response): Unit = response.headers += flushed
  private object FlushAsync extends AsyncContainerResponseFilter:
    def filter(request: RequestContext, response: Response): Future[Unit] =
      response.headers += flushed
      Future.unit
  private object TxEnd extends WriterInterceptor:
    def aroundWriteTo(c: WriterInterceptorContext): Unit =
      c.proceed()
      if c.request.property("tx") == null then throw new IllegalStateException("no transaction")
  private object TxEndAsync extends AsyncWriterInterceptor:
    def aroundWriteTo(c: AsyncWriterInterceptorContext): Future[Unit] = c.proceed()
  private object Json extends MessageBodyWriter:
    def writeTo(request: RequestContext, response: Response): String = response.entity.asInstanceOf[Post].json

  // Providers that do nothing.
  private object Nop extends ContainerRequestFilter:
    def filter(c: RequestContext): Unit = ()
  private object NopAsync extends AsyncContainerRequestFilter:
    def filter(c: RequestContext): Future[Unit] = Future.unit
  private object Fixed extends ParamConverter:
    def fromString(c: RequestContext, value: String): Any = posts(0)
  private object FixedAsync extends AsyncParamConverter:
    private val loaded                                            = Future.successful[Any](posts(0))
    def fromString(c: RequestContext, value: String): Future[Any] = loaded
  private object NopResponse extends ContainerResponseFilter:
    def filter(request: RequestContext, response: Response): Unit = ()
  private object NopResponseAsync extends AsyncContainerResponseFilter:
    def filter(request: RequestContext, response: Response): Future[Unit] = Future.unit
  private object Pass extends WriterInterceptor:
    def aroundWriteTo(c: WriterInterceptorContext): Unit = c.proceed()
  private object PassAsync extends AsyncWriterInterceptor:
    def aroundWriteTo(c: AsyncWriterInterceptorContext): Future[Unit] = c.proceed()
  private object Constant extends MessageBodyWriter:
    def writeTo(request: RequestContext, response: Response): String = "{}"

  private def plan(requestFilters: Array[AnyRef], converter: AnyRef, responseFilters: Array[AnyRef], writerInterceptors: Array[AnyRef],
                   writer: MessageBodyWriter): Plan =
    new Plan(method, requestFilters, Array(new Param("id", converter)), Array.empty, null, responseFilters, writerInterceptors, writer, Array.empty)

  private val reference        = plan(Array(Auth, TxBegin), Load, Array(Flush), Array(TxEnd), Json)
  private val referenceWaiting = plan(Array(Auth, TxBeginAsync), LoadAsync, Array(FlushAsync), Array(TxEndAsync), Json)
  private val bare             = plan(Array(Nop, Nop), Fixed, Array(NopResponse), Array(Pass), Constant)
  private val bareWaiting      = plan(Array(Nop, NopAsync), FixedAsync, Array(NopResponseAsync), Array(PassAsync), Constant)

  /** Requests per batch: the two sides of a pair alternate batch by batch. */
  private final val Batch = 1000

  def run(): Unit =
    val floor   = new BenchFloor
    val withIt  = new Runtime(floor, viaFloor = true, trace = false)
    val without = new SyncRuntime(floor)
    val request = new Request("bench", "GET", "/posts/3", Map("id" -> "3"), Map("Authorization" -> "Bearer t"), null)
    val referenceSync = without.prepare(reference)
    val bareSync      = without.prepare(bare)

    def viaWith(p: Plan): Int => Unit = n =>
      var i = 0
      while i < n do
        withIt.handle(new Exchange(request, p))
        i += 1
    def viaWithout(p: SyncPlan): Int => Unit = n =>
      var i = 0
      while i < n do
        without.handle(new Exchange(request, p.plan), p)
        i += 1
    def bytes(body: Int => Unit): Long =
      val n  = 200000
      val b0 = Platform.allocatedBytes()
      body(n)
      val b1 = Platform.allocatedBytes()
      if b0 < 0 then -1L else (b1 - b0) / n

    // Before anything is measured: the waiting plans give the same responses through Runtime.
    for (sync, waiting) <- Seq(reference -> referenceWaiting, bare -> bareWaiting) do
      val a = new Exchange(request, sync)
      withIt.handle(a)
      val b = new Exchange(request, waiting)
      new Runtime(new BenchFloor, viaFloor = true, trace = false).handle(b)
      if a.response.nn.describe != b.response.nn.describe then sys.error(s"B-RS4: ${a.response.nn.describe} against ${b.response.nn.describe}")

    // A pair is measured in alternating batches, the side that goes first alternating too, so that what disturbs a round
    // (a collection, a compilation, the machine) falls on both sides alike. A round's ratio is the time with the
    // mechanism over the time without; the figure is the median of 9 rounds' ratios.
    final class Pair(val without: Int => Unit, val withIt: Int => Unit)
    def round(p: Pair, millis: Long): (Double, Double) =
      val deadline = System.nanoTime() + millis * 1000000L
      var a        = 0L
      var b        = 0L
      var n        = 0L
      var first    = true
      while System.nanoTime() < deadline do
        val t0 = System.nanoTime()
        if first then p.without(Batch) else p.withIt(Batch)
        val t1 = System.nanoTime()
        if first then p.withIt(Batch) else p.without(Batch)
        val t2 = System.nanoTime()
        if first then
          a += t1 - t0
          b += t2 - t1
        else
          b += t1 - t0
          a += t2 - t1
        first = !first
        n += Batch
      (a.toDouble / n, b.toDouble / n)

    val pairs = Vector(new Pair(viaWithout(referenceSync), viaWith(reference)), new Pair(viaWithout(bareSync), viaWith(bare)))
    pairs.foreach(p => round(p, 2000))
    val alone      = Vector.fill(9)(pairs.map(p => round(p, 500)))
    val aloneBytes = pairs.map(p => (bytes(p.without), bytes(p.withIt)))
    // The type tests see waiting stages: requests of the plans with the counterparts through the same runtime, before the
    // measurement and before each of its rounds, as in an application that has both.
    viaWith(referenceWaiting)(200000)
    viaWith(bareWaiting)(200000)
    val mixed = Vector.fill(9) {
      viaWith(referenceWaiting)(20000)
      viaWith(bareWaiting)(20000)
      pairs.map(p => round(p, 500))
    }
    val mixedBytes = pairs.map(p => (bytes(p.without), bytes(p.withIt)))

    def median(xs: Seq[Double]): Double = xs.sorted.apply(xs.size / 2)
    def f(x: Double): String            = math.round(x).toString
    def g(x: Double): String =
      val r = math.round(x * 100)
      s"${r / 100}.${if r % 100 < 10 then "0" else ""}${r % 100}"
    def allocated(b: (Long, Long)): String =
      if b._1 < 0 then "allocation not measured on this platform"
      else s"allocated per request ${b._1} bytes without, ${b._2} with (${if b._2 - b._1 >= 0 then "+" else ""}${b._2 - b._1})"

    def report(rounds: Vector[Vector[(Double, Double)]], bytes: Vector[(Long, Long)], i: Int): (String, Double) =
      val ratios = rounds.map(r => r(i)._2 / r(i)._1)
      val ratio  = median(ratios)
      (s"without ${f(median(rounds.map(_(i)._1)))} ns, with ${f(median(rounds.map(_(i)._2)))} ns: ratio ${g(ratio)} (rounds ${g(ratios.min)} to ${g(ratios.max)}); ${allocated(bytes(i))}", ratio)

    val (refAlone, refAloneRatio)   = report(alone, aloneBytes, 0)
    val (bareAlone, _)              = report(alone, aloneBytes, 1)
    val (refMixed, refMixedRatio)   = report(mixed, mixedBytes, 0)
    val (bareMixed, _)              = report(mixed, mixedBytes, 1)
    val worst                       = math.max(refAloneRatio, refMixedRatio)
    println(s"B-RS4 on ${Platform.name}: the synchronous path without the waiting mechanism (SyncRuntime) and with it (Runtime), in alternating batches of $Batch requests")
    println(s"  the reference request: GET, a converted path parameter, two request filters, a response filter, a writer interceptor, a JSON body of ${reference.writer.writeTo(null, new Response(200, posts(3), null)).length} bytes")
    println(s"    alone   $refAlone")
    println(s"    mixed   $refMixed")
    println(s"  the same plan, providers that do nothing")
    println(s"    alone   $bareAlone")
    println(s"    mixed   $bareMixed")
    println(s"  mixed: after requests whose plans hold the counterparts went through the same runtime, before every round")
    println(s"  throughput of the reference request with the mechanism: ${g(1 / worst)} of that without, at the worse of the two; kill criterion of 18.1 (below 0.90): ${if worst > 1 / 0.9 then "REACHED" else "not reached"}")
    println(s"  (checksum ${floor.sink})")
