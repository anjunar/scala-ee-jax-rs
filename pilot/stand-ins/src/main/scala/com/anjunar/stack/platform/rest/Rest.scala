package com.anjunar.stack.platform.rest

import scala.annotation.StaticAnnotation

import com.anjunar.scalaee.cdi.inject.Instance
import com.anjunar.scalaee.json.mapper.JsonMapper
import com.anjunar.scalaee.json.mapper.validation.*
import com.anjunar.scalaee.json.mapper.spi.AccessControl
import com.anjunar.scalaee.reflection.annotation.reflect
import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.container.{ContainerRequestContext, ContainerRequestFilter, DynamicFeature, ResourceInfo}
import com.anjunar.scalaee.rs.core.{Application as RestApplication, Feature, FeatureContext, Response, UriInfo}
import com.anjunar.scalaee.rs.ext.{ExceptionMapper, Provider}
import com.anjunar.scalaee.rs.json.ProblemDetails
import com.anjunar.scalaee.rs.json.mapper.JsonMapperFeature
import com.anjunar.scalaee.validation.ValidatorFactory
import com.anjunar.stack.platform.Events
import com.anjunar.stack.platform.persistence.{AbstractEntity, EntityChanges, RepositoryLoader, RepositoryResolver}
import com.anjunar.stack.platform.process.ProcessRejected
import com.anjunar.stack.platform.rest.types.ApplicationModule
import com.anjunar.stack.platform.security.Public

// Stand-in: the platform's REST layer as far as the blog's REST module uses it.

/** The JPA entity graph a method loads its entities with. The application's is a Java annotation that its JPA layer
  * reads; here a filter notes it.
  */
@reflect final class EntityGraph(val value: String) extends StaticAnnotation

/** The application's problem types. */
object Problem:
  final val Blank            = "about:blank"
  final val ValidationFailed = "/problems/validation-failed"
  final val Conflict         = "/problems/conflict"
  final val Forbidden        = "/problems/forbidden"
  final val NotFound         = "/problems/not-found"

/** A deliberate client-facing error; answered as a problem detail with the given type. */
class StatusException(val statusCode: Int, val detail: String, val problemType: String = Problem.Blank)
    extends WebApplicationException(Response.status(statusCode).build(), detail)

object ExceptionSupport:
  def webApplicationException(ex: WebApplicationException, uriInfo: UriInfo): Response =
    val status      = ex.response.status
    val message     = Option(ex.getMessage).filter(_.trim.nonEmpty).getOrElse(ProblemDetails.reasonOf(status))
    val problemType = ex match
      case s: StatusException => s.problemType
      case _                  => Problem.Blank
    new ProblemDetails(status, problemType, "", Some(message), Some(path(uriInfo))).response

  /** The application rolls back the request's JPA transaction; the stand-in has none and notes the call. */
  def rollbackIfActive(): Unit = Events.add("rollback if active")

  private def path(uriInfo: UriInfo): String = Option(uriInfo).map(_.requestUri.getPath).getOrElse("")

/** A feature contributes its own typed service-root module for the current tenant and identity. The application's
  * returns `Option[DTO]`; the pilot narrows it to [[ApplicationModule]] (docs/rs7/report.md, F-RS7-1).
  */
trait ApplicationProvider:
  def data(): Option[ApplicationModule]

/** The browser's service root: the modules each feature contributes. The application's position is `Seq[DTO]`. */
final class Application(var modules: Seq[ApplicationModule] = Nil)

/** The service root's REST entry (the application's ApplicationProcess and ServiceRoot). */
@Path("/")
class ServiceRootController(providers: Instance[ApplicationProvider]):
  @GET @Produces("application/json") @Public
  def application(): Application = new Application(providers.iterator.toSeq.flatMap(_.data()).sortBy(_.getClass.getName))

@ApplicationPath("service")
class PlatformApplication extends RestApplication

/** The mapper as the platform builds it: every entity's identity is its id, references resolved in the repository,
  * each object validated as it is read (JM 10).
  */
object PlatformMapper:
  private val builder = JsonMapper.builder.access(AccessControl.permitAll).resolver(new RepositoryResolver).identity[AbstractEntity](_.id)
  private val factory = ValidatorFactory.builder.forMapper(builder).build()
  val mapper: JsonMapper = builder.validation(factory).build()

/** The JSON of the REST layer: Scala EE's mapper glue with the platform's loader and change check. */
@Provider
final class PlatformJson extends Feature:
  def configure(context: FeatureContext): Boolean =
    val _ = context.register(JsonMapperFeature(PlatformMapper.mapper).loader(new RepositoryLoader).check(new EntityChanges))
    true

/** The engine's rejections with their HTTP meaning. */
@Provider
final class ProcessRejectedMapper(uriInfo: UriInfo) extends ExceptionMapper[ProcessRejected]:
  def toResponse(error: ProcessRejected): Response =
    ExceptionSupport.rollbackIfActive()
    val detail = Option(error.getMessage).filter(_.nonEmpty)
    new ProblemDetails(error.code.status, "/problems/" + error.code.wireName.toLowerCase.replace('_', '-'), "", detail, Some(uriInfo.requestUri.getPath)).response

/** Notes the entity graph of a method before it runs, where the application's JPA layer sets its fetch graph. */
@Provider
final class EntityGraphs extends DynamicFeature:
  def configure(resourceInfo: ResourceInfo, context: FeatureContext): Unit =
    resourceInfo.resource.annotations.iterator.flatMap(_.instance).collectFirst { case g: EntityGraph => g.value }.foreach { graph =>
      val _ = context.register(new GraphNote(graph))
    }

final class GraphNote(graph: String) extends ContainerRequestFilter:
  def filter(request: ContainerRequestContext): Unit = Events.add(s"entity graph $graph")
