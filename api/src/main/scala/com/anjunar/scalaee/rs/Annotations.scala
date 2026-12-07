package com.anjunar.scalaee.rs

import scala.annotation.StaticAnnotation

import com.anjunar.scalaee.reflection.annotation.reflect

// The annotations of Jakarta REST that the client reads (docs/ARCHITECTURE.md 4.3, 10, 11.3). Each class carries
// @reflect, so that Reflection describes it, the classes and traits that carry it, and their meta-annotations.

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

/** Makes an annotation class a name binding: filters that carry it apply where the method carries it. */
@reflect final class NameBinding extends StaticAnnotation
