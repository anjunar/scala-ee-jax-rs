package com.anjunar.scalaee.rs.rs0.exp1

import java.util.UUID
import java.util.regex.Pattern

import scala.util.control.NonFatal

import com.anjunar.scalaee.json.mapper.JsonMapper
import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.rs.rs0.api.*
import com.anjunar.scalaee.rs.rs0.common.*
import com.anjunar.scalaee.rs.rs0.server.*

/** RS0 experiments 1 and 2 (ARCHITECTURE.md 18.1) as one program: a resource model built from Reflection's registry,
  * matching, converted parameters, filters, exception mappers and JSON entities on the in-memory seam (experiment 1,
  * A-RS1, A-RS5), and the annotation model (experiment 2, A-RS2, A-RS3). One section per scenario; the logs are compared
  * with golden files on HotSpot, in a native image, and on Node.js linked to JavaScript and to WebAssembly.
  */
object Main:
  def main(args: Array[String]): Unit =
    Scenarios.all.foreach { (name, body) =>
      println(s"=== $name")
      try body()
      catch case NonFatal(t) => println(s"FAIL ${t.getClass.getSimpleName}: ${t.getMessage}")
    }

object Show:
  def esc(s: String): String =
    s.flatMap(c => if c >= 32 && c < 127 then c.toString else "<" + Integer.toHexString(c.toInt) + ">")

  def expect(what: String, ok: Boolean): Unit = println(s"  ${if ok then "ok" else "FAIL"} $what")

  def simple(id: SymbolId): String = id.value.split('/').last.stripSuffix("#")

  def annotation(a: Annotation): String =
    val typed = a.instance.fold("no instance")(_ => "instance")
    val meta  = if a.metaAnnotations.isEmpty then "" else a.metaAnnotations.map(m => simple(m.annotationType)).mkString(" meta ", ",", "")
    s"@${simple(a.annotationType)} ($typed$meta)"

object Scenarios:
  private val registry = Reflection.registry

  private def application(): RestApplication =
    Store.reset()
    Events.take()
    new RestApplication(registry, JsonMapper.permitAll)

  private def call(app: RestApplication, method: String, uri: String, headers: Seq[(String, String)] = Nil, body: String = ""): Unit =
    val response = app.call(new RsRequest(method, uri, headers, body))
    println(s"$method $uri${headers.map((n, v) => s" [$n: $v]").mkString}${if body.isEmpty then "" else " " + body}")
    println(s"  -> ${Show.esc(response.show)}")
    val events = Events.take()
    if events.nonEmpty then println(s"  events: ${events.mkString(", ")}")

  val all: Seq[(String, () => Unit)] = Seq(
    "1-model"             -> model,
    "1-matching"          -> matching,
    "1-parameters"        -> parameters,
    "1-filters"           -> filters,
    "1-exception-mappers" -> exceptionMappers,
    "1-json"              -> json,
    "1-platform-classes"  -> platformClasses,
    "1-regex-unicode"     -> regexUnicode,
    "2-http-method"       -> httpMethod,
    "2-name-binding"      -> nameBinding,
    "2-meta-annotations"  -> metaAnnotations,
    "2-view-argument"     -> viewArgument,
    "2-inheritance"       -> inheritance,
    "2-described-classes" -> describedClasses,
    "2-registry-queries"  -> registryQueries
  )

  // --- Experiment 1

  private def model(): Unit =
    val app = application()
    app.model.methods.foreach(m => println(m.show))
    println(s"problems: ${if app.model.problems.isEmpty then "none" else app.model.problems.mkString("; ")}")
    println(s"providers: ${app.providerNames.mkString("; ")}")
    app.notes.foreach(n => println(s"note: $n"))

  private def matching(): Unit =
    val app = application()
    call(app, "GET", "/posts/1")
    call(app, "GET", "/posts/latest")
    call(app, "GET", "/posts/1/comments/7")
    call(app, "GET", "/posts/1/comments/x")
    call(app, "GET", "/posts/")
    call(app, "GET", "/nothing")
    call(app, "PATCH", "/posts/1")
    call(app, "POST", "/posts", Seq("Content-Type" -> "text/plain"), "x")
    call(app, "GET", "/posts/1", Seq("Accept" -> "text/html"))
    call(app, "GET", "/posts/a%20b")

  private def parameters(): Unit =
    val app = application()
    call(app, "GET", "/posts?limit=2")
    call(app, "GET", "/posts?tag=scala&tag=rest")
    call(app, "GET", "/posts?limit=many")
    call(app, "GET", "/posts/page?index=1&limit=1")
    call(app, "GET", "/posts/page")
    call(app, "GET", "/posts/by-key/123e4567-e89b-42d3-a456-426614174000", Seq("X-Trace" -> "t1"))
    call(app, "GET", "/posts/by-key/123e4567-e89b-42d3-a456-426614174000")
    call(app, "GET", "/posts/by-key/not-a-uuid")

  private def filters(): Unit =
    val app = application()
    call(app, "GET", "/posts/2")
    call(app, "GET", "/posts/2", Seq("X-Deny" -> "1"))
    call(app, "GET", "/nothing")

  private def exceptionMappers(): Unit =
    val app = application()
    call(app, "PUT", "/posts/2", Seq("Content-Type" -> "application/json"), """{"title":"Changed","version":3}""")
    call(app, "PUT", "/posts/2", Seq("Content-Type" -> "application/json"), """{"title":"Changed","version":1}""")
    call(app, "PUT", "/posts/2", Seq("Content-Type" -> "application/json"), """{"title":"Changed"}""")
    call(app, "PUT", "/posts/9", Seq("Content-Type" -> "application/json"), """{"title":"Changed","version":1}""")

  private def json(): Unit =
    val app = application()
    call(app, "POST", "/posts", Seq("Content-Type" -> "application/json"), """{"title":"Fourth","tags":["new"]}""")
    call(app, "GET", "/posts/4")
    call(app, "PUT", "/posts/4", Seq("Content-Type" -> "application/json"), """{"title":"Fourth, changed","tags":[],"version":1}""")
    call(app, "POST", "/posts", Seq("Content-Type" -> "application/json"), """{"title":""")
    call(app, "DELETE", "/posts/4")
    call(app, "DELETE", "/posts/4")
    call(app, "GET", "/posts")

  /** A-RS5: `java.net.URI`, `java.util.UUID` and `java.util.regex` as the runtime uses them. */
  private def platformClasses(): Unit =
    for text <- Seq("/posts/1?limit=2&tag=a%20b#top", "http://127.0.0.1:8080/service/posts/a%2Fb?x=1", "/a/../b/./c", "posts?x", "/caf%C3%A9") do
      val u = new java.net.URI(text)
      println(s"URI $text: scheme ${u.getScheme} authority ${u.getRawAuthority} path ${u.getRawPath} decoded ${Show.esc(String.valueOf(u.getPath))} query ${u.getRawQuery} fragment ${u.getRawFragment} absolute ${u.isAbsolute} normalized ${u.normalize()}")
    val base = new java.net.URI("http://example.org/service/")
    for ref <- Seq("posts/1", "/other", "../up?x=1", "http://elsewhere.org/a") do println(s"resolve $ref: ${base.resolve(ref)}")
    for bad <- Seq("/a b", "http://[bad", "%zz") do
      val result =
        try new java.net.URI(bad).toString
        catch case _: java.net.URISyntaxException => "URISyntaxException"
      println(s"URI ${Show.esc(bad)}: $result")
    val id = UUID.fromString("123e4567-e89b-42d3-a456-426614174000")
    println(s"UUID $id version ${id.version()} variant ${id.variant()} most ${id.getMostSignificantBits} least ${id.getLeastSignificantBits}")
    for bad <- Seq("123e4567", "g23e4567-e89b-42d3-a456-426614174000") do
      val result =
        try UUID.fromString(bad).toString
        catch case _: IllegalArgumentException => "IllegalArgumentException"
      println(s"UUID $bad: $result")
    for (template, path) <- Seq(
        "/files/{name: [a-z]+\\.(?:txt|md)}" -> "/files/notes.md",
        "/files/{name: [a-z]+\\.(?:txt|md)}" -> "/files/notes.pdf",
        "/items/{id: \\d{2,4}}" -> "/items/123",
        "/items/{id: \\d{2,4}}" -> "/items/12345",
        "/rest/{tail: .+}" -> "/rest/a/b/c",
        "/x/{a}-{b}" -> "/x/left-right",
        "/dot.star*/{id}" -> "/dot.star*/7"
      )
    do
      val result =
        try
          val t = new UriTemplate(template)
          s"${t.matches(path).fold("no match")(m => Show.esc(m.toSeq.sortBy(_._1).map((n, v) => s"$n=$v").mkString(", ")))} key ${t.sortKey}"
        catch case e: java.util.regex.PatternSyntaxException => "PatternSyntaxException"
      println(s"template $template on $path: $result")
    val named =
      try
        val m = Pattern.compile("/(?<first>[^/]+)/(?<second>[^/]+)").matcher("/a/b")
        if m.matches() then m.group("first") + "," + m.group("second") else "no match"
      catch case e: java.util.regex.PatternSyntaxException => "PatternSyntaxException"
    println(s"named groups: $named")
    println(s"expand: ${new UriTemplate("/posts/{id}/comments/{index: [0-9]+}").expand(Map("id" -> "a b/c", "index" -> "7"))}")

  /** Regular expressions Scala.js compiles only for a newer ECMAScript than its default output (ES2015). */
  private def regexUnicode(): Unit =
    println("[per-platform]")
    for (template, path) <- Seq(
        "/u/{name: \\p{L}+}" -> "/u/Zo%C3%AB",
        "/u/{name: \\p{L}+}" -> "/u/Zoe",
        "/v/{name: \\p{Lu}[a-z]+}" -> "/v/Ada",
        "/w/{n: (?<=x)[0-9]+|x[0-9]+}" -> "/w/x12"
      )
    do
      val result =
        try new UriTemplate(template).matches(path).fold("no match")(m => Show.esc(m.toSeq.sortBy(_._1).map((n, v) => s"$n=$v").mkString(", ")))
        catch case e: java.util.regex.PatternSyntaxException => "PatternSyntaxException"
      println(s"template $template on $path: $result")

  // --- Experiment 2

  private def find(app: RestApplication, name: String): ResourceMethod =
    app.model.methods.find(_.method.name == name).getOrElse(sys.error(s"no resource method $name"))

  private def httpMethod(): Unit =
    val app = application()
    for name <- Seq("read", "create", "purge") do
      val m = find(app, name)
      println(s"${m.method.name}: ${m.httpMethod} through ${m.annotations.filter(a => Annotated.httpMethod(Seq(a)).nonEmpty).map(Show.annotation).mkString(", ")}")
    call(app, "PURGE", "/posts/cache")
    call(app, "GET", "/posts/cache")

  private def nameBinding(): Unit =
    val app = application()
    println(s"create bound: ${find(app, "create").bindings.map(_.split('/').last.stripSuffix("#")).toSeq.sorted.mkString(",")}")
    println(s"read bound: ${find(app, "read").bindings.size}")
    call(app, "POST", "/posts", Seq("Content-Type" -> "application/json"), """{"title":"Bound"}""")
    call(app, "GET", "/posts/1")

  private def metaAnnotations(): Unit =
    val app = application()
    val m   = find(app, "update")
    m.annotations.sortBy(a => Show.simple(a.annotationType)).foreach(a => println(Show.annotation(a)))
    val roles = m.annotations.flatMap(_.metaAnnotations).flatMap(_.instance).collect { case r: Requires => r.role }
    println(s"roles required through a meta-annotation: ${roles.mkString(",")}")
    val editors = m.annotations.find(a => Show.simple(a.annotationType) == "EditorsOnly")
    println(s"EditorsOnly values: ${editors.fold("absent")(e => e.metaAnnotations.map(x => x.values.toSeq.sortBy(_._1).map((n, v) => s"$n=$v").mkString(",")).mkString(";"))}")

  private def viewArgument(): Unit =
    val app = application()
    val m   = find(app, "update")
    m.annotations.find(a => Show.simple(a.annotationType) == "UseView") match
      case None => println("UseView: absent")
      case Some(a) =>
        println(s"UseView: ${Show.annotation(a)}")
        println(s"  values: ${a.values.toSeq.sortBy(_._1).map((n, v) => s"$n=$v").mkString(",")}")
        a.instance match
          case Some(u: UseView) =>
            Show.expect("the typed instance holds the application's object itself", u.source eq BlogSummary)
            Show.expect("and through it the view", u.source.view eq BlogSummary.view)
          case other => println(s"  no typed instance: $other")
    val latest = Reflection.of[BlogPosts].methodsNamed("latest").head
    latest.annotations.find(a => Show.simple(a.annotationType) == "PlainView") match
      case None    => println("PlainView (no @reflect, a val of an object as its argument): absent")
      case Some(a) => println(s"PlainView (no @reflect, a val of an object as its argument): ${Show.annotation(a)}; values ${a.values.toSeq.sortBy(_._1).map((n, v) => s"$n=$v").mkString(",")}; instance ${a.instance.fold("none")(_ => "present")}")

  private def inheritance(): Unit =
    val app = application()
    val d   = Reflection.of[Greetings]
    for m <- d.methods.filter(m => m.name == "hello" || m.name == "bye").sortBy(_.name) do
      println(s"${m.name}: declared ${m.declaredAnnotations.map(a => Show.simple(a.annotationType)).sorted.mkString(",")}; effective ${m.annotations.map(a => Show.simple(a.annotationType)).sorted.mkString(",")}; overridden ${m.overridden.map(o => o.declaringClass.name + "." + o.name).mkString(",")}")
      println(s"  parameters: declared ${m.parameters.map(p => p.name + ":" + p.declaredAnnotations.map(a => Show.simple(a.annotationType)).mkString(",")).mkString(" ")}; effective ${m.parameters.map(p => p.name + ":" + p.annotations.map(a => Show.simple(a.annotationType)).mkString(",")).mkString(" ")}")
      val read = Annotated.read(m)
      println(s"  read ${if read.inherited then "with what it inherits" else "as declared, nothing inherited"}; HTTP method ${Annotated.httpMethod(read.method).mkString(",")}; sources ${m.annotations.map(a => Show.simple(a.annotationType) + (if a.isInherited then " inherited" else " own")).sorted.mkString(", ")}")
    app.model.methods.filter(_.resource.name == "Greetings").foreach(m => println(s"resource method: ${m.show}"))
    call(app, "GET", "/greetings/hello/Ada")
    call(app, "GET", "/greetings/bye")

  private def describedClasses(): Unit =
    def described(name: String, d: Option[ClassDescriptor[?]]): Unit =
      println(s"$name: ${d.fold("not described")(x => s"described, ${x.constructors.size} constructor(s), ${x.properties.size} properties")}")
    described("BlogPosts (carries @Path)", Reflection.find[BlogPosts])
    described("BlogPost (a parameter and a result)", Reflection.find[BlogPost])
    described("Comment (a result only)", Reflection.find[Comment])
    described("PageQuery (a bean parameter)", Reflection.find[PageQuery])
    described("Conflict (a mapper's type argument)", Reflection.find[Conflict])
    described("StaleConflict (a mapper's type argument)", Reflection.find[StaleConflict])
    described("Unreached (used in a method body)", Reflection.find[Unreached])
    described("Greeting (a trait with annotated methods)", Reflection.find[Greeting])
    described("Logged (an annotation class with a meta-annotation)", Reflection.find[Logged])
    described("IllegalArgumentException (the JDK's)", Reflection.find[IllegalArgumentException])
    Reflection.find[PageQuery].flatMap(_.primaryConstructor).foreach { c =>
      println(s"PageQuery's constructor: ${c.parameters.map(p => s"${p.name}: ${p.tpe.show} ${p.declaredAnnotations.map(Show.annotation).mkString(" ")}").mkString("; ")}")
    }
    val app = application()
    println(s"page: ${find(app, "page").show}")

  private def registryQueries(): Unit =
    def names(ds: Seq[ClassDescriptor[?]]): String = ds.map(_.name).sorted.mkString(", ")
    println(s"annotatedWith[Path]: ${names(registry.annotatedWith[Path])}")
    println(s"annotatedWith[Provider]: ${names(registry.annotatedWith[Provider])}")
    println(s"metaAnnotatedWith[NameBinding]: ${names(registry.metaAnnotatedWith[NameBinding])}")
    println(s"metaAnnotatedWith[HttpMethod]: ${names(registry.metaAnnotatedWith[HttpMethod])}")
    println(s"memberMetaAnnotatedWith[HttpMethod]: ${names(registry.memberMetaAnnotatedWith[HttpMethod])}")
    println(s"memberAnnotatedWith[PathParam]: ${names(registry.memberAnnotatedWith[PathParam])}")
    println(s"memberAnnotatedWith[QueryParam]: ${names(registry.memberAnnotatedWith[QueryParam])}")
    println(s"subtypesOf[ContainerRequestFilter]: ${names(registry.subtypesOf[ContainerRequestFilter])}")
    println(s"modules: ${registry.modules.map(_.id).sorted.mkString(", ")}")
    println(s"warnings: ${registry.warnings.size}")
