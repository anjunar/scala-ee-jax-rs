package com.anjunar.scalaee.rs.tests.server.one

import scala.annotation.StaticAnnotation

import com.anjunar.scalaee.reflection.annotation.reflect
import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.container.*
import com.anjunar.scalaee.rs.core.*
import com.anjunar.scalaee.rs.ext.Provider

// 1.1's one API for the server and the client (the stack plan's A-RS8 to A-RS12, the owner's decision of 2026-12-08):
// a trait declares the service, its path, its media types and its methods; the server implements it, a client calls it.
// A-RS8: the @Path of a trait counts for the class that implements it (5.3).

@reflect @NameBinding final class Stamped extends StaticAnnotation

/** Bound by name to whatever carries @Stamped, here the trait. */
@Provider @Stamped class Stamp extends ContainerResponseFilter:
  def filter(request: ContainerRequestContext, response: ContainerResponseContext): Unit = response.headers.putSingle("X-Stamp", "trait")

/** The service: everything of the API on the trait. */
@Path("one/notes") @Produces("text/plain") @Stamped
trait NotesApi:
  @GET @Path("{id}") def read(@PathParam id: Int): String
  @POST @Consumes("text/plain") def create(text: String): Response

/** The server's side: no annotation of its own. */
class Notes extends NotesApi:
  def read(id: Int): String         = s"note $id"
  def create(text: String): Response = Response.status(201).entity(s"created '$text'").build()

/** The path and the media type on a parent trait. */
@Path("one/tags") @Produces("text/plain") trait Tagged
trait TagsApi extends Tagged:
  @GET def all(): String

class Tags extends TagsApi:
  def all(): String = "a,b"

/** The same path on the class and on its trait, written otherwise: one path. The class's own @Produces comes first. */
@Path("one/same") @Produces("text/plain") trait SameApi:
  @GET def get(): String

@Path("/one/same/") @Produces("text/html") class Same extends SameApi:
  def get(): String = "<b>same</b>"

/** An abstract class that implements the trait: no root resource class. */
abstract class AbstractNotes extends NotesApi

// Deployment problems: a resource class has one path.

@Path("one/left") trait LeftApi:
  @GET def left(): String

@Path("one/right") trait RightApi:
  @GET @Path("r") def right(): String

class Both extends LeftApi, RightApi:
  def left(): String  = "left"
  def right(): String = "right"

@Path("one/own") class Own extends NotesApi:
  def read(id: Int): String         = s"own $id"
  def create(text: String): Response = Response.ok().build()
