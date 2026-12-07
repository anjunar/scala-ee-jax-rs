package com.anjunar.scalaee.rs.rs0.exp5

import com.anjunar.scalaee.json.Json
import com.anjunar.scalaee.rs.rs0.matching.*

// RS0, experiment 5 (ARCHITECTURE.md 18.1): the corpus that exp5/gen.mjs writes, through both matchers of rs0's
// matching module.
//   check (the default)  per scenario its deployment problems, warnings and shadowed templates, and one line per request with the reference's answer; a
//                        request the tree answers otherwise is a FAIL line. exp5Check compares the log with exp5/golden/
//                        on HotSpot and on Node.js; exp5/compare.mjs compares it with RESTEasy's.
//   bench                B-RS3: the time of a match among the application's 486 resource methods against one among 5.

final case class Scenario(name: String, source: String, classes: Vector[ClassSpec], requests: Vector[(String, Request)])

object Corpus:
  def read(text: String): Vector[Scenario] = obj(Json.parse(text))("scenarios") match
    case a: Json.Arr => a.elements.map(scenario)
    case other       => sys.error("scenarios is not an array")

  private def obj(j: Json): Json.Obj = j match
    case o: Json.Obj => o
    case other       => sys.error(s"not an object: $other")
  private def str(j: Json): String = j match
    case Json.Str(s) => s
    case other       => sys.error(s"not a string: $other")
  private def opt(j: Json): Option[String] = j match
    case Json.Null   => None
    case Json.Str(s) => Some(s)
    case other       => sys.error(s"not a string or null: $other")
  private def strs(j: Json): Vector[String] = j match
    case a: Json.Arr => a.elements.map(str)
    case other       => sys.error(s"not an array: $other")
  private def arr(j: Json): Vector[Json] = j match
    case a: Json.Arr => a.elements
    case other       => sys.error(s"not an array: $other")

  private def scenario(j: Json): Scenario =
    val o = obj(j)
    val classes = arr(o("classes")).map { c =>
      val co = obj(c)
      val methods = arr(co("methods")).map { m =>
        val mo = obj(m)
        MethodSpec(str(mo("id")), opt(mo("http")), opt(mo("path")), strs(mo("produces")), strs(mo("consumes")), opt(mo("target")))
      }
      ClassSpec(str(co("id")), opt(co("path")), strs(co("produces")), strs(co("consumes")), methods)
    }
    val requests = arr(o("requests")).map { r =>
      val ro = obj(r)
      str(ro("label")) -> Request(str(ro("method")), str(ro("path")), str(ro("accept")), str(ro("contentType")))
    }
    Scenario(str(o("name")), str(o("source")), classes, requests)

object Main:
  def main(args: Array[String]): Unit =
    val arguments = Platform.arguments(args)
    val mode      = arguments.headOption.getOrElse("check")
    val file      = arguments.lift(1).orElse(Platform.find(Seq("exp5/corpus/corpus.json", "rs0/exp5/corpus/corpus.json", "../exp5/corpus/corpus.json")))
      .getOrElse(sys.error("exp5: the corpus exp5/corpus/corpus.json is not found; run node exp5/gen.mjs in rs0/"))
    val scenarios = Corpus.read(Platform.readFile(file))
    mode match
      case "check" => check(scenarios)
      case "bench" => bench(scenarios)
      case other   => sys.error(s"exp5: unknown mode $other")

  def check(scenarios: Vector[Scenario]): Unit =
    for s <- scenarios do
      println(s"=== exp5-${s.name}")
      println(s"# ${s.source}")
      val model     = new Model(s.classes)
      model.problems.foreach(p => println(s"deployment: $p"))
      model.warnings.foreach(w => println(s"deployment: $w"))
      model.shadows.foreach(w => println(s"deployment: $w"))
      val reference = new Reference(model)
      val tree      = new Tree(model)
      var same      = 0
      for (label, r) <- s.requests do
        val a = reference(r)
        val b = tree(r)
        println(s"$label -> ${a.show}")
        if a.show == b.show then same += 1 else println(s"FAIL the tree answers $label -> ${b.show}")
      println(s"the tree answers as the reference: $same of ${s.requests.size}")

  /** B-RS3. The 5 are a class of the application with five methods; their requests are those the 5 answer with 200. */
  def bench(scenarios: Vector[Scenario]): Unit =
    val app      = scenarios.find(_.name == "app").getOrElse(sys.error("no scenario app"))
    val five     = app.classes.find(c => c.methods.size == 5 && c.methods.forall(_.http.isDefined)).getOrElse(sys.error("no class with five methods"))
    val model5   = new Model(Seq(five))
    val model500 = new Model(app.classes)
    val own      = app.requests.map(_._2).filter(r => new Reference(model5)(r).status == 200)
    val all      = app.requests.map(_._2).take(app.classes.map(_.methods.size).sum)
    val sink     = Array(0L)

    def run(m: Matcher, reqs: Vector[Request], millis: Long): Double =
      // Rounds of the whole list until the time is up; nanoseconds per match.
      val deadline = System.nanoTime() + millis * 1000000L
      var n        = 0L
      val t0       = System.nanoTime()
      while System.nanoTime() < deadline do
        var i = 0
        while i < reqs.size do
          sink(0) += m(reqs(i)).status
          i += 1
        n += reqs.size
      (System.nanoTime() - t0).toDouble / n

    def median(xs: Seq[Double]): Double = xs.sorted.apply(xs.size / 2)

    // Every case is warmed up before any is measured; then 9 rounds measure each case in turn, so that a drift of the
    // machine or the compiler falls on all cases alike. A ratio is the median of the rounds' ratios.
    val cases = Vector(
      (new Tree(model5), own), (new Tree(model500), own), (new Reference(model5), own), (new Reference(model500), own),
      (new Tree(model500), all), (new Reference(model500), all))
    cases.foreach((m, reqs) => run(m, reqs, 1000))
    val rounds = Vector.fill(9)(cases.map((m, reqs) => run(m, reqs, 300)))
    def at(i: Int): Double              = median(rounds.map(_(i)))
    def ratio(over: Int, of: Int): Double = median(rounds.map(r => r(over) / r(of)))
    def f(x: Double): String = math.round(x).toString
    def g(x: Double): String =
      val r = math.round(x * 100)
      s"${r / 100}.${if r % 100 < 10 then "0" else ""}${r % 100}"
    val (lo, hi) = (rounds.map(r => r(1) / r(0)).min, rounds.map(r => r(1) / r(0)).max)
    println(s"B-RS3 on ${Platform.name}: ${five.id} (${five.methods.size} methods, ${own.size} requests) against the application (${model500.classes.map(_.methods.size).sum} methods)")
    println(s"  tree       ${f(at(0))} ns with 5 methods, ${f(at(1))} ns with 486: ratio ${g(ratio(1, 0))} (rounds ${g(lo)} to ${g(hi)}; budget 1.5)")
    println(s"  reference  ${f(at(2))} ns with 5 methods, ${f(at(3))} ns with 486: ratio ${g(ratio(3, 2))}")
    println(s"  the application's ${all.size} requests, one per method, among 486: tree ${f(at(4))} ns, reference ${f(at(5))} ns per match")
    println(s"  (checksum ${sink(0)})")
