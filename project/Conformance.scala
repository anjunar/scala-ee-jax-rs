// Copied from Scala EE Servlet's s0/project/Conformance.scala (itself the JSON mapper's and Scala EE Property's) for
// RS0: one program, its log per scenario compared with golden files on the JVM, on Node.js (JavaScript and WebAssembly)
// and as a native image built with --exact-reachability-metadata and no metadata file. RS0's additions: further hosts
// run by a command of their own (a headless browser), a process that runs beside the programs (the small server of
// experiment 8), and options of the image build that an experiment has to name.
import java.nio.charset.StandardCharsets.UTF_8

import scala.collection.mutable
import scala.sys.process.*

import sbt.*
import sbt.util.Logger

/** The conformance check of 22.2: the conformance program prints one section per scenario (`=== <name>` followed by
  * its event log); every platform's section is compared with the golden file `tests/golden/<name>.log`, or with
  * `tests/golden/<name>.<platform>.log` where the scenario's behaviour is platform-dependent by design (the [U] rows of
  * 6.2). `SCALA_EE_UPDATE_GOLDEN=1` writes missing golden files instead of failing (the first run; the files are then
  * reviewed by hand).
  */
object Conformance {

  private def exec(label: String, command: Seq[String], out: File, log: Logger): Seq[String] = {
    val stdout = new StringBuilder
    val stderr = new StringBuilder
    val t0     = System.nanoTime()
    val code   = Process(command).!(ProcessLogger(l => stdout ++= l ++= "\n", l => stderr ++= l ++= "\n"))
    val ms     = (System.nanoTime() - t0) / 1000000
    IO.write(out / s"$label.log", stdout.toString, UTF_8)
    IO.write(out / s"$label-stderr.txt", stderr.toString, UTF_8)
    log.info(s"[conformance] $label: exit $code, ${stdout.count(_ == '\n')} lines, $ms ms")
    if (code != 0) sys.error(s"conformance: $label exited with $code; see ${out / s"$label-stderr.txt"}")
    stdout.toString.linesIterator.toVector
  }

  /** Splits a log into its scenarios, in order. */
  private def sections(lines: Seq[String]): Seq[(String, Seq[String])] = {
    val out     = mutable.ArrayBuffer.empty[(String, Seq[String])]
    var name    = ""
    val current = mutable.ArrayBuffer.empty[String]
    for (l <- lines) {
      if (l.startsWith("=== ")) {
        if (name.nonEmpty) out += name -> current.toVector
        name = l.drop(4).trim
        current.clear()
      } else if (name.nonEmpty) current += l
    }
    if (name.nonEmpty) out += name -> current.toVector
    out.toVector
  }

  /** The golden keys of a platform, most specific first. S0's addition: WebAssembly has its own key where its behaviour
    * differs from JavaScript's by design (JSPI, experiment 5), and shares `.js` otherwise.
    */
  private def platformKeys(label: String): Seq[String] =
    if (label == "js-wasm") Seq("wasm", "js") else if (label.startsWith("js")) Seq("js") else Seq(label)

  private val platformSuffixes = Seq(".jvm", ".js", ".wasm", ".native-image", ".scala-native", ".browser")

  /** Compares one platform's log with the golden files; returns the summary lines and the number of differences. */
  private def compare(label: String, lines: Seq[String], golden: File, update: Boolean): (Seq[String], Int) = {
    val secs     = sections(lines)
    val summary  = mutable.ArrayBuffer.empty[String]
    var failures = 0
    val actualCounts = secs.groupMapReduce(_._1)(_ => 1)(_ + _)
    val expectedNames = (golden * "*.log").get().iterator.filter(_.isFile).map { file =>
      val stem = file.getName.stripSuffix(".log")
      platformSuffixes.find(stem.endsWith).fold(stem)(stem.stripSuffix)
    }.toSet
    if (secs.isEmpty) {
      failures += 1
      summary += s"$label: no scenarios printed"
    }
    for (name <- (expectedNames -- actualCounts.keySet).toVector.sorted) {
      failures += 1
      summary += s"$label: $name: missing scenario"
    }
    for (name <- actualCounts.keysIterator.filter(actualCounts(_) > 1).toVector.sorted) {
      failures += 1
      summary += s"$label: $name: printed ${actualCounts(name)} times"
    }
    val fails    = lines.count(_.contains("FAIL"))
    if (fails > 0) {
      failures += fails
      summary += s"$label: $fails lines contain FAIL (an expectation of the scenario was not met)"
    }
    for ((name, body) <- secs) {
      val keys     = platformKeys(label)
      val specific = keys.map(k => golden / s"$name.$k.log").find(_.exists).getOrElse(golden / s"$name.${keys.last}.log")
      val common   = golden / s"$name.log"
      val perPlatform = body.headOption.contains("[per-platform]")
      val file     = if (perPlatform) specific else common
      val ownFile  = golden / s"$name.${keys.head}.log"
      if (!file.exists) {
        if (update) {
          IO.write(file, body.mkString("", "\n", "\n"), UTF_8)
          summary += s"$label: $name: golden file written (${file.getName})"
        } else {
          failures += 1
          summary += s"$label: $name: no golden file ${file.getName}"
        }
      } else {
        val expected = IO.readLines(file, UTF_8)
        if (expected != body && update && perPlatform && !ownFile.exists) {
          IO.write(ownFile, body.mkString("", "\n", "\n"), UTF_8)
          summary += s"$label: $name: differs from ${file.getName}; golden file written (${ownFile.getName})"
        } else if (expected != body) {
          failures += 1
          summary += s"$label: $name: differs from ${file.getName}"
          val n = math.max(expected.size, body.size)
          (0 until n).filter(i => expected.lift(i) != body.lift(i)).take(10).foreach { i =>
            summary += s"    line ${i + 1}: golden ${expected.lift(i).getOrElse("<none>")} | $label ${body.lift(i).getOrElse("<none>")}"
          }
        }
      }
    }
    val scenarios = secs.size
    val perPlatformCount = secs.count(_._2.headOption.contains("[per-platform]"))
    summary.prepend(s"$label: $scenarios scenarios ($perPlatformCount with per-platform golden files), ${lines.size} lines, ${if (failures == 0) "identical to the golden files" else s"$failures differences"}")
    (summary.toVector, failures)
  }

  /** The first line a tool prints about its version, on stdout or stderr (`java -version` uses stderr). */
  private def tool(command: Seq[String]): String = {
    val out = new StringBuilder
    try {
      Process(command).!(ProcessLogger(l => out ++= l ++= "\n", l => out ++= l ++= "\n"))
      out.toString.linesIterator.toVector.headOption.getOrElse("?").trim
    } catch { case _: Throwable => "?" }
  }

  def run(jvmClasspath: Seq[File], mainClass: String, js: Seq[(String, File)], nativeImage: Boolean, golden: File, out: File, log: Logger,
          title: String = "RS0 conformance check", extra: Seq[(String, Seq[String])] = Nil, beside: Option[(Seq[String], Seq[Int])] = None,
          imageOptions: Seq[String] = Nil): Unit = {
    IO.createDirectory(out)
    val besideProcess = beside.map { case (command, ports) =>
      val errors = new StringBuilder
      val p = Process(command).run(ProcessLogger(_ => (), l => errors ++= l ++= "\n"))
      val deadline = System.nanoTime() + 15000000000L
      def open(port: Int): Boolean = try { new java.net.Socket("127.0.0.1", port).close(); true } catch { case _: java.io.IOException => false }
      while (!ports.forall(open) && System.nanoTime() < deadline && p.isAlive()) Thread.sleep(100)
      if (!ports.forall(open)) { p.destroy(); sys.error(s"conformance: the process beside the programs did not open its ports ${ports.mkString(", ")}: $errors") }
      p
    }
    try runAll(jvmClasspath, mainClass, js, nativeImage, golden, out, log, title, extra, imageOptions)
    finally besideProcess.foreach(_.destroy())
  }

  /** Builds `mainClass` as a native image with `--exact-reachability-metadata` and no metadata file, in `out`; returns
    * the executable. RS5's addition, for servletCheck, whose server a probe starts rather than this object.
    */
  def nativeImage(jvmClasspath: Seq[File], mainClass: String, out: File, log: Logger, imageOptions: Seq[String] = Nil): File = {
    IO.createDirectory(out)
    val cp     = jvmClasspath.map(_.getAbsolutePath).mkString(java.io.File.pathSeparator)
    val ni     = file(sys.props("java.home")) / "bin" / (if (scala.util.Properties.isWin) "native-image.cmd" else "native-image")
    val exe    = out / "conformance-image"
    val niArgs = out / "native-image.args"
    IO.write(niArgs, (Seq("--exact-reachability-metadata", "--no-fallback") ++ imageOptions ++ Seq("-cp", cp, mainClass, "-o", exe.getAbsolutePath))
      .map(a => "\"" + a.replace("\\", "\\\\") + "\"").mkString("\n"))
    val t0 = System.nanoTime()
    val buildOut = new StringBuilder
    val code = Process(Seq(ni.getAbsolutePath, "@" + niArgs.getAbsolutePath), out).!(ProcessLogger(l => buildOut ++= l ++= "\n", l => buildOut ++= l ++= "\n"))
    IO.write(out / "native-image-build.txt", buildOut.toString, UTF_8)
    log.info(s"[conformance] native-image build: exit $code, ${(System.nanoTime() - t0) / 1000000} ms")
    if (code != 0) sys.error(s"conformance: native-image failed; see ${out / "native-image-build.txt"}")
    if (scala.util.Properties.isWin) file(exe.getAbsolutePath + ".exe") else exe
  }

  private def runAll(jvmClasspath: Seq[File], mainClass: String, js: Seq[(String, File)], nativeImage: Boolean, golden: File, out: File, log: Logger,
                     title: String, extra: Seq[(String, Seq[String])], imageOptions: Seq[String]): Unit = {
    val update  = sys.env.get("SCALA_EE_UPDATE_GOLDEN").exists(_.nonEmpty)
    val javaExe = file(sys.props("java.home")) / "bin" / "java"
    val cp      = jvmClasspath.map(_.getAbsolutePath).mkString(java.io.File.pathSeparator)
    val argFile = out / "jvm.args"
    IO.write(argFile, Seq("-cp", cp, mainClass).map(a => "\"" + a.replace("\\", "\\\\") + "\"").mkString("\n"))
    val runs = mutable.ArrayBuffer.empty[(String, Seq[String])]
    runs += "jvm" -> exec("jvm", Seq(javaExe.getAbsolutePath, "@" + argFile.getAbsolutePath), out, log)
    for ((label, main) <- js) runs += label -> exec(label, Seq("node", main.getAbsolutePath), out, log)
    if (nativeImage) {
      val binary = this.nativeImage(jvmClasspath, mainClass, out, log, imageOptions)
      runs += "native-image" -> exec("native-image", Seq(binary.getAbsolutePath), out, log)
    }
    for ((label, command) <- extra) runs += label -> exec(label, command, out, log)
    val summary  = mutable.ArrayBuffer.empty[String]
    summary += title
    val niVersion = if (nativeImage) s"; native-image: ${tool(Seq((file(sys.props("java.home")) / "bin" / (if (scala.util.Properties.isWin) "native-image.cmd" else "native-image")).getAbsolutePath, "--version"))}" else ""
    summary += s"java: ${tool(Seq(javaExe.getAbsolutePath, "-version")).replace("\"", "")}; node: ${tool(Seq("node", "--version"))}$niVersion"
    var failures = 0
    for ((label, lines) <- runs) {
      val (s, f) = compare(label, lines, golden, update)
      summary ++= s
      failures += f
    }
    val (jvmLabel, jvmLines) = runs.head
    val identical = runs.tail.collect { case (l, lines) if lines == jvmLines => l }
    summary += s"raw output identical to the JVM's: ${if (identical.isEmpty) "none" else identical.mkString(", ")} (the [per-platform] scenarios differ by design)"
    summary += (if (failures == 0) "result: PASS" else s"result: FAIL ($failures differences)")
    IO.write(out / "summary.txt", summary.mkString("", "\n", "\n"), UTF_8)
    summary.foreach(l => log.info("[conformance] " + l))
    if (failures > 0) sys.error(s"conformance check failed; see ${out / "summary.txt"}")
  }

  /** RS5's replay (RS4's leftover): a conformance log printed with another floor, compared section by section with the
    * golden files the floor's own run is compared with. Returns the differences, one block per section that differs:
    * `=== name`, then the floor's lines that the replay lacks (`- `) and the replay's that the floor lacks (`+ `), in
    * order of a longest common subsequence. A section without a golden file is reported as such.
    */
  def replayDifferences(lines: Seq[String], floorGolden: File): Seq[String] = {
    val out = mutable.ArrayBuffer.empty[String]
    for ((name, body) <- sections(lines)) {
      val file = floorGolden / s"$name.log"
      if (!file.exists) out ++= Seq(s"=== $name", "  no golden file of the floor")
      else {
        val expected = IO.readLines(file, UTF_8).toVector
        val actual   = body.toVector
        if (expected != actual) {
          out += s"=== $name"
          out ++= lineDiff(expected, actual)
        }
      }
    }
    out.toVector
  }

  /** `- ` and `+ ` lines between two short texts, from a longest common subsequence. */
  private def lineDiff(a: Vector[String], b: Vector[String]): Seq[String] = {
    val n = a.size
    val m = b.size
    val lcs = Array.ofDim[Int](n + 1, m + 1)
    for (i <- n - 1 to 0 by -1; j <- m - 1 to 0 by -1)
      lcs(i)(j) = if (a(i) == b(j)) lcs(i + 1)(j + 1) + 1 else math.max(lcs(i + 1)(j), lcs(i)(j + 1))
    val out = mutable.ArrayBuffer.empty[String]
    var i = 0
    var j = 0
    while (i < n || j < m) {
      if (i < n && j < m && a(i) == b(j)) { i += 1; j += 1 }
      else if (j < m && (i == n || lcs(i)(j + 1) >= lcs(i + 1)(j))) { out += "+ " + b(j); j += 1 }
      else { out += "- " + a(i); i += 1 }
    }
    out.toVector
  }

  /** S0's addition: a program that exists only for Node.js (JavaScript and WebAssembly), compared with golden files. */
  /** Experiment 4, part two: a sibling's own program, linked here to JavaScript and to WebAssembly, run with Node; the
    * lines that match `keep` are compared with `expected` (the sibling's own expected output) or, without one, with each
    * other. Returns the summary lines; fails the task on a difference.
    */
  def runSibling(name: String, programs: Seq[(String, File)], keep: String => Boolean, expected: Option[File], out: File, log: Logger): Seq[String] = {
    IO.createDirectory(out)
    val runs    = programs.map { case (label, main) => label -> exec(s"$name-$label", Seq("node", main.getAbsolutePath), out, log).filter(keep) }
    val summary = mutable.ArrayBuffer.empty[String]
    val reference: Seq[String] = expected.map(f => IO.readLines(f, UTF_8)).getOrElse(runs.head._2)
    val against = expected.fold(s"${runs.head._1}'s lines")(f => f.getName)
    var failures = 0
    for ((label, lines) <- runs) {
      IO.write(out / s"$name-$label-lines.txt", lines.mkString("", "\n", "\n"), UTF_8)
      if (lines == reference) summary += s"$name on $label: ${lines.size} lines, identical to $against"
      else {
        failures += 1
        summary += s"$name on $label: ${lines.size} lines, differs from $against"
        val n = math.max(reference.size, lines.size)
        (0 until n).filter(i => reference.lift(i) != lines.lift(i)).take(10).foreach { i =>
          summary += s"    line ${i + 1}: expected ${reference.lift(i).getOrElse("<none>")} | $label ${lines.lift(i).getOrElse("<none>")}"
        }
      }
    }
    summary.foreach(l => log.info(s"[conformance] $l"))
    if (failures > 0) sys.error(s"$name: $failures differences")
    summary.toVector
  }

  def runNode(js: Seq[(String, File)], golden: File, out: File, log: Logger, title: String): Unit = {
    IO.createDirectory(out)
    val update  = sys.env.get("SCALA_EE_UPDATE_GOLDEN").exists(_.nonEmpty)
    val runs    = js.map { case (label, main) => label -> exec(label, Seq("node", main.getAbsolutePath), out, log) }
    val summary = mutable.ArrayBuffer.empty[String]
    summary += title
    summary += s"node: ${tool(Seq("node", "--version"))}"
    var failures = 0
    for ((label, lines) <- runs) {
      val (s, f) = compare(label, lines, golden, update)
      summary ++= s
      failures += f
    }
    val identical = runs.tail.collect { case (l, lines) if lines == runs.head._2 => l }
    summary += s"raw output identical to ${runs.head._1}'s: ${if (identical.isEmpty) "none" else identical.mkString(", ")}"
    summary += (if (failures == 0) "result: PASS" else s"result: FAIL ($failures differences)")
    IO.write(out / "summary.txt", summary.mkString("", "\n", "\n"), UTF_8)
    summary.foreach(l => log.info("[conformance] " + l))
    if (failures > 0) sys.error(s"conformance check failed; see ${out / "summary.txt"}")
  }

  def runNative(executable: File, golden: File, out: File, log: Logger, title: String = "Scala Native link check (Q-P14)"): Unit = {
    IO.createDirectory(out)
    val lines    = exec("scala-native", Seq(executable.getAbsolutePath), out, log)
    val (s, f)   = compare("scala-native", lines, golden, sys.env.get("SCALA_EE_UPDATE_GOLDEN").exists(_.nonEmpty))
    val summary  = Seq(s"$title: ${executable.getName} linked with nativeLink and run") ++ s ++
      Seq(if (f == 0) "result: PASS" else s"result: FAIL ($f differences)")
    IO.write(out / "summary-scala-native.txt", summary.mkString("", "\n", "\n"), UTF_8)
    summary.foreach(l => log.info("[native] " + l))
    if (f > 0) sys.error(s"native link check failed; see ${out / "summary-scala-native.txt"}")
  }
}
