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
