package com.anjunar.scalaee.rs.json.mapper

import java.io.{InputStream, OutputStream}

import com.anjunar.scalaee.json.Json
import com.anjunar.scalaee.json.mapper.{JsonMapper, MergeOptions, WriteOptions}
import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.rs.client.InvocationBuilder
import com.anjunar.scalaee.rs.common.{DeclaresMediaTypes, Streams, Text, Types}
import com.anjunar.scalaee.rs.core.{Feature, FeatureContext, MediaType, MultivaluedMap}
import com.anjunar.scalaee.rs.ext.*
import com.anjunar.scalaee.rs.json.JsonTreeProvider

/** The client's half of the glue to the mapper (docs/ARCHITECTURE.md 11.6, 12.4): objects read and written through
  * it as JSON, and an answer merged into the object a call names with `mergeInto`, by a reader interceptor, since a
  * reader only creates. The mapper's policy is the application's: the feature takes the mapper as it is built.
  *
  * Registers the JSON tree's provider too, which nearness puts first for `Json` itself (7.3).
  */
final class JsonMapperFeature(mapper: JsonMapper) extends Feature:
  private def handles(tpe: Type, mediaType: MediaType): Boolean =
    MediaType.isJson(mediaType) && !Types.is(tpe, Types.StringSym) && !JsonTreeProvider.isTree(tpe)

  private object Reader extends MessageBodyReader[Any]:
    def isReadable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean = handles(tpe, mediaType)

    def readFrom(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: InputStream): Any =
      mapper.read[Any](Json.parse(Streams.readText(entityStream, mediaType)))(using new TypeToken[Any](tpe))

  private object Writer extends MessageBodyWriter[Any], DeclaresMediaTypes:
    override def produces: Seq[MediaType] = JsonTreeProvider.JsonTypes

    def isWriteable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean = handles(tpe, mediaType)

    def writeTo(value: Any, tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: OutputStream): Unit =
      val bytes = Text.encode(mapper.write(value, tpe, null, WriteOptions.default).render, mediaType)
      entityStream.write(bytes, 0, bytes.length)

  /** `mergeInto` (11.6): where the call names an object of the type being read, the answer is merged into it, and the
    * reader is not asked.
    */
  private object Merge extends ReaderInterceptor:
    private def conforms(target: Any, tpe: Type): Boolean = (target, tpe.classSymbol) match
      case (t: AnyRef, Some(s)) => Reflection.registry.forClass(t.getClass).exists(_.baseTypes.exists(_.classSymbol.contains(s)))
      case _                    => false

    def aroundReadFrom(context: ReaderInterceptorContext): Any =
      context.property(InvocationBuilder.MergeTarget) match
        case Some(target) if handles(context.tpe, context.mediaType) && conforms(target, context.tpe) =>
          val json = Json.parse(Streams.readText(context.inputStream, context.mediaType))
          mapper.prepare(json, target, context.tpe, null, MergeOptions.default).orThrow().apply().target
        case _ => context.proceed()

  def configure(context: FeatureContext): Boolean =
    context.register(JsonTreeProvider)
    context.register(Reader)
    context.register(Writer)
    context.register(Merge)
    true

object JsonMapperFeature:
  def apply(mapper: JsonMapper): JsonMapperFeature = new JsonMapperFeature(mapper)
