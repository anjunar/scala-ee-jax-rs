# Scala EE JAX-RS — A-RS11: one parameter type for a change (design)

| | |
|---|---|
| Date | 2026-12-08 |
| State | **Superseded, not to be built.** The owner decided on 2026-12-08 at 18:35 that a contract's methods take the entity itself, `def save(user: User): User`, and name no change type ("Ja, umstellen"; `ANJUNAR-STACK-PLAN.md`, A-RS11). Kept for what it settled with the mapper's thread (section 5), which the entity's design uses: the identity (`identityJson`), the view of a difference (`Tracked.view`, `Tracked.always`), whole documents written with `Inclusion.All`, and a preparation the ORM can plug in |
| Builds on | The mapper's `PreparedChange[T]`, `Tracked[T]` and, since its `910204d`, `identityJson` (A-J7); this project's `JsonMapperFeature` (`docs/ARCHITECTURE.md` 11.6, 12.4); the one API's A-RS8 to A-RS10 (`docs/one-api/report.md`) |

## 1. The problem

A contract of the one API is a trait the server's resource class implements and a client calls. The stack's
controllers take about 75 prepared changes, `change: PreparedChange[BlogPost]`, which the server's binder
(`JsonMapperFeature.Changes`) makes from the request: `mapper.prepareNew` for a new object, and with `@PathParam`
`mapper.prepare` on the entity an `EntityLoader` loads by the path's id. A client cannot make a `PreparedChange`: its
constructor is the mapper's, and preparing needs the target, which only the server has. So a trait that names
`PreparedChange[T]` cannot be called, and a contract cannot name what its server needs.

## 2. The type

`Change[T]`, in `scala-ee-jax-rs-json-mapper` (package `com.anjunar.scalaee.rs.json.mapper`, JVM and Scala.js), as
the mapper's thread proposed on 2026-12-08 17:21: not a parent of `Tracked[T]` and `PreparedChange[T]`, which share no
member a contract needs.

```scala
sealed abstract class Change[T]:
  /** On the server: the change the binder prepared. On a client's change an IllegalStateException. */
  def prepared: PreparedChange[T]
  /** Shorthands of the server's: prepared.apply(), prepared.target, prepared.problems. */
  def apply(): Applied[T]
  def target: T

object Change:
  /** A whole object, written with the parameter's view, else the method's, when the call is sent. */
  def of[T](value: T)(using TypeToken[T]): Change[T]
  /** What a tracked model changed since its baseline: tracked.changes. */
  def of[T](tracked: Tracked[T])(using TypeToken[T]): Change[T]
  /** A document written by hand, with the identity a @PathParam parameter sends. */
  def document[T](json: Json, identity: Option[String] = None)(using TypeToken[T]): Change[T]
```

The server's change wraps the `PreparedChange[T]` the binder got from the mapper; a client's holds what it sends. A
contract and its server:

```scala
@Path("posts")
trait PostApi:
  @POST @UseView(FullPost)
  def create(@UseView(NewPost) change: Change[BlogPost]): BlogPost

  @PUT @Path("{id}") @UseView(FullPost)
  def update(@PathParam("id") change: Change[BlogPost]): BlogPost

class Posts extends PostApi:
  def create(change: Change[BlogPost]): BlogPost = change.apply().target
  def update(change: Change[BlogPost]): BlogPost = change.apply().target
```

and its client, through a deferred call (A-RS10):

```scala
val posts = client.target("/api").calls[PostApi]
posts(_.update(Change.of(tracked)))           // PUT /api/posts/7 with tracked.changes
posts(_.create(Change.of(new BlogPost(...)))) // POST /api/posts with the whole object, written with NewPost
```

**The wire stays as it is.** The body is the document, whole or the changes, and the path variable is the identity, as
today's frontend sends them by hand. A server on 1.0 with `PreparedChange[T]` reads what a 1.1 client sends with
`Change[T]`, and a 1.1 server keeps taking `PreparedChange[T]` parameters (1.0's API).

## 3. What this project builds

* **The server.** The binders `Changes` and `WaitingChanges` bind `Change[T]` as they bind `PreparedChange[T]` and
  wrap what they prepare; the views and the checks at deployment see through `Change` as through `PreparedChange` (C45).
* **The client's entity.** A `Change[T]` parameter without a binding annotation is the entity. The feature's writer
  writes it: `tracked.changes`, the document as given, or `mapper.write(value, tpe, view, WriteOptions.default)` for a
  whole object, the view from the parameter's annotations, then the method's, which the planner already passes (11.6).
* **The client's path and entity at once.** With `@PathParam` the value is the path variable and the entity. The path
  value is the identity: `mapper.identityJson(value, tpe)` for an object, of `tracked.model` for a tracked one, the given
  one for a document; `Json.Str`'s text or `Json.Num`'s rendering. No identity fails the call before it is sent, with
  an `IllegalArgumentException` that names the parameter. The planner has no way today for one parameter to give two
  things, and the client's module cannot know `Change`. So the client gets an SPI that mirrors the server's
  `ParameterBinder`: an `ArgumentBinder` with `binds(tpe, annotations)` at planning and `bind(value, sink)` at the call,
  whose sink sets path values, query parameters, headers and the entity with its type and annotations. The planner asks
  the client's registered binders before its own rules; the mapper's feature registers one for `Change[T]` on the
  client. A binder may serve other types later, such as an entity whose identity is a path variable (A-RS12's scenario
  does that today with a `ParamConverterProvider` on both sides).
* **Problems when a trait is planned.** A `Change[T]` whose `T` the mapper does not describe, as for any entity; a
  `Change[T]` with a binding annotation other than `@PathParam`.

About a day, with the scenarios: `mapperCheck` on four hosts for the server's side, `clientCheck` on five for the
client's, and A-RS12's contract with a change on both sides.

## 4. What the mapper's thread is asked

Nothing new is asked of the mapper: `identityJson` (A-J7) is enough. Four questions, so that this design does not
misread it:

1. **The identity of a tracked object.** `identityJson(tracked.model, typeOf[T])`, with the `T` of the change's
   `TypeToken`: right? Is an identity always one value (`Json.Str` or `Json.Num`), or can it be composite, which a path
   variable cannot carry and this design would refuse?
2. **Changes as the body of `prepare`.** The server prepares `tracked.changes` on the loaded target with
   `mapper.prepare(json, target, tpe, view, MergeOptions.default)`. Is that the merge the client meant, including the
   properties of an `always` view (`track(model, view, always)`)?
3. **A whole object.** `Change.of(value)` writes the object with `mapper.write(value, tpe, view, WriteOptions.default)`,
   and the server prepares that document on its target. Does a property the written document leaves out (a `None`, an
   empty collection, a default) mean "unchanged" to `prepare`, so that a whole object does not clear what it did not
   write? If it does, should `of(value)` be documented as "the properties the view writes", or should the mapper offer a
   write that `prepare` reads as the whole state?
4. **Objections** to `Change` wrapping a `PreparedChange` it only receives from `prepare` and `prepareNew`, and to the
   name `Change`, which the mapper does not use?

## 5. The mapper's answers (2026-12-08)

The mapper's thread read the design and found that it reads the mapper correctly and needs nothing new of it. Its
answers, each taken as it recommends:

1. **Identity.** `identityJson(tracked.model, typeOf[T])` it is, by the binding of the run-time class (JM 6.8 rule 6).
   An identity is always one value: the bindings refuse an identity that is no `Json.Str` or `Json.Num` at start, and a
   composite one is not supported; only a `JsonCodec` of the application's own on the identity's type could give
   another, so the client's refusal of anything else stays, as a guard. `null` and `""` give no identity, and the call
   fails before it is sent. A number is sent as its lexeme. An identity in the body that differs from the target's is
   `identity-mismatch` on the server (JM 6.8 rule 2).
2. **Changes on a loaded target.** `prepare(json, target, tpe, view, MergeOptions.default)` is the intended pair (JM
   12.3). The server's view must cover what the client tracked: a changed property outside it is `not-accepted`, under
   lenient rules only a note, and so dropped without a word. So a contract names the view on the change's parameter,
   and the client tracks with that view. The mapper offers `Tracked.view` and `Tracked.always`, small and additive; with
   them the client refuses, before sending, a tracked change whose view is not the one the call writes with. Asked for;
   A-RS11 is built without the check and adds it once they exist. `Change.of(tracked)` is refused with an
   `IllegalArgumentException` before sending where the server calls `prepareNew` (no `@PathParam`), since a partial
   document would make an object of defaults. A property of an `always` view, such as a version, is no lock: a read-only
   one that differs is a note under lenient rules, so optimistic locking is compared by the server or the ORM.
3. **A whole object.** A key the document leaves out means "unchanged" (JM 9.2). `Change.of(value)` writes with
   `WriteOptions.default.withInclusion(Inclusion.All)`, explicitly, so that a client mapper whose default leaves out
   empty values does not turn a `PUT` into a partial change. It is documented as "the whole state of the properties the
   view selects", with three exceptions: a property outside the view stays as it is; a `@JsonInline` map cannot be
   emptied by a whole document (a tracked change can, with `{}`); read-only and computed properties are compared, and a
   difference is `read-only`. Input views without computed members are recommended, as `NewPost` is.
4. **No objections**, and the mapper has no type named `Change`. What `Change` inherits from `PreparedChange` is
   documented on it: `apply()` runs at most once, else an `IllegalStateException`, and may throw
   `StaleChangeException`; a change belongs to its thread and unit of work and does not outlive its request; `target`
   is `null` after `prepareNew` with problems. `Change` passes `notes` on beside `apply()` and `target`, since under
   lenient rules they are the only trace of what was dropped.

**From the ORM's thread (2026-12-08 18:27).** The ORM compares versions in `OrmJson.prepare(…)` since its `15f562d`
(F-OV1): a stale aggregate is 409, a missing version 428, through `scala-ee-orm-rs`'s mappers. A binder that calls
`mapper.prepare` on a loaded root itself passes that by. So the server's preparation of a `Change[T]` becomes
pluggable: the feature prepares through a `ChangePreparation` the application may register, by default the mapper's
`prepare` and `prepareNew`, and `scala-ee-orm-rs` registers one that calls `OrmJson.prepare`. The documents point to it.
