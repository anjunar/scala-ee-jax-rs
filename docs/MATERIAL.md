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

---

# Part 2, the server

Written on 2026-12-07 for RS0's second part, after the owner's word to go on with the server (E-RS4). It does for the
server what part 1 did for the client: every (k) statement of the architecture about the server becomes a reading or
a correction (A-RS10), the specification's requirements on a server are listed as kept, changed or dropped, RESTEasy is
read where the architecture relies on it, and the application's resource classes are sorted by what each needs.
Section numbers without a document's name are those of the architecture's draft 0.3. Ids continue part 1's: M for a
(k) statement, S for a requirement of the specification, R for a reading of RESTEasy, A for the application, C for a
correction.

## 9. What was read

| Source | Version | Where it came from | How |
|---|---|---|---|
| Jakarta REST specification | 4.0, the published HTML edition (as in part 1) | Read in a browser on 2026-12-07 | In full: chapters 2 (applications), 3 (resources, 3.1 to 3.8), 4 (providers), 6 (filters and interceptors), 7 (validation), 8.1 to 8.3 (asynchronous processing on the server), 10 (context), 11 (environment), 12 (runtime delegate), 1.1.1 (the end of `@Context`), appendices A (annotations), B (headers), C (figure 1, the server's pipeline) and D (change log). Not chapter 9 (server-sent events, Q-RS9) |
| Jakarta REST API | `jakarta.ws.rs-api` 4.0.0, sources jar, local Coursier cache | As in part 1 | `DefaultValue` (absent values), `WebApplicationException` (its constructors) |
| RESTEasy | 7.0.5.Final, sources jars of `resteasy-core`, `resteasy-cdi`, `resteasy-client-api`, local Coursier cache (no download) | As E-RS2 | The registry package in full (`Expression`, `ClassExpression`, `MethodExpression`, `ClassNode`, `RootClassNode`, `RootNode`, `SegmentNode`); `ResteasyUriInfo` (the path that is matched); `ExceptionHandler.handleException`; `DefaultExceptionMapper`; `ServerResponseWriter.getDefaultContentType`; `CdiConstructorInjector`; `ResteasyClientBuilder.disableTrustManager`. The jar listing of `resteasy-core` for the mock dispatcher |
| The application | `anjunar-stack` at `7ea314cd` (2026-12-06), read only | E-RS7, a script over its sources | Every class with a class-level `@Path`: 117 resource classes with 486 resource methods, and 6 traits with `@Path` that are client interfaces. E-RS1 counted 123 and 504 at `38b80ce8`, traits included |

## 10. The (k) statements about the server

Verdicts as in section 2.

| # | Where | Statement | Verdict | Evidence |
|---|---|---|---|---|
| M14 | 2.1 | Jakarta REST has `CompletionStage` results and `AsyncResponse`, nothing for providers that wait | Confirmed. Chapter 8 gives the resource method two asynchronous forms and nothing else; every provider interface of chapters 4 and 6 returns its result or `void` | Spec 8.2, 6.1, 4.2 |
| M15 | 4.1 | Jersey divides itself into a common, a server and a client part | Not read: it is not a statement of the specification and Jersey is not a source of this project. The sentence keeps its point without Jersey (C22) | — |
| M16 | 5.3 | Annotation inheritance | Confirmed in part 1 (M1, M2, C11) | Spec 3.6 |
| M17 | 6 | The matching algorithm is the specification's, "which RESTEasy follows by default" | **Corrected in both halves.** The algorithm of 6 is the specification's, with details 6 leaves out: a template is encoded and escaped, a variable without a pattern becomes the **reluctant** group `([^/]+?)`, a trailing `/` of the template is dropped and `(/.*)?` appended (3.7.3); in step 1 a class whose final group is neither empty nor `/` is dropped if it has no sub-resource methods or locators; step 2 sorts methods ahead of locators; step 3 sorts by the combined types `S(t,c)` and then `S(a,p)`, each with `q`, `qs` and the distance `d` (3.7.2). And RESTEasy does **not** follow the specification by default in four points (R1, R2, R4): its default group is greedy, its secondary sort key is missing, it skips step 1's filter, and it lets every matching template of a class compete in step 3 instead of the best one only, with the template's specificity as the last key instead of the first. Experiment 5 measures what that changes (C14) | Spec 3.7.2, 3.7.3; R1, R2, R4 |
| M18 | 7 | The order of the stages is Jakarta REST's | Confirmed by figure 1: pre-matching request filters, matching, request filters, the method's invocation with the reader chain inside it (optional), response filters, the writer chain and the body writer | Spec appendix C, figure 1; 6.1 |
| M19 | 7.1 | A response made by `abortWith` passes stages 9 and 10 | Confirmed: it is treated as if the resource method had produced it | Spec 6.2 |
| M20 | 7.2 | A value that does not convert is 404 for path, query and matrix parameters and 400 for the others | Confirmed, with two additions: a `WebApplicationException` that a conversion throws is answered as it is, not as 404 or 400; and a form parameter counts as a header parameter (400) | Spec 3.2, 3.3.2 |
| M21 | 7.3 | Selection of body readers and writers is the specification's | **Corrected in its order.** A reader is chosen among those that support the request's media type, by `isReadable`, then by priority; a request without `Content-Type` is read as `application/octet-stream` (while matching treats it as `*/*`). A writer is chosen with the **nearness of its generic type to the entity's class as the primary key** and the media type as the secondary, then `isWriteable`, then priority among equals; 7.3 puts the media type first (C18) | Spec 4.2.1, 4.2.2, 3.5 |
| M22 | 7.4 | Request filters and reader interceptors by ascending priority, response filters and writer interceptors by descending | **Corrected** as in part 1 (M6, C1): writer interceptors ascend. Draft 0.3 changed 11.4 and left 7.4 as it was (C15) | Spec 6.6 |
| M23 | 7.5 | A method without `@Produces` gets the type of the writer that accepts the entity | **Corrected.** A `Response` that names its type keeps it; otherwise the producible types are the method's `@Produces`, else the class's, else those of the writers that support the entity's class, else `*/*`. They are combined with `Accept`, sorted by specificity, `q` and `qs`, and the first concrete type is chosen; if only wildcards remain, `*/*` or `application/*` gives `application/octet-stream`, anything else 406 (C16) | Spec 3.8 |
| M24 | 7.6 | The mapper whose exception class is nearest to the exception's | Confirmed; between mappers of the same class `@Priority` decides | Spec 3.3.4, 4.4 |
| M25 | 7.6 | A `WebApplicationException` whose response has an entity is answered with that response; without one a mapper may answer, else its response is used | **Corrected in its source.** The specification of 4.0 says: a null response goes to a mapper, any other is used directly. The API never holds a null response (the constructor replaces it by a 500), so read literally a `WebApplicationException` would never reach a mapper. RESTEasy tests for an entity, and its code quotes the wording of JAX-RS 2, which said "does not contain an entity" (R7). The rule of 7.6 is RESTEasy's and stays: the application's `WebApplicationExceptionMapper` (E-RS1) relies on it (C17) | Spec 3.3.4; `WebApplicationException` in source; R7 |
| M26 | 7.7 | `Request.evaluatePreconditions` implements `If-Match`, `If-None-Match`, `If-Modified-Since`, `If-Unmodified-Since` | Confirmed | Spec 10.2.4, appendix B |
| M27 | 9.1 | A list replaces discovery | Confirmed: when `getClasses` or `getSingletons` returns anything, only that is the application | Spec 2.3.2 |
| M28 | 14 | RESTEasy has a builder option that turns certificate checks off | Confirmed: `ResteasyClientBuilder.disableTrustManager()` | R11 |

## 11. The specification's requirements on a server: kept, changed, dropped

The client's requirements are section 3. Here the server's, by chapter.

| # | Spec | Requirement | Here | Note |
|---|---|---|---|---|
| S24 | 2.1 | An `Application` subclass is the portable configuration; scanning is allowed | Changed | Discovery from Reflection's registry is the default, a list the alternative (9.1) |
| S25 | 2.2 | An implementation may report two resources that make matching ambiguous | Kept, stronger | A deployment problem (6, 9.4) |
| S26 | 2.3.1 | On Java SE `RuntimeDelegate.createEndpoint` and `SeBootstrap`; who supports one supports both | Changed | `SeBootstrap` only (9.5); `createEndpoint` exists for JAX-WS |
| S27 | 2.3.2 | In a servlet container: a servlet named after the `Application` subclass, mapped to `@ApplicationPath` + `/*`, or named `jakarta.ws.rs.core.Application` and mapped in `web.xml`; an init parameter `jakarta.ws.rs.Application` | Changed | One `RestServlet`, registered by the adapter's initializer and mapped to `@ApplicationPath` + `/*` (9.5). No `web.xml` and no class named in a string (C21) |
| S28 | 2.3.2 | Empty `getClasses` and `getSingletons` mean scanning; otherwise only those | Kept | `getSingletons` is dropped, as 4.0 deprecates it (K23) |
| S29 | 3.1.1 | A new instance of a resource class per request; other lifecycles are the implementation's | Kept | 9.3; with CDI Q-RS8 |
| S30 | 3.1.2 | A public constructor; with several, the one with the most parameters; its parameters may carry `@Context` and the parameter annotations | Changed | The primary constructor (9.3) |
| S31 | 3.2 | Fields and bean properties with parameter annotations are set after construction | Dropped | 10.4; constructor parameters and bean parameters instead (7.2) |
| S32 | 3.2 | Parameter types: a `ParamConverter`, primitives, a constructor with one `String`, a static `valueOf` or `fromString` (`valueOf` first, but `fromString` for an enum), and `List`, `Set`, `SortedSet` or an array of them | Changed | Scala's types (7.2): `Option`, `Seq`, `List`, `Vector`, `Set`; a companion's `valueOf`, `fromString` and `parse`. The order and the enum rule to be written into 7.2 (C19) |
| S33 | 3.2, 3.3.2 | A conversion that fails is 404 for path, query and matrix parameters, 400 for header, cookie and form parameters; a `WebApplicationException` is answered as it is | Kept | M20 |
| S34 | `DefaultValue` | An absent value is `null`, an empty collection, or a primitive's default | Changed | Required unless `Option`, a collection or `@DefaultValue`; 400 (ADR-RS11, Q-RS14). A recorded difference |
| S35 | 3.2, 3.3.2 | `@Encoded` disables decoding of path, query, matrix and form values | Kept | `ResourceParameter.encoded` (5.1) |
| S36 | 3.3.1 | Only public methods are resource methods; a warning for the others | Kept, stronger | A deployment problem (9.4) |
| S37 | 3.3.2.1 | At most one entity parameter | Kept | A deployment problem; one beside `@FormParam` is this project's addition (9.4) |
| S38 | 3.3.3 | `void` is 204; a `Response` as built (no status: 200 with an entity, 204 without; `null` is 204); `GenericEntity`; any other value 200, `null` 204; `CompletionStage<T>` as `T` | Changed | `Unit`, `Response`, `T`, `Option[T]`, `Future[U]`, `StreamingOutput` (7.5); `GenericEntity` is not needed because the declared type travels as Reflection's `Type`; `CompletionStage` is `Future` |
| S39 | 3.3.3 | The writer is asked with the class of the instance and the generic type of the declared result | Kept | The declared `Type` (7.3) |
| S40 | 3.3.4 | Exceptions: a `WebApplicationException` by its response or a mapper; any other by the nearest mapper; a mapper that throws gives 500 | Kept | M24, M25 |
| S41 | 3.3.5 | `HEAD` without a method of its own runs `GET` and discards the entity; `OPTIONS` without one is answered from the metadata | Kept | 6, step 3 |
| S42 | 3.4 | A template is encoded (`widget list` is `widget%20list`); a variable may have a pattern, which may span segments | Kept | A pattern outside Scala.js's dialect is a deployment problem there (A-RS5) |
| S43 | 3.4.1 | Sub-resource methods; sub-resource locators that return an object or a class | Methods kept; locators later | Q-RS9. The application has none (E-RS1, F2) |
| S44 | 3.5 | `@Consumes` and `@Produces` on a method override those of the class; without them `*/*`; `qs` on `@Produces`; a request without `Content-Type` or `Accept` matches as `*/*` | Kept | 6 |
| S45 | 3.5.2 | `multipart/form-data` as `EntityPart` through `@FormParam` | Later | Q-RS9 |
| S46 | 3.6 | Annotation inheritance | Kept | M16 |
| S47 | 3.7.1 | The request URI is normalized by RFC 3986, 6.2.2 (case, percent-encoding, path segments) before matching, and `UriInfo` shows the normalized URI | Kept | Whether RESTEasy does is experiment 5's (R6) |
| S48 | 3.7.2, 3.7.3 | Matching in three steps | Kept **[P]** | M17; the differences from RESTEasy are recorded |
| S49 | 3.8 | The media type of a response | Kept | M23 |
| S50 | 4.1.1 | One instance of a provider per application | Kept | 9.3 |
| S51 | 4.1.2 | `@Provider` for discovery; `Feature` and `DynamicFeature` also through `ServiceLoader` unless `jakarta.ws.rs.loadServices` is false | Changed | Reflection's registry; nothing from `META-INF/services` (9.1) |
| S52 | 4.1.3 | A provider's constructor: public, the most parameters, `@Context` allowed | Changed | A constructor without parameters or an instance; with CDI a bean (9.3) |
| S53 | 4.1.4, 6.6 | `@Priority`, `Priorities.USER` by default; the application's providers before the built-in ones | Kept | K21 |
| S54 | 4.2.1, 4.2.2 | Reader and writer selection; 415 without a reader, 500 without a writer | Kept | M21 |
| S55 | 4.2.3 | `@Consumes` and `@Produces` on a provider; without them `*/*` | Kept | |
| S56 | 4.2.4 | The standard providers | Changed | 7.3's list; part 1's S6 for the client |
| S57 | 4.2.4 | A body of length zero: an "empty" value, or `NoContentException` for `text/plain` primitives, which the server answers with 400 | Kept | |
| S58 | 4.2.5, 4.2.6 | Transfer and content encoding | Changed | The floor's: chunking by the HTTP core, compression by its `EncodingHandler`, not an interceptor (7.3) |
| S59 | 4.3 | `ContextResolver` | Dropped | N-RS3; 1.1.1 announces its end (S90) |
| S60 | 4.4 | A default mapper for `Throwable` is required: 500, or the response of a `WebApplicationException`; one mapper per request | Kept in effect | No mapper object: the runtime answers 500 without an entity (7.6), which a mapper of the application's may replace |
| S61 | 6.1, 6.2 | Five chains on the server: pre-matching request, request, response, read, write; `@PreMatching` only on global request filters | Kept | 7.1 |
| S62 | 6.3 | Interceptors wrap the reader and the writer and call `proceed`; the last values of the context are used | Kept | |
| S63 | 6.4 | One instance per application, called concurrently | Kept | |
| S64 | 6.5.1, 6.5.2 | Global binding; name binding by `@NameBinding` meta-annotations, all of a provider's binding annotations present on the method or its class; an `Application` subclass carrying a binding annotation binds globally | Kept | The last point to be added to 7.4 |
| S65 | 6.5.3 | `DynamicFeature` once per resource method, best at deployment | Kept | 5.5 |
| S66 | 6.7.1 | At most one mapper per request; a mapped response passes the response filters and the writer interceptors: those bound to the method if one was matched, else the global ones only | Kept | 7.1 |
| S67 | 7 | Bean Validation on parameters, fields, the class and the result; `@Valid`; four phases; `ConstraintViolationException` 400, or 500 for a result | Changed | The family has no method validation (Val. 3.4): an entity is validated as an object by a module (12.5); a violation is 400 with the problem document |
| S68 | 8.2.1 | `@Suspended AsyncResponse`; a timeout without a handler gives `ServiceUnavailableException` (503); `CompletionCallback`; `ConnectionCallback` optional | Kept | The 503 to be written into 7.5 (C26) |
| S69 | 8.2.2 | A `CompletionStage` result | Changed | `Future` (7.5) |
| S70 | 8.3, 11.2.3 | EJB resource classes | Dropped | N-RS3 |
| S71 | 9 | Server-sent events | Later | Q-RS9 |
| S72 | 10.1 | Context values injected into objects that outlive a request select the request's context, "a thread-local proxy" being the common way | Changed | No thread-local: `@Context` on parameters; elsewhere request-scoped CDI beans (8.4, Q-RS7) |
| S73 | 10.2 | Context types: `Application`, `UriInfo`, `HttpHeaders`, `Request`, `SecurityContext`, `Providers`, `ResourceContext`, `Configuration` | Kept but `ResourceContext` | `ResourceContext` initializes sub-resources (Q-RS9) |
| S74 | 11.1 | In a servlet container `ServletConfig`, `ServletContext`, `HttpServletRequest` and `HttpServletResponse` are injectable; a committed response is not written again; form parameters come from the servlet's request parameters when a servlet filter has consumed the body | Kept for the request; the rest open | The servlet request is the exchange's attribute (12.2). The other three types and the filter case are RS4's |
| S75 | 11.2.1 | `asyncSupported` on the servlet; `<context-param>` and `<init-param>` as application properties | Kept, without `web.xml` | 9.5 |
| S76 | 11.2.2 | CDI beans as resource classes, providers and `Application`; providers and `Application` application-scoped or singletons | Kept | 12.3 |
| S77 | 11.2.5 to 11.2.7 | JSON-P, JSON-B and JAXB providers where the platform has them | Dropped | N-RS2; the family's JSON tree and mapper instead (4.1) |
| S78 | 11.2.8 | Injection into fields before `@PostConstruct`; constructor injection optional; `@Inject` must not be required for fields with Jakarta REST annotations | Changed | The constructor is the only injection point (9.3, 10.4): the opposite of the specification's portable form. A recorded difference (C25) |
| S79 | 12 | `RuntimeDelegate`, found by `ServiceLoader`, a properties file or a system property | Dropped | The value types are complete classes of the API (3.3, K22) |
| S80 | B | `Allow` in a 405 and in an automatic `OPTIONS` answer; `Content-Length` when the writer knows it; `Date` | Kept | `Date` is the floor's |
| S81 | 1.1.1 | Future versions drop `@Context` and `ContextResolver` in favour of CDI | — | Supports Q-RS7's recommendation (C24) |

## 12. RESTEasy 7.0.5, read beyond E-RS2

| # | Read in | Finding |
|---|---|---|
| R1 | `core/registry/Expression` | A template becomes a regular expression: literal parts quoted, a variable without a pattern the **greedy** group `([^/]+)`, one with a pattern its own group. Sort keys: literal characters, then `numCapturingGroups`, then groups with a pattern of their own, each descending. **`numCapturingGroups` is never assigned and is always 0**, so the specification's secondary key does not exist. A greedy group differs from the specification's reluctant one where a segment holds two variables: `{name}.{ext}` on `a.b.c` gives `a.b` and `c` here, `a` and `b.c` by 3.7.3 |
| R2 | `ClassExpression`, `ClassNode`, `RootClassNode` | A class template loses a leading and a trailing `/` and gets `(/.+)?` (`(.*)` for an empty one). Candidates are collected along a tree of literal segments, sorted by R1's keys, and **the first that matches wins**. Step 1's filter (3.7.2, 1(d)ii) is not applied, so between a literal class template without sub-resource methods and a template with a variable and as many literal characters, the order of registration decides. Classes with the same expression share one node: their methods are matched together, as the specification's `C'` |
| R3 | `RootNode`, `MethodExpression` | A resource method's template matches the rest of the path exactly; a locator's gets `(/.+)?` or `(.*)`. On equal keys a resource method comes before a locator, as in step 2. A **match cache is on by default** (`resteasy.match.cache.enabled`, 2048 entries), for templates without variables and requests whose `Content-Type` has no parameters; K9 called it optional |
| R4 | `SegmentNode.match` | **Every template of the chosen class that matches the path is a candidate**, not only the best one (3.7.2, 2(h)). The HTTP method, `@Consumes` and `@Produces` filter that whole set; the survivors are sorted by the consumed type (wildcards, `q`, `qs`, `d`, and the number of differing parameters), then the produced type, and **the template's specificity is the last key**. So `GET /c/new` reaches `@GET @Path("{id}")` when the class also has `@POST @Path("new")`, where the specification answers 405. A 405 lists the methods of all candidates, plus `HEAD` where there is `GET`, and `OPTIONS`; `HEAD` falls back to `GET`; `OPTIONS` is answered with the list as `text/plain` and in `Allow` (and `Accept-Patch` where there is `PATCH`). Two survivors that compare equal give a warning, or a failure with `resteasy.fail.fast.on.multiple.resources.matching` |
| R5 | `specimpl/ResteasyUriInfo` | The path that is matched is the **encoded** path with matrix parameters removed and, when it has none, without a trailing `/`. This class does not normalize by RFC 3986; whether anything before it does is experiment 5's |
| R6 | `ServerResponseWriter.getDefaultContentType` | The media type of a response by 3.8: the type matching chose; the method's `@Produces`, else the class's, else the writers' (`*/*` for a writer without `@Produces`); `application/octet-stream` when only `*/*` or `application/*` remains; 406 otherwise |
| R7 | `ExceptionHandler.handleException`, `DefaultExceptionMapper` | A mapper registered for the exception's exact class is tried first. A `ClientErrorException` goes to a mapper, else to RESTEasy's own answer; a `WebApplicationException` whose response has an entity is answered with it, otherwise a mapper, otherwise its response (the code's comment quotes JAX-RS 2's wording); RESTEasy's `Failure`s and `ApplicationException` (which wraps what `Method.invoke` throws) have their own paths. Last comes the default mapper: the response of a `WebApplicationException`, else **500 with the exception's message as entity** in 7.0.5, which 7.0.6 removed (K26) |
| R8 | `resteasy-cdi/CdiConstructorInjector` | A resource class or provider that is a bean is obtained per use by `getBeans(type)`, `resolve` and `getReference`, with a new creational context each time; for a normal scope that is a client proxy |
| R9 | `resteasy-core` jar listing | The mock dispatcher (`MockDispatcherFactory`, `MockHttpRequest`, `MockHttpResponse`, K14) is in `resteasy-core` itself: experiment 5 can ask RESTEasy without a server |
| R10 | the local Coursier cache | RESTEasy 7.0.5's jars (`core`, `core-spi`, `cdi`, `client`, `client-api`, `undertow`, `undertow-cdi`) and Undertow's (`undertow-core` 2.4.3, `undertow-servlet` of undertow-ee 2.0.2) are there, from the application's and Servlet's S0 builds: the comparison runs from the cache, with sbt's offline mode, and downloads nothing |
| R11 | `resteasy-client-api/ResteasyClientBuilder` | `disableTrustManager()` turns certificate checks off (M28) |

## 13. The application's resource classes, by what each needs

From E-RS7 (`docs/evidence/E-RS7-resource-needs.txt`, its script beside it), at `7ea314cd`. A need is read from
annotations and written types, and assigned the first phase of 18.2 that gives it.

| # | Need | Phase | Methods | Classes |
|---|---|---|---|---|
| A1 | Matching, the model, a result as JSON or 204 | RS1 | 486 | 117 |
| A2 | A policy annotation read from the model (`@AdminOnly`, `@Public`, `@MembersOnly`) | RS1 | 475 | 112 |
| A3 | A path parameter of a described class through a `ParamConverterProvider` (an entity loaded by its id, or an enum) | RS1 | 220 | 72 |
| A4 | `@BeanParam`, bound through the constructor | RS1 | 68 | 50 |
| A5 | A path parameter of a built-in type | RS1 | 32 | 23 |
| A6 | A `Response` result | RS1 | 12 | 8 |
| A7 | `@QueryParam`; and one with `@DefaultValue` | RS1 | 7; 1 | 5; 1 |
| A8 | An explicit `@HEAD` | RS1 | 3 | 3 |
| A9 | The JSON tree as entity or result | RS2 | 20 | 10 |
| A10 | A result in a media type other than JSON (images, audio, video, PDF, markdown, calendar) | RS2 | 19 | 10 |
| A11 | A form | RS2 | 1 | 1 |
| A12 | A body that is not JSON (uploads, reports of the browser) | RS3 | 10 | 8 |
| A13 | A result written by the mapper with the method's view (`@EntityGraph` today) | RS5 | 374 | 104 |
| A14 | `PreparedChange[T]` from the path id and the body | RS5 | 102 | 68 |
| A15 | An entity read by the mapper | RS5 | 33 | 23 |

No resource method of the application uses `@HeaderParam`, `@CookieParam` or `@MatrixParam` any more; E-RS1's 18
header parameters were in the client traits. **By the last phase a class needs, 3 classes are served by RS1, 7 more by
RS2, 2 more by RS3, and the other 105, with 460 of the 486 methods, by RS5**: nearly every class writes its result
through the mapper. So no feature of the application can move before the mapper's glue is there, which is what 18.2
plans (the pilot is RS7), and experiment 7 is the one whose result decides most of the application's way.

E-RS7 also lists 58 pairs of methods in one class whose templates have the same depth and differ in a literal against
a variable segment (`GET /courses/mine` and `PUT /courses/{id}`). Under the specification the literal wins whatever the
HTTP method; under RESTEasy the HTTP method is filtered first (R4). They are experiment 5's corpus from the
application, with the class and method templates of all 486 methods (`rs0/exp5/corpus/app.json`).

## 14. Corrections for draft 0.4

| # | Where | Change | From |
|---|---|---|---|
| C14 | 6 | The algorithm with 3.7.3's details and 3.7.2's step-1 filter; "which RESTEasy follows by default" replaced by the four points where it does not, each a recorded difference once experiment 5 has measured it | M17, R1, R2, R4 |
| C15 | 7.4 | Writer interceptors run by ascending priority (C1 reached 11.4 only) | M22 |
| C16 | 7.5 | The response's media type by 3.8 | M23 |
| C17 | 7.6 | The rule for a `WebApplicationException` marked as RESTEasy's reading, with the specification's wording beside it and the application's mapper as the reason | M25 |
| C18 | 7.3 | Readers: those for the request's type, then `isReadable`, then priority; no `Content-Type` is read as `application/octet-stream`. Writers: generic-type nearness first, then media type | M21 |
| C19 | 7.2 | The converter's order with the specification's enum rule (`fromString` for an enum); `parse` marked as this project's; a `WebApplicationException` thrown by a converter answered as it is; a form parameter that does not convert is 400 | S32, M20 |
| C20 | 7.1 | Stage 2's answers include an automatic `OPTIONS` and `HEAD` by `GET` (3.3.5); the mapped response's filters are the method's if one was matched, else the global ones (6.7.1) | S41, S66 |
| C21 | 9.5 | What replaces the servlet pluggability of 2.3.2: no servlet named after a class, no `web.xml`, `@ApplicationPath` + `/*` | S27 |
| C22 | 4.1 | The remark on Jersey without (k): it is not a source of this project | M15 |
| C23 | 2.1, 6 | RESTEasy's match cache is on by default | R3 |
| C24 | 7.2, 12.3, Q-RS7 | The specification announces the end of `@Context` and `ContextResolver` (1.1.1); Q-RS7's recommendation follows that direction | S81 |
| C25 | 9.3, 10.4, 18.3 | Constructor-only injection is the opposite of 11.2.8's portable form; recorded among the differences | S78 |
| C26 | 7.5, 8.3 | An `AsyncResponse` that times out without a handler gives 503 | S68 |
| C27 | 7.4 | An `Application` subclass with a binding annotation binds those providers globally | S64 |
| C28 | 13, 18.1, 18.3 | The comparison runs from the local cache (R10); the question of a download is not needed for it | R10 |
| C29 | 18.3 | "Known already" grows by the matching points of R1, R2 and R4, and by RESTEasy 7.0.5's message in a 500 (R7) | R1 to R7 |
| C30 | 2.2 | The counts at `7ea314cd` beside those of `38b80ce8`: 117 resource classes and 486 methods without the client traits; no header, cookie or matrix parameter on the server | A1 to A15 |

## 15. Not read (part 2)

* Chapter 9, server-sent events, and 3.5.2's multipart beyond its requirement: later (Q-RS9).
* RESTEasy's `SynchronousDispatcher`, `ResourceMethodInvoker`, `MethodInjectorImpl`, `InjectorFactoryImpl`,
  `ResteasyProviderFactoryImpl` and `ResteasyCdiExtension` beyond what E-RS2 read (K1 to K16). 18.1 asks for them in
  full; what the server's design takes from them is in E-RS2 and above, and the rest is read where RS2 (providers) and
  RS4 (CDI) compare with them. This is a gap of step 1, named here.
* `resteasy-undertow` and Undertow: experiment 6 measures them instead of reading them.
* RFC 3986 itself: 3.7.1 names its section 6.2.2, and experiment 5 tests the three normalizations by example.
