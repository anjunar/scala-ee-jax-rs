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
//   json         scala-ee-jax-rs-json         the JSON tree of scala-ee-json as an entity.
//   json-mapper  scala-ee-jax-rs-json-mapper  the glue to the mapper: objects as JSON, mergeInto (11.6, 12.4).
//   client-tests (not published)              the client's conformance program against client-tests/server.mjs on
//                                             HotSpot, a native image, Node.js (JavaScript, WebAssembly) and a headless
//                                             browser (clientCheck).
//
// Scala EE Reflection 1.0.0, scala-ee-json and scala-ee-json-mapper 1.0.0-SNAPSHOT come from the local Ivy repository
// until the family is on Maven Central (4.4); the mapper was published there with the owner's OK on 2026-12-07.

import org.scalajs.linker.interface.{ESVersion, ModuleKind, OutputPatterns}

lazy val scalaV      = "3.9.0"
lazy val reflectionV = "1.0.0"
lazy val jsonV       = "1.0.0-SNAPSHOT"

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
    libraryDependencies += "com.anjunar" %% "scala-ee-reflection-api" % reflectionV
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

lazy val json = projectMatrix
  .in(file("json"))
  .withId("json")
  .dependsOn(api)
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

lazy val clientCheck = taskKey[Unit]("The client against client-tests/server.mjs on HotSpot, as a native image, on Node.js (JavaScript, WebAssembly) and in a headless browser, compared with client-tests/golden/.")

lazy val product = Seq(api, common, client, json, jsonMapper)

lazy val root = project
  .in(file("."))
  .aggregate((product.flatMap(_.projectRefs) ++ clientTests.projectRefs :+ (clientTestsWasm: ProjectReference))*)
  .settings(
    name := "scala-ee-jax-rs",
    notPublished,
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
