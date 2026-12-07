package com.anjunar.scalaee.rs.json

import java.io.{InputStream, OutputStream}

import com.anjunar.scalaee.json.Json
import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.rs.common.{DeclaresMediaTypes, Streams, Text}
import com.anjunar.scalaee.rs.core.{Feature, FeatureContext, MediaType, MultivaluedMap}
import com.anjunar.scalaee.rs.ext.*

// scala-ee-jax-rs-json (docs/ARCHITECTURE.md 4.1, 7.3, 11.6): the JSON tree of scala-ee-json as an entity, both sides.

/** `Json` as `application/json` and every `+json` type, problem documents included. Nearness puts it before a
  * provider of every type, the mapper's, for `Json` itself (7.3).
  */
object JsonTreeProvider extends MessageBodyReader[Json], MessageBodyWriter[Json], DeclaresMediaTypes:
  private val JsonSym: SymbolId = summon[TypeToken[Json]].tpe.classSymbol.getOrElse(sys.error("no class symbol for Json"))

  /** What a writer of JSON produces, for 3.8 without `@Produces` (7.5): `application/json` first; any other type it
    * writes where `isWriteable` says so, every `+json` type among them.
    */
  val JsonTypes: Seq[MediaType] = Seq(MediaType.APPLICATION_JSON_TYPE, MediaType.WILDCARD_TYPE)

  override def produces: Seq[MediaType] = JsonTypes

  /** Whether a type is the JSON tree or one of its kinds the registry knows, whose provider this is. */
  def isTree(tpe: Type): Boolean = tpe.classSymbol.exists { s =>
    s == JsonSym || (Reflection.registry.typeInfo(s) match
      case Some(c: TypeInfo.ClassInfo) => c.baseTypes.exists(_.classSymbol.contains(JsonSym))
      case _                           => false)
  }

  def isReadable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean = isTree(tpe) && MediaType.isJson(mediaType)

  def readFrom(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: InputStream): Json =
    Json.parse(Streams.readText(entityStream, mediaType))

  def isWriteable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean = isTree(tpe) && MediaType.isJson(mediaType)

  def writeTo(value: Json, tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: OutputStream): Unit =
    val bytes = Text.encode(value.render, mediaType)
    entityStream.write(bytes, 0, bytes.length)

/** Registers the JSON tree's provider: `ClientBuilder.newBuilder.register(JsonFeature)`. */
object JsonFeature extends Feature:
  def configure(context: FeatureContext): Boolean =
    context.register(JsonTreeProvider)
    true
