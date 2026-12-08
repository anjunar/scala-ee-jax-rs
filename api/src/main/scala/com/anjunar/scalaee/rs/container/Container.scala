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

/** On a request filter's class: it reads the request's entity stream, so the body is read whole before it runs (7.4,
  * 8.5). Request filters without it run before the body is read, so that a filter may refuse a request without waiting
  * for its body and an `InputStream` entity still reads as the client sends behind it; such a filter may replace the
  * entity stream but not read it. One filter of a resource method that reads makes the body be read before all of the
  * method's filters, one `@PreMatching` filter before all of those. Since 1.1.
  */
@reflect final class ReadsEntity extends StaticAnnotation

/** The request as a request filter sees it (Spec 6.2). */
trait ContainerRequestContext:
  /** The request's properties, shared with its interceptors. Behind the REST servlet they are the servlet request's
    * attributes, as in a Servlet container (since 1.1).
    */
  def property(name: String): Option[Any]

  /** Setting `null` removes (since 1.1). */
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

  /** The matched resource method; `None` before matching, in a `@PreMatching` filter. A request filter learns through
    * it the method it runs for without a `@Context` member (10.4), for example to choose how a unit of work begins.
    * Since 1.1 (A-RS2).
    */
  def resourceInfo: Option[ResourceInfo] = None

  /** Whether the request has a body: before it is read, whether the request announces one (`Content-Length` above 0 or
    * a chunked transfer).
    */
  def hasEntity: Boolean

  /** The body, a stream over memory (8.5); a filter may replace it for the reader. A request filter reads it only where
    * its class carries [[ReadsEntity]]; any other's read is an `IllegalStateException`.
    */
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

/** The end of a request's response (7.1, stages 9 and 11), for work that spans the request, such as a unit of work
  * that commits before the body is written and closes after it. A provider of it is global, or bound to resource
  * methods by name like a filter (7.4); a response without a resource method gets the global ones. Several run by
  * descending priority, as response filters do. Since 1.1 (A-RS2).
  */
trait RequestCompletion:
  /** After the response filters, before the status and the headers are sent: the last moment the response may change.
    * Called for each response about to be written, with an entity or without, a `HEAD`'s too. An exception is answered
    * as one of the resource method (7.6): its response passes the response filters and this stage again, and an
    * exception then is a 500 without an entity.
    */
  def beforeWrite(requestContext: ContainerRequestContext, responseContext: ContainerResponseContext): Unit = ()

  /** After the response was sent, or ended where writing it failed or the client went away (stage 11): once per
    * request, with the exception that no mapper answered or that ended the response, or `None`. An exception goes to
    * the floor's report, and the others still run.
    */
  def afterCompletion(requestContext: ContainerRequestContext, failure: Option[Throwable]): Unit = ()

/** Registers providers for the resource methods it chooses, once per method at deployment (7.4). */
trait DynamicFeature:
  def configure(resourceInfo: ResourceInfo, context: FeatureContext): Unit
