package com.anjunar.scalaee.rs.tests.server.problems

import scala.annotation.StaticAnnotation

import com.anjunar.scalaee.reflection.PrivateAccess
import com.anjunar.scalaee.reflection.annotation.reflect
import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.container.{ContainerRequestContext, ContainerRequestFilter, ContainerResponseContext, ContainerResponseFilter}
import com.anjunar.scalaee.rs.core.{Context, Cookie, UriInfo}
import com.anjunar.scalaee.rs.ext.Provider
import com.anjunar.scalaee.rs.model.{DeploymentProblem, ModelValidator, ResourceModel}

// The deployment problems of docs/ARCHITECTURE.md 9.4 in RS1's part, one class each: the conformance program deploys
// each alone and prints what deployment reports. A NameBinding that binds nothing and a synchronous interceptor in a
// chain that waits need providers, which come with RS2 and RS3.

@Path("bad/path-param") class PathParamNotInTemplate:
  @GET def get(@PathParam("id") id: Int): String = ""

final class Opaque(val x: Int)

@Path("bad/no-converter") class NoConverter:
  @GET def get(@QueryParam q: Opaque): String = ""

@Path("bad/default") class DefaultDoesNotConvert:
  @GET def get(@QueryParam @DefaultValue("ten") n: Int): String = ""

@Path("bad/default-entity") class DefaultOnEntity:
  @POST def post(@DefaultValue("x") body: String): String = ""

@Path("bad/reader") class NoReader:
  @POST def post(body: Thing): String = ""

final case class Thing(n: Int)

@Path("bad/writer") class NoWriter:
  @GET def get(): Thing = Thing(1)

@Path("bad/ambiguous") class Ambiguous:
  @GET @Produces("text/plain") def first(): String  = ""
  @GET @Produces("text/plain") def second(): String = ""

@Path("bad/{unbalanced") class TemplateDoesNotParse:
  @GET def get(): String = ""

@Path("bad/{a b}") class VariableNameDoesNotParse:
  @GET def get(): String = ""

@Path("bad/media") class MediaTypeDoesNotParse:
  @GET @Produces("text") def get(): String = ""

@Path("bad/pattern/{id: [a-}") class PatternDoesNotCompile:
  @GET def get(): String = ""

@Path("bad/entities") class TwoEntities:
  @POST def post(a: String, b: String): String = ""

@Path("bad/form") class EntityBesideForm:
  @POST def post(@FormParam a: String, body: String): String = ""

// Reflection describes a protected member only for a class that derives PrivateAccess (ADR-027); without it the
// member is not described, and the runtime cannot see it at all.
@Path("bad/visibility") class NotPublic derives PrivateAccess:
  @GET protected def get(): String = ""

@Path("bad/generic") class Generic:
  @GET def get[T](): String = ""

@Provider class NoProviderTrait

// A-RS5: a provider is made once and nothing is injected into it.
@Provider class ProviderContextField extends ContainerRequestFilter:
  @Context var info: UriInfo = scala.compiletime.uninitialized
  def filter(c: ContainerRequestContext): Unit = ()

@Provider class ProviderContextSetter extends ContainerResponseFilter:
  private var info: UriInfo = scala.compiletime.uninitialized
  @Context def setInfo(value: UriInfo): Unit = info = value
  def filter(c: ContainerRequestContext, r: ContainerResponseContext): Unit = ()

@Path("bad/member") class MemberBinding:
  @QueryParam("q") var q: String = ""
  @GET def get(): String = q

@Path("bad/context-field") class ContextField:
  @Context var info: UriInfo = scala.compiletime.uninitialized
  @GET def get(): String = ""

@Path("bad/context-setter") class ContextSetter:
  private var info: UriInfo = scala.compiletime.uninitialized
  @Context def setInfo(value: UriInfo): Unit = info = value
  @GET def get(): String = ""

final class ValBean(@QueryParam("a") val a: Option[String]):
  @QueryParam("b") val b: String = ""

@Path("bad/val-bean") class ValInBean:
  @GET def get(@BeanParam bean: ValBean): String = ""

@Path("bad/locator") class Locator:
  @Path("sub") def sub(): Locator = this
  @GET def get(): String = ""

@Path("bad/two-verbs") class TwoHttpMethods:
  @GET @POST def both(): String = ""

@Path("bad/context") class ContextOfOtherType:
  @GET def get(@Context s: String): String = ""

@Path("bad/two-bindings") class TwoBindings:
  @GET def get(@QueryParam @HeaderParam("h") x: String): String = ""

@Path("bad/constructor") class UnannotatedConstructorParameter(plain: String):
  @GET def get(): String = plain

@Path("bad/constructor-path") class ConstructorPathParamNotInTemplate(@PathParam("id") id: Int):
  @GET def get(): String = id.toString

@Path("bad/cookie-default") class CookieWithDefault:
  @GET def get(@CookieParam @DefaultValue("x") c: Cookie): String = c.value

@reflect class NotAResource:
  def x: Int = 1

/** The application's own rule (9.4): every resource method carries one @Policy. */
@reflect final class Policy(val value: String) extends StaticAnnotation

@Path("bad/policy") class WithoutPolicy:
  @GET def get(): String = ""
  @GET @Path("x") @Policy("public") def x(): String = ""

@Provider class PolicyValidator extends ModelValidator:
  def validate(model: ResourceModel): Seq[DeploymentProblem] =
    model.methods.filterNot(_.annotations.exists(_.instance.exists(_.isInstanceOf[Policy]))).map { m =>
      new DeploymentProblem(s"${m.name}: carries no @Policy", Some(m.resource.descriptor), Some(m.method))
    }

@Path("bad/no-parameter-list") class NoParameterList:
  @GET def get: String = ""
  @GET @Path("ok") def ok(): String = ""
