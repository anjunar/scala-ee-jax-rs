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

## 3. State of the questions

Decided: Q-RS1 to Q-RS6, Q-RS12, Q-RS17. Open: Q-RS7 to Q-RS11, Q-RS13 to Q-RS16, Q-RS18. The client's first
phase needs none of the open ones. Its second phase needs Q-RS13, Q-RS15 and Q-RS18; the server's first phase needs
Q-RS7 to Q-RS9 and Q-RS13 to Q-RS15 (18.2).
