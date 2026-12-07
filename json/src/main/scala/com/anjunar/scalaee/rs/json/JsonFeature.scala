package com.anjunar.scalaee.rs.json

import com.anjunar.scalaee.json.Json
import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.rs.core.{Feature, MediaType}
import com.anjunar.scalaee.rs.ext.*

// scala-ee-jax-rs-json (docs/ARCHITECTURE.md 4.1, 7.3): the JSON tree of scala-ee-json as an entity, both sides.

/** `Json` as `application/json` and every `+json` type, problem documents included. */
object JsonTreeProvider extends MessageBodyReader, MessageBodyWriter:
  private val JsonSym: SymbolId = summon[TypeToken[Json]].tpe.classSymbol.getOrElse(sys.error("no class symbol for Json"))

  /** Whether a type is the JSON tree, whose own provider this is. */
  def isTree(tpe: Type): Boolean = tpe.classSymbol.contains(JsonSym)

  def isReadable(tpe: Type, mediaType: String): Boolean                               = isTree(tpe) && MediaType.isJson(mediaType)
  def readFrom(tpe: Type, mediaType: String, body: String, context: ReadContext): Any = Json.parse(body)
  def isWriteable(tpe: Type, mediaType: String): Boolean                              = isTree(tpe) && MediaType.isJson(mediaType)
  def writeTo(value: Any, tpe: Type, mediaType: String): String                       = value.asInstanceOf[Json].render

/** Registers the JSON tree's provider: `ClientBuilder.newBuilder.register(JsonFeature)`. */
object JsonFeature extends Feature:
  def providers: Seq[AnyRef] = Seq(JsonTreeProvider)
