# Releasing Scala EE JAX-RS

For the owner: the steps that publish a release to Maven Central. They will follow Scala EE Servlet's (`docs/release.md`
there), which follow JSON Mapper's, Reflection's, Validation's and Property's. Nothing in the build publishes by itself,
and nothing here runs without the owner's credentials and key. No session signs, uploads, tags or pushes.

The owner's plan (2026-12-05): the Scala EE family is published to Maven Central **together, once every member is at
1.0**. This repository is one member with one version, 1.0 (Q-RS11, decided 2026-12-08). Until then its siblings come
from the local Ivy repository.

This document is written in two steps. Sections 1 and 3 hold what is decided now; the build's publishing parts (signing,
staging, one command for every artifact, the API check against a release) come with phase RS7, which fills section 2
and adds the release commit and the upload after Servlet's model.

## 1. What 1.0 contains

Phases RS0 to RS7 (`docs/ARCHITECTURE.md` 18.2, the reports under `docs/rs0/` to `docs/rs7/`). The published artifacts,
each for the JVM and Scala.js:

| Artifact | What it is |
|---|---|
| `scala-ee-jax-rs-api` | The annotations, the exceptions, `Response`, the providers' traits, the client's types a frontend names |
| `scala-ee-jax-rs-common` | What client and server share: types, conversions, URI templates, annotation reading |
| `scala-ee-jax-rs-client` | The client: fluent API, proxies over `@RestClient` traits, the engines (the JDK's client, `fetch`) |
| `scala-ee-jax-rs` | The server's runtime: model, matching, pipeline, deployment report, the floor's SPI and the floor in memory |
| `scala-ee-jax-rs-json` | The JSON tree of `scala-ee-json` as an entity |
| `scala-ee-jax-rs-json-mapper` | The glue to the JSON mapper: views, prepared changes, entities by id, problem documents |
| `scala-ee-jax-rs-validation` | `@Valid` on an entity or a bean parameter, violations as a problem document |
| `scala-ee-jax-rs-servlet` | The servlet that serves a REST application, and `SeBootstrap` |
| `scala-ee-jax-rs-cdi` | Resource classes and providers as beans, the context beans, the deployment as CDI's problems |
| `scala-ee-jax-rs-client-cdi` | A `Client` bean, `@RestClient` traits as beans, the answer in the contexts of the call |
| `scala-ee-jax-rs-testkit` | The in-memory engine between client and server, without a socket |

The conformance programs, the CDI programs, the benchmarks, the comparison with RESTEasy (`spikes/`) and the pilot are
not published. The invoker and the links are experimental outside the API's freeze (Q-RS16).

## 2. What the build has

Today: one version for every artifact (`ThisBuild / version`, `1.0.0-SNAPSHOT`), the POM's organisation, licence MIT
(the owner's choice for every member, 2026-12-05) and `versionScheme := "early-semver"`, `publish / skip` on every
project that is not published. RS7 adds, as Servlet has them: `version.sbt`, the POM's description, home page, SCM and
developer, `sbt-pgp`, staging into `target/sona-staging`, `publishAllLocal` and `publishAllSigned`, the upload script,
and `apiCheck` against a release.

## 3. Before the release

1. **Scala EE Reflection 1.0.1** (the owner's decision 3 of 2026-12-08). Reflection 1.0.1 is published together with
   the family's 1.0.0. Shortly before that publication every member moves to it at once: here `reflectionV` in
   `build.sbt` and the plug-in `sbt-scala-ee-reflection` in `project/plugins.sbt`, both `1.0.0` today, set to `1.0.1`;
   then the checks of item 3 run again. Not before the family moves together.
2. **The siblings at 1.0.0 on Maven Central**, published by the owner with the rest of the family: Scala EE JSON
   (`jsonV`), the annotations (`annotationV`), Validation (`validationV`), Servlet (`servletV`), CDI (`cdiV` and the
   plug-in `sbt-scala-ee-cdi` in `project/plugins.sbt`) and the JSON Mapper, each set to `1.0.0` instead of the
   snapshot.
3. **The checks green**: `serverCheck`, `clientCheck`, `servletCheck`, `cdiCheck`, `cdiValidateCheck`, `testkitCheck`
   and `mapperCheck` on HotSpot, in a native image and on Node.js (JavaScript and WebAssembly), the client's in a headless
   browser too; `apiCheck` once RS7 has built it.
