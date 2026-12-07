# Scala EE JAX-RS — Material (RS0, step 1: the survey)

Begun on 2026-12-07 for step 1 of RS0 (`ARCHITECTURE.md` 18.1). RS0 has two parts because the client is built first
(Q-RS4, E-RS4), and so has this file. **Part 1, the client**, is what follows. Part 2, the server, is written with
RS0's second part and is added below it.

Part 1 turns every statement of the architecture about the client that is marked (k) into a reading or a correction
(A-RS10), lists the specification's requirements on a client as kept, changed or dropped, reads the Fetch standard for
the rules of 11.5, reads MicroProfile Rest Client for its names and for what it adds to proxies (Q-RS12), and sorts
the calls of the application's frontend by what each needs of the client (E-RS3).

Nothing outside this project's folder was changed. Section numbers without a document's name are the architecture's,
draft 0.2. The ids of this file are its own: M for a (k) statement, S for a requirement of the specification, W for a
rule of the web platform, MP for a point of MicroProfile Rest Client, U for a use in the frontend, C for a correction.

## 1. What was read

| Source | Version | Where it came from | How |
|---|---|---|---|
| Jakarta REST specification | 4.0, the published HTML edition, https://jakarta.ee/specifications/restful-ws/4.0/jakarta-restful-ws-spec-4.0 | Read in a browser on 2026-12-07 | In full: chapter 5 (the client API, 5.1 to 5.9), 3.6 (annotation inheritance), 4.1.4, 4.2.1, 4.2.2, 4.2.4, 4.4, 4.5.2, 6.2, 6.3, 6.5.4, 6.6, 6.7, 8.4, 9.2, and figure 2 of appendix C (the client's pipeline). The other chapters are part 2's |
| Jakarta REST API | `jakarta.ws.rs:jakarta.ws.rs-api:4.0.0`, sources jar | The local Coursier cache | `jakarta/ws/rs/client` (17 files) for declarations and Javadoc where the specification's text is silent or disagrees with the API |
| Fetch | Living Standard, last updated 30 November 2026, commit snapshot `d6b1dec8`, https://fetch.spec.whatwg.org/ | Read in a browser on 2026-12-07 | The definitions of forbidden request-headers, forbidden methods, CORS-safelisted response-header names, the credentials mode, the redirect mode, HTTP-redirect fetch (4.5), the `Request` constructor's checks, the `fetch` method (5.6) and aborting. Not the algorithms of the CORS protocol |
| MicroProfile Rest Client | 4.0 Final, 1 August 2024, https://download.eclipse.org/microprofile/microprofile-rest-client-4.0/microprofile-rest-client-spec-4.0.html | Read in a browser on 2026-12-07 | The whole specification (62,500 characters) |
| The application's frontend | `anjunar-stack` at `38b80ce8` | E-RS3, the counts and findings F13 to F20 of 2026-12-06 | Sorted here; not read again |

## 2. The (k) statements about the client

One row per statement. *Confirmed* means the reading says what the architecture says; *corrected* means the
architecture is wrong or incomplete in a detail, and section 7 lists the change for draft 0.3. *Measured* means the
statement is about an implementation and not about a standard, and experiment 8 answers it.

| # | Where | Statement | Verdict | Evidence |
|---|---|---|---|---|
| M1 | 5.3 | A method inherits the annotations of the method it overrides or implements, unless it carries a Jakarta REST annotation of its own; then it inherits none | Confirmed, with three additions. The condition covers the method **and its parameters**: an annotation on one parameter of the overriding method ends inheritance as well. A superclass's method comes before an interface's. Between several interfaces the choice is the implementation's. The specification recommends repeating the annotations | Spec 3.6 |
| M2 | 5.3 | An annotation on a class is not inherited by a subclass | Confirmed. The specification says in one sentence that inheritance of class and interface annotations is not supported. So a root resource class is one that declares `@Path` itself; "or inherits it and is concrete" is this project's addition and has to be marked as one. For a client's trait it means that `@Path` and `@RestClient` of a parent trait do not count for a child | Spec 3.6 |
| M3 | 11.3 | MicroProfile Rest Client made a specification of proxies | Confirmed: type-safe clients defined as Java interfaces with Jakarta REST's annotations, built by a builder or injected | MP 4.0, "Definition Examples", "Programmatic Lookup" |
| M4 | 17.3.5 (Q-RS12) | There the interface carries `@RegisterRestClient`, and `@RestClient` is the qualifier at the injection point | Confirmed. Since 4.0 the qualifier is required on the bean, not optional. This project's `@RestClient` on the trait (decided, Q-RS12) is therefore a name MicroProfile uses for something else; the guide has to say so (section 5, MP1) | MP 4.0, "CDI Support", release notes of 4.0 |
| M5 | 11.4 | The stages of a call are in Jakarta REST's order: the request is built, the request filters, the writer interceptors and the body writer, the HTTP call, the response filters, the reader interceptors and the body reader | Confirmed by figure 2, with two additions. **A response made by `abortWith` passes the response filters** (the API's Javadoc; the specification says it is treated as if the HTTP call had produced it). **The reader chain is optional** and comes after the application has the response: it runs when the application reads the entity, not before | Spec appendix C, figure 2; 6.2; `ClientRequestContext.abortWith`, Javadoc |
| M6 | 7.4, used by 11.4 | Request filters and reader interceptors run by ascending priority, response filters and writer interceptors by descending | **Corrected.** Ascending: request filters, reader interceptors **and writer interceptors**. Descending: response filters only. Filters of the same priority run in an order the implementation chooses. On the client `@Priority` still decides, although nothing is bound by annotations there | Spec 6.6 |
| M7 | 11.4 | `fetch` has no moment at which a connection timeout could apply | Confirmed and wider: Fetch has **no timeout at all**. The members of `RequestInit` are method, headers, body, referrer, referrerPolicy, mode, credentials, cache, redirect, integrity, keepalive, signal, duplex, priority and window. A time limit is an abort signal on a timer, which is what scalajs-ui's `RestRequest` does (F20). So `readTimeout` on the `fetch` engine is a limit on the whole call | Fetch 5.4 (`RequestInit`); the word "timeout" occurs twice in the standard, neither as an option |
| M8 | 11.5, row 1 | In a browser a program can neither read nor set `Cookie`; `same-origin` is the default for credentials | Confirmed. `Cookie` is a forbidden request-header, `Set-Cookie` and `Set-Cookie2` are forbidden response-header names, and the credentials mode is "same-origin" unless stated otherwise | Fetch 2.2.2, 2.2.5 |
| M9 | 11.5, row 2 | Some headers a program may not set (`Cookie`, `Host`, `Content-Length`, `Origin` and others), and `fetch` drops them without a word | Confirmed, and the list is longer than the row suggests (section 4, W1). "Without a word" is exact: validating a header for a request's `Headers` returns false for a forbidden one, and nothing is thrown | Fetch 2.2.2 (forbidden request-header), 5.1 (validate) |
| M10 | 11.5, row 2; 13 | On Node.js `fetch` sends those headers | **Measured**, not read: this is how Node.js's implementation differs from the standard, and no standard says it. Experiment 8 sets `Cookie` on Node.js and in a browser | RS0, experiment 8 |
| M11 | 11.5, row 3 | Of another origin a response shows only the headers the server exposes; a failed preflight looks like a network error | Confirmed. Without the server's `Access-Control-Expose-Headers` seven names are visible: `Cache-Control`, `Content-Language`, `Content-Length`, `Content-Type`, `Expires`, `Last-Modified`, `Pragma`. Every network error rejects the promise with a `TypeError` and nothing more | Fetch 2.2.2 (CORS-safelisted response-header name), 5.6 |
| M12 | 11.5, row 4 | Redirects are followed by the browser; a program that asks for them gets a response it cannot read | Confirmed. The redirect mode is "follow" unless stated otherwise. "manual" gives a response of type `opaqueredirect` with status 0, no headers and no body; "error" gives a network error. Additions in section 4, W5 | Fetch 2.2.5, 2.2.6, 4.5 |
| M13 | 14 | `Authorization` does not travel to another origin on a redirect, by the Fetch standard | Confirmed, and it is the only header treated so: when a redirect leads to another origin, the headers named "CORS non-wildcard request-header name" are deleted, and that set is `Authorization` alone. A header of the application's own that carries a token (`X-Api-Key`) travels on | Fetch 4.5, 2.2.2 |

The other (k) statements of the architecture (2.1, 4.1, 6, 7, 9.1, and RESTEasy's switch for unchecked certificates in
14) are about the server or about RESTEasy and belong to part 2.

## 3. The specification's requirements on a client: kept, changed, dropped

| # | Spec | Requirement | Here | Note |
|---|---|---|---|---|
| S1 | 5.1 | A `Client` is obtained from `ClientBuilder` and configured through `Configurable` | Kept | `ClientBuilder` is a class of the client's module; nothing is looked up by name (11.2) |
| S2 | 5.2 | A request is built by chaining: client, target, request, then submitted or kept as a prepared `Invocation` | Kept | |
| S3 | 5.3 | A `WebTarget` is immutable in its URI: `path`, `queryParam`, `resolveTemplate` return a new target | Kept | Not said in 11.2 yet (C3) |
| S4 | 5.3, 5.6 | A `WebTarget` is mutable in its configuration. A target inherits the configuration of what it was made from as a deep copy: a later change of either is not seen by the other | Kept | Not said in 11.2 yet (C3). It is what lets `client.target(…).register(…)` configure one trait's proxy without touching the client |
| S5 | 5.4 | An entity is written and a result is read by entity providers, as on the server | Kept | 11.6 |
| S6 | 4.2.4 | The standard entity providers: `byte[]`, `String`, `InputStream`, `Reader`, `File`, `DataSource`, XML `Source`, a form as `MultivaluedMap`, multipart as `List<EntityPart>`, `StreamingOutput` (writer only), and for `text/plain` booleans, characters and numbers; JSON and XML binding by environment | Changed | Bytes, strings, forms and the `text/plain` values on every platform; streams where the platform can block; `File`, `DataSource`, XML and the bindings dropped; JSON by this project's two modules; multipart later (Q-RS9). The list itself is 7.3's and part 2 settles it |
| S7 | 4.2.4 | A body of length zero gives an object that stands for no data, except for the `text/plain` values, whose reader throws `NoContentException` | Kept | For the client it decides what `Future[String]` and `Future[Int]` do with an empty 200. To be written into 11.3 (C7) |
| S8 | 4.2.1, 4.2.2 | With no reader, or no writer, for a type the client throws a `ProcessingException` | Kept, and earlier | A trait's proxy reports it when it is created (11.3); the fluent API at the call |
| S9 | 5.5 | An `Invocation` is run by `invoke`, synchronously, or by `submit`, asynchronously | Changed | `invoke` where the platform can block (Q-RS17). `submit` returns a Scala `Future`; its form with an `InvocationCallback` is dropped. Not said in 11.2 yet (C4) |
| S10 | 5.6 | `Client`, `ClientBuilder` and `WebTarget` are configurable: properties, features, providers | Kept | 6.5.4 also names `Invocation` and `Invocation.Builder`. The API of 4.0.0 gives those two `property` and nothing else of `Configurable`; the API is followed |
| S11 | 5.6.1 | Filters and interceptors are registered on a client or on a target | Kept | |
| S12 | 5.7 | `rx()` gives an invoker for `CompletionStage`, which every implementation must support | Changed | The invoker returns a Scala `Future` (11.2) |
| S13 | 5.7.1 | Other reactive invokers may be supported through `RxInvokerProvider` | Dropped | One result type (11.2) |
| S14 | 5.8 | `executorService` and `scheduledExecutorService` on the builder; managed executors in a Jakarta EE product | Dropped | This layer owns no pool (8.1) |
| S15 | 5.9 | A client method that throws for a status throws the most specific subclass for it; a status with no class of its own gets the class of its family (567 gives `ServerErrorException`) | Kept | 10.6 names the classes. The rule for a status without a class is not said yet (C5) |
| S16 | 4.5.2 | An exception of a provider becomes a `ProcessingException` while the request is processed and a `ResponseProcessingException` while the response is. A `WebApplicationException` comes only from a response with status 3xx, 4xx or 5xx | Kept | 10.6 has both classes. The API's Javadoc says "not successful" where the specification says 3xx to 5xx; they agree for every status a server sends as a final answer |
| S17 | 4.4 | Exception mappers are not part of the client API | Kept | MicroProfile's `ResponseExceptionMapper` is the client's counterpart (MP9) |
| S18 | 6.2 | A request filter may call `abortWith`; the response is treated as if the call had produced it | Kept | With M5: it passes the response filters (C2) |
| S19 | 6.5.4 | On the client nothing is bound by annotations; providers are registered by calls | Kept | No name binding on the client |
| S20 | 6.6 | `@Priority` orders the client's chains as well; the default is `Priorities.USER` | Kept | With M6. A provider registered as an instance has its priority read from its class's description, or given at `register(provider, priority)`. In a browser program that needs the provider's class to be described; experiment 8 registers one each way |
| S21 | 6.7.2 | An exception of a filter or an interceptor is handled as S16 says | Kept | |
| S22 | 8.4 | `async()` with `InvocationCallback` and `java.util.concurrent.Future` | Dropped | 11.2 |
| S23 | 9.2 | `SseEventSource` over a `WebTarget` | Later | With the server's events (Q-RS9) |

## 4. The web platform's rules

What the Fetch standard says where 11.5 relies on it, with what each rule means for the client. The standard is a
living one; the list of W1 is copied into the client's code with the date of this reading and compared again before a
release.

| # | Rule | For the client |
|---|---|---|
| W1 | **Forbidden request-headers.** By name: `Accept-Charset`, `Accept-Encoding`, `Access-Control-Request-Headers`, `Access-Control-Request-Method`, `Connection`, `Content-Length`, `Cookie`, `Cookie2`, `Date`, `DNT`, `Expect`, `Host`, `Keep-Alive`, `Origin`, `Referer`, `Set-Cookie`, `TE`, `Trailer`, `Transfer-Encoding`, `Upgrade`, `Via`. By prefix: every name that begins with `proxy-` or `sec-`. By value: `X-HTTP-Method`, `X-HTTP-Method-Override` and `X-Method-Override` when the value names a forbidden method. A forbidden header is left out without an error | The check of 11.3 and 11.5 uses this list. Three methods of Jakarta's `Invocation.Builder` set a forbidden header and so cannot work in a browser: `acceptEncoding` (`Accept-Encoding`), `cookie` (`Cookie`), and `header` with any name of the list. So can `@CookieParam` on a trait's method. In a browser each is a problem, not a header silently missing (C6) |
| W2 | **Forbidden methods**: `CONNECT`, `TRACE`, `TRACK`; the `Request` constructor throws a `TypeError`. `fetch` writes `DELETE`, `GET`, `HEAD`, `OPTIONS`, `POST` and `PUT` in upper case whatever the program passed, and no other method | The client sends method names as Jakarta's annotations have them, in upper case, `PATCH` included. `method("TRACE")` is a problem in a browser |
| W3 | **A `GET` or a `HEAD` with a body** makes the `Request` constructor throw a `TypeError` | `method("GET", entity)` is refused on the `fetch` engine with the client's own message |
| W4 | **Credentials**: "omit", "same-origin" or "include"; "same-origin" by default. With "include" a response of another origin is only shared if the server names the origin itself, not `*`, and allows credentials | The option of 11.5 and its default are the standard's. The engine passes the option on and adds nothing |
| W5 | **Redirects**: followed by default, at most 20. A 301 or 302 answer to a `POST`, and a 303 answer to anything but `GET` and `HEAD`, continues as a `GET` without a body, and the headers that describe the body are removed. A request whose body is a stream cannot be redirected, except by a 303. When the next address is of another origin, `Authorization` is removed | The same rules have to hold on the JDK's engine, so that a call behaves alike on both. Whether the JDK's client keeps them by itself is what experiment 8 finds (14). A request body is sent from memory (11.4), so the rule on streams does not apply |
| W6 | **A redirect the program asks to see** ("manual") is a response with status 0, no headers and no body | `RedirectionException` on the JDK's engine only, as 11.5 has it. On the `fetch` engine a typed result never sees a 3xx |
| W7 | **A failure** of the network, of CORS, of a redirect to a forbidden address or of a mixed-content rule is one and the same `TypeError`, with no reason a program can read | One `ProcessingException` for all of them. Its message can name what the client knows: the address, and that it is of another origin |
| W8 | **Abort.** A signal passed in `RequestInit` rejects the promise with the signal's reason, by default an `AbortError`; it also stops a body that is still being read. A signal that is already aborted rejects at once | `Cancellation` (11.4) is an `AbortController` on the `fetch` engine. A cancelled call and a call that timed out (M7) are told apart by the reason the engine gives the signal |
| W9 | **No timeout** in the standard (M7) | `readTimeout` is a timer and an abort on this engine; `connectTimeout` has no meaning there, as 11.4 says |
| W10 | **A body that is a stream** needs `duplex: "half"` and a preflight | Not used: bodies are whole (11.4). Upload progress stays with `XMLHttpRequest` (F17, 11.4 **[E]**) |
| W11 | **Null body statuses**: 101, 103, 204, 205, 304 | A response of one of these has no body to read; `Future[Option[T]]` gives `None` for 204 (11.3), and 205 is treated alike |

Not in the standard, and therefore experiment 8's: what Node.js's `fetch` does with a forbidden header (M10) and
with `Authorization` on a redirect to another origin; what the JDK's client does on such a redirect; whether its
request timeout covers the body.

## 5. MicroProfile Rest Client 4.0: its names and what it adds

RESTEasy's proxies are this client's model for interfaces (11.3, K29). MicroProfile Rest Client is the specification
of the same idea. Each row says whether its point is here already, is taken, is a candidate for CL2, or is left out.

| # | MicroProfile Rest Client | Here |
|---|---|---|
| MP1 | `@RegisterRestClient(baseUri, configKey)` marks the interface; `@RestClient` is a CDI qualifier that every such bean carries and every injection point repeats | `@RestClient` marks the trait and there is no qualifier: the bean's type is the trait (11.7). Decided with the names (Q-RS12). The guide for a developer who knows MicroProfile names the difference |
| MP2 | `RestClientBuilder.newBuilder().baseUri(uri).build(Api.class)`; the builder is a `Configurable` | `client.target(uri).proxy[Api]`, RESTEasy's form, which the application uses (F13). The target is the `Configurable` (S4) |
| MP3 | A method with neither `@Consumes` nor `@Produces` sends and accepts `application/json` | **Candidate.** 11.3 takes `Accept` and `Content-Type` from the annotations and does not say what holds without them. Jakarta's server reads a missing `@Produces` as "anything". For a trait JSON as the default would spare an annotation on nearly every method of the frontend; it is also a rule one has to know. For CL2 |
| MP4 | `@ClientHeaderParam(name, value)` on the interface or a method, whose value may name a method that computes it, as a string in braces | Left out. A fixed header is a `@HeaderParam` parameter or a request filter; a method named in a string is a lookup by name (3.3) |
| MP5 | `ClientHeadersFactory` with `@RegisterClientHeaders`: headers of the request the server is working on are copied to the outgoing call; a configuration property lists which | Left out as an API. The use exists here: a server-side render copies the cookies of the request it renders for (scalajs-ui 9.6). It is a request filter that is a bean (11.7) |
| MP6 | `followRedirects`, false by default | Differs: redirects are followed on every engine (11.5), because a browser's program cannot read a redirect it did not follow (W6). Not following is an option of the JDK's engine |
| MP7 | `proxyAddress`, `sslContext`, `trustStore`, `keyStore`, `hostnameVerifier` | Options of the JDK's engine (11.2) |
| MP8 | `queryParamStyle`: a collection as repeated pairs (the default), as one comma-separated value, or as pairs with `[]` after the name | Repeated pairs (11.3). The other two are a `ParamConverter` of the application's |
| MP9 | `ResponseExceptionMapper[T]`: `handles(status, headers)`, by default for 400 and above; `toThrowable(response)`; ordered by priority. A default mapper makes a `WebApplicationException` and can be switched off | **Candidate.** Here a status becomes Jakarta's exception by S15, 3xx included. The frontend turns every failure into one exception of its own with the fields of a problem document (F15); with this client that is the status's exception and `Problems` (11.6). A mapper would let an application have its own exception types from a proxy. It is an addition to Jakarta REST and marked **[E]** if taken. For CL2 |
| MP10 | An invalid interface is a `RestClientDefinitionException`: two HTTP method annotations on one method; a variable of the template without a `@PathParam`; a `@PathParam` without a variable | 11.3 reports the second and the third, and eight more, together in a `DeploymentException`. **The first is missing from 11.3's list** (C8) |
| MP11 | The request context has a property `org.eclipse.microprofile.rest.client.invokedMethod` with the interface's method being called | **Taken as a proposal for CL2**: a property of the request context with Reflection's `Method` of the trait. A filter can then read an annotation of the application's on the method, as a server's filter reads `ResourceInfo` |
| MP12 | `@RegisterProvider(Class)` on the interface; listeners found through `ServiceLoader`; a property that lists provider classes | Left out. Providers are registered on a client or a target, or are beans (11.7); nothing is found by name |
| MP13 | A bean per interface, `@Dependent` unless the interface or a property says otherwise; closed when it leaves its scope | One application-wide bean per trait (11.7); a proxy holds nothing of a request and nothing to close |
| MP14 | Properties per interface or per `configKey`: `…/mp-rest/url`, `uri`, `scope`, `providers`, `connectTimeout`, `readTimeout`, `followRedirects`, `proxyAddress`, `queryParamStyle`. Several interfaces may share one key | The family has no configuration library. The part worth keeping is the key: a name by which several traits share one target and its settings. It is an input to Q-RS18, which asks where a trait's target comes from |
| MP15 | A client instance is open or closed; a closed one throws `IllegalStateException`; a proxy can be cast to `Closeable` | `Client.close()` is Jakarta's; a call on a closed client fails the same way. A proxy is not closeable |
| MP16 | A method that returns `CompletionStage` is asynchronous | A method that returns `Future` (11.3) |
| MP17 | `AsyncInvocationInterceptor`: `prepareContext` on the calling thread, `applyContext` before the providers that handle the response, `removeContext` after them | The same three moments as the snapshot of 11.7. It shows that the client's core needs a seam for it, which the CDI module fills: one object asked when a call starts, which returns what runs the stages after the engine's answer (C9) |
| MP18 | Server-sent events as a `Publisher` of `InboundSseEvent` or of a type | Later (Q-RS9) |
| MP19 | CDI interceptors and Fault Tolerance's annotations apply to the interface's methods | Left out of the first release: no retries and no circuit breakers (11.8). An interceptor on a trait's method would need CDI to intercept a synthetic bean that is a target-less proxy; part 2's experiment 3 can say whether it does |
| MP20 | `@BeanParam` on a parameter of the interface | **Open detail of CL2.** RESTEasy's proxies have it as well. The application's nine traits do not use it (E-RS3). The model describes bean parameters for the server (5.1), so the plan of 11.3 can take them from there; until then it is a problem when the proxy is created |
| MP21 | Multipart as `List<EntityPart>` | Later (Q-RS9); in a browser a `FormData` passes through (11.8) |
| MP22 | Built-in entities: bytes, strings, streams, readers, files; numbers, characters and booleans as `text/plain`; JSON | S6 |

## 6. The frontend's calls, sorted by what each needs

From E-RS3's counts (814 files of the frontend at `38b80ce8`). The last column says which phase gives it.

| # | What the frontend does today | How often | What it needs of the client | Phase |
|---|---|---|---|---|
| U1 | Loads one document into a model: `HttpJson.getMapped` | 57 calls in 31 files | A `GET` with a typed result, read by the mapper with `permitAll` | CL1 |
| U2 | Loads a list or a table page by page: `getMappedList`, `getMappedPages` | 17 calls in 12 files | A result type with arguments (`Seq[T]`, a page of `T`); query parameters for index and limit | CL1 |
| U3 | Saves a model: `requestMapped` | 6 calls in 6 files | An entity written by the mapper; a difference document with the model's version as entity; the answer merged into the model the form holds | CL1 (merging: 11.6) |
| U4 | Calls without a mapped result, mostly `DELETE`: `HttpJson.request` | 14 calls in 8 files | `Future[Unit]`, `Future[Response]` | CL1 |
| U5 | Calls `fetch` itself (adventure, media, analytics, video) | 5 calls in 5 files | The fluent API; the browser's own types as results | CL1; `Blob` and its kin CL2 |
| U6 | Cancels a call the user has moved past | `AbortController` or `AbortSignal` in 14 files | `Cancellation` (W8) | CL1 |
| U7 | Sends credentials with every call | `credentials` in 11 files | The option of a call, `same-origin` by default (W4) | CL1 |
| U8 | Sends the page's language | `Accept-Language` in 8 files | A request filter of the application | CL1 |
| U9 | Reads a failure: status, message, the fields' errors | `HttpStatusException` in 50 files, `HttpFieldError` in 3 | The status's exception with its buffered response; the entity as `Json` and as `Problems` | CL1 |
| U10 | Follows a link a document carries | `RestLink` in 120 files | `client.target(link)`; `client.invocation(link)` | CL1 |
| U11 | Writes path, method and result type by hand in a service class | 25 classes; `"/service/` in 106 files | `@RestClient` traits and their proxies | CL2 |
| U12 | Uploads a file with progress, through `XMLHttpRequest`; the file's name in a header | 3 services | A `File` or `Blob` as entity; a progress listener **[E]** | CL2 |
| U13 | Renders the same bundle on the server, where `fetch` is replaced by a wrapper | Every call | The global `fetch` looked up at each call (11.4); a filter that copies cookies, which a browser forbids and Node.js has to allow (M10) | CL1 |
| U14 | Builds requests with scalajs-ui's `RestRequest`, with a timeout from a timer | 16 files | `readTimeout` per call (W9) | CL1; the move is scalajs-ui's |
| U15 | Opens a WebSocket; sends a beacon | 1 file each | Nothing: not this client's (11.8, N-RS6) | — |

Nothing in the list needs more than 11 describes. Four uses rest on a rule of section 4 that only a browser can
show (U6, U7, U12, U13), which is why experiment 8 runs in one.

## 7. Corrections for draft 0.3

| # | Where | Change | From |
|---|---|---|---|
| C1 | 7.4 | Writer interceptors run by ascending priority, like request filters and reader interceptors; response filters alone by descending | M6 |
| C2 | 11.4, stage 2 | A response made by `abortWith` passes the response filters (stage 5) and is then read like any other | M5, S18 |
| C3 | 11.2 | A target is immutable in its address and mutable in its configuration; a configuration is inherited as a copy | S3, S4 |
| C4 | 11.2 | What becomes of `Invocation`: `invoke` where the platform can block; `submit` with a Scala `Future`; no callback form | S9 |
| C5 | 10.6 | A status without a class of its own gets the class of its family; outside 3xx to 5xx, `WebApplicationException` itself | S15 |
| C6 | 11.5, row 2; 11.2 | The forbidden names are the standard's list of W1, prefixes and the three override headers included. `acceptEncoding`, `cookie` and `@CookieParam` are named as what a browser refuses | M9, W1 |
| C7 | 11.3 | What an empty body gives for each result type | S7, W11 |
| C8 | 11.3 | Two HTTP method annotations on one method are a problem when the proxy is created | MP10 |
| C9 | 11.4, 11.7 | The seam through which the CDI module carries a call's contexts, named in the client's SPI | MP17 |
| C10 | 11.4, stage 6 | The reader chain runs when the entity is read. For a typed result that is stage 6. For a result of type `Response` it is the application's `readEntity`, which cannot wait; so a reader interceptor that waits takes part in typed results and in `rx()`'s typed methods only, and `readEntity[T]` on a response whose chain has a waiting member is refused where the platform cannot block | M5, 8.2 |
| C11 | 5.3 | "Or inherits `@Path` and is concrete" is this project's addition to the specification, to be marked **[P]** and listed among the differences (R-RS9) | M2 |
| C12 | 11.5; the markers | The (k) of 11.4 and 11.5 become readings, with M10 as the one statement left to experiment 8. Appendix B: the Fetch standard and MicroProfile Rest Client are read | section 2 |
| C13 | 17.3.5 | Q-RS18 gets MP14's key as an option; the candidates MP3, MP9 and MP20 are listed for CL2 | section 5 |

## 8. Not read

* The specification's chapters 1 to 4 and 6 to 11 outside the sections named in section 1: part 2.
* The algorithms of the CORS protocol in the Fetch standard, beyond what a response shows and how a failure looks.
* The XMLHttpRequest standard, for upload progress (U12): with CL2.
* Node.js's implementation of `fetch` and the JDK's `HttpClient`, in source: both are measured in experiment 8
  instead.
* RESTEasy's implementation of MicroProfile Rest Client.
