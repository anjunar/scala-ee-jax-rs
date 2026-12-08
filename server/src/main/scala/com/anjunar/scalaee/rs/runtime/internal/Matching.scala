package com.anjunar.scalaee.rs.runtime.internal

import java.util.regex.Pattern

import scala.collection.mutable

import com.anjunar.scalaee.rs.core.MediaType

// Matching (docs/ARCHITECTURE.md 6): the specification's algorithm (Spec 3.7, 3.8) on trees over literal segments made
// at deployment; a variable without a pattern is matched without the regular-expression engine. RS0's experiment 5
// built it beside a reference that follows the text step by step, and both answered 2103 requests alike (C31); this is
// that tree, on the API's media types. Where the text is silent or broken, the readings of 6 (D1 to D9):
//   D1  Step 2(h): M is the sub-resource methods kept in E whose expression is R_match (JAX-RS 2.0's condition).
//   D2  Matrix parameters are removed from every segment before matching.
//   D3  Specificity is a rank, n/m > n/(wildcard) > (wildcard)/(wildcard), also in step 3's partial order.
//   D4  Members or methods that the keys cannot order keep the order of declaration; the answer notes the tie.
//   D5  A request without Content-Type passes step 3's consumes filter, and its primary key uses the wildcard type.
//   D6  A leading '/' of a template is ignored; a sub-resource template is matched as '/' + template.
//   D7  A template's literal text is encoded by 3.4, and its escapes are normalized as the request's are (3.7.1).
//   D8  An automatic OPTIONS and a 405 list the HTTP methods of M, HEAD where there is GET, and OPTIONS.
//   D9  3.8's M: the accepted types outer, the produced types inner, a stable sort: among types its keys cannot order,
//       the client's order decides, then the server's.
// Sub-resource locators come after 1.0 (Q-RS9), and the model makes none; the tree keeps them because the corpus of
// experiment 5 has them, and the corpus is this matcher's conformance program (18.3).

/** A resource method or a locator as matching sees it. `http` empty for a locator; `path` its own template; `target`
  * the class a locator returns; `payload` what the runtime gets back with the answer (its resource method).
  */
final case class MethodSpec(
    id: String,
    http: Option[String],
    path: Option[String],
    produces: Seq[MediaType],
    consumes: Seq[MediaType],
    target: Option[String],
    payload: AnyRef | Null = null
):
  def isLocator: Boolean = http.isEmpty

/** A resource class as matching sees it: `path` empty for a class that only a locator reaches. */
final case class ClassSpec(id: String, path: Option[String], produces: Seq[MediaType], consumes: Seq[MediaType], methods: Seq[MethodSpec])

/** What matching is given of a request: its method, its raw path (below the application's), `Accept` and
  * `Content-Type` as sent, empty where absent.
  */
final case class MatchRequest(method: String, path: String, accept: String, contentType: String)

/** What a request is answered with as far as matching decides it: the status; the method chosen, with the values of the
  * path's variables still encoded, by name in the order of the templates; the response's media type by 3.8 for an
  * entity whose writers produce any type; the `Allow` list; notes, for logs and reports. `core` is the form
  * experiment 5 compared with RESTEasy.
  */
final class Outcome(
    val status: Int,
    val chosen: MethodModel | Null,
    val rawVars: Vector[(String, String)],
    val mediaType: String,
    val allow: Seq[String],
    val notes: Seq[String],
    /** The matched parts of the path: the class template's, then the method's (UriInfo.matchedUris). */
    val matched: Seq[String],
    val accept: Seq[MediaType]
):
  def method: String = if chosen == null then (if status == 200 && allow.nonEmpty then "automatic-options" else "") else chosen.nn.label

  /** The variables decoded, by name, sorted; a name that occurs twice keeps both values. */
  def vars: Seq[(String, String)] =
    rawVars.map(_._1).distinct.sorted.map(n => n -> rawVars.collect { case (`n`, v) => PathText.decode(v) }.mkString("|"))

  def core: String =
    val sb = new StringBuilder
    sb.append(status)
    if method.nonEmpty then sb.append(' ').append(method)
    val v = vars
    if v.nonEmpty then sb.append(" {").append(v.map((n, x) => s"$n=$x").mkString(",")).append('}')
    if mediaType.nonEmpty then sb.append(' ').append(mediaType)
    if allow.nonEmpty then sb.append(" allow=").append(allow.mkString(","))
    sb.toString

  def show: String = if notes.isEmpty then core else s"$core | ${notes.mkString("; ")}"

object Outcome:
  def status(code: Int, notes: collection.Seq[String] = Nil): Outcome = new Outcome(code, null, Vector.empty, "", Nil, notes.toSeq, Nil, Nil)

// ---------------------------------------------------------------------------------------------------------------------
// Templates (3.4, 3.7.3)

enum Part:
  case Lit(text: String)
  case Var(name: String, pattern: Option[String])

/** The variables' values (still encoded) and the final capturing group of a match. */
final class TemplateMatch(val vars: Vector[(String, String)], val rest: String)

/** A URI template of `@Path`, compiled by 3.7.3: its expression R(A), the sort keys of 3.7.2, and its segments for the
  * matcher without regular expressions. A pattern that the platform's regular expressions refuse throws here, at
  * deployment.
  */
final class Template private (val source: String, val leadingSlash: Boolean, val parts: Vector[Part]):
  val variables: Vector[String] = parts.collect { case Part.Var(n, _) => n }

  private val compiled: (String, Vector[Int], Int) =
    val sb = new StringBuilder
    val vg = Vector.newBuilder[Int]
    var g  = 0
    for p <- parts do
      p match
        case Part.Lit(t) => sb.append(Template.escape(t))
        case Part.Var(_, pattern) =>
          g += 1
          vg += g
          sb.append('(').append(pattern.getOrElse("[^/]+?")).append(')')
          g += pattern.fold(0)(Template.groupsIn)
    sb.append("(/.*)?")
    (sb.toString, vg.result(), g + 1)

  /** R(A), the group of each variable and the final group. */
  val regex: String          = compiled._1
  private val varGroups      = compiled._2
  private val finalGroup     = compiled._3

  /** The keys of 3.7.2 1(e) and 2(f): literal characters, capturing groups but the final one, groups with a pattern. */
  val literalChars: Int = parts.collect { case Part.Lit(t) => t.length }.sum
  val groups: Int       = finalGroup - 1
  val nonDefault: Int   = parts.count { case Part.Var(_, p) => p.isDefined; case _ => false }

  /** Only literals and variables without a pattern: matched by segments, without the regular-expression engine. */
  val simple: Boolean = nonDefault == 0

  val pattern: Pattern | Null = if simple then null else Pattern.compile(regex)

  /** The template's segments after its leading '/': a segment is a list of parts, an empty list an empty segment. */
  val segments: Array[Array[Part]] =
    if parts.isEmpty then Array.empty
    else
      val segs  = mutable.ArrayBuffer(mutable.ArrayBuffer.empty[Part])
      var first = true
      for p <- parts do
        p match
          case Part.Lit(t) =>
            val text = if first && leadingSlash then t.stripPrefix("/") else t
            text.split("/", -1).zipWithIndex.foreach { (piece, k) =>
              if k > 0 then segs += mutable.ArrayBuffer.empty[Part]
              if piece.nonEmpty then segs.last += Part.Lit(piece)
            }
          case v: Part.Var => segs.last += v
        first = false
      segs.map(_.toArray).toArray

  /** The leading segments that are literal text only: the template's place in a tree. */
  val literalPrefix: Vector[String] =
    segments.iterator.takeWhile(_.forall(_.isInstanceOf[Part.Lit])).map(_.collect { case Part.Lit(t) => t }.mkString).toVector

  private val varBase: Array[Int] = segments.scanLeft(0)((n, seg) => n + seg.count(_.isInstanceOf[Part.Var])).toArray

  /** Matches by R(A): null where it does not match. */
  def matchRegex(u: String): TemplateMatch | Null =
    val m = Pattern.compile(regex).matcher(u)
    matchWith(m)

  private def matchWith(m: java.util.regex.Matcher): TemplateMatch | Null =
    if !m.matches() then null
    else
      val vars = variables.indices.map(i => variables(i) -> Option(m.group(varGroups(i))).getOrElse("")).toVector
      new TemplateMatch(vars, Option(m.group(finalGroup)).getOrElse(""))

  /** Matches a simple template segment by segment, with the result R(A) gives: each variable as short as the rest of
    * its segment allows, in order. A variable cannot cross a '/', so the segments are independent.
    */
  def matchSegments(u: String): TemplateMatch | Null =
    if segments.isEmpty then (if u.isEmpty || u.charAt(0) == '/' then new TemplateMatch(Vector.empty, u) else null)
    else
      var pos = 0
      if leadingSlash then
        if u.isEmpty || u.charAt(0) != '/' then return null
        pos = 1
      val found = new Array[Int](2 * variables.size)
      var i     = 0
      while i < segments.length do
        if i > 0 then
          if pos >= u.length || u.charAt(pos) != '/' then return null
          pos += 1
        val slash = u.indexOf('/', pos)
        val end   = if slash < 0 then u.length else slash
        if !Template.matchSegment(segments(i), 0, u, pos, end, found, varBase(i)) then return null
        pos = end
        i += 1
      val vars = variables.indices.map(k => variables(k) -> u.substring(found(2 * k), found(2 * k + 1))).toVector
      new TemplateMatch(vars, u.substring(pos))

  def matchFast(u: String): TemplateMatch | Null = if simple then matchSegments(u) else matchWith(pattern.nn.matcher(u))

  /** Whether every path this template matches exactly is matched exactly by `other` too. Decided segment by segment for
    * simple templates: a literal segment lies within the same literal or a lone variable, a lone variable within a lone
    * variable. Anything else (several parts in a segment, a pattern) is left undecided: false.
    */
  def within(other: Template): Boolean =
    simple && other.simple && segments.length == other.segments.length && segments.indices.forall(i => Template.segmentWithin(segments(i), other.segments(i)))

  /** Whether every path this template matches exactly begins with a match of `prefix`'s segments, the rest being
    * `prefix`'s final group: step 1's question for a class template (3.7.2 1). Simple templates only, as `within`.
    */
  def startsWithin(prefix: Template): Boolean =
    simple && prefix.simple && prefix.segments.length <= segments.length && prefix.segments.indices.forall(i => Template.segmentWithin(segments(i), prefix.segments(i)))

object Template:
  def ofClass(source: String): Template  = parse(source, leading = false)
  def ofMethod(source: String): Template = parse(source, leading = true)

  private def parse(source: String, leading: Boolean): Template =
    val body  = if source.startsWith("/") then source.substring(1) else source
    val text  = if leading then "/" + body else body
    val parts = Vector.newBuilder[Part]
    val lit   = new StringBuilder
    var i     = 0
    while i < text.length do
      if text.charAt(i) == '{' then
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
        if lit.nonEmpty then
          parts += Part.Lit(PathText.encodeTemplateText(lit.toString))
          lit.clear()
        parts += (if colon < 0 then Part.Var(inner.trim, None) else Part.Var(inner.substring(0, colon).trim, Some(inner.substring(colon + 1).trim).filter(_.nonEmpty)))
        i = j
      else
        lit.append(text.charAt(i))
        i += 1
    if lit.nonEmpty then parts += Part.Lit(PathText.encodeTemplateText(lit.toString))
    val all = parts.result()
    // 3.7.3, 4: a final '/' is removed.
    val trimmed = all.lastOption match
      case Some(Part.Lit(t)) if t.endsWith("/") => if t.length == 1 then all.dropRight(1) else all.dropRight(1) :+ Part.Lit(t.dropRight(1))
      case _                                    => all
    new Template(source, leading, trimmed)

  /** 3.7.3, 2: the characters that regular expressions give a meaning, escaped. */
  def escape(t: String): String =
    val sb = new StringBuilder
    for c <- t do
      if "\\^$.|?*+()[]{}".indexOf(c.toInt) >= 0 then sb.append('\\')
      sb.append(c)
    sb.toString

  /** The capturing groups of a pattern: '(' not escaped, not "(?", not in a character class. */
  def groupsIn(p: String): Int =
    var n       = 0
    var i       = 0
    var inClass = false
    while i < p.length do
      val c = p.charAt(i)
      if c == '\\' then i += 2
      else
        if inClass then { if c == ']' then inClass = false }
        else if c == '[' then inClass = true
        else if c == '(' && !(i + 1 < p.length && p.charAt(i + 1) == '?') then n += 1
        i += 1
    n

  private[internal] def segmentWithin(a: Array[Part], b: Array[Part]): Boolean =
    (a.toSeq, b.toSeq) match
      case (Seq(Part.Lit(x)), Seq(Part.Lit(y))) => x == y
      case (Seq(Part.Lit(_)), Seq(_: Part.Var)) => true
      case (Seq(_: Part.Var), Seq(_: Part.Var)) => true
      case (Seq(), Seq())                       => true
      case _                                    => false

  /** One segment: literals compared, each variable tried from one character on, as a reluctant group is. */
  private[internal] def matchSegment(parts: Array[Part], k: Int, u: String, pos: Int, to: Int, found: Array[Int], v: Int): Boolean =
    if k == parts.length then pos == to
    else
      parts(k) match
        case Part.Lit(t) => pos + t.length <= to && u.startsWith(t, pos) && matchSegment(parts, k + 1, u, pos + t.length, to, found, v)
        case _: Part.Var =>
          if k == parts.length - 1 then
            // The last part of its segment takes the rest of it.
            if to > pos then
              found(2 * v) = pos
              found(2 * v + 1) = to
              true
            else false
          else
            var e = pos + 1
            while e <= to do
              if matchSegment(parts, k + 1, u, e, to, found, v + 1) then
                found(2 * v) = pos
                found(2 * v + 1) = e
                return true
              e += 1
            false

  /** 3.7.2 1(e): literal characters, then capturing groups, then groups with a pattern, each descending. */
  def keyCompare(a: Template, b: Template): Int =
    if a.literalChars != b.literalChars then Integer.compare(b.literalChars, a.literalChars)
    else if a.groups != b.groups then Integer.compare(b.groups, a.groups)
    else Integer.compare(b.nonDefault, a.nonDefault)

// ---------------------------------------------------------------------------------------------------------------------
// Media types (3.5, 3.7.2 step 3, 3.8)

/** A combined type n/m;q;qs;d of 3.7.2. */
final case class Combined(tpe: String, sub: String, q: Double, qs: Double, d: Int):
  // D3: n/m > n/(wildcard) > (wildcard)/(wildcard).
  def rank: Int         = if tpe == "*" then 0 else if sub == "*" then 1 else 2
  def concrete: Boolean = rank == 2

object Combined:
  /** S(p1, p2): the most specific type of a client's and a server's, with q, qs and the distance d; null for the
    * incompatible.
    */
  def s(client: MediaType, server: MediaType): Combined | Null =
    if !client.isCompatible(server) then null
    else
      var d = 0
      val t =
        if client.isWildcardType != server.isWildcardType then
          d += 1
          if client.isWildcardType then server.mainType else client.mainType
        else client.mainType
      val st =
        if client.isWildcardSubtype != server.isWildcardSubtype then
          d += 1
          if client.isWildcardSubtype then server.subtype else client.subtype
        else client.subtype
      Combined(t, st, client.q, server.qs, d)

  /** The total order of 3.7.2, positive where a > b; the incompatible is below every type. */
  def compare(a: Combined | Null, b: Combined | Null): Int =
    if a == null then (if b == null then 0 else -1)
    else if b == null then 1
    else if a.rank != b.rank then Integer.compare(a.rank, b.rank)
    else if a.q != b.q then java.lang.Double.compare(a.q, b.q)
    else if a.qs != b.qs then java.lang.Double.compare(a.qs, b.qs)
    else Integer.compare(b.d, a.d)

  def max(xs: Iterable[Combined | Null]): Combined | Null =
    var best: Combined | Null = null
    for x <- xs do if compare(x, best) > 0 then best = x
    best

// ---------------------------------------------------------------------------------------------------------------------
// The routes, as deployment makes them from the classes

final class MethodModel(val owner: ClassModel, val spec: MethodSpec):
  val label: String                  = s"${owner.spec.id}.${spec.id}"
  val template: Template | Null      = spec.path.map(Template.ofMethod).orNull
  val produces: Seq[MediaType]       = if spec.produces.nonEmpty then spec.produces else owner.spec.produces
  val consumes: Seq[MediaType]       = if spec.consumes.nonEmpty then spec.consumes else owner.spec.consumes
  val producesOrAll: Seq[MediaType]  = if produces.isEmpty then Seq(MediaType.WILDCARD_TYPE) else produces
  val consumesOrAll: Seq[MediaType]  = if consumes.isEmpty then Seq(MediaType.WILDCARD_TYPE) else consumes
  def isLocator: Boolean             = spec.isLocator
  def isResourceMethod: Boolean      = !isLocator && template == null
  /** The variables' names with the values of a match of an expression equal to this template's. */
  def named(m: TemplateMatch): Vector[(String, String)] = template.nn.variables.zip(m.vars.map(_._2))

final class ClassModel(val spec: ClassSpec):
  val template: Template | Null            = spec.path.map(Template.ofClass).orNull
  val methods: Vector[MethodModel]         = spec.methods.map(new MethodModel(this, _)).toVector
  val resourceMethods: Vector[MethodModel] = methods.filter(_.isResourceMethod)
  val hasSubResources: Boolean             = methods.exists(_.template != null)
  def named(m: TemplateMatch): Vector[(String, String)] = template.nn.variables.zip(m.vars.map(_._2))

/** A problem or warning of the routes, with the methods it concerns. */
final class RouteNote(val message: String, val methods: Seq[MethodModel])

/** The routes of a deployment: the classes, the problems that make it fail, the warnings, the shadowed templates. */
final class Routes(specs: Seq[ClassSpec]):
  val classes: Vector[ClassModel]   = specs.map(new ClassModel(_)).toVector
  val byId: Map[String, ClassModel] = classes.map(c => c.spec.id -> c).toMap
  val roots: Vector[ClassModel]     = classes.filter(_.template != null)

  /** The sets of classes that step 2 sees together: root classes of one expression (C'), and each other class alone. */
  private val groups: Vector[Vector[ClassModel]] =
    roots.groupBy(_.template.nn.regex).values.toVector.sortBy(g => classes.indexOf(g.head)) ++ classes.filter(_.template == null).map(Vector(_))

  // Section 6, C32. Two methods of one class expression and one method expression with one HTTP method are ambiguous
  // when a request with one concrete Content-Type and one concrete type in Accept reaches both and step 3's keys are
  // equal: no client can choose either, and deployment fails. Where only a request with a wildcard leaves them equal,
  // 3.7.2 asks for a warning and lets the implementation choose: the order of declaration decides (D4).
  val (problems: Vector[RouteNote], warnings: Vector[RouteNote]) =
    val errors = mutable.ArrayBuffer.empty[RouteNote]
    val ties   = mutable.ArrayBuffer.empty[RouteNote]
    for group <- groups do
      val ms = group.flatMap(_.methods).filterNot(_.isLocator)
      for (_, same) <- ms.groupBy(m => (Option(m.template).fold("")(_.nn.regex), m.spec.http)).toVector.sortBy(g => ms.indexOf(g._2.head)) if same.size > 1 do
        for i <- same.indices; j <- same.indices if i < j do
          val (a, b) = (same(i), same(j))
          val where  = s"${a.spec.http.get} ${Ambiguity.place(a)}: ${a.label}, ${b.label}"
          Ambiguity.exact(a, b) match
            case Some(request) => errors += new RouteNote(s"ambiguous $where; $request", Seq(a, b))
            case None          => Ambiguity.wildcard(a, b).foreach(request => ties += new RouteNote(s"tie under wildcards $where; $request", Seq(a, b)))
    (errors.toVector, ties.toVector)

  // Section 6, C33: within one set of classes (step 2), a template A whose paths all match a template B that step 2
  // orders after A takes those paths, and B's HTTP methods that A's template lacks answer 405 there. RS1 adds step 1:
  // a class template that step 1 orders before B's class and that every path of B's method begins with takes those
  // paths, and B's method is not reached there. Decided for simple templates (Template.within, startsWithin).
  val shadows: Vector[RouteNote] =
    val out = mutable.ArrayBuffer.empty[RouteNote]
    for group <- groups do
      val ms      = group.flatMap(_.methods).filter(m => !m.isLocator && m.template != null)
      val byRegex = ms.groupBy(_.template.nn.regex).values.toVector.sortBy(g => ms.indexOf(g.head))
      for a <- byRegex; b <- byRegex if a ne b do
        val (ta, tb) = (a.head.template.nn, b.head.template.nn)
        if Template.keyCompare(ta, tb) < 0 && ta.within(tb) then
          val missing = b.flatMap(_.spec.http).distinct.filterNot(v => a.exists(_.spec.http.contains(v)))
          if missing.nonEmpty then
            val callers = b.filter(m => m.spec.http.exists(missing.contains))
            out += new RouteNote(s"shadowed ${missing.mkString(",")} ${Ambiguity.place(b.head)} at ${Ambiguity.place(a.head)}: 405 where ${callers.map(_.label).mkString(", ")} would answer", callers)
    val rootGroups = groups.filter(_.head.template != null)
    for b <- rootGroups; m <- b.flatMap(_.methods) if !m.isLocator do
      val full = Template.ofClass(Ambiguity.place(m))
      val takers = rootGroups.filter { a =>
        (a ne b) && Template.keyCompare(a.head.template.nn, b.head.template.nn) < 0 && full.startsWithin(a.head.template.nn) &&
        (full.segments.length == a.head.template.nn.segments.length || a.exists(_.hasSubResources))
      }
      takers.headOption.foreach { a =>
        out += new RouteNote(s"shadowed ${m.spec.http.get} ${Ambiguity.place(m)} by the class template ${a.head.spec.path.get.stripPrefix("/")} (${a.map(_.spec.id).mkString("+")}): ${m.label} is not reached", Seq(m))
      }
    out.toVector

/** The deployment check of section 6: requests that leave two methods equal under step 3's keys. */
object Ambiguity:
  private val Other = "x-other"

  /** One representative of each class of concrete types that the given types treat alike: every concrete type they
    * name, another subtype of every type they name, and another type.
    */
  def representatives(types: Seq[MediaType]): Vector[MediaType] =
    val named = types.filter(_.isConcrete).map(_.withoutParameters)
    val names = types.filterNot(_.isWildcardType).map(_.mainType)
    (named ++ names.map(MediaType(_, Other)) :+ MediaType(Other, Other)).distinct.toVector

  /** Step 3's keys for one request, or null where its filters drop the method; contentType null: none. */
  private def keys(m: MethodModel, contentType: MediaType | Null, accept: Seq[MediaType]): (Combined | Null, Combined | Null) | Null =
    if contentType != null && !m.consumesOrAll.exists(_.isCompatible(contentType.nn)) then null
    else if !accept.exists(a => a.q > 0 && m.producesOrAll.exists(_.isCompatible(a))) then null
    else (Step3.primary(m, if contentType == null then MediaType.WILDCARD_TYPE else contentType.nn), Step3.secondary(m, accept))

  private def tie(a: MethodModel, b: MethodModel, contentType: MediaType | Null, accept: Seq[MediaType]): Boolean =
    val ka = keys(a, contentType, accept)
    val kb = keys(b, contentType, accept)
    ka != null && kb != null && Combined.compare(ka.nn._1, kb.nn._1) == 0 && Combined.compare(ka.nn._2, kb.nn._2) == 0

  /** A representative as a reader would write it: `any` for another type, `n/(other)` for another subtype of n. */
  private def name(m: MediaType): String =
    if m.mainType == Other then "any" else if m.subtype == Other then s"${m.mainType}/(other)" else m.essence

  private def show(contentType: MediaType | Null, accept: Seq[MediaType]): String =
    val ct = if contentType == null then "no Content-Type" else s"Content-Type ${name(contentType.nn)}"
    s"$ct, Accept ${accept.map(name).mkString(", ")}"

  /** A request with one concrete Content-Type and one concrete accepted type that leaves both methods equal. */
  def exact(a: MethodModel, b: MethodModel): Option[String] =
    val cts = representatives(a.consumesOrAll ++ b.consumesOrAll)
    val acs = representatives(a.producesOrAll ++ b.producesOrAll)
    (for t <- cts.iterator; x <- acs.iterator if tie(a, b, t, Seq(x)) yield show(t, Seq(x))).nextOption()

  /** A request with a wildcard that leaves both methods equal. */
  def wildcard(a: MethodModel, b: MethodModel): Option[String] =
    val cts     = (null: MediaType | Null) +: representatives(a.consumesOrAll ++ b.consumesOrAll)
    val acs     = representatives(a.producesOrAll ++ b.producesOrAll)
    val accepts = Vector(Seq(MediaType.WILDCARD_TYPE)) ++ acs.map(_.mainType).distinct.map(n => Seq(MediaType(n, "*"))) ++ acs.map(Seq(_)) ++
      (for i <- acs.indices; j <- acs.indices if i < j yield Seq(acs(i), acs(j)))
    (for t <- cts.iterator; x <- accepts.iterator if tie(a, b, t, x) yield show(t, x)).nextOption()

  /** The templates of a method's class and of the method, for a message. */
  def place(m: MethodModel): String =
    val c = m.owner.spec.path.fold(s"(${m.owner.spec.id})")(_.stripPrefix("/").stripSuffix("/"))
    m.spec.path.fold(c)(p => s"$c/${p.stripPrefix("/")}")

// ---------------------------------------------------------------------------------------------------------------------
// Step 3 and 3.8

object Step3:
  /** The candidates of M, each with the values of its path's variables. */
  def choose(candidates: Seq[(MethodModel, Vector[(String, String)])], req: MatchRequest, notes: mutable.ArrayBuffer[String], matched: Seq[String]): Outcome =
    val verb   = req.method.toUpperCase
    var byVerb = candidates.filter(_._1.spec.http.contains(verb))
    if byVerb.isEmpty && verb == "HEAD" then
      byVerb = candidates.filter(_._1.spec.http.contains("GET"))
      if byVerb.nonEmpty then notes += "HEAD by GET"
    if byVerb.isEmpty then
      val verbs = candidates.flatMap(_._1.spec.http).toSet
      val allow = (verbs ++ (if verbs("GET") then Set("HEAD") else Set.empty) + "OPTIONS").toSeq.sorted
      return
        if verb == "OPTIONS" then new Outcome(200, null, Vector.empty, "", allow, notes.toSeq, matched, Nil)
        else new Outcome(405, null, Vector.empty, "", allow, notes.toSeq, matched, Nil)
    val contentType =
      if req.contentType.isEmpty then null
      else
        try MediaType.parse(req.contentType)
        catch case _: IllegalArgumentException => return Outcome.status(400, notes :+ s"the Content-Type '${req.contentType}' is not a media type")
    val byConsumes = if contentType == null then byVerb else byVerb.filter(_._1.consumesOrAll.exists(_.isCompatible(contentType)))
    if byConsumes.isEmpty then return Outcome.status(415, notes)
    val accept =
      try
        val a = MediaType.parseList(req.accept)
        if a.isEmpty then Seq(MediaType.WILDCARD_TYPE) else a
      catch case _: IllegalArgumentException => return Outcome.status(400, notes :+ s"the Accept '${req.accept}' is not a list of media types")
    val byProduces = byConsumes.filter((m, _) => accept.exists(a => a.q > 0 && m.producesOrAll.exists(_.isCompatible(a))))
    if byProduces.isEmpty then return Outcome.status(406, notes)
    val t      = if contentType == null then MediaType.WILDCARD_TYPE else contentType
    val keyed  = byProduces.map((m, v) => (m, v, primary(m, t), secondary(m, accept)))
    val sorted = keyed.sortWith { (x, y) => val c = Combined.compare(x._3, y._3); if c != 0 then c > 0 else Combined.compare(x._4, y._4) > 0 }
    val best   = sorted.head
    val tied   = sorted.tail.takeWhile(x => Combined.compare(x._3, best._3) == 0 && Combined.compare(x._4, best._4) == 0)
    if tied.nonEmpty then notes += s"tie in step 3: ${(best +: tied).map(_._1.label).mkString(", ")}"
    responseType(best._1.producesOrAll, accept) match
      // Without @Produces the producible types are those of the writers for the entity's class (3.8), which only
      // stage 8 knows: the method is chosen, and its media type is left open ("").
      case null if best._1.produces.isEmpty => new Outcome(200, best._1, best._2, "", Nil, notes.toSeq :+ "3.8 left to the writers", matched, accept)
      case null                             => Outcome.status(406, notes :+ "3.8 finds no type")
      case tpe                              => new Outcome(200, best._1, best._2, tpe.nn, Nil, notes.toSeq, matched, accept)

  // Step 3's primary key: the greatest S(t, c) over the method's consumed types; t is the wildcard type without a
  // Content-Type (D5).
  def primary(m: MethodModel, t: MediaType): Combined | Null = Combined.max(m.consumesOrAll.map(c => Combined.s(t, c)))

  // Step 3's secondary key: the greatest S(a, p) over the accepted and the produced types.
  def secondary(m: MethodModel, accept: Seq[MediaType]): Combined | Null = Combined.max(for a <- accept; p <- m.producesOrAll yield Combined.s(a, p))

  /** 3.8 with the producible types P: the first concrete type of their combinations with `Accept`, ordered by
    * specificity, q and qs (D9: a stable sort, the client's order first); application/octet-stream where only the
    * wildcard type or application/(wildcard) remain; null for 406.
    */
  def responseType(producible: Seq[MediaType], accept: Seq[MediaType]): String | Null =
    val sorted = ordered(producible, accept)
    if sorted.isEmpty then null
    else
      sorted.find(_.concrete) match
        case Some(c)                       => s"${c.tpe}/${c.sub}"
        case None if sorted.exists(octets) => MediaType.APPLICATION_OCTET_STREAM
        case None                          => null

  /** The combinations of `Accept` and the producible types in 3.8's order: specificity, q, qs, the client's order
    * among equals (D9). Stage 8 takes the first concrete one that a writer writes (7.5).
    */
  def ordered(producible: Seq[MediaType], accept: Seq[MediaType]): Seq[Combined] =
    val combined = for a <- accept if a.q > 0; p <- producible if a.isCompatible(p) yield Combined.s(a, p).nn
    combined.sortWith((x, y) => if x.rank != y.rank then x.rank > y.rank else if x.q != y.q then x.q > y.q else x.qs > y.qs)

  /** The wildcard type or application/(wildcard): what 3.8 answers with application/octet-stream. */
  def octets(c: Combined): Boolean = c.tpe == "*" || (c.tpe == "application" && c.sub == "*")

  def tieNote(step: Int, labels: Seq[String]): String = s"tie in step $step: ${labels.mkString(", ")}"

// ---------------------------------------------------------------------------------------------------------------------
// The tree

final class Tree(val routes: Routes):
  private final class Node[E]:
    val children: mutable.HashMap[String, Node[E]] = mutable.HashMap.empty
    val entries: mutable.ArrayBuffer[E]           = mutable.ArrayBuffer.empty

  private def insert[E](root: Node[E], at: Vector[String], e: E): Unit =
    var n = root
    for s <- at do n = n.children.getOrElseUpdate(s, new Node[E])
    n.entries += e

  /** The entries along the segments of u from `from` on (-1: none); the trees hold every template that can match. */
  private def collect[E](node: Node[E], u: String, from: Int, out: mutable.ArrayBuffer[E]): Unit =
    out ++= node.entries
    if from >= 0 then
      val slash = u.indexOf('/', from)
      val end   = if slash < 0 then u.length else slash
      node.children.get(u.substring(from, end)) match
        case Some(child) => collect(child, u, if slash < 0 then -1 else slash + 1, out)
        case None        =>

  /** One expression of step 2 with its methods, or its locators. */
  private final class MethodEntry(val template: Template, val members: Vector[MethodModel], val locator: Boolean, val rank: Int)

  /** Step 2 for a set of classes C': its resource methods and its tree of sub-resource methods and locators. */
  private final class Stage2(val classes: Vector[ClassModel]):
    val resourceMethods: Vector[MethodModel] = classes.flatMap(_.resourceMethods)
    val root: Node[MethodEntry]              = new Node
    locally {
      val ms      = classes.flatMap(_.methods).filter(_.template != null)
      val grouped = ms.groupBy(m => (m.template.nn.regex, m.isLocator)).values.toVector.sortBy(g => ms.indexOf(g.head))
      val ordered = grouped.sortWith { (a, b) =>
        val k = Template.keyCompare(a.head.template.nn, b.head.template.nn)
        if k != 0 then k < 0 else java.lang.Boolean.compare(a.head.isLocator, b.head.isLocator) < 0
      }
      ordered.zipWithIndex.foreach((g, i) => insert(root, g.head.template.nn.literalPrefix, new MethodEntry(g.head.template.nn, g, g.head.isLocator, i)))
    }

  /** One expression of step 1 with its classes (C'). */
  private final class ClassEntry(val template: Template, val classes: Vector[ClassModel], val rank: Int):
    val anySubResources: Boolean = classes.exists(_.hasSubResources)
    val stage2: Stage2           = new Stage2(classes)

  private val root1: Node[ClassEntry] = new Node
  locally {
    val grouped = routes.roots.groupBy(_.template.nn.regex).values.toVector.sortBy(g => routes.roots.indexOf(g.head))
    val ordered = grouped.sortWith((a, b) => Template.keyCompare(a.head.template.nn, b.head.template.nn) < 0)
    ordered.zipWithIndex.foreach((g, i) => insert(root1, g.head.template.nn.literalPrefix, new ClassEntry(g.head.template.nn, g, i)))
  }

  private val targets: Map[String, Stage2] =
    routes.classes.flatMap(_.methods).filter(_.isLocator).flatMap(_.spec.target).distinct.map(id => id -> new Stage2(Vector(routes.byId(id)))).toMap

  /** The matched part of the path, for UriInfo.matchedUris: what the template matched, without the final group. */
  private def matchedPart(u: String, m: TemplateMatch): String = u.substring(0, u.length - m.rest.length)

  def apply(req: MatchRequest): Outcome =
    val notes = mutable.ArrayBuffer.empty[String]
    val refused = PathText.refusal(req.path)
    if refused.isDefined then return Outcome.status(400, refused.toSeq)
    val u0 = PathText.prepare(req.path)
    // Step 1
    val found1 = mutable.ArrayBuffer.empty[ClassEntry]
    collect(root1, u0, 0, found1)
    found1.sortInPlaceBy(_.rank)
    var chosen: ClassEntry | Null    = null
    var match1: TemplateMatch | Null = null
    val ties1                        = mutable.ArrayBuffer.empty[ClassEntry]
    var i                            = 0
    while i < found1.size && (chosen == null || Template.keyCompare(found1(i).template, chosen.nn.template) == 0) do
      val e = found1(i)
      val m = e.template.matchFast(u0)
      if m != null && (m.rest.isEmpty || m.rest == "/" || e.anySubResources) then
        if chosen == null then
          chosen = e
          match1 = m
        ties1 += e
      i += 1
    if chosen == null then return Outcome.status(404)
    if ties1.size > 1 then notes += Step3.tieNote(1, ties1.map(_.classes.map(_.spec.id).mkString("+")).toSeq)
    var stage   = chosen.nn.stage2
    var cPrime  = chosen.nn.classes.map(c => (c, c.named(match1.nn)))
    var u       = match1.nn.rest
    val matched = mutable.ArrayBuffer(matchedPart(u0, match1.nn))
    // Step 2
    while true do
      if u.isEmpty || u == "/" then
        if stage.resourceMethods.nonEmpty then
          val vars = cPrime.toMap
          return Step3.choose(stage.resourceMethods.map(x => (x, vars(x.owner))), req, notes, matched.toSeq)
      val found2 = mutable.ArrayBuffer.empty[MethodEntry]
      collect(stage.root, u, if u.startsWith("/") then 1 else -1, found2)
      found2.sortInPlaceBy(_.rank)
      var head: MethodEntry | Null     = null
      var match2: TemplateMatch | Null = null
      val ties2                        = mutable.ArrayBuffer.empty[MethodEntry]
      var k                            = 0
      while k < found2.size && (head == null || (Template.keyCompare(found2(k).template, head.nn.template) == 0 && found2(k).locator == head.nn.locator)) do
        val e = found2(k)
        val m = e.template.matchFast(u)
        if m != null && (e.locator || m.rest.isEmpty || m.rest == "/") then
          if head == null then
            head = e
            match2 = m
          ties2 += e
        k += 1
      if head == null then return Outcome.status(404, notes)
      if ties2.size > 1 then notes += Step3.tieNote(2, ties2.map(_.members.map(_.label).mkString("+")).toSeq)
      val vars = cPrime.toMap
      matched += matched.last + matchedPart(u, match2.nn)
      if !head.nn.locator then return Step3.choose(head.nn.members.map(x => (x, vars(x.owner) ++ x.named(match2.nn))), req, notes, matched.toSeq)
      if head.nn.members.size > 1 then notes += s"several locators: ${head.nn.members.map(_.label).mkString(", ")}"
      val l = head.nn.members.head
      stage = targets(l.spec.target.get)
      cPrime = Vector((stage.classes.head, vars(l.owner) ++ l.named(match2.nn)))
      u = match2.nn.rest
    throw new IllegalStateException("unreachable")
