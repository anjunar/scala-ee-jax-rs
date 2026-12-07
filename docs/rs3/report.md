# Scala EE JAX-RS — RS3: asynchronous processing

Report of RS3 (`docs/ARCHITECTURE.md` 18.2), the third phase of the server's runtime. It began on the owner's word,
passed on by the project's coordinator on 2026-12-07, to keep the projects moving, with local commits and local
publishing allowed without asking. RS3 builds asynchronous processing: `Future` results, `AsyncResponse`, the
counterparts that wait, parameter binders, streams in and out, on Node.js with both backends as on the JVM. Its
acceptance is interleaving tests on the in-memory seam, the same programs on JavaScript and WebAssembly, and B-RS4. This
report says what was built, what the programs and the measurement show, what RS3 found that the architecture did not
say, and what draft 0.7 changes. Committed locally; nothing is pushed or published beyond the local repository.

Date 2026-12-07. Scala 3.9.0, sbt 2.1.2, Oracle GraalVM 25.0.4.1 (HotSpot with its default JIT, which on this
distribution is the Graal compiler, and with C2 for one count; `native-image` with `--exact-reachability-metadata` and
no metadata file), Scala.js 1.23 (JavaScript, and WebAssembly with JSPI), Node.js 26.4.0, Playwright's Chromium for the
client's browser run, Windows 11 on an Intel Core i7-14700KF. Reflection 1.0.0, scala-ee-annotation and scala-ee-json
1.0.0-SNAPSHOT from `~/.ivy2/local`, offline: nothing was downloaded.

## 1. Result

| Part | Where | Result |
|---|---|---|
| The API | `api`, 2,377 lines (2,219 in RS2) | `@Suspended`, `AsyncResponse`, `TimeoutHandler`, `CompletionCallback`; `AsyncContainerRequestFilter`, `AsyncContainerResponseFilter`, `AsyncParamConverter`, `AsyncMessageBodyReader`; `ParameterBinder`, `AsyncParameterBinder` and their `BindingContext` (2.1) |
| The common module | `common`, 1,073 lines (1,003) | Readers that wait chosen among the readers by the one rule; the reader chain around one, the writer chain's continuation handed to the floor (2.2); whether the platform can block |
| The runtime | `server`, 4,348 lines (3,425) | Stages 1, 3, 5, 6, 9 and 10 of 7.1 in their waiting forms, in the one method of C38; binders; `AsyncResponse` with timeouts on the floor's clock; responses streamed past a threshold, and a failure after the commit; `InputStream` entities read as the client sends; the seam's `block`, `schedule`, `stream`, `open` and `abort`; five new deployment problems and the report's lines (2.2 to 2.7) |
| Conformance | `server-tests`, `sbt serverCheck` | **PASS**: 64 scenarios, 3,196 lines, identical to the golden files on HotSpot, in a native image and on Node.js with both backends; raw output identical to the JVM's (3) |
| Interleaving | scenario `interleaving` | Two requests through five stages that wait, their ten gates opened in **all 252 orders** that keep each request's own: the same two responses in every order, each request answered right after its last gate and never before, no member of one request saw the other, 7 turns per request in every order (3) |
| The client | `sbt clientCheck` | **PASS** on five hosts again, on the changed common module (3) |
| B-RS4 | `server-tests/bench-rs4.ps1` | **Met**: with the counterparts in the application over without, 1.00 on the four targets, alone and mixed, and exactly the same bytes per request. Against RS2's runtime, noise on HotSpot, JavaScript and WebAssembly, and 2 % in a native image, 40 to 50 ns a request in RS3's runtime, not located (4) |
| Negative tests | scenarios `deployment-problems`, `async-deployment` | A synchronous writer interceptor before one that waits, and a reader interceptor before a reader that waits, where the platform cannot block; a member that waits in a bean parameter or in a constructor; `@Suspended` on another type, with a result, or twice; a resource method written without a parameter list (3, F-RS3-1) |

**Acceptance** (18.2):

* Interleaving tests on the in-memory seam: **met**. Seven scenarios, 380 lines; the interleaving scenario runs every
  order of two requests' ten gates.
* The same programs on JavaScript and WebAssembly: **met**. The check's raw output is the same on the four hosts; a
  scenario sets whether its application may block, and the in-memory floor blocks by running the queued turns, so that
  a log of blocking is the same where nothing can block (2.7).
* B-RS4: **met** (4). With the counterparts that wait in the application, the synchronous request takes the time it
  takes without them on HotSpot, in a native image, on JavaScript and on WebAssembly, and makes exactly the same bytes.

## 2. What is built

### 2.1 The API

Of `scala-ee-jax-rs-api`, beside what CL1 to RS2 built:

* **`container`**: `@Suspended`; `AsyncResponse` with `resume(value)`, `resume(failure)`, `cancel()`,
  `cancel(retryAfterSeconds)`, `isSuspended`, `isCancelled`, `isDone`, `setTimeout(FiniteDuration)`,
  `setTimeoutHandler` and `register(CompletionCallback)`; `TimeoutHandler`, `CompletionCallback` with the failure as an
  `Option`; `AsyncContainerRequestFilter` and `AsyncContainerResponseFilter`, returning `Future[Unit]`. Jakarta's
  `ConnectionCallback` is optional there (Spec 8.2.1, S68) and is not built.
* **`ext`**: `AsyncParamConverter[T]` and `ParamConverterProvider.getAsyncConverter`, by default none, so that a
  provider offers either form for a type; `AsyncMessageBodyReader[T]`, chosen among the readers (2.2); the server's
  `AsyncWriterInterceptor`, which RS2 refused; `ParameterBinder[T]` and `AsyncParameterBinder[T]`, chosen by the
  parameter's type and annotations, with a `BindingContext` that gives the parameter, `ResourceInfo`, `UriInfo` with the
  bound path values, the headers, the security context, the media type, the entity's bytes and a stream over them, the
  `Providers` and the request's properties (10.7).
* **The model**: `ParameterSource.Suspended`, and `Bound(binder: String)` for a parameter a binder supplies. RS1's
  `Bound` held the binder's class descriptor; a binder may be an instance registered as an object, so the model names it
  (C94).

### 2.2 Stages that wait

The plan of each resource method holds, per kind, the array of its synchronous members and, where any waits, the array
of the waiting ones, null where none does; the pipeline tests an element for null, never a member's type (C37). The
stages follow each other in one method, `Call.pipeline`, entered at the stage the call is at (C38). A waiting member
whose future is complete is continued at once; one that is not records its position and its future, and the turn ends
with `onComplete(_ => exchange.execute(() => run()))` on the parasitic context, so that the request goes on in a turn of
its own and never in the callback of whoever completed the future (8.1, C42). The next turn takes the future's value
or throws its failure, which 7.6 answers like any other.

| Stage (7.1) | What waits | Where it is continued |
|---|---|---|
| 1, 3 | `AsyncContainerRequestFilter`, pre-matching and after matching | At the next filter; an `abortWith` from the callback answers as a synchronous filter's does |
| 5 | `AsyncParamConverter`, also of each element of a `Seq` or an `Option`; `AsyncParameterBinder`; `AsyncMessageBodyReader` | At the next parameter. A list's values convert together and are awaited together (`Future.sequence`); parameters convert one after another, in their order (F-RS3-4) |
| 6 | A `Future` result | As 7.5 answers its value |
| 6 | A `@Suspended AsyncResponse` | In the turn the answer queues (2.4) |
| 9 | `AsyncContainerResponseFilter` | At the next filter |
| 10 | `AsyncWriterInterceptor` | When the chain's future completes |

A plan whose parameters do not wait binds them as RS1 did, with no array of futures and no position; a plan whose
writer chain does not wait gets the chain without the means to wait (C37's rule, applied to every stage). So the
synchronous path allocates nothing for the mechanism; 4 measures it.

**Chains** (8.2, C39 to C41). The writer chain runs in its waiting form up to its last waiting member. A waiting
interceptor's `proceed()` gives a `Future`: called while its `aroundWriteTo` runs, on that thread, it runs the rest of
the chain at once; called later, from a callback, it queues the rest as a turn of the request's own through `execute`,
so that the writer and the interceptors after it write in the request's turn (8.1). A synchronous interceptor before
the last waiting one waits inside its `proceed()` through the seam's `block`. A reader that waits is chosen among the
readers by nearness, media type and priority, as one of them; without reader interceptors its future is the stage's,
and a reader interceptor before it waits inside its `proceed()` through `block` (C41). Where the deployment says the
platform cannot block (2.6), both are problems of the deployment.

### 2.3 Parameter binders

A parameter that is neither `@Context`, `@BeanParam` nor `@Suspended` is offered to the application's binders first,
in the order of their priorities; the first whose `binds(type, annotations)` answers true supplies it, and the model
records `Bound(name)`. A binder sees the whole request, the body read first, and may use the parameter's own
annotations: the conformance program's `PreparingBinder` takes the path variable its `@PathParam` names. A binder that
waits is continued as a converter is; its failure is answered as it is where it is a `WebApplicationException`, else as
7.6 answers any exception. RS0's mapper glue used binders for `PreparedChange[T]` (C44); RS5 builds that on these.

### 2.4 `AsyncResponse`

A method that takes a `@Suspended AsyncResponse` returns `Unit` and answers through it (7.5). Its members may be called
from any thread; its state is guarded by its monitor, and every answer queues the request's next turn through
`execute`, where stage 8 writes it (8.1). So an answer given inside the method takes a second turn, which the
`async-response` scenario shows.

* `resume(value)`: a `Response` as built, `null` as 204, any other value as the entity, written as the type of its
  class. `resume(failure)`: 7.6 answers it, a `NotFoundException` with 404, an `IllegalStateException` with 500 and a
  report. The first answer wins; a later one returns false.
* `cancel()` and `cancel(retryAfterSeconds)`: 503, with `Retry-After` for the second (Spec 8.2.1).
* `setTimeout(duration)` sets a timer on the floor's clock through the seam's `schedule`; a new timeout replaces the old
  one. When it comes due, in a turn of the request, the handler runs; where it neither answered nor set a new timeout, the
  answer is 503 (C26). A handler that throws is answered as an exception.
* `register(callback)`: the callbacks run once, after the response is written or ended, with the exception no mapper
  answered, if any.
* A method that throws before an answer is answered as its exception, and the `AsyncResponse` is done.

### 2.5 Streams

* **Out.** The response's body goes into a buffer of the deployment's threshold, 8192 bytes unless the property
  `com.anjunar.scalaee.rs.response.buffer` says otherwise. Within it, the response is sent whole with
  `Content-Length`, and a writer that fails can still become an error response. Past it, the response is committed with
  its status and headers as they are, through the seam's `open`, and the rest goes through the floor's stream; the
  buffer and the stream are one object, as RS2's buffer was. A failure after the commit cannot become a response: it
  goes to the floor's report, and the floor ends the response unfinished through `abort`. A committed `HEAD` response
  writes nothing.
* **In.** An entity parameter typed `InputStream` reads the floor's stream as the client sends where the deployment may
  block and nothing has read the body before, that is no request filter and no form parameter (C85). Elsewhere it reads
  the body read whole first. The deployment report says which, per method: `body: read as the client sends`, or
  `body: read whole first; the stream reads memory`.

### 2.6 Deployment

`RestApplication.builder.blocking(possible)` says whether the platform the application runs on may block. Its default
is the platform's: yes on the JVM and in a native image, no on Scala.js; an application on WebAssembly with JSPI whose
floor blocks says yes. It decides the problems of 8.2's chains and the `InputStream` entity of 2.5. New problems, each
a negative test (3):

| Problem | Where |
|---|---|
| A synchronous writer interceptor before one that waits, where the platform cannot block; global, or per method where name binding or a dynamic feature puts it there | Every platform that cannot block |
| A reader interceptor before a reader that waits, where the platform cannot block (C41) | The same |
| A member that waits in a `@BeanParam`: a bean is made without waiting | Every platform |
| A constructor's parameter that waits: a resource instance is made without waiting (9.3) | Every platform |
| `@Suspended` on a parameter of another type than `AsyncResponse`, on a method that returns something, twice on one method | Every platform |
| A member that carries an HTTP method or `@Path` and has no parameter list (F-RS3-1) | Every platform |

The **report** names every waiting member with ", waits" after its priority, and each route's `waits:` line lists its
stages that may wait in their order: the body, pre-matching filters, request filters, parameters, the result as a
`Future`, the response through an `AsyncResponse`, response filters, writer interceptors. A converter that waits is
described as "X's converter, which waits", a bound parameter as "bound by X".

### 2.7 The seam and its in-memory floor

`RestExchange` gains `block(future)`, which waits where the request stands and lets the request's queued turns run
meanwhile (8.1, C40), and `schedule(millis, task)`, a timer that runs its task as a turn of the request and gives a
function that cancels it. `RequestBody` gains `stream`; `ResponseSink` gains `open(status, headers)`, which commits the
response and gives the stream for the rest, and `abort(cause)`, which ends a committed response unfinished.

The in-memory floor keeps one queue of turns for all its requests and runs them when the test says so. Its clock is the
test's: `advance(millis)` queues the timers that come due. `later(task)` queues a turn of the test's own, what the
network does between turns. `MemoryBody` is a body that arrives in parts, as the test writes them. `block` runs the
queued turns, of any request, until the future completes, and fails the test where none of them completes it; a floor
made with `canBlock = false` refuses. Because the floor blocks by running turns and not by holding a thread, a scenario
of blocking gives the same log on Node.js as on the JVM. A response records whether it was committed, how many writes
its stream took, and why it was ended unfinished.

## 3. The conformance program

Seven scenarios join RS2's 57, in `server-tests` (`Rs3.scala`, `Main.scala`). What a database or a remote service would
complete is a gate, a named promise the scenario opens between turns, so that the log shows which turn of which request
goes on where, and providers write a trace of what they did.

| Scenario | What it shows |
|---|---|
| `async-filters` | Two requests through a request filter that waits, a synchronous one after it and a response filter that waits, their gates opened crosswise: each goes on in its own turn and sees its own request. A filter that refuses after waiting, a filter's future that fails with a `ForbiddenException`, a gate opened before the request: no turn more. A response filter that fails: 500 and a report |
| `async-parameters` | A converter that waits, for one parameter, for two (the second after the first, which was done already), for a `Seq` whose values load together and an `Option` after them; a converter's `NotFoundException` and another failure (404 with the converter's name); a synchronous binder and one that waits, with its `@PathParam`, and its 409; a reader that waits, a reader's failure (400); a reader interceptor before it on a floor that blocks: its `proceed()` waits once while the floor runs the turn that resolves the reference |
| `async-response` | `resume` within the method, with a value, a `Response`, `null`, a mapped and an unmapped exception, a second `resume`; `cancel(5)`; three timeouts on the floor's clock, at 99 ms nothing, at 100 ms 503, a handler's answer and a handler's new timeout, then 503 at 150 ms; `resume` after the end; a method that throws first. Callbacks with their failure |
| `async-writer` | Two requests through a writer interceptor that waits and proceeds from its callback, a synchronous one after it; a synchronous one before it on a floor that blocks |
| `streams` | A buffer of 16 bytes: a body within it with `Content-Length`; one past it, committed and streamed in four writes; a failure before the commit (500) and after it (ended unfinished, reported); a string past it; `HEAD`; an upload read as the client sends, three waits for three parts, and the same where nothing blocks, read whole first |
| `async-deployment` | The report of an application with every RS3 member, with `, waits` and the `waits:` lines; the body line where nothing blocks; six problems where nothing blocks, and the first three deploying where the platform blocks |
| `interleaving` | 18.3's interleaving test: two requests through a request filter, a converter, a `Future` result, a response filter and a writer interceptor that wait, with a gate each, opened in all 252 orders; 1 above |

The check's raw output is the same on all four hosts (`docs/rs3/evidence/serverCheck-summary.txt`). Two golden files
of RS2 changed: `deployment-problems`, where the provider check lists the traits that wait and a resource method
without a parameter list is a new case, and `providers-deployment`, which loses RS2's case of an
`AsyncWriterInterceptor`, now built.

## 4. B-RS4

B-RS4 (15.2): "the synchronous path with and without waiting counterparts in the application: no allocation by the
mechanism; no difference beyond noise, and at most 5 % on JavaScript (C43)". RS0 measured it on two runtimes written
for the purpose (experiment 4); C43 left it to RS3 to measure again with the real runtime, on an idle machine.

### 4.1 How it was measured

Two comparisons, both on the in-memory exchange of `BenchRs4.scala`, which allocates nothing per request itself:

* **RS3's runtime against RS2's.** The same benchmark built in RS2's tree (`git archive 2a9eace`, with the benchmark's
  three files copied in) and in RS3's. Experiment 4's reference request: a path parameter through a converter, two
  request filters, a response filter, a writer interceptor, 1035 bytes of JSON; and a request to a method without
  providers, where the runtime's own work is all there is. RS2 has no counterparts that wait, so the difference is what
  the mechanism, and the rest of RS3, cost the synchronous path. In each process, two seconds of warm-up over both, then
  nine rounds of 500 ms that time each in batches of 1000, and the median of the rounds; then the bytes per request from
  the thread's allocation counter over 200,000 requests, on the JVM and in the native image (Node.js has no such
  counter). Five pairs of processes per target, RS2's and RS3's in turn, the side that goes first alternating.
* **With and without the counterparts in the application** (`bench rs4-mixed`, RS0's method, `docs/rs0/exp4.md`
  4.1), as 15.2 states B-RS4. In one process of RS3's, the reference application against the same application with a
  converter, request and response filters, a writer interceptor and a resource method that wait, on routes of their
  own; batches of 1000 in turn; alone, and mixed, where 20,000 requests went through the counterparts before every
  round, so that the call sites have seen both forms. Three processes per target.
* **Exact bytes.** HotSpot's interpreter (`-Xint`) and C2 with its escape analysis off (`-XX:-UseJVMCICompiler
  -XX:-DoEscapeAnalysis -XX:-OptimizeStringConcat`, as RS0 counted them, `docs/rs0/exp4.md` 4.4) keep every object the
  code makes. HotSpot's default JIT on this distribution is the Graal compiler, whose escape analysis removes more or
  less by process; the native image has an escape analysis of its own.
* **The machine.** `server-tests/bench-rs4.ps1` pins every process to the performance cores, logical processors 0 to
  15 of the i7-14700KF, and starts each once no other process has used more than two processors, nor all the others
  together more than three, in three samples three seconds apart. What else ran above half a processor is logged with
  each row; a row during which another process passed those limits is marked in the table. Other sessions on the
  machine announced their loads, and the run kept out of them.
* The JavaScript and WebAssembly programs were linked by a fresh sbt server, and their output was compared with the
  JVM's before the run: no line differs (F-RS3-7).

### 4.2 Figures

The run of 20:05 to 20:31 (`evidence/rs4.txt`), as `node server-tests/bench-rs4-summary.mjs` tables it: per target
the median of the processes, each process's figure in brackets. The run's three processes for the target without
escape analysis are left out with `--targets=`: they ran with the Graal compiler (see "On the way" below).

| Target | Reference, RS2 | Reference, RS3 | RS3 over RS2, per pair; of the medians | Without providers, RS2; RS3 | Bytes per request, RS2 / RS3 (reference; without providers) | With the counterparts over without, alone; mixed (per process) | Bytes, without / with / through them |
|---|---|---|---|---|---|---|---|
| HotSpot | 1105.4 ns (1113.1*, 1100.0*, 1119.4*, 1067.0*, 1105.4*) | 1087.9 ns (1142.8, 1087.8, 1074.2, 1087.9, 1114.2*) | 1.03, 0.99, 0.96, 1.02, 1.01; **0.98** | 736.2; 693.8 ns | 7816; 4560 / 7920; 4664 or 7872; 4616 or 7840; 4584 or 7816; 4560 | 1.00*, 1.01*, 1.00*; 1.00*, 1.00*, 1.00* | 7816 / 7816 / 7296 |
| native image | 1948.7 ns (1972.1, 1948.7, 1949.7, 1946.9, 1946.2) | 1993.6 ns (2012.1, 1993.6, 1979.2, 1986.8, 1994.4) | 1.02, 1.02, 1.02, 1.02, 1.02; **1.02** | 1169.1; 1221.1 ns | 8312; 5032 / 8336; 5056 | 1.00, 1.00*, 1.00; 1.00, 1.00*, 1.00 | 8336 / 8336 / 7832 |
| JavaScript | 5587.8 ns (5587.8, 5593.5, 5624.6*, 5568.0, 5496.9) | 5611.3 ns (5521.1, 5658.7, 5688.1, 5611.3, 5583.8) | 0.99, 1.01, 1.01, 1.01, 1.02; **1.00** | 3982.3; 4014.0 ns | not counted / not counted | 1.00, 1.00, 1.00; 1.00, 1.00, 1.00 | not counted |
| WebAssembly | 9494.7 ns (9494.7, 9552.3, 9423.4, 9503.4, 9393.2) | 9443.9 ns (9443.9, 9413.2, 9470.8, 9461.8, 9365.4) | 0.99, 0.99, 1.01, 1.00, 1.00; **0.99** | 4253.7; 4314.2 ns | not counted / not counted | 1.00, 1.00, 1.00; 1.00, 1.00, 1.00 | not counted |

52 processes; 11 with another process above two processors, or all others above three, while they ran (marked *).

**B-RS4 as 15.2 states it: met.** With the counterparts in the application the synchronous request took the time it
took without them: 1.00 in every process on the four targets, alone and mixed, but one HotSpot process alone at 1.01,
and no round outside 0.98 to 1.01. It makes the same bytes with them as without, exactly: 9,792 per request in
HotSpot's interpreter and with C2 without escape analysis, and as compiled 7,816 on HotSpot and 8,336 in a native
image. The mechanism allocates nothing, and on JavaScript, where RS0's runtimes cost 2 to 5 %, no difference is left.
A request through the counterparts themselves, their futures complete, is not part of B-RS4: its application has one
request filter fewer than the reference and sets no property, so that its 9,120 bytes compare with nothing.

**RS3's runtime against RS2's.** On JavaScript RS3 took 1.00 of RS2's time for the reference request and on
WebAssembly 0.99, every pair within 0.99 and 1.02, and 1.01 on both without providers. On HotSpot 0.98, but every
process of RS2's there ran beside other programs that used more than two processors; three pairs again on a quiet
machine at 21:00 gave 0.97, and 0.95 without providers (`evidence/rs4-hotspot-quiet.txt`). In a native image RS3 took
2 % longer for the reference request in all five pairs and 4 % without providers, 1,221 ns against 1,169, and made 24
bytes more per request.

**The bytes.** Counted exactly, RS3 makes RS2's bytes: 9,792 per reference request and 6,200 without providers, in
HotSpot's interpreter and with C2 without escape analysis alike (`evidence/rs4-interpreter.txt`,
`evidence/rs4-c2.txt`). Each object of the runtime has RS2's size on HotSpot (`evidence/rs4-object-sizes.txt`): the
call 144 bytes once the waiting state left it (F-RS3-8), and the three objects with a field more than in RS2, the
response with its call, the response buffer with its response and the writer chain with its way to the request's next
turn, fit the field in the padding behind HotSpot's 12-byte header. A native image's header has 8 bytes, and there
each of the three reaches the next multiple of 8: the 24 bytes, the same in every process. Compiled, the counts are
what the escape analysis leaves: the Graal compiler left RS2 7,816 bytes in every process of the run and 7,784 once
after it, and RS3 7,816 to 7,920 by process.

**The native image's 2 %.** It is RS3's runtime's, not its test program's. Built with RS2's test program (E1: RS2's
`server-tests` in RS3's tree), RS3's runtime took 1.02 of RS2's time for the reference request in three pairs and 1.04
without providers; RS3 took 1.00 and 1.01 of E1's (`evidence/rs4-native-e1.txt`). It is 40 to 50 ns a request, with
providers and without, so a cost of the request's own path, not of a provider. HotSpot, whose JIT compiles with the
profiles the run gathered, shows none of it, nor do V8's two backends; the native image, compiled ahead of time without
profiles, does. Where in the runtime it goes is not located; RS6's benchmarks can profile the native image (6).

**On the way.** A first run at 18:08 was cut off after HotSpot's ten processes, and it showed the script's own faults:
PowerShell unrolled a set of one process and a command of one element, so that the check for a quiet machine never
waited and the native image did not start. The target without escape analysis then lacked `-XX:-UseJVMCICompiler`:
HotSpot's JIT on this distribution is the Graal compiler, which C2's flags do not reach, so that the run's three
processes for that target ran with the Graal compiler like the others. All three faults are fixed in
`bench-rs4.ps1`, and the count with C2 was made again (`evidence/rs4-c2.txt`). The script's own sampling, every two
seconds through WMI, kept `WmiPrvSE` at 60 to 200 % of a processor while each process ran, on both sides alike.

## 5. Findings

**F-RS3-1, a resource method needs its parameter list.** The conformance program's own stream resource first
declared `@GET def small: StreamingOutput`, without parentheses, and its requests got 404. To Reflection a `def`
without a parameter list is a property, not a method, so the model never saw the annotation, and nothing said so. The
model now reports any member with an HTTP method or `@Path` that has no parameter list, with the form to write. Java's
JAX-RS has no such case; a Scala user will meet it.

**F-RS3-2, the floor's `block` is the seam's.** 8.1's last paragraph left two ways for a synchronous member that waits
inside a chain: Servlet's `ExchangeConnection.block` running the exchange's queued tasks (XR-RS1's fourth point), or
the runtime handing the chain's continuation to the turn that waits. RS3 puts it in the seam: `RestExchange.block`
must let the request's queued turns run while it waits. The in-memory floor does it by running its queue; RS4's
adapter can do it with a queue of its own per exchange where Servlet's `block` does not, so the runtime holds no
monitor and the WebAssembly floor, which suspends instead, needs nothing more.

**F-RS3-3, the body is a stage that waits wherever it is read.** C85 reads the body before stage 1 where a request
filter runs, so that a filter can read the entity's stream. The report's `waits:` line therefore names "the body" for
every route with a request filter, a `GET` too; on a request without a body that stage is passed at once. An
`InputStream` entity is read as the client sends only on a route without request filters and form parameters.

**F-RS3-4, the order of waiting parameters.** A list's values are converted together and awaited together; parameters
are converted one after another, in their order. Loading by the database is the application's reason for converters
that wait (8.2), and one request's loads in sequence keep one connection and one transaction in order. A list's values
are independent of each other, and the converter may batch them.

**F-RS3-5, an answer within the method takes a turn.** Every answer of an `AsyncResponse` queues the request's next
turn, also one given while the method runs. Writing it inline would save a turn in that case, but the method's own
turn would then write while the method's caller still holds it, and the two cases would take different paths. One path
for both costs one turn where it is cheapest.

**F-RS3-6, the in-memory response needed its commit recorded.** The floor's first `MemoryResponse` counted a response
as streamed where it had writes; a committed `HEAD` response has none. It records the commit now.

**F-RS3-7, a stale link in a long-running sbt server.** B-RS4's exchange (4.1) is a second class that implements
`RequestBody`. Linked by the sbt server that had linked the program before, Scala.js 1.23's incremental optimizer took
it for the only one: it inlined `RequestBody.present` and `bytes` to the benchmark's and dropped the floor's, so that
the JavaScript program read every body as empty (nine lines of the check differed) and WebAssembly stopped with an
illegal cast. The IR was right, and a new sbt server linked it correctly. The four-host check found it; the runs of
4 therefore use programs linked by a fresh server whose output was compared with the JVM's first. Not yet reported to
Scala.js: a reduced case is still to be made.

**F-RS3-8, the waiting state is an object of its own.** RS3's first form kept what a request needs while a stage
waits in the call itself: the future, the member to go on at, an exception not yet mapped, the `AsyncResponse`, the
response with its providers, the writer chain and the type it writes. Nine fields made every call 32 bytes larger,
176 bytes instead of RS2's 144 on HotSpot, whether a stage waited or not. They are now one object, made the first time
a stage waits for a future that is not complete, a body outgrows the buffer or an `AsyncResponse` is made. The call
has RS2's size again, and a request that waits for nothing makes exactly RS2's bytes, counted in HotSpot's interpreter
and with C2 without escape analysis (4.2). Three fields that RS3 adds to RS2's objects remain, the response's call, the
buffer's response and the writer chain's way to the request's next turn: on HotSpot they fit the padding, in a native
image they cost 24 bytes per request (4.2). 8.2 says what a request keeps while it waits.

## 6. What RS3 leaves

* To RS4: the servlet adapter's `block`, `schedule`, `open`, `abort` and `stream` on both of Servlet's engines, with
  `block` letting the exchange's queued tasks run (F-RS3-2); CDI's contexts around each of a request's turns, verified by
  the interleaving test with CDI (18.3); `ConnectionCallback` if the adapter can see a client leave.
* To RS5: the mapper's `PreparedChange[T]` on the binders; its reader that waits for the resolver (12.4).
* To RS6: the differences of `AsyncResponse` and of streaming from RESTEasy, in `docs/differences-from-resteasy.md`;
  the native image's 40 to 50 ns a request in RS3's runtime against RS2's (4.2), with a profile of the native image.

## 7. Changes for draft 0.7

| Id | Section | Change |
|---|---|---|
| C94 | 5.1, 7.2, 10.7 | `Bound(binder: String)`, the binder by its name; binders as built: offered first for a parameter without `@Context`, `@BeanParam` or `@Suspended`, by priority, with a `BindingContext` |
| C95 | 7.5, 8.3 | `AsyncResponse` as built: every answer in a turn of the request's own; `resume(null)` 204; `cancel` 503 with `Retry-After`; the timeout on the floor's clock, a handler's new timeout; callbacks after the end (F-RS3-5) |
| C96 | 8.1, 9.5 | The seam's `block` lets the request's queued turns run; `schedule`; `RequestBody.stream`; `ResponseSink.open` and `abort` (F-RS3-2) |
| C97 | 8.2 | The stages that wait as built, with the order of waiting parameters (F-RS3-4); a waiting interceptor's `proceed()` from a callback continues in a turn of the request's own; what a request keeps while a stage waits, an object of its own (F-RS3-8) |
| C98 | 8.5 | The response's buffer and its threshold, the commit, a failure after it; an `InputStream` entity read as the client sends where the deployment may block and nothing read the body (F-RS3-3) |
| C99 | 9.2, 9.4 | `blocking(possible)` with the platform's default; the five new problems and the resource method without a parameter list (F-RS3-1); the report's `waits:` lines |
| C100 | 1, 8.2, 15.2, 17.1, 17.3 | B-RS4 on the real runtime: met on the four targets, the bytes equal exactly; against RS2's runtime noise, but 2 to 4 % in a native image (4) |
| C101 | 18.2, 18.3, App. A | RS3 built (E-RS12); the interleaving test as built; RS4 next |

## 8. Next: RS4

RS4 (18.2): `scala-ee-jax-rs-servlet` with `SeBootstrap`; `scala-ee-jax-rs-cdi`; the test kit, with the client's
in-memory engine. Acceptance: the conformance programs through the servlet on both engines; a native image with CDI and
no metadata; a wrong resource method failing `cdiValidate`; B-RS1, B-RS2, B-RS7.

Evidence: `docs/rs3/evidence/` (both checks' summaries; B-RS4's run, its follow-ups in a native image and on HotSpot,
the counts in the interpreter and with C2, the objects' sizes), `server-tests/golden/`,
`server-tests/bench-rs4.ps1`.
