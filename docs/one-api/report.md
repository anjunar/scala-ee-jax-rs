# Scala EE JAX-RS — 1.1: one API for the server and the client

| | |
|---|---|
| Date | 2026-12-08 |
| Branch | `master`, 1.1.0-SNAPSHOT. `1.0.x` holds 1.0 and is not touched here |
| Asked by | The owner's decision of 2026-12-08 for one JAX-RS API, "nur eine einzige und nicht 2" and "Ja, umstellen": one trait that the server's resource class implements and a client calls, no second copy of the contract for the client (`ANJUNAR-STACK-PLAN.md`, Q-AS14 and the items A-RS8 to A-RS12). The project's coordinator passed the items on in the order proposed, A-RS8 first. The owner's word of the same day stands: decide as much as possible without him, ask only where a decision is really hard |
| Evidence before | `_stack/lab/one-rest-contract` (README, `Contracts.scala`, the sketch of a deferred call in `support/`): a trait with plain parameters serves both sides on 1.0.0 already |
| Architecture | `docs/ARCHITECTURE.md` draft 0.23, the changes C155 to C161 and C163 of section 8 |

The stack's plan names its items A-RS8 to A-RS12. `docs/ARCHITECTURE.md` uses some of the same ids for its assumptions
(17.2), so there they are written "the stack plan's A-RS*n*".

## 1. State

| Item | What it is | State |
|---|---|---|
| A-RS8 | `@Path` on a trait counts for the class that implements it | Built (2) |
| A-RS9 | `@BeanParam` in a client's call | Built (3) |
| A-RS10 | Deferred calls, `calls(_.read(id)): Future[R]`, with Scala EE UI's A-U6 | Built (4); A-U6 is Scala EE UI's |
| A-RS11 | One type for a change on both sides, a design for the mapper first; since the owner's decision of 18:35 the entity itself as the parameter on both sides, no change type | Built (6) in the owner's form, `save(@PathParam("id") user: User, body: User): Future[User]` (`entity-design.md`); `Change[T]` (`change-design.md`) is not built |
| A-RS12 | One trait on both sides on five hosts; 11.3's table; the guide | Built (5), the create and the save with A-RS11 (6) |

## 2. A-RS8: a class takes `@Path` from its trait

Jakarta REST inherits no annotation of a class or an interface (Spec 3.6), and 1.0 added one case only: a concrete
class that inherits `@Path` from a base class (R-RS9). For one API the class must take it from the trait it
implements.

* **The model** (`ModelBuilder.isRoot`) takes a concrete class whose effective annotations hold `@Path`: its own, a
  base class's or a trait's, a parent trait's included. `@Produces`, `@Consumes` and name bindings were read from the
  effective view already, so the trait's count too, the class's own first. A method's annotations come from the trait's
  method as before (5.3, A-RS2).
* **One path.** A class with two different paths among the `@Path`s it declares and inherits is a deployment problem,
  which names each path and where it is written: `Both: more than one @Path, 'one/right' on RightApi, 'one/left' on
  LeftApi; a resource class has one path, on itself or on one of its traits or base classes (5.3)`. The same path
  written twice, `one/same` on the trait and `/one/same/` on the class, is one. RESTEasy 7.0.5 takes the first it finds,
  the class's, then a direct interface's, then the superclass's, without a word, and never an interface's parent
  (`AnnotationResolver.getClassWithAnnotation`, read in its sources); DR-44 records the difference.
* **CDI.** The extension lists the classes with `registry.annotatedWith[Path]`, which is the effective view, so a class
  that implements a trait with `@Path` is found and made a dependent bean without a change. Its invokers were not: the
  extension made one for each method whose CDI annotated method carries an HTTP method or `@Path`, and CDI's annotated
  type holds the class's own annotations only, so the first run called `Shelf.title` through Reflection's dispatcher,
  past CDI's interceptors (`cdi-discovery`: 9 invokers for 10 methods). The extension now takes the model's reading of
  a method as well, the trait's annotations included (F-OA-1), and the method is called through CDI's invoker.
* **The client.** Its planner reads a trait's `@Path`, `@Produces` and `@Consumes` with `annotation[A]`, which is the
  effective view too, and the client's CDI module finds `@RestClient` traits with `annotatedWith`. So a child trait
  takes both from its parent, unlike what 5.3 said of the client since draft 0.4. 5.3 is corrected; A-RS12 runs it.
* **The checks.** `serverCheck` has the scenario `one-trait` (`server-tests/.../One.scala`): a trait with the path, a
  media type, a name binding and two methods, implemented by a class without an annotation; a path and a media type
  on a parent trait; the same path on the class and its trait, with the class's own `@Produces` first; and three
  deployments that fail, two traits with two paths, an own path beside the trait's, and an abstract class listed as a
  resource. `cdiCheck`'s `cdi-test-kit` sends one request more, to `Shelf`, a bean through its trait `ShelfApi`,
  with its dependent `Clock` released after the request; `cdi-discovery` lists it and counts its invoker.

## 3. A-RS9: `@BeanParam` in a client's call

The stack's 68 search beans make a table's call a bean parameter, which a client trait refused since RS6 (F-RS6-7):
`SearchApi.find: the parameter 'search' carries @BeanParam, which a client trait does not take`.

* **The plan** (`Proxies.plans`) reads a bean parameter as the server binds it (7.2): the class's primary
  constructor's parameters and the members that carry a parameter annotation, each planned as a method's parameter
  would be, a nested `@BeanParam` too. Each part reads its value from the bean by the property of its name, as
  `LinkResolver.bind` does for a typed link. A part is a plan of the new kind `Bean`, whose `leaves` are the plans
  that send, so the checks of a method (a path variable without a value, an entity beside form parameters) see a
  bean's parts too.
* **What the server allows and the client cannot do.** A constructor's parameter that is no `val` is bound by the
  server through the constructor and cannot be read by the client: a problem that says to declare it a `val`. A part
  with `@Context` or `@Suspended`, which a client cannot fill, is a problem, as on a method's parameter (DR-38), and so
  is a part without a parameter annotation and a class that contains itself.
* **Two values for one path variable** are a problem of the trait since 1.1, a bean's and a method's or two of a
  method's: the client could send only one of them. On the server both parameters read the same variable.
* **A bean that is `null`** sends none of its parts. A form bean that is `null` still makes the call a form's, as its
  declaration does.
* **`ClientContracts.compare`** compares a bean's parts one by one, on the trait's side and on the server's.
* **The check.** `clientCheck`'s new scenario `proxy-beans`: a bean with a path variable, matrix parameters and a
  nested bean with two query parameters and a header member; the same with the nested bean `null`; a form bean beside
  a method's own form parameter; and the five problems above. `proxy-problems` changed: `WrongApi.bean` names the four
  constructor's parameters of `BlogPost` that carry no annotation, where it said that a trait takes no `@BeanParam`.
  Same log on the five hosts.

## 4. A-RS10: deferred calls

A contract is written without `Future`, as the server implements it. A proxy of a method without `Future` waits, and
where the platform cannot wait, in a browser and on Node.js, it is refused when the proxy is made (Q-RS17). A shared
trait carries no `@RestClient` either, which would make it a client bean on the server too, so no proxy of it exists.

* **The API.** `target.calls[PostApi]` plans the trait as a proxy's planner does, with one rule less: a result without
  `Future` is no problem, since nothing waits. Every other problem of the trait is thrown together in one
  `DeploymentException`. `posts(_.read(id))` is a `Future[BlogPost]`, `posts(_.read(id), cancellation)` the same
  with the caller's `Cancellation`, used where the method has no parameter of that type. A method that returns a
  `Future` gives that `Future`, chosen by a given (`DeferredCalls.Flat`), not a second level.
* **The macro.** `DeferredCalls.dissect`, after the server's `LinkMacro`, takes the lambda apart where it is written:
  its body must call one method on the lambda's parameter, every parameter list in order, and becomes the method's
  name and its arguments, evaluated at the call. Anything else does not compile, and neither does a name that two
  methods of the trait share with the same number of arguments, since the plan is found by name and count. A concrete
  method of the trait is no call: its `Future` fails with an `IllegalArgumentException`.
* **The client's plan.** `MethodPlan.call` takes the caller's `Cancellation` and `deferred`, by which it never waits.
  No proxy shape is used, so nothing is generated for the trait beyond its description.
* **With CDI** (Q-RS18's targets). `RestClientCdiExtension` adds a `@Singleton` bean `DeferredCalls[T]` for every
  trait with `@Path`, its own or a parent's: `final class TaskView(tasks: DeferredCalls[TaskApi])`, or
  `inject[DeferredCalls[TaskApi]]` in a component, which is what A-U6's `call(api)(_.read(id))(onSuccess)` takes. Its
  target is found as a proxy's: a `ClientTargets` bean names it, else `@RestClient`'s value, which a contract does not
  carry, so `declared` is `""` and a frontend names its server's base address once, in its `ClientTargets` bean. The
  extension observes `ProcessInjectionPoint` and checks the contracts an injection point asks for at deployment; one
  that only a programmatic lookup asks for is checked when its calls are first made. A bean for every such trait, not
  only for those an injection point names, is what a component's `inject` needs, which no injection point announces.
  On a server that uses the client's module too, its resource traits get a bean each, which costs nothing until used.
* **The checks.** `clientCheck`'s new scenario `deferred-calls`: what the macro refuses (`_.read("1").title`, an
  overloaded `find`), checked with `typeCheckErrors`; a method without `Future`, a list, a `Response` on a 404, a
  `Unit`, a method that returns a `Future`, a 404 that fails the `Future`, a concrete method, a call cancelled through
  the `Cancellation` beside the lambda, and a trait whose calls are refused. Same log on the five hosts. `cdiCheck`'s
  `cdi-rest-client`: the program's own `ShelfApi`, which `Shelf` implements, called through its bean outside a request
  and from a resource method, `Borrow`, while its request waits; the client's response filter runs in that request.
  `cdiValidateCheck`: `cdi-broken` fails with a contract a bean asks for whose method takes `@Context` as well.

## 5. A-RS12: one trait on both sides

* **The contract** (`mapper-tests`, `PostContract`): plain parameters, a query parameter and a bean parameter, an
  entity as path parameter, a method whose result is a `Future`, a method an administrator may call, all with the
  application's views and policy annotations, written without `Future` elsewhere and without `@RestClient`. Its path
  and media type are on a parent trait, `PostPaths`, so the client's reading of a parent trait (5.3, written from the
  sources in C155) runs too. `PostResource` implements it without an annotation of its own; a client of the test kit
  calls it through `calls[PostContract]` with the same mapper's feature.
* **An entity as path parameter.** The server loads it through its `EntityLoader`, as before. The client had no way to
  send one but a `ParamConverterProvider` of the application on its side (the lab's check of 17:12). The feature now
  registers one on the client, `Identities`: for a class whose binding has an identity (`mapper.bindingOf(tpe).identity`)
  the identity as the mapper writes it (`identityJson`, the mapper's A-J7), a string's text or a number's lexeme. This is
  the client's half of `EntityLoader` that the stack plan's A-RS11 row names; it does not depend on how a change is sent.
  An object without an identity fails the call before it is sent, and a deferred call now fails its `Future` for such a
  value instead of throwing at its caller.
* **The run** (`one-contract`, the same log on four hosts): the server's model of the class, five methods from the
  traits; an entity by its identity, loaded, written with `FullPost`; a bean parameter on two pages; plain parameters;
  a `Future` on both sides; a 404; a 403 from the policy; an object without an identity.
* **Five hosts.** The test kit's client and server run in one program on HotSpot, in a native image and on Node.js with
  both backends; a browser has no server of this runtime, so the fifth host is `client-tests`' `deferred-calls`, the
  same kind of trait called in Chromium against the recording server.
* **An entity as the body** of a create and of a save is A-RS11's (6), run in the same scenario.
* **F-C2-1 (from the stack's port).** `MediaType.APPLICATION_JSON` and the other names were plain `val`s, which an
  annotation cannot name for Reflection (R102), so the port wrote string literals. They are `final val`s now, constants;
  `one-contract`'s parent trait names `MediaType.APPLICATION_JSON` with no warning, and `apiCheck` against 1.0.0 passes.

## 6. A-RS11: the entity itself as the body of a save

The owner decided on 2026-12-08: at 18:35 that a contract's methods take the entity itself and name no change type
("Ja, umstellen"), at 18:48 that the client sends the whole object and the server loads the entity and applies the
document ("Ja so ist richtig"), at 18:49 the signature, `save(@PathParam("id") user: User, body: User): Future[User]`
("Übrigens ist die Signatur so richtig"). The design is `entity-design.md`; `change-design.md`'s `Change[T]` is not
built.

* **The rule** (`JsonMapperFeature`'s binders `Entities` and `WaitingEntities`): an entity parameter without a binding
  annotation, of a type a loader loads, in a method with exactly one path or query parameter of the same type, is the
  stored object that parameter names with the document applied. The loader loads it by that parameter's value, none
  is 404; the checks see it as loaded, with the document; `mapper.prepare` with the parameter's view, else the
  method's, then `orThrow()` and `apply()`. A loader or a check that waits makes it the binder that waits. Every other
  entity parameter is read new, as in 1.0: a create, a body of a type no loader loads, a body beside two parameters of
  its type. The read's `CallPreparation` and the view's check at deployment cover such a parameter too.
* **A binder that sees its method.** A binder was offered a parameter's type and annotations only (10.7), and this rule
  needs the method's other parameters. The API gains `MethodBinder`, mixed into a `ParameterBinder` or an
  `AsyncParameterBinder`, and `DeclaredParameter`: the model builder offers a resource method's parameter with the
  HTTP method and every declared parameter, and asks `binds(tpe, annotations)` of any other binder as before. Additive;
  `apiCheck` against 1.0.0 passes.
* **Strict input rules** by default for such a body, `inputRules` sets others. A whole document sent back unchanged
  passes, since a property that may not be written asks for nothing where its value is the current one (JM 9.2): the
  run's saves send `id`, `slug` and `version` back.
* **`stale` is 409.** A `JsonMappingException` whose problems include the mapper's `stale` (a declared version that is
  not the object's, JM 6.8) is answered with the conflict type and the problems as `errors`, for a `PreparedChange`
  too; any other stays 400. The ORM's `StaleProblemsMapper` becomes optional.
* **The client** is A-RS12's: the path parameter goes as the object's identity, the body whole with its view, and the
  answer is a new object.
* **The run** (`one-contract`, the same log on four hosts): the model shows `body: bound by Entities`; a create is read
  new; the client reads its own copy of post 2, changes the title and saves it whole: the stored post changes, the
  test's `ChangeCheck` saw version 4, and the path's parameter and the body are one object; the answer saved again
  with its author cleared clears it on the server; the first copy saved again is 409 from the check; a document with
  a property the view does not take is 400 `unknown-property` and one with another post's identity 400
  `identity-mismatch`, nothing applied; a second deployment whose mapper declares the version (`Builder.version`) and
  has no check answers a stale document 409 with the problem `stale` and applies one in time.
* **Traps** from the audit thread's lab (`_stack/lab/entity-as-parameter`, runs 7, 10 and 11 and a client with the
  version hook), in the guide: a rule on the state before a change belongs in a check, since the method sees the
  document's state; an object read with a narrower view and saved whole with a wider one sends defaults for what the
  client never received, which the server writes (F-ER-1, which the client refuses since C163); a client's mapper that declares the version never takes
  the server's from an answer, so every save is stale (F-ER-2).
* **Not built: the request for a loader** (the ORM's request with 5ca6b9e, `EntityLoader.load` with the
  `BindingContext`). A path parameter's entity is loaded by a parameter converter, which has no request in this API, as
  in Jakarta's; giving the body's binder the context alone would give one loader a request in one place and none in the
  other, and making path parameters binders would read the body before the method, against an `InputStream`
  parameter's streaming. No seam is needed: the ORM's loader takes its session through CDI's `CurrentSession`, and without
  CDI through the request thread's unit of work (`OrmEntityLoader.onThread`, the ORM's 57c7e1a).

## 7. Findings

| Id | Finding | Done |
|---|---|---|
| F-ER-1 | From the audit thread's run 11: an object read with a narrower view and saved whole with a wider one sends the client's defaults for what it never received, and the server writes them; strict rules do not refuse it, both properties being writable | The guide's rule, save with the view an object was read with or a narrower one. The owner decided on 2026-12-08 that the client refuses the other case ("ja"): `JsonMapperFeature` remembers on the client the view each object it read was read under and fails a call whose body, or an element of it, goes under a view that selects more, by the mapper's `covers` (its 40886ec), before anything is sent; `read-view` on four hosts (C163) |
| F-ER-2 | From the audit thread's run with the ORM's version hook on a client's mapper: a declared version is never written from a document, so the client never takes the server's and every save is stale | The guide: a client's mapper declares no version, with the ORM `OrmJson.configureClient(builder)` |
| F-C2-1 | From the stack's port: `MediaType`'s names were no constants, so an annotation could not name them | `final val`s (C159) |
| F-C2-2 | From the stack's port: `cdiValidate` reported problems that a provider with an injected constructor and none without parameters would have prevented ("no body writer writes …", "no converter makes …", "no body reader reads …"). A validation bootstrap leaves such a provider out (F-RS4-7), and skipped only the provider's own problems | The model marks the problems a missing provider may cause, with the kinds of provider and, for a reader or a writer, the type (`ModelBuilder`, `Wanted`); CDI's extension leaves out those that a left-out provider of that kind may have served, in `skippedInValidation`. `cdi-broken` has a reader and writer, a converter and a binder with an injected dependency, whose problems `cdiValidateCheck` must not find, and a result no left-out writer can write, which it must; without the change it finds the four (C161) |
| F-OA-1 | CDI's extension made no invoker for a method whose HTTP method is on the trait: CDI's annotated type carries the class's own annotations only | `RestCdiExtension.managedBean` takes the model's reading (`Annotated.read`) and the class's effective `@Path` as well |

## 8. Changes

| Id | Section | Change |
|---|---|---|
| C163 | Status, 11.6, 12.4 | The client refuses a save under a view that selects more than the one its object was read under (F-ER-1) |
| C161 | Status, 12.3 | A validation bootstrap leaves out the problems a left-out provider's absence may cause (F-C2-2) |
| C160 | Status, 10.7, 11.3, 11.6, 12.4, 18.2, App. C | The entity itself as the body of a save, the stored object with the document applied under strict input rules; `stale` is 409; `MethodBinder`; DR-47 |
| C159 | Status, App. C | `MediaType`'s names are constants (F-C2-1) |
| C158 | Status, 5.3, 11.3, 11.6, 18.2, App. A, App. C | One trait on both sides; an entity as a client's parameter sent as its identity; option B decided in 11.3; a deferred call fails its `Future` for a value it cannot send; DR-42 revised |
| C157 | Status, 11.3, 11.7, 18.2, App. A, App. C | Deferred calls of a trait written without `Future`, and their bean with CDI; DR-46 |
| C156 | Status, 7.2, 11.3, 18.2, App. A, App. C | A client's call sends a bean parameter as its parts; two values for one path variable are a problem; DR-38 revised, DR-45 |
| C155 | Status, 5.3, 18.2, App. A, App. C | A class takes `@Path`, its media types and its name bindings from the trait it implements; two paths are a deployment problem; CDI's invokers by the model's reading (F-OA-1); the client's reading of a parent trait corrected; DR-44 |
