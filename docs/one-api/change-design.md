# Scala EE JAX-RS — A-RS11: one parameter type for a change (design)

| | |
|---|---|
| Date | 2026-12-08 |
| State | Design, not built. For the JSON mapper's thread to read before anything is built, as the stack's plan asks (`ANJUNAR-STACK-PLAN.md`, A-RS11; section 3, point 5) |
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
