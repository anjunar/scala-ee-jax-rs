# Scala EE JAX-RS — RS5: the mapper's glue, Validation, the experimental additions and the client with CDI

Report of RS5 (`docs/ARCHITECTURE.md` 18.2), the fifth phase of the server's runtime. It began on the owner's word of
2026-12-08, passed on by the project's coordinator ("Dann mal bitte das gesamte scala-ee-* projekt auf 1.0 bringen"),
with local commits and local publishing allowed without asking (HANDOVER). RS5 builds the server's half of
`scala-ee-jax-rs-json-mapper` and what CL1 left of the JSON modules, `scala-ee-jax-rs-validation` with stage 6, the two
experimental additions of 10.7 as prototypes, the comparison of client traits with the server's model (11.3), and, since
the owner asked for the whole project at 1.0, the client's CDI module that CL1 left (11.7). Its acceptance is the
application's `BlogPostController` as a test with a loader over a map, problems in the mapper's form, and the body of a
10 MB document within the floor's limits. This report says what was built, what the programs show, what RS5 found that
the architecture did not say, and what draft 0.10 changes. Committed locally; nothing is pushed or published beyond the
local repository.

Date 2026-12-08. Scala 3.9.0, sbt 2.1.2, Oracle GraalVM 25.0.4.1 (`native-image` with `--exact-reachability-metadata`
and no metadata file), Scala.js 1.23 (JavaScript, and WebAssembly with JSPI), Node.js 26.4.0, Windows 11 on an Intel Core
i7-14700KF. Reflection 1.0.0; scala-ee-servlet (S6), scala-ee-cdi, scala-ee-json, the mapper and scala-ee-validation
1.0.0-SNAPSHOT from `~/.ivy2/local`, offline. The sibling repositories were read, not changed.

The owner answered the seven questions put to him at the start of this work (Q-RS10, Q-RS11, Q-RS16, Q-RS18, the
pilot, the budgets, the siblings) on 2026-12-08 with "alles wie empfohlen": each as recommended
(`docs/evidence/E-RS4-owner-decisions.md` section 6). RS5 was built on the recommendations and needed no change for
the answer.

## 1. Result

| Part | Where | Result |
|---|---|---|
| Problem documents | `json`, `ProblemDetails`, 147 lines; `JsonFeature` | RFC 9457 documents on both sides, read and written as `application/problem+json`; a body that is no JSON answered as one with its syntax error in the mapper's form; `instance` from the request's path (2.1) |
| The mapper's glue, the server's half | `json-mapper`, `JsonMapperFeature`, `Spi`, `MappedProblems`, 523 lines | Readers and writers through the mapper with `@UseView` on a method and on a parameter; `PreparedChange[T]` new or on a loaded target; entities by id through `EntityLoader`; `ChangeCheck` before `prepare` (C47); `CallPreparation` per method; the mapper's and the stale change's exceptions as problem documents; every view preloaded and compared with its entities at deployment (2.2) |
| Validation | `validation`, `ValidationFeature`, 138 lines; the SPI `ParameterValidator` | Stage 6 as a provider SPI the runtime calls, with no dependency on Validation; `@Valid` on the entity or a bean parameter; `ConstraintViolationException` as a problem document; `@Valid` anywhere else a deployment problem (2.3) |
| The runtime | `Pipeline`, `Plans`, `RestApplication` | Stage 6 runs the validators; a reader's exception reaches the exception mappers before the runtime's own 400 (2.4, F-RS5-1) |
| The experimental additions | `Experimental`, `LinkMacro`, 169 lines | `application.invoker(method).invoke(args*)` and `application.link(Links.to[C](_.m(args)))`, outside the API freeze (2.5) |
| The client | `Proxies`, `MappedProblems`, `ClientContracts`, 81 lines; `client-cdi`, 130 lines | `@UseView` on a trait's method; problems read back from a failure; a trait compared with the server's model; the `Client` bean, the traits as beans, the answer in the call's contexts (2.6) |
| `mapperCheck` | `mapper-tests`, 586 lines | **PASS**: 10 scenarios, 177 lines, identical on HotSpot, in a native image without metadata (built in 61 s), on Node.js with JavaScript and with WebAssembly (3.1) |
| `cdiCheck` | `cdi-tests` with the scenario `cdi-rest-client` | **PASS**: 6 scenarios, 199 lines, identical on the four hosts, the native image without metadata (3.3) |
| The other checks | `serverCheck`, `clientCheck`, `testkitCheck`, `servletCheck`, `cdiValidateCheck` | **PASS**: 64 scenarios and 3,196 lines on four hosts, one line changed on purpose; 19 scenarios on five hosts; 3 on four; 5 on Servlet's two engines; `cdiValidate` fails as it should (3.4) |
| A document of 10 MB | `rs5-large` | Read whole by the floor, through the mapper with the method's view, written back: 10,000,042 bytes in, 10,000,064 out, streamed, the same text; 53 to 78 ms on the JVM and in the native image, 0.2 to 0.3 s on Node.js with JavaScript, 0.5 to 0.8 s with WebAssembly; under the adapter's default limit of 10 MiB (3.2) |

## 2. What is built

### 2.1 Problem documents

`ProblemDetails` is the RFC 9457 document the application's server answers with today (F15): `type`, `title`, `status`,
`detail`, `instance`, and the member `errors` that holds field errors in the mapper's form (JM 14.3), which is
Validation's (Val. 7.3): `path`, `code`, `message`, and where a constraint gave them `template`, `constraint` and
`parameters`. `ProblemDetailsProvider` reads and writes it as `application/problem+json` and as any JSON type, on both
sides; `ProblemDetails.response` makes the answer. `JsonFeature` registers it with the tree's provider; on the server
also `SyntaxProblems`, which answers `JsonSyntaxException` with 400 and one error of the code `syntax` with its line and
column, and `ProblemInstances`, a response filter that fills an empty `instance` with the request's path. The problem
types are the application's by default (`/problems/validation-failed`, `/problems/conflict`, `/problems/forbidden`) and
each module's configuration.

### 2.2 The mapper's glue, the server's half

`JsonMapperFeature(mapper)` is one feature for both sides (12.4); RS5 adds the server's half to what CL1 built.

* **Reading and writing.** The reader and writer go through the mapper for every type but text, bytes, streams, forms,
  responses, the tree and problem documents. The view is the parameter's `@UseView`, else the method's: a reader is given
  the parameter's annotations (Spec 4.2.1), so a dynamic feature adds a reader interceptor per method that hands it the
  method's view where the parameter names none.
* **One view per direction.** A parameter's own view answers C50 without the proposed second argument:
  `@UseView(FullPost) def create(@UseView(NewPost) change: PreparedChange[BlogPost]): BlogPost` reads the narrower view
  and answers with the full one, so a create's answer has its `version` (F-RS5-4).
* **Prepared changes.** `PreparedChange[T]` without a binding annotation is `mapper.prepareNew`; with `@PathParam` the
  target through the loaders, a missing one 404 before the body is read, then the `ChangeCheck`s, then `mapper.prepare`.
  A waiting loader or check makes it the binder that waits (8.2). The resource method checks and applies, as today.
* **Entities by id.** A path or query parameter of a type a loader handles is converted through it (`EntityLoader`,
  `AsyncEntityLoader`); no entity is 404. The converter's `toString` is the loader's `id`, which typed links use (2.5).
* **`ChangeCheck`** (C47 decided): the hook with the loaded target, the parsed document and the binding context, before
  `prepare`, where the application's `EntityChanges` compares the client's `version`. An exception it throws is
  answered as one the resource method threw: the test's check throws 400 for a change without a version and a
  `StaleChangeException` for an old one, which is 409.
* **`CallPreparation`** runs before the body is read, in a request filter of the method, and before the entity is
  written, in a response filter, each with a `MapperCall` that names the request, the method, the direction, the type
  and the view. Registered per method by the dynamic feature only where the application has a preparation.
* **Problems.** `JsonMappingException` is 400 with the mapper's problems as `errors`; `StaleChangeException` is 409;
  a body that is no JSON is 400 in the same form.
* **At deployment** every view is preloaded, so one that does not resolve fails the deployment; its root is compared
  with the entities it applies to, through collections, `Option`, `Future` and `PreparedChange` (C45); a prepared change
  on a path parameter without a loader for its type is a problem.

### 2.3 Validation and stage 6

Stage 6 of 7.1 is a provider SPI of the API, `ParameterValidator`: `validates(method, parameter)` is asked once per
parameter at deployment, `validate(value, method, parameter)` before each call. The runtime keeps the validators the
application registered, by priority, and plans an array of checks per method only where one validates a parameter, so a
method without one pays nothing (B-RS4's rule). The runtime has no dependency on Validation.

`ValidationFeature(validator)` registers `ValidParameters`, which validates the entity parameter and the bean parameters
that carry `@Valid` (Val. 3.4), `ViolationProblems`, which answers `ConstraintViolationException`, thrown there or by
the application with `orThrow()`, as 400 with a problem document whose `errors` are the violations in Validation's JSON
form, and a model validator for which `@Valid` on any other parameter is a deployment problem. The document is the one
the mapper's glue answers with, so a client reads both alike (F-RS5-3).

### 2.4 The runtime

Besides stage 6, one change: an exception of a body reader that an exception mapper maps reaches that mapper, as the
specification has it for exceptions of providers; a `WebApplicationException` is answered as it is; anything else is the
runtime's own 400, "the entity does not read as T" (F-RS5-1).

### 2.5 The experimental additions

Both are marked experimental in their documentation and stay outside the API freeze until the owner decides Q-RS16
with the pilot (RS7).

* **`application.invoker(method)`** gives a `ResourceInvoker`: the instance as a request would make it (the instance
  factory's lease, with CDI the bean; else the class's constructor where it takes nothing from a request), the
  arguments by position, stage 6, then the method through the same dispatcher or CDI invoker and so with the same
  interceptors; no matching, filters, providers or mappers. An exception reaches the caller; a `Future` stays one. A
  constructor that takes values from a request cannot be called outside one, which is an `IllegalStateException` with
  that reason (A-RS7, F-RS5-9).
* **`application.link(Links.to[C](_.m(args)))`**: a macro of this project takes the method reference apart at compile
  time into the class, the method's name and the argument expressions; the application finds the resource method and
  expands its template at run time. Path and query parameters, those of a bean parameter among them (F-RS5-6), become
  text through the converter their parameter has, so an entity becomes the id its loader gives, else through one for
  the value's class, else `String.valueOf`. A path variable that a bound parameter reads, such as the target of a
  prepared change, is given with `.variable("id", post)`. The `Link` carries the `ResourceMethod`, whose annotations say
  what policy guards it, so the application decides whether to offer it (12.8).

### 2.6 The client

* **`@UseView` on a trait's method** names the view of the result and of the entity parameter that names none; a
  parameter's own `@UseView` its own. The proxy's plan hands the entity its parameter's annotations, then the method's.
* **Problems read back.** `MappedProblems.of(exception)` reads the `errors` of a problem document, or a bare array of
  problems, from a failure's buffered entity into the mapper's `Problems`, a path element a string or a number (C49).
  The mapper has no reader of its own form (XR-RS3).
* **`ClientContracts.compare[T](model, client, prefix)`** in the test kit compares a `@RestClient` trait with a deployed
  model: for each method a resource method of the same HTTP method and template, the query parameters it takes, the
  media types it consumes and produces. Header parameters are not compared, since a filter may read them and the model
  does not say so (F-RS5-5).
* **`scala-ee-jax-rs-client-cdi`** (11.7, Q-RS18 as recommended): a portable extension adds a `@Singleton` `Client`
  bean, built from the `ClientCustomizer` beans, with the client filters that are beans registered; and for every
  `@RestClient` trait a `@Singleton` synthetic bean without a client proxy of CDI's, on the target its annotation names,
  `@RestClient("/service")`, unless a `ClientTargets` bean names another. Its engine wraps the chosen one in a
  `ContextEngine`, which takes a snapshot of the caller's contexts when a call is sent and completes the call inside it,
  so the response filters, the reader and what the caller chains without an executor run in the request the call was
  made in. A trait's problems are CDI deployment problems; a validation bootstrap runs no customizer, so it leaves the
  problems that a customizer's providers may solve to the start (F-RS5-7).

## 3. The conformance programs

### 3.1 `mapperCheck`

`mapper-tests` is the application's blog feature as RS5's test: `BlogPostController` and `BlogPostsController` with
views as objects, prepared changes, a loader and a version check over a map, a policy annotation per method that a
request filter enforces, `Commands` for command objects and a bean parameter behind Validation, and a resource with a
constructor that takes a value from the request. Ten scenarios:

| Scenario | What it shows |
|---|---|
| `rs5-deployment` | The model with each parameter's source; four problems of a resource deployed alone: a method without a policy annotation (the application's model validator), a view of another class, a prepared change without a loader, `@Valid` on a query parameter |
| `rs5-read` | Reads with the method's view, by id and by slug, 404 for no entity, a list with a narrower view, a `Future` result, 403 as a problem document from the policy filter; the preparations in order |
| `rs5-create` | A create read with a narrower view and answered with the full one; a refused reference, a constraint, a type mismatch and a `null` in a list, a syntax error, each a problem document with the mapper's errors; 403; a preview that is not stored |
| `rs5-update` | An update with its version checked and only the changed members applied; 409 for a stale version; 400 without one; 404; a constraint; a change that loses a race in phase 2 (409, nothing written); a delete |
| `rs5-validation` | `@Valid` on an entity and on a bean parameter; a violation thrown by the application; the violations read back; the same request behind the application's mapper, which validates first (F-RS5-2) |
| `rs5-client` | A `@RestClient` trait with a narrower view on one method, a create, a failure whose problems are read back, `mergeInto`, a 404 as a response |
| `rs5-contracts` | The trait matches the model; a drifted trait gives four differences |
| `rs5-invoker` | Calls outside HTTP: an entity, a list, a `Future`, stage 6, a method without a policy (the filter does not run), a delete, a wrong arity, a constructor from the request, an exception |
| `rs5-links` | Links to read, by slug with encoding, a list with and without its query, an update without and with its target, a bean parameter, a class that is not deployed, the policy of a link |
| `rs5-large` | A document of 10 MB through the floor and the mapper and back |

The program is the same on the four hosts; a native image needs no metadata, since Reflection describes what the
program reads. Two lines of the first run differed on Node.js: `()`, the result of a method of `Unit` through the
invoker, prints as `undefined` there (F-RS5-8), and the program now prints "no result". The deployment's own model is
the first scenario, so that a change of the model shows in the golden files.

### 3.2 A document of 10 MB

`rs5-large` posts a document of 10,000,042 bytes, a text of ten million characters, to `preview`, which reads it
through the mapper with the method's view and answers with it. The floor reads the body whole, the mapper builds the
object, the writer renders it back, and the response, 10,000,064 bytes, is streamed past the runtime's buffer
threshold. The text that comes back is the text that was sent. The time of the request, measured by the program with
`--timing` (not in the golden log), three runs each:

| Host | ms |
|---|---|
| HotSpot | 78, 60, 58 |
| Native image | 62, 53, 54 |
| Node.js, JavaScript (`fastLinkJS`) | 203, 240, 307 |
| Node.js, WebAssembly (`fastLinkJS`) | 522, 776, 648 |

The floor's limit for a body is the servlet adapter's `maxBodySize`, 10 MiB by default (9.5); the document is under
it, and the time is the parsing and the mapper's, which the mapper's own budgets cover (JM B-J1 to B-J7). A request
that ties up a turn for 0.8 s on WebAssembly is a reason for an application to keep its documents smaller, not one for
the runtime to stream JSON, which the mapper takes as a tree (7.3).

### 3.3 `cdiCheck`: the client with CDI

`cdi-tests` gains `cdi-rest-client` and depends on the client's CDI module, so that its other five scenarios run with
the module's extension present; the discovery scenario lists one resource class more, `Relay`. The scenario:

* the `Client` bean's engine is the `ContextEngine` over the engine a `ClientCustomizer` bean chose, an engine of the
  test's over Servlet's test kit that sends nothing while a request runs and answers from the program's main loop,
  outside every request;
* `PostsClient`, a `@RestClient("/api")` trait, is a `@Singleton` synthetic bean, its target named by a
  `ClientTargets` bean;
* two calls outside any request: the client's filters, a bean that injects the request-scoped `Work`, see no
  request; a 404 is `NotFoundException`;
* `GET /api/relay/1` with `X-Request: R`: the resource method calls the service through the trait and returns its
  `Future`; the request waits; the engine sends the call, whose own request is `call of R`, and completes it from the
  main loop; the client's response filter runs inside R's contexts and sees R's `Work`, and R is answered with the
  relayed title, after which R's `Work` is destroyed.

The log is identical on HotSpot, in a native image without metadata, and on Node.js with both backends.

### 3.4 The other programs

Run after RS5's changes, each on all its hosts:

* `serverCheck`: 64 scenarios, 3,196 lines on four hosts. One line changed on purpose: the problem of a provider that
  implements no provider trait lists `ParameterValidator` among the traits. The reader's exception now reaches a
  mapper (F-RS5-1) and changed no line: no scenario maps an exception that a reader throws.
* `clientCheck`: 19 scenarios on HotSpot, in a native image, on Node.js with both backends and in headless Chromium,
  after a source change that made sbt compile the program again (F-RS5-11).
* `testkitCheck`: 3 scenarios on four hosts. `servletCheck`: 5 scenarios on Servlet's JVM and Node.js engines.
  `cdiValidateCheck`: `cdiValidate` of `cdi-broken` fails with the resource method's problem.

## 4. Findings

| Id | Finding | What RS5 did |
|---|---|---|
| F-RS5-1 | The mapper's reader throws `JsonMappingException` for a document it refuses, and the runtime answered every exception of a reader with its own 400 in plain text (C84), so the mapper's problem document never reached the client. The specification hands exceptions of providers to the exception mappers | A reader's exception that a mapper maps goes to it; a `WebApplicationException` is answered as it is; the runtime's own 400 for the rest. What RESTEasy does here is for RS6's comparison to show |
| F-RS5-2 | The application's mapper validates what it reads (JM 10), before stage 6, so `@Valid` on an entity the mapper reads never finds a violation the mapper has not already answered | Kept: both answer with the same document. The module's documentation says it is for command objects and bean parameters that never pass the mapper; the test shows both orders |
| F-RS5-3 | 12.5 answered a `ConstraintViolationException` with a bare array of violations, which the frontend reads as "Service answered 400" without a field error, as C48 found for the mapper | A problem document whose `errors` are the violations |
| F-RS5-4 | C50 proposed a second view for the result. A parameter's own `@UseView` gives the same without a new argument | Built so; the proposal is withdrawn |
| F-RS5-5 | A header the application reads in a filter (`X-User` in the test) is a parameter of the trait but of no resource method, so a comparison of headers reports what is no drift | Headers are not compared |
| F-RS5-6 | Links took no values from a bean parameter | Its properties of the parameters' names are read |
| F-RS5-7 | A validation bootstrap creates no instance, so the client's customizers do not run and the providers they register are unknown, as for the server's providers with dependencies (F-RS4-7) | The client's problems that need a provider are left to the start; the others fail `cdiValidate` |
| F-RS5-8 | A method of `Unit` returns `()` through the invoker, which Scala.js prints as `undefined` | A program's matter: the test prints "no result" |
| F-RS5-9 | A call outside HTTP has no request, so a resource whose constructor takes `UriInfo` or a header cannot be made, and with CDI a request-scoped bean is whatever the caller has active | An `IllegalStateException` that says so; A-RS7 stays open for the pilot |
| F-RS5-10 | The client's CDI module needs the builder's engine to wrap it, and the builder gave none out | `ClientBuilder.engineOrDefault`, private to the client's package |
| F-RS5-11 | `@RestClient` gained a parameter, and sbt 2 restored the client tests' compiled classes from its cache, though the annotation's constructor had changed: Reflection's generator could not read their TASTy (its R20), and `clean` did not help, since the cache restored the same files | A change to the tests' sources made sbt compile them. A module that uses `@RestClient` and depends on this project inside one build may need the same; one that takes the published jar sees a new jar and compiles again. To be watched when Scala EE UI takes the new client |

## 5. What RS5 leaves

* The experimental additions of 2.5 ship with 1.0 marked experimental, outside the API freeze (Q-RS16); whether they
  leave that state is decided with the pilot in RS7.
* The reader that waits for the mapper's resolver (RS4's leftover, the `AsyncMessageBodyReader` row of 8.2): the mapper has
  no asynchronous entry point (its A-J10), so on Node.js with the JavaScript backend a document whose references the
  resolver must load fails closed, as 12.4 says. A prepared change whose target loads later waits in its binder (2.2);
  only the references inside the document wait for the mapper. Not a gap of this project.
* XR-RS3 to the mapper (the inverse of `Problems.toJson`, `Json.parse` from bytes), recorded, not sent: changes in
  sibling repositories wait for the owner's word.
* RS6: the comparison with RESTEasy for the new modules, hardening, the budgets, B-RS7 profiled on Node.js, the guide.

## 6. Changes for draft 0.10

| Id | Section | Change |
|---|---|---|
| C115 | 4.1, 4.2 | `scala-ee-jax-rs-validation` (on the JSON module and Validation, not the mapper) and `scala-ee-jax-rs-client-cdi` (on the client and CDI's API) as built |
| C116 | 7.1, 10.7 | Stage 6 is the SPI `ParameterValidator`, planned per parameter at deployment; the runtime has no dependency on Validation |
| C117 | 7.3, 7.6 | A reader's exception that a mapper maps reaches it (F-RS5-1); revises C84 |
| C118 | 12.4 | The module as built: `ChangeCheck` (C47 decided), `CallPreparation` per method, a parameter's own view instead of a second view (F-RS5-4, C50), problem types configurable, the syntax error in the mapper's form |
| C119 | 12.5 | Violations as a problem document (F-RS5-3); `@Valid` elsewhere a deployment problem |
| C120 | 10.7 | The experimental additions as built: `ResourceInvoker`, `Links.to` with `application.link` and `.variable`; A-RS7 with F-RS5-9 |
| C121 | 11.3, 11.6, 11.7 | `@UseView` on a trait's method and problems read back built; `ClientContracts` without headers (F-RS5-5); the client's CDI module as built, Q-RS18 as recommended pending the owner's word (F-RS5-7) |
| C122 | 1, 18.2, App. A | RS5 built (E-RS15); CL1's and CL2's rows: the client's CDI module, `@UseView` on a trait and problems read back built; RS6 next |

## 7. RS4's leftovers, built after RS5

RS4's report (6) left three pieces of its conformance; they were built on the same day after RS5's commit, each in a
commit of its own, and change no line of the product.

* **`servletCheck` on four hosts** (`b1225e4`). `servlet-tests`' server is also built as a native image without
  metadata and linked to WebAssembly with JSPI, where it deploys with `blocking(true)`, so that `SeBootstrap` starts
  Node's engine with `ServerOptions.DirectStyle`. Both logs are identical to the JVM's, the upload read as a stream
  included: the adapter's `block` for WebAssembly, built in RS4 and run by no program then, runs (9.5).
* **The replay of `server-tests` through the servlet** (`f0ba0e0`). With `--servlet` the program sends every request it
  sends whole through the REST servlet on Servlet's test kit, the same application deployed there once, and prints the
  response in the floor's form: names in lower case, without the container's `Date`, no length for a status without
  content, as the wire engines send none (RFC 9110 8.6). `servletCheck` compares its 64 sections with `server-tests`'
  golden files, the floor's, and the differences with `servlet-tests/golden/replay.log`: 3,198 lines, five sections
  that differ, the same on HotSpot, in a native image and on Node.js with both backends. Every difference is the
  container's by design:

  | Section | Difference | Why |
  |---|---|---|
  | `results`, `preconditions`, `response-builder` | `Content-Type` before the fields the application set | The container writes it first; the order of different fields carries no meaning (RFC 9110 5.3) |
  | `deployment-discovery` | A request outside the application's path is the container's `404 Not Found` page, not an empty 404 | The application is not asked; the container answers what no servlet maps |
  | `streams` | Other counts of writes; a `HEAD` counts the dropped body as a write | The container's response buffer, not the floor's 16 bytes, decides when bytes go out |
  | `streams` | The late failure: the client gets the head and then the cut connection, without the three parts the floor showed; it is reported twice | The parts were in the container's buffer when the response was aborted; the adapter's report and Servlet's error listener each hear the exception that aborts the turn (F-RS5-12) |

  Nothing else differs: every other request the program sends whole, with matching, parameters, entities, filters,
  mappers, waiting stages and `AsyncResponse` among them, gives the same answer through the servlet as on the floor.
* **The CDI interleaving in every order** (`cdi-every-order` in `cdiCheck`). RS3's interleaving with CDI: two requests
  through a request filter, a converter, the resource method, a response filter and a writer interceptor that wait,
  every member a bean that injects the request-scoped `Work`, the ten gates opened in each of the 252 orders on
  Servlet's test kit. The same responses in all orders; 2,520 comparisons of the `Work` a member sees through its
  client proxy with the request it serves, none wrong; `Work` made 504 times and destroyed 504 times; no request
  context active between the requests. Identical on the four hosts; `cdi-discovery` lists the five classes more.

| Id | Finding | What was done |
|---|---|---|
| F-RS5-12 | A failure after the commit through the servlet reaches the adapter's report and Servlet's error listener: the adapter throws it from the turn so that Servlet closes the connection (RS4, F-RS4-2), and Servlet hears what a turn throws | Accepted: the report is the runtime's (7.6), the listener the server's, and an application that logs both sees the failure twice. For `docs/differences-from-resteasy.md`; no change before the pilot shows it matters |
