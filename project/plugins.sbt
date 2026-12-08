// Scala EE JAX-RS (docs/ARCHITECTURE.md 4.4): projectMatrix rows for the JVM and Scala.js, as the siblings build with on
// sbt 2.1. Scala EE Reflection's plugin, the family's 1.0.1 (docs/release.md section 3; its snapshot until Reflection's
// release commit), describes the annotation classes and what carries them (12.1). From the local Ivy repository until
// the family is on Maven Central.
addSbtPlugin("com.anjunar"  % "sbt-scala-ee-reflection" % "1.0.1-SNAPSHOT")
addSbtPlugin("org.scala-js" % "sbt-scalajs" % "1.23.0")
// RS4: the CDI module's tests and the broken project use CDI's plugin (cdiApplication, cdiValidate, cdiProxyShapes).
addSbtPlugin("com.anjunar"  % "sbt-scala-ee-cdi" % "1.0.0-SNAPSHOT")
// RS7 (18.2): signing for Maven Central, as in the siblings. The keys stay with the owner; nothing in this build signs or
// publishes on its own.
addSbtPlugin("com.github.sbt" % "sbt-pgp" % "2.4.0")
// RS7 (18.2): MiMa's plug-in resolves the published release the API is compared with (project/ApiCheck.scala).
addSbtPlugin("com.typesafe" % "sbt-mima-plugin" % "1.2.1")
