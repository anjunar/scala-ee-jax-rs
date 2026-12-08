package com.anjunar.scalaee.rs.tests.server

import scala.collection.mutable

import com.anjunar.scalaee.http.testing.TestResponse
import com.anjunar.scalaee.rs.runtime.RestApplication
import com.anjunar.scalaee.rs.runtime.memory.{InMemoryFloor, MemoryRequest, MemoryResponse}
import com.anjunar.scalaee.rs.servlet.{RestServlet, RestServletOptions}
import com.anjunar.scalaee.servlet.container.Servlets
import com.anjunar.scalaee.servlet.testkit.{ServletTestKit, TestServer}

/** The replay of RS4's status note, built in RS5: with `--servlet` the program sends every request it sends whole
  * (`send`) through the REST servlet on Servlet's test kit instead of the in-memory floor, the same application deployed
  * there once, and prints what comes back in the same form. servletCheck compares that log with the floor's; the lines
  * that differ, and why, are servlet-tests/golden/replay-<host>.log. What a scenario starts, steps and times itself
  * stays on the floor, whose clock and turns the scenario drives.
  */
object Replay:
  var servlet: Boolean = false

  private final class Twin(val server: TestServer, val reports: mutable.ArrayBuffer[Throwable]):
    var errorsSeen = 0

  // By identity: one deployment per application.
  private val twins = mutable.HashMap.empty[RestApplication, Twin]

  private def deploy(floor: InMemoryFloor): Twin =
    val reports = mutable.ArrayBuffer.empty[Throwable]
    val options = RestServletOptions.default.withReport(t => reports += t)
    val info    = Servlets.deployment.setDeploymentName("replay").setContextPath("").addServlet(RestServlet.info(floor.application, options))
    new Twin(ServletTestKit.deploy(info, blocking = floor.canBlock), reports)

  /** The request through the servlet; the response, and what the adapter reported and the server's error listener heard. */
  def call(floor: InMemoryFloor, request: MemoryRequest): (MemoryResponse, Seq[Throwable]) =
    val twin = twins.getOrElseUpdate(floor.application, deploy(floor))
    val body = request.body match
      case null  => Array.emptyByteArray
      case bytes => bytes
    val r = twin.server.request(request.method, request.target, body, request.headers)
    twin.server.runAll()
    val errors = twin.server.errors.drop(twin.errorsSeen)
    twin.errorsSeen += errors.size
    val reported = twin.reports.toSeq ++ errors
    twin.reports.clear()
    if !r.complete && r.aborted.isEmpty then throw new IllegalStateException(s"${request.method} ${request.target} is still waiting on the servlet")
    // What the engine saw of the stream: a body without a declared length came through the servlet's stream, in as many
    // writes as the engine received; an abort carries the name of its cause, not the cause.
    val streamed = r.contentLength.isEmpty
    val writes   = if streamed then r.events.count(_.startsWith("body")) else 0
    val aborted  = r.aborted.map(name => new IllegalStateException(s"$name (the engine's abort)"))
    (new MemoryResponse(r.status, headers(r), r.bytes, streamed, writes, aborted), reported)

  /** The response's headers as the floor gives them: names in lower case, as HTTP compares them; `Content-Type` first
    * and the length last, where the floor puts them, since the order of different fields carries no meaning (RFC 9110
    * 5.3); without the container's `Date`; and no length for a status without content, which the engines do not send
    * either (RFC 9110 8.6), though the test engine records one.
    */
  private def headers(r: TestResponse): Seq[(String, String)] =
    val own = r.headers.collect { case (n, v) if !n.equalsIgnoreCase("date") && !n.equalsIgnoreCase("content-length") => n.toLowerCase -> v }
    val (types, rest) = own.partition(_._1 == "content-type")
    val bodiless      = r.status < 200 || r.status == 204 || r.status == 304
    types ++ rest ++ r.contentLength.filterNot(_ => bodiless).map(l => "content-length" -> l.toString)
