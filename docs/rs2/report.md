# Scala EE JAX-RS — RS2: providers

Report of RS2 (`docs/ARCHITECTURE.md` 18.2), the second phase of the server's runtime. It began on the owner's word to
go on (2026-12-07, "dann mal weiter"), after RS1 and draft 0.5. RS2 builds the providers: entity readers and writers
with the built-in ones, interceptors, filters with name binding and dynamic features, exception mappers, content
negotiation, preconditions, `Response`, `UriBuilder` and `Feature`. Its acceptance is conformance programs for
providers, filters and negotiation, and the comparison corpus against RESTEasy. This report says what was built, what
the programs and the corpus show, what RS2 found that the architecture did not say, and what draft 0.6 changes.
Committed locally; nothing is pushed or published.

Date 2026-12-07. Scala 3.9.0, sbt 2.1.2, Oracle GraalVM 25.0.4.1 (HotSpot; `native-image` with
`--exact-reachability-metadata` and no metadata file), Scala.js 1.23 (JavaScript, and WebAssembly with JSPI), Node.js
26.4.0, Playwright's Chromium for the client's browser run, Windows 11 on an Intel Core i7-14700KF. Reflection 1.0.0,
scala-ee-annotation and scala-ee-json 1.0.0-SNAPSHOT from `~/.ivy2/local`; RESTEasy 7.0.5.Final from the local
Coursier cache, offline: nothing was downloaded.

## 1. Result

| Part | Where | Result |
|---|---|---|
| The API's provider types | `api` | `Response` with Jakarta's builder, `UriBuilder`, `Feature`, `FeatureContext`, `Configuration`, `Configurable`, `RuntimeType`, `Priorities`; the container's contexts and filters, `@PreMatching`, `DynamicFeature`; the interceptor contexts, `AsyncWriterInterceptor`, `ExceptionMapper`, `Providers`; `EntityTag`, `Variant`, `CacheControl`, `NewCookie`, `GenericEntity`, `HttpDate` (2.1) |
| One selection for both sides | `common`, 1,003 lines (218 in RS1) | The registry of readers and writers with its order, the chains of interceptors around one reader or writer, the built-in providers, text through the platform's encoder (C69). The client now uses the same code; its own copy is gone (2.2, 2.8) |
| The runtime | `server`, 3,425 lines (2,514 in RS1) | Providers collected, classified and bound per method at deployment; stages 1, 3, 5's entity and 8 to 10 of 7.1; 7.6's mapping; 3.8 with the writers; variants and preconditions; the report's provider lines (2.3 to 2.7) |
| Conformance | `server-tests`, `sbt serverCheck` | **PASS**: 57 scenarios, 2,809 lines, identical to the golden files on HotSpot, in a native image and on Node.js with both backends; raw output identical to the JVM's (3) |
| The comparison with RESTEasy | `spikes/resteasy-compare`, `rc.rs2`, `rs2-compare.mjs` | 78 requests of six scenarios on RESTEasy 7.0.5's mock dispatcher: **66 equal, 12 kept differences** each with its reason, **0 unexplained** (4) |
| The client | `sbt clientCheck` | **PASS** on five hosts again, on the shared selection and chains; the test program's bundle 483.1 KiB gzip, +27.0 over RS1 (5) |
| Negative tests | scenarios `deployment-problems`, `providers-deployment` | 9.4's RS2 row, a `@NameBinding` that binds nothing, as a warning with the report's list of providers that never run; a provider that implements no provider trait; an `AsyncWriterInterceptor`, which waits for RS3; a `DynamicFeature` that registers a mapper (3) |

**Acceptance** (18.2):

* Conformance programs for providers, filters and negotiation: **met**. Seven scenarios, 158 lines, the same on four
  hosts.
* The comparison corpus against RESTEasy: **met**. Every request of the six scenarios that answer requests runs on
  RESTEasy too; every difference is either fixed here or kept with its reason, and the script fails on any other.

## 2. What is built

### 2.1 The API

Of `scala-ee-jax-rs-api`, beside what CL1 and RS1 built:

* **`Response`** is Jakarta's: `status`, `ok`, `created`, `accepted`, `noContent`, `notModified`, `seeOther`,
  `temporaryRedirect`, `fromResponse` and the builder with `entity`, `type`, `language`, `variant`, `variants`,
  `location`, `contentLocation`, `tag`, `lastModified`, `expires`, `cacheControl`, `cookie`, `header`, `replaceAll`,
  `allow`. CL1's `Response.of` is gone; the client's tests build their responses as an application does. The entity
  keeps the type it was given (`GenericEntity`) and its annotations.
* **`UriBuilder`** builds by component, encodes what a component does not allow and keeps percent-escapes and
  templates in literal text. `build`, `buildFromMap` and `resolveTemplate` encode a `/` in a value for the path, as
  Jakarta has them by default; the `FromEncoded` forms and `encodeSlashInPath = false` keep it (F-RS2-7).
* **Features**: `Feature.configure(FeatureContext)`, whose registrations count only where it answers true;
  `Configuration` with the properties of the `Application` and of the features, and `RuntimeType`.
* **The container**: `ContainerRequestContext` and `ContainerResponseContext` with Jakarta's members in Scala types
  (method, URI info, headers, cookies, acceptable types and languages, entity stream, properties, security context,
  `abortWith`, `setRequestUri`, `setMethod` before matching; status, headers, entity with type and annotations);
  `@PreMatching`, `DynamicFeature` with `ResourceInfo` and a `FeatureContext`.
* **`ext`**: the reader and writer interceptors with their contexts, `AsyncWriterInterceptor` (the client's; the
  server's comes with RS3), `ExceptionMapper`, `Providers` for `@Context`.
* **Values**: `EntityTag` with strong and weak comparison, `Variant` and its list builder, `CacheControl`,
  `NewCookie`, `GenericEntity`, `HttpDate` (RFC 9110's three forms read, the first written).

The value classes carry `@unreflected`: Reflection need not describe them, and the client's bundle grew by 59 KiB gzip
until they did (5).

### 2.2 Selecting readers and writers

`EntityProviders` in the common module holds a side's readers and writers, the application's first, then the built-in
ones, and answers per type with candidates computed once and kept:

* **Nearness** is the position of the provider's `T` among the entity type's base types, as the compiler linearised
  them, which Reflection gives; 0 is the class itself. A `T` that says nothing (`Any`, a type parameter) comes after
  all others, and a built-in provider needs a type the registry knows: an undescribed class is not written as an
  `InputStream` by accident.
* **A writer** is chosen by nearness first, then by how exactly its `@Produces` names the media type, the
  application's before the built-in ones, by priority, by registration; the first whose `isWriteable` agrees. **A
  reader** by how exactly its `@Consumes` names the type first, then by nearness and the rest (Spec 4.2.1, 4.2.2).
* **`DeclaresMediaTypes`**: an object of this project's JSON modules names its media types itself, since no class
  descriptor carries its annotations. The JSON providers write `application/json` and read `application/json` and
  `*/*`, as before.
* **The written type** (7.5) is the declared one unless it says nothing or the registry does not know its class; then
  the value's class decides.
* **The chains** (`ReaderChain`, `WriterChain`) run the interceptors in ascending priority around one reader or
  writer, with the side's properties; `missing` makes the side's failure where no reader takes the entity: 415 on the
  server, a `ProcessingException` on the client.

### 2.3 Filters, interceptors, name binding and features

At deployment the providers are collected from the application's classes, the `Application`'s instances and the
features, each with its `@Priority` (else `USER`, 5000), its place among the registrations and its descriptor. A
feature's registrations are kept only where `configure` answers true.

* **Name binding**: a binding annotation is one whose meta-annotations, as Reflection gives them, hold an instance of
  `@NameBinding`. A filter or interceptor applies to a method where its bindings are a subset of those on the method,
  its class and the `Application` (Spec 6.5.2). `@PreMatching` request filters are global and run before matching.
* **Dynamic features** are shown each method's `ResourceInfo` once and register for it alone; what they register is
  placed after every other registration, each feature's after the one before, and ordered by priority with the rest.
* **Plans**: each method's plan holds its request filters, response filters (descending priority), reader and writer
  interceptors and its readers and writers, fixed at deployment (5.5). The report prints them per route (2.7).

The pipeline runs 7.1's stages as written: the body is read before the pre-matching filters, so that they may read or
replace it; the bound request filters run before the instance is made; `abortWith` skips to stage 9 and its response
passes the response filters and the writer chain like a method's.

### 2.4 Exceptions

7.6 as written, with the order made explicit: the mappers are sorted at deployment by the depth of their exception
class (the deepest first), then by priority, then by registration, and the first whose class matches is used. A
`WebApplicationException` with an entity is answered as it is. A mapper's response passes the response filters and
the writer once. A mapper that answers `null` gives 204; a mapper that throws gives a bare 500 and the exception goes to
the floor's report, as does any exception no mapper answers (Spec 3.3.4). The runtime's own exceptions (a missing
reader, a value that does not convert) are answered with a `text/plain` message, the others with their response.

### 2.5 Negotiation

* **3.8** is applied in stage 8, and only with types a writer can write: the producible types are the method's
  `@Produces`, else the writers' for the written type, else the wildcard. A type no writer writes is not chosen, so
  `Accept: text/html` for an entity that has writers for `text/x-point` and `application/x-point+json` is 406, where
  RESTEasy chooses the type and fails with 500. An error response falls back to the first producible concrete type
  with a writer, else `application/octet-stream`.
* **The charset** (C60, refined): any response with an entity whose type is `text/*` or `application/xml*` and names
  no charset gets `charset=UTF-8`, whether 3.8 or the program chose the type, before the response filters. This is
  RESTEasy's rule as its source has it (`ServerResponseWriter.getResponseMediaType`,
  `MediaTypeHelper.isTextLike`); RS1 added it only to the types 3.8 chose (F-RS2-1).
* **Variants**: `Request.selectVariant` keeps the variants whose every named dimension is acceptable and orders them by
  the quality of the media type, its specificity, then the language's and the encoding's quality; the response gets
  `Vary` for each dimension a variant names; a language range matches a tag by RFC 4647's basic filtering, so `de-CH` does not match the
  variant `de` (F-RS2-5).
* **Preconditions** by RFC 9110 13.2.2: `If-Match` (strong), else `If-Unmodified-Since`; then `If-None-Match` (weak),
  else `If-Modified-Since` for `GET` and `HEAD`. A 304 carries the entity tag and, only where there is none,
  `Last-Modified` (15.4.5); a 412 carries the tag where there is one (F-RS2-6).

### 2.6 Entities

The built-in providers of 7.3 now live in the common module for both sides: `String`, `Array[Byte]`, `InputStream`,
`StreamingOutput`, `Form`, a `Map[String, Seq[String]]` for forms, numbers, `Boolean` and `Char` as `text/plain`. A
reader that fails with anything but a `WebApplicationException` is a 400 the client caused, with `the entity does not
read as T`; the built-in number readers fail the same way (F-RS2-4). A request without `Content-Type` is read as
`application/octet-stream`. A relative `Location` given to the builder's `location` or `created` is resolved against
the base URI; a `Location` set as a header stays as it is (F-RS2-8).

### 2.7 The report

Each route now lists its request filters, response filters and interceptors with their priorities, and what its plan
waits for. After the routes, "Providers that never run" names each filter or interceptor whose bindings no method and
no `Application` carries, with a warning. The providers' line of the deployment's header lists them by priority.

### 2.8 The client

The client's `BuiltIn` is gone: it selects readers and writers, and runs its interceptors, through the common module,
so that one rule holds on both sides. Two changes reach its users:

* `EngineRequest.body` and `EngineResponse.body` are bytes, not strings, since a body is written by writers through a
  stream and read through readers. An engine of an application's, such as Scala EE UI's held engine in its tests
  (`rest/src/test/.../Fixtures.scala`), passes bytes.
* `Response.of` is gone, as above; `Response.mediaType` is an `Option[MediaType]`.

Text request bodies carry no charset parameter, as before: the charset is the server's response rule (2.5). The first
run of `clientCheck` on the shared writers found ten lines where it had been added, and the writers add none since.

## 3. The conformance program

Seven scenarios join RS1's fifty, in `server-tests` (`Rs2.scala`, `Main.scala`):

| Scenario | What it shows |
|---|---|
| `providers-entities` | 24 requests: an application's writers chosen by media type and `Accept`, by nearness (a `Shape` writer and a `Circle` writer), by priority among equals with `isWriteable` declining; readers by `@Consumes`, a `WebApplicationException` from a reader answered as it is, any other failure 400; 415 for a type no reader takes and for no `Content-Type`; the built-in number and form readers; the charset on `text/html`, `text/csv` and `text/plain` |
| `providers-filters` | 14 requests: request filters by ascending and response filters by descending priority; `abortWith` with the response filters after it; name binding on a method and on a class; a reader interceptor, a writer interceptor, a `DynamicFeature`'s filter and interceptor; a pre-matching filter that rewrites the URI and overrides the method; 404 and 405 passing the global response filters |
| `providers-mappers` | 12 requests: the nearest mapper, a mapper for `RuntimeException` taking an `IllegalStateException`, a `WebApplicationException` with an entity answered directly, a 404 from matching and from a converter mapped, a mapper that answers `null`, a mapper that throws, an exception no mapper answers, 3.8 on a mapper's response |
| `providers-deployment` | The report with the providers per route and the providers that never run; an `AsyncWriterInterceptor` and a `DynamicFeature` that registers a mapper as problems |
| `variants` | 6 requests through `selectVariant`, with `Vary`, `Content-Language` and 406 |
| `preconditions` | 16 requests: the four conditions alone and together on `GET`, `PUT` and `DELETE` |
| `response-builder` | 6 requests: `created` with a relative, a rooted and an absolute URI and a `Location` header; `cacheControl`, `language`, `UriInfo.baseUriBuilder`; a template built with encoded values |

The check's raw output is the same on all four hosts (`docs/rs2/evidence/serverCheck-summary.txt`). Three golden
lines of RS1 changed with the charset rule (`parameters-converted`, `results`, `exceptions`: a `text/plain` or
`text/html` type set by the program now carries `charset=UTF-8`), and three of `deployment-problems` with the
wording of the entity checks and of the provider check.

## 4. The comparison with RESTEasy

`spikes/resteasy-compare/src/main/java/rc/rs2/` mirrors `Rs2.scala` with Jakarta's annotations (`Rs2.java`) and sends
the same requests through RESTEasy 7.0.5's mock dispatcher (`Rs2Compare.java`), each scenario with the same providers
registered. `rs2-compare.mjs` compares its log with the golden files: header names in lower case, headers as a
multiset, `Allow` and `Vary` as sets, `Content-Length` dropped (the mock sets none), and the mock's `Last-Modified`
(`Date.toString`) read as an HTTP date. A difference must be listed with its reason, or the script fails; a listed one
that no longer differs fails too.

Fixed after the first comparison: the charset on a type the program set (F-RS2-1), the `/` in a template value
(F-RS2-7), `Last-Modified` on a 304 that has a tag (F-RS2-6), and the built-in number reader's bare 400 (F-RS2-4).
Kept, each a decision of this project's:

| Request | Here | RESTEasy | Why |
|---|---|---|---|
| `GET point`, `Accept: text/html` | 406 | 500, "Could not find MessageBodyWriter" | 3.8 with the writers: a type no writer writes is never chosen (2.5) |
| `GET shape` (declared `Shape`, a `Circle`) | the `Shape` writer | the `Circle` writer | 7.5: the declared type is written; RESTEasy takes the run-time class |
| `GET built-shape` (`GenericEntity[Shape]`) | the `Shape` writer | the `Circle` writer | The same; RESTEasy ignores the generic entity's type here |
| `POST point`, a body the reader refuses with an `IllegalArgumentException` | 400, a message | 500, the exception's message | A body that does not read is the client's error (2.6) |
| `POST number`, `forty-one` | 400, a message | 500 | The same |
| `GET checked`, an unmapped `IOException` | 500, bare, reported | 500 with the message as the entity, the response filters run | 7.6 and Spec 3.3.4; RESTEasy 7.0.5 writes the message (R7) |
| `GET arithmetic`, a mapper that throws | 500, bare, reported | thrown to the container | 7.6 |
| `Accept-Language: fr, de-CH;q=0.5` against `en`, `de` | 406 | `de` | RFC 4647 basic filtering, as Jersey has it; RESTEasy matches the prefix (F-RS2-5) |
| `If-None-Match: W/"v1"` on `GET` | 304 | 200 | RFC 9110 13.1.2: `If-None-Match` compares weakly |
| `If-Modified-Since` after the change | 304 with `ETag` | 304 without | RFC 9110 15.4.5: a 304 carries the tag a 200 would |
| `If-Unmodified-Since` before the change | 412 with `ETag` | 412 with `Last-Modified` | Neither is required; the tag where there is one |
| `If-None-Match: "v2"` with `If-Modified-Since` after the change | 200 | 304 | RFC 9110 13.2.2: `If-Modified-Since` is ignored when `If-None-Match` is present |

Equal besides the above (66 requests): every filter, interceptor, binding and dynamic feature case; the pre-matching
rewrite and method override; 404 and 405 with the global response filters (`Allow` in another order); the mappers
otherwise, the 204 of a `null` mapper response included; the variants otherwise; `Location` resolution; the response
builder's headers; the template. Evidence: `docs/rs2/evidence/comparison.txt`, `resteasy-7.0.5.log`.

## 5. The client and its bundle

`sbt clientCheck` passes on HotSpot, in a native image, on Node.js with both backends and in headless Chromium, with
the golden files of CL1 unchanged (`docs/rs2/evidence/clientCheck-summary.txt`).

The client's test program, `fullLinkJS`, gzip (`docs/rs2/evidence/client-bundle.txt`):

| | Raw | Gzip |
|---|---|---|
| RS1 (`7c60bf0`) | 3,187.1 KiB | 456.1 KiB |
| RS2 | 3,379.8 KiB | 483.1 KiB (+27.0) |

The growth is the common module's selection, chains and built-in providers (+43 KiB raw), the API's `Response`
builder and values (+13 KiB raw), and the descriptors Reflection generates for the new API types. Before the API's
value classes carried `@unreflected` it was +59 KiB gzip. This program is a test program with the mapper, not Scala EE
UI's page: the ceiling of 477 KiB (A-RS14; UI B-UI5) is for that page, which UI5 measures. What the same change adds
to it is likely of the same order, about 27 KiB, and is measured when the client is next published to it.

## 6. Findings

**F-RS2-1, the charset is the server's response rule, not the writer's.** C60 said the writer of `String` adds
`charset=UTF-8`. RESTEasy adds it in its server's response writer to any text-like type without one, whoever chose the
type. With the writers shared, a writer that adds it changed the client's requests, which CL1's golden files send
without one (ten lines of `clientCheck`). The rule now sits in stage 8, before the response filters, for
`text/*` and `application/xml*`.

**F-RS2-2, 3.8 needs the writers.** A type from `Accept` that no writer of the entity writes should not be chosen;
otherwise the request fails late, with 500, as in RESTEasy. Stage 8 combines `Accept` with the types the writers
write, so the answer is 406. Matching stays as RS1 left it (C71).

**F-RS2-3, the declared type and `GenericEntity`.** RESTEasy writes the run-time class even for a `GenericEntity` of a
supertype. 7.5 writes the declared type, which is what lets `Seq[BlogPost]` be written as that; a recorded difference.

**F-RS2-4, a body that does not read is 400.** RESTEasy answers 500 for a reader's `IllegalArgumentException` and
for a number that does not parse. Here both are the client's error, with a message that names the type and not the
exception's text, which may say more than an answer should (14).

**F-RS2-5, language ranges.** RESTEasy's `selectVariant` lets `de-CH` match the variant `de`; Jersey and RFC 4647
3.3.1 do not. This project follows the RFC: a client that accepts any German sends `de`.

**F-RS2-6, preconditions.** RESTEasy compares `If-None-Match` strongly and evaluates `If-Modified-Since` beside it.
RFC 9110 13.1.2 and 13.2.2 say otherwise; this project follows the RFC. Its 304 carries the tag but no
`Last-Modified`, as 15.4.5 advises.

**F-RS2-7, `UriBuilder` and the slash.** Jakarta's `build`, `buildFromMap` and `resolveTemplate` encode a `/` in a
path value by default, which RS2's first version did not; the corpus found it. The same work found a Scala trap:
`sb.append(text, i, end + 1)` on a `StringBuilder` compiled, by auto-tupling, to appending a tuple's text. Both are
fixed.

**F-RS2-8, a relative `Location`.** The builder's `location` resolves a relative URI against the base URI, a leading
`/` included, as RESTEasy does; a header set by name is not touched. `Response` keeps a flag for it, since the builder
cannot know the base URI.

**F-RS2-9, a binding that binds nothing.** 9.4 lists it among the problems. It is a warning: the application works,
and the provider is simply idle. The report names it under "Providers that never run".

**F-RS2-10, the build's environment.** `SCALA_EE_UPDATE_GOLDEN` and `SCALA_EE_SKIP_NATIVE_IMAGE` are read by the sbt
server, which keeps the environment it started with: set in a shell whose sbt server already runs, they do nothing.
The golden files of RS2 were written from the JVM's raw output, which the four hosts share.

## 7. What RS2 leaves

* To RS3: the server's `AsyncWriterInterceptor` and the stages that wait; streams in and out; a failure after the
  response is committed.
* To RS4: CDI's providers as beans; the servlet adapter.
* To RS6: `docs/differences-from-resteasy.md` with the kept differences of 4 and those of 18.3.
* To Scala EE UI: the client's engine SPI takes bytes (2.8). Not published, not even to the local repository: a
  publish would break UI's test fixture until it passes bytes, and UI's page bundle is measured then (5).

## 8. Changes for draft 0.6

| Id | Section | Change |
|---|---|---|
| C81 | 7.3 | Selection as built: nearness by linearisation, then media type, application before built-in, priority, registration; readers by media type first; built-in providers only for described types; `DeclaresMediaTypes` |
| C82 | 7.3, 7.5 | C60 refined: `charset=UTF-8` on any `text/*` or `application/xml*` response entity without one, in stage 8 before the response filters; writers add none (F-RS2-1) |
| C83 | 7.5 | 3.8 with the writers' types, 406 for a type none writes; the fallback for error responses (F-RS2-2) |
| C84 | 7.3, 7.6 | A reader's failure other than a `WebApplicationException` is 400 with a message (F-RS2-4) |
| C85 | 7.4 | Name binding through meta-annotations; dynamic features per method; `@PreMatching` global; the body read before stage 1 |
| C86 | 7.6 | The mappers' order by depth, priority, registration; a `null` mapper response is 204 |
| C87 | 7.7 | Variants by RFC 4647 basic filtering; preconditions by RFC 9110 with their headers (F-RS2-5, F-RS2-6) |
| C88 | 7.5, 10.3 | A relative `Location` from the builder resolved against the base URI; `UriBuilder` encodes `/` in path values by default (F-RS2-7, F-RS2-8) |
| C89 | 9.4 | A `@NameBinding` that binds nothing is a warning with the report's list; an `AsyncWriterInterceptor` on the server is a problem until RS3 (F-RS2-9) |
| C90 | 4.1, 11.4 | The selection, the chains and the built-in providers in the common module for both sides; the engine SPI's bodies as bytes |
| C91 | 15.2, 17.2 | The client's test program +27.0 KiB gzip (A-RS14) |
| C92 | 18.3 | RS2's comparison corpus and its kept differences |
| C93 | 18.2, App. A | RS2 built (E-RS11); RS3 next |

## 9. Next: RS3

RS3 (18.2): asynchronous processing. `Future` results, `AsyncResponse`, the counterparts that wait, parameter binders,
streams in and out; Node.js on both backends. Acceptance: interleaving tests on the in-memory seam; the same programs on
JavaScript and WebAssembly; B-RS4.

Evidence: `docs/rs2/evidence/` (both checks' summaries, the comparison and RESTEasy's log, the bundle), 
`server-tests/golden/`, `spikes/resteasy-compare/rs2-compare.mjs`.
