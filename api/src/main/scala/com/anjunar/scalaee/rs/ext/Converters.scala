package com.anjunar.scalaee.rs.ext

import scala.annotation.StaticAnnotation
import scala.concurrent.Future

import com.anjunar.scalaee.reflection.{Annotation, Type}
import com.anjunar.scalaee.reflection.annotation.reflect

/** A provider class, found by discovery (9.1): a parameter converter's provider, a model validator; filters, entity
  * providers and exception mappers from RS2 on; parameter binders and the counterparts that wait from RS3 on. Ordered
  * by the family's `@Priority`, smaller first.
  */
@reflect final class Provider extends StaticAnnotation

/** Converts a parameter's string to its type and back (7.2). The client uses `toString` for a parameter it sends
  * (11.3). A `WebApplicationException` that `fromString` throws is answered as it is; any other is a value that does
  * not convert: 404 for a path, query or matrix parameter, 400 for the others.
  */
trait ParamConverter[T]:
  def fromString(value: String): T
  def toString(value: T): String

/** The counterpart of [[ParamConverter]] that waits (8.2): loads an entity by its id, say. A failed future is answered
  * as a `fromString` that threw.
  */
trait AsyncParamConverter[T]:
  def fromString(value: String): Future[T]
  def toString(value: T): String

/** Gives the converter of a parameter's type, or none (Spec 3.2, first in the order of 7.2). Asked once per parameter, at
  * deployment; the converter it gives is used for every request.
  */
trait ParamConverterProvider:
  def getConverter(tpe: Type, annotations: Seq[Annotation]): Option[ParamConverter[?]]

  /** The converter that waits, asked where [[getConverter]] gives none (8.2). The server's only: the client sends
    * with `toString` of a converter that does not wait.
    */
  def getAsyncConverter(tpe: Type, annotations: Seq[Annotation]): Option[AsyncParamConverter[?]] = None
