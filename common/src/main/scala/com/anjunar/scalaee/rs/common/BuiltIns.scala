package com.anjunar.scalaee.rs.common

import java.io.{InputStream, OutputStream}

import com.anjunar.scalaee.reflection.{Annotation, Type, TypeToken}
import com.anjunar.scalaee.rs.core.{Form, MediaType, MultivaluedMap, StreamingOutput}
import com.anjunar.scalaee.rs.ext.*

// The built-in entity providers of both sides (docs/ARCHITECTURE.md 7.3, 11.6): String, Array[Byte], InputStream,
// StreamingOutput, Form and Map[String, Seq[String]] for form entities, numbers, Boolean and Char as text/plain.
// Nothing that parses XML, nothing that needs a file system. They come after the application's providers, and only
// for a type whose class the registry knows (Selection.scala): nearness has found that the type conforms to theirs, so
// that a writer of an open type (InputStream, StreamingOutput) takes its subclasses without looking again.

/** `String` in any media type, in its charset, UTF-8 by default. The server's runtime, not the writer, adds
  * `charset=UTF-8` to a text type that names none when it answers, as RESTEasy does (C60); a client sends the type
  * as it is given.
  */
object StringProvider extends MessageBodyReader[String], MessageBodyWriter[String]:
  def isReadable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean = Types.is(tpe, Types.StringSym)

  def readFrom(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: InputStream): String =
    Streams.readText(entityStream, mediaType)

  def isWriteable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean = Types.is(tpe, Types.StringSym)

  def writeTo(value: String, tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: OutputStream): Unit =
    val bytes = Text.encode(value, mediaType)
    entityStream.write(bytes, 0, bytes.length)

/** `Array[Byte]` in any media type, as it is. */
object ByteArrayProvider extends MessageBodyReader[Array[Byte]], MessageBodyWriter[Array[Byte]]:
  def isReadable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean = Types.isBytes(tpe)

  def readFrom(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: InputStream): Array[Byte] =
    Streams.readBytes(entityStream)

  def isWriteable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean = Types.isBytes(tpe)

  def writeTo(value: Array[Byte], tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: OutputStream): Unit =
    entityStream.write(value, 0, value.length)

/** `InputStream` in any media type: the body's stream to read, and a stream to copy into the body, which is closed. */
object InputStreamProvider extends MessageBodyReader[InputStream], MessageBodyWriter[InputStream]:
  def isReadable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean = Types.is(tpe, Types.InputStreamSym)

  def readFrom(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: InputStream): InputStream =
    entityStream

  def isWriteable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean = true

  def writeTo(value: InputStream, tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: OutputStream): Unit =
    try Streams.copy(value, entityStream)
    finally value.close()

/** `StreamingOutput` in any media type: it writes itself (7.5). */
object StreamingOutputProvider extends MessageBodyWriter[StreamingOutput]:
  def isWriteable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean = true

  def writeTo(value: StreamingOutput, tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: OutputStream): Unit =
    value.write(entityStream)

/** [[Form]] as `application/x-www-form-urlencoded`, both ways. */
object FormProvider extends MessageBodyReader[Form], MessageBodyWriter[Form]:
  def isReadable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean =
    Types.is(tpe, Types.FormSym) && BuiltIns.isForm(mediaType)

  def readFrom(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: InputStream): Form =
    Form(BuiltIns.formPairs(Streams.readText(entityStream, mediaType)))

  def isWriteable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean =
    Types.is(tpe, Types.FormSym) && BuiltIns.isForm(mediaType)

  def writeTo(value: Form, tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: OutputStream): Unit =
    val bytes = Text.encode(BuiltIns.formText(value.fields), mediaType)
    entityStream.write(bytes, 0, bytes.length)

/** `Map[String, Seq[String]]` as `application/x-www-form-urlencoded`, both ways: Jakarta's `MultivaluedMap` form. */
object FormMapProvider extends MessageBodyReader[Map[String, Seq[String]]], MessageBodyWriter[Map[String, Seq[String]]]:
  def isReadable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean =
    BuiltIns.isFormMap(tpe) && BuiltIns.isForm(mediaType)

  def readFrom(
      tpe: Type,
      annotations: Seq[Annotation],
      mediaType: MediaType,
      headers: MultivaluedMap[String, String],
      entityStream: InputStream
  ): Map[String, Seq[String]] =
    val pairs = BuiltIns.formPairs(Streams.readText(entityStream, mediaType))
    pairs.groupMap(_._1)(_._2)

  def isWriteable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean =
    BuiltIns.isFormMap(tpe) && BuiltIns.isForm(mediaType)

  def writeTo(
      value: Map[String, Seq[String]],
      tpe: Type,
      annotations: Seq[Annotation],
      mediaType: MediaType,
      headers: MultivaluedMap[String, String],
      entityStream: OutputStream
  ): Unit =
    val bytes = Text.encode(BuiltIns.formText(value.toSeq.flatMap((n, vs) => vs.map(n -> _))), mediaType)
    entityStream.write(bytes, 0, bytes.length)

/** A number, `Boolean` or `Char` as `text/plain`, both ways (7.3). A body that does not read as one fails as any reader
  * does: the server answers 400 (7.3), the client fails the read.
  */
final class TextValueProvider[T](what: String, parse: String => T)(using TypeToken[T]) extends MessageBodyReader[T], MessageBodyWriter[T]:
  private val symbol = readerType.classSymbol

  private def mine(tpe: Type): Boolean = tpe.classSymbol == symbol

  def isReadable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean = mine(tpe)

  def readFrom(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: InputStream): T =
    val text = Streams.readText(entityStream, mediaType)
    try parse(text.trim)
    catch case e: IllegalArgumentException => throw new IllegalArgumentException(s"the entity '$text' is not $what", e)

  def isWriteable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean = mine(tpe)

  def writeTo(value: T, tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: OutputStream): Unit =
    val bytes = Text.encode(value.toString, mediaType)
    entityStream.write(bytes, 0, bytes.length)

/** A built-in provider with the media types it reads and writes, as a class's `@Consumes` and `@Produces` would name them. */
final class BuiltIn(val provider: AnyRef, val types: Seq[MediaType])

object BuiltIns:
  private val any  = Seq(MediaType.WILDCARD_TYPE)
  private val text = Seq(MediaType.TEXT_PLAIN_TYPE)
  private val form = Seq(MediaType.APPLICATION_FORM_TYPE)

  private def char(s: String): Char =
    if s.length == 1 then s.charAt(0) else throw new IllegalArgumentException(s"'$s' is not one character")

  private def boolean(s: String): Boolean =
    if s.equalsIgnoreCase("true") then true else if s.equalsIgnoreCase("false") then false else throw new IllegalArgumentException(s)

  val IntProvider        = new TextValueProvider[Int]("an Int", _.toInt)
  val LongProvider       = new TextValueProvider[Long]("a Long", _.toLong)
  val ShortProvider      = new TextValueProvider[Short]("a Short", _.toShort)
  val ByteProvider       = new TextValueProvider[Byte]("a Byte", _.toByte)
  val DoubleProvider     = new TextValueProvider[Double]("a Double", _.toDouble)
  val FloatProvider      = new TextValueProvider[Float]("a Float", _.toFloat)
  val BooleanProvider    = new TextValueProvider[Boolean]("a Boolean", boolean)
  val CharProvider       = new TextValueProvider[Char]("a Char", char)
  val BigIntProvider     = new TextValueProvider[BigInt]("a BigInt", NumberText.bigInt)
  val BigDecimalProvider = new TextValueProvider[BigDecimal]("a BigDecimal", NumberText.bigDecimal)

  /** In the order they are asked, after the application's. */
  val all: Seq[BuiltIn] = Seq(
    new BuiltIn(StringProvider, any),
    new BuiltIn(ByteArrayProvider, any),
    new BuiltIn(InputStreamProvider, any),
    new BuiltIn(StreamingOutputProvider, any),
    new BuiltIn(FormProvider, form),
    new BuiltIn(FormMapProvider, form),
    new BuiltIn(IntProvider, text),
    new BuiltIn(LongProvider, text),
    new BuiltIn(ShortProvider, text),
    new BuiltIn(ByteProvider, text),
    new BuiltIn(DoubleProvider, text),
    new BuiltIn(FloatProvider, text),
    new BuiltIn(BooleanProvider, text),
    new BuiltIn(CharProvider, text),
    new BuiltIn(BigIntProvider, text),
    new BuiltIn(BigDecimalProvider, text)
  )

  /** `Map[String, Seq[String]]`, the form's map: the arguments decide, which nearness does not compare. */
  def isFormMap(tpe: Type): Boolean =
    Types.is(tpe, Types.MapSym) && (tpe.typeArguments match
      case Seq(k, v) => Types.is(k, Types.StringSym) && Types.argumentOf(v, Types.SeqSym).exists(Types.is(_, Types.StringSym))
      case _         => false)

  def isForm(mediaType: MediaType): Boolean = mediaType.mainType == "application" && mediaType.subtype == "x-www-form-urlencoded"

  /** `a=1&b=x+y` as pairs: `+` is a space, escapes decoded. */
  def formPairs(text: String): Vector[(String, String)] =
    if text.isEmpty then Vector.empty
    else
      text.split('&').toVector.filter(_.nonEmpty).map { pair =>
        val eq = pair.indexOf('=')
        def decoded(s: String) = Uris.decode(s.replace('+', ' '))
        if eq < 0 then decoded(pair) -> "" else decoded(pair.substring(0, eq)) -> decoded(pair.substring(eq + 1))
      }

  def formText(fields: Seq[(String, String)]): String =
    fields.map((n, v) => Uris.encode(n) + "=" + Uris.encode(v)).mkString("&")
