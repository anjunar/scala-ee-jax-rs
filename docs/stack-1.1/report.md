# Scala EE JAX-RS — 1.1: the stack's package A-RS1 to A-RS7

| | |
|---|---|
| Date | 2026-12-08 |
| Branch | `master`, 1.1.0-SNAPSHOT. `1.0.x` holds 1.0 and is not touched here |
| Asked by | The stack's plan of 2026-12-08 (`ANJUNAR-STACK-PLAN.md` section 3, from `ANJUNAR-STACK-AUDIT.md` 6.7), approved by the owner and passed on by the project's coordinator, with the documents' items F-AS1 and F-AS11. The owner's word of the same day: decide as much as possible without him, ask only where a decision is really hard. The ORM's design of its unit of work (`scala-ee-orm/docs/uow/design.md` 5), whose questions Q-UOW1 to Q-UOW4 were decided as recommended |
| Architecture | `docs/ARCHITECTURE.md` draft 0.14, the changes C142 to C152 of section 8; draft 0.15, the change C153 of section 9; draft 0.16, the change C154 of section 10; draft 0.22, the change C162 of section 11; draft 0.24, the change C164 of section 12 |

The stack's plan names its items A-RS1 to A-RS7. `docs/ARCHITECTURE.md` uses the same ids for its assumptions (17.2),
so there they are written "the stack's A-RS*n*".

## 1. Result

All seven items are built on `master`, with the API of 1.0 kept: `apiCheck` compares every module of 1.0 with the
release 1.0.0 (section 5). Eleven new scenarios pass with the same log on every host of their program: three of the
server's, seven of the client's, one of the CDI program's. No question went to the owner: every choice below was clear
enough to take under his delegation, and each is recorded with its reason in section 4.

| Item | What it is | Built as |
|---|---|---|
| A-RS1 | Request filters run without the body unless they ask for it | `@ReadsEntity` on a request filter's class; the body is read in stage 5 otherwise (2.1) |
| A-RS2 | The unit of work's stages (UoW 5) | `RequestCompletion` (`beforeWrite`, `afterCompletion`), `ContainerRequestContext.resourceInfo`, the unmapped exception through the response filters (2.2) |
| A-RS3 | The client's connect time-out, proxy, response limit, `close`, `target(Link)`, converters in proxies, streamed bodies | `ClientBuilder.connectTimeout`, `proxy`, `maxResponseBytes`; `Client.close`; `core.Link` with `target(Link)`, `invocation(Link)`, `Response.links`; a proxy's parameters through `ParamConverterProvider`s; streams on the JDK's engine (2.3) |
| A-RS4 | `java.util.Optional`, `List`, `Set` and `java.time` parameters | Rule 4 of 7.2 widened; the new module `scala-ee-jax-rs-time` with `JavaTimeParameters` (2.4) |
| A-RS5 | `@Context` on a provider's field is a deployment problem | A problem for a field and for a setter (2.5) |
| A-RS6 | `RestTestKit` with CDI's contexts, one example | `TurnScope` on the in-memory floor, `RestCdi.turns`, the scenario `cdi-test-kit` (2.6) |
| A-RS7, F-AS1, F-AS11 | The documents | Draft 0.14; the guide; `differences-from-resteasy.md` (DR-40 to DR-43, DR-18 revised); the requests received in 17.4 (2.7) |

## 2. What was built

### 2.1 A-RS1: request filters without the body

In 1.0 the runtime read the request's body whole before the first request filter, so that any filter could read it.
That made every upload wait in memory before a filter could refuse it, and an `InputStream` parameter read memory
behind any filter at all (8.5, C98). Since 1.1 the body is read in stage 5, after the request filters, unless a filter
says that it reads it: `@ReadsEntity` on its class. One such filter among a method's request filters has the body read
before all of them; one among the `@PreMatching` filters before those. A filter without the annotation may replace the
entity stream; reading it throws an `IllegalStateException` that names the annotation. `hasEntity` answers from the
request's head before the body is read (`Content-Length` above 0, or a chunked transfer). The deployment report marks
a filter that reads (`Count (5000, reads the entity)`) and says where the body is waited for.

Scenario `filters-body` (`server-tests`, `Rs11.scala`): the report; an upload behind a global `@PreMatching` filter
and a bound one, neither reading, read as the client sends (the floor blocked three times while the method read); the
same without the key, answered 401 by the bound filter before the body was read; a filter with `@ReadsEntity`, the
body read whole before the method's filters; a deployment that may not block, the body read whole after the filters;
a `String` entity read after the filters and not at all where a filter answers; a filter that reads without the
annotation (500, the exception reported) and one that replaces the stream without reading it.

Five golden files of 1.0 changed with it, each where a method's report listed `waits: the body` for a body it no longer
waits for before its filters (`async-deployment`, `providers-deployment`).

### 2.2 A-RS2: the stages of a unit of work

The ORM's design of its unit of work (UoW 4, 5) asks four things of this layer, and builds the provider itself in its
module `scala-ee-orm-rs`:

1. A stage after the response filters and before the body that sees the status and may replace the response with an
   error. `RequestCompletion.beforeWrite(request, response)`: after stage 9, for every response about to be written,
   with an entity or without, a `HEAD`'s too, before the status and the headers go to the floor. An exception there is
   answered as one of the resource method (7.6); its response passes the response filters and `beforeWrite` again, and
   an exception then is a 500 without an entity.
2. A stage after the body, also when writing failed, also for 204 and `HEAD`. `RequestCompletion.afterCompletion(request,
   failure)`: once per request, in stage 11, with the exception no mapper answered or that ended the response, or
   `None`. Its own exception goes to the floor's report, and the others still run.
3. The resource method in the request filter. `ContainerRequestContext.resourceInfo`: `Some` from the bound request
   filters on, `None` in a `@PreMatching` one.
4. The unmapped exception through the response filters, so that a unit of work always ends. Its 500 passes the
   response filters and `RequestCompletion`, with the method's bound ones where one was matched (DR-18 revised).

`RequestCompletion` is a provider like a filter: global, bound by name, or registered by a `DynamicFeature`; several
run by descending priority; a response without a resource method gets the global ones; the report lists a method's
completions. It is synchronous, since the ORM's session is direct style on every runtime (UoW 5, point 5).

Scenario `completion`: a stand-in unit of work, `Work`, that begins in a request filter by the method's `resourceInfo`
(read or write), commits a write in `beforeWrite` and ends in `afterCompletion`, beside a name-bound `Audit`. A read of
10000 bytes, past the response's buffer, gets `beforeWrite` before the commit of the response; `HEAD` and a 204 reach
both stages; a commit that fails with a mapped exception becomes a 409 that passes the response filters and
`beforeWrite` again; one that fails with an exception no mapper answers is a 500 through the filters, and the unit ends
with that exception; a method's unmapped exception likewise; a request without a method reaches the global stages only.

### 2.3 A-RS3: the client

* **Settings.** `ClientBuilder.connectTimeout(d)`: `HttpClient`'s on the JDK's engine; on `fetch`, which has no stage of
  its own for the connection, a timer until the response's headers arrive. Either fails a call with a
  `CallTimeoutException` that says no connection came within the time. `proxy(host, port)`: the JDK's engine's; a
  client with one on the `fetch` engine is not built, a problem that says a browser uses its own settings and Node.js
  its environment (`ClientEngine.proxies`). `maxResponseBytes(n)`: none by default; a body larger than the limit fails
  the call with a `ProcessingException`, by its `Content-Length` before it is read, else as it arrives (DR-43).
* **`close()`.** After it `target` and a call that has not begun fail with `IllegalStateException("the client is
  closed")`; a second `close` does nothing. The client closes the engine it made itself, never one a program gave it.
  The client's CDI module closes the `Client` bean with the container (F-RS11-5).
* **Links.** `core.Link` after Jakarta's: URI, relation types, title, media type and other parameters, `valueOf` and
  `toString` by RFC 8288 with quoted strings, a builder from `Link.fromUri`. `Response.links` and `link(rel)` on a
  received response, `ResponseBuilder.links` and `link(uri, rel)` on the server's; `Client.target(Link)` and
  `invocation(Link)`, which accepts the link's type. And `Client.target(URI)`, which the test kit's own example used
  and which did not exist (F-RS11-4).
* **Converters in proxies.** A proxy's parameter goes through the client's registered `ParamConverterProvider`s first,
  then the built-in types and an enum's case name, alone or in `Option`, a Scala collection, `java.util.Optional` or a
  `java.util` collection. A type none of them converts is a problem when the proxy is planned, which names
  `ParamConverterProvider` (DR-42). In 1.0 only `String`, `Int`, `Long`, `Boolean` and `UUID` converted (F-RS11-3).
* **Streams.** An engine says whether it streams (`ClientEngine.streams`). The JDK's engine sends an `InputStream`
  entity as it is read, chunked, and gives a result typed `InputStream`, from `get[InputStream]` or a proxy's
  `Future[InputStream]`, as soon as the headers are there, its body read as it arrives; past the limit its read fails
  with an `IOException` (F-RS11-7). `fetch` streams neither and gives both whole.

Seven scenarios of `client-tests`, against `client-tests/server.mjs` with a proxy on port 47814 beside it:
`connect-timeout`, `response-limit`, `close`, `links`, `proxy-converters`, `streams` and `http-proxy`. Three have a
golden file per platform, as `sync` and `tls` have: the JVM and the native image answer `connect-timeout`, `streams`
and `http-proxy` alike, Node.js with both backends and the browser alike, and differently from the JVM by design.

### 2.4 A-RS4: Java's containers and `java.time`

Rule 4 of 7.2 takes `java.util.Optional[T]`, `java.util.List[T]` and `java.util.Set[T]` besides Scala's. `java.time`
comes with the module `scala-ee-jax-rs-time`: `JavaTimeParameters`, a `ParamConverterProvider` for `Instant`,
`OffsetDateTime`, `ZonedDateTime`, `LocalDateTime`, `LocalDate`, `LocalTime`, `OffsetTime`, `Duration`, `Period`,
`YearMonth`, `Year` and `MonthDay`, in the ISO 8601 forms their `parse` reads and their `toString` writes, registered on
the server or on a client alike. Scenario `parameters-java`: a path `LocalDate`, an `Optional[LocalTime]`, a
`java.util.List[String]`, a `java.util.Set[Int]`, a header `Duration` and the rest; a value that does not parse is 404
for path and query and 400 for a header, with the converter's name in the message.

### 2.5 A-RS5: `@Context` on a provider's member

A provider is made once, so nothing per request can be injected into it; 1.0 ignored the annotation there without a
word. Since 1.1 a field or a setter with `@Context` on a provider is a deployment problem that says where the context
types come from instead (its method's context) and where its dependencies come from (CDI's `@Inject`). Two negative
cases in `deployment-problems` (DR-41).

### 2.6 A-RS6: the test kit with CDI

The in-memory floor runs a request's turns through a `TurnScope` it is given (`TurnScope.Plain` by default), a small
SPI of the runtime's `memory` package. `RestCdi(container).turns` does around a request's turns what Servlet's CDI
module does around a servlet's: the first turn activates a request context of its own through
`RequestContextController`, outside any bound context (`Contexts.unbound`); a turn that leaves the request waiting takes
a `Contexts.snapshot()`, which the next turn runs inside; the turn that answers deactivates the context. With
`RestTestKit.serve(rest.application, rest.turns)` a test serves the container's application without a server.

Scenario `cdi-test-kit` (`cdi-tests`): requests through the test kit with their request-scoped beans; a request that
waits on a gate keeps its own beans while another request runs and opens the gate; a synchronous call through the test
kit's client; the reports; the request-scoped beans destroyed per request.

### 2.7 A-RS7, F-AS1, F-AS11: the documents

* `docs/ARCHITECTURE.md` draft 0.14 (section 8): the stages and parameters of 1.1 (7.1, 7.2, 7.4, 7.6, 8.5), the new
  problem (9.4, 10.4), the client (11.2 to 11.4), the test kit with CDI (12.3), 12.7 rewritten now that the ORM exists,
  12.9's rows that said "not built yet" for things RS5 built, and `target(link)`, which 1.0 did not have (F-RS11-1);
  section 14's limits (F-RS11-2); XR-RS4's two meanings and the requests received (17.4); 1.1 in 18.2; status, "Builds
  on" and the appendices.
* `docs/differences-from-resteasy.md`: its state line, which still said "API not yet frozen"; DR-18 revised; DR-40 to
  DR-43.
* `docs/guide.md`: what 1.1 adds in sections 4, 9 and 10.
* `CHANGELOG.md` and `docs/release.md`: 1.1.0 unreleased, the 24 rows with `scala-ee-jax-rs-time`.

## 3. Where the work stopped short of the item

Nothing of the seven. One point is left to the ORM, and one request of another member is met without a change here:

* **The ORM's provider** in `scala-ee-orm-rs` is the ORM's (UoW 5); this layer's stages wait for it. 12.7 names the
  two points its author has to know: `beforeWrite` may run twice for one request, and `afterCompletion` gets the
  exception that ended the request, not one a mapper answered.
* **A-SE3**, the security member's request that `SecurityContext` answers from it, is met without a change here: the
  member's `CallerPrincipal` implements both `UserPrincipal` traits, which `RestServlet` passes through, and
  `isUserInRole` answers its groups (17.4). That pass-through must stay as it is.

## 4. Decisions taken under the owner's delegation

| Id | Decision | Reason | Alternative not taken |
|---|---|---|---|
| D-11-1 | A filter that reads the body says so with an annotation on its class, `@ReadsEntity` | The deployment plans per method where the body is waited for, and the report shows it; a read on demand would have to block inside a filter, which Node.js's JavaScript backend cannot, and would change at run time what the report says | Read the body when a filter first touches the stream |
| D-11-2 | A filter that reads without the annotation fails with an exception that names it | Silence would hand it an empty or half-read stream; the failure is found by the first test of the filter | Read lazily as a fallback |
| D-11-3 | The unit of work's stages as one new provider trait, `RequestCompletion`, with two methods | Jakarta has no stage before the head is sent that sees the status, and none after a response without an entity; `WriterInterceptor` runs only for a body, `CompletionCallback` is per `AsyncResponse` and cannot replace the response. One trait keeps begin, commit and end of one unit in one provider, bound like a filter | Extend `WriterInterceptor` or `CompletionCallback`; a servlet filter, which UoW 4 rules out because it cannot see the status before the body |
| D-11-4 | `RequestCompletion` is synchronous | The ORM's provider needs no waiting form (UoW 5, point 5); a waiting counterpart can follow when one is needed, as for the other providers (8.2) | A `Future` form now |
| D-11-5 | `java.time` in a module of its own | On Scala.js the types come from `scala-java-time`, which the runtime should not bring to every application, as the JSON mapper keeps its time types apart | Built into the runtime |
| D-11-6 | A proxy on the `fetch` engine is a problem when the client is built | A setting that silently does nothing is the worse failure; a browser and Node.js have their own proxy settings | Ignore it on `fetch` |
| D-11-7 | `maxResponseBytes` is off by default | As Jakarta's client and RESTEasy's; a default would break a program that reads large documents today, which 1.0 allowed | A default of some megabytes |
| D-11-8 | `close()` closes only the engine the client made | An engine a program or a customizer gave may serve several clients; it is its owner's | Close every engine |
| D-11-9 | The test kit's CDI contexts through a `TurnScope` SPI of the in-memory floor, implemented by the CDI module | The runtime knows nothing of CDI (4.2); the floor offers a seam and the CDI module fills it, as Servlet's CDI module does for its container | A CDI dependency in the test kit |
| D-11-10 | `Link` in the API's `core` package, by RFC 8288 | Jakarta's place and name; the client and the server's `ResponseBuilder` share it | A client-only type |

## 5. The checks

On 2026-12-08 after the last change, on all cores (no load run held the lock), each program's log compared with its
golden files; HotSpot and the native image are Oracle GraalVM 25.0.4.1, Node.js v26.4.0.

| Check | Hosts | Result |
|---|---|---|
| `serverCheck` | HotSpot, native image, Node.js with JavaScript and WebAssembly | 69 scenarios, 3404 lines, identical on four hosts; `filters-body`, `completion`, `parameters-java` new; five golden files of 1.0 changed by design (2.1, 2.2, 2.5) |
| `clientCheck` | the same and headless Chromium | 26 scenarios, seven new, identical; `connect-timeout`, `streams` and `http-proxy` per platform |
| `servletCheck` | the same four | 7 scenarios identical, the 500 of a failing writer with the response filter's header (F-RS11-11); the replay of `server-tests` through the servlet, 69 scenarios, differs from the floor's in the 6 sections `replay.log` names, as before |
| `cdiCheck` | the same four | 8 scenarios, `cdi-test-kit` new, identical |
| `cdiValidateCheck` | HotSpot | `cdiValidate` of `cdi-broken` fails with the resource method's problem, as expected |
| `testkitCheck`, `mapperCheck`, `pilotCheck` | four hosts each | 3, 10 and 12 scenarios identical, unchanged |
| `apiCheck` (`SCALA_EE_API_BASELINE=1.0.0`) | MiMa and TASTy-MiMa | No problem against 1.0.0 in any module of 1.0, after F-RS11-10; the changes of `…internal` classes excluded as not API; `scala-ee-jax-rs-time` checked against itself, with no release to compare |

## 6. Findings

| Id | Finding | What was done |
|---|---|---|
| F-RS11-1 | Drafts up to 0.13 listed `Client.target(Link)` and `invocation(Link)` as kept (11.2) and `client.target(link)` as built (12.9); neither existed, and the API had no `Link` | Built (2.3); the rows corrected |
| F-RS11-2 | Section 14 promised a limit of this layer's own for the number of query and form parameters and the length of a path value; none was built | Not built: the floor's limits bound the request line, the headers and the body, which bound what the runtime parses; 14 says so |
| F-RS11-3 | 11.3 said a proxy converts a parameter by a `ParamConverter`'s `toString`; 1.0 converted only five types | Built (2.3, DR-42) |
| F-RS11-4 | The test kit's own example, `server.client.target(server.baseUri)`, did not compile: `Client` had no `target(URI)` | `Client.target(URI)` added (Jakarta has it); the scenario `cdi-test-kit` uses it |
| F-RS11-5 | The client's CDI module never closed its `Client` bean | Closed with the container (`destroyWith`) |
| F-RS11-6 | On `fetch` a connect time-out cannot be told from a slow server: Fetch has no stage for the connection | The time-out bounds the time until the response's headers there, and 11.4 says so |
| F-RS11-7 | A body the JDK's engine streams passes the limit after the call has completed | Its read fails with an `IOException` (`TooLarge`) instead of the call with a `ProcessingException`; DR-43 says so |
| F-RS11-8 | `beforeWrite` runs again for the response that its own exception produced | Kept, since the mapped answer is a new response that must pass the same stages; 12.7 and the API's doc say so |
| F-RS11-9 | An exception of a response filter that no mapper answers now passes the response filters once more; a filter that fails again is reported again and the 500 goes out bare (`async-filters`) | Kept: the rule of 7.6, one pass, no second mapping |
| F-RS11-10 | `apiCheck`'s TASTy-MiMa found the one break of 1.0's API the work had made: the public constant `RestApplication.ProviderTraits`, a `final val` whose literal type is its text, had `RequestCompletion` added | The constant is kept as 1.0 had it; the problem's message comes from a private value that adds the new trait |
| F-RS11-11 | Servlet's program has a response filter that sets `X-Content-Type-Options`; its 500 for a writer that fails before the commit now carries the header, since the unmapped exception passes the response filters (C144) | The golden files of `servletCheck` on four hosts take the header; as intended |

## 7. What is left

* The release of 1.1 is the owner's, with the family's next release.
* The ORM's `scala-ee-orm-rs` on these stages (12.7): built since by the ORM on `846fd5b` (its `docs/orm-rs/report.md`);
  its finding F-ORS-1 is section 9.
* The browser's own body types (`Blob`, `FormData`) and engines for Android and Scala Native (XR-UI3) wait for a user
  (11.4, 12.9).

## 8. Changes for draft 0.14

| Id | Section | Change |
|---|---|---|
| C142 | 7.1, 7.4, 8.5 | Request filters run before the body is read unless one carries `@ReadsEntity` (2.1; DR-40) |
| C143 | 7.1, 7.4, 12.7 | `RequestCompletion` with `beforeWrite` and `afterCompletion`; `ContainerRequestContext.resourceInfo` (2.2) |
| C144 | 7.1, 7.6 | An exception no mapper answers passes the response filters and `RequestCompletion` (2.2; DR-18) |
| C145 | 4.1, 7.2 | `java.util.Optional`, `List`, `Set` in rule 4; `java.time` through `scala-ee-jax-rs-time` (2.4) |
| C146 | 9.4, 10.4 | `@Context` on a provider's field or setter is a deployment problem (2.5; DR-41) |
| C147 | 11.2, 11.4, 14 | The client's connect time-out on both engines, proxy, response limit and `close` (2.3; DR-43; F-RS11-6, F-RS11-7) |
| C148 | 11.2, 12.9 | `Link`, `Response.links`, `ResponseBuilder.links`, `Client.target(Link)`, `invocation(Link)`, `target(URI)` (2.3; F-RS11-1, F-RS11-4) |
| C149 | 11.3 | A proxy's parameters through the client's converters, enums and Java's containers (2.3; DR-42; F-RS11-3) |
| C150 | 11.4 | Streamed bodies on the JDK's engine, `ClientEngine.streams` (2.3) |
| C151 | 12.3, 9.5 | The test kit with CDI's request context: `TurnScope`, `RestCdi.turns` (2.6) |
| C152 | Status, "Builds on", 1, 12.7, 12.9, 14, 17.1, 17.4, 18.2, App. A, App. C | The documents: the ORM exists and answered XR-RS6; 12.9's built rows; 14's limits; XR-RS4's meaning; the requests received; 1.1 in the roadmap (2.7; F-AS1, F-AS11, F-RS11-2) |

## 9. After the report: F-ORS-1

The ORM built `scala-ee-orm-rs` on these stages (its `docs/orm-rs/report.md`) and reported one finding here,
**F-ORS-1**: behind the REST servlet a request's properties were the runtime's own map, not the servlet request's
attributes. Jakarta REST says that in a Servlet container they are synchronized with the `ServletRequest`
(`ContainerRequestContext.getProperty`, and the same for the interceptors' contexts), and RESTEasy 7.0.5 does so
(`PreMatchContainerRequestContext.getProperty` asks `HttpServletInputMessage.getAttribute`, the servlet request's).
Without it the ORM's servlet filter and its REST provider could not find each other's unit of work.

* **The seam.** `ExchangeKey.Attributes` and the trait `RequestAttributes` (`get`, `set`, `remove`, `names`) in
  `runtime.spi`: where the floor gives them, the request's properties are a view of them (`FloorProperties`), asked
  once per request when a property is first used; otherwise the runtime keeps its map, as before. The in-memory floor
  gives none; a test may give one through its attributes.
* **The adapter.** `RestServlet`'s exchange gives `ServletAttributes` over the servlet request that reached the
  servlet: `property`, `setProperty`, `removeProperty` and `propertyNames` of `ContainerRequestContext` and of the
  reader and writer interceptors' contexts are `getAttribute`, `setAttribute`, `removeAttribute` and
  `attributeNames`. A servlet's request attribute listeners hear the REST filters' changes. `propertyNames` lists every
  attribute, the container's and other filters' too, as the specification says.
* **`null`.** Setting a property to `null` removes it, on every floor and on the client's interceptors, as the
  specification says; Servlet's `setAttribute` does the same. Before, the runtime's map kept a `null` value.
* **The check.** `servletCheck` has a scenario more, `servlet-properties`: a servlet filter on `/api/properties`
  sets `t.servlet` and `t.doomed` and notes after the chain the attributes it sees; the REST filter reads
  `t.servlet`, sets `t.rest`, removes `t.doomed`, sets `t.nulled` and sets it to `null`; the writer interceptor sets
  `t.interceptor` and lists the properties; a request attribute listener notes every change. The same lines on the
  four hosts. The replay of `server-tests` through the servlet is unchanged, `apiCheck` passes against 1.0.0, and the
  other checks run again as in section 5.

| Id | Section | Change |
|---|---|---|
| C153 | Status, 9.5, 12.2, 12.7, 17.4, App. C | A request's properties are the servlet request's attributes behind the REST servlet (`ExchangeKey.Attributes`, `RequestAttributes`); a property set to `null` is removed (F-ORS-1) |

## 10. After the report: the mapper's reader of its problems (XR-RS3)

The JSON mapper built two open points of XR-RS3 in its 1.1 (its `74dd034`, draft 0.26, published to the local Ivy
repository as 1.1.0-SNAPSHOT): `Problems.fromJson` and `Problem.fromJson`, the inverse of `Problems.toJson`, and the
refusal of a view whose root is neither the call's class nor a base class of it in the forms that take a `Type` (C45).
Its 16.5 was revised in its draft 0.25. So all of XR-RS3 that was asked is met; `Json.parse` from bytes was never a
request.

* **`master` on the mapper's 1.1.** `jsonV` is `1.1.0-SNAPSHOT` for `scala-ee-json`, `scala-ee-json-mapper` and
  `scala-ee-json-mapper-validation`; they need nothing else of 1.1 (Reflection 1.0.1, Property and Validation 1.0.0).
  So the mapper's 1.1.0 is released before this project's 1.1.0 (`docs/release.md` 3).
* **`MappedProblems`** reads the form through the mapper's reader and keeps what HTTP wraps around it: RFC 9457's
  `errors`, a bare array, a failed call's response. Its own parser of 1.0 is gone. Two readings change with it, both
  the mapper's: an element without `code` and without `constraint` is no problem, where 1.0 read it with the code
  `invalid`; and a whole number beyond a `Long` is a `BigInt`, an array or an object in the parameters its tree,
  where 1.0 had a `BigDecimal` and the text.
* **The view at deployment.** The module's own check of a `@UseView`'s root against the method's entity types (C45,
  RS0's experiment 7) stays: it fails at deployment, the mapper's at the first call.
* **The checks.** All of them again on the mapper's 1.1, all passing, `apiCheck` against 1.0.0 too. Three lines of the
  golden files changed, the same on the four hosts: the problem documents of `rs5-create`, `pilot-posts` and
  `pilot-post` carry the parameters that the mapper's 1.1 gives every problem (its A-J5: `expected`, `found`,
  `value`; `position`), where 1.0 wrote `{}`. What `MappedProblems` reads back from them is unchanged.

| Id | Section | Change |
|---|---|---|
| C154 | Status, "Builds on", 1, 12.4, 17.4, App. C | `master` on the JSON mapper's 1.1; `MappedProblems` through `Problems.fromJson` and `Problem.fromJson`; XR-RS3's open points met |

## 11. After the report: the access control's turn before a call (Property's XR-PP-C2)

Scala EE Property's CDI module for the policy (its A-P3) asked through the project's coordinator for a turn of the
mapper's access control before each call, so that the Property Policy's bridge loads the facts a call needs without an
application's `CallPreparation`, and for an asynchronous variant that this module awaits on Node.js, where the
policy's loaders answer through a `Future`. This project proposed the glue's side, `JsonMapper.prepareAsync(root,
tpe, view, call)` with a cheap flag, and the mapper built it as proposed (its `17b2fe1`, draft 0.30, published to the
local Ivy repository as 1.1.0-SNAPSHOT): `AccessControl.prepare`, `prepareAsync` and `preparesAsync`, `CallKind`
`Write`, `Merge` and `Create`, the synchronous turn called by the mapper itself, never for `permitAll`.

* **Where the module awaits** (`JsonMapperFeature`): before the writer, in a response filter that runs last among
  the response filters, with the value written (a collection too), its type as the writer gets it (the type given,
  else the value's class) and the view of its annotations, `Write`; before a merge into a loaded object, in the
  binders of `PreparedChange[T]` and of a body applied to its stored object (A-RS11), after the loader and the
  checks, with the target, the type and the view the merge gets, `Merge`. Each asks `preparesAsync` within the
  request, since a request-scoped access control is behind CDI's proxy. The call's own turn then finds nothing left to
  load.
* **No turn for a body read new.** A creation without a root loads nothing with the policy (the mapper's answer to
  question (a)), so the reader and `prepareNew` have none here.
* **A binder that cannot wait.** A turn already done goes on at once, its failure thrown: the bridge's flag is always
  set, and with synchronous loaders, as on the JVM, its future is completed when it is returned. One that waits is
  refused with an `IllegalStateException` that says what selects the binder that waits: a loader or a check that waits.
  Choosing the binder at deployment by the flag is not possible, since the flag may only be asked within a request.
* **A failed turn** is the access control's own exception, unwrapped, never a `JsonMappingException` (the mapper's
  answer to question (b)), so it is not a 400; unmapped, it is 500.
* **The run** (`mapper-tests`, `access-turn`, the same log on four hosts): an access control that permits everything
  and logs its turns, its asynchronous one held until the program releases it. A read and a list wait for the write's
  turn, then the mapper's own turn follows; a save through the binder that waits awaits the merge's turn and then the
  write's; the same save through the binder that cannot wait goes on where the turn is done and is refused where it
  waits (500, the message reported); a failed turn is 500.
* **The checks.** All nine, green; `apiCheck` against 1.0.0 passes (nothing public changed).

| Id | Section | Change |
|---|---|---|
| C162 | Status, 12.4, 12.6, 17.4, App. C | The mapper's access control's turn before a call awaited where it may wait, before the writer and before a merge into a loaded object (Property's XR-PP-C2) |

## 12. After the report: a final `/` of a client's path (F-C4-16)

The stack's port (its C4.7.6) found, through the project's coordinator on 2026-12-09, that a proxy over a
`@RestClient` trait, and a trait's deferred calls, dropped a final `/` of the method's path: `UriTemplate.join` and
`expand` built `"/" + segments.filter(_.nonEmpty).mkString("/")`, so `@Path("{username}/cloudcasts/")` went as
`/jaycan/cloudcasts`. RESTEasy sent it as declared, and Mixcloud needs the `/` (the stack's `MixcloudClientSpec`
expects `/jaycan/cloudcasts/?`); `WebTarget.path` kept it, which the stack used until the fix. Not blocking.

* **The fix** (`common`'s `UriTemplate`, which only the client uses): `join` joins a trait's path and a method's as
  Jakarta's `UriBuilder.path` does, and as this project's own `UriBuilder` and `WebTarget.path` do: one `/` between
  them, empty segments left out as before, and a final `/` kept, the method's, or the trait's where the method names
  no path. `expand` keeps it after the variables are replaced, and matrix parameters follow it. A method's
  `@Path("/")` now sends the trait's path with a final `/`, as RESTEasy and Jersey join it; no trait of this
  project's tests or of the pilot has one.
* **The server is unchanged.** Its templates are its own (`Matching`): a final `/` of a template is dropped and one
  of a request goes into the final group (3.7.3, `server-tests`), so a trait shared by a resource class and a client
  reaches its method with or without it.
* **The run** (`client-tests`, `trailing-slash`, the same log on five hosts, a browser's included): the plans show the
  templates; the test server answers with the path it got: `{user}/casts/` as `/service/paths/jaycan/casts/`,
  `{user}/casts` without the `/`, a method's `/` and no method path, `//{user}//casts//` with its empty segments
  left out, a matrix parameter after the `/` and a query, a trait's own final `/` and a path below it, the same trait
  through `calls`, and `WebTarget.path`, unchanged.
* **The checks.** All nine, green; `apiCheck` against 1.0.0 passes.

| Id | Section | Change |
|---|---|---|
| C164 | Status, 11.3, App. C | A client sends a final `/` of a trait's path as declared, as Jakarta's `UriBuilder.path` joins a class's path and a method's (F-C4-16) |

## 13. After the report: the family's security review (RS-1 to RS-4)

The review of the family on 2026-12-12 found four points here, three of them medium, none in the matching, the
locations or the errors. The owner's word of the same day was to fix all ("Bitte alles beheben"). The same fixes go to
the branch `1.0.x`, for 1.0.1.

* **RS-1, memory for a body that never comes** (`RestServlet.readAll`): an array of the declared `Content-Length`, up
  to the entity limit of 10 MiB, was allocated before a byte had arrived, so a client's empty promise cost the server
  10 MiB for as long as the connection waited. The array starts at 16 KiB at most and doubles as the body arrives, up
  to the declared length; a body of 16 KiB or less is read as before, into an array of its length.
* **RS-4, the number of a form's fields**: a form of 1 MiB whose 32,768 names share one hash code took seconds, as each
  name is a key of a map. A form may have 1,000 fields, the default of the servlet container's `maxParameters`; one
  with more is answered 400 before its names become keys. `RestApplication.MaxFormFields`
  (`com.anjunar.scalaee.rs.form.maxFields`) sets another number. The query and matrix parameters need no limit of their
  own: the request line has 8 KiB. With it, a `BigInt` or `BigDecimal` of a parameter or a `text/plain` entity is read
  from 4,096 characters at most and with an exponent that stands for 1,000 zeros at most, as the JSON mapper reads them
  (`NumberText`): the conversion of n digits costs n² steps, and `1e300000000` is written out by the next rounding.
* **RS-2, a prepared change from a body that is not called JSON** (`JsonMapperFeature`): a body for `PreparedChange[T]`
  or an entity parameter through the mapper is refused with 415 unless its `Content-Type` is a JSON type, also where
  the method has no `@Consumes`. Another site's page can send `text/plain` with the user's cookies and without a
  preflight, and no `Content-Type` at all; JSON it cannot. A reader already refused both.
* **RS-3, headers that follow a redirect**: every engine drops `Authorization` on the way to another origin and keeps
  every other header (F-RS0-11), so a token in a header of the application's own reaches whatever the server redirects
  to. `ClientBuilder.followRedirects(false)` gives the redirect as the response on the JDK's engine and on Node.js; a
  browser does not show it to the program, so there the call fails. The default stays, as a browser's `fetch` has it.
* **The run**: `server-tests` with `limits`, `mapper-tests` with `not-json` and `client-tests` with `no-redirects`; the
  nine checks are green, and `apiCheck` against 1.0.0 passes.

| Id | Section | Change |
|---|---|---|
| C165 | 7.3, 14 | The servlet's adapter allocates for a body as it arrives (RS-1) |
| C166 | 7.2, 7.3, 14 | A form has 1,000 fields at most, `MaxFormFields`; large numbers are bounded (RS-4; DR-48) |
| C167 | 12.4, 14 | The mapper's binders answer 415 for a body that is not called JSON (RS-2; DR-49) |
| C168 | 11.4, 11.5, 14 | `ClientBuilder.followRedirects` (RS-3; DR-50) |
