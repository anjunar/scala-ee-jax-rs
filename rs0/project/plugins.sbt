// RS0, the survey and proof of concept of docs/ARCHITECTURE.md 18.1. Scala EE Reflection's plugin, release 1.0.0, from
// the local Ivy repository until the family is on Maven Central; Scala.js for Node.js and the browser, JavaScript and
// WebAssembly.
addSbtPlugin("com.anjunar"  % "sbt-scala-ee-reflection" % "1.0.0")
addSbtPlugin("org.scala-js" % "sbt-scalajs"             % "1.23.0")
// Scala EE CDI's plugin, 1.0.0-SNAPSHOT from the local Ivy repository, for experiment 3 only (exp3, exp3-broken): the
// container, cdiValidate and cdiReport. No other project enables it.
addSbtPlugin("com.anjunar"  % "sbt-scala-ee-cdi"        % "1.0.0-SNAPSHOT")
