package com.anjunar.scalaee.rs.runtime.internal

import java.net.URI

import scala.util.Try

import com.anjunar.scalaee.reflection.{ClassDescriptor, Method}
import com.anjunar.scalaee.rs.container.ResourceInfo
import com.anjunar.scalaee.rs.core.*
import com.anjunar.scalaee.rs.model.ResourceMethod

// The context types of 7.2 for a request, made when a parameter or a filter asks for one: views of the call, read on
// demand, so that what a pre-matching filter changed is what they show.

final class UriInfoView(call: Call) extends UriInfo:
  private def raw: String = call.rawPath

  def path: String = getPath(true)

  def getPath(decode: Boolean): String =
    val p = if raw.startsWith("/") then raw.substring(1) else raw
    if decode then PathText.decode(p) else p

  def pathSegments: Seq[PathSegment] = getPathSegments(true)

  def getPathSegments(decode: Boolean): Seq[PathSegment] =
    PathText.segments(raw).map { s =>
      val p = PathText.segmentPath(s)
      new PathSegment(if decode then PathText.decode(p) else p, PathText.grouped(PathText.matrix(s), decode, plusIsSpace = false))
    }

  private def relative: String = if raw.startsWith("/") then raw.substring(1) else raw

  // The path as sent, appended to the base URI, not resolved against it: since RS7 removes an empty segment before
  // matching (C131), `//x` reaches a resource, and resolved it would be a path from the root, `///host/x` another host
  // (C139). Dot segments stay as sent, as in `getPath`.
  private def below(rest: String): URI =
    val base = baseUri.toString
    URI.create(if base.endsWith("/") then base + rest else base + "/" + rest)

  def requestUri: URI = below(relative + call.rawQuery.fold("")("?" + _))

  def absolutePath: URI = below(relative)

  def baseUri: URI = call.baseUri

  def pathParameters: Map[String, Seq[String]] = getPathParameters(true)

  def getPathParameters(decode: Boolean): Map[String, Seq[String]] =
    val o = call.outcome
    if o == null then Map.empty
    else o.rawVars.map(_._1).distinct.map(n => n -> call.pathValues(n, decode)).toMap

  def queryParameters: Map[String, Seq[String]] = call.query(true)

  def getQueryParameters(decode: Boolean): Map[String, Seq[String]] = call.query(decode)

  def matchedUris: Seq[String] =
    val o = call.outcome
    if o == null then Nil else o.matched.reverse.map(m => PathText.decode(m.stripSuffix("/")))

  def matchedResources: Seq[Any] = if call.instance == null then Nil else Seq(call.instance)

final class HttpHeadersView(call: Call) extends HttpHeaders:
  def requestHeaders: Map[String, Seq[String]] = call.headers

  def getRequestHeader(name: String): Seq[String] = call.headerValues(name.toLowerCase)

  def getHeaderString(name: String): Option[String] =
    val vs = call.headerValues(name.toLowerCase)
    if vs.isEmpty then None else Some(vs.mkString(","))

  def acceptableMediaTypes: Seq[MediaType] =
    val text  = call.header("accept")
    val types = if text.isEmpty then Nil else Try(MediaType.parseList(text)).getOrElse(Nil)
    if types.isEmpty then Seq(MediaType.WILDCARD_TYPE)
    else
      def rank(m: MediaType): Int = if m.isWildcardType then 0 else if m.isWildcardSubtype then 1 else 2
      types.sortWith((a, b) => if a.q != b.q then a.q > b.q else rank(a) > rank(b))

  def acceptableLanguages: Seq[LanguageTag] =
    val text = call.header("accept-language")
    val tags = if text.isEmpty then Nil else Try(LanguageTag.parseList(text)).getOrElse(Nil)
    if tags.isEmpty then Seq(LanguageTag.parse("*")) else tags.sortWith((a, b) => a.q > b.q)

  def mediaType: Option[MediaType] = Option(call.contentType)

  def language: Option[LanguageTag] =
    val text = call.header("content-language")
    if text.isEmpty then None else Try(LanguageTag.parse(text)).toOption

  def cookies: Map[String, Cookie] = call.cookies

  def length: Int = call.header("content-length").toIntOption.getOrElse(-1)

/** Content negotiation and preconditions (7.7) for the call's request. */
final class RequestView(call: Call) extends Request:
  def method: String = call.method

  def selectVariant(variants: Seq[Variant]): Option[Variant] =
    if variants.isEmpty then throw new IllegalArgumentException("selectVariant needs at least one variant")
    call.vary = Response.vary(variants)
    Negotiation.select(call, variants)

  def evaluatePreconditions(): Option[Response.ResponseBuilder] = Negotiation.preconditionsWithout(call)

  def evaluatePreconditions(eTag: EntityTag): Option[Response.ResponseBuilder] =
    if eTag == null then throw new IllegalArgumentException("the entity tag is null")
    Negotiation.preconditions(call, -1, eTag)

  def evaluatePreconditions(lastModified: Long): Option[Response.ResponseBuilder] = Negotiation.preconditions(call, lastModified, null)

  def evaluatePreconditions(lastModified: Long, eTag: EntityTag): Option[Response.ResponseBuilder] =
    if eTag == null then throw new IllegalArgumentException("the entity tag is null")
    Negotiation.preconditions(call, lastModified, eTag)

/** Without the floor's word, a request is for nobody (9.5). */
final class NoSecurity(val isSecure: Boolean) extends SecurityContext:
  def userPrincipal: Option[UserPrincipal]  = None
  def isUserInRole(role: String): Boolean   = false
  def authenticationScheme: Option[String]  = None

final class ResourceInfoValue(val resource: ResourceMethod) extends ResourceInfo:
  def resourceClass: ClassDescriptor[?] = resource.resource.descriptor
  def resourceMethod: Method[?]         = resource.method

/** What a deployment was given (9.2), read-only. */
final class ConfigurationValue(
    val properties: Map[String, Any],
    val classes: Seq[ClassDescriptor[?]],
    val instances: Seq[AnyRef],
    enabled: Seq[Feature]
) extends Configuration:
  def runtimeType: RuntimeType                = RuntimeType.SERVER
  def property(name: String): Option[Any]     = properties.get(name)
  def isEnabled(feature: Feature): Boolean    = enabled.exists(_ eq feature)
