package com.anjunar.scalaee.rs.common

import java.io.{ByteArrayInputStream, ByteArrayOutputStream, InputStream, OutputStream}
import java.nio.charset.Charset

import scala.util.Try

import com.anjunar.scalaee.rs.core.MediaType

/** Text to bytes and back (docs/ARCHITECTURE.md 7.3): UTF-8 through the platform's encoder (C69), any other charset
  * through the JDK's or Scala.js's emulation.
  */
object Text:
  /** The charset a media type names; UTF-8 where it names none or one the platform does not have. */
  def charsetOf(mediaType: MediaType | Null): Charset | Null =
    if mediaType == null then null
    else
      mediaType.nn.charset match
        case None                                         => null
        case Some(c) if c.equalsIgnoreCase("utf-8") || c.equalsIgnoreCase("utf8") => null
        case Some(c)                                      => Try(Charset.forName(c)).toOption.orNull

  def encode(text: String): Array[Byte] = TextPlatform.encode(text)

  /** In the media type's charset, UTF-8 by default. */
  def encode(text: String, mediaType: MediaType | Null): Array[Byte] =
    charsetOf(mediaType) match
      case null => TextPlatform.encode(text)
      case c    => text.getBytes(c)

  def decode(bytes: Array[Byte]): String = TextPlatform.decode(bytes, 0, bytes.length)

  def decode(bytes: Array[Byte], offset: Int, length: Int, mediaType: MediaType | Null): String =
    charsetOf(mediaType) match
      case null => TextPlatform.decode(bytes, offset, length)
      case c    => new String(bytes, offset, length, c)

/** A stream over a body in memory (7.3, 8.5): a reader may take the rest of it without a copy. */
final class BodyInput(bytes: Array[Byte]) extends ByteArrayInputStream(bytes):
  /** What has not been read, and marks it read. */
  def takeRest(): (Array[Byte], Int, Int) =
    val rest = (buf, pos, count - pos)
    pos = count
    rest

/** The stream a body is written to, in memory; its bytes without a copy where the buffer is full. */
final class BodyOutput(size: Int = 256) extends ByteArrayOutputStream(size):
  def bytes: Array[Byte] = if count == buf.length then buf else toByteArray

  /** Writes a string's UTF-8 bytes. */
  def writeText(text: String): Unit =
    val b = Text.encode(text)
    write(b, 0, b.length)

object Streams:
  /** The rest of a stream, whole: without a copy where it is a [[BodyInput]] that has not been read. */
  def readAll(in: InputStream): (Array[Byte], Int, Int) = in match
    case b: BodyInput => b.takeRest()
    case other =>
      val out = new BodyOutput(1024)
      copy(other, out)
      val bytes = out.bytes
      (bytes, 0, out.size)

  def readBytes(in: InputStream): Array[Byte] =
    val (b, off, len) = readAll(in)
    if off == 0 && len == b.length then b else java.util.Arrays.copyOfRange(b, off, off + len)

  /** The rest of a stream as text in the media type's charset. */
  def readText(in: InputStream, mediaType: MediaType | Null): String =
    val (b, off, len) = readAll(in)
    Text.decode(b, off, len, mediaType)

  def copy(in: InputStream, out: OutputStream): Unit =
    val chunk = new Array[Byte](8192)
    var n     = in.read(chunk)
    while n >= 0 do
      if n > 0 then out.write(chunk, 0, n)
      n = in.read(chunk)
