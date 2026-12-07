# RS4: where it stood (superseded)

> Superseded by `docs/rs4/report.md`: RS4 is built. This note is kept as the record of the handover in the middle of the
> phase; its findings are the report's F-RS4-1 to F-RS4-5 and F-RS4-11.

2026-12-07. RS4 was interrupted after the survey, for a change of hands. This note says what is built, what is designed
and not yet written, and what the survey found. The report (`docs/rs4/report.md`) and architecture draft 0.8 follow
when the phase is done.

## Scope (docs/ARCHITECTURE.md 18.2)

* **Scope:** `scala-ee-jax-rs-servlet` with `SeBootstrap`; `scala-ee-jax-rs-cdi`; the test kit, with the client's
  in-memory engine.
* **Needs:** RS3; Servlet S4 for the adapter and S5 for the CDI module; CDI 1.0.
* **Acceptance:** the conformance programs through the servlet on both engines; a native image with CDI and no metadata;
  a wrong resource method failing `cdiValidate`; B-RS1, B-RS2, B-RS7.
* From RS3 (`docs/rs3/report.md` 6): the adapter's `block`, `schedule`, `open`, `abort` and `stream` on both of
  Servlet's engines, with `block` letting the exchange's queued tasks run (F-RS3-2); CDI's contexts around each of a
  request's turns, verified by the interleaving test with CDI (18.3); `ConnectionCallback` if the adapter can see a
  client leave.

## Built

The runtime's hook for CDI's module, in the server module:

* `InstanceFactory.entered(context: RequestContextTypes)`: called once per request, in its first turn, before the
  stages (`Call.start()`); the default does nothing. CDI's module will put the request's context types into a
  request-scoped bean there, from which its synthetic `UriInfo`, `HttpHeaders`, `Request`, `SecurityContext` and
  `ResourceInfo` beans are produced (12.3).
* `RequestContextTypes` (`runtime.spi`): the request's own views of those five, valid in every turn of the request. The
  `Call` implements it; `resourceInfo` throws before the request is matched.
* `RestApplication.blocking`: whether the deployment was told the platform may block, which a floor gives its requests
  as `canBlock`.

Compiled on the JVM and on Scala.js (`server`, `serverJS`, `serverTests`, `serverTestsJS`). `serverCheck` and
`clientCheck` have **not** been run again since; run them first.

## Designed, not written: the servlet adapter

Module `servlet`, artifact `scala-ee-jax-rs-servlet`, package `com.anjunar.scalaee.rs.servlet`; `dependsOn(server)` and
`"com.anjunar" %% "scala-ee-servlet" % "1.0.0-SNAPSHOT"` (Servlet S6 from the local Ivy repository, which brings the
servlet API and the HTTP core); Reflection's plugin with the `Annotated` scope; JVM and Scala.js rows. RS0's prototype is
`rs0/exp6/src/main/scala/com/anjunar/scalaee/rs/rs0/exp6/RestServlet.scala`.

`RestServlet(application, options)` extends `HttpServlet` and overrides `service(HttpServletRequest,
HttpServletResponse)`; its `RestExchange`:

* **Request.** `rawPath`: the request URI without the context path and the mapping's literal prefix (RS0's `relative`);
  a prefix written with escapes gets 404 with `content-length: 0` (C62). `rawQuery`: `queryString`. `baseUri`: the
  request URL without the request URI, then the prefix and `/`. `headers`: names in lower case, built once and only when
  asked, without `equalsIgnoreCase` (C70). `canBlock`: `application.blocking`.
* **Body.** `present`: a `Content-Length` above 0 or a `Transfer-Encoding`. `bytes`: one loop over `inputStream` into an
  array of the declared length (a growing buffer when chunked), up to `options.maxBodySize` (default 10 MiB, as
  Servlet's `maxEntitySize`); beyond it a failed future with `WebApplicationException(413)`; Servlet's own
  `HttpStatusException` (its `RequestTooBigException` is one) becomes a `WebApplicationException` of its status.
  `stream`: `inputStream`.
* **Response.** `send`: the status; `content-type` through `contentType_=`, `content-length` through `contentLength_=`,
  the rest with `addHeader` (the runtime's names are lower case); then the body, after which Servlet ends the exchange
  because the declared length is reached. `open`: status and headers, then `flushBuffer()` to commit; the stream's
  `close` ends the response. A `HEAD` gets no body from the runtime and both engines drop one anyway (C65).
* **`abort`.** In the servlet's first turn: kept, and thrown from `service` after `handle` returns; Servlet's
  `ErrorPages.complete` then calls `exchange.fail`, which closes the connection. In a later turn it can only be thrown
  from that turn, and Servlet's `RequestLife.fail` reports it and ends the response *normally* (a chunked body gets its
  last chunk): see finding 2.
* **Turns.** A queue of the adapter's own per exchange (F-RS3-2; XR-RS1's fourth point). `execute` queues the task.
  While a turn of the request runs (the servlet's first turn, or a drain turn), that turn drains the queue before it
  ends; otherwise one drain turn is asked for with `AsyncContext.start`. At the end of `service`: drain; if the
  response is not finished, `startAsync()` with `timeout = 0` (an option; the runtime owns `AsyncResponse`'s timeouts,
  where Servlet's default of 30 s would answer 500), and a drain turn if tasks arrived meanwhile. A drain turn calls
  `complete()` once the response is finished. Tasks after the end are dropped: Servlet runs no turn once the exchange
  is complete. Decide the publication under one lock, so that a task that arrives between the last drain and
  `startAsync` is not lost.
* **`block`.** JVM: the exchange's monitor, `wait` and `notifyAll`; while the future is not complete, run a queued task
  or wait; the future's `onComplete` (parasitic) and `execute` during a turn wake it. On JDK 24 and later `synchronized`
  does not pin a virtual thread (JEP 491). Scala.js: only on WebAssembly with JSPI and `ServerOptions.DirectStyle`, the
  same loop with `js.await` of a promise inside `Suspension.run` (so that CDI's interceptor unbinds the request's
  contexts), behind `LinkingInfo.linkTimeIf(LinkingInfo.isWebAssembly)` with `scala.scalajs.js.wasm.JSPI.allowOrphanJSAwait`,
  as Servlet's `DirectStyle` does; Node's engine runs every turn queued through `execute` inside `DirectStyle.turn`.
* **`schedule`.** A servlet cannot reach Servlet's scheduler (finding 3): timers of the adapter's own (JVM: a daemon
  `ScheduledThreadPoolExecutor` with `removeOnCancelPolicy`; Scala.js: `setTimeout`), replaceable through the options,
  with a helper over Servlet's `http.spi.Scheduler` so that the servlet test kit's `ManualScheduler` can drive them. A
  timer's task goes through `execute`.
* **`attribute`.** `ExchangeKey.Security`: the API's `SecurityContext` from the servlet request (its principal
  converted, `isSecure`, `authType`; no roles, finding 5). Two keys of the adapter's own give the servlet request and
  response.
* **`report`.** To a function of the options, a line on standard error by default: Servlet has no `ServletContext.log`.

**Registration** is explicit: `RestServlet.info(application, options)` (mapping `applicationPath + "/*"`, asynchronous)
and `RestServlet.initializer(application, options)`, as RS0 registered (C21). A discovered `@HandlesTypes` initializer is
left out, a change of 9.5's first bullet to record: it would build an application of its own without CDI's instances,
and where CDI's module registers too, the order of the initializers would decide which one serves.

**`SeBootstrap.start(application, configuration): Future[Instance]`**: a container, a deployment with the one servlet,
an `HttpServer` listener (port 0 for a free one); it returns when the server listens, and the instance gives the port,
the base URI and `stop()`. On Scala.js an application deployed with `blocking(true)` runs with
`ServerOptions.DirectStyle` on WebAssembly and is refused on JavaScript.

## Designed, not written: the rest of RS4

* **CDI module** `scala-ee-jax-rs-cdi`, on RS0's `rs0/exp3` (its `Module.scala`): an extension with the stereotypes
  `@Path` (dependent) and `@Provider` (singleton) and `addAnnotatedType` for concrete classes; the invokers in
  `ProcessManagedBean`; synthetic beans: a request-scoped slot that `InstanceFactory.entered` fills, the request-scoped
  context types produced from it, and singletons for `ResourceModel`, `Configuration`, `Providers` and the
  `RestApplication`. The deployment runs in `AfterDeploymentValidation`, because it needs provider instances (readers,
  converters, binders), which CDI gives from then on; its problems become deployment problems there, which still fail
  `cdiValidate`. The instance factory: `getReference` for providers, dependent resource instances released through
  their creational context, CDI's invoker as the caller, `makesResources = true`. The proxy shapes of the request-scoped
  traits are registered by the module's build. Registration: `RestCdi(container).install(info)` beside
  `ServletCdi(container).install(info)` (finding 1).
* **Test kit** `scala-ee-jax-rs-testkit`: a facade over the in-memory floor and a client `ClientEngine` that sends to an
  in-memory floor in the same process; a small program on the four hosts.
* **Conformance through the servlet** (`servletCheck`): a server program that deploys each of server-tests' scenarios
  behind a root handler that switches between them (a control request applies the scenario's static resets), plus the
  floor's own scenarios (asynchronous results in real time and their timeouts, streaming, `abort`, an upload read as a
  stream, 413, prefix escapes, the encoded slash, `HEAD`); server-tests records its requests and expected lines; a
  Node.js probe replays them over sockets, as `rs0/exp6/probe.mjs` does. Hosts: HotSpot and a native image on the JVM
  engine, Node.js with JavaScript, Node.js with WebAssembly and `DirectStyle`. `Conformance.runCommands` is in
  `rs0/project/Conformance.scala` and not yet in this build's copy.
* **CDI conformance**: a program with `cdiApplication` through Servlet's test kit and `ServletCdi`, on four targets with a
  native image without metadata (lifecycle, interceptors through the invoker, context beans in a singleton provider, two
  requests with waiting stages interleaved under CDI's contexts with `runOne(owner)`); a broken project with a wrong
  `@PathParam`, whose `cdiValidate` must fail.
* **B-RS1, B-RS2, B-RS7**: `rs0/exp6-bench`'s load generator against the real adapter (the `String` form and the entity
  through the mapper), the bare servlet and RESTEasy (`rs0/exp6-resteasy`).

## What the survey found, for the report

1. **Servlet's S5 did not build `Startup`, `Shutdown`, `DeploymentCustomizer` and `HttpServerCustomizer`** (its own S5
   report), though 12.2's table says "S5, built". With CDI, registration is explicit until it does: a new point of
   XR-RS1, and 12.2's row to correct.
2. **A failure in a later turn after the commit ends the response normally** (`RequestLife.fail`, then `completeNow()`),
   where the first turn's failure closes the connection. A REST layer needs the client to see the response
   incomplete: a new point of XR-RS1.
3. **A servlet cannot reach the exchange's scheduler or clock**: the adapter has its own timers, which the servlet test
   kit's manual clock does not drive unless a test passes them in.
4. **Servlet writes `Content-Type` again**, as `type;charset=x`: the servlet's golden files differ from the in-memory
   floor's there.
5. **Servlet 1.0 has no roles and no user principal** (`userPrincipal` is always `None`): the floor's
   `SecurityContext` answers no user and no role, `isSecure` and the authentication scheme from the request.
6. **No sign of a client that leaves** reaches a servlet as far as the survey saw (the core's exchange-complete
   listeners are not exposed): `ConnectionCallback` waits for Servlet. To verify before the report.

## Notes for whoever continues

* sbt runs offline: `$env:COURSIER_MODE="offline"`, `sbt -batch "<cmd1>; <cmd2>"`, then `sbt -batch shutdown`; shut sbt
  down before linking to JavaScript or WebAssembly after a new trait implementor (Scala.js 1.23's incremental linker
  keeps stale output, F-RS3-7).
* `serverCheck` and `clientCheck` compare with `server-tests/golden/` and `client-tests/golden/`;
  `SCALA_EE_SKIP_NATIVE_IMAGE=1` skips the image, `SCALA_EE_UPDATE_GOLDEN=1` writes missing golden files.
* The sibling repositories (CDI, Servlet, Reflection, the mapper) are read only from here; what this phase needs of
  them goes to XR-RS1 and XR-RS2.
