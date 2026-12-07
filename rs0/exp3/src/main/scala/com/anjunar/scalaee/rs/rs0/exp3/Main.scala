package com.anjunar.scalaee.rs.rs0.exp3

import scala.util.control.NonFatal

import com.anjunar.scalaee.cdi.se.{SeContainer, SeContainerInitializer}
import com.anjunar.scalaee.json.mapper.JsonMapper
import com.anjunar.scalaee.reflection.{Reflection, Type}
import com.anjunar.scalaee.rs.rs0.server.*

/** RS0 experiment 3 (ARCHITECTURE.md 18.1): the server on CDI as built, through the module's extension and glue
  * (Module.scala) and a floor with CDI's request context (Floor.scala). One section per scenario; the logs are compared
  * with golden files on HotSpot, in a native image, and on Node.js linked to JavaScript and to WebAssembly. Each scenario
  * starts a container of its own.
  */
object Main:
  def main(args: Array[String]): Unit =
    Scenarios.all.foreach { (name, body) =>
      println(s"=== $name")
      try body()
      catch case NonFatal(t) => println(s"FAIL ${t.getClass.getSimpleName}: ${t.getMessage}")
    }

object Scenarios:
  private val registry = Reflection.registry

  val all: Seq[(String, () => Unit)] = Seq(
    "3-discovery"      -> discovery,
    "3-lifecycle"      -> lifecycle,
    "3-waiting"        -> waiting,
    "3-counterexample" -> counterexample
  )

  /** A container of its own, the extension in `mode`; closed afterwards if `body` did not close it. */
  private def withContainer(mode: Discovery)(body: SeContainer => Unit): Unit =
    RestExtension.discovery = mode
    Ledger.reset()
    Gate.reset()
    val container = SeContainerInitializer().initialize()
    try
      Trace.install(container.select[Work].get)
      body(container)
    finally
      if container.isRunning then container.close()
      Trace.install(null)
      Floor.current = null
      RestExtension.discovery = Discovery.Added

  private def withApplication(body: (SeContainer, RestApplication, Floor) => Unit, inline: Boolean = false): Unit =
    withContainer(Discovery.Added) { container =>
      val app   = new RestApplication(registry, JsonMapper.permitAll, new CdiGlue(container))
      val floor = new Floor(container, app, inline)
      Floor.current = floor
      body(container, app, floor)
    }

  private def request(floor: Floor, name: String, method: String, uri: String, headers: Seq[(String, String)] = Nil): Unit =
    val _ = floor.start(name, new RsRequest(method, uri, ("X-Request" -> name) +: headers))
    floor.drain()

  private def none(problems: Seq[String]): String = if problems.isEmpty then "none" else problems.mkString("; ")

  /** Which classes become beans, with which scope; the invokers; the server's routes and providers on them. */
  private def discovery(): Unit =
    for mode <- Seq(Discovery.Stereotypes, Discovery.Added) do
      println(mode match
        case Discovery.Stereotypes => "the stereotypes alone (addStereotype, no addAnnotatedType):"
        case Discovery.Added       => "the stereotypes, and every @Path and @Provider class added (addAnnotatedType):")
      withContainer(mode) { container =>
        val manager = container.beanManager
        for d <- RestExtension.classes(registry) do
          val bean = manager.getBeans(Type.Class(d.id)).find(_.beanClass.id == d.id)
          println(s"  ${d.name}: " + bean.fold("not a bean") { b =>
            s"a bean, scope @${b.scope.simpleName}, stereotypes ${b.stereotypes.toSeq.map(_.simpleName).sorted.mkString(", ")}"
          })
        println(s"  invokers: ${manager.getExtension[RestExtension].invokerCount}")
        if mode == Discovery.Added then
          for t <- Seq(Reflection.typeOf[CurrentRequest], Reflection.typeOf[UriInfo], Reflection.typeOf[HttpHeaders]) do
            val beans = manager.getBeans(t)
            println(s"  ${t.show}: " + beans.toSeq.map(b => s"a synthetic bean of ${b.beanClass.name}, scope @${b.scope.simpleName}").mkString("; "))
          val app = new RestApplication(registry, JsonMapper.permitAll, new CdiGlue(container))
          for m <- app.model.methods do println(s"  ${m.show}; called by ${app.callerOf(m)}")
          println(s"  providers: ${app.providerNames.mkString(", ")}")
          println(s"  model problems: ${none(app.model.problems)}; deployment problems: ${none(app.deploymentProblems)}")
      }

  /** A dependent resource instance per request, destroyed with its dependent object at stage 11; none for an aborted
    * request; the context types in a singleton mapper and filter; an interceptor; a singleton resource made once.
    */
  private def lifecycle(): Unit =
    withApplication { (container, app, floor) =>
      request(floor, "L1", "GET", "/posts/1")
      request(floor, "L2", "GET", "/posts/1")
      request(floor, "L3", "GET", "/posts/1", Seq("X-Block" -> "yes"))
      request(floor, "L4", "GET", "/posts/9")
      request(floor, "L5", "GET", "/posts/8")
      request(floor, "L6", "PUT", "/posts/2?title=Renamed")
      request(floor, "L7", "GET", "/posts/2")
      request(floor, "L8", "GET", "/stats")
      request(floor, "L9", "GET", "/stats")
      floor.summary()
      Trace.plain("the container closes:")
      container.close()
      Trace.plain(s"request beans made: ${Ledger.made.size}, destroyed: ${Ledger.destroyed.size}")
    }

  private val callbacks = Seq(
    "parasitic"   -> "ExecutionContext.parasitic",
    "propagating" -> "Contexts.propagating(ExecutionContext.parasitic)",
    "floor"       -> "Contexts.propagating over a turn of the floor",
    "snapshot"    -> "Contexts.snapshot() taken in the resource method, run around the callback"
  )

  /** B's resource method returns a future that A's request completes; the server goes on in B's own turn. Four places
    * for the callback of the application's own `map`.
    */
  private def waiting(): Unit =
    for (how, label) <- callbacks do
      println(s"# B's callback on $label")
      withApplication { (_, _, floor) =>
        request(floor, "B", "GET", s"/posts/slow/$how")
        request(floor, "A", "POST", "/posts/gate")
        floor.summary()
      }

  /** The same with a runtime whose later stages run where the future completed: B's stages 8 to 11 run in A's turn. */
  private def counterexample(): Unit =
    println("# a runtime that goes on where the future completes; B's callback on its own snapshot")
    withApplication(
      { (_, _, floor) =>
        request(floor, "B", "GET", "/posts/slow/snapshot")
        request(floor, "A", "POST", "/posts/gate")
        floor.summary()
      },
      inline = true
    )
