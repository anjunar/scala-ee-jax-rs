package com.anjunar.scalaee.rs.tests.cdi

import scala.collection.mutable
import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.util.control.NonFatal

import com.anjunar.scalaee.cdi.inject.Singleton
import com.anjunar.scalaee.reflection.{Annotation, ClassDescriptor, Type}
import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.client.{ClientBuilder, ClientRequestContext, ClientRequestFilter, ClientResponseContext, ClientResponseFilter, DeferredCalls, RestClient}
import com.anjunar.scalaee.rs.client.cdi.{ClientCustomizer, ClientTargets}
import com.anjunar.scalaee.rs.client.spi.{ClientEngine, EngineCall, EngineRequest, EngineResponse}
import com.anjunar.scalaee.rs.ext.{ParamConverter, ParamConverterProvider}
import com.anjunar.scalaee.servlet.testkit.TestServer

// The client's half of RS5's CDI scenario (docs/ARCHITECTURE.md 11.7): a @RestClient trait as a bean, a customizer that
// gives the client its engine, a bean that names the target, client filters that are beans, and a resource method that
// calls the service while its own request waits.

/** The service: this program's own posts, through the client. */
@RestClient("/api")
trait PostsClient:
  @GET @Path("posts/{id}")
  def read(@PathParam("id") id: String): String

  @GET @Path("posts/{id}")
  def readLater(@PathParam("id") id: String): Future[String]

/** Calls the service while the request waits for the answer. */
@Path("relay")
class Relay(posts: PostsClient, work: Work):
  @GET @Path("{id}")
  def relay(@PathParam("id") id: String): Future[String] =
    Log.add(s"relay($id) of ${work.owner} calls the service")
    posts.readLater(id).map(title => s"relayed '$title'")(using ExecutionContext.parasitic)

/** The one API (since 1.1, A-RS10): the program's own ShelfApi, which Shelf implements, called through its calls, a bean
  * of the client's CDI module, while the request waits.
  */
@Path("borrow")
class Borrow(shelf: DeferredCalls[ShelfApi]):
  @GET @Path("{id}")
  def borrow(@PathParam("id") id: String): Future[String] =
    Log.add(s"borrow($id) calls the shelf")
    shelf(_.title(id)).map(title => s"borrowed '$title'")(using ExecutionContext.parasitic)

/** Both client filters, a bean: the request's Work through its client proxy, where a request is active. */
@Singleton
class CallLog(work: Work) extends ClientRequestFilter, ClientResponseFilter:
  private def owner: String =
    try s"the request of ${work.owner}"
    catch case NonFatal(_) => "no request"

  def filter(context: ClientRequestContext): Unit =
    Log.add(s"client request filter: ${context.method} ${context.uri}, in $owner")
    context.setHeader("X-Request", s"call of ${try work.owner catch case NonFatal(_) => "nobody"}")

  def filter(request: ClientRequestContext, response: ClientResponseContext): Unit =
    Log.add(s"client response filter: ${response.status} for ${request.uri}, in $owner")

@Singleton
class UseTestServer extends ClientCustomizer:
  def customize(builder: ClientBuilder): Unit =
    val _ = builder.engine(ServiceEngine).register(Planned)

/** Asked for a converter whenever a trait or a contract is planned; it has none, and counts. */
object Planned extends ParamConverterProvider:
  @volatile var parameters = 0

  def getConverter(tpe: Type, annotations: Seq[Annotation]): Option[ParamConverter[?]] =
    parameters += 1
    None

@Singleton
class TestTargets extends ClientTargets:
  def target(descriptor: ClassDescriptor[?], declared: String): String =
    ServiceEngine.Origin + (if declared.isEmpty then "/api" else declared)  // a contract declares none (A-RS10)

/** A client engine on Servlet's test kit. It sends nothing while a request runs: [[pump]] sends what waits, runs the
  * server's turns and answers the calls whose responses are complete, from the program's main loop, outside any
  * request, until nothing is left. So an answer reaches the client where no request's contexts are active.
  */
object ServiceEngine extends ClientEngine:
  final val Origin = "http://localhost"

  @volatile var server: TestServer | Null = null

  private final class Out(val request: EngineRequest, val promise: Promise[EngineResponse]):
    var response: com.anjunar.scalaee.http.testing.TestResponse | Null = null

  private val outgoing = mutable.ArrayBuffer.empty[Out]

  def name: String            = "Servlet's test kit"
  def canBlock: Boolean       = true
  def forbidsHeaders: Boolean = inBrowser

  /** Whether the engine says it is a browser's. */
  @volatile var inBrowser = false

  def send(request: EngineRequest): EngineCall =
    val out = new Out(request, Promise())
    outgoing += out
    new EngineCall:
      def response: Future[EngineResponse] = out.promise.future
      def cancel(): Unit                   = ()

  /** Drops what waits to be sent. */
  def forget(): Unit = outgoing.clear()

  /** Sends, runs and answers until nothing changes; the number of calls answered. */
  def pump(): Int =
    var answered = 0
    var moved    = true
    while moved do
      moved = false
      for o <- outgoing.toSeq if o.response == null do
        val headers = o.request.headers.filterNot(_._1.equalsIgnoreCase("host"))
        o.response = server.nn.request(o.request.method, o.request.uri.stripPrefix(Origin), o.request.body.getOrElse(Array.emptyByteArray), headers)
        moved = true
      if server.nn.runAll() > 0 then moved = true
      for o <- outgoing.toSeq if o.response != null && o.response.nn.complete do
        outgoing -= o
        val r = o.response.nn
        o.promise.success(new EngineResponse(r.status, r.headers.map((n, v) => n.toLowerCase -> v).toVector, r.bytes, o.request.uri))
        answered += 1
        moved = true
    answered

  def await[T](future: Future[T]): T =
    pump()
    future.value.getOrElse(throw new IllegalStateException("the call waits for something no turn completes")).get
