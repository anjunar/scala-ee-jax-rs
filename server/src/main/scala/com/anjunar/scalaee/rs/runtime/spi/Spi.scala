package com.anjunar.scalaee.rs.runtime.spi

import java.io.{InputStream, OutputStream}
import java.net.URI

import scala.concurrent.Future

import com.anjunar.scalaee.reflection.ClassDescriptor
import com.anjunar.scalaee.rs.container.ResourceInfo
import com.anjunar.scalaee.rs.core.{HttpHeaders, Request, SecurityContext, UriInfo}
import com.anjunar.scalaee.rs.model.ResourceMethod

// The runtime's seams (docs/ARCHITECTURE.md 9.3, 9.5): to the floor that serves a request, and to whatever makes the
// instances of resource classes and providers. Each has an implementation of the runtime's own: the in-memory floor of
// `runtime.memory`, and instances made through primary constructors and called through Reflection's dispatchers. The
// servlet adapter and CDI's module implement them again (RS4).

/** One request, as the floor gives it (9.5). */
trait RestExchange:
  def method: String

  /** The path below the application's path, as sent: not decoded, with its matrix parameters; `/` for the root. */
  def rawPath: String

  /** The query as sent, not decoded; `None` without a `?`. */
  def rawQuery: Option[String]

  /** The application's base URI: scheme, authority and the application's path, ending in `/`. */
  def baseUri: URI

  /** The request's headers, names in lower case, values in the order they came. */
  def headers: Map[String, Seq[String]]

  /** Whether code on this execution may block (8.1): the JVM, a native image, WebAssembly with JSPI. */
  def canBlock: Boolean

  def body: RequestBody

  def response: ResponseSink

  /** Runs `task` in a later turn on the request's execution (8.1): a continuation is never run in the callback of
    * whoever completed what the request waited for.
    */
  def execute(task: () => Unit): Unit

  /** Waits where the request stands until `future` completes, and gives its value or throws its failure (8.2): only
    * where `canBlock`. While it waits, the request's queued turns run, so that what it waits for can complete (8.1,
    * C40).
    */
  def block[T](future: Future[T]): T

  /** Runs `task` in a turn of the request's own after `millis`, unless the function it returns cancels it first: an
    * `AsyncResponse`'s timeout (7.5).
    */
  def schedule(millis: Long, task: () => Unit): () => Unit

  /** Asks the floor to call `listener` once, in a turn of the request's own, if the client goes away before the response
    * is sent (Spec 8.2.1, `ConnectionCallback`); the floor runs no turn of the request after it. A floor that cannot see
    * it ignores the call. Asked once per call, when a method suspends or its stream of events is open (8.6).
    */
  def onClientGone(listener: () => Unit): Unit = ()

  /** What the floor carries beside the request: its own request object, the security seam. */
  def attribute[T](key: ExchangeKey[T]): Option[T]

  /** An exception that no mapper answered, or one of a lease's release: for the floor's error report (7.6). The
    * response says nothing of it.
    */
  def report(cause: Throwable): Unit

/** The request's body (7.3, 8.5): read whole, up to the floor's limit, before the readers run. */
trait RequestBody:
  /** Whether the request has a body at all: a `Content-Length` above 0 or a chunked transfer (C70). */
  def present: Boolean

  /** The body's bytes, once it has arrived; a failed future where it exceeds the limit (413) or the connection fails. */
  def bytes: Future[Array[Byte]]

  /** The body as the client sends it, for an `InputStream` parameter (8.5): only where `canBlock`, a read waiting for
    * what has not arrived. Asked instead of `bytes`, never with it.
    */
  def stream: InputStream

/** Where the response goes (8.5): whole, with `send`; or committed with `open` and written through its stream, which
  * `close` ends, where the body outgrows the runtime's buffer. Either is called once.
  */
trait ResponseSink:
  def send(status: Int, headers: Seq[(String, String)], body: Array[Byte]): Unit

  /** Commits the status and the headers; the body follows through the stream. */
  def open(status: Int, headers: Seq[(String, String)]): OutputStream

  /** Fails a response that was opened and cannot be completed (a writer that failed after the commit): the floor ends
    * it so that the client sees it incomplete, by closing the connection.
    */
  def abort(cause: Throwable): Unit

  /** Whether what was written to the opened stream still waits for the client, on a floor whose writes do not block
    * until it has left: `task` then runs once it has, in a turn of the request. Else false, and `task` never runs, as on
    * a floor that does not say. A stream of events (8.6) holds back what comes meanwhile. Since 1.2.
    */
  def whenWritable(task: () => Unit): Boolean = false

/** A key of what the floor carries (9.5); compared by identity. */
final class ExchangeKey[T](val name: String):
  override def toString: String = s"ExchangeKey($name)"

object ExchangeKey:
  /** Who the request is for, where the floor knows it; without it the security context has no user and is not secure. */
  val Security: ExchangeKey[SecurityContext] = new ExchangeKey("security")

  /** Where the floor keeps the request's properties itself, as a servlet request's attributes: the properties that the
    * request's filters and interceptors see are then those (Spec 6.2, `ContainerRequestContext.getProperty`). Without it
    * the runtime keeps them in a map of its own. Since 1.1 (F-ORS-1).
    */
  val Attributes: ExchangeKey[RequestAttributes] = new ExchangeKey("attributes")

/** The request's attributes as the floor keeps them (`ExchangeKey.Attributes`): read and written by name by the
  * request's filters and interceptors and by the floor's own code, in the request's turns. Since 1.1.
  */
trait RequestAttributes:
  def get(name: String): Option[Any]

  /** Never given `null`: the runtime removes instead. */
  def set(name: String, value: Any): Unit

  def remove(name: String): Unit
  def names: Seq[String]

/** The resource instance of one request, from stage 4 to stage 11 (7.1, 9.3). */
trait Lease:
  def instance: Any
  def release(): Unit

/** What calls a resource method at stage 7: Reflection's dispatcher, or CDI's invoker (12.3). */
trait Caller:
  /** For the deployment report. */
  def describe: String
  def call(instance: Any, arguments: Array[Any]): Any

/** Where instances come from (9.3). Each member answers null where the runtime's own way is meant: a provider through
  * its constructor without parameters, one resource instance per request through the class's primary constructor with
  * its parameters bound like a resource method's, the call through Reflection's dispatcher.
  */
trait InstanceFactory:
  /** At deployment: a provider's one instance. */
  def provider(descriptor: ClassDescriptor[?]): AnyRef | Null = null

  /** At stage 4 of a request: the resource instance, released at stage 11. */
  def lease(method: ResourceMethod): Lease | Null = null

  /** At deployment: what calls this method at stage 7. */
  def caller(method: ResourceMethod): Caller | Null = null

  /** Whether this factory makes the resource instances itself, so that their constructors' parameters are its
    * injection points and not the runtime's to bind (9.3).
    */
  def makesResources: Boolean = false

  /** At the start of a request, in its first turn: the request's context types, for a factory that gives them to
    * objects of its own, as CDI's module gives them as request-scoped beans (12.3).
    */
  def entered(context: RequestContextTypes): Unit = ()

object InstanceFactory:
  val default: InstanceFactory = new InstanceFactory {}

/** The context types of one request (10.4), as the request's own views: valid from its start to its end, in every turn
  * of it. `resourceInfo` names the matched method and throws before the request is matched.
  */
trait RequestContextTypes:
  def uriInfo: UriInfo
  def httpHeaders: HttpHeaders
  def request: Request
  def securityContext: SecurityContext
  def resourceInfo: ResourceInfo
