package com.anjunar.scalaee.rs.runtime.internal

import java.nio.charset.{Charset, StandardCharsets}

import com.anjunar.scalaee.reflection.Type
import com.anjunar.scalaee.rs.core.MediaType

// The built-in entities of RS1 (docs/ARCHITECTURE.md 7.3): a String and an Array[Byte] in either direction, the form
// parameters' map from a form entity, and numbers, Boolean and Char as text/plain. The provider registry with the
// application's readers and writers, the reader and writer interceptors, and the rest of 7.3's built-ins come with RS2.
// Text becomes bytes through getBytes here; the platform's own encoder (C69) comes with RS2 too.

object Entities:
  import Types.*

  private val TextPlain: Seq[MediaType] = Seq(MediaType.TEXT_PLAIN_TYPE)
  private val Any: Seq[MediaType]       = Seq(MediaType.WILDCARD_TYPE)

  /** The media types a built-in writer produces for a declared type; empty where none writes it. `Any` and `AnyRef` are
    * judged by the value's class when it is written.
    */
  def producible(tpe: Type): Seq[MediaType] =
    tpe.classSymbol match
      case Some(StringSym) => Any
      case Some(ArraySym) if isBytes(tpe) => Any
      case Some(IntSym | LongSym | ShortSym | ByteSym | DoubleSym | FloatSym | BooleanSym | CharSym | BigIntSym | BigDecimalSym) => TextPlain
      case Some(AnySym | AnyRefSym) => Any
      case _ => Nil

  /** Whether a built-in writer writes the declared type. */
  def canWrite(tpe: Type): Boolean = producible(tpe).nonEmpty

  /** The media types a value's writer produces, by its class, where the declared type did not decide. */
  def producibleOf(value: Any): Seq[MediaType] = value match
    case _: String                                                                                                   => Any
    case _: Array[Byte]                                                                                              => Any
    case _: Int | _: Long | _: Short | _: Byte | _: Double | _: Float | _: Boolean | _: Char | _: BigInt | _: BigDecimal => TextPlain
    case _                                                                                                           => Nil

  /** The value's bytes in the chosen type; a `String` in a text type gets `charset=UTF-8` where the type names none,
    * as RESTEasy does (C60). Null where no built-in writer writes the value.
    */
  def write(value: Any, mediaType: MediaType): (Array[Byte], MediaType) | Null = value match
    case s: String =>
      val charset = mediaType.charset.flatMap(c => scala.util.Try(Charset.forName(c)).toOption).getOrElse(StandardCharsets.UTF_8)
      val tpe     = if mediaType.mainType == "text" && mediaType.charset.isEmpty then mediaType.withCharset("UTF-8") else mediaType
      (s.getBytes(charset), tpe)
    case b: Array[Byte] => (b, mediaType)
    case _: Int | _: Long | _: Short | _: Byte | _: Double | _: Float | _: Boolean | _: Char | _: BigInt | _: BigDecimal =>
      (value.toString.getBytes(StandardCharsets.UTF_8), if mediaType.mainType == "text" && mediaType.charset.isEmpty then mediaType.withCharset("UTF-8") else mediaType)
    case _ => null

  /** Whether a built-in reader reads the declared type of an entity parameter. */
  def canRead(tpe: Type): Boolean = is(tpe, StringSym) || isBytes(tpe)

  /** An entity of a declared type the built-in readers read (canRead); a request without `Content-Type` is read as
    * application/octet-stream (7.3).
    */
  def read(tpe: Type, bytes: Array[Byte], mediaType: MediaType | Null): Any =
    if isBytes(tpe) then bytes
    else
      val charset = Option(mediaType).flatMap(_.nn.charset).flatMap(c => scala.util.Try(Charset.forName(c)).toOption).getOrElse(StandardCharsets.UTF_8)
      new String(bytes, charset)
