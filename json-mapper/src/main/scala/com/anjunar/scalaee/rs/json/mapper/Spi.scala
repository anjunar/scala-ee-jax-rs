package com.anjunar.scalaee.rs.json.mapper

import scala.annotation.StaticAnnotation
import scala.concurrent.Future

import com.anjunar.scalaee.json.Json
import com.anjunar.scalaee.json.mapper.View
import com.anjunar.scalaee.reflection.Type
import com.anjunar.scalaee.reflection.annotation.reflect
import com.anjunar.scalaee.rs.container.ContainerRequestContext
import com.anjunar.scalaee.rs.ext.BindingContext
import com.anjunar.scalaee.rs.model.ResourceMethod

// The module's annotation and its SPIs (docs/ARCHITECTURE.md 12.4): the view of a method or a parameter, the loading of
// an entity by its id, the check of a change against its target, and the preparation of a call of the mapper.

/** An object that holds a view, for `@UseView` (12.1, F-RS0-1): an annotation's argument must be a stable object, and a
  * `val` of one is refused by Reflection's generator, so the view lives in an object of its own:
  * {{{
  * object FullPost extends ViewOf[BlogPost]:
  *   val view = View[BlogPost](_.title, _.text, _.tags, _.author, _.version)
  * }}}
  */
trait ViewOf[T]:
  def view: View[T]

  /** The object's name, for messages and the deployment report. */
  def name: String =
    val n = getClass.getName
    n.substring(n.lastIndexOf('.') + 1).stripSuffix("$")

/** The view an entity is read and written with (12.4, 11.6). On a resource method or a method of a `@RestClient` trait
  * it names the view of the result, and of the entity parameter or prepared change that has none of its own; on a
  * parameter it names that parameter's view. So a create may read a narrower view than it answers with:
  * `@UseView(FullPost) def create(@UseView(NewPost) change: PreparedChange[BlogPost]): BlogPost` (C50). Without a view
  * the mapper reads and writes what its binding and its access control allow.
  */
@reflect final class UseView(val value: ViewOf[?]) extends StaticAnnotation

/** Loads the entity behind an id, for a path or query parameter of an entity's type and for the target of a prepared
  * change (12.4). The application's over its persistence today, the ORM's integration later (12.7).
  */
trait EntityLoader:
  /** Whether this loader loads entities of the type; asked once per parameter, at deployment. */
  def handles(tpe: Type): Boolean

  /** The entity, or `None`, which the module answers with 404. */
  def load(tpe: Type, id: String): Option[Any]

  /** An entity's id as text: what a client sends for it and what a link names it by (11.3, 10.7). */
  def id(entity: Any): String

/** The counterpart of [[EntityLoader]] that waits (8.2): where the platform cannot block, a loader that reaches a
  * database is this one.
  */
trait AsyncEntityLoader:
  def handles(tpe: Type): Boolean
  def load(tpe: Type, id: String): Future[Option[Any]]
  def id(entity: Any): String

/** Checks a change against the entity it is made on, before the mapper prepares it (12.4, C47): the place for the
  * application's version check, which needs the document as it came (`EntityChanges` compares the client's
  * `version`). An exception rejects the request and is answered as one the resource method threw (7.6).
  */
trait ChangeCheck:
  def check(target: Any, document: Json, context: BindingContext): Unit

/** The counterpart of [[ChangeCheck]] that waits (8.2). */
trait AsyncChangeCheck:
  def check(target: Any, document: Json, context: BindingContext): Future[Unit]

/** One call of the mapper that a request is about to make, for [[CallPreparation]]. */
final class MapperCall(
    val request: ContainerRequestContext,
    val resource: ResourceMethod,
    /** `true` before a body is read, `false` before an entity is written. */
    val reads: Boolean,
    /** The declared type read or written: an entity parameter's, a prepared change's content, the method's result. */
    val tpe: Type,
    val view: Option[View[?]]
):
  override def toString: String = s"${if reads then "read" else "write"} ${tpe.show} for ${resource.name}${view.fold("")(_ => " with a view")}"

/** Prepares a call of the mapper (12.4, 12.6): runs before the body of a method that reads through the mapper is read,
  * in a request filter of the method, and before its entity is written, in a response filter. The Property Policy's
  * bridge prepares its facts here; an application without a policy registers none.
  */
trait CallPreparation:
  def prepare(call: MapperCall): Unit

/** The counterpart of [[CallPreparation]] that waits (8.2), for the bridge's `prepareAsync`. */
trait AsyncCallPreparation:
  def prepare(call: MapperCall): Future[Unit]
