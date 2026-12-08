# Scala EE JAX-RS — RS6: the comparison with RESTEasy, hardening, the budgets and the guide

Report of RS6 (`docs/ARCHITECTURE.md` 18.2), the sixth phase of the server's runtime. Its acceptance is every budget of
15.2 measured and every difference from RESTEasy recorded and either accepted or fixed. It ran on 2026-12-08, on the
owner's word passed on by the project's coordinator ("Bring scala-ee-jax-rs lokal auf 1.0 (RS5 bis RS7, inklusive B-RS7
auf Node und der RS4-Lücken)"), with local commits and local publishing allowed without asking (HANDOVER), and with his
"alles wie empfohlen" of the same day on the seven points put to him for 1.0 (`docs/evidence/E-RS4-owner-decisions.md`
section 6): B-RS7 is profiled here and, if it stays short, its reached figure goes to him with its reason. RS6 compares
the server's remaining scenarios and the client's proxies with RESTEasy, hardens the runtime against malformed
templates, media types and requests, measures every budget again on the product, profiles B-RS7, writes the user's
guide and the guide for a RESTEasy developer, and takes up what the siblings answered meanwhile: CDI's capturing context
(XR-RS2) and Servlet's S7 (XR-RS1 points 1, 5 and 6). Committed locally in parts (`d82ecbe`, `e64f99b`, `b5abe45` and
this report's commit); nothing is pushed or published beyond the local repository.

Date 2026-12-08. Scala 3.9.0, sbt 2.1.2, Oracle GraalVM 25.0.4.1 (`native-image` with `--exact-reachability-metadata`
and no metadata file), Scala.js 1.23 (JavaScript, and WebAssembly with JSPI), Node.js 26.4.0, Windows 11 on an Intel Core
i7-14700KF. Reflection 1.0.0; Scala EE Servlet at S7 with its CDI integration on CDI's answers (`637cd32`, `a7d354b`,
its draft 0.14), Scala EE CDI at `ff713f4` (its draft 0.40), scala-ee-json, the mapper and scala-ee-validation
1.0.0-SNAPSHOT, all from `~/.ivy2/local`, offline. RESTEasy 7.0.5.Final, its client, Undertow and Jackson from the local
Coursier cache, offline. The sibling repositories were read, not changed.

## 1. Result

| Part | Where | Result |
|---|---|---|
| The server against RESTEasy | `spikes/resteasy-compare`, `rc.rs6`, `server-compare.mjs` | RS6's corpus, the twelve scenarios RS0 and RS2 had not compared: 114 requests, 68 alike, 46 kept differences by 14 reasons, **none unexplained** (2.1) |
| The client against RESTEasy | `rc.client.ClientCompare`, `spikes/client-compare`, `client-record.mjs`, `client-compare.mjs` | CL2's comparison of proxies, never run before: 28 calls through the same traits, 22 alike, 6 kept differences by 4 reasons, **none unexplained**; writing it found that a trait's cookies and matrix parameters were sent as the entity, now built (2.2) |
| `docs/differences-from-resteasy.md` | 282 lines | The guide for a developer who knows RESTEasy: what is found again, what is missing and added, DR-1 to DR-38 with their reasons, four corpora (2.3) |
| Hardening | `server-tests`, `rs6-hardening` | Templates and media types at the edge of their grammars, and 4000 seeded malformed requests: the same digest on HotSpot, in a native image and on Node.js with both backends; no answer that breaks a rule. It found one bug: a list of media types in one `@Produces` or `@Consumes` string, which Jakarta allows, was refused; fixed on both sides (3) |
| Through the servlet | `servletCheck`, `replay.log` | The same 4000 requests replayed through the REST servlet: 922 answered 400 by Servlet's container, whose request-target checks the in-memory floor does not have, and no other difference (3.3; DR-31) |
| The budgets | `bench/rs6-budgets.ps1`, `sbt sizeReport`, `brs9` | All measured again on the product in one announced run on the performance cores: B-RS1 to B-RS4 met, B-RS6 met per class and per method; B-RS7 missed; B-RS5, B-RS6's fixed share and B-RS9 above their lines; B-RS8 figures (4.2). Four reached figures go to the owner (8) |
| B-RS7 profiled | `bench/profile-*.mjs` | No hotspot: of a request's 43.8 µs of CPU on Node.js, 14.6 are the REST layer's, spread over Scala.js's object methods, Scala's collections and the runtime's steps; one cost removed (the base URI parsed per request); the reached figure, 0.65 to 0.69 for the string form, goes to the owner (4.3) |
| The guide | `docs/guide.md`, 318 lines; `README.md`; `docs/release.md` | The user's guide in twelve sections, from the build to the experimental additions; the README names every module and check; the release document holds what is decided (5) |
| The siblings' answers | `cdi-tests`, `servlet-tests`, `RestServlet` | CDI's `Contexts.capturing` shown beside the snapshot (XR-RS2 met); Servlet's `AllowEncodedSlash` and `AllowHalfOpen` probed on four hosts (XR-RS1 points 5 and 6); an application's principal passes the adapter unchanged (point 1) (6) |
| The other checks | `serverCheck`, `clientCheck`, `servletCheck`, `cdiCheck`, `testkitCheck`, `mapperCheck`, `cdiValidateCheck` | Equal to their golden files on every host after RS6's last change: the server's 66 scenarios and the servlet's 6 with the replay on four hosts, the client's 19 on five with the browser, CDI's 7, the test kit's 3, the mapper's 10; `cdiValidate` fails `cdi-broken` with the resource method's problem, as it should |

## 2. The comparison with RESTEasy

### 2.1 The server

RS0 compared matching (experiment 5, 2103 requests) and RS2 the providers (78 requests). RS6 sends the rest of
`server-tests` that RESTEasy can answer: `resources`, `negotiation`, `shadowing`, `parameters-converted`,
`parameters-bean`, `constructor`, `results`, `exceptions`, `body`, `async-response`, `streams`, and RS6's own
`rs6-readers`, which shows what a reader's exceptions reach (F-RS5-1). `rc.rs6.Rs6` mirrors their resource classes with
Jakarta's annotations (an `Option` is a value that may be `null`, a `Seq` a `List`, a `Future` a `CompletionStage`),
`rc.rs6.Rs6Compare` sends the same 114 requests to RESTEasy 7.0.5's mock dispatcher with the context a container gives
(an asynchronous context, an empty entity stream, no body for `HEAD`), and `server-compare.mjs`, RS2's script made to
take both corpora, compares the answers with the golden files: headers as a multiset, `Allow` and `Vary` as sets.

68 answers are alike and 46 differ, each for a reason the script names and `docs/differences-from-resteasy.md` explains
(`docs/rs6/evidence/comparison.txt`, `resteasy-7.0.5.log`):

| Reason | Requests | In short |
|---|---|---|
| DR-12 | 11 | The runtime's own answers name what failed, in plain text; RESTEasy answers bare |
| DR-5 | 9 | The best template only: a literal template before a variable one; RESTEasy lets both compete and sorts by media type first |
| DR-10 | 4 | Required parameters (ADR-RS11): a missing one is the client's error |
| DR-18 | 4 | An unmapped exception is 500 without an entity; RESTEasy 7.0.5 writes its message |
| DR-4 | 3 | A companion's `parse` converts a string, after the specification's rules |
| DR-16 | 3 | No wildcard as a `Content-Type` of a resumed or `Future` result |
| DR-11, DR-13, DR-17, DR-20 | 2 each | A value converts or it is the client's error; `UriInfo.path` without its leading slash; a body that does not read is 400; a header that does not parse is the client's error |
| DR-9, DR-14, DR-26, DR-27 | 1 each | Ties in 3.8; 3.8 with the writers; `OPTIONS` without a body; a stream that fails before the commit |

None is unexplained; none was a bug to fix. Each reason is a decision of this project (an ADR, a question the owner
decided, a section of the architecture) or a rule of an RFC that RESTEasy does not follow; the guide says which. Two
were new: DR-17 for a reader's exception that is no `WebApplicationException` (RESTEasy answers 500 with the message, the
runtime 400 without it, after the mappers had their turn, F-RS5-1), and DR-27 for a streamed body that fails before
anything is committed (500 here, a cut stream there).

### 2.2 The client's proxies

CL2's comparison (18.3) had not run before RS6. It sends the same calls through the same traits, RESTEasy 7.0.5's
proxies on their default engine (Apache HttpClient 4.5.14, with Jackson) and this project's on the JDK's `HttpClient`,
to one recording server, and compares what arrives on the wire (`spikes/resteasy-compare/README.md`):

* `client-record.mjs`, a Node.js server without packages, answers each call with what the trait's result type reads and
  writes the method, the target as sent, every header in its order and the body, per call.
* RESTEasy's side, `rc.client.ClientCompare` in a project of its own (`client/run`), so that Jackson does not reach the
  server corpora's dispatcher; this project's, `spikes/client-compare` (`clientCompare/run`).
* 28 calls on four traits: the conformance program's two (a path variable, with a space and a slash, beyond ASCII and
  with every sub-delimiter; query lists and `None`; JSON in and out; `Response`; a header; a form with a list and
  `None`; a call that takes a `Cancellation`; a comma list of media types) and two more for what those do not show (two variables, no
  media types, an entity without `@Consumes`, bytes, a repeated header and an optional one, cookies, matrix parameters
  alone and after a variable, `PATCH`, `HEAD`, `OPTIONS`, media types on the trait).
* `client-compare.mjs` compares call by call: the method, the target, the headers by name with their values in order,
  and the body, as JSON with members in any order where it is JSON. The headers each engine adds for the connection
  (`Host`, `User-Agent`, `Content-Length`, Apache's `Connection: Keep-Alive`) are listed per side, not compared.

Writing it found F-RS6-7: a trait's `@CookieParam` and `@MatrixParam` were planned as the entity, without a word, and
`@BeanParam`, `@Context` and `@Suspended` too, though 11.3 named the last two as problems. Cookies and matrix
parameters are built now, and the other three are problems when the trait is planned (C124).

**22 calls are alike and 6 differ, by four reasons, none unexplained** (`docs/rs6/evidence/client-comparison.txt`, with
both logs):

| Reason | Calls | In short |
|---|---|---|
| DR-32 | 2 | A path parameter's value is one segment: every character outside RFC 3986's unreserved ones is encoded. RESTEasy's proxies encode a `/` only for `@Encoded` and leave sub-delimiters, `:` and `@`, so `a b/c` arrives as two segments and a `;` starts matrix parameters |
| DR-33 | 2 | A query value's space is `%20` and `?` is encoded; RESTEasy writes `+` and leaves `?`. A server reads both alike |
| DR-34 | 1 | A form value's space is `%20`; RESTEasy writes `+`. Both read as a space |
| DR-35 | 1 | The cookies in one `Cookie` header (RFC 6265 5.4); RESTEasy sends one header per cookie |

Matrix parameters, repeated headers, `None` left out, the `Accept` and `Content-Type` of every call (the first of a
list, JSON where a trait names none for an entity), the bodies and every method are alike. RESTEasy's proxy builder
refuses two of the traits this project's proxies take, and the comparison gives it what it needs: an entity without
`@Consumes` (DR-36; its builder gets `defaultConsumes` JSON, as this project takes) and a comma list of media types in
one string, which Jakarta allows (DR-37; the array form stands in for it on RESTEasy's side). `@BeanParam`,
`@Context` and `@Suspended` are not sent: they are problems here, and RESTEasy's handling, read in its
`ProcessorFactory`, is DR-38.

One consequence of DR-32 meets Servlet (F-RS6-10): a value with a `/` reaches the server as `%2F`, which Servlet's
container refuses with 400 unless the server sets `ServerOptions.AllowEncodedSlash` (DR-31, its S7). That is the
specification's default (`UriBuilder.build` encodes a slash in a path parameter) and the container's rule against
path confusion; the guide says to set the option where an identifier may hold a slash.

The comparison ran on the JVM only. In a browser the engine is `fetch`, which decides the connection's headers and does
not let a program set `Cookie`, which is why a trait's cookie is a problem there (11.3); on Node.js the engine is
Node's `fetch` as well. `clientCheck` runs the traits on its five hosts.

### 2.3 The guide for a RESTEasy developer

`docs/differences-from-resteasy.md` says what a developer who knows RESTEasy finds again (the annotations, the
providers, the client API by their Jakarta names), what is missing (sub-resource locators, server-sent events and
multipart after 1.0, Q-RS9; field injection; XML), what is added (`Future` everywhere, `@RestClient` traits, the
deployment report, problems at deployment), and every behavior that differs, DR-1 to DR-38, each with the place where it
is decided and the corpus that shows it. Its table at the top counts the corpora; its last section says how to run them.

## 3. Hardening

18.2 names malformed templates, headers and media types. `rs6-hardening`, a scenario of `server-tests`, deploys
templates and media types at the edge of their grammars and then sends a corpus of malformed requests to the
conformance program's resources; it runs on the four hosts of `serverCheck` and its log is a golden file
(`server-tests/golden/rs6-hardening.log`, 38 lines).

### 3.1 Templates and media types at the edge of their grammars

| Case | What the deployment or the request gives |
|---|---|
| `t/{}`, a variable without a name | A deployment problem: `'' in the template 't/{}' is not a variable's name` |
| `t/{id}/{id}`, a variable twice | Both segments bound; the parameter takes the last, as 3.7.3 lets it (`/t/a/b` gives `id=b`) |
| `{id: [0-9]{3}}`, braces in a pattern | The pattern as written: `123` matches, `12` does not |
| `{ id : [a-z]+ }`, spaces around a name and a pattern | Trimmed: `abc` matches, `ABC` does not |
| `{id: (a\|b)(c)}`, groups in a pattern, and a sub-resource after it | The variable takes the whole match; the groups do not shift the next variable (`/t/bc/x` gives `rest=x`) |
| `{id:}`, an empty pattern | The default pattern |
| `t/a%zz`, an escape that does not decode | Matched as the literal text `a%25zz`; `/t/a%zz` is 404, never an exception |
| `t/a%20b`, `t/q?x` | Encoded once at deployment (3.7.3): `/t/a%20b` and `/t/q%3Fx` match; `/t/a+b` and `/t/q?x` do not |
| `@Produces("text/plain, application/json")`, `@Consumes("text/plain;charset=UTF-8, application/x-www-form-urlencoded")` | Lists in one string, which Jakarta allows (3.5): **refused before RS6** as no media type; now split outside quotes, so `Accept: application/json` gets 200, `text/html` 406, and the form is read (F-RS6-1) |
| `@Produces("*/plain")` | A deployment problem: a wildcard type with a subtype is no media type (RFC 9110 8.3) |
| `@Produces("text/plain;q=")`, a parameter without a value | Accepted as written; the runtime negotiates with it |

### 3.2 A seeded corpus of malformed requests

4000 requests from a fixed seed (xorshift64*, the same numbers on every platform), built from the conformance program's
23 paths: a segment replaced or added from 29 hostile ones (empty, dot segments, `%`, `%zz`, `%2F`, `%00`, an invalid
UTF-8 sequence, a segment of 2000 characters, matrix parameters, a template's braces), a trailing slash, one to three
query parameters from 40 hostile ones (bad escapes, numbers out of range, `NaN`, a value of 3000 characters), one of 14
methods (lower case and unknown ones among them), and each of 11 headers with a chance of a quarter, from a list of
malformed values: `Accept` with empty, wildcard-only, bad and out-of-range `q` and 60 types; `Content-Type` without a
subtype, with an unknown or empty charset, an open quote; `Accept-Language`, `If-None-Match`, `If-Match`,
`If-Modified-Since` and `If-Unmodified-Since` with bad tags and dates; `Cookie` with empty names and open quotes; numbers
in headers. A body for most `POST`, `PUT` and `PATCH`: empty, bytes that are no UTF-8, bad form escapes, 2 KiB, Latin-1.

Every answer must keep five rules: no status outside 100 to 599 and none of 500 or above; nothing reported to the floor
as an error; no body for `HEAD`, 204 or 304; `Allow` with 405; a `Content-Type` that parses. The log holds the count of
each status (200 579, 201 11, 204 41, 304 2, 400 166, 402 2, 404 2093, 405 1048, 406 45, 412 8, 415 5), the FNV-1a digest
of every request with its answer (`c5b91a87`), and every answer that breaks a rule: **none**, the same on HotSpot, in a
native image and on Node.js with JavaScript and with WebAssembly.

### 3.3 Through the servlet

`servletCheck` replays `server-tests` through the REST servlet on Servlet's test kit (`docs/rs5/report.md` 7), and with
it the 4000 requests. 922 of them get 400 from Servlet's container before the servlet sees them, where the in-memory
floor hands them to the runtime, which matches the raw path and answers 404 or 405, or the resource's answer when the
bad escape is in a query value no parameter reads: 272 with a `%` that is no escape in the path and 242 in the query,
181 with an encoded slash, 89 with `%00`, 75 with a character outside ASCII, 41 with `..` above the root, 22 whose
escapes are not UTF-8. No other request differs. The container is right to refuse them (its review, Servlet's 14), and
an application behind it never sees them; the floor in memory is for tests and is lenient on purpose, so that a test
can send what a container would refuse. Recorded as DR-31 and in `servlet-tests/golden/replay.log`, with the statuses
through the servlet and their digest (`ebe93f88`); the same on four hosts.

## 4. The budgets

Every budget of 15.2 measured again on the product as it stands after RS6's changes, in one announced load run.

### 4.1 How they were measured

* **One run, one machine.** `bench/rs6-budgets.ps1` runs the four measuring programs one after the other, on the
  performance cores (affinity 0xFFFF, which every process it starts inherits), while the project's lock file
  `LOADRUN.lock` held the machine for it: 2026-12-08 from 08:30 to about 08:46. The ratios are compared within it, as
  15.2 asks (absolute rates on this hybrid processor depend on where Windows puts a process). One process that is not
  this project's, a `find` started at 05:49, used about one logical processor throughout; it was left alone, and every
  figure below shares the machine with it.
* **B-RS1, B-RS2 and B-RS7**: RS0's driver `exp6-bench` through `bench/b-rs.ps1`, unchanged since RS4 (`docs/rs4/report.md`
  4.1): servers in processes of their own, 8 s of warm-up and 12 s measured per row, rounds of 64, 64 and 4 kept-alive
  connections, 15.2's request (`GET /api/posts/<uuid>`, a converter, a global response filter, 1 KiB of JSON as an
  entity the mapper writes or as a string). RESTEasy 7.0.5 on Undertow with Jackson, and the bare servlets of both
  containers, beside the product on Servlet's container on the JVM and on Node.js.
* **B-RS3 and B-RS5**: `server-tests/bench.mjs` with seven processes per target, as RS1 ran it.
* **B-RS4**: `bench rs4-mixed` of `server-tests`, three processes on each of the four targets, as RS3 ran it.
* **B-RS6 and B-RS8**: `sbt sizeReport`, new in RS6. RS0's size programs moved onto the product (`bench/size/`): Scala.js
  programs a step apart, linked with `fullLinkJS`, weighed raw and with gzip. The minifier the programs ask for changes
  nothing in the output, as in RS0, so every figure is unminified, RS0's upper bound (F-RS6-6).
* **B-RS9**: `brs9` of the bench program, new in RS6, on HotSpot and Node.js with JavaScript, and `bench-wasm` on
  WebAssembly: RS0's six cases on a proxy whose engine answers at once, so that what is measured is the client's own
  time.

### 4.2 Figures

| | RS6 measured | Before (RS0, or the phase named) | Proposal (15.2) | |
|---|---|---|---|---|
| B-RS1, the entity against RESTEasy, throughput | 1.196 and 1.358 at 64 connections, 0.932 at 4; the string 1.220, 1.328, 1.005 | RS4: 1.178, 1.203, 0.985 | at least 1.0 | **met** |
| B-RS1, p99 of the entity | 744 µs against 6,263, 783 against 2,265; 75 against 64 at 4 connections | RS4: 929 against 6,902 | no worse | **met** |
| B-RS2, the entity against the bare servlet | 0.904, 0.952, 0.809; the string 0.942, 0.999, 0.817 | RS4: 0.882, 0.877, 0.862 | at least 0.8 | **met** |
| B-RS3, a match among 486 methods against one among 5 | 1.04 on HotSpot, 1.02 in a native image, 1.05 on Node.js; 0.88, 1.37 and 3.43 µs a match among 486 | RS1: 1.06, 1.03, 1.04 | at most 1.5 | **met** |
| B-RS4, with the waiting counterparts over without | 1.00 on HotSpot, in a native image, on JavaScript and on WebAssembly, alone and mixed, in all twelve processes but two mixed at 1.01, no round outside 0.98 to 1.02; the same bytes with them as without, 7,816 a request on HotSpot and 8,480 in a native image | RS3: 1.00 on the four targets; 7,816 and 8,336 bytes | no difference beyond noise; at most 5 % on JavaScript | **met** |
| B-RS5, deploying 117 classes and 486 methods, cold | 340 ms on HotSpot (335 to 352), 13.2 ms in a native image (13.0 to 13.9), 140 ms on Node.js (116 to 159); warm 8.8, 7.5 and 33.0 ms | RS1: 282, 11.4 and 104 ms; warm 8.6, 6.8 and 25.5 | RS1's figures as the line | **above the line** (4.4) |
| B-RS6, a resource class with its first method | 0.29 KiB gzip | RS0: 0.31 | RS0's figures as the line | **met** |
| B-RS6, a further resource method | 0.07 KiB | RS0: 0.08 | | **met** |
| B-RS6, the application's 117 classes and 486 methods | 61.3 KiB | RS0: 65.7 | | **met** |
| B-RS6, the runtime's own share beside the mapper | 157.0 KiB | RS0: 35.4 | | **missed** (4.4) |
| B-RS7, the string on Node.js against the bare servlet | 0.694, 0.570, 0.672; the entity 0.556, 0.504, 0.537 | RS4: 0.662, 0.667, 0.645; the entity 0.52 to 0.53 | at least 0.8 for the string | **missed** (4.3) |
| B-RS8, the client in a browser program, gzip | the fluent API with the JSON tree +174.7 KiB over 128.9; the mapper +139.5; the first `@RestClient` trait +20.5; a further method +0.2 | RS0, unminified: +56.1, +198.3, +19.5, +0.3 | figures | (4.4) |
| B-RS9, the client's own time for a call through a proxy | 1.2 to 1.4 µs on HotSpot, 2.4 to 8.0 µs on JavaScript, 2.5 to 9.5 µs on WebAssembly; the fluent call 0.3, 1.2 and 1.0 µs; a proxy made in 18, 27 and 33 µs | RS0: 0.8 to 1.3, 2.2 to 6.4 and 2.2 to 8.0 µs; the fluent call 0.17, 0.53 and 0.46; a proxy 18, 28 and 34 µs | these figures | **above RS0's figures** (4.4) |

In absolute figures on the JVM at 64 connections: 250,000 requests a second for the entity, 260,000 for the string,
277,000 for the bare servlet, against RESTEasy's 209,000 and 213,000 and Undertow's bare 240,000. On Node.js: 22,300,
27,800 and 40,100 (`docs/rs6/evidence/b-rs1-b-rs2-b-rs7.md`). The second round of 64 connections ran slower on Node.js
for the product's two rows (18,700 and 21,200) and not for the bare servlet; the string's ratio moves as much between
rounds in RS6's two earlier measurements with the same driver, 0.55 to 0.69 (`docs/rs6/evidence/b-rs7-run*.md`), so
the spread is Node.js's under this load, not a change of the product.

### 4.3 B-RS7, profiled

RS4 left B-RS7 missed and not located (F-RS4-12); the owner's word is that RS6 profiles it and, if it stays short, puts
the reached figure to him with its reason. The string form was profiled on Node.js under the same load as the budget,
the product's server and the bare servlet in turn, each for 20 s with V8's sampling profiler (`bench/profile-node.mjs`,
`profile-summary.mjs`, `profile-classes.mjs`, `profile-diff.mjs`; `docs/rs6/evidence/profile-*.txt`):

* **The cost per request.** 43.8 µs of CPU per request through the REST servlet against 29.2 µs for the bare servlet:
  14.6 µs are the REST layer's, the adapter's and what they make the engine do. For 0.8 a request may cost
  29.2 / 0.8 = 36.5 µs, so 7.3 µs of the 14.6 would have to go.
* **No hotspot.** The difference is spread: the generic object methods and strings of Scala.js (1.4 and 0.7 µs), one
  write more for the head and body (1.0 µs), Scala's immutable collections in the pipeline's parameter and header
  handling (`List`, `Vector`, `VectorMap` and their builders, about 2 µs together), the runtime's own steps (the call
  0.7, the method's plan 0.4, the tree 0.4, step 3 of matching 0.3, the templates 0.45 µs), the text encoder of the
  platform (0.55 µs), the UUID's conversion (0.2 µs), garbage collection (0.35 µs). No single member is above 1.5 µs,
  and the largest are the engine's and Scala.js's own.
* **One cost was removed**: the base URI was parsed with `java.net.URI` for every request, a regular expression of
  RFC 2396 in Scala.js that took 1.5 % of the first profile's samples; it is now made only when a request asks for it,
  and the parse of the last base is kept (`d82ecbe`). The budget's figure did not move beyond its noise.
* **What would reach 0.8**: halving the layer's cost on Node.js, which means a pipeline without Scala's collections on
  the request's path (arrays and a hand-written header map, as RS0's prototype had), writes merged into one, and the
  engine's own work, which is Servlet's. That is a rewrite of the parts every request passes, after the API freeze and
  with the risk of every conformance program; the JVM, where the same code meets B-RS1 and B-RS2, shows that the design
  is not the cause.

The reached figure, 0.65 to 0.69 for the string form and 0.50 to 0.56 for the entity in the rounds that are not noise,
goes to the owner with this reason (8).

### 4.4 What is short of its line

* **B-RS5 is above RS1's line**: cold, 21 % on HotSpot, 16 % in a native image and 35 % on Node.js; warm, the same on
  HotSpot (8.8 ms against 8.6), 10 % more in a native image and 29 % on Node.js. RS1's runtime had the model, matching
  and the call; RS2 to RS5 plan more per method at deployment: readers, writers and interceptors with name binding and
  dynamic features, the stages that wait, the validators of stage 6, and the longer report. The same 117 classes and
  486 methods are deployed; this run had the 16 logical processors of the performance cores, and RS1's report names
  no affinity, which counts for HotSpot's compiler threads in the cold figure. No phase after RS1 measured it, so the
  growth is spread over four phases and not one change. The owner is asked to take RS6's figures as the new line (8).
* **B-RS6's fixed part is missed**: the runtime's own share in a program that has the mapper is 157.0 KiB gzip where
  RS0's prototype had 35.4. RS0 weighed matching and the call; the product's `RestApplication.builder.discover().build()`
  reaches the whole pipeline of RS1 to RS5 (providers and their selection, negotiation, preconditions, the stages that
  wait, `AsyncResponse`, the report, the floor in memory): raw and before gzip, the package `rs.runtime` is 464 KiB of
  the bundle, `rs.core` 154 KiB and `rs.common` 91 KiB. What a resource class and a method cost meets RS0's line, and the application's 117
  classes cost 61.3 KiB against 65.7. A server's bundle runs on Node.js, where its size is parse time at the start and
  no transfer. The owner is asked to take the fixed part as it is (8).
* **B-RS7 is missed** (4.3).
* **B-RS9 is above RS0's figures**, by microseconds: a call that the mapper reads costs 1.36, 7.86 and 9.48 µs on HotSpot,
  JavaScript and WebAssembly against 1.29, 6.43 and 8.02, and the fluent call 0.30, 1.24 and 0.98 µs against 0.17, 0.53
  and 0.46. RS0's prototype called the engine almost directly; the product's call passes the pipeline that RS1 to RS5
  share with the server: the filter and interceptor chains with their waiting counterparts, the selection of readers
  and writers, the problem documents. A proxy is made in the same time as before. Against the milliseconds of a round
  trip, 15.1's statement that the client's own time does not count still holds. The owner is asked to take RS6's
  figures as the line, with B-RS5's (8).
* **B-RS8 has no line**, only figures, which Scala EE UI weighs against its own ceilings (A-RS14). They grew: the fluent
  API with the JSON tree costs 174.7 KiB unminified where RS0's first client cost 56.1, the work of RS1 to RS5 on the
  client (the selection of readers and writers shared with the server, the interceptor chains, the built-in providers,
  `Response`, problem documents, the waiting filters); the mapper's step is smaller (139.5 against 198.3), since part of
  what it brought is now the client's. A trait and a method cost what they did.

## 5. The documents

* **`docs/guide.md`**, the user's guide: the build with Reflection's plugin; resources and their parameters; the
  application and its deployment, with the report; providers; waiting, with `Future`, `AsyncResponse`, the providers
  that wait and CDI's contexts in a callback (`Contexts.capturing(ec)` beside the snapshot); JSON, the tree and the
  mapper with `@UseView`, `PreparedChange` and problem documents; Validation; serving with `SeBootstrap` and with CDI;
  the client with proxies and the client's CDI module; tests with `RestTestKit`; the platforms; the experimental
  additions. Every example is code the conformance programs run.
* **`README.md`**: a paragraph on what the project is, with the three documents; every module with its artifact; every
  check with what it needs; the siblings from the local repository until the family is published together.
* **`docs/release.md`**, sections 1 and 3: the eleven artifacts of 1.0, and the owner's decision of 2026-12-08 that
  Reflection 1.0.1 appears with the family's 1.0.0 and every member moves to it together shortly before the publication
  (`reflectionV` and the plugin). Section 2, the build's publishing parts, is RS7's.

## 6. The siblings' answers, used

* **CDI's XR-RS2 is met** (its drafts 0.38 to 0.40, `ff713f4`): the case of a callback registered on a pending future
  that another request completes is in CDI's documentation, `Contexts.capturing(ec)` gives such a callback the contexts
  of the request that registered it, and the runtime is a Compile dependency on Scala.js through its plugin. `cdi-tests`
  shows it beside the snapshot: request C registers its callback through `Contexts.capturing(ExecutionContext.parasitic)`
  on a gate that request A opens, and the callback sees C's request-scoped `Work`, as B's does through the snapshot
  (`cdi-interleaved.log`). The architecture says so in 1, 8.4, 12.3 and 17.4 (`e64f99b`).
* **Servlet's S7** answered XR-RS1's points 1, 4, 5 and 6 as its owner decided (its draft 0.13, `docs/s7/report.md`).
  Points 5 and 6, `ServerOptions.AllowEncodedSlash` and `ServerOptions.AllowHalfOpen`, are probed by `servlet-tests`
  with `--allow` on four hosts: an encoded slash reaches a path parameter as `a/b`, and a client that half-closes gets
  its answer (the `servlet-options` section). Point 1: no shared artifact of values; the adapter passes an application's
  principal through unchanged when it implements both APIs' `UserPrincipal`, which `servlet-tests` now shows with a
  principal of the application's own class (F-RS6-8). Point 4: Servlet's `block` does not run the exchange's queue; the
  adapter keeps its own, as it has since RS4.
* **Servlet's CDI integration on CDI's answers** (`a7d354b`, its draft 0.14) removed `ServletCdi.none`, which this
  project did not use; `cdiCheck` passes on it. Servlet's parser review (`bc1c8b6`, its `docs/parser-review/report.md`)
  has one point that touches this project, its F-4: the container keeps path parameters in the decoded path, and this
  runtime's `PathText.prepare` removes dot segments before matrix parameters, so `..;` survives as a literal `..`
  segment that a template variable can capture, and a container filter and the match can see different paths. The
  review names two fixes that do not exclude each other: the container removes path parameters, or the runtime takes
  its matching path from the container's decoded one; removing the parameters before the dot segments in
  `PathText.prepare` would be a third. Every one waits for the owner's release of the review's fixes, as the
  coordinator asked; nothing is changed here before it (8).

## 7. Findings

| Id | Finding | What RS6 did |
|---|---|---|
| F-RS6-1 | A list of media types in one string, `@Produces("text/plain, application/json")`, which Jakarta allows (Spec 3.5) and RESTEasy reads, was a deployment problem on the server ("not a media type"), and a client trait sent it whole as one type | Split outside quotes on both sides, `MediaType.splitOutsideQuotes`; `rs6-hardening` and the client's `listed` show it (C123) |
| F-RS6-2 | The in-memory floor hands the runtime request targets that Servlet's container refuses: escapes that are no escapes or not UTF-8, `%00`, an encoded slash, characters outside ASCII, `..` above the root | Kept: the floor is for tests, and the runtime answers each without an exception and without a 5xx; through the servlet the container answers 400. DR-31 (C126) |
| F-RS6-3 | B-RS7 has no hotspot: 14.6 µs of a request's 43.8 µs of CPU on Node.js are the REST layer's, spread over Scala.js's object methods, Scala's collections, the runtime's steps, the encoder and a second write | The base URI is no longer parsed per request; the rest needs a rewrite of the request's path, so the reached figure goes to the owner (4.3) |
| F-RS6-4 | B-RS6's fixed part, the runtime beside the mapper, is 157.0 KiB gzip against RS0's 35.4, because the product's whole pipeline is reachable from `build()` | To the owner (4.4) |
| F-RS6-5 | B-RS5 is above RS1's line, by 16 to 35 % cold; no phase after RS1 measured it | To the owner (4.4) |
| F-RS6-6 | `withMinify(true)` on `fullLinkJS` changes nothing in the size programs' output, as in RS0's build, which left the question to CL1, whose build never needed it; the bundle's figures are unminified | Reported as RS0's upper bound; why the setting has no effect under sbt 2 is left open, since no budget of this project depends on it and Scala EE UI links its own bundles |
| F-RS6-7 | A client trait's parameter with `@CookieParam`, `@MatrixParam`, `@BeanParam`, `@Context` or `@Suspended` was planned as the entity, silently, though 11.3 named `@Context` and `@Suspended` as problems | Cookies and matrix parameters built, alike with RESTEasy's proxies on the wire but for the one `Cookie` header (DR-35); the other three are problems when the trait is planned (C124, DR-38) |
| F-RS6-8 | Servlet's S7 answered XR-RS1's point 1 with a pass-through that is this project's one line: the adapter wrapped every principal in one of its own, so an application's principal class never reached a resource | Passed through when it implements both APIs' `UserPrincipal`; `servlet-tests` shows it (C125) |
| F-RS6-9 | The load run's script read its step list into `$steps`, which PowerShell takes for its parameter `$Steps` (names are not case-sensitive) and turned into one string, so the first start ran no step | Renamed; the run was started again at once, under the same announcement |
| F-RS6-10 | A path parameter's `/` is sent as `%2F` (DR-32, the specification's default), which Servlet's container refuses with 400 unless `AllowEncodedSlash` is set (DR-31): this project's client and server meet only with the option where an identifier may hold a slash | Kept: each side follows its rule; the guide says so in its client section |

## 8. What RS6 leaves

* **Three budgets for the owner**, each with a recommendation; the work goes on with them until he answers:
  1. B-RS7: the reached figure for 1.0, 0.65 to 0.69 of the bare servlet for the string form and 0.50 to 0.56 for the
     entity, with 0.8 kept as an aim after 1.0 (4.3). Recommended, since the cost is spread over every request's path
     and the JVM meets its budgets with the same code.
  2. B-RS6: the runtime's fixed share as it is, 157 KiB gzip beside the mapper, as the new line; the figures per class
     and per method stand (4.4). Recommended, since a server's bundle on Node.js pays its size once at the start.
  3. B-RS5 and B-RS9: RS6's figures as the new lines (4.4). Recommended, since warm deployment on HotSpot is
     unchanged and the cold growth is the deployment work of four phases, and a call's few microseconds more are the
     shared pipeline's, which a round trip dwarfs.
* **Servlet's parser review**, its F-4 (6): no change here before the owner releases the review's fixes.
* **RS7**: the pilot (the blog feature as a copy under `pilot/` with a patch, at the owner's word), `apiCheck` and the
  API freeze of both sides, the experimental additions decided, the build's publishing parts (`docs/release.md`
  section 2), the last local publication; and a word to Scala EE UI that its build compiles again against the client
  (the `@RestClient` constructor changed in RS5, F-RS5-11).
* Recorded for after 1.0, as the owner decided (E-RS4, section 6): XR-RS3 to the mapper, RR-RS1 to RR-RS3 to
  Reflection; `@BeanParam` on a client trait.

## 9. Changes for draft 0.11

| Id | Section | Change |
|---|---|---|
| C123 | 5.1, 9.4, 11.3 | A list of media types in one `@Produces` or `@Consumes` string, split outside quotes on both sides (F-RS6-1) |
| C124 | 11.3 | A trait's `@CookieParam` (one `Cookie` header, a value RFC 6265 can carry, a problem in a browser) and `@MatrixParam` (on the path's last segment) built; `@BeanParam`, `@Context` and `@Suspended` problems (F-RS6-7) |
| C125 | 9.5, 12.2, 14, 17.2, 17.4 | XR-RS1's points 1, 4, 5 and 6 answered by Servlet's S7 and used: the principal passed through, `block` without the queue, `AllowEncodedSlash` and `AllowHalfOpen` (F-RS6-8) |
| C126 | 14, 18.3 | The in-memory floor is lenient with request targets where the container refuses them (DR-31, F-RS6-2); `rs6-hardening` in the conformance programs |
| C127 | 8.4, 12.3, 13, 17.4 | CDI's XR-RS2 met: `Contexts.capturing`; the runtime in Compile on Scala.js by CDI's plugin, the build's own setting removed |
| C128 | 15.2 | RS6's figures for every budget; B-RS5, B-RS6 and B-RS7 as the owner decides (8) |
| C129 | 11.3, 18.2, 18.3 | The comparison with RESTEasy's proxies done (2.2); RS6's server corpus; `docs/differences-from-resteasy.md` |
| C130 | Status, 1, 18.2, App. A, App. C | RS6 built (E-RS16), RS7 next; "Builds on" CDI draft 0.40 and Servlet draft 0.14 |
