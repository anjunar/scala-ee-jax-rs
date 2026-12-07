package com.anjunar.scalaee.rs.rs0.exp3.broken

import scala.util.control.NonFatal

import com.anjunar.scalaee.cdi.se.SeContainerInitializer
import com.anjunar.scalaee.cdi.spi.{DefinitionException, DeploymentException, Diagnostic}
import com.anjunar.scalaee.rs.rs0.api.*
import com.anjunar.scalaee.rs.rs0.exp3.{Audited, Reporting, RestExtension}

// Experiment 3's deployment that is wrong on purpose (12.3, 9.4): an application of CDI's whose cdiValidate must fail
// with the resource model's problems and CDI's own. Not in the root aggregate; exp3Check validates it and runs it.

final class Coordinates(val latitude: Double)

/** The template names `id`, the parameter `key`; no converter supplies a Coordinates. */
@Path("/broken/{id}")
class Misnamed:
  @GET def one(@PathParam("key") key: String, @QueryParam("at") at: Coordinates): String = key

/** Final, without a trait: CDI cannot intercept the bound method (C125). */
@Path("/sealed")
final class Sealed:
  @GET @Audited def get(): String = "sealed"

/** The same bootstrap at run time: its problems, with the model's on the beans and at the end of the deployment; the
  * last round without `Sealed`, so that CDI finds no definition error of its own and fires `AfterDeploymentValidation`.
  */
object Main:
  private val rounds = Seq(
    ("3-broken-per-bean", Reporting.PerBean, Set.empty[String]),
    ("3-broken-after-validation", Reporting.AfterValidation, Set.empty[String]),
    ("3-broken-after-validation-without-sealed", Reporting.AfterValidation, Set("Sealed"))
  )

  def main(args: Array[String]): Unit =
    for (name, reporting, leftOut) <- rounds do
      println(s"=== $name")
      RestExtension.reporting = reporting
      RestExtension.leftOut = leftOut
      def show(kind: String, problems: Seq[Diagnostic]): Unit =
        println(s"$kind with ${problems.size} problems")
        problems.foreach(p => println("  " + p.render))
      try
        val container = SeContainerInitializer().initialize()
        println("FAIL the deployment started")
        container.close()
      catch
        case e: DeploymentException => show("DeploymentException", e.problems)
        case e: DefinitionException => show("DefinitionException", e.problems)
        case NonFatal(t)            => println(s"FAIL ${t.getClass.getSimpleName}: ${t.getMessage}")
    RestExtension.reporting = Reporting.PerBean
    RestExtension.leftOut = Set.empty
