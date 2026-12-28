package com.anjunar.scalaee.rs.core

import java.net.{URI, URISyntaxException}
import java.nio.charset.StandardCharsets.UTF_8

import scala.collection.mutable

import com.anjunar.scalaee.reflection.{ClassDescriptor, Method}
import com.anjunar.scalaee.reflection.annotation.unreflected
import com.anjunar.scalaee.rs.Path

/** A URI that could not be built: a template without a value, or a result that is not a URI. */
final class UriBuilderException(message: String, cause: Throwable | Null = null) extends RuntimeException(message, cause)

/** Builds URIs from templates (Spec 5.2.1, 10.3): Jakarta's class, its members by its names, mutable as Jakarta's is;
  * `clone()` copies. A resource class and a method are given as Reflection describes them (10.1).
  *
  * Literal text is encoded where it has a character its component does not allow, and keeps its percent-escapes and
  * its templates. A template's value is encoded whole, `%` included, by `build` and `buildFromMap`, and keeps its
  * percent-escapes with `buildFromEncoded`. A `/` in a value for the path is encoded by `build`, `buildFromMap` and
  * `resolveTemplate`, as Jakarta has them by default; it stays a `/` when `encodeSlashInPath` is false and with the
  * `FromEncoded` methods.
  * Values are bound by the order in which their templates first appear.
  */
@unreflected final class UriBuilder private ():
  private var scheme: String | Null   = null
  private var ssp: String | Null      = null
  private var userInfo: String | Null = null
  private var host: String | Null     = null
  private var port: Int               = -1
  private var path: String            = ""
  private var query: String | Null    = null
  private var fragment: String | Null = null

  override def clone(): UriBuilder =
    val b = new UriBuilder
    b.scheme = scheme
    b.ssp = ssp
    b.userInfo = userInfo
    b.host = host
    b.port = port
    b.path = path
    b.query = query
    b.fragment = fragment
    b

  /** Copies the components the URI has. */
  def uri(uri: URI): UriBuilder =
    if uri.getScheme != null then scheme = uri.getScheme
    if uri.isOpaque then
      ssp = uri.getRawSchemeSpecificPart
      return this
    if uri.getRawUserInfo != null then userInfo = uri.getRawUserInfo
    if uri.getHost != null then host = uri.getHost
    if uri.getPort >= 0 then port = uri.getPort
    if uri.getRawPath != null && uri.getRawPath.nonEmpty then path = uri.getRawPath
    if uri.getRawQuery != null then query = uri.getRawQuery
    if uri.getRawFragment != null then fragment = uri.getRawFragment
    this

  /** A URI or a template of one: `http://{host}/items/{id}?q={q}`. */
  def uri(template: String): UriBuilder =
    val (withoutFragment, frag) = template.indexOf('#') match
      case -1 => (template, null)
      case i  => (template.substring(0, i), template.substring(i + 1))
    val (withoutQuery, q) = UriBuilder.outsideTemplates(withoutFragment, '?') match
      case -1 => (withoutFragment, null)
      case i  => (withoutFragment.substring(0, i), withoutFragment.substring(i + 1))
    var rest = withoutQuery
    val colon = UriBuilder.outsideTemplates(rest, ':')
    val slash = UriBuilder.outsideTemplates(rest, '/')
    if colon > 0 && (slash < 0 || colon < slash) && rest.substring(0, colon).forall(c => c.isLetterOrDigit || "+-.".indexOf(c.toInt) >= 0) then
      scheme = rest.substring(0, colon)
      rest = rest.substring(colon + 1)
      if !rest.startsWith("/") then
        ssp = rest
        return this
    if rest.startsWith("//") then
      val end       = UriBuilder.outsideTemplates(rest.substring(2), '/') match
        case -1 => rest.length
        case i  => i + 2
      var authority = rest.substring(2, end)
      rest = rest.substring(end)
      authority.lastIndexOf('@') match
        case -1 =>
        case i =>
          userInfo = authority.substring(0, i)
          authority = authority.substring(i + 1)
      val portAt = authority.lastIndexOf(':')
      if portAt > 0 && !authority.substring(portAt).contains('}') && authority.substring(portAt + 1).forall(_.isDigit) && portAt < authority.length - 1 then
        port = authority.substring(portAt + 1).toInt
        authority = authority.substring(0, portAt)
      host = if authority.isEmpty then null else authority
    path = UriBuilder.encodeLiteral(rest, UriBuilder.PathChars)
    if q != null then query = UriBuilder.encodeLiteral(q, UriBuilder.QueryChars)
    if frag != null then fragment = UriBuilder.encodeLiteral(frag, UriBuilder.QueryChars)
    this

  def scheme(scheme: String | Null): UriBuilder =
    this.scheme = scheme
    this

  def schemeSpecificPart(ssp: String): UriBuilder =
    this.ssp = ssp
    this

  def userInfo(userInfo: String | Null): UriBuilder =
    this.userInfo = if userInfo == null then null else UriBuilder.encodeLiteral(userInfo.nn, UriBuilder.UserInfoChars)
    this

  def host(host: String | Null): UriBuilder =
    if host != null && host.nn.isEmpty then throw new IllegalArgumentException("a host is not empty")
    this.host = host
    this

  /** -1 for none. */
  def port(port: Int): UriBuilder =
    if port < -1 then throw new IllegalArgumentException(s"$port is not a port")
    this.port = port
    this

  /** Replaces the path, its matrix parameters included; null removes it. */
  def replacePath(path: String | Null): UriBuilder =
    this.path = if path == null then "" else UriBuilder.encodeLiteral(path.nn, UriBuilder.PathChars)
    this

  /** Appends to the path, with one `/` between. */
  def path(path: String): UriBuilder =
    this.path = UriBuilder.joinPaths(this.path, UriBuilder.encodeLiteral(path, UriBuilder.PathChars))
    this

  /** Appends the `@Path` of a resource class. */
  def path(resource: ClassDescriptor[?]): UriBuilder =
    val declared = resource.annotation[Path].map(_.value)
    val definition = com.anjunar.scalaee.rs.model.ContractSource.forClass(resource).headOption.map(_.basePath)
    path(declared.orElse(definition).getOrElse(throw new IllegalArgumentException(s"${resource.name} carries no @Path or contract definition")))

  /** Appends the `@Path` of the class's one method of this name that has one. */
  def path(resource: ClassDescriptor[?], method: String): UriBuilder =
    val definitions = com.anjunar.scalaee.rs.model.ContractSource.forClass(resource)
    resource.methods.filter(m => m.name == method && (m.annotation[Path].isDefined || com.anjunar.scalaee.rs.model.ContractSource.forMethod(m, definitions).nonEmpty)) match
      case Seq(m) => path(m)
      case Seq()  => throw new IllegalArgumentException(s"${resource.name} has no method '$method' with @Path")
      case _      => throw new IllegalArgumentException(s"${resource.name} has more than one method '$method' with @Path")

  /** Appends a method's `@Path`. */
  def path(method: Method[?]): UriBuilder =
    val definition = com.anjunar.scalaee.rs.model.ContractSource.forMethod(method, com.anjunar.scalaee.rs.model.ContractSource.forClass(method.declaringClass)).headOption.map(_._2.path)
    path(method.annotation[Path].map(_.value).orElse(definition).getOrElse(throw new IllegalArgumentException(s"${method.name} carries no @Path or route definition")))

  /** Appends path segments, each encoded whole: a `/` in one is `%2F`. */
  def segment(segments: String*): UriBuilder =
    for s <- segments do path = UriBuilder.joinPaths(path, UriBuilder.encodeLiteral(s, UriBuilder.SegmentChars))
    this

  /** Replaces the matrix parameters of the path's last segment. */
  def replaceMatrix(matrix: String | Null): UriBuilder =
    val (head, _) = lastSegmentMatrix
    path = if matrix == null || matrix.nn.isEmpty then head else head + ";" + UriBuilder.encodeLiteral(matrix.nn.stripPrefix(";"), UriBuilder.PathChars)
    this

  /** Adds a matrix parameter to the path's last segment, once per value. */
  def matrixParam(name: String, values: Any*): UriBuilder =
    for v <- values do path += ";" + UriBuilder.encodeLiteral(name, UriBuilder.MatrixChars) + "=" + UriBuilder.encodeLiteral(String.valueOf(v), UriBuilder.MatrixChars)
    this

  /** Replaces a matrix parameter of the last segment; without values it is removed. */
  def replaceMatrixParam(name: String, values: Any*): UriBuilder =
    val (head, params) = lastSegmentMatrix
    val encoded        = UriBuilder.encodeLiteral(name, UriBuilder.MatrixChars)
    val kept           = params.filterNot(p => p.takeWhile(_ != '=') == encoded)
    path = head + kept.map(";" + _).mkString
    matrixParam(name, values*)

  private def lastSegmentMatrix: (String, Seq[String]) =
    val slash = path.lastIndexOf('/')
    val semi  = path.indexOf(';', slash + 1)
    if semi < 0 then (path, Nil) else (path.substring(0, semi), path.substring(semi + 1).split(';').toSeq.filter(_.nonEmpty))

  /** Replaces the query; null removes it. */
  def replaceQuery(query: String | Null): UriBuilder =
    this.query = if query == null then null else UriBuilder.encodeLiteral(query.nn, UriBuilder.QueryChars)
    this

  /** Adds a query parameter, once per value. */
  def queryParam(name: String, values: Any*): UriBuilder =
    for v <- values do
      val pair = UriBuilder.encodeLiteral(name, UriBuilder.QueryParamChars) + "=" + UriBuilder.encodeLiteral(String.valueOf(v), UriBuilder.QueryParamChars)
      query = if query == null || query.nn.isEmpty then pair else query.nn + "&" + pair
    this

  /** Replaces a query parameter; without values it is removed. */
  def replaceQueryParam(name: String, values: Any*): UriBuilder =
    val encoded = UriBuilder.encodeLiteral(name, UriBuilder.QueryParamChars)
    if query != null then
      val kept = query.nn.split('&').filter(p => p.nonEmpty && p.takeWhile(_ != '=') != encoded)
      query = if kept.isEmpty then null else kept.mkString("&")
    queryParam(name, values*)

  def fragment(fragment: String | Null): UriBuilder =
    this.fragment = if fragment == null then null else UriBuilder.encodeLiteral(fragment.nn, UriBuilder.QueryChars)
    this

  /** Replaces a template's occurrences with a value, encoded. */
  def resolveTemplate(name: String, value: Any): UriBuilder = resolveTemplates(Map(name -> value), encodeSlashInPath = true, encoded = false)

  def resolveTemplate(name: String, value: Any, encodeSlashInPath: Boolean): UriBuilder =
    resolveTemplates(Map(name -> value), encodeSlashInPath, encoded = false)

  /** Replaces a template's occurrences with a value whose percent-escapes are kept. */
  def resolveTemplateFromEncoded(name: String, value: Any): UriBuilder = resolveTemplates(Map(name -> value), encodeSlashInPath = false, encoded = true)

  def resolveTemplates(values: Map[String, Any]): UriBuilder = resolveTemplates(values, encodeSlashInPath = true, encoded = false)

  def resolveTemplates(values: Map[String, Any], encodeSlashInPath: Boolean): UriBuilder = resolveTemplates(values, encodeSlashInPath, encoded = false)

  def resolveTemplatesFromEncoded(values: Map[String, Any]): UriBuilder = resolveTemplates(values, encodeSlashInPath = false, encoded = true)

  private def resolveTemplates(values: Map[String, Any], encodeSlashInPath: Boolean, encoded: Boolean): UriBuilder =
    val known = (n: String) => values.get(n).map(String.valueOf)
    scheme = UriBuilder.substitute(scheme, known, UriBuilder.SchemeChars, encoded)
    userInfo = UriBuilder.substitute(userInfo, known, UriBuilder.UserInfoChars, encoded)
    host = UriBuilder.substitute(host, known, UriBuilder.HostChars, encoded)
    path = UriBuilder.substitute(path, known, if encodeSlashInPath then UriBuilder.SegmentChars else UriBuilder.PathChars, encoded).nn
    query = UriBuilder.substitute(query, known, UriBuilder.QueryParamChars, encoded)
    fragment = UriBuilder.substitute(fragment, known, UriBuilder.QueryChars, encoded)
    this

  /** The URI with the templates' values given by position, in the order the templates first appear. */
  def build(values: Any*): URI = build(values.toSeq, encodeSlashInPath = true)

  def build(values: Seq[Any], encodeSlashInPath: Boolean): URI = byPosition(values, encodeSlashInPath, encoded = false)

  def buildFromEncoded(values: Any*): URI = byPosition(values.toSeq, encodeSlashInPath = false, encoded = true)

  def buildFromMap(values: Map[String, Any]): URI = buildFromMap(values, encodeSlashInPath = true)

  def buildFromMap(values: Map[String, Any], encodeSlashInPath: Boolean): URI = make(values, encodeSlashInPath, encoded = false)

  def buildFromEncodedMap(values: Map[String, Any]): URI = make(values, encodeSlashInPath = false, encoded = true)

  /** The URI as a template, its templates kept. */
  def toTemplate: String = assemble(scheme, userInfo, host, path, query, fragment)

  private def byPosition(values: Seq[Any], encodeSlashInPath: Boolean, encoded: Boolean): URI =
    val names = UriBuilder.templateNames(toTemplate)
    if values.size < names.size then throw new IllegalArgumentException(s"${names.size} templates (${names.mkString(", ")}) and ${values.size} values")
    make(names.zip(values).toMap, encodeSlashInPath, encoded)

  private def make(values: Map[String, Any], encodeSlashInPath: Boolean, encoded: Boolean): URI =
    val b = clone()
    b.resolveTemplates(values.filter(_._2 != null), encodeSlashInPath, encoded)
    val text = b.toTemplate
    val left = UriBuilder.templateNames(text)
    if left.nonEmpty then throw new IllegalArgumentException(s"no value for the template${if left.size > 1 then "s" else ""} ${left.mkString(", ")}")
    try new URI(text)
    catch case e: URISyntaxException => throw new UriBuilderException(s"'$text' is not a URI: ${e.getMessage}", e)

  private def assemble(scheme: String | Null, userInfo: String | Null, host: String | Null, path: String, query: String | Null, fragment: String | Null): String =
    val sb = new StringBuilder
    if scheme != null then sb.append(scheme).append(':')
    if ssp != null && host == null && path.isEmpty then sb.append(ssp)
    else
      if host != null then
        sb.append("//")
        if userInfo != null then sb.append(userInfo).append('@')
        sb.append(host)
        if port >= 0 then sb.append(':').append(port)
        if path.nonEmpty && !path.startsWith("/") then sb.append('/')
      sb.append(path)
      if query != null then sb.append('?').append(query)
    if fragment != null then sb.append('#').append(fragment)
    sb.toString

  override def toString: String = toTemplate

object UriBuilder:
  def newInstance(): UriBuilder = new UriBuilder

  def fromUri(uri: URI): UriBuilder = new UriBuilder().uri(uri)

  def fromUri(template: String): UriBuilder = new UriBuilder().uri(template)

  def fromPath(path: String): UriBuilder = new UriBuilder().path(path)

  /** A resource class's `@Path`. */
  def fromResource(resource: ClassDescriptor[?]): UriBuilder = new UriBuilder().path(resource)

  /** The `@Path` of a resource class's method. */
  def fromMethod(resource: ClassDescriptor[?], method: String): UriBuilder = new UriBuilder().path(resource, method)

  // RFC 3986 2.2, 2.3: what each component keeps unencoded, besides the unreserved characters.
  private val Unreserved      = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"
  private val SubDelims       = "!$&'()*+,;="
  private[core] val SchemeChars     = Unreserved + "+"
  private[core] val UserInfoChars   = Unreserved + SubDelims + ":"
  private[core] val HostChars       = Unreserved + SubDelims + "[]:"
  private[core] val SegmentChars    = Unreserved + SubDelims + ":@"
  private[core] val PathChars       = SegmentChars + "/"
  private[core] val MatrixChars     = Unreserved + "!$&'()*+,:@"
  private[core] val QueryChars      = Unreserved + SubDelims + ":@/?"
  private[core] val QueryParamChars = Unreserved + "!$'()*,;:@/?"

  private def hex(c: Char): Boolean = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F')

  /** Encodes what the component does not allow; with `keepEscapes`, a valid `%XX` stays as it is. */
  private def encode(text: String, allowed: String, keepEscapes: Boolean): String =
    val sb = new StringBuilder
    var i  = 0
    while i < text.length do
      val c = text.charAt(i)
      if c == '%' && keepEscapes && i + 2 < text.length && hex(text.charAt(i + 1)) && hex(text.charAt(i + 2)) then sb.append(c)
      else if allowed.indexOf(c.toInt) >= 0 then sb.append(c)
      else
        val end = if Character.isHighSurrogate(c) && i + 1 < text.length then i + 2 else i + 1
        for b <- text.substring(i, end).getBytes(UTF_8) do
          sb.append('%').append(Character.toUpperCase(Character.forDigit((b >> 4) & 0xf, 16))).append(Character.toUpperCase(Character.forDigit(b & 0xf, 16)))
        i = end - 1
      i += 1
    sb.toString

  /** Literal text: what the component does not allow is encoded, escapes and templates are kept. */
  private[core] def encodeLiteral(text: String, allowed: String): String =
    val sb = new StringBuilder
    var i  = 0
    while i < text.length do
      if text.charAt(i) == '{' then
        val end = closing(text, i)
        if end < 0 then throw new IllegalArgumentException(s"'$text' has a template without its '}'")
        sb.append(text.substring(i, end + 1))
        i = end + 1
      else
        val next = text.indexOf('{', i) match
          case -1 => text.length
          case n  => n
        sb.append(encode(text.substring(i, next), allowed, keepEscapes = true))
        i = next
    sb.toString

  /** The index of the `}` that closes the template at `from`, -1 for none. */
  private def closing(text: String, from: Int): Int =
    var depth = 0
    var i     = from
    while i < text.length do
      val c = text.charAt(i)
      if c == '{' then depth += 1
      else if c == '}' then
        depth -= 1
        if depth == 0 then return i
      i += 1
    -1

  /** The first index of `c` outside templates, -1 for none. */
  private[core] def outsideTemplates(text: String, c: Char): Int =
    var depth = 0
    var i     = 0
    while i < text.length do
      val ch = text.charAt(i)
      if ch == '{' then depth += 1
      else if ch == '}' then depth -= 1
      else if ch == c && depth == 0 then return i
      i += 1
    -1

  /** The names of a text's templates, each once, in the order they first appear. */
  private[core] def templateNames(text: String): Seq[String] =
    val names = mutable.LinkedHashSet.empty[String]
    var i     = text.indexOf('{')
    while i >= 0 do
      val end = closing(text, i)
      if end < 0 then i = -1
      else
        val body = text.substring(i + 1, end)
        names += body.takeWhile(_ != ':').trim
        i = text.indexOf('{', end + 1)
    names.toSeq

  /** The templates whose names have values replaced, the values encoded for the component. */
  private[core] def substitute(text: String | Null, value: String => Option[String], allowed: String, encoded: Boolean): String | Null =
    if text == null || text.nn.indexOf('{') < 0 then text
    else
      val t  = text.nn
      val sb = new StringBuilder
      var i  = 0
      while i < t.length do
        val c = t.charAt(i)
        if c == '{' then
          val end  = closing(t, i)
          val name = t.substring(i + 1, end).takeWhile(_ != ':').trim
          value(name) match
            case Some(v) => sb.append(encode(v, allowed, keepEscapes = encoded))
            case None    => sb.append(t.substring(i, end + 1))
          i = end + 1
        else
          sb.append(c)
          i += 1
      sb.toString

  /** Jakarta's rule: one `/` between the path and what is appended. */
  private[core] def joinPaths(base: String, segment: String): String =
    if segment.isEmpty then base
    else if base.endsWith("/") then base + segment.stripPrefix("/")
    else if base.isEmpty || segment.startsWith("/") then base + segment
    else base + "/" + segment
