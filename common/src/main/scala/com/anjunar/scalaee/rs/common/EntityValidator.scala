package com.anjunar.scalaee.rs.common

import com.anjunar.scalaee.reflection.Type
import com.anjunar.scalaee.rs.model.{DeploymentProblem, ResourceModel}

/** A `ModelValidator` of this project that also sees the readers and writers the deployment chooses among (9.4; since
  * 1.2): the JSON mapper's feature, which asks whether the mapper maps the types its own reader and writer get (12.4).
  * The deployment calls this beside `ModelValidator.validate`.
  */
trait EntityValidator:
  def validateEntities(model: ResourceModel, entities: EntityProviders): Seq[EntityProblem]

/** A problem of the types that are read and written, with every use it stands for: a validation bootstrap leaves the
  * problem out where providers that it could not make may be the readers and the writers of all of them (12.3, F-C2-2).
  */
final class EntityProblem(val problem: DeploymentProblem, val uses: Seq[EntityUse])

/** A type that is read, as a method's entity, or written, as its result. */
final class EntityUse(val tpe: Type, val reads: Boolean)
