# Scala EE JAX-RS — RS0, first part: the client

Report of the proof of concept of `docs/ARCHITECTURE.md` 18.1, the part the owner put first (Q-RS4, 2026-12-06: "Bitte in der implementierung mit JaxRS Client anfangen, den brauchen wir zuerst"; 2026-12-07: the JAX-RS proxy client for scala-ee-ui has priority, the server waits). It covers the survey's client chapters (`docs/MATERIAL.md`) and experiments 1, 2 and 8. The code is throwaway, in `rs0/`; nothing is published, nothing is committed.

Date 2026-12-07. Tools: Scala 3.9.0, sbt 2.1.2, Oracle GraalVM 25.0.4.1 (HotSpot and native image), Scala.js 1.23 (JavaScript and WebAssembly with JSPI), Node.js 26.4.0, Chromium headless through Playwright 1.63.0 (scalajs-ui's installation). Scala EE Reflection 1.0.0 and Property 1.0.0-SNAPSHOT from the local Ivy repository; the JSON layer and the mapper compiled from `scala-ee-json-mapper`'s sources, read only, because the mapper is not in the local Ivy repository.

## 1. Result

| Experiment | Hosts | Result |
|---|---|---|
| 1 and 2: the model, matching, parameters, filters, exception mappers, JSON; the annotation model | HotSpot, native image, Node.js JavaScript, Node.js WebAssembly | PASS: 15 scenarios, 220 lines, identical but for one scenario of regular expressions, which differs on the JavaScript backend by design (2.4) |
| 8: the client, fluent and through proxies, against a small server | HotSpot, native image, Node.js JavaScript, Node.js WebAssembly, Chromium headless | PASS: 18 scenarios; 12 identical on all five hosts, 6 per platform, each difference one of 11.5's rules, measured (3) |

Evidence: `docs/rs0/evidence/exp1/`, `docs/rs0/evidence/exp8/` (each host's log, the summaries, the native image builds), `docs/rs0/evidence/exp2-view-argument-R102.txt`. Golden logs: `rs0/exp1/golden/`, `rs0/exp8/golden/`. Re-run: `sbt exp1Check`, `sbt exp8Check`, `sbt sizeReport` in `rs0/`.

No kill criterion is met. Nothing is asked of Reflection that blocks the client; two requests are proposed (5).

## 2. Experiments 1 and 2

### 2.1 What ran

One program on the in-memory seam: two resource classes, a trait with annotated methods and its implementation, three filters (one bound by name), three exception mappers, a bean parameter class, an application's own HTTP method (`@PURGE` through `@HttpMethod`) and an application's own policy annotation (`@EditorsOnly` through `@Requires("editor")`). The model is built from `Reflection.registry` alone: `annotatedWith[Path]`, `annotatedWith[Provider]`, `typeArgumentsOf`, meta-annotations, `primaryConstructor.newInstance`, `Method.invoke`.

### 2.2 Findings

| | Finding | Consequence for draft 0.3 |
|---|---|---|
| F-RS0-1 | A `val` of an object as the argument of an annotation whose class is `@reflect` is an **error** (R102): `@UseView(BlogViews.summary)` as 12.4 writes it does not build. On a class without `@reflect` it is a warning and the annotation has no instance (`Unevaluated`). A stable object is in the supported subset: `@UseView(BlogSummary)`, where `object BlogSummary extends ViewSource { val view = View[BlogPost](_.id, _.title) }`, gives the typed instance with the application's own object | 12.4: `@UseView` takes an object that holds the view, not the view. Or RR-RS1 (5) |
| F-RS0-2 | The specification's annotation inheritance (Spec 3.6) does not need `Method.overridden`: for a class that implements an undescribed trait, `overridden` is empty, but `annotations` already holds the trait's annotations, each marked `isInherited`, method and parameters alike. The rule becomes: a method with an annotation of this API of its own, or on one of its parameters, is read from `declaredAnnotations`; otherwise from `annotations` | A-RS2 verified, with the other API than assumed; 5.3 and 12.1 say which |
| F-RS0-3 | An exception mapper for a class no module describes (`IllegalArgumentException`) has no descriptor by its type argument nor by `toResponse`'s parameter; `typeArgumentsOf` still gives the `Type`. RS0 took the class from a `ClassTag` the mapper trait asks for (`trait ExceptionMapper[E <: Throwable](using ClassTag[E])`), which the compiler fills where a class extends it | 7.6 and 10.6: the mapper's class from a `ClassTag`; ordering by `Class.isAssignableFrom` |
| F-RS0-4 | `\p{L}`, `\p{Lu}` and lookbehind in a template's regular expression throw `PatternSyntaxException` on Scala.js's JavaScript backend with its default output (ES2015); on WebAssembly, HotSpot and the native image they work. Everything else of `java.net.URI`, `UUID` and `java.util.regex` the scenarios use behaves the same on all four | A-RS5 verified with that limit: the family's Scala.js builds set ES2018 (or later) where templates use such classes; 6 notes it |
| F-RS0-5 | Bean parameter classes, entity classes, mapper type arguments are described under `reflectionScope := Annotated` without configuration, because a described class's signatures reach them. A class used only in a method body is not; neither is a trait whose only annotations are on its methods (`Greeting`) | A-RS3 verified |
| F-RS0-6 | `registry.metaAnnotatedWith[HttpMethod]` finds the application's `@PURGE`; `memberMetaAnnotatedWith[HttpMethod]` finds the resource classes; the HTTP method of `@GET` comes from the instance of its meta-annotation. Name binding through `metaAnnotatedWith[NameBinding]` | A-RS1 verified for 12.1's list |

## 3. Experiment 8: the client

### 3.1 What ran

`rs0/core` holds the client: `ClientBuilder`, `Client`, `WebTarget` (immutable), `InvocationBuilder` with `rx()` giving `Future`s and the synchronous invoker, request and response filters with their waiting counterparts, writer interceptors with theirs, body readers and writers, `Cancellation`, read timeouts, the status as `WebApplicationException` and its subclasses with the entity buffered, and the engine seam of 11.4. `JdkEngine` on `HttpClient.sendAsync` (scalajvm), `FetchEngine` on the global `fetch` with `AbortController` (scalajs). Proxies over `@RestClient` traits through `registry.proxies.proxyability` and `newTargetless`, one plan per method, made when the proxy is created, all problems together. `rs0/client-mapper` holds the mapper's feature (reader, writer, `mergeInto`). The server is `exp8/server.mjs` (Node.js, two origins and a TLS port); the browser run is `exp8/browser-run.mjs`.

### 3.2 The same on all five hosts

The fluent API; objects through the mapper with `permitAll`; `mergeInto` (the call completes with the object it was given) and `readEntity[Json]` then `mapper.merge`; a status as its exception with the problem document read twice; a status without a class of its own as its family's (418, 599); `Future[Response]` completing on a 404; cancellation while the server works and before the call; read timeouts of a call and of a client; a refused port; the waiting request filter between two that do not, including an abort and a failed token; a chain whose waiting interceptor comes first; the proxies, their plans and the encoded values; every problem of 11.3 that does not depend on the platform.

Measured on all five: a cross-origin redirect drops `Authorization` and keeps other headers, on the JDK's client as on `fetch` (M13 confirmed). The waiting request filter: when the token arrives later, the call returns to the caller before the filter after it runs; when the token is there already, everything runs in the caller's turn (8.2's rule, A-RS4 verified for filters).

### 3.3 Per platform (11.5, measured)

| | HotSpot, native image | Node.js (JavaScript, WebAssembly) | Chromium |
|---|---|---|---|
| A request filter sets `Cookie` | Sent | Sent | The client refuses it (`ProcessingException`); `fetch` would drop it without a word |
| Forbidden request headers, the engine alone | `Host` and `Connection` refused by the JDK; `Proxy-*` dropped; the rest sent | All sent but `Host` (replaced) and `Keep-Alive` (the call fails) | 13 of 15 forbidden names dropped without a word, `User-Agent`, `Referer`, `Accept-Encoding`, `Connection`, `Host` replaced |
| A response's `Set-Cookie` | Visible | Visible | Not visible; the next same-origin call carries the cookie; `credentials("omit")` suppresses it |
| Another origin that allows CORS | All headers visible | All visible | Only exposed headers visible |
| Another origin that does not | Answers | Answers | `ProcessingException` |
| Synchronous invoker, result not a `Future` | Works | JavaScript: `IllegalStateException` naming `rx()`, and the proxy is refused at creation. WebAssembly with JSPI: works | As JavaScript |
| A synchronous writer interceptor before a waiting one | Works | JavaScript: the client is refused when built. WebAssembly: works | As JavaScript |
| TLS with a certificate of one's own | `JdkEngine` with an `SSLContext`: works, in the native image too, with no option and no metadata file (A-RS12 verified); the default engine refuses the unknown certificate | The host's | The host's |

### 3.4 Findings

| | Finding | Consequence |
|---|---|---|
| F-RS0-7 | Reflection writes a proxy shape for a trait carrying `@RestClient` (`@reflect @proxied`); the handler sees `member.id`, and the descriptor's methods give `Future[Seq[BlogPost]]` with its argument. Same on all five hosts. The entity class that only the trait reaches is described | A-RS13 verified |
| F-RS0-8 | The chain rule of 8.2 narrows: a synchronous interceptor *after* the last waiting one needs nothing; one *before* it has to wait inside its `proceed()`, which works where the platform blocks and is refused when the client is built where it does not | 8.2 rewritten with that rule; A-RS4 verified |
| F-RS0-9 | Node.js's `fetch` sends `Cookie`, `Origin`, `Referer`, `Sec-*`, `Proxy-*`, but replaces `Host` and fails on `Keep-Alive` | 11.5's row: "on Node.js `fetch` sends them" holds for the ones a server-side render needs (`Cookie`) |
| F-RS0-10 | Reflection's TASTy inspector cannot read a file that calls `js.Promise#then` with its static type (error R111, not a stale file). Calling it through `js.Dynamic` works | RR-RS2 (5); the engine calls `fetch` dynamically anyway |
| F-RS0-11 | The JDK's client follows a redirect to another origin and drops `Authorization` itself, as Fetch does | 11.5: no rule of the client's own is needed |

## 4. Budgets

### B-RS8: the client in a browser program

Five programs, each a step more (`rs0/size/`), linked with `fullLinkJS` and gzipped (`sbt sizeReport`). Two settings, because the build's `fullLinkJS` did not take the minifier the way scalajs-ui's build gets it, and Closure, which shrinks most, has been deprecated and off by default since Scala.js 1.21: the figures bound what a production bundle costs from both sides.

| Program | Closure, gzip | Unminified, gzip | Step (Closure / unminified) |
|---|---|---|---|
| Baseline: a line and a `Future`, with Reflection's plugin | 74.9 KiB | 128.9 KiB | |
| The fluent API with the JSON tree | 106.1 KiB | 185.0 KiB | +31.3 / +56.1 KiB |
| + the mapper with `permitAll`, one entity | 223.1 KiB | 383.3 KiB | +117.0 / +198.3 KiB |
| + one `@RestClient` trait with one method | 240.6 KiB | 402.8 KiB | +17.4 / +19.5 KiB |
| + a second method | 240.5 KiB | 403.1 KiB | ±0 / +0.3 KiB |

Readings. The client itself, with the JSON tree, is about 31 KiB gzip; proxies add about 17 KiB once, a further method nearly nothing, so the frontend's 25 services cost little beyond the first. The mapper is the largest step and is the mapper's own budget (JM B-J4), and the baseline is mostly Reflection's runtime, which every program with the plugin links (JM's F-J5-1). Against scalajs-ui's ceiling (Q-U11), which it sets after its U0, the client's own share is small; A-RS14 waits for that number. Why `withMinify(true)` changed nothing in this build is left for CL1, whose build takes scalajs-ui's linker settings.

Evidence: `docs/rs0/evidence/B-RS8-size-closure.txt`, `B-RS8-size-unminified.txt`.

### B-RS9: the client's own time per call

An engine that answers at once with a completed future (`rs0/bench/`), so what is measured is the plan, the filters, the conversions and the reader. Median of 15 rounds after 20 to warm up, in µs per call.

| Call | HotSpot | Node.js, JavaScript | Node.js, WebAssembly |
|---|---|---|---|
| Proxy, `Future[Response]`, no entity read | 0.83 | 2.24 | 2.20 |
| Proxy, `Future[BlogPost]`, the mapper reads the entity | 1.29 | 6.43 | 8.02 |
| The same with one request filter | 1.10 | 6.38 | 7.68 |
| Proxy, `Future[Seq[String]]`, two query parameters | 0.96 | 6.01 | 7.31 |
| Fluent, `rx().get[Response]` | 0.17 | 0.53 | 0.46 |
| Creating a proxy (plans of three methods) | 17.9 | 28.1 | 33.8 |

Readings. A call costs the client a few microseconds on every platform, against milliseconds for any round trip: 15's statement that its own time does not count holds. Reading the entity is the larger part in Scala.js. A proxy is made once; 18 to 34 µs for three plans.

Evidence: `docs/rs0/evidence/B-RS9-bench-jvm.txt`, `B-RS9-bench-node.txt`.

## 5. Requests to Reflection (proposed)

* **RR-RS1** (from F-RS0-1): a `val` of a stable object, whose type is a final class, as an annotation argument of a `@reflect` annotation class. Not needed: the object form works.
* **RR-RS2** (from F-RS0-10): the TASTy inspector fails on a call of `js.Promise#then` in a Scala.js module. A workaround exists.

## 6. Assumptions

| Id | Status |
|---|---|
| A-RS1 | Verified (2.2, F-RS0-6) |
| A-RS2 | Verified, through `annotations`, not `overridden` (F-RS0-2) |
| A-RS3 | Verified (F-RS0-5) |
| A-RS4 | Verified for client filters and writer chains, with the narrower rule of F-RS0-8; the server's chains are experiment 4, in RS0's second part |
| A-RS5 | Verified with the ES2015 limit (F-RS0-4) |
| A-RS11 | Verified: 11.5's rules measured (3.3); the browser run fits the build as one more host of the conformance task |
| A-RS12 | Verified: TLS in the native image with no option |
| A-RS13 | Verified (F-RS0-7) |
| A-RS14 | Open: the client's share is measured (4); scalajs-ui's ceiling is not set yet (its Q-U11, after U0) |

## 7. Next: the proxy client for scala-ee-ui

The owner's priority of 2026-12-07: the proxy client first, the server waits. RS0's client becomes CL1 and CL2 of 18.2 in the project's own modules: `scala-ee-jax-rs-api` (the annotations and the client's package), `scala-ee-jax-rs-common` (templates, conversions, the model's reading of Reflection), `scala-ee-jax-rs-client` (the fluent API, proxies, filters and interceptors with their waiting counterparts, cancellation, timeouts, both engines), `scala-ee-jax-rs-json` and the client's half of `scala-ee-jax-rs-json-mapper` (`JsonMapperFeature`, `mergeInto`). What RS0 already settles: the plans and their problems (3.4), the chain rule (F-RS0-8), the forbidden names (3.3), `@UseView` with an object (F-RS0-1). What CL1 needs first: the JSON layer and the mapper as artifacts in the local Ivy repository (RS0 compiled them from their sources), which is the owner's call.
