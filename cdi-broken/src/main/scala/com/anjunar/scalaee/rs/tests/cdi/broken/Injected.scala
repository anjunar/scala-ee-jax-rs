package com.anjunar.scalaee.rs.tests.cdi.broken

import java.io.{InputStream, OutputStream}

import com.anjunar.scalaee.cdi.context.Dependent
import com.anjunar.scalaee.reflection.{Annotation, Reflection, Type}
import com.anjunar.scalaee.rs.{GET, PUT, Path, PathParam}
import com.anjunar.scalaee.rs.core.{MediaType, MultivaluedMap}
import com.anjunar.scalaee.rs.ext.*

// F-C2-2: providers that are beans with an injected dependency and no constructor without parameters. A validation
// bootstrap cannot make them and leaves them out; what only they serve here (Audio's body both ways, Tone's
// conversion, Listener's binding) must not be reported as a problem of Sounds. What none of them serves is: Silence,
// which no writer writes. cdiValidateCheck looks for the one and not for the others.

final class Audio(val bytes: Array[Byte])
final class Tone(val hertz: Int)
final class Listener(val name: String)
final class Silence

@Dependent
class Studio:
  def name: String = "studio"

@Provider
final class AudioBody(studio: Studio) extends MessageBodyReader[Audio], MessageBodyWriter[Audio]:
  def isReadable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean = true
  def readFrom(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: InputStream): Audio =
    new Audio(entityStream.readAllBytes())
  def isWriteable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean = true
  def writeTo(value: Audio, tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: OutputStream): Unit =
    headers.putSingle("X-Studio", studio.name)
    entityStream.write(value.bytes)

@Provider
final class Tones(studio: Studio) extends ParamConverterProvider:
  def getConverter(tpe: Type, annotations: Seq[Annotation]): Option[ParamConverter[?]] =
    if tpe != Reflection.typeOf[Tone] then None
    else
      Some(new ParamConverter[Tone]:
        def fromString(value: String): Tone = new Tone(value.toInt)
        def toString(value: Tone): String   = value.hertz.toString)

@Provider
final class Listeners(studio: Studio) extends ParameterBinder[Listener]:
  def binds(tpe: Type, annotations: Seq[Annotation]): Boolean = tpe == Reflection.typeOf[Listener]
  def bind(context: BindingContext): Listener                 = new Listener(studio.name)

@Path("sounds")
class Sounds:
  @GET @Path("{tone}") def play(@PathParam("tone") tone: Tone, listener: Listener): Audio = new Audio(Array.fill(tone.hertz)(0))
  @PUT def store(audio: Audio): Unit                                                      = ()
  @GET @Path("quiet") def quiet(): Silence                                                = new Silence
