# Scala EE JAX-RS — RS0, second part: the server

Report of the second part of the proof of concept of `docs/ARCHITECTURE.md` 18.1, the part that precedes RS1. The owner
put the client first (Q-RS4); the first part, the client's, is `docs/rs0/report.md`, and CL1 and CL2 followed it. This
part began on the owner's word to go on with everything but the ORM (2026-12-07, "alles außer das orm"), on the floor he
had decided, Scala EE Servlet's container (Q-RS1). It covers the survey's chapters on the server (`docs/MATERIAL.md`,
part 2), experiments 5, 4, 7, 3 and 6, and the budgets B-RS1 to B-RS7. Each experiment has a report of its own in
`docs/rs0/`; this one gathers what they found, what the exit and kill criteria say, and what draft 0.4 changes. The code
is throwaway, in `rs0/`, committed locally as `c4be841` (the survey and experiments 5, 4, 7, 3), `7aa2289` (B-RS5,
B-RS6) and `ddf269d` (experiment 6); nothing of this project is published.

Date 2026-12-07. Scala 3.9.0, sbt 2.1.2, Oracle GraalVM 25.0.4.1 (HotSpot with its default JIT, the Graal compiler, and
with C2; `native-image`), Scala.js 1.23 (JavaScript, and WebAssembly with JSPI), Node.js 26.4.0, Windows 11 on an Intel
Core i7-14700KF. Reflection 1.0.0, CDI 1.0.0-SNAPSHOT (phase C6), Property 1.0.0-SNAPSHOT and, for experiment 6, Scala EE
Servlet at `8e78ea4` (S5) from `~/.ivy2/local`, run again at `d6a8c25` (S6) once that was published there (3.5); the
mapper and the JSON layer at `f1b425a`. RESTEasy 7.0.5.Final,
Undertow 2.3.26.Final and Jackson from the local Coursier cache, offline: nothing was downloaded.

## 1. Result

| Part | Hosts | Result |
|---|---|---|
| Survey, part 2 (`MATERIAL.md` 9 to 15) | – | 15 statements marked (k) about the server: 9 confirmed, 5 corrected, one not a statement of the specification. 58 requirements of the specification on a server: 35 kept, 15 changed, 5 dropped, 2 later. 11 readings of RESTEasy beyond E-RS2; the application's 117 resource classes sorted by need. Corrections C14 to C30 (2) |
| Experiment 5: matching | HotSpot, Node.js | PASS: 35 scenarios, 2103 requests, two matchers after 3.7 answering alike. RESTEasy answers 2038 alike, **all 486 of the application's own**; the 65 differences each have their reason. B-RS3 met (3.1) |
| Experiment 4: stages that wait | HotSpot, native image, Node.js JavaScript, Node.js WebAssembly | PASS: 12 scenarios. The mechanism of 8.2, the chain rule on the server, two interleaved requests each with its own bean. B-RS4 met for allocation, and for time but on JavaScript, 2 to 5 %, after two changes of the runtime (3.2) |
| Experiment 7: the mapper's glue | The same four | PASS: 6 scenarios, one log on all four. The module's server half needs nothing the mapper lacks; 12.4's problem array is not what the application's frontend reads (3.3) |
| Experiment 3: CDI | The same four; the wrong deployment on HotSpot and Node.js | PASS: 4 scenarios, 221 lines on all four. Resource classes as beans, invokers with interception, a dependent instance per request, context types in singletons, problems in `cdiValidate`. A-RS8 verified with one change (3.4) |
| Experiment 6: the floor | HotSpot, Node.js; RESTEasy on Undertow beside them | PASS: 9 scenarios, 39 requests as raw bytes, 10 golden files. A-RS9 holds for the adapter's rows with three gaps. B-RS1 at parity with RESTEasy, B-RS2 met, B-RS7 missed (3.5) |
| Budgets B-RS5 and B-RS6 | HotSpot, native image, Node.js | The application's 117 resource classes and 486 methods deployed and sized: `budgetCheck` PASS on three targets (4) |

**Exit criteria** (18.1), for what this part holds:

* Every request of experiment 5's corpus is answered by the method RESTEasy chooses, or the difference is recorded with
  its reason: **met** (`exp5.md` 4).
* Each assumption of 17.2 that names RS0 is marked verified or refuted, with its evidence: **met** for A-RS4, A-RS8,
  A-RS9 and A-RS10; A-RS14 stays open, since its ceiling belongs to a project that has changed (6).
* The budgets of 15.2 have figures: **met**, all nine (4); the first part measured B-RS8 and B-RS9.
* XR-RS1 is written as a request with what experiment 6 found, or withdrawn: **met**, three new points, one withdrawn,
  one done (5).

**Kill criteria**: none is reached. Reflection gave the model everything on every target (part 1). CDI invokes a
resource method on a dependent instance with interception, on all four targets (C52, C53). The waiting mechanism did cost
the synchronous path more than a tenth on Node.js with JavaScript at first (0.72 to 0.77), and two changes, each
explained, brought it to 0.95 (C37, C38). The prototype is at parity with RESTEasy on the JVM, not twice as slow (C67).

## 2. The survey, part 2

`MATERIAL.md` 9 to 15 did for the server what part 1 did for the client. The specification's chapters on the server
were read in full but chapter 9 (server-sent events, Q-RS9); RESTEasy's registry package, its URI info, its exception
handling, its default content type and its CDI injector; and the application at `7ea314cd`.

* **The (k) statements** (M14 to M28). Corrected: the matching algorithm, which the specification details further and
  RESTEasy does not follow by default in four points (M17); the order of reader and writer selection (M21); writer
  interceptors ascending on the server too (M22); the response's media type by 3.8 (M23); the rule for a
  `WebApplicationException`, which is RESTEasy's reading of an older wording and stays because the application relies on
  it (M25).
* **The requirements** (S24 to S81), each kept, changed or dropped with its reason; the changes are the family's
  (discovery from the registry, the primary constructor, Scala's types, `Future`), the drops what the family does not
  have (`ContextResolver`, EJB, JSON-B and JAXB, `RuntimeDelegate`).
* **RESTEasy** (R1 to R11): the greedy default group, a secondary sort key that is never computed, step 1's filter
  skipped, every matching template of a class competing; a match cache on by default; the mock dispatcher inside
  `resteasy-core`, so experiment 5 needed no server.
* **The application** (A1 to A15): 3 classes are served by RS1, 7 more by RS2, 2 more by RS3, and the other 105, with 460
  of the 486 methods, need the mapper's glue (RS5).
* **Not read**, and named as a gap of step 1: RESTEasy's dispatcher, injectors and provider factory beyond E-RS2. RS2
  and RS4 compare with them where they build the same.

## 3. The experiments

### 3.1 Experiment 5: matching (`exp5.md`)

A matcher written after 3.7 and 3.8, twice (the text step by step, and section 6's tree over literal segments), against
RESTEasy's mock dispatcher on a corpus of the specification's examples, edge cases and the application's 486 methods.
The two agree on every request on HotSpot and Node.js. RESTEasy agrees on 2038 of 2103 and on every request of the
application's own; the 65 differences come from the four points of M17, from RESTEasy skipping RFC 3986's
normalization and from its order in 3.8, each with a scenario that shows it. All 48 of the application's differences lie
at 12 templates where a literal template shadows a variable one, and the new report of shadowed templates names all 12
at deployment. "Ambiguity fails the deployment" as worded rejected a case step 3 always orders and missed ties the text
expects: refined into an error where no exact request separates two methods and a warning where only a wildcard ties.
B-RS3: 486 methods cost 1.02 to 1.05 times 5. Changes C31 to C36.

### 3.2 Experiment 4: stages that wait (`exp4.md`)

A waiting converter, body reader, request and response filter, writer interceptor, `Future` result and `AsyncResponse`;
two requests interleaved, each with a request-scoped bean. A complete future goes on at once; one that is not ends the
turn, and the request continues in a later turn from the floor's `execute`. Continued in the callback of whoever
completed the future instead, 13 lines of one request's code saw the other's bean (C42). The chain rule of 8.2 holds on
the server, with two additions: on the JVM a wait inside `proceed()` must let the request's own turns run, or it waits
for itself (C40, XR-RS1's fourth point), and reader interceptors have no counterpart (C41). B-RS4: the runtime as 8.2
described it reached the kill criterion on JavaScript (0.72 to 0.77): type tests against traits are megamorphic lookups
in V8 (C37), and a loop calling a method per stage cost the rest (C38); without them 0.95. No allocation by the
mechanism on any target. Changes C37 to C43.

### 3.3 Experiment 7: the mapper's glue (`exp7.md`)

The server's rows of 12.4 built against the mapper as built, through four seams of RS0's server, 109 lines without
comments. `@UseView` read once and preloaded; a view of another class is caught by the module, since the mapper's forms
that take a `Type` accept it (C45, a point for XR-RS3). `PreparedChange[T]` from the path's id and the body: 404 before
the body, the resolver inside `prepare`, 409 for a stale change with nothing written. Two findings for RS5: the
application's version check has no place behind the binder (C47, a hook proposed), and **the bare array of problems that
12.4 writes reaches the application's frontend as "Service answered 400" without a field error**; the module answers RFC
9457 problem details in the application's form (C48), and a path element is a string or a number (C49). One view for
both directions loses a property in a create's answer under `permitAll` (C50, a second view proposed). Changes C44 to
C50.

### 3.4 Experiment 3: CDI (`exp3.md`)

The CDI module's seams on RS0's server, against CDI as built. **A stereotype an extension declares makes no class a
bean**: CDI as built discovers through a registry query over bean-defining annotations, as the specification counts
them, so the extension adds every `@Path` and `@Provider` class itself (C51). Then: an invoker per resource method,
intercepted through Reflection's subclass (C52); a dependent instance per request, made at stage 4 and destroyed once at
stage 11 in the request's own turn (C53); the context types as request-scoped synthetic beans in singleton providers
(C56). The model's problems belong in `ProcessBean.addDefinitionError`, not in `AfterDeploymentValidation`, where they
vanish behind any definition error of CDI's (C54). `Contexts.propagating(ec)` gives a callback on a pending future the
context of whoever completes it (C55); a snapshot taken at registration is right. A-RS8 verified, R-RS10 did not occur.
Changes C51 to C58.

### 3.5 Experiment 6: the floor (`exp6.md`)

The same application behind a servlet on Scala EE Servlet's container (S5) on HotSpot and Node.js, and behind RESTEasy on
Undertow. The adapter is 115 lines: the path below the prefix as sent, the body in one loop up to a limit on both engines,
`startAsync` and `AsyncContext.start` for results that wait. A-RS9 holds for its four rows; Servlet refuses an encoded
slash before any servlet, where Undertow lets RESTEasy bind `a/b` (C61); the prefix as sent is the adapter's to compute
(C62); Node.js's engine closes on a client that half-closes before a waiting result is written, which is `node:http`'s
default (C66). The probes' 39 requests also show a `+` in a query (C59), a missing charset (C60) and `HEAD`'s body
dropped by both engines (C65). Load: **B-RS1 at parity** (0.985 to 1.020 of RESTEasy over five rounds, a third of its
p99), **B-RS2 met** (0.92), **B-RS7 missed** (0.54). A profile on Node.js puts a request at 47 µs against the bare
servlet's 25: the adapter 8, of which 4.8 encode the response through Scala.js's emulated charsets (`TextEncoder` takes
0.5), the mapper 6.3, the REST layer 5. Changes C59 to C70. On S6 (`d6a8c25`) the probes give the same logs, and the
budgets the same verdicts; S5 and S6 run in turn on the same processors are alike, so these figures stand for S6
(`exp6.md` 4.1).

## 4. Budgets

Figures measured, and the figure proposed for 15.2, which "sets the figures after RS0 has measured". Each proposal is
**[P]** until the owner's word.

| | Subject | Measured | Verdict on the proposal | Proposed for draft 0.4 |
|---|---|---|---|---|
| B-RS1 | Throughput on the JVM through the servlet adapter, against RESTEasy on Undertow | 0.985 to 1.020 over five rounds of 64 connections, 1.000 on average; p99 670 to 733 µs against 1878 to 2527 | At parity: the first run's judged round missed 1.0 by 1.5 %, the second's met it; p99 met | At least 1.0 with a p99 no worse, on the mean of three rounds (C67) |
| B-RS2 | The same against a bare servlet on the same container | 0.888 to 0.934, 0.920 on average | Met | At least 0.8, unchanged (C67) |
| B-RS3 | A match with 500 methods against 5 | 1.05 on HotSpot, 1.02 to 1.05 on Node.js | Met | At most 1.5 times, unchanged (C35) |
| B-RS4 | The synchronous path with and without waiting counterparts | No allocation by the mechanism; noise on HotSpot, the native image and WebAssembly; 2 to 5 % on Node.js with JavaScript | Met but on JavaScript | No allocation; noise, and at most 5 % on JavaScript (C43) |
| B-RS5 | Building and validating the model of the application's 486 methods | Cold: 239 ms HotSpot, 8.5 ms native image, 90 ms Node.js. The REST layer adds to CDI's cold bootstrap 217 ms on HotSpot (165 to 382), 10.3 ms in a native image (2.3 to 12.6), 100 ms on Node.js | A figure | These figures as the line, RS1 and RS4 measuring again with the real runtime |
| B-RS6 | The API and the runtime in a Scala.js program, gzip | 35.4 KiB without the mapper; 0.31 KiB per resource class with its first method, 0.08 KiB per further method; the application's 117 classes 65.7 KiB | A figure | These figures as the line |
| B-RS7 | Throughput on Node.js against a bare servlet there | 0.505 to 0.566 (0.539); the `String` form 0.656 to 0.699 | Missed | At least 0.8 for the `String` form, the entity form reported beside it; about 0.8 expected after C69 and C70 (C68) |
| B-RS8 | The client in a browser program | Part 1: the client with the JSON tree +31 KiB gzip with Closure, the first `@RestClient` trait +17 KiB | Figures | Unchanged |
| B-RS9 | The client's own time per call | Part 1: 0.8 to 1.3 µs on HotSpot, 2 to 6.5 µs on Node.js | Figures | Unchanged |

B-RS1, B-RS2 and B-RS7 were measured on all 28 logical processors. On the performance cores alone, which is how S6 was
measured, the JVM's ratios move, B-RS1 to 1.11 to 1.15 and B-RS2 to 0.83 to 0.86, and B-RS7 stays at 0.49 to 0.56: the
same verdicts. S5 measured there in turn with S6 shows the same lower B-RS2 (`exp6.md` 4.1). A ratio holds for the processors it was
measured on, which is why 15.2 compares within one run.

Evidence: `docs/rs0/evidence/exp5/` (B-RS3), `exp4/` (B-RS4), `budgets/` (B-RS5, B-RS6), `exp6/` (B-RS1, B-RS2, B-RS7, the
profiles, the runs on S6).

## 5. Requests to the siblings

None blocks RS1 to RS3, which run on the seam's in-memory implementation (18.2). None has been sent; the coordinator
passes them on.

**XR-RS1, to Servlet** (12.2; `exp6.md` 5):

1. `LanguageTag` and `UserPrincipal`: unchanged.
2. The whole body as a `Future`: **withdrawn**. One loop over the input stream serves both engines (C63).
3. The REST spike: **done**, experiment 6, on S5.
4. **New**, from experiment 4 (C40): on the JVM, `ExchangeConnection.block` runs the exchange's queued tasks while it
   waits, so that a wait inside `proceed()` does not wait for itself. Until then the runtime hands a chain's
   continuation to the waiting turn.
5. **New** (C61): an option that lets an encoded slash through to the servlets as sent, or Servlet's word that it stays
   refused, which 14 then lists as a limit of the floor.
6. **New** (C66): `server.httpAllowHalfOpen = true` in the Node.js engine, as the JVM engine answers.

**XR-RS2, to CDI**, which draft 0.3 had as "none" (12.3), proposed:

1. (C55) The documentation of `Contexts.propagating` names a callback on a pending future, and an execution context that
   captures when it is made would let `map(f)(using …)` carry the registering code's contexts.
2. (C58) `sbt-scala-ee-cdi` puts the container in Compile on a Scala.js row, as the module's build now does itself.

**XR-RS3, to the mapper** (12.4) gains one point, proposed (C45): its forms that take a `Type` refuse a view whose root is
neither the class written nor one of its superclasses, looking through collections, `Option` and holders. Experiment 6
adds a measurement, not a request: on Node.js the mapper writes the 1 KiB entity in 6.3 µs, building the `Json` tree and
then rendering it (C68).

**To Reflection**: nothing new in this part.

## 6. Assumptions and risks

| Id | Status |
|---|---|
| A-RS4 | **Verified** on the server's chains, on four targets (C39), with two additions: the JVM's wait inside `proceed()` (C40) and reader interceptors without a counterpart (C41). The client's half: part 1 |
| A-RS8 | **Verified**, with the extension adding the classes itself (C51) |
| A-RS9 | **Verified** for the adapter's four rows on S5 (experiment 6), with C61, C62 and C66 as what it missed; the rows of CDI are RS4's |
| A-RS10 | **Verified with corrections**: M17, M21, M22, M23 and M25 corrected (C14 to C17, C18), as part 1's M-list for the client; M15 is not a statement of the specification (C22) |
| A-RS14 | **Open.** scalajs-ui 2.0 is now built as Scala EE UI's browser module, and scalajs-ui stays at 1.1.x (the owner's answer to Q-UI1, 2026-12-07; UI ADR-UI12). The ceiling he set there is for a form page with Validation and the mapper, 477 KiB gzip (2.0's Q-U11; UI B-UI5), and none is stated for a page that calls the server. The client's share is measured (part 1, 4); Scala EE UI's REST phase, UI5, judges it |

Risks: **R-RS1** (matching deviates in a corner) is measured: every deviation from RESTEasy has its reason, none in the
application's own requests (C31). **R-RS2** (waiting stages slow the path) occurred and was removed (C37, C38).
**R-RS10** (stereotypes, invokers and dependent instances do not combine) did not occur (C53).

## 7. The owner's decisions in this part

* 2026-12-07, "alles außer das orm": the server's part on Scala EE Servlet as decided (Q-RS1), the ORM aside.
* 2026-12-07 05:51Z, "jupp, alles okay" (E-RS4, section 3): Q-RS7 (`@Context` on parameters only), Q-RS8 (a resource
  class without a scope is a dependent instance per request), Q-RS9 (locators, server-sent events and multipart after
  1.0), Q-RS13 (an annotation may omit the name), Q-RS14 (a parameter is required unless `Option`, a collection or
  `@DefaultValue`) and Q-RS15 (`None` is 204), as recommended. Draft 0.4 records them.
* 2026-12-07 08:14Z, "ja und frag nicht mehr nach!": local commits and `publishLocal` without asking; nothing is pushed.

What this part proposes for him, none of which holds RS1: the budget figures of 4 (C67, C68); RS5's two proposals
(C47, the version hook; C50, a second view); and the requests of 5.

## 8. Change index for draft 0.4

The 57 changes this part brings, in order; each report gives the reasons.

| # | Where | Change | From |
|---|---|---|---|
| C14 | 6 | The algorithm with 3.7.3's details and step 1's filter; RESTEasy's four points where it does not follow | Survey |
| C15 | 7.4 | Writer interceptors ascending | Survey |
| C16 | 7.5 | The response's media type by 3.8 | Survey |
| C17 | 7.6 | The `WebApplicationException` rule as RESTEasy's reading, the specification's wording beside it | Survey |
| C18 | 7.3 | Reader and writer selection in the specification's order | Survey |
| C19 | 7.2 | The converters' order, the enum rule, `parse` as this project's, a converter's exception answered as it is | Survey |
| C20 | 7.1 | Automatic `OPTIONS` and `HEAD`; the mapped response's filters | Survey |
| C21 | 9.5 | What replaces the servlet pluggability of 2.3.2 | Survey |
| C22 | 4.1 | The remark on Jersey without (k) | Survey |
| C23 | 2.1, 6 | RESTEasy's match cache, on by default | Survey |
| C24 | 7.2, 12.3 | The announced end of `@Context` and `ContextResolver` | Survey |
| C25 | 9.3, 10.4, 18.3 | Constructor-only injection, a recorded difference | Survey |
| C26 | 7.5, 8.3 | An `AsyncResponse` that times out gives 503 | Survey |
| C27 | 7.4 | An `Application` subclass with a binding annotation binds globally | Survey |
| C28 | 13, 18.1, 18.3 | The comparison runs from the local cache | Survey |
| C29 | 18.3 | "Known already" grows by R1 to R7 | Survey |
| C30 | 2.2 | The counts at `7ea314cd` | Survey |
| C31 | 6, 18.3 | The four points measured; R5 and D9 join the differences | Exp. 5 |
| C32 | 6, 9.4 | The ambiguity rule: error, or warning on a wildcard tie | Exp. 5 |
| C33 | 6 | The report of shadowed templates | Exp. 5 |
| C34 | 6 | Readings D1 to D9 where the text is silent | Exp. 5 |
| C35 | 15.2 | B-RS3's figures | Exp. 5 |
| C36 | 18.1 | Experiment 6 sends dot segments, `%2F` and lowercase escapes | Exp. 5 |
| C37 | 8.2, 15.1 | The plan's arrays per form instead of type tests | Exp. 4 |
| C38 | 8.2 | The stages in one method instead of a loop | Exp. 4 |
| C39 | 8.2, 17.2 | A-RS4 verified on the server | Exp. 4 |
| C40 | 8.1, 8.2, 17.4 | A wait inside `proceed()` on the JVM; XR-RS1's fourth point | Exp. 4 |
| C41 | 8.2 | Reader interceptors without a counterpart | Exp. 4 |
| C42 | 8.1, 8.4 | Why every continuation goes through `execute` | Exp. 4 |
| C43 | 15.2, 18.1 | B-RS4's figures | Exp. 4 |
| C44 | 7.2, 7.3, 9.4, 10.7, 12.4 | The module's server half on the planned seams | Exp. 7 |
| C45 | 12.4, XR-RS3 | `@UseView` checked against the entity; a point for the mapper | Exp. 7 |
| C46 | 12.4 | The `PreparedChange[T]` binder verified | Exp. 7 |
| C47 | 12.4 | The version check: a hook with the target and the document **[P]** | Exp. 7 |
| C48 | 12.4 | Problems as RFC 9457 problem details in the application's form | Exp. 7 |
| C49 | 11.6, 12.9 | A path element is a string or a number | Exp. 7 |
| C50 | 12.4 | A second view for the result **[P]** | Exp. 7 |
| C51 | 12.3, 17.2 | The extension adds the `@Path` and `@Provider` classes | Exp. 3 |
| C52 | 9.3, 12.3 | Invokers verified; a final intercepted class is CDI's C125 | Exp. 3 |
| C53 | 9.3, 12.3, 17.1, 18.1 | The dependent instance per request verified | Exp. 3 |
| C54 | 9.4, 12.3 | The model's problems as definition errors | Exp. 3 |
| C55 | 8.4, 10, 17.4 | Callbacks on pending futures need a snapshot; XR-RS2's first point | Exp. 3 |
| C56 | 10.4, 12.3 | The context types from a request-scoped holder | Exp. 3 |
| C57 | 8.1, 8.4, 12.3 | C42 verified with CDI | Exp. 3 |
| C58 | 12.3, 13, 17.4 | The CDI plugin's scope on Scala.js rows; XR-RS2's second point | Exp. 3 |
| C59 | 7.2 | A `+` in a query decodes as a space | Exp. 6 |
| C60 | 7.3 | `charset=UTF-8` on a `text/*` `String` | Exp. 6 |
| C61 | 9.5, 12.2, 14, XR-RS1 | The encoded slash refused by Servlet | Exp. 6 |
| C62 | 9.5, 12.2 | The path below the prefix as sent | Exp. 6 |
| C63 | 8.5, 9.5, 12.2, XR-RS1 | The body in one loop; XR-RS1's second point withdrawn | Exp. 6 |
| C64 | 8.1, 9.5, 12.2 | `startAsync`, `AsyncContext.start`, `complete` and the rendezvous | Exp. 6 |
| C65 | 7.5, 9.5 | Automatic `HEAD` relies on the container dropping the body | Exp. 6 |
| C66 | 12.2, XR-RS1 | Node.js's engine and a client that half-closes | Exp. 6 |
| C67 | 15.2 | B-RS1 and B-RS2 judged on the mean of three rounds | Exp. 6 |
| C68 | 15.2 | B-RS7 on the `String` form | Exp. 6 |
| C69 | 7.3, 12.4, 15.1 | Text to bytes through the platform's encoder | Exp. 6 |
| C70 | 9.5 | The adapter reads a body only when there is one | Exp. 6 |

Beside them, draft 0.4 records the owner's decisions of 7, and that the client's first user, scalajs-ui 2.0, is now
built as Scala EE UI's browser module, whose `scala-ee-ui-rest` stands on the client (6, A-RS14).

## 9. Next: RS1

RS1 (18.2): of `scala-ee-jax-rs-api` the server's types; the runtime's model, its validation and report, matching,
converted parameters, bean parameters, context parameters, the call, results; the seam and its in-memory implementation.
Acceptance: conformance programs for resources and matching, identical on all targets; every deployment problem of 9.4
as a negative test; B-RS3, B-RS5.

What RS0 settles for it: matching after 3.7 with the readings D1 to D9, the ambiguity rule and the report of shadowed
templates (C14, C31 to C34), experiment 5's corpus as its conformance program; the plan holding its members in arrays per
form, and the stages in one method (C37, C38); required parameters, `None` as 204, names that may be omitted (Q-RS13 to
Q-RS15); the converters' order (C19); a `+` in a query as a space (C59); the model's problems in a form CDI's module can
add as definition errors (C54); the media type of a `String` result from `@Produces` (experiment 6's change).
