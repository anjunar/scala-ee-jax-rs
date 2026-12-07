# Scala EE JAX-RS — RS0, experiment 4: stages that wait

Experiment 4 of `docs/ARCHITECTURE.md` 18.1: a waiting converter, a `Future` result and a waiting writer interceptor;
two requests interleaved on Node.js, each with its own request-scoped bean; the chain rule of 8.2; the synchronous path
measured with and without the mechanism (A-RS4, B-RS4). The code is throwaway, in `rs0/exp4` and `rs0/exp4-wasm`;
nothing is published, nothing is committed.

Date 2026-12-07. Scala 3.9.0, sbt 2.1.2, Scala.js 1.23 (JavaScript, and WebAssembly with JSPI), Node.js 26.4.0, Oracle
GraalVM 25.0.4.1: HotSpot with its default JIT, which on this distribution is the Graal compiler, HotSpot with C2
(`-XX:-UseJVMCICompiler`), and `native-image`.

## 1. Result

| | Result |
|---|---|
| Scenarios | 12 scenarios on HotSpot, as a native image, on Node.js with JavaScript and with WebAssembly: `exp4Check` PASS, 21 golden files. The native image prints exactly what HotSpot prints; WebAssembly differs from the JVM in one scenario, `self-wait`, which only a platform that blocks threads can show |
| The mechanism of 8.2 | A request filter, a converter, a body reader, a response filter and a writer interceptor that wait, a `Future` result, one that fails, and `AsyncResponse`. A complete future goes on at once; one that is not ends the turn, and the request goes on in a later turn from the floor's `execute`. A failure after a wait is mapped, and the error response passes stages 9 and 10 once |
| Request-bound state (8.1, 8.4) | Two requests interleaved, one of them waiting for a row that the other's code delivers: every line of each request's code sees its own request bean, each bean is made once and destroyed once, nothing is bound between turns, on all four targets. The counter-example, a runtime that goes on in the callback of whoever completed the future: 13 lines of B's code see A's bean or none |
| Chains (A-RS4) | The rule of 8.2 holds on the server's writer and reader chains on all four targets. Two additions: on the JVM, HotSpot and the native image alike, the wait inside `proceed()` has to run the request's own turns, or it waits for itself (3.2); reader interceptors have no counterpart, so in a chain whose reader waits every one of them comes before it (3.3) |
| B-RS4 | **Met for allocation, and for time on HotSpot, the native image and WebAssembly; 2 to 5 % on Node.js with JavaScript. The kill criterion of 18.1 is not reached**: throughput with the mechanism 0.95 or better in every run on HotSpot, the native image and JavaScript, and 0.97 to 1.05 in five of six runs on WebAssembly. The sixth printed 0.90, a hair below the line, which neither its own mixed phase (1.02) nor the five other runs repeat (4.2). The criterion was reached by the runtime as 8.2 describes it, at 0.72 to 0.77 on JavaScript; two changes, each explained, removed it (4.3) |

Evidence: `docs/rs0/evidence/exp4/` (the summary of `exp4Check`, every run of B-RS4, the runtime's three versions as a
diff). Golden logs: `rs0/exp4/golden/`.

## 2. What ran

**The program** (`rs0/exp4`, JVM and Scala.js; `rs0/exp4-wasm` links the same program to WebAssembly and gives it JSPI's
`js.async` and `js.await`). It has its own small runtime, since the server's phases have not begun:

* `Api.scala`: the provider API of 7.4 and 8.2, reduced to what the scenarios run. Jakarta's synchronous traits and five
  of the six counterparts that wait (the parameter binder's is the converter's twin).
* `Runtime.scala`: plans (5.5) and the pipeline of 7.1 with the waiting of 8.2; exception mapping (7.6); the chains;
  `@Suspended AsyncResponse`. `SyncRuntime`, the same stages as a runtime without the counterparts would run them, is
  B-RS4's other side.
* `Floor.scala` and a `Platform.scala` per platform: the floor of 8.1 reduced to Servlet's exchange as far as the runtime
  meets it. On the JVM a request runs on a virtual thread of its own that takes its turns from a queue, as Servlet's
  JVM engine does; on Node.js every turn is a turn of the event loop, under JSPI each in its own `js.async` block, with
  its turn and request context unbound across a suspension (Servlet 7.4, way 2). A stand-in for CDI's request context
  is bound around every turn through a seam, a `ThreadLocal` on the JVM and a variable on Scala.js, as CDI's own is
  (CDI 7.5); its bean is made on first use and destroyed when the request ends. Experiment 3 repeats the check with
  CDI.
* `App.scala`: an application with a database whose answers the scenario gives, a transaction begun by a request filter
  and ended by a writer interceptor after the body, a gate, a loader of rows, mappers for "not found" and a failed
  commit, and 13 resource methods.
* `Main.scala`: the scenarios. `Bench.scala`: B-RS4.

**Determinism.** So that the log is the same on every platform, the JVM's floor runs one turn at a time (a fair lock,
which a waiting turn gives up), and a scenario's next step begins when no turn is queued or running. The property the
experiment checks does not depend on it: each turn still runs on its own request's virtual thread with its own context.
A line of a request's code reads `B.3 [B] …`: request B's code in B's third turn, seeing B's bean. `B@A.1 [A]` is B's code
in A's first turn, seeing A's bean; `B@- [-]` is B's code outside every turn, seeing none.

**The scenarios**, each a section of the log with its golden file:

| Scenario | What it shows |
|---|---|
| `deployment` | 9.4: for each resource method the stages that may wait, e.g. `GET /rows/{id}: may wait at request filter Tx, converter of id (RowLoader), writer interceptor TxEnd` |
| `sync` | A plan without a waiting stage runs in one turn |
| `converter` | A converter that waits ends the turn; a second request whose row is cached goes on at once |
| `future` | A `Future` result; one that fails, mapped to 404; `AsyncResponse` resumed from outside the request. The instance is released when the response is complete (8.3) |
| `filters` | A waiting request filter between two that do not; a waiting response filter; `abortWith` after a wait gives 403, and no instance is made |
| `writer` | The waiting writer interceptor commits after the body; a failed commit becomes the mapper's 500, whose body replaces the one written, and which passes 9 and 10 once, so that the interceptor rolls back |
| `interleaved` | B waits for a row; A arrives, and A's code delivers B's row through a shared connection. B goes on in a turn of its own |
| `counterexample` | The same with a runtime that goes on where the future completes (`onComplete`, parasitic) |
| `chain-after` | Synchronous writer interceptors after the chain's waiting one |
| `chain-before` | A synchronous writer interceptor before the waiting one; a second request served while the first waits. Per platform |
| `chain-reader` | A reader interceptor before a body reader that waits. Per platform |
| `self-wait` | On the JVM, a floor whose wait does not run the request's turns. Per platform |

Re-run: in `rs0/`, `sbt exp4Check` (`SCALA_EE_SKIP_NATIVE_IMAGE=1` leaves the native image out). B-RS4:
`sbt "exp4JS/fullLinkJS; exp4Wasm/fullLinkJS"`, then `java @target/rs0/exp4/jvm.args bench` (with
`-XX:-UseJVMCICompiler` for C2), `target/rs0/exp4/conformance-image.exe bench`, and `node` with `bench` on the fully
linked `main.js` and `main.mjs`.

## 3. What the scenarios show

### 3.1 Every continuation through the floor's `execute`

`interleaved` and `counterexample` run the same steps. B waits for its row; A arrives, and A's resource method delivers
B's row through a connection the two share, so B's future completes inside A's code. Through the floor (8.1):

```
A.1 [A] the shared connection delivers 'row 2'
A.1 [A] body writer text/plain
A.1 [A] resource instance released
A.1 [A] response 200 text/plain 'row 1: one'
A.1 [A] request context destroyed: bean of A destroyed
B.3 [B] continues after converter of id
B.3 [B] resource method row(2: two)
```

Where the future completes, as `onComplete` on a parasitic context does:

```
A.1 [A] the shared connection delivers 'row 2'
B@A.1 [A] continues after converter of id
B@A.1 [A] resource method row(2: two)
...
B@- [-] response 200 text/plain 'row 2: two'
```

After its first wait B's code runs outside every turn and sees no bean; once A's code delivers the row, B's code, its
resource method among it, runs inside A's turn and sees A's request bean; after its last wait it is outside every turn
again. 13 of B's lines see A's bean or none. So 8.1's rule that the runtime hands every continuation to `execute` is not
a matter of tidiness: without it request-scoped beans are wrong on every platform, the JVM included, wherever one
request's code completes what another waits for. Through the floor, every request of the other 11 scenarios saw its own bean in every line, on all four targets.

### 3.2 Chains: the rule of 8.2 on the server

* `chain-after`: `TxEnd2` waits and comes first; `Gzip` and `Etag` follow it. When `TxEnd2` calls `proceed()` from the
  callback of its flush, the rest of the chain runs in a later turn (`A.2 [A] continues the writer chain after TxEnd2`);
  the synchronous members after it need nothing. Same on all four targets.
* `chain-before`: `Gzip` is synchronous and comes before `TxEnd2`. On the JVM, in the native image and on WebAssembly the
  deployment report notes `writer interceptor Gzip waits inside its proceed() for writer interceptor TxEnd2; this
  platform blocks`, and the request runs: `Gzip`'s `proceed()` waits, `TxEnd2`'s continuation runs as the request's turn
  `A.2` meanwhile, a second request B is served in full while A waits, and `Gzip` compresses after `proceed()` returns.
  The three logs are identical. On JavaScript the deployment report names the problem and the application does not
  start.
* `self-wait`, on HotSpot and in the native image: the same request on a floor whose wait is `Await.result` on the
  request's thread. After the flush, `TxEnd2` calls `proceed()` from its callback, the rest of the chain is handed to the request's execution,
  and that execution is the thread waiting inside `Gzip`'s `proceed()` for exactly this. Nothing moves; the
  experiment's wait gives up after a second, and the request ends with a 500:

```
A.1 [A] proceed() of Gzip waits for the rest of the chain
the database answers 'flush A'
A.1 [A] no progress within 1000 ms: the rest of the chain was handed to this request's execution, which is the one waiting
```

The floor of `chain-before` waits differently: while a turn waits inside `proceed()`, it takes the request's own turns
from its queue and runs them, the rest of the chain among them. Under JSPI the question does not arise, since the waiting
turn is suspended and the request's later turns run on the event loop. Servlet's JVM engine runs an exchange's queued
tasks only after the handler has returned (its 7.1: the virtual thread "is idle while the request is asynchronous"), and
its wait inside a turn, `ExchangeConnection.block`, waits on the JVM only for what completes inside the call that starts
it; under JSPI the same `block` suspends the turn, and later turns run on the event loop. So on Servlet's JVM engine a
synchronous member before a waiting one would deadlock as `self-wait` does. Two ways out: Servlet's `block` on the JVM
waits for a callback and runs the exchange's queued tasks while it waits (a request for XR-RS1); or the REST runtime
hands the chain's continuation to the turn that waits for it instead of to `execute`, which needs nothing from Servlet
but leaves the trap for every other integration that blocks inside a turn. Recommended: the first, with the second as the runtime's fallback
until Servlet has it (C40).

A detail of the runtime: a synchronous member's `proceed()` runs the rest of the chain first and waits only if that
returns a future that is not complete; a chain whose waiting member completes at once does not wait at all.

### 3.3 The reader chain

Reader interceptors have no counterpart (8.2's table has six points, and a reader interceptor is not one of them). In a
chain whose body reader waits, every reader interceptor therefore comes before the waiting member. `chain-reader` shows
the consequence: `Gunzip` waits inside its `proceed()` on the JVM, in the native image and on WebAssembly, and the
deployment fails on JavaScript. The application has no reader interceptor (E-RS1), and its one writer interceptor is
alone in its chain, so neither rule touches it today. A compression interceptor added in front of the transaction's
end would be refused on the JavaScript backend, at deployment.

## 4. B-RS4

### 4.1 How it was measured

B-RS4 (15.2): "the synchronous path with and without waiting counterparts in the application: no difference beyond
noise; no allocation by the mechanism". Kill criterion (18.1): "the waiting mechanism costs the synchronous path more
than a tenth of its throughput with no explanation an optimisation removes".

* **Without**: `SyncRuntime`, typed arrays of the synchronous traits and straight-line code, as a runtime without the
  counterparts would be. **With**: `Runtime`, the same stages with the mechanism, on the same plan.
* **Two workloads**: the reference request (`GET`, a path parameter through a converter, two request filters, a response
  filter, a writer interceptor, a JSON body of 1035 bytes written by hand); and the same plan with providers that do
  nothing, where the runtime's own work is all there is.
* **Alone and mixed**: mixed means that requests of plans that hold the counterparts went through the same runtime before
  every round (20000 of each), so that its call sites have seen both forms, as in an application that has both.
* **Method**: in-process, no HTTP. Without and with alternate in batches of 1000 requests, the side that goes first
  alternating too, so that a collection or a compilation falls on both alike. Two seconds of warm-up per pair, then 9
  rounds of 500 ms; a round's ratio is with over without, and the figure is the median of the rounds' ratios (as B-RS3).
  Bytes per request from the thread's allocation counter over 200000 requests, on the JVM and in the native image; Node.js
  gives no such counter. Three runs per platform, six on WebAssembly. Before the first round, the plans with counterparts
  are checked to give the same responses as the synchronous ones.
* The machine was not idle: other programs ran, and WebAssembly's run 6 shows it (its times are two to six times the
  others'; its ratios are in the tables, its times are left out of the ranges). The alternating batches keep the ratios
  stable where the absolute times move.

### 4.2 Figures

The runtime as it stands in `rs0/exp4` (version 3 of 4.3). Ratios are with over without, per run; below 1 the mechanism
was faster. "Nothing" is the plan whose providers do nothing: what the runtime itself adds per request.

| Platform | Reference request, without | Ratio alone, per run | Ratio mixed, per run | Throughput with the mechanism, worst of each run | Nothing: without, added | Bytes per request, reference and nothing, without / with |
|---|---|---|---|---|---|---|
| HotSpot, Graal compiler | 181 to 240 ns | 1.02, 1.02, 0.99 | 1.03, 1.02, 0.99 | 0.97, 0.98, 1.01 | 19 to 24 ns, +2 to 3 ns | 2688 / 2712, once 2688; 104 / 248 (4.4) |
| HotSpot, C2 | 187 to 213 ns | 1.01, 0.95, 0.97 | 1.00, 0.90, 1.01 | 0.99, 1.05, 0.99 | 21 to 24 ns, +1 ns | 2720 or 2744 / 2720; 280 / 280 |
| HotSpot, C2 without escape analysis | 193 to 253 ns | 1.00 | 1.01 | 0.99 | 21 to 27 ns, +0 to 1 ns | 2744 / 2744; 280 / 280 |
| Native image | 424 to 625 ns | 0.99, 0.99, 1.00 | 0.98, 0.99, 1.00 | 1.01, 1.01, 1.00 | 23 to 40 ns, +0 to 1 ns | 2664 / 2664; 240 / 240 |
| Node.js, JavaScript | 200 to 301 ns | 1.03, 1.05, 1.02 | 1.05, 1.05, 1.05 | 0.95, 0.95, 0.95 | 50 to 75 ns, +2 to 6 ns | not measured |
| Node.js, WebAssembly | 241 to 313 ns (runs 1 to 5) | 0.99, 1.03, 1.11, 0.99, 0.96, 0.94 | 0.99, 1.02, 1.02, 1.02, 1.01, 0.96 | 1.01, 0.97, 0.90, 0.98, 0.99, 1.05 | 64 to 84 ns, +15 to 20 ns (runs 1 to 5) | not measured |

* **HotSpot and the native image**: no difference beyond noise for the reference request; the runtime itself adds 0 to
  3 ns.
* **WebAssembly**: within noise for the reference request, whose single rounds scatter from 0.82 to 1.14 (run 6 aside).
  One run of six crosses the kill criterion's line: the median of its alone phase is 1.11, so the program printed a
  throughput of 0.90 and "REACHED" (the exact figure lies between 0.897 and 0.900). Its rounds spanned 0.94 to 1.13, its
  own mixed phase gave 1.02, and the five other runs gave 0.94 to 1.03 in both phases. I read it as the noise of a busy
  machine, not as the mechanism; the last three runs were made after it for that reason. The runtime itself adds 15 to
  20 ns to the plan whose providers do nothing, a fifth to a quarter of it, which the reference request does not show.
* **JavaScript**: 2 to 5 %, 5 to 12 ns per request. That is a difference, not noise, since every round was at 1.00 or
  above (1.00 to 1.06, one at 1.25), but it is within the kill criterion. The runtime itself adds 2 to 6 ns; the rest
  of the difference appears only with the reference request's providers and was not traced further.

### 4.3 What the first measurement found

The runtime began as 8.2 describes it: "a loop over the plan", where the synchronous path "pays one type test per
stage". Measured in that form (version 1), Node.js with JavaScript reached the kill criterion. Two changes, each found by
an explanation and each measured, removed it:

| | Version 1: a type test per member, a loop that calls a method per stage | Version 2: the plan's arrays per form, the same loop | Version 3: the plan's arrays, the stages in one method |
|---|---|---|---|
| Node.js, JavaScript: reference request, alone; mixed | 1.23 to 1.26; 1.31 to 1.40 | 1.13 to 1.16; 1.09 to 1.15 | 1.02 to 1.05; 1.05 |
| Its throughput, worst of each run | **0.72, 0.75, 0.77** | **0.86, 0.87, 0.89** | 0.95, 0.95, 0.95 |
| Its "nothing", added per request, alone; mixed | +24 to 35 ns; +44 to 58 ns | +20 to 26 ns; +16 to 18 ns | +2 to 5 ns; +5 to 6 ns |
| WebAssembly: reference; "nothing" added | 1.04 and 1.09 (one run); +30 to 32 ns | not measured | 0.94 to 1.11; +15 to 20 ns |
| HotSpot, Graal compiler: reference; "nothing" added | 1.00 to 1.03; +5 to 7 ns | not measured | 0.99 to 1.03; +2 to 3 ns |
| HotSpot, C2: reference; "nothing" added | 0.94 to 1.00; +10 to 12 ns | not measured | 0.90 to 1.01; +1 ns |
| Native image: reference; "nothing" added | 1.03 (one run); +15 to 16 ns | not measured | 0.98 to 1.00; +0 to 1 ns |

**Version 2: no type tests on the path.** Scala.js tests an instance against a trait by looking the trait up among the
class's ancestors: `$is_…ContainerRequestFilter(obj)` is `obj.$classData.ancestors.…ContainerRequestFilter`. Every class
has an ancestors object of its own, so at a call site that sees several providers V8 has to look the property up
megamorphically; mixed plans, which bring more classes to the same sites, made it worse (1.31 to 1.40 against 1.23 to
1.26 alone). The plan now holds every member in the array of its form, decided at deployment, with null in the other's;
the pipeline tests an element for null. Whether a resource method returns a `Future` is its signature's, so the result
is not tested either. The arrays are typed, so the synchronous path neither tests nor casts a member's type. This took
JavaScript's throughput from at most 0.77 to at least 0.86, which bears the explanation out.

**Version 3: the stages in one method.** The loop called `step` once per stage, inside a `try`, and `step` dispatched
with a `@switch` to a method per stage: some sixteen calls per request for nine stages. Now the stages follow each other
in one method, each entered when the exchange is at it (`if ex.stage == Params then …`); a wait records the stage and
the position and returns, and the later turn enters the same method, which goes on where the request waited. An
exception is mapped and the same method goes on from the stage `failed` sets. This took JavaScript's throughput from at
most 0.89 to 0.95. Why V8 did not remove the calls itself was not examined. Between versions 1 and 3, what the runtime
itself adds fell from 10 to 16 ns to at most 1 ns with C2 and in the native image as well; version 2 was measured on
JavaScript only, so there the two changes are not told apart.

Both are explanations an optimisation removes, in the kill criterion's words. They change how 8.2 and 15.1 describe the
runtime (C37, C38).

### 4.4 Allocation

The mechanism allocates nothing. With C2 and escape analysis off (`-XX:-DoEscapeAnalysis -XX:-OptimizeStringConcat`),
so that the JIT removes no object on either side, both sides allocate the same bytes per request: 2744 and 2744 for the
reference request, 280 and 280 for "nothing", in every version. With C2 as shipped, and in the native image, the two are
equal too, or the mechanism's side is 24 bytes lighter. Only the Graal compiler removes more on the straight-line side:
of the 280 bytes of "nothing" it keeps 104 there and 248 in the pipeline's method. Those bytes are the request's own
objects, the exchange, its arguments and the response, which both sides make, as the run without escape analysis shows;
in a server the exchange escapes to the floor anyway. In version 1 the same compiler also removed 1224 bytes more on the
straight-line side in two of three runs (1464 against 2712 bytes), about the size of the JSON writer's buffer, a
`StringBuilder` of 1200 characters. Neither is the mechanism's.

## 5. What changes in the architecture

For draft 0.4, in addition to MATERIAL.md's C14 to C30 and experiment 5's C31 to C36:

| # | Where | Change |
|---|---|---|
| C37 | 8.2, 15.1 | "The synchronous path pays one type test per stage" replaced: the plan holds every member in the array of its form, decided at deployment, and the pipeline tests an array element for null, never a member's type; whether a resource method returns a `Future` comes from its signature. On Scala.js a type test against a trait is a lookup among the class's ancestors, megamorphic in V8; without the tests Node.js's throughput for the reference request rose from at most 0.77 to at least 0.86 (4.3) |
| C38 | 8.2 | "The pipeline is a loop over the plan" replaced: the stages follow each other in one method, each entered when the exchange is at it; a wait records the stage and the position and returns; the later turn enters the same method. Without the loop that dispatched to a method per stage, Node.js's throughput rose from at most 0.89 to 0.95 (4.3) |
| C39 | 8.2, 17.2 | A-RS4 verified on the server's chains, on four targets (3.2). A synchronous member's `proceed()` runs the rest of the chain and waits only if its future is not complete |
| C40 | 8.1, 8.2, 17.4 | On a platform that blocks, a wait inside `proceed()` lets the request's own turns run, because the rest of the chain is one of them (3.2, `self-wait`). XR-RS1 gains a fourth point: Servlet's `ExchangeConnection.block` on the JVM waits for a callback and runs the exchange's queued tasks while it waits; under JSPI it suspends the turn already. Until then the runtime hands a chain's continuation to the turn that waits for it |
| C41 | 8.2 | Reader interceptors have no counterpart: in a chain whose body reader waits, every reader interceptor comes before it, so it blocks where the platform blocks and is a deployment problem on the JavaScript backend (3.3). The application has none |
| C42 | 8.1, 8.4 | Measured why every continuation goes through `execute`: continued in the callback of whoever completed its future, a request's code ran in another request's turn with that request's bean (3.1). With `execute`, each request's bean was correct in every line on all four targets, made once and destroyed once |
| C43 | 15.2, 18.1 | B-RS4 with 4.2's figures: no allocation by the mechanism; no difference beyond noise on HotSpot, the native image and WebAssembly; 2 to 5 % on Node.js with JavaScript. Kill criterion not reached; one WebAssembly run of six at 0.897 to 0.900, which the others do not repeat (4.2). RS3 measures again with the real runtime, on an idle machine |

## 6. Limits

* The runtime is the experiment's own: no matching (experiment 5's), no CDI, no mapper, no servlet container, bodies as
  strings. B-RS4 compares two runtimes written for it; RS3 measures the real one again (18.2).
* The reference request runs in-process, without HTTP. A request through a server costs microseconds, against which
  JavaScript's 5 to 12 ns are below one percent; B-RS4 is stated against the path alone, and so it is measured.
* The request context is a stand-in with CDI's seam; experiment 3 repeats the interleaving with CDI.
* One turn at a time on the JVM, for a log that is the same everywhere. Turns of two requests at the same time on two
  virtual threads are not exercised here; each has its own `ThreadLocal`, and Servlet's S0 ran that case with CDI
  (Servlet E-S9).
* `self-wait`'s timeout stands for the deadlock; a real floor would hang.
* The machine was not idle during B-RS4 (4.1). The ratios of alternating batches hold up under that, but WebAssembly's
  runs 3 and 6 show its traces; a run on an idle machine would settle run 3.
* Allocation is counted on the JVM and in the native image only. That the mechanism allocates nothing on Node.js rests on
  the code being the same Scala on both.
