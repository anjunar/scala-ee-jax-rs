// Scala EE JAX-RS (docs/ARCHITECTURE.md 4): the client first (Q-RS4), the server follows.
//
// Modules
//   api          scala-ee-jax-rs-api          the annotations, the exceptions, Response, the providers' traits and the
//                                             client's types a frontend names (4.3). Reflection's API only.
//   common       scala-ee-jax-rs-common       what both sides share: types, conversions, URI templates, annotation
//                                             reading by the specification's inheritance rule.
//   client       scala-ee-jax-rs-client       ClientBuilder, Client, WebTarget, the invokers, proxies over traits that
//                                             carry @RestClient, the engine SPI; the JDK's client on the JVM, fetch on
//                                             Scala.js (11).
//   server       scala-ee-jax-rs              the server's runtime: RestApplication and its builder, the model, matching,
//                                             the pipeline, the deployment report, the SPI of the floor and of instances,
//                                             and the floor in memory (5 to 9).
//   json         scala-ee-jax-rs-json         the JSON tree of scala-ee-json as an entity.
//   json-mapper  scala-ee-jax-rs-json-mapper  the glue to the mapper: objects as JSON with views, prepared changes,
//                                             entities by id, problem documents, mergeInto (11.6, 12.4).
//   json-mapper-cdi  scala-ee-jax-rs-json-mapper-cdi  the JSON types of the resource methods in cdiValidate (12.3).
//   validation   scala-ee-jax-rs-validation   @Valid on the entity or a bean parameter, violations as a problem
//                                             document (12.5).
//   client-cdi   scala-ee-jax-rs-client-cdi   the client with CDI: a Client bean, the @RestClient traits as beans, the
//                                             answer in the contexts of the call (11.7).
//   client-tests (not published)              the client's conformance program against client-tests/server.mjs on
//                                             HotSpot, a native image, Node.js (JavaScript, WebAssembly) and a headless
//                                             browser (clientCheck).
//   server-tests (not published)              the server's conformance program on the in-memory floor, with experiment
//                                             5's corpus and the application's 117 resource classes, on HotSpot, a
//                                             native image and Node.js (JavaScript, WebAssembly) (serverCheck); B-RS3
//                                             and B-RS5 with its argument bench.
//
// RS7 (18.2): `apiCheck` runs MiMa and TASTy-MiMa on the published modules (project/ApiCheck.scala,
// api-check/exclusions.txt); `reflectionCheck` scans the published JARs for reflection at run time
// (project/ReflectionScan.scala); `pilotCheck` runs the pilot, the application's blog REST module (pilot/README.md).
//
// Release (docs/release.md): the version is in version.sbt; `publishAllLocal` publishes the 26 published rows to the
// local Ivy repository, `publishAllSigned` stages them signed for Maven Central, which only the owner runs.
//
// The siblings come from Maven Central (4.4).

import com.jsuereth.sbtpgp.PgpKeys.gpgCommand
import org.scalajs.linker.interface.{ESVersion, ModuleKind, OutputPatterns}

lazy val scalaV      = "3.9.0"
// Scala EE Reflection: the same version as the plug-in in project/plugins.sbt.
lazy val reflectionV = "1.1.0"
// scala-ee-json and the mapper: 1.1 at least, for the mapper's reader of its problems (XR-RS3, `Problems.fromJson`).
lazy val jsonV       = "1.1.0"
lazy val annotationV = "1.1.0"

ThisBuild / organization         := "com.anjunar"
ThisBuild / organizationName     := "Anjunar"
ThisBuild / organizationHomepage := Some(uri("https://github.com/anjunar"))
// RS7: the metadata of the published POMs, as in the siblings: the repository's address on GitHub, its author, and the
// licence of the file LICENSE, MIT, the owner's choice for every member of the family (2026-12-05). No e-mail address is
// published. The version is in version.sbt.
ThisBuild / description   := "Scala EE JAX-RS: Jakarta REST 4.0's client and server for Scala 3 on the JVM, in a native image, on Node.js and in the browser."
ThisBuild / homepage      := Some(uri("https://github.com/anjunar/scala-ee-jax-rs"))
ThisBuild / scmInfo       := Some(ScmInfo(uri("https://github.com/anjunar/scala-ee-jax-rs"), "scm:git:https://github.com/anjunar/scala-ee-jax-rs.git"))
ThisBuild / developers    := List(Developer("anjunar", "Patrick Bittner", "", uri("https://github.com/anjunar")))
ThisBuild / licenses      := List(License.MIT)
ThisBuild / versionScheme := Some("early-semver")
// Maven Central as in the siblings: a release's `publishSigned` stages into target/sona-staging; the owner uploads the
// bundle (scripts/publish-central.ps1). Nothing here runs without the owner.
ThisBuild / pomIncludeRepository := { _ => false }
ThisBuild / publishMavenStyle    := true
ThisBuild / publishTo := {
  if (isSnapshot.value) Some("central-snapshots" at "https://central.sonatype.com/repository/maven-snapshots/")
  else localStaging.value
}
// Signing with the owner's GnuPG: GPG_COMMAND, else the Windows default installation, else gpg on the PATH.
Global / gpgCommand := {
  val windowsDefault = file("C:/Program Files/GnuPG/bin/gpg.exe")
  sys.env.get("GPG_COMMAND")
    .orElse(if (windowsDefault.exists()) Some(windowsDefault.getAbsolutePath) else None)
    .getOrElse("gpg")
}
ThisBuild / scalaVersion := scalaV
ThisBuild / scalacOptions ++= Seq("-deprecation", "-feature", "-unchecked")

lazy val notPublished = Seq(publish / skip := true)

// RS7 (18.2): the published modules' JVM rows are compared with the release SCALA_EE_API_BASELINE names (MiMa's plug-in
// resolves it; `apiCheck` runs MiMa and TASTy-MiMa on it), as in Scala EE Servlet, JSON Mapper and Property. No release
// exists before 1.0. Only on the Scala version releases are built with: another compiler writes other generic signatures.
ThisBuild / mimaFailOnNoPrevious := false
lazy val apiBaselineSettings = Seq(
  mimaPreviousArtifacts := ApiCheck.releaseFor(scalaVersion.value).map(v => organization.value %% moduleName.value % v).toSet
)

// --- The product

lazy val api = projectMatrix
  .in(file("api"))
  .withId("api")
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(
    name := "scala-ee-jax-rs-api",
    // Only the classes that carry @reflect: the annotation classes and RestClient.
    reflectionScope := ReflectionScope.Annotated,
    libraryDependencies ++= Seq(
      "com.anjunar" %% "scala-ee-reflection-api" % reflectionV,
      // @Priority, the family's (10.1): the one CDI uses.
      "com.anjunar" %% "scala-ee-annotation" % annotationV
    )
  )
  .jvmPlatform(scalaVersions = Seq(scalaV), settings = apiBaselineSettings)
  .jsPlatform(scalaVersions = Seq(scalaV))

lazy val common = projectMatrix
  .in(file("common"))
  .withId("common")
  .dependsOn(api)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(name := "scala-ee-jax-rs-common", reflectionScope := ReflectionScope.Annotated)
  .jvmPlatform(scalaVersions = Seq(scalaV), settings = apiBaselineSettings)
  .jsPlatform(scalaVersions = Seq(scalaV))

lazy val client = projectMatrix
  .in(file("client"))
  .withId("client")
  .dependsOn(common)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(name := "scala-ee-jax-rs-client", reflectionScope := ReflectionScope.Annotated)
  .jvmPlatform(scalaVersions = Seq(scalaV), settings = apiBaselineSettings)
  .jsPlatform(scalaVersions = Seq(scalaV))

// Its id is not "runtime", which sbt's key parser takes for the configuration.
lazy val server = projectMatrix
  .in(file("server"))
  .withId("server")
  .dependsOn(common)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(name := "scala-ee-jax-rs", reflectionScope := ReflectionScope.Annotated)
  .jvmPlatform(scalaVersions = Seq(scalaV), settings = apiBaselineSettings)
  .jsPlatform(scalaVersions = Seq(scalaV))

lazy val json = projectMatrix
  .in(file("json"))
  .withId("json")
  .dependsOn(common)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(
    name            := "scala-ee-jax-rs-json",
    reflectionScope := ReflectionScope.Annotated,
    libraryDependencies += "com.anjunar" %% "scala-ee-json" % jsonV
  )
  .jvmPlatform(scalaVersions = Seq(scalaV), settings = apiBaselineSettings)
  .jsPlatform(scalaVersions = Seq(scalaV))

lazy val jsonMapper = projectMatrix
  .in(file("json-mapper"))
  .withId("jsonMapper")
  .dependsOn(client, json)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(
    name            := "scala-ee-jax-rs-json-mapper",
    reflectionScope := ReflectionScope.Annotated,
    libraryDependencies += "com.anjunar" %% "scala-ee-json-mapper" % jsonV
  )
  .jvmPlatform(scalaVersions = Seq(scalaV), settings = apiBaselineSettings)
  .jsPlatform(scalaVersions = Seq(scalaV))

// 1.1 (A-RS4, 7.2): parameters of the java.time types, a converter provider for the server and the client's proxies; on
// Scala.js through scala-java-time, as the JSON mapper's -time module. No 1.0 to compare its API with.
lazy val scalaJavaTime = "io.github.cquiroz" %% "scala-java-time" % "2.6.0"

lazy val time = projectMatrix
  .in(file("time"))
  .withId("time")
  .dependsOn(api)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(name := "scala-ee-jax-rs-time", reflectionScope := ReflectionScope.Annotated)
  .jvmPlatform(scalaVersions = Seq(scalaV))
  .jsPlatform(scalaVersions = Seq(scalaV), settings = Seq(libraryDependencies += scalaJavaTime))

// RS5 (12.5): object validation of a request object at stage 6, violations as a problem document.
lazy val validationV = "1.1.0"

lazy val validation = projectMatrix
  .in(file("validation"))
  .withId("validation")
  .dependsOn(json)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(
    name            := "scala-ee-jax-rs-validation",
    reflectionScope := ReflectionScope.Annotated,
    libraryDependencies += "com.anjunar" %% "scala-ee-validation" % validationV
  )
  .jvmPlatform(scalaVersions = Seq(scalaV), settings = apiBaselineSettings)
  .jsPlatform(scalaVersions = Seq(scalaV))

// RS4: the adapter to Servlet's floor (9.5, 12.2): RestServlet, its registration, SeBootstrap. Scala EE Servlet brings
// the servlet API and the HTTP core.
lazy val servletV = "1.1.0"

lazy val servlet = projectMatrix
  .in(file("servlet"))
  .withId("servlet")
  .dependsOn(server)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(
    name            := "scala-ee-jax-rs-servlet",
    reflectionScope := ReflectionScope.Annotated,
    libraryDependencies += "com.anjunar" %% "scala-ee-servlet" % servletV
  )
  .jvmPlatform(scalaVersions = Seq(scalaV), settings = apiBaselineSettings)
  .jsPlatform(scalaVersions = Seq(scalaV))

// --- The client's conformance program

/** A script without modules: the same file runs with Node.js and in a browser's page. */
lazy val scriptLinking = Seq(scalaJSUseMainModuleInitializer := true)

/** Scala.js on WebAssembly: an ES module, `.mjs` so that Node reads it as one; JSPI as in the siblings. */
lazy val wasmLinking = Seq(
  scalaJSUseMainModuleInitializer := true,
  scalaJSLinkerConfig ~= (_.withModuleKind(ModuleKind.ESModule)
    .withESFeatures(_.withESVersion(ESVersion.ES2022).withUseWebAssembly(true))
    .withOutputPatterns(OutputPatterns.fromJSFile("%s.mjs"))
    .withWasmFeatures(_.withUseJSPI(true)))
)

lazy val clientTests = projectMatrix
  .in(file("client-tests"))
  .withId("clientTests")
  .dependsOn(jsonMapper, time)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(
    name := "scala-ee-jax-rs-client-tests",
    notPublished,
    reflectionScope     := ReflectionScope.Annotated,
    Compile / mainClass := Some("com.anjunar.scalaee.rs.tests.client.Main")
  )
  .jvmPlatform(scalaVersions = Seq(scalaV), settings = Seq(run / fork := true))
  .jsPlatform(scalaVersions = Seq(scalaV), settings = scriptLinking)

// The same program linked to WebAssembly, with the one file that gives the engine JSPI's suspension.
lazy val clientTestsWasm = project
  .in(file("client-tests-wasm"))
  .dependsOn(clientTests.js(scalaV))
  .enablePlugins(ScalaJSPlugin, ScalaEeReflectionPlugin)
  .settings(
    name := "scala-ee-jax-rs-client-tests-wasm",
    notPublished,
    reflectionScope     := ReflectionScope.Annotated,
    Compile / mainClass := Some("com.anjunar.scalaee.rs.tests.client.WasmMain"),
    wasmLinking
  )

lazy val serverTests = projectMatrix
  .in(file("server-tests"))
  .withId("serverTests")
  .dependsOn(servlet, time)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(
    name := "scala-ee-jax-rs-server-tests",
    notPublished,
    reflectionScope     := ReflectionScope.Annotated,
    // RS5: with --servlet the program's requests go through the REST servlet on Servlet's test kit (Replay.scala).
    libraryDependencies ++= Seq("com.anjunar" %% "scala-ee-json" % jsonV, "com.anjunar" %% "scala-ee-servlet-testkit" % servletV),
    Compile / mainClass := Some("com.anjunar.scalaee.rs.tests.server.Main")
  )
  .jvmPlatform(scalaVersions = Seq(scalaV), settings = Seq(run / fork := true))
  .jsPlatform(scalaVersions = Seq(scalaV), settings = scriptLinking ++ Seq(scalaJSLinkerConfig ~= (_.withModuleKind(ModuleKind.CommonJSModule)), Compile / fullLinkJS / scalaJSLinkerConfig ~= (_.withSemantics(_.optimized))))

// The same program linked to WebAssembly. The floor in memory runs every turn on the caller's stack: no JSPI needed.
lazy val serverTestsWasm = project
  .in(file("server-tests-wasm"))
  .dependsOn(serverTests.js(scalaV))
  .enablePlugins(ScalaJSPlugin, ScalaEeReflectionPlugin)
  .settings(
    name := "scala-ee-jax-rs-server-tests-wasm",
    notPublished,
    reflectionScope     := ReflectionScope.Annotated,
    Compile / mainClass := Some("com.anjunar.scalaee.rs.tests.server.WasmMain"),
    wasmLinking
  )


// RS4's conformance through the servlet (servletCheck): App's resources behind SeBootstrap on the JVM's engine and on
// Node's, probed over sockets by servlet-tests/probe.mjs, each host's log compared with servlet-tests/golden/<host>.log.
lazy val servletTests = projectMatrix
  .in(file("servlet-tests"))
  .withId("servletTests")
  .dependsOn(servlet)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(
    name := "scala-ee-jax-rs-servlet-tests",
    notPublished,
    reflectionScope     := ReflectionScope.Annotated,
    Compile / mainClass := Some("com.anjunar.scalaee.rs.tests.servlet.Main")
  )
  .jvmPlatform(scalaVersions = Seq(scalaV), settings = Seq(run / fork := true))
  .jsPlatform(scalaVersions = Seq(scalaV), settings = Seq(scalaJSUseMainModuleInitializer := true, scalaJSLinkerConfig ~= (_.withModuleKind(ModuleKind.CommonJSModule))))

// RS5 (RS4's leftover): the same server linked to WebAssembly with JSPI, told it may block, so that SeBootstrap starts
// Node's engine with ServerOptions.DirectStyle and the adapter's `block` and the upload run.
lazy val servletTestsWasm = project
  .in(file("servlet-tests-wasm"))
  .dependsOn(servletTests.js(scalaV))
  .enablePlugins(ScalaJSPlugin, ScalaEeReflectionPlugin)
  .settings(
    name := "scala-ee-jax-rs-servlet-tests-wasm",
    notPublished,
    reflectionScope     := ReflectionScope.Annotated,
    Compile / mainClass := Some("com.anjunar.scalaee.rs.tests.servlet.WasmMain"),
    wasmLinking
  )


// RS4 (12.3): the CDI module, on CDI's API. The client
// proxies of the request-scoped context beans are generated here, so that an application registers no shapes of its own.
lazy val cdiV = "1.1.0"

lazy val cdi = projectMatrix
  .in(file("cdi"))
  .withId("cdi")
  .dependsOn(servlet)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(
    name                  := "scala-ee-jax-rs-cdi",
    libraryDependencies  ++= Seq("com.anjunar" %% "scala-ee-cdi-api" % cdiV, "com.anjunar" %% "scala-ee-servlet-cdi" % servletV),
    reflectionScope       := ReflectionScope.Annotated,
    reflectionProxyShapes := Seq(
      "com.anjunar.scalaee.rs.cdi.CurrentRestRequest",
      "com.anjunar.scalaee.rs.core.UriInfo",
      "com.anjunar.scalaee.rs.core.HttpHeaders",
      "com.anjunar.scalaee.rs.core.Request",
      "com.anjunar.scalaee.rs.core.SecurityContext",
      "com.anjunar.scalaee.rs.container.ResourceInfo"
    ).map(Seq(_))
  )
  .jvmPlatform(scalaVersions = Seq(scalaV), settings = apiBaselineSettings)
  .jsPlatform(scalaVersions = Seq(scalaV))

// RS5 (11.7, Q-RS18): the client with CDI, for a frontend or a service that calls others: a Client bean built from the
// ClientCustomizer beans, every @RestClient trait a bean. On CDI's API only, without the server or Servlet.
lazy val clientCdi = projectMatrix
  .in(file("client-cdi"))
  .withId("clientCdi")
  .dependsOn(client)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(
    name                 := "scala-ee-jax-rs-client-cdi",
    libraryDependencies += "com.anjunar" %% "scala-ee-cdi-api" % cdiV,
    reflectionScope      := ReflectionScope.Annotated
  )
  .jvmPlatform(scalaVersions = Seq(scalaV), settings = apiBaselineSettings)
  .jsPlatform(scalaVersions = Seq(scalaV))

// 1.2 (12.3, 12.4, C171): the check of the JSON types for `cdiValidate`. The application's feature with the mapper has
// injected dependencies, so a validation leaves it out; this module's extension builds the mapper from the beans that
// need nothing injected and lets a feature on it stand in. No 1.1 to compare its API with.
lazy val jsonMapperCdi = projectMatrix
  .in(file("json-mapper-cdi"))
  .withId("jsonMapperCdi")
  .dependsOn(cdi, jsonMapper)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(
    name                 := "scala-ee-jax-rs-json-mapper-cdi",
    reflectionScope      := ReflectionScope.Annotated,
    libraryDependencies += "com.anjunar" %% "scala-ee-json-mapper-cdi" % jsonV
  )
  .jvmPlatform(scalaVersions = Seq(scalaV))
  .jsPlatform(scalaVersions = Seq(scalaV))

// RS4's CDI conformance (cdiCheck): an application of CDI's through Servlet's test kit and its CDI integration, on HotSpot,
// a native image without metadata and Node.js (JavaScript, WebAssembly), compared with cdi-tests/golden/. Not published.
lazy val cdiTests = projectMatrix
  .in(file("cdi-tests"))
  .withId("cdiTests")
  .dependsOn(cdi, clientCdi, testkit)
  .enablePlugins(ScalaEeCdiPlugin)
  .settings(
    name                := "scala-ee-jax-rs-cdi-tests",
    notPublished,
    reflectionScope     := ReflectionScope.All,
    cdiApplication      := true,
    cdiProxyShapes      := Seq(Seq("com.anjunar.scalaee.rs.tests.cdi.Work")),
    libraryDependencies ++= Seq("com.anjunar" %% "scala-ee-servlet-cdi" % servletV, "com.anjunar" %% "scala-ee-servlet-testkit" % servletV),
    Compile / mainClass := Some("com.anjunar.scalaee.rs.tests.cdi.Main")
  )
  .jvmPlatform(scalaVersions = Seq(scalaV), settings = Seq(run / fork := true, run / javaOptions += "-Dstdout.encoding=UTF-8"))
  .jsPlatform(scalaVersions = Seq(scalaV), settings = Seq(scalaJSUseMainModuleInitializer := true, scalaJSLinkerConfig ~= (_.withModuleKind(ModuleKind.CommonJSModule))))

lazy val cdiTestsWasm = project
  .in(file("cdi-tests-wasm"))
  .dependsOn(cdiTests.js(scalaV))
  .enablePlugins(ScalaJSPlugin, ScalaEeReflectionPlugin)
  .settings(ScalaEeCdiPlugin.signatureSkeletons)
  .settings(
    name                := "scala-ee-jax-rs-cdi-tests-wasm",
    notPublished,
    reflectionScope     := ReflectionScope.Annotated,
    Compile / mainClass := Some("com.anjunar.scalaee.rs.tests.cdi.Main"),
    wasmLinking
  )

// Wrong on purpose (12.3, 18.2 RS4): a resource method whose @PathParam names no template variable. Not in the root
// aggregate, whose build would fail with it; cdiValidateCheck runs its cdiValidate and expects it to fail. Since 1.1
// also providers with injected dependencies, whose absence in the validation must not be reported (F-C2-2).
lazy val cdiBroken = project
  .in(file("cdi-broken"))
  .dependsOn(cdi.jvm(scalaV), clientCdi.jvm(scalaV))
  .enablePlugins(ScalaEeCdiPlugin)
  .settings(
    name            := "scala-ee-jax-rs-cdi-broken",
    scalaVersion    := scalaV,
    notPublished,
    reflectionScope := ReflectionScope.All,
    cdiApplication  := true
  )

// Wrong on purpose like cdi-broken (C171): results and bodies the JSON mapper cannot map, in an application whose JSON
// feature has the mapper injected. cdiValidateCheck runs its cdiValidate, which must fail with them, and its program,
// which validates the ways a mapper is made, compared with cdi-broken-json/golden/.
lazy val cdiBrokenJson = project
  .in(file("cdi-broken-json"))
  .dependsOn(jsonMapperCdi.jvm(scalaV))
  .enablePlugins(ScalaEeCdiPlugin)
  .settings(
    name                := "scala-ee-jax-rs-cdi-broken-json",
    scalaVersion        := scalaV,
    notPublished,
    reflectionScope     := ReflectionScope.All,
    cdiApplication      := true,
    // The program runs the validation bootstrap itself.
    libraryDependencies += "com.anjunar" %% "scala-ee-cdi-runtime" % cdiV,
    Compile / mainClass := Some("com.anjunar.scalaee.rs.tests.cdi.json.Main")
  )

lazy val cdiCheck         = taskKey[Unit]("RS4: the CDI module's conformance program on HotSpot, a native image and Node.js (JavaScript, WebAssembly), compared with cdi-tests/golden/.")
lazy val cdiValidateCheck = taskKey[Unit]("RS4: cdiValidate of cdi-broken fails with the resource method's problem as a CDI deployment problem.")


// RS4 (18.2): the test kit, an application on the in-memory floor and a client engine that sends to it in the process.
lazy val testkit = projectMatrix
  .in(file("testkit"))
  .withId("testkit")
  .dependsOn(server, client)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(name := "scala-ee-jax-rs-testkit", reflectionScope := ReflectionScope.Annotated)
  .jvmPlatform(scalaVersions = Seq(scalaV), settings = apiBaselineSettings)
  .jsPlatform(scalaVersions = Seq(scalaV))

lazy val testkitTests = projectMatrix
  .in(file("testkit-tests"))
  .withId("testkitTests")
  .dependsOn(testkit)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(
    name := "scala-ee-jax-rs-testkit-tests",
    notPublished,
    reflectionScope     := ReflectionScope.All,
    Compile / mainClass := Some("com.anjunar.scalaee.rs.tests.testkit.Main")
  )
  .jvmPlatform(scalaVersions = Seq(scalaV), settings = Seq(run / fork := true))
  .jsPlatform(scalaVersions = Seq(scalaV), settings = scriptLinking)

lazy val testkitTestsWasm = project
  .in(file("testkit-tests-wasm"))
  .dependsOn(testkitTests.js(scalaV))
  .enablePlugins(ScalaJSPlugin, ScalaEeReflectionPlugin)
  .settings(
    name := "scala-ee-jax-rs-testkit-tests-wasm",
    notPublished,
    reflectionScope     := ReflectionScope.Annotated,
    Compile / mainClass := Some("com.anjunar.scalaee.rs.tests.testkit.Main"),
    wasmLinking
  )

lazy val testkitCheck = taskKey[Unit]("RS4: the test kit's program on HotSpot, a native image and Node.js (JavaScript, WebAssembly), compared with testkit-tests/golden/.")

// RS5 (18.2): the mapper's glue and the validation module on the test kit, the application's BlogPostController as a
// test, the client's half, the invoker and typed links, a document of 10 MB (mapperCheck).
lazy val mapperTests = projectMatrix
  .in(file("mapper-tests"))
  .withId("mapperTests")
  .dependsOn(testkit, jsonMapper, validation)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(
    name := "scala-ee-jax-rs-mapper-tests",
    notPublished,
    reflectionScope     := ReflectionScope.All,
    Compile / mainClass := Some("com.anjunar.scalaee.rs.tests.mapper.Main"),
    libraryDependencies += "com.anjunar" %% "scala-ee-json-mapper-validation" % jsonV
  )
  .jvmPlatform(scalaVersions = Seq(scalaV), settings = Seq(run / fork := true))
  .jsPlatform(scalaVersions = Seq(scalaV), settings = scriptLinking)

lazy val mapperTestsWasm = project
  .in(file("mapper-tests-wasm"))
  .dependsOn(mapperTests.js(scalaV))
  .enablePlugins(ScalaJSPlugin, ScalaEeReflectionPlugin)
  .settings(
    name := "scala-ee-jax-rs-mapper-tests-wasm",
    notPublished,
    reflectionScope     := ReflectionScope.Annotated,
    Compile / mainClass := Some("com.anjunar.scalaee.rs.tests.mapper.Main"),
    wasmLinking
  )

lazy val mapperCheck = taskKey[Unit]("RS5: the mapper's glue and the validation module on HotSpot, a native image and Node.js (JavaScript, WebAssembly), compared with mapper-tests/golden/.")

// RS7 (18.2): the pilot. The application's blog REST module (anjunar-stack at 52314401, features/blog/rest), eleven of
// its fourteen files moved onto this server in pilot/blog-rest, on stand-ins for the platform and the domain in
// pilot/stand-ins, run by the program in pilot/tests with CDI through Servlet's test kit (pilotCheck). Evidence, not
// product: not aggregated, not published.
lazy val pilotSources = Def.setting {
  val base = (ThisBuild / baseDirectory).value / "pilot"
  Seq("blog-rest", "stand-ins", "tests").map(d => base / d / "src" / "main" / "scala")
}

lazy val pilot = projectMatrix
  .in(file("pilot"))
  .withId("pilot")
  .dependsOn(cdi, jsonMapper, validation)
  .enablePlugins(ScalaEeCdiPlugin)
  .settings(
    name                := "scala-ee-jax-rs-pilot",
    notPublished,
    reflectionScope     := ReflectionScope.All,
    cdiApplication      := true,
    Compile / unmanagedSourceDirectories ++= pilotSources.value,
    libraryDependencies ++= Seq(
      "com.anjunar" %% "scala-ee-servlet-cdi"            % servletV,
      "com.anjunar" %% "scala-ee-servlet-testkit"        % servletV,
      "com.anjunar" %% "scala-ee-json-mapper-validation" % jsonV
    ),
    Compile / mainClass := Some("com.anjunar.scalaee.rs.pilot.Main")
  )
  .jvmPlatform(scalaVersions = Seq(scalaV), settings = Seq(run / fork := true, run / javaOptions += "-Dstdout.encoding=UTF-8"))
  .jsPlatform(scalaVersions = Seq(scalaV), settings = Seq(scalaJSUseMainModuleInitializer := true, scalaJSLinkerConfig ~= (_.withModuleKind(ModuleKind.CommonJSModule))))

lazy val pilotWasm = project
  .in(file("pilot-wasm"))
  .dependsOn(pilot.js(scalaV))
  .enablePlugins(ScalaJSPlugin, ScalaEeReflectionPlugin)
  .settings(ScalaEeCdiPlugin.signatureSkeletons)
  .settings(
    name                := "scala-ee-jax-rs-pilot-wasm",
    notPublished,
    reflectionScope     := ReflectionScope.Annotated,
    Compile / mainClass := Some("com.anjunar.scalaee.rs.pilot.Main"),
    wasmLinking
  )

lazy val pilotCheck = taskKey[Unit]("RS7: the pilot, the application's blog REST module moved onto this server, on HotSpot, a native image and Node.js (JavaScript, WebAssembly), compared with pilot/golden/.")


// RS4: the bench server of B-RS1, B-RS2 and B-RS7 on the product (RS0's experiment 6 ported); rs0's exp6-bench drives
// it against RESTEasy on Undertow and the bare servlets (benchLoad, one load run at a time on this machine).
lazy val bench = projectMatrix
  .in(file("bench"))
  .withId("bench")
  .dependsOn(servlet, jsonMapper)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(
    name := "scala-ee-jax-rs-bench",
    notPublished,
    reflectionScope     := ReflectionScope.Annotated,
    Compile / mainClass := Some("com.anjunar.scalaee.rs.bench.Main")
  )
  .jvmPlatform(scalaVersions = Seq(scalaV), settings = Seq(run / fork := true))
  .jsPlatform(scalaVersions = Seq(scalaV), settings = Seq(
    scalaJSUseMainModuleInitializer := true,
    scalaJSLinkerConfig ~= (_.withModuleKind(ModuleKind.CommonJSModule)),
    Compile / fullLinkJS / scalaJSLinkerConfig ~= (_.withSemantics(_.optimized))
  ))

lazy val benchFiles = taskKey[Unit]("RS4: writes the bench server's JVM argument file and links its JavaScript, for rs0's exp6-bench (target/bench).")

// RS6, CL2's comparison of proxies with RESTEasy's (18.3): the client's traits called on HotSpot against
// spikes/resteasy-compare/client-record.mjs, as that spike's rc.client.ClientCompare calls RESTEasy's proxies over the
// same interfaces. Not published, not in the aggregate.
lazy val clientCompare = project
  .in(file("spikes/client-compare"))
  .dependsOn(jsonMapper.jvm(scalaV))
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(
    name := "scala-ee-jax-rs-client-compare",
    notPublished,
    reflectionScope     := ReflectionScope.Annotated,
    Compile / mainClass := Some("com.anjunar.scalaee.rs.compare.ClientCompare"),
    run / fork          := true
  )

// RS6, B-RS9 on WebAssembly: bench's client program alone (Brs9), so that the servlet is not linked.
lazy val benchWasm = project
  .in(file("bench-wasm"))
  .dependsOn(bench.js(scalaV))
  .enablePlugins(ScalaJSPlugin, ScalaEeReflectionPlugin)
  .settings(
    name := "scala-ee-jax-rs-bench-wasm",
    notPublished,
    reflectionScope     := ReflectionScope.Annotated,
    Compile / mainClass := Some("com.anjunar.scalaee.rs.bench.Brs9"),
    wasmLinking
  )

// RS6, B-RS6 and B-RS8 (15.2), RS0's size programs on the product: Scala.js programs a step apart, linked as a
// production bundle (fullLinkJS with the optimized semantics and the minifier; Closure off, as by default since
// Scala.js 1.21). bench/size/serverFirst and serverApp hold the application's resource classes as
// server-tests/gen-app.mjs writes them. Not published, not in the aggregate; sizeReport links and weighs them.
def sizeProject(id: String, deps: ClasspathDep[ProjectReference]*): Project =
  Project("size" + id.capitalize, file("bench") / "size" / id)
    .dependsOn(deps*)
    .enablePlugins(ScalaJSPlugin, ScalaEeReflectionPlugin)
    .settings(
      name := s"scala-ee-jax-rs-size-$id",
      notPublished,
      reflectionScope := ReflectionScope.Annotated,
      scriptLinking,
      Compile / fullLinkJS / scalaJSLinkerConfig ~= (_.withSemantics(_.optimized).withMinify(true)),
      libraryDependencies += "com.anjunar" %% "scala-ee-reflection-api" % reflectionV
    )

lazy val sizeBaseline    = sizeProject("baseline")
lazy val sizeJson        = sizeProject("json", client.js(scalaV), json.js(scalaV))
lazy val sizeMapper      = sizeProject("mapper", jsonMapper.js(scalaV))
lazy val sizeTrait       = sizeProject("trait", jsonMapper.js(scalaV))
lazy val sizeMethod      = sizeProject("method", jsonMapper.js(scalaV))
lazy val sizeServerNone  = sizeProject("serverNone", server.js(scalaV))
lazy val sizeServerOne   = sizeProject("serverOne", server.js(scalaV))
lazy val sizeServerFirst = sizeProject("serverFirst", server.js(scalaV))
lazy val sizeServerApp   = sizeProject("serverApp", server.js(scalaV))
lazy val sizeServerMapper     = sizeProject("serverMapper", jsonMapper.js(scalaV))
lazy val sizeServerNoneMapper = sizeProject("serverNoneMapper", server.js(scalaV), jsonMapper.js(scalaV))

lazy val sizeReport = taskKey[Unit]("RS6: B-RS6 and B-RS8, the programs of bench/size linked with fullLinkJS, raw and gzip, written to target/bench/size.txt.")

lazy val servletCheck = taskKey[Unit]("RS4: the REST servlet behind SeBootstrap on the JVM's engine (HotSpot, a native image) and on Node's (JavaScript, WebAssembly with DirectStyle), probed over sockets, compared with servlet-tests/golden/; and server-tests replayed through the servlet on four hosts, its differences from the floor compared with servlet-tests/golden/replay.log.")

lazy val serverCheck = taskKey[Unit]("The server's conformance program on HotSpot, as a native image and on Node.js (JavaScript, WebAssembly), compared with server-tests/golden/.")

lazy val clientCheck = taskKey[Unit]("The client against client-tests/server.mjs on HotSpot, as a native image, on Node.js (JavaScript, WebAssembly) and in a headless browser, compared with client-tests/golden/.")

lazy val product = Seq(api, common, client, server, json, jsonMapper, validation, servlet, cdi, jsonMapperCdi, clientCdi, testkit, time)

// RS7 (18.2): the published rows, the product's thirteen modules on both platforms, for publishAllLocal and
// publishAllSigned (docs/release.md).
lazy val publishedProjects = Seq(
  "api", "apiJS", "common", "commonJS", "client", "clientJS", "server", "serverJS", "json", "jsonJS",
  "jsonMapper", "jsonMapperJS", "validation", "validationJS", "servlet", "servletJS", "cdi", "cdiJS",
  "jsonMapperCdi", "jsonMapperCdiJS", "clientCdi", "clientCdiJS", "testkit", "testkitJS", "time", "timeJS"
)

// RS7 (18.2): the program that runs MiMa and TASTy-MiMa for `apiCheck` (project/ApiCheck.scala), in its own JVM, copied
// from Scala EE Servlet's S7, which copied JSON Mapper's J6 and Property's phase 5. TASTy-MiMa reads the TASTy of
// Scala 3.9 and 3.10 only with tasty-query 1.10.0, whose own TASTy needs Scala 3.10 to compile against, so the tool is
// built with 3.10.1. Not aggregated.
lazy val apiCheckTool = project
  .in(file("api-check/tool"))
  .settings(
    name         := "scala-ee-jax-rs-api-check",
    scalaVersion := "3.10.1",
    notPublished,
    libraryDependencies ++= Seq(
      "com.typesafe"  %% "mima-core"   % "1.2.1",
      "ch.epfl.scala" %% "tasty-mima"  % "1.4.1",
      "ch.epfl.scala" %% "tasty-query" % "1.10.0"
    )
  )

// The API check's self-test: two versions of one fixture, incompatible in both the class files and the TASTy.
lazy val apiFixtureV1 = project.in(file("api-check/fixtures/v1")).settings(name := "api-fixture-v1", notPublished)
lazy val apiFixtureV2 = project.in(file("api-check/fixtures/v2")).settings(name := "api-fixture-v2", notPublished)

// No run-time reflection (G-RS3): the published JARs, scanned (project/ReflectionScan.scala).
lazy val reflectionCheck = taskKey[Unit]("Reads the class files of the published JARs, both rows, and fails where one uses reflection at run time.")

lazy val root = project
  .in(file("."))
  .aggregate((product.flatMap(_.projectRefs) ++ clientTests.projectRefs ++ serverTests.projectRefs ++ servletTests.projectRefs ++ cdiTests.projectRefs ++ testkitTests.projectRefs ++ mapperTests.projectRefs ++ Seq[ProjectReference](clientTestsWasm, serverTestsWasm, servletTestsWasm, cdiTestsWasm, testkitTestsWasm, mapperTestsWasm))*)
  .settings(
    // Not the server module's name: sbt 2 derives the output directory from it.
    name := "scala-ee-jax-rs-root",
    notPublished,
    addCommandAlias("publishAllLocal", publishedProjects.map(_ + "/publishLocal").mkString(";", ";", "")),
    addCommandAlias("publishAllSigned", publishedProjects.map(_ + "/publishSigned").mkString(";", ";", "")),
    reflectionCheck := Def.uncached {
      val conv = fileConverter.value
      val jars = (Compile / packageBin).all(ScopeFilter(inProjects(publishedProjects.map(LocalProject(_))*))).value
      ReflectionScan.run(jars.map(j => conv.toPath(j).toFile), Nil, (ThisBuild / baseDirectory).value / "target" / "reflection-scan.txt", streams.value.log)
    },
    // RS7 (18.2): MiMa and TASTy-MiMa: the self-test, each published module against itself, against SCALA_EE_API_BASELINE.
    ApiCheck.apiCheck := Def.uncached {
      val conv = fileConverter.value
      val log  = streams.value.log
      def files(cp: Classpath): Seq[File] = cp.map(e => conv.toPath(e.data).toFile)
      val tool = files((apiCheckTool / Runtime / fullClasspath).value)
      val _    = (apiFixtureV1 / Compile / compile).value
      val __   = (apiFixtureV2 / Compile / compile).value
      val out  = (ThisBuild / baseDirectory).value / "target" / "rs7" / "api"
      // What is not API (the internal packages, the common module, private[rs] and the like): api-check/exclusions.txt.
      // The fixture is compared without it, so that the self-test sees every difference.
      val notApi   = ApiCheck.exclusions((ThisBuild / baseDirectory).value / "api-check" / "exclusions.txt")
      val selfTest = ApiCheck.compare(tool, "fixture", (apiFixtureV1 / Compile / classDirectory).value,
        (apiFixtureV2 / Compile / classDirectory).value, files((apiFixtureV1 / Compile / dependencyClasspath).value), Nil, out, log)
      val modules = Seq(
        ("api", (api.jvm(scalaV) / Compile / compile).value, (api.jvm(scalaV) / Compile / classDirectory).value,
          files((api.jvm(scalaV) / Compile / dependencyClasspath).value), (api.jvm(scalaV) / mimaPreviousClassfiles).value.values.toSeq),
        ("common", (common.jvm(scalaV) / Compile / compile).value, (common.jvm(scalaV) / Compile / classDirectory).value,
          files((common.jvm(scalaV) / Compile / dependencyClasspath).value), (common.jvm(scalaV) / mimaPreviousClassfiles).value.values.toSeq),
        ("client", (client.jvm(scalaV) / Compile / compile).value, (client.jvm(scalaV) / Compile / classDirectory).value,
          files((client.jvm(scalaV) / Compile / dependencyClasspath).value), (client.jvm(scalaV) / mimaPreviousClassfiles).value.values.toSeq),
        ("server", (server.jvm(scalaV) / Compile / compile).value, (server.jvm(scalaV) / Compile / classDirectory).value,
          files((server.jvm(scalaV) / Compile / dependencyClasspath).value), (server.jvm(scalaV) / mimaPreviousClassfiles).value.values.toSeq),
        ("json", (json.jvm(scalaV) / Compile / compile).value, (json.jvm(scalaV) / Compile / classDirectory).value,
          files((json.jvm(scalaV) / Compile / dependencyClasspath).value), (json.jvm(scalaV) / mimaPreviousClassfiles).value.values.toSeq),
        ("json-mapper", (jsonMapper.jvm(scalaV) / Compile / compile).value, (jsonMapper.jvm(scalaV) / Compile / classDirectory).value,
          files((jsonMapper.jvm(scalaV) / Compile / dependencyClasspath).value), (jsonMapper.jvm(scalaV) / mimaPreviousClassfiles).value.values.toSeq),
        ("validation", (validation.jvm(scalaV) / Compile / compile).value, (validation.jvm(scalaV) / Compile / classDirectory).value,
          files((validation.jvm(scalaV) / Compile / dependencyClasspath).value), (validation.jvm(scalaV) / mimaPreviousClassfiles).value.values.toSeq),
        ("servlet", (servlet.jvm(scalaV) / Compile / compile).value, (servlet.jvm(scalaV) / Compile / classDirectory).value,
          files((servlet.jvm(scalaV) / Compile / dependencyClasspath).value), (servlet.jvm(scalaV) / mimaPreviousClassfiles).value.values.toSeq),
        ("cdi", (cdi.jvm(scalaV) / Compile / compile).value, (cdi.jvm(scalaV) / Compile / classDirectory).value,
          files((cdi.jvm(scalaV) / Compile / dependencyClasspath).value), (cdi.jvm(scalaV) / mimaPreviousClassfiles).value.values.toSeq),
        ("client-cdi", (clientCdi.jvm(scalaV) / Compile / compile).value, (clientCdi.jvm(scalaV) / Compile / classDirectory).value,
          files((clientCdi.jvm(scalaV) / Compile / dependencyClasspath).value), (clientCdi.jvm(scalaV) / mimaPreviousClassfiles).value.values.toSeq),
        ("testkit", (testkit.jvm(scalaV) / Compile / compile).value, (testkit.jvm(scalaV) / Compile / classDirectory).value,
          files((testkit.jvm(scalaV) / Compile / dependencyClasspath).value), (testkit.jvm(scalaV) / mimaPreviousClassfiles).value.values.toSeq),
        // Since 1.1: no release to compare with.
        ("time", (time.jvm(scalaV) / Compile / compile).value, (time.jvm(scalaV) / Compile / classDirectory).value,
          files((time.jvm(scalaV) / Compile / dependencyClasspath).value), Seq.empty[File]),
        // Since 1.2, the same.
        ("json-mapper-cdi", (jsonMapperCdi.jvm(scalaV) / Compile / compile).value, (jsonMapperCdi.jvm(scalaV) / Compile / classDirectory).value,
          files((jsonMapperCdi.jvm(scalaV) / Compile / dependencyClasspath).value), Seq.empty[File])
      )
      val same     = modules.map { case (n, _, dir, cp, _) => ApiCheck.compare(tool, s"$n-itself", dir, dir, cp, notApi, out, log) }
      // A released JAR without what Reflection's plug-in generates (ApiCheck.withoutGenerated, Servlet's F-S7-2).
      val released = modules.flatMap { case (n, _, dir, cp, prev) =>
        prev.map(f => ApiCheck.compare(tool, s"$n-release", ApiCheck.withoutGenerated(f, out / "baseline" / n), dir, cp, notApi, out, log))
      }
      ApiCheck.report(selfTest, same, released, notApi, scalaVersion.value, out, log)
    },
    servletCheck := Def.uncached {
      val log    = streams.value.log
      val conv   = fileConverter.value
      val base   = (ThisBuild / baseDirectory).value
      val jvmCp  = (servletTests.jvm(scalaV) / Runtime / fullClasspath).value.map(e => conv.toPath(e.data).toFile)
      val _      = (servletTests.js(scalaV) / Compile / fastLinkJS).value
      val jsDir  = (servletTests.js(scalaV) / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value
      val _       = (servletTestsWasm / Compile / fastLinkJS).value
      val wasmDir = (servletTestsWasm / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value
      val golden = base / "servlet-tests" / "golden"
      val out    = base / "target" / "conformance" / "servlet"
      IO.createDirectory(out)
      val javaExe = (file(sys.props("java.home")) / "bin" / "java").getAbsolutePath
      val probe = (base / "servlet-tests" / "probe.mjs").getAbsolutePath
      val mainClass = "com.anjunar.scalaee.rs.tests.servlet.Main"
      // RS5: the JVM's server as a native image without metadata, unless SCALA_EE_SKIP_NATIVE_IMAGE is set.
      val image = if (sys.env.contains("SCALA_EE_SKIP_NATIVE_IMAGE")) None else Some(Conformance.nativeImage(jvmCp, mainClass, out, log))
      val hosts = Seq(
        "jvm"           -> Seq(javaExe, "-cp", jvmCp.mkString(java.io.File.pathSeparator), mainClass),
        "js-javascript" -> Seq("node", (jsDir / "main.js").getAbsolutePath),
        "js-wasm"       -> Seq("node", (wasmDir / "main.mjs").getAbsolutePath)
      ) ++ image.map(exe => "native-image" -> Seq(exe.getAbsolutePath))
      val update = sys.env.contains("SCALA_EE_UPDATE_GOLDEN")
      val failed = hosts.flatMap { case (host, command) =>
        val err    = new StringBuilder
        val text   = scala.sys.process.Process(Seq("node", probe) ++ command, base).!!(scala.sys.process.ProcessLogger(_ => (), l => err.append(l).append('\n')))
        val logged = out / s"$host.log"
        IO.write(logged, text)
        if (err.nonEmpty) IO.write(out / s"$host.stderr", err.toString)
        val expected = golden / s"$host.log"
        if (!expected.exists && update) { IO.copyFile(logged, expected); log.info(s"servletCheck: wrote $expected"); None }
        else if (!expected.exists) { log.error(s"servletCheck: $host has no golden file $expected"); Some(host) }
        else if (IO.read(expected).replace("\r\n", "\n").trim != text.replace("\r\n", "\n").trim) { log.error(s"servletCheck: $host differs from $expected (see $logged)"); Some(host) }
        else { log.info(s"servletCheck: $host identical to its golden file (${text.linesIterator.count(_.startsWith("==="))} scenarios)"); None }
      }
      // RS5 (RS4's leftover): server-tests' program with --servlet, every request it sends whole through the REST servlet
      // on Servlet's test kit; its sections compared with server-tests' golden files, the floor's, and the differences
      // with servlet-tests/golden/replay.log, the same on every host.
      val replayCp   = (serverTests.jvm(scalaV) / Runtime / fullClasspath).value.map(e => conv.toPath(e.data).toFile)
      val _          = (serverTests.js(scalaV) / Compile / fastLinkJS).value
      val replayJs   = (serverTests.js(scalaV) / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value
      val _          = (serverTestsWasm / Compile / fastLinkJS).value
      val replayWasm = (serverTestsWasm / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value
      val replayMain = "com.anjunar.scalaee.rs.tests.server.Main"
      val replayOut  = out / "replay"
      IO.createDirectory(replayOut)
      val replayArgs = replayOut / "jvm.args"
      IO.write(replayArgs, Seq("-cp", replayCp.mkString(java.io.File.pathSeparator), replayMain).map(a => "\"" + a.replace("\\", "\\\\") + "\"").mkString("\n"))
      val replayImage = if (sys.env.contains("SCALA_EE_SKIP_NATIVE_IMAGE")) None else Some(Conformance.nativeImage(replayCp, replayMain, replayOut, log))
      val replays = Seq(
        "jvm"           -> Seq(javaExe, "@" + replayArgs.getAbsolutePath, "--servlet"),
        "js-javascript" -> Seq("node", (replayJs / "main.js").getAbsolutePath, "--servlet"),
        "js-wasm"       -> Seq("node", (replayWasm / "main.mjs").getAbsolutePath, "--servlet")
      ) ++ replayImage.map(exe => "native-image" -> Seq(exe.getAbsolutePath, "--servlet"))
      val replayGolden = golden / "replay.log"
      val replayFailed = replays.flatMap { case (host, command) =>
        val err   = new StringBuilder
        val text  = scala.sys.process.Process(command, base).!!(scala.sys.process.ProcessLogger(_ => (), l => err.append(l).append('\n')))
        IO.write(replayOut / s"$host.log", text)
        if (err.nonEmpty) IO.write(replayOut / s"$host.stderr", err.toString)
        val lines       = text.replace("\r\n", "\n").linesIterator.toVector
        val differences = Conformance.replayDifferences(lines, base / "server-tests" / "golden")
        val report      = replayOut / s"replay-$host.log"
        IO.write(report, differences.mkString("", "\n", "\n"))
        val scenarios = lines.count(_.startsWith("=== "))
        val fails     = lines.count(_.contains("FAIL"))
        if (!replayGolden.exists && update) { IO.copyFile(report, replayGolden); log.info(s"servletCheck: wrote $replayGolden"); None }
        else if (!replayGolden.exists) { log.error(s"servletCheck: no golden file $replayGolden"); Some(host) }
        else if (fails > 0) { log.error(s"servletCheck: the replay on $host has $fails lines with FAIL (see ${replayOut / s"$host.log"})"); Some(host) }
        else if (IO.read(replayGolden).replace("\r\n", "\n").trim != differences.mkString("\n").trim) { log.error(s"servletCheck: the replay on $host differs from $replayGolden (see $report)"); Some(host) }
        else { log.info(s"servletCheck: the replay on $host: $scenarios scenarios, ${lines.size} lines, ${differences.count(_.startsWith("=== "))} sections differ from the floor's as $replayGolden says"); None }
      }
      if (failed.nonEmpty || replayFailed.nonEmpty) sys.error(s"servletCheck failed on ${(failed ++ replayFailed.map("replay " + _)).mkString(", ")}")
    },
    cdiCheck := Def.uncached {
      val conv    = fileConverter.value
      val base    = (ThisBuild / baseDirectory).value
      val jvmCp   = (cdiTests.jvm(scalaV) / Runtime / fullClasspath).value.map(e => conv.toPath(e.data).toFile)
      val _       = (cdiTests.js(scalaV) / Compile / fastLinkJS).value
      val jsDir   = (cdiTests.js(scalaV) / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value
      val _       = (cdiTestsWasm / Compile / fastLinkJS).value
      val wasmDir = (cdiTestsWasm / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value
      Conformance.run(
        jvmCp,
        "com.anjunar.scalaee.rs.tests.cdi.Main",
        Seq("js-javascript" -> jsDir / "main.js", "js-wasm" -> wasmDir / "main.mjs"),
        sys.env.get("SCALA_EE_SKIP_NATIVE_IMAGE").isEmpty,
        base / "cdi-tests" / "golden",
        base / "target" / "conformance" / "cdi",
        streams.value.log,
        title = "Scala EE JAX-RS CDI conformance (12.3): the CDI module through Servlet's test kit and CDI integration, on four hosts, compared with cdi-tests/golden/"
      )
    },
    cdiValidateCheck := Def.uncached {
      val log    = streams.value.log
      val result = (cdiBroken / cdiValidate).result.value
      val out    = (ThisBuild / baseDirectory).value / "target" / "conformance" / "cdi-validate" / "result.txt"
      result match {
        case Result.Value(problems) => sys.error("cdiValidateCheck: cdiValidate of cdi-broken passed: " + problems.mkString("; "))
        case Result.Inc(inc) =>
          val text     = Incomplete.allExceptions(inc).map(_.getMessage).mkString("\n")
          val expected = Seq("Broken.read", "'missing'", "WrongContract's calls", "Sounds.quiet: no body writer writes the result of type Silence")
          // F-C2-2: what only the providers with injected dependencies serve, which the validation leaves out, and the
          // converters of the client's customizers.
          val unexpected = Seq("which no converter makes", "entity parameter 'listener'", "entity parameter 'audio'", "of type Audio", "TunerContract")
          IO.write(out, text + "\n")
          val missing = expected.filterNot(text.contains)
          if (missing.nonEmpty) sys.error("cdiValidateCheck: cdiValidate failed, but without " + missing.mkString(", ") + "; see " + out)
          val wrong = unexpected.filter(text.contains)
          if (wrong.nonEmpty) sys.error("cdiValidateCheck: cdiValidate reported what a left-out provider serves: " + wrong.mkString(", ") + "; see " + out)
          log.info(s"[cdi] cdiValidate of cdi-broken fails as expected, with the resource method's problem, the contract's and the one no left-out provider serves ($out)")
      }
      // C171: the types the JSON mapper cannot map, with the mapper's feature left out and one standing in for it.
      val json = (cdiBrokenJson / cdiValidate).result.value
      val conv = fileConverter.value
      val base = (ThisBuild / baseDirectory).value
      val cp   = (cdiBrokenJson / Runtime / fullClasspath).value.map(e => conv.toPath(e.data).toFile)
      json match {
        case Result.Value(problems) => sys.error("cdiValidateCheck: cdiValidate of cdi-broken-json passed: " + problems.mkString("; "))
        case Result.Inc(inc) =>
          val text     = Incomplete.allExceptions(inc).map(_.getMessage).mkString("\n")
          val expected = Seq(
            "DraftController.wrongView: the view DraftId does not resolve: Draft.text",
            "DraftController.wrongList: the mapper cannot write its result (Page[Draft]): Draft.text: no JSON form for StringBuilder",
            "the same in DraftController.wrongRead, DraftController.wrongBody, WrongCrud."
          )
          val unexpected = Seq("Card", "Letter", "Ink", "EntityLoader", "no body writer")
          val file       = base / "target" / "conformance" / "cdi-validate" / "json-types.txt"
          IO.write(file, text + "\n")
          val missing = expected.filterNot(text.contains)
          if (missing.nonEmpty) sys.error("cdiValidateCheck: cdiValidate of cdi-broken-json failed, but without " + missing.mkString(", ") + "; see " + file)
          val wrong = unexpected.filter(text.contains)
          if (wrong.nonEmpty) sys.error("cdiValidateCheck: cdiValidate of cdi-broken-json reported what is right: " + wrong.mkString(", ") + "; see " + file)
          log.info(s"[cdi] cdiValidate of cdi-broken-json fails as expected, with the types the JSON mapper cannot map ($file)")
      }
      Conformance.run(
        cp,
        "com.anjunar.scalaee.rs.tests.cdi.json.Main",
        Seq.empty,
        false,
        base / "cdi-broken-json" / "golden",
        base / "target" / "conformance" / "cdi-json",
        log,
        title = "Scala EE JAX-RS, the JSON types in a validation bootstrap (12.3, 12.4, C171): the ways an application gives the mapper its settings, compared with cdi-broken-json/golden/"
      )
    },
    testkitCheck := Def.uncached {
      val conv    = fileConverter.value
      val base    = (ThisBuild / baseDirectory).value
      val jvmCp   = (testkitTests.jvm(scalaV) / Runtime / fullClasspath).value.map(e => conv.toPath(e.data).toFile)
      val _       = (testkitTests.js(scalaV) / Compile / fastLinkJS).value
      val jsDir   = (testkitTests.js(scalaV) / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value
      val _       = (testkitTestsWasm / Compile / fastLinkJS).value
      val wasmDir = (testkitTestsWasm / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value
      Conformance.run(
        jvmCp,
        "com.anjunar.scalaee.rs.tests.testkit.Main",
        Seq("js-javascript" -> jsDir / "main.js", "js-wasm" -> wasmDir / "main.mjs"),
        sys.env.get("SCALA_EE_SKIP_NATIVE_IMAGE").isEmpty,
        base / "testkit-tests" / "golden",
        base / "target" / "conformance" / "testkit",
        streams.value.log,
        title = "Scala EE JAX-RS test kit (18.2 RS4): an application on the in-memory floor and a client on it, on four hosts, compared with testkit-tests/golden/"
      )
    },
    mapperCheck := Def.uncached {
      val conv    = fileConverter.value
      val base    = (ThisBuild / baseDirectory).value
      val jvmCp   = (mapperTests.jvm(scalaV) / Runtime / fullClasspath).value.map(e => conv.toPath(e.data).toFile)
      val _       = (mapperTests.js(scalaV) / Compile / fastLinkJS).value
      val jsDir   = (mapperTests.js(scalaV) / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value
      val _       = (mapperTestsWasm / Compile / fastLinkJS).value
      val wasmDir = (mapperTestsWasm / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value
      Conformance.run(
        jvmCp,
        "com.anjunar.scalaee.rs.tests.mapper.Main",
        Seq("js-javascript" -> jsDir / "main.js", "js-wasm" -> wasmDir / "main.mjs"),
        sys.env.get("SCALA_EE_SKIP_NATIVE_IMAGE").isEmpty,
        base / "mapper-tests" / "golden",
        base / "target" / "conformance" / "mapper",
        streams.value.log,
        title = "Scala EE JAX-RS RS5: the mapper's glue, validation, the client's half, the invoker and links on the test kit, on four hosts, compared with mapper-tests/golden/"
      )
    },
    pilotCheck := Def.uncached {
      val conv    = fileConverter.value
      val base    = (ThisBuild / baseDirectory).value
      val jvmCp   = (pilot.jvm(scalaV) / Runtime / fullClasspath).value.map(e => conv.toPath(e.data).toFile)
      val _       = (pilot.js(scalaV) / Compile / fastLinkJS).value
      val jsDir   = (pilot.js(scalaV) / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value
      val _       = (pilotWasm / Compile / fastLinkJS).value
      val wasmDir = (pilotWasm / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value
      Conformance.run(
        jvmCp,
        "com.anjunar.scalaee.rs.pilot.Main",
        Seq("js-javascript" -> jsDir / "main.js", "js-wasm" -> wasmDir / "main.mjs"),
        sys.env.get("SCALA_EE_SKIP_NATIVE_IMAGE").isEmpty,
        base / "pilot" / "golden",
        base / "target" / "conformance" / "pilot",
        streams.value.log,
        title = "Scala EE JAX-RS RS7 pilot: the application's blog REST module on this server with CDI, on four hosts, compared with pilot/golden/"
      )
    },
    sizeReport := Def.uncached {
      val linked = Seq(
        "baseline"    -> (sizeBaseline / Compile / fullLinkJS / scalaJSLinkerOutputDirectory).value,
        "json"        -> (sizeJson / Compile / fullLinkJS / scalaJSLinkerOutputDirectory).value,
        "mapper"      -> (sizeMapper / Compile / fullLinkJS / scalaJSLinkerOutputDirectory).value,
        "trait"       -> (sizeTrait / Compile / fullLinkJS / scalaJSLinkerOutputDirectory).value,
        "method"      -> (sizeMethod / Compile / fullLinkJS / scalaJSLinkerOutputDirectory).value,
        "serverNone"  -> (sizeServerNone / Compile / fullLinkJS / scalaJSLinkerOutputDirectory).value,
        "serverOne"   -> (sizeServerOne / Compile / fullLinkJS / scalaJSLinkerOutputDirectory).value,
        "serverFirst" -> (sizeServerFirst / Compile / fullLinkJS / scalaJSLinkerOutputDirectory).value,
        "serverApp"   -> (sizeServerApp / Compile / fullLinkJS / scalaJSLinkerOutputDirectory).value,
        "serverMapper"     -> (sizeServerMapper / Compile / fullLinkJS / scalaJSLinkerOutputDirectory).value,
        "serverNoneMapper" -> (sizeServerNoneMapper / Compile / fullLinkJS / scalaJSLinkerOutputDirectory).value
      )
      val _ = Seq(
        (sizeBaseline / Compile / fullLinkJS).value, (sizeJson / Compile / fullLinkJS).value, (sizeMapper / Compile / fullLinkJS).value,
        (sizeTrait / Compile / fullLinkJS).value, (sizeMethod / Compile / fullLinkJS).value, (sizeServerNone / Compile / fullLinkJS).value,
        (sizeServerOne / Compile / fullLinkJS).value, (sizeServerFirst / Compile / fullLinkJS).value, (sizeServerApp / Compile / fullLinkJS).value,
        (sizeServerMapper / Compile / fullLinkJS).value, (sizeServerNoneMapper / Compile / fullLinkJS).value
      )
      def gzip(f: File): Long = {
        val bytes = new java.io.ByteArrayOutputStream
        val z     = new java.util.zip.GZIPOutputStream(bytes)
        z.write(IO.readBytes(f))
        z.close()
        bytes.size.toLong
      }
      val size = linked.map { case (id, dir) => id -> ((dir / "main.js").length, gzip(dir / "main.js")) }.toMap
      // Written with a dot whatever the build's locale.
      def kib(bytes: Long): String = "%.1f".formatLocal(java.util.Locale.ROOT, bytes.toDouble / 1024.0)
      def kib2(bytes: Double): String = "%.2f".formatLocal(java.util.Locale.ROOT, bytes / 1024.0)
      def row(id: String, label: String, before: String): String = {
        val (raw, gz) = size(id)
        val step = if (before.isEmpty) "" else s" (+${kib(gz - size(before)._2)})"
        f"$label%-46s ${kib(raw)}%9s KiB raw ${kib(gz)}%8s KiB gzip$step"
      }
      def gz(id: String): Long = size(id)._2
      val lines = Seq(
        "B-RS8: the client in a browser program, fullLinkJS, gzip (java.util.zip, default level)",
        row("baseline", "baseline: a line and a Future", ""),
        row("json", "the fluent API with the JSON tree", "baseline"),
        row("mapper", "+ the mapper with permitAll, one entity", "json"),
        row("trait", "+ one @RestClient trait with one method", "mapper"),
        row("method", "+ a second method", "trait"),
        "",
        "B-RS6: the server's runtime in a Scala.js program, fullLinkJS, gzip",
        row("baseline", "baseline: a line and a Future", ""),
        row("serverNone", "the runtime, no resource class", "baseline"),
        row("serverOne", "+ one class with one method", "serverNone"),
        row("serverFirst", "117 classes, one method each", "serverNone"),
        row("serverApp", "117 classes, 486 methods", "serverFirst"),
        row("serverMapper", "the mapper alone, write and read", "baseline"),
        row("serverNoneMapper", "the runtime beside the mapper", "serverMapper"),
        s"per resource class with its first method ((first - none) / 117): ${kib2((gz("serverFirst") - gz("serverNone")) / 117.0)} KiB gzip",
        s"per further resource method ((app - first) / 369): ${kib2((gz("serverApp") - gz("serverFirst")) / 369.0)} KiB gzip",
        s"the runtime's own share beside the mapper (noneMapper - mapper): ${kib(gz("serverNoneMapper") - gz("serverMapper"))} KiB gzip",
        s"the application's 117 classes and 486 methods (app - none): ${kib(gz("serverApp") - gz("serverNone"))} KiB gzip"
      )
      val out = (ThisBuild / baseDirectory).value / "target" / "bench" / "size.txt"
      IO.write(out, lines.mkString("", "\n", "\n"))
      lines.foreach(l => streams.value.log.info("[size] " + l))
    },
    benchFiles := Def.uncached {
      val conv  = fileConverter.value
      val out   = (ThisBuild / baseDirectory).value / "target" / "bench"
      val cp    = (bench.jvm(scalaV) / Runtime / fullClasspath).value.map(e => conv.toPath(e.data).toFile)
      val _     = (bench.js(scalaV) / Compile / fullLinkJS).value
      val jsDir = (bench.js(scalaV) / Compile / fullLinkJS / scalaJSLinkerOutputDirectory).value
      IO.createDirectory(out)
      val args = Seq("-cp", cp.map(_.getAbsolutePath).mkString(java.io.File.pathSeparator), "com.anjunar.scalaee.rs.bench.Main")
      IO.write(out / "bench-jvm.args", args.map(a => "\"" + a.replace("\\", "\\\\") + "\"").mkString("\n"))
      IO.write(out / "bench-js.path", (jsDir / "main.js").getAbsolutePath)
      streams.value.log.info(s"benchFiles: ${out / "bench-jvm.args"}, ${jsDir / "main.js"}")
    },
    serverCheck := Def.uncached {
      val conv    = fileConverter.value
      val base    = (ThisBuild / baseDirectory).value
      val jvmCp   = (serverTests.jvm(scalaV) / Runtime / fullClasspath).value.map(e => conv.toPath(e.data).toFile)
      val _       = (serverTests.js(scalaV) / Compile / fastLinkJS).value
      val jsDir   = (serverTests.js(scalaV) / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value
      val _       = (serverTestsWasm / Compile / fastLinkJS).value
      val wasmDir = (serverTestsWasm / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value
      Conformance.run(
        jvmCp,
        "com.anjunar.scalaee.rs.tests.server.Main",
        Seq("js-javascript" -> jsDir / "main.js", "js-wasm" -> wasmDir / "main.mjs"),
        sys.env.get("SCALA_EE_SKIP_NATIVE_IMAGE").isEmpty,
        base / "server-tests" / "golden",
        base / "target" / "conformance" / "server",
        streams.value.log,
        title = "Scala EE JAX-RS server conformance: resources, parameters, results, deployment and experiment 5's corpus on the in-memory floor, on four hosts, compared with server-tests/golden/"
      )
    },
    clientCheck := Def.uncached {
      val log     = streams.value.log
      val conv    = fileConverter.value
      val base    = (ThisBuild / baseDirectory).value
      val out     = base / "target" / "conformance" / "client"
      val jvmCp   = (clientTests.jvm(scalaV) / Runtime / fullClasspath).value.map(e => conv.toPath(e.data).toFile)
      val _       = (clientTests.js(scalaV) / Compile / fastLinkJS).value
      val jsDir   = (clientTests.js(scalaV) / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value
      val _       = (clientTestsWasm / Compile / fastLinkJS).value
      val wasmDir = (clientTestsWasm / Compile / fastLinkJS / scalaJSLinkerOutputDirectory).value
      // A key and a certificate for the server's TLS port, made once with the JDK's keytool. Test values of this build.
      val tls = out / "tls"
      val p12 = tls / "server.p12"
      val pem = tls / "server.pem"
      if (!p12.exists || !pem.exists) {
        IO.delete(tls)
        IO.createDirectory(tls)
        val keytool = (file(sys.props("java.home")) / "bin" / "keytool").getAbsolutePath
        val quiet   = scala.sys.process.ProcessLogger(_ => (), _ => ())
        val made = scala.sys.process.Process(Seq(keytool, "-genkeypair", "-alias", "conformance", "-keyalg", "RSA", "-keysize", "2048", "-validity", "365",
          "-storetype", "PKCS12", "-keystore", p12.getAbsolutePath, "-storepass", "changeit", "-dname", "CN=127.0.0.1", "-ext", "SAN=IP:127.0.0.1")).!(quiet)
        val exported = scala.sys.process.Process(Seq(keytool, "-exportcert", "-rfc", "-alias", "conformance", "-keystore", p12.getAbsolutePath,
          "-storepass", "changeit", "-file", pem.getAbsolutePath)).!(quiet)
        if (made != 0 || exported != 0) sys.error("clientCheck: keytool did not make the server's key and certificate")
      }
      // Playwright is scalajs-ui's installation, beside this repository; SCALA_EE_PLAYWRIGHT_HOME names another.
      val playwright = sys.env.getOrElse("SCALA_EE_PLAYWRIGHT_HOME", (base.getParentFile / "scalajs-ui").getAbsolutePath)
      Conformance.run(
        jvmCp,
        "com.anjunar.scalaee.rs.tests.client.Main",
        Seq("js-javascript" -> jsDir / "main.js", "js-wasm" -> wasmDir / "main.mjs"),
        sys.env.get("SCALA_EE_SKIP_NATIVE_IMAGE").isEmpty,
        base / "client-tests" / "golden",
        out,
        log,
        title = "Scala EE JAX-RS client conformance: the client against client-tests/server.mjs on five hosts, its log per scenario compared with client-tests/golden/",
        extra = Seq("browser" -> Seq("node", (base / "client-tests" / "browser-run.mjs").getAbsolutePath, playwright)),
        beside = Some(Seq("node", (base / "client-tests" / "server.mjs").getAbsolutePath, (jsDir / "main.js").getAbsolutePath, p12.getAbsolutePath, pem.getAbsolutePath) -> Seq(47811, 47812, 47813, 47814))
      )
    }
  )
