package com.anjunar.scalaee.rs.core

import java.net.URI

import scala.collection.immutable.ListMap
import scala.collection.mutable

import com.anjunar.scalaee.reflection.annotation.unreflected

/** A web link (RFC 8288; Jakarta's `Link`, docs/ARCHITECTURE.md 10.1, 11.2): a target URI and its parameters, of which
  * `rel`, `title` and `type` have members of their own. It prints and parses the form of a `Link` header's value,
  * `<https://example.org/posts?page=2>; rel="next"; title="Next"`. A client follows one with `target(link)` or
  * `invocation(link)`; a response a client received gives its links with `links` and `link(rel)`. Since 1.1 (A-RS3).
  */
@unreflected final class Link private (val uri: URI, val params: ListMap[String, String]):
  /** `rel`: one relation type, or several separated by spaces. */
  def rel: Option[String] = params.get("rel")

  /** The relation types of `rel`, each on its own. */
  def rels: Seq[String] = rel.fold(Seq.empty[String])(_.split(' ').toSeq.filter(_.nonEmpty))

  def title: Option[String] = params.get("title")

  /** `type`: the media type the target is expected to have. */
  def mediaType: Option[String] = params.get("type")

  /** A builder over the target URI, to change it. */
  def uriBuilder: UriBuilder = UriBuilder.fromUri(uri)

  /** The form of a `Link` header's value; every parameter quoted. */
  def render: String =
    val out = new java.lang.StringBuilder().append('<').append(uri.toString).append('>')
    params.foreach { (name, value) =>
      out.append("; ").append(name).append("=\"")
      value.foreach(c => if c == '"' || c == '\\' then out.append('\\').append(c) else out.append(c))
      out.append('"')
    }
    out.toString

  override def toString: String = render

  override def equals(other: Any): Boolean = other match
    case l: Link => l.uri == uri && l.params == params
    case _       => false

  override def hashCode: Int = uri.hashCode * 31 + params.hashCode

object Link:
  /** A link with its parameters in the order given. */
  def apply(uri: URI, params: (String, String)*): Link = new Link(uri, ListMap.from(params))

  /** A link to `uri` with the relation type `rel`. */
  def of(uri: String, rel: String): Link = new Link(URI.create(uri), ListMap("rel" -> rel))

  def fromUri(uri: URI): Builder = new Builder(uri)

  def fromUri(uri: String): Builder = new Builder(URI.create(uri))

  /** Parses one link-value (RFC 8288 3); an `IllegalArgumentException` where it is none. */
  def valueOf(value: String): Link =
    parseAll(value) match
      case Seq(one) => one
      case Seq()    => throw new IllegalArgumentException(s"not a link: '$value'")
      case _        => throw new IllegalArgumentException(s"more than one link: '$value'")

  /** Every link of a `Link` header's value, which lists them separated by commas (RFC 8288 3). */
  def parseAll(header: String): Seq[Link] =
    val links = mutable.ArrayBuffer.empty[Link]
    var i     = 0
    val n     = header.length
    def fail(why: String): Nothing = throw new IllegalArgumentException(s"not a link: '$header': $why")
    def spaces(): Unit = while i < n && (header.charAt(i) == ' ' || header.charAt(i) == '\t') do i += 1
    def token(): String =
      val start = i
      while i < n && " \t;,=\"<>".indexOf(header.charAt(i)) < 0 do i += 1
      header.substring(start, i)
    while i < n do
      spaces()
      if i < n && header.charAt(i) == ',' then i += 1
      else if i < n then
        if header.charAt(i) != '<' then fail("a link begins with '<'")
        val close = header.indexOf('>', i)
        if close < 0 then fail("no '>'")
        val uri    = try URI.create(header.substring(i + 1, close).trim) catch case e: IllegalArgumentException => fail(e.getMessage)
        val params = ListMap.newBuilder[String, String]
        i = close + 1
        spaces()
        while i < n && header.charAt(i) == ';' do
          i += 1
          spaces()
          val name = token().toLowerCase
          if name.isEmpty then fail("a parameter without a name")
          spaces()
          if i < n && header.charAt(i) == '=' then
            i += 1
            spaces()
            if i < n && header.charAt(i) == '"' then
              i += 1
              val value = new java.lang.StringBuilder
              while i < n && header.charAt(i) != '"' do
                if header.charAt(i) == '\\' && i + 1 < n then i += 1
                value.append(header.charAt(i))
                i += 1
              if i >= n then fail("an unterminated quoted string")
              i += 1
              params += name -> value.toString
            else params += name -> token()
          else params += name -> ""
          spaces()
        links += new Link(uri, params.result())
        if i < n && header.charAt(i) != ',' then fail(s"unexpected '${header.charAt(i)}'")
    links.toSeq

  /** Builds a link: `Link.fromUri("/posts?page=2").rel("next").title("Next").build()`. */
  @unreflected final class Builder private[Link] (uri: URI):
    private val params = mutable.LinkedHashMap.empty[String, String]

    def rel(rel: String): Builder = param("rel", rel)
    def title(title: String): Builder = param("title", title)
    def mediaType(mediaType: String): Builder = param("type", mediaType)

    def param(name: String, value: String): Builder =
      params(name.toLowerCase) = value
      this

    def build(): Link = new Link(uri, ListMap.from(params))
