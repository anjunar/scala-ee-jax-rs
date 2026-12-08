# Changelog

## Unreleased (1.0.0-SNAPSHOT)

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
* Scala EE Reflection 1.0.1 with the whole family (the owner's decision of 2026-12-08): the build and its plug-in name
  `1.0.1-SNAPSHOT` until Reflection's release commit (`docs/release.md`).
