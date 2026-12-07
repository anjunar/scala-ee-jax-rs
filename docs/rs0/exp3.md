# Scala EE JAX-RS — RS0, experiment 3: CDI

Experiment 3 of `docs/ARCHITECTURE.md` 18.1: resource classes as beans by a stereotype, an interceptor on a resource
method through an invoker, a dependent instance per request, the context types as request-scoped beans in a singleton
provider, a wrong path parameter that fails `cdiValidate` (A-RS8). The code is throwaway, in `rs0/exp3`, `rs0/exp3-wasm`,
`rs0/exp3-broken` and the seams of a CDI module added to `rs0/server`; nothing is published, nothing is committed.

Date 2026-12-07. Scala 3.9.0, sbt 2.1.2, Scala.js 1.23 (JavaScript, and WebAssembly with JSPI), Node.js 26.4.0, Oracle
GraalVM 25.0.4.1 (HotSpot and `native-image`). Scala EE CDI 1.0.0-SNAPSHOT (API, runtime, validator, `sbt-scala-ee-cdi`)
as published to `~/.ivy2/local` on 2026-12-05 (phase C6), and Reflection 1.0.0 from there, both read only; the mapper as
in experiment 7.

## 1. Result

| | Result |
|---|---|
| Scenarios | 4 scenarios on HotSpot, as a native image, on Node.js with JavaScript and with WebAssembly: `exp3Check` PASS, 4 golden files, none of them per platform; the raw output of all four is identical, 221 lines. The deployment that is wrong on purpose: 3 scenarios on HotSpot and on Node.js, identical. `exp1Check` and `exp7Check` after the server's new seams: PASS, their 220 and 107 lines unchanged |
| Resource classes as beans | **`addStereotype` alone makes no class a bean.** CDI as built discovers classes through a registry query over the bean-defining annotations, and an annotation that an extension declares a stereotype is not one of them, as in the specification. The extension also adds every `@Path` and `@Provider` class (`addAnnotatedType`); then each is a bean with the stereotype's scope, `@Dependent` and `@Singleton`, and a class that declares a scope keeps it (C51) |
| Invokers and interception | An invoker per resource method, built in `ProcessManagedBean`; the call through it is intercepted: the interceptor bound to `rename` runs, with the request bean injected into it. The resource class needs Reflection's intercepted subclass (S4) for that, and no client proxy and no class proxy. A final resource class with an intercepted method is CDI's own definition error at build time (C52) |
| A dependent instance per request | Made at stage 4, after the request filters, with its dependent object; destroyed with it at stage 11, once, in the request's own turn; none for a request a filter aborted. A resource class that declares `@Singleton` is made once and destroyed with the container. In 9 requests, 6 resource instances and 9 request-scoped beans, each made and destroyed once. A-RS8 verified, with C51; R-RS10 did not occur (C53) |
| Context types in singleton providers | `UriInfo` and `HttpHeaders` as request-scoped synthetic beans behind client proxies, generated from `cdiProxyShapes`, in a `@Singleton` exception mapper and a `@Singleton` filter: each request's own path and header, on all four targets. The mapper writes the problem's `instance`, which experiment 7 left out (C56) |
| Problems as CDI problems | As definition errors on each resource class's bean, `cdiValidate` fails with the model's three problems and CDI's own, at the class's line, on the JVM and on Scala.js alike. **As deployment problems, as 12.3 says, they disappear behind any definition error of CDI's**, since CDI then does not fire `AfterDeploymentValidation`, and alone they are reported on the extension, not on the class (C54) |
| Waiting, with CDI's request context | Experiment 4's result (C42) again, with CDI: the runtime goes on in a later turn of the request, its context bound again by the snapshot of the set-up action, and every line is right. Where the future completes instead, B's stages 8 to 11 run in A's turn, and the singleton filter's `UriInfo` gives A's path for B's response (C57) |
| The application's own callbacks | **`Contexts.propagating(ec)` gives a callback on a future that is not yet complete the context of whoever completes it**: it captures when a task is submitted, and a `Future` submits its callback on completion. B's callback saw A's request bean, or none. A snapshot taken in the resource method and run around the callback is right (C55) |

Evidence: `docs/rs0/evidence/exp3/` (the summary of `exp3Check`, CDI's deployment reports of `exp3` and `exp3-broken`,
the summaries of `exp1Check` and `exp7Check` after the change). Golden logs: `rs0/exp3/golden/`,
`rs0/exp3-broken/golden/`.

## 2. What ran

**The server's seams** (`rs0/server`, `Server.scala`). Beside experiment 7's, the `Glue` gets those of a CDI module
(9.3, 12.3); without a glue the server behaves as before:

* `provider(descriptor)`: at deployment, a provider's one instance. The server makes one through its constructor if the
  glue gives none.
* `lease(method)`: at stage 4, the request's resource instance as a `Lease`, released at stage 11 (7.1).
* `caller(method)`: at deployment, what calls the method at stage 7; the deployment report names it.
* `entered(context)`: at stage 1, the request's context, for the module's request-scoped holder.
* `handle(request, execute)(done)`: a `Future` result that is not complete ends the turn; stages 8 to 11 run in a turn
  that `execute` starts on the request's execution (8.1), as in experiment 4's runtime.
* `ResourceModel.problemsByClass`: the model's problems by the resource class they belong to.

**The module's stand-in** (`rs0/exp3`, `Module.scala`, 130 lines of code without comments, the experiment's switches
included), on CDI's API as built:

* `RestExtension`, a portable extension (CDI 10.1). On `BeforeBeanDiscovery` it declares `@Path` a stereotype with
  `@Dependent` and `@Provider` one with `@Singleton`, builds the resource model, and adds each concrete class that
  carries `@Path` or `@Provider` with `addAnnotatedType`. On `ProcessManagedBean` it builds an invoker for each
  resource method of the bean's class (`createInvoker(member).build()`, CDI 10.6) and adds the class's problems as
  definition errors. On `AfterBeanDiscovery` it adds three request-scoped synthetic beans: `CurrentRequest`, the holder
  of the request's context, and `UriInfo` and `HttpHeaders`, produced from it. On `AfterDeploymentValidation` it adds
  the problems as deployment problems, in the other mode.
* `CdiGlue`: providers through `getReference`; the resource instance per request through `getReference` with a
  creational context of its own, whose `release()` is stage 11; the call through the extension's invoker; the holder
  set at stage 1.
* `UriInfo`, `HttpHeaders` and `CurrentRequest` are traits, described through a marker annotation that carries
  `@reflect @notInherited`, as Servlet's S5 marks its own, and registered for client proxies through `cdiProxyShapes`.

Three switches serve the scenarios: discovery by the stereotypes alone or with `addAnnotatedType`; the problems on each
bean or after validation; classes the extension leaves out.

**The application** (`App.scala`): `Store` (`@Singleton`); `Clock` (`@Dependent`, destroyed with whoever injects it);
`RequestWork` (`@RequestScoped`), which reads the request's `X-Request` header through `HttpHeaders` and is the request
bean the log reads; `@Audited`, an interceptor binding, and its interceptor, which injects the request bean; `BlogPosts`,
a `@Path` class without a scope, with `Store`, `Clock` and the request bean in its constructor and four resource methods,
of which `rename` is intercepted and `slow` returns a `Future` that another request completes; `Stats`, a `@Path` class
that declares `@Singleton`; `NotFoundProblems`, a `@Provider` exception mapper that injects `UriInfo`; `RequestLog`, a
`@Provider` request and response filter that injects `UriInfo` and `HttpHeaders`.

**The floor** (`Floor.scala`): 8.1's floor as one queue of turns on every platform, so that the logs are equal, with the
stand-in for Servlet's CDI set-up action (Servlet S5, 12.2) around each turn. In a request's first turn the request
context is activated through `RequestContextController` inside a snapshot taken where none is active; it is captured with
`Contexts.snapshot()` when the turn ends before the request does, bound again with `snapshot.run` in each later turn,
and deactivated at the end of the turn in which the request ended. The log is experiment 4's: `B.2 [B]` is request B's
code in B's second turn, seeing B's request bean through its client proxy; `B@A.1 [A]` is B's code in A's first turn,
seeing A's; `B@- [-]` is B's code outside every turn, seeing none. Code that belongs to no request, a dependent object,
a singleton or an interceptor, logs with the turn alone.

**The deployment that is wrong on purpose** (`rs0/exp3-broken`, not in the root aggregate): `Misnamed`, a `@Path` class
whose template names `{id}` while its parameter is `@PathParam("key")`, with a query parameter of a class no converter
supplies; `Sealed`, a final `@Path` class with `@Audited` on its method.

| Scenario | What it shows |
|---|---|
| `3-discovery` | Which classes are beans, with which scope and stereotypes, by the stereotypes alone and with `addAnnotatedType`; the invokers; the synthetic beans; the routes with what calls them; the providers |
| `3-lifecycle` | Nine requests: two reads, a request the filter aborts, two misses mapped by the singleton mapper, an intercepted change and a read of it, two calls of the singleton resource class; the container closed |
| `3-waiting` | B's resource method returns a future that A's request completes; B's own callback on four execution contexts |
| `3-counterexample` | The same with a runtime that goes on where the future completes |
| `3-broken-per-bean`, `3-broken-after-validation`, `3-broken-after-validation-without-sealed` | `exp3-broken`'s bootstrap at run time: the problems on the beans; after validation; after validation, `Sealed` left out |

`exp3Check` runs `cdiValidate` and `cdiReport` for `exp3` and `exp3-broken` on the JVM and on Scala.js, requires the
first to pass and the second to fail, compares the broken deployment's diagnostics with
`exp3-broken/golden/validate.txt`, runs the broken program on HotSpot and Node.js, and the program on four targets.
Re-run: in `rs0/`, `sbt exp3Check` (`SCALA_EE_SKIP_NATIVE_IMAGE=1` leaves the native image out).

## 3. What the scenarios show

### 3.1 Resource classes as beans

```
the stereotypes alone (addStereotype, no addAnnotatedType):
  BlogPosts: not a bean
  NotFoundProblems: not a bean
  RequestLog: not a bean
  Stats: a bean, scope @Singleton, stereotypes Path
  invokers: 1
the stereotypes, and every @Path and @Provider class added (addAnnotatedType):
  BlogPosts: a bean, scope @Dependent, stereotypes Path
  NotFoundProblems: a bean, scope @Singleton, stereotypes Provider
  RequestLog: a bean, scope @Singleton, stereotypes Provider
  Stats: a bean, scope @Singleton, stereotypes Path
  invokers: 5
```

CDI as built finds bean classes with one registry query over the bean-defining annotations, answered from the modules'
indexes, which the build wrote (CDI 4.4, ADR-C04). `addStereotype` makes the annotation model report `@Path` as a
stereotype wherever the bootstrap reads a class (CDI 10.2), but that query does not see it. The specification draws the
same line: its bean-defining annotations are the scopes, `@Interceptor` and the annotations annotated with `@Stereotype`
(S §2.5.1). `Stats` is found by its own `@Singleton`, keeps that scope and carries the stereotype as well. With
`addAnnotatedType`, which makes a described class a bean without a bean-defining annotation (CDI 10.2), the stereotype
gives the scope. The model finds the same classes in the registry (`annotatedWith`), so the extension adds what the
model has.

The rest of the deployment report:

```
  CurrentRequest: a synthetic bean of RestExtension, scope @RequestScoped
  UriInfo: a synthetic bean of RestExtension, scope @RequestScoped
  HttpHeaders: a synthetic bean of RestExtension, scope @RequestScoped
  POST /posts/gate -> BlogPosts.open(header 'X-Request': String): String; called by CDI's invoker
  GET /posts/{id} -> BlogPosts.read(path 'id': String): String; called by CDI's invoker
  PUT /posts/{id} -> BlogPosts.rename(path 'id': String, query 'title': String): String; called by CDI's invoker
  GET /posts/slow/{how} -> BlogPosts.slow(path 'how': String, header 'X-Request': String): Future[String]; called by CDI's invoker
  GET /stats -> Stats.count(): String; called by CDI's invoker
  providers: NotFoundProblems priority 5000, RequestLog priority 1000
```

CDI's own report (`cdiReport`, the same on the JVM and on Scala.js) has `BlogPosts` "intercepted by its subclass", the
request bean and the three synthetic beans each with a "trait proxy", and every other bean without a proxy. Reflection
noted at build time that it could not give `BlogPosts` a delegating class proxy (S5), since its initialiser runs code
(R138, an info). Nothing needs one: the resource class is `@Dependent`, and interception goes through the subclass.

### 3.2 A request's resource instance

```
L1 arrives: GET /posts/1
L1.1 [L1] request filter: /posts/1, X-Request L1
L1.1 [L1] resource instance BlogPosts#1 created with Clock#1
L1.1 [L1] resource method read(1) on BlogPosts#1, tick 1, work of L1
L1.1 [L1] response filter: 200 for /posts/1
L1.1 [L1] resource instance BlogPosts#1 destroyed
L1.1 [L1] Clock#1 destroyed
L1.1 [L1] response 200 [Content-Type: text/plain] First post
L1.1 [L1] request context destroyed
L3 arrives: GET /posts/1 [X-Block: yes]
L3.1 [L3] request filter: /posts/1, X-Request L3
L3.1 [L3] request filter aborts with 403
L3.1 [L3] response filter: 403 for /posts/1
L3.1 [L3] response 403
L3.1 [L3] request context destroyed
```

The order is 7.1's: the request filters, then the instance (stage 4), the call, the response filters, the release
(stage 11), then the response is complete. The resource class's constructor takes three beans; `@PostConstruct` runs in
the request's context and sees its request bean. The release destroys the instance and its dependent `Clock` once. A
request that a filter aborts never makes an instance. Each of the six requests to `BlogPosts` made a new instance with a
new `Clock` (`BlogPosts#1` to `#6`), whose count starts at 1 each time: nothing dependent survives a request.

The singleton resource class is made at its first request and destroyed with the container; the creational context
that each request releases destroys nothing of it:

```
L8.1 [L8] resource instance Stats#1 created with Clock#7
…
L8.1 [L8] response 200 [Content-Type: text/plain] Stats#1 answered 1 times
…
L9.1 [L9] response 200 [Content-Type: text/plain] Stats#1 answered 2 times
…
the container closes:
- [-] resource instance Stats#1 destroyed
- [-] Clock#7 destroyed
request beans made: 9, destroyed: 9
```

### 3.3 Interception, and the context types in singletons

```
L6 arrives: PUT /posts/2?title=Renamed
L6.1 [L6] request filter: /posts/2, X-Request L6
L6.1 [L6] resource instance BlogPosts#5 created with Clock#5
L6.1 [L6] interceptor Audit: rename(2, Renamed), work of L6
L6.1 [L6] resource method rename(2, Renamed) on BlogPosts#5
…
L4.1 [L4] mapper NotFoundProblems: instance /posts/9
L4.1 [L4] response filter: 404 for /posts/9
L4.1 [L4] response 404 [Content-Type: application/json] {"title":"not found","detail":"no post 9","instance":"/posts/9"}
```

The invoker's call is a business method invocation: the interceptor runs before the method, with its arguments, and its
injected request bean is L6's. The mapper and the filter are singletons made once at deployment; through the client
proxies of `UriInfo` and `HttpHeaders` they read the path and the header of the request whose context is bound: `/posts/9`
for L4, `/posts/8` for L5, each request's own in every line. The mapper's problem carries `instance`, which experiment 7
left out because it needed this (C48).

### 3.4 Waiting: the runtime's continuation and the application's callback

B's resource method returns a future that A's resource method completes; the server goes on with B in B's own second
turn, its context bound again. In every round:

```
B.1 [B] resource method slow(…) waits for the gate
A arrives: POST /posts/gate
A.1 [A] resource method open() opens the gate
…
A.1 [A] request context destroyed
B.2 [B] response filter: 200 for /posts/slow/…
B.2 [B] resource instance BlogPosts#1 destroyed
B.2 [B] Clock#1 destroyed
B.2 [B] request context destroyed
```

B's own `map` on the future is the application's code, and where its callback runs is the application's choice:

| B's callback on | Where it ran | It saw |
|---|---|---|
| `ExecutionContext.parasitic` | `B@A.1`: inside `Gate.open`, in A's turn | A's request bean |
| `Contexts.propagating(parasitic)` | `B@A.1`, in A's turn | A's request bean |
| `Contexts.propagating` over a task of the floor | `B@-`: after A ended, outside every turn | none |
| a `Contexts.snapshot()` taken in the resource method, `snapshot.run` around the callback | `B@A.1`, in A's turn | B's request bean |

`Contexts.propagating(ec)` captures "on the submitting thread" when a task is submitted (CDI's API documentation), and a
`Future` submits a callback to its execution context when it completes, or at once if it is complete already; never
when a callback is registered on a future that is still waiting. Such a callback therefore gets the contexts of whoever
completes the future: here another request's, and over the floor's task A's context after it was destroyed, which is
inactive. Only a snapshot taken where the callback is
registered carries B's context, on all four targets. The runtime's own continuation does not depend on this: it goes
through `execute` and B's snapshot (C57).

### 3.5 The counterexample

The same with a runtime whose later stages run where the future completed:

```
A.1 [A] resource method open() opens the gate
B@A.1 [B] the callback (snapshot) runs
B@A.1 [A] response filter: 200 for /posts/gate
B@A.1 [A] resource instance BlogPosts#1 destroyed
A.1 [A] Clock#1 destroyed
B@A.1 [A] response 200 [Content-Type: text/plain] opened by A; the callback saw B
A.1 [A] the gate is open
…
B.2 [B] request context destroyed
```

B's stages 8 to 11 run inside A's resource method. B's callback is right, since it carries its own snapshot, but the
singleton filter logs A's path for B's response, because its `UriInfo` resolves through A's context, and B's instance and
its `Clock` are destroyed in A's turn. Three of B's lines see A's bean. Experiment 4 showed the same with a stand-in for
the request context (C42); with CDI the visible damage is in the context types, which every singleton provider reads.

### 3.6 Problems at build time and at run time

`cdiValidate` of `exp3-broken`, on the JVM and on Scala.js, with the same four diagnostics (`validate.txt`):

```
C199 error com.anjunar.scalaee.rs.rs0.exp3.broken.Misnamed: added by an extension in ProcessBean: com.anjunar.scalaee.rs.rs0.exp3.RestProblem: Misnamed.one: the template's variable 'id' has no parameter
  at exp3-broken/src/main/scala/com/anjunar/scalaee/rs/rs0/exp3/broken/Broken.scala:17:7
C199 error … Misnamed.one: the path parameter 'key' has no variable in /broken/{id}
C199 error … Misnamed.one: the query parameter 'at' is a Coordinates, which no converter supplies
C125 error com.anjunar.scalaee.rs.rs0.exp3.broken.Sealed: its business methods get have interceptors, but Scala EE Reflection has no proxy for it: … make the class extendable with a public bean constructor, or let it implement a trait (9.1)
  at exp3-broken/src/main/scala/com/anjunar/scalaee/rs/rs0/exp3/broken/Broken.scala:22:13
```

The model's problems are definition errors on `Misnamed`'s bean. The subject of an error added in `ProcessBean` is the
bean, so the validator places it on the line that declares the class, which is where a build server's client shows it
(CDI 12.4, E-C37); the message names the method. The same bootstrap at run time:

| Mode | The bootstrap throws |
|---|---|
| On each bean (`ProcessBean.addDefinitionError`) | `DefinitionException` with 4 problems: the three C199 and C125 |
| After validation (`AfterDeploymentValidation.addDeploymentProblem`) | `DefinitionException` with 1 problem: C125 alone |
| After validation, `Sealed` left out | `DeploymentException` with 3 problems, each `C299 error com.anjunar.scalaee.rs.rs0.exp3.RestExtension: added in AfterDeploymentValidation: …` |

CDI fires `AfterDeploymentValidation` only for a deployment without errors (its `Bootstrap`), so the module's problems
wait behind any of CDI's own, and a developer fixes the build twice. When they do appear, their subject is the
extension, and the validator places a problem at its subject's declaration (read in the validator; the build ran with
the problems on the beans): in the module, not in the application's resource class. `AfterBeanDiscovery` is fired
whatever `ProcessBean` collected, and its definition errors join the same list before validation.

## 4. What changes in the architecture

For draft 0.4, in addition to MATERIAL.md's C14 to C30, experiment 5's C31 to C36, experiment 4's C37 to C43 and
experiment 7's C44 to C50:

| # | Where | Change |
|---|---|---|
| C51 | 12.3, 17.2 | 12.3's first row: the extension declares the stereotypes **and adds the classes** that carry `@Path` or `@Provider`, which the model finds in the registry, with `BeforeBeanDiscovery.addAnnotatedType`. A stereotype an extension declares gives the scope of a class that is a bean, not discovery: CDI as built discovers through a registry query over the bean-defining annotations (CDI 4.4, ADR-C04), and the specification's list counts annotations annotated with `@Stereotype` (S §2.5.1). A class that declares a scope keeps it, and is found by it (3.1). A-RS8 verified with this change |
| C52 | 9.3, 12.3 | The invoker row verified: one invoker per resource method from `ProcessManagedBean.createInvoker`, the call a business method invocation through Reflection's intercepted subclass (S4), the interceptor's own injection points resolved in the request's context. No client proxy and no class proxy (S5) for a resource class (Q-RS8): Reflection cannot make the latter for a class whose initialiser runs code (R138), and nothing asks for it. A final resource class with an intercepted method is CDI's C125, which `cdiValidate` reports with its remedy (3.6); 9.3 cites it instead of a rule of its own |
| C53 | 9.3, 12.3, 17.1, 18.1 | The dependent instance per request verified on four targets: `getReference` with a creational context of its own at stage 4, after the request filters, and none for an aborted request; `CreationalContext.release()` at stage 11, which destroys the instance and its dependent objects once, in the request's own turn. A resource class with `@Singleton` is made at its first request and destroyed with the container; the release destroys nothing of it (3.2). The primary constructor takes beans (12.3's row "Constructors"). Q-RS8's recommendation holds; R-RS10 did not occur, and 18.1's kill criterion for CDI is not reached |
| C54 | 9.4, 12.3 | **The problems of 9.4 are added as definition errors, not as deployment problems**: a resource class's problems on its bean in `ProcessBean.addDefinitionError` (CDI's C199), the deployment's problems that belong to no one class in `AfterBeanDiscovery.addDefinitionError`, which CDI also reports before validation (read in its code, not run). As deployment problems (`AfterDeploymentValidation`, C299) they appear only when CDI found no definition error of its own, and on the extension rather than on the class; as definition errors on the bean they come with CDI's own in one build, on the line that declares the resource class, on the JVM and on Scala.js (3.6) |
| C55 | 8.4, 10, 17.4 | A callback the application registers on a future that another request, or another thread, completes runs with the completer's contexts under `Contexts.propagating(ec)`, which captures when the task is submitted, that is on completion (3.4). The guide says so and shows the form that works: a `Contexts.snapshot()` taken where the callback is registered, run around it. XR-RS2 gains a point, proposed and not sent: CDI's documentation of `Contexts.propagating` names this case, and an execution context that captures when it is made would let `map(f)(using …)` carry the registering code's contexts |
| C56 | 10.4, 12.3 | The context types as request-scoped synthetic beans verified in a singleton mapper and a singleton filter on four targets (3.3). Two details for 12.3: the module holds the request's context in a request-scoped synthetic bean of its own, set at stage 1, from which the context types are produced, as Servlet's request bean is held (Servlet S5); and the traits are described where they are declared, through an annotation that carries `@reflect`, so that their client proxies can be generated. C48's `instance` comes from `UriInfo` in this way |
| C57 | 8.1, 8.4, 12.3 | C42 verified with CDI's request context and client proxies: continued through `execute`, in a turn whose context the set-up action bound again with its snapshot (Servlet S5), every line of every request saw its own beans on four targets; continued where the future completed, B's stages 8 to 11 ran in A's turn, and a singleton filter's `UriInfo` gave A's path for B's response (3.5). 12.3's row "the request context" holds: this module adds nothing |
| C58 | 12.3, 13, 17.4 | The build of a module on Scala.js: `sbt-scala-ee-cdi` adds the container as a Runtime dependency, which Scala.js does not link; the module's Scala.js rows move it to Compile, as Servlet's do. XR-RS2 gains a second point, proposed and not sent: the plugin does this itself on a Scala.js row. `cdiValidate` and `cdiReport` of a Scala.js row gave the JVM row's report and diagnostics for both deployments, as CDI's phase C6 says. That does not answer scalajs-ui's XR-U1, a program for Scala.js only: every library here has a JVM variant |

## 5. Limits

* The server is RS0's, and the stand-in's seams are this experiment's, not the API of 9.3 and 12.3 they stand for. The
  context types are reduced to a few members; `Request`, `SecurityContext`, `ResourceInfo` and the application-wide
  ones were not made.
* The floor is one queue on every platform, for equal logs, with a stand-in for Servlet's set-up action; experiment 6
  puts the server on Servlet's container and its CDI module.
* Interceptor bindings on a method only, not on a class; no decorators, no session scope, no `@ActivateRequestContext`.
* The problems after validation were run at run time only: `cdiValidate` ran with the extension's default, on the
  beans. Problems of the deployment as a whole in `AfterBeanDiscovery` were read in CDI's code, not run.
* Nothing was timed but the validation: `cdiValidate` costs the build a forked JVM of 0.4 to 0.7 seconds on this machine,
  of which the bootstrap is 230 to 310 ms. The bootstrap at run time and a request through the invoker are RS3's to
  measure (15.2).
