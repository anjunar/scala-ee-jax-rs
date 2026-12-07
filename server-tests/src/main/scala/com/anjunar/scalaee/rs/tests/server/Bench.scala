package com.anjunar.scalaee.rs.tests.server

import com.anjunar.scalaee.reflection.{ClassRegistry, Reflection}
import com.anjunar.scalaee.rs.Path
import com.anjunar.scalaee.rs.runtime.RestApplication
import com.anjunar.scalaee.rs.runtime.internal.{MatchRequest, Routes, Tree}

// The budgets RS1 measures (docs/ARCHITECTURE.md 15.2), as RS0 measured them with its prototypes:
//   bench matching           B-RS3: a match among the application's 486 resource methods against one among 5
//                            (experiment 5's bench, on the runtime's tree).
//   bench <phase> <n>        B-RS5: one phase once at the start of the process (cold), then n times more (warm, the
//                            median), in whole microseconds; server-tests/bench.mjs starts a process per measurement.
//                            Phases: registry (Reflection's registry at its first access and the query for @Path, as
//                            RS0's), deployment (RestApplication.builder over the application's 117 classes, deploy():
//                            the model with its checks, the plans, matching's checks and tree, the report).
//   bench rs4, rs4-mixed     B-RS4 (RS3): the synchronous path, on this runtime and RS2's, and with and without the
//                            counterparts that wait in the application (BenchRs4, BenchRs4Mixed; bench-rs4.ps1).
object Bench:
  def run(args: Seq[String]): Unit = args match
    case Seq("matching")         => matching()
    case Seq("rs4", rest*)       => brs4.BenchRs4.run(rest)
    case Seq("rs4-mixed", rest*) => brs4.BenchRs4Mixed.run(rest)
    case Seq(phase, n)           => timed(phase, n.toInt)
    case other                   => sys.error(s"bench: matching | rs4 [rounds] [ms] | rs4-mixed [rounds] [ms] | registry <n> | deployment <n>, not ${other.mkString(" ")}")

  private val appPackage = "com.anjunar.scalaee.rs.tests.server.app"

  private def appClasses(registry: ClassRegistry) = registry.annotatedWith[Path].filter(_.packageName == appPackage)

  private def micros(from: Long): Long = (Host.nanoTime() - from) / 1000

  private def median(xs: Seq[Long]): Long =
    val s = xs.sorted
    if s.size % 2 == 1 then s(s.size / 2) else (s(s.size / 2 - 1) + s(s.size / 2)) / 2

  private def timed(name: String, n: Int): Unit =
    val phase: (() => Any, Any => Any) = name match
      case "registry"   => (() => (), (_: Any) => appClasses(Reflection.registry).size)
      case "deployment" =>
        (() => Reflection.registry, (r: Any) => {
          val registry = r.asInstanceOf[ClassRegistry]
          val d        = RestApplication.builder(registry).resources(appClasses(registry)*).deploy()
          if !d.isValid then sys.error(d.problems.mkString("; "))
          d
        })
      case other => throw new IllegalArgumentException(s"no phase $other")
    val (setup, body) = phase
    val input = setup()
    val t0    = Host.nanoTime()
    val first = body(input)
    val cold  = micros(t0)
    var sink  = first.hashCode
    val warm = (1 to n).map { _ =>
      val t      = Host.nanoTime()
      val result = body(input)
      val took   = micros(t)
      sink ^= result.hashCode
      took
    }
    println(s"phase=$name cold_us=$cold warm_us=${if n == 0 then "-" else median(warm).toString} n=$n sink=${sink & 1}")

  /** B-RS3, as experiment 5 measured it: the 5 are a class of the application with five methods, their requests those
    * the 5 answer with 200; every case is warmed up, then 9 rounds measure each case in turn, and a ratio is the median
    * of the rounds' ratios.
    */
  private def matching(): Unit =
    val app      = Corpus.load().find(_.name == "app").getOrElse(sys.error("no scenario app"))
    val five     = app.classes.find(c => c.methods.size == 5 && c.methods.forall(_.http.isDefined)).getOrElse(sys.error("no class with five methods"))
    val tree5    = new Tree(new Routes(Seq(five)))
    val tree500  = new Tree(new Routes(app.classes))
    val own      = app.requests.map(_._2).filter(r => tree5(r).status == 200)
    val all      = app.requests.map(_._2).take(app.classes.map(_.methods.size).sum)
    val sink     = Array(0L)

    def run(t: Tree, reqs: Vector[MatchRequest], millis: Long): Double =
      val deadline = Host.nanoTime() + millis * 1000000L
      var n        = 0L
      val t0       = Host.nanoTime()
      while Host.nanoTime() < deadline do
        var i = 0
        while i < reqs.size do
          sink(0) += t(reqs(i)).status
          i += 1
        n += reqs.size
      (Host.nanoTime() - t0).toDouble / n

    val cases = Vector((tree5, own), (tree500, own), (tree500, all))
    cases.foreach((t, reqs) => run(t, reqs, 1000))
    val rounds = Vector.fill(9)(cases.map((t, reqs) => run(t, reqs, 300)))
    def at(i: Int): Double = { val xs = rounds.map(_(i)).sorted; xs(xs.size / 2) }
    val ratios             = rounds.map(r => r(1) / r(0)).sorted
    def f(x: Double): String = math.round(x).toString
    def g(x: Double): String =
      val r = math.round(x * 100)
      s"${r / 100}.${if r % 100 < 10 then "0" else ""}${r % 100}"
    println(s"B-RS3 on ${Host.name}: ${five.id} (${five.methods.size} methods, ${own.size} requests) against the application (${app.classes.map(_.methods.size).sum} methods)")
    println(s"  tree  ${f(at(0))} ns with 5 methods, ${f(at(1))} ns with 486: ratio ${g(ratios(ratios.size / 2))} (rounds ${g(ratios.head)} to ${g(ratios.last)}; budget 1.5)")
    println(s"  the application's ${all.size} requests, one per method, among 486: ${f(at(2))} ns per match")
    println(s"  (checksum ${sink(0)})")
