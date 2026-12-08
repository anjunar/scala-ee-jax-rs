package com.anjunar.scalaee.rs.ext

import java.io.InputStream

import scala.concurrent.Future

import com.anjunar.scalaee.reflection.{Annotation, Type}
import com.anjunar.scalaee.rs.container.ResourceInfo
import com.anjunar.scalaee.rs.core.{HttpHeaders, MediaType, SecurityContext, UriInfo}
import com.anjunar.scalaee.rs.model.{ResourceMethod, ResourceParameter}

// Parameter binders (docs/ARCHITECTURE.md 7.2, 10.7): this project's addition to Jakarta REST, in the role of
// RESTEasy's ContextInjector. A binder supplies a parameter from the request as a whole, where one converted string is
// not enough: a loaded entity and the body read into it, a prepared change.

/** Supplies a parameter of type `T` from the whole request (7.2, 10.7). A binder is a provider; at deployment each
  * parameter is offered to the binders by priority before its annotations are read for a source, and the first that
  * [[binds]] it binds it at every request. `@Context`, `@BeanParam` and `@Suspended` parameters are not offered.
  * An exception is answered as one the resource method threw (7.6).
  */
trait ParameterBinder[T]:
  /** Whether this binder supplies a parameter of this type with these annotations; asked once, at deployment. */
  def binds(tpe: Type, annotations: Seq[Annotation]): Boolean

  def bind(context: BindingContext): T

/** The counterpart of [[ParameterBinder]] that waits (8.2): load the target, read the body, prepare the change. */
trait AsyncParameterBinder[T]:
  def binds(tpe: Type, annotations: Seq[Annotation]): Boolean

  def bind(context: BindingContext): Future[T]

/** A resource method's parameter as declared, before deployment decides where its value comes from (since 1.1;
  * 10.7): what a [[MethodBinder]] is offered. Its annotations are the effective ones (5.3).
  */
final class DeclaredParameter private[rs] (val index: Int, val name: String, val tpe: Type, val annotations: Seq[Annotation]):
  override def toString: String = s"$name: ${tpe.show}"

/** Mixed into a [[ParameterBinder]] or an [[AsyncParameterBinder]] that decides with the parameter's method in view
  * (since 1.1; 10.7): a resource method's parameter is offered with the method's HTTP method and every parameter the
  * method declares, and this is asked instead of `binds(tpe, annotations)`, which still decides for a constructor's
  * and a bean's parameters. The JSON mapper's feature binds the body that changes a stored entity this way, where
  * another parameter of the method names the entity (12.4; the stack plan's A-RS11).
  */
trait MethodBinder:
  /** Whether this binder supplies `parameter`, one of `parameters`, of a method of `httpMethod`; asked once, at
    * deployment.
    */
  def binds(httpMethod: String, parameter: DeclaredParameter, parameters: Seq[DeclaredParameter]): Boolean

/** What a binder sees: the parameter, the matched resource method, the request with its body read whole (8.5). */
trait BindingContext:
  /** The parameter to bind: its name, its type, its annotations; a `@PathParam` on it names the variable it reads. */
  def parameter: ResourceParameter

  def resourceInfo: ResourceInfo

  /** The path with the template's values, the query. */
  def uriInfo: UriInfo

  def headers: HttpHeaders

  def securityContext: SecurityContext

  /** The body's media type, where the request names one. */
  def mediaType: Option[MediaType]

  def hasEntity: Boolean

  /** The body's bytes, whole; empty without one. */
  def entity: Array[Byte]

  /** The body as a stream over memory. */
  def entityStream: InputStream

  /** The application's providers, to read the body with a reader. */
  def providers: Providers

  /** The request's properties, as its filters set them. */
  def property(name: String): Option[Any]

/** Object validation of a resource method's arguments (7.1, stage 6; 12.5): after stage 5 has bound them and before
  * the method is called. A provider; each parameter of each resource method is offered to it once, at deployment, and
  * where it [[validates]] one, [[validate]] is given that parameter's value at every request, in the parameters'
  * order. An exception is answered as one the resource method threw (7.6). It does not wait: validation reads what
  * stage 5 has bound. Validation's module `scala-ee-jax-rs-validation` is one; the runtime knows nothing of Validation.
  */
trait ParameterValidator:
  /** Whether this validator checks the parameter of the method; asked once, at deployment. */
  def validates(method: ResourceMethod, parameter: ResourceParameter): Boolean

  def validate(value: Any, method: ResourceMethod, parameter: ResourceParameter): Unit
