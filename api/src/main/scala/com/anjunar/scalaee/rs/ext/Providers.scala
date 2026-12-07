package com.anjunar.scalaee.rs.ext

import scala.collection.mutable
import scala.concurrent.Future

import com.anjunar.scalaee.reflection.Type

// Entity providers and writer interceptors (docs/ARCHITECTURE.md 7.3, 8.2), shared by both sides. A body is a string in
// this release (7.3: bodies are in memory).

/** What a reader is told beside the type: the properties of the call, among them the object to merge into (11.6). */
final class ReadContext(val properties: collection.Map[String, Any])

trait MessageBodyReader:
  def isReadable(tpe: Type, mediaType: String): Boolean
  def readFrom(tpe: Type, mediaType: String, body: String, context: ReadContext): Any

trait MessageBodyWriter:
  def isWriteable(tpe: Type, mediaType: String): Boolean
  def writeTo(value: Any, tpe: Type, mediaType: String): String

/** What the writer chain works on: the entity until the writer has run, the body after it. */
final class WriterState(var entity: Any, var tpe: Type, var mediaType: String, val headers: mutable.ArrayBuffer[(String, String)]):
  var body: String | Null = null

final class WriterInterceptorContext(val state: WriterState, next: () => Unit):
  def proceed(): Unit = next()

final class AsyncWriterInterceptorContext(val state: WriterState, next: () => Future[Unit]):
  def proceed(): Future[Unit] = next()

/** Around the body writer, by ascending priority (MATERIAL C1). */
trait WriterInterceptor:
  def aroundWriteTo(context: WriterInterceptorContext): Unit

/** The counterpart that waits (8.2). A synchronous interceptor after the last waiting one needs nothing; one before it
  * has to wait inside its `proceed()`, which only a platform that blocks can do.
  */
trait AsyncWriterInterceptor:
  def aroundWriteTo(context: AsyncWriterInterceptorContext): Future[Unit]
