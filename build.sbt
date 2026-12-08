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
// Scala EE Reflection 1.0.0, scala-ee-json and scala-ee-json-mapper 1.0.0-SNAPSHOT come from the local Ivy repository
// until the family is on Maven Central (4.4); the mapper was published there with the owner's OK on 2026-12-07.

import org.scalajs.linker.interface.{ESVersion, ModuleKind, OutputPatterns}

lazy val scalaV      = "3.9.0"
lazy val reflectionV = "1.0.0"
lazy val jsonV       = "1.0.0-SNAPSHOT"
lazy val annotationV = "1.0.0-SNAPSHOT"

ThisBuild / organization         := "com.anjunar"
ThisBuild / organizationName     := "Anjunar"
ThisBuild / organizationHomepage := Some(uri("https://github.com/anjunar"))
ThisBuild / version              := "1.0.0-SNAPSHOT"
ThisBuild / versionScheme        := Some("early-semver")
ThisBuild / scalaVersion         := scalaV
ThisBuild / licenses             := List(License.MIT)
ThisBuild / scalacOptions ++= Seq("-deprecation", "-feature", "-unchecked")

lazy val notPublished = Seq(publish / skip := true)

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
  .jvmPlatform(scalaVersions = Seq(scalaV))
  .jsPlatform(scalaVersions = Seq(scalaV))

lazy val common = projectMatrix
  .in(file("common"))
  .withId("common")
  .dependsOn(api)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(name := "scala-ee-jax-rs-common", reflectionScope := ReflectionScope.Annotated)
  .jvmPlatform(scalaVersions = Seq(scalaV))
  .jsPlatform(scalaVersions = Seq(scalaV))

lazy val client = projectMatrix
  .in(file("client"))
  .withId("client")
  .dependsOn(common)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(name := "scala-ee-jax-rs-client", reflectionScope := ReflectionScope.Annotated)
  .jvmPlatform(scalaVersions = Seq(scalaV))
  .jsPlatform(scalaVersions = Seq(scalaV))

// Its id is not "runtime", which sbt's key parser takes for the configuration.
lazy val server = projectMatrix
  .in(file("server"))
  .withId("server")
  .dependsOn(common)
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(name := "scala-ee-jax-rs", reflectionScope := ReflectionScope.Annotated)
  .jvmPlatform(scalaVersions = Seq(scalaV))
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
  .jvmPlatform(scalaVersions = Seq(scalaV))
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
  .jvmPlatform(scalaVersions = Seq(scalaV))
  .jsPlatform(scalaVersions = Seq(scalaV))

// RS5 (12.5): object validation of a request object at stage 6, violations as a problem document. Scala EE Validation
// from the local Ivy repository.
lazy val validationV = "1.0.0-SNAPSHOT"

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
  .jvmPlatform(scalaVersions = Seq(scalaV))
  .jsPlatform(scalaVersions = Seq(scalaV))

// RS4: the adapter to Servlet's floor (9.5, 12.2): RestServlet, its registration, SeBootstrap. Scala EE Servlet from the
// local Ivy repository (its S6), which brings the servlet API and the HTTP core.
lazy val servletV = "1.0.0-SNAPSHOT"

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
  .jvmPlatform(scalaVersions = Seq(scalaV))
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
  .dependsOn(jsonMapper)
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
  .dependsOn(servlet)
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


// RS4 (12.3): the CDI module, on CDI's API from the local Ivy repository until the family is on Maven Central. The client
// proxies of the request-scoped context beans are generated here, so that an application registers no shapes of its own.
lazy val cdiV = "1.0.0-SNAPSHOT"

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
  .jvmPlatform(scalaVersions = Seq(scalaV))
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
  .jvmPlatform(scalaVersions = Seq(scalaV))
  .jsPlatform(scalaVersions = Seq(scalaV))

// RS4's CDI conformance (cdiCheck): an application of CDI's through Servlet's test kit and its CDI integration, on HotSpot,
// a native image without metadata and Node.js (JavaScript, WebAssembly), compared with cdi-tests/golden/. Not published.
lazy val cdiTests = projectMatrix
  .in(file("cdi-tests"))
  .withId("cdiTests")
  .dependsOn(cdi, clientCdi)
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
// aggregate, whose build would fail with it; cdiValidateCheck runs its cdiValidate and expects it to fail.
lazy val cdiBroken = project
  .in(file("cdi-broken"))
  .dependsOn(cdi.jvm(scalaV))
  .enablePlugins(ScalaEeCdiPlugin)
  .settings(
    name            := "scala-ee-jax-rs-cdi-broken",
    scalaVersion    := scalaV,
    notPublished,
    reflectionScope := ReflectionScope.All,
    cdiApplication  := true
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
  .jvmPlatform(scalaVersions = Seq(scalaV))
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
// test, the client's half, the experimental invoker and links, a document of 10 MB (mapperCheck).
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

lazy val product = Seq(api, common, client, server, json, jsonMapper, validation, servlet, cdi, clientCdi, testkit)

lazy val root = project
  .in(file("."))
  .aggregate((product.flatMap(_.projectRefs) ++ clientTests.projectRefs ++ serverTests.projectRefs ++ servletTests.projectRefs ++ cdiTests.projectRefs ++ testkitTests.projectRefs ++ mapperTests.projectRefs ++ Seq[ProjectReference](clientTestsWasm, serverTestsWasm, servletTestsWasm, cdiTestsWasm, testkitTestsWasm, mapperTestsWasm))*)
  .settings(
    // Not the server module's name: sbt 2 derives the output directory from it.
    name := "scala-ee-jax-rs-root",
    notPublished,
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
          val expected = Seq("Broken.read", "'missing'")
          IO.write(out, text + "\n")
          val missing = expected.filterNot(text.contains)
          if (missing.nonEmpty) sys.error("cdiValidateCheck: cdiValidate failed, but without " + missing.mkString(", ") + "; see " + out)
          log.info(s"[cdi] cdiValidate of cdi-broken fails as expected, with the resource method's problem ($out)")
      }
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
      def kib(bytes: Double): String = "%.1f".formatLocal(java.util.Locale.ROOT, bytes / 1024.0)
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
        beside = Some(Seq("node", (base / "client-tests" / "server.mjs").getAbsolutePath, (jsDir / "main.js").getAbsolutePath, p12.getAbsolutePath, pem.getAbsolutePath) -> Seq(47811, 47812, 47813))
      )
    }
  )
