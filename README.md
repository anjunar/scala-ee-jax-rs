# Scala EE JAX-RS

Jakarta REST for Scala 3 on the JVM, in a GraalVM native image and on Scala.js (JavaScript and WebAssembly), built on
Scala EE Reflection instead of runtime reflection: the server's runtime with resource classes, matching, parameters,
providers, filters, interceptors, exception mappers, negotiation, preconditions and asynchronous processing; the
client with a fluent API and proxies over annotated traits, in a browser too; the JSON layer and the glue to
scala-ee-json-mapper with problem documents of RFC 9457; Validation's `@Valid`; the servlet that serves an application
on Scala EE Servlet; CDI for both sides; and a test kit that lets client and server meet without a socket.
How to use it is [docs/guide.md](docs/guide.md); what differs from RESTEasy is
[docs/differences-from-resteasy.md](docs/differences-from-resteasy.md); the design is
[docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

Status: 1.0.0 (phases RS0 to RS7, `CHANGELOG.md`), the tag `v1.0.0` on the branch `1.0.x`, the API frozen; on Maven
Central with the rest of the family (`docs/release.md`). MIT licence. `master` builds 1.1.0-SNAPSHOT: the stack's
package of 2026-12-08 (`CHANGELOG.md`, `docs/stack-1.1/report.md`).

```scala
// project/plugins.sbt
addSbtPlugin("com.anjunar" % "sbt-scala-ee-reflection" % "1.0.1")

// build.sbt, a Scala.js or JVM project
enablePlugins(ScalaEeReflectionPlugin)
reflectionScope := ReflectionScope.Annotated
libraryDependencies += "com.anjunar" %% "scala-ee-jax-rs-json-mapper" % "1.0.0"
```

`scala-ee-jax-rs-json-mapper` brings the client, the JSON layer and scala-ee-json-mapper with it. A program that wants
only the JSON tree depends on `scala-ee-jax-rs-client` and `scala-ee-jax-rs-json`, one without JSON on
`scala-ee-jax-rs-client` alone.

## Modules

| Module | Artifact | What it holds |
|---|---|---|
| `api` | `scala-ee-jax-rs-api` | `@Path`, `@GET` and the other annotations, the exceptions, `Response` with its builder, `UriBuilder`, the provider traits, the container's and the client's filters and contexts, `Feature`, `DynamicFeature`, `ExceptionMapper`, `Variant`, `EntityTag`, `@RestClient`, `Entity`, `Form`, `Cancellation` |
| `common` | `scala-ee-jax-rs-common` | what client and server share: the selection of readers and writers, the interceptor chains, the built-in providers, text encoding, conversions, URI templates, annotation inheritance |
| `server` | `scala-ee-jax-rs` | the server's runtime: the resource model with its checks and report, matching, the pipeline with filters, interceptors, name binding, dynamic features, exception mappers, negotiation and preconditions, the seam to a floor and an in-memory floor |
| `client` | `scala-ee-jax-rs-client` | `ClientBuilder`, `WebTarget`, the invokers, proxies over traits, the engine SPI; the JDK's HTTP client on the JVM, `fetch` on Scala.js |
| `json` | `scala-ee-jax-rs-json` | the JSON tree of scala-ee-json as an entity (`JsonFeature`) |
| `json-mapper` | `scala-ee-jax-rs-json-mapper` | objects as JSON through scala-ee-json-mapper with views (`@UseView`), entities by id, prepared changes, problem documents, and `mergeInto` (`JsonMapperFeature`) |
| `validation` | `scala-ee-jax-rs-validation` | `@Valid` on an entity or a bean parameter, violations as a problem document (`ValidationFeature`) |
| `servlet` | `scala-ee-jax-rs-servlet` | `RestServlet` and `SeBootstrap`: an application on Scala EE Servlet's container, on the JVM or on Node.js |
| `cdi` | `scala-ee-jax-rs-cdi` | resource classes and providers as beans, the context types as beans, the deployment's problems as CDI's |
| `client-cdi` | `scala-ee-jax-rs-client-cdi` | a `Client` bean, `@RestClient` traits as beans, the answer in the contexts of the call |
| `testkit` | `scala-ee-jax-rs-testkit` | `RestTestKit`: the application on the in-memory floor with a client that calls it in the same process; `ClientContracts` |
| `time` | `scala-ee-jax-rs-time` | since 1.1: `JavaTimeParameters`, the `java.time` types as parameters on the server and in a client's proxies |

## A client in a frontend

```scala
import scala.concurrent.Future
import com.anjunar.scalaee.json.mapper.JsonMapper
import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.client.*
import com.anjunar.scalaee.rs.json.mapper.JsonMapperFeature

@RestClient @Path("/service/posts")
trait BlogPostApi:
  @GET @Path("/{id}") @Produces("application/json")
  def read(@PathParam id: String): Future[BlogPost]

  @PUT @Path("/{id}") @Consumes("application/json") @Produces("application/json")
  def update(@PathParam id: String, post: BlogPost): Future[BlogPost]

val client = ClientBuilder.newBuilder.register(JsonMapperFeature(JsonMapper.permitAll)).build()
val posts  = client.target("").proxy[BlogPostApi]   // in a browser, relative to the page's origin
posts.read("1").foreach(post => println(post.title))
```

The build that compiles such a trait enables the `sbt-scala-ee-reflection` plugin with `reflectionScope :=
ReflectionScope.Annotated`: the plugin writes the trait's proxy shape and describes the types its signatures reach.
Every problem of a trait (a method without an HTTP method, a template variable without a parameter, a type no
provider reads) is reported together, in one `DeploymentException`, when the proxy is made.

In a browser a result must be a `Future`; a program linked to WebAssembly with JSPI may set
`FetchEngine.direct` and then wait where it stands, as the JVM can.

## A server without a server

```scala
import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.runtime.RestApplication
import com.anjunar.scalaee.rs.runtime.memory.{InMemoryFloor, MemoryRequest}

@Path("widgets")
class Widgets:
  @GET @Path("{id}") @Produces("text/plain")
  def get(@PathParam id: Int): String = s"widget $id"

val app   = RestApplication.builder.discover().build()   // every @Path class Reflection describes; all problems at once
val floor = new InMemoryFloor(app)
floor.call(MemoryRequest("GET", "/widgets/7")).text      // "widget 7"
println(app.report)                                      // the routes, their parameters and plans, the warnings
```

Providers are found the same way, `@Provider` classes beside the resources, or listed, or registered by an
`Application` or a `Feature`; the report lists each route's filters and interceptors with their priorities, and the
filters no method binds, and which stages of each route may wait. A provider that waits implements the `Async` form of
its trait and returns a `Future`; `.blocking(false)` tells the deployment that the platform cannot block, so that a
synchronous interceptor before one that waits is a problem there. On a server, `SeBootstrap.start(app)` puts the application behind Scala EE Servlet's container on the JVM or on
Node.js (`scala-ee-jax-rs-servlet`); with CDI, `SeContainerInitializer().initialize()` starts Servlet's server, to whose
deployment `scala-ee-jax-rs-cdi` adds the REST servlet (a server built by hand produces `ServerStartup.Disabled` and calls
`RestCdi(container).install(ServletCdi(container).install(info))`); in tests, `RestTestKit.deploy(builder)` serves it
on the in-memory floor with a client that calls it in the same process (`scala-ee-jax-rs-testkit`), and since 1.1
`RestTestKit.serve(rest.application, rest.turns)` serves a CDI container's application there with CDI's request context.

## Checking

```
sbt clientCheck
sbt serverCheck
```

runs `client-tests` against `client-tests/server.mjs` on HotSpot, as a native image, on Node.js (JavaScript and
WebAssembly) and in headless Chromium, and compares each host's log with `client-tests/golden/`. It needs Node.js,
GraalVM's `native-image` (or `SCALA_EE_SKIP_NATIVE_IMAGE=1`) and Playwright from `../scalajs-ui`
(or `SCALA_EE_PLAYWRIGHT_HOME`). `serverCheck` runs `server-tests` on the in-memory floor on HotSpot, as a native
image and on Node.js (JavaScript and WebAssembly) and compares each log with `server-tests/golden/`; its matching
sections are experiment 5's corpus. `node server-tests/bench.mjs <fullLinkJS main.js>` measures B-RS3 and B-RS5;
`server-tests/bench-rs4.ps1 -Older <RS2's tree>` measures B-RS4 against RS2's runtime on four targets, and
`node server-tests/bench-rs4-summary.mjs` makes its table.
`sbt servletCheck` probes the REST servlet over sockets on Servlet's JVM and Node.js engines, as a native image and
on WebAssembly too, and replays `server-tests` through it; `sbt cdiCheck`, `sbt testkitCheck` and `sbt mapperCheck`
run the CDI module's, the test kit's and the mapper glue's programs on four hosts; `sbt cdiValidateCheck` expects
`cdi-broken`'s `cdiValidate` to fail. `sbt benchFiles` and `bench/b-rs.ps1` measure B-RS1, B-RS2 and B-RS7 with
rs0's driver (`docs/rs4/report.md` 4); `sbt sizeReport` weighs the programs of `bench/size` for B-RS6 and B-RS8;
`brs9 <label>` of the bench program, and `bench-wasm`, measure B-RS9 (`docs/rs6/report.md`).
`spikes/resteasy-compare` sends RS2's and RS6's requests to RESTEasy 7.0.5 and compares the answers with the golden
files, and compares what RESTEasy's proxies and this project's (`sbt "clientCompare/run <recorder>"`,
`spikes/client-compare`) send to one recording server (its README, `docs/differences-from-resteasy.md` 5).
`bench/rs6-budgets.ps1` runs RS6's load run of every budget on the performance cores.
`sbt pilotCheck` runs RS7's pilot, the application's blog REST module on this server, on four hosts against
`pilot/golden/`; it needs the copy that `sh pilot/copy.sh` makes from the application's checkout (`pilot/README.md`).
`sbt apiCheck` runs MiMa and TASTy-MiMa on the published modules, against the release `SCALA_EE_API_BASELINE` names
once there is one; `sbt publishAllLocal` publishes the published rows to the local Ivy repository, 24 since 1.1.

Scala EE Reflection, scala-ee-json, scala-ee-json-mapper, Validation, Servlet and CDI come from the local Ivy repository
until the family is published together (`docs/release.md`).

`rs0/` is the proof of concept the architecture's measurements come from; it is not part of the product.
