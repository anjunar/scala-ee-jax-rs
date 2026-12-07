package com.anjunar.scalaee.rs.ext

import java.io.{InputStream, OutputStream}

import scala.concurrent.Future
import scala.reflect.ClassTag

import com.anjunar.scalaee.reflection.{Annotation, Type, TypeToken}
import com.anjunar.scalaee.rs.core.{MediaType, MultivaluedMap, Response}

// Entity providers, interceptors and exception mappers (docs/ARCHITECTURE.md 7.3, 7.4, 7.6, 8.2, 10.3), shared by both
// sides (11.6), in Jakarta REST's shape with the types of 10.1: the type as Reflection's `Type`, the annotations as
// Reflection's, a body as a stream over memory (7.3: the body is read whole first; 8.5).

/** Reads an entity of type `T` from a body. `T` is taken from the compiler where a class extends the trait, and the
  * runtime orders readers by it (7.3). A reader's class may name the media types it reads with `@Consumes`.
  */
trait MessageBodyReader[T](using t: TypeToken[T]):
  /** `T`. */
  final def readerType: Type = t.tpe

  def isReadable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean

  def readFrom(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: InputStream): T

/** The counterpart of [[MessageBodyReader]] that waits (8.2): lets the mapper's resolver load what a document refers to.
  * Chosen among the readers as one of them, by nearness, media type and priority (7.3). The server's only. Reader
  * interceptors have no counterpart: in a chain whose reader waits, each of them waits inside its `proceed()`, which
  * only a platform that blocks can do (8.2, C41).
  */
trait AsyncMessageBodyReader[T](using t: TypeToken[T]):
  /** `T`. */
  final def readerType: Type = t.tpe

  def isReadable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean

  def readFrom(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: InputStream): Future[T]

/** Writes an entity of type `T` to a body. Writers are chosen by the nearness of `T` to the entity's type first (7.3). A
  * writer's class may name the media types it writes with `@Produces`.
  */
trait MessageBodyWriter[T](using t: TypeToken[T]):
  /** `T`. */
  final def writerType: Type = t.tpe

  def isWriteable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean

  /** Writes the value; may add headers, which are sent if the body has not begun. */
  def writeTo(value: T, tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: OutputStream): Unit

/** What the reader and writer chains share: the type, the annotations and the media type, which a member may change for
  * those after it, and the properties of the request or the call.
  */
trait InterceptorContext:
  def tpe: Type
  def tpe_=(value: Type): Unit
  def annotations: Seq[Annotation]
  def annotations_=(value: Seq[Annotation]): Unit
  def mediaType: MediaType
  def mediaType_=(value: MediaType): Unit
  def property(name: String): Option[Any]
  def setProperty(name: String, value: Any): Unit
  def removeProperty(name: String): Unit
  def propertyNames: Seq[String]

trait ReaderInterceptorContext extends InterceptorContext:
  /** The next interceptor, or the reader: the entity. */
  def proceed(): Any
  def inputStream: InputStream
  def inputStream_=(value: InputStream): Unit
  /** The headers of the request, or of the response a client reads; changes are seen by those after. */
  def headers: MultivaluedMap[String, String]

trait WriterInterceptorContext extends InterceptorContext:
  /** The next interceptor, or the writer. */
  def proceed(): Unit
  def entity: Any
  def entity_=(value: Any): Unit
  def outputStream: OutputStream
  def outputStream_=(value: OutputStream): Unit
  /** The headers to send; they may still change until the writer has written. */
  def headers: MultivaluedMap[String, String]

/** The context of a writer interceptor that waits (8.2). */
trait AsyncWriterInterceptorContext extends InterceptorContext:
  def proceed(): Future[Unit]
  def entity: Any
  def entity_=(value: Any): Unit
  def outputStream: OutputStream
  def outputStream_=(value: OutputStream): Unit
  def headers: MultivaluedMap[String, String]

/** Around the body reader, by ascending priority (7.3, 7.4). Has no counterpart that waits (8.2, C41). */
trait ReaderInterceptor:
  def aroundReadFrom(context: ReaderInterceptorContext): Any

/** Around the body writer, by ascending priority (MATERIAL C1). */
trait WriterInterceptor:
  def aroundWriteTo(context: WriterInterceptorContext): Unit

/** The counterpart that waits (8.2). A synchronous interceptor after the last waiting one needs nothing; one before it
  * has to wait inside its `proceed()`, which only a platform that blocks can do.
  */
trait AsyncWriterInterceptor:
  def aroundWriteTo(context: AsyncWriterInterceptorContext): Future[Unit]

/** Answers an exception of class `E` (7.6). The class is taken from a `ClassTag` the compiler gives where a class extends
  * the trait (F-RS0-3: a JDK exception has no descriptor). The mapper of the nearest class answers.
  */
trait ExceptionMapper[E <: Throwable](using c: ClassTag[E]):
  /** `E`. */
  final def exceptionClass: Class[?] = c.runtimeClass

  def toResponse(exception: E): Response

/** The application's providers, for a provider that looks one up (10.3): read-only. */
trait Providers:
  def getMessageBodyReader(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Option[MessageBodyReader[?]]
  def getMessageBodyWriter(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Option[MessageBodyWriter[?]]
  def getExceptionMapper(exceptionClass: Class[?]): Option[ExceptionMapper[?]]
