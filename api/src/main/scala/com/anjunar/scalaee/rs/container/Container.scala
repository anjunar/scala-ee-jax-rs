package com.anjunar.scalaee.rs.container

import java.io.{InputStream, OutputStream}
import java.net.URI

import scala.annotation.StaticAnnotation

import com.anjunar.scalaee.reflection.{Annotation, Type, TypeToken}
import com.anjunar.scalaee.reflection.annotation.reflect
import com.anjunar.scalaee.rs.core.*

// The server's filters (docs/ARCHITECTURE.md 7.1, 7.4, 10.3): Jakarta REST's container package, its members as members
// and assignable members (Q-RS6), `Option` where Jakarta returns null (10.1). The counterparts that wait are in Async.scala.

/** On a request filter's class: it runs before matching (stage 1) and may change the method and the URI. It is global;
  * a name binding does not apply to it.
  */
@reflect final class PreMatching extends StaticAnnotation

/** The request as a request filter sees it (Spec 6.2). */
trait ContainerRequestContext:
  def property(name: String): Option[Any]
  def setProperty(name: String, value: Any): Unit
  def removeProperty(name: String): Unit
  def propertyNames: Seq[String]

  def uriInfo: UriInfo

  /** Only before matching (`@PreMatching`); an absolute URI, or one relative to the base URI. */
  def setRequestUri(requestUri: URI): Unit

  /** Only before matching: a new base URI and request URI. */
  def setRequestUri(baseUri: URI, requestUri: URI): Unit

  def request: Request

  def method: String

  /** Only before matching (`@PreMatching`). */
  def method_=(method: String): Unit

  /** The request's headers, which a filter may change for those after it. */
  def headers: MultivaluedMap[String, String]

  def getHeaderString(name: String): Option[String]

  def date: Option[Long]
  def language: Option[LanguageTag]
  /** `Content-Length`, -1 where the request does not give it. */
  def length: Int
  def mediaType: Option[MediaType]
  def acceptableMediaTypes: Seq[MediaType]
  def acceptableLanguages: Seq[LanguageTag]
  def cookies: Map[String, Cookie]

  def hasEntity: Boolean

  /** The body, a stream over memory (8.5); a filter may replace it for the reader. */
  def entityStream: InputStream
  def entityStream_=(stream: InputStream): Unit

  def securityContext: SecurityContext
  def securityContext_=(context: SecurityContext): Unit

  /** Answers without the resource method; the response passes the response filters (7.1). */
  def abortWith(response: Response): Unit

/** The response as a response filter sees it (Spec 6.2): its entity still an object, written after the filters. */
trait ContainerResponseContext:
  def status: Int
  def status_=(status: Int): Unit
  def statusInfo: Response.StatusType
  def statusInfo_=(status: Response.StatusType): Unit

  /** The headers to send. */
  def headers: MultivaluedMap[String, String]
  def getHeaderString(name: String): Option[String]

  def allowedMethods: Set[String]
  def date: Option[Long]
  def language: Option[LanguageTag]
  def length: Int
  def mediaType: Option[MediaType]
  def cookies: Map[String, NewCookie]
  def entityTag: Option[EntityTag]
  def lastModified: Option[Long]
  def location: Option[URI]

  def hasEntity: Boolean
  def entity: Option[Any]
  def entityType: Option[Type]
  def entityAnnotations: Seq[Annotation]

  /** Replaces the entity, written as the type the compiler sees for it. */
  def setEntity[T](entity: T)(using t: TypeToken[T]): Unit = setEntity(entity, t.tpe, entityAnnotations, mediaType.orNull)

  /** Replaces the entity with its type, its annotations and its media type (7.3); a null media type keeps the one the
    * response has.
    */
  def setEntity(entity: Any, tpe: Type, annotations: Seq[Annotation], mediaType: MediaType | Null): Unit

  /** The stream the writer will write to; a filter may wrap it. */
  def entityStream: OutputStream
  def entityStream_=(stream: OutputStream): Unit

/** Before the resource method: before matching with `@PreMatching`, else for the methods it is bound to (7.4). */
trait ContainerRequestFilter:
  def filter(requestContext: ContainerRequestContext): Unit

/** After the resource method, by descending priority (7.4). */
trait ContainerResponseFilter:
  def filter(requestContext: ContainerRequestContext, responseContext: ContainerResponseContext): Unit

/** Registers providers for the resource methods it chooses, once per method at deployment (7.4). */
trait DynamicFeature:
  def configure(resourceInfo: ResourceInfo, context: FeatureContext): Unit
