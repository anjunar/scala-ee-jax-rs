package com.anjunar.scalaee.rs.runtime.internal

import java.util.UUID

import scala.concurrent.Future

import com.anjunar.scalaee.reflection.{SymbolId, Type, TypeToken}
import com.anjunar.scalaee.rs.container.{AsyncResponse, ResourceInfo}
import com.anjunar.scalaee.rs.core.{Application, Configuration, Cookie, HttpHeaders, Request, Response, SecurityContext, UriInfo}
import com.anjunar.scalaee.rs.ext.Providers
import com.anjunar.scalaee.rs.sse.EventStream

/** The types the runtime's plans recognise, by their class symbols: decided at deployment, never by a type test on a
  * value (5.5, C37).
  */
object Types:
  private def sym[T](using t: TypeToken[T]): SymbolId = t.tpe.classSymbol.getOrElse(sys.error("no class symbol: " + t.tpe.show))

  val StringSym: SymbolId     = sym[String]
  val IntSym: SymbolId        = sym[Int]
  val LongSym: SymbolId       = sym[Long]
  val ShortSym: SymbolId      = sym[Short]
  val ByteSym: SymbolId       = sym[Byte]
  val DoubleSym: SymbolId     = sym[Double]
  val FloatSym: SymbolId      = sym[Float]
  val BooleanSym: SymbolId    = sym[Boolean]
  val CharSym: SymbolId       = sym[Char]
  val BigIntSym: SymbolId     = sym[BigInt]
  val BigDecimalSym: SymbolId = sym[BigDecimal]
  val UuidSym: SymbolId       = sym[UUID]
  val UnitSym: SymbolId       = sym[Unit]
  val AnySym: SymbolId        = sym[Any]
  val AnyRefSym: SymbolId     = sym[AnyRef]
  val ArraySym: SymbolId      = sym[Array[Byte]]
  val OptionSym: SymbolId     = sym[Option[Any]]
  val SeqSym: SymbolId        = sym[Seq[Any]]
  val ListSym: SymbolId       = sym[List[Any]]
  val VectorSym: SymbolId     = sym[Vector[Any]]
  val SetSym: SymbolId        = sym[Set[Any]]
  val JavaOptionalSym: SymbolId = sym[java.util.Optional[Any]]
  val JavaListSym: SymbolId     = sym[java.util.List[Any]]
  val JavaSetSym: SymbolId      = sym[java.util.Set[Any]]
  val MapSym: SymbolId        = sym[Map[Any, Any]]
  val FutureSym: SymbolId     = sym[Future[Any]]
  val EventStreamSym: SymbolId = sym[EventStream[Any]]
  val ResponseSym: SymbolId   = sym[Response]
  val CookieSym: SymbolId     = sym[Cookie]
  val AsyncResponseSym: SymbolId = sym[AsyncResponse]
  val InputStreamSym: SymbolId   = sym[java.io.InputStream]

  val UriInfoSym: SymbolId         = sym[UriInfo]
  val HttpHeadersSym: SymbolId     = sym[HttpHeaders]
  val RequestSym: SymbolId         = sym[Request]
  val SecurityContextSym: SymbolId = sym[SecurityContext]
  val ResourceInfoSym: SymbolId    = sym[ResourceInfo]
  val ConfigurationSym: SymbolId   = sym[Configuration]
  val ApplicationSym: SymbolId     = sym[Application]
  val ProvidersSym: SymbolId       = sym[Providers]

  /** The context types a `@Context` parameter may have (7.2). */
  val contextTypes: Seq[SymbolId] = Seq(UriInfoSym, HttpHeadersSym, RequestSym, SecurityContextSym, ResourceInfoSym, ConfigurationSym, ApplicationSym, ProvidersSym)

  def is(tpe: Type, symbol: SymbolId): Boolean = tpe.classSymbol.contains(symbol)

  /** The argument of `Option[X]`, `Seq[X]`, `Future[X]` and the like. */
  def argumentOf(tpe: Type, symbol: SymbolId): Option[Type] =
    if is(tpe, symbol) && tpe.typeArguments.size == 1 then Some(tpe.typeArguments.head) else None

  /** `Array[Byte]`. */
  def isBytes(tpe: Type): Boolean = argumentOf(tpe, ArraySym).exists(is(_, ByteSym))
