# Scala EE JAX-RS — RS4: the servlet adapter, CDI and the test kit

Report of RS4 (`docs/ARCHITECTURE.md` 18.2), the fourth phase of the server's runtime. It began on the owner's word,
passed on by the project's coordinator on 2026-12-07 ("fange mit den offenen Punkten außer das ORM an"), with local
commits and local publishing allowed without asking. RS4 puts the runtime on its floor: the adapter to Scala EE Servlet
with `SeBootstrap`, the CDI module, and a test kit on the in-memory floor with a client engine. Its acceptance is the
conformance programs through the servlet on both engines, a native image with CDI and no metadata, a wrong resource
method failing `cdiValidate`, and the budgets B-RS1, B-RS2 and B-RS7. This report says what was built, what the
programs and the measurement show, what RS4 found that the architecture did not say, and what draft 0.8 changes.
Committed locally; nothing is pushed or published beyond the local repository.

Date 2026-12-07. Scala 3.9.0, sbt 2.1.2, Oracle GraalVM 25.0.4.1 (`native-image` with `--exact-reachability-metadata`
and no metadata file), Scala.js 1.23 (JavaScript, and WebAssembly with JSPI), Node.js 26.4.0, Windows 11 on an Intel Core
i7-14700KF. Reflection 1.0.0; scala-ee-servlet (S6), scala-ee-cdi, scala-ee-json and the mapper 1.0.0-SNAPSHOT from
`~/.ivy2/local`, offline. The sibling repositories were read, not changed.

## 1. Result

| Part | Where | Result |
|---|---|---|
| The adapter | `servlet`, `RestServlet` and `SeBootstrap`, 570 lines | The runtime as one servlet on both of Servlet's engines, with the whole seam of 9.5: the body whole up to a limit or as a stream, a committed stream, `block`, `schedule`, `abort`, the security context, the adapter's own queue of turns (2.1) |
| The CDI module | `cdi`, `RestCdiExtension` and `RestCdi`, 231 lines | Stereotypes, invokers, the context types as synthetic beans, the deployment as CDI's deployment problems, an instance factory over the bean manager, registration beside Servlet's CDI module (2.2) |
| The test kit | `testkit`, `RestTestKit`, 129 lines | An application on the in-memory floor, requests and responses as values, a client engine that sends to the floor in the same process (2.3) |
| `serverCheck`, `clientCheck` | unchanged programs | **PASS**, run first: 64 scenarios, 3,196 lines on four hosts; 19 scenarios on five hosts |
| `servletCheck` | `servlet-tests`, a Node.js probe over sockets | **PASS** on Servlet's JVM engine and on its Node.js engine with JavaScript: 5 scenarios, 70 lines, the same but for the upload that only a platform that blocks accepts (3.1) |
| `cdiCheck` | `cdi-tests` through Servlet's test kit and `ServletCdi` | **PASS**: 3 scenarios, 102 lines, identical on HotSpot, in a native image without metadata (built in 60 s), on Node.js with JavaScript and with WebAssembly (3.2) |
| `cdiValidateCheck` | `cdi-broken` | **PASS**: `cdiValidate` fails with the wrong `@PathParam` as a CDI deployment problem (3.3) |
| `testkitCheck` | `testkit-tests` | **PASS**: 3 scenarios, 15 lines, identical on the four hosts (3.4) |
| B-RS1, B-RS2, B-RS7 | `bench`, `bench/b-rs.ps1` on rs0's driver | B-RS1 **met**, 1.18 of RESTEasy with a seventh of its p99; B-RS2 **met**, 0.88 of a bare servlet; B-RS7 **missed**, the string form 0.66 of a bare servlet on Node.js against 0.8 (4) |

**Acceptance** (18.2):

* The conformance programs through the servlet on both engines: **met in a narrower form** than the status note
  planned. `servletCheck` runs a program of its own through `SeBootstrap` on both engines; it does not replay
  `server-tests`' 64 scenarios through the servlet, and it has no native-image and no WebAssembly host (3.1, 6).
* A native image with CDI and no metadata: **met** (`cdiCheck`).
* A wrong resource method failing `cdiValidate`: **met**, as a deployment problem rather than a definition error at the
  class's line (F-RS4-6).
* B-RS1 and B-RS2: **met**. B-RS7: **missed**, as in RS0 (4, F-RS4-12).

## 2. What is built

### 2.1 The adapter

`scala-ee-jax-rs-servlet`, package `com.anjunar.scalaee.rs.servlet`, on `scala-ee-servlet` (S6), JVM and Scala.js rows.
It follows the design of the status note (`docs/rs4/status.md`), RS0's experiment 6 grown to the whole seam:

* **`RestServlet(application, options)`**, an `HttpServlet` whose `service` makes a `RestExchange` of the servlet
  request. The path below the context path and the mapping's literal prefix, not decoded; a prefix written with escapes
  is a 404 with no body (C62). Header names in lower case, built once and only when asked (C70).
* **The body.** Whole, one loop over the input stream into an array of the declared length or a growing buffer when
  chunked, up to `maxBodySize` (10 MiB by default, Servlet's `maxEntitySize`); beyond it 413. As a stream where the
  deployment may block.
* **The response.** Status and headers through the servlet response, then the body, after which Servlet ends the
  exchange; `open` commits with `flushBuffer()` and the stream's `close` ends the response.
* **Turns.** A queue of the adapter's own per exchange (XR-RS1's fourth point, F-RS3-2): a task queued while a turn of
  the request runs is drained by that turn; otherwise one drain turn is asked for with `AsyncContext.start`. At the end
  of `service`, a response not yet finished goes asynchronous with Servlet's timeout off (`asyncTimeout = 0`): the
  runtime owns `AsyncResponse`'s timeouts. The publication is decided under one lock, so that a task arriving between
  the last drain and `startAsync` is not lost.
* **`block`**: on the JVM the exchange's monitor, running queued tasks while it waits; on WebAssembly with JSPI and
  Servlet's `DirectStyle`, the same loop with `js.await` inside `Suspension.run`, behind a link-time condition.
* **`schedule`**: timers of the adapter's own (F-RS4-3), a daemon `ScheduledThreadPoolExecutor` on the JVM and
  `setTimeout` on Scala.js, replaceable through `RestServletOptions.timers`, with `Timers.of(scheduler)` over Servlet's
  `Scheduler` so that a manual clock can drive them.
* **`abort`**: in the servlet's first turn, thrown from `service` once `handle` returns, so that Servlet closes the
  connection and the client sees the response incomplete; in a later turn, thrown from that turn, which Servlet ends
  normally (F-RS4-2).
* **The security context** from the servlet request: `isSecure` and the authentication scheme; no user and no roles
  (F-RS4-5).
* **Registration** is explicit: `RestServlet.info(application, options)`, mapped to `applicationPath + "/*"` and
  asynchronous, and `RestServlet.initializer(application, options)`. No initializer is discovered through
  `@HandlesTypes`: it would build an application of its own without CDI's instances, and where CDI's module registers
  too, the order of the initializers would decide which one serves (C104).
* **`SeBootstrap.start(application, configuration): Future[Instance]`**: a container, a deployment with the one
  servlet, an `HttpServer` listener on the configured port (0 for a free one); it completes when the server listens,
  and the instance gives the port, the base URI and `stop()`.

### 2.2 The CDI module

`scala-ee-jax-rs-cdi`, on `scala-ee-cdi-api` and the adapter, on RS0's experiment 3:

* **Discovery.** `@Path` is a stereotype whose scope is `@Dependent`, `@Provider` one whose scope is `@Singleton`, and
  every concrete class that carries either and declares no scope is added (`addAnnotatedType`), as A-RS8 found (C51).
  A class that declares a scope keeps it: `@Singleton @Path("stats")` serves every request with one instance.
* **Invokers.** One CDI method invoker per method of a resource class's bean that names an HTTP method or a `@Path`,
  built in `ProcessManagedBean`; the runtime calls resource methods through them (the instance factory's `caller`), so
  a resource method is a business method, intercepted and decorated (C52). The conformance program's log names "CDI's
  invoker" for every call.
* **The context types.** A request-scoped slot, `CurrentRestRequest`, which the runtime fills through the new
  `InstanceFactory.entered(context)` in the request's first turn; `UriInfo`, `HttpHeaders`, `Request`,
  `SecurityContext` and `ResourceInfo` as request-scoped synthetic beans produced from it; `Configuration` as a
  singleton. Their proxy shapes are generated by the module's build. `ResourceModel` and `Providers`, which 12.3 names
  too, are not beans: nothing asked for them (C106).
* **The deployment** runs in `AfterDeploymentValidation`, where CDI gives provider instances, with
  `RestApplication.builder.discover().instances(new RestInstances(…))`; each of its problems is a CDI deployment
  problem (`addDeploymentProblem`), so that `cdiValidate` fails the application's build with it (F-RS4-6).
* **The instance factory.** Providers are the container's references; a resource instance per request is leased with
  a creational context of its own and released at stage 11, once, with its dependent objects; `makesResources = true`.
* **A validation bootstrap** creates no instance (CDI's `Validate` mode). The deployment then makes the providers the
  runtime can make without CDI; a provider that is a bean with injected dependencies is left out, and the problems its
  absence causes are not reported but listed by `skippedInValidation` (F-RS4-7).
* **Registration**: `RestCdi(container).install(info)` beside `ServletCdi(container).install(info)`; `RestCdi` gives the
  deployment and the application. Servlet's `Startup` and `DeploymentCustomizer`, through which the module would add
  its servlet itself, are not built (F-RS4-1).

### 2.3 The test kit

`scala-ee-jax-rs-testkit`: `RestTestKit.deploy(builder, canBlock, autoRun)` and `serve(application, …)` put an
application on the in-memory floor of 9.5. `RestTestServer` serves `call`, `get` and `post` as values, runs queued turns
(`runQueued`) and moves the floor's clock (`advance`); `reports` gives what no mapper answered. Its `engine` is a
`ClientEngine` that sends to the floor in the same process, so `server.client` is the API's client against the
application with no socket and no thread; a synchronous call runs the floor's turns while it waits, on every platform.
A request to another origin fails with `refused`. No test framework is involved, so a test gives the same result on
the JVM, in a native image and on Node.js.

### 2.4 The runtime

One hook: `InstanceFactory.entered(context: RequestContextTypes)`, called once per request in its first turn before the
stages, and `RequestContextTypes`, the request's own views of the five context types (built before the interruption,
commit d1c7d45). `RestApplication.blocking` tells a floor whether the deployment may block.

## 3. The conformance programs

### 3.1 Through the servlet

`servletCheck` starts `servlet-tests`' program on a host, which deploys its application through `SeBootstrap` on a free
port and prints it; `servlet-tests/probe.mjs` sends its requests over sockets and prints each response's status,
headers in order and body (or its length and FNV-1a hash), and whether bytes followed the response. Hosts: HotSpot
with Servlet's JVM engine, Node.js with JavaScript and Servlet's Node engine. Five scenarios: request values through the
servlet (path segments with escapes and matrix parameters, the query, repeated headers, `Accept-Language`, `HEAD`, the
security context, 404 and 405); the prefix (escaped, in another case, without the slash); bodies (whole, chunked,
40 KiB, 413 above the limit whole and chunked, empty, an upload read as a stream); waiting (`Future` results, a
suspended response resumed, its timeout, a timeout handler, a failed future) in real time; streams (small, 176 KiB
chunked, `HEAD` of a stream, a failure before and after the commit).

The two logs are identical but for the upload: on Node.js the resource that reads an `InputStream` is not deployed,
since the platform cannot block, and the request gets 404. What the logs show is in 5.

### 3.2 CDI

`cdi-tests` is an application of CDI's (`cdiApplication`) behind Servlet's test kit and `ServletCdi`, on RS0's
experiment 3: a blog's posts as a dependent resource with a dependent `Clock` and a request-scoped `Work` injected, a
singleton resource, a singleton exception mapper and a singleton filter that inject `UriInfo`, `HttpHeaders`,
`SecurityContext` and `ResourceInfo`, an interceptor on a resource method, and a method whose future waits for another
request. Three scenarios, 102 lines:

* `cdi-discovery`: the beans, the routes, the invoker per method, the deployment's report.
* `cdi-lifecycle`: a resource instance and its `Clock` made after the filters and destroyed after the response, in
  that order; a request a filter aborts makes none; the singleton resource made once; the mapper and the filter, both
  singletons, see each request's path through the context beans' client proxies; the interceptor sees the request's
  `Work`.
* `cdi-interleaved`: B's request waits for a gate, A's opens it, with Servlet's test kit running the turns. B's work is
  destroyed after B's response, not A's, and B's callback sees B's work through a context snapshot (XR-RS2's first
  point stands).

The native image was built without a metadata file in 60 s.

### 3.3 `cdiValidate`

`cdi-broken` holds one resource, `@Path("broken/{id}")` with `@PathParam("missing")`. `cdiValidateCheck` runs its
`cdiValidate` and passes when it fails with the problem; it does, as deployment problem C299, whose position is the
extension's line, not the resource class's (F-RS4-6). The `cdiValidate` of `cdi-tests` passes: 20 beans, no error.

### 3.4 The test kit

`testkit-tests`: direct requests as values, the API's client through the kit's engine, and a request that waits for the
clock (`autoRun` off, `advance`). 15 lines, identical on the four hosts.

## 4. B-RS1, B-RS2 and B-RS7

B-RS1, B-RS2 and B-RS7 (15.2) are RS0's experiment 6 run again with the product in place of RS0's prototype.

### 4.1 How it was measured

* **The driver** is RS0's `exp6-bench`, unchanged: Servlet's load generator in a JVM on the same machine, servers in
  processes of their own (JVMs with `-Xms1g -Xmx1g`), 8 s of warm-up and 12 s measured per row, rounds of 64, 64 and 4
  kept-alive connections. Its rows keep RS0's names: `rs0-servlet` and `rs0-servlet-js` are this phase's product.
* **The request**, 15.2's: `GET /api/posts/<uuid>`, one path parameter through a converter, one global response filter,
  an entity of 1 KiB, either a `Post` written by the mapper through `JsonMapperFeature(JsonMapper.permitAll)`
  (`entity`) or the same document as a `String` (`string`). RESTEasy 7.0.5 on Undertow answers the same request with
  Jackson; the bare servlets of both containers write the same bytes for every path.
* **The product's server** is `bench/`: the application through `RestApplication.builder` and `RestServlet.info` on
  Servlet's container, JVM and Node.js with JavaScript (`fullLinkJS`); `sbt benchFiles` writes its argument files,
  RESTEasy's come from rs0 (`RS0_BENCH_ROWS=none sbt exp6Load`).
* **The machine**: `bench/b-rs.ps1` starts the driver with affinity 0xFFFF, the performance cores, which its server
  processes inherit; the load run was announced and was the only one on the machine. One run, 2026-12-07 from about
  22:51; the comparisons are within it.

### 4.2 Figures

Throughput as ratios within each round (`docs/rs4/evidence/b-rs-run1.md`):

| | Round 1, 64 conns | Round 2, 64 conns | Round 3, 4 conns | RS0's prototype, experiment 6 | Proposal | |
|---|---|---|---|---|---|---|
| B-RS1, the entity against RESTEasy | 1.178 | 1.203 | 0.985 | 0.985 to 1.020 | at least 1.0 | **met** |
| B-RS1, p99 of the entity | 929 µs against 6,902 | 932 against 6,679 | 59 against 58 | 670 to 733 against 1,878 to 2,527 | no worse | **met** |
| B-RS2, the entity against the bare servlet | 0.882 | 0.877 | 0.862 | 0.888 to 0.934 | at least 0.8 | **met** |
| B-RS2, the string | 0.917 | 0.914 | 0.922 | | | |
| B-RS7, the string on Node.js against the bare servlet | 0.662 | 0.667 | 0.645 | 0.656 to 0.699 | at least 0.8 | **missed** |
| B-RS7, the entity | 0.534 | 0.527 | 0.523 | 0.505 to 0.566 | reported | |

In absolute figures on the JVM: 233,000 requests a second for the entity, 242,000 for the string, 264,000 for the bare
servlet, against RESTEasy's 198,000 and 204,000 and Undertow's bare 232,000. On Node.js: 21,300, 26,400 and 39,800.

* **B-RS1 and B-RS2 are met**, as in RS0, by the product with the whole pipeline of RS1 to RS4. The two rounds of 64
  connections give 1.19 against RESTEasy on average; 15.2 asks for the mean of three rounds, and the driver's third
  round runs 4 connections, where the two layers are level (0.985 and 1.013 for the string) and their p99 the same. The
  margin over RESTEasy at 64 connections is the container's: Servlet's bare servlet serves 1.14 to 1.18 times
  Undertow's there, and 0.93 at 4 connections.
* **B-RS7 is missed.** The string form stays at RS0's 0.65 to 0.67 of the bare servlet, where 15.2 expected about 0.8
  after C69 (the platform's encoder, which the common module uses) and C70 (header names without `equalsIgnoreCase`,
  which the adapter does). Either their gain is spent elsewhere in the product, which has RS2's and RS3's pipeline
  where RS0's prototype had a third of it, or the expectation was wrong. Not profiled in RS4; RS6 profiles a request on
  Node.js and either finds the cost or revises the budget (F-RS4-12).

## 5. Findings

* **F-RS4-1 Servlet's `Startup`, `Shutdown`, `DeploymentCustomizer` and `HttpServerCustomizer` are not built**, though
  12.2 lists the deployment a bean can extend as "S5, built" (Servlet's own S5 report says otherwise). With CDI the
  application registers the REST servlet itself, `RestCdi(container).install(…)`. A new point of XR-RS1 (C103).
* **F-RS4-2 A failure in a later turn after the commit ends the response normally.** Servlet's `RequestLife.fail`
  reports it and completes the response, a chunked body with its last chunk, where a failure thrown in the first turn
  closes the connection. `servletCheck`'s `fails-late` fails in the first turn and the client sees the response
  incomplete; a stream that fails in a later turn would look complete. A new point of XR-RS1 (C103).
* **F-RS4-3 A servlet cannot reach the exchange's scheduler or clock**, so the adapter has timers of its own, which
  Servlet's manual clock drives only if a test passes them in. A new point of XR-RS1 (C103).
* **F-RS4-4 Servlet writes `Content-Type` again with its charset**: `text/plain` becomes `text/plain;charset=UTF-8`.
  The servlet's logs differ from the in-memory floor's there. Harmless; recorded in 12.2.
* **F-RS4-5 Servlet 1.0 has no roles and no user principal**: the adapter's `SecurityContext` answers no user and no
  role. A new point of XR-RS1 (C103).
* **F-RS4-6 The deployment's problems are CDI deployment problems, not definition errors at the class's line**, as
  12.3 planned. The deployment needs provider instances (readers, converters, binders), which CDI gives only from
  `AfterDeploymentValidation` on, so it runs there, where only deployment problems can be added. `cdiValidate` still
  fails the build, but at the extension's line, and a definition error of CDI's would hide them. Per-bean definition
  errors would need the resource model's checks that need no instance split from the rest and run in `ProcessBean`; a
  question for the owner whether that is worth a second pass (C105).
* **F-RS4-7 A validation bootstrap cannot check providers that are beans with injected dependencies.** CDI creates no
  instance in `Validate` mode, so the deployment there runs with the providers it can make by their constructors without
  parameters, and the problems of the others are left out (`skippedInValidation`). They appear when the application
  starts (C105).
* **F-RS4-8 `HEAD` answers `content-length: 0`** where the `GET`'s length is expected (RFC 9110 9.3.2 allows either the
  length or none, not a false one): the runtime gives a `HEAD` no body and the adapter writes the length of what it
  sends. The runtime should send the length the `GET` would have, or none. To fix in RS6, where the differences from
  RESTEasy are listed (C107).
* **F-RS4-9 `GET /API/echo/x` gets Servlet's own 404**, a text body of 14 bytes, because no mapping matches; inside the
  mapping the runtime's 404 has no body. Two forms of 404 from one server; for RS6's list.
* **F-RS4-10 A `String` without `@Produces` is `application/octet-stream`** in the test kit's log, as the runtime's
  negotiation gives it (Spec 3.8 allows `*/*` to become `application/octet-stream`). RESTEasy answers `text/plain` there
  in practice; for RS6's list.
* **F-RS4-11 No sign of a client that leaves reaches a servlet**: Servlet does not expose the core's exchange-complete
  listeners. `ConnectionCallback` is not built and waits for Servlet. A new point of XR-RS1 (C103).
* **F-RS4-12 B-RS7 is missed** on the product as it was on RS0's prototype: the `String` form on Node.js gives 0.66 of
  a bare servlet against the proposal of 0.8, though C69 and C70 are built. Not located (4.2); RS6's (C102).

## 6. What RS4 leaves

* `servletCheck` on more hosts and with more scenarios: a native image of `servlet-tests`, Node.js with WebAssembly and
  `DirectStyle` (where `block` and the upload would run), and the replay of `server-tests`' 64 scenarios through the
  servlet that the status note planned. The adapter's WebAssembly `block` is built and compiles; no program has run it.
* The CDI interleaving test with every order of the stages, as RS3's `interleaving` runs them on the floor; RS4's
  `cdi-interleaved` runs one order.
* To Servlet, XR-RS1's new points (C103). To the owner, F-RS4-6.
* To RS5: the mapper's `PreparedChange[T]` on the binders, the reader that waits for the resolver (12.4).
* To RS6: F-RS4-8 to F-RS4-10 in `docs/differences-from-resteasy.md`; a profile of a request on Node.js for B-RS7
  (F-RS4-12).

## 7. Changes for draft 0.8

| Id | Section | Change |
|---|---|---|
| C102 | 1, 15.2 | B-RS1, B-RS2 and B-RS7 on the product: B-RS1 and B-RS2 met, B-RS7 missed and left to RS6 (4, F-RS4-12) |
| C103 | 12.2, 17.4 | 12.2's rows as built: the deployment a bean extends is not built (F-RS4-1); XR-RS1 gains points 7 to 10: `Startup` and `DeploymentCustomizer`; a failure in a later turn that ends a response normally (F-RS4-2); the scheduler and clock for a servlet (F-RS4-3); roles and principal (F-RS4-5); a sign that a client left (F-RS4-11) |
| C104 | 9.5 | Registration is explicit (`RestServlet.info`, `RestServlet.initializer`, `RestCdi.install`); no `@HandlesTypes` initializer; the adapter as built: its queue of turns, timers, `abort` in the first and in a later turn, `SeBootstrap` |
| C105 | 12.3 | Problems as built: CDI deployment problems in `AfterDeploymentValidation`, not definition errors per bean (F-RS4-6); a validation bootstrap leaves out providers with injected dependencies (F-RS4-7); the server: registration explicit |
| C106 | 12.3 | The context types as built: `UriInfo`, `HttpHeaders`, `Request`, `SecurityContext`, `ResourceInfo` request-scoped from a slot filled by `InstanceFactory.entered`; `Configuration` a singleton; `ResourceModel` and `Providers` not beans |
| C107 | 8.5 | `HEAD`'s `Content-Length` (F-RS4-8), to fix |
| C108 | 18.2, 18.3, App. A | RS4 built (E-RS13); the test kit as built; RS5 next |

## 8. Next: RS5

RS5 (18.2): the server's half of `scala-ee-jax-rs-json-mapper`, and whatever CL1 has not built of the JSON modules;
`scala-ee-jax-rs-validation`; the model's public API settled; the two experimental additions as prototypes, and the
comparison of client traits with the server's model (11.3). Acceptance: the application's `BlogPostController` as a
test, with a loader over a map; problems in the mapper's form; the body of a 10 MB document within the floor's budget.
The test kit of 2.3 is where that test runs.

Evidence: `servlet-tests/golden/`, `cdi-tests/golden/`, `testkit-tests/golden/`, the bench's results in
`docs/rs4/evidence/`, `bench/b-rs.ps1`.
