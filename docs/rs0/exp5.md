# Scala EE JAX-RS — RS0, experiment 5: matching

Experiment 5 of `docs/ARCHITECTURE.md` 18.1: the specification's examples and a corpus of templates and requests,
answered by a matcher written after Jakarta REST 4.0's 3.7 and 3.8 and by RESTEasy 7.0.5; 5 against 500 resource methods
(R-RS1, B-RS3). The exit criterion of 18.1: every request of the corpus is answered by the method RESTEasy chooses, or
the difference is recorded with its reason. The code is throwaway, in `rs0/matching`, `rs0/exp5` and
`spikes/resteasy-compare`; nothing is published, nothing is committed.

Date 2026-12-07. Scala 3.9.0, sbt 2.1.2, Oracle GraalVM 25.0.4.1 (HotSpot), Scala.js 1.23, Node.js 26.4.0, RESTEasy
7.0.5.Final with its mock dispatcher, from the local Coursier cache.

## 1. Result

| | Result |
|---|---|
| rs0's matcher | Two implementations, the text step by step with a regular expression per template (`Reference`) and section 6's tree over literal segments (`Tree`), answer all 2103 requests alike, identically on HotSpot and on Node.js: `exp5Check` PASS, 35 golden files |
| RESTEasy 7.0.5 | 2038 of 2103 requests answered alike. **The application's 486 requests, one per resource method, all alike.** 65 differences, each with its reason (4); none is a deviation of rs0's matcher from the text |
| The application | Its 48 differences all lie at 12 templates where a literal template shadows a variable one. The deployment's report of shadowed templates (6.2) names all 12 before a request is made. A search of the application at `7ea314cd` finds no call of these requests |
| Deployment checks | Section 6's rule "ambiguity fails the deployment" as worded rejects `*/*` beside `text/*`, which step 3 always orders, and would not see the ties the text expects; refined in 6.1. The application: no error, one warning |
| B-RS3 | Met: the tree's time with 486 methods is 1.05 times that with 5 on HotSpot and 1.02 to 1.05 times on Node.js (7) |

Evidence: `docs/rs0/evidence/exp5/` (RESTEasy's log, the comparison, the summary of `exp5Check`, B-RS3, the proof that
nothing was downloaded). Golden logs: `rs0/exp5/golden/`.

## 2. What ran

**The corpus** (`rs0/exp5/gen.mjs`, written to `rs0/exp5/corpus/corpus.json`): 35 scenarios, 164 resource classes,
2103 requests.

* 10 examples of the specification: 3.4 (a variable, a pattern, a field, `widget list/{id}` and `widget%20list/{id}`),
  3.4.1 (sub-resources), 3.5 and 3.5.1 (media types, with and without `qs`), 3.7.2 (the locator example).
* 24 edge cases, each aimed at one rule: the reluctant group and the sort keys (R1), step 1's filter (R2), a literal
  template beside a variable one and RESTEASY-1763 (R4), a trailing `/`, matrix parameters, normalization, non-ASCII
  text (R5), empty segments, an encoded `/`, step 3's statuses and keys, `HEAD` and `OPTIONS`, a locator beside a method,
  ties, patterns, an empty class template, classes sharing a template, a deeper class template.
* The application at `7ea314cd` (`rs0/exp5/corpus/app.json`, from E-RS7): its 117 resource classes with the templates,
  HTTP methods and media types of all 486 methods, in 398 distinct templates. 1994 requests: one per method (its first
  produced type as `Accept`, its first consumed type as `Content-Type`); for every template, one request per HTTP method
  among `GET`, `POST`, `PUT` and `DELETE` that the template does not declare (1110); one `OPTIONS` per template (398).

**rs0's side** (`rs0/matching`, JVM and Scala.js; `rs0/exp5`). `Matching.scala` holds the URI rules (RFC 3986's
normalization, dot segments, matrix parameters, encoding of template text), templates compiled by 3.7.3, media types and
the combined types of 3.7.2, step 3 and 3.8, which both matchers share, and the two matchers. `exp5` prints per scenario
the deployment's findings and one line per request with the reference's answer; a request the tree answers otherwise
would be a `FAIL` line. `exp5Check` runs it on HotSpot and on Node.js and compares with the golden files.

**RESTEasy's side** (`spikes/resteasy-compare`, JVM only). The generator writes one Java class per resource class of the
corpus, with the same annotations; every method returns `Stub.ok(label, uriInfo)`, which keeps the method's label and
its decoded path parameters. `rc.Compare` gives every scenario a dispatcher of its own (`MockDispatcherFactory`,
`addPerRequestResource`), sends the requests as a servlet container would pass them (`http://localhost` and the raw
path, no context path), and writes the answers in exp5's form; RESTEasy's warnings (JBoss Logging on
`java.util.logging`) are kept with the request that caused them. The build resolved from the local cache with sbt's
offline mode and downloaded nothing (`offline-check.txt`: 37290 files in the cache before and after, none newer than the
run).

**The comparison** (`rs0/exp5/compare.mjs`) sets the two logs side by side request by request; an answer is
`status [method] [{name=value,…}] [media type] [allow=…]`, and notes after `|` are shown but not compared.

Re-run: in `rs0/`, `node exp5/gen.mjs`, `sbt exp5Check`; in `spikes/resteasy-compare/`, with `COURSIER_MODE=offline`,
`sbt "run <absolute path of src/generated/requests.tsv> <absolute path of target/resteasy.log>"`; in `rs0/`,
`node exp5/compare.mjs`; `java @target/rs0/exp5/jvm.args bench` and `node <the fully linked main.js> bench` for B-RS3.

## 3. Decisions where the text is silent

Both of rs0's matchers take these readings; they are part of what 6 states for RS1.

| | Decision | Why |
|---|---|---|
| D1 | Step 2(h): M is the sub-resource methods kept in E whose expression is R_match | 4.0's text lost the condition JAX-RS 2.0 stated ("where R_match = R(T_D)"). Read literally, M would hold methods whose template does not match, and step 2(i)'s locator could never be reached while the class has any sub-resource method. This is the question of RESTEASY-1763 |
| D2 | Matrix parameters are removed from every segment before matching | 3.7 does not mention them; RESTEasy removes them; `@MatrixParam` reads them from the segments |
| D3 | Specificity is a rank, n/m > n/\* > \*/\*, in step 3 as in 3.8 | Step 3's ≻ is a partial order; the rank makes the total order ≥ of the text computable |
| D4 | What the keys cannot order keeps the order of declaration, and the answer notes the tie | The text: "select one of these methods in an implementation dependent manner" (3.7.2, step 3) |
| D5 | A request without `Content-Type` passes step 3's consumes filter, and its primary key uses \*/\* | 3.5: "the content type shall be treated as the wildcard \*/\* for matching purposes" |
| D6 | A leading `/` of a template is ignored; a sub-resource template is matched as `/` + template against step 1's final group | `@Path`'s Javadoc; the final group begins with `/` or is empty |
| D7 | A template's literal text is encoded by 3.4, and its escapes are normalized as the request's are | 3.4 and 3.7.1 together; `widget list/{id}` and `widget%20list/{id}` match the same requests |
| D8 | An automatic `OPTIONS` and a 405 list the HTTP methods of M, `HEAD` where there is `GET`, and `OPTIONS` | 3.3.5 says what is answered, not what `Allow` lists |
| D9 | 3.8 gathers its M with the accepted types outer and the produced types inner, and sorts stably: among types its keys cannot order, the client's order decides, then the server's | 3.8's loops, "for each member of A … for each member of P"; RESTEasy goes by the server's order |

## 4. The differences from RESTEasy, with their reasons

| Reason | Requests | Example: rs0, then RESTEasy |
|---|---|---|
| **R4**: RESTEasy lets every matching template of the class compete in step 3 and filters by HTTP method first, where the text takes the best template only (3.7.2, 2(h)). A literal template shadows a variable one | 51: `edge-r4-literal-shadows` 3, the application 48 | `GET /c/new`, the class having `@POST @Path("new")` and `@GET @Path("{id}")`: 405 `allow=OPTIONS,POST`; `C.byId {id=new}` |
| **R4**: the template's specificity is RESTEasy's last key, after the media types (RESTEASY-1763) | 1: `edge-r4-media-before-template` | `GET /resource/other`, `Accept: text/plain, application/xml;q=0.9`: `Resource.other` as `application/xml`; `Resource.get {type=other}` as `text/plain` |
| **R5**: RESTEasy matches the encoded path without RFC 3986's normalization (3.7.1) | 5: `edge-r5-normalization` 4, `edge-r5-non-ascii` 1 | `GET /n/%7Ea`: `N.tilde`; `N.byId {id=~a}`. `GET /n/./x` and `/n/a/../x`: `N.byId {id=x}`; 404. `GET /caf%c3%a9`: `Cafe.get`; 404 |
| **R1**: RESTEasy's default group is greedy, the text's reluctant (3.7.3) | 1: `edge-r1-reluctant` | `GET /files/a.b.c` on `{name}.{ext}`: `name=a, ext=b.c`; `name=a.b, ext=c` |
| **R1**: RESTEasy's secondary sort key, the number of capturing groups, is never set | 1: `edge-r1-groups-classes` | `GET /xyz` on classes `x{c}` and `x{a}{b}`: `C2.get {a=y,b=z}`; `C1.get {c=yz}` |
| **R2**: RESTEasy skips step 1's filter; the first class that matches wins | 1: `edge-r2-step1-filter` | `GET /abc/b`, a class `abc` without sub-resources beside a class `{x}/b`: `AnyB.get {x=abc}`; 404 |
| **Ties** the text leaves to the implementation (3.7.2, step 3; D4). RESTEasy warns (RESTEASY002142) and took the later declared method each time | 4: `spec-3.5-media` 1, `edge-step3-accept` 2, `edge-ambiguous` 1 | `GET /widgets` without `Accept` on 3.5's own example: `getAsXML`; `getAsHtml`, with the warning |
| **3.8's order** among equal types (D9) | 1: `spec-3.5.1-without-qs` | `Accept: application/json, application/xml` on `@Produces({"application/xml", "application/json"})`: `application/json`; `application/xml` |

Alike on both sides, beyond the 2038 answers themselves: matrix parameters are removed before matching; a trailing `/`
of a request goes into the final group; an encoded `/` stays in its segment (`/p/a%2Fb` gives `id=a/b`) and the query is
not part of the path; an empty segment gives 404; `HEAD` falls back to `GET` and `OPTIONS` is answered from the model
where no template shadows another; 405, 415 and 406; a `Content-Type` with a parameter; the consumed type's distance as
the primary key (`text/plain` > `text/*` > `*/*`, also without `Content-Type`); `q` and `qs` in step 3 and 3.8. In
`edge-r1-groups-methods` RESTEasy reaches the text's answer through a tie and a warning, since its secondary key is
missing (R1).

What the specification's examples give on rs0's side: `widget list/{id}` and `widget%20list/{id}` both match
`/widget%20list/1` (3.4); `Accept: text/html; q=1, application/widgets+xml; q=0.8` calls `getAsHtml` (3.5.1);
`qs=1` and `qs=0.75` give `application/xml`, which 3.5.1 calls REQUIRED; `GET widgets/1` reaches
`WidgetResource.findWidget` through the locator (3.7.2).

## 5. The application

All 486 of the application's own requests are answered alike. The 48 differences are the requests the corpus adds at
12 templates where a literal template takes the paths of a variable one in the same class:

| Literal template | Shadowed | HTTP methods that answer 405 under the text and call the variable template's method under RESTEasy |
|---|---|---|
| `calendar/bookings/slots` | `calendar/bookings/{id}` | `PUT` (`update`) |
| `commissions/mine` | `commissions/{id}` | `PUT` |
| `content/pages/home` | `content/pages/{id}` | `PUT`, `DELETE` |
| `content/structured/pages/home` | `content/structured/pages/{id}` | `PUT`, `DELETE` |
| `courses/mine` | `courses/{id}` | `PUT` |
| `dashboard/offers/editor` | `dashboard/offers/{id}` | `PUT` |
| `group/terms/offers` | `group/terms/{id}` | `PUT` |
| `core/media/fetch` | `core/media/{id}` | `GET` (`content`) |
| `mixcloud/radio` | `mixcloud/{id}` | `PUT` |
| `profile/biography` | `profile/{id}` | `PUT` |
| `profile/biography/editor` | `profile/biography/{id}` | `PUT` (`updateBiography`) |
| `support/admin` | `support/{id}` | `PUT` |

That is 14 requests answered 405 here where RESTEasy calls a method with a word as the entity's id (`PUT /courses/mine`
calls `CoursesController.update` with `id=mine`); 22 answers 405 on both sides whose `Allow` lists differ, because
RESTEasy adds the variable template's methods; and 12 automatic `OPTIONS` with the same difference in `Allow`. A search
of the application's sources finds these paths only as frontend routes and links (pages, not calls), in the sitemap,
and in a test that puts an id in place of the word; no call of the 14 requests. E-RS7's 58 pairs of a literal and a variable segment are the candidates;
these 12 are the ones where the literal template lacks an HTTP method the variable one has.

## 6. Deployment checks

### 6.1 Ambiguity

Section 6 says: two resource methods with the same template and HTTP method "whose consumed and produced types overlap"
fail the deployment. Measured, that wording is wrong in both directions. It rejects `@Consumes("*/*")` beside
`@Consumes("text/*")` and `@Consumes("text/plain")` (`edge-step3-consumes`), which step 3 always orders by the distance
of the combined type. And it does not see the ties the text itself expects: 3.5's own example (`getAsXML` with the
class's `application/widgets+xml`, `getAsHtml` with `text/html`) ties under step 3's keys for a `GET` without `Accept`,
because the two combined types are equal under ≥ though not identical, as the text notes, and 3.7.2 answers that
case with "implementations SHOULD report a warning and select one of these methods in an implementation dependent
manner".

The refined rule (`Model.problems`, `Model.warnings`, `Ambiguity`):

* **Error**: a request with one concrete `Content-Type` and one concrete type in `Accept` reaches both methods and step
  3's keys are equal. No client can choose either. The check tries one representative of each class of types the two
  methods treat alike, so it is exact for the rule.
* **Warning**, once at deployment: only a request with a wildcard leaves them equal (no `Content-Type`, an `Accept` of
  `*/*` or `n/*`, or of two types with equal `q`). The order of declaration decides (D4), and RESTEasy's per-request
  warning is not needed.

On the corpus: one error (`edge-ambiguous`: `GET amb/x`, `Amb.first` and `Amb.second`, both `application/json`); three
warnings (3.5's example, `edge-step3-accept`, and the application's `POST core/media`: `MediaController.upload` and
`MediaController.store` tie for a `POST` without `Content-Type`). The old wording flagged three pairs of
`edge-step3-consumes` that step 3 orders, and nothing in the application.

### 6.2 Shadowed templates

Section 6 promises that the runtime "reports at deployment the templates that shadow one another". Made precise
(`Model.shadows`): within one set of classes that step 2 sees together, a template A whose paths all match a template B
that step 2 orders after A (decided segment by segment: a literal within the same literal or a variable, a variable
within a variable) takes those paths; B's HTTP methods that A's template lacks answer 405 there. The report names them:
`shadowed PUT courses/{id} at courses/mine: 405 where CoursesController.update would answer`.

On the corpus it gives 13 lines, the 12 templates of 5 and `edge-r4-literal-shadows`, and all 51 differences of R4's
first row lie at their paths (`compare.mjs` counts them). It leaves out a class template that shadows another class's
methods (step 1, `edge-deeper-class`), where RESTEasy answers as the text does, and templates with patterns or several
parts in a segment, which it does not decide.

## 7. B-RS3

B-RS3 (15.2): the time of a match with 500 resource methods at most 1.5 times that with 5. Measured with the
application's `AdventureCanonController` (5 methods, the 10 requests it answers with 200) alone and among all 486
methods; every case warmed up first, then 9 rounds of every case in turn; the ratio is the median of the rounds' ratios.
Three runs per platform (`B-RS3-bench-jvm.txt`, `B-RS3-bench-node.txt`):

| Platform | Tree, 5 methods | Tree, 486 | Tree's ratio, per run | Reference's ratio | One request per method among 486: tree, reference |
|---|---|---|---|---|---|
| HotSpot | 706 to 723 ns | 742 to 759 ns | 1.05, 1.05, 1.05 (single rounds 1.03 to 1.06) | 4.21 to 4.62 | 1109 to 1134 ns; 4862 to 5249 ns |
| Node.js, fully optimized | 2669 to 3451 ns | 2800 to 3210 ns | 1.04, 1.05, 1.02 (single rounds 0.62 to 1.72) | 2.24 to 2.26 | 4192 to 5214 ns; 10878 to 13801 ns |

Met on both platforms: 1.05 on HotSpot, 1.02 to 1.05 on Node.js. Single rounds of 300 ms scatter on Node.js, and the
five methods alone vary as much from run to run (2669 to 3451 ns), so the medians are the figure.

The tree's time does not grow with the number of methods; the reference's, which tries every template's expression,
grows 2.2 times on Node.js and 4.2 to 4.6 times on HotSpot. A match of the tree costs about 0.7 µs on HotSpot and
3 µs on Node.js whatever the number of methods. The prototype normalizes the path and parses `Accept` anew for every
request; how much of that time this is was not measured.

## 8. What changes in the architecture

For draft 0.4, in addition to MATERIAL.md's C14 to C30:

| # | Where | Change |
|---|---|---|
| C31 | 6, 18.3 | C14's four points measured: 65 differences on the corpus, by reason as in 4, none in the application's own requests. RESTEasy also skips RFC 3986's normalization (R5) and takes the server's order in 3.8 (D9); both join the recorded differences |
| C32 | 6, 9.4 | "Ambiguity is a deployment problem" replaced by 6.1's rule: an error where no exact request separates two methods; a warning at deployment where only a wildcard leaves them tied, the order of declaration deciding |
| C33 | 6 | The report of shadowed templates defined as in 6.2, with the application's 12 templates as its example; shadowing across class templates (step 1) is RS1's to add |
| C34 | 6 | D1 to D9 as the readings where the text is silent; D1 is the question of RESTEASY-1763 |
| C35 | 15.2 | B-RS3 with 7's figures |
| C36 | 18.1 | Experiment 6 also sends `/n/./x`, `/p/a%2Fb` and lowercase escapes through the container: the mock dispatcher has none in front, and a container may normalize or refuse them first |

## 9. Limits

* RESTEasy ran without a container. Undertow, or scala-ee-servlet, may normalize dot segments or refuse an encoded `/`
  before RESTEasy sees the path (C36).
* RESTEasy's choice among ties follows the order in which it collects the methods; all four went to the later declared
  method here, which is not a rule to copy.
* The application's requests are made from its templates, not recorded traffic.
* Templates with patterns appear in two scenarios only (3.4's example, `edge-regex`); the application has none (E-RS1,
  F8).
