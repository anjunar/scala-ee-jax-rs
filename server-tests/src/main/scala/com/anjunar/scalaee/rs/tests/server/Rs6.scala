package com.anjunar.scalaee.rs.tests.server.rs6

import java.io.{IOException, InputStream}

import com.anjunar.scalaee.reflection.{Annotation, Type}
import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.common.Streams
import com.anjunar.scalaee.rs.core.*
import com.anjunar.scalaee.rs.ext.*

// RS6's scenario `rs6-readers` (docs/rs6/report.md): what a reader throws and the exception mappers (F-RS5-1, C117), the
// requests that spikes/resteasy-compare's corpus sends to RESTEasy as well.

final case class Note(text: String)

/** What the reader of notes throws for a note it refuses; [[RefusedMapper]] maps it. */
final class RefusedNote(message: String) extends RuntimeException(message)

@Provider @Consumes("text/x-note")
class NoteReader extends MessageBodyReader[Note]:
  def isReadable(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): Boolean = true

  def readFrom(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, headers: MultivaluedMap[String, String], entityStream: InputStream): Note =
    Streams.readText(entityStream, mediaType) match
      case "refused"       => throw new RefusedNote("a refused note")
      case "unprocessable" => throw new WebApplicationException(Response.status(422).entity("not a note").mediaType("text/plain").build())
      case "broken"        => throw new IllegalArgumentException("a broken note")
      case "io"            => throw new IOException("the note stopped")
      case text            => Note(text)

@Provider class RefusedMapper extends ExceptionMapper[RefusedNote]:
  def toResponse(e: RefusedNote): Response = Response.status(409).entity(s"mapped: ${e.getMessage}").mediaType("text/plain").build()

@Path("rs6/notes") class NoteResource:
  @POST @Consumes("text/x-note") @Produces("text/plain") def post(note: Note): String = s"note ${note.text}"
