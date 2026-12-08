package com.anjunar.scalaee.rs.runtime.internal

import java.nio.charset.StandardCharsets.UTF_8

import scala.collection.mutable

// URIs as matching and the parameters see them (docs/ARCHITECTURE.md 6, 7.2): RFC 3986 where Spec 3.4 and 3.7.1 name
// it, the form encoding where a query or a form entity is read. Code of its own, so that it is the same on every
// platform (13). From RS0's experiment 5 (rs0/matching), where both matchers used it on 2103 requests.

object PathText:
  private val hexDigits = "0123456789ABCDEF"

  def isUnreserved(c: Char): Boolean =
    (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-' || c == '.' || c == '_' || c == '~'

  private def isHex(c: Char): Boolean = (c >= '0' && c <= '9') || (c >= 'A' && c <= 'F') || (c >= 'a' && c <= 'f')

  private def escapeAt(s: String, i: Int): Boolean = s.charAt(i) == '%' && i + 2 < s.length && isHex(s.charAt(i + 1)) && isHex(s.charAt(i + 2))

  /** RFC 3986 6.2.2.1 and 6.2.2.2: escapes in upper case, those of unreserved characters decoded. */
  def normalizeEscapes(s: String): String =
    if s.indexOf('%') < 0 then s
    else
      val sb = new StringBuilder
      var i  = 0
      while i < s.length do
        if escapeAt(s, i) then
          val b = Integer.parseInt(s.substring(i + 1, i + 3), 16)
          if b < 0x80 && isUnreserved(b.toChar) then sb.append(b.toChar) else sb.append('%').append(s.substring(i + 1, i + 3).toUpperCase)
          i += 3
        else
          sb.append(s.charAt(i))
          i += 1
      sb.toString

  /** RFC 3986 5.2.4, remove_dot_segments; 6.2.2.3 names it. */
  def removeDotSegments(path: String): String =
    if !path.contains(".") then path
    else
      var in  = path
      val out = new StringBuilder
      def dropLastSegment(): Unit =
        val i = out.lastIndexOf("/")
        out.setLength(if i < 0 then 0 else i)
      while in.nonEmpty do
        if in.startsWith("../") then in = in.substring(3)
        else if in.startsWith("./") then in = in.substring(2)
        else if in.startsWith("/./") then in = in.substring(2)
        else if in == "/." then in = "/"
        else if in.startsWith("/../") then
          in = in.substring(3)
          dropLastSegment()
        else if in == "/.." then
          in = "/"
          dropLastSegment()
        else if in == "." || in == ".." then in = ""
        else
          val next = in.indexOf('/', if in.startsWith("/") then 1 else 0)
          val end  = if next < 0 then in.length else next
          out.append(in.substring(0, end))
          in = in.substring(end)
      out.toString

  /** D2: the matrix parameters of every segment removed. */
  def removeMatrix(path: String): String =
    if path.indexOf(';') < 0 then path
    else path.split("/", -1).map { s => val i = s.indexOf(';'); if i < 0 then s else s.substring(0, i) }.mkString("/")

  /** Spec 3.4 and D7: a template's literal text encoded. What a path segment does not allow is percent-encoded as UTF-8;
    * an escape stays and is normalized; '/' separates segments and stays.
    */
  def encodeTemplateText(s: String): String =
    val sb = new StringBuilder
    var i  = 0
    while i < s.length do
      val c = s.charAt(i)
      if escapeAt(s, i) then
        sb.append(s.substring(i, i + 3))
        i += 3
      else if isUnreserved(c) || "!$&'()*+,;=:@/".indexOf(c.toInt) >= 0 then
        sb.append(c)
        i += 1
      else
        val cp = s.codePointAt(i)
        for b <- new String(Character.toChars(cp)).getBytes(UTF_8) do sb.append('%').append(hexDigits((b >> 4) & 0xf)).append(hexDigits(b & 0xf))
        i += Character.charCount(cp)
    normalizeEscapes(sb.toString)

  /** Percent-decoding as UTF-8, as a parameter without `@Encoded` gets its value; what is not an escape stays. With
    * `plusIsSpace` a `+` is a space, as the form encoding has it for a query and a form entity (C59).
    */
  def decode(s: String, plusIsSpace: Boolean = false): String =
    if s.indexOf('%') < 0 && !(plusIsSpace && s.indexOf('+') >= 0) then s
    else
      val out = new java.io.ByteArrayOutputStream
      var i   = 0
      while i < s.length do
        if escapeAt(s, i) then
          out.write(Integer.parseInt(s.substring(i + 1, i + 3), 16))
          i += 3
        else if plusIsSpace && s.charAt(i) == '+' then
          out.write(' ')
          i += 1
        else
          val cp    = s.codePointAt(i)
          val bytes = new String(Character.toChars(cp)).getBytes(UTF_8)
          out.write(bytes, 0, bytes.length)
          i += Character.charCount(cp)
      new String(out.toByteArray, UTF_8)

  /** The path that matching sees (3.7.1, D2): escapes normalized, empty segments other than the last removed, then dot
    * segments, no matrix parameters, no leading '/'. Servlet 6.1's order (3.5.2 steps 6 and 7), so that the container's
    * mappings and filters and this match see one path (Servlet's parser review, F-2 and F-4). A path [[refusal]] names
    * is not prepared: the caller answers 400.
    */
  def prepare(rawPath: String): String =
    val p = removeMatrix(removeDotSegments(removeEmptySegments(normalizeEscapes(rawPath))))
    if p.startsWith("/") then p.substring(1) else p

  /** Servlet 6.1 3.5.2 step 10: a dot segment or an empty segment with parameters, `..;x`, `%2e;x` or `;x`, is refused,
    * since a layer that removes the parameters first and one that removes the dot segments first see different paths
    * (Servlet's parser review, F-4 and its note for this project). The reason, if the path is refused.
    */
  def refusal(rawPath: String): Option[String] =
    if rawPath.indexOf(';') < 0 then None
    else
      normalizeEscapes(rawPath).split("/", -1).iterator.drop(1).collectFirst {
        case s if s.indexOf(';') >= 0 && Set("", ".", "..").contains(s.substring(0, s.indexOf(';'))) =>
          s"the segment '$s' is ${if s.startsWith(";") then "empty" else "a dot segment"} with parameters"
      }

  /** Servlet 6.1 3.5.2 step 6: `a//b` is `a/b`; the leading '/' and a last empty segment, a trailing '/', stay. */
  def removeEmptySegments(path: String): String =
    if path.indexOf("//") < 0 then path
    else
      val parts = path.split("/", -1)
      parts.iterator.zipWithIndex.filter((s, i) => i == 0 || i == parts.length - 1 || s.nonEmpty).map(_._1).mkString("/")

  /** `a=1&b=x%20y` as pairs, in order, still encoded. */
  def pairs(raw: String): Vector[(String, String)] =
    if raw.isEmpty then Vector.empty
    else
      val out = Vector.newBuilder[(String, String)]
      for pair <- raw.split('&') if pair.nonEmpty do
        val eq = pair.indexOf('=')
        out += (if eq < 0 then pair -> "" else pair.substring(0, eq) -> pair.substring(eq + 1))
      out.result()

  /** Pairs by name, decoded or not, with `+` a space in both names and values where decoded (C59); not in a path's
    * matrix parameters, where `plusIsSpace` is false.
    */
  def grouped(pairs: Vector[(String, String)], decoded: Boolean, plusIsSpace: Boolean = true): Map[String, Seq[String]] =
    val m = mutable.LinkedHashMap.empty[String, mutable.ArrayBuffer[String]]
    for (n, v) <- pairs do
      val name  = if decoded then decode(n, plusIsSpace) else n
      val value = if decoded then decode(v, plusIsSpace) else v
      m.getOrElseUpdate(name, mutable.ArrayBuffer.empty) += value
    m.view.mapValues(_.toSeq).toMap

  /** The path's segments as sent, before matrix parameters are removed: for `PathSegment` and `@MatrixParam`. */
  def segments(rawPath: String): Vector[String] =
    val p = removeDotSegments(removeEmptySegments(normalizeEscapes(rawPath)))
    (if p.startsWith("/") then p.substring(1) else p).split("/", -1).toVector

  /** A segment's matrix parameters, still encoded: `cars;color=red;used` gives color -> red, used -> "". */
  def matrix(segment: String): Vector[(String, String)] =
    val semi = segment.indexOf(';')
    if semi < 0 then Vector.empty
    else
      segment.substring(semi + 1).split(';').toVector.filter(_.nonEmpty).map { p =>
        val eq = p.indexOf('=')
        if eq < 0 then p -> "" else p.substring(0, eq) -> p.substring(eq + 1)
      }

  /** A segment without its matrix parameters. */
  def segmentPath(segment: String): String =
    val semi = segment.indexOf(';')
    if semi < 0 then segment else segment.substring(0, semi)
