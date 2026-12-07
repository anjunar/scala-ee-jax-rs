package com.anjunar.scalaee.rs.rs0.matching

import java.nio.charset.StandardCharsets.UTF_8
import java.util.regex.Pattern

import scala.collection.mutable

// RS0, experiment 5 (ARCHITECTURE.md 6, 18.1): matching by Jakarta REST 4.0's 3.7, twice. `Reference` follows the text
// step by step, with a regular expression for every template it considers. `Tree` is the implementation section 6
// proposes: trees over literal segments made at deployment, templates whose variables have no pattern matched without
// the regular-expression engine. Both answer every request of the corpus alike, which exp5 checks.
//
// Where the text is silent or broken, both take the same decision (docs/rs0/exp5.md):
//   D1  Step 2(h): M is the sub-resource methods kept in E whose expression is R_match. 4.0's text lost the condition
//       that JAX-RS 2.0 stated ("where R_match = R(T_D)"); read literally, M would hold methods whose template does not
//       match, and 2(i)'s locator could never be reached while C' has any sub-resource method.
//   D2  Matrix parameters are removed from every segment before matching. 3.7 does not mention them; RESTEasy removes
//       them; @MatrixParam reads them from the segments.
//   D3  Specificity is a rank, n/m > n/* > */*, as 3.8 uses it as a sort key, also in step 3's partial order.
//   D4  Members or methods that the keys cannot order keep the order of declaration, and the answer notes the tie.
//   D5  A request without Content-Type passes step 3's consumes filter, and its primary key uses */*.
//   D6  A leading '/' of a template is ignored (Path's Javadoc); a sub-resource template is matched as '/' + template
//       against the final group of step 1, which begins with '/' or is empty.
//   D7  A template's literal text is encoded by 3.4, and its escapes are normalized as the request's are (3.7.1).
//   D8  An automatic OPTIONS and a 405 list the HTTP methods of M, HEAD where there is GET, and OPTIONS.
//   D9  3.8 gathers its M with the accepted types outer and the produced types inner, and the sort is stable: among
//       types its keys cannot order, the client's order decides, then the server's. RESTEasy goes by the server's.

// ---------------------------------------------------------------------------------------------------------------------
// The input: resource classes as data, requests, and what matching answers

final case class MethodSpec(id: String, http: Option[String], path: Option[String], produces: Seq[String], consumes: Seq[String], target: Option[String]):
  def isLocator: Boolean = http.isEmpty

final case class ClassSpec(id: String, path: Option[String], produces: Seq[String], consumes: Seq[String], methods: Seq[MethodSpec])

final case class Request(method: String, path: String, accept: String, contentType: String)

/** What a request is answered with as far as matching decides it: a status, the method and its path parameters (decoded),
  * the response's media type by 3.8, the `Allow` list; and notes, which the comparison with RESTEasy leaves out.
  * `core` is `status [method] [{name=value,…}] [media type] [allow=…]`, the form spikes/resteasy-compare writes too.
  */
final case class Outcome(status: Int, method: String, vars: Seq[(String, String)], mediaType: String, allow: Seq[String], notes: Seq[String]):
  def core: String =
    val sb = new StringBuilder
    sb.append(status)
    if method.nonEmpty then sb.append(' ').append(method)
    if vars.nonEmpty then sb.append(" {").append(vars.map((n, v) => s"$n=$v").mkString(",")).append('}')
    if mediaType.nonEmpty then sb.append(' ').append(mediaType)
    if allow.nonEmpty then sb.append(" allow=").append(allow.mkString(","))
    sb.toString
  def show: String = if notes.isEmpty then core else s"$core | ${notes.mkString("; ")}"

object Outcome:
  def status(code: Int, notes: collection.Seq[String] = Nil): Outcome = Outcome(code, "", Nil, "", Nil, notes.toSeq)

// ---------------------------------------------------------------------------------------------------------------------
// URIs: RFC 3986 where 3.4 and 3.7.1 name it. Code of its own, as section 13 says, so that it is the same on every platform.

object Uris:
  private val hexDigits = "0123456789ABCDEF"

  def isUnreserved(c: Char): Boolean =
    (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-' || c == '.' || c == '_' || c == '~'

  private def isHex(c: Char): Boolean = (c >= '0' && c <= '9') || (c >= 'A' && c <= 'F') || (c >= 'a' && c <= 'f')

  private def escapeAt(s: String, i: Int): Boolean = s.charAt(i) == '%' && i + 2 < s.length && isHex(s.charAt(i + 1)) && isHex(s.charAt(i + 2))

  /** RFC 3986 6.2.2.1 and 6.2.2.2: escapes in upper case, those of unreserved characters decoded. */
  def normalizeEscapes(s: String): String =
    if s.indexOf('%') < 0 then s
    else
      val sb = new StringBuilder
      var i  = 0
      while i < s.length do
        if escapeAt(s, i) then
          val b = Integer.parseInt(s.substring(i + 1, i + 3), 16)
          if b < 0x80 && isUnreserved(b.toChar) then sb.append(b.toChar) else sb.append('%').append(s.substring(i + 1, i + 3).toUpperCase)
          i += 3
        else
          sb.append(s.charAt(i))
          i += 1
      sb.toString

  /** RFC 3986 5.2.4, remove_dot_segments; 6.2.2.3 names it. */
  def removeDotSegments(path: String): String =
    if !path.contains(".") then path
    else
      var in  = path
      val out = new StringBuilder
      def dropLastSegment(): Unit =
        val i = out.lastIndexOf("/")
        out.setLength(if i < 0 then 0 else i)
      while in.nonEmpty do
        if in.startsWith("../") then in = in.substring(3)
        else if in.startsWith("./") then in = in.substring(2)
        else if in.startsWith("/./") then in = in.substring(2)
        else if in == "/." then in = "/"
        else if in.startsWith("/../") then { in = in.substring(3); dropLastSegment() }
        else if in == "/.." then { in = "/"; dropLastSegment() }
        else if in == "." || in == ".." then in = ""
        else
          val next = in.indexOf('/', if in.startsWith("/") then 1 else 0)
          val end  = if next < 0 then in.length else next
          out.append(in.substring(0, end))
          in = in.substring(end)
      out.toString

  /** D2: the matrix parameters of every segment removed. */
  def removeMatrix(path: String): String =
    if path.indexOf(';') < 0 then path
    else path.split("/", -1).map { s => val i = s.indexOf(';'); if i < 0 then s else s.substring(0, i) }.mkString("/")

  /** 3.4 and D7: a template's literal text encoded. What a path segment does not allow is percent-encoded as UTF-8; an
    * escape stays and is normalized; '/' separates segments and stays.
    */
  def encodeTemplateText(s: String): String =
    val sb = new StringBuilder
    var i  = 0
    while i < s.length do
      val c = s.charAt(i)
      if escapeAt(s, i) then
        sb.append(s.substring(i, i + 3))
        i += 3
      else if isUnreserved(c) || "!$&'()*+,;=:@/".indexOf(c.toInt) >= 0 then
        sb.append(c)
        i += 1
      else
        val cp = s.codePointAt(i)
        for b <- new String(Character.toChars(cp)).getBytes(UTF_8) do sb.append('%').append(hexDigits((b >> 4) & 0xf)).append(hexDigits(b & 0xf))
        i += Character.charCount(cp)
    normalizeEscapes(sb.toString)

  /** Percent-decoding as UTF-8, as `@PathParam` without `@Encoded` gives a value; what is not an escape stays. */
  def decode(s: String): String =
    if s.indexOf('%') < 0 then s
    else
      val out = new java.io.ByteArrayOutputStream
      var i   = 0
      while i < s.length do
        if escapeAt(s, i) then
          out.write(Integer.parseInt(s.substring(i + 1, i + 3), 16))
          i += 3
        else
          val cp    = s.codePointAt(i)
          val bytes = new String(Character.toChars(cp)).getBytes(UTF_8)
          out.write(bytes, 0, bytes.length)
          i += Character.charCount(cp)
      new String(out.toByteArray, UTF_8)

  /** The path that matching sees (3.7.1, D2): no query, escapes and dot segments normalized, no matrix parameters,
    * relative to the application's path.
    */
  def prepare(raw: String): String =
    val q    = raw.indexOf('?')
    val path = if q < 0 then raw else raw.substring(0, q)
    val p    = removeMatrix(removeDotSegments(normalizeEscapes(path)))
    if p.startsWith("/") then p.substring(1) else p

// ---------------------------------------------------------------------------------------------------------------------
// Templates (3.4, 3.7.3)

enum Part:
  case Lit(text: String)
  case Var(name: String, pattern: Option[String])

/** The variables' values (still encoded) and the final capturing group of a match. */
final class TemplateMatch(val vars: Vector[(String, String)], val rest: String)

/** A URI template of `@Path`, compiled by 3.7.3: its expression R(A), the sort keys of 3.7.2, and its segments for the
  * matcher without regular expressions.
  */
final class Template private (val source: String, val leadingSlash: Boolean, val parts: Vector[Part]):
  val variables: Vector[String] = parts.collect { case Part.Var(n, _) => n }

  /** R(A), the group of each variable and the final group. */
  val (regex, varGroups, finalGroup) =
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

  /** The keys of 3.7.2 1(e) and 2(f): literal characters, capturing groups but the final one, groups with a pattern. */
  val literalChars: Int = parts.collect { case Part.Lit(t) => t.length }.sum
  val groups: Int       = finalGroup - 1
  val nonDefault: Int   = parts.count { case Part.Var(_, p) => p.isDefined; case _ => false }

  /** Only literals and variables without a pattern: matched by segments, without the regular-expression engine. */
  val simple: Boolean = nonDefault == 0

  lazy val pattern: Pattern = Pattern.compile(regex)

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
  def matchRegex(u: String): TemplateMatch =
    val m = pattern.matcher(u)
    if !m.matches() then null
    else
      val vars = variables.indices.map(i => variables(i) -> Option(m.group(varGroups(i))).getOrElse("")).toVector
      new TemplateMatch(vars, Option(m.group(finalGroup)).getOrElse(""))

  /** Matches a simple template segment by segment, with the result R(A) gives: each variable as short as the rest of
    * its segment allows, in order. A variable cannot cross a '/', so the segments are independent.
    */
  def matchSegments(u: String): TemplateMatch =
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

  def matchFast(u: String): TemplateMatch = if simple then matchSegments(u) else matchRegex(u)

  /** Whether every path this template matches exactly is matched exactly by `other` too. Decided segment by segment for
    * simple templates: a literal segment lies within the same literal or a lone variable, a lone variable within a lone
    * variable. Anything else (several parts in a segment, a pattern) is left undecided: false.
    */
  def within(other: Template): Boolean =
    simple && other.simple && segments.length == other.segments.length && segments.indices.forall { i =>
      (segments(i).toSeq, other.segments(i).toSeq) match
        case (Seq(Part.Lit(a)), Seq(Part.Lit(b))) => a == b
        case (Seq(Part.Lit(_)), Seq(_: Part.Var)) => true
        case (Seq(_: Part.Var), Seq(_: Part.Var)) => true
        case (Seq(), Seq())                       => true
        case _                                    => false
    }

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
        if depth != 0 then throw new IllegalArgumentException(s"unbalanced braces in the template '$source'")
        val inner = text.substring(i + 1, j - 1)
        val colon = inner.indexOf(':')
        if lit.nonEmpty then { parts += Part.Lit(Uris.encodeTemplateText(lit.toString)); lit.clear() }
        parts += (if colon < 0 then Part.Var(inner.trim, None) else Part.Var(inner.substring(0, colon).trim, Some(inner.substring(colon + 1).trim)))
        i = j
      else
        lit.append(text.charAt(i))
        i += 1
    if lit.nonEmpty then parts += Part.Lit(Uris.encodeTemplateText(lit.toString))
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

  /** One segment: literals compared, each variable tried from one character on, as a reluctant group is. */
  private[matching] def matchSegment(parts: Array[Part], k: Int, u: String, pos: Int, to: Int, found: Array[Int], v: Int): Boolean =
    if k == parts.length then pos == to
    else
      parts(k) match
        case Part.Lit(t) => pos + t.length <= to && u.startsWith(t, pos) && matchSegment(parts, k + 1, u, pos + t.length, to, found, v)
        case _: Part.Var =>
          if k == parts.length - 1 then
            // The last part of its segment takes the rest of it.
            if to > pos then { found(2 * v) = pos; found(2 * v + 1) = to; true } else false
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

final case class MediaType(tpe: String, sub: String, params: Map[String, String]):
  def wildType: Boolean = tpe == "*"
  def wildSub: Boolean  = sub == "*"
  def q: Double         = params.get("q").flatMap(_.toDoubleOption).getOrElse(1.0)
  def qs: Double        = params.get("qs").flatMap(_.toDoubleOption).getOrElse(1.0)
  def compatible(o: MediaType): Boolean = (wildType || o.wildType || tpe == o.tpe) && (wildSub || o.wildSub || sub == o.sub)

object MediaType:
  val Wildcard: MediaType = MediaType("*", "*", Map.empty)

  def parse(s: String): MediaType =
    val parts = s.split(';')
    val head  = parts(0).trim.toLowerCase
    val slash = head.indexOf('/')
    val (t, st) = if slash < 0 then (if head == "*" then ("*", "*") else (head, "*")) else (head.substring(0, slash).trim, head.substring(slash + 1).trim)
    val params = parts.iterator.drop(1).flatMap { p =>
      val eq = p.indexOf('=')
      if eq < 0 then None else Some(p.substring(0, eq).trim.toLowerCase -> p.substring(eq + 1).trim.stripPrefix("\"").stripSuffix("\""))
    }.toMap
    MediaType(t, st, params)

  def parseList(s: String): Seq[MediaType] = s.split(',').toSeq.map(_.trim).filter(_.nonEmpty).map(parse)

/** A combined type n/m;q;qs;d of 3.7.2. */
final case class Combined(tpe: String, sub: String, q: Double, qs: Double, d: Int):
  // D3: n/m > n/* > */*.
  def rank: Int         = if tpe == "*" then 0 else if sub == "*" then 1 else 2
  def concrete: Boolean = rank == 2

object Combined:
  /** S(p1, p2): the most specific type of a client's and a server's, with q, qs and the distance d; null for ⊥. */
  def s(client: MediaType, server: MediaType): Combined =
    if !client.compatible(server) then null
    else
      var d  = 0
      val t  = if client.wildType != server.wildType then { d += 1; if client.wildType then server.tpe else client.tpe } else client.tpe
      val st = if client.wildSub != server.wildSub then { d += 1; if client.wildSub then server.sub else client.sub } else client.sub
      Combined(t, st, client.q, server.qs, d)

  /** The total order ≥ of 3.7.2, positive where a > b; ⊥ is below every type. */
  def compare(a: Combined, b: Combined): Int =
    if a == null then (if b == null then 0 else -1)
    else if b == null then 1
    else if a.rank != b.rank then Integer.compare(a.rank, b.rank)
    else if a.q != b.q then java.lang.Double.compare(a.q, b.q)
    else if a.qs != b.qs then java.lang.Double.compare(a.qs, b.qs)
    else Integer.compare(b.d, a.d)

  def max(xs: Iterable[Combined]): Combined =
    var best: Combined = null
    for x <- xs do if compare(x, best) > 0 then best = x
    best

// ---------------------------------------------------------------------------------------------------------------------
// The model, as deployment makes it from the classes

final class MethodModel(val owner: ClassModel, val spec: MethodSpec):
  val label: String                = s"${owner.spec.id}.${spec.id}"
  val template: Template    = spec.path.map(Template.ofMethod).orNull
  val produces: Seq[MediaType]     = (if spec.produces.nonEmpty then spec.produces else owner.spec.produces).map(MediaType.parse)
  val consumes: Seq[MediaType]     = (if spec.consumes.nonEmpty then spec.consumes else owner.spec.consumes).map(MediaType.parse)
  val producesOrAll: Seq[MediaType] = if produces.isEmpty then Seq(MediaType.Wildcard) else produces
  val consumesOrAll: Seq[MediaType] = if consumes.isEmpty then Seq(MediaType.Wildcard) else consumes
  def isLocator: Boolean           = spec.isLocator
  def isResourceMethod: Boolean    = !isLocator && template == null
  /** The variables' names with the values of a match of an expression equal to this template's. */
  def named(m: TemplateMatch): Vector[(String, String)] = template.variables.zip(m.vars.map(_._2))

final class ClassModel(val spec: ClassSpec):
  val template: Template = spec.path.map(Template.ofClass).orNull
  val methods: Vector[MethodModel] = spec.methods.map(new MethodModel(this, _)).toVector
  val resourceMethods: Vector[MethodModel] = methods.filter(_.isResourceMethod)
  val hasSubResources: Boolean = methods.exists(_.template != null)
  def named(m: TemplateMatch): Vector[(String, String)] = template.variables.zip(m.vars.map(_._2))

final class Model(specs: Seq[ClassSpec]):
  val classes: Vector[ClassModel]   = specs.map(new ClassModel(_)).toVector
  val byId: Map[String, ClassModel] = classes.map(c => c.spec.id -> c).toMap
  val roots: Vector[ClassModel]     = classes.filter(_.template != null)

  /** The sets of classes that step 2 sees together: root classes of one expression (C'), and each other class alone. */
  private val groups: Vector[Vector[ClassModel]] =
    roots.groupBy(_.template.regex).values.toVector.sortBy(g => classes.indexOf(g.head)) ++ classes.filter(_.template == null).map(Vector(_))

  // Section 6 as experiment 5 refines it (docs/rs0/exp5.md). Two methods of one class expression and one method
  // expression with one HTTP method are ambiguous when a request with one concrete Content-Type and one concrete type in
  // Accept reaches both and step 3's keys are equal: no client can choose either, and deployment fails. Where only a
  // request with a wildcard leaves them equal (no Content-Type, an Accept of */* or n/*, or of two types), 3.7.2 asks for
  // a warning and lets the implementation choose: the order of declaration decides (D4), and deployment warns once. The
  // section's first wording, consumed and produced types that overlap, also rejected pairs that step 3 always orders,
  // such as */* beside text/*.
  val (problems, warnings) =
    val errors = mutable.ArrayBuffer.empty[String]
    val ties   = mutable.ArrayBuffer.empty[String]
    for group <- groups do
      val ms = group.flatMap(_.methods).filterNot(_.isLocator)
      for (_, same) <- ms.groupBy(m => (Option(m.template).fold("")(_.regex), m.spec.http)).toVector.sortBy(g => ms.indexOf(g._2.head)) if same.size > 1 do
        for i <- same.indices; j <- same.indices if i < j do
          val (a, b) = (same(i), same(j))
          val where  = s"${a.spec.http.get} ${Ambiguity.place(a)}: ${a.label}, ${b.label}"
          Ambiguity.exact(a, b) match
            case Some(request) => errors += s"ambiguous $where; $request"
            case None          => Ambiguity.wildcard(a, b).foreach(request => ties += s"tie under wildcards $where; $request")
    (errors.toVector, ties.toVector)

  // Section 6's report of templates that shadow one another within one set of classes (step 2): where every path of a
  // template A also matches a template B that step 2 orders after A, A takes those paths, and B's HTTP methods that A's
  // template lacks answer 405 there. RESTEasy filters by HTTP method first (R4) and calls B. Decided for simple templates
  // (Template.within); a shadowing of one class expression by another (step 1) is not looked for here.
  val shadows: Vector[String] =
    val out = mutable.ArrayBuffer.empty[String]
    for group <- groups do
      val ms      = group.flatMap(_.methods).filter(m => !m.isLocator && m.template != null)
      val byRegex = ms.groupBy(_.template.regex).values.toVector.sortBy(g => ms.indexOf(g.head))
      for a <- byRegex; b <- byRegex if a ne b do
        val (ta, tb) = (a.head.template, b.head.template)
        if Template.keyCompare(ta, tb) < 0 && ta.within(tb) then
          val missing = b.flatMap(_.spec.http).distinct.filterNot(v => a.exists(_.spec.http.contains(v)))
          if missing.nonEmpty then
            val callers = b.filter(m => m.spec.http.exists(missing.contains)).map(_.label)
            out += s"shadowed ${missing.mkString(",")} ${Ambiguity.place(b.head)} at ${Ambiguity.place(a.head)}: 405 where ${callers.mkString(", ")} would answer"
    out.toVector

/** The deployment check of section 6: requests that leave two methods equal under step 3's keys. */
object Ambiguity:
  private val Other = "x-other"

  /** One representative of each class of concrete types that the given types treat alike: every concrete type they
    * name, another subtype of every type they name, and another type.
    */
  def representatives(types: Seq[MediaType]): Vector[MediaType] =
    val named = types.filter(m => !m.wildType && !m.wildSub).map(m => MediaType(m.tpe, m.sub, Map.empty))
    val names = types.filterNot(_.wildType).map(_.tpe)
    (named ++ names.map(MediaType(_, Other, Map.empty)) :+ MediaType(Other, Other, Map.empty)).distinct.toVector

  /** Step 3's keys for one request, or null where its filters drop the method; contentType null: none. */
  private def keys(m: MethodModel, contentType: MediaType, accept: Seq[MediaType]): (Combined, Combined) =
    if contentType != null && !m.consumesOrAll.exists(_.compatible(contentType)) then null
    else if !accept.exists(a => a.q > 0 && m.producesOrAll.exists(_.compatible(a))) then null
    else (Step3.primary(m, if contentType == null then MediaType.Wildcard else contentType), Step3.secondary(m, accept))

  private def tie(a: MethodModel, b: MethodModel, contentType: MediaType, accept: Seq[MediaType]): Boolean =
    val ka = keys(a, contentType, accept)
    val kb = keys(b, contentType, accept)
    ka != null && kb != null && Combined.compare(ka._1, kb._1) == 0 && Combined.compare(ka._2, kb._2) == 0

  /** A representative as a reader would write it: `any` for another type, `n/(other)` for another subtype of n. */
  private def name(m: MediaType): String =
    if m.tpe == Other then "any" else if m.sub == Other then s"${m.tpe}/(other)" else s"${m.tpe}/${m.sub}"

  private def show(contentType: MediaType, accept: Seq[MediaType]): String =
    val ct = if contentType == null then "no Content-Type" else s"Content-Type ${name(contentType)}"
    s"$ct, Accept ${accept.map(name).mkString(", ")}"

  /** A request with one concrete Content-Type and one concrete accepted type that leaves both methods equal. */
  def exact(a: MethodModel, b: MethodModel): Option[String] =
    val cts = representatives(a.consumesOrAll ++ b.consumesOrAll)
    val acs = representatives(a.producesOrAll ++ b.producesOrAll)
    (for t <- cts.iterator; x <- acs.iterator if tie(a, b, t, Seq(x)) yield show(t, Seq(x))).nextOption()

  /** A request with a wildcard that leaves both methods equal. */
  def wildcard(a: MethodModel, b: MethodModel): Option[String] =
    val cts     = (null: MediaType) +: representatives(a.consumesOrAll ++ b.consumesOrAll)
    val acs     = representatives(a.producesOrAll ++ b.producesOrAll)
    val accepts = Vector(Seq(MediaType.Wildcard)) ++ acs.map(_.tpe).distinct.map(n => Seq(MediaType(n, "*", Map.empty))) ++ acs.map(Seq(_)) ++
      (for i <- acs.indices; j <- acs.indices if i < j yield Seq(acs(i), acs(j)))
    (for t <- cts.iterator; x <- accepts.iterator if tie(a, b, t, x) yield show(t, x)).nextOption()

  /** The templates of a method's class and of the method, for a message. */
  def place(m: MethodModel): String =
    val c = m.owner.spec.path.fold(s"(${m.owner.spec.id})")(_.stripPrefix("/").stripSuffix("/"))
    m.spec.path.fold(c)(p => s"$c/${p.stripPrefix("/")}")

trait Matcher:
  def apply(request: Request): Outcome

// ---------------------------------------------------------------------------------------------------------------------
// Step 3, which both matchers share, and 3.8

object Step3:
  /** The candidates of M, each with its path parameters. */
  def choose(candidates: Seq[(MethodModel, Vector[(String, String)])], req: Request, notes: mutable.ArrayBuffer[String]): Outcome =
    val verb   = req.method.toUpperCase
    var byVerb = candidates.filter(_._1.spec.http.contains(verb))
    if byVerb.isEmpty && verb == "HEAD" then
      byVerb = candidates.filter(_._1.spec.http.contains("GET"))
      if byVerb.nonEmpty then notes += "HEAD by GET"
    if byVerb.isEmpty then
      val verbs = candidates.flatMap(_._1.spec.http).toSet
      val allow = (verbs ++ (if verbs("GET") then Set("HEAD") else Set.empty) + "OPTIONS").toSeq.sorted
      return if verb == "OPTIONS" then Outcome(200, "automatic-options", Nil, "", allow, notes.toSeq) else Outcome(405, "", Nil, "", allow, notes.toSeq)
    val contentType = if req.contentType.isEmpty then null else MediaType.parse(req.contentType)
    val byConsumes  = if contentType == null then byVerb else byVerb.filter(_._1.consumesOrAll.exists(_.compatible(contentType)))
    if byConsumes.isEmpty then return Outcome.status(415, notes)
    val accept     = { val a = MediaType.parseList(req.accept); if a.isEmpty then Seq(MediaType.Wildcard) else a }
    val byProduces = byConsumes.filter((m, _) => accept.exists(a => a.q > 0 && m.producesOrAll.exists(_.compatible(a))))
    if byProduces.isEmpty then return Outcome.status(406, notes)
    val t      = if contentType == null then MediaType.Wildcard else contentType
    val keyed  = byProduces.map((m, v) => (m, v, primary(m, t), secondary(m, accept)))
    val sorted = keyed.sortWith { (x, y) => val c = Combined.compare(x._3, y._3); if c != 0 then c > 0 else Combined.compare(x._4, y._4) > 0 }
    val best   = sorted.head
    val tied   = sorted.tail.takeWhile(x => Combined.compare(x._3, best._3) == 0 && Combined.compare(x._4, best._4) == 0)
    if tied.nonEmpty then notes += s"tie in step 3: ${(best +: tied).map(_._1.label).mkString(", ")}"
    responseType(best._1, accept) match
      case null => Outcome.status(406, notes :+ "3.8 finds no type")
      case tpe  => Outcome(200, best._1.label, decoded(best._2), tpe, Nil, notes.toSeq)

  // Step 3's primary key: the greatest S(t, c) over the method's consumed types; t is */* without a Content-Type (D5).
  def primary(m: MethodModel, t: MediaType): Combined = Combined.max(m.consumesOrAll.map(c => Combined.s(t, c)))

  // Step 3's secondary key: the greatest S(a, p) over the accepted and the produced types.
  def secondary(m: MethodModel, accept: Seq[MediaType]): Combined = Combined.max(for a <- accept; p <- m.producesOrAll yield Combined.s(a, p))

  /** 3.8 for an entity of class String, whose writers produce any type (4.2.4). */
  def responseType(m: MethodModel, accept: Seq[MediaType]): String =
    val combined = for a <- accept if a.q > 0; p <- m.producesOrAll if a.compatible(p) yield Combined.s(a, p)
    if combined.isEmpty then null
    else
      val sorted = combined.sortWith((x, y) => if x.rank != y.rank then x.rank > y.rank else if x.q != y.q then x.q > y.q else x.qs > y.qs)
      sorted.find(_.concrete) match
        case Some(c)                                                                         => s"${c.tpe}/${c.sub}"
        case None if sorted.exists(c => c.tpe == "*" || (c.tpe == "application" && c.sub == "*")) => "application/octet-stream"
        case None                                                                            => null

  /** The path parameters decoded, by name; a name that occurs twice keeps both values. */
  def decoded(vars: Seq[(String, String)]): Seq[(String, String)] =
    vars.map(_._1).distinct.sorted.map(n => n -> vars.collect { case (`n`, v) => Uris.decode(v) }.mkString("|"))

  def tieNote(step: Int, labels: Seq[String]): String = s"tie in step $step: ${labels.mkString(", ")}"

// ---------------------------------------------------------------------------------------------------------------------
// The reference: 3.7.2 as written, every template's expression tried in every step

final class Reference(model: Model) extends Matcher:
  def apply(req: Request): Outcome =
    val notes = mutable.ArrayBuffer.empty[String]
    val u0    = Uris.prepare(req.path)
    // Step 1
    val e1 = for c <- model.roots; m = c.template.matchRegex(u0) if m != null && (m.rest.isEmpty || m.rest == "/" || c.hasSubResources) yield (c, m)
    if e1.isEmpty then return Outcome.status(404)
    val sorted1 = e1.sortWith((a, b) => Template.keyCompare(a._1.template, b._1.template) < 0)
    val r1      = sorted1.head._1.template.regex
    val ties1   = sorted1.takeWhile(x => Template.keyCompare(x._1.template, sorted1.head._1.template) == 0).map(_._1.template.regex).distinct
    if ties1.size > 1 then notes += Step3.tieNote(1, ties1.map(r => model.roots.filter(_.template.regex == r).map(_.spec.id).mkString("+")))
    var cPrime = for c <- model.roots if c.template.regex == r1 yield (c, c.template.matchRegex(u0).vars)
    var u      = sorted1.head._2.rest
    // Step 2
    while true do
      if u.isEmpty || u == "/" then
        val m = for (c, v) <- cPrime; x <- c.resourceMethods yield (x, v)
        if m.nonEmpty then return Step3.choose(m, req, notes)
      val e2 = for (c, v) <- cPrime; x <- c.methods if x.template != null; m = x.template.matchRegex(u)
               if m != null && (x.isLocator || m.rest.isEmpty || m.rest == "/") yield (x, v, m)
      if e2.isEmpty then return Outcome.status(404, notes)
      def compare2(a: MethodModel, b: MethodModel): Int =
        val k = Template.keyCompare(a.template, b.template)
        if k != 0 then k else java.lang.Boolean.compare(a.isLocator, b.isLocator)
      val sorted2 = e2.sortWith((a, b) => compare2(a._1, b._1) < 0)
      val head    = sorted2.head._1
      val ties2   = sorted2.takeWhile(x => compare2(x._1, head) == 0).map(x => (x._1.template.regex, x._1.isLocator)).distinct
      if ties2.size > 1 then notes += Step3.tieNote(2, ties2.map((r, l) => sorted2.filter(x => x._1.template.regex == r && x._1.isLocator == l).map(_._1.label).mkString("+")))
      val r2 = head.template.regex
      val m  = for (x, v, mt) <- sorted2 if !x.isLocator && x.template.regex == r2 yield (x, v ++ mt.vars)
      if m.nonEmpty then return Step3.choose(m, req, notes)
      val locators = sorted2.filter((x, _, _) => x.isLocator && x.template.regex == r2)
      if locators.size > 1 then notes += s"several locators: ${locators.map(_._1.label).mkString(", ")}"
      val (l, v, lm) = locators.head
      cPrime = Vector((model.byId(l.spec.target.get), v ++ lm.vars))
      u = lm.rest
    throw new IllegalStateException("unreachable")

// ---------------------------------------------------------------------------------------------------------------------
// The tree: the implementation section 6 proposes

final class Tree(model: Model) extends Matcher:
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
      val grouped = ms.groupBy(m => (m.template.regex, m.isLocator)).values.toVector.sortBy(g => ms.indexOf(g.head))
      val ordered = grouped.sortWith { (a, b) =>
        val k = Template.keyCompare(a.head.template, b.head.template)
        if k != 0 then k < 0 else java.lang.Boolean.compare(a.head.isLocator, b.head.isLocator) < 0
      }
      ordered.zipWithIndex.foreach((g, i) => insert(root, g.head.template.literalPrefix, new MethodEntry(g.head.template, g, g.head.isLocator, i)))
    }

  /** One expression of step 1 with its classes (C'). */
  private final class ClassEntry(val template: Template, val classes: Vector[ClassModel], val rank: Int):
    val anySubResources: Boolean = classes.exists(_.hasSubResources)
    val stage2: Stage2           = new Stage2(classes)

  private val root1: Node[ClassEntry] = new Node
  locally {
    val grouped = model.roots.groupBy(_.template.regex).values.toVector.sortBy(g => model.roots.indexOf(g.head))
    val ordered = grouped.sortWith((a, b) => Template.keyCompare(a.head.template, b.head.template) < 0)
    ordered.zipWithIndex.foreach((g, i) => insert(root1, g.head.template.literalPrefix, new ClassEntry(g.head.template, g, i)))
  }

  private val targets: Map[String, Stage2] =
    model.classes.flatMap(_.methods).filter(_.isLocator).flatMap(_.spec.target).distinct.map(id => id -> new Stage2(Vector(model.byId(id)))).toMap

  def apply(req: Request): Outcome =
    val notes = mutable.ArrayBuffer.empty[String]
    val u0    = Uris.prepare(req.path)
    // Step 1
    val found1 = mutable.ArrayBuffer.empty[ClassEntry]
    collect(root1, u0, 0, found1)
    found1.sortInPlaceBy(_.rank)
    var chosen: ClassEntry    = null
    var match1: TemplateMatch = null
    val ties1                 = mutable.ArrayBuffer.empty[ClassEntry]
    var i                     = 0
    while i < found1.size && (chosen == null || Template.keyCompare(found1(i).template, chosen.template) == 0) do
      val e = found1(i)
      val m = e.template.matchFast(u0)
      if m != null && (m.rest.isEmpty || m.rest == "/" || e.anySubResources) then
        if chosen == null then { chosen = e; match1 = m }
        ties1 += e
      i += 1
    if chosen == null then return Outcome.status(404)
    if ties1.size > 1 then notes += Step3.tieNote(1, ties1.map(_.classes.map(_.spec.id).mkString("+")).toSeq)
    var stage  = chosen.stage2
    var cPrime = chosen.classes.map(c => (c, c.named(match1)))
    var u      = match1.rest
    // Step 2
    while true do
      if u.isEmpty || u == "/" then
        if stage.resourceMethods.nonEmpty then
          val vars = cPrime.toMap
          return Step3.choose(stage.resourceMethods.map(x => (x, vars(x.owner))), req, notes)
      val found2 = mutable.ArrayBuffer.empty[MethodEntry]
      collect(stage.root, u, if u.startsWith("/") then 1 else -1, found2)
      found2.sortInPlaceBy(_.rank)
      var head: MethodEntry     = null
      var match2: TemplateMatch = null
      val ties2                 = mutable.ArrayBuffer.empty[MethodEntry]
      var k                     = 0
      while k < found2.size && (head == null || (Template.keyCompare(found2(k).template, head.template) == 0 && found2(k).locator == head.locator)) do
        val e = found2(k)
        val m = e.template.matchFast(u)
        if m != null && (e.locator || m.rest.isEmpty || m.rest == "/") then
          if head == null then { head = e; match2 = m }
          ties2 += e
        k += 1
      if head == null then return Outcome.status(404, notes)
      if ties2.size > 1 then notes += Step3.tieNote(2, ties2.map(_.members.map(_.label).mkString("+")).toSeq)
      val vars = cPrime.toMap
      if !head.locator then return Step3.choose(head.members.map(x => (x, vars(x.owner) ++ x.named(match2))), req, notes)
      if head.members.size > 1 then notes += s"several locators: ${head.members.map(_.label).mkString(", ")}"
      val l = head.members.head
      stage = targets(l.spec.target.get)
      cPrime = Vector((stage.classes.head, vars(l.owner) ++ l.named(match2)))
      u = match2.rest
    throw new IllegalStateException("unreachable")
