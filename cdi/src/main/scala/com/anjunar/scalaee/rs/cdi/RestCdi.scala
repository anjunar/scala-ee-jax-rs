package com.anjunar.scalaee.rs.cdi

import com.anjunar.scalaee.cdi.se.SeContainer
import com.anjunar.scalaee.rs.runtime.{Deployment, RestApplication}
import com.anjunar.scalaee.rs.servlet.{RestServlet, RestServletOptions}
import com.anjunar.scalaee.servlet.container.DeploymentInfo

/** The REST application of a CDI container (docs/ARCHITECTURE.md 12.3), deployed by [[RestCdiExtension]] when the
  * container started, and its registration in a servlet deployment.
  *
  * Registration is explicit, beside Servlet's CDI integration, which binds CDI's contexts around each turn of a request:
  *
  * {{{
  * val container = SeContainerInitializer().initialize()
  * val info      = RestCdi(container).install(ServletCdi(container).install(Servlets.deployment))
  * }}}
  *
  * Servlet's `Startup` and `DeploymentCustomizer`, through which a bean of this module would add the servlet by itself,
  * are not built in Servlet 1.0 (XR-RS1, its seventh point).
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

object RestCdi:
  def apply(container: SeContainer): RestCdi = new RestCdi(container)
