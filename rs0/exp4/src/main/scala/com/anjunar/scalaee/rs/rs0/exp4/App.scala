package com.anjunar.scalaee.rs.rs0.exp4

import scala.collection.mutable
import scala.concurrent.{ExecutionContext, Future, Promise}
import scala.util.{Failure, Success, Try}

// The application of experiment 4's scenarios: providers modelled on the six of the application that reach the
// database (2.2), and a scripted database whose answers the scenario gives. The providers compose their futures with a
// parasitic context, so that every step of a scenario is started by the scenario itself; their callbacks do not log,
// since they run wherever the database answers. What the runtime does after a wait is logged by the runtime.

private given ExecutionContext = ExecutionContext.parasitic

/** A query waits until the scenario answers it, or until a request's code uses the shared connection (`deliver`). */
final class Db(cache: Map[String, String] = Map.empty, deliveries: Map[String, String] = Map.empty):
  private val waiting = mutable.LinkedHashMap.empty[String, Promise[String]]
  private val known   = mutable.HashMap.from(cache)

  def cached(key: String): Option[String] = known.get(key)

  def query(key: String): Future[String] =
    if waiting.contains(key) then sys.error(s"exp4: '$key' is asked twice")
    val p = Promise[String]()
    waiting(key) = p
    p.future

  def answer(key: String, value: String): Unit =
    Trace.plain(s"the database answers '$key'")
    complete(key, Success(value))

  def fail(key: String, e: Throwable): Unit =
    Trace.plain(s"the database fails '$key' with ${Names.of(e)}")
    complete(key, Failure(e))

  /** What a shared connection does when it is next used: it delivers the results that wait for it. */
  def deliver(who: String): Unit =
    for (key, value) <- deliveries if waiting.contains(key) do
      Trace.line(who, s"the shared connection delivers '$key'")
      complete(key, Success(value))

  private def complete(key: String, r: Try[String]): Unit =
    val p = waiting.remove(key).getOrElse(sys.error(s"exp4: nobody waits for '$key'"))
    r.foreach(v => known(key) = v)
    p.complete(r)

final case class Row(id: String, name: String)
final case class Doc(text: String, row: String)
final class CommitFailedException extends RuntimeException("commit failed")

// --- Request filters

object Auth extends ContainerRequestFilter, Named:
  val label = "Auth"
  def filter(c: RequestContext): Unit = Trace.line(c.name, "request filter Auth")

object Audit extends ContainerRequestFilter, Named:
  val label = "Audit"
  def filter(c: RequestContext): Unit = Trace.line(c.name, "request filter Audit")

/** Begins a transaction (the application's TransactionFilter as a request filter, 2.2). */
final class Tx(db: Db) extends AsyncContainerRequestFilter, Named:
  val label = "Tx"
  def filter(c: RequestContext): Future[Unit] =
    Trace.line(c.name, s"request filter Tx: begin ${c.name} pending")
    db.query(s"begin ${c.name}").map(_ => ())

/** Admits a request by its token, which it looks up; an unknown token aborts with 403. */
final class Gate(db: Db) extends AsyncContainerRequestFilter, Named:
  val label = "Gate"
  def filter(c: RequestContext): Future[Unit] =
    Trace.line(c.name, s"request filter Gate: token ${c.name} pending")
    db.query(s"token ${c.name}").map(found => if found == "unknown" then c.abortWith(new Response(403, "no entry", "text/plain")))

// --- Parameter converters

object LongConverter extends ParamConverter, Named:
  val label = "LongConverter"
  def fromString(c: RequestContext, value: String): Any =
    Trace.line(c.name, s"converter of id: $value")
    value.toLong

/** Loads an entity by its id (the application's entity converters, 2.2). */
final class RowLoader(db: Db) extends AsyncParamConverter, Named:
  val label = "RowLoader"
  def fromString(c: RequestContext, value: String): Future[Any] =
    val key = s"row $value"
    db.cached(key) match
      case Some(name) =>
        Trace.line(c.name, s"converter RowLoader: $key from the cache")
        Future.successful(Row(value, name))
      case None =>
        Trace.line(c.name, s"converter RowLoader: $key pending")
        db.query(key).map(name => Row(value, name))

// --- The resource class: one instance per request (Q-RS8)

final class Rows(c: RequestContext, db: Db, suspended: mutable.Map[String, AsyncResponse]):
  Trace.line(c.name, "resource instance created")

  def ping(id: Long): String =
    Trace.line(c.name, s"resource method ping($id)")
    s"pong $id"

  def row(r: Row): String =
    Trace.line(c.name, s"resource method row(${r.id}: ${r.name})")
    s"row ${r.id}: ${r.name}"

  /** Uses the shared connection, which delivers what other requests wait for. */
  def rowAndDeliver(r: Row): String =
    Trace.line(c.name, s"resource method row(${r.id}: ${r.name}) uses the shared connection")
    db.deliver(c.name)
    s"row ${r.id}: ${r.name}"

  def report(): Future[String] =
    Trace.line(c.name, "resource method report() returns a Future")
    db.query(s"report ${c.name}").map(text => s"report: $text")

  def missing(id: Long): Future[String] =
    Trace.line(c.name, s"resource method missing($id) returns a Future")
    db.query(s"lookup $id")

  def suspend(response: AsyncResponse): Unit =
    Trace.line(c.name, "resource method suspend(AsyncResponse) returns")
    suspended(c.name) = response

  def create(d: Doc): String =
    Trace.line(c.name, s"resource method create(${d.text}, row ${d.row})")
    s"created: ${d.text} with row ${d.row}"

// --- Readers

object Gunzip extends ReaderInterceptor, Named:
  val label = "Gunzip"
  def aroundReadFrom(c: ReaderInterceptorContext): Any =
    Trace.line(c.request.name, "reader interceptor Gunzip: proceeds")
    val entity = c.proceed()
    Trace.line(c.request.name, "reader interceptor Gunzip: has the entity")
    entity

/** Reads a document whose reference it resolves through the database (the mapper's resolver, JM 9.4). */
final class DocReader(db: Db) extends AsyncMessageBodyReader, Named:
  val label = "DocReader"
  def readFrom(c: RequestContext, body: String): Future[Any] =
    Trace.line(c.name, s"body reader DocReader: '$body' refers to row 3, pending")
    db.query("row 3").map(name => Doc(body, name))

// --- Response filters

object Stamp extends ContainerResponseFilter, Named:
  val label = "Stamp"
  def filter(request: RequestContext, response: Response): Unit =
    Trace.line(request.name, "response filter Stamp")
    response.headers += "X-Stamp" -> request.name

/** Flushes before anything is written (the application's TransactionFilter as a response filter, 2.2). */
final class Flush(db: Db) extends AsyncContainerResponseFilter, Named:
  val label = "Flush"
  def filter(request: RequestContext, response: Response): Future[Unit] =
    Trace.line(request.name, s"response filter Flush: flush ${request.name} pending")
    db.query(s"flush ${request.name}").map(_ => ())

// --- Writer interceptors and the writer

/** The application's TransactionFilter as a writer interceptor that waits (2.2): the body first, then commit, or roll
  * back an error response.
  */
final class TxEnd(db: Db) extends AsyncWriterInterceptor, Named:
  val label = "TxEnd"
  def aroundWriteTo(c: AsyncWriterInterceptorContext): Future[Unit] =
    Trace.line(c.request.name, "writer interceptor TxEnd: proceeds")
    c.proceed().flatMap { _ =>
      val key = (if c.response.status < 400 then "commit " else "rollback ") + c.request.name
      Trace.line(c.request.name, s"writer interceptor TxEnd: $key pending")
      db.query(key).map(_ => ())
    }

/** One that waits before it proceeds: flush, then the body, then commit. Its proceed() is called from the callback of
  * the flush, outside the request's turns.
  */
final class TxEnd2(db: Db) extends AsyncWriterInterceptor, Named:
  val label = "TxEnd2"
  def aroundWriteTo(c: AsyncWriterInterceptorContext): Future[Unit] =
    Trace.line(c.request.name, s"writer interceptor TxEnd2: flush ${c.request.name} pending")
    db.query(s"flush ${c.request.name}").flatMap(_ => c.proceed()).flatMap { _ =>
      Trace.line(c.request.name, s"writer interceptor TxEnd2: commit ${c.request.name} pending")
      db.query(s"commit ${c.request.name}").map(_ => ())
    }

/** The synchronous TransactionFilter as a writer interceptor, for the plan without a waiting stage. */
object TxEndSync extends WriterInterceptor, Named:
  val label = "TxEnd"
  def aroundWriteTo(c: WriterInterceptorContext): Unit =
    Trace.line(c.request.name, "writer interceptor TxEnd: proceeds")
    c.proceed()
    Trace.line(c.request.name, "writer interceptor TxEnd: commits")

object Gzip extends WriterInterceptor, Named:
  val label = "Gzip"
  def aroundWriteTo(c: WriterInterceptorContext): Unit =
    Trace.line(c.request.name, "writer interceptor Gzip: proceeds")
    c.proceed()
    Trace.line(c.request.name, "writer interceptor Gzip: compresses the body")
    c.response.headers += "Content-Encoding" -> "gzip"

object Etag extends WriterInterceptor, Named:
  val label = "Etag"
  def aroundWriteTo(c: WriterInterceptorContext): Unit =
    Trace.line(c.request.name, "writer interceptor Etag: proceeds")
    c.proceed()
    Trace.line(c.request.name, "writer interceptor Etag: sets the ETag")
    c.response.headers += "ETag" -> s"\"${c.response.body.nn.length}\""

object Text extends MessageBodyWriter, Named:
  val label = "Text"
  def writeTo(request: RequestContext, response: Response): String =
    Trace.line(request.name, s"body writer ${response.mediaType}")
    response.entity.toString

// --- Exception mappers

object NotFound extends ExceptionMapper, Named:
  val label = "NotFound"
  def handles(e: Throwable): Boolean                             = e.isInstanceOf[NotFoundException]
  def toResponse(request: RequestContext, e: Throwable): Response = new Response(404, "not found", "text/plain")

object CommitFailed extends ExceptionMapper, Named:
  val label = "CommitFailed"
  def handles(e: Throwable): Boolean                             = e.isInstanceOf[CommitFailedException]
  def toResponse(request: RequestContext, e: Throwable): Response = new Response(500, "commit failed", "text/plain")

/** The resource methods and their plans, made at deployment. */
final class App(val db: Db):
  val suspended: mutable.Map[String, AsyncResponse] = mutable.LinkedHashMap.empty
  private val mappers                               = Array[ExceptionMapper](NotFound, CommitFailed)
  private val tx                                    = new Tx(db)
  private val gate                                  = new Gate(db)
  private val rowLoader                             = new RowLoader(db)
  private val flush                                 = new Flush(db)
  private val txEnd                                 = new TxEnd(db)
  private val txEnd2                                = new TxEnd2(db)
  private val docReader                             = new DocReader(db)

  private def make(c: RequestContext): AnyRef = new Rows(c, db, suspended)
  private def method(label: String, http: String, template: String, returnsFuture: Boolean = false, suspended: Boolean = false)(
      call: (Rows, Array[Any]) => Any): ResourceMethod =
    new ResourceMethod(label, http, template, make, (i, a) => call(i.asInstanceOf[Rows], a), returnsFuture, suspended)
  private def plan(m: ResourceMethod, requestFilters: Seq[AnyRef] = Nil, params: Seq[Param] = Nil,
                   readerInterceptors: Seq[ReaderInterceptor] = Nil, reader: AnyRef | Null = null,
                   responseFilters: Seq[AnyRef] = Nil, writerInterceptors: Seq[AnyRef] = Nil): Plan =
    new Plan(m, requestFilters.toArray, params.toArray, readerInterceptors.toArray, reader, responseFilters.toArray,
      writerInterceptors.toArray, Text, mappers)
  private def id(converter: AnyRef) = Seq(new Param("id", converter))

  val ping: Plan = plan(method("ping", "GET", "/ping/{id}")((r, a) => r.ping(a(0).asInstanceOf[Long])),
    requestFilters = Seq(Auth), params = id(LongConverter), responseFilters = Seq(Stamp), writerInterceptors = Seq(TxEndSync))
  val load: Plan = plan(method("row", "GET", "/load/{id}")((r, a) => r.row(a(0).asInstanceOf[Row])),
    requestFilters = Seq(Auth), params = id(rowLoader))
  val report: Plan = plan(method("report", "GET", "/reports", returnsFuture = true)((r, _) => r.report()), requestFilters = Seq(Auth))
  val missing: Plan = plan(method("missing", "GET", "/missing/{id}", returnsFuture = true)((r, a) => r.missing(a(0).asInstanceOf[Long])),
    params = id(LongConverter), responseFilters = Seq(Stamp))
  val suspension: Plan = plan(method("suspend", "GET", "/suspended", suspended = true)((r, a) => r.suspend(a(0).asInstanceOf[AsyncResponse])),
    responseFilters = Seq(Stamp))
  val filters: Plan = plan(method("ping", "GET", "/filters/{id}")((r, a) => r.ping(a(0).asInstanceOf[Long])),
    requestFilters = Seq(Auth, tx, Audit), params = id(LongConverter), responseFilters = Seq(flush, Stamp))
  val gated: Plan = plan(method("ping", "GET", "/gate/{id}")((r, a) => r.ping(a(0).asInstanceOf[Long])),
    requestFilters = Seq(gate), params = id(LongConverter), responseFilters = Seq(Stamp))
  val row: Plan = plan(method("row", "GET", "/rows/{id}")((r, a) => r.row(a(0).asInstanceOf[Row])),
    requestFilters = Seq(Auth, tx), params = id(rowLoader), writerInterceptors = Seq(txEnd))
  val txRow: Plan = plan(method("row", "GET", "/tx-rows/{id}")((r, a) => r.row(a(0).asInstanceOf[Row])),
    requestFilters = Seq(tx), params = id(rowLoader), writerInterceptors = Seq(txEnd))
  val shared: Plan = plan(method("rowAndDeliver", "GET", "/shared/{id}")((r, a) => r.rowAndDeliver(a(0).asInstanceOf[Row])),
    requestFilters = Seq(Auth), params = id(rowLoader))
  val after: Plan = plan(method("ping", "GET", "/after/{id}")((r, a) => r.ping(a(0).asInstanceOf[Long])),
    params = id(LongConverter), writerInterceptors = Seq(txEnd2, Gzip, Etag))
  val before: Plan = plan(method("ping", "GET", "/before/{id}")((r, a) => r.ping(a(0).asInstanceOf[Long])),
    params = id(LongConverter), writerInterceptors = Seq(Gzip, txEnd2, Etag))
  val docs: Plan = plan(method("create", "POST", "/docs")((r, a) => r.create(a(0).asInstanceOf[Doc])),
    readerInterceptors = Seq(Gunzip), reader = docReader)

  val all: Vector[Plan] = Vector(ping, load, report, missing, suspension, filters, gated, row, txRow, shared, after, before, docs)
