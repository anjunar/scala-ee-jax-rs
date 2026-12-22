# Scala EE JAX-RS — Guide

For a developer who writes a REST service or a client with Scala EE JAX-RS. It assumes Jakarta REST as you know it and
shows how it is written here, from the build to the test. Where the same request gets another answer than RESTEasy
gives, `docs/differences-from-resteasy.md` says so and why; the design is `docs/ARCHITECTURE.md`, cited by section.
Every example follows a conformance program of this repository, which runs on HotSpot, in a native image and on
Node.js; the program is named where it helps to see more.

State: 1.1.0, on Maven Central.

## 1. The build

Every class the runtime looks at is described at build time by Scala EE Reflection's plug-in; nothing is found by
runtime reflection, so a native image needs no metadata and Scala.js links what it needs.

```scala
// project/plugins.sbt
addSbtPlugin("com.anjunar" % "sbt-scala-ee-reflection" % "1.1.0")

// build.sbt
enablePlugins(ScalaEeReflectionPlugin)
reflectionScope := ReflectionScope.Annotated
libraryDependencies ++= Seq(
  "com.anjunar" %% "scala-ee-jax-rs"             % "1.1.0",  // the server's runtime
  "com.anjunar" %% "scala-ee-jax-rs-json-mapper" % "1.1.0",  // objects as JSON, with the client and the tree
  "com.anjunar" %% "scala-ee-jax-rs-servlet"     % "1.1.0",  // to serve it on Scala EE Servlet
  "com.anjunar" %% "scala-ee-jax-rs-testkit"     % "1.1.0" % Test
)
```

`ReflectionScope.Annotated` describes every class that carries an annotation of the API (`@Path`, `@Provider`,
`@RestClient` and the rest) and what their signatures reach. Which artifact holds what is in the README's table and in
`docs/release.md` 1. A client alone needs `scala-ee-jax-rs-client`, with `-json` or `-json-mapper` for JSON.

## 2. Resources

```scala
import scala.concurrent.Future
import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.core.Response

@Path("widgets")
class Widgets:
  @GET @Path("{id}") @Produces("text/plain")
  def get(@PathParam id: Int): String = s"widget $id"

  @GET @Produces("text/plain")
  def list(@QueryParam limit: Option[Int], @QueryParam tag: Seq[String]): String = ???

  @POST @Consumes("text/plain")
  def create(name: String): Response = Response.status(201).entity(s"created $name").build()

  @DELETE @Path("{id}")
  def delete(@PathParam id: Int): Unit = ()            // 204

  @GET @Path("{id}/later") @Produces("text/plain")
  def later(@PathParam id: Int): Future[String] = ???  // the request waits without holding a thread
```

What is written differently from Java (ARCHITECTURE 10):

* **Annotations take their values as repeated arguments**: `@Produces("text/plain", "application/json")`, not an
  array. A comma-separated list in one string is read as Jakarta reads it, `@Produces("text/plain, application/json")`.
* **A parameter's name defaults to its own** (`@PathParam id: Int`); give it where it differs, `@PathParam("id")`.
* **Absent is `Option`**, a repeated parameter a `Seq`, `List`, `Vector` or `Set`; any other parameter is required,
  and a request without it is answered `400` naming it. `@DefaultValue("10")` is converted like a value that was sent.
* **Conversions** (7.2): the numbers, `Boolean`, `Char`, `BigInt`, `BigDecimal`, `UUID`; a described class with a
  `String` constructor or a companion `valueOf`, `fromString` or `parse`; a Scala `enum` by its cases' names; or a
  `ParamConverterProvider` of yours, which comes first. A companion is called only where it carries `@reflect`
  itself. A value that does not convert is `404` for path, query and matrix parameters and `400` for the others; so is
  a `BigInt` or `BigDecimal` of more than 4,096 characters or with an exponent for more than 1,000 zeros.
* **A form has 1,000 fields at most**, else `400`; `.property(RestApplication.MaxFormFields, 5000)` sets another number.
* **Bean parameters** are bound through the class's primary constructor: `final class Paging(@QueryParam page: Int,
  @QueryParam size: Int)` and `@BeanParam paging: Paging`.
* **One trait for the server and the client** (since 1.1): the class may take `@Path`, its media types, its name
  bindings and its methods' annotations from a trait it implements, `class Notes extends NotesApi`, and a client calls
  the same trait (section 9). A class with two different paths, its own and its trait's or two traits',
  fails the deployment. `server-tests` runs it as `one-trait`.
* **`@Context` is for a resource method's parameters only** (`@Context uri: UriInfo`). Fields and setters are not
  injected; with CDI a class takes beans and the context types through its constructor (section 8).
* **Results**: a value, `Response`, `Unit` (`204`), `Option` (`None` is `204`), `Future` of any of these,
  `StreamingOutput`, or an `AsyncResponse` given through `@Suspended` (section 5); since 1.2 an `EventStream`, whose
  events are sent when they happen (section 5).
* **Types are Scala's**: `Option` for nulls, `Seq` and `Map` for read-only lists, `LanguageTag` for `Locale`, epoch
  milliseconds for dates, `FiniteDuration` for a time-out, `Type` and `Seq[Annotation]` of Reflection where Java passes
  `Class`, `Type` and `Annotation[]` (10.1).

Sub-resource locators, `ResourceContext` and `EntityPart` are not there (10.4).

## 3. The application and its deployment

```scala
import com.anjunar.scalaee.rs.runtime.RestApplication

val app = RestApplication.builder
  .path("api")                                     // the application's path, or @ApplicationPath on an Application
  .discover()                                      // every @Path and @Provider class Reflection describes
  .register(JsonMapperFeature(mapper))              // features, providers and objects
  .build()                                         // throws DeploymentException with every problem at once
```

Or list the classes, `.resources(Reflection.of[Widgets], …)` and `.providers(…)`, or pass an `Application`. Everything
that can be checked before the first request is checked at deployment and reported together: a template that does not
parse, a parameter no conversion makes, two entity parameters, a media type that does not parse, two methods that
match the same requests alike, a synchronous interceptor before one that waits where the platform cannot block (9.4).
`.deploy()` returns the `Deployment` with its problems instead of throwing; `app.report` lists each route with its
parameters, its filters and interceptors in their order, and which stages may wait. A `ModelValidator` provider adds
rules of the application's own, for example that every resource method carries one policy annotation (`mapper-tests`,
`Policies`).

## 4. Providers

Readers, writers, filters, interceptors, exception mappers, parameter converters and features are the Jakarta traits,
registered or found as `@Provider`, ordered by `@Priority` of `scala-ee-annotation` (Jakarta's constants in
`Priorities`). Name binding and `DynamicFeature` work as in Jakarta; request filters and interceptors run by ascending
priority, response filters by descending.

What is added (10.7):

* **Counterparts that wait.** `AsyncContainerRequestFilter`, `AsyncContainerResponseFilter`, `AsyncMessageBodyReader`,
  `AsyncWriterInterceptor`, `AsyncParamConverter` and `AsyncParameterBinder` return a `Future`. Use them where a
  provider has to wait for something, a database for example; on Node.js nothing may block.
* **Parameter binders.** A `ParameterBinder[T]` supplies a parameter from the whole request, chosen by its type and
  annotations: the matched path values, the headers, the body. The mapper's `PreparedChange[T]` is bound this way.
  Since 1.1 a binder that also extends `MethodBinder` is asked with the parameter's method in view, its HTTP method and
  its other parameters, as the mapper's feature binds a save's body (section 6).
* **The resource model as values.** `ResourceInfo.resource` gives the matched `ResourceMethod` with its template,
  parameters and annotations; `application.model` gives them all.

An exception a resource method throws goes to the nearest `ExceptionMapper` by the exception's class; a
`WebApplicationException` without a mapper is answered with its response. The JSON modules answer their own errors as
problem documents of RFC 9457 (`application/problem+json`, section 6).

Since 1.1:

* **Request filters run before the body arrives** (A-RS1). A filter that reads the request's entity stream says so with
  `@ReadsEntity` on its class; then the body is read whole before the method's filters run, as in 1.0. Without it a
  filter may refuse a request without waiting for the upload, and an `InputStream` parameter reads the body as the
  client sends it behind any number of such filters. Reading the stream without the annotation throws an
  `IllegalStateException` that names it.
* **A request's properties are the servlet request's attributes** behind the REST servlet, as in any Servlet
  container: a servlet filter in front of it and a REST filter or interceptor see what the other sets. Setting a
  property to `null` removes it.
* **The matched method in a request filter**: `requestContext.resourceInfo` is `Some` from the filters bound to the
  method on, `None` in a `@PreMatching` one (A-RS2).
* **`RequestCompletion`**, global or name-bound, by descending priority (A-RS2): `beforeWrite(request, response)` runs
  after the response filters and before the status and the headers go out, and may replace the response by throwing
  (the exception is answered as the resource method's would be, and that answer passes the response filters and this
  stage again); `afterCompletion(request, failure)` runs once per request when it has ended, also for 204 and `HEAD`,
  with the exception no mapper answered as its failure. A unit of work opens in a request filter, commits in
  `beforeWrite` and ends in `afterCompletion`. An exception no mapper answers passes the response filters too.
* **`@Context` on a provider's field or setter** is a deployment problem: a provider is made once and nothing is
  injected into it; the context types come through its method's context, or from CDI (A-RS5).
* **Parameters** may be `java.util.Optional[T]`, `java.util.List[T]` and `java.util.Set[T]`; `java.time`'s types
  (`Instant`, `LocalDate`, `OffsetDateTime`, `Duration` and the others) come with `scala-ee-jax-rs-time`: register
  `JavaTimeParameters`, on the server and on a client, and they travel as ISO-8601 (A-RS4).

## 5. Waiting

A request that waits holds no thread on any platform (8): its stages continue in turns of the floor when what they wait
for completes. There are three ways to wait:

```scala
@GET @Path("{id}") def read(@PathParam id: String): Future[Post] = store.load(id)

@GET @Path("held") def held(@Suspended response: AsyncResponse): Unit =
  response.setTimeout(5.seconds)
  events.next().foreach(e => response.resume(e))

// a provider: an Async… counterpart, section 4
```

On the JVM and on WebAssembly with JSPI a resource method may also block; on Node.js with JavaScript it must not.
`.blocking(false)` tells the deployment that the platform cannot block, so that a synchronous interceptor before one
that waits is a problem there. Which stage of a route may wait is in the report (8.2, 8.3).

**A callback on a pending future and CDI.** A `Future`'s callback runs where the future completes. If another request
completes it, the callback runs in that request's turn, and with CDI's `Contexts.propagating(ec)` in that request's
contexts, because the snapshot is taken when the callback is submitted, which is on completion. Take the contexts
where you register the callback instead, in one of two ways (8.4; CDI's README, "Contexts in asynchronous code"):

```scala
import com.anjunar.scalaee.cdi.context.Contexts

// an execution context that captures when it is made: every callback on it runs in this request's contexts
pending.map(render)(using Contexts.capturing(ExecutionContext.parasitic))

// or a snapshot taken here and run around the callback
val request = Contexts.snapshot()
pending.map(result => request.run(render(result)))(using ExecutionContext.parasitic)
```

`cdi-tests` does both (`BlogPosts.slow`, `BlogPosts.slowCaptured`). A context destroyed before the callback runs is
inactive in it.

### Streams of events

Since 1.2 a method that returns an `EventStream[T]` tells its clients of what happens, as server-sent events
(`text/event-stream`), for as long as they listen (8.6). It is a contract's method like any other:

```scala
import com.anjunar.scalaee.rs.sse.{EventHub, EventStream}

@Path("/tasks") @Produces("application/json")
trait TasksApi:
  @GET @Path("/changes") def changes(): EventStream[TaskChange]

@Singleton
class TaskChanges:
  val hub = new EventHub[TaskChange]

class TasksResource(changes: TaskChanges) extends TasksApi:
  def changes(): EventStream[TaskChange] = changes.hub.events

changes.hub.publish(TaskChange.Added(task))      // from anywhere, after the commit: every open stream gets it
```

A client opens it and is told of each event, in a browser as on the JVM (section 9):

```scala
val open = tasks.events(_.changes()).foreach(change => list.apply(change))
open.close()                                     // when the page is left
```

* **The data** is JSON through the type's writer, with the method's `@UseView`; a `String` goes as text. A type that no
  writer writes is a problem of the deployment.
* **A stream of your own**: `EventStream { sink => val l = market.listen(p => sink.send(p)); () => l.remove() }`. What the
  function gives runs once when the stream is over, whoever ended it. An exception before the first event is answered
  as the method's, a `NotFoundException` with 404.
* **Nothing is missed** where a client was cut off for a moment, if the hub keeps some events and the method gives them:

  ```scala
  val hub = new EventHub[TaskChange](keep = 100)

  @GET @Path("/changes")
  def changes(@HeaderParam("Last-Event-ID") last: Option[String]): EventStream[TaskChange] =
    hub.eventsAfter(last, missed = Some(TaskChange.Reload))
  ```

  `missed` is sent where the hub no longer has everything since then, after a restart for example. A page rendered with
  the hub's `lastId` can open its stream after it. The client's caller passes `None`; the client sends the header by
  itself when it comes back.
* **An end is for good.** `sink.end()` and `hub.close()` tell this family's client that nothing more comes; it does not
  connect again. A stream that fails is cut, and the client comes back. So an application that stops does not close its
  hubs: `SeBootstrap` and the CDI module cut the streams, and a server that you start yourself calls
  `application.stopStreams()` before `server.stop()`, which would wait for them.
* **One hub, one process.** An application on several servers publishes on each of them.
* **One stream per page.** A browser keeps six connections to one origin with HTTP/1.1, for all its tabs together, and
  a stream holds one of them: let one stream tell of everything, or put HTTP/2 in front.
* **A unit of work ends when the stream is open**, so that a page that listens does not hold a database connection:
  `RequestCompletion.afterCompletion` runs then. Load what an event needs before you publish it.
* **Who may listen** is decided when the stream is opened. If a user loses the right, end their stream.
* Settings, with `.property(…)` on the builder: `RestApplication.EventSilence`, after how many milliseconds without an
  event a comment is sent at the latest (15,000), and `RestApplication.EventBuffer`, how many events may wait for a
  client that reads slowly before its stream is cut (1,024).

## 6. JSON

`JsonFeature` reads and writes the JSON tree of scala-ee-json; `JsonMapperFeature(mapper)` reads and writes objects
through scala-ee-json-mapper, on the server and on the client alike.

```scala
object FullPost extends ViewOf[BlogPost]:
  val view = View[BlogPost](_.title, _.text, _.tags, _.version)

@Path("/blog/posts/post")
class BlogPostController:
  @GET @Path("/{id}") @Produces("application/json") @UseView(FullPost)
  def read(@PathParam id: BlogPost): BlogPost = id          // loaded by the feature's EntityLoader, 404 if none

  @PUT @Path("/{id}") @Consumes("application/json") @Produces("application/json") @UseView(FullPost)
  def update(@PathParam("id") change: PreparedChange[BlogPost]): BlogPost =
    change.orThrow().apply().target                         // the mapper's plan, checked, then applied
```

```scala
JsonMapperFeature(mapper)
  .loader(new StoreLoader)          // EntityLoader or AsyncEntityLoader: an entity by its id
  .check(new VersionCheck)          // ChangeCheck: the document against its target, before the plan
  .preparation(new Policies)        // CallPreparation: per call of the mapper, e.g. the caller's access
```

Since 1.1 the mapper's access control takes its own turn before each call (`AccessControl.prepare`), which the
Property Policy's bridge implements, so a `CallPreparation` that only loaded the policy's facts is not needed. Where
the turn may wait (`mapper.preparesAsync`, the policy's loaders on Node.js), the feature awaits it before the writer and
before a merge into a loaded object. A binder that cannot wait refuses a turn that waits: give the feature a loader or
a check that waits (`AsyncEntityLoader`, `AsyncChangeCheck`) where the policy's loaders wait (`mapper-tests`,
`access-turn`).

`@UseView` names an object that holds a view: on a method it is the view of the result and of the entity, on a
parameter that parameter's own, so a create may read a narrower view than it answers with. A view must live in an
`object` of its own, not in a `val` of a companion, because an annotation's argument must be a stable object Reflection
can name. A mapper problem, a syntax error, a version conflict and a violation of validation are answered as problem
documents of RFC 9457 whose member `errors` holds each problem at its place; on the client, the exception of the status
carries the document, and `MappedProblems.of(exception)` gives the problems back by member (11.6, `mapper-tests`),
read since 1.1 by the mapper's own `Problems.fromJson`.

Since 1.2 a type the mapper cannot map is a problem of the deployment, not a 500 of the first call: the feature asks
the mapper for the form of every result and every body it would write or read, with everything the view reaches
(`mapper-tests`, `json-types`). For `class Card` with `val note: Property[StringBuilder]`:

```text
Cards.read: the mapper cannot write its result (Card): Card.note: no JSON form for StringBuilder: not described by
Reflection and no codec (6.4, 6.10); the same in Cards.list
```

Give such a type a codec on the mapper's builder, or the member another type; a view alone does not help, since the
mapper binds the whole class. With CDI the build reports it (8).

Since 1.1 the feature on a client sends an object of a class with an identity, as a path or query parameter of a
trait, as that identity (`mapper.identityJson`), which the server's `EntityLoader` loads it by. So one trait serves
both sides, the server's resource class implementing it and a client calling it (`mapper-tests`, `one-contract`):

```scala
@Path("/blog/posts") @Produces(MediaType.APPLICATION_JSON)
trait PostApi:
  @GET @Path("/{id}") @UseView(FullPost)
  def read(@PathParam("id") post: BlogPost): BlogPost      // the server loads it, a client sends its identity

class Posts extends PostApi:
  def read(post: BlogPost): BlogPost = post

val posts = client.target(base).calls[PostApi]
posts(_.read(post))                                        // GET /blog/posts/7, a Future[BlogPost]
```

`MediaType`'s names are constants since 1.1, so an annotation may name them, `@Produces(MediaType.APPLICATION_JSON)`.

Since 1.1 a contract's save takes the entity itself. A body beside a path or query parameter of its type is, on the
server, the stored object that parameter names with the document applied; the client sends the whole object, written
with its view (`one-contract`):

```scala
  @PUT @Path("/{id}") @Consumes(MediaType.APPLICATION_JSON) @UseView(FullPost)
  def save(@PathParam("id") post: BlogPost, body: BlogPost): Future[BlogPost]

class Posts(session: Session) extends PostApi:
  def save(post: BlogPost, body: BlogPost): Future[BlogPost] = Future.successful(session.save(body))

posts(_.save(post, post))                                  // PUT /blog/posts/7 with the whole post
```

The input rules are strict there (`JsonMapperFeature.inputRules` sets others): a document that names a property the
view does not take is 400, another object's identity is 400, and a stale version is 409, from a `ChangeCheck` or from
the mapper's declared version (`Builder.version`). The method sees the object as the document left it, so a rule on
the state before the change belongs in a `ChangeCheck`, which sees it as loaded. With a loader that keeps one object
per identity, as the ORM's unit of work, `post` and `body` are one object. A create is a body without such a
parameter and is read new. The answer is a new object: a caller that saves again saves the answer, whose version the
server raised. A client mapper built with `Inclusion.NonNull` or `NonEmpty` does not send an emptied value, which then
keeps its stored one.

Two rules for the client. Save an object with the view it was read with, or a narrower one: a wider view writes what
the client never received, its defaults, and the server takes them as changes, which no input rule refuses. The
feature keeps this rule for you: it remembers the view each object it read was read under, and a call that sends one
under a view that selects more fails before anything is sent, with a `ProcessingException` that names both views. An
object the client made itself has no such view and goes as it is. And a
client's mapper declares no version (`Builder.version`; with the ORM, `OrmJson.configureClient(builder)`):
a declared version is never read from a document, so the client would keep its own and every save would be stale.

## 7. Validation

```scala
RestApplication.builder.register(ValidationFeature(validator))

final class Invitation(@NotBlank var email: String = "", @Min(1) @Max(5) var seats: Int = 1)

@POST @Path("invite") @Consumes("application/json")
def invite(@Valid invitation: Invitation): Unit = ???
```

`@Valid` on an entity parameter or a bean parameter validates it before the method runs (stage 6); the violations are
answered as one problem document. `ValidationFeature` answers a `ConstraintViolationException` thrown later, by
`orThrow()` for example, with the same document, and refuses `@Valid` on any other parameter at deployment. Behind a
mapper that validates what it reads, an entity is validated by the mapper first, with the same document (12.5).

## 8. Serving

**On Scala EE Servlet, without CDI.** `SeBootstrap.start(app, SeBootstrap.Configuration(port = 8080))` puts the
application behind Servlet's container, on the JVM's engine or on Node's, and gives a `Future` of the running
instance. `RestServlet` is the servlet itself, for a deployment you build by hand.

**With CDI.** `SeContainerInitializer.newInstance().initialize()` starts CDI, and Servlet's CDI module starts the server;
`scala-ee-jax-rs-cdi` adds the REST servlet of the classes it found to the deployment (12.3).

```scala
@Path("posts")
class BlogPosts(store: Store, clock: Clock, work: Work):    // the primary constructor takes beans
  @GET @Path("{id}") def read(@PathParam id: String): String = store.title(id).getOrElse(throw new NotFound(id))

@Provider
final class NotFoundMapper(uri: UriInfo) extends ExceptionMapper[NotFound]:   // a singleton; UriInfo through its proxy
  def toResponse(e: NotFound): Response = Response.status(404).entity(s"no post ${e.id} at ${uri.path}").build()
```

* A `@Path` class without a scope is a `@Dependent` bean, made for the request after the request filters and destroyed
  with it; one that declares a scope keeps it (`@Singleton @Path("stats")`).
* A `@Provider` is a `@Singleton` bean, without a client proxy; it reaches the request through the context beans
  `UriInfo`, `HttpHeaders`, `Request`, `SecurityContext` and `ResourceInfo`, which are request-scoped, and
  `Configuration`, a singleton.
* Interceptors and decorators of CDI apply to resource methods, which are called through CDI's method invoker.
* Every problem of the deployment is a CDI deployment problem, so `cdiValidate` fails the build of a module with a wrong
  resource method (`cdi-broken`). A provider that is a bean with injected dependencies and no constructor without
  parameters is not made in that check, nor are the problems its absence may cause reported, such as a result that
  only it writes; the deployment at the application's start has it and reports what is still wrong.
* With `scala-ee-jax-rs-json-mapper-cdi` beside it (since 1.2) `cdiValidate` also fails for a result or a body the JSON
  mapper cannot map (6), and for a `@UseView` that does not resolve, although the feature that takes the mapper bean is
  such a provider: `@Provider class Json @Inject() (mapper: JsonMapper) extends Feature`. The module makes the mapper
  without the container, from what needs nothing injected: every `JsonMapperCustomizer`, a `NamingStrategy`, an
  `Unwrapper`, a `PropertyResolver`, or the application's own producer of a `JsonMapper`, which may take the access
  control. So keep the mapper's settings in a customizer without dependencies (`cdi-broken-json`). Where one has
  dependencies nothing is checked, and `cdiValidate` prints why; the start checks the types in every case. A writer
  that a feature with dependencies registers for a type the mapper cannot map is not seen: make it a `@Provider` class
  of its own.

Authentication and authorisation are not this layer's: `SecurityContext` shows what the floor established, and a
request filter is the seam for a check (Q-RS10).

## 9. The client

```scala
val client = ClientBuilder.newBuilder.register(JsonMapperFeature(mapper)).build()

val post  = client.target(base).path("posts/{id}").resolveTemplate("id", "1").request("application/json").get[BlogPost]
val later = client.target(base).path("posts").request().rx().post[BlogPost](Entity.json(draft))   // a Future
```

`rx()` is the one asynchronous form and returns a `Future`; there is no `AsyncInvoker`. In a browser and on Node.js a
call must be asynchronous; the JVM and WebAssembly with JSPI (`FetchEngine.direct`) may wait where they stand. The
engine is the JDK's HTTP client on the JVM and `fetch` on Scala.js (11.4); a `Cancellation`, given to
an invocation (`.cancellation(c)`) or as a parameter of a proxy's method, cancels the call.

**Proxies over traits.** A trait that carries `@RestClient` is the description of a remote service:

```scala
@RestClient @Path("/service/posts")
trait BlogPostApi:
  @GET @Path("/{id}") @Produces("application/json")
  def read(@PathParam id: String): Future[BlogPost]

  @PUT @Path("/{id}") @Consumes("application/json") @Produces("application/json")
  def update(@PathParam id: String, post: BlogPost): Future[BlogPost]

val posts = client.target("").proxy[BlogPostApi]     // in a browser, relative to the page's origin
```

A method's parameters are the server's: `@PathParam`, `@QueryParam`, `@MatrixParam` (on the path's last segment),
`@HeaderParam`, `@CookieParam` (all in one `Cookie` header; not in a browser, whose cookies are its own), `@FormParam`,
one entity (JSON where the method names no `@Consumes`) and a `Cancellation`. A `Seq` repeats a parameter, an `Option`
that is `None` leaves it out. A path parameter's value is one segment, so a `/` in it is sent as `%2F`; Servlet's
container refuses that with 400 unless the server sets `ServerOptions.AllowEncodedSlash`, which a server whose
identifiers may hold a slash sets (`SeBootstrap.Configuration(server = _.setOption(ServerOptions.AllowEncodedSlash,
true))`). Since 1.1 a `@BeanParam` is sent as its parts, as the server binds them: its constructor's parameters, which
are `val`s so that the client can read them, and its annotated `var`s, a nested bean's too; a bean that is `null`
sends nothing (`client-tests`, `proxy-beans`). `@Context` and `@Suspended` have no meaning on a trait, nor on a bean's
part, and are problems.

The path a call is sent to is the trait's `@Path` and the method's, joined with one `/` between them, as Jakarta's
`UriBuilder.path` joins them: since 1.1 a final `/` is sent as declared, so `@Path("{username}/cloudcasts/")` goes as
`/ada/cloudcasts/`; empty segments are left out.

Every problem of a trait is reported together, in one `DeploymentException`, when the proxy is made. A status the
client does not expect becomes Jakarta's exception for it (`NotFoundException` and the others), which carries the
response, buffered, so its problem document can be read (section 6). `ClientContracts.compare` of the test
kit compares a trait with the server's model and names what has drifted (`mapper-tests`, `rs5-contracts`).

**The calls of a shared trait** (since 1.1). The trait a server's resource class implements (section 2) carries `@Path`
and no `@RestClient`, and its methods are written without `Future`, as the server implements them. A client calls it
through `calls`, where nothing waits, in a browser too:

```scala
@Path("posts")
trait PostApi:
  @GET @Path("{id}") @Produces("application/json")
  def read(@PathParam("id") id: String): BlogPost

val posts = client.target("/service").calls[PostApi]
posts(_.read("7")).foreach(post => ...)          // a Future[BlogPost]
posts(_.read("7"), cancellation)                 // cancelled with the caller's Cancellation
```

A call is a lambda that calls one method on its parameter, `_.read(id)`; anything else, and a name that two methods
share with the same number of arguments, does not compile. A method that returns a `Future` gives that `Future`. Its
parameters and problems are a proxy's, all together in one `DeploymentException` from `calls`, except that a result
without `Future` is none. `client-tests` runs it as `deferred-calls`.

**Streams of events** (since 1.2; section 5): `posts.events(_.changes())` for a contract, the method itself for a proxy,
`target.request().events[T]` for an address give an `EventStream[T]`. Each opening is a call of its own, with the client's
filters and headers. `foreach` takes the data; `open` takes an `EventReader`, which is also told of the connection:

```scala
val open = tasks.events(_.changes()).open(new EventReader[TaskChange]:
  def onEvent(event: SseEvent[TaskChange]): Unit = list.apply(event.data)
  override def onOpen(): Unit                    = list.reload()          // the first time, and after each loss
  override def onLost(cause: Throwable): Unit    = status.offline()
  override def onError(cause: Throwable): Unit   = status.refused(cause)  // a 401, a 404: it does not come back
)
```

A connection that is lost, or silent for too long, is made again by itself, after a second at first and at most every
half minute, with the id of the last event. `open.close()` or `client.close()` ends it. `readTimeout` bounds the time
until the answer begins, `maxResponseBytes` one event (`client-tests`, `events`).

**Redirects** are followed on every engine, and every header but `Authorization` goes along to another origin. A client
that sends a token in a header of its own is built with `followRedirects(false)`, since 1.1: the redirect is then the
response, and in a browser, which does not show it to the program, the call fails.

**Since 1.1** (A-RS3): `ClientBuilder.connectTimeout(d)`, `proxy(host, port)` (the JDK's engine; `fetch` refuses a
client with one) and `maxResponseBytes(n)`, which fails a call whose body is larger, by its `Content-Length` or while it
arrives; `client.close()`, after which a target or a call is an `IllegalStateException`; `client.target(link)` and
`client.invocation(link)` for a `Link` a response carries (`response.links`, `response.link("next")`). A proxy's
parameters go through the client's registered `ParamConverterProvider`s, else as the built-in types and an enum's case
name, also in `java.util.Optional` and `java.util` collections, and `JavaTimeParameters` gives the `java.time` types. On
the JVM an `InputStream` entity is sent as it is read and a result typed `InputStream` is given as the body arrives,
its read failing with an `IOException` past `maxResponseBytes`; `fetch` has both whole. `client.target(uri)` also takes
a `java.net.URI`.

**With CDI** (`scala-ee-jax-rs-client-cdi`, 11.7), `@RestClient("/service")` traits are beans; a bean that implements
`ClientTargets` gives each its base address, one that implements `ClientCustomizer` adjusts the `Client` bean, and
client filters may be beans. A call made inside a request is answered in that request's contexts. Since 1.1 the
`Client` bean is closed when the container shuts down, and the calls of every trait with `@Path` are a bean as well,
`DeferredCalls[PostApi]`; a contract carries no `@RestClient`, so a `ClientTargets` bean gives its base address
(`declared` is `""`), and the problems of one that a bean takes are deployment problems.

## 10. Tests

```scala
val server = RestTestKit.deploy(RestApplication.builder.resources(Reflection.of[Widgets]))
server.get("/widgets/7").text                                  // without a socket
val api = server.clientBuilder.register(JsonMapperFeature(mapper)).build().target(server.baseUri.toString).proxy[BlogPostApi]
```

The test kit serves the application on the in-memory floor and gives a client whose engine calls it in the same
process, on every platform. `deploy(builder, canBlock = false)` behaves as Node.js does, `autoRun = false` lets the
test run the server's turns itself (`runQueued`, `advance` for timers), so an order of interleaved requests can be
forced. `InMemoryFloor` alone, `new InMemoryFloor(app).call(MemoryRequest("GET", "/widgets/7"))`, needs no client.

**With CDI** (since 1.1, A-RS6) the container's application runs on the test kit with CDI's request context around each
request's turns, as Servlet's CDI integration binds it in a servlet container: request-scoped beans are made per
request and destroyed in the turn that answers it, a request that waits keeps its own across its turns.

```scala
val container = SeContainerInitializer().initialize()   // with a ServerStartup.Disabled bean, so no server starts
val rest      = RestCdi(container)
val server    = RestTestKit.serve(rest.application, rest.turns)
server.get("/api/posts/1", "X-Request" -> "K1").text
```

`cdi-tests` runs this as its scenario `cdi-test-kit` on four hosts.

**Streams of events** (since 1.2) run on the test kit as well: a client's stream hears what a hub publishes after
`server.runQueued()`, and `server.advance(1000)` lets a lost connection come back. For the server alone,
`server.call("GET", "/api/tasks/changes")` gives the exchange, whose `partial` is what was sent so far and whose
`disconnect()` is a client that leaves (`testkit-tests`, `Events.scala`).

## 11. Platforms

| | HotSpot | Native image | Node.js, JavaScript | Node.js, WebAssembly | Browser |
|---|---|---|---|---|---|
| The server's runtime | Yes | Yes, without metadata | Yes | Yes | — |
| Served by Scala EE Servlet | Yes | Yes | Yes | Yes | — |
| CDI | Yes | Yes | Yes | Yes | — |
| The client | Yes | Yes | Yes | Yes | Yes (JavaScript) |

On Node.js nothing blocks: results that wait are `Future`s or `AsyncResponse`, providers that wait use their `Async…`
forms. Shared code has no `java.time`, no `Locale`, no threads; the API's types keep it that way.

## 12. Calls outside HTTP and typed links

Two additions that Jakarta REST does not have, both in `com.anjunar.scalaee.rs.runtime` (10.7). They were experimental
until the pilot of RS7 carried them, the application's MCP tools and its `LinkBuilder`, and are part of the frozen API
since (Q-RS16; `docs/rs7/report.md` 3).

* **`application.invoker(resourceMethod).invoke(args*)`** calls a resource method as a request would make its instance
  (with CDI, the bean), with the same interceptors and stage 6's validation, but without matching, filters, entity
  providers and exception mappers: an exception reaches the caller, a `Future` stays one. Inside a request, an MCP
  tool behind one endpoint for instance, it runs in that request's contexts, so request-scoped beans are the caller's;
  the invoked method's own filters do not run, so a tool checks the method's policy itself (`method.annotations`).
  Outside every request, a job say, the caller activates a request context first, with CDI's
  `RequestContextController` (`activate()`, then `deactivate()` in a `finally`); the request's own beans, `SecurityContext`,
  `UriInfo`, `HttpHeaders`, `Request` and `ResourceInfo`, are not there, and a bean that uses one fails with
  `IllegalStateException` ("no REST request is bound to the active request context").
* **`application.link(Links.to[C](_.m(args)))`** gives a method's HTTP method and address from a call written as
  Scala: path parameters and query parameters, a bean parameter's among them, through their converters, so an entity
  becomes its id; `.variable(name, value)` gives a path variable no argument names. A helper over it must be `inline`
  with an `inline` function parameter, since `Links.to` takes the call apart at compile time:

  ```scala
  inline def create[C](inline call: C => Any)(using TypeToken[C]): LinkBuilder = LinkBuilder.of(Links.to[C](call))
  ```

Both are shown in `mapper-tests` (`rs5-invoker`, `rs5-links`) and in the pilot (`pilot-mcp`, `pilot-links`).
