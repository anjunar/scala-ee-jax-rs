// Scala EE JAX-RS (docs/ARCHITECTURE.md 4.4): projectMatrix rows for the JVM and Scala.js, as the siblings build with on
// sbt 2.1. Scala EE Reflection's plugin, release 1.0.0, describes the annotation classes and what carries them (12.1).
// From the local Ivy repository until the family is on Maven Central.
addSbtPlugin("com.anjunar"  % "sbt-scala-ee-reflection" % "1.0.0")
addSbtPlugin("org.scala-js" % "sbt-scalajs" % "1.23.0")
// RS4: the CDI module's tests and the broken project use CDI's plugin (cdiApplication, cdiValidate, cdiProxyShapes).
addSbtPlugin("com.anjunar"  % "sbt-scala-ee-cdi" % "1.0.0-SNAPSHOT")
