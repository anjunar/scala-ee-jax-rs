package com.anjunar.scalaee.rs.runtime

import scala.collection.mutable

import com.anjunar.scalaee.reflection.{Annotation, ClassDescriptor, ClassRegistry, Property, Type, TypeToken}
import com.anjunar.scalaee.rs.PathParam
import com.anjunar.scalaee.rs.common.{Uris, Types => Shared}
import com.anjunar.scalaee.rs.ext.{ParamConverter, ParamConverterProvider}
import com.anjunar.scalaee.rs.model.*
import com.anjunar.scalaee.rs.runtime.internal.{ArgumentCheck, MethodPlan}
import com.anjunar.scalaee.rs.runtime.spi.InstanceFactory

// The two additions of docs/ARCHITECTURE.md 10.7 that Jakarta REST does not have: a resource method called outside
// HTTP, and links typed by a method reference. Built in RS5 as experimental prototypes; part of the frozen API since
// the pilot of RS7 carried them, the application's MCP tools and its LinkBuilder (Q-RS16, docs/rs7/report.md 3).

/** A resource method called outside HTTP (10.7), as the application's MCP tools call
  * `RestActions`: the instance as a request would make it (the instance factory's lease, else the class's constructor
  * where it takes no parameter), the arguments by position, stage 6's object validation, then the method through the
  * same dispatcher or CDI invoker, so with the same interceptors. No matching, no filters, no entity providers, no
  * exception mappers: an exception is thrown to the caller, and the result is returned as the method returns it (a
  * `Future` stays one). With CDI the call runs in the contexts the caller has active (A-RS7): inside a request that
  * request's; outside every request the caller activates a request context (CDI's `RequestContextController`), in which
  * the REST request's own beans, `SecurityContext`, `UriInfo` and the like, are not there.
  */
final class ResourceInvoker private[runtime] (plan: MethodPlan, factory: InstanceFactory):
  def method: ResourceMethod = plan.method

  def invoke(arguments: Any*): Any =
    val m = plan.method
    if arguments.size != m.parameters.size then
      throw new IllegalArgumentException(s"${m.name} takes ${m.parameters.size} argument${if m.parameters.size == 1 then "" else "s"}, not ${arguments.size}")
    val args     = arguments.toArray[Any]
    val lease    = factory.lease(m)
    val instance = if lease != null then lease.instance else plan.constructOutside()
    try
      val checks = plan.checks
      if checks != null then ArgumentCheck.all(checks, args)
      plan.invoke(instance, args)
    finally if lease != null then lease.release()

  override def toString: String = s"ResourceInvoker(${plan.method.name})"

/** What [[Links.to]] captured of a call: the resource class, the method's name, the
  * arguments in order; and values for path variables that no argument gives, such as the `id` of a prepared change on
  * a path parameter, which a link names by its target: `.variable("id", post)`.
  */
final class LinkCall private[runtime] (
    val resource: TypeToken[?],
    val methodName: String,
    val arguments: Vector[Any],
    val variables: Map[String, Any],
    private[runtime] val parameterTypes: Option[Vector[Type]] = None
):
  private[runtime] def this(resource: TypeToken[?], methodName: String, arguments: Vector[Any], variables: Map[String, Any]) =
    this(resource, methodName, arguments, variables, None)

  def variable(name: String, value: Any): LinkCall =
    new LinkCall(resource, methodName, arguments, variables.updated(name, value), parameterTypes)

  override def toString: String = s"${resource.tpe.show}.$methodName(${arguments.size} arguments)"

object LinkCall:
  /** What the macro of [[Links.to]] makes. */
  def apply(resource: TypeToken[?], methodName: String, arguments: Vector[Any]): LinkCall =
    new LinkCall(resource, methodName, arguments, Map.empty, None)

  def apply(resource: TypeToken[?], methodName: String, arguments: Vector[Any], parameterTypes: Option[Vector[Type]]): LinkCall =
    new LinkCall(resource, methodName, arguments, Map.empty, parameterTypes)

/** A link to a resource method (10.7): its HTTP method and its address below the application's
  * origin, `/service/blog/posts/post/1`. Whether a link is offered at all, by what the caller may do, stays the
  * application's (12.8): `method.annotations` carries its policy annotations.
  */
final class Link(val method: ResourceMethod, val href: String):
  def httpMethod: String        = method.httpMethod
  override def toString: String = s"$httpMethod $href"

/** Typed links (10.7): `application.link(Links.to[BlogPostController](_.read(post)))`. The macro
  * takes the method reference apart at compile time; the application expands the method's template at run time with
  * the arguments of its path parameters and adds those of its query parameters, a bean parameter's among them, each as
  * text through the converter its parameter has (so an entity becomes the id its `EntityLoader` gives), else through a
  * converter for the value's own class, else as `String.valueOf`. Other arguments are not read: `null` will do. It replaces the application's
  * `LinkBuilder` macro and its lookup by `Class.forName`.
  */
object Links:
  inline def to[C](inline call: C => Any)(using t: TypeToken[C]): LinkCall = ${ LinkMacro.to[C]('call, 't) }

/** Resolves [[LinkCall]]s against a deployed model, with the application's converters (10.7). */
private[runtime] final class LinkResolver(model: ResourceModel, converters: Seq[ParamConverterProvider], registry: ClassRegistry):
  def resolve(call: LinkCall): Link =
    val tpe = call.resource.tpe
    val rc = tpe.classSymbol.flatMap(registry.bySymbol).flatMap { d =>
      model.find(d).orElse(
        if d.kind == com.anjunar.scalaee.reflection.ClassKind.Trait then model.resources.find(_.descriptor.isSubclassOf(d))
        else None
      )
    }.getOrElse(throw new IllegalArgumentException(s"${tpe.show} is not a resource class of this application"))
    val candidates = call.parameterTypes match
      case Some(signature) =>
        rc.methods.filter(m => m.method.name == call.methodName && m.method.parameters.map(_.tpe).toVector == signature)
      case None =>
        rc.methods.filter(m => m.method.name == call.methodName && m.parameters.size == call.arguments.size)
    val m = candidates match
      case Seq(one) => one
      case Seq()    => throw new IllegalArgumentException(s"${rc.descriptor.name} has no resource method ${call.methodName} with ${call.arguments.size} parameters")
      case more     => throw new IllegalArgumentException(s"${rc.descriptor.name}.${call.methodName}: ${more.size} resource methods with ${call.arguments.size} parameters; a link cannot choose")
    val path  = mutable.LinkedHashMap.empty[String, Any]
    val query = Vector.newBuilder[String]
    def bind(p: ResourceParameter, v: Any): Unit =
      pathName(p) match
        case Some(n) => texts(p.tpe, p.annotations, v).headOption.foreach(t => path(n) = t)
        case None =>
          p.source match
            case ParameterSource.Query(n) => texts(p.tpe, p.annotations, v).foreach(t => query += Uris.encode(n) + "=" + Uris.encode(t))
            case ParameterSource.Bean(d, parameters, members) if v != null =>
              // A bean parameter's values are its properties of the same names (5.1).
              val bean = d.asInstanceOf[ClassDescriptor[Any]]
              for bp <- parameters ++ members; property <- bean.property(bp.name) if property.isReadable do
                bind(bp, property.asInstanceOf[Property[Any, Any]].get(v))
            case _ =>
    for (p, v) <- m.parameters.zip(call.arguments) do bind(p, v)
    for (n, v) <- call.variables do texts(null, Nil, v).headOption.foreach(t => path(n) = t)
    val expanded = try m.path.expand(path.toMap) catch case e: IllegalArgumentException => throw new IllegalArgumentException(s"${m.name}: ${e.getMessage}; give it with .variable(name, value)")
    val q        = query.result()
    new Link(m, model.applicationPath + "/" + expanded + (if q.isEmpty then "" else q.mkString("?", "&", "")))

  /** The path variable a parameter gives: its source's, or a `@PathParam` on a bound parameter, which a binder reads. */
  private def pathName(p: ResourceParameter): Option[String] = p.source match
    case ParameterSource.Path(n) => Some(n)
    case ParameterSource.Bound(_) =>
      p.annotations.iterator.flatMap(_.instance).collectFirst { case pp: PathParam => if pp.value.isEmpty then p.name else pp.value }
    case _ => None

  /** A value as the texts a request would carry: none for `null`, `None` and an empty collection, one per element. */
  private def texts(declared: Type | Null, annotations: Seq[Annotation], value: Any): Seq[String] = value match
    case null            => Nil
    case None            => Nil
    case Some(x)         => texts(element(declared), annotations, x)
    case xs: Iterable[?] => xs.toSeq.flatMap(x => texts(element(declared), annotations, x))
    case x               => Seq(text(declared, annotations, x))

  private def element(declared: Type | Null): Type | Null =
    if declared == null then null else declared.typeArguments.headOption.orNull

  private def text(declared: Type | Null, annotations: Seq[Annotation], value: Any): String =
    val byDeclared = if declared == null || Shared.isTop(declared) then None else converterFor(declared, annotations)
    val converter  = byDeclared.orElse(registry.forClass(value.getClass).flatMap(d => converterFor(d.tpe, Nil)))
    converter.fold(String.valueOf(value))(_.asInstanceOf[ParamConverter[Any]].toString(value))

  private def converterFor(tpe: Type, annotations: Seq[Annotation]): Option[ParamConverter[?]] =
    converters.iterator.flatMap(c => c.getConverter(tpe, annotations).orElse(c.getAsyncConverter(tpe, annotations).map(a => toText(a)))).nextOption()

  private def toText(a: com.anjunar.scalaee.rs.ext.AsyncParamConverter[?]): ParamConverter[Any] = new ParamConverter[Any]:
    def fromString(value: String): Any = throw new UnsupportedOperationException("a link only writes")
    def toString(value: Any): String   = a.asInstanceOf[com.anjunar.scalaee.rs.ext.AsyncParamConverter[Any]].toString(value)
