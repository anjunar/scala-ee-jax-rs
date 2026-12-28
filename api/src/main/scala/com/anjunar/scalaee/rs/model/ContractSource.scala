package com.anjunar.scalaee.rs.model

import com.anjunar.scalaee.reflection.{ClassDescriptor, ClassRegistry, Method, ObjectDescriptor, Reflection, Type}
import com.anjunar.scalaee.reflection.annotation.reflect
import com.anjunar.scalaee.rs.core.MediaType

/** A route of a contract, selected by its method signature. Explicit bindings can override the default parameter
  * conventions; the applicable media types are inherited from the contract where they are absent.
  */
final case class RouteDefinition(
    httpMethod: String,
    path: String,
    method: String,
    parameterNames: Vector[String],
    parameterTypes: Vector[Type],
    bindings: Map[String, ParameterSource] = Map.empty,
    consumes: Option[Vector[String]] = None,
    produces: Option[Vector[String]] = None,
    position: String = ""
):
  def matches(m: Method[?]): Boolean = method == m.name && parameterTypes == m.parameters.map(_.tpe).toVector

/** The second source of resource-model declarations. Objects implementing this trait are Reflection roots, so the
  * same contract is discoverable in a server and in a Scala.js client under the Annotated scope.
  */
@reflect trait ContractSource:
  def descriptor: ClassDescriptor[?]
  def basePath: String
  def routes: Vector[RouteDefinition]
  def consumes: Vector[String] = Vector(MediaType.APPLICATION_JSON)
  def produces: Vector[String] = Vector(MediaType.APPLICATION_JSON)

object ContractSource:
  def discovered(registry: ClassRegistry = Reflection.registry): Vector[ContractSource] =
    registry.subtypesOf[ContractSource].collect {
      case descriptor: ObjectDescriptor[?] => descriptor.instance.asInstanceOf[ContractSource]
    }.toVector

  def forClass(d: ClassDescriptor[?], definitions: Seq[ContractSource]): Vector[ContractSource] =
    definitions.iterator.filter(s => d.id == s.descriptor.id || d.isSubclassOf(s.descriptor)).toVector

  def forClass(d: ClassDescriptor[?]): Vector[ContractSource] = forClass(d, discovered())

  def forMethod(m: Method[?], definitions: Seq[ContractSource]): Vector[(ContractSource, RouteDefinition)] =
    definitions.iterator.flatMap { source =>
      source.routes.iterator.filter(_.matches(m)).map(source -> _)
    }.toVector
