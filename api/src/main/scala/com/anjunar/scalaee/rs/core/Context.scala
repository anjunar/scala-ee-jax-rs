package com.anjunar.scalaee.rs.core

import java.net.URI

import scala.annotation.StaticAnnotation

import com.anjunar.scalaee.reflection.ClassDescriptor
import com.anjunar.scalaee.reflection.annotation.reflect

// The server's context types (docs/ARCHITECTURE.md 7.2, 10.1, 10.3). `@Context` puts one into a resource method's
// parameter; elsewhere CDI injects them (Q-RS7). Each is a trait described through `@reflect`, so that CDI's module can
// make request-scoped beans of them (C56). Members, not getters (Q-RS6); `Option` where Jakarta returns null; header
// and parameter maps as Scala's immutable maps.

/** On a resource method's parameter, or on a parameter of a resource class's or a bean parameter's constructor: a value
  * of the request's context, of one of the types of this file, `ResourceInfo`, `Configuration` or `Application`, or one
  * that the floor adds (7.2).
  */
@reflect final class Context extends StaticAnnotation

/** A path segment with its matrix parameters: `cars;color=red` (Spec 3.2). */
final class PathSegment(val path: String, val matrixParameters: Map[String, Seq[String]]):
  override def equals(other: Any): Boolean = other match
    case p: PathSegment => p.path == path && p.matrixParameters == matrixParameters
    case _              => false
  override def hashCode: Int    = path.hashCode * 31 + matrixParameters.hashCode
  override def toString: String = path + matrixParameters.toSeq.flatMap((n, vs) => vs.map(v => s";$n=$v")).mkString

/** A cookie that the client sent (RFC 6265): its name and value; the path and the domain where a request names them. */
final case class Cookie(name: String, value: String, path: Option[String] = None, domain: Option[String] = None)

/** A language tag (RFC 5646) as `Accept-Language` and `Content-Language` carry it; `java.util.Locale` does not link on
  * Scala.js without a further library (10.1, XR-RS1). `*` is the wildcard of `Accept-Language`.
  */
final class LanguageTag private (val tag: String, val q: Double):
  /** The primary language subtag, in lower case: `de` of `de-CH`. */
  def language: String = tag.takeWhile(_ != '-').toLowerCase

  /** The region subtag where there is one, in upper case: `CH` of `de-CH`. */
  def region: Option[String] = tag.split('-').drop(1).find(s => s.length == 2 || (s.length == 3 && s.forall(_.isDigit))).map(_.toUpperCase)

  def isWildcard: Boolean = tag == "*"

  override def equals(other: Any): Boolean = other match
    case l: LanguageTag => l.tag.equalsIgnoreCase(tag)
    case _              => false
  override def hashCode: Int    = tag.toLowerCase.hashCode
  override def toString: String = tag

object LanguageTag:
  /** `de-CH`, or `de-CH;q=0.8` as `Accept-Language` gives one. */
  def parse(text: String): LanguageTag =
    val semi = text.indexOf(';')
    val tag  = (if semi < 0 then text else text.substring(0, semi)).trim
    if tag.isEmpty || !tag.forall(c => c.isLetterOrDigit || c == '-' || c == '*') then throw new IllegalArgumentException(s"'$text' is not a language tag")
    val q =
      if semi < 0 then 1.0
      else
        text.substring(semi + 1).split(';').map(_.trim).collectFirst { case p if p.startsWith("q=") => p.substring(2).toDoubleOption.getOrElse(1.0) }.getOrElse(1.0)
    new LanguageTag(tag, q)

  def parseList(text: String): Seq[LanguageTag] = text.split(',').toSeq.map(_.trim).filter(_.nonEmpty).map(parse)

/** The user a request is made for, as the floor authenticated it (10.1: `java.security.Principal`, XR-RS1). */
trait UserPrincipal:
  def name: String

/** The request's URI and what matching found in it (Spec 5.2.1). Paths and parameters are decoded unless a member with
  * `decode = false` is asked.
  */
@reflect trait UriInfo:
  /** The path below the application's base URI, decoded, without a leading `/`. */
  def path: String
  def getPath(decode: Boolean): String
  def pathSegments: Seq[PathSegment]
  def getPathSegments(decode: Boolean): Seq[PathSegment]
  def requestUri: URI
  def absolutePath: URI
  def baseUri: URI
  /** The values of the matched template's variables, by name. */
  def pathParameters: Map[String, Seq[String]]
  def getPathParameters(decode: Boolean): Map[String, Seq[String]]
  /** The query's parameters, by name; a `+` is a space (C59). */
  def queryParameters: Map[String, Seq[String]]
  def getQueryParameters(decode: Boolean): Map[String, Seq[String]]
  /** The matched parts of the path, the longest first: the method's and the class's (Spec 5.2.1). */
  def matchedUris: Seq[String]
  /** The resource instances of the request, the current one first. */
  def matchedResources: Seq[Any]
  /** A builder over the base URI, the absolute path or the request URI (Spec 5.2.1). */
  def baseUriBuilder: UriBuilder         = UriBuilder.fromUri(baseUri)
  def absolutePathBuilder: UriBuilder    = UriBuilder.fromUri(absolutePath)
  def requestUriBuilder: UriBuilder      = UriBuilder.fromUri(requestUri)
  /** A URI relative to the base URI, resolved against it. */
  def resolve(uri: URI): URI             = baseUri.resolve(uri)

/** The request's headers (Spec 5.2.2). Names compare without case. */
@reflect trait HttpHeaders:
  def requestHeaders: Map[String, Seq[String]]
  def getRequestHeader(name: String): Seq[String]
  /** The values of a header joined by `,`; `None` where the request does not have it. */
  def getHeaderString(name: String): Option[String]
  /** `Accept`, ordered by weight, the most specific first among equals; the wildcard type
    * where the request has none.
    */
  def acceptableMediaTypes: Seq[MediaType]
  /** `Accept-Language`, ordered by weight; `*` where the request has none. */
  def acceptableLanguages: Seq[LanguageTag]
  def mediaType: Option[MediaType]
  def language: Option[LanguageTag]
  def cookies: Map[String, Cookie]
  /** `Content-Length`, -1 where the request does not give it. */
  def length: Int
  /** `Date`, in epoch milliseconds. */
  def date: Option[Long] = getHeaderString("date").flatMap(HttpDate.parse)

/** The request as content negotiation and preconditions see it (Spec 5.2.3, 7.7). */
@reflect trait Request:
  def method: String

  /** The variant that best matches the request's `Accept`, `Accept-Language` and `Accept-Encoding`, the more explicit
    * before the less; `None` where none is acceptable. The response gets a `Vary` header from the variants.
    */
  def selectVariant(variants: Seq[Variant]): Option[Variant]

  /** `If-Match` and `If-None-Match` for a resource that does not exist: a builder of the response to give instead
    * (412), or `None` where the request may go on.
    */
  def evaluatePreconditions(): Option[Response.ResponseBuilder]

  /** The preconditions of RFC 9110 13.2.2 against the resource's entity tag: `None` where the request may go on, else
    * a builder of the response to give instead, 304 or 412, with the tag.
    */
  def evaluatePreconditions(eTag: EntityTag): Option[Response.ResponseBuilder]

  /** The same against the resource's last modification, in epoch milliseconds (10.1). */
  def evaluatePreconditions(lastModified: Long): Option[Response.ResponseBuilder]

  def evaluatePreconditions(lastModified: Long, eTag: EntityTag): Option[Response.ResponseBuilder]

/** Who the request is for (Spec 5.2.5), as the floor knows it. */
@reflect trait SecurityContext:
  def userPrincipal: Option[UserPrincipal]
  def isUserInRole(role: String): Boolean
  def isSecure: Boolean
  def authenticationScheme: Option[String]

/** A REST application listed by hand (9.1): an `Application` subclass with `@ApplicationPath`. A non-empty `classes`
  * replaces discovery, as in Jakarta REST (Spec 2.3.2).
  */
trait Application:
  def classes: Seq[ClassDescriptor[?]] = Nil
  def properties: Map[String, Any]     = Map.empty
