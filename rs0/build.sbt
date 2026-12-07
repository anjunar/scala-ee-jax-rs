// Scala EE JAX-RS, RS0: the proof of concept of docs/ARCHITECTURE.md 18.1, first part (the client's). Throwaway code:
// its results revise the architecture document; nothing here is published or kept as product code.
//
// Layout
//   json, mapper  the JSON layer and the mapper of scala-ee-json-mapper, compiled here from that repository's sources
//                 (read only) because the mapper is not in the local Ivy repository. Property comes from there.
//   core          RS0's annotations, what both sides share, and the client: the fluent API, proxies over annotated
//                 traits, the engine on the JDK's client (scalajvm) and the engine on fetch (scalajs). Needs the JSON
//                 layer, not the mapper.
//   server        a server reduced to what experiments 1, 2 and 7 use.
//   client-mapper the client's half of the glue to the mapper.
//   exp1          experiments 1 and 2 as one program on the in-memory seam; HotSpot, native image, Node.js linked to
//                 JavaScript, and exp1-wasm, the same program linked to WebAssembly (exp1Check).
//   exp8          experiment 8: the client against exp8/server.mjs, a small server run with Node.js. HotSpot and native
//                 image through the JDK's client; Node.js (JavaScript and exp8-wasm) and a headless browser through
//                 fetch (exp8Check).
//   size-*        the browser programs whose bundles B-RS8 measures (sizeReport).
//   bench         B-RS9: the client's own time for a call through a proxy (benchReport).
//   matching      experiment 5: matching by 3.7 as data, a reference that follows the text and a tree; shared code.
//   exp5          experiment 5: the corpus of exp5/gen.mjs through both, on HotSpot and Node.js (exp5Check), and B-RS3.
//   exp4          experiment 4: stages that wait on the server, with its own small runtime and floors; HotSpot, native
//                 image, Node.js linked to JavaScript, and exp4-wasm, the same program linked to WebAssembly with JSPI
//                 (exp4Check); `bench` as its argument runs B-RS4.
//   exp7          experiment 7: the mapper's glue on the server (a stand-in for scala-ee-jax-rs-json-mapper) with the
//                 server's seams for it; HotSpot, native image, Node.js linked to JavaScript, and exp7-wasm (exp7Check).
//   exp3          experiment 3: the server on Scala EE CDI as built, through an extension and a glue (a stand-in for
//                 scala-ee-jax-rs-cdi) and a floor with CDI's request context; HotSpot, native image, Node.js linked to
//                 JavaScript, and exp3-wasm; exp3-broken, a deployment whose cdiValidate must fail (exp3Check).
//
// Consumes Scala EE Reflection 1.0.0, Scala EE Property 1.0.0-SNAPSHOT and, for experiment 3, Scala EE CDI
// 1.0.0-SNAPSHOT from the local Ivy repository.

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

// Experiment 5: matching by 3.7 as data, the reference and the tree (matching), and the program over the corpus that
// exp5/gen.mjs writes (exp5). No Reflection: matching works on templates and media types. RESTEasy's side is
// ../spikes/resteasy-compare.
lazy val matching = projectMatrix
  .in(file("matching"))
  .withId("matching")
  .settings(name := "rs0-matching", notPublished)
  .jvmPlatform(scalaVersions = Seq(scalaV))
  .jsPlatform(scalaVersions = Seq(scalaV))

lazy val exp5 = projectMatrix
  .in(file("exp5"))
  .withId("exp5")
  .dependsOn(matching, json)
  .settings(name := "rs0-exp5", notPublished, Compile / mainClass := Some("com.anjunar.scalaee.rs.rs0.exp5.Main"))
  .jvmPlatform(scalaVersions = Seq(scalaV), settings = Seq(run / fork := true))
  .jsPlatform(scalaVersions = Seq(scalaV), settings = scriptLinking)

lazy val exp5Check = taskKey[Unit]("Experiment 5: the corpus of matching through the reference and the tree on HotSpot and Node.js, compared with exp5/golden/.")

// Experiment 4: stages that wait on the server (8.2), its own small runtime and floors; no Reflection. exp4-wasm links
// the same program to WebAssembly with the JSPI primitive.
lazy val exp4 = projectMatrix
  .in(file("exp4"))
  .withId("exp4")
  .settings(name := "rs0-exp4", notPublished, Compile / mainClass := Some("com.anjunar.scalaee.rs.rs0.exp4.Main"))
  .jvmPlatform(scalaVersions = Seq(scalaV), settings = Seq(run / fork := true))
  .jsPlatform(scalaVersions = Seq(scalaV), settings = scriptLinking)

lazy val exp4Wasm = project
  .in(file("exp4-wasm"))
  .dependsOn(exp4.js(scalaV))
  .enablePlugins(ScalaJSPlugin)
  .settings(name := "rs0-exp4-wasm", notPublished, Compile / mainClass := Some("com.anjunar.scalaee.rs.rs0.exp4.WasmMain"), wasmLinking)

lazy val exp4Check = taskKey[Unit]("Experiment 4: the waiting stages on HotSpot, as a native image, on Node.js (JavaScript, WebAssembly), compared with exp4/golden/.")

// Experiment 7: the mapper's glue on the server, against the mapper as built; exp7-wasm links the same program to
// WebAssembly.
lazy val exp7 = projectMatrix
  .in(file("exp7"))
  .withId("exp7")
  .dependsOn(server)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(
    name := "rs0-exp7",
    notPublished,
    reflectionScope     := ReflectionScope.Annotated,
    Compile / mainClass := Some("com.anjunar.scalaee.rs.rs0.exp7.Main")
  )
  .jvmPlatform(scalaVersions = Seq(scalaV), settings = Seq(run / fork := true))
  .jsPlatform(scalaVersions = Seq(scalaV), settings = scriptLinking)

lazy val exp7Wasm = project
  .in(file("exp7-wasm"))
  .dependsOn(exp7.js(scalaV))
  .enablePlugins(ScalaJSPlugin, ScalaEeReflectionPlugin)
  .settings(
    name := "rs0-exp7-wasm",
    notPublished,
    reflectionScope     := ReflectionScope.Annotated,
    Compile / mainClass := Some("com.anjunar.scalaee.rs.rs0.exp7.Main"),
    wasmLinking
  )

lazy val exp7Check = taskKey[Unit]("Experiment 7: the mapper's glue on HotSpot, as a native image, on Node.js (JavaScript, WebAssembly), compared with exp7/golden/.")

// Experiment 3: the server on Scala EE CDI, an application of CDI's (cdiApplication: test, package and run validate the
// deployment first). The client proxies of the synthetic beans' traits are registered here (cdiProxyShapes). The
// container also on the compile class path, as in Servlet's S5 rows: Scala.js links Compile's class path.
lazy val cdiRuntimeInCompile =
  libraryDependencies ~= (_.map(m => if (m.name == "scala-ee-cdi-runtime") m.withConfigurations(None) else m))

lazy val exp3 = projectMatrix
  .in(file("exp3"))
  .withId("exp3")
  .dependsOn(server)
  .enablePlugins(ScalaEeCdiPlugin)
  .settings(
    name                := "rs0-exp3",
    notPublished,
    reflectionScope     := ReflectionScope.Annotated,
    cdiApplication      := true,
    cdiProxyShapes      := Seq("UriInfo", "HttpHeaders", "CurrentRequest").map(n => Seq(s"com.anjunar.scalaee.rs.rs0.exp3.$n")),
    cdiRuntimeInCompile,
    Compile / mainClass := Some("com.anjunar.scalaee.rs.rs0.exp3.Main")
  )
  .jvmPlatform(scalaVersions = Seq(scalaV), settings = Seq(run / fork := true))
  .jsPlatform(scalaVersions = Seq(scalaV), settings = scriptLinking)

lazy val exp3Wasm = project
  .in(file("exp3-wasm"))
  .dependsOn(exp3.js(scalaV))
  .enablePlugins(ScalaJSPlugin, ScalaEeReflectionPlugin)
  .settings(ScalaEeCdiPlugin.signatureSkeletons)
  .settings(
    name                := "rs0-exp3-wasm",
    notPublished,
    reflectionScope     := ReflectionScope.Annotated,
    Compile / mainClass := Some("com.anjunar.scalaee.rs.rs0.exp3.Main"),
    wasmLinking
  )

// Wrong on purpose: not in the root aggregate, whose test or package would fail with it; exp3Check validates and runs it.
lazy val exp3Broken = projectMatrix
  .in(file("exp3-broken"))
  .withId("exp3Broken")
  .dependsOn(exp3)
  .enablePlugins(ScalaEeCdiPlugin)
  .settings(
    name                := "rs0-exp3-broken",
    notPublished,
    reflectionScope     := ReflectionScope.Annotated,
    cdiApplication      := true,
    cdiRuntimeInCompile,
    Compile / mainClass := Some("com.anjunar.scalaee.rs.rs0.exp3.broken.Main")
  )
  .jvmPlatform(scalaVersions = Seq(scalaV), settings = Seq(run / fork := true))
  .jsPlatform(scalaVersions = Seq(scalaV), settings = scriptLinking)

lazy val exp3Check = taskKey[Unit]("Experiment 3: the server on CDI on HotSpot, as a native image, on Node.js (JavaScript, WebAssembly), compared with exp3/golden/; cdiValidate of exp3 passes and of exp3-broken fails on the JVM and Scala.js.")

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
  .aggregate((json.projectRefs ++ mapper.projectRefs ++ core.projectRefs ++ server.projectRefs ++ clientMapper.projectRefs ++ exp1.projectRefs ++ exp8.projectRefs ++ matching.projectRefs ++ exp5.projectRefs ++ exp4.projectRefs ++ exp7.projectRefs ++ exp3.projectRefs ++ Seq[ProjectReference](exp1Wasm, exp8Wasm, exp4Wasm, exp7Wasm, exp3Wasm))*)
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
    exp5Check := Def.uncached {
      val conv  = fileConverter.value
      val base  = (ThisBuild / baseDirectory).value
      val jvmCp = (exp5.jvm(scalaV) / Runtime / fullClasspath).value.map(e => conv.toPath(e.data).toFile)
      val _     = (exp5.js(scalaV) / Compile / fastLinkJS).value
      val jsDir = (exp5.js(scalaV) / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value
      Conformance.run(
        jvmCp,
        "com.anjunar.scalaee.rs.rs0.exp5.Main",
        Seq("js-javascript" -> jsDir / "main.js"),
        false,
        base / "exp5" / "golden",
        base / "target" / "rs0" / "exp5",
        streams.value.log,
        title = "RS0 experiment 5 (docs/ARCHITECTURE.md 18.1): the corpus of matching through the reference and the tree on two targets, compared with exp5/golden/"
      )
    },
    exp4Check := Def.uncached {
      val conv    = fileConverter.value
      val base    = (ThisBuild / baseDirectory).value
      val jvmCp   = (exp4.jvm(scalaV) / Runtime / fullClasspath).value.map(e => conv.toPath(e.data).toFile)
      val _       = (exp4.js(scalaV) / Compile / fastLinkJS).value
      val jsDir   = (exp4.js(scalaV) / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value
      val _       = (exp4Wasm / Compile / fastLinkJS).value
      val wasmDir = (exp4Wasm / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value
      Conformance.run(
        jvmCp,
        "com.anjunar.scalaee.rs.rs0.exp4.Main",
        Seq("js-javascript" -> jsDir / "main.js", "js-wasm" -> wasmDir / "main.mjs"),
        sys.env.get("SCALA_EE_SKIP_NATIVE_IMAGE").isEmpty,
        base / "exp4" / "golden",
        base / "target" / "rs0" / "exp4",
        streams.value.log,
        title = "RS0 experiment 4 (docs/ARCHITECTURE.md 18.1): stages that wait, on four targets, compared with exp4/golden/"
      )
    },
    exp7Check := Def.uncached {
      val conv    = fileConverter.value
      val base    = (ThisBuild / baseDirectory).value
      val jvmCp   = (exp7.jvm(scalaV) / Runtime / fullClasspath).value.map(e => conv.toPath(e.data).toFile)
      val _       = (exp7.js(scalaV) / Compile / fastLinkJS).value
      val jsDir   = (exp7.js(scalaV) / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value
      val _       = (exp7Wasm / Compile / fastLinkJS).value
      val wasmDir = (exp7Wasm / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value
      Conformance.run(
        jvmCp,
        "com.anjunar.scalaee.rs.rs0.exp7.Main",
        Seq("js-javascript" -> jsDir / "main.js", "js-wasm" -> wasmDir / "main.mjs"),
        sys.env.get("SCALA_EE_SKIP_NATIVE_IMAGE").isEmpty,
        base / "exp7" / "golden",
        base / "target" / "rs0" / "exp7",
        streams.value.log,
        title = "RS0 experiment 7 (docs/ARCHITECTURE.md 18.1): the mapper's glue on four targets, its log per scenario compared with exp7/golden/"
      )
    },
    exp3Check := Def.uncached {
      val log    = streams.value.log
      val conv   = fileConverter.value
      val base   = (ThisBuild / baseDirectory).value
      val out    = base / "target" / "rs0" / "exp3"
      val update = sys.env.get("SCALA_EE_UPDATE_GOLDEN").exists(_.nonEmpty)
      // At build time (12.4, 12.5): exp3's deployment validates on both platforms; exp3-broken's fails on both.
      val validJvm        = (exp3.jvm(scalaV) / cdiValidate).value
      val validJs         = (exp3.js(scalaV) / cdiValidate).value
      val reportJvm       = (exp3.jvm(scalaV) / cdiReport).value
      val reportJs        = (exp3.js(scalaV) / cdiReport).value
      val brokenJvm       = (exp3Broken.jvm(scalaV) / cdiValidate).result.value
      val brokenJs        = (exp3Broken.js(scalaV) / cdiValidate).result.value
      val brokenReportJvm = (exp3Broken.jvm(scalaV) / cdiReport).value
      val brokenReportJs  = (exp3Broken.js(scalaV) / cdiReport).value
      // At run time: the program on four targets, the broken one on two.
      val jvmCp       = (exp3.jvm(scalaV) / Runtime / fullClasspath).value.map(e => conv.toPath(e.data).toFile)
      val _           = (exp3.js(scalaV) / Compile / fastLinkJS).value
      val jsDir       = (exp3.js(scalaV) / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value
      val _           = (exp3Wasm / Compile / fastLinkJS).value
      val wasmDir     = (exp3Wasm / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value
      val brokenCp    = (exp3Broken.jvm(scalaV) / Runtime / fullClasspath).value.map(e => conv.toPath(e.data).toFile)
      val _           = (exp3Broken.js(scalaV) / Compile / fastLinkJS).value
      val brokenJsDir = (exp3Broken.js(scalaV) / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value

      IO.createDirectory(out)
      IO.writeLines(out / "cdi-validate-jvm.txt", validJvm)
      IO.writeLines(out / "cdi-validate-js.txt", validJs)
      IO.copyFile(reportJvm, out / "cdi-report-jvm.txt")
      IO.copyFile(reportJs, out / "cdi-report-js.txt")
      IO.copyFile(brokenReportJvm, out / "broken-cdi-report-jvm.txt")
      IO.copyFile(brokenReportJs, out / "broken-cdi-report-js.txt")
      val summary  = scala.collection.mutable.ArrayBuffer.empty[String]
      val failures = scala.collection.mutable.ArrayBuffer.empty[String]
      def diagnostics(f: File): Seq[String] = IO.readLines(f).filter(_.matches("C[0-9]{3} .*"))
      val sameReport = IO.readLines(reportJvm) == IO.readLines(reportJs)
      summary += s"exp3: cdiValidate passed on the JVM and Scala.js; reports ${if (sameReport) "identical" else "differ"}; diagnostics: ${diagnostics(reportJvm).size}"
      if (!sameReport) failures += "the reports of exp3 differ between the JVM and Scala.js"
      for ((label, result) <- Seq("jvm" -> brokenJvm, "js" -> brokenJs)) result match {
        case Result.Value(_) => failures += s"cdiValidate of exp3-broken passed on $label"
        case Result.Inc(_)   => summary += s"exp3-broken on $label: cdiValidate failed, as it must"
      }
      val golden = base / "exp3-broken" / "golden" / "validate.txt"
      for ((label, report) <- Seq("jvm" -> brokenReportJvm, "js" -> brokenReportJs)) {
        val lines = diagnostics(report)
        IO.writeLines(out / s"broken-diagnostics-$label.txt", lines)
        if (!golden.exists && update) {
          IO.writeLines(golden, lines)
          summary += s"exp3-broken on $label: golden file written (${lines.size} diagnostics)"
        } else if (!golden.exists) failures += s"exp3-broken: no golden file $golden"
        else if (IO.readLines(golden) != lines) failures += s"exp3-broken on $label: the diagnostics differ from ${golden.getName}"
        else summary += s"exp3-broken on $label: ${lines.size} diagnostics, identical to ${golden.getName}"
      }
      val validateLines: Seq[String] = summary.toSeq ++ failures.toSeq.map(f => s"FAIL $f")
      IO.writeLines(out / "validate-summary.txt", validateLines)
      summary.foreach(l => log.info("[exp3] " + l))
      failures.foreach(l => log.error("[exp3] " + l))
      Conformance.run(
        brokenCp,
        "com.anjunar.scalaee.rs.rs0.exp3.broken.Main",
        Seq("js-javascript" -> brokenJsDir / "main.js"),
        false,
        base / "exp3-broken" / "golden",
        out / "broken",
        log,
        title = "RS0 experiment 3, the broken deployment at run time: the bootstrap's problems on two targets, compared with exp3-broken/golden/"
      )
      Conformance.run(
        jvmCp,
        "com.anjunar.scalaee.rs.rs0.exp3.Main",
        Seq("js-javascript" -> jsDir / "main.js", "js-wasm" -> wasmDir / "main.mjs"),
        sys.env.get("SCALA_EE_SKIP_NATIVE_IMAGE").isEmpty,
        base / "exp3" / "golden",
        out,
        log,
        title = "RS0 experiment 3 (docs/ARCHITECTURE.md 18.1): the server on Scala EE CDI on four targets, its log per scenario compared with exp3/golden/"
      )
      if (failures.nonEmpty) sys.error(s"exp3Check: ${failures.size} failures; see ${out / "validate-summary.txt"}")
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
