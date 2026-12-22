package com.anjunar.scalaee.rs.tests.cdi.json

import java.io.{InputStream, OutputStream}

import com.anjunar.scalaee.cdi.inject.{Inject, Produces, Singleton}
import com.anjunar.scalaee.json.Json
import com.anjunar.scalaee.json.mapper.{JsonMapper, PreparedChange, View}
import com.anjunar.scalaee.json.mapper.cdi.JsonMapperCustomizer
import com.anjunar.scalaee.json.mapper.spi.{AccessControl, JsonCodec}
import com.anjunar.scalaee.property.Property
import com.anjunar.scalaee.reflection.{Annotation, Type}
import com.anjunar.scalaee.reflection.annotation.unreflected
import com.anjunar.scalaee.rs.{Consumes, GET, POST, PUT, Path, PathParam, Produces as Answers}
import com.anjunar.scalaee.rs.core.{Feature, FeatureContext, MediaType, MultivaluedMap}
import com.anjunar.scalaee.rs.ext.{MessageBodyReader, MessageBodyWriter, Provider}
import com.anjunar.scalaee.rs.json.mapper.{EntityLoader, JsonMapperFeature, UseView, ViewOf}

// C171 (docs/ARCHITECTURE.md 12.3, 12.4): an application whose JSON feature has the mapper injected, as one with a
// session has it, so that a validation bootstrap leaves the feature out. Its contracts are wrong on purpose where the
// name says so: a type the mapper has no JSON form for, below a result, in a body, in a class's type argument. The
// rest of them is right and must not be reported: the form a customizer gives, a type a left-out writer writes, a
// method that answers no JSON, a controller whose type parameter is bound below.

/** What the mapper maps. */
class Card:
  val id: Property[String]    = Property("")
  val title: Property[String] = Property("")

/** With a member without a JSON form. */
class Draft:
  val id: Property[String]          = Property("")
  val text: Property[StringBuilder] = Property(new StringBuilder)

final class Page[T](val items: Seq[T], val total: Int)

/** Not described, so it has no JSON form but the codec of [[Codecs]]. */
@unreflected final class Stamp(val text: String)
class Letter:
  val stamp: Property[Stamp] = Property(new Stamp(""))

/** Not described; [[InkBody]] writes it and [[InkIntake]] reads it, two providers left out like the feature. */
@unreflected final class Ink

object DraftId extends ViewOf[Draft]:
  val view: View[Draft] = View[Draft](_.id)

/** The feature as an application with a database has it: its loader needs the session. */
class Desk:
  def find(id: String): Option[Card] = None

@Singleton
class Beans:
  @Produces @Singleton def access: AccessControl = throw new IllegalStateException("a validation makes no access control")
  @Produces @Singleton def desk: Desk            = throw new IllegalStateException("a validation opens no desk")

@Provider
class JsonBodies @Inject() (mapper: JsonMapper, desk: Desk) extends Feature:
  override def configure(context: FeatureContext): Boolean = JsonMapperFeature(mapper).loader(new Cards(desk)).configure(context)

class Cards(desk: Desk) extends EntityLoader:
  def handles(tpe: Type): Boolean                = tpe == com.anjunar.scalaee.reflection.Reflection.typeOf[Card]
  def load(tpe: Type, id: String): Option[Any]   = desk.find(id)
  def id(entity: Any): String                    = entity.asInstanceOf[Card].id.get

@Singleton
class Codecs extends JsonMapperCustomizer:
  def customize(builder: JsonMapper.Builder): Unit = { val _ = builder.codec[Stamp](StampCodec) }

object StampCodec extends JsonCodec[Stamp]:
  def encode(value: Stamp): Json = Json.Str(value.text)
  def decode(json: Json): Either[String, Stamp] = json match
    case Json.Str(s) => Right(new Stamp(s))
    case _           => Left("a stamp is a text")

@Provider
class InkBody @Inject() (desk: Desk) extends MessageBodyWriter[Ink]:
  def isWriteable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean = true
  def writeTo(value: Ink, tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: OutputStream): Unit = ()

@Provider
class InkIntake @Inject() (desk: Desk) extends MessageBodyReader[Ink]:
  def isReadable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean = true
  def readFrom(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: InputStream): Ink = new Ink

@Path("cards")
class CardController:
  @GET def list(): Seq[Card]                                                             = Nil
  @GET @Path("{id}") def read(@PathParam("id") card: Card): Card                         = card
  @PUT @Path("{id}") def save(@PathParam("id") stored: Card, body: Card): Card           = body
  @POST @Path("{id}") def change(@PathParam("id") change: PreparedChange[Card]): Unit    = ()
  @GET @Path("letter") @Answers("application/json") def letter(): Letter                 = new Letter
  @GET @Path("ink") def ink(): Ink                                                       = new Ink
  @PUT @Path("ink") def pour(ink: Ink): Unit                                             = ()
  @GET @Path("ink.json") @Answers("application/json") def inkAsJson(): Option[Ink]       = None

@Path("drafts")
class DraftController:
  @GET def wrongList(): Page[Draft]                                                      = new Page(Nil, 0)
  @GET @Path("{id}") def wrongRead(@PathParam("id") id: String): Option[Draft]           = None
  @GET @Path("{id}/id") @UseView(DraftId) def wrongView(@PathParam("id") id: String): Draft = new Draft
  @POST @Consumes("application/json") def wrongBody(draft: Draft): Unit                  = ()
  @GET @Path("{id}/text") @Answers("text/plain") def text(@PathParam("id") id: String): String = ""

/** A controller for any class: what `T` is, the class below says. */
abstract class Crud[T]:
  @GET def all(): Seq[T]                                                                 = Nil
  @GET @Path("first") def first(): Option[T]                                             = None
  @POST def add(value: T): Unit                                                          = ()

@Path("crud/cards")
class CardCrud extends Crud[Card]

/** The same for a class the mapper cannot map. */
@Path("crud/drafts")
class WrongCrud extends Crud[Draft]
