package com.anjunar.scalaee.rs.servlet

import java.net.URI

import scala.concurrent.{ExecutionContext, Future}

import com.anjunar.scalaee.http.{HttpServer, ServerOptions}
import com.anjunar.scalaee.rs.common.Blocking
import com.anjunar.scalaee.rs.runtime.RestApplication
import com.anjunar.scalaee.servlet.container.{DeploymentInfo, DeploymentManager, Servlets}

/** Starting a REST application without CDI (10.5; Jakarta REST's `SeBootstrap`): a servlet container with one deployment
  * that holds the REST servlet, and an HTTP listener. With CDI, Servlet's CDI module starts the server, and this project's
  * CDI module adds the servlet to that deployment instead (12.2).
  */
object SeBootstrap:
  /** Where and how to listen. Port 0 binds a free port, which `Instance.port` gives. */
  final case class Configuration(
      host: String = "127.0.0.1",
      port: Int = 0,
      contextPath: String = "/",
      servlet: RestServletOptions = RestServletOptions.default,
      /** Servlet's server options beyond the ones this sets, such as timeouts. */
      server: HttpServer.Builder => HttpServer.Builder = identity,
      /** The deployment beyond the REST servlet: filters, an authentication mechanism (XR-RS1 point 10), listeners. */
      deployment: DeploymentInfo => DeploymentInfo = identity
  )

  object Configuration:
    val default: Configuration = Configuration()

  /** A started application: where it listens, and how to stop it. */
  trait Instance:
    def port: Int
    def host: String

    /** The application's base URI: scheme, authority, context path and application path, ending in `/`. */
    def baseUri: URI

    /** Stops the listener and undeploys; completes when both are done. Streams of events are cut, so that they do not
      * hold it up and their clients come back (8.6).
      */
    def stop(): Future[Unit]

  /** Deploys `application` behind a REST servlet and starts listening; completes when the server listens, or fails with
    * the deployment's or the listener's problem. On Scala.js an application told it may block is served with Servlet's
    * `ServerOptions.DirectStyle`, which Node's engine accepts only in a program linked to WebAssembly with JSPI.
    */
  def start(application: RestApplication, configuration: Configuration = Configuration.default): Future[Instance] =
    try
      val info = Servlets.deployment
        .setDeploymentName("scala-ee-jax-rs")
        .setContextPath(configuration.contextPath)
        .addServlet(RestServlet.info(application, configuration.servlet))
      val manager = Servlets.newContainer().addDeployment(configuration.deployment(info))
      manager.deploy()
      if manager.startReport.nonEmpty then throw new IllegalStateException(manager.startReport.mkString("the deployment failed: ", "; ", ""))
      var builder = HttpServer.builder
        .addHttpListener(configuration.port, configuration.host)
        .setHandler(manager.start())
      if application.blocking && !Blocking.possible then builder = builder.setOption(ServerOptions.DirectStyle, true)
      val server = configuration.server(builder).build()
      server.start().map(listeners => new Started(server, manager, configuration, application, listeners.head.address.port): Instance)(using
        ExecutionContext.parasitic
      )
    catch case scala.util.control.NonFatal(t) => Future.failed(t)

  private final class Started(server: HttpServer, manager: DeploymentManager, configuration: Configuration, application: RestApplication, val port: Int)
      extends Instance:
    def host: String = configuration.host

    def baseUri: URI =
      val context = configuration.contextPath.stripSuffix("/")
      val app     = application.applicationPath.stripPrefix("/").stripSuffix("/")
      URI.create(s"http://$host:$port$context/${if app.isEmpty then "" else app + "/"}")

    def stop(): Future[Unit] =
      application.stopStreams()
      server.stop().map { _ =>
        manager.stop()
        manager.undeploy()
      }(using ExecutionContext.parasitic)
