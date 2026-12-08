package com.anjunar.scalaee.rs.validation

import com.anjunar.scalaee.json.Json
import com.anjunar.scalaee.reflection.Annotation
import com.anjunar.scalaee.rs.core.{Feature, FeatureContext, Response, RuntimeType}
import com.anjunar.scalaee.rs.ext.{ExceptionMapper, ParameterValidator}
import com.anjunar.scalaee.rs.json.{ProblemDetails, ProblemDetailsProvider, ProblemInstances, ProblemTypes}
import com.anjunar.scalaee.rs.model.*
import com.anjunar.scalaee.validation.{ConstraintViolationException, PathNode, Valid, Validator, ValidatorFactory, Violation, Violations}

// scala-ee-jax-rs-validation (docs/ARCHITECTURE.md 4.1, 7.1 stage 6, 12.5): object validation of a request object, and
// nothing of method validation, as Validation's document asks of a REST layer (Val. 3.4).

/** Validates the entity parameter and the bean parameters that carry `@Valid` before the resource method is called
  * (stage 6), and answers `ConstraintViolationException`, thrown there or by the application (`violations.orThrow()`),
  * with 400 and a problem document whose `errors` are the violations in Validation's JSON form (Val. 7.3), which is the
  * mapper's form of a problem (JM 14.3): the same document the mapper's glue answers a document it refuses with (12.4).
  *
  * {{{
  * RestApplication.builder.register(ValidationFeature(validatorFactory.validator))
  * }}}
  *
  * The server's only: on a client it registers nothing. The application's mapper validates what it reads (JM 10), so a
  * `PreparedChange` or an entity the mapper reads needs no `@Valid`; the module is for command objects and bean
  * parameters that never pass the mapper.
  */
final class ValidationFeature private (validator: Validator, problemType: String) extends Feature:
  /** The `type` of the problem document; the application's `/problems/validation-failed` by default. */
  def problemType(problemType: String): ValidationFeature = new ValidationFeature(validator, problemType)

  def configure(context: FeatureContext): Boolean =
    if context.configuration.runtimeType != RuntimeType.SERVER then false
    else
      context.register(ProblemDetailsProvider)
      context.register(ProblemInstances)
      context.register(new ValidParameters(validator))
      context.register(new ViolationProblems(problemType))
      true

object ValidationFeature:
  def apply(validator: Validator): ValidationFeature = new ValidationFeature(validator, ProblemTypes.ValidationFailed)

  /** With the default factory's validator: the built-in messages, English. */
  def apply(): ValidationFeature = apply(ValidatorFactory.default.validator)

/** Stage 6 (7.1): `validator.validate(value)` for an entity or bean parameter with `@Valid`, and the violations thrown
  * as a `ConstraintViolationException`. A `null` value, an absent body, is not validated. At deployment, `@Valid` on a
  * parameter of another source is a problem: a converted string is checked by its converter, and what a binder supplies
  * by the binder (the mapper's prepared change by the mapper's validator).
  */
final class ValidParameters(validator: Validator) extends ParameterValidator, ModelValidator:
  def validates(method: ResourceMethod, parameter: ResourceParameter): Boolean =
    ValidParameters.isValid(parameter.annotations) && ValidParameters.validatable(parameter.source)

  def validate(value: Any, method: ResourceMethod, parameter: ResourceParameter): Unit =
    if value != null then validator.validate(value).orThrow()

  def validate(model: ResourceModel): Seq[DeploymentProblem] =
    for
      m <- model.methods
      p <- m.parameters
      if ValidParameters.isValid(p.annotations) && !ValidParameters.validatable(p.source)
    yield new DeploymentProblem(
      s"${m.name}: @Valid on the parameter '${p.name}' (${p.source.describe}), which is neither the entity nor a bean parameter; only those are validated (12.5)",
      Some(m.resource.descriptor),
      Some(m.method)
    )

  override def toString: String = "ValidParameters"

object ValidParameters:
  def isValid(annotations: Seq[Annotation]): Boolean = annotations.exists(_.instance.exists(_.isInstanceOf[Valid]))

  def validatable(source: ParameterSource): Boolean = source match
    case ParameterSource.Entity | ParameterSource.Bean(_, _, _) => true
    case _                                                     => false

/** `ConstraintViolationException` as 400: a problem document with the violations as `errors` (12.5). It replaces the
  * application's `BeanConstraintViolationExceptionMapper`.
  */
final class ViolationProblems(problemType: String = ProblemTypes.ValidationFailed) extends ExceptionMapper[ConstraintViolationException]:
  def toResponse(exception: ConstraintViolationException): Response =
    new ProblemDetails(400, problemType, "", Some(ProblemTypes.InvalidValues), None, Some(ViolationJson.of(exception.violations))).response

/** Violations in Validation's JSON form (Val. 7.3), which the mapper writes as problems (JM 14.3) and which
  * `MappedProblems` of the mapper's glue reads back: `path`, `code` `constraint`, `message`, `template`, `constraint`,
  * then `parameters` without `message` and `groups`, which every constraint has. The invalid value is left out, since
  * it may be a password (Val. 7.3). The rules are the mapper's (`FactoryValidator.problem`, `Problem.toJson`), written
  * here because this module does not depend on the mapper.
  */
object ViolationJson:
  def of(violations: Violations): Json = Json.Arr(violations.all.map(of))

  def of(v: Violation): Json =
    val path = v.path.nodes.map {
      case PathNode.Property(n) => Json.Str(n)
      case PathNode.Index(i)    => Json.Num(i)
      case PathNode.Key(k)      => Json.Str(String.valueOf(k))
      case PathNode.MapKey(k)   => Json.Str(String.valueOf(k))
    }
    val params = (v.parameters - "message" - "groups").toVector.sortBy(_._1).map((k, x) => k -> value(x))
    new Json.Obj(Vector(
      "path"       -> Json.Arr(path),
      "code"       -> Json.Str("constraint"),
      "message"    -> Json.Str(v.message),
      "template"   -> Json.Str(v.messageTemplate),
      "constraint" -> Json.Str(v.constraint.annotationClass.getName),
      "parameters" -> new Json.Obj(params)
    ))

  /** A parameter as JSON: numbers, booleans and strings as they are, an `Option`'s content, a class as its name, a
    * sequence as its elements in text, anything else as text: the same on every platform (Val. 7.3).
    */
  def value(v: Any): Json = v match
    case null                                   => Json.Null
    case s: String                              => Json.Str(s)
    case i: Int                                 => Json.Num(i)
    case l: Long                                => Json.Num(l)
    case s: Short                               => Json.Num(s.toInt)
    case b: Byte                                => Json.Num(b.toInt)
    case b: Boolean                             => if b then Json.True else Json.False
    case d: Double if !d.isNaN && !d.isInfinite => Json.Num(d)
    case f: Float if !f.isNaN && !f.isInfinite  => Json.Num(f)
    case b: BigInt                              => Json.Num(b)
    case b: BigDecimal                          => Json.Num(b)
    case b: java.math.BigDecimal                => Json.Num(BigDecimal(b))
    case b: java.math.BigInteger                => Json.Num(BigInt(b))
    case j: Json                                => j
    case Some(x)                                => value(x)
    case None                                   => Json.Null
    case c: Class[?]                            => Json.Str(c.getName)
    case a: Array[?]                            => Json.Str(a.iterator.map(text).mkString("[", ", ", "]"))
    case it: Iterable[?]                        => Json.Str(it.iterator.map(text).mkString("[", ", ", "]"))
    case other                                  => Json.Str(String.valueOf(other))

  private def text(v: Any): String = value(v) match
    case Json.Str(s) => s
    case j           => j.render
