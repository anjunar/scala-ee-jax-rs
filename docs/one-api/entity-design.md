# Scala EE JAX-RS — A-RS11: the entity itself as a contract's parameter (design)

| | |
|---|---|
| Date | 2026-12-08 |
| State | Built in 1.1 (`report.md` 6, C160; the stack plan's A-RS11, `ANJUNAR-STACK-PLAN.md`, section 3) |
| Decided by | The owner, 2026-12-08: at 18:35 in the audit thread ("Ja, umstellen"), a contract's methods take the entity itself and name no change type; at 18:48 the shape the coordinator put to him ("Ja so ist richtig"): the client sends the whole object, the path's id comes from the object, the server loads the entity and applies the document, a stale version is 409, the method gets the changed entity; at 18:49 the signature, `def save(@PathParam("id") user: User, body: User): Future[User]` ("Übrigens ist die Signatur so richtig"). It replaces `Change[T]` (`change-design.md`, designed, not built) |
| Builds on | The audit thread's check `_stack/lab/entity-as-parameter` (ten runs); the mapper's `identityJson` (A-J7), `Builder.version` and the problem `stale` (a6f467d), `InputRules`, `identity-mismatch` (JM 6.8); the ORM's `OrmJson.checkVersion` (WP21, 15f562d); this project's `JsonMapperFeature`, `EntityLoader`, `ChangeCheck` (11.6, 12.4) and the one API's A-RS8 to A-RS10 and A-RS12 (`report.md`) |

## 1. What a contract says

```scala
@Path("users") @Produces(MediaType.APPLICATION_JSON)
trait UserApi:
  @GET @Path("{id}") @UseView(FullUser)
  def read(@PathParam("id") user: User): Future[User]                     // loaded by its identity, no body

  @POST @UseView(FullUser)
  def create(@UseView(NewUser) user: User): Future[User]                  // a new object from the document

  @PUT @Path("{id}") @UseView(FullUser)
  def save(@PathParam("id") user: User, body: User): Future[User]         // the stored user, the document applied

class Users(session: Session) extends UserApi:
  def save(user: User, body: User): Future[User] = Future.successful(session.save(body))
  ...

client.target(base).calls[UserApi](_.save(user, user))                    // PUT users/7 with the whole user
```

## 2. The rule on the server

An **entity parameter** (no binding annotation) of a type an `EntityLoader` loads, in a method that has **exactly one
path or query parameter of the same type**, is that stored object with the document applied:

1. the id is the other parameter's (`users/{id}`), so the path names what the document changes;
2. the loader loads it, none is 404;
3. the checks see it as loaded, with the document (`ChangeCheck`, `AsyncChangeCheck`): the place for a rule on the
   state before the change, and for the ORM's `VersionCheck.Required` (428, A-O14);
4. `mapper.prepare(document, target, type, view, rules).orThrow().apply()`: the parameter's view, else the method's;
   problems are 400 with nothing applied; an identity in the document that is not the target's is the mapper's
   `identity-mismatch` (400), a document without one changes the target; a declared version that differs
   (`Builder.version`, JM 6.8) is the mapper's `stale`, which the feature answers **409** with the conflict type and the
   problems as `errors`, wherever a `JsonMappingException` carries it (a `PreparedChange` of 1.0's API too); a value
   changed between plan and write is `StaleChangeException`, 409 as before.

**Input rules** are strict for such a parameter (`InputRules.strict`), `JsonMapperFeature.inputRules(...)` sets others:
a method no longer sees the mapper's notes, so a property the view does not take would be lost without a word. A
whole document is no problem under strict rules: a property that may not be written asks for nothing where its value
is the current one (JM 9.2, refinement 1), so a client that sends back what it read, `id`, `slug` and `version`
included, is refused only for what it changed and may not change.

**One object.** With a loader that keeps one object per identity, the ORM's unit of work, `user` and `body` are the
same object, the document applied; with another loader they may be two, `body` the changed one. Either way the method
sees the state after the document; a rule on the state before belongs in a check (the lab's run 7: a blocked user
unblocked by its own document).

**Everything else stays 1.0's:** an entity parameter without such a sibling (a create, a body of a type no loader
loads, two path parameters of its type) is a new object read from the document; `@PathParam` alone is the loaded
entity without a body; `PreparedChange[T]` stays for code that wants the two steps.

**How the binder sees the sibling.** A binder is offered a parameter with its type and its annotations only (10.7). The
API gains an additive SPI, `MethodBinder`, mixed into a `ParameterBinder` or `AsyncParameterBinder`: a resource method's
parameter is offered with the method's HTTP method and every parameter it declares (`DeclaredParameter`), and this is
asked instead of `binds(tpe, annotations)`. The feature's binders, `Entities` and the waiting `WaitingEntities` (a
loader or a check that waits), use it; nothing else changes for other binders.

**At deployment** (9.4): the view of such a parameter resolves and fits its type, as an entity parameter's does (C45);
the preparation of the mapper's read (`CallPreparation`) is registered for it as for an entity the reader reads.

## 3. The client

Nothing new beyond A-RS12. The path parameter goes as the object's identity (`identityJson`), the body as the whole
object written with the parameter's view, else the method's (11.6), with the mapper's inclusion. The mapper's default,
`Inclusion.All`, writes an emptied value, so a cleared property clears on the server; a client mapper built with
`NonNull` or `NonEmpty` does not send it, and the property keeps its value. The answer is a new object, as of every
call: the passed one is not changed under the caller's feet from the thread the answer arrives on, and a version the
server raised is in the answer, so a caller that saves again saves the answer (or merges it, `mapper.merge`, where a
form holds the object).

## 4. What the other threads are asked

The whole object makes the earlier questions of a client memory and a difference under another view moot (the owner's
"Ja so ist richtig" to "es geht aber immer der ganze Zustand der View über die Leitung").

* **The mapper:** nothing to build. The feature uses `prepare` with strict rules, `identity-mismatch` and `stale` as they
  are; the identity of a document is not read by the feature at all, the mapper compares it.
* **The ORM (A-O14):** the loader over the request's unit of work in `scala-ee-orm-rs` (the root by its id, as text),
  so that `user` and `body` are one object; `Root.version` declared in `OrmJson.configure` gives the stale check in the
  mapper (409 through this feature), and `VersionCheck.Required` (428) as a `ChangeCheck`; `session.save(body)` writes
  what differs from the snapshot taken when it was loaded.

## 5. What is built, and how it is checked

* `scala-ee-jax-rs-api`: `MethodBinder` and `DeclaredParameter` (additive; `apiCheck` against 1.0.0).
* `scala-ee-jax-rs-server`: the model builder offers a resource method's parameters to a `MethodBinder` with the method.
* `scala-ee-jax-rs-json-mapper`: `Entities`, `WaitingEntities`, `inputRules`, `stale` as 409, the deployment check and
  the read's preparation for such a parameter.
* `mapper-tests`' `one-contract` grows a create and a save through the contract and a client's deferred calls: a
  change of one property, a cleared value, a stale version (the test's `VersionCheck`, 409), a document with a property
  the view does not take (400, strict), an identity in the document that differs from the path's (400), and a second
  deployment whose mapper declares the version (`stale`, 409). Four hosts.

## 6. Traps

Found by the audit thread's lab after the design (runs 11 and a client with the ORM's version hook), in the guide:

* **A wider view than the read's.** An object read with a narrower view and saved whole with a wider one sends the
  client's defaults for what it never received, and the server writes them (`email` to `""`, `note` to `null` in the
  run); strict rules do not refuse it, both being writable. The rule: save with the view an object was read with, or
  a narrower one. The owner decided on 2026-12-08 that the client refuses the other case: it remembers per object
  the view it was read with and fails the call before it is sent (F-ER-1, built in C163).
* **A client's mapper with a declared version** never takes the server's version from an answer, a declared version
  being never written from a document, so every save is stale. A client's mapper declares none; with the ORM it is
  built with `OrmJson.configureClient(builder)` (F-ER-2).
