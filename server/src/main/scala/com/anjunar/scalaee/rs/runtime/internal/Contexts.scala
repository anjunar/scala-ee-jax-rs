package com.anjunar.scalaee.rs.runtime.internal

import java.io.{InputStream, OutputStream}
import java.net.URI

import scala.util.Try

import com.anjunar.scalaee.reflection.{Annotation, Type}
import com.anjunar.scalaee.rs.container.{ContainerRequestContext, ContainerResponseContext, ResourceInfo}
import com.anjunar.scalaee.rs.core.*
import com.anjunar.scalaee.rs.ext.{ExceptionMapper, MessageBodyReader, MessageBodyWriter, Providers}

// What filters see of a request and of its response (docs/ARCHITECTURE.md 7.4; Spec 6.2), and the `Providers` context
// type (10.3): views of the call, made when a request has a filter or a parameter that asks for one.

/** The response on its way out, from stage 8 to stage 10 (7.1): what a response filter sees, its entity still an
  * object, written after the filters. Header names compare without case.
  */
final class Outgoing(var status: Int, val headers: MultivaluedMap[String, String]) extends ContainerResponseContext:
  private var reason: String | Null           = null
  private var value: Any                      = null
  private var valueType: Type | Null          = null
  private var valueAnnotations: Seq[Annotation] = Nil
  private var target: ResponseOutput | Null   = null
  private var stream: OutputStream | Null     = null

  /** The call that writes the response, whose buffer and floor the body goes to (8.5). */
  var owner: Call | Null = null

  /** The entity with the type it is written as and its annotations; null for none. */
  def set(entity: Any, tpe: Type | Null, annotations: Seq[Annotation]): this.type =
    value = entity
    valueType = tpe
    valueAnnotations = annotations
    this

  def entityValue: Any           = value
  def declaredType: Type | Null  = valueType
  def statusInfo: Response.StatusType =
    Response.Status.fromStatusCode(status) match
      case Some(s) if reason == null || reason == s.reasonPhrase => s
      case _                                                    => Response.StatusType.of(status, if reason == null then "" else reason.nn)

  def statusInfo_=(info: Response.StatusType): Unit =
    status = info.statusCode
    reason = info.reasonPhrase

  def getHeaderString(name: String): Option[String] = headers.get(name).map(_.mkString(","))

  private def header(name: String): Option[String] = headers.getFirst(name)

  def allowedMethods: Set[String] =
    headers.get("allow").fold(Set.empty)(_.flatMap(_.split(',')).map(_.trim.toUpperCase).filter(_.nonEmpty).toSet)

  def date: Option[Long]            = header("date").flatMap(HttpDate.parse)
  def language: Option[LanguageTag] = header("content-language").flatMap(t => Try(LanguageTag.parse(t)).toOption)
  def length: Int                   = header("content-length").flatMap(_.trim.toIntOption).getOrElse(-1)
  def mediaType: Option[MediaType]  = header("content-type").flatMap(t => Try(MediaType.parse(t)).toOption)

  def cookies: Map[String, NewCookie] =
    headers.get("set-cookie").fold(Map.empty)(_.flatMap(c => Try(NewCookie.parse(c)).toOption).map(c => c.name -> c).toMap)

  def entityTag: Option[EntityTag] = header("etag").flatMap(t => Try(EntityTag.parse(t)).toOption)
  def lastModified: Option[Long]   = header("last-modified").flatMap(HttpDate.parse)
  def location: Option[URI]        = header("location").flatMap(l => Try(new URI(l)).toOption)

  def hasEntity: Boolean                = value != null
  def entity: Option[Any]               = Option(value)
  def entityType: Option[Type]          = if value == null then None else Option(valueType)
  def entityAnnotations: Seq[Annotation] = valueAnnotations

  def setEntity(entity: Any, tpe: Type, annotations: Seq[Annotation], mediaType: MediaType | Null): Unit =
    set(entity, tpe, annotations)
    if mediaType != null then headers.putSingle("Content-Type", mediaType.render)

  private var chosenText: String | Null = null
  private var chosenMedia: MediaType    = MediaType.WILDCARD_TYPE

  /** The type the runtime chose for the entity (3.8), with the text it is sent as. */
  def choose(mediaType: MediaType, text: String): Unit =
    chosenMedia = mediaType
    chosenText = text
    headers.putSingle("Content-Type", text)

  /** The type the entity is written in: `Content-Type` as the response filters left it; application/octet-stream where
    * it has none or one that does not parse.
    */
  def chosenType: MediaType =
    headers.getFirst("content-type") match
      case Some(t) if t == chosenText => chosenMedia
      case Some(t)                    => Try(MediaType.parse(t)).getOrElse(MediaType.APPLICATION_OCTET_STREAM_TYPE)
      case None                       => MediaType.APPLICATION_OCTET_STREAM_TYPE

  /** The stream the body is written to, made when first asked for: in memory up to the deployment's threshold, then
    * through the floor (8.5).
    */
  def body: ResponseOutput =
    if target == null then target = new ResponseOutput(this)
    target.nn

  def entityStream: OutputStream =
    if stream == null then stream = body
    stream.nn

  def entityStream_=(s: OutputStream): Unit = stream = s

  /** The headers as the floor is given them, names in lower case. */
  def pairs: Seq[(String, String)] = headers.pairs.map((n, v) => n.toLowerCase -> v)

object Outgoing:
  def apply(status: Int): Outgoing = new Outgoing(status, MultivaluedMap.headers())

  /** A response a program built, as it was built: its status, its headers and its entity with its type. */
  def of(r: Response, annotations: Seq[Annotation]): Outgoing =
    val o = new Outgoing(r.status, MultivaluedMap.headers(r.headers))
    if r.statusInfo.reasonPhrase.nonEmpty then o.statusInfo = r.statusInfo
    r.entity match
      case Some(e) => o.set(e, r.entityType.orNull, if r.entityAnnotations.nonEmpty then r.entityAnnotations else annotations)
      case None    =>
    o

/** The request as a request filter sees it (Spec 6.2): a view of the call. Before matching it may change the method and
  * the URI; while the response filters run it may not answer instead.
  */
final class RequestContext(call: Call) extends ContainerRequestContext:
  /** Set while the pre-matching filters run. */
  var preMatching: Boolean = false

  /** Set while the response filters run. */
  var responding: Boolean = false

  /** The response a filter answered with (`abortWith`). */
  var aborted: Response | Null = null

  /** The request filter that runs, for the message of a read it may not make (A-RS1). */
  var filter: AnyRef | Null = null

  private def beforeMatching(what: String): Unit =
    if !preMatching then throw new IllegalStateException(s"$what is only possible in a @PreMatching request filter")

  def property(name: String): Option[Any] = call.properties.get(name)

  /** Setting `null` removes, as the Spec says (since 1.1, F-ORS-1). */
  def setProperty(name: String, value: Any): Unit =
    if value == null then call.properties -= name else call.properties(name) = value
  def removeProperty(name: String): Unit          = call.properties.remove(name)
  def propertyNames: Seq[String]                  = call.properties.keys.toSeq

  def uriInfo: UriInfo = call.uriInfo

  def setRequestUri(requestUri: URI): Unit =
    beforeMatching("setRequestUri")
    call.setRequestUri(call.baseUri, requestUri)

  def setRequestUri(baseUri: URI, requestUri: URI): Unit =
    beforeMatching("setRequestUri")
    call.setRequestUri(baseUri, requestUri)

  def request: Request = call.request

  def method: String = call.method

  def method_=(method: String): Unit =
    beforeMatching("Setting the method")
    call.method = method

  def headers: MultivaluedMap[String, String] = call.requestHeaders

  def getHeaderString(name: String): Option[String] = call.httpHeaders.getHeaderString(name)

  def date: Option[Long]                    = call.httpHeaders.date
  def language: Option[LanguageTag]         = call.httpHeaders.language
  def length: Int                           = call.httpHeaders.length
  def mediaType: Option[MediaType]          = call.httpHeaders.mediaType
  def acceptableMediaTypes: Seq[MediaType]  = call.httpHeaders.acceptableMediaTypes
  def acceptableLanguages: Seq[LanguageTag] = call.httpHeaders.acceptableLanguages
  def cookies: Map[String, Cookie]          = call.cookies

  def hasEntity: Boolean = call.hasEntity

  override def resourceInfo: Option[ResourceInfo] =
    val p = call.plan
    if p == null then None else Some(p.info)

  /** A request filter reads the body only where its class carries `@ReadsEntity`, or where a filter before it set a
    * stream of its own; any other read would come before the body is read (7.4, A-RS1).
    */
  def entityStream: InputStream =
    if call.filtering && !call.entityAvailable then
      val who = if filter == null then "a request filter" else filter.nn.getClass.getSimpleName.stripSuffix("$")
      throw new IllegalStateException(s"$who reads the request's entity, and its class carries no @ReadsEntity: the body is not read before it (7.4)")
    call.entityStream

  def entityStream_=(stream: InputStream): Unit = call.entityStream = stream

  def securityContext: SecurityContext                 = call.securityContext
  def securityContext_=(context: SecurityContext): Unit = call.securityContext = context

  def abortWith(response: Response): Unit =
    if responding then throw new IllegalStateException("abortWith is not possible in a response filter")
    aborted = response

/** The application's providers for a provider that looks one up (10.3): read-only. */
final class ProvidersView(providers: ServerProviders) extends Providers:
  def getMessageBodyReader(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Option[MessageBodyReader[?]] =
    Option(providers.entities.reader(tpe, annotations, mediaType))

  def getMessageBodyWriter(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Option[MessageBodyWriter[?]] =
    Option(providers.entities.writer(tpe, annotations, mediaType))

  def getExceptionMapper(exceptionClass: Class[?]): Option[ExceptionMapper[?]] =
    providers.mappers.find(_.exceptionClass.isAssignableFrom(exceptionClass))
