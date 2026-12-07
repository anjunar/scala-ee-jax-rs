// Scala EE JAX-RS, RS0: the proof of concept of docs/ARCHITECTURE.md 18.1, first part (the client's). Throwaway code:
// its results revise the architecture document; nothing here is published or kept as product code.
//
// Layout
//   json, mapper  the JSON layer and the mapper of scala-ee-json-mapper, compiled here from that repository's sources
//                 (read only) because the mapper is not in the local Ivy repository. Property comes from there.
//   core          RS0's annotations, what both sides share, and the client: the fluent API, proxies over annotated
//                 traits, the engine on the JDK's client (scalajvm) and the engine on fetch (scalajs). Needs the JSON
//                 layer, not the mapper.
//   server        a server reduced to what experiments 1 and 2 use.
//   client-mapper the client's half of the glue to the mapper.
//   exp1          experiments 1 and 2 as one program on the in-memory seam; HotSpot, native image, Node.js linked to
//                 JavaScript, and exp1-wasm, the same program linked to WebAssembly (exp1Check).
//   exp8          experiment 8: the client against exp8/server.mjs, a small server run with Node.js. HotSpot and native
//                 image through the JDK's client; Node.js (JavaScript and exp8-wasm) and a headless browser through
//                 fetch (exp8Check).
//   size-*        the browser programs whose bundles B-RS8 measures (sizeReport).
//   bench         B-RS9: the client's own time for a call through a proxy (benchReport).
//
// Consumes Scala EE Reflection 1.0.0 and Scala EE Property 1.0.0-SNAPSHOT from the local Ivy repository.

import org.scalajs.linker.interface.{ESVersion, ModuleKind, OutputPatterns}

lazy val scalaV      = "3.9.0"
lazy val reflectionV = "1.0.0"
lazy val propertyV   = "1.0.0-SNAPSHOT"

ThisBuild / organization := "com.anjunar"
ThisBuild / version      := "0.0.0-RS0"
ThisBuild / scalaVersion := scalaV
ThisBuild / scalacOptions ++= Seq("-deprecation", "-feature", "-unchecked")

lazy val notPublished = Seq(publish / skip := true)

/** A script without modules: the same file runs with Node.js and in a browser's page. */
lazy val scriptLinking = Seq(scalaJSUseMainModuleInitializer := true)

/** Scala.js on WebAssembly: an ES module, a single module, `.mjs` so that Node reads it as one; JSPI as in the siblings. */
lazy val wasmLinking = Seq(
  scalaJSUseMainModuleInitializer := true,
  scalaJSLinkerConfig ~= (_.withExperimentalUseWebAssembly(true)
    .withModuleKind(ModuleKind.ESModule)
    .withESFeatures(_.withESVersion(ESVersion.ES2022))
    .withOutputPatterns(OutputPatterns.fromJSFile("%s.mjs"))
    .withWasmFeatures(_.withUseJSPI(true)))
)

/** Source directories of a sibling repository next to scala-ee-jax-rs. */
def siblingSources(repo: String, dirs: String*): Setting[?] =
  Compile / unmanagedSourceDirectories := dirs.map(d => (ThisBuild / baseDirectory).value.getParentFile.getParentFile / repo / d)

lazy val json = projectMatrix
  .in(file("siblings/json"))
  .withId("json")
  .settings(name := "rs0-json", notPublished)
  .jvmPlatform(scalaVersions = Seq(scalaV), settings = Seq(siblingSources("scala-ee-json-mapper", "json/src/main/scala", "json/src/main/scalajvm")))
  .jsPlatform(scalaVersions = Seq(scalaV), settings = Seq(siblingSources("scala-ee-json-mapper", "json/src/main/scala", "json/src/main/scalajs")))

lazy val mapper = projectMatrix
  .in(file("siblings/mapper"))
  .withId("mapper")
  .dependsOn(json)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(
    name := "rs0-mapper",
    notPublished,
    reflectionScope := ReflectionScope.Annotated,
    siblingSources("scala-ee-json-mapper", "mapper/src/main/scala"),
    libraryDependencies ++= Seq(
      "com.anjunar" %% "scala-ee-reflection-api"      % reflectionV,
      "com.anjunar" %% "scala-ee-property"            % propertyV,
      "com.anjunar" %% "scala-ee-property-path"       % propertyV,
      "com.anjunar" %% "scala-ee-property-resolution" % propertyV
    )
  )
  .jvmPlatform(scalaVersions = Seq(scalaV))
  .jsPlatform(scalaVersions = Seq(scalaV))

lazy val core = projectMatrix
  .in(file("core"))
  .withId("core")
  .dependsOn(json)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(
    name := "rs0-core",
    notPublished,
    // Only the classes that carry @reflect: the annotation classes.
    reflectionScope := ReflectionScope.Annotated,
    libraryDependencies += "com.anjunar" %% "scala-ee-reflection-api" % reflectionV
  )
  .jvmPlatform(scalaVersions = Seq(scalaV))
  .jsPlatform(scalaVersions = Seq(scalaV))

lazy val server = projectMatrix
  .in(file("server"))
  .withId("server")
  .dependsOn(core, mapper)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(name := "rs0-server", notPublished, reflectionScope := ReflectionScope.Annotated)
  .jvmPlatform(scalaVersions = Seq(scalaV))
  .jsPlatform(scalaVersions = Seq(scalaV))

lazy val clientMapper = projectMatrix
  .in(file("client-mapper"))
  .withId("clientMapper")
  .dependsOn(core, mapper)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(name := "rs0-client-mapper", notPublished, reflectionScope := ReflectionScope.Annotated)
  .jvmPlatform(scalaVersions = Seq(scalaV))
  .jsPlatform(scalaVersions = Seq(scalaV))

lazy val exp1 = projectMatrix
  .in(file("exp1"))
  .withId("exp1")
  .dependsOn(server)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(
    name := "rs0-exp1",
    notPublished,
    reflectionScope     := ReflectionScope.Annotated,
    Compile / mainClass := Some("com.anjunar.scalaee.rs.rs0.exp1.Main")
  )
  .jvmPlatform(scalaVersions = Seq(scalaV), settings = Seq(run / fork := true))
  .jsPlatform(scalaVersions = Seq(scalaV), settings = scriptLinking)

lazy val exp1Wasm = project
  .in(file("exp1-wasm"))
  .dependsOn(exp1.js(scalaV))
  .enablePlugins(ScalaJSPlugin, ScalaEeReflectionPlugin)
  .settings(
    name := "rs0-exp1-wasm",
    notPublished,
    reflectionScope     := ReflectionScope.Annotated,
    Compile / mainClass := Some("com.anjunar.scalaee.rs.rs0.exp1.Main"),
    wasmLinking
  )

lazy val exp8 = projectMatrix
  .in(file("exp8"))
  .withId("exp8")
  .dependsOn(clientMapper)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(
    name := "rs0-exp8",
    notPublished,
    reflectionScope     := ReflectionScope.Annotated,
    Compile / mainClass := Some("com.anjunar.scalaee.rs.rs0.exp8.Main")
  )
  .jvmPlatform(scalaVersions = Seq(scalaV), settings = Seq(run / fork := true))
  .jsPlatform(scalaVersions = Seq(scalaV), settings = scriptLinking)

// The same program linked to WebAssembly, with the one file that gives the engine JSPI's suspension.
lazy val exp8Wasm = project
  .in(file("exp8-wasm"))
  .dependsOn(exp8.js(scalaV))
  .enablePlugins(ScalaJSPlugin, ScalaEeReflectionPlugin)
  .settings(
    name := "rs0-exp8-wasm",
    notPublished,
    reflectionScope     := ReflectionScope.Annotated,
    Compile / mainClass := Some("com.anjunar.scalaee.rs.rs0.exp8.WasmMain"),
    wasmLinking
  )

// B-RS8: five browser programs, each a step more of the client, linked with fullLinkJS.
def sizeProject(id: String, deps: ClasspathDep[ProjectReference]*): Project =
  Project("size" + id.capitalize, file("size") / id)
    .dependsOn(deps*)
    .enablePlugins(ScalaJSPlugin, ScalaEeReflectionPlugin)
    .settings(name := s"rs0-size-$id", notPublished, reflectionScope := ReflectionScope.Annotated, scriptLinking,
      // As a production bundle: sbt 2's fullLinkJS here did not take fullOptJS's optimized semantics and minifier. Closure is off, as by default since Scala.js 1.21.
      Compile / fullLinkJS / scalaJSLinkerConfig ~= (_.withSemantics(_.optimized).withMinify(true)),
      libraryDependencies += "com.anjunar" %% "scala-ee-reflection-api" % reflectionV)

lazy val sizeBaseline = sizeProject("baseline")
lazy val sizeJson     = sizeProject("json", core.js(scalaV))
lazy val sizeMapper   = sizeProject("mapper", clientMapper.js(scalaV))
lazy val sizeTrait    = sizeProject("trait", clientMapper.js(scalaV))
lazy val sizeMethod   = sizeProject("method", clientMapper.js(scalaV))
lazy val sizeReport   = taskKey[Unit]("B-RS8: the browser programs of size/, fullLinkJS, raw and gzip.")

// B-RS9: the client's own time per call through a proxy, on the JVM and on Node.js (JavaScript, WebAssembly).
lazy val bench = projectMatrix
  .in(file("bench"))
  .withId("bench")
  .dependsOn(clientMapper)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(name := "rs0-bench", notPublished, reflectionScope := ReflectionScope.Annotated,
    Compile / mainClass := Some("com.anjunar.scalaee.rs.rs0.bench.Main"))
  .jvmPlatform(scalaVersions = Seq(scalaV), settings = Seq(run / fork := true))
  .jsPlatform(scalaVersions = Seq(scalaV), settings = Seq(scalaJSUseMainModuleInitializer := true))

lazy val benchWasm = project
  .in(file("bench-wasm"))
  .dependsOn(bench.js(scalaV))
  .enablePlugins(ScalaJSPlugin, ScalaEeReflectionPlugin)
  .settings(name := "rs0-bench-wasm", notPublished, reflectionScope := ReflectionScope.Annotated,
    Compile / mainClass := Some("com.anjunar.scalaee.rs.rs0.bench.Main"), wasmLinking)

lazy val exp1Check = taskKey[Unit]("Experiments 1 and 2 on HotSpot, Node.js (JavaScript, WebAssembly) and as a native image, compared with exp1/golden/.")

lazy val exp8Check = taskKey[Unit]("Experiment 8: the client against exp8/server.mjs on HotSpot, as a native image, on Node.js (JavaScript, WebAssembly) and in a headless browser, compared with exp8/golden/.")

lazy val root = project
  .in(file("."))
  .aggregate((json.projectRefs ++ mapper.projectRefs ++ core.projectRefs ++ server.projectRefs ++ clientMapper.projectRefs ++ exp1.projectRefs ++ exp8.projectRefs ++ Seq[ProjectReference](exp1Wasm, exp8Wasm))*)
  .settings(
    name := "rs0",
    notPublished,
    exp1Check := Def.uncached {
      val conv    = fileConverter.value
      val jvmCp   = (exp1.jvm(scalaV) / Runtime / fullClasspath).value.map(e => conv.toPath(e.data).toFile)
      val _       = (exp1.js(scalaV) / Compile / fastLinkJS).value
      val jsDir   = (exp1.js(scalaV) / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value
      val _       = (exp1Wasm / Compile / fastLinkJS).value
      val wasmDir = (exp1Wasm / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value
      Conformance.run(
        jvmCp,
        "com.anjunar.scalaee.rs.rs0.exp1.Main",
        Seq("js-javascript" -> jsDir / "main.js", "js-wasm" -> wasmDir / "main.mjs"),
        sys.env.get("SCALA_EE_SKIP_NATIVE_IMAGE").isEmpty,
        (ThisBuild / baseDirectory).value / "exp1" / "golden",
        (ThisBuild / baseDirectory).value / "target" / "rs0" / "exp1",
        streams.value.log,
        title = "RS0 experiments 1 and 2 (docs/ARCHITECTURE.md 18.1): one program on four targets, its log per scenario compared with exp1/golden/"
      )
    },
    sizeReport := Def.uncached {
      val dirs = Seq(
        "baseline: a line and a Future"           -> (sizeBaseline / Compile / fullLinkJS / scalaJSLinkerOutputDirectory).value,
        "fluent API with the JSON tree"           -> (sizeJson / Compile / fullLinkJS / scalaJSLinkerOutputDirectory).value,
        "+ the mapper with permitAll, one entity" -> (sizeMapper / Compile / fullLinkJS / scalaJSLinkerOutputDirectory).value,
        "+ one @RestClient trait with one method" -> (sizeTrait / Compile / fullLinkJS / scalaJSLinkerOutputDirectory).value,
        "+ a second method"                       -> (sizeMethod / Compile / fullLinkJS / scalaJSLinkerOutputDirectory).value
      )
      val _ = (sizeBaseline / Compile / fullLinkJS).value
      val _ = (sizeJson / Compile / fullLinkJS).value
      val _ = (sizeMapper / Compile / fullLinkJS).value
      val _ = (sizeTrait / Compile / fullLinkJS).value
      val _ = (sizeMethod / Compile / fullLinkJS).value
      def gzip(f: File): Long = {
        val bytes = new java.io.ByteArrayOutputStream
        val z     = new java.util.zip.GZIPOutputStream(bytes)
        z.write(IO.readBytes(f))
        z.close()
        bytes.size.toLong
      }
      var before = 0L
      val lines = dirs.map { case (label, dir) =>
        val f    = dir / "main.js"
        val g    = gzip(f)
        val line = f"$label%-42s ${f.length / 1024.0}%8.1f KiB raw ${g / 1024.0}%7.1f KiB gzip (+${(g - before) / 1024.0}%.1f)"
        before = g
        line
      }
      val out = (ThisBuild / baseDirectory).value / "target" / "rs0" / "size.txt"
      IO.write(out, ("B-RS8: browser programs, fullLinkJS, gzip (java.util.zip, default level)" +: lines).mkString("", "\n", "\n"))
      lines.foreach(l => streams.value.log.info("[size] " + l))
    },
    exp8Check := Def.uncached {
      val log     = streams.value.log
      val conv    = fileConverter.value
      val base    = (ThisBuild / baseDirectory).value
      val out     = base / "target" / "rs0" / "exp8"
      val jvmCp   = (exp8.jvm(scalaV) / Runtime / fullClasspath).value.map(e => conv.toPath(e.data).toFile)
      val _       = (exp8.js(scalaV) / Compile / fastLinkJS).value
      val jsDir   = (exp8.js(scalaV) / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value
      val _       = (exp8Wasm / Compile / fastLinkJS).value
      val wasmDir = (exp8Wasm / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value
      // A key and a certificate for the server's TLS port, made once with the JDK's keytool. Test values of this build.
      val tls = out / "tls"
      val p12 = tls / "server.p12"
      val pem = tls / "server.pem"
      if (!p12.exists || !pem.exists) {
        IO.delete(tls)
        IO.createDirectory(tls)
        val keytool = (file(sys.props("java.home")) / "bin" / "keytool").getAbsolutePath
        val made = scala.sys.process.Process(Seq(keytool, "-genkeypair", "-alias", "rs0", "-keyalg", "RSA", "-keysize", "2048", "-validity", "365", "-storetype", "PKCS12",
          "-keystore", p12.getAbsolutePath, "-storepass", "changeit", "-dname", "CN=127.0.0.1", "-ext", "SAN=IP:127.0.0.1")).!(scala.sys.process.ProcessLogger(_ => (), _ => ()))
        val exported = scala.sys.process.Process(Seq(keytool, "-exportcert", "-rfc", "-alias", "rs0", "-keystore", p12.getAbsolutePath, "-storepass", "changeit",
          "-file", pem.getAbsolutePath)).!(scala.sys.process.ProcessLogger(_ => (), _ => ()))
        if (made != 0 || exported != 0) sys.error("exp8Check: keytool did not make the server's key and certificate")
      }
      // Playwright is scalajs-ui's installation, beside this repository; RS0_PLAYWRIGHT_HOME names another.
      val playwright = sys.env.getOrElse("RS0_PLAYWRIGHT_HOME", (base.getParentFile.getParentFile / "scalajs-ui").getAbsolutePath)
      Conformance.run(
        jvmCp,
        "com.anjunar.scalaee.rs.rs0.exp8.Main",
        Seq("js-javascript" -> jsDir / "main.js", "js-wasm" -> wasmDir / "main.mjs"),
        sys.env.get("SCALA_EE_SKIP_NATIVE_IMAGE").isEmpty,
        base / "exp8" / "golden",
        out,
        log,
        title = "RS0 experiment 8 (docs/ARCHITECTURE.md 18.1): the client against exp8/server.mjs on five hosts, its log per scenario compared with exp8/golden/",
        extra = Seq("browser" -> Seq("node", (base / "exp8" / "browser-run.mjs").getAbsolutePath, playwright)),
        beside = Some(Seq("node", (base / "exp8" / "server.mjs").getAbsolutePath, (jsDir / "main.js").getAbsolutePath, p12.getAbsolutePath, pem.getAbsolutePath) -> Seq(47801, 47802, 47803))
      )
    }
  )
