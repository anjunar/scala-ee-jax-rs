package com.anjunar.scalaee.rs

import scala.annotation.StaticAnnotation

import com.anjunar.scalaee.reflection.annotation.reflect

// The annotations of Jakarta REST in this package (docs/ARCHITECTURE.md 4.3, 10.2): those the client reads (11.3) and
// those of the server's resource classes (5, 7.2). Each class carries @reflect, so that Reflection describes it, the
// classes and traits that carry it, and their meta-annotations.

/** The path of a resource class or trait, or of a method relative to it. A template: `{name}` or `{name: regex}`. */
@reflect final class Path(val value: String) extends StaticAnnotation

/** Makes an annotation class an HTTP method's annotation: `@HttpMethod("PURGE") final class PURGE`. */
@reflect final class HttpMethod(val value: String) extends StaticAnnotation

@reflect @HttpMethod("GET") final class GET extends StaticAnnotation
@reflect @HttpMethod("POST") final class POST extends StaticAnnotation
@reflect @HttpMethod("PUT") final class PUT extends StaticAnnotation
@reflect @HttpMethod("DELETE") final class DELETE extends StaticAnnotation
@reflect @HttpMethod("PATCH") final class PATCH extends StaticAnnotation
@reflect @HttpMethod("HEAD") final class HEAD extends StaticAnnotation
@reflect @HttpMethod("OPTIONS") final class OPTIONS extends StaticAnnotation

/** The media types a method produces; for a client, what it accepts. */
@reflect final class Produces(val value: String*) extends StaticAnnotation

/** The media types a method consumes; for a client, the type of the entity it sends. */
@reflect final class Consumes(val value: String*) extends StaticAnnotation

/** A template variable of the path. Without a name, the parameter's own. */
@reflect final class PathParam(val value: String = "") extends StaticAnnotation

/** A query parameter. Without a name, the parameter's own. An empty `Option` is left out, a collection repeated. */
@reflect final class QueryParam(val value: String = "") extends StaticAnnotation

/** A request header. Without a name, the parameter's own. */
@reflect final class HeaderParam(val value: String = "") extends StaticAnnotation

/** A field of a form entity (`application/x-www-form-urlencoded`). Without a name, the parameter's own. */
@reflect final class FormParam(val value: String = "") extends StaticAnnotation

/** A cookie of the request, its value. Without a name, the parameter's own. */
@reflect final class CookieParam(val value: String = "") extends StaticAnnotation

/** A matrix parameter of the request's last path segment (`;name=value`). Without a name, the parameter's own. */
@reflect final class MatrixParam(val value: String = "") extends StaticAnnotation

/** A parameter whose class gathers parameters: made through its primary constructor, whose parameters carry the
  * parameter annotations; `var` members that carry one are set after construction (7.2).
  */
@reflect final class BeanParam extends StaticAnnotation

/** The value of a parameter that the request does not have, converted as a value that was sent (7.2). */
@reflect final class DefaultValue(val value: String) extends StaticAnnotation

/** The parameter's value as the request has it, percent-escapes not decoded; on a method or a class, for all of its
  * parameters.
  */
@reflect final class Encoded extends StaticAnnotation

/** The path of an application, on its `Application` subclass: the prefix of every resource's template (9.1). */
@reflect final class ApplicationPath(val value: String) extends StaticAnnotation

/** Makes an annotation class a name binding: filters that carry it apply where the method carries it. */
@reflect final class NameBinding extends StaticAnnotation
