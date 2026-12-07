package com.anjunar.scalaee.rs.runtime.internal

import scala.util.Try

import com.anjunar.scalaee.rs.core.*

// Content negotiation by variants and preconditions (docs/ARCHITECTURE.md 7.7; Spec 5.2.3, appendix B; RFC 9110 12.5,
// 13.2.2): what `Request` answers, computed from the call's headers when a resource method asks.

object Negotiation:
  /** The variant the request's `Accept`, `Accept-Language` and `Accept-Encoding` prefer (Spec 7.7): every dimension a
    * variant names must be acceptable; among those, the higher quality of its media type, then the more specific match
    * of it, then the quality of its language, then of its encoding; the first of equals in the order given.
    */
  def select(call: Call, variants: Seq[Variant]): Option[Variant] =
    val headers   = call.httpHeaders
    val accept    = headers.acceptableMediaTypes
    val languages = headers.acceptableLanguages
    val encodings = parseEncodings(call.header("accept-encoding"))
    var best: Variant | Null = null
    var bestKey              = (0.0, 0, 0.0, 0.0)
    for v <- variants do
      val media = v.mediaType.fold((1.0, 0))(m => mediaQuality(m, accept))
      val lang  = v.language.fold(1.0)(l => languageQuality(l, languages))
      val enc   = v.encoding.fold(1.0)(e => encodingQuality(e, encodings))
      if media._1 > 0 && lang > 0 && enc > 0 then
        val key = (media._1, media._2, lang, enc)
        if best == null || greater(key, bestKey) then
          best = v
          bestKey = key
    Option(best).map(_.nn)

  private def greater(a: (Double, Int, Double, Double), b: (Double, Int, Double, Double)): Boolean =
    if a._1 != b._1 then a._1 > b._1
    else if a._2 != b._2 then a._2 > b._2
    else if a._3 != b._3 then a._3 > b._3
    else a._4 > b._4

  /** The quality of the most specific acceptable type that covers the variant's, and how specific it is (2 for the type
    * itself, 1 for its main type, 0 for the wildcard); 0 where none covers it.
    */
  private def mediaQuality(m: MediaType, accept: Seq[MediaType]): (Double, Int) =
    var q    = 0.0
    var spec = -1
    for a <- accept if a.isCompatible(m) do
      val s = if a.isWildcardType then 0 else if a.isWildcardSubtype then 1 else 2
      if s > spec then
        spec = s
        q = a.q
    if spec < 0 then (0.0, 0) else (q, spec)

  /** RFC 4647's basic filtering: a range covers a tag that equals it or begins with it and a hyphen; `*` covers every
    * tag. The longest covering range gives the quality.
    */
  private def languageQuality(l: LanguageTag, ranges: Seq[LanguageTag]): Double =
    val tag   = l.tag.toLowerCase
    var q     = 0.0
    var longest = -1
    for r <- ranges do
      val range = r.tag.toLowerCase
      val len =
        if range == "*" then 0
        else if tag == range || tag.startsWith(range + "-") then range.length
        else -1
      if len > longest then
        longest = len
        q = r.q
    if longest < 0 then 0.0 else q

  private def parseEncodings(text: String): Seq[(String, Double)] =
    if text.isEmpty then Nil
    else
      text.split(',').toSeq.map(_.trim).filter(_.nonEmpty).map { part =>
        val pieces = part.split(';').map(_.trim)
        val q      = pieces.drop(1).find(_.toLowerCase.startsWith("q=")).flatMap(p => Try(p.substring(2).trim.toDouble).toOption).getOrElse(1.0)
        pieces(0).toLowerCase -> q
      }

  /** Without `Accept-Encoding` every coding is acceptable (RFC 9110 12.5.3). */
  private def encodingQuality(e: String, encodings: Seq[(String, Double)]): Double =
    if encodings.isEmpty then 1.0
    else encodings.find(_._1 == e.toLowerCase).orElse(encodings.find(_._1 == "*")).fold(0.0)(_._2)

  // ---------------------------------------------------------------------------------------------------------------
  // Preconditions

  private def isRead(method: String): Boolean = method.equalsIgnoreCase("GET") || method.equalsIgnoreCase("HEAD")

  /** For a resource without a current representation: any `If-Match` fails (RFC 9110 13.1.1). */
  def preconditionsWithout(call: Call): Option[Response.ResponseBuilder] =
    if call.header("if-match").nonEmpty then Some(Response.status(412)) else None

  /** RFC 9110 13.2.2 with what the resource gives: its entity tag (or null) and its last modification in epoch
    * milliseconds (or -1). `If-Match`, else `If-Unmodified-Since`; then `If-None-Match`, else `If-Modified-Since`, the
    * latter for `GET` and `HEAD` only. Dates compare in whole seconds, as a header writes them.
    */
  def preconditions(call: Call, lastModified: Long, eTag: EntityTag | Null): Option[Response.ResponseBuilder] =
    val ifMatch       = call.header("if-match")
    val ifNoneMatch   = call.header("if-none-match")
    def failed: Response.ResponseBuilder =
      val b = Response.status(412)
      if eTag != null then b.tag(eTag.nn)
      b
    // RFC 9110 15.4.5: a 304 carries the ETag a 200 would; Last-Modified only where there is no ETag to guide a cache.
    def notModified: Response.ResponseBuilder =
      val b = Response.notModified()
      if eTag != null then b.tag(eTag.nn)
      else if lastModified >= 0 then b.lastModified(lastModified)
      b
    // 1 and 2
    if ifMatch.nonEmpty && eTag != null then
      val ok = ifMatch.trim == "*" || tags(ifMatch).exists(_.strongMatch(eTag.nn))
      if !ok then return Some(failed)
    else if ifMatch.isEmpty && lastModified >= 0 then
      val since = call.header("if-unmodified-since")
      if since.nonEmpty then
        HttpDate.parse(since) match
          case Some(d) if lastModified / 1000 > d / 1000 => return Some(failed)
          case _                                         =>
    // 3 and 4
    if ifNoneMatch.nonEmpty && eTag != null then
      val matches = ifNoneMatch.trim == "*" || tags(ifNoneMatch).exists(_.weakMatch(eTag.nn))
      if matches then return Some(if isRead(call.method) then notModified else failed)
    else if ifNoneMatch.isEmpty && lastModified >= 0 && isRead(call.method) then
      val since = call.header("if-modified-since")
      if since.nonEmpty then
        HttpDate.parse(since) match
          case Some(d) if lastModified / 1000 <= d / 1000 => return Some(notModified)
          case _                                          =>
    None

  /** The tags of `If-Match` or `If-None-Match`; a list that does not parse matches nothing. */
  private def tags(text: String): Seq[EntityTag] = Try(EntityTag.parseList(text)).getOrElse(Nil)
