package com.anjunar.scalaee.rs.tests.servlet

import scala.concurrent.ExecutionContext
import scala.util.{Failure, Success}

import com.anjunar.scalaee.http.{HandlerWrapper, HttpHandler, HttpServer, HttpServerExchange, ServerOptions}
import com.anjunar.scalaee.reflection.{ClassDescriptor, Reflection, TypeToken}
import com.anjunar.scalaee.rs.common.Blocking
import com.anjunar.scalaee.rs.runtime.RestApplication
import com.anjunar.scalaee.rs.servlet.{RestServletOptions, SeBootstrap}
import com.anjunar.scalaee.servlet.{Authentication, Filter, FilterChain, ServletRequest, ServletRequestAttributeEvent, ServletRequestAttributeListener, ServletResponse}
import com.anjunar.scalaee.servlet.container.Servlets
import com.anjunar.scalaee.servlet.http.HttpServletResponse

/** RS4's server for servletCheck (docs/rs4/report.md): App's resources under `/api`, started with `SeBootstrap` on the
  * platform's engine on a free port. Prints `READY <port>` and serves until the end of standard input, which
  * servlet-tests/probe.mjs closes when it is done. The body limit is 64 KiB, so that 413 is cheap to reach.
  *
  * [[blocking]] is the platform's answer by default; the program linked to WebAssembly sets it, so that the
  * deployment may block and `SeBootstrap` starts Node's engine with `ServerOptions.DirectStyle` (RS5, RS4's leftover).
  */
object Main:
  var blocking: Boolean = Blocking.possible

  private def d[T](using TypeToken[T]): ClassDescriptor[?] = Reflection.registry.resolve[T]

  def main(args: Array[String]): Unit =
    val resources = Seq(d[Echo], d[Security], d[Wait], d[Streams], d[StreamsLater], d[EventStreams], d[Admin], d[Named], d[PropertiesResource], d[HeardResource]) ++ (if blocking then Seq(d[Upload]) else Nil)
    val deployment = RestApplication.builder
      .resources(resources*)
      .providers(d[NoSniff], d[PropertiesFilter], d[PropertiesInterceptor])
      .path("api")
      .property(RestApplication.EventSilence, 400)
      .blocking(blocking)
      .deploy()
    if !deployment.isValid then
      System.err.println(deployment.problems.mkString("deployment problems: ", "; ", ""))
      Host.exit(1)
    val options = RestServletOptions.default.withMaxBodySize(64 * 1024).withReport(t => System.err.println(s"reported: $t"))
    // An authentication mechanism in front of the deployment (XR-RS1 point 10): X-User names the user; alice is an admin;
    // carol's principal is the application's own, of both APIs (point 1).
    val mechanism = new HandlerWrapper:
      def wrap(next: HttpHandler): HttpHandler = (exchange: HttpServerExchange) =>
        exchange.requestHeaders.get("X-User").foreach { u =>
          val authentication =
            if u == "carol" then
              new Authentication:
                val principal: AppUser                  = AppUser(u, 7)
                def authType: String                    = "X-USER"
                def isUserInRole(role: String): Boolean = false
            else Authentication(u, "X-USER", if u == "alice" then Set("admin") else Set.empty)
          exchange.putAttachment(Authentication.Key, authentication)
        }
        next.handleRequest(exchange)
    // `--allow`: Servlet's answers to XR-RS1 points 5 and 6 (its S7), an encoded slash let through and a half-closed
    // client answered.
    val allow = Host.arguments(args).contains("--allow")
    val server: HttpServer.Builder => HttpServer.Builder =
      if allow then _.setOption(ServerOptions.AllowEncodedSlash, true).setOption(ServerOptions.AllowHalfOpen, true) else identity
    // Servlet's parser review, F-4 (RS7): an authorisation filter on a sub-path of the REST servlet's mapping.
    val guard = new Filter:
      def doFilter(request: ServletRequest, response: ServletResponse, chain: FilterChain): Unit =
        response.asInstanceOf[HttpServletResponse].sendError(403)
    // F-ORS-1: a servlet filter in front of the REST servlet whose attributes the REST filter reads as properties, and
    // which sees after the chain what the REST filter and the writer interceptor set; a listener notes every change.
    val attributes = new Filter:
      def doFilter(request: ServletRequest, response: ServletResponse, chain: FilterChain): Unit =
        request.setAttribute("t.servlet", "servlet")
        request.setAttribute("t.doomed", "doomed")
        chain.doFilter(request, response)
        Noted.note(s"| after the chain: ${request.attributeNames.filter(_.startsWith("t.")).sorted.mkString(" ")}")
    val listener = new ServletRequestAttributeListener:
      private def note(sign: String, e: ServletRequestAttributeEvent): Unit = if e.name.startsWith("t.") then Noted.note(s"$sign${e.name}")
      override def attributeAdded(e: ServletRequestAttributeEvent): Unit    = note("+", e)
      override def attributeReplaced(e: ServletRequestAttributeEvent): Unit = note("~", e)
      override def attributeRemoved(e: ServletRequestAttributeEvent): Unit  = note("-", e)
    val configuration = SeBootstrap.Configuration(servlet = options, server = server, deployment = _.addInitialHandlerChainWrapper(mechanism)
      .addFilter(Servlets.filter("admin-guard", guard)).addFilterUrlMapping("admin-guard", "/api/admin/*")
      .addFilter(Servlets.filter("attributes", attributes)).addFilterUrlMapping("attributes", "/api/properties")
      .addListener(Servlets.listener(listener)))
    SeBootstrap.start(deployment.application.get, configuration).onComplete {
      case Success(instance) =>
        println(s"READY ${instance.port}")
        Host.flush()
        Host.onStdinEnd(() => instance.stop().onComplete(_ => Host.exit(0))(using ExecutionContext.parasitic))
      case Failure(t) =>
        System.err.println(s"failed: $t")
        Host.exit(1)
    }(using ExecutionContext.parasitic)
    Host.keepAlive()
