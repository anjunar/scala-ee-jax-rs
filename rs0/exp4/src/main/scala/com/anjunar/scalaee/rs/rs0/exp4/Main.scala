package com.anjunar.scalaee.rs.rs0.exp4

import scala.collection.mutable

// RS0, experiment 4 (docs/ARCHITECTURE.md 18.1): stages that wait, on the server.
//   check (the default)  the scenarios below, one section each; exp4Check compares the log with exp4/golden/ on HotSpot,
//                        as a native image, on Node.js with JavaScript and with WebAssembly (JSPI).
//   bench                B-RS4: the synchronous path without the mechanism and with it.

/** A scenario's world: its database, application, floor and runtime, and the requests it sends. */
private final class World(viaFloor: Boolean = true, selfWaiting: Boolean = false, cache: Map[String, String] = Map.empty,
                          deliveries: Map[String, String] = Map.empty):
  val db        = new Db(cache, deliveries)
  val app       = new App(db)
  val floor     = Platform.floor(selfWaiting)
  val runtime   = new Runtime(floor, viaFloor)
  val exchanges = mutable.LinkedHashMap.empty[String, Exchange]

  def arrive(name: String, plan: Plan, id: String | Null = null, body: String | Null = null): () => Unit = () =>
    val params = if id == null then Map.empty[String, String] else Map("id" -> id.nn)
    val path   = if id == null then plan.method.template else plan.method.template.replace("{id}", id.nn)
    val ex     = new Exchange(new Request(name, plan.method.http, path, params, Map("Authorization" -> "Bearer t"), body), plan)
    ex.scope = new RequestScope(name)
    exchanges(name) = ex
    Trace.plain(s"$name arrives: ${plan.method.http} $path${if body == null then "" else s" '$body'"}")
    floor.start(ex, () => runtime.handle(ex))

  def answer(key: String, value: String = "ok"): () => Unit = () => db.answer(key, value)
  def fail(key: String, e: Throwable): () => Unit            = () => db.fail(key, e)

  /** The deployment of `plans` on this floor: the report's notes, or its problems. */
  def deploy(plans: Plan*): () => Unit = () =>
    runtime.notes(plans).foreach(n => Trace.plain("deployment: " + n))
    val problems = runtime.problems(plans)
    problems.foreach(p => Trace.plain("deployment problem: " + p))
    if problems.nonEmpty then Trace.plain("the application does not start on this platform")

  /** The end of a scenario: turns, beans, and what saw the wrong bean. */
  def summary(counterExample: Boolean = false): () => Unit = () =>
    def list(xs: Iterable[String]): String = if xs.isEmpty then "none" else xs.mkString(", ")
    val turns = list(exchanges.values.map(e => s"${e.name} ${e.turns}"))
    val bound = if Seams.turn == null && Seams.scope == null then "nothing" else "a turn or a request context"
    Trace.plain(s"turns: $turns; request beans made: ${list(Ledger.made)}; destroyed: ${list(Ledger.destroyed)}")
    Trace.plain(s"lines whose code saw another request's bean or none: ${Trace.others}; bound between turns: $bound")
    val open = exchanges.values.filterNot(_.ended).map(_.name)
    if open.nonEmpty then println(s"FAIL requests that did not end: ${open.mkString(", ")}")
    if Ledger.made.sorted != Ledger.destroyed.sorted then println("FAIL a request bean was not destroyed exactly once")
    if bound != "nothing" then println("FAIL something stayed bound between turns")
    if counterExample then
      if Trace.others == 0 then println("FAIL the counter-example did not show the error")
    else if Trace.others > 0 then println(s"FAIL ${Trace.others} lines saw another request's bean or none")

object Main:
  def main(args: Array[String]): Unit =
    Platform.arguments(args).headOption.getOrElse("check") match
      case "check" => Driver.run(Scenarios.all)(() => ())
      case "bench" => Bench.run()
      case other   => sys.error(s"exp4: unknown mode $other")

private object Scenarios:
  private def scenario(name: String, about: String, perPlatform: Boolean = false)(steps: Vector[() => Unit]): Vector[() => Unit] =
    val header: () => Unit = () =>
      println(s"=== exp4-$name")
      if perPlatform then println("[per-platform]")
      println(s"# $about")
      Trace.reset()
    header +: steps

  private def note(text: String): () => Unit = () => Trace.plain(text)

  def all: Vector[() => Unit] =
    deployment ++ sync ++ converter ++ future ++ filters ++ writer ++ interleaved(counterExample = false) ++
      interleaved(counterExample = true) ++ chainAfter ++ chainBefore ++ chainReader ++ selfWait

  private def deployment =
    val w = new World
    scenario("deployment", "9.4: the deployment report names, for each resource method, the stages that may wait")(Vector(() =>
      for p <- w.app.all do
        val stages = p.waitingStages
        Trace.plain(s"deployment: ${p.describe}: ${if stages.isEmpty then "synchronous" else "may wait at " + stages.mkString(", ")}")
    ))

  private def sync =
    val w = new World
    scenario("sync", "8.2: a plan without a waiting stage runs in one turn")(Vector(
      w.arrive("A", w.app.ping, "7"),
      w.summary()
    ))

  private def converter =
    val w = new World
    scenario("converter", "8.2: a converter that waits ends the turn, the floor's execute continues the request; a complete future goes on at once")(Vector(
      w.arrive("A", w.app.load, "7"),
      w.answer("row 7", "seven"),
      w.arrive("B", w.app.load, "7"),
      w.summary()
    ))

  private def future =
    val w = new World
    scenario("future", "7.5, 8.3: a Future result, one that fails, and AsyncResponse; the instance is released when the response is complete")(Vector(
      w.arrive("A", w.app.report),
      w.answer("report A", "42 rows"),
      w.arrive("B", w.app.missing, "9"),
      w.fail("lookup 9", new NotFoundException("row 9")),
      w.arrive("C", w.app.suspension),
      () =>
        Trace.plain("the scenario resumes C's AsyncResponse, outside the request")
        w.app.suspended("C").resume("resumed later")
      ,
      w.summary()
    ))

  private def filters =
    val w = new World
    scenario("filters", "7.1, 8.2: a waiting request filter between two that do not, a waiting response filter, abortWith after a wait")(Vector(
      w.arrive("A", w.app.filters, "5"),
      w.answer("begin A"),
      w.answer("flush A"),
      w.arrive("B", w.app.gated, "6"),
      w.answer("token B", "unknown"),
      w.summary()
    ))

  private def writer =
    val w = new World
    scenario("writer", "7.3, 8.2: the waiting writer interceptor commits after the body; a failed commit becomes the error response, which passes 9 and 10 once")(Vector(
      w.arrive("A", w.app.row, "1"),
      w.answer("begin A"),
      w.answer("row 1", "one"),
      w.answer("commit A"),
      w.arrive("B", w.app.row, "1"),
      w.answer("begin B"),
      w.fail("commit B", new CommitFailedException),
      w.answer("rollback B"),
      w.summary()
    ))

  /** Two requests interleaved: B waits while A runs, and A's code delivers what B waits for. With the floor's execute
    * B goes on in a turn of its own; in the counter-example B's code runs inside A's turn, with A's bean.
    */
  private def interleaved(counterExample: Boolean) =
    val w = new World(viaFloor = !counterExample, cache = Map("row 1" -> "one"), deliveries = Map("row 2" -> "two"))
    val (name, about) =
      if !counterExample then ("interleaved", "8.1, 8.4: two requests interleaved, each with its own request bean in every turn; B's row is delivered by A's code")
      else ("counterexample", "the same with a runtime that continues where the future completes (onComplete, parasitic): B's code runs outside its turns and in A's")
    scenario(name, about)(Vector(
      w.arrive("B", w.app.txRow, "2"),
      w.answer("begin B"),
      w.arrive("A", w.app.shared, "1"),
      w.answer("commit B"),
      w.summary(counterExample)
    ))

  private def chainAfter =
    val w = new World
    scenario("chain-after", "8.2: synchronous members after the chain's last waiting one need nothing; its proceed() from a callback is a later turn")(Vector(
      w.arrive("A", w.app.after, "3"),
      w.answer("flush A"),
      w.answer("commit A"),
      w.summary()
    ))

  private def chainBefore =
    val w = new World
    scenario("chain-before", "8.2: a synchronous member before the chain's last waiting one waits inside its proceed(): blocking where the platform blocks, a deployment problem where it cannot", perPlatform = true)(
      if !w.floor.canBlock then Vector(w.deploy(w.app.before), w.summary())
      else Vector(
        w.deploy(w.app.before),
        w.arrive("A", w.app.before, "4"),
        note("B arrives while A waits"),
        w.arrive("B", w.app.ping, "8"),
        w.answer("flush A"),
        w.answer("commit A"),
        w.summary()
      )
    )

  private def chainReader =
    val w = new World
    scenario("chain-reader", "8.2 on the reader chain: reader interceptors have no counterpart, so each comes before a reader that waits", perPlatform = true)(
      if !w.floor.canBlock then Vector(w.deploy(w.app.docs), w.summary())
      else Vector(
        w.deploy(w.app.docs),
        w.arrive("A", w.app.docs, body = "hello"),
        w.answer("row 3", "three"),
        w.summary()
      )
    )

  private def selfWait =
    val w = new World(selfWaiting = true)
    scenario("self-wait", "8.2 on the JVM: a wait inside proceed() must run the request's own turns, since the rest of the chain is one of them", perPlatform = true)(
      Platform.kind match
        case "jvm" => Vector(
          note("the floor's wait here is Await.result on the request's thread, without its turns"),
          w.arrive("A", w.app.before, "4"),
          w.answer("flush A"),
          w.summary()
        )
        case "wasm" => Vector(note("under JSPI the waiting turn is suspended and the request's later turns run on the event loop: the wait cannot wait for itself (exp4-chain-before)"))
        case _      => Vector(note("Node.js with JavaScript cannot wait inside a turn: such a chain is a deployment problem (exp4-chain-before)"))
    )
