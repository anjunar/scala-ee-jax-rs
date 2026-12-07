package com.anjunar.scalaee.rs.rs0.exp7

import scala.util.control.NonFatal

import com.anjunar.scalaee.json.Json
import com.anjunar.scalaee.json.mapper.JsonMapper
import com.anjunar.scalaee.json.mapper.spi.AccessControl
import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.rs.rs0.server.*

/** RS0 experiment 7 (ARCHITECTURE.md 18.1): the mapper's glue. `@UseView`, a prepared change bound from a path id and
  * the body with a loader, problems as a response, against the mapper as built (Q-RS3). One section per scenario; the
  * logs are compared with golden files on HotSpot, in a native image, and on Node.js linked to JavaScript and to
  * WebAssembly.
  */
object Main:
  def main(args: Array[String]): Unit =
    Scenarios.all.foreach { (name, body) =>
      println(s"=== $name")
      try body()
      catch case NonFatal(t) => println(s"FAIL ${t.getClass.getSimpleName}: ${t.getMessage}")
    }

object Scenarios:
  private val registry = Reflection.registry

  private val mapper = JsonMapper.builder
    .access(AccessControl.permitAll)
    .resolver(new StoreResolver)
    .identity[BlogPost](_.id)
    .identity[User](_.id)
    .build()

  private val json = Seq("Content-Type" -> "application/json")

  private def deployed(classes: ClassDescriptor[?] => Boolean): RestApplication =
    Store.reset()
    Events.take()
    ProblemAnswers.bareArray = false
    new RestApplication(registry, mapper, new MapperGlue(mapper, new StoreLoader, Seq(new LoggedPreparation)), classes)

  private def application(): RestApplication = deployed(_.name != "BrokenViews")

  private def esc(s: String): String = s.flatMap(c => if c >= 32 && c < 127 then c.toString else "<" + Integer.toHexString(c.toInt) + ">")

  private def call(app: RestApplication, method: String, uri: String, headers: Seq[(String, String)] = Nil, body: String = ""): RsResponse =
    val response = app.call(new RsRequest(method, uri, headers, body))
    println(s"$method $uri${headers.map((n, v) => s" [$n: $v]").mkString}${if body.isEmpty then "" else " " + body}")
    println(s"  -> ${esc(response.show)}")
    val events = Events.take()
    if events.nonEmpty then println(s"  events: ${events.mkString("; ")}")
    response

  private def none(problems: Seq[String]): String = if problems.isEmpty then "none" else problems.mkString("; ")

  val all: Seq[(String, () => Unit)] = Seq(
    "7-deployment" -> deployment,
    "7-views"      -> views,
    "7-change"     -> change,
    "7-create"     -> create,
    "7-stale"      -> stale,
    "7-problems"   -> problems
  )

  /** What the module supplies, per parameter; what it finds wrong at deployment. */
  private def deployment(): Unit =
    val app = application()
    for m <- app.model.methods do
      println(m.show)
      m.parameters.indices.foreach(i => println(s"  ${m.parameters(i).show}: ${app.supplierOf(m, i)}"))
    println(s"model problems: ${none(app.model.problems)}")
    println(s"deployment problems: ${none(app.deploymentProblems)}")
    println("BrokenViews, deployed alone:")
    val broken = deployed(_.name == "BrokenViews")
    broken.model.methods.foreach(m => println(m.show))
    println(s"model problems: ${none(broken.model.problems)}")
    broken.deploymentProblems.foreach(p => println(s"deployment problem: $p"))
    // What the mapper writes when a view of another class is used anyway.
    call(broken, "GET", "/broken/other-root")

  /** The writer with the method's view; a converter over the loader; a view on a collection's elements. */
  private def views(): Unit =
    val app = application()
    call(app, "GET", "/posts/1")
    call(app, "GET", "/posts/1/summary")
    call(app, "GET", "/posts")
    call(app, "GET", "/posts/9")

  /** A prepared change bound from the path's id and the body, checked and applied by the resource method. */
  private def change(): Unit =
    val app = application()
    call(app, "PUT", "/posts/1", json, """{"id":"1","title":"First, changed","tags":["scala"],"author":{"id":"u2"},"version":1,"likes":3}""")
    call(app, "PUT", "/posts/1", json, """{"title":"Stale","version":1}""")
    call(app, "PUT", "/posts/1", json, """{"title":"Without a version"}""")
    call(app, "PUT", "/posts/1", json, """{"id":"2","title":"Another post"}""")
    call(app, "PUT", "/posts/9", json, """{"title":"Nobody's"}""")
    call(app, "GET", "/posts/1")

  /** A prepared change of a new object, and a plain entity through the body reader. */
  private def create(): Unit =
    val app = application()
    call(app, "POST", "/posts", json, """{"title":"Fourth","text":"New","tags":["new"],"author":{"id":"u2"},"version":9}""")
    call(app, "GET", "/posts/4")
    call(app, "POST", "/posts", json, """{"title":"Fifth","author":{"id":"u9"}}""")
    call(app, "POST", "/posts/preview", json, """{"title":"Draft","tags":["x"],"version":3}""")
    call(app, "POST", "/posts/preview", json, """{"title":7}""")

  /** A planned property changed between phase 1 and phase 2. */
  private def stale(): Unit =
    val app = application()
    call(app, "PUT", "/posts/2/raced", json, """{"title":"Mine"}""")
    call(app, "GET", "/posts/2")

  /** The same failures in both forms, each read as the application's frontend reads it. */
  private def problems(): Unit =
    val app = application()
    for body <- Seq("""{"title":5,"tags":["a",null],"text":"ok"}""", """{"title":""", """[1,2]""") do
      for bare <- Seq(false, true) do
        ProblemAnswers.bareArray = bare
        val response = call(app, "POST", "/posts", json, body)
        println(s"  the frontend reads: ${FrontendReading.read(response.status, response.body)}")
    ProblemAnswers.bareArray = false

/** How the application's frontend reads a failure today, transcribed from anjunar-stack's `HttpJson.readProblem` and
  * `readFieldErrors` (platform/frontend) and from scalajs-ui's `JsonDeserializer` and `JsonValueCodec`, which read each
  * entry into `HttpFieldError(message: String, path: Seq[String])`: not their code. Only the shapes this experiment
  * sends are transcribed. A body that is no object has no title, detail, type or errors. An entry is kept if it is an
  * object whose message is a non-empty string and whose path is absent or an array of strings: a number in it makes the
  * string decoder throw, and `readFieldErrors` drops the entry. Other members are ignored.
  */
object FrontendReading:
  def read(status: Int, body: String): String =
    val payload = try Some(Json.parse(body)) catch case NonFatal(_) => None
    val obj     = payload.collect { case o: Json.Obj => o }
    def text(name: String): String = obj.flatMap(_.get(name)).collect { case Json.Str(s) => s }.getOrElse("")
    val entries = obj.flatMap(_.get("errors")).collect { case Json.Arr(items) => items }.getOrElse(Vector.empty)
    val kept    = entries.flatMap(entry)
    val message = kept.headOption.map(_._1).orElse(Some(text("detail")).filter(_.nonEmpty)).orElse(Some(text("title")).filter(_.nonEmpty))
      .getOrElse(s"Service answered $status")
    val problemType = Some(text("type")).filter(_.nonEmpty).getOrElse("about:blank")
    val fields      = if kept.isEmpty then "no field errors" else kept.map(_._2.mkString("/", "/", "")).mkString("field errors at ", ", ", "")
    val dropped     = entries.size - kept.size
    s"type $problemType, message \"$message\", $fields${if dropped > 0 then s", $dropped dropped" else ""}"

  private def entry(j: Json): Option[(String, Vector[String])] = j match
    case o: Json.Obj =>
      val message = o.get("message") match
        case None              => Some("")
        case Some(Json.Str(s)) => Some(s)
        case Some(_)           => None
      val path = o.get("path") match
        case None                  => Some(Vector.empty)
        case Some(Json.Arr(items)) => if items.forall(_.isInstanceOf[Json.Str]) then Some(items.collect { case Json.Str(s) => s }) else None
        case Some(_)               => None
      for m <- message if m.nonEmpty; p <- path yield (m, p)
    case _ => None
