package com.anjunar.scalaee.rs.tests.servlet

import scala.concurrent.ExecutionContext
import scala.util.{Failure, Success}

import com.anjunar.scalaee.http.{HandlerWrapper, HttpHandler, HttpServer, HttpServerExchange, ServerOptions}
import com.anjunar.scalaee.reflection.{ClassDescriptor, Reflection, TypeToken}
import com.anjunar.scalaee.rs.common.Blocking
import com.anjunar.scalaee.rs.runtime.RestApplication
import com.anjunar.scalaee.rs.servlet.{RestServletOptions, SeBootstrap}
import com.anjunar.scalaee.servlet.{Authentication, Filter, FilterChain, ServletRequest, ServletResponse}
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
    val resources = Seq(d[Echo], d[Security], d[Wait], d[Streams], d[StreamsLater], d[Admin], d[Named]) ++ (if blocking then Seq(d[Upload]) else Nil)
    val deployment = RestApplication.builder
      .resources(resources*)
      .providers(d[NoSniff])
      .path("api")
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
    val configuration = SeBootstrap.Configuration(servlet = options, server = server, deployment = _.addInitialHandlerChainWrapper(mechanism)
      .addFilter(Servlets.filter("admin-guard", guard)).addFilterUrlMapping("admin-guard", "/api/admin/*"))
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
