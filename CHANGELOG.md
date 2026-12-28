# Changelog

## 2.0.0 (2026-12-28)

- Discover programmatic REST contracts in the resource model, client and CDI integration, with typed overloaded method and URI resolution.

* Streams of events (C173 to C177; the guide, section 5). A resource method that returns an `EventStream[T]` answers with
  server-sent events, and the same method of the contract gives a client the stream, on the JVM, on Node.js and in a
  browser: `tasks.events(_.changes()).foreach(…)`. `EventHub` tells every open stream what is published, keeps the last
  events for a client that was cut off, and says when it could not. The client connects again by itself after a lost
  connection and resumes where it was. The JSON mapper writes the events under the method's `@UseView`, and the
  deployment checks their type.
* `RestApplication.stopStreams()` cuts the open streams before a server stops, which else waits for them; `SeBootstrap`
  and the CDI module call it.
* New for who writes a floor or an engine, each with a default, so that existing ones go on as they are:
  `ResponseSink.whenWritable`, `ClientEngine.follow` and `ClientEngine.schedule`. `ResultKind` has the new case
  `Events`: a `match` over all its cases needs it.
* A type the JSON mapper cannot map fails the deployment, not the first call with a 500 (C171): the mapper's feature
  asks at the deployment for the JSON form of every result and every body the mapper would write or read, with
  everything its view reaches, generic arguments, maps and polymorphic positions included. The problem names the
  method, the member and its type, `Cards.read: the mapper cannot write its result (Card): Card.note: no JSON form for
  StringBuilder: …`, once for each cause, with the other methods that meet it. Nothing is reported where another
  writer or reader serves the type.
* The new module `scala-ee-jax-rs-json-mapper-cdi` checks the same in the build: `cdiValidate` leaves out the
  application's feature, since the mapper is injected into it, and the module lets a feature stand in for it, on a
  mapper made from the application's customizers and producers without the container. Add it beside
  `scala-ee-jax-rs-cdi`; it needs no configuration. Where the mapper cannot be made without injected dependencies, one
  line of `cdiValidate` says why, and the start checks the types.
* An application whose start used to succeed with such a type does not start any more. With the Property Policy's
  startup check, `PolicyAccess.check`, the classes below results and bodies without a view are now among those the
  mapper has bound, so a class outside the policy is reported there at the start too.

## 1.1.1 (2026-12-20)

* The client's CDI module checks no client trait and no contract when an application starts in a browser; a trait's
  bean and the first call of a contract do, whose `Future` then fails with the problems. Planning them took as long as
  the rest of the start: with the 73 contracts of an application's frontend the container starts in 143 ms instead of
  293 ms on a desktop, and in 348 ms instead of 741 ms on a processor four times slower. `cdiValidate` still checks
  them in the build, and so does every start outside a browser, a server render's on Node.js included.
* `cdiValidate` no longer reports a contract's or a client trait's parameter for want of a converter, such as an
  entity sent by its id with the JSON mapper's feature: a `ClientCustomizer` registers converters, as it registers
  readers and writers, and none runs in the validation. The start checks them.

## 1.1.0 (2026-12-13)

The stack's package A-RS1 to A-RS7 of 2026-12-08 (`docs/stack-1.1/report.md`, `docs/ARCHITECTURE.md` draft 0.14). The
API of 1.0 is kept: `apiCheck` against 1.0.0 finds no break.

* Request filters run before the body is read (A-RS1): a filter that reads it says so with `@ReadsEntity`; an
  `InputStream` parameter reads as the client sends behind any other filter (DR-40).
* The stages of a unit of work (A-RS2), as the ORM's design of it asks: `RequestCompletion` with `beforeWrite`, before
  the status and the headers go out, and `afterCompletion`, once per request; `ContainerRequestContext.resourceInfo`;
  an exception no mapper answers passes the response filters too (DR-18).
* The client (A-RS3): `ClientBuilder.connectTimeout`, `proxy` (the JDK's engine) and `maxResponseBytes` (DR-43);
  `Client.close()`; `core.Link`, `Response.links`, `ResponseBuilder.links`, `Client.target(Link)` and
  `invocation(Link)`; a proxy's parameters through the client's `ParamConverterProvider`s, enums, Java's containers
  (DR-42); an `InputStream` entity sent and a response given as a stream on the JDK's engine.
* Parameters (A-RS4): `java.util.Optional`, `java.util.List` and `java.util.Set`; the `java.time` types through the new
  module `scala-ee-jax-rs-time` (`JavaTimeParameters`), on the server and in a client's proxies.
* `@Context` on a provider's field or setter is a deployment problem (A-RS5, DR-41).
* The test kit with CDI's request context around each request's turns: `RestTestKit.serve(rest.application,
  rest.turns)` (A-RS6).
* The client's CDI module closes the `Client` bean when the container shuts down.
* Behind the REST servlet a request's properties are the servlet request's attributes, as Jakarta REST says for a
  Servlet container: a servlet filter and a REST filter see what the other sets (F-ORS-1, `ExchangeKey.Attributes`).
  A property set to `null` is removed.
* On the JSON mapper's 1.1 (`scala-ee-json` and `scala-ee-json-mapper` 1.1.0): `MappedProblems` reads problems through
  the mapper's own `Problems.fromJson` and `Problem.fromJson` (XR-RS3). An element without `code` and without
  `constraint` is no longer read as a problem with the code `invalid`.
* One API for the server and the client, the owner's decision of 2026-12-08 (A-RS8 to A-RS12, `docs/one-api/report.md`):
  a resource class takes `@Path`, its media types and its name bindings from a trait it implements, a parent trait's
  too, so that one trait declares the service and a client calls it; two different paths on one class are a
  deployment problem (A-RS8, DR-44). A client's proxy sends a `@BeanParam` as its parts, read from the bean by their
  properties, a nested bean's too (A-RS9, DR-45); two values for one path variable are a problem of the trait.
  Deferred calls: `target.calls[T]` gives the calls of such a trait, written without `Future`, and `calls(_.read(id))`
  is a `Future` on every platform, a browser's too, with an optional `Cancellation` beside the lambda; a macro takes the
  call apart where it is written. With CDI every trait with `@Path` has a bean `DeferredCalls[T]`, on the target a
  `ClientTargets` bean names (A-RS10, DR-46). With the mapper's feature a client sends an object of a class with an
  identity, as a path or query parameter, as that identity (`identityJson`), which the server's `EntityLoader` loads, so
  `@PathParam("id") post: BlogPost` is one parameter of one trait on both sides (A-RS12). A deferred call fails its
  `Future`, not its caller, for a value it cannot send. A contract's save takes the entity itself,
  `save(@PathParam("id") user: User, body: User): Future[User]` (A-RS11, DR-47): with the mapper's feature and a loader, a body beside a path or
  query parameter of its type is the stored object that parameter names with the document applied, under strict input
  rules (`JsonMapperFeature.inputRules`); other entity parameters are read new as before. `MethodBinder`: a parameter
  binder that decides with the parameter's method in view.
* A document the mapper finds `stale` (a declared version, `Builder.version`) is answered 409 with the conflict type,
  no longer 400.
* `MediaType.APPLICATION_JSON` and the other names are `final val`s, constants an annotation may name (F-C2-1).
* With the JSON mapper's 1.1, whose access control takes a turn before each call (`AccessControl.prepare`), the
  feature awaits the turn's asynchronous variant where it may wait (`JsonMapper.preparesAsync`): before the writer and
  before a merge into a loaded object, so that the Property Policy's loaders work on Node.js without a
  `CallPreparation` (Property's XR-PP-C2). A binder that cannot wait refuses a turn that waits; a loader or a check
  that waits selects the one that can.
* `cdiValidate` no longer reports what a provider with injected dependencies, which a validation bootstrap cannot make,
  would have served: a parameter no converter makes or no binder takes, an entity no reader reads, a result no writer
  writes, where the provider is of that kind and, for a reader or a writer, of a type that fits (F-C2-2). They are in
  `skippedInValidation`; the deployment at the start reports them if they are real.
* With the mapper's feature a client refuses a save under a wider view than an object's read (F-ER-1, the owner's
  decision of 2026-12-08): it remembers the view each object it read was read under, an answer or an element of one,
  and fails a call whose body, or an element of it, goes under a view that selects more (the mapper's `covers`),
  before anything is sent. An object the client made itself goes as it is.
* A client's proxy and a trait's deferred calls send a final `/` of the path as declared, as Jakarta's
  `UriBuilder.path` joins a trait's path and a method's: `@Path("{username}/cloudcasts/")` is sent as
  `/ada/cloudcasts/`, no longer `/ada/cloudcasts` (F-C4-16). A method's `@Path("/")` sends the trait's path
  with a final `/`. The server's matching is unchanged.
* From the family's security review of 2026-12-12 (`docs/stack-1.1/report.md` 13):
  * The servlet's adapter takes memory for a body as it arrives, not by its declared `Content-Length`.
  * A form has 1,000 fields at most, else 400; `RestApplication.MaxFormFields` sets another number. A `BigInt` or
    `BigDecimal` parameter or `text/plain` entity has 4,096 characters at most and an exponent for 1,000 zeros at most.
  * A body for `PreparedChange[T]` or for an entity through the mapper's feature is 415 unless its `Content-Type` is a
    JSON type, also where the method has no `@Consumes`: another site's page can send anything but JSON without a
    preflight. A client that sent such a body without a `Content-Type` has to name it.
  * `ClientBuilder.followRedirects(false)`: a client that does not follow redirects, for one that sends a token in a
    header other than `Authorization`, which every engine would send on to another origin.
* Documents (A-RS7): the stale statements of 12.7, 12.9 and 14 corrected, the requests this project received recorded
  (17.4), the guide's and `differences-from-resteasy.md`'s sections for 1.1.

## 1.0.0 (2026-12-08)

* `scala-ee-jax-rs-api`, `scala-ee-jax-rs-common`, `scala-ee-jax-rs-client` and `scala-ee-jax-rs-json` (CL1 and CL2,
  `docs/rs0/report.md`): the annotations of Jakarta REST 4.0 as Scala annotations, the client's API after Jakarta's
  (`Client`, `WebTarget`, `Invocation`, `Entity`, client filters), the engines on the JDK's `HttpClient` and on `fetch`,
  proxies over `@RestClient` traits from Scala EE Reflection, and the JSON tree of `scala-ee-json` as an entity.
* `scala-ee-jax-rs` (phase RS1, `docs/rs1/report.md`): `RestApplication` and its builder, the resource model with its
  validation and deployment report, matching after the specification's 3.7 on a tree of segments, converted, bean and
  context parameters, the call and its results, the floor's SPI and the floor in memory.
* Phase RS2 (`docs/rs2/report.md`): entity readers and writers with the built-in ones, interceptors, filters with name
  binding and dynamic features, exception mappers, content negotiation, preconditions, variants, `Response`,
  `UriBuilder` and `Feature`, the same selection on both sides.
* Phase RS3 (`docs/rs3/report.md`): asynchronous processing: `Future` results, `AsyncResponse` with timeouts, the
  counterparts of six extension points that wait, parameter binders, streamed responses and `InputStream` entities, on
  Node.js with both backends as on the JVM.
* `scala-ee-jax-rs-servlet`, `scala-ee-jax-rs-cdi` and `scala-ee-jax-rs-testkit` (phase RS4, `docs/rs4/report.md`):
  the REST servlet on Scala EE Servlet with `SeBootstrap`; resource classes and providers as beans, the context beans,
  the deployment's problems as CDI's, so that `cdiValidate` fails a build; the in-memory engine between client and
  server.
* `scala-ee-jax-rs-json-mapper`, `scala-ee-jax-rs-validation` and `scala-ee-jax-rs-client-cdi` (phase RS5,
  `docs/rs5/report.md`): the glue to the JSON mapper (views, prepared changes, entities by id, `ChangeCheck`, problem
  documents), `@Valid` through Scala EE Validation, a `Client` bean and `@RestClient` traits as beans; the call of a
  resource method outside HTTP and typed links; the comparison of a client trait with the server's model.
* Phase RS6 (`docs/rs6/report.md`): the comparison with RESTEasy, every difference kept with its reason in
  `docs/differences-from-resteasy.md`; 4000 seeded malformed requests; a list of media types in one `@Produces` string;
  a client trait's cookies and matrix parameters; the user's guide `docs/guide.md`.
* Phase RS7 (`docs/rs7/report.md`): the application's blog REST module as a pilot on four hosts; the request path
  canonicalized as Servlet 6.1 does (DR-39); the invoker and typed links in the API; the API frozen and guarded by
  `apiCheck`; the build's publishing parts.
* After RS7 (draft 0.13): Servlet's parser fixes used; `UriInfo.absolutePath` and `requestUri` stay below the base
  URI for a path with an empty first segment; the pilot writes the application's `Seq[DTO]` with the mapper's 1.0.
* Scala EE Reflection 1.0.1 with the whole family (the owner's decision of 2026-12-08).
