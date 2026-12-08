package com.anjunar.scalaee.rs.core

import java.net.URI

import scala.collection.mutable
import scala.util.Try

import com.anjunar.scalaee.reflection.{Annotation, Type, TypeToken}
import com.anjunar.scalaee.reflection.annotation.unreflected

/** How a response that a client received reads its entity: through the client's reader interceptors and readers, with
  * the call's properties (11.4, stage 6; 11.6). Given to the response by the client that made the call.
  */
trait EntityReading:
  def read(response: Response, tpe: Type, annotations: Seq[Annotation]): Any

/** A response (7.5, 10.3), immutable once built.
  *
  * On the server it is what a resource method, a filter's `abortWith` or an exception mapper answers with: a status,
  * headers, and an entity with the type it is written as (7.3), which `Response.ok(posts)` takes from the compiler. On
  * the client it is what a call received: its body in memory, so that `readEntity` can read it more than once, as
  * `Json` or as `T` (11.6). Header names are in lower case.
  */
@unreflected final class Response private[rs] (
    val status: Int,
    reason: String | Null,
    val headers: Vector[(String, String)],
    value: Any,
    valueType: Type | Null,
    /** The annotations the entity is written with, as an exception mapper or a builder gave them. */
    val entityAnnotations: Seq[Annotation],
    /** The body as a client received it; null for a response made by a program. */
    private[rs] val bytes: Array[Byte] | Null,
    reading: EntityReading | Null,
    /** Whether `location` was given a relative URI, which the server resolves against the base URI when it sends the
      * response (Jakarta's `ResponseBuilder.location`); a `Location` set as a header is sent as it is.
      */
    private[rs] val relativeLocation: Boolean = false,
    /** The body as a client receives it, where the call asked for an `InputStream` and the engine streams (11.4,
      * A-RS3): read once, as it arrives; null otherwise.
      */
    private[rs] val stream: java.io.InputStream | Null = null
):
  /** The status with its reason phrase: Jakarta's, or the one the response was given. */
  def statusInfo: Response.StatusType =
    Response.Status.fromStatusCode(status) match
      case Some(s) if reason == null || reason == s.reasonPhrase => s
      case _                                                    => Response.StatusType.of(status, if reason == null then "" else reason.nn)

  def reasonPhrase: String = statusInfo.reasonPhrase

  /** The entity a program gave the response; none for a response a client received, whose entity `readEntity` reads. */
  def entity: Option[Any] = Option(value)

  /** The type the entity is written as. */
  def entityType: Option[Type] = if value == null then None else Option(valueType)

  /** Whether there is an entity: one a program gave, or a body a client received. */
  def hasEntity: Boolean = value != null || (bytes != null && bytes.nn.length > 0) || stream != null

  /** The body a client received, read as `T` through the client's readers; again as often as asked (11.6). */
  def readEntity[T](using t: TypeToken[T]): T = readEntity(t.tpe, Nil).asInstanceOf[T]

  def readEntity[T](annotations: Seq[Annotation])(using t: TypeToken[T]): T = readEntity(t.tpe, annotations).asInstanceOf[T]

  def readEntity(tpe: Type, annotations: Seq[Annotation] = Nil): Any =
    val r = reading
    if r == null then throw new IllegalStateException("only a response that a client received is read: a response a program builds has its entity in `entity`")
    r.read(this, tpe, annotations)

  /** The first value of a header. */
  def header(name: String): Option[String] = headers.collectFirst { case (n, v) if n.equalsIgnoreCase(name) => v }

  /** The links of its `Link` headers (RFC 8288); a value that does not parse is left out. Since 1.1 (A-RS3). */
  def links: Seq[Link] = headerValues("link").flatMap(v => Try(Link.parseAll(v)).getOrElse(Nil))

  /** The first link whose relation types include `rel`. Since 1.1 (A-RS3). */
  def link(rel: String): Option[Link] = links.find(_.rels.exists(_.equalsIgnoreCase(rel)))

  /** Every value of a header. */
  def headerValues(name: String): Seq[String] = headers.collect { case (n, v) if n.equalsIgnoreCase(name) => v }

  /** A header's values joined by `,`; `None` where the response does not have it. */
  def getHeaderString(name: String): Option[String] =
    headerValues(name) match
      case Seq()  => None
      case Seq(v) => Some(v)
      case vs     => Some(vs.mkString(","))

  /** The headers as a map whose names compare without case. */
  def stringHeaders: MultivaluedMap[String, String] = MultivaluedMap.headers(headers)

  def mediaType: Option[MediaType]  = header("content-type").flatMap(t => Try(MediaType.parse(t)).toOption)
  def language: Option[LanguageTag] = header("content-language").flatMap(t => Try(LanguageTag.parse(t)).toOption)

  /** `Content-Length`, -1 where the response does not give it. */
  def length: Int = header("content-length").flatMap(_.trim.toIntOption).getOrElse(-1)

  def allowedMethods: Set[String] = headerValues("allow").flatMap(_.split(',')).map(_.trim.toUpperCase).filter(_.nonEmpty).toSet

  def cookies: Map[String, NewCookie] = headerValues("set-cookie").flatMap(c => Try(NewCookie.parse(c)).toOption).map(c => c.name -> c).toMap

  def entityTag: Option[EntityTag] = header("etag").flatMap(t => Try(EntityTag.parse(t)).toOption)

  /** `Date`, in epoch milliseconds. */
  def date: Option[Long] = header("date").flatMap(HttpDate.parse)

  /** `Last-Modified`, in epoch milliseconds. */
  def lastModified: Option[Long] = header("last-modified").flatMap(HttpDate.parse)

  def location: Option[URI] = header("location").flatMap(l => Try(new URI(l)).toOption)

  override def toString: String = s"Response($status${mediaType.fold("")(t => ", " + t.render)})"

object Response:
  /** A status code with its reason phrase. */
  @unreflected trait StatusType:
    def statusCode: Int
    def reasonPhrase: String
    def family: Status.Family = Status.Family.familyOf(statusCode)

  object StatusType:
    def of(code: Int, reason: String): StatusType = new StatusType:
      val statusCode: Int           = code
      val reasonPhrase: String      = reason
      override def toString: String = s"$code $reason"

  /** Jakarta REST's status codes (RFC 9110 15). */
  @unreflected enum Status(val statusCode: Int, val reasonPhrase: String) extends StatusType:
    case OK                              extends Status(200, "OK")
    case CREATED                         extends Status(201, "Created")
    case ACCEPTED                        extends Status(202, "Accepted")
    case NO_CONTENT                      extends Status(204, "No Content")
    case RESET_CONTENT                   extends Status(205, "Reset Content")
    case PARTIAL_CONTENT                 extends Status(206, "Partial Content")
    case MULTIPLE_CHOICES                extends Status(300, "Multiple Choices")
    case MOVED_PERMANENTLY               extends Status(301, "Moved Permanently")
    case FOUND                           extends Status(302, "Found")
    case SEE_OTHER                       extends Status(303, "See Other")
    case NOT_MODIFIED                    extends Status(304, "Not Modified")
    case USE_PROXY                       extends Status(305, "Use Proxy")
    case TEMPORARY_REDIRECT              extends Status(307, "Temporary Redirect")
    case PERMANENT_REDIRECT              extends Status(308, "Permanent Redirect")
    case BAD_REQUEST                     extends Status(400, "Bad Request")
    case UNAUTHORIZED                    extends Status(401, "Unauthorized")
    case PAYMENT_REQUIRED                extends Status(402, "Payment Required")
    case FORBIDDEN                       extends Status(403, "Forbidden")
    case NOT_FOUND                       extends Status(404, "Not Found")
    case METHOD_NOT_ALLOWED              extends Status(405, "Method Not Allowed")
    case NOT_ACCEPTABLE                  extends Status(406, "Not Acceptable")
    case PROXY_AUTHENTICATION_REQUIRED   extends Status(407, "Proxy Authentication Required")
    case REQUEST_TIMEOUT                 extends Status(408, "Request Timeout")
    case CONFLICT                        extends Status(409, "Conflict")
    case GONE                            extends Status(410, "Gone")
    case LENGTH_REQUIRED                 extends Status(411, "Length Required")
    case PRECONDITION_FAILED             extends Status(412, "Precondition Failed")
    case REQUEST_ENTITY_TOO_LARGE        extends Status(413, "Request Entity Too Large")
    case REQUEST_URI_TOO_LONG            extends Status(414, "Request-URI Too Long")
    case UNSUPPORTED_MEDIA_TYPE          extends Status(415, "Unsupported Media Type")
    case REQUESTED_RANGE_NOT_SATISFIABLE extends Status(416, "Requested Range Not Satisfiable")
    case EXPECTATION_FAILED              extends Status(417, "Expectation Failed")
    case PRECONDITION_REQUIRED           extends Status(428, "Precondition Required")
    case TOO_MANY_REQUESTS               extends Status(429, "Too Many Requests")
    case REQUEST_HEADER_FIELDS_TOO_LARGE extends Status(431, "Request Header Fields Too Large")
    case UNAVAILABLE_FOR_LEGAL_REASONS   extends Status(451, "Unavailable For Legal Reasons")
    case INTERNAL_SERVER_ERROR           extends Status(500, "Internal Server Error")
    case NOT_IMPLEMENTED                 extends Status(501, "Not Implemented")
    case BAD_GATEWAY                     extends Status(502, "Bad Gateway")
    case SERVICE_UNAVAILABLE             extends Status(503, "Service Unavailable")
    case GATEWAY_TIMEOUT                 extends Status(504, "Gateway Timeout")
    case HTTP_VERSION_NOT_SUPPORTED      extends Status(505, "HTTP Version Not Supported")
    case NETWORK_AUTHENTICATION_REQUIRED extends Status(511, "Network Authentication Required")

    override def toString: String = s"$statusCode $reasonPhrase"

  object Status:
    @unreflected enum Family:
      case INFORMATIONAL, SUCCESSFUL, REDIRECTION, CLIENT_ERROR, SERVER_ERROR, OTHER

    object Family:
      def familyOf(statusCode: Int): Family = statusCode / 100 match
        case 1 => INFORMATIONAL
        case 2 => SUCCESSFUL
        case 3 => REDIRECTION
        case 4 => CLIENT_ERROR
        case 5 => SERVER_ERROR
        case _ => OTHER

    private lazy val byCode: Map[Int, Status] = values.map(s => s.statusCode -> s).toMap

    def fromStatusCode(statusCode: Int): Option[Status] = byCode.get(statusCode)

  /** Builds a response, as Jakarta's does. `type` is a keyword of Scala, so the content type is set by `mediaType`. */
  @unreflected final class ResponseBuilder private[Response] ():
    private var code: Int                    = 200
    private var reason: String | Null        = null
    private val heads                        = mutable.ArrayBuffer.empty[(String, String)]
    private var value: Any                   = null
    private var valueType: Type | Null       = null
    private var annotations: Seq[Annotation] = Nil
    private[Response] var relative: Boolean  = false

    def build(): Response = new Response(code, reason, heads.toVector, value, valueType, annotations, null, null, relative)

    override def clone(): ResponseBuilder =
      val b = new ResponseBuilder
      b.code = code
      b.reason = reason
      b.heads ++= heads
      b.value = value
      b.valueType = valueType
      b.annotations = annotations
      b.relative = relative
      b

    def status(statusCode: Int): ResponseBuilder =
      if statusCode < 100 || statusCode > 599 then throw new IllegalArgumentException(s"$statusCode is not a status")
      code = statusCode
      reason = null
      this

    def status(statusCode: Int, reasonPhrase: String): ResponseBuilder =
      status(statusCode)
      reason = reasonPhrase
      this

    def status(status: StatusType): ResponseBuilder = this.status(status.statusCode, status.reasonPhrase)

    /** The entity, written as the type the compiler sees for it; a [[GenericEntity]] as its own type; null for none. */
    def entity[T](entity: T)(using t: TypeToken[T]): ResponseBuilder = this.entity(entity, t.tpe, Nil)

    def entity[T](entity: T, annotations: Seq[Annotation])(using t: TypeToken[T]): ResponseBuilder = this.entity(entity, t.tpe, annotations)

    /** The entity with the type it is written as. */
    def entity(entity: Any, tpe: Type, annotations: Seq[Annotation]): ResponseBuilder =
      entity match
        case null =>
          value = null
          valueType = null
        case g: GenericEntity[?] =>
          value = g.entity
          valueType = g.tpe
        case other =>
          value = other
          valueType = tpe
      this.annotations = annotations
      this

    /** Adds a header's value; null removes every value it has. A value is rendered as a header writes it. */
    def header(name: String, value: Any): ResponseBuilder =
      if value == null then remove(name)
      else heads += name.toLowerCase -> Response.render(value)
      this

    /** Adds a `Link` header for each link (RFC 8288). Since 1.1 (A-RS3). */
    def links(links: Link*): ResponseBuilder =
      links.foreach(l => heads += "link" -> l.render)
      this

    /** Adds a `Link` header to `uri` with the relation type `rel`. Since 1.1 (A-RS3). */
    def link(uri: String, rel: String): ResponseBuilder = links(Link.of(uri, rel))

    /** Replaces every header; null removes them all. */
    def replaceAll(headers: MultivaluedMap[String, String] | Null): ResponseBuilder =
      heads.clear()
      relative = false
      if headers != null then heads ++= headers.nn.pairs.map((n, v) => n.toLowerCase -> v)
      this

    def allow(methods: String*): ResponseBuilder = single("allow", if methods.isEmpty then null else methods.mkString(","))

    def cacheControl(control: CacheControl | Null): ResponseBuilder = single("cache-control", control)

    def encoding(encoding: String | Null): ResponseBuilder = single("content-encoding", encoding)

    def language(language: LanguageTag | String | Null): ResponseBuilder = single("content-language", language)

    /** `Content-Type`: Jakarta's `type`. */
    def mediaType(mediaType: MediaType | String | Null): ResponseBuilder = single("content-type", mediaType)

    def variant(variant: Variant | Null): ResponseBuilder =
      if variant == null then
        mediaType(null)
        language(null)
        encoding(null)
      else
        val v = variant.nn
        mediaType(v.mediaType.orNull)
        language(v.language.orNull)
        encoding(v.encoding.orNull)

    def contentLocation(location: URI | Null): ResponseBuilder = single("content-location", location)

    /** Adds `Set-Cookie` headers. */
    def cookie(cookies: NewCookie*): ResponseBuilder =
      cookies.foreach(c => heads += "set-cookie" -> c.render)
      this

    /** `Expires`, in epoch milliseconds. */
    def expires(millis: Long): ResponseBuilder = single("expires", HttpDate.format(millis))

    /** `Last-Modified`, in epoch milliseconds. */
    def lastModified(millis: Long): ResponseBuilder = single("last-modified", HttpDate.format(millis))

    /** `Location`; a relative URI is resolved against the application's base URI when the response is sent. */
    def location(location: URI | Null): ResponseBuilder =
      relative = location != null && !location.nn.isAbsolute
      single("location", location)

    def tag(tag: EntityTag | String | Null): ResponseBuilder =
      tag match
        case s: String => single("etag", EntityTag(s))
        case other     => single("etag", other)

    /** `Vary`, from what the variants differ in: `Accept`, `Accept-Language`, `Accept-Encoding`. */
    def variants(variants: Seq[Variant]): ResponseBuilder = single("vary", Response.vary(variants))

    private def remove(name: String): Unit =
      val kept = heads.filterNot(_._1.equalsIgnoreCase(name))
      heads.clear()
      heads ++= kept

    private def single(name: String, value: Any): ResponseBuilder =
      remove(name)
      if value != null then heads += name -> Response.render(value)
      this

  def status(statusCode: Int): ResponseBuilder                       = new ResponseBuilder().status(statusCode)
  def status(statusCode: Int, reasonPhrase: String): ResponseBuilder = new ResponseBuilder().status(statusCode, reasonPhrase)
  def status(status: StatusType): ResponseBuilder                    = new ResponseBuilder().status(status)

  def ok(): ResponseBuilder = status(200)

  def ok[T](entity: T)(using TypeToken[T]): ResponseBuilder = status(200).entity(entity)

  def ok[T](entity: T, mediaType: MediaType | String)(using TypeToken[T]): ResponseBuilder = status(200).entity(entity).mediaType(mediaType)

  def ok[T](entity: T, variant: Variant)(using TypeToken[T]): ResponseBuilder = status(200).entity(entity).variant(variant)

  def serverError(): ResponseBuilder = status(500)

  /** 201 with `Location`. */
  def created(location: URI): ResponseBuilder = status(201).location(location)

  def accepted(): ResponseBuilder = status(202)

  def accepted[T](entity: T)(using TypeToken[T]): ResponseBuilder = status(202).entity(entity)

  def noContent(): ResponseBuilder = status(204)

  def notModified(): ResponseBuilder = status(304)

  def notModified(tag: EntityTag | String): ResponseBuilder = status(304).tag(tag)

  def seeOther(location: URI): ResponseBuilder = status(303).location(location)

  def temporaryRedirect(location: URI): ResponseBuilder = status(307).location(location)

  /** 406 with `Vary` from the variants. */
  def notAcceptable(variants: Seq[Variant]): ResponseBuilder = status(406).variants(variants)

  /** A builder with the status, the headers and the entity of a response. */
  def fromResponse(response: Response): ResponseBuilder =
    val b = new ResponseBuilder().status(response.status)
    response.headers.foreach((n, v) => b.header(n, v))
    response.entity.foreach(e => b.entity(e, response.entityType.orNull, response.entityAnnotations))
    b.relative = response.relativeLocation
    b

  /** A response a client received: its body in memory, read through the client's readers (11.6). */
  private[rs] def received(status: Int, headers: Vector[(String, String)], body: Array[Byte], reading: EntityReading): Response =
    new Response(status, null, headers, null, null, Nil, body, reading)

  /** A response a client receives as a stream (A-RS3): its body read once, as it arrives. */
  private[rs] def receivedStream(status: Int, headers: Vector[(String, String)], body: java.io.InputStream, reading: EntityReading): Response =
    new Response(status, null, headers, null, null, Nil, null, reading, false, body)

  private[rs] def vary(variants: Seq[Variant]): String | Null =
    val names = Seq(
      variants.exists(_.mediaType.isDefined) -> "Accept",
      variants.exists(_.language.isDefined)  -> "Accept-Language",
      variants.exists(_.encoding.isDefined)  -> "Accept-Encoding"
    ).collect { case (true, n) => n }
    if names.isEmpty then null else names.mkString(", ")

  /** A header's value as a header writes it. */
  private[rs] def render(value: Any): String = value match
    case m: MediaType    => m.render
    case t: EntityTag    => t.render
    case c: CacheControl => c.render
    case c: NewCookie    => c.render
    case l: LanguageTag  => l.tag
    case other           => other.toString
