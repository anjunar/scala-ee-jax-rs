package com.anjunar.stack.platform.persistence

import java.util.UUID

import scala.collection.mutable

import com.anjunar.scalaee.json.Json
import com.anjunar.scalaee.rs.ext.BindingContext
import com.anjunar.scalaee.json.mapper.spi.{EntityResolver, ReferenceRequest, Resolution}
import com.anjunar.scalaee.reflection.{ClassDescriptor, Reflection, Type}
import com.anjunar.scalaee.rs.json.mapper.{ChangeCheck, EntityLoader}
import com.anjunar.stack.platform.Events
import com.anjunar.stack.platform.process.{ProcessRejected, Rejection}

// Stand-in: the application's JPA entities, EntityManager and EntityChanges, as one map of entities by id.

/** The application's `AbstractEntity`: a UUID and an optimistic version. */
abstract class AbstractEntity:
  var id: UUID      = Repository.nextId()
  var version: Long = 0L

object Repository:
  private val entities = mutable.LinkedHashMap.empty[UUID, AbstractEntity]
  private var counter  = 0L

  /** Ids in order, readable in a log: `00000000-0000-0000-0000-000000000001`. */
  def nextId(): UUID =
    counter += 1
    new UUID(0L, counter)

  def reset(): Unit =
    entities.clear()
    counter = 0L

  def persist[E <: AbstractEntity](entity: E): E =
    entities(entity.id) = entity
    entity

  def remove(entity: AbstractEntity): Unit =
    val _ = entities.remove(entity.id)

  def find(id: UUID): Option[AbstractEntity] = entities.get(id)

  def all[E <: AbstractEntity](using c: scala.reflect.ClassTag[E]): Vector[E] =
    entities.values.collect { case e: E => e }.toVector

  def parse(id: String): Option[UUID] =
    try Some(UUID.fromString(id))
    catch case _: IllegalArgumentException => None

/** The class of an entity, as the module's loader and the mapper's resolver ask. */
private def entityClass(tpe: Type): Option[ClassDescriptor[?]] =
  val base = Reflection.registry.forClass(classOf[AbstractEntity])
  tpe.classSymbol.flatMap(Reflection.registry.bySymbol).filter(d => base.exists(d.isSubclassOf))

/** The module's [[EntityLoader]] (docs/ARCHITECTURE.md 12.4): an entity of the declared class by the id in the path. */
final class RepositoryLoader extends EntityLoader:
  def handles(tpe: Type): Boolean = entityClass(tpe).isDefined
  def load(tpe: Type, id: String): Option[Any] =
    val d = entityClass(tpe)
    Repository.parse(id).flatMap(Repository.find).filter(e => d.exists(_.isInstance(e)))
  def id(entity: Any): String = entity match
    case e: AbstractEntity => e.id.toString
    case other             => String.valueOf(other)

/** The mapper's resolver (JM 9.4): a reference to a stored entity is that entity, one the request names anew is new. */
final class RepositoryResolver extends EntityResolver:
  def resolve(requests: Seq[ReferenceRequest]): Seq[Resolution] =
    requests.map { r =>
      Repository.parse(r.id.toString).flatMap(Repository.find) match
        case Some(e) => Resolution.Existing(e)
        case None    => r.held.fold(Resolution.New)(Resolution.Existing(_))
    }

/** The application's `EntityChanges`: a change of a stored entity names the version it was made on (C47). */
final class EntityChanges extends ChangeCheck:
  def check(target: Any, document: Json, context: BindingContext): Unit = (target, document) match
    case (e: AbstractEntity, Json.Obj(members)) if Repository.find(e.id).exists(_ eq e) =>
      members.toMap.get("version") match
        case Some(Json.Num(v)) if v != e.version.toString =>
          throw new ProcessRejected(Rejection.VersionConflict, s"version $v, but the stored one is ${e.version}")
        case Some(_) => Events.add(s"version ${e.version} checked")
        case None    => throw new ProcessRejected(Rejection.ValidationFailed, "a change names the version it was made on")
    case _ =>
