# Differences from RESTEasy

A guide for a developer who knows RESTEasy (Jakarta REST on Java) and starts with Scala EE JAX-RS. It says what you
find again, what is missing, what is added, and where the same request gets another answer, and why. Each difference
carries the place where it is decided: a section of `docs/ARCHITECTURE.md` (cited by its number), a decision record
(ADR-RSnn), an owner decision (Q-RSnn), a reading of RESTEasy's source (R1 to R7, K1 to K31 in `docs/MATERIAL.md` and
`docs/evidence/E-RS2-readings.md`), a finding of a phase (F-RSn-m) or a change (Cnn).

State: 2026-12-08. Phases RS0 to RS7 are built and the API of 1.0 is frozen under `apiCheck` (RS7); 1.0.0 is the
family's release, which the owner publishes. `master` builds 1.1.0-SNAPSHOT: what it adds or changes is marked "since
1.1" and carries the stack plan's id (A-RS1 to A-RS7; DR-40 to DR-43). "RESTEasy" means RESTEasy 7.0.5.Final, which
implements Jakarta REST 4.0 as this project follows it (2.1).

**How the differences were found.** Three corpora send the same requests to both servers, and a fourth the same calls
through both clients' proxies; each fails on any difference that is not listed with its reason (18.3), so this
document's list of behavior is complete for what they send:

| Corpus | What it sends | Alike | Kept differences | Where |
|---|---|---|---|---|
| Experiment 5 (RS0) | Matching: the specification's examples, edge cases and one request per resource method of the application (486), 2103 requests | 2038 | 65: the five of section 4.2 and the ties of DR-3 | `docs/rs0/exp5.md` 4, `rs0/exp5/compare.mjs` |
| RS2's corpus | Providers, filters, interceptors, mappers, variants, preconditions, the response builder: 78 requests | 66 | 12 | `docs/rs2/report.md` 4, `spikes/resteasy-compare/server-compare.mjs` |
| RS6's corpus | Resources, negotiation, parameters, the constructor, results, exceptions, bodies, `AsyncResponse`, streams, a reader's exceptions: 114 requests | 68 | 46, by 14 reasons | `docs/rs6/report.md` 2, the same script |
| CL2's calls (RS6) | The client's proxies: paths, queries, forms, headers, cookies, matrix parameters, entities, media types, every method: 28 calls through the same traits, to one recording server | 22 | 6, by 4 reasons | `docs/rs6/report.md` 2.2, `spikes/resteasy-compare/client-compare.mjs` |

RESTEasy's server runs there on its mock dispatcher, without a server; where the mock behaves otherwise than RESTEasy
on a container, the list says so. The proxies' calls go over sockets to one recording server (4.9). What the servlet
adds is checked by replaying the whole server conformance program through the REST servlet on Servlet's test kit
(4.8).

Markers: **[V]** verified against RESTEasy by a corpus, **[D]** a decision of this project, **[E]** experimental.

## 1. The picture in one paragraph

Scala EE JAX-RS is Jakarta REST's programming model in Scala 3 types, for the JVM, a native image and Node.js
(JavaScript and WebAssembly), and a client for the same platforms and the browser. You write resource classes with
`@Path`, `@GET`, `@Produces` and the parameter annotations, providers with `@Provider`, `ExceptionMapper`, filters and
interceptors with name binding, as in RESTEasy. What RESTEasy gets from scanning and `java.lang.reflect` comes from
Scala EE Reflection's descriptors made at build time; the resource model is built and checked once at deployment, and
a deployment with a problem does not start (9.4). Every extension point that may need to wait has a counterpart that
returns a `Future`, because on Node.js nothing can block (8.2). The servlet adapter deploys an application on Scala EE
Servlet's container; with CDI the resource classes and providers are beans and request-scoped beans follow a request
across the turns it waits in (12.3).

```scala
@Path("widgets")
class Widgets(store: WidgetStore):                       // the primary constructor is the injection point
  @GET @Path("{id}") @Produces("text/plain")
  def get(@PathParam id: Int): Option[String] = store.name(id)   // None is 204; the name comes from the declaration

  @GET def list(@QueryParam page: Option[Int], @QueryParam @DefaultValue("10") limit: Int): Seq[String] = ...
```

## 2. What you find again

* The annotations of Jakarta REST by their names, in `com.anjunar.scalaee.rs`: `@Path`, the HTTP methods, `@Produces`,
  `@Consumes`, the parameter annotations with `@DefaultValue` and `@Encoded`, `@BeanParam`, `@Context`, `@Provider`,
  `@NameBinding`, `@PreMatching`, `@ApplicationPath`, `@Suspended` (10.2).
* The extension points by their names: `MessageBodyReader`, `MessageBodyWriter`, `ReaderInterceptor`,
  `WriterInterceptor`, `ContainerRequestFilter`, `ContainerResponseFilter`, `ExceptionMapper`, `ParamConverterProvider`,
  `DynamicFeature`, `Feature`; with `@Priority` for the order (10.3).
* `Response` and its builder, `UriBuilder`, `UriInfo`, `HttpHeaders`, `Request` with variants and preconditions,
  `SecurityContext`, `ResourceInfo`, `AsyncResponse`, `StreamingOutput`, `GenericEntity`, `MediaType`, `EntityTag`,
  `CacheControl`, `NewCookie` (10.1). Jakarta's exceptions by their names (10.6).
* Matching by Jakarta's algorithm (3.7.2), which RESTEasy leaves in five points (section 4.2); content negotiation by
  3.8 with `q` and `qs`; the 404, 405, 406 and 415 answers, `HEAD` from `GET` and `OPTIONS` from the model.
* A resource method may return `Unit` (204), a value, `Response`, or a `Future` of them, as RESTEasy's
  `CompletionStage`; `AsyncResponse` with timeouts, handlers and `cancel`. **[V]** for the answers.
* The client API: `ClientBuilder`, `Client`, `WebTarget`, `Invocation.Builder`, `rx()`, client filters and
  interceptors, and proxies over annotated traits as RESTEasy's `ProxyBuilder` makes them (11.2, 11.3).

## 3. What you no longer find, and what is added

**Not here** (10.4, 3.2): `@Context` on fields and setters and every injection but the constructor's (CDI's);
`ContextResolver`; `Application.getSingletons`; `RuntimeDelegate` and the API's service lookups; XML, JAXB, JSON-B,
Jackson, `Source`, `DataSource`, `File` and image providers; EJB and managed beans; `@RolesAllowed` and the container's
authentication (security is a seam, the application's filter sets `SecurityContext`, Q-RS10); of the client API
`AsyncInvoker`, `InvocationCallback`, `CompletionStageRxInvoker` and the executor and SSL settings (TLS is the engine's).
Sub-resource locators and multipart come after 1.0 **[D]** (Q-RS9, N-RS8). `Sse`, `SseEventSink`, `SseBroadcaster` and
`SseEventSource` are replaced by a result type since 1.2 (DR-51).

**Added** (10.7, 8.2, 11.3): the public resource model (`ResourceModel`, `ResourceMethod`, `ResourceParameter`);
parameter binders, a provider that supplies a parameter from the whole request; the counterparts that wait,
`AsyncContainerRequestFilter`, `AsyncContainerResponseFilter`, `AsyncParamConverter`, `AsyncParameterBinder`,
`AsyncMessageBodyReader` and `AsyncWriterInterceptor`, whose results are `Future`s; validation at deployment and the
deployment's report; a parameter's name taken from its declaration (`@PathParam id: Int`, as RESTEasy's own
`org.jboss.resteasy.annotations.jaxrs.PathParam`); problem details (`application/problem+json`) in `-json`; the JSON
mapper's views and prepared changes in `-json-mapper`; validation of an entity in `-validation`; the test kit with an
in-memory floor and a client in the same process. Experimental, outside the API freeze **[E]** (Q-RS16): calling a
resource method outside HTTP (`ResourceInvoker`) and typed links (`Links.to[C](_.m(args))`).

**Added in 1.1** (`docs/ARCHITECTURE.md` 7.1, 7.4, 11.2): `@ReadsEntity` on a request filter that reads the body
(DR-40); `RequestCompletion`, a stage before the response is written that may replace it and an end stage once per
request, and `ContainerRequestContext.resourceInfo` in a request filter, for a unit of work (A-RS2); `java.util.Optional`,
`java.util.List` and `java.util.Set` parameters, and `java.time`'s types through `scala-ee-jax-rs-time`'s
`JavaTimeParameters`, which RESTEasy does not convert either (A-RS4); in the client, `connectTimeout`, `proxy`,
`maxResponseBytes`, `close`, `target(Link)` and `invocation(Link)`, `Link` with `Response.links`, and a proxy's
parameters through the client's `ParamConverterProvider`s (A-RS3); the test kit with CDI's request context (A-RS6);
a resource class's `@Path`, media types and name bindings from a trait it implements, so that one trait declares a
service for the server and a client (A-RS8, DR-44); `@BeanParam` in a client's call (A-RS9, DR-45); deferred calls
of such a trait, written without `Future`, and their bean with CDI (A-RS10, DR-46); a body beside a parameter of its
type applied to the stored object that parameter names (A-RS11, DR-47).

**Scala's types for Jakarta's** (10.1): an `Option[T]` parameter is absent as `None`, a `Seq`, `List`, `Set` or
`Vector` as empty; a result of `None` is 204, as RESTEasy's `null`; `Future[T]` where RESTEasy has
`CompletionStage<T>`; Reflection's `Type` and a `Seq` of annotations where Jakarta passes `Class`, `Type` and
`Annotation[]` side by side.

## 4. The same request, another answer

Each entry: what happens here, what RESTEasy does, and why. The number of requests is the corpora's count.

### 4.1 Deployment and the model

* **DR-1 Discovery.** The classes come from Reflection's registry, listed by CDI's extension or by the builder, never
  by scanning a class path (9.1). **[D]**
* **DR-2 Injection by the constructor only.** A resource class takes its dependencies and its request values in its
  primary constructor; fields and setters are never injected (9.3, C25). RESTEasy injects fields. **[D]**
* **DR-41 `@Context` on a provider's field or setter is a deployment problem** (since 1.1, A-RS5; 9.4). A provider is
  made once, so nothing per request could be injected into it; it gets the request's context types through the context
  its method is given, and its dependencies through CDI's `@Inject`. RESTEasy injects a proxy into such a field. In 1.0
  the annotation was ignored without a word. **[D]**
* **DR-44 A class takes `@Path` from the trait it implements, and two paths fail the deployment** (since 1.1, A-RS8;
  5.3). A concrete class is a resource class when it declares `@Path` or inherits it from a base class or a trait, a
  parent trait's too; its `@Produces`, `@Consumes` and name bindings come from the same view, its own first. Two
  different paths among them, on two traits or on the class and its trait, are a deployment problem. RESTEasy looks at
  the class, then at its direct interfaces, then at its superclass, takes the first `@Path` it finds without a word,
  and does not look at an interface's parent (`AnnotationResolver.getClassWithAnnotation`); Jakarta REST inherits no
  annotation of a class (Spec 3.6). **[V]**
* **DR-3 Ambiguity fails the deployment.** Two resource methods that no request can tell apart are a deployment
  problem, a shadowed template a warning in the report (6, C32). RESTEasy warns at the request (RESTEASY002142) and
  takes the later declared method (experiment 5, four requests). **[V]**
* **DR-4 A companion's `parse` converts a string** (C19, rule 3), after `valueOf`, `fromString` and a constructor of
  one `String`. RESTEasy refuses such a class at deployment (RESTEASY003876), so its requests never reach it (three
  requests). **[V]**

### 4.2 Matching

All five are experiment 5's, measured on 2103 requests; the application's own 486 are answered alike.

* **DR-5 The best template only** (3.7.2, 2(h)). A class's literal template comes before its variable one, and only
  the best matching template's methods compete in step 3. RESTEasy lets every matching template of the class compete,
  filters by HTTP method first and sorts by the media types before the template (R4): `GET /c/new` on a class with
  `@POST @Path("new")` and `@GET @Path("{id}")` is 405 here and calls the `{id}` method in RESTEasy; `GET /widgets/count`
  beside `@GET @Path("{id}") @Produces("text/plain")` calls `count` here and is 404 in RESTEasy when `count` does not
  convert to the `{id}`'s `Int` (52 requests in experiment 5, nine in RS6's corpus). The deployment's report names
  every literal template that shadows a variable one before a request is made. **[V]**
* **DR-6 RFC 3986's normalization** before matching (3.7.1): `%7E` is `~`, dot segments are removed, a percent-encoded
  non-ASCII character matches its template. RESTEasy matches the encoded path as it comes (R5; five requests). **[V]**
* **DR-7 A reluctant default group** (3.7.3): `{name}.{ext}` on `a.b.c` gives `a` and `b.c`; RESTEasy's group is greedy
  and gives `a.b` and `c`. And the number of capturing groups is the secondary sort key, which RESTEasy never sets (R1;
  two requests). **[V]**
* **DR-8 Step 1's filter** (3.7.2, 1(d)ii): a literal class template without sub-resources does not take a path that
  only a class with a variable can serve. RESTEasy skips the filter and takes the first class that matches (R2; one
  request). **[V]**
* **DR-9 Ties in 3.8 go by the client's order, then the server's** (D9): `Accept: application/json, application/xml`
  on `@Produces({"application/xml", "application/json"})` gives JSON here and XML in RESTEasy, and
  `Accept: text/plain, application/json` on `@Produces("application/json", "text/plain")` gives text here (one request
  in experiment 5, one in RS6's corpus). **[V]**
* **DR-39 Servlet 6.1's canonical path** (Servlet 6.1 3.5.2, steps 6 and 10; RS7): an empty segment is removed before
  matching, but for the last, so `/w//1` is `/w/1`; a segment that is `.`, `..` or empty and carries parameters
  (`..;x`, `.;`, `;x`) is refused with `400` that names it. RESTEasy matches the empty segment and answers `404`
  (experiment 5), and keeps `..;x` as a literal `..` that a template variable can capture. Servlet's container does the
  same after its parser review (its F-2 and F-4, whose fixes the owner released on 2026-12-08), so a container filter
  and the match see one path; a matrix parameter on any other segment stays readable (`/admin;m=1/users` reaches
  `admin/users`). **[D]**

### 4.3 Parameters

* **DR-10 Required parameters** **[D]** (ADR-RS11, Q-RS14). A parameter that is not an `Option`, a collection or given
  a `@DefaultValue` must be in the request, or the answer is 400 with a message. RESTEasy passes `0` or `null` to the
  method: a missing `limit` that silently becomes 0 is the trap this avoids (four requests: a query parameter, a
  header, a cookie, a form field). **[V]**
* **DR-11 A value converts or it is the client's error** (7.2). A `Boolean` is `true` or `false` in any case, a `Char`
  one character. RESTEasy takes `Boolean.valueOf`, which reads `yes` as `false`, and passes `null` for a `Character` it
  cannot convert (two requests). **[V]**
* **DR-12 The runtime says what failed.** A parameter that does not convert gets the status RESTEasy gives too (404
  for a path, query or matrix parameter, 400 for a header, a cookie or a form field; Spec 3.2), with a plain-text
  message that names the parameter, the value and the type: `the query parameter 'n': 'x' does not convert to Int`.
  RESTEasy answers without an entity and logs (eleven requests). The message carries only what the client sent and the
  parameter's declared type (14). **[V]**
* **DR-13 `UriInfo.path` has no leading slash**: relative to the base URI, as its documentation says and Jersey does
  (`made/5`). RESTEasy starts it with a slash (`/made/5`; two requests). **[V]**

### 4.4 Entities and negotiation

* **DR-14 3.8 with the writers** (F-RS2-2). A type from `Accept` that no writer of the entity writes is never chosen:
  `Accept: application/json` for an `Int` is 406 here. RESTEasy chooses the type and fails with 500, "Could not find
  MessageBodyWriter" (one request in RS2's corpus, one in RS6's). **[V]**
* **DR-15 The declared type is written** (7.5, F-RS2-3): a method declared to return `Shape` that returns a `Circle`
  is written by the `Shape` writer, and so is a `GenericEntity[Shape]`. RESTEasy takes the run-time class in both
  (two requests). It is what lets `Seq[BlogPost]` be written as that. **[V]**
* **DR-16 No wildcard as a `Content-Type`.** A value resumed through `AsyncResponse` without a type is
  `application/octet-stream` by 3.8. RESTEasy sends `Content-Type: */*`, which is no media type (RFC 9110 8.3; three
  requests). **[V]**
* Alike, against what RS4 expected (F-RS4-10): a `String` from a method without `@Produces` is
  `application/octet-stream` when the client accepts anything, in RESTEasy too, and so is a `Response` whose entity
  has no type (RS6's corpus: 21 requests of the first kind, 2 of the second). And the
  charset is the server's response rule for text types, RESTEasy's own (F-RS2-1). **[V]**

### 4.5 Exceptions and error answers

* **DR-17 A body that does not read is 400** (7.3, F-RS2-4, F-RS5-1). What a reader throws goes to the exception
  mapper for it first, as in RESTEasy; a `WebApplicationException` is answered as it is; anything else, an
  `IOException` and a number that does not parse included, is 400 with a message that names the type, not the
  exception's text. RESTEasy answers 500 with the exception's message (two requests in RS2's corpus, two in RS6's).
  **[V]**
* **DR-18 An unmapped exception is 500 without an entity** (7.6, Spec 3.3.4), and it goes to the floor's error report.
  RESTEasy 7.0.5 writes the exception's message as the entity, which may say more than an answer should (R7; 7.0.6
  stopped doing it, K26). The same for a `Future` that fails and an `AsyncResponse` resumed with an exception (one
  request in RS2's corpus, four in RS6's). **[V]** Since 1.1 its 500 passes the response filters, with the method's
  bound ones where one was matched, as RESTEasy runs them, so that a unit of work opened in a request filter meets its
  end (A-RS2); the entity stays empty.
* **DR-19 A mapper that throws** gives 500 without an entity and is reported; RESTEasy throws to the container (7.6;
  one request). **[V]**
* **DR-20 A header that does not parse is the client's error**: an `Accept` or a `Content-Type` that is no media type
  is 400 with a message (RFC 9110 12.5.1, 8.3). RESTEasy fails with 500 or throws to the container (two requests).
  **[V]**

### 4.6 Preconditions and variants

All RS2's, by RFC 9110 and RFC 4647 where RESTEasy differs from them (F-RS2-5, F-RS2-6); five requests. **[V]**

* **DR-21 Language ranges by RFC 4647's basic filtering** (3.3.1), as Jersey: `Accept-Language: fr, de-CH` does not
  match the variant `de`, and the answer is 406. RESTEasy matches the prefix.
* **DR-22 `If-None-Match` compares weakly** (RFC 9110 13.1.2): `W/"v1"` matches `"v1"`, 304. RESTEasy compares
  strongly, 200.
* **DR-23 A 304 carries the tag a 200 would** (15.4.5), not `Last-Modified`. RESTEasy sends neither.
* **DR-24 A 412 carries the entity tag** where there is one; RESTEasy sends `Last-Modified` (RFC 9110 asks for
  neither).
* **DR-25 `If-Modified-Since` is ignored when `If-None-Match` is present** (13.2.2): 200 where RESTEasy answers 304.

### 4.7 Methods, waiting and streams

* **DR-26 `OPTIONS` answers with `Allow` and no body** (RFC 9110 9.3.7). RESTEasy also writes the methods as a
  `text/plain` body (R4; one request). **[V]**
* **DR-27 A stream that fails before anything is committed is 500** (8.5): the response buffer holds what a
  `StreamingOutput` wrote until it is full or the stream ends. RESTEasy's mock has no buffer and commits at the first
  byte, so it answers 200 with the byte; on a container RESTEasy's answer depends on the container's buffer (one
  request; the mock's trait, not a decision against RESTEasy). **[V]**
* `HEAD` answers the `GET`'s headers with its `Content-Length` and no body, as RESTEasy on a container (F-RS4-8, fixed
  in `4b49fa2`).
* **DR-48 A form has 1,000 fields at most** (since 1.1; 7.3), or as many as `RestApplication.MaxFormFields` says; one
  with more is 400. A `BigInt` or `BigDecimal` of a parameter or of a `text/plain` entity is read from 4,096 characters
  at most, with an exponent for 1,000 zeros at most. RESTEasy leaves the first to the container and has no second. **[V]**
* **DR-49 A change is read from JSON only** (since 1.1; 12.4): a body for `PreparedChange[T]`, or for a stored object
  with the document applied, is 415 unless its `Content-Type` is a JSON type, also where the method has no `@Consumes`.
  The application's converter for RESTEasy read whatever the body was called. **[V]**
* **DR-40 A request filter reads the body only where it says so** (since 1.1, A-RS1; 7.4). The body is read before a
  resource method's request filters only where one of them carries `@ReadsEntity`, before the `@PreMatching` ones
  where one of those does; any other filter may replace the entity stream but reading it throws an
  `IllegalStateException` that names the annotation. RESTEasy gives every filter the container's stream, unread, and a
  filter that reads it leaves nothing for the method unless it puts a copy back. Here a filter can refuse an upload
  without waiting for it, and an `InputStream` parameter reads as the client sends behind any filter that does not
  read. In 1.0 the body was read whole before any filter. **[D]**
* **DR-28 Stages that wait run in turns** (8.1, 8.2): a request that waits holds no thread, and two requests'
  stages interleave in any order without seeing each other's request-scoped state (RS3, `interleaving`; with CDI
  `cdi-every-order`, 252 orders each). RESTEasy suspends a request on a thread of the container. Not a difference in
  any answer. **[D]**

### 4.8 Through the servlet

`servletCheck` replays `server-tests` through the REST servlet on Servlet's test kit, on four hosts, and lists what
differs from the in-memory floor in `servlet-tests/golden/replay.log` (`docs/rs5/report.md` 7). The differences are
the container's, as they would be with RESTEasy on Undertow:

* **DR-29 Outside the application's path the container answers**: its own `404 Not Found` page with a text body, where
  the runtime's 404 inside the path has none (F-RS4-9). Two forms of 404 from one server, as with any servlet
  container.
* **DR-30 A failure after the commit is reported twice**: the adapter's report (7.6) and Servlet's error listener each
  hear the exception that aborts the turn, and the client gets the head and then the cut connection (F-RS5-12).
* **DR-31 A request target the container refuses never reaches the application**: Servlet's container answers `400`
  to a path or query with a `%` not followed by two hex digits, a path whose escapes decode to bytes that are not
  UTF-8, `%00`, an encoded slash, a character outside ASCII, or `..` above the root. The in-memory floor hands such a
  request to the runtime, which matches the raw path and answers `404` or `405`, or the resource's answer when the bad
  escape is in a query value no parameter reads. Of `rs6-hardening`'s 4000 requests, 922 differ this way and no other
  (272 and 242 with a `%` that is no escape in the path and in the query, 181 with an encoded slash, 89 with `%00`, 75
  outside ASCII, 41 with `..` above the root, 22 not UTF-8). What RESTEasy answers there depends on its container's
  settings and was not compared.
* The container writes `Content-Type` before the fields the application set, and its response buffer, not the floor's,
  decides how many writes a streamed body takes. Neither changes an answer.

### 4.9 The client

The client follows Jakarta's client API with `Future` as the one asynchronous form (11.2) and makes proxies over
annotated traits (`@RestClient`), planned and checked when the trait is first used, or at the container's start with
CDI (11.3). On the JVM a proxy blocks where the method's result is not a `Future`, as RESTEasy's does; in a browser
and on Node.js every method returns a `Future`.

CL2's comparison (18.3; `docs/rs6/report.md` 2.2) sends the same 28 calls through the same traits, RESTEasy's proxies
on Apache HttpClient and this project's on the JDK's `HttpClient`, to one recording server, and compares the method,
the target as sent, the headers and the body: 22 alike, 6 kept by the four reasons DR-32 to DR-35. The headers each
engine adds for the connection (`Host`, `User-Agent`, `Content-Length`, Apache's `Connection: Keep-Alive`) are left
out. Only the JVM was compared; in a browser `fetch` decides those headers and refuses `Cookie` (11.3).

* **DR-32 A path parameter's value is one segment**: every character outside RFC 3986's unreserved ones is
  percent-encoded, a `/`, `;`, `:`, `@` and the sub-delimiters too, so the value reaches the server whole. RESTEasy's
  proxies resolve the template with `encodeSlashInPath` only where the parameter carries `@Encoded`
  (`PathParamProcessor`) and leave sub-delimiters, `:` and `@` as they are: `a b/c` arrives as two segments, and in
  `a+b:c@d!$&'()*,;=` the `;` starts matrix parameters. A server that refuses an encoded slash, as Servlet's container
  does unless told otherwise (DR-31), answers `400` to such a value. **[V]**
* **DR-33 A query value's space is `%20`, and `?` is encoded**: RESTEasy writes `+` and leaves `?`. A server reads
  both alike. **[V]**
* **DR-34 A form value's space is `%20`**: RESTEasy writes `+`; `application/x-www-form-urlencoded` reads both as a
  space. **[V]**
* **DR-35 The cookies go in one `Cookie` header**, joined by `; ` (RFC 6265 5.4); RESTEasy sends one header per
  cookie. **[V]**
* **DR-36 An entity without `@Consumes` is sent as JSON**: RESTEasy's proxy builder refuses the trait ("You must define
  a @Consumes type…") unless it is given `defaultConsumes`; the comparison gives it JSON. **[V]**
* **DR-37 A comma list in one string is split on a trait as on a resource**: `@Produces("application/json,
  text/plain")`, which Jakarta REST allows, is two media types; RESTEasy's proxy builder refuses it ("Failure parsing
  MediaType string") and takes only the array form, which the comparison gives it. **[V]**
* **DR-38 `@Context` and `@Suspended` on a client trait are problems**, one per parameter or bean's part, when the
  trait is planned (F-RS6-7); in 1.0 `@BeanParam` was one too (DR-45). RESTEasy's proxies drop a `@Context` argument and
  would send a `@Suspended` one as the entity (`ProcessorFactory`). **[D]**
* **DR-45 A bean parameter in a client's call is sent by its properties** (since 1.1, A-RS9; 11.3): the parts the server
  binds, the primary constructor's parameters and the annotated members, a nested bean's too, each read by the property
  of its name, so a constructor's parameter is read only where it is a `val`; a bean that is `null` sends nothing. A
  part without a parameter annotation, with `@Context` or `@Suspended`, or that the client cannot read, a class that
  contains itself and two values for one path variable are problems when the trait is planned. RESTEasy's proxies read
  a bean's annotated fields and `get` methods by Java reflection, leave out a `@Context` one and skip what carries no
  annotation (`FormProcessor`). **[D]**
* **DR-46 A trait without `Future` is called through deferred calls** (since 1.1, A-RS10; 11.3, 11.7):
  `target.calls[T]` and `calls(_.read(id))` send a method's call by its plan and give a `Future` on every platform, for a
  trait with `@Path` and no `@RestClient`, the one its server implements; with CDI every such trait's calls are a bean
  `DeferredCalls[T]`. RESTEasy has no such call: its proxies of a synchronous method wait, and MicroProfile Rest
  Client's asynchronous methods return a `CompletionStage` in the trait itself. **[D]**
* **DR-47 A body beside a parameter of its type changes the stored object** (since 1.1, A-RS11; 10.7, 12.4): with the
  JSON mapper's feature and a loader for its type, an entity parameter in a method with exactly one path or query
  parameter of the same type is the stored object that parameter names with the document applied, under strict input
  rules; a stale document is 409. RESTEasy reads a body into a new object whatever the other parameters are, and its
  `ContextInjector` sees one parameter only. **[D]**
* **DR-42 A proxy's parameter needs a conversion** (since 1.1, A-RS3; 11.3): a registered `ParamConverterProvider`'s
  `toString`, else a built-in type or an enum's case name, alone or in `Option`, a Scala collection,
  `java.util.Optional` or a `java.util` collection. Any other type is a problem when the trait is planned, which names
  `ParamConverterProvider`; RESTEasy's proxies send any object's `toString`. Since 1.1 the mapper's feature converts an
  object of a class with an identity to that identity (A-RS12), which the server's `EntityLoader` reads back. In 1.0 the rule was the same with fewer
  types: `String`, `Int`, `Long`, `Boolean` and `UUID`, alone, in `Option` or in `Seq`. **[D]**
* **DR-43 A response larger than the client's limit fails the call** (since 1.1, A-RS3; 11.4): with `maxResponseBytes`,
  a `ProcessingException` by its `Content-Length` before it is read, else as soon as it passes the limit; a body the
  JDK's engine streams to an `InputStream` result fails the read that passes it with an `IOException`. RESTEasy's client
  has no such limit. **[D]**
* **DR-50 A client can refuse to follow redirects** (since 1.1; 11.5): `ClientBuilder.followRedirects(false)` gives the
  redirect as the response on the JVM and on Node.js and fails the call in a browser. The default follows them;
  RESTEasy's `setFollowRedirects` is off until it is called **(src)**. **[D]**
* **DR-51 Server-sent events are a method's result** (since 1.2; 8.6, 11.8): a method returns an `EventStream[T]`, on the
  server and in a client's trait alike. Jakarta's `SseEventSink` is a `@Context` parameter of a method without a result,
  and its `SseEventSource` a class beside the client that takes an address; `EventSink`, `EventHub` and the client's
  `events` have their parts. An event's media type cannot be chosen: a `String` is text, anything else JSON. A stream
  that ends says so, and this client does not come back to it; `SseEventSource` connects again until it is closed, as
  the standard asks of a browser's `EventSource`. A client that reads too slowly loses its stream once 1,024 events
  wait for it (`RestApplication.EventBuffer`). **[D]**

## 5. Checking it yourself

```
cd spikes/resteasy-compare
$env:COURSIER_MODE = "offline"
sbt -batch "runMain rc.rs2.Rs2Compare <absolute path>/target/rs2-resteasy.log" "runMain rc.rs6.Rs6Compare <absolute path>/target/rs6-resteasy.log" shutdown
node server-compare.mjs ../../server-tests/golden target/rs2-resteasy.log
node server-compare.mjs ../../server-tests/golden target/rs6-resteasy.log
```

Each run prints every request as `same`, `kept` with both answers and the reason, or `DIFFERS`, and fails on any
`DIFFERS` and on a kept difference that no longer differs. Experiment 5's corpus: `rs0/exp5/compare.mjs`
(`docs/rs0/exp5.md`). The proxies' calls: the section "CL2's comparison of proxies" of
`spikes/resteasy-compare/README.md`.
