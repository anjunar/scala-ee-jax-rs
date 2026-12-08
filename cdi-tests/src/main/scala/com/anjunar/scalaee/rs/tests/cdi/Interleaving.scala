package com.anjunar.scalaee.rs.tests.cdi

import scala.annotation.StaticAnnotation
import scala.collection.mutable
import scala.concurrent.{ExecutionContext, Future, Promise}

import com.anjunar.scalaee.reflection.{Annotation, Type, TypeToken}
import com.anjunar.scalaee.reflection.annotation.reflect
import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.container.*
import com.anjunar.scalaee.rs.ext.*

// RS4's leftover, built after RS5: RS3's interleaving scenario with CDI. Two requests through five stages that wait, a
// request filter, a converter, the resource method, a response filter and a writer interceptor, every member a bean
// that injects the request-scoped Work; the gates opened in every order of the ten stages. Each member, where the
// runtime calls it, compares the Work it sees through its client proxy with the request it serves (12.3: the runtime
// binds the request's contexts to every turn of its own).

@reflect @NameBinding final class Interleaved extends StaticAnnotation

final case class Pass(id: String)

/** The gates of one order, by "<who> <stage>". */
object Turnstiles:
  private val promises = mutable.HashMap.empty[String, Promise[Unit]]

  def apply(name: String): Future[Unit] = promises.getOrElseUpdate(name, Promise[Unit]()).future
  def open(name: String): Unit          = { val _ = promises.getOrElseUpdate(name, Promise[Unit]()).trySuccess(()) }
  def reset(): Unit                     = promises.clear()

/** What the members saw: the owner of the Work at each stage, and every stage where it was not the request's own. */
object Sightings:
  val wrong = mutable.ArrayBuffer.empty[String]
  var seen  = 0

  def check(member: String, expected: String, work: Work): Unit =
    seen += 1
    val owner = try work.owner catch case scala.util.control.NonFatal(t) => s"no request (${t.getClass.getSimpleName})"
    if owner != expected then wrong += s"$member of $expected saw the Work of $owner"

  def reset(): Unit =
    wrong.clear()
    seen = 0

private val parasitic: ExecutionContext = ExecutionContext.parasitic

@Provider @Interleaved
final class TurnBegin(work: Work) extends AsyncContainerRequestFilter:
  def filter(c: ContainerRequestContext): Future[Unit] =
    val who = c.uriInfo.path.split('/').last
    Sightings.check("the request filter", who, work)
    Turnstiles(s"$who filter").map(_ => c.headers.putSingle("X-Seen", s"filter $who"))(using parasitic)

@Provider
final class PassLoader(work: Work) extends ParamConverterProvider:
  def getConverter(tpe: Type, annotations: Seq[Annotation]): Option[ParamConverter[?]] = None

  override def getAsyncConverter(tpe: Type, annotations: Seq[Annotation]): Option[AsyncParamConverter[?]] =
    if tpe.classSymbol.isEmpty || tpe.classSymbol != summon[TypeToken[Pass]].tpe.classSymbol then None
    else
      Some(new AsyncParamConverter[Pass]:
        def fromString(value: String): Future[Pass] =
          Sightings.check("the converter", value, work)
          Turnstiles(s"$value converter").map(_ => Pass(value))(using parasitic)
        def toString(value: Pass): String = value.id
      )

@Provider @Interleaved
final class TurnFlush(work: Work) extends AsyncContainerResponseFilter:
  def filter(request: ContainerRequestContext, response: ContainerResponseContext): Future[Unit] =
    val who = request.uriInfo.path.split('/').last
    Sightings.check("the response filter", who, work)
    Turnstiles(s"$who response").map(_ => response.headers.putSingle("X-Flushed", who))(using parasitic)

@Provider @Interleaved
final class TurnEnd(work: Work) extends AsyncWriterInterceptor:
  def aroundWriteTo(context: AsyncWriterInterceptorContext): Future[Unit] =
    val who = String.valueOf(context.entity).takeWhile(_ != ' ')
    Sightings.check("the writer interceptor", who, work)
    Turnstiles(s"$who writer").flatMap(_ => context.proceed())(using parasitic)

@Path("turns") @Interleaved
class Turns(work: Work):
  @GET @Path("{id}")
  def get(@PathParam("id") id: Pass, @HeaderParam("X-Seen") seen: String): Future[String] =
    Sightings.check("the resource method", id.id, work)
    Turnstiles(s"${id.id} result").map(_ => s"${id.id} after $seen")(using parasitic)
