package com.anjunar.scalaee.rs.cdi

import com.anjunar.scalaee.cdi.se.SeContainer
import com.anjunar.scalaee.rs.runtime.{Deployment, RestApplication}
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
