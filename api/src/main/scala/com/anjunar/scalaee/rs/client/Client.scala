package com.anjunar.scalaee.rs.client

import java.io.InputStream

import scala.annotation.StaticAnnotation
import scala.collection.mutable
import scala.concurrent.Future
import scala.util.Try

import com.anjunar.scalaee.reflection.annotation.{proxied, reflect}
import com.anjunar.scalaee.reflection.{Annotation, Type, TypeToken}
import com.anjunar.scalaee.rs.ProcessingException
import com.anjunar.scalaee.rs.core.{Form, MediaType, MultivaluedMap, Response}

// The client's types in the API (docs/ARCHITECTURE.md 4.3, 11): what a frontend's code names. `ClientBuilder`, the
// engines and their SPI are the client module's.

/** Marks a trait whose methods are calls of a service (11.3). Reflection writes its proxy shape at build time;
  * `target.proxy[T]` makes a proxy whose handler plans each method once and fills in values at each call. `value` is
  * the target the trait's bean is made on with CDI (11.7, Q-RS18), `@RestClient("/service")`; empty without one.
  */
@reflect @proxied(optional = false, delegating = true, intercepted = false)
final class RestClient(val value: String = "") extends StaticAnnotation

/** An entity with its type, captured as a Reflection `Type`, its media type and the annotations its writer is given
  * (7.3, 11.2).
  */
final class Entity(val value: Any, val tpe: Type, val mediaType: MediaType, val annotations: Seq[Annotation] = Nil)

object Entity:
  def entity[T](value: T, mediaType: MediaType)(using t: TypeToken[T]): Entity = new Entity(value, t.tpe, mediaType)
  def entity[T](value: T, mediaType: String)(using t: TypeToken[T]): Entity  = new Entity(value, t.tpe, MediaType.parse(mediaType))
  def json[T](value: T)(using t: TypeToken[T]): Entity                       = new Entity(value, t.tpe, MediaType.APPLICATION_JSON_TYPE)
  def text(value: String): Entity                                            = new Entity(value, summon[TypeToken[String]].tpe, MediaType.TEXT_PLAIN_TYPE)

  /** A form entity: the pairs in order, a name repeated as often as it is given. */
  def form(fields: (String, String)*): Entity = form(Form(fields.toVector))

  def form(form: Form): Entity = new Entity(form, summon[TypeToken[Form]].tpe, MediaType.APPLICATION_FORM_TYPE)

/** A Scala `Future` cannot be cancelled; this stops the call through its engine and fails its `Future` with a
  * [[CancelledException]] (11.4). Passed with `request.cancellation(c)`, or as a parameter of a trait's method, which is
  * not sent.
  */
final class Cancellation:
  private var stop: (() => Unit) | Null = null
  private var requested                 = false

  def isCancelled: Boolean = synchronized(requested)

  def cancel(): Unit =
    val s = synchronized {
      requested = true
      stop
    }
    if s != null then s()

  /** Called by the client when the call is sent: how to stop it. Runs at once if the cancellation came first. */
  def onCancel(action: () => Unit): Unit =
    val now = synchronized {
      stop = action
      requested
    }
    if now then action()

final class CancelledException(message: String) extends ProcessingException(message)
final class CallTimeoutException(message: String) extends ProcessingException(message)

// --- Filters (11.4), each with a counterpart that returns a Future (8.2)

/** The call as a request filter sees it (Spec 6.2): the method, the address, the headers by name without case, the
  * entity with its type and media type, the call's properties.
  */
final class ClientRequestContext(
    var method: String,
    var uri: String,
    val headers: MultivaluedMap[String, String],
    var entity: Entity | Null,
    val properties: mutable.Map[String, Any]
):
  private var abortedWith: Response | Null = null

  /** The first value of a header. */
  def header(name: String): Option[String] = headers.getFirst(name)

  /** Every value of a header, joined by commas. */
  def getHeaderString(name: String): Option[String] = headers.get(name).map(_.mkString(","))

  /** Sets a header, replacing every value it had. */
  def setHeader(name: String, value: String): Unit = headers.putSingle(name, value)

  def removeHeader(name: String): Unit = headers.remove(name)

  /** The media types the call accepts, from its `Accept` header; the wildcard where it has none. */
  def acceptableMediaTypes: Seq[MediaType] =
    getHeaderString("Accept").flatMap(a => Try(MediaType.parseList(a)).toOption).filter(_.nonEmpty).getOrElse(Seq(MediaType.WILDCARD_TYPE))

  /** Answers without a call. The response then passes the response filters (MATERIAL C2). */
  def abortWith(response: Response): Unit = abortedWith = response
  def aborted: Response | Null            = abortedWith

/** The response as a response filter sees it (Spec 6.2): its status, its headers by name without case, and its body,
  * a stream over memory that a filter may read or replace (11.4).
  */
final class ClientResponseContext(var status: Int, val headers: MultivaluedMap[String, String], private var stream: InputStream):
  def header(name: String): Option[String] = headers.getFirst(name)

  def getHeaderString(name: String): Option[String] = headers.get(name).map(_.mkString(","))

  def mediaType: Option[MediaType] = header("Content-Type").flatMap(t => Try(MediaType.parse(t)).toOption)

  /** Whether the body has bytes not yet read. */
  def hasEntity: Boolean = stream.available() > 0

  def entityStream: InputStream                  = stream
  def entityStream_=(value: InputStream): Unit   = stream = value

/** Runs before the call, by ascending priority. */
trait ClientRequestFilter:
  def filter(context: ClientRequestContext): Unit

/** A request filter that waits, for a token for instance. A synchronous filter after it runs when it completes. */
trait AsyncClientRequestFilter:
  def filter(context: ClientRequestContext): Future[Unit]

/** Runs on the response's head and body, by descending priority. */
trait ClientResponseFilter:
  def filter(request: ClientRequestContext, response: ClientResponseContext): Unit

trait AsyncClientResponseFilter:
  def filter(request: ClientRequestContext, response: ClientResponseContext): Future[Unit]
