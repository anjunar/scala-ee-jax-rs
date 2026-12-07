package com.anjunar.scalaee.rs.json.mapper

import com.anjunar.scalaee.json.Json
import com.anjunar.scalaee.json.mapper.{JsonMapper, MergeOptions, WriteOptions}
import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.rs.client.InvocationBuilder
import com.anjunar.scalaee.rs.common.Types
import com.anjunar.scalaee.rs.core.{Feature, MediaType}
import com.anjunar.scalaee.rs.ext.*
import com.anjunar.scalaee.rs.json.JsonTreeProvider

/** The client's half of the glue to the mapper (docs/ARCHITECTURE.md 11.6, 12.4): objects read and written through
  * it as JSON, and an answer merged into the object a call names with `mergeInto`. The mapper's policy is the
  * application's: the feature takes the mapper as it is built.
  *
  * Registers the JSON tree's provider too, which comes first for `Json` itself.
  */
final class JsonMapperFeature(mapper: JsonMapper) extends Feature:
  private def handles(tpe: Type, mediaType: String): Boolean =
    MediaType.isJson(mediaType) && !Types.is(tpe, Types.StringSym) && !JsonTreeProvider.isTree(tpe)

  private object Reader extends MessageBodyReader:
    def isReadable(tpe: Type, mediaType: String): Boolean = handles(tpe, mediaType)
    def readFrom(tpe: Type, mediaType: String, body: String, context: ReadContext): Any =
      val json = Json.parse(body)
      context.properties.get(InvocationBuilder.MergeTarget) match
        case Some(target) => mapper.prepare(json, target, tpe, null, MergeOptions.default).orThrow().apply().target
        case None         => mapper.read[Any](json)(using new TypeToken[Any](tpe))

  private object Writer extends MessageBodyWriter:
    def isWriteable(tpe: Type, mediaType: String): Boolean        = handles(tpe, mediaType)
    def writeTo(value: Any, tpe: Type, mediaType: String): String = mapper.write(value, tpe, null, WriteOptions.default).render

  def providers: Seq[AnyRef] = Seq(JsonTreeProvider, Reader, Writer)

object JsonMapperFeature:
  def apply(mapper: JsonMapper): JsonMapperFeature = new JsonMapperFeature(mapper)
