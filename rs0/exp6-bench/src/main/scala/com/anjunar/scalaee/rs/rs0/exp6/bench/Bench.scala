package com.anjunar.scalaee.rs.rs0.exp6.bench

import java.io.{BufferedReader, InputStreamReader}
import java.net.Socket
import java.nio.charset.StandardCharsets.{ISO_8859_1, UTF_8}
import java.nio.file.{Files, Path}
import java.util.concurrent.TimeUnit

import scala.collection.mutable

/** RS0, experiment 6: budgets B-RS1, B-RS2 and B-RS7 (ARCHITECTURE.md 15.2). 15.2's request, `GET` with one path
  * parameter, one global filter and a JSON entity of about a kilobyte, over kept-alive connections:
  *
  *   * on the JVM, the REST layer as a servlet on Scala EE Servlet's container (S5) against RESTEasy 7.0.5 as a servlet
  *     on Undertow's servlet module (B-RS1), and against a bare servlet on the same container that writes the same
  *     bytes (B-RS2); a bare servlet on Undertow beside them, which tells the containers' share;
  *   * on Node.js, the same program linked to JavaScript, against its bare servlet (B-RS7).
  *
  * Two forms of the request: `entity`, a Post the JSON provider writes (the application's kind), and `string`, the same
  * document returned as a String, which leaves the JSON writer out. Servers in processes of their own, the load from this
  * JVM with Servlet's load generator (Load, copied); the budgets are judged on the first round, as Servlet's are.
  *
  * `<dir> <exp6's JVM argument file> <exp6-resteasy's JVM argument file> <exp6's fullLinkJS main.js>`; the environment
  * may narrow it: `RS0_BENCH_ROWS` (row names, comma-separated), `RS0_BENCH_ROUNDS`, `RS0_BENCH_WARMUP`,
  * `RS0_BENCH_SECONDS`. `load <port> <path> <connections> <warm-up s> <s>` runs the load alone against a server that
  * runs already, as for a profile.
  */
object Bench:
  /** A server in a process of its own, from Servlet's http-bench (BenchMain.Child at 8e78ea4): the port from its
    * `READY <port>` line; stopped with `GET /shutdown` and the end of its standard input.
    */
  final class Child(command: Seq[String]):
    private val pb = new ProcessBuilder(command*)
    pb.redirectErrorStream(true)
    val process = pb.start()
    val port: Int =
      val reader = new BufferedReader(new InputStreamReader(process.getInputStream, UTF_8))
      var line   = reader.readLine()
      while line != null && !line.startsWith("READY ") && !line.startsWith("listening ") do line = reader.readLine()
      if line == null then throw new IllegalStateException(s"${command.mkString(" ")} did not start")
      val drain = new Thread(() => while reader.readLine() != null do ())
      drain.setDaemon(true)
      drain.start()
      line.substring(line.indexOf(' ') + 1).trim.toInt
    def stop(): Unit =
      try
        val s = new Socket("127.0.0.1", port)
        try
          s.setSoTimeout(5000)
          s.getOutputStream.write("GET /shutdown HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n".getBytes(ISO_8859_1))
          s.getInputStream.readAllBytes()
        finally s.close()
      catch case _: Exception => ()
      try process.getOutputStream.close() catch case _: Exception => ()
      if !process.waitFor(10, TimeUnit.SECONDS) then process.destroyForcibly()

  private val Uuid   = "3f2b8c4e-1d6a-4e5b-9c7d-2a1b0c9d8e7f"
  private val Entity = s"/api/posts/$Uuid"
  private val Text   = s"/api/posts/$Uuid/raw"

  def main(args: Array[String]): Unit =
    args.toList match
      case "load" :: port :: path :: connections :: warmup :: seconds :: Nil =>
        println(Load.run(port.toInt, path, connections.toInt, warmup.toInt, seconds.toInt).show)
      case dir :: ours :: resteasy :: mainJs :: Nil =>
        val out = Path.of(dir)
        Files.createDirectories(out)
        System.exit(if bench(out, ours, resteasy, mainJs) then 0 else 1)
      case _ =>
        System.err.println("usage: <dir> <exp6 JVM argument file> <exp6-resteasy JVM argument file> <exp6 main.js>")
        System.exit(2)

  private def version(command: String*): String =
    val p = new ProcessBuilder(command*).redirectErrorStream(true).start()
    new String(p.getInputStream.readAllBytes(), UTF_8).linesIterator.toSeq.headOption.getOrElse("?").trim

  private def bench(dir: Path, ours: String, resteasy: String, mainJs: String): Boolean =
    val javaExe = Path.of(System.getProperty("java.home"), "bin", "java").toString
    val jvm     = Seq(javaExe, "-Xms1g", "-Xmx1g")
    val warmup  = sys.env.get("RS0_BENCH_WARMUP").map(_.toInt).getOrElse(8)
    val seconds = sys.env.get("RS0_BENCH_SECONDS").map(_.toInt).getOrElse(12)
    val rounds  = sys.env.get("RS0_BENCH_ROUNDS").map(_.split(',').toSeq.map(_.trim.toInt)).getOrElse(Seq(64, 64, 4))
    // (row, command, path): the bare servlets answer every path alike, so they run once per round.
    val only = sys.env.get("RS0_BENCH_ROWS").map(_.split(',').map(_.trim).toSet)
    val rows = Seq(
      ("rs0-servlet entity", jvm ++ Seq(s"@$ours", "serve", "rest"), Entity),
      ("rs0-servlet string", jvm ++ Seq(s"@$ours", "serve", "rest"), Text),
      ("scala-ee-servlet bare", jvm ++ Seq(s"@$ours", "serve", "bare"), Entity),
      ("resteasy entity", jvm ++ Seq("-Dorg.jboss.logging.provider=jdk", s"@$resteasy", "serve", "rest"), Entity),
      ("resteasy string", jvm ++ Seq("-Dorg.jboss.logging.provider=jdk", s"@$resteasy", "serve", "rest"), Text),
      ("undertow-servlet bare", jvm ++ Seq("-Dorg.jboss.logging.provider=jdk", s"@$resteasy", "serve", "bare"), Entity),
      ("rs0-servlet-js entity", Seq("node", mainJs, "serve", "rest"), Entity),
      ("rs0-servlet-js string", Seq("node", mainJs, "serve", "rest"), Text),
      ("scala-ee-servlet-js bare", Seq("node", mainJs, "serve", "bare"), Entity)
    ).filter(r => only.forall(_.contains(r._1)))
    val lines   = mutable.ArrayBuffer.empty[String]
    val results = mutable.Map.empty[(Int, String), Load.Result]
    def log(s: String): Unit = { println(s); lines += s }
    log("# RS0, experiment 6: B-RS1, B-RS2 and B-RS7, 15.2's request through the REST layer on the floors")
    log("")
    log(s"Java ${System.getProperty("java.version")} (${System.getProperty("java.vm.name")}), ${version("node", "--version")}, " +
      s"${Runtime.getRuntime.availableProcessors} processors, ${System.getProperty("os.name")}; servers in processes of their own " +
      s"(JVMs with -Xms1g -Xmx1g), the load from a JVM on the same machine with Servlet's load generator; warm-up $warmup s, " +
      s"measured $seconds s; rounds with ${rounds.mkString(", ")} kept-alive connections. The request: GET $Entity, one path " +
      "parameter (a UUID), one global response filter, a JSON entity of 1 KiB (`entity`: a Post the JSON provider writes, " +
      "scala-ee-json-mapper here and Jackson in RESTEasy; `string`: the same document as a String). The bare servlets write " +
      "the same bytes for every path. The budgets are judged on the first round.")
    log("")
    log("```")
    for (connections, round) <- rounds.zipWithIndex; (row, command, path) <- rows do
      val child = new Child(command)
      try
        val r = Load.run(child.port, path, connections, warmup, seconds)
        results((round, row)) = r
        log(f"round ${round + 1} $row%-25s ${r.show}")
      finally child.stop()
    log("```")
    // A ratio of two rows of a round, where both ran.
    def ratio(round: Int, a: String, b: String): Option[Double] =
      for x <- results.get((round, a)); y <- results.get((round, b)) yield x.rps / y.rps
    def p99(round: Int, row: String): Option[Double] = results.get((round, row)).map(_.p99)
    def show(label: String, value: Option[Double]): Option[String] = value.map(v => f"$label $v%.3f")
    val errors = results.values.forall(_.errors == 0)
    log("")
    for round <- rounds.indices do
      val parts = Seq(
        show("rs0 on the servlet / RESTEasy:", ratio(round, "rs0-servlet entity", "resteasy entity")),
        show("string:", ratio(round, "rs0-servlet string", "resteasy string")),
        show("rs0 on the servlet / its bare servlet:", ratio(round, "rs0-servlet entity", "scala-ee-servlet bare")),
        show("string:", ratio(round, "rs0-servlet string", "scala-ee-servlet bare")),
        show("RESTEasy / Undertow's bare servlet:", ratio(round, "resteasy entity", "undertow-servlet bare")),
        show("string:", ratio(round, "resteasy string", "undertow-servlet bare")),
        show("the bare servlets, ours / Undertow's:", ratio(round, "scala-ee-servlet bare", "undertow-servlet bare")),
        show("on Node.js, rs0 / its bare servlet:", ratio(round, "rs0-servlet-js entity", "scala-ee-servlet-js bare")),
        show("string:", ratio(round, "rs0-servlet-js string", "scala-ee-servlet-js bare")),
        p99(round, "rs0-servlet entity").map(v => f"p99 rs0 $v%.0f µs"),
        p99(round, "resteasy entity").map(v => f"p99 RESTEasy $v%.0f µs")
      ).flatten
      log(s"Round ${round + 1} (${rounds(round)} connections): ${parts.mkString("; ")}.")
    Files.writeString(dir.resolve("b-rs1-b-rs2-b-rs7.md"), lines.mkString("", "\n", "\n"), UTF_8)
    def verdict(ok: Boolean): String = if ok then "met" else "MISSED"
    val budgets = Seq(
      ratio(0, "rs0-servlet entity", "resteasy entity").map(v => f"B-RS1 throughput: $v%.3f of RESTEasy on Undertow (proposal: at least 1.0): ${verdict(v >= 1.0)}"),
      for a <- p99(0, "rs0-servlet entity"); b <- p99(0, "resteasy entity") yield
        f"B-RS1 p99: $a%.0f µs against $b%.0f µs (proposal: no worse): ${verdict(a <= b)}",
      ratio(0, "rs0-servlet entity", "scala-ee-servlet bare").map(v => f"B-RS2 throughput: $v%.3f of the bare servlet on the same container (proposal: at least 0.8): ${verdict(v >= 0.8)}"),
      ratio(0, "rs0-servlet-js entity", "scala-ee-servlet-js bare").map(v => f"B-RS7 throughput: $v%.3f of the bare servlet on Node.js (proposal: at least 0.8): ${verdict(v >= 0.8)}"),
      Some(s"errors: ${if errors then "none" else "SOME"}")
    ).flatten
    Files.writeString(dir.resolve("budgets.txt"), budgets.mkString("", "\n", "\n"), UTF_8)
    budgets.foreach(println)
    errors
