# Scala EE JAX-RS — RS0, experiment 7: the mapper's glue

Experiment 7 of `docs/ARCHITECTURE.md` 18.1: `@UseView`, a prepared change bound from a path id and the body with a
loader, problems as a response, against the mapper as built (Q-RS3). The code is throwaway, in `rs0/exp7`,
`rs0/exp7-wasm` and four seams added to `rs0/server`; nothing is published, nothing is committed.

Date 2026-12-07. Scala 3.9.0, sbt 2.1.2, Scala.js 1.23 (JavaScript, and WebAssembly with JSPI), Node.js 26.4.0, Oracle
GraalVM 25.0.4.1 (HotSpot and `native-image`). The mapper and the JSON layer are compiled from scala-ee-json-mapper's
sources at `f1b425a` (J5b), read only; Reflection 1.0.0 and Property 1.0.0-SNAPSHOT come from `~/.ivy2/local`.

## 1. Result

| | Result |
|---|---|
| Scenarios | 6 scenarios on HotSpot, as a native image, on Node.js with JavaScript and with WebAssembly: `exp7Check` PASS, 6 golden files, none of them per platform; the raw output of all four is identical. `exp1Check` after the server's new seams: PASS, its 220 lines unchanged |
| The module against the mapper as built | The server's rows of 12.4's table, each built with the mapper's public API and nothing else: the body writer with the method's view, the body reader, the binders for `PreparedChange[T]` at a path and as the entity, the converter over `EntityLoader`, the exception mappers, the hook. The whole stand-in, `Glue.scala`, is 109 lines of code without comments. Nothing the module needed was missing from the mapper; one check the mapper does not make, the module makes (C45) |
| `@UseView` | Read once per method at deployment and preloaded: a view that does not resolve is a deployment problem with the mapper's message, and so is a view of another class than the method's entity, which the mapper itself would accept. A view of `BlogPost` on a `Seq[BlogPost]` result applies to each element |
| `PreparedChange[T]` from the path's id and the body | The target through the loader first, a missing one 404 before the body is read; then the hook and `mapper.prepare`, with the resolver's rounds inside; problems stay in the change for the resource method's `orThrow()`; a planned property written by someone else before `apply()` is 409, and nothing is written. **The application's version check has no place behind the binder** (C47) |
| Problems as a response | **12.4's bare array of `problems.toJson` is not what the application's frontend reads.** It reads RFC 9457 problem details and takes an array for no problem: the same two problems arrive as "Service answered 400" without a field error. As a problem document with the problems in `errors`, the application's own form, the frontend reads them, except an entry whose path holds an array index, which it drops (C48, C49) |

Evidence: `docs/rs0/evidence/exp7/` (the summaries of `exp7Check` and of `exp1Check` after the change). Golden logs:
`rs0/exp7/golden/`.

## 2. What ran

**The server's seams** (`rs0/server`, `Server.scala`). `RestApplication` takes a `Glue`, which by default leaves
everything to the server's own rules, and a filter on the resource classes, so that one registry can hold two
deployments (9.2):

* `supplier(method, parameter)`: at deployment, a `ParameterSupplier` for a parameter, or none. The server keeps them per
  method and calls a parameter's supplier instead of its own conversion.
* `view(method)`: the view the mapper writes the method's result with.
* `beforeWrite(context, response)`: right before the mapper writes, after the response filters.
* `deploy(application)`: the module's own deployment problems (9.4).

The server also makes 9.4's check "a parameter's type has no converter and no binder" for the first time in RS0, after
the glue has claimed its parameters. A `Content-Type` that a result or a mapper sets is kept.

**The module's stand-in** (`rs0/exp7`, `Glue.scala`): `@UseView(source)` with `ViewSource`, an object that holds a view
(F-RS0-1); the SPIs `EntityLoader` (`handles`, `load(tpe, id)`, synchronous only) and `CallPreparation`; `MapperGlue`
with four suppliers:

| Parameter | Supplier | What it does |
|---|---|---|
| `@PathParam("id") post: BlogPost` | converter | `loader.load(BlogPost, id)`; no entity is 404 |
| `@PathParam("id") change: PreparedChange[BlogPost]` | binder | the target through the loader, `Json.parse`, the hook, `mapper.prepare(json, target, T, view)` |
| `change: PreparedChange[BlogPost]`, the entity | binder | `Json.parse`, the hook, `mapper.prepareNew(json, T, view)` |
| `post: BlogPost`, the entity | body reader | `Json.parse`, the hook, `prepareNew(…).orThrow().apply().target`, which is `read` |

and four exception mappers: `JsonMappingException` and `JsonSyntaxException` (through `Problems.of`) as 400,
`StaleChangeException` as 409, and the server's `RestException` in the same form. They answer RFC 9457 problem details
as the application's `Problem.scala` writes them (`application/problem+json`; `type`, `title`, `status`, `detail`; the
field errors in `errors`), without its `instance` (C48), or, while a switch is set, the bare array that 12.4 wrote.

**The application** (`App.scala`): `BlogPost` with an author `Option[User]` and a `version`; the views `FullPost`,
`PostSummary` and `NewPost` (without `version`); a store; a loader over it; the mapper's `EntityResolver`, which loads
users and refuses unknown ones; a `CallPreparation` that logs; `BlogPosts` with 7 resource methods in the shape of the
application's `BlogPostController`; and `BrokenViews`, deployed alone, whose views and parameters are wrong. The mapper
is built with `permitAll`, the resolver, and the identities of `BlogPost` and `User`.

**`Main.scala`**: the scenarios, and `FrontendReading`, a transcription of how the application's frontend reads a
failure: `HttpJson.readProblem` and `readFieldErrors` in anjunar-stack's `platform/frontend`, and scalajs-ui's
`JsonDeserializer` and `JsonValueCodec`, which read each entry of `errors` into `HttpFieldError(message: String,
path: Seq[String])`. It is not their code; it transcribes their rules for the shapes this experiment sends (3.5).

| Scenario | What it shows |
|---|---|
| `7-deployment` | The supplier of each parameter in the deployment report; `BrokenViews`' four problems; what the mapper writes with a view of another class |
| `7-views` | The writer with the method's view; the converter over the loader; a view on a collection's elements; a missing entity |
| `7-change` | A prepared change from the id and the body, with a note and a reference; the version through the plan; `identity-mismatch`; a missing target |
| `7-create` | A prepared change of a new object; `reference-refused`; a plain entity through the body reader |
| `7-stale` | A planned property written by someone else between phase 1 and phase 2 |
| `7-problems` | Three failures in both forms, each read as the frontend reads it |

Re-run: in `rs0/`, `sbt exp7Check` (`SCALA_EE_SKIP_NATIVE_IMAGE=1` leaves the native image out).

## 3. What the scenarios show

### 3.1 Deployment

The report names what supplies each parameter, so the module's claims are visible before the first request:

```
PUT /posts/{id} -> BlogPosts.update(path 'id': PreparedChange[BlogPost]): BlogPost consumes application/json produces application/json
  path 'id': PreparedChange[BlogPost]: binder: the target through the EntityLoader by 'id', then mapper.prepare with the view FullPost
GET /posts/{id} -> BlogPosts.read(path 'id': BlogPost): BlogPost produces application/json
  path 'id': BlogPost: converter over the EntityLoader for BlogPost
```

`BrokenViews`, deployed alone, gives four problems: one is the server's, three are the module's.

```
deployment problem: BrokenViews.comment: the path parameter 'id' is a Comment, which no converter supplies
deployment problem: BrokenViews.edit: no EntityLoader loads the target Comment of 'id'
deployment problem: BrokenViews.otherRoot: the view UserNames is a view of User, its entity a BlogPost
deployment problem: BrokenViews.unresolved: the view NoSuchProperty does not resolve: the view path BlogPost.subtitle cannot be resolved: [scala-ee-property] BlogPost.subtitle, step 1 (subtitle): BlogPost has no logical property subtitle (23.3)
```

A view written with selectors cannot name a property that does not exist: it does not compile. `NoSuchProperty` is a
path given by name at run time (`PropertyPath.fromSteps`), as JM 7.3 describes for a `fields` parameter; `preload`
refuses it with a `BindingException`, so it is a deployment problem, as 12.4 wants. (RS0's server lists deployment
problems and deploys anyway; 9.4's runtime would not start.)

The mapper's forms that take a `Type` and a `View[?]` (`write`, `prepare`, `prepareNew`) do not compare the view's root
with the type: their code compiles the view and walks it beside whatever the type's form is, which the experiment ran
for `write`. The typed forms make the comparison at compile time. Deployed anyway, the method with a view of `User`
answers with what every object carries:

```
GET /broken/other-root
  -> 200 [Content-Type: application/json] {"id":"1"}
  events: prepare before the writer
```

So the module compares the root of each method's view with the method's entity types at deployment, through `Seq`,
`Option` and `PreparedChange`. It compares for equality; a view of a superclass would deserve to pass.

### 3.2 Views on the way out

```
GET /posts/1
  -> 200 [Content-Type: application/json] {"id":"1","title":"First","text":"Hello","tags":["scala","rest"],"author":{"id":"u1","name":"Ada"},"version":1}
  events: load BlogPost 1; prepare before the writer
GET /posts/1/summary
  -> 200 [Content-Type: application/json] {"id":"1","title":"First"}
  events: load BlogPost 1; prepare before the writer
GET /posts
  -> 200 [Content-Type: application/json] [{"id":"1","title":"First"},{"id":"2","title":"Second"},{"id":"3","title":"Third"}]
  events: prepare before the writer
GET /posts/9
  -> 404 [Content-Type: application/problem+json] {"type":"about:blank","title":"Not Found","status":404,"detail":"no BlogPost 9"}
  events: load BlogPost 9
```

The same `BlogPost` with two views; the summary view on a `Seq[BlogPost]` result, written element by element. The hook
runs before the writer and not for a problem document, which the mapper does not write.

### 3.3 A prepared change from the path's id and the body

```
PUT /posts/1 [Content-Type: application/json] {"id":"1","title":"First, changed","tags":["scala"],"author":{"id":"u2"},"version":1,"likes":3}
  -> 200 [Content-Type: application/json] {"id":"1","title":"First, changed","text":"Hello","tags":["scala"],"author":{"id":"u2","name":"Grace"},"version":2}
  events: load BlogPost 1; prepare before the binder; resolve User u2 at /author; prepared: 0 problems, 1 notes, 3 changes;
  note /likes unknown-property: likes is not a property of BlogPost; planned /title plain: "First" -> "First, changed";
  planned /tags plain: ["scala", "rest"] -> ["scala"]; planned /author plain: Some(<User u1>) -> Some(<User u2>); prepare before the writer
```

(The events are one line in the log.) The order is 12.4's: the target, the hook, the mapper with the resolver's round
inside it; the resource method checks (`orThrow()`), applies and raises the version; the writer writes the result with
the same view. A document that names another post is the mapper's `identity-mismatch`, answered 400 with the problem in
`errors`. A missing target is 404 before the body is read, as the application's converter does it today:

```
PUT /posts/9 [Content-Type: application/json] {"title":"Nobody's"}
  -> 404 [Content-Type: application/problem+json] {"type":"about:blank","title":"Not Found","status":404,"detail":"no BlogPost 9"}
  events: load BlogPost 9
```

**The version.** The application compares the client's version in `EntityChanges`: `seen(json)` reads `version` from the
document beside the mapper, and `versionRequired` refuses a document without one. Behind the module's binder the method
gets the prepared change and never the document. The experiment compared through the plan instead: `FullPost` selects
`version`, so a version other than the stored one is a planned change, and the method answers 409 before it applies.

```
PUT /posts/1 [Content-Type: application/json] {"title":"Stale","version":1}
  -> 409 [Content-Type: application/problem+json] {"type":"/problems/conflict","title":"Conflict","status":409,"detail":"version 1, expected 2"}
  events: …; planned /title plain: "First, changed" -> "Stale"; planned /version plain: 2 -> 1
PUT /posts/1 [Content-Type: application/json] {"title":"Without a version"}
  -> 200 [Content-Type: application/json] {"id":"1","title":"Without a version",…,"version":3}
  events: …
```

The second request shows the limit: a document without `version` plans no change of it and passes, where the
application refuses it (C47).

**Stale.** In `7-stale` the resource method stands in for another writer and changes the title between the plan and
`apply()`. `apply()` finds `/title changed since phase 1`, writes nothing, and the module's mapper answers 409; the
other writer's title stays.

### 3.4 New objects and plain entities

```
POST /posts [Content-Type: application/json] {"title":"Fourth","text":"New","tags":["new"],"author":{"id":"u2"},"version":9}
  -> 201 [Location: /posts/4] [Content-Type: application/json] {"id":"4","title":"Fourth","text":"New","tags":["new"],"author":{"id":"u2","name":"Grace"}}
  events: prepare before the binder; resolve User u2 at /author; prepared: 0 problems, 1 notes, 0 changes;
  note /version not-accepted: version is not selected by the view; prepare before the writer
```

(The events are one line in the log.) `NewPost` leaves `version` out, so that a client cannot set it, and it is the
method's view for both directions: the answer has no version either, and the client needs a second request for it
(C50). An author the resolver does not know is `reference-refused` at `/author`, with the resolver's reason in the
problem's parameters. The body reader (`POST /posts/preview`, a plain `BlogPost` with `NewPost`) ignores the document's
`version` without a trace: `read` keeps no notes, so the method cannot learn of it; a method that wants to know takes
`PreparedChange[T]`.

### 3.5 Problems as a response, and how the frontend reads them

The same request, `{"title":5,"tags":["a",null],"text":"ok"}`, with the problems as RFC 9457 and as the bare array:

```
  -> 400 [Content-Type: application/problem+json] {"type":"/problems/validation-failed","title":"Bad Request","status":400,"detail":"The request contains invalid values","errors":[{"path":["title"],"code":"type-mismatch","message":"expected a string, found a number","parameters":{}},{"path":["tags",1],"code":"null-not-allowed","message":"null for a property that is not optional","parameters":{}}]}
  the frontend reads: type /problems/validation-failed, message "expected a string, found a number", field errors at /title, 1 dropped
  -> 400 [Content-Type: application/json] [{"path":["title"],"code":"type-mismatch","message":"expected a string, found a number","parameters":{}},{"path":["tags",1],"code":"null-not-allowed","message":"null for a property that is not optional","parameters":{}}]
  the frontend reads: type about:blank, message "Service answered 400", no field errors
```

The frontend's rules, as transcribed: a body that is no JSON object has no title, detail, type or errors, so an array
is read as no problem detail at all; `errors` must be an array; an entry is kept if it is an object whose `message` is
a non-empty string and whose `path` is absent or an array of strings. Members it does not know, `code` and `parameters`,
are ignored. A number in `path` makes the string decoder throw (`JsonValueCodec.string`), and `readFieldErrors` drops
the entry: the problem at `["tags",1]` is lost. The application's server writes a number in a path as a number too (its
`Problem.field`), so a field error whose path holds one is lost today as well.

A syntax error (`{"title":`) through `Problems.of` is an entry at the root with `line` and `column` among its
parameters; the frontend shows its message. An array as the root is the mapper's `type-mismatch` at the root. In both,
the bare array again reads as "Service answered 400".

## 4. What changes in the architecture

For draft 0.4, in addition to MATERIAL.md's C14 to C30, experiment 5's C31 to C36 and experiment 4's C37 to C43:

| # | Where | Change |
|---|---|---|
| C44 | 7.2, 7.3, 9.4, 10.7, 12.4 | The server's half of the module needs nothing beyond what 7.2, 7.3, 9.4 and 10.7 plan. The experiment's seams map onto them: the converter over `EntityLoader` is a `ParamConverterProvider` (7.2); the two binders for `PreparedChange[T]` are `ParameterBinder`s chosen by type at deployment (10.7); the body reader and the writer are entity providers that find the view among the method's annotations, which 7.3 gives every reader and writer; reading and preloading every view once, and the module's other checks, are a `ModelValidator` (9.4). 9.4's "no converter and no binder" was checked here for the first time, after the module claimed its parameters (3.1). R-RS5's mitigation holds: the whole stand-in is 109 lines of code against the mapper as built |
| C45 | 12.4, XR-RS3 | `@UseView` read once and preloaded: verified on four targets. The module also compares each view's root with the method's entity types, through `Seq`, `Option` and `PreparedChange`, because the mapper's forms that take a `Type` accept a view of any class and then write only what every object carries (3.1). XR-RS3 gains a point, proposed: those forms refuse a view whose root is neither the class written nor one of its superclasses, looking through collections, `Option` and holders |
| C46 | 12.4 | The binder for `@PathParam("id") change: PreparedChange[T]` verified as 12.4's table has it: the target through the loader first, a missing one 404 before the body is read; the hook; `mapper.prepare` with the resolver's rounds inside; problems left to the method's `orThrow()`; `StaleChangeException` 409 with nothing written (3.3). The same for `prepareNew` as the entity and for the body reader (3.4), which covers the application's needs A13 to A15 (MATERIAL.md 13). The body reader keeps no notes; a method that wants them takes `PreparedChange[T]` |
| C47 | 12.4 | The application's version check needs the document, and the module's binder does not hand it on: `EntityChanges.seen` reads `version` beside the mapper. Through the plan, as in 3.3, a stale version is caught and a missing one is not. Proposal for RS5 **[P]**: the binder calls a hook of the module with the target and the parsed document before `prepare`, where the application's `EntityChanges` runs until an ORM guards the version (12.4's last row). HTTP's own form, the version as an entity tag in `If-Match` with 412, would change the frontend's contract |
| C48 | 12.4 | **The exception mappers answer with RFC 9457 problem details, not with the bare array.** 12.4's "`JsonMappingException` as 400 with `problems.toJson`" reaches the application's frontend as "Service answered 400" with no field error (3.5). The module answers `application/problem+json` in the application's form: `type` `/problems/validation-failed`, `title`, `status`, `detail`, and the mapper's problems (JM 14.3) as the member `errors`; `StaleChangeException` as `/problems/conflict`, 409. The problem types are the module's configuration, the application's by default. `instance` needs the request's path, which a mapper gets from `UriInfo` as a request-scoped bean (12.3, Q-RS7), so experiment 3's subject; the experiment leaves it out. The application localizes `title`, `detail` and each message at the response boundary (`ProblemMessages`); the mapper's messages are English with a stable `code` and `parameters` (JM 14.2), so localizing stays the application's, through a mapper of its own or a hook of the module. Servlet's 12.3 plans the same array for the mapper's exceptions, deferring to the REST layer (Q-S9): the form decided here is the one for both. Servlet's `Problem.of` writes a syntax error with `line` and `column` as members, the module's `Problems.of` as an entry of `errors`; one form for the family is RS5's |
| C49 | 11.6, 12.9 | A path in a problem holds strings and numbers: the mapper writes an index as a number (JM 14.1), as the application's server does today. The application's frontend reads `path` as `Seq[String]` and drops every entry below a list (3.5). For the client's half, which reads problems back (11.6), and for scalajs-ui 2.0's violation document (XR-U4): a path element is a string or a number |
| C50 | 12.4 | One view per method serves both directions, as the application's graphs do (its reader, its prepared-change reader and its writer all take the method's `entityGraphName`). Under `permitAll` a view that refuses a property also leaves it out of the answer: the create in 3.4 answers without the version it set. Where the Policy runs (12.6), a property the caller may read and not write is ignored and noted as `denied` (JM 9.2, 11), and the view can select it. Proposal **[P]**, decided in RS5 with the pilot's needs: an optional second view for the result, `@UseView(NewPost, result = FullPost)` |

## 5. Limits

* The server is RS0's, synchronous; the module's seams are this experiment's, not the API of 7.2 and 10.7 they stand
  for. Nothing waits: the loader's waiting form is experiment 4's mechanism, and the resolver inside `prepare` cannot
  wait at all, which on Node.js with JavaScript is JM A-J10 and 12.4's "fails such a request closed". Not exercised.
* No CDI: the mapper is built in the program, not injected with its request-scoped `AccessControl` and `EntityResolver`
  (12.4's row for `RestMapperSupport`); `permitAll` throughout, so no `denied` (C50) and no Policy facts in the hook.
* No validator in the mapper, so no `constraint` problems with `template` and `constraint` members (JM 14.3); the
  frontend ignores those members, as it ignores `code` and `parameters`.
* `FrontendReading` transcribes the frontend's rules for the shapes sent here, read from its code at the state of
  2026-12-07; it is not the frontend. Its own test (`HttpJsonSpec`) covers the RFC 9457 form and entries without a
  message, not a number in a path.
* Bodies are small and in memory; the decoding copy of XR-RS3 and a large document's budget are RS5's (18.2).
