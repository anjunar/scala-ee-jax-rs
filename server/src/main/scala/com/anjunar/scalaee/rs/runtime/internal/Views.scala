package com.anjunar.scalaee.rs.runtime.internal

import java.net.URI

import scala.util.Try

import com.anjunar.scalaee.reflection.{ClassDescriptor, Method}
import com.anjunar.scalaee.rs.container.ResourceInfo
import com.anjunar.scalaee.rs.core.*
import com.anjunar.scalaee.rs.model.ResourceMethod

// The context types of 7.2 for a request, made when a parameter asks for one: views of the call, read on demand.

final class UriInfoView(call: Call) extends UriInfo:
  private def raw: String = call.exchange.rawPath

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

  def requestUri: URI = baseUri.resolve(relative + call.exchange.rawQuery.fold("")("?" + _))

  def absolutePath: URI = baseUri.resolve(relative)

  def baseUri: URI = call.exchange.baseUri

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
  def requestHeaders: Map[String, Seq[String]] = call.exchange.headers

  def getRequestHeader(name: String): Seq[String] = call.exchange.headers.getOrElse(name.toLowerCase, Nil)

  def getHeaderString(name: String): Option[String] = call.exchange.headers.get(name.toLowerCase).map(_.mkString(","))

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

final class RequestView(val method: String) extends Request

/** Without the floor's word, a request is for nobody (9.5). */
final class NoSecurity(val isSecure: Boolean) extends SecurityContext:
  def userPrincipal: Option[UserPrincipal]  = None
  def isUserInRole(role: String): Boolean   = false
  def authenticationScheme: Option[String]  = None

final class ResourceInfoValue(val resource: ResourceMethod) extends ResourceInfo:
  def resourceClass: ClassDescriptor[?] = resource.resource.descriptor
  def resourceMethod: Method[?]         = resource.method

/** What a deployment was given (9.2), read-only. */
final class ConfigurationValue(val properties: Map[String, Any], val classes: Seq[ClassDescriptor[?]], val instances: Seq[AnyRef]) extends Configuration:
  def property(name: String): Option[Any] = properties.get(name)
