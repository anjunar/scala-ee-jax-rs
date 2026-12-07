package com.anjunar.scalaee.rs.client.internal

import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.rs.client.{Cancellation, Form}
import com.anjunar.scalaee.rs.common.*
import com.anjunar.scalaee.rs.core.{MediaType, Response}
import com.anjunar.scalaee.rs.ext.*

/** The client's own types, compared by their class symbols. */
object ClientTypes:
  private def sym[T](using t: TypeToken[T]): SymbolId = t.tpe.classSymbol.getOrElse(sys.error("no class symbol: " + t.tpe.show))

  val ResponseSym: SymbolId     = sym[Response]
  val CancellationSym: SymbolId = sym[Cancellation]
  val FormSym: SymbolId         = sym[Form]

/** `String` as it is, whatever the media type. */
object StringProvider extends MessageBodyReader, MessageBodyWriter:
  def isReadable(tpe: Type, mediaType: String): Boolean                               = Types.is(tpe, Types.StringSym)
  def readFrom(tpe: Type, mediaType: String, body: String, context: ReadContext): Any = body
  def isWriteable(tpe: Type, mediaType: String): Boolean                              = Types.is(tpe, Types.StringSym)
  def writeTo(value: Any, tpe: Type, mediaType: String): String                       = value.asInstanceOf[String]

/** [[Form]] as `application/x-www-form-urlencoded`, both ways. */
object FormProvider extends MessageBodyReader, MessageBodyWriter:
  private def isForm(tpe: Type, mediaType: String): Boolean =
    Types.is(tpe, ClientTypes.FormSym) && MediaType.essence(mediaType) == MediaType.APPLICATION_FORM

  def isReadable(tpe: Type, mediaType: String): Boolean                               = isForm(tpe, mediaType)
  def readFrom(tpe: Type, mediaType: String, body: String, context: ReadContext): Any = Form(Uris.parseQuery(body.replace('+', ' ')))
  def isWriteable(tpe: Type, mediaType: String): Boolean                              = isForm(tpe, mediaType)

  def writeTo(value: Any, tpe: Type, mediaType: String): String =
    value.asInstanceOf[Form].fields.map((n, v) => Uris.encode(n) + "=" + Uris.encode(v)).mkString("&")

/** The providers every client has after its registered ones (11.6): no JSON here, that is `scala-ee-jax-rs-json`'s. */
object BuiltIn:
  val readers: Vector[MessageBodyReader] = Vector(StringProvider, FormProvider)
  val writers: Vector[MessageBodyWriter] = Vector(StringProvider, FormProvider)
