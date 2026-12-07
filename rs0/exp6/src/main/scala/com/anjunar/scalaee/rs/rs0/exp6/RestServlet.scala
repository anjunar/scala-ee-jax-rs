package com.anjunar.scalaee.rs.rs0.exp6

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets.UTF_8

import com.anjunar.scalaee.rs.rs0.server.{RestApplication, RsRequest, RsResponse}
import com.anjunar.scalaee.servlet.{AsyncContext, ServletContainerInitializer, ServletContext}
import com.anjunar.scalaee.servlet.http.{HttpServlet, HttpServletRequest, HttpServletResponse}
import com.anjunar.scalaee.reflection.ClassDescriptor

/** The adapter of 9.5 and 12.2 as RS4 would write it on what Servlet's S5 offers: one servlet under a prefix, the
  * request as sent, the body as a whole up to a limit, the response written once; a result that waits ends the
  * servlet's turn with `startAsync`, and the rest of the request runs in a turn of the request's own (`AsyncContext.start`).
  */
final class RestServlet(app: RestApplication, limit: Int) extends HttpServlet:
  override protected def service(request: HttpServletRequest, response: HttpServletResponse): Unit =
    val path = RestServlet.relative(request)
    if path == null then
      write(response, new RsResponse(404, Vector("Content-Type" -> "text/plain"), "the request's path does not start with the servlet's prefix as sent"))
      return
    val body = RestServlet.body(request, limit)
    if body == null then
      write(response, new RsResponse(413, Vector("Content-Type" -> "text/plain"), s"the body is longer than $limit bytes"))
      return
    val headers = request.headerNames.flatMap(n => request.getHeaders(n).map(n -> _))
    val uri     = request.queryString.fold(path)(q => s"$path?$q")
    val turns   = new RestServlet.Turns
    app.handle(new RsRequest(request.method, uri, headers, new String(body, UTF_8)), turns.execute) { r =>
      write(response, r)
      turns.done()
    }
    turns.returned(request)

  private def write(response: HttpServletResponse, r: RsResponse): Unit =
    response.status = r.status
    r.headers.foreach((n, v) => if n.equalsIgnoreCase("Content-Type") then response.contentType = v else response.addHeader(n, v))
    val bytes = r.body.getBytes(UTF_8)
    response.contentLength = bytes.length.toLong
    if bytes.nonEmpty then response.outputStream.write(bytes)

object RestServlet:
  /** The request's path below the servlet's prefix, as sent (Spec 3.7.3 matches the encoded path): the request URI
    * without the context path and without the mapping's literal prefix. Null where the URI does not start with them as
    * written, which happens when the client escapes a character of the prefix: Servlet gives the servlet path decoded
    * only.
    */
  def relative(request: HttpServletRequest): String | Null =
    val uri     = request.requestURI
    val mapping = request.httpServletMapping.pattern
    val prefix  = request.contextPath + (if mapping.endsWith("/*") then mapping.dropRight(2) else "")
    if !uri.startsWith(prefix) then null
    else
      val rest = uri.substring(prefix.length)
      if rest.isEmpty then "/" else rest

  /** The whole body up to `limit` bytes, null beyond: Servlet gives a stream that blocks where the platform can (the
    * JVM) and a body it has buffered where it cannot (Node.js, contract B of its 7.3), so one loop serves both.
    */
  def body(request: HttpServletRequest, limit: Int): Array[Byte] | Null =
    val in     = request.inputStream
    val out    = new ByteArrayOutputStream()
    val buffer = new Array[Byte](8192)
    var total  = 0
    var n      = in.read(buffer)
    while n >= 0 && total <= limit do
      out.write(buffer, 0, n)
      total += n
      n = if total > limit then -1 else in.read(buffer)
    if total > limit then null else out.toByteArray

  /** The rendezvous of a request's turns: `handle` may finish in the servlet's turn (the response is written, no
    * asynchronous mode), or later, when a `Future` completes, perhaps on another thread before the servlet's turn has
    * called `startAsync`. The continuation then waits here until the request is asynchronous.
    */
  final class Turns:
    private var async: AsyncContext | Null    = null
    private var pending: (() => Unit) | Null  = null
    private var finished                      = false

    def execute(task: () => Unit): Unit =
      val a = synchronized {
        if async == null then pending = task
        async
      }
      if a != null then a.nn.start(task())

    def done(): Unit =
      val a = synchronized {
        finished = true
        async
      }
      if a != null then a.nn.complete()

    /** At the end of the servlet's turn: asynchronous unless the response is already written. */
    def returned(request: HttpServletRequest): Unit =
      val task = synchronized {
        if finished then null
        else
          async = request.startAsync()
          val t = pending
          pending = null
          t
      }
      if task != null then
        val a = synchronized(async.nn)
        a.start(task.nn())

/** One servlet under the prefix `/api`, registered by an initializer as RS4's `SeBootstrap` would (12.2's first row). */
final class RestInitializer(app: RestApplication, limit: Int) extends ServletContainerInitializer:
  def onStartup(classes: Seq[ClassDescriptor[?]], context: ServletContext): Unit =
    val registration = context.addServlet("rest", new RestServlet(app, limit)).getOrElse(throw new IllegalStateException("servlet 'rest' exists"))
    val conflicts    = registration.addMapping("/api/*")
    if conflicts.nonEmpty then throw new IllegalStateException(s"mapped elsewhere: ${conflicts.mkString(", ")}")
    registration.setAsyncSupported(true)
