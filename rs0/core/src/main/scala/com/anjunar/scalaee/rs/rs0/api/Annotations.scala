package com.anjunar.scalaee.rs.rs0.api

import scala.annotation.StaticAnnotation

import com.anjunar.scalaee.reflection.annotation.*

// RS0's annotations (ARCHITECTURE.md 10.2): Scala annotation classes with Jakarta REST's names, each marked @reflect
// so that an occurrence has a typed instance and a class that carries one is a root under reflectionScope := Annotated.

@reflect final class Path(val value: String) extends StaticAnnotation

/** Jakarta's meta-annotation: an annotation that carries it names an HTTP method. */
@reflect final class HttpMethod(val value: String) extends StaticAnnotation

@reflect @HttpMethod("GET") final class GET extends StaticAnnotation
@reflect @HttpMethod("POST") final class POST extends StaticAnnotation
@reflect @HttpMethod("PUT") final class PUT extends StaticAnnotation
@reflect @HttpMethod("DELETE") final class DELETE extends StaticAnnotation
@reflect @HttpMethod("PATCH") final class PATCH extends StaticAnnotation

@reflect final class Produces(val value: String*) extends StaticAnnotation
@reflect final class Consumes(val value: String*) extends StaticAnnotation

/** The name is the parameter's own when the annotation gives none (10.7). */
@reflect final class PathParam(val value: String = "") extends StaticAnnotation
@reflect final class QueryParam(val value: String = "") extends StaticAnnotation
@reflect final class HeaderParam(val value: String = "") extends StaticAnnotation
@reflect final class BeanParam extends StaticAnnotation

@reflect final class NameBinding extends StaticAnnotation
@reflect final class Provider extends StaticAnnotation
@reflect final class Priority(val value: Int) extends StaticAnnotation

/** On a client's trait (11.3): the trait is described, and the generator writes its proxy shape. */
@reflect @proxied(optional = false, delegating = true, intercepted = false)
final class RestClient extends StaticAnnotation
