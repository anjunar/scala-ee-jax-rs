package com.anjunar.stack.platform.security

import scala.annotation.StaticAnnotation
import scala.collection.mutable

import com.anjunar.scalaee.annotation.Priority
import com.anjunar.scalaee.reflection.Annotation
import com.anjunar.scalaee.reflection.annotation.reflect
import com.anjunar.scalaee.rs.container.{ContainerRequestContext, ContainerRequestFilter, DynamicFeature, ResourceInfo}
import com.anjunar.scalaee.rs.core.{FeatureContext, Priorities, SecurityContext, UserPrincipal}
import com.anjunar.scalaee.rs.ext.Provider
import com.anjunar.scalaee.rs.json.ProblemDetails
import com.anjunar.scalaee.rs.model.{DeploymentProblem, ModelValidator, ResourceMethod, ResourceModel}
import com.anjunar.stack.platform.{Events, RuntimeContext}
import com.anjunar.stack.user.security.CurrentIdentity

// Stand-in: the platform's endpoint policies. The application's are Java annotations read by a CDI interceptor
// (SecurityInterceptor) and its ProcessAuthorization; here Scala annotations described by Reflection, read by a
// DynamicFeature (docs/ARCHITECTURE.md 12.6), with the same decisions.

/** Anyone, signed in or not. */
@reflect final class Public extends StaticAnnotation

/** Signed-in members. */
@reflect final class MembersOnly extends StaticAnnotation

/** Administrators. */
@reflect final class AdminOnly extends StaticAnnotation

/** At most `principal` calls per signed-in user, `address` per client address, within `windowMinutes`; 0 is no limit.
  * Endpoints of one bucket share it. The configuration's `rate-limit.<bucket>.principal` overrides it ([[RateLimits]]).
  */
@reflect final class RateLimited(val bucket: String = "", val address: Int = 0, val principal: Int = 0, val windowMinutes: Long = 15)
    extends StaticAnnotation

enum Policy:
  case Anyone, Members, Administrators

object EndpointPolicy:
  def of(annotations: Seq[Annotation]): Option[Policy] =
    annotations.iterator.flatMap(_.instance).collectFirst {
      case _: Public      => Policy.Anyone
      case _: MembersOnly => Policy.Members
      case _: AdminOnly   => Policy.Administrators
    }

/** The decision of an endpoint and of a link to it, for the current identity. */
object ProcessAuthorization:
  def allows(method: ResourceMethod): Boolean = EndpointPolicy.of(method.annotations).exists(allows)

  def allows(policy: Policy): Boolean =
    val identity = RuntimeContext.bean[CurrentIdentity]
    policy match
      case Policy.Anyone         => true
      case Policy.Members        => identity.isAuthenticated
      case Policy.Administrators => identity.hasRole("Administrator")

/** Authentication: `X-User: name;Role,Role` as the request's security context. The application reads its session
  * cookie and token; the pilot's requests name the user.
  */
@Provider @Priority(Priorities.AUTHENTICATION)
final class HeaderAuthentication extends ContainerRequestFilter:
  def filter(request: ContainerRequestContext): Unit =
    request.getHeaderString("X-User").foreach { value =>
      val name  = value.takeWhile(_ != ';')
      val roles = value.dropWhile(_ != ';').drop(1).split(',').filter(_.nonEmpty).toSet
      request.securityContext = new SecurityContext:
        def userPrincipal: Option[UserPrincipal] = Some(new UserPrincipal { def name: String = value.takeWhile(_ != ';') })
        def isUserInRole(role: String): Boolean  = roles.contains(role)
        def isSecure: Boolean                    = false
        def authenticationScheme: Option[String] = Some("header")
    }

/** The policy of each method as a filter, and its rate limit. */
@Provider
final class EndpointPolicies extends DynamicFeature:
  def configure(resourceInfo: ResourceInfo, context: FeatureContext): Unit =
    val annotations = resourceInfo.resource.annotations
    EndpointPolicy.of(annotations).foreach(p => context.register(new PolicyFilter(p), Priorities.AUTHORIZATION))
    annotations.iterator.flatMap(_.instance).collectFirst { case r: RateLimited => r }.foreach { r =>
      val bucket = if r.bucket.isEmpty then resourceInfo.resource.name else r.bucket
      context.register(new RateLimitFilter(bucket, r.principal), Priorities.AUTHORIZATION + 1)
    }

final class PolicyFilter(policy: Policy) extends ContainerRequestFilter:
  def filter(request: ContainerRequestContext): Unit =
    if !ProcessAuthorization.allows(policy) then
      val signedIn = request.securityContext.userPrincipal.isDefined
      val status   = if signedIn then 403 else 401
      request.abortWith(new ProblemDetails(status, if signedIn then "/problems/forbidden" else "/problems/unauthorized", "", Some(s"this needs ${policy.toString.toLowerCase}")).response)

/** The configuration's overrides of the limits, `rate-limit.<bucket>.principal`. */
object RateLimits:
  val principal: mutable.Map[String, Int] = mutable.Map.empty
  private val counts                      = mutable.Map.empty[(String, String), Int]
  def reset(): Unit =
    principal.clear()
    counts.clear()
  private[security] def count(bucket: String, who: String): Int =
    val n = counts.getOrElse((bucket, who), 0) + 1
    counts((bucket, who)) = n
    n

/** Counts a signed-in user's calls per bucket; the window is the pilot's run, the address is not known in memory. */
final class RateLimitFilter(bucket: String, limit: Int) extends ContainerRequestFilter:
  def filter(request: ContainerRequestContext): Unit =
    request.securityContext.userPrincipal.foreach { user =>
      val max = RateLimits.principal.getOrElse(bucket, limit)
      val n   = RateLimits.count(bucket, user.name)
      if max > 0 && n > max then
        Events.add(s"rate limit of $bucket: call $n of ${user.name}, limit $max")
        request.abortWith(new ProblemDetails(429, "/problems/rate-limited", "", Some(s"more than $max calls in $bucket")).response)
    }

/** The application's rule: every endpoint carries exactly one policy annotation; a failure of the deployment. */
@Provider
final class OnePolicy extends ModelValidator:
  def validate(model: ResourceModel): Seq[DeploymentProblem] =
    model.methods.flatMap { m =>
      val n = m.annotations.count(a => a.instance.exists(i => i.isInstanceOf[Public] || i.isInstanceOf[MembersOnly] || i.isInstanceOf[AdminOnly]))
      if n == 1 then None else Some(new DeploymentProblem(s"${m.name}: $n policy annotations, not one", Some(m.resource.descriptor), Some(m.method)))
    }
