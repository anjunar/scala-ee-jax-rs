package com.anjunar.scalaee.rs.tests.server.rs3

import java.io.{InputStream, OutputStream}
import java.nio.charset.StandardCharsets.UTF_8

import scala.annotation.StaticAnnotation
import scala.collection.mutable
import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.concurrent.duration.*

import com.anjunar.scalaee.annotation.Priority
import com.anjunar.scalaee.reflection.{Annotation, Type, TypeToken}
import com.anjunar.scalaee.reflection.annotation.reflect
import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.common.Streams
import com.anjunar.scalaee.rs.container.*
import com.anjunar.scalaee.rs.core.*
import com.anjunar.scalaee.rs.ext.*

// RS3's conformance resources and providers (docs/ARCHITECTURE.md 7.5, 8.2, 8.3, 8.5, 10.7): the counterparts that
// wait, parameter binders, AsyncResponse, streams in and out. What a database or a remote service would complete is a
// gate the scenario opens between turns, so that the log shows which turn of which request goes on where.

/** The callbacks of the providers below run where their gate is opened, as an application's would: parasitic. */
private val ec: ExecutionContext = ExecutionContext.parasitic

/** Named promises the scenarios complete, in the order they choose. */
object Gates:
  private val promises = mutable.LinkedHashMap.empty[String, Promise[Unit]]

  def apply(name: String): Future[Unit] = promise(name).future

  def open(name: String): Unit = promise(name).trySuccess(())

  def fail(name: String, e: Throwable): Unit = promise(name).tryFailure(e)

  def reset(): Unit =
    promises.clear()
    Trace.clear()

  private def promise(name: String): Promise[Unit] = promises.getOrElseUpdate(name, Promise[Unit]())

/** What the providers did, in order, for the scenario's log. */
object Trace:
  private val lines = mutable.ArrayBuffer.empty[String]

  def apply(line: String): Unit = lines += line

  def take(): Seq[String] =
    val l = lines.toSeq
    lines.clear()
    l

  def clear(): Unit = lines.clear()

private def isType[T](tpe: Type)(using t: TypeToken[T]): Boolean = tpe.classSymbol.isDefined && tpe.classSymbol == t.tpe.classSymbol

private def who(c: ContainerRequestContext): String = c.getHeaderString("X-Who").getOrElse("?")

// ---------------------------------------------------------------------------------------------------------------------
// Filters that wait (8.2)

@reflect @NameBinding final class Transactional extends StaticAnnotation

/** Begins a transaction: waits for its gate, then names it for the method, or answers instead. */
@Provider @Transactional @Priority(100) class Begin extends AsyncContainerRequestFilter:
  def filter(c: ContainerRequestContext): Future[Unit] =
    val w = who(c)
    Trace(s"begin $w at /${c.uriInfo.path}")
    Gates(s"begin $w").map { _ =>
      if w == "refused" then c.abortWith(Response.status(403).entity("refused after waiting").build())
      c.headers.putSingle("X-Tx", s"tx-$w")
    }(using ec)

/** A synchronous filter after the one that waits: it runs in the request's later turn, and sees that request. */
@Provider @Transactional @Priority(200) class Admit extends ContainerRequestFilter:
  def filter(c: ContainerRequestContext): Unit =
    Trace(s"admit ${who(c)} at /${c.uriInfo.path} with ${c.getHeaderString("X-Tx").getOrElse("no transaction")}")

/** Flushes after the method: waits for its gate, then marks the response. */
@Provider @Transactional class Flush extends AsyncContainerResponseFilter:
  def filter(request: ContainerRequestContext, response: ContainerResponseContext): Future[Unit] =
    val w = who(request)
    Trace(s"flush $w: ${response.status}")
    Gates(s"flush $w").map(_ => response.headers.putSingle("X-Flushed", w))(using ec)

@Path("rs3/tx") @Transactional class TxResource:
  @GET @Path("{name}") def get(@PathParam name: String, @HeaderParam("X-Tx") tx: String): String =
    Trace(s"method $name in $tx")
    s"$name in $tx"

// ---------------------------------------------------------------------------------------------------------------------
// Parameters that wait: a converter, binders, a body reader (8.2, 10.7)

final case class Item(id: String)
final case class Change(target: String, text: String)
final case class Prepared(target: Item, text: String)
final case class Ref(name: String, resolved: String)

/** Loads an item by its id: a converter that waits. */
@Provider class ItemLoader extends ParamConverterProvider:
  def getConverter(tpe: Type, annotations: Seq[Annotation]): Option[ParamConverter[?]] = None

  override def getAsyncConverter(tpe: Type, annotations: Seq[Annotation]): Option[AsyncParamConverter[?]] =
    if !isType[Item](tpe) then None
    else
      Some(new AsyncParamConverter[Item]:
        def fromString(value: String): Future[Item] =
          Trace(s"load $value")
          value match
            case "missing" => Future.failed(new NotFoundException(s"no item $value"))
            case "broken"  => Future.failed(new IllegalStateException("the store is down"))
            case _         => Gates(s"load $value").map(_ => Item(value))(using ec)
        def toString(value: Item): String = value.id
      )

/** A change of the item the path names, with the body as its text: bound from the whole request (10.7). */
@Provider class ChangeBinder extends ParameterBinder[Change]:
  def binds(tpe: Type, annotations: Seq[Annotation]): Boolean = isType[Change](tpe)

  def bind(context: BindingContext): Change =
    val id = context.uriInfo.pathParameters.get("id").flatMap(_.headOption).getOrElse("?")
    Trace(s"bind a change of $id from ${context.entity.length} bytes of ${context.mediaType.fold("nothing")(_.render)}")
    Change(id, new String(context.entity, UTF_8))

/** Loads the target, then prepares the change from the body: a binder that waits, on a parameter with `@PathParam`. */
@Provider class PreparingBinder extends AsyncParameterBinder[Prepared]:
  def binds(tpe: Type, annotations: Seq[Annotation]): Boolean = isType[Prepared](tpe)

  def bind(context: BindingContext): Future[Prepared] =
    val name = context.parameter.annotations.flatMap(_.instance).collectFirst { case p: PathParam => p.value }.getOrElse(context.parameter.name)
    val id   = context.uriInfo.pathParameters.get(name).flatMap(_.headOption).getOrElse("?")
    Trace(s"prepare $id for the parameter '${context.parameter.name}' (path '$name')")
    if id == "stale" then Future.failed(new WebApplicationException(409))
    else Gates(s"prepare $id").map(_ => Prepared(Item(id), new String(context.entity, UTF_8)))(using ec)

/** Resolves a reference: a body reader that waits. */
@Provider @Consumes("text/x-ref") class RefReader extends AsyncMessageBodyReader[Ref]:
  def isReadable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean = true

  def readFrom(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: InputStream): Future[Ref] =
    val name = Streams.readText(entityStream, mediaType)
    Trace(s"resolve $name")
    if name == "dangling" then Future.failed(new IllegalArgumentException(s"$name refers to nothing"))
    else Gates(s"resolve $name").map(_ => Ref(name, name.toUpperCase))(using ec)

@reflect @NameBinding final class Counted extends StaticAnnotation

/** A reader interceptor before the reader that waits: its `proceed()` waits where the platform blocks (C41). */
@Provider @Counted class CountingReader extends ReaderInterceptor:
  def aroundReadFrom(context: ReaderInterceptorContext): Any =
    Trace("counting: before the reader")
    val value = context.proceed()
    Trace(s"counting: the reader gave $value")
    value

@Path("rs3/items") class ItemResource:
  @GET @Path("{id}") def get(@PathParam id: Item): String = s"item ${id.id}"

  @GET @Path("pair/{a}/{b}") def pair(@PathParam a: Item, @PathParam b: Item): String = s"items ${a.id} and ${b.id}"

  @GET def find(@QueryParam ids: Seq[Item], @QueryParam extra: Option[Item]): String =
    s"items ${ids.map(_.id).mkString(", ")}; extra ${extra.fold("none")(_.id)}"

  @PUT @Path("{id}") def change(change: Change): String = s"change of ${change.target}: ${change.text}"

  @POST @Path("{id}/prepared") def prepare(@PathParam("id") change: Prepared): String = s"prepared ${change.target.id}: ${change.text}"

@Path("rs3/refs") class RefResource:
  @POST def ref(ref: Ref): String = s"${ref.name} is ${ref.resolved}"

  @POST @Path("counted") @Counted def counted(ref: Ref): String = s"counted ${ref.name} is ${ref.resolved}"

// ---------------------------------------------------------------------------------------------------------------------
// AsyncResponse (7.5, 8.3)

object Pending:
  val responses = mutable.LinkedHashMap.empty[String, AsyncResponse]
  var extended  = false

@Path("rs3/async") class AsyncResource:
  @GET @Path("{name}") def get(@PathParam name: String, @Suspended response: AsyncResponse): Unit =
    Pending.responses(name) = response
    Trace(s"suspended $name")
    name match
      case "now"     => response.resume(s"resumed by the method itself")
      case "timeout" => response.setTimeout(100.millis)
      case "handled" =>
        response.setTimeout(100.millis)
        response.setTimeoutHandler(r => r.resume("the handler answered after the timeout"))
      case "extended" =>
        response.setTimeout(100.millis)
        response.setTimeoutHandler { r =>
          if !Pending.extended then
            Pending.extended = true
            Trace("the handler extends the timeout by 50 ms")
            r.setTimeout(50.millis)
          else Trace("the handler does nothing")
        }
      case "throws" => throw new IllegalStateException("thrown before an answer")
      case _        =>
    response.register(failure => Trace(s"completed $name: ${failure.fold("normally")(e => s"with ${e.getClass.getSimpleName}")}"))

// ---------------------------------------------------------------------------------------------------------------------
// Writer interceptors that wait (8.2)

@reflect @NameBinding final class Ending extends StaticAnnotation
@reflect @NameBinding final class Braced extends StaticAnnotation

/** Ends the transaction before the body is written: waits for its gate, then calls `proceed()` from its callback. */
@Provider @Ending @Priority(200) class EndTx extends AsyncWriterInterceptor:
  def aroundWriteTo(context: AsyncWriterInterceptorContext): Future[Unit] =
    val name = String.valueOf(context.entity)
    Trace(s"end the transaction of $name")
    Gates(s"end $name")
      .flatMap { _ =>
        Trace(s"write $name")
        context.proceed()
      }(using ec)
      .map(_ => Trace(s"written $name"))(using ec)

/** A synchronous interceptor before the one that waits: its `proceed()` waits where the platform blocks (8.2). */
@Provider @Braced @Priority(100) class Brace extends WriterInterceptor:
  def aroundWriteTo(context: WriterInterceptorContext): Unit =
    context.outputStream.write('[')
    Trace("brace: proceed")
    context.proceed()
    Trace("brace: the rest of the chain is done")
    context.outputStream.write(']')

/** A synchronous interceptor after the last one that waits: it needs nothing. */
@Provider @Ending @Priority(300) class Shout extends WriterInterceptor:
  def aroundWriteTo(context: WriterInterceptorContext): Unit =
    context.entity = String.valueOf(context.entity).toUpperCase
    context.proceed()

@Path("rs3/write") class WriteResource:
  @GET @Path("ending/{name}") @Ending def ending(@PathParam name: String): String = name

  @GET @Path("braced/{name}") @Ending @Braced def braced(@PathParam name: String): String = name

// ---------------------------------------------------------------------------------------------------------------------
// Streams (8.5)

private def write(out: OutputStream, text: String): Unit =
  val b = text.getBytes(UTF_8)
  out.write(b, 0, b.length)

@Path("rs3/streams") class StreamResource:
  @GET @Path("small") def small(): StreamingOutput = out => write(out, "small")

  @GET @Path("large") def large(): StreamingOutput = out => for i <- 1 to 5 do write(out, s"part $i; ")

  @GET @Path("fails-early") def failsEarly(): StreamingOutput = out =>
    write(out, "x")
    throw new IllegalStateException("failed before the commit")

  @GET @Path("fails-late") def failsLate(): StreamingOutput = out =>
    for i <- 1 to 3 do write(out, s"part $i; ")
    throw new IllegalStateException("failed after the commit")

  @GET @Path("text") @Produces("text/plain") def text(): String = "a text longer than the buffer of the test"

  @POST @Path("upload") def upload(in: InputStream): String =
    val chunk = new Array[Byte](64)
    val parts = mutable.ArrayBuffer.empty[String]
    var n     = in.read(chunk)
    while n >= 0 do
      val part = new String(chunk, 0, n, UTF_8)
      Trace(s"read '$part'")
      parts += part
      n = in.read(chunk)
    parts.mkString("|")

// ---------------------------------------------------------------------------------------------------------------------
// Every stage that waits, for the interleaving scenario (18.3): a request filter, a converter, the result, a response
// filter and a writer interceptor, each with a gate per request.

@reflect @NameBinding final class Mixed extends StaticAnnotation

final case class Ticket(id: String)

/** Records which request each member saw where it ran, to show that none saw the other's. */
object Seen:
  val wrong = mutable.ArrayBuffer.empty[String]

  def check(member: String, expected: String, path: String): Unit =
    if !path.endsWith(expected) then wrong += s"$member of $expected saw /$path"

@Provider @Mixed class MixBegin extends AsyncContainerRequestFilter:
  def filter(c: ContainerRequestContext): Future[Unit] =
    val w = who(c)
    Seen.check("the request filter", w, c.uriInfo.path)
    Gates(s"$w filter").map(_ => c.headers.putSingle("X-Seen", s"filter $w"))(using ec)

@Provider @Mixed @Priority(6000) class MixCheck extends ContainerRequestFilter:
  def filter(c: ContainerRequestContext): Unit = Seen.check("the filter after it", who(c), c.uriInfo.path)

@Provider class TicketLoader extends ParamConverterProvider:
  def getConverter(tpe: Type, annotations: Seq[Annotation]): Option[ParamConverter[?]] = None

  override def getAsyncConverter(tpe: Type, annotations: Seq[Annotation]): Option[AsyncParamConverter[?]] =
    if !isType[Ticket](tpe) then None
    else
      Some(new AsyncParamConverter[Ticket]:
        def fromString(value: String): Future[Ticket] = Gates(s"$value converter").map(_ => Ticket(value))(using ec)
        def toString(value: Ticket): String           = value.id
      )

@Provider @Mixed class MixFlush extends AsyncContainerResponseFilter:
  def filter(request: ContainerRequestContext, response: ContainerResponseContext): Future[Unit] =
    val w = who(request)
    Seen.check("the response filter", w, request.uriInfo.path)
    Gates(s"$w response").map(_ => response.headers.putSingle("X-Flushed", w))(using ec)

@Provider @Mixed class MixEnd extends AsyncWriterInterceptor:
  def aroundWriteTo(context: AsyncWriterInterceptorContext): Future[Unit] =
    val w = String.valueOf(context.entity).takeWhile(_ != ' ')
    Gates(s"$w writer").flatMap(_ => context.proceed())(using ec)

@Path("rs3/mix") @Mixed class MixResource:
  @GET @Path("{id}") def get(@PathParam id: Ticket, @HeaderParam("X-Seen") seen: String): Future[String] =
    Gates(s"${id.id} result").map(_ => s"${id.id} after $seen")(using ec)

// ---------------------------------------------------------------------------------------------------------------------
// What a deployment refuses (9.4, 8.2)

/** Global: a synchronous writer interceptor before one that waits, on every method. */
@Provider @Priority(100) class GlobalBrace extends WriterInterceptor:
  def aroundWriteTo(context: WriterInterceptorContext): Unit = context.proceed()

@Provider @Priority(200) class GlobalEnd extends AsyncWriterInterceptor:
  def aroundWriteTo(context: AsyncWriterInterceptorContext): Future[Unit] = context.proceed()

@Path("rs3/bad/plain") class PlainResource:
  @GET def get(): String = "plain"

@reflect class ItemBean(@PathParam val id: Item)

@Path("rs3/bad/bean/{id}") class WaitingBean:
  @GET def get(@BeanParam bean: ItemBean): String = bean.id.id

@Path("rs3/bad/constructor/{id}") class WaitingConstructor(@PathParam id: Item):
  @GET def get(): String = id.id

@Path("rs3/bad/suspended") class BadSuspended:
  @GET @Path("type") def notAsyncResponse(@Suspended response: String): Unit = ()

  @GET @Path("result") def returns(@Suspended response: AsyncResponse): String = "a value"

  @GET @Path("two") def two(@Suspended a: AsyncResponse, @Suspended b: AsyncResponse): Unit = ()
