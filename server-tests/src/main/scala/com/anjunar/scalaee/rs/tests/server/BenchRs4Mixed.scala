package com.anjunar.scalaee.rs.tests.server.brs4

import scala.annotation.StaticAnnotation
import scala.concurrent.Future

import com.anjunar.scalaee.reflection.{Annotation, ClassDescriptor, Reflection, Type, TypeToken}
import com.anjunar.scalaee.reflection.annotation.reflect
import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.container.*
import com.anjunar.scalaee.rs.ext.*
import com.anjunar.scalaee.rs.runtime.RestApplication
import com.anjunar.scalaee.rs.tests.server.Host

// B-RS4's other half, on RS3's runtime only: the reference request in an application without counterparts that wait and
// in one that has them, bound to other methods (experiment 4's "alone" and "mixed", docs/rs0/exp4.md 4.1). Their futures
// are complete, so that a request through them ends in its first turn on the bench's exchange, as the reference does.

final case class Slow(value: Int)

@reflect @NameBinding final class Waiting extends StaticAnnotation

@Provider class SlowIds extends ParamConverterProvider:
  private val converter = new AsyncParamConverter[Slow]:
    def fromString(value: String): Future[Slow] = Future.successful(Slow(value.toInt))
    def toString(value: Slow): String           = value.value.toString

  def getConverter(tpe: Type, annotations: Seq[Annotation]): Option[ParamConverter[?]] = None

  override def getAsyncConverter(tpe: Type, annotations: Seq[Annotation]): Option[AsyncParamConverter[?]] =
    if tpe.classSymbol.isDefined && tpe.classSymbol == summon[TypeToken[Slow]].tpe.classSymbol then Some(converter) else None

@Provider @Waiting class Opening extends AsyncContainerRequestFilter:
  def filter(c: ContainerRequestContext): Future[Unit] = Future.unit

@Provider @Waiting class Closing extends AsyncContainerResponseFilter:
  def filter(request: ContainerRequestContext, response: ContainerResponseContext): Future[Unit] = Future.unit

@Provider @Waiting class Ending extends AsyncWriterInterceptor:
  def aroundWriteTo(context: AsyncWriterInterceptorContext): Future[Unit] = context.proceed()

@Path("bench/slow/{id}") @Waiting class SlowOrders:
  @GET def get(@PathParam id: Slow, @HeaderParam("X-Tenant") tenant: String): Future[String] = Future.successful(Orders.body)

object BenchRs4Mixed:
  private def d[T](using TypeToken[T]): ClassDescriptor[?] = Reflection.registry.resolve[T]

  /** `bench rs4-mixed [rounds] [round millis]`: the reference request on both applications, in batches of 1000 that
    * alternate, the side that goes first alternating too; a round's ratio is with over without. Alone, then mixed: 20000
    * requests through the counterparts before every round.
    */
  def run(args: Seq[String]): Unit =
    import BenchRs4.*
    val rounds  = args.headOption.map(_.toInt).getOrElse(9)
    val millis  = args.drop(1).headOption.map(_.toLong).getOrElse(500L)
    val without = application()
    val withIt  = application(_.resources(d[SlowOrders]).providers(d[SlowIds], d[Opening], d[Closing], d[Ending]))
    val (a, za) = (reference(), nothing())
    val (b, zb) = (reference(), nothing())
    val slow    = new Repeated("GET", "/bench/slow/42", Map("x-tenant" -> Seq("t1")))
    check(without, a, za)
    check(withIt, b, zb)
    withIt.handle(slow)
    if slow.status != 200 || slow.length != 1035 then sys.error(s"the request through the counterparts answered ${slow.status}, ${slow.length} bytes")

    def round(first: Boolean): Double =
      val deadline = Host.nanoTime() + 2 * millis * 1000000L
      var (ta, tb, n) = (0L, 0L, 0L)
      var aFirst      = first
      while Host.nanoTime() < deadline do
        if aFirst then
          val t0 = Host.nanoTime(); batch(without, a, 1000); val t1 = Host.nanoTime(); batch(withIt, b, 1000)
          ta += t1 - t0; tb += Host.nanoTime() - t1
        else
          val t0 = Host.nanoTime(); batch(withIt, b, 1000); val t1 = Host.nanoTime(); batch(without, a, 1000)
          tb += t1 - t0; ta += Host.nanoTime() - t1
        n += 1000
        aFirst = !aFirst
      tb.toDouble / ta

    def phase(mixed: Boolean): (Double, Double, Double) =
      val ratios = (1 to rounds).map { i =>
        if mixed then batch(withIt, slow, 20000)
        round(i % 2 == 0)
      }
      (median(ratios), ratios.min, ratios.max)

    val warm = Host.nanoTime() + 2000L * 1000000L
    while Host.nanoTime() < warm do
      batch(without, a, 1000)
      batch(withIt, b, 1000)
      batch(withIt, slow, 100)
    val base           = timed(without, a, millis)
    val (am, al, ah)   = phase(mixed = false)
    val (mm, ml, mh)   = phase(mixed = true)
    val (ab, bb, sb)   = (bytes(without, a, 200000), bytes(withIt, b, 200000), bytes(withIt, slow, 200000))
    def g(x: Double): String =
      val r = math.round(x * 100)
      s"${r / 100}.${if r % 100 < 10 then "0" else ""}${r % 100}"
    println(
      s"rs4-mixed on ${Host.name}: reference without ${f1(base)} ns; with over without, alone ${g(am)} (${g(al)} to ${g(ah)}), mixed ${g(mm)} (${g(ml)} to ${g(mh)}); " +
        s"bytes per request ${if ab < 0 then "not counted" else s"$ab without, $bb with, $sb through the counterparts"}; rounds $rounds of 2 x $millis ms"
    )
