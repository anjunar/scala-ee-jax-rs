package com.anjunar.scalaee.rs.tests.server

import java.nio.charset.StandardCharsets.{ISO_8859_1, UTF_8}

import scala.concurrent.{Future, Promise}
import scala.util.control.NonFatal

import com.anjunar.scalaee.reflection.{ClassDescriptor, Reflection, TypeToken}
import com.anjunar.scalaee.rs.{DeploymentException, ForbiddenException, NotAcceptableException, NotFoundException, Path}
import com.anjunar.scalaee.rs.core.Response
import com.anjunar.scalaee.rs.runtime.{RestApplication, RestApplicationBuilder}
import com.anjunar.scalaee.rs.runtime.internal.{Routes, Tree}
import com.anjunar.scalaee.rs.runtime.memory.{InMemoryFloor, MemoryBody, MemoryExchange, MemoryRequest, MemoryResponse}
import com.anjunar.scalaee.rs.runtime.spi.ExchangeKey
import com.anjunar.scalaee.rs.tests.server.problems as bad
import com.anjunar.scalaee.rs.tests.server.rs2
import com.anjunar.scalaee.rs.tests.server.rs3
import com.anjunar.scalaee.rs.tests.server.rs11
import com.anjunar.scalaee.rs.tests.server.one
import com.anjunar.scalaee.rs.time.JavaTimeParameters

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
      case Seq("--servlet")    =>
        Replay.servlet = true
        conformance()
      case _ => conformance()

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
    "response-builder"       -> responses,
    "async-filters"          -> asyncFilters,
    "async-parameters"       -> asyncParameters,
    "async-response"         -> asyncResponse,
    "async-writer"           -> asyncWriter,
    "streams"                -> streams,
    "async-deployment"       -> asyncDeployment,
    "interleaving"           -> interleaving,
    "rs6-readers"            -> readers,
    "rs6-hardening"          -> hardening,
    "filters-body"           -> filtersBody,
    "completion"             -> completion,
    "parameters-java"        -> javaParameters,
    "one-trait"              -> oneTrait,
    "limits"                 -> limits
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
    if Replay.servlet then
      val (r, reported) = Replay.call(floor, request)
      println(s"${describe(request)} -> ${show(r)}")
      reported.foreach(e => println(s"  reported: ${e.getClass.getSimpleName}: ${e.getMessage}"))
      reports(floor)
      r
    else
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
      "@Context on a provider's field"                      -> (_.providers(d[bad.ProviderContextField])),
      "@Context on a provider's setter"                     -> (_.providers(d[bad.ProviderContextSetter])),
      "a val with a parameter annotation in a bean"         -> (_.resources(d[bad.ValInBean])),
      "a sub-resource locator"                              -> (_.resources(d[bad.Locator])),
      "two HTTP methods"                                    -> (_.resources(d[bad.TwoHttpMethods])),
      "@Context of another type"                            -> (_.resources(d[bad.ContextOfOtherType])),
      "two parameter annotations"                           -> (_.resources(d[bad.TwoBindings])),
      "a constructor's parameter without an annotation"     -> (_.resources(d[bad.UnannotatedConstructorParameter])),
      "a constructor's @PathParam that names no variable"   -> (_.resources(d[bad.ConstructorPathParamNotInTemplate])),
      "a Cookie with a default value"                       -> (_.resources(d[bad.CookieWithDefault])),
      "a class listed as a resource that is none"           -> (_.resources(d[bad.NotAResource])),
      "a resource method without a parameter list"        -> (_.resources(d[bad.NoParameterList])),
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

  // --- The security review (E-RS20): how many fields a form may have, and how large a number is read

  private def limits(): Unit =
    val f = floor(d[rs2.LimitResource])()
    def form(target: String, fields: Int): MemoryRequest =
      MemoryRequest.withBody("POST", target, (1 until fields).map(i => s"t=$i").mkString("name=x&", "&", ""), "Content-Type" -> "application/x-www-form-urlencoded")
    def status(f: InMemoryFloor, label: String, r: MemoryRequest): Unit =
      val a = if Replay.servlet then Replay.call(f, r)._1 else f.call(r)
      println(s"$label -> ${a.status}${if a.status == 200 then s", ${a.body.length} bytes" else s" ${ascii(a.text)}"}")
    for target <- Seq("/limits/fields", "/limits/form") do
      status(f, s"$target, 1000 fields", form(target, 1000))
      status(f, s"$target, 1001 fields", form(target, 1001))
    val three = new InMemoryFloor(RestApplication.builder.resources(d[rs2.LimitResource]).property(RestApplication.MaxFormFields, 3).build())
    for target <- Seq("/limits/fields", "/limits/form"); n <- Seq(3, 4) do status(three, s"$target, at most 3 fields, $n fields", form(target, n))
    def number(target: String, label: String, text: String): Unit =
      status(f, s"$target, $label", MemoryRequest.withBody("POST", target, text, "Content-Type" -> "text/plain"))
    number("/limits/decimal", "1e1000", "1e1000")
    number("/limits/decimal", "1e1001", "1e1001")
    number("/limits/decimal", "1e-1001", "1e-1001")
    number("/limits/decimal", "1e300000000", "1e300000000")
    number("/limits/decimal", "4096 digits", "1" * 4096)
    number("/limits/decimal", "4097 digits", "1" * 4097)
    number("/limits/integer", "4096 digits", "1" * 4096)
    number("/limits/integer", "4097 digits", "1" * 4097)
    send(f, get("/limits/number?big=1e1001"))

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

  // --- RS6, F-RS5-1: what a reader throws reaches the exception mappers (C117); RESTEasy gets the same requests

  private def readers(): Unit =
    val f = floor(d[rs6.NoteResource])(_.providers(d[rs6.NoteReader], d[rs6.RefusedMapper]))
    for text <- Seq("hello", "refused", "unprocessable", "broken", "io") do
      send(f, MemoryRequest.withBody("POST", "/rs6/notes", text, "Content-Type" -> "text/x-note"))

  // --- RS6: hardening. Templates and media types at the edge of their grammars, then a seeded corpus of malformed
  // requests whose answers are counted by status and checked against rules every answer keeps (Hardening.broken).

  private def hardening(): Unit =
    val templates: Seq[(String, ClassDescriptor[?], Seq[MemoryRequest])] = Seq(
      ("an empty variable", d[rs6.EmptyVariable], Seq(get("/t/x"))),
      ("a variable twice", d[rs6.RepeatedVariable], Seq(get("/t/a/a"), get("/t/a/b"))),
      ("braces in a pattern", d[rs6.BracesInPattern], Seq(get("/t/123"), get("/t/12"))),
      ("spaces around a variable and its pattern", d[rs6.SpacesInVariable], Seq(get("/t/abc"), get("/t/ABC"))),
      ("groups in a pattern", d[rs6.GroupsInPattern], Seq(get("/t/ac"), get("/t/bc/x"), get("/t/c"))),
      ("an empty pattern", d[rs6.EmptyPattern], Seq(get("/t/x"))),
      ("an escape in a template that does not decode", d[rs6.BadEscape], Seq(get("/t/a%25zz"), get("/t/a%zz"))),
      ("an escaped space in a template", d[rs6.GoodEscape], Seq(get("/t/a%20b"), get("/t/a+b"))),
      ("a ? in a template", d[rs6.QueryInTemplate], Seq(get("/t/q%3Fx"), get("/t/q?x"))),
      (
        "lists of media types in one string",
        d[rs6.MediaLists],
        Seq(
          get("/t/list", "Accept" -> "application/json"),
          get("/t/list", "Accept" -> "text/html"),
          MemoryRequest.withBody("POST", "/t/list", "a=1", "Content-Type" -> "application/x-www-form-urlencoded")
        )
      ),
      ("a wildcard type with a subtype", d[rs6.WildSubtype], Seq(get("/t/wild"))),
      ("a parameter without a value", d[rs6.BadParameter], Seq(get("/t/param"))),
      (
        "segments: empty, dot and with parameters (Servlet's F-2, F-4)",
        d[rs6.Segments],
        Seq(
          get("/t/seg/x/y"),
          get("/t/seg/x//y"),
          get("/t/seg//x/y/"),
          get("/t/seg/x/z//../y"),
          get("/t/seg/x/y;m=1"),
          get("/t/seg/admin;m=1/users"),
          get("/t/seg/x/..;m=1/y"),
          get("/t/seg/x/.;/y"),
          get("/t/seg/x/%2e%2e;m=1/y"),
          get("/t/seg/x/;m=1/y")
        )
      )
    )
    for (label, resource, requests) <- templates do
      println(s"# $label")
      val deployment = RestApplication.builder.resources(resource).deploy()
      for p <- deployment.problems do println(s"  problem: ${p.message}")
      deployment.application.foreach { app =>
        val f = new InMemoryFloor(app)
        requests.foreach(r => send(f, r))
      }
    println(s"# ${rs6.Hardening.requests} requests from the seed ${rs6.Hardening.seed}")
    val f = floor(d[Widgets], d[Params], d[Beans], d[Made], d[BodyResource], d[rs2.DocResource], d[rs2.VariantResource])(
      _.providers(d[MoneyConverters])
    )
    val statuses = scala.collection.mutable.TreeMap.empty[Int, Int]
    val answers  = scala.collection.mutable.ArrayBuffer.empty[String]
    val findings = scala.collection.mutable.ArrayBuffer.empty[String]
    for r <- rs6.Hardening.corpus() do
      try
        val (response, reported) =
          if Replay.servlet then Replay.call(f, r)
          else
            val answer = f.call(r)
            val seen   = f.reports
            f.clearReports()
            (answer, seen)
        statuses(response.status) = statuses.getOrElse(response.status, 0) + 1
        answers += s"${describe(r)} -> ${response.status}"
        for why <- rs6.Hardening.broken(r, response, reported) do findings += s"${describe(r).take(200)}: $why"
      catch
        case NonFatal(e) =>
          answers += s"${describe(r)} -> thrown"
          findings += s"${describe(r).take(200)}: thrown ${e.getClass.getSimpleName}: ${e.getMessage}"
    println(s"  statuses: ${statuses.map((s, n) => s"$s $n").mkString(", ")}")
    val paths = rs6.Hardening.corpus().map(_.target.takeWhile(_ != '?'))
    println(s"  of them with a dot or empty segment with parameters, refused (Servlet 6.1 3.5.2, step 10): ${paths.count(p => com.anjunar.scalaee.rs.runtime.internal.PathText.refusal(p).isDefined)}")
    println(s"  of them with an empty segment, which is removed (step 6): ${paths.count(_.contains("//"))}")
    println(s"  every request and its status, FNV-1a: ${rs6.Hardening.digest(answers.iterator)}")
    println(s"  answers that break a rule: ${findings.size}")
    findings.take(40).foreach(w => println(s"  ! $w"))

  // --- RS2: 9.4, the providers in the report, and their problems

  private def providerDeployment(): Unit =
    val app = RestApplication.builder
      .resources(d[rs2.FilterResource], d[rs2.AuditedResource])
      .providers(d[rs2.Guard], d[rs2.TraceA], d[rs2.Audit], d[rs2.Brackets], d[rs2.Loudness], d[rs2.NeverRuns], d[rs2.ArgumentMapper], d[rs2.PointText])
      .build()
    print(app.report)
    app.warnings.foreach(w => println(s"warning: $w"))
    val cases: Seq[(String, RestApplicationBuilder => RestApplicationBuilder)] = Seq(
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

  // --- RS3: 8.2, the counterparts that wait, each continued in a turn of its own request; 7.5, AsyncResponse; 8.5

  /** A floor for RS3's scenarios: whether the application may block is set here, not taken from the platform, and the
    * floor does the same, so that the log is the same on every host.
    */
  private def waitingFloor(blocking: Boolean, classes: ClassDescriptor[?]*)(configure: RestApplicationBuilder => RestApplicationBuilder = identity): InMemoryFloor =
    new InMemoryFloor(configure(RestApplication.builder.resources(classes*).blocking(blocking)).build(), canBlock = blocking)

  /** Does what the test does between turns, then runs the turns it queued; prints what the providers did and what the
    * floor reported.
    */
  private def step(f: InMemoryFloor, label: String)(action: => Unit): Unit =
    println(s"# $label")
    action
    val n = f.runQueued()
    println(s"  $n turn${if n == 1 then "" else "s"}")
    traced()
    reports(f)

  private def traced(): Unit = rs3.Trace.take().foreach(l => println(s"  | $l"))

  private def answers(exchanges: (String, MemoryExchange)*): Unit =
    for (name, e) <- exchanges do println(s"  $name -> ${e.result.fold("waiting")(show)}")

  private def sendTraced(f: InMemoryFloor, request: MemoryRequest): MemoryResponse =
    val r = send(f, request)
    traced()
    r

  private def asyncFilters(): Unit =
    rs3.Gates.reset()
    val f = waitingFloor(false, d[rs3.TxResource])(_.providers(d[rs3.Begin], d[rs3.Admit], d[rs3.Flush]))
    val a = f.start(get("/rs3/tx/a", "X-Who" -> "a"))
    val b = f.start(get("/rs3/tx/b", "X-Who" -> "b"))
    step(f, "a and b start")(())
    answers("a" -> a, "b" -> b)
    step(f, "b's transaction begins")(rs3.Gates.open("begin b"))
    step(f, "a's transaction begins")(rs3.Gates.open("begin a"))
    answers("a" -> a, "b" -> b)
    step(f, "a's flush ends")(rs3.Gates.open("flush a"))
    answers("a" -> a, "b" -> b)
    step(f, "b's flush ends")(rs3.Gates.open("flush b"))
    answers("a" -> a, "b" -> b)
    println(s"  turns: a ${a.turns}, b ${b.turns}")
    val refused = f.start(get("/rs3/tx/r", "X-Who" -> "refused"))
    step(f, "a request the filter refuses after waiting starts")(())
    step(f, "its gate opens: the filter aborts")(rs3.Gates.open("begin refused"))
    step(f, "the abort's flush ends")(rs3.Gates.open("flush refused"))
    answers("refused" -> refused)
    val x = f.start(get("/rs3/tx/x", "X-Who" -> "x"))
    step(f, "x starts")(())
    step(f, "x's transaction fails with a ForbiddenException")(rs3.Gates.fail("begin x", new ForbiddenException("not yours")))
    step(f, "the mapped response's flush ends")(rs3.Gates.open("flush x"))
    answers("x" -> x)
    rs3.Gates.open("begin y")
    val y = f.start(get("/rs3/tx/y", "X-Who" -> "y"))
    step(f, "y starts, its gate open before: the filter's future is complete, and the request goes on in its turn")(())
    step(f, "y's flush fails")(rs3.Gates.fail("flush y", new IllegalStateException("the flush failed")))
    answers("y" -> y)
    println(s"  turns: y ${y.turns}")

  private def asyncParameters(): Unit =
    rs3.Gates.reset()
    val f = waitingFloor(true, d[rs3.ItemResource], d[rs3.RefResource])(
      _.providers(d[rs3.ItemLoader], d[rs3.ChangeBinder], d[rs3.PreparingBinder], d[rs3.RefReader], d[rs3.CountingReader])
    )
    val one = f.start(get("/rs3/items/1"))
    step(f, "item 1 starts")(())
    step(f, "item 1 is loaded")(rs3.Gates.open("load 1"))
    answers("item 1" -> one)
    val pair = f.start(get("/rs3/items/pair/1/2"))
    step(f, "a pair starts; item 1 is loaded already")(())
    step(f, "item 2 is loaded")(rs3.Gates.open("load 2"))
    answers("pair" -> pair)
    val many = f.start(get("/rs3/items?ids=3&ids=4&extra=5"))
    step(f, "a list and an option start: the list's items load together, the option after them")(())
    step(f, "4 is loaded")(rs3.Gates.open("load 4"))
    step(f, "3 is loaded")(rs3.Gates.open("load 3"))
    step(f, "5 is loaded")(rs3.Gates.open("load 5"))
    answers("many" -> many)
    sendTraced(f, get("/rs3/items/missing"))
    sendTraced(f, get("/rs3/items/broken"))
    sendTraced(f, MemoryRequest.withBody("PUT", "/rs3/items/7", "new text", "Content-Type" -> "text/plain"))
    val prepared = f.start(MemoryRequest.withBody("POST", "/rs3/items/5/prepared", "draft", "Content-Type" -> "text/plain"))
    step(f, "a binder that waits starts")(())
    step(f, "it has prepared")(rs3.Gates.open("prepare 5"))
    answers("prepared" -> prepared)
    sendTraced(f, MemoryRequest.withBody("POST", "/rs3/items/stale/prepared", "draft", "Content-Type" -> "text/plain"))
    val ref = f.start(MemoryRequest.withBody("POST", "/rs3/refs", "x", "Content-Type" -> "text/x-ref"))
    step(f, "a reader that waits starts")(())
    step(f, "it has resolved")(rs3.Gates.open("resolve x"))
    answers("ref" -> ref)
    sendTraced(f, MemoryRequest.withBody("POST", "/rs3/refs", "dangling", "Content-Type" -> "text/x-ref"))
    val blocks  = f.blocks
    val counted = f.start(MemoryRequest.withBody("POST", "/rs3/refs/counted", "y", "Content-Type" -> "text/x-ref"))
    f.later(() => rs3.Gates.open("resolve y"))
    step(f, "a reader interceptor before it: its proceed() waits, and the floor runs the queued turns meanwhile")(())
    answers("counted" -> counted)
    println(s"  the floor blocked ${f.blocks - blocks} time(s)")

  private def asyncResponse(): Unit =
    rs3.Gates.reset()
    rs3.Pending.responses.clear()
    rs3.Pending.extended = false
    val f = waitingFloor(false, d[rs3.AsyncResource])()
    def pending(name: String) = rs3.Pending.responses(name)
    val now = f.start(get("/rs3/async/now"))
    step(f, "a method that resumes before it returns")(())
    answers("now" -> now)
    val started = Seq("value", "response", "null", "mapped", "unmapped", "cancelled").map(n => n -> f.start(get(s"/rs3/async/$n")))
    step(f, "six suspend")(())
    answers(started*)
    println(s"  value: suspended ${pending("value").isSuspended}, done ${pending("value").isDone}")
    step(f, "value is resumed with a string") {
      val first  = pending("value").resume("a value")
      val second = pending("value").resume("another value")
      println(s"  resume $first, again $second")
    }
    step(f, "response is resumed with a Response")(pending("response").resume(Response.status(201).entity("made").build()))
    step(f, "null is resumed with null")(pending("null").resume(null: Any))
    step(f, "mapped is resumed with a NotFoundException")(pending("mapped").resume(new NotFoundException("gone")))
    step(f, "unmapped is resumed with an IllegalStateException")(pending("unmapped").resume(new IllegalStateException("it broke")))
    step(f, "cancelled is cancelled, to be retried after 5 seconds")(pending("cancelled").cancel(5))
    answers(started*)
    val c = pending("cancelled")
    println(s"  cancelled: suspended ${c.isSuspended}, cancelled ${c.isCancelled}, done ${c.isDone}")
    val timeout  = f.start(get("/rs3/async/timeout"))
    val handled  = f.start(get("/rs3/async/handled"))
    val extended = f.start(get("/rs3/async/extended"))
    step(f, "three set a timeout of 100 ms")(())
    step(f, "99 ms pass")(println(s"  ${f.advance(99)} timers due"))
    step(f, "1 ms more")(println(s"  ${f.advance(1)} timers due"))
    answers("timeout" -> timeout, "handled" -> handled, "extended" -> extended)
    step(f, "50 ms more")(println(s"  ${f.advance(50)} timers due"))
    answers("extended" -> extended)
    println(s"  resumed after its timeout: ${pending("timeout").resume("late")}")
    val throws = f.start(get("/rs3/async/throws"))
    step(f, "a method that throws before an answer")(())
    answers("throws" -> throws)
    println(s"  throws: done ${pending("throws").isDone}, resumed after: ${pending("throws").resume("late")}")

  private def asyncWriter(): Unit =
    rs3.Gates.reset()
    val f = waitingFloor(true, d[rs3.WriteResource])(_.providers(d[rs3.EndTx], d[rs3.Brace], d[rs3.Shout]))
    val a = f.start(get("/rs3/write/ending/a"))
    val b = f.start(get("/rs3/write/ending/b"))
    step(f, "a and b start")(())
    step(f, "b's transaction ends: its interceptor proceeds from its callback, and the rest of the chain runs in b's turn")(rs3.Gates.open("end b"))
    answers("a" -> a, "b" -> b)
    step(f, "a's transaction ends")(rs3.Gates.open("end a"))
    answers("a" -> a, "b" -> b)
    val blocks = f.blocks
    val c      = f.start(get("/rs3/write/braced/c"))
    f.later(() => rs3.Gates.open("end c"))
    step(f, "a synchronous interceptor before it: its proceed() waits, and the floor runs the queued turns meanwhile")(())
    answers("c" -> c)
    println(s"  the floor blocked ${f.blocks - blocks} time(s)")

  private def streams(): Unit =
    rs3.Gates.reset()
    def streamed(r: MemoryResponse): Unit =
      println(s"  streamed ${r.streamed}, ${r.writes} write${if r.writes == 1 then "" else "s"}${r.aborted.fold("")(e => s", aborted: ${e.getMessage}")}")
    val f = waitingFloor(true, d[rs3.StreamResource])(_.property(RestApplication.ResponseBuffer, 16))
    println("# a response buffer of 16 bytes")
    for p <- Seq("small", "large", "fails-early", "fails-late", "text") do streamed(send(f, get(s"/rs3/streams/$p")))
    streamed(send(f, MemoryRequest("HEAD", "/rs3/streams/large")))
    def upload(f: InMemoryFloor, label: String): Unit =
      val body = new MemoryBody
      val u    = f.startStreaming(MemoryRequest("POST", "/rs3/streams/upload", "Content-Type" -> "application/octet-stream"), body)
      f.later(() => body.write("first"))
      f.later(() => body.write("second"))
      f.later(() => body.end())
      val blocks = f.blocks
      step(f, label)(())
      answers("upload" -> u)
      println(s"  the floor blocked ${f.blocks - blocks} time(s)")
    upload(f, "an upload read as the client sends: each read waits, and the floor runs the queued turns meanwhile")
    upload(waitingFloor(false, d[rs3.StreamResource])(), "the same where nothing blocks: the body is read whole first")

  /** A-RS1 (Q-AS10): request filters run before the body is read unless one of them carries `@ReadsEntity`. A filter
    * refuses without the body; an upload behind filters reads as the client sends; a filter that reads without saying
    * so is told so; one that replaces the body need not read it.
    */
  private def filtersBody(): Unit =
    rs3.Gates.reset()
    def app(blocking: Boolean) =
      RestApplication.builder
        .resources(d[rs11.UploadResource])
        .providers(d[rs11.Note], d[rs11.Guard], d[rs11.Peek], d[rs11.Count], d[rs11.Replace])
        .blocking(blocking)
        .build()
    val a = app(true)
    println("# the report: the body is waited for where a filter reads it or the method's entity needs it whole")
    a.report.linesIterator.filter(l => l.contains("POST /") || l.contains("request filters") || l.contains("body:") || l.contains("waits:")).foreach(println)
    val f = new InMemoryFloor(a, canBlock = true)
    def upload(f: InMemoryFloor, path: String, label: String, headers: (String, String)*): Unit =
      val body = new MemoryBody
      val u    = f.startStreaming(MemoryRequest("POST", path, (("Content-Type" -> "application/octet-stream") +: headers)*), body)
      f.later(() => body.write("first"))
      f.later(() => body.write("second"))
      f.later(() => body.end())
      val blocks = f.blocks
      step(f, label)(())
      answers("upload" -> u)
      println(s"  the floor blocked ${f.blocks - blocks} time(s)")
    upload(f, "/rs11/upload", "an upload behind a filter before matching and a bound one, neither reads: read as the client sends", "X-Key" -> "k")
    upload(f, "/rs11/upload", "the same without a key: the bound filter answers before the body is read")
    upload(f, "/rs11/upload/counted", "a filter with @ReadsEntity: the body is read whole before the method's filters", "X-Key" -> "k")
    upload(new InMemoryFloor(app(false), canBlock = false), "/rs11/upload", "where nothing blocks: the body is read whole after the filters", "X-Key" -> "k")
    println("# a String entity: read after the filters, not at all where one answers")
    sendTraced(f, MemoryRequest.withBody("POST", "/rs11/upload/text", "hello", "Content-Type" -> "text/plain", "X-Key" -> "k"))
    sendTraced(f, MemoryRequest.withBody("POST", "/rs11/upload/text", "hello", "Content-Type" -> "text/plain"))
    println("# a filter that reads the body without @ReadsEntity, and one that replaces it without reading")
    sendTraced(f, MemoryRequest.withBody("POST", "/rs11/upload/peeked", "hello", "Content-Type" -> "text/plain"))
    sendTraced(f, MemoryRequest.withBody("POST", "/rs11/upload/replaced", "hello", "Content-Type" -> "text/plain"))

  /** A-RS2: what a unit of work needs of the stages (Scala EE ORM's docs/uow/design.md 5). */
  private def completion(): Unit =
    rs3.Trace.clear()
    val app = RestApplication.builder
      .resources(d[rs11.WorkResource])
      .providers(d[rs11.CommitFailedMapper], d[rs11.Work], d[rs11.Seen], d[rs11.Audit], d[rs11.Early])
      .build()
    println("# the report: the completions of each method, global or bound by name")
    app.report.linesIterator.filter(l => l.contains(" /rs11") || l.contains("completions")).foreach(println)
    val f = new InMemoryFloor(app)
    def short(request: MemoryRequest): Unit =
      val r = f.call(request)
      val headers = r.headers.map((n, v) => s" $n=$v").mkString
      println(s"${describe(request)} -> ${r.status}$headers | ${r.body.length} bytes")
      traced()
      reports(f)
    println("# a read of 10000 bytes: before the write, before the response is committed; the end after it")
    short(get("/rs11/work"))
    println("# HEAD and a 204 reach both stages too")
    short(MemoryRequest("HEAD", "/rs11/work"))
    sendTraced(f, MemoryRequest("DELETE", "/rs11/work"))
    println("# a write commits before the body; a method bound by name has its own completion")
    sendTraced(f, MemoryRequest("POST", "/rs11/work"))
    println("# a commit that fails before the body: its mapped answer replaces the response, and passes the stages again")
    sendTraced(f, MemoryRequest("POST", "/rs11/work", "X-Commit" -> "fails"))
    println("# a commit that fails with an exception no mapper answers: a 500 through the response filters, the end with it")
    sendTraced(f, MemoryRequest("POST", "/rs11/work", "X-Commit" -> "lost"))
    println("# an exception of the method that no mapper answers")
    sendTraced(f, get("/rs11/work/throws"))
    println("# no resource method: the global stages, and no method in the filters")
    sendTraced(f, get("/rs11/nothing"))

  /** A-RS4: java.util.Optional, java.util.List and java.util.Set built in, the java.time types through
    * scala-ee-jax-rs-time's converters.
    */
  private def javaParameters(): Unit =
    val app = RestApplication.builder.resources(d[rs11.JavaParamsResource]).register(JavaTimeParameters).build()
    app.report.linesIterator.filter(_.contains("parameters:")).foreach(println)
    val f = new InMemoryFloor(app)
    send(f, get("/rs11/params/day/2026-12-08?at=14:30&tag=a&tag=b&n=3&n=1&n=3&limit=5&since=2026-12-08T13:45:19Z", "X-Within" -> "PT90M"))
    send(f, get("/rs11/params/day/2026-12-08"))
    send(f, get("/rs11/params/day/2026-13-40"))
    send(f, get("/rs11/params/day/2026-12-08?at=25:00"))
    send(f, get("/rs11/params/day/2026-12-08?limit=many"))
    send(f, get("/rs11/params/day/2026-12-08", "X-Within" -> "soon"))

  /** The stack plan's A-RS8: the @Path of a trait counts for the class that implements it, with the trait's media types,
    * name bindings and methods; a class with two paths is a deployment problem.
    */
  private def oneTrait(): Unit =
    val roots = registry.annotatedWith[Path].map(_.id).toSet
    println(s"annotated with @Path: ${Seq(d[one.NotesApi], d[one.Notes], d[one.Tags], d[one.Same], d[one.AbstractNotes]).map(c => s"${c.name} ${roots(c.id)}").mkString(", ")}")
    val app = RestApplication.builder.resources(d[one.Notes], d[one.Tags], d[one.Same]).providers(d[one.Stamp]).build()
    println(s"resource classes: ${app.model.resources.map(r => s"${r.descriptor.name} ${r.path.text}").mkString(", ")}")
    app.report.linesIterator.filter(l => l.contains("/one") || l.contains("bindings")).foreach(println)
    val f = new InMemoryFloor(app)
    send(f, get("/one/notes/7"))
    send(f, MemoryRequest.withBody("POST", "/one/notes", "hello", "Content-Type" -> "text/plain"))
    send(f, get("/one/tags"))
    send(f, get("/one/same"))
    val cases: Seq[(String, RestApplicationBuilder => RestApplicationBuilder)] = Seq(
      "two traits with two paths"          -> (_.resources(d[one.Both])),
      "an own path beside the trait's one" -> (_.resources(d[one.Own])),
      "an abstract class that implements the trait" -> (_.resources(d[one.AbstractNotes]))
    )
    for (label, configure) <- cases do
      println(s"# $label")
      val deployment = configure(RestApplication.builder).deploy()
      if deployment.problems.isEmpty then println("  FAIL no problem")
      for p <- deployment.problems do
        val where = (p.resource.map(r => s"class ${r.name}") ++ p.method.map(m => s"method ${m.name}")).mkString(", ")
        println(s"  ${p.message}${if where.isEmpty then "" else s" [$where]"}")
      if deployment.application.isDefined then println("  FAIL deployed")

  private def asyncDeployment(): Unit =
    val app = RestApplication.builder
      .resources(d[rs3.TxResource], d[rs3.ItemResource], d[rs3.RefResource], d[rs3.AsyncResource], d[rs3.WriteResource], d[rs3.StreamResource], d[rs3.MixResource])
      .providers(
        d[rs3.Begin], d[rs3.Admit], d[rs3.Flush], d[rs3.ItemLoader], d[rs3.ChangeBinder], d[rs3.PreparingBinder], d[rs3.RefReader],
        d[rs3.CountingReader], d[rs3.EndTx], d[rs3.Brace], d[rs3.Shout], d[rs3.MixBegin], d[rs3.MixCheck], d[rs3.TicketLoader],
        d[rs3.MixFlush], d[rs3.MixEnd]
      )
      .blocking(true)
      .build()
    print(app.report)
    app.warnings.foreach(w => println(s"warning: $w"))
    println("# an InputStream entity where nothing blocks")
    RestApplication.builder.resources(d[rs3.StreamResource]).blocking(false).build().report.linesIterator.filter(_.contains("body:")).foreach(println)
    val cases: Seq[(String, RestApplicationBuilder => RestApplicationBuilder)] = Seq(
      "a synchronous writer interceptor before one that waits, where nothing blocks" ->
        (_.resources(d[rs3.PlainResource]).providers(d[rs3.GlobalBrace], d[rs3.GlobalEnd])),
      "the same, bound by name" -> (_.resources(d[rs3.WriteResource]).providers(d[rs3.EndTx], d[rs3.Brace], d[rs3.Shout])),
      "a reader interceptor before a reader that waits, where nothing blocks" ->
        (_.resources(d[rs3.RefResource]).providers(d[rs3.RefReader], d[rs3.CountingReader])),
      "a bean's member that waits" -> (_.resources(d[rs3.WaitingBean]).providers(d[rs3.ItemLoader])),
      "a constructor's parameter that waits" -> (_.resources(d[rs3.WaitingConstructor]).providers(d[rs3.ItemLoader])),
      "@Suspended where it does not belong" -> (_.resources(d[rs3.BadSuspended]))
    )
    for (label, configure) <- cases do
      println(s"# $label")
      val deployment = configure(RestApplication.builder.blocking(false)).deploy()
      if deployment.problems.isEmpty then println("  FAIL no problem")
      for p <- deployment.problems do
        val where = (p.resource.map(r => s"class ${r.name}") ++ p.method.map(m => s"method ${m.name}")).mkString(", ")
        println(s"  ${p.message}${if where.isEmpty then "" else s" [$where]"}")
    println("# the first three where the platform blocks")
    for (label, configure) <- cases.take(3) do println(s"  ${configure(RestApplication.builder.blocking(true)).deploy().problems.size} problems")

  /** Two requests through five stages that wait, a request filter, a converter, the result, a response filter and a
    * writer interceptor, with a gate for each: opened in each of the 252 orders that keep each request's own (18.3).
    * Each request must wait at every gate until it opens, end right after its last, with the same response in every
    * order, and no member of one may see the other.
    */
  private def interleaving(): Unit =
    val app = RestApplication.builder
      .resources(d[rs3.MixResource])
      .providers(d[rs3.MixBegin], d[rs3.MixCheck], d[rs3.TicketLoader], d[rs3.MixFlush], d[rs3.MixEnd])
      .blocking(false)
      .build()
    val stages = Seq("filter", "converter", "result", "response", "writer")
    def orders(a: Int, b: Int): Seq[List[String]] =
      if a == 0 && b == 0 then Seq(Nil)
      else (if a > 0 then orders(a - 1, b).map("a" :: _) else Nil) ++ (if b > 0 then orders(a, b - 1).map("b" :: _) else Nil)
    val all       = orders(5, 5)
    var first     = Map.empty[String, String]
    var same      = 0
    var early     = 0
    var unended   = 0
    var turns     = Set.empty[Int]
    var wrongSeen = 0
    for order <- all do
      rs3.Gates.reset()
      rs3.Seen.wrong.clear()
      val f         = new InMemoryFloor(app, canBlock = false)
      val exchanges = Map("a" -> f.start(get("/rs3/mix/a", "X-Who" -> "a")), "b" -> f.start(get("/rs3/mix/b", "X-Who" -> "b")))
      f.runQueued()
      var next = Map("a" -> 0, "b" -> 0)
      for who <- order do
        if exchanges(who).result.isDefined then early += 1
        val at = next(who)
        next = next.updated(who, at + 1)
        rs3.Gates.open(s"$who ${stages(at)}")
        f.runQueued()
        if at == stages.size - 1 && exchanges(who).result.isEmpty then unended += 1
      val shown = exchanges.map((who, e) => who -> e.result.fold("waiting")(show))
      if first.isEmpty then first = shown
      if shown == first then same += 1
      turns ++= exchanges.values.map(_.turns)
      wrongSeen += rs3.Seen.wrong.size
      reports(f)
    println(s"${all.size} orders of 2 requests through ${stages.size} stages that wait")
    for (who, r) <- first.toSeq.sorted do println(s"  $who -> $r")
    println(s"  the same responses in $same of ${all.size} orders")
    println(s"  answered before their last gate: $early; still waiting after it: $unended")
    println(s"  members that saw the other request: $wrongSeen")
    println(s"  turns per request: ${turns.toSeq.sorted.mkString(", ")}")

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
