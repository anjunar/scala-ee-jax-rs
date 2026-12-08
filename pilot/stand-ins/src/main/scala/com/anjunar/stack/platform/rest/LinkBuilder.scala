package com.anjunar.stack.platform.rest

import com.anjunar.scalaee.reflection.TypeToken
import com.anjunar.scalaee.rs.runtime.{LinkCall, Links}
import com.anjunar.stack.platform.{RuntimeContext, toKebabCase}
import com.anjunar.stack.platform.rest.types.Link
import com.anjunar.stack.platform.security.ProcessAuthorization

/** The application's `LinkBuilder`, over the server's typed links (docs/ARCHITECTURE.md 10.7 [E]) instead of its own
  * macro, `java.lang.reflect.Method` and `Class.forName`. The calls of the blog's REST module are unchanged:
  *
  * {{{
  * LinkBuilder.create[BlogPostsController](_.list(new BlogPostSearch())).withId(true).withRel("blog-posts").build()
  * }}}
  *
  * As the application's, `build()` gives `null` where the current identity may not call the method: the same decision
  * as the endpoint's own, from its policy annotation.
  */
final class LinkBuilder private (private var call: LinkCall):
  private var rel: String | Null = null
  private var withIdValue        = false

  def withVariable(name: String, value: Any): LinkBuilder =
    if value != null then call = call.variable(name, value)
    this

  def withRel(rel: String): LinkBuilder =
    this.rel = rel
    this

  def withId(value: Boolean): LinkBuilder =
    withIdValue = value
    this

  def build(): Link =
    val link = RuntimeContext.application.link(call)
    if !ProcessAuthorization.allows(link.method) then null
    else
      val name = link.method.method.name
      val id   = Option.when(withIdValue)(link.method.resource.descriptor.name.toKebabCase().replace("-controller", "") + "-" + name)
      new Link(if rel == null then name else rel.nn, link.href, link.httpMethod, id)

object LinkBuilder:
  inline def create[C](inline call: C => Any)(using t: TypeToken[C]): LinkBuilder = of(Links.to[C](call))

  def of(call: LinkCall): LinkBuilder = new LinkBuilder(call)
