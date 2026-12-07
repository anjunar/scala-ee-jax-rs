package com.anjunar.scalaee.rs.rs0.exp4

import scala.collection.mutable
import scala.concurrent.Future

// RS0, experiment 4 (docs/ARCHITECTURE.md 18.1): the server's provider API of 7.4 and 8.2, reduced to what the experiment
// runs. Jakarta's synchronous traits keep their shape; five of the six counterparts that wait are here (the parameter
// binder's is the converter's twin and runs through the same stage). Bodies are strings (7.3: in memory). Two liberties,
// both for the log: a converter and a body reader are given the request, so that their lines can name it, and
// `RequestContext.name` is the experiment's label of a request (A, B, ...).

/** A response: made by `abortWith`, by the result (7.5) or by an exception mapper (7.6). */
final class Response(var status: Int, var entity: Any, var mediaType: String | Null):
  val headers: mutable.ArrayBuffer[(String, String)] = mutable.ArrayBuffer.empty
  /** What the writer chain wrote; buffered, so that a failure after the writer can still become an error response. */
  var body: String | Null = null
  def describe: String =
    val h = if headers.isEmpty then "" else headers.map((n, v) => s"$n: $v").mkString(" {", ", ", "}")
    val b = if body == null then "" else s" '$body'"
    s"$status${if mediaType == null then "" else " " + mediaType}$h$b"

/** `ContainerRequestContext`, as far as the experiment uses it. */
trait RequestContext:
  def name: String
  def method: String
  def path: String
  def header(name: String): String | Null
  def property(name: String): Any
  def setProperty(name: String, value: Any): Unit
  def abortWith(response: Response): Unit

trait ContainerRequestFilter:
  def filter(context: RequestContext): Unit

/** 8.2: the counterpart that waits. */
trait AsyncContainerRequestFilter:
  def filter(context: RequestContext): Future[Unit]

trait ContainerResponseFilter:
  def filter(request: RequestContext, response: Response): Unit

trait AsyncContainerResponseFilter:
  def filter(request: RequestContext, response: Response): Future[Unit]

trait ParamConverter:
  def fromString(context: RequestContext, value: String): Any

trait AsyncParamConverter:
  def fromString(context: RequestContext, value: String): Future[Any]

trait ReaderInterceptorContext:
  def request: RequestContext
  def proceed(): Any

/** Reader interceptors have no counterpart (8.2): in a chain whose reader waits, each of them comes before it. */
trait ReaderInterceptor:
  def aroundReadFrom(context: ReaderInterceptorContext): Any

trait MessageBodyReader:
  def readFrom(context: RequestContext, body: String): Any

trait AsyncMessageBodyReader:
  def readFrom(context: RequestContext, body: String): Future[Any]

trait WriterInterceptorContext:
  def request: RequestContext
  def response: Response
  def proceed(): Unit

trait AsyncWriterInterceptorContext:
  def request: RequestContext
  def response: Response
  def proceed(): Future[Unit]

trait WriterInterceptor:
  def aroundWriteTo(context: WriterInterceptorContext): Unit

trait AsyncWriterInterceptor:
  def aroundWriteTo(context: AsyncWriterInterceptorContext): Future[Unit]

/** Stays synchronous (8.2): it turns an object into the body. */
trait MessageBodyWriter:
  def writeTo(request: RequestContext, response: Response): String

/** Stays synchronous (8.2). `handles` stands for the exception class a mapper is declared for (7.6). */
trait ExceptionMapper:
  def handles(e: Throwable): Boolean
  def toResponse(request: RequestContext, e: Throwable): Response

/** `@Suspended AsyncResponse` (7.5): the response is made when `resume` is called, from anywhere. */
trait AsyncResponse:
  def resume(value: Any): Boolean
  def resume(failure: Throwable): Boolean

final class NotFoundException(message: String) extends RuntimeException(message)
