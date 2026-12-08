# RS7's pilot: the application's blog REST module on Scala EE JAX-RS

The pilot of phase RS7 (`docs/ARCHITECTURE.md` 18.2, report `docs/rs7/report.md`). It moves the REST module of one
feature of the application onto this server and runs it on four hosts: HotSpot, a native image, Node.js with the
JavaScript backend and Node.js with the WebAssembly backend. The application itself is untouched, by the owner's
decision of 2026-12-08 (E-RS4, section 6): the pilot is a copy with a patch, not a branch.

## Origin

* Repository `anjunar-stack`, commit `52314401a2ea79a6a6aeb91d60e7355f66e0036a`, read on 2026-12-08.
* Module `features/blog/rest/src/main/scala/com/anjunar/stack/blog/rest/`: fourteen files, 623 lines.

## Layout

| Path | What it holds |
| --- | --- |
| `original/` | The fourteen files of the module, equal to the commit's blobs but for line endings. Not in Git: `copy.sh` makes it |
| `blog-rest/` | The eleven moved files (504 lines), each changed only as `blog-rest.patch` shows. Not in Git: `copy.sh` makes it |
| `blog-rest.patch` | The unified diff of the eleven files, `a/` the application's path, `b/` the pilot's: 63 lines removed, 62 added. The result of the pilot |
| `copy.sh` | Makes `original/` and `blog-rest/` from the application's checkout and the patch |
| `stand-ins/` | The platform and the domain as far as the moved files need them, over maps (16 files, 1104 lines) |
| `tests/` | The program: twelve scenarios through Servlet's test kit, the server deployed by CDI (326 lines) |
| `golden/` | The log per host, compared by `pilotCheck` |

The copies stay out of Git, as in the family's other pilots (Servlet's and UI's): the application's code is not
repeated in this repository, its patch is. After a clone, from the repository's root:

```sh
sh pilot/copy.sh ../anjunar/anjunar-stack     # the application's checkout; only read
```

The patch was written by

```sh
cd pilot
for f in blog-rest/src/main/scala/com/anjunar/stack/blog/rest/*.scala; do
  n=$(basename "$f")
  diff -u --strip-trailing-cr \
    --label "a/features/blog/rest/src/main/scala/com/anjunar/stack/blog/rest/$n" \
    --label "b/pilot/blog-rest/src/main/scala/com/anjunar/stack/blog/rest/$n" \
    "original/$n" "$f"
done > blog-rest.patch
```

## What the patch changes

| Change | Lines (removed/added) | Files | Kind |
| --- | --- | --- | --- |
| `@Produces(Array("application/json"))` and `@Consumes(Array(…))` become `@Produces("application/json")` | 37/37 | 8 | Mechanical: the annotations take `String*` |
| `jakarta.ws.rs.*` becomes `com.anjunar.scalaee.rs.*`, and `-.core`, `-.ext` likewise | 10/10 | 9 | Mechanical: imports |
| `com.anjunar.json.mapper.PreparedChange` becomes `com.anjunar.scalaee.json.mapper.PreparedChange` | 3/3 | 3 | Mechanical: the mapper's package |
| `jakarta.enterprise.context.ApplicationScoped` and `jakarta.inject.Inject` become Scala EE CDI's | 2/3 | 2 | Mechanical: imports |
| `@Context var uriInfo` becomes `@Inject var uriInfo` | 1/1 | 1 | A name: a field takes the request's `UriInfo` by injection (Q-RS7) |
| `@JsonbSubtype(alias = "blog", …)` becomes `@JsonTypeName("blog")` | 2/2 | 1 | The mapper finds subtypes itself (JM 6.7) |
| `java.lang.Boolean` parameters become `Option[Boolean]`, its import and a blank line go | 4/2 | 1 | `null` checks: an optional parameter is an `Option` (Q-RS14) |
| `message: String` becomes `message: Option[String]` with `.orNull` | 2/2 | 1 | F-RS7-2: the application lets an absent query parameter be `null` |
| The old mapper's marker `com.anjunar.json.mapper.provider.DTO` becomes the stand-in's `DTO` | 2/2 | 2 | Mechanical: imports. The application's position `Seq[DTO]` stays: the mapper's 1.0 writes it (F-RS7-1) |

## What is not moved

* `BlogRest.scala` (68 lines) binds each controller to the process operation of its name through the platform's
  `RestProcess`, which calls them with `java.lang.reflect` (775 lines, not in the pilot). Its MCP side is shown by the
  stand-in `stand-ins/…/blog/rest/BlogTools.scala`: five of the blog's tools, each a resource method of the moved
  controllers called through the server's invoker (10.7 [E]).
* `BlogDashboardModuleProvider.scala` (29 lines) and `BlogTagSubjectDefinition.scala` (21 lines) are the dashboard's
  and the structured content's SPIs, over JPA; neither touches the REST layer.

## The stand-ins

They keep the application's package and class names, so that the patch shows only what the move changes. Each file
says what it stands for. In short:

* **Persistence**: `AbstractEntity` with a UUID and a version, one map as the repository, the server's `EntityLoader`
  for entity path parameters, the mapper's `EntityResolver`, and the application's `EntityChanges` as the glue's
  `ChangeCheck` (C47): a change of a stored entity names its version, or 409 / 400.
* **Processes**: the blog's processes over the map, with the application's rules as far as the scenarios reach them
  (visibility of drafts and pending comments, the writer's own comments, closed discussions, tags in use, the tenant's
  content repository).
* **REST**: `ProcessRejected` mapped to a problem document, the service root with `ApplicationProvider`s, the
  platform's mapper with Validation, `@EntityGraph` read by a `DynamicFeature`, and `LinkBuilder` over the server's
  typed links (10.7 [E]).
* **Security**: `@Public`, `@MembersOnly`, `@AdminOnly` and `@RateLimited` as Scala annotations read by a
  `DynamicFeature` (12.6), `X-User: name;Role,Role` as the request's identity, the rule "one policy per endpoint" as a
  `ModelValidator`.
* **Tenant and identity**: request-scoped beans over the request's headers.
* **MCP**: a tool names its resource method and is called through the invoker with the method's own policy.

## Running it

```powershell
sbt --server "pilot/run"      # HotSpot
sbt --server "pilotCheck"     # all four hosts against golden/
```

`SCALA_EE_SKIP_NATIVE_IMAGE=1` leaves out the native image. The project is not aggregated by the root: it is evidence,
like the mapper's J7 pilot, and is not published.
