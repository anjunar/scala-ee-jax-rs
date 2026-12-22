# Releasing Scala EE JAX-RS

For the owner: the steps that publish a release to Maven Central. They follow Scala EE Servlet's (`docs/release.md`
there), which follow JSON Mapper's, Reflection's, Validation's and Property's. Nothing in the build publishes by itself,
and nothing here runs without the owner's credentials and key. No session signs, uploads, tags or pushes.

The owner's plan (2026-12-05): the Scala EE family is published to Maven Central **together, once every member is at
1.0**. This repository is one member with one version, 1.0 (Q-RS11, decided 2026-12-08). Until then its siblings come
from the local Ivy repository.

## 1. What 1.0 contains

Phases RS0 to RS7 (`docs/ARCHITECTURE.md` 18.2, the reports under `docs/rs0/` to `docs/rs7/`). The published artifacts,
each for the JVM and Scala.js:

| Artifact | What it is |
|---|---|
| `scala-ee-jax-rs-api` | The annotations, the exceptions, `Response`, the providers' traits, the client's types a frontend names |
| `scala-ee-jax-rs-common` | What client and server share: types, conversions, URI templates, annotation reading |
| `scala-ee-jax-rs-client` | The client: fluent API, proxies over `@RestClient` traits, the engines (the JDK's client, `fetch`) |
| `scala-ee-jax-rs` | The server's runtime: model, matching, pipeline, deployment report, the floor's SPI and the floor in memory, the call outside HTTP and typed links |
| `scala-ee-jax-rs-json` | The JSON tree of `scala-ee-json` as an entity |
| `scala-ee-jax-rs-json-mapper` | The glue to the JSON mapper: views, prepared changes, entities by id, problem documents |
| `scala-ee-jax-rs-json-mapper-cdi` | Since 1.2: the JSON types of the resource methods in `cdiValidate`, with a feature that stands in for the application's |
| `scala-ee-jax-rs-validation` | `@Valid` on an entity or a bean parameter, violations as a problem document |
| `scala-ee-jax-rs-servlet` | The servlet that serves a REST application, and `SeBootstrap` |
| `scala-ee-jax-rs-cdi` | Resource classes and providers as beans, the context beans, the deployment as CDI's problems |
| `scala-ee-jax-rs-client-cdi` | A `Client` bean, `@RestClient` traits as beans, the answer in the contexts of the call |
| `scala-ee-jax-rs-testkit` | The in-memory engine between client and server, without a socket; the comparison of a client trait with the model |
| `scala-ee-jax-rs-time` | Since 1.1: the `java.time` types as parameters, on the server and in a client's proxies (`JavaTimeParameters`) |

The conformance programs, the CDI programs, the benchmarks, the comparison with RESTEasy (`spikes/`), the pilot
(`pilot/`) and the API check's tool are not published. The public API of both sides is frozen since RS7 and guarded by
`apiCheck`; the invoker and the typed links are part of it, since the pilot carried them (Q-RS16, `docs/rs7/report.md`
3). The packages `…internal` and the module `scala-ee-jax-rs-common` are not API (`docs/ARCHITECTURE.md` 4.3).

## 2. What the build has

| Item | Where |
|---|---|
| One version for every published artifact: a snapshot between releases; a release commit sets the release version and is tagged `v<version>`, the commit after it the next snapshot | `version.sbt` |
| The published artifacts of section 1, each for the JVM and Scala.js: 22 rows in 1.0, 24 since 1.1 with `scala-ee-jax-rs-time`. Everything else has `publish / skip` | `product` and `publishedProjects` in `build.sbt` |
| One command for all of them | `publishAllLocal` (into the local Ivy repository) and `publishAllSigned` (signed, into `target/sona-staging`) |
| POM metadata: description, home page, SCM (`https://github.com/anjunar/scala-ee-jax-rs`), developer (`anjunar`, no e-mail address), licence MIT, `versionScheme := "early-semver"`, no repositories | `build.sbt`, `ThisBuild / ...` |
| The licence: MIT, the owner's choice for every member of the family (2026-12-05). No code of RESTEasy or of the Jakarta REST API (Apache licence 2.0, EPL 2.0) is in the published modules: they follow the specification's names and rules, not those sources; RESTEasy is a dependency of the comparison in `spikes/` only | `LICENSE`, `ThisBuild / licenses` |
| Signing: `sbt-pgp` 2.4.0 with the GnuPG of `GPG_COMMAND`, else `C:/Program Files/GnuPG/bin/gpg.exe`, else `gpg` | `project/plugins.sbt`, `build.sbt` |
| Staging: `publishTo` is sbt's `localStaging` (`target/sona-staging`) for releases, Central's snapshot repository for snapshots | `build.sbt` |
| The upload: zips `target/sona-staging`, uploads it to the Central Portal API, waits for its state; refuses snapshots and a checkout other than the clean tag `v<version>` | `scripts/publish-central.ps1`, Servlet's |
| The API check: MiMa and TASTy-MiMa, a self-test, every published module's JVM row against itself, and against a release once `SCALA_EE_API_BASELINE=<release>` names one | `apiCheck`; `project/ApiCheck.scala`, `api-check/` |
| The scan for reflection at run time: the class files of every published JAR, both rows, after a self-test | `reflectionCheck`; `project/ReflectionScan.scala` |
| The changes of a release | `CHANGELOG.md` |

What the owner already has for Reflection serves here as well: the verified namespace `com.anjunar` in the Central
Portal, the Portal user token (`SONATYPE_CENTRAL_USERNAME` and `SONATYPE_CENTRAL_PASSWORD`, or
`~/.sbt/sonatype_central_credentials`; never committed) and the GPG key.

## 3. Before the release

1. **Scala EE Reflection 1.0.1** (the owner's decision 3 of 2026-12-08). Reflection 1.0.1 is published together with
   the family's 1.0.0, and every member moves to it at once: here `reflectionV` in `build.sbt` and the plug-in
   `sbt-scala-ee-reflection` in `project/plugins.sbt`; then the checks of item 3 run again. **Done on 2026-12-08
   against the snapshot:** both name `1.0.1-SNAPSHOT` (Reflection `510ca35` in the local Ivy repository), the
   checks of item 3 passed on it with the siblings republished on it (the client's in the headless browser too,
   `pilotCheck` with the pilot copy), and `publishAllLocal` published the 22 rows again. Left for the release: once
   Reflection's release commit sets 1.0.1, both drop `-SNAPSHOT` (no other change).
2. **The siblings at 1.0.0 on Maven Central**, published by the owner with the rest of the family: Scala EE JSON
   (`jsonV`), the annotations (`annotationV`), Validation (`validationV`), Servlet (`servletV`), CDI (`cdiV` and the
   plug-in `sbt-scala-ee-cdi` in `project/plugins.sbt`) and the JSON Mapper, each set to `1.0.0` instead of the
   snapshot. Servlet's parser fixes (its review's F-2 and F-4) and the mapper's fix of F-RS7-1 are in their 1.0.0,
   and this project uses them (`docs/rs7/report.md` 2.4, 4.1). On `master` (1.1) `jsonV` names the mapper's 1.1, for
   its reader of problems (XR-RS3, `docs/stack-1.1/report.md` 10): its 1.1.0 is released before this project's.
3. **The checks green**: `serverCheck`, `clientCheck`, `servletCheck`, `cdiCheck`, `cdiValidateCheck`, `testkitCheck`,
   `mapperCheck` and `pilotCheck` on HotSpot, in a native image and on Node.js (JavaScript and WebAssembly), the
   client's in a headless browser too, `pilotCheck` with the copy that `sh pilot/copy.sh` makes; `apiCheck`, `reflectionCheck`.

## 4. Releasing 1.0.0

**The release commit**, on `master`, when the owner asks for it:

1. `version.sbt`: `ThisBuild / version := "1.0.0"`; `CHANGELOG.md`'s heading `1.0.0` with the date.
2. Commit as "Release 1.0.0" and tag that commit `v1.0.0` (annotated).
3. The next commit sets `version.sbt` to the next snapshot (`1.0.1-SNAPSHOT` or `1.1.0-SNAPSHOT`); from then on
   `apiCheck` runs with `SCALA_EE_API_BASELINE=1.0.0`, which sbt reads when it starts.

**Publishing** (the owner), from PowerShell and a clean checkout of the tag:

```powershell
git checkout v1.0.0
```

```powershell
sbt --server -batch "clean; publishAllSigned"
```

Inspect `target/sona-staging` (every artifact with `.jar`, `-sources.jar`, `-javadoc.jar`, `.pom` and an `.asc` per
file; the POM with licence, SCM and developer; 26 artifacts, thirteen modules for two platforms), then

```powershell
pwsh -File scripts/publish-central.ps1 -SkipPublishSigned -PublishingType USER_MANAGED
```

and publish the deployment in the Portal's web interface. Central may stay in PUBLISHING longer than the script polls;
a timeout is not a failed release, so check the deployment's state and never upload twice.

## 1.1.0, released on 2026-12-13

The twelve members of the family were published together, on the owner's word: in a release clone the branch `1.1.x`,
the release commit and the tag `v1.1.0`, the signed bundle from that tag, the upload as `USER_MANAGED`, and the Portal's
release of each member after the ones it depends on. Every sibling and plug-in is named at 1.1.0. `1.1.x` goes on as
1.1.1-SNAPSHOT and `master` as 1.2.0-SNAPSHOT, both on the siblings' releases from Maven Central; the API is compared with 1.1.0 from here on.
