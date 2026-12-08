# Scala EE JAX-RS — RS7: the pilot, the API freeze and the build's publishing parts

Report of RS7 (`docs/ARCHITECTURE.md` 18.2), the last phase before 1.0. Its acceptance is A-RS6 and A-RS7 assessed on
a feature of the application, every **[E]** decided, the server's API frozen and guarded by `apiCheck`. It ran on
2026-12-08, on the owner's word passed on by the project's coordinator ("Bring scala-ee-jax-rs lokal auf 1.0 (RS5 bis
RS7, inklusive B-RS7 auf Node und der RS4-Lücken)"), with local commits and local publishing allowed without asking
(HANDOVER), with his decisions of the same day on the seven points for 1.0 (`docs/evidence/E-RS4-owner-decisions.md`
section 6: the pilot is a copy of the blog feature under `pilot/` with a patch, the application untouched; the invoker
and typed links outside the API freeze until the pilot carries them) and on the budgets (section 7: RS6's figures with
headroom as the lines for 1.0), and with his release of the fixes of Servlet's parser review, passed on in the same
note. Committed locally; nothing is pushed, tagged, signed or published beyond the local repository.

Date 2026-12-08. Scala 3.9.0, sbt 2.1.2, Oracle GraalVM 25.0.4.1 (`native-image` with `--exact-reachability-metadata`
and no metadata file), Scala.js 1.23 (JavaScript, and WebAssembly with JSPI), Node.js 26.4.0, Windows 11. Reflection
1.0.0; Scala EE Servlet at S7 with its CDI integration (`637cd32`, `a7d354b`), from 4.1 on with its parser fixes
(`f8a3e7d`), Scala EE CDI at `ff713f4`, scala-ee-json, the mapper and scala-ee-validation 1.0.0-SNAPSHOT, all from
`~/.ivy2/local`, offline. The application `anjunar-stack` at `52314401`, read, not changed; the sibling repositories
likewise.

## 1. Result

| Part | Where | Result |
|---|---|---|
| The pilot | `pilot/`, `pilotCheck` | The application's blog REST module, eleven of its fourteen files, moved onto this server with a patch of 63 removed and 62 added lines of 505; on stand-ins for the platform and the domain; 36 resource methods and 18 beans deployed by CDI, 101 requests in twelve scenarios through Servlet's test kit, **the same log on HotSpot, in a native image and on Node.js with both backends** at the first run (2) |
| A-RS6 | `pilot/blog-rest.patch` | **Verified** for the REST layer: 54 of the 63 removed lines are imports and `Array(…)` in annotations, the rest names and `null` checks; no type changes, since the mapper's 1.0 writes the application's position `Seq[DTO]` (F-RS7-1) (2.4) |
| A-RS7 | `pilot-mcp` | **Verified**: an MCP tool calls its resource method through the invoker in the MCP endpoint's request, with that request's identity and the method's own policy; outside every request the caller activates a request context through CDI, and the request's own beans say they are not there (2.5) |
| The experimental additions | 10.7, `docs/guide.md` 12 | The pilot carried both unchanged: the application's `LinkBuilder` (366 lines with its own macro and `java.lang.reflect`) becomes 46 lines over `Links.to`, its MCP binding the invoker. By Q-RS16's condition both are part of the frozen API; every other **[E]** is decided (3) |
| Servlet's parser review | `PathText`, `rs6-hardening`, DR-39 | Its F-4, and F-2 as far as it reaches this layer: the path is canonicalized as Servlet 6.1 does (3.5.2, steps 6 and 10), so `..;x` no longer survives as a `..` that a variable can capture; 358 of the 4000 seeded requests are now refused, 40 have an empty segment that is now removed (4) |
| The API freeze | `apiCheck`, `api-check/` | The API of both sides frozen; MiMa and TASTy-MiMa as in the siblings: the self-test finds 3 and 3 problems, each of the eleven published modules none against itself and none against the local `1.0.0-SNAPSHOT` of this commit (5) |
| The publishing parts | `version.sbt`, `build.sbt`, `scripts/publish-central.ps1`, `docs/release.md`, `CHANGELOG.md` | As in the siblings, run by the owner only; the 22 published rows published to the local repository from this commit (6) |
| The budgets for 1.0 | 15.2 | B-RS5, B-RS6's fixed share, B-RS7 and B-RS9 have lines for 1.0 at RS6's figures with headroom, as the owner decided; B-RS7's 0.8 is an aim after 1.0 (7) |
| The other checks | `serverCheck`, `servletCheck`, `cdiCheck`, `testkitCheck`, `mapperCheck`, `clientCheck`, `cdiValidateCheck` | All green in one run after the last change, on every host (1.1) |

### 1.1 The checks after RS7's last change

One run of every check at the end, on a fresh sbt server, after the last change of code and build (`build.sbt` and
`project/` included), in this order; run again for draft 0.13 (4.1, 2.4), with Servlet's fixes and the mapper's 1.0:

| Check | Hosts | Result |
|---|---|---|
| `serverCheck` | HotSpot, native image, Node.js (JavaScript, WebAssembly) | 66 scenarios, 3254 lines, identical to the golden files on each |
| `servletCheck` | The same four | Its 7 scenarios identical on each, `servlet-path` (4.1) among them; the replay of `server-tests` through the servlet, 66 scenarios, differs from the floor in the 6 sections `replay.log` names, on each |
| `cdiCheck` | The same four | 7 scenarios, 226 lines, identical |
| `cdiValidateCheck` | JVM | `cdi-broken` fails with the resource method's problem, as it must |
| `testkitCheck` | The same four | 3 scenarios, 18 lines, identical |
| `mapperCheck` | The same four | 10 scenarios, 177 lines, identical |
| `clientCheck` | The same four and headless Chromium | 19 scenarios, identical, 6 with a golden file per platform as before |
| `pilotCheck` | The same four | 12 scenarios, 343 lines, identical, none per platform |
| `apiCheck` | JVM | PASS: the self-test 3 and 3 problems, each of the eleven modules none against itself; the run against the local `1.0.0-SNAPSHOT` as baseline (5) before it, none for any module |

## 2. The pilot

### 2.1 What moved

The module `features/blog/rest` of the application at `52314401` has fourteen files and 623 lines. Eleven moved
(`pilot/blog-rest`, 504 lines): the eight controllers, the module's `ExceptionMapper`, its service-root module and the
provider of that module. Three did not: `BlogRest.scala` binds each controller to the process operation of its name
through the platform's `RestProcess` (775 lines on `java.lang.reflect`, not in the pilot); `BlogDashboardModuleProvider`
and `BlogTagSubjectDefinition` are the dashboard's and the structured content's SPIs over JPA, which touch no REST.
`pilot/original` holds the fourteen files as checked out, `pilot/README.md` says how the patch is written. Git keeps the patch, not the copies, as in the family's other pilots (Servlet's S7, UI's UI3 and UI8): the application's code is not repeated in this repository. `sh pilot/copy.sh` makes both copies again from the application's checkout and the patch, equal to the files the pilot ran with.

The patch, `pilot/blog-rest.patch`:

| Change | Lines removed/added | Kind (A-RS6) |
|---|---|---|
| `@Produces(Array("application/json"))`, `@Consumes(Array(…))` to `@Produces("application/json")` | 37/37 | Annotation arguments: the annotations take `String*` |
| `jakarta.ws.rs.*` and its `core`, `ext` to `com.anjunar.scalaee.rs.*` | 10/10 | Imports |
| The mapper's `PreparedChange` from `com.anjunar.json.mapper` to `com.anjunar.scalaee.json.mapper` | 3/3 | Imports |
| CDI's `ApplicationScoped` and `Inject` from Jakarta's packages to Scala EE CDI's | 2/3 | Imports |
| `@Context var uriInfo` to `@Inject var uriInfo` in the `ExceptionMapper` | 1/1 | A name: `@Context` stays on parameters (Q-RS7) |
| `@JsonbSubtype(alias = "blog", type = …)` to `@JsonTypeName("blog")` | 2/2 | A name: the mapper finds subtypes itself (JM 6.7) |
| `java.lang.Boolean` query parameters to `Option[Boolean]`, with their import | 4/2 | `null` checks (Q-RS14) |
| `message: String` to `message: Option[String]` and `.orNull` | 2/2 | `null` checks: F-RS7-2 |
| The old mapper's marker `DTO` from `com.anjunar.json.mapper.provider` to the stand-in's | 2/2 | Imports |

No line of a method body changed but `push(message.orNull)`. The processes, which the application keeps in its domain
module, are stand-ins, and so is every class of the platform the controllers name; they keep the application's package
and class names, so that the patch shows only what the move changes.

### 2.2 The stand-ins

`pilot/stand-ins`, 16 files and 1104 lines, over maps instead of JPA, without Git or a mail server, on every host the
server runs on (`pilot/README.md`). What they show of this project's API:

* **Persistence and the mapper's glue** (12.4): the server's `EntityLoader` gives the controllers their entity path
  parameters, a comment's post among them inside a `@BeanParam`; the mapper's resolver gives a document's references;
  the application's `EntityChanges` is the glue's `ChangeCheck` (C47): a change of a stored entity names its version,
  else 409 or 400, and a new one is not checked.
* **The platform's REST layer**: `ProcessRejected` mapped to a problem document by an `ExceptionMapper` with an
  injected `UriInfo`; the service root collects `ApplicationProvider` beans through `Instance`; the platform's mapper
  with Validation, registered by a `Feature` that is a `@Provider`; `@EntityGraph` read by a `DynamicFeature`;
  `LinkBuilder` over `Links.to`.
* **Security** (12.6): `@Public`, `@MembersOnly`, `@AdminOnly` and `@RateLimited` are Scala annotations described by
  Reflection and read by a `DynamicFeature`, which registers a policy filter and a rate-limit filter per method;
  authentication is a pre-matching `ContainerRequestFilter` that replaces the request's `SecurityContext`, which the
  request-scoped `CurrentIdentity` then reads through injection; the application's rule "every endpoint carries exactly
  one policy" is a `ModelValidator`.
* **Tenant and identity**: request-scoped beans over the request's headers, `HttpHeaders` and `SecurityContext` by
  constructor injection, used by application-scoped beans through their client proxies (CDI's S5 class proxy).
* **MCP**: a tool names its resource method by a typed reference and is called through the invoker (2.5).

### 2.3 The scenarios

`pilot/tests`, one program of twelve scenarios, each on a fresh repository and a fresh container: CDI's SE container
with the REST and Servlet modules, the server built by hand on Servlet's test kit (Servlet's automatic start switched
off by a producer), every request with its answer and the events the stand-ins note.

| Scenario | What it shows |
|---|---|
| `pilot-deployment` | The model as deployed: 36 methods with each parameter's source, the 18 beans with their scopes, no problem |
| `pilot-service-root` | The modules by tenant and identity, the links by policy; the modules written at the application's own position `Seq[DTO]`, each with its `@type`; a `Table` there refused with its reason (F-RS7-1) |
| `pilot-posts` | A bean parameter with inherited `sort`, `index` and `limit`, an enum query parameter (404 for a value that does not convert), the administration's table and actions on a list of ids, its problems |
| `pilot-post` | Entity path parameters, drafts by identity, create and update through prepared changes with references, the version check (409, 400), validation problems with JSON paths, delete |
| `pilot-comments` | Two and three levels of entity path parameters, the writer's own comments, closed discussions, moderation with an enum path parameter, reports |
| `pilot-rate-limit` | A bucket shared by two endpoints, 429 after the configured count |
| `pilot-moderation`, `pilot-tags`, `pilot-sections`, `pilot-sync` | The queue and its dismiss links; tags with constraints, duplicates and tags in use; a structured section; the content repository by tenant, optional query parameters |
| `pilot-mcp` | Five MCP tools through the invoker, with the method's policy; the invoker outside every request (2.5) |
| `pilot-links` | Typed links to every moved controller: path and query parameters, a bean parameter's, entities as ids, escapes, a missing variable |

101 requests: 49 answered 200, 9 204, 7 400, 2 401, 9 403, 18 404, 5 409 and 2 429, each as the application's rules
say. `pilotCheck` runs the program on four hosts against `pilot/golden`: the JVM's log was identical on the native
image, on JavaScript and on WebAssembly at the first run, without a per-platform golden file; the native image needs no
metadata file.

### 2.4 A-RS6: the resource classes move with small changes

**Verified** for the REST layer. A-RS6 expected changes of imports, annotation arguments, `null` checks and names only.
54 of the 63 removed lines are imports and annotation arguments, which a search and replace does; the rest are two
names (`@Context` on a field, `@JsonbSubtype`) and two `null` checks (`java.lang.Boolean` and a `String` the
application lets be `null`, F-RS7-2). No type changed: the narrowing that RS7 first needed for the mapper is gone with
the mapper's 1.0 (F-RS7-1). No resource
method's body changed but one argument. G-RS7's second half, glue that becomes smaller, holds for what the pilot
replaced: the platform's `LinkBuilder` with its macro and its lookup through `java.lang.reflect` (366 lines) becomes
46 lines over `Links.to`, and an MCP tool's binding to its resource method a typed reference and the invoker instead of
`RestProcess`'s lookup by name.

### 2.5 A-RS7: a call outside HTTP

**Verified**, with the meaning RS5's prototype gave it (F-RS5-9), now on the application's case. The MCP endpoint is a
resource method of its own (`POST /mcp/{tool}`); a tool names a resource method of the moved controllers and calls it
through `application.invoker(method)`. The call runs in the MCP request's contexts: the request-scoped identity is the
MCP caller's, so `blog.post.read` of a draft is 404 for a member and the draft for an administrator, as over HTTP. The
invoked method's filters do not run, so the tool asks the method's policy itself, `ProcessAuthorization.allows(method)`
over `method.annotations` (403 for a member's `blog.tags.create`); its exceptions reach the MCP method and so the MCP
request's mappers (404, 400 with the validation problems). That is what the application's MCP tools need.

Outside every request, the pilot's last lines: a method that uses no request-scoped bean answers (the tags' list); one
that does fails with CDI's `ContextNotActiveException`. With a request context activated by the caller through CDI's
`RequestContextController`, as a job would, the first post is read; a draft is not, since the identity asks the
`SecurityContext`, a bean of the REST request, which says "no REST request is bound to the active request context"
(F-RS7-3). The guide says so (12).

## 3. The experimental additions decided

Q-RS16 shipped the invoker and typed links "marked experimental and outside the API freeze until the pilot carries
them". The pilot carried both without a change to either: every link the moved code builds (the service root's three,
the processes' row links) goes through `Links.to`, and every MCP tool through the invoker. They are therefore part of
the frozen API (5): the markers are removed from their documentation, 10.7's **[E]** becomes **[V]**, and the guide's
section 12 describes them as API, with the request context outside a request and the `inline` that a helper over
`Links.to` needs (F-RS7-4).

The other **[E]** of the architecture: `restValidate` for builds without CDI (4.1) and upload progress through
`XMLHttpRequest` (11.4) are not built and not in 1.0; they stay candidates for later. The test kit's
`ClientContracts.compare`, whose documentation still said "experimental" though 11.3 records it as decided and built
(C121), is API as built.

## 4. Servlet's parser review: F-4 and F-2

The review (`scala-ee-servlet`, `bc1c8b6`) noted for this project: `PathText.prepare` removed dot segments before
matrix parameters, so `..;x` survived as a literal `..` segment that a template variable could capture, and a container
filter on `/admin/*` and the match could see different paths; and if the container starts removing empty segments
(its F-2), this layer should not match `//` otherwise. The owner released the fixes on 2026-12-08, and RS7 canonicalizes
the path as Servlet 6.1 does (C131, DR-39):

* **Step 10**: a segment that is `.`, `..` or empty and carries parameters (`..;m=1`, `.;`, `;m=1`, also as `%2e%2e;`)
  is refused with 400 that names it, before matching. The servlet already refuses `..` above the root.
* **Step 6**: an empty segment but the last is removed, before the dot segments: `/x//y` is `/x/y`, and
  `/x/z//../y` is `/x/y`, as in Servlet 6.1 and nginx, where RFC 3986's removal alone gave `/x/z/y`.
* A matrix parameter on any other segment stays a matrix parameter: `/admin;m=1/users` reaches `admin/users` with
  `m=1`.

`rs6-hardening` has a case for each (`segments: empty, dot and with parameters`). Of the 4000 seeded requests, 358 have
a dot or empty segment with parameters and are now 400 (400s from 166 to 517; the other statuses each fewer), and 40
have an empty segment, which is now removed; the program prints both counts, and the digest is the same on four hosts.
`matching-edge-empty-segment` changes from 404 to the method the path names, a difference from RESTEasy that DR-39
records.

### 4.1 Servlet's fixes used

Servlet published its fixes to the local repository on 2026-12-08 (`scala-ee-servlet` `f8a3e7d`, its draft 0.15). This
project uses them as they are (C139, C140):

* **The replay through the servlet**: the container now refuses a dot or empty segment with parameters itself, with 400
  and no body, before the REST servlet sees the request, and so `..` after an empty segment (`x/z//../y`), which the
  runtime reads as `x/y` by Servlet 6.1's steps; the container is the stricter of the two, so nothing passes it
  that the runtime would refuse. Of the 4000 seeded requests 1609 are 400 through the servlet, 218 more than before its fixes.
  `replay.log` records these answers; the runtime's own refusal stays for the in-memory floor and the test kit.
* **The wire case of F-4**, the new section `servlet-path` of `servletCheck`: a container filter on `/api/admin/` and
  below that answers 403, and 18 spellings of a path. Every spelling that names `admin` meets the filter: `admin;x`,
  `admin;x=1;y=2`, `//admin`, `admin//`, `x/../admin`, `x;p/../admin`, `%61dmin`, and parameters on the prefix,
  `/api;x/admin`. The container refuses `admin/..;/users` and `x/..;/admin` with 400. `admin%3Bx` is not `admin`: an
  encoded `;` is part of the segment's name, in the container and here, so the resource `{name}/users` gets `admin;x`;
  `ADMIN` is another name as well. The log is the same on four hosts.
* **Parameters on the prefix** (`/api;x/echo/y`): Servlet 6.1 maps the request to `/api/*` without them, but the REST
  servlet took the rest of the request URI as sent, which then began with `;x` and was refused by step 10. It now drops
  them as the container does (`RestServlet.relative`, C139).
* **An empty first segment** (`/api//echo/y`), which reaches a resource since C131: `UriInfo.absolutePath` and
  `requestUri` resolved the path against the base URI, so `//echo/y` became a path from the host's root and
  `///evil.example/users` the host `evil.example`, which an application that builds a `Location` from the absolute path
  would have sent to its client. Both now append the path as sent to the base,
  `http://localhost/api///evil.example/users`, as `getPath` already showed it (F-RS7-8, C140).

## 5. The API freeze

The public API of both sides is frozen with RS7, as each sibling froze its own in its last phase (Servlet's S7, the
mapper's J6, Property's phase 5), and guarded by `apiCheck`, copied from Servlet's S7 (`project/ApiCheck.scala`, the
tool `api-check/tool`, the fixtures `api-check/fixtures`) with its package and its list of modules changed:

* **The tools.** MiMa 1.2.1 on the class files and TASTy-MiMa 1.4.1 on the TASTy, run by `api-check/tool` in a JVM of
  its own; the tool is built with Scala 3.10.1, which tasty-query 1.10.0 needs, and reads the TASTy of 3.9.
* **The self-test.** Two versions of a fixture that break both forms; MiMa reports 3 problems and TASTy-MiMa 3, so
  neither tool passes by reading nothing.
* **Each published module against itself.** The JVM rows of the eleven modules: no problem from either tool, which
  shows that both read this Scala version's class files and TASTy.
* **Each published module against a release.** Once 1.0.0 is published, `SCALA_EE_API_BASELINE=1.0.0` names it and
  MiMa's plug-in resolves it; no problem is allowed. Before that, the step runs only when the variable is set. It was
  run here against the local `1.0.0-SNAPSHOT` that 6 published from this commit: no problem from either tool for any of
  the eleven, so the step works on JARs that Reflection's plug-in built, through Servlet's `withoutGenerated` (its
  F-S7-2). The tools' report: `docs/rs7/evidence/api-check-summary.txt`.
* **What is not API** (`api-check/exclusions.txt`, 4.3): the packages `client.internal` and `runtime.internal` and the
  module `scala-ee-jax-rs-common`, whose classes are public in the class files; and, for TASTy-MiMa, the packages whose
  `private[…]` members are private to the artifact, which MiMa reads from the Scala signature itself.

The Scala.js rows are built from the same sources; MiMa reads class files only, as in the siblings. What the freeze
holds, by module (`docs/release.md` 1): the API's annotations, exceptions, `Response` and the providers' traits; the
client's fluent API, its proxies and its engines' SPI; the server's `RestApplication` with its builder, the model, the
deployment report, the SPI of the floor and of instances, the floor in memory, the invoker and typed links (3); the glue
modules' entry points; the servlet and `SeBootstrap`; the CDI modules' beans and extension; the test kit. After 1.0 a
change that breaks any of them needs a new major version (`versionScheme` early-semver).

## 6. The build's publishing parts

As in the siblings (Servlet's S7, the mapper's J7). Nothing of it signs, uploads or tags without the owner, and nothing
here did:

| Part | Where |
|---|---|
| One version for every published artifact, `1.0.0-SNAPSHOT` until the release commit | `version.sbt` (moved from `build.sbt`) |
| The POM's metadata: description, home page, SCM (`https://github.com/anjunar/scala-ee-jax-rs`), developer without an e-mail address, licence MIT, no repositories, `early-semver` | `build.sbt`, `ThisBuild / …` |
| Signing with the owner's GnuPG: `GPG_COMMAND`, else the Windows default installation, else `gpg` | `sbt-pgp` 2.4.0 in `project/plugins.sbt`; `Global / gpgCommand` |
| Staging: `publishTo` is sbt's `localStaging` (`target/sona-staging`) for a release, Central's snapshot repository for a snapshot | `build.sbt` |
| One command for the 22 published rows, eleven modules on two platforms; every other project has `publish / skip` | `publishAllLocal`, `publishAllSigned` |
| The upload to the Central Portal, which refuses a snapshot and a checkout other than the clean tag | `scripts/publish-central.ps1`, Servlet's with this project's name |
| The steps of a release, and what 1.0 contains | `docs/release.md`, `CHANGELOG.md` |

`publishAllLocal` published the 22 rows from this commit to `~/.ivy2/local` as `1.0.0-SNAPSHOT`, each with its JAR,
sources, scaladoc and descriptor; the POMs carry the metadata above. Scala EE UI, which takes the client from there,
compiles against the client of RS5 and later from now on (F-RS5-11: `@RestClient` takes a target).

## 7. The budgets for 1.0

The owner's word (E-RS4, section 7): RS6's figures are the lines, "die Budgets dürfen ruhig höher sein". 15.2 now has,
each at RS6's reached figure plus about a quarter, rounded outwards (C132):

| | Line for 1.0 | RS6 measured |
|---|---|---|
| B-RS5 | Cold at most 450 ms on HotSpot, 18 ms in a native image, 200 ms on Node.js; warm 11, 10 and 45 ms | 340 (335 to 352), 13.2 (13.0 to 13.9), 140 (116 to 159); warm 8.8, 7.5, 33.0 |
| B-RS6, fixed share | At most 200 KiB gzip beside the mapper; per class and method as before | 157.0 KiB |
| B-RS7 | At least 0.55 for the string form, 0.45 for the entity; 0.8 for the string stays the aim after 1.0 | 0.694, 0.570, 0.672; the entity 0.556, 0.504, 0.537 |
| B-RS9 | At most 2 µs on HotSpot, 10 on JavaScript, 12 on WebAssembly a call; 45 µs for a proxy's creation | 1.2 to 1.4, 2.4 to 8.0, 2.5 to 9.5; 18 to 33 |

No budget was measured again in RS7: nothing on the measured paths changed but the path's canonicalization, which
adds one scan of the raw path for `;` and one for `//` before matching.

## 8. Findings

| Id | Finding | What RS7 did |
|---|---|---|
| F-RS7-1 | The mapper has no form for a polymorphic position whose subtypes include a generic class: the application's service root writes its modules as `Seq[DTO]`, and `DTO`'s subtypes include `Table[C]` and `Data[E]`, so writing any module fails with "Table.rows: no JSON form for Table#0". It is JM 6.7's **[U]** "a subtype with type parameters of its own that the declared type does not fix", met by the application | The pilot first narrowed the position to a marker `ApplicationModule` and asked the mapper, after 1.0 (C137). At the owner's word, "Mach es in 1.0" (E-RS4, section 8), the mapper fixed it in its 1.0 (its `58d157e`, draft 0.19): a subtype with type parameters of its own that the position does not fix is no candidate there, and a value of it is refused with its reason. The narrowing is gone; the pilot writes `Seq[DTO]` as the application does (2.4, C141) |
| F-RS7-2 | The application lets an absent query parameter be `null`: `push(@QueryParam("message") message: String)`, and its service falls back to a default message. Q-RS14 makes it required, so the call without it is 400 | The patch makes it `Option[String]` with `.orNull`; the behaviour is the application's again. Q-RS14 stands: the move finds each such parameter by its 400, and the guide says "absent is `Option`" |
| F-RS7-3 | Outside every request the invoker's method meets CDI's `ContextNotActiveException` for any request-scoped bean; with a request context the caller activates, the REST request's own beans (`SecurityContext`, `UriInfo`, `HttpHeaders`, `Request`, `ResourceInfo`) throw `IllegalStateException` | Kept: there is no REST request, and a bean that needs one says so. The guide's section 12 shows `RequestContextController`; an application whose job runs as some identity gives its identity bean another source than the request |
| F-RS7-4 | A helper over `Links.to`, the platform's `LinkBuilder.create`, must be `inline` with an `inline` function parameter, since the macro takes the call apart at the call site; Reflection notes it as "not invocable: inline method" (R101), which is harmless | The guide shows the helper (12) |
| F-RS7-5 | With one module class, the pilot's position `Seq[ApplicationModule]` has one candidate, and the mapper writes no `@type` there (JM 6.7). The application's browser reads modules by that key, or a missing one as the declared class (XR-UI11), which is a trait there | Moot since the mapper's 1.0: at `Seq[DTO]` the position has many candidates, and the key is written, as the pilot's log shows. An application whose position keeps one class sets the mapper's `typeKeyEverywhere`, which writes the key at every position |
| F-RS7-6 | An entity path parameter whose id names nothing answers 404 without a body, from the loader, where the application's own 404s are problem documents | Kept: 7.3's rule for a parameter that does not convert. An application that wants a problem document maps `NotFoundException`, as the platform's mapper could |
| F-RS7-7 | Servlet's review found that this layer and the container could see different paths (its F-4), and that `//` was matched (its F-2 for the container) | Fixed as 4 says (C131, DR-39); with Servlet's fixes the wire case passes, and parameters on the prefix are dropped as the container drops them (4.1, C139) |
| F-RS7-8 | Once C131 let `//x` reach a resource, `UriInfo.absolutePath` and `requestUri` resolved the path against the base URI: `/api//x` gave `http://localhost/x`, and `/api///evil.example/users` the host `evil.example`, where an application builds a `Location` from the absolute path | Fixed: the path as sent is appended to the base (4.1, C140) |

## 9. What RS7 leaves

**The release, the owner's** (`docs/release.md` 3 and 4): Reflection 1.0.1 and the siblings at 1.0.0 in `build.sbt`
and `project/plugins.sbt` when the family moves together, the checks of 1.1 again, the release commit, the tag, then
`publishAllSigned`, the staging inspected and the upload. Until then the version stays `1.0.0-SNAPSHOT`.

**For the siblings**, recorded and, at the owner's word of 2026-12-08 (E-RS4, section 6, point 7), not changed before
1.0, but for the one he moved into 1.0:

* **XR-RS3, new point, to the JSON mapper** (F-RS7-1), **met in the mapper's 1.0** at the owner's word (E-RS4,
  section 8; its `58d157e`, draft 0.19): a subtype with type parameters of its own that a polymorphic position does not
  fix is no candidate of it, so the application's service root (`Seq[DTO]`, with `Table[C]` and `Data[E]` among
  `DTO`'s subtypes) writes its modules, and the application needs no narrowing.
* **Servlet**: its review's fixes are published locally and used; the wire case of F-4 passes on four hosts (4.1).
* **Scala EE UI** compiles against the client of RS5 and later, published locally again in 6 (F-RS5-11).
* Recorded before, after 1.0: XR-RS6 to the ORM (an `EntityLoader`, the unit of work), RR-RS1 to RR-RS3 to Reflection,
  and XR-RS2's and XR-RS3's earlier points as 17.4 lists them.

**For this project after 1.0**: B-RS7's aim of 0.8 for the string form (15.2); `restValidate` for builds without CDI
(4.1) and upload progress through `XMLHttpRequest` (11.4), not built; locators, server-sent events and multipart
(Q-RS9).

## 10. Changes for drafts 0.12 and 0.13

| Id | Section | Change |
|---|---|---|
| C131 | 5.5, 14 | The request path canonicalized as Servlet 6.1 does (3.5.2, steps 6 and 10): an empty segment but the last removed, a dot or empty segment with parameters refused with 400; Servlet's review's F-4 and F-2 as far as they reach this layer (4, DR-39) |
| C132 | 15.2 | The lines for 1.0 of B-RS5, B-RS6's fixed share, B-RS7 and B-RS9, RS6's figures with headroom; B-RS7's 0.8 an aim after 1.0 (7; E-RS4, section 7) |
| C133 | 10.7, 17.3 | The invoker and typed links part of the frozen API: the pilot carried both unchanged, as Q-RS16 required (3) |
| C134 | 4.4, 18.2, 18.3 | The API of both sides frozen; `apiCheck` with MiMa and TASTy-MiMa (5) |
| C135 | 4.4 | The build's parts for the publication: `version.sbt`, the POM's metadata, signing, staging, `publishAllLocal` and `publishAllSigned`, the upload script, `docs/release.md`, `CHANGELOG.md` (6) |
| C136 | 17.2, 18.3 | The pilot (`pilot/`, `pilotCheck`); A-RS6 and A-RS7 verified (2) |
| C137 | 17.4 | A new point of XR-RS3 for the mapper, after 1.0: a polymorphic position with a generic subtype (F-RS7-1) |
| C138 | Status, 1, 18.2, App. B, App. C | RS7 built (E-RS17), 1.0 prepared, the release next and the owner's |

For draft 0.13, after Servlet's fixes and the mapper's:

| Id | Section | Change |
|---|---|---|
| C139 | 5.5, 12.2 | Servlet's fixes used: the replay with the container's own 400s, the wire case of F-4 in `servletCheck`, parameters on the prefix's last segment dropped as Servlet 6.1 maps without them (4.1) |
| C140 | 7.2, 14 | `UriInfo.absolutePath` and `requestUri` append the path as sent to the base URI instead of resolving it, so the request's path cannot leave the base (4.1, F-RS7-8) |
| C141 | 17.2, 17.4 | XR-RS3's new point met in the mapper's 1.0; the pilot without the narrowing, A-RS6 without a change of a type (2.4, F-RS7-1) |
