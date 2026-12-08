package com.anjunar.stack.platform.tenant

import com.anjunar.scalaee.cdi.context.RequestScoped
import com.anjunar.scalaee.rs.core.HttpHeaders

/** Stand-in: the site that serves the current request. The application's HTTP edge resolves it from the host and
  * rewrites the tenant headers, which this bean reads; here the pilot's requests send `X-Tenant`. A class with only
  * methods and a constructor parameter used only in them, so that CDI's client proxy is the class's own (CDI 7.2, S5):
  * the application's has a public `@Inject var`, which a class proxy cannot have.
  */
@RequestScoped
class CurrentTenant(headers: HttpHeaders):
  def idOption: Option[String] = headers.getHeaderString("X-Tenant")
  def id: String               = idOption.getOrElse(throw new IllegalStateException("No tenant was resolved for this request"))
  def features: Set[String]    = idOption.flatMap(CurrentTenant.sites.get).getOrElse(Set.empty)
  def has(feature: String): Boolean = features.contains(feature)

object CurrentTenant:
  /** The sites and their features, as the application's tenant settings hold them. */
  val sites: Map[String, Set[String]] = Map("blog-site" -> Set("blog", "content"), "shop-site" -> Set("shop"))
