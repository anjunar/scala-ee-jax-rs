# Scala EE JAX-RS — RS1: the server's runtime

Report of RS1 (`docs/ARCHITECTURE.md` 18.2), the first phase of the server's runtime. It began on the owner's word to go
on with everything but the ORM (2026-12-07, "alles außer das orm"), after RS0's second part and draft 0.4. RS1 builds,
of the API, the server's types; the runtime's model with its validation and report, matching, converted, bean and
context parameters, the call and its results; the seam to a floor and its in-memory implementation. Its acceptance is
conformance programs for resources and matching identical on all targets, every deployment problem of 9.4 as a negative
test, and the budgets B-RS3 and B-RS5. This report says what was built, what the programs show, what was measured, what
RS1 found that the architecture did not say, and what draft 0.5 changes. Committed locally; nothing is pushed or
published.

Date 2026-12-07. Scala 3.9.0, sbt 2.1.2, Oracle GraalVM 25.0.4.1 (HotSpot with its default JIT; `native-image` with
`--exact-reachability-metadata` and no metadata file), Scala.js 1.23 (JavaScript, and WebAssembly with JSPI), Node.js
26.4.0, Windows 11 on an Intel Core i7-14700KF. Reflection 1.0.0, scala-ee-annotation and scala-ee-json 1.0.0-SNAPSHOT
from `~/.ivy2/local`, offline: nothing was downloaded.

## 1. Result

| Part | Where | Result |
|---|---|---|
| The API's server types | `api` | The annotations of parameters and applications, the context types, `ResourceInfo`, the converter traits, the resource model with `DeploymentProblem` and `ModelValidator`, the exceptions of the client errors with their own statuses (2.1) |
| The runtime | `server`, artifact `scala-ee-jax-rs`, JVM and Scala.js, 2,514 lines | `RestApplication` with its builder and `Deployment`; the model, 9.4's checks and the report; matching as RS0 left it, with step 1's shadowing added; the plans; the pipeline of 7.1 for RS1's stages; the seam `RestExchange` and `InMemoryFloor` (2.2 to 2.6) |
| Conformance | `server-tests`, `sbt serverCheck` | **PASS**: 50 scenarios, 2,644 lines, identical to the golden files on HotSpot, in a native image and on Node.js with both backends (3) |
| Matching | the same, 35 of the scenarios | Experiment 5's corpus through the runtime's tree: 2,103 requests, **all 2,155 lines equal to experiment 5's golden files** (3.2) |
| Negative tests | the same, scenario `deployment-problems` | 29 cases, each with its message: every problem of 9.4 in RS1's part and the runtime's own; two rows of 9.4 belong to RS2 and RS3 (4) |
| B-RS3 | HotSpot, native image, Node.js | **Met**: 486 methods cost 1.06, 1.03 and 1.04 times 5 (budget 1.5) (5) |
| B-RS5 | HotSpot, native image, Node.js | The application's 117 classes and 486 methods deployed cold in 282 ms, 11.4 ms and 104 ms; RS0's line was 239, 8.5 and 90 ms for less work (5) |

**Acceptance** (18.2):

* Conformance programs for resources and matching, identical on all targets: **met**. One program, 50 scenarios, the
  same 2,644 lines on four hosts; raw output identical to the JVM's.
* Every deployment problem of 9.4 as a negative test: **met** for RS1's part. The two rows that need providers, a
  `@NameBinding` that binds nothing and a synchronous interceptor in a chain that waits, come with RS2 and RS3.
* B-RS3 and B-RS5: **met**, measured (5).

## 2. What is built

### 2.1 The API

Of `scala-ee-jax-rs-api`, beside what CL1 built for the client:

* **Annotations** (5, 7.2): `@CookieParam`, `@MatrixParam`, `@BeanParam`, `@DefaultValue`, `@Encoded`,
  `@ApplicationPath`, and in `core` `@Context`. Each carries `@reflect`, so that Reflection describes it and what
  carries it.
* **Context types** (7.2): `UriInfo`, `HttpHeaders`, `Request`, `SecurityContext`, `Configuration`, `Application`,
  `ResourceInfo` in `container`; the values `PathSegment`, `Cookie`, `LanguageTag` and `UserPrincipal`. The last two
  are the API's own, the second option of XR-RS1's first point: the adapter converts Servlet's (RS4), and an answer of
  Servlet's changes an import.
* **Converters** (7.2): `ParamConverter[T]`, `ParamConverterProvider` and `@Provider` in `ext`.
* **The model** (5.1, 5.4) in `model`: `PathTemplate`, `ParameterSource`, `ResourceParameter`, `ResultKind`,
  `ResourceClass`, `ResourceMethod`, `ResourceModel`, `DeploymentProblem`, `ModelValidator`.
* `MediaType`, a set of string constants in CL1, is now a value that parses and renders itself, with what matching
  and 3.8 need (`q`, `qs`, compatibility, `parseList`); the string constants stay, beside `…_TYPE` values. The
  exceptions of the client errors gained Jakarta's constructors by status and message, for the server to throw.

### 2.2 The model, its validation and its report

`RestApplication.builder` (9.2) collects the classes, found by `discover()` through `annotatedWith[Path]`,
`annotatedWith[Provider]` and `annotatedWith[ApplicationPath]`, or listed; an `Application` whose `classes` is not
empty replaces discovery, as in Jakarta. `deploy()` returns a `Deployment` with every problem together; `build()`
throws them in one `DeploymentException`. The steps, in order: the `Application`, its path, the providers made and
ordered by `@Priority` (default 5000), `Feature`s expanded, the converters chosen for every parameter, the model with
9.4's checks, the plans, the templates compiled on this platform, matching's checks and tree, the application's
`ModelValidator`s. The report lists every route with its media types, its parameters with their sources and
conversions, its result, its instance, its call and whether it waits, then the problems, the ties a wildcard leaves and
the shadowed templates (9.4).

### 2.3 Matching

RS0's matcher of experiment 5, with the readings D1 to D9 and the ambiguity rule of error and warning, moved into the
runtime as it was (6). RS1 adds what 6 left to it: shadowing across class templates. A class template that step 1
orders first and that every path of another class's method begins with takes those paths, and the report names the
method that is not reached (3, scenario `shadowing`):

```
warning: shadowed GET users/{id}/profile by the class template users/{id} (UserResource): UsersResource.profile is not reached
```

Templates with patterns or several variables in a segment are still left out of the shadow report, as before.

### 2.4 Parameters

* **Converted** (7.2), in the order of C19: providers by priority, the built-in conversions, a described class's
  `String` constructor or its companion's `valueOf`, `fromString` (first for an `enum`) and `parse`, an `enum`'s cases
  by name; then `Option`, `Seq`, `List`, `Vector` and `Set` of any of these. Required unless optional (Q-RS14), a
  value that does not convert is 404 for path, query and matrix, 400 for the others; a `WebApplicationException` from
  a converter passes as it is. A `+` in a query is a space (C59); a matrix parameter keeps its `+`.
* **Bean** (7.2): made through its primary constructor, whose parameters are bound, then its `var`s.
* **Context** (7.2): the seven types of `@Context`, each made on demand for the call.
* **The resource instance** (9.3): one per request through the primary constructor, its parameters bound like a
  method's; `InstanceFactory` is the seam CDI's module fills (RS4).

### 2.5 The call and the results

The plan of a method holds its binders in an array per form and the stages run in one method (C37, C38). Results
(7.5): `Unit` and `None` are 204, an entity is written by the built-in writers in the type of 3.8, a `Response` as
built, a `Future` of any of these is waited for in the request's own turn. An exception (7.6): a
`WebApplicationException` is answered with its response, any other goes to the floor's report and is answered 500
without an entity. `HEAD` and `OPTIONS` as 7.1 has them. The built-in writers and readers are RS1's few: `String` and
`Array[Byte]` in both directions, form parameters, numbers, `Boolean` and `Char` as `text/plain`; the provider registry
is RS2's.

### 2.6 The seam and the in-memory floor

`RestExchange` (9.5) is the runtime's only view of a request, with `RequestBody`, `ResponseSink` and `ExchangeKey`
beside it. `InMemoryFloor` implements it without a socket: a request and a response as values, the request's turns
queued and run on demand, so that a test interleaves two requests in any order (scenario `waiting`), a body that
arrives later, the floor's limit as 413, and its own report of unmapped exceptions. It is the floor of every scenario
in `server-tests`, and the start of RS4's test kit.

## 3. The conformance program

### 3.1 Scenarios

`server-tests` is one `main` program on the in-memory floor, its log compared with `server-tests/golden/` by
`sbt serverCheck` on HotSpot, a native image built with `--exact-reachability-metadata`, Node.js with JavaScript and
Node.js with WebAssembly (18.3). The 15 own scenarios:

| Scenario | Shows |
|---|---|
| `resources` | Resource methods with each result type, path parameters, `HEAD`, automatic `OPTIONS`, 404, 405 with `Allow`, 406, 415, a malformed `Accept` and `Content-Type` as 400 |
| `negotiation` | The response type of 3.8: `@Produces` against `Accept`, `q`, a writer's own types for a method without `@Produces` |
| `shadowing` | Step 1's shadow in the report, and the request it answers 404 |
| `parameters-converted` | Every source, every rule of conversion, defaults, collections, required parameters, encoded values, a provider's `WebApplicationException` |
| `parameters-bean` | A bean through its constructor and its `var`s |
| `parameters-context` | The seven context types, with and without the floor's security context |
| `constructor` | A resource instance per request with its constructor's parameters bound |
| `results` | `Unit`, `Option`, `Response`, `Future`, `null`, `HEAD`; 3.8 for a `Response` without a type |
| `exceptions` | `WebApplicationException` with and without an entity, any other exception reported and 500 |
| `waiting` | Three requests interleaved on the floor's turns, a body that arrives later, 413 |
| `body` | Text in two charsets, bytes, an absent body |
| `deployment-report` | The report of five classes |
| `deployment-discovery` | An `Application` found by `@ApplicationPath`, its path and properties |
| `deployment-problems` | 9.4's problems (4) |
| `deployment-application` | The application's 117 classes and 486 methods (`server-tests/gen-app.mjs` from experiment 5's corpus) deployed, and the corpus's 1,994 requests through the whole pipeline: 200 573 times, 204 17, 404 294, 405 1,110, none reported |

The program prints text outside ASCII as `\u` escapes, so that no golden file depends on the encoding of a platform's
standard output (the JVM on Windows writes it in the platform's code page).

### 3.2 Matching against experiment 5

The other 35 scenarios are experiment 5's corpus, read from `server-tests/corpus/corpus.json` and sent through the
runtime's tree as the floor would send them. `node server-tests/compare-exp5.mjs` compares each with
`rs0/exp5/golden/`: **2,155 lines, all equal**; only experiment 5's own line comparing its two matchers has no
counterpart (`docs/rs1/evidence/matching-against-exp5.txt`). Since RS0 compared that corpus with RESTEasy and recorded
the reason of every difference, the runtime answers the corpus as RS0 recorded it.

## 4. Deployment problems as negative tests

Each problem is a class of its own in `server-tests/.../Problems.scala`, deployed alone; the program prints every
problem with its class and method.

| 9.4 | Cases |
|---|---|
| A `@PathParam` that names no variable | of a method; of a constructor |
| A type without a converter or binder | a class no rule makes; a default value that does not convert; `@DefaultValue` on an entity; a `Cookie` with a default value; `@Context` of a type it does not give |
| No body reader, no body writer | an entity no reader reads; a result no writer writes |
| Two methods no request tells apart | two `@GET` with equal keys |
| A template or media type that does not parse; a pattern outside the platform's dialect | unbalanced braces; `{a b}`; `text`; `[a-` |
| Two entities; an entity beside `@FormParam` | both |
| Not public, or generic | a protected method of a class that derives `PrivateAccess` (6, F-RS1-4); a type parameter |
| A provider class that implements no provider trait | a `@Provider` without one of RS1's traits |
| `@Context` on a field or a setter; a `val` with a parameter annotation | a member with `@QueryParam`; `@Context` on a `var`; `@Context` on a method without an HTTP method (new, C75); a `val` of a bean |
| A sub-resource locator | `@Path` without an HTTP method |
| RS1's own | two HTTP methods; two parameter annotations; a constructor's parameter without one; a class listed that is no resource class; the application's `ModelValidator`; `build()` throwing them together |
| A `@NameBinding` that binds nothing | RS2, with filters |
| A synchronous interceptor in a chain that waits | RS3 |

## 5. Budgets

`node server-tests/bench.mjs <fullLinkJS main.js>` (`docs/rs1/evidence/`), announced to the coordinator and run on an
otherwise idle machine.

| Budget | RS1 | RS0's line | Verdict |
|---|---|---|---|
| B-RS3: a match among 486 methods against one among 5 | 1.06 on HotSpot, 1.03 in a native image, 1.04 on Node.js; a match among 486 takes 0.55 µs, 0.90 µs and 2.5 µs | 1.05 on HotSpot, 1.02 to 1.05 on Node.js; 0.7 µs and 3 µs | **Met** (at most 1.5) |
| B-RS5: deploying the application's 117 classes and 486 methods, cold | 282 ms on HotSpot (274 to 302), 11.4 ms in a native image (11.2 to 11.7), 104 ms on Node.js (103 to 113); warm 8.6, 6.8 and 25.5 ms | 239, 8.5 and 90 ms; warm 6.9, 4.2 and 16.7 ms | A figure; the new line |

RS1's deployment does more than RS0's phase of the same name: it resolves a converter and a binder for every
parameter, builds a plan per method, compiles every template on the platform to find a pattern it refuses, adds step
1's shadow check, runs the `ModelValidator`s and writes the report as text. The cold figures grew by 18 % on HotSpot,
16 % on Node.js and 34 % in a native image; the warm ones by 24 to 63 %. Nothing of it is near a limit a
deployment would feel, and the budget sets none; RS6 profiles it with the rest. The registry's phase is not comparable:
RS0's program was a CDI application and carried CDI's descriptors, RS1's carries this project's alone (14.8 ms, 0.08 ms
and 1.6 ms cold).

## 6. Findings

**F-RS1-1, 3.8 without `@Produces`.** RS0's matcher applied 3.8 at step 3 with the method's `@Produces`, or `*/*`
without one. For a method without `@Produces` the producible types are the writers' for the entity's class, which
only the stage that writes knows: `GET /widgets/count` with `Accept: text/*` was 406, where 3.8 gives `text/plain`
for an `Int`. Matching now chooses the method and leaves the type open; stage 8 applies 3.8 with the writers' types.
No request of the corpus is affected. A `Response` without a type is written by the writers of a string, which write
any type, so `Accept: text/*` gives 406 for it, as the specification has it (C71).

**F-RS1-2, the path without its query.** The corpus gives experiment 5 request targets with their query, and its
matcher cut the query off. The runtime's tree takes the path as `RestExchange.rawPath` gives it, without the query, so
the conformance program cuts it as a floor does. Found by the comparison with experiment 5 (3.2).

**F-RS1-3, a companion's methods need the companion described.** Rule 3 of 7.2 calls a companion's `valueOf`,
`fromString` or `parse` through Reflection, which describes a companion object only where it is described itself: a
compiler-synthesised companion is not, and `@reflect` on the class does not carry over to it. `@reflect object Code`
makes `Code.valueOf` a converter; without it the class has none, which deployment reports. The same holds for an
`enum`'s `fromString` (C73).

**F-RS1-4, a method that is not public is not seen.** Reflection describes a class's protected and private members
only where the class derives `PrivateAccess` (its ADR-027); qualified-private members never. A resource class that
does not derive it shows the runtime no such method, so a `@GET protected def` is neither served nor reported: the
class deploys without it. 9.4's check holds for classes that derive `PrivateAccess`, and the negative test uses one.
Proposed RR-RS3 to Reflection: a described class names its members that carry annotations but are not described, so
that a framework can report them (C74; not sent).

**F-RS1-5, a provider that answers for every type.** Rule 1 comes before the built-in conversions, so a
`ParamConverterProvider` that answers for every type takes `String` and `Int` too. That is the specification's order
and stays; the fixture that did so was wrong, and its converter now answers for `Money` alone.

**F-RS1-6, `@Context` on a setter.** 9.4 lists it, but the model had no check: a method without an HTTP method is
neither a resource method nor a locator, and was passed over. Such a method that carries a binding annotation, on
itself or on a parameter, is now a problem with 10.4's reason (C75).

**F-RS1-7, the runtime's own answers.** A value that does not convert, a required value that is absent and a header
that does not parse are answered with a `text/plain` body that names the parameter and the value, such as `the query
parameter 'n': 'x' does not convert to Int`. Matching's 404, 405, 406 and 415 and 3.8's 406 carry no entity, as the
specification has it. **[P]** (C76).

**F-RS1-8, the seam.** `execute` takes `() => Unit`, not a by-name parameter: the floor queues the task, and a
function value is what it keeps. `report(cause)` is added for what no mapper answers (7.6). `rawPath` excludes the
query (C72).

**F-RS1-9, where the server's conversion lives.** 4.1 puts conversion in both directions into the common module. RS1
keeps the direction from a string in the runtime (`internal/Converters`), since only the server converts that way;
the common module keeps the client's. The module's directory is `server/`: sbt read `runtime/compile` as the
configuration `Runtime`. Its artifact is `scala-ee-jax-rs`, as 4.1 names it (C77).

## 7. What RS1 leaves

* To RS2: the provider registry with the application's readers and writers, interceptors, filters, name binding,
  exception mappers, preconditions, `UriBuilder`; the platform's own text encoder (C69) instead of `getBytes`.
* To RS3: `AsyncResponse`, the counterparts that wait, streams in and out; a failure after the response is committed.
* To RS4: the servlet adapter, CDI's module, the test kit around `InMemoryFloor`.
* Source positions in problems: Reflection 1.0 has none for parameters (CDI E-C50), as 9.4 says.
* Not published, not even to the local repository: Scala EE UI needs only the client, and the API's additions do not
  change what it links.

## 8. Changes for draft 0.5

| Id | Section | Change |
|---|---|---|
| C71 | 6, 7.5 | Without `@Produces`, matching leaves the response type open and stage 8 applies 3.8 with the writers' types (F-RS1-1) |
| C72 | 9.5 | `execute(task: () => Unit)`, `report(cause)`; `rawPath` without the query (F-RS1-8, F-RS1-2) |
| C73 | 7.2 | Rule 3 needs the companion described: `@reflect` on the companion object (F-RS1-3) |
| C74 | 9.4, 17.4 | A method that is not public is seen only in a class that derives `PrivateAccess`; RR-RS3 proposed (F-RS1-4) |
| C75 | 9.4 | `@Context` on a setter is a method without an HTTP method that carries a binding (F-RS1-6) |
| C76 | 7.2 | The runtime's own 400 and 404 carry a message naming the parameter; matching's statuses none (F-RS1-7) |
| C77 | 4.1 | The direction from a string in the runtime; the module's directory `server/` (F-RS1-9) |
| C78 | 6 | Step 1's shadowing reported, as built |
| C79 | 15.2 | B-RS3 and B-RS5 with RS1's figures |
| C80 | 18.2, App. A | RS1 built (E-RS10); RS2 next |

## 9. Next: RS2

RS2 (18.2): providers. Entity readers and writers with the built-in ones, interceptors, filters with name binding and
dynamic features, exception mappers, content negotiation, preconditions, `Response`, `UriBuilder`, `Feature`.
Acceptance: conformance programs for providers, filters and negotiation; the comparison corpus against RESTEasy.

Evidence: `docs/rs1/evidence/` (the check's summary, the comparison with experiment 5, B-RS3 and B-RS5 with their raw
lines), `server-tests/golden/`, `server-tests/bench.mjs`, `server-tests/compare-exp5.mjs`.
