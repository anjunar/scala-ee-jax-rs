package com.anjunar.scalaee.rs.model

import java.nio.charset.StandardCharsets.UTF_8

import com.anjunar.scalaee.reflection.{Annotation, ClassDescriptor, Method, Type}
import com.anjunar.scalaee.rs.core.MediaType

// The public resource model (docs/ARCHITECTURE.md 5, 5.4): an immutable value that describes everything the runtime
// dispatches by, built once when an application is deployed (9). Not part of Jakarta REST. The runtime builds the
// values; application code reads them, through `RestApplication.model` or `ResourceInfo.resource`.

/** A URI template of `@Path` (Spec 3.4): literal text and variables, `{name}` or `{name: regex}`. It knows its text,
  * its variables with their patterns, and how to expand itself with values, which is what a link needs. A leading `/`
  * is ignored (6, D6).
  */
final class PathTemplate private (val text: String, val parts: Seq[PathTemplate.Part]):
  val variables: Seq[PathTemplate.Variable] = parts.collect { case v: PathTemplate.Variable => v }

  /** The names of the variables, each once, in order. */
  val variableNames: Seq[String] = variables.map(_.name).distinct

  def isEmpty: Boolean = parts.isEmpty

  /** The template with every variable replaced by its value, percent-encoded as one path segment; no leading `/`.
    * @throws IllegalArgumentException if a variable has no value
    */
  def expand(values: Map[String, Any]): String =
    val sb = new StringBuilder
    for p <- parts do
      p match
        case PathTemplate.Literal(t) => sb.append(t)
        case PathTemplate.Variable(n, _) =>
          val v = values.getOrElse(n, throw new IllegalArgumentException(s"the template '$text' has no value for '$n'"))
          sb.append(PathTemplate.encodeSegment(String.valueOf(v)))
    sb.toString

  override def equals(other: Any): Boolean = other match
    case t: PathTemplate => t.text == text
    case _               => false
  override def hashCode: Int    = text.hashCode
  override def toString: String = text

object PathTemplate:
  sealed trait Part
  final case class Literal(text: String)                           extends Part
  final case class Variable(name: String, pattern: Option[String]) extends Part

  val Empty: PathTemplate = new PathTemplate("", Nil)

  /** `blog/posts/{id}` or `/files/{path: .+}`; the leading `/` dropped, braces in a pattern balanced.
    * @throws IllegalArgumentException if the braces do not balance or a variable's name is not a name
    */
  def parse(source: String): PathTemplate =
    val text  = if source.startsWith("/") then source.substring(1) else source
    val parts = Vector.newBuilder[Part]
    val lit   = new StringBuilder
    var i     = 0
    while i < text.length do
      val c = text.charAt(i)
      if c == '{' then
        var depth = 1
        var j     = i + 1
        while j < text.length && depth > 0 do
          text.charAt(j) match
            case '{' => depth += 1
            case '}' => depth -= 1
            case _   =>
          j += 1
        if depth != 0 then throw new IllegalArgumentException(s"the braces of the template '$source' do not balance")
        val inner = text.substring(i + 1, j - 1)
        val colon = inner.indexOf(':')
        val name  = (if colon < 0 then inner else inner.substring(0, colon)).trim
        // Spec 3.4: a name begins with a word character and goes on with word characters, '.' and '-'.
        if name.isEmpty || !isWord(name.charAt(0)) || !name.forall(ch => isWord(ch) || ch == '.' || ch == '-') then
          throw new IllegalArgumentException(s"'$name' in the template '$source' is not a variable's name")
        if lit.nonEmpty then
          parts += Literal(lit.toString)
          lit.clear()
        parts += Variable(name, if colon < 0 then None else Some(inner.substring(colon + 1).trim).filter(_.nonEmpty))
        i = j
      else if c == '}' then throw new IllegalArgumentException(s"the braces of the template '$source' do not balance")
      else
        lit.append(c)
        i += 1
    if lit.nonEmpty then parts += Literal(lit.toString)
    new PathTemplate(text, parts.result())

  /** A class's template and a method's, as one: `blog/posts` and `/{id}` give `blog/posts/{id}`. */
  def join(first: PathTemplate, second: PathTemplate): PathTemplate =
    if first.isEmpty then second
    else if second.isEmpty then first
    else parse(first.text.stripSuffix("/") + "/" + second.text)

  private def isWord(c: Char): Boolean = Character.isLetterOrDigit(c) || c == '_'

  private val hex = "0123456789ABCDEF"

  /** RFC 3986's unreserved characters stay, every other byte of the UTF-8 form is escaped. */
  private[model] def encodeSegment(value: String): String =
    val sb = new StringBuilder
    for b <- value.getBytes(UTF_8) do
      val c = (b & 0xff).toChar
      if (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-' || c == '.' || c == '_' || c == '~' then sb.append(c)
      else sb.append('%').append(hex((b >> 4) & 0xf)).append(hex(b & 0xf))
    sb.toString

/** Where a parameter's value comes from (5.1, 7.2). */
enum ParameterSource:
  case Path(name: String)
  case Query(name: String)
  case Header(name: String)
  case Cookie(name: String)
  case Matrix(name: String)
  case Form(name: String)
  /** `@BeanParam`: the class's primary constructor's parameters, then its `var` members that carry an annotation. */
  case Bean(descriptor: ClassDescriptor[?], parameters: Seq[ResourceParameter], members: Seq[ResourceParameter])
  case Context
  case Entity
  /** `@Suspended AsyncResponse` (7.5). */
  case Suspended
  /** A parameter binder's (10.7), by the binder's name: its class's, as the deployment report gives it. */
  case Bound(binder: String)

  /** `path 'id'`, `bean BlogPostSearch`, `entity`: for messages and the deployment report. */
  def describe: String = this match
    case Path(n)          => s"path '$n'"
    case Query(n)         => s"query '$n'"
    case Header(n)        => s"header '$n'"
    case Cookie(n)        => s"cookie '$n'"
    case Matrix(n)        => s"matrix '$n'"
    case Form(n)          => s"form '$n'"
    case Bean(d, _, _)    => s"bean ${d.name}"
    case Context          => "context"
    case Entity           => "entity"
    case Suspended        => "suspended"
    case Bound(b)         => s"bound by $b"

/** A parameter of a resource method, of a resource class's constructor, or of a bean parameter's class (5.1). */
final class ResourceParameter private[rs] (
    val index: Int,
    val name: String,
    val tpe: Type,
    val source: ParameterSource,
    val defaultValue: Option[String],
    val encoded: Boolean,
    val annotations: Seq[Annotation]
):
  override def toString: String = s"${source.describe}: ${tpe.show}"

/** What a resource method returns, as its signature says (7.5); fixed at deployment (5.5). */
enum ResultKind:
  /** `Unit`: 204. */
  case Empty
  /** A value of the type: 200 with it as the entity, written as that type. */
  case Entity(tpe: Type)
  /** `Option[T]`: `Some(x)` as `x`, `None` as 204 (Q-RS15). */
  case Optional(tpe: Type)
  /** A `Response`, as built. */
  case Response
  /** `Future[U]`: when it completes, as `U` would be. */
  case Later(of: ResultKind)
  /** `EventStream[T]`: 200 with `text/event-stream`, each event with a `T` sent when it happens (8.6). Since 1.2. */
  case Events(tpe: Type)

  def describe: String = this match
    case Empty        => "Unit"
    case Entity(t)    => t.show
    case Optional(t)  => s"Option[${t.show}]"
    case Response     => "Response"
    case Later(of)    => s"Future[${of.describe}]"
    case Events(t)    => s"EventStream[${t.show}]"

/** A resource class (Spec 3.1): a class with `@Path`, its template, the media types its methods inherit, its resource
  * methods.
  */
final class ResourceClass private[rs] (
    val descriptor: ClassDescriptor[?],
    val path: PathTemplate,
    val consumes: Seq[MediaType],
    val produces: Seq[MediaType],
    val annotations: Seq[Annotation],
    /** Bound like a resource method's parameters where the runtime makes the instance (9.3). */
    val constructorParameters: Seq[ResourceParameter],
    methodsOf: ResourceClass => Seq[ResourceMethod]
):
  val methods: Seq[ResourceMethod] = methodsOf(this)
  override def toString: String    = s"/${path.text} ${descriptor.name}"

/** A resource method (Spec 3.3): its HTTP method, its template, its media types, its parameters and its result. */
final class ResourceMethod private[rs] (
    val resource: ResourceClass,
    val method: Method[?],
    val httpMethod: String,
    /** The method's own `@Path`, for a sub-resource method (Spec 3.4.1). */
    val subPath: Option[PathTemplate],
    /** The method's `@Consumes`, else its class's; empty for any. */
    val consumes: Seq[MediaType],
    /** The method's `@Produces`, else its class's; empty for any. */
    val produces: Seq[MediaType],
    val parameters: Seq[ResourceParameter],
    val result: ResultKind,
    /** The effective annotations, by the specification's rule of inheritance (5.3), meta-annotations reachable. */
    val annotations: Seq[Annotation],
    /** The annotation classes that carry `@NameBinding`, of the method and its class. */
    val nameBindings: Seq[ClassDescriptor[?]],
    /** Whether the annotations were inherited from the method that this one overrides or implements (5.3). */
    val inherited: Boolean
):
  /** The class's template and the method's, joined. */
  val path: PathTemplate = subPath.fold(resource.path)(PathTemplate.join(resource.path, _))

  /** `BlogPostController.read`. */
  def name: String              = s"${resource.descriptor.name}.${method.name}"
  override def toString: String = s"$httpMethod /${path.text} $name"

/** The model of a deployed application (5.1, 5.4). */
final class ResourceModel private[rs] (val applicationPath: String, val resources: Seq[ResourceClass]):
  /** All resource methods, in a stable order: by class, then as the class declares them. */
  val methods: Seq[ResourceMethod] = resources.flatMap(_.methods)

  private val byClass  = resources.map(r => r.descriptor.id.value -> r).toMap
  private val byMethod = methods.groupBy(_.method.id.value)

  def find(descriptor: ClassDescriptor[?]): Option[ResourceClass] = byClass.get(descriptor.id.value)

  /** By Reflection's method descriptor; a method that several resource classes inherit gives the first of them. */
  def find(method: Method[?]): Option[ResourceMethod] = byMethod.get(method.id.value).flatMap(_.headOption)

/** A problem of a deployment (9.4), with the class and the method it belongs to where it belongs to one, so that CDI's
  * module can report it on the class's bean (C54).
  */
final class DeploymentProblem(val message: String, val resource: Option[ClassDescriptor[?]] = None, val method: Option[Method[?]] = None):
  override def toString: String = message

/** A provider that checks the model at deployment with the application's own rules, such as "every resource method
  * carries one policy annotation" (9.4). Its problems are reported with the runtime's, together.
  */
trait ModelValidator:
  def validate(model: ResourceModel): Seq[DeploymentProblem]
