package com.anjunar.scalaee.rs.ext

import scala.annotation.StaticAnnotation

import com.anjunar.scalaee.reflection.{Annotation, Type}
import com.anjunar.scalaee.reflection.annotation.reflect

/** A provider class, found by discovery (9.1): a parameter converter's provider, a model validator; filters, entity
  * providers and exception mappers from RS2 on. Ordered by the family's `@Priority`, smaller first.
  */
@reflect final class Provider extends StaticAnnotation

/** Converts a parameter's string to its type and back (7.2). The client uses `toString` for a parameter it sends
  * (11.3). A `WebApplicationException` that `fromString` throws is answered as it is; any other is a value that does
  * not convert: 404 for a path, query or matrix parameter, 400 for the others.
  */
trait ParamConverter[T]:
  def fromString(value: String): T
  def toString(value: T): String

/** Gives the converter of a parameter's type, or none (Spec 3.2, first in the order of 7.2). Asked once per parameter, at
  * deployment; the converter it gives is used for every request.
  */
trait ParamConverterProvider:
  def getConverter(tpe: Type, annotations: Seq[Annotation]): Option[ParamConverter[?]]
