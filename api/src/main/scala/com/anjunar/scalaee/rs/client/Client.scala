package com.anjunar.scalaee.rs.client

import scala.annotation.StaticAnnotation
import scala.collection.mutable
import scala.concurrent.Future

import com.anjunar.scalaee.reflection.annotation.{proxied, reflect}
import com.anjunar.scalaee.rs.ProcessingException
import com.anjunar.scalaee.rs.core.Response
import com.anjunar.scalaee.reflection.Type

// The client's types in the API (docs/ARCHITECTURE.md 4.3, 11): what a frontend's code names. `ClientBuilder`, the
// engines and their SPI are the client module's.

/** Marks a trait whose methods are calls of a service (11.3). Reflection writes its proxy shape at build time;
  * `target.proxy[T]` makes a proxy whose handler plans each method once and fills in values at each call.
  */
@reflect @proxied(optional = false, delegating = true, intercepted = false)
final class RestClient extends StaticAnnotation

/** An entity with its type, captured as a Reflection `Type`, and its media type (11.2). */
final class Entity(val value: Any, val tpe: Type, val mediaType: String)

object Entity:
  def entity[T](value: T, mediaType: String)(using t: com.anjunar.scalaee.reflection.TypeToken[T]): Entity = new Entity(value, t.tpe, mediaType)
  def json[T](value: T)(using t: com.anjunar.scalaee.reflection.TypeToken[T]): Entity = new Entity(value, t.tpe, "application/json")
  def text(value: String): Entity = new Entity(value, summon[com.anjunar.scalaee.reflection.TypeToken[String]].tpe, "text/plain")

  /** A form entity: the pairs in order, a name repeated as often as it is given. */
  def form(fields: (String, String)*): Entity = new Entity(Form(fields.toVector), summon[com.anjunar.scalaee.reflection.TypeToken[Form]].tpe, "application/x-www-form-urlencoded")

/** The fields of a form entity. */
final case class Form(fields: Vector[(String, String)])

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

final class ClientRequestContext(
    var method: String,
    var uri: String,
    val headers: mutable.ArrayBuffer[(String, String)],
    var entity: Entity | Null,
    val properties: mutable.Map[String, Any]
):
  private var abortedWith: Response | Null = null

  def header(name: String): Option[String] = headers.collectFirst { case (n, v) if n.equalsIgnoreCase(name) => v }

  /** Sets a header, replacing every value it had. */
  def setHeader(name: String, value: String): Unit =
    val kept = headers.filterNot(_._1.equalsIgnoreCase(name))
    headers.clear()
    headers ++= kept
    headers += name -> value

  def removeHeader(name: String): Unit =
    val kept = headers.filterNot(_._1.equalsIgnoreCase(name))
    headers.clear()
    headers ++= kept

  /** Answers without a call. The response then passes the response filters (MATERIAL C2). */
  def abortWith(response: Response): Unit = abortedWith = response
  def aborted: Response | Null            = abortedWith

final class ClientResponseContext(var status: Int, val headers: mutable.ArrayBuffer[(String, String)], var body: String):
  def header(name: String): Option[String] = headers.collectFirst { case (n, v) if n.equalsIgnoreCase(name) => v }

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
