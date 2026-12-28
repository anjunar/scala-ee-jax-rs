package com.anjunar.scalaee.rs.common

import java.util.UUID
import java.util.regex.{Matcher, Pattern}

import scala.collection.mutable
import scala.concurrent.Future

import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.rs.*

/** The types the plans of both sides recognise, compared by their class symbols. */
object Types:
  private def sym[T](using t: TypeToken[T]): SymbolId = t.tpe.classSymbol.getOrElse(sys.error("no class symbol: " + t.tpe.show))

  val StringSym: SymbolId          = sym[String]
  val IntSym: SymbolId             = sym[Int]
  val LongSym: SymbolId            = sym[Long]
  val ShortSym: SymbolId           = sym[Short]
  val ByteSym: SymbolId            = sym[Byte]
  val DoubleSym: SymbolId          = sym[Double]
  val FloatSym: SymbolId           = sym[Float]
  val BooleanSym: SymbolId         = sym[Boolean]
  val CharSym: SymbolId            = sym[Char]
  val BigIntSym: SymbolId          = sym[BigInt]
  val BigDecimalSym: SymbolId      = sym[BigDecimal]
  val UuidSym: SymbolId            = sym[UUID]
  val UnitSym: SymbolId            = sym[Unit]
  val AnySym: SymbolId             = sym[Any]
  val AnyRefSym: SymbolId          = sym[AnyRef]
  val MatchableSym: SymbolId       = sym[Matchable]
  val ArraySym: SymbolId           = sym[Array[Byte]]
  val OptionSym: SymbolId          = sym[Option[Any]]
  val SeqSym: SymbolId             = sym[Seq[Any]]
  val MapSym: SymbolId             = sym[Map[Any, Any]]
  val FutureSym: SymbolId          = sym[Future[Any]]
  val InputStreamSym: SymbolId     = sym[java.io.InputStream]
  val StreamingOutputSym: SymbolId = sym[com.anjunar.scalaee.rs.core.StreamingOutput]
  val FormSym: SymbolId            = sym[com.anjunar.scalaee.rs.core.Form]
  val ResponseSym: SymbolId        = sym[com.anjunar.scalaee.rs.core.Response]
  val EventStreamSym: SymbolId     = sym[com.anjunar.scalaee.rs.sse.EventStream[Any]]

  def is(tpe: Type, symbol: SymbolId): Boolean = tpe.classSymbol.contains(symbol)

  /** `Array[Byte]`. */
  def isBytes(tpe: Type): Boolean = argumentOf(tpe, ArraySym).exists(is(_, ByteSym))

  /** `Any`, `AnyRef` and `Matchable`: a declared type that says nothing, so that the value's class decides (5.5). */
  def isTop(tpe: Type): Boolean = tpe.classSymbol match
    case Some(s) => s == AnySym || s == AnyRefSym || s == MatchableSym
    case None    => true

  /** The argument of `Option[X]`, `Seq[X]` or `Future[X]`. */
  def argumentOf(tpe: Type, symbol: SymbolId): Option[Type] =
    if is(tpe, symbol) && tpe.typeArguments.size == 1 then Some(tpe.typeArguments.head) else None

final class ConversionException(val value: String, val target: String) extends RuntimeException(s"'$value' is not a $target")

/** Strings to values and back (7.2 and its inverse, 11.3): the built-in types of both sides. */
object Convert:
  def supports(tpe: Type): Boolean =
    Types.argumentOf(tpe, Types.OptionSym).orElse(Types.argumentOf(tpe, Types.SeqSym)) match
      case Some(inner) => supports(inner)
      case None        => Seq(Types.StringSym, Types.IntSym, Types.LongSym, Types.BooleanSym, Types.UuidSym).exists(Types.is(tpe, _))

  def single(tpe: Type, raw: String): Any =
    try
      if Types.is(tpe, Types.StringSym) then raw
      else if Types.is(tpe, Types.IntSym) then java.lang.Integer.parseInt(raw)
      else if Types.is(tpe, Types.LongSym) then java.lang.Long.parseLong(raw)
      else if Types.is(tpe, Types.BooleanSym) then
        if raw == "true" then true else if raw == "false" then false else throw new ConversionException(raw, tpe.show)
      else if Types.is(tpe, Types.UuidSym) then UUID.fromString(raw)
      else throw new ConversionException(raw, tpe.show)
    catch case _: IllegalArgumentException => throw new ConversionException(raw, tpe.show)

  /** A parameter's value from the strings a request has for its name; `None` from a missing one where the type allows. */
  def fromStrings(tpe: Type, raw: Seq[String], name: String): Any =
    Types.argumentOf(tpe, Types.OptionSym) match
      case Some(inner) => raw.headOption.map(single(inner, _))
      case None =>
        Types.argumentOf(tpe, Types.SeqSym) match
          case Some(inner) => raw.map(single(inner, _))
          case None        => single(tpe, raw.headOption.getOrElse(throw new MissingParameter(name)))

  /** The inverse: the strings a value is sent as; an empty `Option` or `java.util.Optional` gives none, a Scala or
    * Java collection one per element (`java.util` since 1.1, A-RS3).
    */
  def toStrings(value: Any): Seq[String] = value match
    case None                     => Nil
    case Some(v)                  => toStrings(v)
    case s: Seq[?]                => s.flatMap(toStrings)
    case s: Set[?]                => s.toSeq.flatMap(toStrings)
    case o: java.util.Optional[?] => if o.isPresent then toStrings(o.get) else Nil
    case i: java.lang.Iterable[?] =>
      val out = mutable.ArrayBuffer.empty[String]
      i.forEach(x => out ++= toStrings(x))
      out.toSeq
    case null                     => Nil
    case other                    => Seq(other.toString)

final class MissingParameter(val name: String) extends RuntimeException(s"parameter '$name' is required")

/** A URI template (6): literals and variables, a variable with an optional regular expression. */
final class UriTemplate(val template: String):
  private val names    = mutable.ArrayBuffer.empty[String]
  private val regex    = new java.lang.StringBuilder
  private var literals = 0
  private var custom   = 0

  locally {
    val normal = "/" + template.split('/').filter(_.nonEmpty).mkString("/")
    var i = 0
    while i < normal.length do
      val c = normal.charAt(i)
      if c == '{' then
        var depth = 1
        var j     = i + 1
        while depth > 0 do
          val d = normal.charAt(j)
          if d == '{' then depth += 1 else if d == '}' then depth -= 1
          j += 1
        val body  = normal.substring(i + 1, j - 1)
        val colon = body.indexOf(':')
        if colon < 0 then
          names += body.trim
          regex.append("([^/]+)")
        else
          names += body.substring(0, colon).trim
          regex.append('(').append(body.substring(colon + 1).trim).append(')')
          custom += 1
        i = j
      else
        regex.append(Pattern.quote(c.toString))
        literals += 1
        i += 1
  }

  val variables: Vector[String] = names.toVector
  val pattern: Pattern          = Pattern.compile(regex.toString)

  /** The specification's sort keys: more literal characters first, then more variables, then more with a regex. */
  val sortKey: (Int, Int, Int) = (-literals, -variables.size, -custom)

  def matches(path: String): Option[Map[String, String]] =
    val m: Matcher = pattern.matcher(path)
    if m.matches() then Some(variables.zipWithIndex.map((n, i) => n -> Uris.decode(m.group(i + 1))).toMap) else None

  /** The template with its variables replaced, each value percent-encoded as a path segment; a final `/` stays
    * (F-C4-16).
    */
  def expand(values: Map[String, String]): String =
    var out = UriTemplate.normal(template)
    for n <- variables do
      val start = out.indexOf("{" + n)
      val end   = closing(out, start)
      out = out.substring(0, start) + Uris.encode(values(n)) + out.substring(end + 1)
    out

  private def closing(s: String, from: Int): Int =
    var depth = 0
    var i     = from
    while i < s.length do
      if s.charAt(i) == '{' then depth += 1
      else if s.charAt(i) == '}' then
        depth -= 1
        if depth == 0 then return i
      i += 1
    -1

  override def toString: String = template

object UriTemplate:
  /** A class's path and a method's, joined as Jakarta's `UriBuilder.path` joins them: one `/` between them, empty
    * segments left out, and a final `/` of what is joined kept (since 1.1, F-C4-16), so that a client sends
    * `@Path("{username}/cloudcasts/")` as it is declared, as RESTEasy and Jersey send it. The server does not use this:
    * its templates drop a final `/` and a request's goes into the final group (3.7.3).
    */
  def join(a: String, b: String): String =
    if b.isEmpty then normal(a) else normal(a + "/" + b)

  /** A path with one `/` before each segment, empty segments left out, a final `/` after a segment kept. */
  def normal(path: String): String =
    val joined = "/" + path.split('/').filter(_.nonEmpty).mkString("/")
    if path.endsWith("/") && joined.length > 1 then joined + "/" else joined

/** Percent-encoding without `java.net.URLEncoder`, which Scala.js has, but whose form rules are not a path's. */
object Uris:
  private val unreserved = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~"

  def encode(value: String): String =
    val out = new java.lang.StringBuilder
    for b <- value.getBytes(java.nio.charset.StandardCharsets.UTF_8) do
      val c = (b & 0xff).toChar
      if unreserved.indexOf(c) >= 0 then out.append(c)
      else out.append('%').append(Character.toUpperCase(Character.forDigit((b >> 4) & 0xf, 16))).append(Character.toUpperCase(Character.forDigit(b & 0xf, 16)))
    out.toString

  def decode(value: String): String =
    if value.indexOf('%') < 0 then value
    else
      val bytes = new java.io.ByteArrayOutputStream
      var i     = 0
      while i < value.length do
        val c = value.charAt(i)
        if c == '%' && i + 2 < value.length then
          bytes.write(Integer.parseInt(value.substring(i + 1, i + 3), 16))
          i += 3
        else
          bytes.write(c.toString.getBytes(java.nio.charset.StandardCharsets.UTF_8))
          i += 1
      new String(bytes.toByteArray, java.nio.charset.StandardCharsets.UTF_8)

  /** `a=1&b=x%20y` as pairs, decoded. */
  def parseQuery(raw: String | Null): Vector[(String, String)] =
    if raw == null || raw.isEmpty then Vector.empty
    else
      raw.split('&').toVector.filter(_.nonEmpty).map { pair =>
        val eq = pair.indexOf('=')
        if eq < 0 then decode(pair) -> "" else decode(pair.substring(0, eq)) -> decode(pair.substring(eq + 1))
      }

/** What the model of both sides reads from Reflection (12.1). */
object Annotated:
  import com.anjunar.scalaee.rs.model.{ContractSource, ParameterSource, PathTemplate, RouteDefinition}
  import scala.annotation.StaticAnnotation

  /** Programmatic definitions are normalized at the same boundary that reads declared REST annotations. The
    * resulting model keeps the familiar typed metadata used by binders, providers and filters.
    */
  private def declaration[A <: StaticAnnotation: TypeToken](annotation: A, sourceId: SymbolId, location: AnnotationSite,
      arguments: (String, AnnotationValue)*): Annotation =
    val descriptor = Reflection.of[A]
    new Annotation:
      def annotationType: SymbolId = descriptor.id
      def data: AnnotationData = AnnotationData(annotationType, arguments.map(_._1), arguments.map(_._2))
      def site: AnnotationSite = location
      def targets: Seq[SymbolId] = Nil
      def values: Map[String, AnnotationValue] = arguments.toMap
      def isExplicit(name: String): Boolean = values.contains(name)
      def metaAnnotations: Seq[Annotation] = descriptor.annotations
      def instance: Option[Any] = Some(annotation)
      def source: SymbolId = sourceId
      def isInherited: Boolean = false

  private def media[A <: StaticAnnotation: TypeToken](annotation: A, mediaTypes: Seq[String], source: SymbolId, site: AnnotationSite): Annotation =
    declaration(annotation, source, site, "value" -> AnnotationValue.Arr(mediaTypes.map(AnnotationValue.Str(_))))

  def classAnnotations(d: ClassDescriptor[?], definitions: Seq[ContractSource]): Seq[Annotation] =
    val sources = ContractSource.forClass(d, definitions)
    val original = d.annotations
    val paths = sources.map(s => declaration(new Path(s.basePath), s.descriptor.id, AnnotationSite.Class, "value" -> AnnotationValue.Str(s.basePath)))
    val defaults = sources.headOption.toVector.flatMap { source =>
      val consumes = if original.exists(_.instance.exists(_.isInstanceOf[Consumes])) then Nil
        else Seq(media(new Consumes(source.consumes*), source.consumes, source.descriptor.id, AnnotationSite.Class))
      val produces = if original.exists(_.instance.exists(_.isInstanceOf[Produces])) then Nil
        else Seq(media(new Produces(source.produces*), source.produces, source.descriptor.id, AnnotationSite.Class))
      consumes ++ produces
    }
    original ++ paths ++ defaults

  def classAnnotations(d: ClassDescriptor[?]): Seq[Annotation] = classAnnotations(d, ContractSource.discovered())

  private val scalarSymbols = Set(Types.StringSym, Types.IntSym, Types.LongSym, Types.ShortSym, Types.ByteSym, Types.DoubleSym,
    Types.FloatSym, Types.BooleanSym, Types.CharSym, Types.BigIntSym, Types.BigDecimalSym, Types.UuidSym)
  private val queryContainers = Set(Types.OptionSym, Types.SeqSym, SymbolId("scala/collection/immutable/List#"),
    SymbolId("scala/collection/immutable/Vector#"), SymbolId("scala/collection/immutable/Set#"),
    SymbolId("java/util/Optional#"), SymbolId("java/util/List#"), SymbolId("java/util/Set#"), SymbolId("java/util/Collection#"))

  private def scalar(tpe: Type): Boolean = tpe.classSymbol.exists { symbol =>
    scalarSymbols(symbol) || Reflection.registry.bySymbol(symbol).exists(_.isInstanceOf[EnumDescriptor[?]]) ||
      symbol.value.startsWith("java/time/") ||
      (queryContainers(symbol) && tpe.typeArguments.size == 1 && scalar(tpe.typeArguments.head))
  }

  private def httpAnnotation(verb: String, source: SymbolId): Annotation = verb match
    case "GET" => declaration(new GET, source, AnnotationSite.Method)
    case "POST" => declaration(new POST, source, AnnotationSite.Method)
    case "PUT" => declaration(new PUT, source, AnnotationSite.Method)
    case "DELETE" => declaration(new DELETE, source, AnnotationSite.Method)
    case "PATCH" => declaration(new PATCH, source, AnnotationSite.Method)
    case "HEAD" => declaration(new HEAD, source, AnnotationSite.Method)
    case "OPTIONS" => declaration(new OPTIONS, source, AnnotationSite.Method)
    case other => throw IllegalArgumentException(s"unsupported HTTP method $other")

  private def parameterAnnotation(binding: ParameterSource, source: SymbolId): Seq[Annotation] =
    def named[A <: StaticAnnotation: TypeToken](annotation: A, name: String): Seq[Annotation] =
      Seq(declaration(annotation, source, AnnotationSite.Parameter, "value" -> AnnotationValue.Str(name)))
    binding match
      case ParameterSource.Path(name) => named(new PathParam(name), name)
      case ParameterSource.Query(name) => named(new QueryParam(name), name)
      case ParameterSource.Header(name) => named(new HeaderParam(name), name)
      case ParameterSource.Cookie(name) => named(new CookieParam(name), name)
      case ParameterSource.Matrix(name) => named(new MatrixParam(name), name)
      case ParameterSource.Form(name) => named(new FormParam(name), name)
      case ParameterSource.Context => Seq(declaration(new core.Context, source, AnnotationSite.Parameter))
      case ParameterSource.Entity => Nil
      case other => throw IllegalArgumentException(s"unsupported programmatic parameter binding ${other.describe}")

  private def routeRead(method: Method[?], source: ContractSource, route: RouteDefinition, original: Read): Read =
    val location = s"${route.position}: ${source.descriptor.name}.${route.method}"
    val template = PathTemplate.join(PathTemplate.parse(source.basePath), PathTemplate.parse(route.path))
    require(route.parameterNames.size == method.parameters.size, s"$location: parameter signature differs")
    require(template.variableNames.forall(route.parameterNames.contains), s"$location: a path variable names no parameter")
    require(route.bindings.keys.forall(route.parameterNames.contains), s"$location: binding names no parameter")
    val sourceId = source.descriptor.methods.find(route.matches).map(_.id).getOrElse(method.id)
    val methodAnnotations = original.method.filterNot(_.instance.exists {
      case _: Path | _: Consumes | _: Produces => true
      case _ => false
    }) ++ Seq(httpAnnotation(route.httpMethod, sourceId), declaration(new Path(route.path), sourceId, AnnotationSite.Method,
      "value" -> AnnotationValue.Str(route.path))) ++ route.consumes.toVector.map(v => media(new Consumes(v*), v, sourceId, AnnotationSite.Method)) ++
      route.produces.toVector.map(v => media(new Produces(v*), v, sourceId, AnnotationSite.Method))
    val parameters = method.parameters.zip(route.parameterNames).zip(original.parameters).map { case ((parameter, name), annotations) =>
      val binding = route.bindings.getOrElse(name,
        if template.variableNames.contains(name) then ParameterSource.Path(name)
        else if scalar(parameter.tpe) then ParameterSource.Query(name)
        else ParameterSource.Entity)
      annotations.filterNot(_.instance.exists {
        case _: PathParam | _: QueryParam | _: HeaderParam | _: CookieParam | _: MatrixParam | _: FormParam | _: BeanParam | _: core.Context => true
        case _ => false
      }) ++ parameterAnnotation(binding, sourceId)
    }
    new Read(methodAnnotations, parameters, source.descriptor.id != method.declaringClass.id)

  def read(d: ClassDescriptor[?], method: Method[?], definitions: Seq[ContractSource]): Read =
    val original = read(method)
    if httpMethod(original.method).nonEmpty then original
    else ContractSource.forMethod(method, ContractSource.forClass(d, definitions)) match
      case Vector() => original
      case Vector((source, route)) => routeRead(method, source, route, original)
      case _ => throw IllegalArgumentException(s"${d.name}.${method.name}: multiple programmatic routes for one method")

  def read(d: ClassDescriptor[?], method: Method[?]): Read = read(d, method, ContractSource.discovered())

  /** The HTTP method an annotation names through Jakarta's meta-annotation, as `@GET` does and an application's own may. */
  def httpMethod(annotations: Seq[Annotation]): Seq[String] =
    annotations.flatMap(a => a.metaAnnotations.flatMap(_.instance).collect { case h: HttpMethod => h.value })

  def isRest(a: Annotation): Boolean = a.instance match
    case Some(
          _: Path | _: Produces | _: Consumes | _: PathParam | _: QueryParam | _: HeaderParam | _: FormParam | _: CookieParam | _: MatrixParam |
          _: BeanParam | _: DefaultValue | _: Encoded | _: com.anjunar.scalaee.rs.core.Context
        ) =>
      true
    case _ => a.metaAnnotations.exists(m => m.instance.exists(i => i.isInstanceOf[HttpMethod] || i.isInstanceOf[NameBinding]))

  /** What a method is read from: its annotations and, by position, its parameters'. */
  final class Read(val method: Seq[Annotation], val parameters: Seq[Seq[Annotation]], val inherited: Boolean)

  /** Annotation inheritance by the specification's rule (Spec 3.6, MATERIAL M1): a method whose own declaration, or one
    * of whose parameters, carries an annotation of this API is read as it is declared, and nothing is inherited;
    * otherwise the annotations of the method it overrides or implements count. Reflection has those in
    * `annotations`, computed at build time, also where the trait that declares them is not described itself.
    */
  def read(method: Method[?]): Read =
    val own = method.declaredAnnotations.exists(isRest) || method.parameters.exists(_.declaredAnnotations.exists(isRest))
    if own then new Read(method.declaredAnnotations, method.parameters.map(_.declaredAnnotations), false)
    else new Read(method.annotations, method.parameters.map(_.annotations), true)

  def instances[A](annotations: Seq[Annotation])(pick: PartialFunction[Any, A]): Seq[A] =
    annotations.flatMap(_.instance).collect(pick)

/** The request headers a browser's program cannot set: the Fetch standard's list (MATERIAL W1, 11.5). */
object Headers:
  private val forbidden = Set(
    "accept-charset", "accept-encoding", "access-control-request-headers", "access-control-request-method", "connection", "content-length",
    "cookie", "cookie2", "date", "dnt", "expect", "host", "keep-alive", "origin", "referer", "set-cookie", "te", "trailer", "transfer-encoding",
    "upgrade", "via"
  )

  def isForbidden(name: String): Boolean =
    val n = name.toLowerCase
    forbidden.contains(n) || n.startsWith("proxy-") || n.startsWith("sec-")
