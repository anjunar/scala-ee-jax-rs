package com.anjunar.scalaee.rs.rs0.client.mapper

import com.anjunar.scalaee.json.*
import com.anjunar.scalaee.json.mapper.{JsonMapper, MergeOptions, WriteOptions}
import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.rs.rs0.client.*
import com.anjunar.scalaee.rs.rs0.common.Types

/** The client's half of the glue to the mapper (ARCHITECTURE.md 11.6, 12.4): objects read and written through it, and
  * an answer merged into the object a call names with `mergeInto`.
  */
final class JsonMapperFeature(mapper: JsonMapper) extends Feature:
  private def handles(tpe: Type, mediaType: String): Boolean =
    ClientTypes.isJsonMedia(mediaType) && !Types.is(tpe, Types.StringSym) && !Types.is(tpe, ClientTypes.JsonSym)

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

  def providers: Seq[AnyRef] = Seq(Reader, Writer)

object JsonMapperFeature:
  def apply(mapper: JsonMapper): JsonMapperFeature = new JsonMapperFeature(mapper)
