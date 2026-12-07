package com.anjunar.scalaee.rs.tests.server

import java.nio.charset.StandardCharsets.{ISO_8859_1, UTF_8}

import scala.concurrent.{Future, Promise}
import scala.util.control.NonFatal

import com.anjunar.scalaee.reflection.{ClassDescriptor, Reflection, TypeToken}
import com.anjunar.scalaee.rs.{DeploymentException, NotAcceptableException, Path}
import com.anjunar.scalaee.rs.runtime.{RestApplication, RestApplicationBuilder}
import com.anjunar.scalaee.rs.runtime.internal.{Routes, Tree}
import com.anjunar.scalaee.rs.runtime.memory.{InMemoryFloor, MemoryRequest, MemoryResponse}
import com.anjunar.scalaee.rs.runtime.spi.ExchangeKey
import com.anjunar.scalaee.rs.tests.server.problems as bad
import com.anjunar.scalaee.rs.tests.server.rs2

/** The server's conformance program (docs/ARCHITECTURE.md 18.3): resources, parameters, results and deployment on the
  * seam's in-memory floor, and experiment 5's corpus through matching. One section per scenario, compared with
  * server-tests/golden/ on HotSpot, in a native image and on Node.js with both backends (serverCheck). With `bench`, it
  * times B-RS3 and B-RS5 instead (Bench).
  */
object Main:
  private val registry = Reflection.registry

  private def d[T](using TypeToken[T]): ClassDescriptor[?] = registry.resolve[T]

  def main(args: Array[String]): Unit =
    Host.arguments(args) match
      case Seq("bench", rest*) => Bench.run(rest)
      case _                   => conformance()

  private val scenarios: Seq[(String, () => Unit)] = Seq(
    "resources"              -> resources,
    "negotiation"            -> negotiation,
    "shadowing"              -> shadowing,
    "parameters-converted"   -> converted,
    "parameters-bean"        -> bean,
    "parameters-context"     -> context,
    "constructor"            -> constructor,
    "results"                -> results,
    "exceptions"             -> exceptions,
    "waiting"                -> waiting,
    "body"                   -> body,
    "deployment-report"      -> report,
    "deployment-discovery"   -> discovery,
    "deployment-problems"    -> problems,
    "deployment-application" -> application,
    "providers-entities"     -> entities,
    "providers-filters"      -> filters,
    "providers-mappers"      -> mappers,
    "providers-deployment"   -> providerDeployment,
    "variants"               -> variants,
    "preconditions"          -> preconditions,
    "response-builder"       -> responses
  )

  def conformance(): Unit =
    for (name, body) <- scenarios do
      println(s"=== $name")
      try body()
      catch case NonFatal(e) => println(s"FAIL $name: $e")
    for s <- Corpus.load() do matching(s)

  // ---------------------------------------------------------------------------------------------------------------------

  private def floor(classes: ClassDescriptor[?]*)(configure: RestApplicationBuilder => RestApplicationBuilder = identity): InMemoryFloor =
    new InMemoryFloor(configure(RestApplication.builder.resources(classes*)).build())

  private def send(floor: InMemoryFloor, request: MemoryRequest): MemoryResponse =
    val r = floor.call(request)
    println(s"${describe(request)} -> ${show(r)}")
    reports(floor)
    r

  private def reports(floor: InMemoryFloor): Unit =
    floor.reports.foreach(e => println(s"  reported: ${e.getClass.getSimpleName}: ${e.getMessage}"))
    floor.clearReports()

  private def describe(r: MemoryRequest): String =
    val headers = r.headers.map((n, v) => s" [$n: $v]").mkString
    val body    = if r.body == null then "" else s" <${r.body.nn.length} bytes>"
    s"${r.method} ${r.target}$headers$body"

  private def show(r: MemoryResponse): String =
    val headers = r.headers.map((n, v) => s" $n=$v").mkString
    val body =
      if r.body.isEmpty then ""
      else if r.body.exists(b => b >= 0 && b < 32 && b != '\n') then s" | bytes ${r.body.map(b => "%02x".format(b & 0xff)).mkString}"
      else
        val text = ascii(r.text)
        if text.contains('\n') then text.linesIterator.map("\n    " + _).mkString(" |", "", "") else s" | $text"
    s"${r.status}$headers$body"

  /** Characters beyond ASCII as \u escapes: the golden files do not depend on the encoding of a platform's output. */
  private def ascii(s: String): String =
    if s.forall(_ < 128) then s else s.flatMap(c => if c < 128 then c.toString else "\\u%04x".format(c.toInt))

  private def get(target: String, headers: (String, String)*): MemoryRequest = MemoryRequest("GET", target, headers*)

  // --- 3.3, 3.7, 7.1, 7.5

  private def resources(): Unit =
    val f = floor(d[Widgets])()
    send(f, get("/widgets"))
    send(f, get("/widgets?page=2&tag=a&tag=b&limit=5"))
    send(f, get("/widgets/7"))
    send(f, get("/widgets/abc"))
    send(f, get("/widgets/1/name"))
    send(f, get("/widgets/2/name"))
    send(f, MemoryRequest.withBody("POST", "/widgets", "hello", "Content-Type" -> "text/plain"))
    send(f, MemoryRequest.withBody("PUT", "/widgets/3", "three", "Content-Type" -> "text/plain"))
    println(s"  updated ${Widgets.updated}")
    send(f, MemoryRequest("DELETE", "/widgets/1"))
    send(f, MemoryRequest("DELETE", "/widgets/2"))
    send(f, get("/widgets/count"))
    send(f, get("/widgets/ratio"))
    send(f, get("/widgets/flag"))
    send(f, get("/widgets/bytes"))
    send(f, get("/widgets/any?kind=int"))
    send(f, get("/widgets/any?kind=text"))
    send(f, MemoryRequest("HEAD", "/widgets/7"))
    send(f, MemoryRequest("OPTIONS", "/widgets/7"))
    send(f, MemoryRequest("PATCH", "/widgets/7"))
    send(f, get("/gadgets"))
    send(f, get("/widgets/7", "Accept" -> "image/png"))
    send(f, MemoryRequest.withBody("POST", "/widgets", "{}", "Content-Type" -> "application/json"))
    send(f, get("/widgets/7", "Accept" -> "text"))
    send(f, MemoryRequest.withBody("POST", "/widgets", "x", "Content-Type" -> "text"))

  // --- 3.8, 7.5

  private def negotiation(): Unit =
    val f = floor(d[Widgets])()
    send(f, get("/widgets/plain"))
    send(f, get("/widgets/plain", "Accept" -> "text/html"))
    send(f, get("/widgets/plain", "Accept" -> "text/*"))
    send(f, get("/widgets/plain", "Accept" -> "application/*"))
    send(f, get("/widgets/json", "Accept" -> "text/plain;q=0.5, application/json"))
    send(f, get("/widgets/json", "Accept" -> "text/plain"))
    send(f, get("/widgets/json", "Accept" -> "text/plain, application/json"))
    send(f, get("/widgets/count", "Accept" -> "application/json"))
    send(f, get("/widgets/count", "Accept" -> "text/*"))

  // --- 6, C33: shadowing across class templates (step 1), which RS1 adds to RS0's report

  private def shadowing(): Unit =
    val f = floor(d[UserResource], d[UsersResource])()
    f.application.warnings.foreach(w => println(s"warning: $w"))
    send(f, get("/users"))
    send(f, get("/users/5"))
    send(f, get("/users/5/settings"))
    send(f, get("/users/5/profile"))

  // --- 7.2

  private def converted(): Unit =
    val f = floor(d[Params])(_.providers(d[MoneyConverters], d[OtherMoneyConverters]))
    val uuid = "123e4567-e89b-12d3-a456-426614174000"
    send(f, get(s"/params/path/1/2/$uuid/a%20b+c"))
    send(f, get(s"/params/path/1/x/$uuid/s"))
    send(f, get("/params/path/1/2/not-a-uuid/s"))
    send(f, get("/params/encoded/a%20b?q=c%20d+e"))
    send(f, get("/params/query?n=4&t=b&t=a&t=b&b=TRUE&c=z&big=1.50&d=given"))
    send(f, get("/params/query"))
    send(f, get("/params/query?n=x"))
    send(f, get("/params/query?b=yes"))
    send(f, get("/params/query?c=zz"))
    send(f, get("/params/required"))
    send(f, get("/params/required?n=5"))
    send(f, get("/params/header", "X-Count" -> "3", "X-Tag" -> "a", "X-Tag" -> "b"))
    send(f, get("/params/header", "X-Count" -> "three"))
    send(f, get("/params/header"))
    send(f, get("/params/cookie", "Cookie" -> "session=s1; theme=\"dark\"; $Path=/x; n=2"))
    send(f, get("/params/cookie", "Cookie" -> "theme=light"))
    send(f, get("/params/cookie", "Cookie" -> "session=s1; theme=light; n=two"))
    send(f, get("/params/matrix/car;color=red;n=1;n=2"))
    send(f, get("/params/matrix/car;n=one"))
    send(f, MemoryRequest.withBody("POST", "/params/form", "name=Ada+L%2E&n=3&t=x&t=y", "Content-Type" -> "application/x-www-form-urlencoded"))
    send(f, MemoryRequest.withBody("POST", "/params/form", "n=3", "Content-Type" -> "application/x-www-form-urlencoded"))
    send(f, MemoryRequest.withBody("POST", "/params/form", "name=x&n=three", "Content-Type" -> "application/x-www-form-urlencoded"))
    send(f, get("/params/described?slug=s1&code=ab&span=1-3&color=Green&size=s"))
    send(f, get("/params/described?color=Blue"))
    send(f, get("/params/described?span=13"))
    send(f, get("/params/money?price=12.5EUR"))
    send(f, get("/params/money?price=12"))
    send(f, get("/params/money?price=free"))

  private def bean(): Unit =
    val f = floor(d[Beans])()
    send(f, get("/beans?q=x&sort=a&sort=b", "X-Trace" -> "t1"))
    send(f, get("/beans"))
    send(f, get("/beans?page=zz"))

  private def context(): Unit =
    val f = floor(d[ContextResource])(_.path("/svc").property("color", "red"))
    val request = get(
      "/svc/context/one/two%20x;m=1?x=1&y=a+b",
      "X-A" -> "1",
      "X-A" -> "2",
      "Accept" -> "text/plain;q=0.5, application/json, text/*",
      "Accept-Language" -> "de;q=0.8, en",
      "Content-Type" -> "text/plain",
      "Content-Language" -> "de-CH",
      "Cookie" -> "b=2; a=1",
      "Content-Length" -> "0"
    )
    send(f, request)
    val secured = f.start(get("/svc/context/one/two"), attributes = Map(ExchangeKey.Security -> new FloorSecurity))
    f.runQueued()
    println(s"with the floor's security context -> ${show(secured.result.get)}")

  // --- 9.3

  private def constructor(): Unit =
    Made.count = 0
    val f = floor(d[Made])()
    send(f, get("/made/5?v=true"))
    send(f, get("/made/6"))
    send(f, get("/made/x"))
    println(s"  instances made: ${Made.count}")

  // --- 7.5, 7.6

  private def results(): Unit =
    val f = floor(d[ResultsResource])()
    for p <- Seq("unit", "none", "some", "response", "typed", "now", "later-none", "null") do send(f, get(s"/results/$p"))
    send(f, MemoryRequest("HEAD", "/results/some"))
    // 3.8 for a Response without a type and a method without @Produces: the writers of a string write any type.
    send(f, get("/results/response", "Accept" -> "text/html"))
    send(f, get("/results/response", "Accept" -> "text/*"))

  private def exceptions(): Unit =
    val f = floor(d[ResultsResource], d[Widgets])()
    for p <- Seq("failed", "broken", "not-found", "with-entity", "crash") do send(f, get(s"/results/$p"))
    send(f, get("/widgets/any?kind=other"))

  // --- 8.1: stages that wait, each continued in a turn of its own request

  private def waiting(): Unit =
    ResultsResource.reset()
    val f = floor(d[ResultsResource], d[BodyResource])()
    val a = f.start(get("/results/later?which=a"))
    val b = f.start(get("/results/later?which=b"))
    val c = f.start(get("/results/later?which=c"))
    println(s"started a, b, c: ${f.runQueued()} turns run; answered: a ${a.result.isDefined}, b ${b.result.isDefined}, c ${c.result.isDefined}")
    ResultsResource.promise("b").success("bee")
    println(s"b's future completes: ${f.runQueued()} turn run; b -> ${b.result.fold("waiting")(show)}; a ${a.result.isDefined}")
    ResultsResource.promise("c").failure(new NotAcceptableException())
    ResultsResource.promise("a").success("ay")
    println(s"c's future fails, a's completes: ${f.runQueued()} turns run; a -> ${a.result.fold("waiting")(show)}; c -> ${c.result.fold("waiting")(show)}")
    println(s"turns: a ${a.turns}, b ${b.turns}, c ${c.turns}")
    val arriving = Promise[Array[Byte]]()
    val e        = f.start(MemoryRequest("POST", "/body/text", "Content-Type" -> "text/plain"), body = arriving.future)
    println(s"a body that arrives later: ${f.runQueued()} turn run; answered ${e.result.isDefined}")
    arriving.success("late".getBytes(UTF_8))
    println(s"the body arrives: ${f.runQueued()} turn run; -> ${e.result.fold("waiting")(show)}; turns ${e.turns}")
    val failing = f.start(MemoryRequest("POST", "/body/text", "Content-Type" -> "text/plain"), body = Future.failed(new com.anjunar.scalaee.rs.WebApplicationException(413)))
    f.runQueued()
    println(s"a body beyond the floor's limit -> ${failing.result.fold("waiting")(show)}")

  // --- 7.3

  private def body(): Unit =
    val f = floor(d[BodyResource])()
    send(f, MemoryRequest.withBody("POST", "/body/text", "héllo", "Content-Type" -> "text/plain;charset=UTF-8"))
    send(f, new MemoryRequest("POST", "/body/text", Seq("Content-Type" -> "text/plain;charset=ISO-8859-1"), "héllo".getBytes(ISO_8859_1)))
    send(f, MemoryRequest.withBody("POST", "/body/bytes", "abc", "Content-Type" -> "application/octet-stream"))
    send(f, MemoryRequest("POST", "/body/text"))

  // --- 9.2, 9.4

  private def report(): Unit =
    val app = RestApplication.builder.resources(d[Widgets], d[Params], d[Beans], d[Made], d[ResultsResource]).providers(d[MoneyConverters]).path("service/").build()
    print(app.report)
    println(s"warnings ${app.warnings.size}; model: ${app.model.resources.size} classes, ${app.model.methods.size} methods; find(Widgets) ${app.model.find(d[Widgets]).map(_.path.text).getOrElse("-")}")

  private def discovery(): Unit =
    val deployment = RestApplication.builder.discover().deploy()
    println(s"path ${deployment.model.applicationPath}; resource classes ${deployment.model.resources.map(_.descriptor.name).mkString(", ")}; problems ${deployment.problems.size}")
    val f = new InMemoryFloor(deployment.application.get)
    send(f, get("/api/widgets/7"))
    send(f, get("/widgets/7"))
    send(f, get("/api/widgets/money"))
    val r = f.call(get("/api/context/a/b"))
    println(s"GET /api/context/a/b -> ${r.status}: ${r.text.linesIterator.toSeq.last}")

  private def problems(): Unit =
    val cases: Seq[(String, RestApplicationBuilder => RestApplicationBuilder)] = Seq(
      "a @PathParam that names no variable"                 -> (_.resources(d[bad.PathParamNotInTemplate])),
      "a parameter no converter makes"                      -> (_.resources(d[bad.NoConverter])),
      "a default value that does not convert"               -> (_.resources(d[bad.DefaultDoesNotConvert])),
      "@DefaultValue on an entity"                          -> (_.resources(d[bad.DefaultOnEntity])),
      "an entity no reader reads"                           -> (_.resources(d[bad.NoReader])),
      "a result no writer writes"                           -> (_.resources(d[bad.NoWriter])),
      "two methods no request tells apart"                  -> (_.resources(d[bad.Ambiguous])),
      "a template that does not parse"                      -> (_.resources(d[bad.TemplateDoesNotParse])),
      "a variable's name that is none"                      -> (_.resources(d[bad.VariableNameDoesNotParse])),
      "a media type that does not parse"                    -> (_.resources(d[bad.MediaTypeDoesNotParse])),
      "a pattern outside the platform's dialect"            -> (_.resources(d[bad.PatternDoesNotCompile])),
      "two entity parameters"                               -> (_.resources(d[bad.TwoEntities])),
      "an entity beside @FormParam"                         -> (_.resources(d[bad.EntityBesideForm])),
      "a resource method that is not public"                -> (_.resources(d[bad.NotPublic])),
      "a generic resource method"                           -> (_.resources(d[bad.Generic])),
      "a provider that implements no provider trait"        -> (_.providers(d[bad.NoProviderTrait])),
      "a member with a parameter annotation"                -> (_.resources(d[bad.MemberBinding])),
      "@Context on a field"                                 -> (_.resources(d[bad.ContextField])),
      "@Context on a setter"                                -> (_.resources(d[bad.ContextSetter])),
      "a val with a parameter annotation in a bean"         -> (_.resources(d[bad.ValInBean])),
      "a sub-resource locator"                              -> (_.resources(d[bad.Locator])),
      "two HTTP methods"                                    -> (_.resources(d[bad.TwoHttpMethods])),
      "@Context of another type"                            -> (_.resources(d[bad.ContextOfOtherType])),
      "two parameter annotations"                           -> (_.resources(d[bad.TwoBindings])),
      "a constructor's parameter without an annotation"     -> (_.resources(d[bad.UnannotatedConstructorParameter])),
      "a constructor's @PathParam that names no variable"   -> (_.resources(d[bad.ConstructorPathParamNotInTemplate])),
      "a Cookie with a default value"                       -> (_.resources(d[bad.CookieWithDefault])),
      "a class listed as a resource that is none"           -> (_.resources(d[bad.NotAResource])),
      "the application's own rule, a ModelValidator"        -> (_.resources(d[bad.WithoutPolicy]).register(new bad.PolicyValidator))
    )
    for (label, configure) <- cases do
      println(s"# $label")
      val deployment = configure(RestApplication.builder).deploy()
      if deployment.problems.isEmpty then println("  FAIL no problem")
      for p <- deployment.problems do
        val where = (p.resource.map(r => s"class ${r.name}") ++ p.method.map(m => s"method ${m.name}")).mkString(", ")
        println(s"  ${p.message}${if where.isEmpty then "" else s" [$where]"}")
      if deployment.application.isDefined then println("  FAIL deployed")
    println("# build() throws them together")
    try
      RestApplication.builder.resources(d[bad.TwoEntities], d[bad.NoReader]).build()
      println("  FAIL built")
    catch case e: DeploymentException => e.problems.foreach(p => println(s"  $p"))

  /** The application's 117 resource classes (gen-app.mjs): deployed, and every request of the corpus's scenario `app` sent
    * through the floor.
    */
  private def application(): Unit =
    val pkg        = "com.anjunar.scalaee.rs.tests.server.app"
    val classes    = registry.annotatedWith[Path].filter(_.packageName == pkg)
    val deployment = RestApplication.builder.resources(classes*).deploy()
    println(s"${deployment.model.resources.size} resource classes, ${deployment.model.methods.size} resource methods, ${deployment.problems.size} problems, ${deployment.warnings.size} warnings")
    deployment.problems.foreach(p => println(s"problem: ${p.message}"))
    deployment.warnings.foreach(w => println(s"warning: $w"))
    val f        = new InMemoryFloor(deployment.application.get)
    val requests = Corpus.load().find(_.name == "app").get.requests
    val statuses = requests.map { (_, r) =>
      val headers = Seq("Accept" -> r.accept, "Content-Type" -> r.contentType).filter(_._2.nonEmpty)
      f.call(new MemoryRequest(r.method, r.path, headers, null)).status
    }
    println(s"${requests.size} requests of the corpus's scenario app: ${statuses.groupBy(identity).toSeq.sortBy(_._1).map((s, xs) => s"$s ${xs.size}").mkString(", ")}")
    println(s"reported: ${f.reports.size}")

  // --- RS2: 7.3, entity providers by nearness, media type and priority; 3.8 over the writers (7.5)

  private def entities(): Unit =
    val f = floor(d[rs2.EntityResource])(
      _.providers(d[rs2.PointText], d[rs2.PointJson], d[rs2.ShapeWriter], d[rs2.CircleWriter], d[rs2.TagFirst], d[rs2.TagSecond])
    )
    send(f, get("/rs2/entities/point"))
    send(f, get("/rs2/entities/point", "Accept" -> "application/x-point+json"))
    send(f, get("/rs2/entities/point", "Accept" -> "application/*"))
    send(f, get("/rs2/entities/point", "Accept" -> "text/x-point;q=0.5, application/x-point+json"))
    send(f, get("/rs2/entities/point", "Accept" -> "text/html"))
    send(f, get("/rs2/entities/shape"))
    send(f, get("/rs2/entities/circle"))
    send(f, get("/rs2/entities/anything"))
    send(f, get("/rs2/entities/built"))
    send(f, get("/rs2/entities/built-shape"))
    send(f, get("/rs2/entities/tag"))
    send(f, get("/rs2/entities/tag-plain"))
    send(f, MemoryRequest.withBody("POST", "/rs2/entities/point", "3, 4", "Content-Type" -> "text/x-point"))
    send(f, MemoryRequest.withBody("POST", "/rs2/entities/point", "3", "Content-Type" -> "text/x-point"))
    send(f, MemoryRequest.withBody("POST", "/rs2/entities/point", "teapot", "Content-Type" -> "text/x-point"))
    send(f, MemoryRequest.withBody("POST", "/rs2/entities/point-any", "5,6", "Content-Type" -> "text/x-point"))
    send(f, MemoryRequest.withBody("POST", "/rs2/entities/point-any", "<p/>", "Content-Type" -> "application/xml"))
    send(f, MemoryRequest.withBody("POST", "/rs2/entities/point-any", "5,6"))
    send(f, MemoryRequest.withBody("POST", "/rs2/entities/number", "41", "Content-Type" -> "text/plain"))
    send(f, MemoryRequest.withBody("POST", "/rs2/entities/number", "forty-one", "Content-Type" -> "text/plain"))
    send(f, MemoryRequest.withBody("POST", "/rs2/entities/form", "b=2&a=1&b=3", "Content-Type" -> "application/x-www-form-urlencoded"))
    send(f, get("/rs2/entities/html"))
    send(f, get("/rs2/entities/explicit"))
    send(f, get("/rs2/entities/explicit-text"))

  // --- RS2: 7.4, filters before and after matching, bound by name and by a dynamic feature; interceptors

  private def filters(): Unit =
    val f = floor(d[rs2.FilterResource], d[rs2.AuditedResource], d[rs2.NewResource])(
      _.providers(d[rs2.Rewrite], d[rs2.Guard], d[rs2.TraceA], d[rs2.TraceB], d[rs2.Audit], d[rs2.Upper], d[rs2.Brackets], d[rs2.Trim], d[rs2.Loudness])
    )
    send(f, get("/rs2/filters/trace"))
    send(f, get("/rs2/filters/secret"))
    send(f, get("/rs2/filters/secret", "Authorization" -> "Basic eDp5"))
    send(f, get("/rs2/filters/audited"))
    send(f, get("/rs2/filters/accepted"))
    send(f, get("/rs2/audited"))
    send(f, MemoryRequest.withBody("POST", "/rs2/filters/shout", "quiet please", "Content-Type" -> "text/plain"))
    send(f, get("/rs2/filters/bracketed"))
    send(f, get("/rs2/filters/loud"))
    send(f, MemoryRequest.withBody("POST", "/rs2/filters/trimmed", "  spaced  ", "Content-Type" -> "text/plain"))
    send(f, get("/rs2/old/b"))
    send(f, MemoryRequest("POST", "/rs2/new/a", "X-HTTP-Method-Override" -> "DELETE"))
    send(f, get("/rs2/nowhere"))
    send(f, MemoryRequest("PUT", "/rs2/filters/trace"))

  // --- RS2: 7.6, the mapper of the nearest class; what a mapper answers passes the response filters

  private def mappers(): Unit =
    val f = floor(d[rs2.MapperResource])(
      _.providers(d[rs2.ArgumentMapper], d[rs2.RuntimeMapper], d[rs2.NotFoundMapper], d[rs2.BrokenMapper], d[rs2.NullMapper], d[rs2.Stamp])
    )
    for p <- Seq("argument", "state", "checked", "arithmetic", "null", "entity", "forbidden", "number/x", "number/3", "later") do send(f, get(s"/rs2/mappers/$p"))
    send(f, get("/rs2/mappers/missing"))
    send(f, get("/rs2/mappers/state", "Accept" -> "application/json"))

  // --- RS2: 9.4, the providers in the report, and their problems

  private def providerDeployment(): Unit =
    val app = RestApplication.builder
      .resources(d[rs2.FilterResource], d[rs2.AuditedResource])
      .providers(d[rs2.Guard], d[rs2.TraceA], d[rs2.Audit], d[rs2.Brackets], d[rs2.Loudness], d[rs2.NeverRuns], d[rs2.ArgumentMapper], d[rs2.PointText])
      .build()
    print(app.report)
    app.warnings.foreach(w => println(s"warning: $w"))
    val cases: Seq[(String, RestApplicationBuilder => RestApplicationBuilder)] = Seq(
      "an interceptor that waits"                    -> (_.resources(d[rs2.FilterResource]).providers(d[rs2.WaitingWriter])),
      "a dynamic feature that registers a mapper"    -> (_.resources(d[rs2.AuditedResource]).providers(d[rs2.RegistersAMapper]))
    )
    for (label, configure) <- cases do
      println(s"# $label")
      val deployment = configure(RestApplication.builder).deploy()
      if deployment.problems.isEmpty then println("  FAIL no problem")
      for p <- deployment.problems do println(s"  ${p.message}")

  // --- RS2: 7.7, variants; preconditions; responses and URIs a program builds

  private def variants(): Unit =
    val f = floor(d[rs2.VariantResource])()
    send(f, get("/rs2/variants"))
    send(f, get("/rs2/variants", "Accept" -> "application/json", "Accept-Language" -> "de"))
    send(f, get("/rs2/variants", "Accept" -> "text/plain;q=0.5, application/json;q=0.4", "Accept-Language" -> "fr, de-CH;q=0.5"))
    send(f, get("/rs2/variants", "Accept-Language" -> "fr, de;q=0.5"))
    send(f, get("/rs2/variants", "Accept" -> "image/png"))
    send(f, get("/rs2/variants", "Accept-Language" -> "fr"))

  private def preconditions(): Unit =
    val f = floor(d[rs2.DocResource])()
    send(f, get("/rs2/doc"))
    send(f, get("/rs2/doc", "If-None-Match" -> "\"v1\""))
    send(f, get("/rs2/doc", "If-None-Match" -> "W/\"v1\""))
    send(f, get("/rs2/doc", "If-None-Match" -> "\"v2\", \"v3\""))
    send(f, get("/rs2/doc", "If-None-Match" -> "*"))
    send(f, get("/rs2/doc", "If-Match" -> "\"v2\""))
    send(f, get("/rs2/doc", "If-Match" -> "\"v1\""))
    send(f, get("/rs2/doc", "If-Modified-Since" -> "Wed, 15 Nov 2023 00:00:00 GMT"))
    send(f, get("/rs2/doc", "If-Modified-Since" -> "Mon, 13 Nov 2023 00:00:00 GMT"))
    send(f, get("/rs2/doc", "If-Unmodified-Since" -> "Mon, 13 Nov 2023 00:00:00 GMT"))
    send(f, get("/rs2/doc", "If-None-Match" -> "\"v2\"", "If-Modified-Since" -> "Wed, 15 Nov 2023 00:00:00 GMT"))
    send(f, MemoryRequest.withBody("PUT", "/rs2/doc", "new", "Content-Type" -> "text/plain", "If-Match" -> "\"v1\""))
    send(f, MemoryRequest.withBody("PUT", "/rs2/doc", "new", "Content-Type" -> "text/plain", "If-Match" -> "W/\"v1\""))
    send(f, MemoryRequest.withBody("PUT", "/rs2/doc", "new", "Content-Type" -> "text/plain", "If-None-Match" -> "*"))
    send(f, MemoryRequest("DELETE", "/rs2/doc/gone"))
    send(f, MemoryRequest("DELETE", "/rs2/doc/gone", "If-Match" -> "*"))

  private def responses(): Unit =
    val f = floor(d[rs2.ItemResource])(_.path("svc"))
    for p <- Seq("", "/rooted", "/absolute", "/header") do send(f, MemoryRequest("POST", s"/svc/rs2/items$p"))
    send(f, get("/svc/rs2/items/3"))
    send(f, get("/svc/rs2/items/template"))

  // --- 6: experiment 5's corpus, as exp5 printed it

  private def matching(s: Scenario): Unit =
    println(s"=== matching-${s.name}")
    println(s"# ${s.source}")
    val routes = new Routes(s.classes)
    routes.problems.foreach(p => println(s"deployment: ${p.message}"))
    routes.warnings.foreach(w => println(s"deployment: ${w.message}"))
    routes.shadows.foreach(w => println(s"deployment: ${w.message}"))
    val tree = new Tree(routes)
    for (label, r) <- s.requests do println(s"$label -> ${tree(r).show}")
