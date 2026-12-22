# Scala EE JAX-RS

Jakarta REST for Scala 3: resource classes with `@Path` and `@GET`, parameters, providers, filters, interceptors,
exception mappers, negotiation, preconditions and asynchronous processing on the server, and a client with a fluent
API and proxies over annotated traits. The annotations, the provider traits, `Response` and the client API keep
Jakarta's names. What RESTEasy finds by scanning the class path and calls by reflection comes from Scala EE
Reflection's descriptors, so the resource model is built and checked once, when the application is deployed.

The server runs as a servlet on Scala EE Servlet, on the JVM, in a GraalVM native image and on Node.js; the client
runs there too and in a browser, where it uses `fetch`. Objects travel as JSON through the Scala EE JSON mapper, with
problem documents (RFC 9457) for errors.

JAX-RS is a member of the [Scala EE family](https://docs.anjunar.com/en/start/family), Jakarta EE's concepts in
Scala 3.

**Documentation: [docs.anjunar.com/en/guides/jax-rs](https://docs.anjunar.com/en/guides/jax-rs)**

The family's entry on GitHub, with a link to every library: [anjunar/scala-ee](https://github.com/anjunar/scala-ee)

## Adding it to a build

```scala
// project/plugins.sbt
addSbtPlugin("com.anjunar" % "sbt-scala-ee-reflection" % "1.1.0")

// build.sbt
lazy val app = project
  .enablePlugins(ScalaEeReflectionPlugin)
  .settings(
    reflectionScope := ReflectionScope.Annotated, // @Path, @Provider and what their signatures reach
    libraryDependencies ++= Seq(
      "com.anjunar" %% "scala-ee-jax-rs-servlet"     % "1.1.1", // the server's runtime, served on Scala EE Servlet
      "com.anjunar" %% "scala-ee-jax-rs-json-mapper" % "1.1.1"  // objects as JSON; brings the client
    )
  )
```

A program that only calls services depends on `scala-ee-jax-rs-client`, with `scala-ee-jax-rs-json` or
`scala-ee-jax-rs-json-mapper` for JSON; a browser's module is a Scala.js project with the same lines. It needs sbt 2.1
and Scala 3.9.0 or later; the family is built and checked on JDK 25.

1.1.1 is the current release, on Maven Central under `com.anjunar`. The branch `master` builds the next version's
snapshot, which is not published: `sbt publishAllLocal` puts it into the local Ivy repository.

## A first example

```scala
import scala.concurrent.Future

import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.client.*
import com.anjunar.scalaee.rs.runtime.RestApplication
import com.anjunar.scalaee.rs.servlet.SeBootstrap

@Path("widgets")
class Widgets:
  @GET @Path("{id}") @Produces("text/plain")
  def get(@PathParam("id") id: Int): String = s"widget $id"

val application = RestApplication.builder.discover().build()           // every @Path class; all problems at once
SeBootstrap.start(application, SeBootstrap.Configuration(port = 8080)) // a Future of the running instance

// A client: a proxy over an annotated trait, on the JVM, on Node.js and in a browser.
@RestClient @Path("widgets")
trait WidgetsApi:
  @GET @Path("{id}") @Produces("text/plain")
  def get(@PathParam("id") id: Int): Future[String]

val widgets = ClientBuilder.newBuilder.build().target("http://127.0.0.1:8080/").proxy[WidgetsApi]
widgets.get(7)                                                         // Future("widget 7")
```

`application.report` lists every route with its parameters, filters and interceptors. Since 1.1 one trait is the
contract for both sides: the server's resource class implements it, and a client calls it through `calls[Api]`
([the guide](https://docs.anjunar.com/en/guides/jax-rs#one-contract-for-server-and-client)).

## New in 1.2

Not released yet; on `master`. A method that returns an `EventStream[T]` tells its clients what happens, as server-sent events,
and the client opens it through the same contract:

```scala
@GET @Path("/changes") def changes(): EventStream[TaskChange]    // in the trait both sides share

val hub = new EventHub[TaskChange]                               // the server: a resource answers hub.events
hub.publish(TaskChange.Added(task))                              // and every open stream gets this

tasks.events(_.changes()).foreach(change => list.apply(change))  // a client, in a browser as on the JVM
```

A connection that is lost is made again by itself
([the guide](https://github.com/anjunar/scala-ee-docs/blob/master/content/en/guides/jax-rs/index.md#streams-of-events)). A result or a body that the JSON mapper cannot map
stops the start, and with `scala-ee-jax-rs-json-mapper-cdi` the build.

## Modules

| Artifact | Contents |
|---|---|
| `scala-ee-jax-rs-api` | the annotations, the exceptions, `Response`, `UriBuilder`, the provider traits, the filters and contexts of server and client |
| `scala-ee-jax-rs-common` | what client and server share: the selection of readers and writers, the interceptor chains, the built-in providers |
| `scala-ee-jax-rs` | the server's runtime: the resource model with its checks and report, matching, the pipeline, the in-memory floor |
| `scala-ee-jax-rs-client` | `ClientBuilder`, `WebTarget`, proxies over traits; the JDK's HTTP client on the JVM, `fetch` on Scala.js |
| `scala-ee-jax-rs-json` | the JSON tree of `scala-ee-json` as an entity, problem documents |
| `scala-ee-jax-rs-json-mapper` | objects as JSON through the mapper: views (`@UseView`), entities by identity, prepared changes |
| `scala-ee-jax-rs-json-mapper-cdi` | since 1.2: `cdiValidate` fails the build for a result or a body the mapper cannot map |
| `scala-ee-jax-rs-validation` | `@Valid` on an entity or a bean parameter, violations as a problem document |
| `scala-ee-jax-rs-servlet` | `RestServlet` and `SeBootstrap`: an application on Scala EE Servlet's container |
| `scala-ee-jax-rs-cdi`, `-client-cdi` | resource classes and providers as CDI beans; a `Client` bean and client traits as beans |
| `scala-ee-jax-rs-testkit` | `RestTestKit`: the application in memory, with a client that calls it in the same process |
| `scala-ee-jax-rs-time` | since 1.1: `java.time` values as parameters, on the server and in a client |

All are published for the JVM and Scala.js.

## Documentation

The family's documentation is one site, [docs.anjunar.com](https://docs.anjunar.com/en). It describes the 1.1 line and
[marks what comes with 1.2](https://github.com/anjunar/scala-ee-docs/blob/master/content/en/start/next.md).

* [JAX-RS guide](https://docs.anjunar.com/en/guides/jax-rs): one contract for server and client, the resource, the
  application, parameters, JSON and views, errors, filters, calling it, testing, serving.
* [Quickstart](https://docs.anjunar.com/en/start/quickstart) and [tutorial](https://docs.anjunar.com/en/tutorial): a
  REST contract with its server and its page, from an empty directory to a complete application.
* Reference: [annotations](https://docs.anjunar.com/en/reference/annotations),
  [modules](https://docs.anjunar.com/en/reference/modules).

In this repository:

| Document | For |
|---|---|
| [Guide](docs/guide.md) | how to use the server, the client and their modules |
| [Differences from RESTEasy](docs/differences-from-resteasy.md) | a RESTEasy user: what stays the same and every difference |
| [Architecture](docs/ARCHITECTURE.md) | the design, its decisions and budgets |
| [Changelog](CHANGELOG.md), [release](docs/release.md) | what each release changed; the owner's steps to publish |

## Building from source

sbt 2.1, Scala 3.9.0, JDK 25, Node.js, GraalVM's `native-image` (or `SCALA_EE_SKIP_NATIVE_IMAGE=1`) and, for the
browser row, Playwright from `../scalajs-ui` (or `SCALA_EE_PLAYWRIGHT_HOME`). The other members come from
Maven Central.

```text
sbt clientCheck       # the client against a test server on HotSpot, as a native image, on Node.js and in headless Chromium
sbt serverCheck       # the server on the in-memory floor on HotSpot, as a native image and on Node.js
sbt servletCheck      # the REST servlet over sockets on Servlet's JVM and Node.js engines
sbt cdiCheck testkitCheck mapperCheck   # the CDI module's, the test kit's and the mapper glue's programs
sbt cdiValidateCheck  # expects the broken deployment's cdiValidate to fail
sbt reflectionCheck   # no class file of the published JARs uses reflection at run time
sbt apiCheck          # MiMa and TASTy-MiMa; SCALA_EE_API_BASELINE names the release to compare with
```

Each check compares its hosts' logs with golden files. `rs0/` is the proof of concept the architecture's measurements
come from; it is not part of the product.

## Licence

MIT ([LICENSE](LICENSE)).
