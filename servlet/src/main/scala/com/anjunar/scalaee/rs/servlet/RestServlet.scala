package com.anjunar.scalaee.rs.servlet

import java.io.{ByteArrayOutputStream, InputStream, OutputStream}
import java.net.URI

import scala.collection.mutable
import scala.concurrent.Future
import scala.util.control.NonFatal

import com.anjunar.scalaee.http.{ClientAbortException, HttpStatusException}
import com.anjunar.scalaee.reflection.ClassDescriptor
import com.anjunar.scalaee.rs.WebApplicationException
import com.anjunar.scalaee.rs.core.{SecurityContext, UserPrincipal}
import com.anjunar.scalaee.rs.runtime.RestApplication
import com.anjunar.scalaee.rs.runtime.spi.{ExchangeKey, RequestAttributes, RequestBody, ResponseSink, RestExchange}
import com.anjunar.scalaee.servlet.{AsyncContext, AsyncEvent, AsyncListener, ServletContainerInitializer, ServletContext, WriteListener}
import com.anjunar.scalaee.servlet.container.{ServletInfo, Servlets}
import com.anjunar.scalaee.servlet.http.{HttpServlet, HttpServletRequest, HttpServletResponse}

// The adapter to the floor (docs/ARCHITECTURE.md 9.5, 12.2; Q-RS1): the REST runtime as one servlet of Scala EE Servlet,
// on the JVM's engine and on Node's. RS0's experiment 6 proved its shape (rs0/exp6/RestServlet.scala); RS4 completes it
// with the runtime's whole seam: blocking, timers, a committed stream, `abort`, the security context. docs/rs4/report.md
// says how it was verified; docs/xr-rs1/report.md what Servlet's answer to XR-RS1 changed: the request's scheduler, its
// principal and roles, the client gone, a late failure that cuts the response.

/** How the adapter serves (9.5). Each `with…` gives a copy. */
final class RestServletOptions private (
    /** The largest request body `bytes` reads, in bytes; beyond it the request fails with 413. Servlet's
      * `maxEntitySize` by default: 10 MiB.
      */
    val maxBodySize: Long,
    /** The servlet's asynchronous timeout, in milliseconds; 0 for none. The runtime owns `AsyncResponse`'s timeouts
      * (7.5), so the adapter switches Servlet's off, whose default of 30 s would answer 500 under a longer one.
      */
    val asyncTimeout: Long,
    /** Where `schedule` puts its timers: by default the request's own scheduler (`Timers.request`, Servlet's
      * `ServletRequest.scheduler`, XR-RS1 point 9), which the test kit's manual clock drives.
      */
    val timers: Timers,
    /** Where an exception goes that no mapper answered (7.6): a line on standard error by default, since Servlet has no
      * `ServletContext.log`.
      */
    val report: Throwable => Unit
):
  private def copy(
      maxBodySize: Long = maxBodySize,
      asyncTimeout: Long = asyncTimeout,
      timers: Timers = timers,
      report: Throwable => Unit = report
  ) = new RestServletOptions(maxBodySize, asyncTimeout, timers, report)

  def withMaxBodySize(bytes: Long): RestServletOptions             = copy(maxBodySize = bytes)
  def withAsyncTimeout(millis: Long): RestServletOptions           = copy(asyncTimeout = millis)
  def withTimers(timers: Timers): RestServletOptions               = copy(timers = timers)
  def withReport(report: Throwable => Unit): RestServletOptions    = copy(report = report)

object RestServletOptions:
  val MaxBodySize: Long = 10L * 1024 * 1024

  val default: RestServletOptions =
    new RestServletOptions(MaxBodySize, 0L, Timers.request, t => System.err.println(s"scala-ee-jax-rs: ${t}"))

/** Timers for `RestExchange.schedule`. Since Servlet's answer to XR-RS1 (point 9) a servlet reaches the exchange's
  * scheduler, and the adapter uses it by default (`request`); the others remain for an application that wants its own.
  */
trait Timers:
  /** Runs `task` once after `millis`, unless the returned function cancels it first. `task` may run on any thread; the
    * adapter hands it to the request's execution.
    */
  def schedule(millis: Long, task: () => Unit): () => Unit

object Timers:
  /** The request's own scheduler (`ServletRequest.scheduler`), the engine's timers: the default. A marker; the adapter
    * schedules on the request it serves.
    */
  val request: Timers = new Timers:
    def schedule(millis: Long, task: () => Unit): () => Unit =
      throw new IllegalStateException("Timers.request schedules on the request the adapter serves; it has none here")

  /** The platform's timers: a daemon scheduled executor on the JVM, `setTimeout` on Node.js. */
  def platform: Timers = Platform.timers

  /** Timers of Servlet's HTTP core, such as the servlet test kit's manual clock. */
  def of(scheduler: com.anjunar.scalaee.http.spi.Scheduler): Timers = new Timers:
    def schedule(millis: Long, task: () => Unit): () => Unit =
      val c = scheduler.schedule(millis)(task)
      () => c.cancel()

/** The REST runtime as a servlet (9.5): every request under its mapping goes to `application`. Registered explicitly,
  * with `RestServlet.info` or `RestServlet.initializer`; nothing is discovered (C21).
  */
final class RestServlet(val application: RestApplication, val options: RestServletOptions = RestServletOptions.default) extends HttpServlet:
  // The base URI of the last request, by its text: parsed once per host and prefix, not once per request (RS6, B-RS7's
  // profile). Immutable, published whole.
  @volatile private var lastBase: (String, URI) | Null = null

  private[servlet] def baseUri(text: String): URI =
    val last = lastBase
    if last != null && last.nn._1 == text then last.nn._2
    else
      val uri = URI.create(text)
      lastBase = (text, uri)
      uri

  override protected def service(request: HttpServletRequest, response: HttpServletResponse): Unit =
    val path = RestServlet.relative(request)
    if path == null then
      // The prefix was written with escapes: the request is not this servlet's to answer (C62), as RESTEasy answers.
      response.status = 404
      response.contentLength = 0L
    else
      val exchange = new ServletExchange(this, request, response, path.nn)
      exchange.first(application.handle(exchange))

object RestServlet:
  /** What is allocated for a body before any of it has arrived. */
  private[servlet] val FirstPart = 16 * 1024

  /** The adapter's own keys of what an exchange carries (`RestExchange.attribute`). */
  val ServletRequestKey: ExchangeKey[HttpServletRequest]   = new ExchangeKey("servlet-request")
  val ServletResponseKey: ExchangeKey[HttpServletResponse] = new ExchangeKey("servlet-response")

  /** The servlet for `application`, mapped to its application path and asynchronous (C21). */
  def info(application: RestApplication, options: RestServletOptions = RestServletOptions.default, name: String = "rest"): ServletInfo =
    Servlets.servlet(name, new RestServlet(application, options))
      .addMapping(mapping(application))
      .setAsyncSupported(true)

  /** An initializer that adds the servlet as `info` does, for a deployment that is assembled from initializers. */
  def initializer(application: RestApplication, options: RestServletOptions = RestServletOptions.default, name: String = "rest"): ServletContainerInitializer =
    new ServletContainerInitializer:
      def onStartup(classes: Seq[ClassDescriptor[?]], context: ServletContext): Unit =
        val registration = context.addServlet(name, new RestServlet(application, options))
          .getOrElse(throw new IllegalStateException(s"a servlet named '$name' exists already"))
        val conflicts = registration.addMapping(mapping(application))
        if conflicts.nonEmpty then throw new IllegalStateException(s"mapped to another servlet already: ${conflicts.mkString(", ")}")
        registration.setAsyncSupported(true)

  /** The servlet's mapping: the application path and everything below it. */
  def mapping(application: RestApplication): String =
    val p = application.applicationPath.stripPrefix("/").stripSuffix("/")
    if p.isEmpty then "/*" else s"/$p/*"

  /** The request's path below the servlet's prefix, as sent (Spec 3.7.3 matches the encoded path): the request URI
    * without the context path and without the mapping's literal prefix. Null where the URI does not start with them as
    * written, which happens when the client escapes a character of the prefix: Servlet gives the servlet path decoded
    * only. Parameters on the prefix's last segment (`/api;x/users`) are the prefix's, which Servlet 6.1 maps without
    * them, and not a segment of the resource's path (RS7, after Servlet's parser review).
    */
  def relative(request: HttpServletRequest): String | Null =
    val uri     = request.requestURI
    val prefix  = this.prefix(request)
    if !uri.startsWith(prefix) then null
    else
      val after = uri.substring(prefix.length)
      val rest =
        if !after.startsWith(";") then after
        else
          val slash = after.indexOf('/')
          if slash < 0 then "" else after.substring(slash)
      if rest.isEmpty then "/" else rest

  private[servlet] def prefix(request: HttpServletRequest): String =
    val mapping = request.httpServletMapping.pattern
    val context = request.contextPath
    context + (if mapping.endsWith("/*") then mapping.dropRight(2) else "")

/** One request through the servlet (9.5): the seam's exchange over the servlet's request and response, with a queue of
  * turns of the adapter's own (F-RS3-2).
  *
  * The turns. `execute` queues a task. While a turn of the request runs (the servlet's first turn, or a drain turn), that
  * turn drains the queue before it ends; otherwise one drain turn is asked for with `AsyncContext.start`. At the end of
  * the first turn the queue is drained; a response that is not finished then goes asynchronous with `startAsync()`, and
  * a drain turn is asked for if tasks arrived meanwhile. A drain turn calls `complete()` once the response is finished.
  * Tasks after the end are dropped: Servlet runs no turn once the exchange is complete. Every decision is taken under
  * one lock, so that a task that arrives between the last drain and `startAsync` is not lost.
  */
private[servlet] final class ServletExchange(
    servlet: RestServlet,
    request: HttpServletRequest,
    servletResponse: HttpServletResponse,
    path: String
) extends RestExchange:
  private val lock                      = new Object
  private val queue                     = mutable.Queue.empty[() => Unit]
  private var inTurn                    = false
  private var drainAsked                = false
  private var async: AsyncContext | Null = null
  private var finished                  = false
  private var ended                     = false
  private var failure: Throwable | Null = null
  private var thrown                    = false
  private var gone: (() => Unit) | Null  = null
  private var watching                  = false

  private def options = servlet.options

  // --- The request

  def method: String = request.method

  def rawPath: String = path

  def rawQuery: Option[String] = request.queryString

  lazy val baseUri: URI =
    val url  = request.requestURL
    val root = url.substring(0, url.length - request.requestURI.length)
    servlet.baseUri(root + RestServlet.prefix(request) + "/")

  /** Built once and only when asked, names in lower case (C70). */
  lazy val headers: Map[String, Seq[String]] =
    val b = Map.newBuilder[String, Seq[String]]
    request.headerNames.foreach { n =>
      b += (Ascii.lower(n) -> request.getHeaders(n))
    }
    b.result()

  def canBlock: Boolean = servlet.application.blocking

  // --- The body

  val body: RequestBody = new RequestBody:
    def present: Boolean =
      request.contentLength.exists(_ > 0) || request.getHeaders("Transfer-Encoding").nonEmpty

    def bytes: Future[Array[Byte]] =
      try Future.successful(readAll())
      catch
        case e: WebApplicationException => Future.failed(e)
        case e: HttpStatusException     => Future.failed(new WebApplicationException(e.status, e.getMessage))
        case NonFatal(e)                => Future.failed(e)

    def stream: InputStream = request.inputStream

  /** One loop over the servlet's stream (S7.3: it blocks where the platform can and is buffered where it cannot), into
    * an array that grows with what arrives, up to the declared length where the request has one. The declared length is
    * the client's word: an array of it at once costs the server 10 MiB for a head that no body follows.
    */
  private def readAll(): Array[Byte] =
    val limit    = options.maxBodySize
    val declared = request.contentLength.getOrElse(-1L)
    if declared > limit then throw tooLarge(limit)
    val in = request.inputStream
    if declared >= 0 then
      val length = declared.toInt
      var out    = new Array[Byte](math.min(length, RestServlet.FirstPart))
      var at     = 0
      var n      = 0
      while at < length && n >= 0 do
        if at == out.length then out = java.util.Arrays.copyOf(out, math.min(length.toLong, out.length * 2L).toInt)
        n = in.read(out, at, out.length - at)
        if n > 0 then at += n
      if at < out.length then java.util.Arrays.copyOf(out, at) else out
    else
      val out    = new ByteArrayOutputStream()
      val buffer = new Array[Byte](8192)
      var total  = 0L
      var n      = in.read(buffer)
      while n >= 0 do
        total += n
        if total > limit then throw tooLarge(limit)
        out.write(buffer, 0, n)
        n = in.read(buffer)
      out.toByteArray

  private def tooLarge(limit: Long) = new WebApplicationException(413, s"the request body exceeds $limit bytes")

  // --- The response

  val response: ResponseSink = new ResponseSink:
    def send(status: Int, headers: Seq[(String, String)], body: Array[Byte]): Unit =
      writeHead(status, headers, Some(body.length.toLong))
      if body.nonEmpty then servletResponse.outputStream.write(body)
      // A HEAD names the GET's length and sends no body: the head is committed now, with that length (F-RS4-8). Ended
      // without a body and uncommitted, the container would write `Content-Length: 0` (Servlet's `endExchange`).
      else if headers.exists(_._1 == "content-length") then servletResponse.flushBuffer()
      finish()

    def open(status: Int, headers: Seq[(String, String)]): OutputStream =
      writeHead(status, headers, None)
      servletResponse.flushBuffer()
      val out = servletResponse.outputStream
      new OutputStream:
        private var closed                                       = false
        def write(b: Int): Unit                                  = out.write(b)
        override def write(b: Array[Byte], off: Int, len: Int): Unit = out.write(b, off, len)
        override def flush(): Unit                               = out.flush()
        override def close(): Unit =
          if !closed then
            closed = true
            // Finished too where the client is gone and the flush fails, so that the request ends.
            try out.flush()
            finally finish()

    def abort(cause: Throwable): Unit =
      lock.synchronized {
        if failure == null then failure = cause
        finished = true
      }

    // In the request's turns only.
    private var listening                     = false
    private var waiting: (() => Unit) | Null  = null

    /** Servlet's write listener (Spec 5.7), which an asynchronous request may have: where a write does not block, only it
      * says that the client has not taken what was written, and Node.js would keep all of it in memory.
      */
    override def whenWritable(task: () => Unit): Boolean =
      if canBlock || async == null then false
      else
        val out = servletResponse.outputStream
        if !listening then
          listening = true
          out.setWriteListener(new WriteListener:
            def onWritePossible(): Unit =
              if waiting != null && out.isReady then
                val t = waiting.nn
                waiting = null
                execute(t)
            // The client is gone, or took nothing for the server's write time-out.
            def onError(t: Throwable): Unit =
              val listener = lock.synchronized(gone)
              if listener != null then execute(listener.nn)
          )
        val waits = !out.isReady
        if waits then waiting = task
        waits

  private def writeHead(status: Int, headers: Seq[(String, String)], length: Option[Long]): Unit =
    val r = servletResponse
    r.status = status
    headers.foreach { (n, v) =>
      n match
        case "content-type"   => r.contentType = v
        case "content-length" => r.contentLength = v.toLong
        case _                => r.addHeader(n, v)
    }
    // The runtime names the length where the status has a body (a HEAD gets the length of the GET, and no body, C65);
    // otherwise the bytes given are all there is.
    if !headers.exists(_._1 == "content-length") then length.foreach(l => r.contentLength = l)

  /** The response is written: outside a turn, a request gone asynchronous completes now; inside one, the turn does at
    * its end.
    */
  private def finish(): Unit =
    val complete = lock.synchronized {
      finished = true
      if !inTurn && async != null && !ended then
        ended = true
        async
      else null
    }
    if complete != null then complete.nn.complete()

  // --- Turns

  def execute(task: () => Unit): Unit =
    val start = lock.synchronized {
      if ended then null
      else
        queue.enqueue(task)
        lock.notifyAll()
        waker()
        if inTurn || async == null || drainAsked then null
        else
          drainAsked = true
          async
    }
    if start != null then start.nn.start(drain())

  /** The servlet's first turn: the runtime's `handle`, then the queue; then the end, or asynchronous mode. */
  private[servlet] def first(handle: => Unit): Unit =
    lock.synchronized { inTurn = true }
    try handle
    catch case NonFatal(t) => fail(t)
    runQueued()
    val (start, toThrow) = lock.synchronized {
      inTurn = false
      if failure != null && !thrown then
        thrown = true
        ended = true
        (null, failure)
      else if finished then
        ended = true
        (null, null)
      else
        val a = request.startAsync()
        a.timeout = options.asyncTimeout
        async = a
        if queue.nonEmpty && !drainAsked then
          drainAsked = true
          (a, null)
        else (null, null)
    }
    if toThrow != null then throw toThrow.nn
    watch()
    if start != null then start.nn.start(drain())

  /** A turn of the request's own: the queue, then `complete()` if the response is finished. A failure after the commit
    * is thrown from here; Servlet reports it and closes the connection, so that the client sees the response cut, in a
    * later turn as in the first (XR-RS1 point 8; docs/rs4/report.md, finding 2).
    */
  private def drain(): Unit =
    lock.synchronized {
      inTurn = true
      drainAsked = false
    }
    runQueued()
    val (complete, toThrow) = lock.synchronized {
      inTurn = false
      if ended then (null, null)
      else if failure != null && !thrown then
        thrown = true
        ended = true
        (null, failure)
      else if finished then
        ended = true
        (async, null)
      else (null, null)
    }
    if toThrow != null then throw toThrow.nn
    if complete != null then complete.nn.complete()

  private[servlet] def runQueued(): Unit =
    var task = next()
    while task != null do
      try task.nn()
      catch case NonFatal(t) => fail(t)
      task = next()

  private[servlet] def next(): (() => Unit) | Null =
    lock.synchronized(if queue.isEmpty then null else queue.dequeue())

  private def fail(t: Throwable): Unit =
    report(t)

  // --- The client gone (XR-RS1 point 10; Spec 8.2.1)

  override def onClientGone(listener: () => Unit): Unit =
    lock.synchronized { gone = listener }
    watch()

  /** Once the request is asynchronous and the runtime asked: a listener for Servlet's sign that the client went away,
    * `onError` with a `ClientAbortException`, given in a turn of the request's own, after which none runs.
    */
  private def watch(): Unit =
    val a = lock.synchronized {
      if watching || gone == null || async == null then null
      else
        watching = true
        async
    }
    if a != null then
      a.nn.addListener(new AsyncListener:
        override def onError(event: AsyncEvent): Unit =
          if event.throwable.exists(_.isInstanceOf[ClientAbortException]) then clientGone()
      )

  private def clientGone(): Unit =
    val listener = lock.synchronized {
      if ended then null
      else
        ended = true
        finished = true
        queue.clear()
        gone
    }
    if listener != null then listener.nn()

  // --- Blocking and timers

  def block[T](future: Future[T]): T =
    if !canBlock then throw new IllegalStateException("this request cannot block: the deployment was not told it may (8.1)")
    Platform.block(this, future)

  /** Called when work arrives for a request that blocks: the platform's way to wake it. */
  @volatile private[servlet] var waker: () => Unit = () => ()

  /** On the JVM: waits on the lock until a task is queued or `done`. */
  private[servlet] def awaitWork(done: () => Boolean): Unit =
    lock.synchronized { while queue.isEmpty && !done() do lock.wait() }

  private[servlet] def wake(): Unit =
    lock.synchronized(lock.notifyAll())
    waker()

  private[servlet] def hasWork: Boolean = lock.synchronized(queue.nonEmpty)

  def schedule(millis: Long, task: () => Unit): () => Unit =
    val timers = options.timers
    if timers eq Timers.request then
      val c = request.scheduler.schedule(millis)(() => execute(task))
      () => { c.cancel(); () }
    else timers.schedule(millis, () => execute(task))

  // --- What the floor carries

  def attribute[T](key: ExchangeKey[T]): Option[T] =
    if key eq ExchangeKey.Security then Some(security.asInstanceOf[T])
    else if key eq RestServlet.ServletRequestKey then Some(request.asInstanceOf[T])
    else if key eq RestServlet.ServletResponseKey then Some(servletResponse.asInstanceOf[T])
    else if key eq ExchangeKey.Attributes then Some(new ServletAttributes(request).asInstanceOf[T])
    else None

  /** Servlet's authentication of the request (XR-RS1 point 10): its principal, its roles, its scheme. An application's
    * principal that implements both APIs' `UserPrincipal` passes through unchanged (XR-RS1 point 1, Servlet's S7).
    */
  private lazy val security: SecurityContext = new SecurityContext:
    def userPrincipal: Option[UserPrincipal] =
      request.userPrincipal.map {
        case both: UserPrincipal => both
        case p                   => new UserPrincipal { def name: String = p.name }
      }
    def isUserInRole(role: String): Boolean        = request.isUserInRole(role)
    def isSecure: Boolean                          = request.isSecure
    def authenticationScheme: Option[String]       = request.authType

  def report(cause: Throwable): Unit = options.report(cause)

/** The request's properties are the servlet request's attributes (Spec 6.2, `ContainerRequestContext.getProperty`: in a
  * Servlet container they are synchronized with the `ServletRequest`): a servlet filter in front of the REST servlet and
  * a REST filter see what the other sets (F-ORS-1, since 1.1). Asked once per request, when a property is first used.
  */
private[servlet] final class ServletAttributes(request: HttpServletRequest) extends RequestAttributes:
  def get(name: String): Option[Any]      = request.getAttribute(name)
  def set(name: String, value: Any): Unit = request.setAttribute(name, value)
  def remove(name: String): Unit          = request.removeAttribute(name)
  def names: Seq[String]                  = request.attributeNames

private[servlet] object Ascii:
  def lower(s: String): String =
    var i = 0
    while i < s.length && !(s.charAt(i) >= 'A' && s.charAt(i) <= 'Z') do i += 1
    if i == s.length then s
    else
      val c = s.toCharArray
      while i < c.length do
        if c(i) >= 'A' && c(i) <= 'Z' then c(i) = (c(i) + 32).toChar
        i += 1
      new String(c)
