package com.anjunar.scalaee.rs.cdi

import scala.collection.mutable

import com.anjunar.scalaee.cdi.context.{Contexts, RequestContextController}
import com.anjunar.scalaee.cdi.inject.Instance
import com.anjunar.scalaee.cdi.se.SeContainer
import com.anjunar.scalaee.rs.runtime.{Deployment, RestApplication}
import com.anjunar.scalaee.rs.runtime.memory.{MemoryExchange, TurnScope}
import com.anjunar.scalaee.rs.servlet.{RestServlet, RestServletOptions}
import com.anjunar.scalaee.servlet.container.DeploymentInfo

/** The REST application of a CDI container (docs/ARCHITECTURE.md 12.3), deployed by [[RestCdiExtension]] when the
  * container started, and its registration in a servlet deployment.
  *
  * With Servlet's automatic start nothing is registered: `SeContainerInitializer().initialize()` deploys, and this
  * module's `DeploymentCustomizer` adds the REST servlet (XR-RS1 point 7). A server built by hand, with a
  * `ServerStartup.Disabled` bean, registers it here, beside Servlet's CDI integration, which binds CDI's contexts around
  * each turn of a request:
  *
  * {{{
  * val container = SeContainerInitializer().initialize()
  * val info      = RestCdi(container).install(ServletCdi(container).install(Servlets.deployment))
  * }}}
  *
  * A test serves the application on the test kit's in-memory floor, without a servlet container, with [[turns]] for
  * CDI's request context (A-RS6):
  *
  * {{{
  * val rest   = RestCdi(container)
  * val server = RestTestKit.serve(rest.application, rest.turns)
  * }}}
  */
final class RestCdi(val container: SeContainer):
  private val extension = container.beanManager.getExtension[RestCdiExtension]

  /** The deployment, with its model, problems, warnings and report. */
  def deployment: Deployment = extension.deployment

  /** The deployed application; throws with the deployment's problems where there were some. */
  def application: RestApplication = extension.application

  /** Adds the REST servlet of [[application]] to a servlet deployment, mapped to the application's path. */
  def install(info: DeploymentInfo, options: RestServletOptions = RestServletOptions.default): DeploymentInfo =
    info.addServlet(RestServlet.info(application, options))

  /** CDI's request context around the turns of a request on the in-memory floor (9.5, A-RS6), as Servlet's CDI
    * integration binds it around a servlet request's: a new one activated in the request's first turn, which runs
    * inside `Contexts.unbound`; captured at the end of every turn that did not answer the request and bound again in
    * its next turn; deactivated at the end of the turn that answered it, so that its beans are destroyed there. No
    * session context: the floor has no sessions.
    */
  def turns: TurnScope = new RestCdiTurns(container)

object RestCdi:
  def apply(container: SeContainer): RestCdi = new RestCdi(container)

/** The request context of [[RestCdi.turns]] (A-RS6). */
final class RestCdiTurns(beans: Instance[Any]) extends TurnScope:
  private final class Bound(val controller: RequestContextController):
    var snapshot: Contexts.Snapshot | Null = null

  private val bound = mutable.HashMap.empty[MemoryExchange, Bound]

  def turn(exchange: MemoryExchange, first: Boolean)(body: () => Unit): Unit =
    if first then
      Contexts.unbound {
        val controller = beans.select[RequestContextController].get
        controller.activate()
        val b = new Bound(controller)
        synchronized(bound(exchange) = b)
        try body()
        finally ended(exchange, b)
      }
    else
      synchronized(bound.get(exchange)) match
        case Some(b) if b.snapshot != null =>
          b.snapshot.nn.run {
            try body()
            finally ended(exchange, b)
          }
        case _ => body()

  /** The end of a turn: the request context ends with the request, else it is kept for the request's next turn. */
  private def ended(exchange: MemoryExchange, b: Bound): Unit =
    if exchange.result.isDefined then
      synchronized(bound.remove(exchange))
      b.controller.deactivate()
    else b.snapshot = Contexts.snapshot()
