# E-RS4 — The owner's decisions for Scala EE JAX-RS

Begun with draft 0.1 of the architecture, in the night from 2026-12-06 to 2026-12-07. The owner's messages are quoted
in his words, with the server's time stamps (UTC). What a message decides is this project's reading of it and is
marked as such.

## 1. Where the implementation begins (2026-12-06, 19:12:14Z, this project's thread)

> Bitte in der implementierung mit JaxRS Client anfangen, den brauchen wir zuerst

He wrote it while the architecture was being written, two and a half minutes after he had named a "jax-rs-client"
among the members of Scala EE that the browser side of scalajs-ui 2.0 uses (19:09:45Z, E-RS3, part 1). The
architecture's question on the order, Q-RS4, had not been put to him yet; its options and its recommendation were
written without knowledge of this message and are kept in 17.3.4 as the record of what was weighed.

Decided by it:

* The implementation begins with the JAX-RS client. The reason is his: it is needed first.

| Question | Recommendation of draft 0.1 | Decided |
|---|---|---|
| Q-RS4 Is the client built ahead of the server? | (a) the client first: the part of RS0 the client needs, the client's two phases, then the server's | the client first |

Not said by it, and read by this project:

* **RS0.** The client's part of the survey and of the proof of concept (experiments 1, 2 and 8 of 18.1) comes before
  the client's first phase. It is the client's own proof of concept and so part of beginning with the client.
* **What follows the client's first phase.** The roadmap lets the client's second phase (interfaces) follow the first
  directly, and the server's phases follow both (18.2). The message fixes the beginning; the rest of the order stays
  his.
* **The architecture.** The message speaks of the implementation. The architecture describes both sides, as the
  request asked.
* **Publication.** Nothing is said about it. What the family's joint publication contains of this project is
  Q-RS11.

## 2. The recommendations of draft 0.1 (2026-12-07, 00:08:20Z, project chat)

Draft 0.1 was delivered to him at 00:07:36Z with the three open questions that shape the design, their
recommendations, and the four smaller questions the client's first phase needs. The coordinator put them to him at
00:07:42Z (its words, without a closing remark on the session's settings):

> Die Architektur für scala-ee-jax-rs steht als Entwurf 0.1, mit „Client zuerst“ als festgehaltener Entscheidung.
> Damit der Client starten kann, braucht es ein Ja zu den Empfehlungen:
>
> 1. Die REST-Schicht läuft auf dem Servlet-Container, mit einer Naht für einen späteren HTTP-Core.
> 2. Wo nichts blockieren darf, gibt es Future-Varianten der Provider.
> 3. Der Kleber zwischen JSON-Mapper und HTTP wird ein Modul in jax-rs.
>
> Dazu kommen vier Kleinigkeiten: Jakarta REST 4.0 als Vorbild, Accessoren wie bei Servlet, die Namen, und der
> synchrone Aufruf bleibt auf der JVM. Passt das so?

The owner answered:

> Passt alles so

| Question | Recommendation of draft 0.1 | Decided |
|---|---|---|
| Q-RS1 What the REST layer stands on | (a) the servlet container in 1.0, behind an internal seam; the HTTP core as a possible second floor | as recommended |
| Q-RS2 How a provider waits where nothing can block | (a) counterparts that return a `Future` for six extension points, on every platform; direct style beside them where Servlet has it | as recommended |
| Q-RS3 The glue between the JSON mapper and HTTP | (a) a module of this project, `scala-ee-jax-rs-json-mapper` | as recommended |
| Q-RS5 The version that is the model | Jakarta REST 4.0; 5.0 reviewed before the API is frozen | as recommended |
| Q-RS6 Accessor style | as decided for Servlet (its Q-S8) | as recommended |
| Q-RS12 Names | project `scala-ee-jax-rs`, packages `com.anjunar.scalaee.rs` and below, the artifacts of 4.1, `@RestClient` on a client's trait | as recommended |
| Q-RS17 The synchronous invoker of the client | kept where the platform can block; refused where it cannot | as recommended |

Read by this project:

* **The summary is shorter than the recommendations.** His yes is taken for each recommendation as the architecture
  writes it (17.3), which he had in front of him as a document.
* **Q-RS1.** The summary names the seam and a later HTTP core. That a second floor is built only if a measurement
  shows a cost worth it is the architecture's and not asked.
* **Q-RS2.** The summary speaks of variants of the providers that return a `Future`. That they are six extension
  points, and which, is the architecture's (8.2). Direct style on WebAssembly beside them is Servlet's decision
  (its Q-S1) and not this one's.
* **Q-RS3.** The summary names the module. What it contains (views, prepared changes, problems, the SPIs for
  loading and preparing) is the architecture's proposal (12.4).
* **Q-RS12.** The summary says "die Namen" and does not list them. They are taken as the architecture proposes
  them. Nothing is published, so a name can still change at no cost to anyone else.
* **The start.** The coordinator introduced the list as what the client needs to start, and passed his answer on to
  this project as: the client can start. With section 1 this is read as his word to begin the client's part of
  RS0.

The decision records these answers accept: ADR-RS01 (Q-RS1), ADR-RS05 (Q-RS2), ADR-RS07 (Q-RS5, Q-RS6),
ADR-RS09 (Q-RS3), ADR-RS12 (Q-RS17). Recorded in draft 0.2.

## 3. The server's six questions (2026-12-07, 05:51:23Z, project chat)

The coordinator asked him at 05:50:57Z, together with a question for another project (its words):

> scala-ee-ui und jax-rs laufen wieder. Zwei Dinge warten noch auf dich:
> - **scala-ee-servlet:** S4 ist fertig, mit Async, Listenern, Upgrade und Direct Style auf Wasm, alles grün. Darf ich
>   lokal committen? Danach lasse ich auch UI1 von scala-ee-ui committen, falls du das willst.
> - **scala-ee-jax-rs:** Gelten die sechs Server-Empfehlungen (Q-RS7, 8, 9, 13, 14, 15) wie vorgeschlagen?

His answer, in reply to that message:

> jupp, alles okay

Read by this project as: the six recommendations stand, as they were put to him in this project's thread on
2026-12-07 after the server's part of RS0 began:

* Q-RS7: `@Context` only on a resource method's parameters; everywhere else the context types are injected by CDI.
* Q-RS8: a resource class without a scope is a dependent instance per request.
* Q-RS9: sub-resource locators, server-sent events and multipart come after 1.0.
* Q-RS13: a parameter annotation may omit the name; it is then the parameter's.
* Q-RS14: a parameter is required unless it is an `Option`, a collection or has `@DefaultValue`; a missing one is 400
  with its name.
* Q-RS15: `None` as a result is 204; a missing resource is `NotFoundException`.

Recorded in draft 0.4 (17.3.5).

## 4. State of the questions

Decided: Q-RS1 to Q-RS9, Q-RS12 to Q-RS15, Q-RS17. Open: Q-RS10, Q-RS11, Q-RS16, Q-RS18. The server's first phase
(RS1) needs none of the open ones (18.2). Recorded in draft 0.4. Since 2026-12-08 all are decided (section 6).

## 5. The order of the work after the client's first part (2026-12-07)

Four messages that decide no question of 17.3 and set what is done, in which order, and how. Times are given where
this project has them.

> Mach mal bitte nur scala-ee-ui vorantreiben und das wir für scala-ee-ui den jaxrs proxy client haben

Read by this project as: the client's proxies come first, as far as Scala EE UI needs them, and the server waits.
CL1 and CL2 were built in that scope and published to the local repository (`60fc8d1`); what they leave out is listed
in the architecture's 18.2. Recorded in draft 0.3's change log and in draft 0.4.

> alles außer das orm

Passed on by the coordinator as the word to go on with everything but the ORM. Read by this project as: the server's
part of RS0 on the floor he had decided (Q-RS1), then the server's phases; the ORM's own work aside, and the entity
loader behind its SPI until the ORM is there (12.4).

> ja und frag nicht mehr nach!

08:14Z, in answer to a question for a local commit. Read by this project as: local commits and `publishLocal`
without asking first. Nothing is pushed, and nothing goes to Maven Central before the family is
at 1.0, as he decided on 2026-12-05 ("Alles ja, wir publishen erst wenn alles auf 1.0 steht", 19:09:00Z, project
chat).

> dann mal weiter

10:57Z, after a pause of the session, passed on by the coordinator with its list: experiment 6 committed, the report
of RS0's second part, draft 0.4, then RS1. Read by this project as that order.

## 6. The seven points for 1.0 (2026-12-08, 05:45:33Z, project chat)

This project's thread put seven points to him at 04:46:41Z, each with a recommendation, saying that the work goes on
with the recommendations until he answers:

1. Q-RS10: security only as the seam `SecurityContext`, from Servlet's authentication or a filter of the application;
   no `@RolesAllowed`, `@PermitAll` or `@DenyAll`.
2. Q-RS11: the project is one member, client and server together, and appears with the family as 1.0.
3. Q-RS16: the call of a resource method outside HTTP and typed links are built and ship with 1.0, marked
   experimental and outside the API freeze until the pilot carries them.
4. Q-RS18: every `@RestClient` trait is a bean, its target in the annotation (`@RestClient("/service")`), which a
   bean can replace.
5. The pilot of RS7: the application's blog feature moved onto the new server as a copy under `pilot/`, with a patch as
   its result; the application itself stays untouched.
6. The budgets B-RS1 to B-RS9 and the decision records ADR-RS02, -03, -04, -06 and -13 as they stand; B-RS7 profiled in
   RS6, and if it stays short, the reached figure put to him with its reason.
7. No changes in the sibling repositories: XR-RS2, XR-RS3 and RR-RS1 to RR-RS3 stay recorded for after 1.0, and what
   1.0 needs of them is solved here (the problems read back in this project's mapper module).

The coordinator asked him at 05:44:39Z, after listing the ORM's points, whether "alle wie empfohlen, in allen fünf
Threads" was enough or whether he wanted to see the other lists, this project's seven points among them. His answer,
in reply to that message:

> alles wie empfohlen

Passed on to this project's thread by the coordinator as his answer to its whole list. Read by this project as: the
seven points stand as recommended. Recorded in draft 0.10 (15.2, 16, 17.3.5).

## 7. The budgets for 1.0, and the parser review's fixes (2026-12-08, 08:27Z, passed on by the coordinator)

RS6 put three points on the budgets to him, each with a recommendation (`docs/rs6/report.md` 8): B-RS7's reached
figure for 1.0 with 0.8 as an aim after 1.0; B-RS6's fixed share as it is; RS6's figures of B-RS5 and B-RS9 as the new
lines. The coordinator put them to him with the other threads' lists. His answer, cited by the coordinator in this
project's thread at 08:27:41Z:

> Alles wie empfohlen, aber die Budgets dürfen ruhig höher sein, es ist schon klein genug

The coordinator's note with it: RS6's reached figures are the 1.0 lines, with some headroom; the aim of 0.8 for B-RS7
moves to after 1.0. Read by this project as: B-RS5, B-RS6's fixed share, B-RS7 and B-RS9 get lines for 1.0 at RS6's
reached figures plus a quarter, rounded outwards (15.2), and B-RS7's 0.8 stays an aim after 1.0. Recorded in draft 0.12.

In the same note the coordinator passed on that the owner has released the fixes of Servlet's parser review
(`scala-ee-servlet`, `bc1c8b6`, its `docs/parser-review/report.md`), and that this project may now act on its note in
section 6 of RS6's report, the review's F-4. Done in RS7 (`docs/rs7/report.md` 4, C131, DR-39).

## 8. The mapper's polymorphic position, in its 1.0 (2026-12-08, 09:32Z, passed on by the coordinator)

RS7's F-RS7-1, put to him by the coordinator: the application's service root writes its modules as `Seq[DTO]`, the
mapper checks every subtype of `DTO` before it writes, and `Table[C]` among them has a type parameter that the position
does not fix, so every write there fails. He asked first whether the type information of a JAX-RS method such as
`Table[User]` could be passed to the mapper; this project answered that the glue already passes a method's declared
result, that such methods run in the pilot, and that the service root's signature names no `Table`, so the fix is the
mapper's: a generic subtype whose parameters the position does not fix is no candidate there. Asked whether in the
mapper's 1.0 or its 1.1, with 1.0 recommended, his answer:

> Mach es in 1.0

Passed on by the coordinator with the note that the mapper's thread builds it in `candidateBindings` and tells this
project when it has published. Read by this project as: an exception to section 6, point 7, for this one change in the
JSON mapper before 1.0; this project then removes the pilot's narrowing and runs `pilotCheck` again.

Done on 2026-12-08: the mapper published its fix (`58d157e`, its draft 0.19); the pilot writes `Seq[DTO]` as the
application does, without the narrowing, and `pilotCheck` passes on four hosts (`docs/rs7/report.md` 2.4, F-RS7-1,
C141).
