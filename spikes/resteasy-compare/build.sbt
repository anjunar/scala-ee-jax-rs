// spikes/resteasy-compare: experiment 5's requests against RESTEasy 7.0.5 through its mock dispatcher (ARCHITECTURE.md
// 18.1, 18.3). JVM only and never published. The resource classes and the requests are written by rs0/exp5/gen.mjs into
// src/generated/. The build resolves from the local Coursier cache only (.jvmopts and COURSIER_MODE=offline) and
// downloads nothing: a missing artifact fails the resolution.

ThisBuild / scalaVersion := "3.9.0"

lazy val root = (project in file("."))
  .settings(
    name                                 := "resteasy-compare",
    crossPaths                           := false,
    autoScalaLibrary                     := false,
    publish / skip                       := true,
    Compile / unmanagedSourceDirectories += baseDirectory.value / "src" / "generated" / "java",
    javacOptions ++= Seq("-encoding", "UTF-8"),
    libraryDependencies += "org.jboss.resteasy" % "resteasy-core" % "7.0.5.Final",
    Compile / mainClass := Some("rc.Compare"),
    run / fork          := true,
    run / javaOptions += "-Dorg.jboss.logging.provider=jdk"
  )

// CL2's comparison of proxies (rc.client.ClientCompare, client-record.mjs): RESTEasy's client with its default engine
// (Apache HttpClient) and Jackson, in a project of its own, so that Jackson's providers do not reach the dispatcher of
// the server corpora above.
lazy val client = (project in file("client"))
  .settings(
    name             := "resteasy-compare-client",
    crossPaths       := false,
    autoScalaLibrary := false,
    publish / skip   := true,
    javacOptions ++= Seq("-encoding", "UTF-8"),
    libraryDependencies ++= Seq(
      "org.jboss.resteasy" % "resteasy-client"            % "7.0.5.Final",
      "org.jboss.resteasy" % "resteasy-jackson2-provider" % "7.0.5.Final"
    ),
    // Jackson's next patch, which this machine's cache holds (the build resolves offline); what the proxies send does
    // not depend on it.
    dependencyOverrides ++= Seq(
      "com.fasterxml.jackson.core" % "jackson-databind" % "2.21.7",
      "com.fasterxml.jackson.core" % "jackson-core"     % "2.21.7"
    ),
    Compile / mainClass := Some("rc.client.ClientCompare"),
    run / fork          := true,
    run / javaOptions += "-Dorg.jboss.logging.provider=jdk"
  )
