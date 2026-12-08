# Scala EE JAX-RS — Architecture Document

| | |
|---|---|
| Status | Draft 0.18: the first architecture, written on 2026-12-06 at the owner's request, with his decisions of 2026-12-06 and 2026-12-07 on fourteen of its eighteen questions (E-RS4), revised by both parts of RS0. The client's part read the specification's chapters on the client, the Fetch standard and MicroProfile Rest Client (E-RS5, part 1) and ran experiments 1, 2 and 8 on HotSpot, in a native image, on Node.js with both backends and in a headless browser (E-RS6). The server's part read the rest of the specification and RESTEasy where this document relies on it, sorted the application's resource classes by what each needs (E-RS5, part 2; E-RS7), and ran experiments 3 to 7 on the same targets, experiment 6 on Scala EE Servlet's container beside RESTEasy on Undertow (E-RS8). Between the two parts, at the owner's word, CL1 and CL2 built the client's calls and its proxies as far as Scala EE UI needs them, published to the local repository and nowhere else (E-RS9; 18.2). RS1 has since built the server's runtime on an in-memory floor: the model with its checks and report, matching, parameters, the call and its results, the seam; one conformance program passes on four hosts, experiment 5's corpus among it, and B-RS3 and B-RS5 are measured (E-RS10). RS2 has since built the providers on that runtime: readers and writers chosen by one rule on both sides, filters and interceptors with name binding and dynamic features, exception mappers, 3.8 with the writers, variants, preconditions, `Response`, `UriBuilder` and `Feature`; seven more scenarios pass on four hosts, and RESTEasy answers the same requests alike but for twelve differences this project keeps, each with its reason (E-RS11). RS3 has since built asynchronous processing on that runtime: the counterparts that wait for six extension points, `Future` results and `AsyncResponse` with timeouts, parameter binders, responses streamed past a threshold and `InputStream` entities read as the client sends; seven more scenarios pass on four hosts, two requests interleave in all 252 orders of their stages that wait, and B-RS4 is met on the real runtime (E-RS12). RS4 has since put the runtime on its floor: the adapter to Scala EE Servlet with `SeBootstrap`, the CDI module and the test kit; programs through the servlet pass on Servlet's JVM and Node.js engines, the CDI program on four hosts with a native image without metadata, a wrong resource method fails `cdiValidate`, B-RS1 and B-RS2 are met on the product and B-RS7 is missed as in RS0; XR-RS1 had four points more (E-RS13), which Servlet has since built: with them the CDI module adds its servlet to the server Servlet starts, the adapter uses the request's scheduler, the security context has the principal and roles, `ConnectionCallback` is built, a late failure cuts the response, and `HEAD` names the `GET`'s length (E-RS14). RS5 has since built the server's half of the mapper's glue, Validation's module with stage 6 as an SPI of the API, the client's CDI module, and the two experimental additions as prototypes outside the API freeze; the application's blog feature passes as a test on four hosts with problems in the mapper's form and a document of 10 MB, and the CDI program calls a service through a trait that is a bean (E-RS15). RS6 has since compared the rest of the server and the client's proxies with RESTEasy, every difference kept with its reason (DR-1 to DR-38 of `docs/differences-from-resteasy.md`), hardened the runtime against 4000 seeded malformed requests on four hosts, measured every budget again with B-RS7 profiled, written the guide, and used CDI's `Contexts.capturing` and Servlet's S7; the reached figures of four budgets went to the owner, who took them with headroom as the lines for 1.0 (E-RS16). RS7 has since moved the application's blog REST module onto the server as a pilot that runs on four hosts, decided the experimental additions by it, canonicalized the request path as Servlet 6.1 does after Servlet's parser review, frozen the API under `apiCheck` and added the build's parts for the publication; 1.0 is prepared and waits for the family's publication by the owner (E-RS17). Draft 0.13 uses Servlet's parser fixes, keeps a request's path below its base URI, and runs the pilot without a narrowing since the mapper's 1.0 (C139 to C141). Draft 0.14 begins 1.1 on `master` (1.1.0-SNAPSHOT; `1.0.x` holds 1.0): the stack's package A-RS1 to A-RS7 of 2026-12-08, approved by the owner, is built and checked on every host, with the stages the ORM's unit of work asks for (12.7), and the requests this project received are recorded in 17.4 (E-RS18; C142 to C152). Draft 0.15 makes a request's properties the servlet request's attributes behind the REST servlet, which the ORM's `scala-ee-orm-rs` found missing (F-ORS-1; C153). Draft 0.16 moves `master` to the JSON mapper's 1.1, whose reader of its own problems and refusal of a view of another class meet XR-RS3's open points (C154). Draft 0.17 begins the owner's one API for the server and the client, his decision of 2026-12-08 (the stack plan's A-RS8 to A-RS12, `docs/one-api/report.md`): a class takes `@Path` from the trait it implements (5.3; C155), and a client's call sends a bean parameter (11.3; C156). Draft 0.18 adds the deferred calls of such a trait, a `Future` on every platform for a trait written without one, and their bean with CDI (11.3, 11.7; C157). Beyond those decisions, his request (marked **[R]**) and what the sibling documents have already fixed (marked **[D]** with the citation), everything this document adds is a proposal **[P]** until the owner accepts it. The project has two sides: the server's runtime, and a client, which the owner asked for on the same day for the browser side of scalajs-ui 2.0 (E-RS3, part 1). That browser side is now Scala EE UI's browser module, by his decision in that project (UI Q-UI1); what it needs of the client is answered point by point in 12.9. Four decisions shape the design, and the owner has made them **[D]** (17.3): the implementation begins with the client, which is needed first (Q-RS4); the REST layer stands on the servlet container, behind a seam that leaves the HTTP core open (Q-RS1); a provider that has to wait returns a `Future` (Q-RS2); and the glue between the JSON mapper and HTTP is a module of this project (Q-RS3). Ten smaller questions are decided with them: Jakarta REST 4.0 is the model (Q-RS5), accessors follow Servlet's style (Q-RS6), `@Context` stays on parameters (Q-RS7), a resource class without a scope is a dependent instance per request (Q-RS8), locators, server-sent events and multipart come after 1.0 (Q-RS9), the names stand (Q-RS12), an annotation may omit the name (Q-RS13), a parameter is required unless it is optional (Q-RS14), `None` as a result is 204 (Q-RS15), and the client keeps the synchronous invoker where the platform can block (Q-RS17). The last four, Q-RS10, Q-RS11, Q-RS16 and Q-RS18, were decided on 2026-12-08 as recommended; none is open (17.3.5). RS0's results are marked **[V]** where they replace an assumption. The specification was read in full for both sides but its chapter 9, on server-sent events (E-RS5), so no statement of this draft rests on the author's knowledge of it any more: each former **(k)** is a reading, with its number in the survey, or has been corrected (A-RS10). The document rests further on a survey of the application's use of JAX-RS and RESTEasy (E-RS1, E-RS7) and of its client side (E-RS3), on readings of RESTEasy's sources, of the Jakarta REST API's sources and of the application's REST glue (E-RS2), on the siblings' documents and sources, and on public pages read on the day (E-RS2, part 3). |
| Project | Scala EE JAX-RS, a member of the Scala EE family; directory and build name `scala-ee-jax-rs`, organisation `com.anjunar`; root package `com.anjunar.scalaee.rs`, artifacts `scala-ee-jax-rs-*` (the names are decided, Q-RS12) |
| Date | 2026-12-08 |
| Responds to | The owner's request of 2026-12-06, passed on by the project's coordinator and given here in substance, not in his words (cited as "request"): an architecture for a new `scala-ee-jax-rs`, after the pattern of Scala EE CDI (modelled on Weld) and Scala EE Servlet (modelled on Undertow); the natural model is RESTEasy, because the application uses almost nothing but JAX-RS; a rebuilt Jakarta REST API with Scala types and the familiar names, as was decided for the Servlet API; integration with Servlet, CDI, the JSON mapper, Validation and the Property Policy. And his word of the same day, in the planning of scalajs-ui 2.0, that its browser side uses a "jax-rs-client" of Scala EE (E-RS3, part 1), passed on as: a JAX-RS client fit for Scala.js and for browsers, after the Jakarta REST client API. And his message in this project's thread, while the draft was written, that the implementation begins with the client (E-RS4, section 1). And his words of 2026-12-07 on the order of the work: the proxy client for Scala EE UI first, then everything but the ORM (E-RS4, section 5) |
| Builds on | Scala EE Servlet, draft 0.5 and, for the state of its container, 0.6 ("Servlet", cited by section; above all 4, 7, 10, 11 and 12), with the sources of `scala-ee-http` and `scala-ee-servlet-api`; for experiment 6 its container as built at `8e78ea4` (phase S5, its draft 0.10), checked again at `d6a8c25` (S6, draft 0.11), and for RS6 its S7 (`637cd32`, draft 0.13) with its CDI integration on CDI's answers (`a7d354b`, draft 0.14); Scala EE CDI, draft 0.37 ("CDI"; 7, 9, 10.6, 11, 12) and, for its answer to XR-RS2, draft 0.40 at `ff713f4`, and the sources of its API; Scala EE Reflection 1.0 ("Refl.") and its guides; Scala EE JSON Mapper, draft 0.11 and, for its bridge to the Policy, 0.12 ("JM"; 7, 9.7, 14, 15, 16); the Property Policy, draft 0.7 ("Policy"; 10, 11); Scala EE Validation, draft 0.15 ("Val."; 3.4, 7.3); the ORM draft 0.2 ("ORM"); the architecture of scalajs-ui 2.0, draft 0.3 of 2026-12-06 ("scalajs-ui"; 9, 10, 18.4), with its material; the architecture of Scala EE UI, draft 0.6 of 2026-12-07 ("UI"; 5.1, 11.4, 21.4, 22), which builds scalajs-ui 2.0 as its browser module. These are the drafts read for 1.0. For 1.1 (draft 0.14) the siblings as they stood on 2026-12-08: Servlet draft 0.15, CDI 0.41, the mapper 0.21 and, since draft 0.16, its 0.26 at `74dd034` (XR-RS3), Property 0.25 and its Policy 0.8, Validation 0.19, the ORM 0.31 with the design of its unit of work (`docs/uow/design.md`, "UoW"), Scala EE UI 0.12, Reflection 1.0.1, and the stack's audit and plan of 2026-12-08 (`ANJUNAR-STACK-AUDIT.md`, `ANJUNAR-STACK-PLAN.md` in the projects' folder; F-AS11). The system it replaces, read on 2026-12-06: RESTEasy 7.0.5.Final with the Jakarta REST API 4.0.0, as `anjunar-stack` (`38b80ce8`, "the application") uses them on the JVM, and the application's own wrapper of `fetch` in the browser |
| Scope | The REST runtime (the resource model, matching, parameter binding, entity providers, filters and interceptors, exception mapping, content negotiation, asynchronous processing), the client (its API, proxies over annotated traits, engines, what a browser changes), the public API in Scala types, the execution model on every platform, deployment and its validation, the integration with Reflection, Servlet, CDI, the JSON layer and mapper, Validation, the Property Policy and the ORM, the modules, the decisions, risks and questions, the proof of concept and the roadmap |
| Not in scope | An implementation; the migration of the application; the application's business-process glue (`RestProcess`, its MCP binding) beyond what this layer has to offer it (2.2, 12.8); WebSocket (Servlet Q-S6); authentication and authorisation beyond a seam (Q-RS10); Scala EE UI and its browser module, scalajs-ui 2.0, the client's first user, which have architectures of their own; the ORM's work, at the owner's word (E-RS4, section 5), beyond the SPI through which the layer loads an entity (12.4) |

## How to read this document

Every non-trivial statement carries one of these markers, as in the sibling documents. Section 17 collects the risks, assumptions and questions.

| Marker | Meaning |
|---|---|
| **[R]** | Requirement: the owner's request, or a rule of the family. |
| **[D]** | Decided: a decision recorded in a sibling document, cited, or the owner's decision on a question of this document (Q-RS*n*), recorded in his words in E-RS4. This document decides nothing itself. |
| **[P]** | Proposal of this document. It becomes a decision when the owner accepts it; the larger ones have a decision record (ADR-RS*nn*, section 16), each *Proposed* until his answer to the question it names makes it *Accepted*. Later sections build on proposals as working assumptions. |
| **[V]** | Verified: this project's evidence (Appendix A) or a sibling's, cited by its id (`E-S…` Servlet, `E-C…` CDI, `E-J…` JSON mapper, `E-PP…` Policy, `E-V…` Validation, `E-U…` scalajs-ui). |
| **(src)** | Read in source code on 2026-12-06 (E-RS2, with its number K1 to K31 where it helps) or, in RS0's survey, on 2026-12-07 (E-RS5, R1 to R11); **(doc)** read in a sibling document or on a public page, the specification and the Fetch standard by RS0's survey (E-RS5, with its number: M for a statement this document had made, S for a requirement, W for a rule of the web platform, MP for MicroProfile Rest Client). A reading is not an experiment. |
| **(k)** | The author's knowledge of the Jakarta REST specification, not re-read. Drafts 0.1 to 0.3 marked it; RS0's survey replaced each by a reading or corrected it (A-RS10), and draft 0.4 has none left. |
| **[A]** | Assumption: designed for, not yet verified. Each names the phase that verifies it (17.2). |
| **[Q-RSn]** | Question for the owner, with options and a recommendation (17.3). |
| **[E]** | Experimental: may ship behind an explicit opt-in, may be removed. |
| **[U]** | Explicitly unsupported in 1.0. |

Identifiers carry the letters RS for this project, since R and RR are taken by risks and by requirements on Reflection in the siblings: ADR-RS*nn*, Q-RS*n*, A-RS*n*, R-RS*n* (risks), E-RS*n* (evidence), B-RS*n* (budgets), XR-RS*n* (requirements on the sibling projects), RR-RS*n* (requirements on Reflection). The phases are RS0 to RS7 for the server and CL1 and CL2 for the client. "Spec" is the Jakarta RESTful Web Services specification 4.0, cited by section as RS0's survey read it (E-RS5). F1 to F20 are the findings of the two surveys of the application (E-RS1, E-RS3), F-RS0-1 to F-RS0-11 those of RS0's first part (E-RS6), and C1 to C70 the changes RS0 brought to this document, each with its reason in the survey (C1 to C30, E-RS5) or in the report of its experiment (C31 to C70, E-RS8); C71 to C80 are RS1's, with F-RS1-1 to F-RS1-9 its findings (E-RS10); C81 to C93 are RS2's, with F-RS2-1 to F-RS2-10 (E-RS11). "UI" is Scala EE UI's architecture, and its ids carry UI (Q-UI*n*, XR-UI*n*).

**Names used throughout.** A *resource class* is a class whose methods answer requests; a *resource method* is such a method, with its HTTP method, path and media types. A *provider* is an object the application adds to the processing of a request: a filter, an interceptor, a body reader or writer, an exception mapper, a parameter converter. An *entity* is the body of a request or a response as an object. The *resource model* is the description of all resource classes, their methods and parameters, built once when the application is deployed. The *pipeline* is the fixed order of *stages* a request passes: filters, matching, binding of parameters, the call, the writing of the response. The *floor* is what the REST layer receives its requests from: the servlet container or the HTTP core. The *client* is the part of this project that sends requests, and an *engine* is what it sends them through: `fetch`, or the JDK's HTTP client. The *glue* is the code between this layer and another member of the family, such as the JSON mapper. "Jakarta REST" is the specification's short name; "JAX-RS" is its old one, which the request and this project's name use.

## Contents

1. [Executive summary](#1-executive-summary)
2. [Starting point](#2-starting-point)
3. [Goals, non-goals, and the assumptions of JAX-RS and of RESTEasy challenged](#3-goals-non-goals-and-the-assumptions-of-jax-rs-and-of-resteasy-challenged)
4. [Module architecture](#4-module-architecture)
5. [The resource model](#5-the-resource-model)
6. [Matching](#6-matching)
7. [The request pipeline](#7-the-request-pipeline)
8. [The execution model](#8-the-execution-model)
9. [Deployment](#9-deployment)
10. [Public API: Jakarta REST in Scala types](#10-public-api-jakarta-rest-in-scala-types)
11. [The client](#11-the-client)
12. [Integration](#12-integration)
13. [Platforms](#13-platforms)
14. [Security of the layer itself](#14-security-of-the-layer-itself)
15. [Performance and budgets](#15-performance-and-budgets)
16. [Decision records](#16-decision-records)
17. [Risks, assumptions and open questions](#17-risks-assumptions-and-open-questions)
18. [Roadmap and acceptance criteria](#18-roadmap-and-acceptance-criteria)

Appendices: [A — Evidence](#appendix-a--evidence), [B — Sources](#appendix-b--sources), [C — Change log](#appendix-c--change-log)

---

## 1. Executive summary

Scala EE JAX-RS is a REST layer for Scala 3 with the concepts, names and semantics of Jakarta REST 4.0, the JAX-RS of Jakarta EE 11, built the way RESTEasy is built **[R]**: a resource model made when the application is deployed, a dispatcher that matches a request to a resource method, injectors that bind the method's parameters, providers around the call, and an adapter to the server below. Beside the server's runtime it has a client for the JVM, Node.js and the browser, which the owner asked for on the day of his request for scalajs-ui 2.0 **[R]** (11), and which Scala EE UI now uses, since it builds scalajs-ui 2.0 as its browser module (UI Q-UI1). It differs from RESTEasy in what the family's rules and the other platforms require:

| RESTEasy | Scala EE JAX-RS |
|---|---|
| Builds its resource model by reflection: annotations, generic types, constructors, fields and setters are read through `java.lang.reflect`, and a resource method is called by `Method.invoke` **(src)** (K5, K7) | The model is built from Reflection's registry. Application code is called through Reflection's dispatchers or CDI's method invokers. No run-time reflection, no metadata file in a native image **[R]** (5, 12.1) |
| The model is internal. `ResourceInfo` gives a `java.lang.reflect.Method`, and whoever needs more reads the annotations again **(src)** (K3) | The model is a public, immutable value. The application's links, its MCP tools and its checks read what the runtime dispatches by **[P]** (5.4, 10.7) |
| A mistake in a resource class shows when the server starts, or with the first request that reaches it | The model is validated when it is built. With CDI the same problems fail the application's build through `cdiValidate`, on the line that declares the resource class **[P]** **[V]** (9.4, C54) |
| "The current request" is a stack in a thread-local **(src)** (K2) | The request is passed through the pipeline. What has to be injectable is a request-scoped bean of CDI **[P]** (8.4, 12.3) |
| Providers are synchronous. Waiting blocks a thread, or uses RESTEasy's own suspend and resume **(src)** (K12) | A stage may complete later, on every platform **[D]** (8.2, Q-RS2); a synchronous provider allocates nothing for it and costs it nothing measurable, on Node.js with JavaScript too **[V]** (B-RS4) |
| The Jakarta REST API is Java: `null`, `Class` with `Type` and an annotation array, `MultivaluedMap`, `CompletionStage`, `Locale`, `Date` | The same names in the same roles, in Scala types, as CDI and Servlet did with their APIs **[R]** (10) |
| Stands on a servlet container, or on one of several other servers behind its own SPI **(src)** (K18) | Stands on Scala EE Servlet in 1.0, behind an internal seam that leaves the HTTP core open as a second floor **[D]** (9.5, Q-RS1). RS0's prototype on it was at parity with RESTEasy on Undertow **[V]** (B-RS1) |
| Brings providers for Jackson, JSON-B, JAXB, XML sources, images, data sources **(src)** (K13) | `String`, bytes, streams and forms in the runtime; JSON through `scala-ee-json`; the JSON mapper in a module of its own, which is decided **[D]** (Q-RS3); the rest **[P]** (7.3, 12.4) |
| A client that requires the server's core, blocks a thread for a call and makes its proxies with `java.lang.reflect.Proxy` **(src)** (K29, K30) | A client beside the server, on a common module. A call returns a `Future`: through `fetch` in a browser and on Node.js, through the JDK's client on the JVM. Proxies over annotated traits come from Reflection **[P]** (11) |
| Sub-resource locators, server-sent events, multipart | After 1.0 **[D]** (Q-RS9); the application uses none of them in JAX-RS **[V]** (E-RS1, F2, F3, F7) |

**What the foundations already fix.** The request names the model, and the siblings fix the rest: no run-time reflection, no bytecode generation, only Scala annotations, the JVM, a native image without metadata files and Scala.js from one source, the smallest coherent foundation, MIT. Servlet has prepared the floor: one servlet under a prefix, the body as a stream or as a whole, asynchronous completion with a `Future`, an in-memory engine for tests, and the rule that every turn of a request runs on the request's own execution (Servlet 12.7, 7.1) **[D]**; RS0's prototype ran on it, on HotSpot and Node.js **[V]** (C62 to C64). CDI has built the piece RESTEasy never had: method invokers, so that a framework calls an application's method on a bean with interception and without reflection (CDI 10.6) **[D]** **[V]** (CDI, phase C5); RS0 called resource methods through them on four targets **[V]** (C52). The mapper takes and gives trees and has forms of every call that take a `Type` "for glue that learns its types at run time" (JM 15.1) **[D]**. Validation has no method validation, by the owner's decision, and says what a REST layer should do instead (Val. 3.4) **[D]**. Servlet recommends that the mapper's glue live in the REST layer (Servlet Q-S9), and will not freeze its API before a REST spike has run on it (Servlet R-S8).

**What this document proposes [P].**

1. **RESTEasy's structure, kept** (5 to 7): a resource model, a registry that matches, an invoker per resource method that holds its filters and injectors ready, a provider registry ordered by priority, a dispatcher, an adapter to the server. A RESTEasy user finds his way in the code, a JAX-RS user in the API.
2. **The model from the registry, built once** (5): everything RESTEasy asks `java.lang.reflect` at deployment is asked of Reflection at deployment, and everything it decides per request by type (which converter, which reader, which filters) is decided then. A request does no lookup by class.
3. **A public resource model** (5.4): the application re-derives the JAX-RS contract of its resource methods in three places today, because RESTEasy keeps its model to itself (2.2). Here the model is API.
4. **Deployment in a closed world, validated** (9): discovery through the registry, or an explicit list; no scanning, no `Application.getSingletons`. Every problem of the model is found at deployment and reported together: a path parameter that is not in the template, a parameter no converter can make, two methods no request can tell apart, a result type no writer can write; and the templates that shadow others are named (6).
5. **The Jakarta REST API in Scala types** (10): `@Path`, `@GET`, `@PathParam`, `Response`, `UriInfo`, `ContainerRequestFilter`, `MessageBodyWriter`, `ExceptionMapper` and the rest by their names; `Option` for `null`, Scala collections, Reflection's `Type` where Jakarta passes a class, a generic type and annotations, `Future` for `CompletionStage`.
6. **Stages that may wait** (8.2): each of the six extension points at which the application reaches its database today has a counterpart that returns a `Future`. On the JVM nobody needs them; on Node.js they are what makes a transaction filter or an entity loaded by its id possible without direct style (Q-RS2). RS0 ran them on four targets, two requests interleaved, each with its own beans **[V]** (C39, C42).
7. **Injection through CDI** (12.3): resource classes and providers are beans; the context types (`UriInfo`, `HttpHeaders`, `ResourceInfo`, `SecurityContext`) are request-scoped beans, injected with `@Inject`, which is the direction Jakarta REST 5.0 takes as well **(doc)** (K20, K25), and which 4.0 announces (E-RS5, S81). `@Context` remains on a resource method's parameters, so that the runtime also works without CDI **[D]** (Q-RS7).
8. **Three additions that Jakarta REST lacks and the application built around RESTEasy** (10.7): parameter binders, for a parameter that is more than one converted string (a loaded entity, a prepared change); the public model with invocation outside HTTP; and the validation of 4.
9. **The mapper's glue as a module** (12.4): body reader and writer over `JsonMapper`, the view of a resource method named by an annotation, prepared changes as parameters, problems as RFC 9457 problem details in the form the application's frontend reads (Q-RS3, C48). It is the successor of eight classes of the application; RS0 built its server half against the mapper as built in 109 lines **[V]** (C44).
10. **Conformance by logs, comparison with RESTEasy** (18.3): programs whose output is compared on HotSpot, in a native image and on Node.js, and the same requests sent to RESTEasy on Undertow, with every difference recorded.
11. **A client on every platform** (11): Jakarta REST's client API with a `Future` as the result of a call, proxies over annotated traits as in RESTEasy, and engines for `fetch` and for the JDK's client behind one seam. A proxy is planned and checked when it is created, like a resource method at deployment. In the browser it replaces a wrapper of `fetch` and 25 hand-written service classes (E-RS3, F14); on the JVM RESTEasy's proxies for nine outside APIs (F13). It shares the API, the providers and the JSON modules with the server and does not contain it. scalajs-ui 2.0, now Scala EE UI's browser module, has written down what it needs from it (scalajs-ui 9.2, XR-U5), and Scala EE UI asks for engines on Android and Scala Native as well (UI XR-UI3); 12.9 answers each point. CL1 and CL2 have built it as far as Scala EE UI needs it, and Scala EE UI's sample makes the proxy of its `@RestClient` trait with it and runs against an in-memory server, on the JVM and Node.js **[V]** (E-RS9; UI 22.4).

**What is missing in the family** (12, 17.4). The floor is built: the servlet container since 2026-12-06 (Servlet's phase S2), asynchronous processing (S4), its CDI module (S5) and HTTPS (S6) since, and this project's runtime needs none of them before its own phase RS4 (18.2). RS0 ran on it and found three things a REST layer needs of it: a wait inside a filter chain on the JVM that lets the request's own turns run, an encoded slash in a path, and an answer on Node.js to a client that has half-closed its connection (XR-RS1; C40, C61, C66). The entity behind a path parameter (`@PathParam("id") post: BlogPost`, the application's most frequent parameter **[V]**, E-RS1, F4) needs something that loads it; that is the ORM, which was two undecided drafts when this was written, so the layer offers the SPI and the application supplies the loader until then (XR-RS6). The ORM has since answered: the loader and the unit of work of a request in its module `scala-ee-orm-rs`, on stages this layer built in 1.1 (12.7). Two small values the API needs, `LanguageTag` and `UserPrincipal`, live in the Servlet API, which a REST API should not need (XR-RS1). The mapper's document kept the glue in the application (JM 16.5), which the decision on Q-RS3 changed, and its forms that take a `Type` accepted a view of any class (C45); its 1.1 has met both and reads its problems back, and `master` uses it since draft 0.16 (XR-RS3; C154). CDI's documentation and its build plugin had two small gaps for this layer, which CDI closed on 2026-12-08 (XR-RS2; C55, C58). And the family's conformance runs knew HotSpot, a native image and Node.js; the client has added a headless browser to them **[V]** (18.3, A-RS11).

**The four decisions that shape the design** (17.3). The owner has made all four **[D]** (E-RS4):

| | Question | Decided | Mainly affects |
|---|---|---|---|
| Q-RS1 | What does the REST layer stand on: the servlet container, the HTTP core, or both? | As recommended: the servlet container in 1.0, behind an internal seam as in RESTEasy; the core as a second floor only if RS0 measures a cost worth it | 4, 9.5, 12.2, 12.3; Servlet R-S8 |
| Q-RS2 | How does a provider wait where nothing can block? | As recommended: counterparts that return a `Future` for six extension points, on every platform; direct style on WebAssembly beside them | 7, 8, 10; the ORM; the size of RS3 |
| Q-RS3 | Is the glue between the JSON mapper and HTTP a module of this project? | As recommended, yes: `scala-ee-jax-rs-json-mapper`, with views, prepared changes and problems; entity loading behind an SPI | 4, 7.2, 12.4; JM 16.5; the ORM |
| Q-RS4 | The REST phase of scalajs-ui 2.0 cannot start without the client (scalajs-ui XR-U5). Is the client built ahead of the server? | In his own words: the implementation begins with the client, which is needed first. Proposed within that: the client's part of RS0, the client's two phases, then the server's. Scala EE UI, which builds scalajs-ui 2.0 as its browser module, uses the client from the local repository, as it uses the other members (UI 22.4). What the family's joint publication then contains of this project is Q-RS11 | 4, 11, 18.2; Scala EE UI; Q-RS11 |

**The largest risks** (17.1): the matching and negotiation rules are intricate, and a small deviation from the specification changes which method answers (R-RS1), which RS0 measured against RESTEasy with a reason for every difference; stages that may wait double a part of the provider API and must not slow the synchronous path (R-RS2), which happened in RS0 on JavaScript and was removed (C37, C38); the ORM is unfinished, so this project's mapper glue depends on another project's work (R-RS3); the mapper's glue ties the layer to questions the mapper and the ORM have not answered (R-RS5); and a publication of the client with the family fixes an API whose server half no application has used yet (R-RS12).

**Next step.** 1.1 has begun on `master` with the stack's package A-RS1 to A-RS7, built and checked (E-RS18; 18.2); `1.0.x` holds 1.0. The release of 1.0 with the family, by the owner (`docs/release.md`): Reflection 1.0.1 and the siblings at 1.0.0 first, then the checks again, the release commit, the tag and the upload. RS7 moved eleven of the fourteen files of the application's blog REST module onto the server with a patch of imports, annotation arguments, `null` checks and names, and one type the mapper asks for, and ran it with stand-ins on four hosts, the same log on each; the pilot carried the invoker and typed links unchanged, so both are API; RS7 canonicalized the request path as Servlet 6.1 does, the half of Servlet's parser review that falls to this layer; froze the API of both sides under `apiCheck`; and added the version file, the POM's metadata, signing, staging and the upload script (E-RS17). RS6 compared the server's remaining scenarios and the client's proxies with RESTEasy, 46 of 114 requests and 6 of 28 calls different, each kept with its reason and none unexplained; hardened the runtime with 4000 seeded malformed requests, which found one bug, a list of media types in one string; measured every budget again on the product, with B-RS7 profiled and without a hotspot, and put the reached figures of B-RS5, B-RS6's fixed share, B-RS7 and B-RS9 to the owner; and wrote the user's guide and the guide for a RESTEasy developer (E-RS16). RS5 built the server's half of the mapper's glue, Validation's module with stage 6 as an SPI of the API, the client's CDI module, and the two experimental additions as prototypes; the application's blog feature passes as a test on four hosts, with problems in the mapper's form and a document of 10 MB (E-RS15). RS4 built the servlet adapter with `SeBootstrap`, the CDI module and the test kit (E-RS13, E-RS14). RS3 built asynchronous processing: the six counterparts that wait, run in the plan's arrays and the one method of 8.2, `Future` results, `AsyncResponse` with timeouts on the floor's clock, parameter binders, streams in and out, and five problems more for the deployment; two requests interleave in all 252 orders of five stages that wait, and the programs give the same log on four hosts. RS2 built the providers: one selection of readers and writers for both sides in the common module, filters and interceptors with name binding and dynamic features, exception mappers, 3.8 with the writers, variants, preconditions, `Response`, `UriBuilder` and `Feature`; its seven scenarios pass on four hosts, and its comparison with RESTEasy leaves twelve differences, each kept with its reason (18.3). RS1 built, of the API, the server's types, and the runtime's model with its validation and report, matching, converted, bean and context parameters, the call and its results, the seam and its in-memory floor; its conformance program passes on HotSpot, in a native image and on Node.js with both backends, and B-RS3 is met. What the client still lacks, the browser's own entity types, is built when Scala EE UI's REST phase needs it (18.2). RS0's sixth experiment was the REST spike Servlet waited for (Servlet R-S8, A-S9) **[V]** (E-RS8).

---

## 2. Starting point

### 2.1 RESTEasy

RESTEasy 7.0.5.Final is what the application runs **[V]** (E-RS1; Servlet E-S1): `resteasy-core`, `resteasy-core-spi`, `resteasy-cdi`, `resteasy-undertow`, `resteasy-undertow-cdi`, and `resteasy-client` with the Jackson provider in four features. It implements Jakarta REST 4.0. What its sources show **(src)** (E-RS2):

* **A core that knows no server.** `SynchronousDispatcher` works on `HttpRequest` and `HttpResponse` of RESTEasy's own SPI; servlet containers, Undertow, the JDK's server and others are adapters (K1, K18). The embedded server the application starts is one Undertow servlet deployment with RESTEasy's dispatcher servlet and Weld's listener (K17).
* **A model, a registry, invokers.** The resource classes are read into `ResourceClass` and `ResourceMethod` values by reflection (K7). The registry is a tree of literal path segments with sorted expressions at its nodes (K8, K9), with a cache of matches that is on by default (E-RS5, R3). For each resource method an invoker holds what a request needs: the injectors of its parameters, the filters and interceptors bound to it, its `ResourceInfo` (K3).
* **One pass per request**: context objects into a thread-local, pre-matching filters, matching, post-matching filters, parameters, validation, the call by `Method.invoke`, the response filters, the writer interceptors and the body writer; an exception goes to the mapper of its nearest superclass (K1 to K5, K11).
* **Providers in one registry**, the application's before the built-in ones, then by priority (K10). The built-in ones reach from strings to images and XML sources (K13); one of them was a vulnerability this year (K27).
* **Additions of its own for waiting**: a filter may suspend its context, a context value may arrive as a `CompletionStage`, and so may any argument (K5, K12). Jakarta REST has `CompletionStage` results and `AsyncResponse`, nothing for providers **(doc)** (E-RS5, M14; Spec 8.2, 6.1, 4.2).
* **CDI as a module**: resources become `@RequestScoped`, providers `@ApplicationScoped`; the context types are produced as beans; the parameter annotations are made qualifiers (K15, K16). The newest releases move further in this direction and back: 7.0.6 reverted an "enhanced CDI integration", and 8.0.0.Alpha1 builds Jakarta REST 5.0's (K26).
* **A default that leaked**: until 7.0.6 an exception no mapper handled was answered with its message in the body (K26). This project's default is in 7.6.
* **A client in the same house**: Jakarta REST's client API, proxies over annotated interfaces as RESTEasy's own addition, and engines that block a thread for a call. The client's module requires the server's core (K28 to K30).

### 2.2 How the application uses it

The application's web layer is JAX-RS **[V]** (E-RS1; the F numbers are that file's):

| | Count | Finding |
|---|---|---|
| F1 | 123 resource classes, 504 resource methods | GET 245, POST 135, PUT 89, DELETE 31, HEAD 3, PATCH 1. No resource class declares a CDI scope |
| F2 | 0 sub-resource locators | |
| F3 | 422 results are an entity type, 68 `Unit`, 14 `Response` | No `CompletionStage`, no `AsyncResponse`, no server-sent events |
| F4 | 349 `@PathParam`, 82 entity bodies, 68 `@BeanParam`, 31 `@QueryParam`, 18 `@FormParam`, 18 `@HeaderParam`, 1 `@CookieParam`, 1 `@MatrixParam` | Most path parameters are typed as an entity (`post: BlogPost`) or as a prepared change of one (`change: PreparedChange[BlogPost]`, about 75) |
| F5 | `@Context` only on fields of providers | `UriInfo` 23, `ResourceInfo` 9, `Request` 3, `HttpHeaders` 3 |
| F6 | 0 `@Valid`, 0 constraints on resource method parameters | The mapper validates what it reads |
| F7 | `application/json` in 402 `@Produces` and 150 `@Consumes` | Besides it images, audio, PDF, markdown, calendar, MP4, form-urlencoded; no multipart |
| F8 | 360 path variables | None with a regular expression |
| F9 | 24 exception mappers, 7 filters, 7 body readers and writers, 1 writer interceptor, 2 parameter converter providers | One filter is `@PreMatching` |
| F10 | `@AdminOnly` 306, `@EntityGraph` 230, `@Public` 114, `@MembersOnly` 54, `@RateLimited` 45 | The application's own annotations on resource methods; no `@RolesAllowed` |
| F11 | RESTEasy's client proxies for nine outside APIs; its mock dispatcher in tests; its embedded server in `main` | |

The counts are those of `38b80ce8` and include the client traits that carry `@Path`. RS0 counted the server's side again at `7ea314cd` (2026-12-06) **[V]** (E-RS7; E-RS5, A1 to A15): 117 resource classes with 486 resource methods, beside 6 client traits; no resource method with `@HeaderParam`, `@CookieParam` or `@MatrixParam` any more, the 18 header parameters of F4 having been the traits'. By the last phase each class needs (18.2), 3 classes are served by RS1, 7 more by RS2, 2 more by RS3, and the other 105, with 460 of the 486 methods, need the mapper's glue (RS5): 374 methods write their result with a view, 102 take a `PreparedChange[T]`, 33 read an entity through the mapper (C30).

A resource method looks like this **(src)**:

```scala
@GET @Path("/{id}") @Produces(Array("application/json")) @Public @EntityGraph("BlogPost.full")
def read(@PathParam("id") post: BlogPost): BlogPost = BlogPostProcess.read(post)
```

What the glue around RESTEasy shows **(src)** (E-RS2, part 4) is more telling than the counts. Each row is something the application built because RESTEasy does not offer it, or bends because RESTEasy offers only something else:

| The application | Does | Asks of a REST layer |
|---|---|---|
| `EntityParamConverterProvider` | Turns the string of a path parameter into an entity by `entityManager.find` | A parameter converter that may load, and so may wait (8.2) |
| `PreparedChangeParamConverterProvider` | For `@PathParam("id") change: PreparedChange[T]`: loads the target by the id, then **reads the request body inside the parameter converter**, through an injected `HttpServletRequest`, and prepares the change | A parameter that is bound from several parts of the request: a binder (7.2, 10.7) |
| `MapperMessageBodyReader`, `MapperMessageBodyWriter`, `RestMethodSupport` | Read the name of the entity graph from the resource method's `@EntityGraph` through `ResourceInfo` and `java.lang.reflect`, on every request | The resource method's annotations as typed values, known at deployment (5) |
| `RestEndpoint`, `LinkBuilder`, `RestActions` | Each derives the JAX-RS contract of a resource method again: its HTTP method and path, the source of every parameter, its media types. `LinkBuilder` does so in a macro and by `Class.forName` at run time; `RestActions` binds parameters by reflection to call a resource method as an MCP tool | The model as a public value, and a way to call a resource method outside HTTP (5.4, 10.7) |
| `ResteasyComponentExtension` | A CDI extension that collects the `@Path` and `@Provider` classes and adds `@Inject` to their constructors, so that `Application.getClasses` can list them | Discovery in a closed world; constructors as injection points (9.1, 12.3) |
| `TransactionFilter` | Begins a transaction in a request filter, flushes in a response filter, and ends it in a writer interceptor, **after the body is written**, because the mapper reads lazy relations while it writes | A stage after the entity is written, which may wait (8.2) |
| `ProcessGateFilter` | Loads the entities of the path again by their ids, and replaces the response's entity by a hull with its declared type (`GenericEntity`) | Bound parameters visible to later stages; the declared type of an entity carried with it (7.5) |
| `ContentAnswers` | `ETag`, ranges, `HEAD`; notes that "RESTEasy drops Content-Length with every new entity" | A `Content-Length` the application sets is kept (7.3) |
| `SecurityInterceptor`, `EndpointPolicy`, `FeatureGateFilter`, `RateLimitFilter` | Read the method's policy annotation, which is meta-annotated with the roles, and decide | Meta-annotations of a resource method as values; a check at deployment that every method has a policy (5, 12.6) |
| `ServerApplication` | Disables RESTEasy's Jackson provider, its PATCH filter and one exception mapper | No built-in provider that has to be switched off (7.3) |
| `RequirementSearch` (a `@BeanParam`) | `val`s with `@QueryParam` and `@DefaultValue`, set by reflection | Bean parameters through the constructor (7.2) |

`RestProcess` and `RestPresentation` bind resource classes to business processes, build links from what a caller may do and wrap entities in hulls. They are the application's business engine and stay there (12.8); what they need from this layer is the model.

**The client side** was surveyed when the client became part of the project **[V]** (E-RS3). The JVM calls outside services through RESTEasy's client; the browser calls the application's own resources with no client library at all:

| | Finding |
|---|---|
| F13 | JVM: nine outside APIs through RESTEasy's proxies over annotated traits. The methods block and return an entity or `Response`. Bodies are JSON by Jackson, or forms from `@FormParam` parameters. Timeouts of 1 to 10 seconds. One client response filter |
| F14 | Browser: `HttpJson`, a wrapper of `fetch`, with 106 call sites in 42 files; 25 `Http…Service` classes; the path literal `"/service/` in 106 files, put together and encoded by hand |
| F15 | Every call of the browser: `credentials: "same-origin"`, an `Accept` that includes `application/problem+json`, `Accept-Language` from the page, an optional `AbortSignal`. A status outside 2xx becomes an exception that carries field errors (97 uses in 50 files) |
| F16 | Links that the server sends (`RestLink`) in 120 files |
| F17 | Uploads through `XMLHttpRequest` in three services, because `fetch` reports no progress of a request's body. No multipart |
| F18 | One WebSocket, one `sendBeacon`, no `EventSource` |
| F19 | The same bundle is rendered on the server in an embedded Node.js, where the global `fetch` is wrapped: `GET` and `HEAD` only, the own `/service/` only |
| F20 | scalajs-ui has a request value of its own for remote lists, which 16 files of the frontend import |

What a client of this project has to give the browser is in 11; the 25 classes are its measure.

### 2.3 What the sibling projects fix

| Fixed by | What |
|---|---|
| The family **[R]** | Scala 3.9.0 LTS with 3.10.1 as Next, sbt 2.1, JDK 25, Scala.js 1.23, Node.js 26; a `projectMatrix` for the JVM and Scala.js; native images with `--exact-reachability-metadata` and no metadata file; no run-time reflection, no bytecode generation, only Scala annotations; no `lazy val` in library code; conformance programs whose logs are compared on every target; MIT; nothing is published until every member is at 1.0 (Q-RS11) |
| Reflection 1.0 **[D]** | The registry and its queries (`annotatedWith`, `metaAnnotatedWith`, `memberAnnotatedWith`, `subtypesOf`); descriptors with `Method.invoke`, `Constructor.newInstance`, parameters with their names, types and annotations; annotations as typed instances, with their meta-annotations; `annotations` as the effective view, which inherits from base classes, traits and overridden members; `Type` and `TypeToken`; `ProxyFactory.newTargetless`, which its guide names for REST clients, and the directive `@proxied`, by which an annotation requests a proxy shape for the traits that carry it (K31) |
| Servlet **[D]** | The floor (12.2): `scala-ee-http` and the container, built and verified on every target since 2026-12-06 (Servlet, draft 0.6), with asynchronous processing (S4), its CDI module (S5) and HTTPS (S6) since; RS0's experiment 6 ran on S5 and was checked again on S6 **[V]** (E-RS8); three contracts for a servlet, of which B (the body buffered) is the default on Node.js with the JavaScript backend and C (asynchronous) works everywhere (Servlet 7.3, Q-S1); every turn of a request on its own execution (7.1); the accessor style of the API (Q-S8). Proposed there and open: UTF-8 as the default encoding (Q-S11), no declarative security (Q-S7), the mapper's glue in the REST layer (Q-S9) |
| CDI **[D]** | Beans, scopes, interceptors through Reflection's generated proxies; method invokers (10.6); `Unmanaged`; portable extensions with `addStereotype`, `addAnnotatedType`, `configureAnnotatedType`, `addBean`; `cdiValidate`, which runs the bootstrap at build time; the request and session contexts driven by the web module |
| The JSON mapper **[D]** | `write`, `read`, `prepareNew`, `prepare`, `merge`, `patch`, `schema`, each also with a `Type`; views as values in companions; `PreparedChange`; the JSON form of problems; a `@Singleton` bean; `JsonMapper.permitAll` for clients (JM 7.3, 9.7, 14.3, 15.1, 16.3) |
| Validation **[D]** | No method validation; "validate a request object rather than parameters" (Val. 3.4); the JSON form of a violation (Val. 7.3) |
| The Policy **[D]** | The caller is a value; a session per request; `prepare` before a mapper call that needs facts, asynchronous on Node.js; `describe` for links, which are the glue's (Policy 10, 11.5) |
| Scala EE UI **[D]** | The owner's UI framework for the browser, the server, JavaFX, Android and iOS, begun on 2026-12-07. Its browser module *is* scalajs-ui 2.0: what 2.0 decided about state, forms, validation, CDI and REST is built there, as its browser track, and scalajs-ui itself stays at 1.1 (UI Q-UI1, ADR-UI12). Its `scala-ee-ui-rest`, on the JVM and Scala.js, stands on this client and through it on the mapper, and adds what a user interface needs: calls owned by a component and cancelled with it, results delivered on the UI thread, form sessions (UI 5.1, 11.4). Its phase UI5, CDI and REST, needs the client (UI 22.1); 2.0's requests stand as they were (UI 21.4), and it asks for engines on Android and Scala Native (UI XR-UI3). Its sample's `@RestClient` trait runs on CL1 and CL2 from the local repository (UI 22.4) |
| scalajs-ui 2.0 **[R]** | Its browser side uses Reflection, CDI, Validation, Property and this project's client (E-RS3, part 1). Its architecture, draft 0.3 of 2026-12-06, fixes **[D]**, and Scala EE UI keeps: REST through this client, with the JSON mapper as its provider for JSON (its ADR-U08, Q-U15); resource interfaces for the browser written in the frontend for now (its Q-U16); an application assembled with CDI, in which REST clients are beans (its Q-U3); a module `scalajs-ui-rest` of its own for what a user interface adds to a client (its 9.3); no release before the family's (its Q-U14). It states nine needs (its 9.2, XR-U5), which 12.9 answers one by one. Its REST phase U5 waits for the client; its phases U1 to U4 do not (its R-U9). In Scala EE UI that phase is UI5 (UI 22.1) |

### 2.4 The request, challenged

* **Is JAX-RS the right model at all?** A REST layer for Scala could be routes as values, as in the libraries that describe an endpoint by a typed expression. The request names the model, the family adopts Jakarta's concepts so that a Java EE developer finds his way, and the application has 504 methods in this style. The model is kept. What the other style does better, the endpoint as a value that can be inspected, is taken into the design as the public resource model (5.4).
* **"The API with Scala types and the familiar names"** is taken as CDI and Servlet took it: names in the same roles, no compatibility with Jakarta's API, no TCK. A resource class of the application changes its imports, its `null` checks and a few names (A-RS6).
* **"RESTEasy as the model"** is taken for the structure of the runtime, not for RESTEasy's own API. The application uses three pieces of that API: the client proxy, the mock dispatcher and the embedded server (F11). Each has a successor here (11.3, the test kit, 9.5), under names of this project.
* **"A client after the Jakarta REST client API"** is taken with the one change a browser forces: the result of a call is a `Future`. Jakarta's blocking invoker stays for the platforms that can block (11.2, Q-RS17). Proxies over annotated traits are not Jakarta's but RESTEasy's, and they are what both sides of the application need (F13, F14), so they are part of the client from the start.
* **The name.** `scala-ee-jax-rs` is the request's. The specification has been called Jakarta REST for years, and the package cannot contain a hyphen; `com.anjunar.scalaee.rs` follows `jakarta.ws.rs` (Q-RS12).

---

## 3. Goals, non-goals, and the assumptions of JAX-RS and of RESTEasy challenged

### 3.1 Goals

| | Goal |
|---|---|
| G-RS1 | **A JAX-RS developer finds his way** **[R]**: Jakarta REST 4.0's names in the same roles, its matching and negotiation rules, its order of filters and interceptors |
| G-RS2 | **One source for every platform** **[R]**: the JVM, a native image without metadata, Node.js linked to JavaScript and to WebAssembly; the client also in a browser |
| G-RS3 | **No run-time reflection** **[R]**: the model from Reflection's registry, application code through dispatchers and invokers |
| G-RS4 | **Mistakes are found before the first request**, and with CDI before the application is packaged (9.4) |
| G-RS5 | **The resource model is a public value** (5.4): what the runtime knows about a resource method, application code can read |
| G-RS6 | **Every stage may wait, on every platform** (8.2), and the synchronous path does not pay for it |
| G-RS7 | **The application's resource classes move with small changes**, and its glue becomes smaller, not larger (A-RS6; 12.8) |
| G-RS8 | **Use the family, build only what is missing** **[R]**: HTTP is Servlet's, injection is CDI's, JSON is the mapper's, validation is Validation's. This project builds the REST runtime and thin modules where two members meet |
| G-RS9 | **Not slower than RESTEasy on the JVM** for the application's kind of request (15.2) |
| G-RS10 | **A call from the browser is declared, not put together** **[R]** (11.3): a trait with the annotations a resource class has, checked when its proxy is created; no path built by hand, and a client that does not bring the server into the bundle |

### 3.2 Non-goals

| | Non-goal |
|---|---|
| N-RS1 | Compatibility with Jakarta's API, its TCK, or resource classes annotated with `jakarta.ws.rs` |
| N-RS2 | XML, JAXB, JSON-B, Jackson, image and data-source providers |
| N-RS3 | EJB, managed beans, `@Context` on fields and setters, `ContextResolver` (10.4) |
| N-RS4 | Authentication mechanisms and declarative security (Q-RS10) |
| N-RS5 | A hypermedia engine, the binding of resource classes to business processes, MCP: the application's (12.8) |
| N-RS6 | WebSocket (Servlet Q-S6); HTTP itself (Servlet) |
| N-RS7 | An OpenAPI generator in 1.0. The public model is what one would be written on |
| N-RS8 | Sub-resource locators, server-sent events and multipart in 1.0; they come after it **[D]** (Q-RS9) |
| N-RS9 | A toolkit for HTTP in the browser: cookies, caches, retries, OAuth flows, generated clients (11.8) |

### 3.3 The assumptions, challenged

| JAX-RS or RESTEasy assumes | What is true of it | Here |
|---|---|---|
| The implementation finds classes by scanning, or the application lists them in `Application.getClasses` | Scanning needs a class path to read. The application lists its classes through a CDI extension (2.2) | Reflection's registry is the list (9.1) |
| Annotations, generic types and members are read at run time; `ResourceInfo` hands out a `java.lang.reflect.Method` | It makes every provider that looks at the method a user of reflection | Descriptors and typed annotations, resolved at deployment (5) |
| Request-bound objects are injected into singletons as proxies over a thread-local **(src)** (K2) | Sound where a request has a thread | Request-scoped beans of CDI, whose contexts the floor binds per turn (8.4) |
| A provider returns when it is done | True on the JVM since virtual threads. On Node.js a provider that loads from a database cannot return its result | Counterparts that return a `Future` (8.2, Q-RS2) |
| A resource class has a constructor without parameters and fields that are injected | Scala classes take their dependencies in the primary constructor; the application adds `@Inject` to constructors by an extension | The constructor is the injection point, as in CDI (CDI 6) (9.3, 12.3) |
| An absent parameter is `null`, or `0` for a primitive | A missing `limit` that silently becomes 0 is a known trap | `Option[T]` is absent as `None`, a collection as empty, `@DefaultValue` as given; any other parameter is required, and its absence is a 400 **[D]** (7.2, Q-RS14). A recorded difference |
| A type is a `Class`, a `Type` and an array of annotations, passed side by side | Three views of one thing, of which the second needs reflection to be useful | Reflection's `Type`, and the annotations as a sequence (10.1) |
| The value types of the API parse and print through the implementation, found by a service lookup **(src)** (K22) | It lets the API be implemented twice. It is also a lookup by class name at run time | The value types are complete classes of the API (10.1) |
| Parameters and results are validated by an interceptor of Bean Validation | The family has no method validation **[D]** (Val. 3.4), and the application uses none here (F6) | Object validation of an entity on request, by a small module (12.5) |
| `@RolesAllowed` and the container decide who may call | The application has its own annotations, 520 uses, and a filter (F10) | A seam: `SecurityContext`, set by the application's filter (12.6, Q-RS10) |
| An exception nobody maps becomes the container's error page | RESTEasy wrote the message into the body until last month (K26) | A 500 without an entity; the exception goes to the floor's error report (7.6) |
| A client call blocks until the response is there; the forms that do not are additions. A client is the server's core with an engine (K28, K30) | A browser cannot block, and a browser program should not contain a dispatcher | A `Future` first, blocking where the platform can; a common module below both sides (11.2, 11.4, 4.1) |

---

## 4. Module architecture

### 4.1 Modules

| Module | Platforms | Depends on | Content |
|---|---|---|---|
| `scala-ee-jax-rs-api` | JVM, Scala.js | `scala-ee-reflection-api`, `scala-ee-annotation` | The Jakarta REST API in Scala types (10, 11.2): the annotations with `@reflect`, `core`, `container`, `ext`, `client`, the exceptions, and the types of the resource model (5.1). Its value types (`MediaType`, `Response`, `UriBuilder`, `CacheControl`, `EntityTag`, `Cookie`, `NewCookie`, `Link`, `Variant`) are complete: they parse and print themselves. Nothing of HTTP's engines, so that it links in a browser |
| `scala-ee-jax-rs-common` | JVM, Scala.js | the API, `scala-ee-reflection-api` | What the server's runtime and the client both need, and nothing of either: the reading of annotated members into the model's terms (5.2, 5.3), parameter conversion to a string (7.2; the direction from a string is the runtime's, since only the server converts that way **[V]**, C77), the provider registry with its order and selection, the built-in entity providers (7.3), the mechanism for stages that wait (8.2), text to UTF-8 bytes through the platform's own encoder (7.3, C69). Not API |
| `scala-ee-jax-rs` | JVM, Scala.js | the common module | The server's runtime (5 to 9): the resource model and its validation, matching, the pipeline, the seam to the floor (9.5) and an in-memory floor. Its directory is `server/`, since sbt reads `runtime/compile` as the configuration `Runtime` (C77) |
| `scala-ee-jax-rs-client` | JVM, Scala.js (Node.js and browsers) | the common module | The client (11): `ClientBuilder`, targets and invocations, proxies over `@RestClient` traits, the seam to an engine, and the engines for `fetch` and for the JDK's client |
| `scala-ee-jax-rs-client-cdi` | JVM, Scala.js | the client, `scala-ee-cdi-api` | The `Client` bean from the `ClientCustomizer` beans, the client filters that are beans, every `@RestClient` trait a bean on its target, the answer in the contexts of the call, a trait's problems as CDI's (11.7). **[V]** (C115, E-RS15) |
| `scala-ee-jax-rs-servlet` | JVM, Scala.js | the runtime, `scala-ee-servlet-api`, `scala-ee-servlet`, `scala-ee-http` | The adapter to the floor (9.5, Q-RS1): `RestServlet`, its registration from an initializer, `SeBootstrap` |
| `scala-ee-jax-rs-cdi` | JVM, Scala.js | the runtime, the adapter, `scala-ee-cdi-api`, `scala-ee-servlet-cdi` | Resource classes and providers as beans, invocation through CDI's invokers, the context types as beans, deployment problems as CDI's, the REST servlet in the deployment that Servlet's CDI module starts (12.3) |
| `scala-ee-jax-rs-json` | JVM, Scala.js | the common module, `scala-ee-json` | `Json` and RFC 9457 problem documents as entities, read and written, for the server and for the client; `JsonSyntaxException` as a 400 problem document (12.4) |
| `scala-ee-jax-rs-json-mapper` | JVM, Scala.js | `scala-ee-jax-rs-json`, the client, `scala-ee-json-mapper` | Entities through the mapper, on both sides: the view of a method, problems written and read back. For the server: prepared changes as parameters, the SPI for loading an entity and for preparing a call (12.4, Q-RS3) |
| `scala-ee-jax-rs-validation` | JVM, Scala.js | `scala-ee-jax-rs-json`, `scala-ee-validation` | `@Valid` on an entity or a bean parameter through the API's SPI of stage 6, violations as a problem document in Validation's JSON form (12.5). Neither it nor the mapper's module depends on the runtime: both are written against the API's extension points **[V]** (C115, C116) |
| `scala-ee-jax-rs-testkit` | JVM, Scala.js | the runtime, the client | An application run without a server: requests as values, responses as values, no socket and no test framework. The successor of RESTEasy's mock dispatcher (F11). And the engine that joins a client to such an application in one process (11.4) |
| `scala-ee-jax-rs-time` | JVM, Scala.js | the API; on Scala.js `scala-java-time` | Since 1.1 (the stack's A-RS4): `JavaTimeParameters`, the `java.time` types as parameters, for the server and for a client's proxies, in ISO 8601 (7.2). Its own module, so that the runtime brings no `scala-java-time` to a Scala.js application |
| `…-tests`, `…-cdi-tests`, `…-client-tests`, `…-bench`, `spikes/resteasy-compare` | | | Conformance programs, suites, the client's run in a browser, benchmarks, the comparison with RESTEasy; not published |

**[P]** Notes:

* **Two products in one repository**: the server's runtime and the client, on one API. Unlike Servlet there is no product below them: HTTP is Servlet's on the server and the platform's on the client.
* **What is built** **[V]** (E-RS9): CL1 and CL2 have made five of these modules, for the client's side: of the API the annotations, the exceptions, `Response` and the traits of providers and filters, and the package `client`; the common module; the client with both engines; `-json`; and of `-json-mapper` the client's half. Published to the local repository only. RS1 has built the server's runtime and, of the API, the server's types **[V]** (E-RS10), and RS2 its providers, with the selection of readers and writers, the chains of interceptors and the built-in providers moved into the common module for both sides **[V]** (C90; E-RS11); committed and not published, since Scala EE UI needs only the client, and the engine's bodies are bytes since RS2, which UI's test engine has to follow when it is published (11.4). RS4 has built the adapter, the CDI module and the test kit **[V]** (E-RS13), RS5 the server's half of `-json-mapper`, `-validation` and the client's CDI module **[V]** (E-RS15).
* **The client does not contain the server** (ADR-RS13). RESTEasy's client requires its core **(src)** (K30). Here the common module holds what both sides need, and neither side depends on the other. A browser program then links the API, the common module and the client, and no dispatcher (B-RS8). CL1 built it so **[V]** (E-RS9).
* **The API depends on no HTTP artifact.** A trait that carries `@Path` has to compile for a browser, which is what a client proxy is made of (11.3); it costs the two small types of XR-RS1.
* **The runtime depends on no floor, the client on no engine's library.** Each is written against its own seam (9.5, 11.4), as RESTEasy's core is **(src)** (K18). The server's first three phases need no servlet container (18.2), and the client needs none at all.
* **No module for the Policy.** What the Policy needs of a request is done by the application's beans and by the mapper's bridge (12.6).
* **No sbt plugin.** Reflection's plugin describes the classes; with CDI its plugin validates (9.4). A `restValidate` for builds without CDI is a candidate for later **[E]**.
* **No Jakarta artifact and no RESTEasy** in any published module. `spikes/resteasy-compare` depends on both and is never published.
* **Scala Native** has no rows in 1.0 **[U]**, as in Servlet.

### 4.2 Dependency directions

```text
              scala-ee-reflection-api          scala-ee-annotation
                         ▲                             ▲
                         └────── scala-ee-jax-rs-api ──────┘
                                         ▲
                               scala-ee-jax-rs-common
                          ▲              ▲              ▲
                          │              │              │
              scala-ee-jax-rs          -json          scala-ee-jax-rs-client
               (the runtime)             ▲               ▲            ▲
              ▲      ▲      ▲       -json-mapper         │            │
              │      │      │                       -client-cdi       │
     -validation     │   -servlet                                     │
                     │      ▲                                         │
                     │    -cdi                                        │
                     └──────────────────── -testkit ──────────────────┘

     to the siblings:   -json ▶ scala-ee-json        -json-mapper ▶ scala-ee-json-mapper
                        -validation ▶ scala-ee-validation, scala-ee-json
                        -servlet ▶ scala-ee-servlet-api, scala-ee-servlet, scala-ee-http
                        -cdi ▶ scala-ee-cdi-api, scala-ee-servlet-cdi
                        -client-cdi ▶ scala-ee-cdi-api
```

**[P]** Rules, in the family's manner:

* The runtime knows nothing of servlets, CDI, JSON, the mapper, Validation, the Policy or the ORM. Each meets it through an SPI the runtime defines, in a module that depends on both sides. The same holds for the client and its engines.
* The runtime and the client do not depend on each other. Only the test kit knows both.
* Application code compiles against `scala-ee-jax-rs-api`, which holds the model's types as well. The entry points are classes of the modules that implement them: `RestApplication` of the runtime, `SeBootstrap` of the servlet adapter, `ClientBuilder` of the client. Nothing is found by a service lookup.
* Shared code uses no `java.lang.reflect`, no thread, no `java.time`, no `java.io.File`; a scan of the class files checks it, as in the siblings.
* No `lazy val` in library code (CDI 13.1).

### 4.3 Packages

| Package | Content |
|---|---|
| `com.anjunar.scalaee.rs` | `Path`, `GET` and the other method annotations, `HttpMethod`, `Consumes`, `Produces`, the parameter annotations, `DefaultValue`, `Encoded`, `ApplicationPath`, `NameBinding`; `WebApplicationException` and its subclasses |
| `com.anjunar.scalaee.rs.core` | `Application`, `Response`, `MediaType`, `UriInfo`, `UriBuilder`, `HttpHeaders`, `Request`, `SecurityContext`, `Context`, `MultivaluedMap`, `GenericEntity`, `EntityTag`, `CacheControl`, `Cookie`, `NewCookie`, `Link`, `Variant`, `PathSegment`, `Form`, `StreamingOutput`, `Configuration`, `Feature`, `FeatureContext` |
| `com.anjunar.scalaee.rs.container` | `ContainerRequestContext`, `ContainerResponseContext`, the filters, `PreMatching`, `ResourceInfo`, `DynamicFeature`, `AsyncResponse`, `Suspended`, and the counterparts that wait (8.2) |
| `com.anjunar.scalaee.rs.ext` | `Provider`, `MessageBodyReader`, `MessageBodyWriter`, `ExceptionMapper`, `ParamConverter`, `ParamConverterProvider`, `ReaderInterceptor`, `WriterInterceptor` and their contexts, `Providers`, `ParameterBinder` (10.7) |
| `com.anjunar.scalaee.rs.client` | `Client`, `WebTarget`, `Invocation`, `Entity`, the client filters and their contexts, `RestClient`, `Cancellation` (11.2 to 11.4), in the API; `ClientBuilder`, the engines and their SPI in the client's module |
| `com.anjunar.scalaee.rs.model` | The public resource model (5.4), in the API; not part of Jakarta REST |
| `com.anjunar.scalaee.rs.runtime` | `RestApplication` and its builder, the deployment report, the SPI of the floor and of instances (9) |
| `com.anjunar.scalaee.rs.common` | What the runtime and the client share (4.1); not API |
| `com.anjunar.scalaee.rs.servlet`, `.cdi`, `.client.cdi`, `.json`, `.json.mapper`, `.validation`, `.testing` | The modules of 4.1 |
| `com.anjunar.scalaee.rs.sse` | After 1.0 (Q-RS9) |
| `…internal` in each | Not API |

### 4.4 Build

As the siblings **[R]**: sbt 2.1, Scala 3.9.0 LTS with 3.10.1 as Next, JDK 25, Scala.js 1.23, Node.js 26, a `projectMatrix` with rows for the JVM and Scala.js; the siblings' artifacts are consumed as published, from the local Ivy repository until the family is on Maven Central. Conformance programs are `main` programs whose logs are compared with golden files on HotSpot, in a native image built with `--exact-reachability-metadata` and no metadata file, and on Node.js, linked to JavaScript and, where a stage waits in direct style, to WebAssembly (13). The client's programs run in a headless browser as well, a host the family's builds did not have, which RS0 and CL1 added as one more host of the conformance task (`sbt clientCheck`) **[V]** (18.3, A-RS11, E-RS9). RS7 added what the siblings have for their release: `apiCheck`, MiMa and TASTy-MiMa on every published module (18.2, C134), and the parts for the publication, the version in `version.sbt`, the POM's metadata, signing with the owner's GnuPG, staging into `target/sona-staging`, `publishAllLocal` and `publishAllSigned` over the 22 published rows, and the upload script, all run by the owner only (`docs/release.md`) **[V]** (C135).

---

## 5. The resource model

All of this section is **[P]** (ADR-RS02).

### 5.1 What it is

The resource model is an immutable value that describes everything the runtime dispatches by. RESTEasy has the same thing in its SPI (`ResourceClass`, `ResourceMethod`, `Parameter` with its `ParamType`) **(src)** (K7); here it is built from Reflection and is public.

```scala
package com.anjunar.scalaee.rs.model

final class ResourceModel:
  def applicationPath: String
  def resources: Seq[ResourceClass]
  def methods: Seq[ResourceMethod]                       // all of them, in a stable order
  def find(descriptor: ClassDescriptor[?]): Option[ResourceClass]
  def find(method: Method[?]): Option[ResourceMethod]    // by Reflection's method descriptor

final class ResourceClass:
  def descriptor: ClassDescriptor[?]
  def path: PathTemplate
  def methods: Seq[ResourceMethod]
  def annotations: Seq[Annotation]

final class ResourceMethod:
  def resource: ResourceClass
  def method: Method[?]                                  // Reflection's descriptor
  def httpMethod: String
  def path: PathTemplate                                 // the class's template and the method's, joined
  def consumes: Seq[MediaType]
  def produces: Seq[MediaType]                           // a list in one string split outside quotes (C123)
  def parameters: Seq[ResourceParameter]
  def result: ResultKind                                 // Empty, Entity(tpe), Response, Later(of), Streaming
  def annotations: Seq[Annotation]                       // effective and typed, meta-annotations included
  def nameBindings: Seq[ClassDescriptor[?]]

final class ResourceParameter:
  def index: Int
  def name: String
  def tpe: Type
  def source: ParameterSource
  def defaultValue: Option[String]
  def encoded: Boolean
  def annotations: Seq[Annotation]

enum ParameterSource:
  case Path(name: String)
  case Query(name: String)
  case Header(name: String)
  case Cookie(name: String)
  case Matrix(name: String)
  case Form(name: String)
  case Bean(parameters: Seq[ResourceParameter])
  case Context
  case Entity
  case Suspended
  case Bound(binder: String)                            // a parameter binder, by its name (10.7)
```

A `PathTemplate` knows its text, its variables with their patterns, and how to expand itself with values, which is what a link needs.

These types are part of the API artifact, so that `ResourceInfo` can hand out a `ResourceMethod` (5.4) and application code that reads the model needs no implementation module. The server's runtime builds the values (5.2). The client describes a method of a `@RestClient` trait in the same terms, a template and parameters with their sources (11.3), which is what makes the two sides comparable.

### 5.2 How it is built

Once, when the application is deployed (9), from Reflection's registry:

| RESTEasy asks `java.lang.reflect` **(src)** (K7) | This runtime asks Reflection **(doc)** (Refl. guides) |
|---|---|
| The classes it was given, for `@Path` | `registry.annotatedWith[Path]`, or the descriptors the application listed (9.1) |
| Each public method, for an annotation that carries `@HttpMethod` | The class's methods; an annotation's own annotations are part of its typed instance, and `memberMetaAnnotatedWith[HttpMethod]` finds the classes from the index |
| The annotations of an overridden method or of an interface's method, by its own walk over superclasses and interfaces | `declaredAnnotations` where the method or a parameter carries an annotation of this API, else Reflection's effective view `annotations`, which holds the inherited ones, so that the specification's rule holds (5.3) **[V]** (F-RS0-2) |
| Parameter annotations, parameter types and generic types | `Parameter.annotations`, `Parameter.tpe`, a `Type` with its arguments |
| Parameter names, which are not in the class file unless it was compiled for them | `Parameter.name`, always there (Q-RS13) |
| The generic return type, to tell `List<Post>` from `List<User>` | `Method.returnType`, a `Type`; `Future[T]` is seen and unwrapped at deployment |
| Constructors, fields and setters to inject | The primary constructor's parameters; no fields, no setters (9.3) |
| The provider's type argument (`ExceptionMapper<E>`, `MessageBodyWriter<T>`), from its generic interfaces | `ClassDescriptor.baseTypes`, with their arguments |

### 5.3 Annotation inheritance

Jakarta REST lets a method inherit its annotations from the method it overrides or implements, unless it carries a Jakarta REST annotation of its own, on itself or on one of its parameters, in which case it inherits none; a superclass's method comes before an interface's, and between several interfaces the choice is the implementation's **(doc)** (E-RS5, M1; Spec 3.6). The application uses the first half for its client traits, where the annotations are on a trait's methods. Reflection's effective view merges where the specification replaces **(doc)**, and it already holds a trait's annotations, each marked `isInherited`, where `Method.overridden` is empty because the trait is not described. The model therefore reads a method that carries an annotation of this API of its own, or on one of its parameters, from `declaredAnnotations`, and any other from `annotations` **[V]** (A-RS2, F-RS0-2). An annotation on a class or an interface is not inherited at all **(doc)** (E-RS5, M2; Spec 3.6), so in the specification a root resource class is one that declares `@Path` itself. **[P]** This project adds one case, to keep abstract base controllers possible: a concrete class that inherits `@Path` from a base class is a root resource class as well. It is a recorded difference (18.3, R-RS9; C11).

**One trait for both sides** (since 1.1, the stack plan's A-RS8; C155). At the owner's decision for one API, a concrete class takes `@Path` from a trait it implements as well, a parent trait's included: the trait declares the service, its path, its media types, its name bindings and its methods, the resource class implements it without an annotation of its own, and a client calls the same trait (11.3). The model reads a class's annotations from Reflection's effective view, the class's own first, then those of its base classes and traits along the linearisation, nearest first: an own `@Produces` comes before its trait's, and a name binding on the trait binds the class's methods. A class with more than one path among the `@Path`s it declares and inherits, two traits with two paths or an own path beside its trait's, is a deployment problem that names each path and where it is written; the same path written twice is one **[V]** (`one-trait`). A trait, and an abstract class that implements one, is no resource class. RESTEasy 7.0.5 looks at the class, then at its direct interfaces, then at its superclass, takes the first `@Path` it finds without a word and does not look at an interface's parent **(src)** (`AnnotationResolver.getClassWithAnnotation`; DR-44). CDI's extension finds such a class through the same view (`annotatedWith[Path]`, 12.3) and makes it a dependent bean; it makes invokers for the methods the model reads, the trait's annotations included, since CDI's annotated type carries only the class's own **[V]** (`cdi-discovery`, `cdi-test-kit`; F-OA-1). The client's planner reads a trait's `@Path`, `@Produces` and `@Consumes` with `annotation[A]`, which is the effective view as well, and CDI's client module finds `@RestClient` traits with `annotatedWith`, so on the client a child trait takes both from its parent **(src)**; the sentence of earlier drafts that they do not count for a child described the specification, not the code. A-RS12 runs one trait on both sides.

### 5.4 The model as API

The application derives the contract of its resource methods three times, by reflection, by a macro and by `Class.forName` (2.2). With the model public:

| Today **(src)** | With the model |
|---|---|
| `RestEndpoint`: HTTP method, path, the source of every parameter, the policy, the entity graph, consumed and produced types, the result type | `ResourceMethod`, and its `annotations` for the application's own |
| `LinkBuilder`: a macro reads the annotations at compile time and looks the method up by name at run time | `model.find(method)` and `path.expand(values)`; a typed front for it is in 10.7 |
| `RestActions`: binds path entities, query and bean parameters by reflection to call a resource method as an MCP tool | The parameters with their sources and types; the call through the invoker of 10.7 |
| `RestMethodSupport`, `SecurityInterceptor`: read `@EntityGraph` and the policy annotation from `ResourceInfo.getResourceMethod` on every request | `resourceInfo.resource.annotations`, typed values computed once |
| A test that every resource method carries exactly one policy annotation | A check over `model.methods` at deployment (9.4) |

`ResourceInfo`, Jakarta's name, stays: `resourceClass` is a `ClassDescriptor[?]`, `resourceMethod` Reflection's `Method[?]`, and `resource` the model's `ResourceMethod`.

### 5.5 What is fixed per resource method at deployment

As RESTEasy's `ResourceMethodInvoker` holds its injectors and filters **(src)** (K3), each resource method gets a plan: for every parameter its converter or binder; for the entity parameter the body readers that can read its type, by media type; for the result the body writers that can write its declared type; the request filters, response filters and interceptors bound to it, in order, each in the array of its form, the synchronous one or the one that waits (8.2, C37); whether the result is a `Future`, from the method's signature. A request selects among what is in the plan and never searches the provider registry by class, nor tests a member's type. What cannot be planned is a response whose entity has another class than the method declared (a `Response` built by hand, an exception mapper's entity); for those the writers are selected by `isInstance` at run time, from the same ordered list.

---

## 6. Matching

**[P]** (ADR-RS03) The algorithm is the specification's **(doc)** (E-RS5, M17; Spec 3.7, 3.8), on the request's path normalized by RFC 3986 (3.7.1) and with its matrix parameters removed. A template's literal text is encoded and escaped, and its escapes normalized as the request's are; a variable without a pattern becomes the **reluctant** group `([^/]+?)`, one with a pattern its own group; a trailing `/` is dropped and `(/.*)?` appended, whose group, the *final group*, is what the next step matches (3.7.3).

1. **The class.** The path is matched against the templates of the root resource classes. A class whose final group is neither empty nor `/` is dropped if it has no sub-resource methods or locators. The rest are ordered by the number of literal characters, then of variables, then of variables with a pattern of their own, each descending; the classes of the best template go on.
2. **The method.** If the final group is empty or `/`, the classes' resource methods go on. Otherwise the final group is matched against their sub-resource templates, ordered the same way and methods ahead of locators, and the methods of the best template go on (locators come after 1.0, Q-RS9).
3. **The request.** Among them: the HTTP method (else 405 with `Allow`), the request's media type against `@Consumes` (else 415), `Accept` against `@Produces` (else 406). The survivors are ordered by the combined consumed type `S(t,c)`, then by the combined produced type `S(a,p)`, each by specificity, `q`, `qs` and the distance `d`. `HEAD` without a method of its own runs `GET`, and `OPTIONS` without one is answered from the model (3.3.5; C20).

**Where the text is silent**, RS0 took readings, which both of its matchers follow and which are part of this section **[V]** (E-RS8, experiment 5, D1 to D9): step 2 keeps only the methods whose template matched, as JAX-RS 2.0 said and 4.0's text lost (D1, the question of RESTEASY-1763); matrix parameters are removed from every segment (D2); a media type's specificity is a rank, `n/m` before `n/*` before `*/*` (D3); what the keys cannot order keeps the order of declaration (D4); a request without `Content-Type` counts as `*/*` (D5); a leading `/` of a template is ignored (D6); `widget list/{id}` and `widget%20list/{id}` match the same requests (D7); a 405 and an automatic `OPTIONS` list the candidates' methods, `HEAD` where there is `GET`, and `OPTIONS` (D8); and among types 3.8's keys do not order, the client's order decides, then the server's (D9).

**RESTEasy does not follow the specification by default** in four points **(src)** (E-RS5, R1, R2, R4): its default group is greedy; its secondary sort key, the number of groups, is never computed; it skips step 1's filter; and it lets every matching template of a class compete in step 3, the template's specificity coming last, after the media types. Besides, it matches the encoded path without RFC 3986's normalization (R5), and in 3.8 the server's order decides (D9). Experiment 5 measured what that changes **[V]** (C31): of a corpus of 2103 requests, from the specification's examples, edge cases and the templates of all 486 methods of the application, RESTEasy answers 2038 alike, every one of the application's own requests among them, one per resource method. Each of the 65 differences has one of those reasons or is a tie the text leaves open, and each is a recorded difference (18.3).

The implementation is RESTEasy's idea, a tree over literal segments, made at deployment:

* A template is compiled into segments: a literal, a variable with the default pattern (one segment), a variable with a pattern, or a mix (`{name}.{ext}`). A variable with the default pattern is matched without a regular expression engine; the application has no other kind **[V]** (E-RS1, F8). A pattern uses `java.util.regex`. On Scala.js's JavaScript backend with its default output, ES2015, `\p{L}`, `\p{Lu}` and lookbehind are refused; with ES2018 they work, and on the other targets always **[V]** (A-RS5, F-RS0-4). A pattern outside the platform's dialect is a deployment problem there.
* The sort keys of steps 1 to 3 are computed once. A request walks the tree by its segments, so the time of a match grows with the length of the path and not with the number of resource methods: with 486 methods 1.05 times the time with 5 on HotSpot, 1.02 to 1.05 times on Node.js, about 0.7 µs and 3 µs a match **[V]** (B-RS3, C35). There is no cache to tune; RESTEasy has one, on by default **(src)** (K9; E-RS5, R3).
* **The specification's rule is kept where it surprises**: step 2 looks only at the classes of step 1's best template and does not go back to the next best, and step 3 only at the methods of step 2's best template. A request can therefore get a 404 or a 405 although a template further down the order would have matched. RESTEasy offers a switch for wider matching **(src)** (K8); this runtime does not.
* **Shadowed templates are reported** at deployment **[V]** (C33): within the classes step 2 sees together, a template A whose paths all match a template B that step 2 orders after A takes those paths, and B's HTTP methods that A lacks answer 405 there. The report names each: `shadowed PUT courses/{id} at courses/mine: 405 where CoursesController.update would answer`. On the application it names 12 templates, at which all 48 of the differences from RESTEasy in its part of the corpus lie; no call of the application sends one of those requests. RS1 adds shadowing across class templates (step 1): a class template that step 1 orders first and that every path of another class's method begins with takes those paths, and the report names the method as not reached **[V]** (C78; E-RS10, scenario `shadowing`). Templates with patterns or several variables in a segment stay out of the shadow report.
* **Ambiguity** **[V]** (C32). An *error* of the deployment (9.4): two methods that a request with one concrete `Content-Type` and one concrete type in `Accept` reaches with equal keys in step 3, so that no client can choose either. A *warning*, once at deployment: methods that only a request with a wildcard leaves tied (no `Content-Type`, an `Accept` of `*/*` or `n/*`, or of two types with equal `q`). There the order of declaration decides (D4), which the text allows (3.7.2, step 3). RESTEasy warns per request, or fails with a switch. The application has no error and one warning (`POST core/media`).

Measured alike on both sides: a trailing `/` of a request goes into the final group, an encoded `/` stays in its segment, and an empty segment gives 404 (E-RS8, experiment 5, 4). RS7 changed the last: the runtime canonicalizes the path as Servlet 6.1 does (its 3.5.2, steps 6 and 10), so an empty segment but the last is removed and a dot or empty segment with parameters is refused with 400, as Servlet's container does after its parser review (its F-2, F-4); the container's filters and the match see one path **[V]** (C131, DR-39; `docs/rs7/report.md` 4). With Servlet's fixes, released on 2026-12-08, a container filter on `/api/admin/` and below meets every spelling that the match reads as `admin`, parameters on the prefix included, on four hosts **[V]** (C139; `docs/rs7/report.md` 4.1). On Servlet's floor an encoded `/` does not reach the runtime at all (C61, 14). Experiment 5's corpus is RS1's conformance program for matching, and the comparison with RESTEasy on it part of the conformance work (18.3, R-RS1). The runtime's tree answers its 2,103 requests line for line as experiment 5 did **[V]** (E-RS10).

---

## 7. The request pipeline

All of this section is **[P]** (ADR-RS04). The order is Jakarta REST's **(doc)** (E-RS5, M18; Spec 6.1, appendix C, figure 1) and RESTEasy's **(src)** (K1, K3).

### 7.1 The stages

| | Stage | Jakarta REST's part | May answer instead | May wait (8.2) |
|---|---|---|---|---|
| 1 | Pre-matching request filters, by ascending priority | `@PreMatching ContainerRequestFilter`; may change the method and the URI | `abortWith` | Yes |
| 2 | Matching (6); `UriInfo` and `ResourceInfo` are known from here on | | 404, 405, 406, 415; an automatic `OPTIONS` | No |
| 3 | The request filters bound to the method, by ascending priority | `ContainerRequestFilter`: global, name-bound, from a `DynamicFeature` | `abortWith` | Yes |
| 4 | The resource instance (9.3) | | | No |
| 5 | The parameters: converted strings, bound values, context values; then the entity, through the reader interceptors and one body reader | `ParamConverter`, `ReaderInterceptor`, `MessageBodyReader` | 400, 404 | Converters, binders and the body reader: yes; reader interceptors: no (8.2, C41) |
| 6 | Object validation, if its module is there (12.5): the API's SPI `ParameterValidator`, asked once per parameter at deployment, so a method without a validated parameter has no check **[V]** (C116) | | 400 | No |
| 7 | The call, through Reflection's dispatcher or CDI's invoker | | An exception | The result may be a `Future` |
| 8 | The result becomes a response (7.5) | | | |
| 9 | The response filters, by descending priority | `ContainerResponseFilter` | | Yes |
| 10 | The writer interceptors and one body writer | `WriterInterceptor`, `MessageBodyWriter` | | Interceptors: yes |
| 11 | Completion: the instance is released, completion callbacks run | `CompletionCallback` | | |

An exception at any stage leaves the order and goes to 7.6; the response it produces passes stages 9 and 10 once and is not mapped again, as in RESTEasy **(src)** (K1): with the filters and interceptors bound to the method if one was matched, else with the global ones only **(doc)** (E-RS5, S66; Spec 6.7.1). A response made by `abortWith` passes 9 and 10 as well, as if the resource method had produced it **(doc)** (E-RS5, M19; Spec 6.2).

**Since 1.1** **[V]** (C142 to C144; E-RS18), for the unit of work of the ORM's design (12.7) and the stack's package A-RS1 and A-RS2:

* **The body is read in stage 5**, after the request filters, unless a request filter says that it reads it: `@ReadsEntity` on its class has the body read whole before the method's request filters, or before the `@PreMatching` ones where one of those carries it (7.4, 8.5). In 1.0 the body was read before stage 1. A filter can now refuse a request without waiting for its upload, and an `InputStream` parameter reads as the client sends behind any number of filters that do not read.
* **A request filter knows its method**: `ContainerRequestContext.resourceInfo` is `Some` from stage 3 on and `None` in stage 1, so that a filter learns without a `@Context` member (10.4) whether the method reads or writes.
* **`RequestCompletion`**, a provider global or bound by name like a filter (7.4), adds two stages. Its `beforeWrite` runs after stage 9, for every response about to be written, before the status and the headers go to the floor, so that a unit of work commits while its failure can still become the response: an exception there is answered as one of the resource method, and that answer passes stage 9 and this stage again; an exception then is a 500 without an entity. Its `afterCompletion` runs in stage 11, once per request, also for a 204 and a `HEAD`, with the exception no mapper answered or that ended the response, or `None`; an exception of it goes to the floor's report and the others still run. Several run by descending priority, as response filters do; a response without a resource method gets the global ones.
* **An exception no mapper answers** passes stage 9 too, with the filters bound to the method if one was matched (7.6; DR-18), so that what a request filter began meets its end.

An automatic `HEAD`, for a template without a `HEAD` method of its own, runs the `GET` method and writes as for `GET`; both of Servlet's engines drop the body of a `HEAD` response and keep its `Content-Length` **[V]** (3.3.5; C20, C65). An automatic `OPTIONS` is answered at stage 2 from the model, with the methods of 6's reading D8 in `Allow`.

### 7.2 Parameters

**Converted strings.** `@PathParam`, `@QueryParam`, `@HeaderParam`, `@CookieParam`, `@MatrixParam` and `@FormParam` name a string, or several, of the request. The converter of a parameter is chosen at deployment (5.5), in the specification's order **(doc)** (E-RS5, S32; Spec 3.2), which RESTEasy follows **(src)** (K6), with the family's means:

1. A `ParamConverterProvider` of the application that answers for the type, by priority.
2. The built-in conversions: `String`, the numeric types, `Boolean`, `Char`, `BigInt`, `BigDecimal`, `java.util.UUID`.
3. A described class with a constructor of one `String` parameter, or with a companion method `valueOf(String)` or `fromString(String)`, called through Reflection: `valueOf` before `fromString`, but `fromString` first for an `enum`, which is the specification's rule. A Scala `enum` without either has its cases by name. **[P]** A companion's `parse(String)` comes last, an addition of this project's for Scala's and Java's value types, which use that name. A companion is called only where Reflection describes it, which needs `@reflect` on the companion object itself: a compiler-synthesised companion is not described, and the class's `@reflect` does not reach it **[V]** (C73; E-RS10, F-RS1-3). Rule 1 comes first, so a provider that answers for every type takes the built-in types too.
4. `Option[T]`, `Seq[T]`, `List[T]`, `Vector[T]` and `Set[T]` of any of these; since 1.1 also `java.util.Optional[T]`, `java.util.List[T]` and `java.util.Set[T]`, for code written against Java's types (the stack's A-RS4) **[V]** (C145).

A parameter no rule can make is a deployment problem, where RESTEasy fails when the resource class is first registered.

**`java.time`** (since 1.1, the stack's A-RS4) **[V]** (C145; E-RS18): the module `scala-ee-jax-rs-time` has `JavaTimeParameters`, a `ParamConverterProvider` of rule 1 for `Instant`, `OffsetDateTime`, `ZonedDateTime`, `LocalDateTime`, `LocalDate`, `LocalTime`, `OffsetTime`, `Duration`, `Period`, `YearMonth`, `Year` and `MonthDay` in the ISO 8601 forms their `parse` reads and their `toString` writes. It is registered on the server and on a client alike (11.3). A module of its own, because on Scala.js these types come from `scala-java-time`, which the runtime should not bring to every application, as the JSON mapper keeps them in a `-time` module of its own; RESTEasy 7.0.5 converts none of them either **(src)**: none has a `String` constructor, a `valueOf` or a `fromString`, and Java's `parse` is not among the names its `StringParameterInjector` looks for.

**Absent values** (3.3). `Option[T]` is `None`, a collection is empty, `@DefaultValue` is converted like a value that was sent. Any other parameter is required: a request without it is answered 400, with the parameter's name **[D]** (ADR-RS11, Q-RS14). A value that does not convert is 404 for path, query and matrix parameters and 400 for the others, form parameters among them; a `WebApplicationException` that a converter throws is answered as it is **(doc)** (E-RS5, M20; Spec 3.2, 3.3.2; C19). **[P]** These answers of the runtime's own carry a `text/plain` body naming the parameter and the value (`the query parameter 'n': 'x' does not convert to Int`); matching's 404, 405, 406 and 415 carry none (C76).

**Decoding.** A `+` in a query is a space, for `@QueryParam` and for `UriInfo`'s decoded query parameters, as the form encoding has it and as RESTEasy decodes it; RS0's prototype kept it a `+` **[V]** (C59). The client is not affected: it escapes a `+` in a query as `%2B`.

**Names.** `@PathParam("id") id: UUID` may be written `@PathParam id: UUID`: the name defaults to the parameter's, which Reflection knows **[D]** (Q-RS13). RESTEasy has the same convenience under its own annotations **(src)** (K16).

**Bean parameters.** `@BeanParam search: RequirementSearch` is bound through the class's primary constructor, whose parameters carry the parameter annotations. `var` members with such an annotation are set after construction; a `val` in the class body cannot be, and is a deployment problem. The application's 68 bean parameters annotate `val`s that RESTEasy sets by reflection (2.2); they become constructor parameters. Since 1.1 a client's call sends a bean parameter as its parts (11.3; the stack plan's A-RS9), and reads a constructor's parameter as a property, so one that a client sends is a `val` (C156).

**Bound values** (10.7). A parameter binder supplies a parameter from the request as a whole: the matched path values, the headers, the entity, the resource method. It is the honest form of what the application's `PreparedChangeParamConverterProvider` does inside a parameter converter (2.2). A binder is chosen by the parameter's type and annotations at deployment, like a converter, and may wait. RS0's glue for the mapper used these two seams and needed no other: the converter over its entity loader is a `ParamConverterProvider`, and the two binders for `PreparedChange[T]` are binders chosen by type **[V]** (C44). As RS3 built them **[V]** (C94; E-RS12): a parameter without `@Context`, `@BeanParam` or `@Suspended` is offered to the binders first, in the order of their priorities, and the first whose `binds(type, annotations)` answers true supplies it; the binder gets a `BindingContext` with the parameter and its annotations, `ResourceInfo`, `UriInfo` with the bound path values, the headers, the security context, the entity's bytes and a stream over them, `Providers` and the request's properties. The body is read before a bound parameter. The model names the binder (`Bound(name)`), since a binder may be an instance registered as an object.

**Context values.** `@Context` on a resource method's parameter gives `UriInfo`, `HttpHeaders`, `Request`, `SecurityContext`, `ResourceInfo`, `Providers`, `Configuration`, `Application`, and what the floor adds (the servlet request). Elsewhere these are injected by CDI **[D]** (12.3, Q-RS7), which is the direction the specification announces: later versions drop `@Context` and `ContextResolver` in favour of CDI **(doc)** (E-RS5, S81; Spec 1.1.1; C24).

**The entity.** At most one parameter without a binding annotation is the entity. Two of them, or one beside `@FormParam` parameters, is a deployment problem.

### 7.3 Entities

* **Selection** is the specification's **(doc)** (E-RS5, M21; Spec 4.2.1, 4.2.2, 3.5; C18). A reader is chosen among the providers that support the request's media type, by `isReadable`, then by priority, the application's before the built-in ones **(src)** (K10); a request without `Content-Type` is read as `application/octet-stream`, although matching treats it as `*/*`. A writer is chosen by the nearness of its generic type to the entity's class first and by the media type second, then by `isWriteable`, then by priority among equals. No reader is 415, no writer 500. As built in RS2 **[V]** (C81; E-RS11): nearness is the position of the provider's `T` among the entity type's base types as the compiler linearised them, which Reflection gives, a `T` that says nothing (`Any`, a type parameter) after all others; a writer goes by nearness, then by how exactly its `@Produces` names the type, the application's before the built-in ones, by priority, by registration, the first whose `isWriteable` agrees; a reader by how exactly its `@Consumes` names the type first, then the same. A built-in provider takes only a type the registry knows, so an undescribed class is not written as a stream by accident. An object of this project's JSON modules names its media types itself (`DeclaresMediaTypes`), since no class descriptor carries its annotations. The selection and the chains of interceptors around one reader or writer are code of the common module, the client's and the server's alike (C90). A reader that fails with anything but a `WebApplicationException` is a 400 the client caused, with `the entity does not read as T`, and so is a number the built-in reader cannot parse; RESTEasy answers 500 for both **[V]** (C84; F-RS2-4). RS5 refined it: an exception of a reader that an exception mapper maps reaches that mapper (Spec 3.3.4), so that the mapper's refusal of a document is answered with its problem document; only an exception no mapper maps is the runtime's own 400 **[V]** (C117; F-RS5-1). The type is one argument, Reflection's `Type`, with the annotations of the parameter or of the method, which is where the mapper's glue finds a method's view **[V]** (C44).
* **Built in**: `String`, `Array[Byte]`, `InputStream`, `StreamingOutput`, `Form` and a `Map[String, Seq[String]]` for `application/x-www-form-urlencoded`, numbers and `Boolean` as `text/plain`. Nothing that parses XML, nothing that needs a file system, nothing an application would have to switch off (2.2, K13, K27). A response entity whose type is `text/*` or `application/xml*` and names no charset gets `charset=UTF-8`, as RESTEasy's server gives it; without it a client reads the bytes in its own default charset **[V]** (C60). RS2 refined where: in stage 8, before the response filters, whether 3.8 or the program chose the type, which is RESTEasy's rule as its source has it (`ServerResponseWriter`, `MediaTypeHelper.isTextLike`); the writers add none, so the client's text requests carry none either **[V]** (C82; F-RS2-1).
* **Text becomes bytes through the platform's encoder**: a function of the common module with a JVM side and a JavaScript side, used by the writer of `String`, by `-json` when it renders and by the servlet adapter. On Scala.js `getBytes(UTF_8)` runs through emulated charsets and costs 4.8 µs for a kilobyte, `TextEncoder` with the copy into Scala.js's array 0.5 µs **[V]** (C69, B-RS7).
* **The request body is read as a whole before the readers run**, up to the floor's entity limit, and a reader gets a stream over memory. JSON needs the whole document anyway (JM 15.1: the mapper takes trees). On Servlet's floor the adapter reads it in one loop over the input stream, on both engines, 413 beyond the limit (9.5, C63). The exception is a parameter typed `InputStream`, which asks for the body as it arrives (8.5).
* **The response body** is written to a stream of the runtime's. Up to a threshold it is buffered, so that `Content-Length` is known and a failing writer can still become an error response; beyond it the response is committed and streamed. A `Content-Length` the application set is kept, which RESTEasy does not do when a filter replaces the entity (2.2, `ContentAnswers`).
* **Interceptors** wrap the reader and the writer, with `proceed()`, as in Jakarta REST. Compression is not an interceptor here: it is the HTTP core's `EncodingHandler` (Servlet 5.4).
* **The declared type travels with the entity.** A response filter that replaces the entity gives its type (`setEntity(entity, tpe, annotations, mediaType)`), as the application does with `GenericEntity` today.

### 7.4 Filters and interceptors

`ContainerRequestFilter`, `ContainerResponseFilter`, `ReaderInterceptor` and `WriterInterceptor` as in Jakarta REST. Which of them apply to a resource method is decided at deployment and stored in its plan (5.5): the global ones; those bound by name, that is by an annotation which itself carries `@NameBinding`, found through the annotation's meta-annotations; and those a `DynamicFeature` registers when it is shown the method's `ResourceInfo`. A binding annotation on the `Application` subclass binds its providers globally **(doc)** (E-RS5, S64; Spec 6.5.2; C27). Request filters, reader interceptors and writer interceptors run by ascending `@Priority`, response filters alone by descending **(doc)** (E-RS5, M22; Spec 6.6; C15), as on the client (11.4); the constants are Jakarta's **(src)** (K21). The application's filters use the range from 900 to 5100 (E-RS2, part 4).

As built in RS2 **[V]** (C85; E-RS11): a binding annotation is one whose meta-annotations, as Reflection gives them, hold an instance of `@NameBinding`, and a filter or interceptor applies where its bindings are a subset of those on the method, its class and the `Application`. A `DynamicFeature` is shown each method's `ResourceInfo` once; what it registers is placed after every other registration, each feature's after the one before, and ordered by priority with the rest. `@PreMatching` request filters are global, and the body is read before them, so that they may read or replace it. A `Feature`'s registrations count only where its `configure` answers true. Since 1.1 the body is read before them only where one carries `@ReadsEntity`, and before the method's request filters only where one of those does; any other request filter may replace the entity stream but not read it, and a read is an `IllegalStateException` that names the annotation **[V]** (C142; DR-40). The deployment report names a filter that reads (`Count (5000, reads the entity)`) and says where the body is waited for. A `RequestCompletion` (7.1) is bound like a filter, by name, by a `DynamicFeature` or globally, and the report lists a method's completions.

`ContainerRequestContext` and `ContainerResponseContext` keep their members in Scala types: the method, the URI info, headers, cookies, the acceptable media types and languages, the entity stream, properties, the security context, `abortWith`; the status, the headers, the entity with its type and annotations.

### 7.5 Results and responses

| The resource method returns | The response |
|---|---|
| `Unit` | 204 |
| `Response` | As built; its entity, if any, with the type it was given, else its run-time class |
| A value of type `T` | 200 with the entity and the declared type `T`, so that `Seq[BlogPost]` is written as that and not as a `List` |
| `Option[T]` | `Some(x)` as `x`; `None` as 204, which is what Jakarta REST does with `null`. A missing resource is `NotFoundException`, as today **[D]** (Q-RS15) |
| `Future[U]` | When it completes, as `U` by the rows above; a failure goes to 7.6 |
| `StreamingOutput` | 200, written through the stream (8.5) |
| Nothing, with a `@Suspended AsyncResponse` parameter | When it is answered, in a turn of the request's own: `resume(value)` as the rows above by the value's class, a `Response` as built and `null` as 204; `resume(failure)` by 7.6; `cancel` 503, with `Retry-After` where it gives seconds; after a timeout whose handler neither answers nor sets a new timeout, or without a handler, 503 **(doc)** (E-RS5, S68; Spec 8.2.1; C26). The first answer wins; callbacks run once, after the response is written **[V]** (C95; E-RS12) |

The produced media type follows 3.8 **(doc)** (E-RS5, M23; Spec 3.8; C16). A `Response` that names its type keeps it. Otherwise the producible types are the method's `@Produces`, else the class's, else those of the writers that support the entity's class, else `*/*`; they are combined with `Accept`, ordered by specificity, `q` and `qs`, and the first concrete type is taken; if only wildcards remain, `*/*` or `application/*` give `application/octet-stream` and anything else 406. Among types the keys do not order, the client's order decides, then the server's (6, D9). A `String` result is written in that type, not as `text/plain` because it is a string (E-RS8, experiment 6). Matching applies 3.8 only where the method has `@Produces`; without it the producible types are the writers' for the entity's class, so matching chooses the method, leaves the type open, and stage 8 applies 3.8: an `Int` result with `Accept: text/*` is `text/plain`, where RS0's matcher answered 406 **[V]** (C71; E-RS10, F-RS1-1). Stage 8 combines `Accept` only with types a writer of the entity writes, so a type no writer writes is never chosen and the answer is 406, where RESTEasy chooses it and fails with 500; an error response falls back to the first producible concrete type with a writer, else `application/octet-stream` **[V]** (C83; F-RS2-2).

`Response` is Jakarta's, with its builder. A relative URI given to the builder's `location` or `created` is resolved against the base URI, a leading `/` included, as RESTEasy does; a `Location` set as a header stays as it is. `UriBuilder`'s `build`, `buildFromMap` and `resolveTemplate` encode a `/` in a value for the path, as Jakarta has them by default **[V]** (C88; F-RS2-7, F-RS2-8).

### 7.6 Exceptions

* **Mapping.** An exception is answered by the `ExceptionMapper` whose exception class is the nearest to its own; between mappers of the same class `@Priority` decides **(doc)** (E-RS5, M24; Spec 3.3.4, 4.4). RESTEasy walks `getSuperclass` **(src)** (K11); here the mappers are ordered at deployment so that a subclass's mapper comes before its superclass's, and the first whose class `isInstance` of the exception is used. Exceptions form a chain of classes, so the result is the same, and no class is walked at run time.
* **`WebApplicationException`** with a response that has an entity is answered with that response, without a mapper; without an entity a mapper may answer, else its response is used. This is RESTEasy's rule **(src)** (K11; E-RS5, R7), and it stays because the application's `WebApplicationExceptionMapper` relies on it (E-RS1). The specification's text of 4.0 differs: a null response goes to a mapper, any other is used directly. But the API never holds a null response, its constructor putting a 500 in its place, so read literally no `WebApplicationException` would reach a mapper; RESTEasy's code quotes the wording of JAX-RS 2, "does not contain an entity" **(doc)** (E-RS5, M25; Spec 3.3.4; C17). A recorded difference (18.3).
* **Nothing wraps.** RESTEasy wraps a resource method's exception in `ApplicationException` because `Method.invoke` wraps it **(src)** (K5). Reflection's dispatchers let it pass unchanged (Refl. ADR-014), so a mapper sees the exception that was thrown.
* **Unmapped.** A 500 without an entity; the exception is given to the floor's error report and logged there. No message, no class name and no stack trace reach the client by default (14; K26). An application that wants a body registers a mapper for `Throwable`, as the application has (F9). Since 1.1 this 500 passes the response filters and `RequestCompletion` (7.1), with the method's bound ones where one was matched, and its entity stays empty **[V]** (C144; DR-18).
* **After the response is committed** an exception cannot become a response; the request is failed on the floor, which closes the connection.
* **A mapper that throws** gives a 500 as above; it is not mapped again. A mapper that answers `null` gives 204.
* **As built** **[V]** (C86; E-RS11): the mappers are sorted at deployment by the depth of their exception class, the deepest first, then by priority, then by registration. A mapper's response passes the response filters and the writer once, with 3.8 for its entity. RESTEasy 7.0.5 writes an unmapped exception's message with the response filters run, and throws a mapper's exception to the container; both are kept differences (18.3).

### 7.7 Content negotiation and preconditions

`Accept`, `Accept-Language`, `Accept-Encoding` and `Accept-Charset` are parsed once per request, with their `q` values. `Request.selectVariant` and `Variant` are kept. `Request.evaluatePreconditions` with an `EntityTag` or a last-modified instant implements `If-Match`, `If-None-Match`, `If-Modified-Since` and `If-Unmodified-Since` **(doc)** (E-RS5, M26; Spec 10.2.4, appendix B); the application does its own in `ContentAnswers` and could use this instead. Ranges are not Jakarta REST's and not this layer's; the HTTP core's resource handler has them for files (Servlet 5.4).

As built in RS2 **[V]** (C87; E-RS11): `selectVariant` keeps the variants whose every named dimension is acceptable, orders them by the quality of the media type, its specificity, then the language's and the encoding's quality, and gives the response `Vary` for each dimension a variant names. A language range matches a tag by RFC 4647's basic filtering, as Jersey has it: `de-CH` does not match the variant `de`, which RESTEasy lets it (F-RS2-5). The preconditions are RFC 9110 13.2.2's: `If-Match` compared strongly, else `If-Unmodified-Since`; then `If-None-Match` compared weakly, else `If-Modified-Since` for `GET` and `HEAD`. A 304 carries the entity tag and `Last-Modified` only where there is no tag (15.4.5); a 412 carries the tag. RESTEasy compares `If-None-Match` strongly and evaluates `If-Modified-Since` beside it (F-RS2-6).

---

## 8. The execution model

### 8.1 One request, one execution

The floor decides what a request runs on, and this layer adds no thread, no pool and no executor **[D]** (Servlet 7.1, ADR-S03):

| Platform | A request runs on | May a stage block? |
|---|---|---|
| JVM, native image | The connection's virtual thread | Yes |
| Node.js, JavaScript backend | The event loop, in one or more turns | No |
| Node.js, WebAssembly backend with JSPI | The event loop, each request inside its own `js.async` block | Yes, where it waits on a promise through the family's suspension primitive (Servlet 7.4) |

A later turn of a request, whatever starts it, runs where the request runs: the runtime hands every continuation to the floor's `execute` (Servlet 7.1). So a request begins and ends on the same execution, and what the floor binds per turn (CDI's contexts) is bound for every stage. RS0 measured why this matters **[V]** (C42, C57): continued instead in the callback of whoever completed its future, a request's code ran in another request's turn, with the other request's beans, and a singleton filter's `UriInfo` gave the other request's path; continued through `execute`, every line of every request saw its own beans, on four targets, each bean made once and destroyed once.

On Servlet's floor a request whose result waits ends the servlet's turn with `startAsync()`; the stages from 8 on run in a turn of the request's own through `AsyncContext.start`, which writes and calls `complete()` **[V]** (9.5, C64). On the JVM one case needs more: a synchronous member of a chain that waits inside its `proceed()` blocks the request's virtual thread, while the rest of the chain is one of the request's own turns, queued behind it. The wait has to let those turns run, or it waits for itself **[V]** (C40). RS3 puts this on the seam **[V]** (C96; E-RS12, F-RS3-2): `RestExchange.block` lets the request's queued turns run while it waits, so that the runtime holds no monitor of its own. The in-memory floor runs its queue; RS4's adapter does it with Servlet's `ExchangeConnection.block` where XR-RS1's fourth point is met, which already suspends the turn under JSPI, and with a queue of its own per exchange where it is not.

### 8.2 Stages that wait

**The problem.** Jakarta REST's providers are synchronous. On the JVM that is no limit since virtual threads. On Node.js with the JavaScript backend a provider cannot wait, and six of the application's providers do exactly that, because each reaches the database (2.2):

| Extension point | Jakarta REST's form | The counterpart **[P]** | The application uses it to |
|---|---|---|---|
| Request filter | `ContainerRequestFilter.filter(context): Unit` | `AsyncContainerRequestFilter.filter(context): Future[Unit]` | Begin a transaction; admit a gate with the path's entities |
| Response filter | `ContainerResponseFilter.filter(request, response): Unit` | `AsyncContainerResponseFilter`, returning `Future[Unit]` | Flush; later, prepare the Policy's facts for the entity (12.6) |
| Parameter converter | `ParamConverter[T].fromString(value): T` | `AsyncParamConverter[T].fromString(value): Future[T]` | Load an entity by its id |
| Parameter binder (10.7) | `ParameterBinder[T].bind(context): T` | `AsyncParameterBinder[T].bind(context): Future[T]` | Load the target, read the body, prepare the change |
| Body reader | `MessageBodyReader[T].readFrom(…): T` | `AsyncMessageBodyReader[T].readFrom(…): Future[T]` | Let the mapper's resolver load what a document refers to (JM 9.4, A-J10) |
| Writer interceptor | `WriterInterceptor.aroundWriteTo(context): Unit` | `AsyncWriterInterceptor`, whose `context.proceed()` and result are `Future[Unit]` | End the transaction after the body is written |

**The design**, proposed here and decided by the owner **[D]** (ADR-RS05, Q-RS2). Jakarta's traits keep their shape, and each of the six has a counterpart that returns a `Future`, on every platform. A provider implements one of the two. Body writers and exception mappers stay synchronous: a writer turns an object into bytes, and what it may need loaded is loaded in a response filter before it (12.4, 12.6); a mapper turns an exception into a response.

**How the runtime runs them** **[V]** (C37, C38). The plan of 5.5 holds every member in the array of its form, the synchronous or the waiting one, decided at deployment; the pipeline tests an array element for null, never a member's type, and whether a resource method returns a `Future` comes from its signature. The stages follow each other in one method, each entered when the exchange is at it. A synchronous member is called and the method goes on. A member that returns a `Future` that is already complete is continued at once; one that is not records the stage and the position and ends the turn, and the later turn, from the floor's `execute`, enters the same method at that stage. Whether a resource method's plan contains a stage that may wait is known at deployment and stands in the deployment report (9.4).

RS0 measured why it is built so. Written as draft 0.3 described it, a loop over the plan that tested each member's type, the mechanism cost the synchronous path on Node.js with JavaScript a quarter of its throughput (0.72 to 0.77 of the same request without it), past the kill criterion of 18.1: on Scala.js a type test against a trait is a lookup among the class's ancestors, megamorphic in V8, and the loop that called a method per stage cost the rest. Without the type tests the throughput rose to at least 0.86, without the loop to 0.95. What remains is 2 to 5 % on JavaScript and noise on HotSpot, in a native image and on WebAssembly, and the mechanism allocates nothing on any target (B-RS4, R-RS2). RS3 measured it again on the real runtime: with the counterparts in the application the synchronous request takes the time it takes without them on all four targets, JavaScript included, and makes exactly the same bytes (`docs/rs3/report.md` 4).

**Chains.** Reader interceptors and the body reader are one chain, writer interceptors and the writer another: each calls `proceed()` and may act on its return. Where one member waits, `proceed()` cannot hand its result to a synchronous member. The rule, as RS0's client measured it **[V]** (E-RS6, F-RS0-8): a chain with a waiting member runs in its waiting form up to its last waiting member; a synchronous member after that one needs nothing, because nothing it calls waits. A synchronous member before it has to wait inside its own `proceed()`: it is called blocking where the platform can block (the JVM, a native image, WebAssembly with JSPI), and is a deployment problem where it cannot (the JavaScript backend, a browser), found when the client or the application is built. RS0's fourth experiment verified the rule on the server's chains, on four targets **[V]** (C39, A-RS4): a synchronous member's `proceed()` runs the rest of the chain and waits only if its future is not complete; on the JVM that wait needs 8.1's last paragraph (C40). **Reader interceptors have no counterpart** (C41): in a chain whose body reader waits, every reader interceptor comes before it, so it blocks where the platform blocks and is a deployment problem on the JavaScript backend. The application has none.

**As RS3 built it** **[V]** (C97; E-RS12). Stages 1, 3, 5, 6, 9 and 10 have their waiting forms; a plan whose parameters do not wait binds them as RS1 did, and a writer chain that does not wait gets no means to wait, so the synchronous path holds nothing for the mechanism. A list's values that a converter loads are converted together and awaited together; parameters are converted one after another, in their order, so that one request's loads keep their order on one connection (F-RS3-4). A waiting interceptor's `proceed()` called while its `aroundWriteTo` runs, on that thread, runs the rest of the chain at once; called later, from a callback, it queues the rest as a turn of the request's own (8.1). A reader that waits is chosen among the readers by 7.3's rule, as one of them. Whether the platform blocks is the deployment's `blocking` (9.2). What a request keeps while a stage waits, the future, the member it goes on at, the response and its writer chain, an `AsyncResponse`, is a second object, made the first time a stage waits, so that a request that waits for nothing carries none of it and its call is no larger than in a runtime without the counterparts (F-RS3-8). The interleaving test of 18.3 runs two requests through five stages that wait in all 252 orders of their gates.

**What it does not replace.** Direct style on WebAssembly remains the other way (Servlet Q-S1): there a synchronous provider waits as on the JVM, and nothing of this subsection is needed. Which of the two an application on Node.js uses follows the ORM's answer to its Q-O5, which is open; this layer holds under either, as Servlet's three contracts do.

**The client** uses the same mechanism for its two filters and for the interceptors it shares with the server (11.4). A call of the client always ends in a `Future`, so nothing has to be decided there about turns.

### 8.3 Resource methods

| A resource method | JVM | Node.js, JavaScript | Node.js, WebAssembly with JSPI |
|---|---|---|---|
| Returns its result and may block | Yes | Yes, as long as it does not wait | Yes |
| Returns a `Future` | Yes | Yes | Yes |
| Takes a `@Suspended AsyncResponse` | Yes | Yes | Yes |
| Writes a `StreamingOutput` | Each write waits for the client | Written through; Node buffers what the client has not taken, up to the floor's limit (Servlet 7.3) | Each write waits |

An `AsyncResponse` that times out without a handler is answered 503 (7.5, C26). As RS3 built it **[V]** (C95; F-RS3-5): the timeout runs on the floor's clock through the seam's `schedule`, and a handler may set a new one; every answer queues the request's next turn, one given while the method runs too, so that one path serves both cases; the first answer wins, and the callbacks run once the response is written. All resource methods of the application are synchronous (F3; E-RS7) and stay as they are on the JVM. The dependent instances CDI creates for a call are destroyed when a `Future` result completes (CDI 10.6) **(src)**.

### 8.4 Request-bound state

* **The runtime keeps none in a thread-local.** The pipeline carries one request object from stage to stage; RESTEasy's `ResteasyContext` has no counterpart (K2).
* **What application code injects** (`UriInfo`, `HttpHeaders`, `ResourceInfo`, `SecurityContext`) is request-scoped in CDI. The floor binds CDI's contexts around every turn and unbinds them across a suspension (Servlet 7.4, 12.2), so these beans are correct on every platform without anything of this layer's **[V]** (C57).
* **A callback the application registers on a pending future** is another matter **[V]** (C55): under CDI's `Contexts.propagating(ec)` it runs with the contexts of whoever completes the future, because the context is captured when the task is submitted, that is on completion. CDI names the case since its draft 0.39 and offers since 0.40 an execution context that captures when it is made, `Contexts.capturing(ec)` (XR-RS2, met). The guide shows both forms that work: callbacks registered on `Contexts.capturing(ec)` made in the request, and a `Contexts.snapshot()` taken where the callback is registered and run around it.
* **Without CDI** there is no injection into singletons, only `@Context` parameters, which need no binding.
* **Property's batches and the mapper's phase 2 must not contain a suspension point** on Node.js (Servlet XR-S3). The mapper's glue therefore waits before `apply()` and after it, never inside (12.4).

### 8.5 Bodies and streams

* **In.** The body is read whole, up to `maxEntitySize`, before the readers run (7.3). On Servlet's floor the adapter does it in one loop over the servlet's input stream on both engines, a blocking read on the JVM; on Node.js the container has buffered the body before the servlet runs, up to the deployment's `maxEntitySize`, which RS4's bootstrap sets to this layer's limit **[V]** (C63). A parameter typed `InputStream` asks for the stream instead: on the JVM and on WebAssembly it reads as the client sends; on the JavaScript backend it is a stream over the buffered body, and the deployment report says so. As built **[V]** (C98; F-RS3-3): it reads as the client sends where the deployment may block (9.2) and nothing has read the body first, which a form parameter does, and in 1.0 any request filter (C85); since 1.1 only a request filter with `@ReadsEntity` does (7.4; C142); the report's line is `body: read as the client sends` or `body: read whole first; the stream reads memory`. An upload larger than memory allows needs the first two (Servlet 7.3). The application's `UploadBodyReader` is of this kind.
* **Out.** 7.3. The body goes into a buffer of the deployment's threshold, 8192 bytes unless the property `com.anjunar.scalaee.rs.response.buffer` says otherwise. Within it the response is sent whole with `Content-Length`, and a writer that fails still becomes an error response. Past it, a `StreamingOutput` or any writer, the response is committed with its status and headers through the seam's `open`, and the rest goes through the floor's stream; a failure after the commit goes to the floor's report and ends the response unfinished through `abort`. A committed `HEAD` response writes nothing **[V]** (C98; E-RS12).
* **Server-sent events** come after 1.0 **[D]** (Q-RS9); Servlet has what they need (Servlet 10.4).

---

## 9. Deployment

All of this section is **[P]** (ADR-RS06).

### 9.1 Discovery

A REST application is a closed set of resource classes and providers:

* **By discovery**: the classes with `@Path`, the classes with `@Provider`, and the subclasses of `Application`, from Reflection's registry. This is the default, and what the application's CDI extension does by hand today (2.2).
* **By list**: an `Application` subclass whose `classes` returns descriptors, or the builder of 9.2. A list replaces discovery, as in Jakarta REST **(doc)** (E-RS5, M27; Spec 2.3.2).

`@ApplicationPath` on the `Application` subclass gives the prefix. `Application.getSingletons` is not taken over; 4.0 deprecates it **(src)** (K23). No class is found by name, and nothing is read from `META-INF/services`.

### 9.2 Programmatic deployment

```scala
val application = RestApplication.builder
  .discover()                                   // or .resources(descriptors*) and .providers(descriptors*)
  .register(new RequestLogFilter)               // an instance
  .path("/service")
  .property("com.anjunar.scalaee.rs.response.buffer", 64 * 1024)
  .blocking(true)                               // whether the platform may block (8.2); the platform's by default
  .build()                                      // builds and validates the model; throws DeploymentException

application.model                               // 5.4
application.report                              // the routes with their plans, as text
```

`blocking` says whether the platform the application runs on may block: yes on the JVM and in a native image, no on Scala.js unless the floor blocks, as on WebAssembly with JSPI. It decides the problems of 8.2's chains and how an `InputStream` entity reads (8.5) **[V]** (C99). `Feature` and `FeatureContext.register` are kept as the way a library adds its providers; `Configuration` is the read-only view of what was registered.

### 9.3 Instances and lifecycle

The runtime creates nothing itself; an `InstanceFactory` of its SPI does, as in Servlet 8.3:

| | Without CDI | With CDI (12.3) |
|---|---|---|
| A resource class | One instance per request, through its primary constructor, whose parameters are bound like a resource method's (`@PathParam`, `@Context`, …) | A bean. Without a scope of its own, a dependent instance per request **[D]** (Q-RS8) |
| A provider | One instance per application, through a constructor without parameters; or the instance that was registered | A bean, one instance per application |
| Callbacks | None | `@PostConstruct`, `@PreDestroy`, interceptors |

With CDI, RS0 verified the lifecycle on four targets **[V]** (C52, C53). The dependent instance is made at stage 4, after the request filters, through `getReference` with a creational context of its own, and none is made for an aborted request; at stage 11 the creational context is released, which destroys the instance and its dependent objects once, in the request's own turn. A resource class with `@Singleton` is made at its first request and destroyed with the container. The call is a business method invocation through the method's invoker and Reflection's intercepted subclass; a resource class gets no client proxy and no class proxy, which Reflection could not make for a class whose initialiser runs code, and nothing asks for one. A final resource class with an intercepted method is CDI's own problem C125, which `cdiValidate` reports with its remedy; this layer has no rule of its own for it.

There is no injection into fields or setters (10.4). That is the opposite of the specification's portable form, in which fields are injected and constructor injection is optional **(doc)** (E-RS5, S78; Spec 11.2.8), and a recorded difference (18.3, C25).

### 9.4 Validation at deployment

Building the model checks it, and all problems are reported together in one `DeploymentException`, each with the class, the method and, where Reflection has it, the source position:

| Problem | RESTEasy |
|---|---|
| A `@PathParam` names a variable that is not in the method's template | The parameter is `null` at run time |
| A parameter's type has no converter and no binder (7.2) | Fails when the class is registered |
| An entity parameter's type has no body reader for the consumed media types; a result type has no body writer for the produced ones (5.5) | 415 or 500 with the first such request |
| Two resource methods that a request with concrete types reaches with equal keys, so that no client can choose either (6); a tie that only a wildcard leaves is a warning **[V]** (C32) | A warning per request, or a failure with a switch |
| A template or a media type that does not parse; a pattern outside the platform's dialect. A list of media types in one `@Produces` or `@Consumes` string, which Jakarta allows, is split outside quotes first; before RS6 it was refused as one type that does not parse (C123, F-RS6-1) | Fails at registration, or at the first match |
| Two entity parameters; an entity parameter beside `@FormParam` | Fails at registration |
| A resource method that is not public, or generic. Reflection describes a member that is not public only in a class that derives `PrivateAccess`; in any other class such a method is not seen and the class deploys without it **[V]** (C74; RR-RS3) | Ignored, or fails |
| A provider class that implements no provider trait; a `DynamicFeature` that registers what is neither a filter nor an interceptor (Spec 6.5.3). A `@NameBinding` annotation that binds nothing is a warning, since the application works without the idle provider, and the report lists it among the providers that never run **[V]** (C89; F-RS2-9) | Ignored |
| `@Context` on a field or a setter, a setter being a method without an HTTP method that carries a binding annotation (C75); a `val` with a parameter annotation (7.2) | Works by reflection |
| `@Context` on a provider's field or setter: a provider is made once, so nothing per request can be injected into it; its method's context gives the request's context types, CDI's `@Inject` its dependencies. Since 1.1; in 1.0 the annotation was ignored without a word **[V]** (C146; the stack's A-RS5; DR-41) | Injects a proxy that reaches the current request |
| A sub-resource locator (after 1.0, Q-RS9) | Supported |
| A synchronous writer interceptor before one that waits, or a reader interceptor before a reader that waits, where the deployment says the platform cannot block (8.2, 9.2) | — |
| A member that waits in a `@BeanParam`, or a constructor's parameter that waits: a bean and a resource instance are made without waiting (9.3) | — |
| `@Suspended` on a parameter that is not an `AsyncResponse`, on a method that returns something, or twice (7.5) | Ignored, or fails at the first request |
| A member that carries an HTTP method or `@Path` and has no parameter list, which Reflection takes for a property **[V]** (C99; F-RS3-1) | — |

With CDI the same problems are CDI's **definition errors**, and `cdiValidate` runs the bootstrap at build time (CDI 12.5): a wrong path parameter fails the build of the application's module (12.3). A resource class's problems go on its bean, through `ProcessBean.addDefinitionError`, and the deployment's problems that belong to no one class through `AfterBeanDiscovery.addDefinitionError`. So they come in one build with CDI's own, on the line that declares the resource class, on the JVM and on Scala.js **[V]** (C54). Added as deployment problems instead, in `AfterDeploymentValidation`, they would appear only when CDI had found no definition error of its own, and on the extension rather than on the class. The application can add checks of its own over the model, such as "every resource method carries one policy annotation", as a `ModelValidator` provider; the mapper's glue checks its views that way **[V]** (C44).

The **deployment report** lists each route with its HTTP method, template, media types, parameter sources, filters and interceptors in order, the instance's lifecycle, and which of its stages may wait, in their order, each waiting member marked **[V]** (C99); then the warnings of 6, the ties a wildcard leaves and the templates that shadow others. RS1 tests every row of this table but the two that need providers, a `@NameBinding` that binds nothing (RS2) and a synchronous interceptor in a chain that waits (RS3), each as a class of its own with its message **[V]** (E-RS10). RS2 adds the first, and the report's filters, interceptors and priorities per route **[V]** (E-RS11). RS3 adds the second and the rows after it **[V]** (E-RS12).

### 9.5 The floor

The runtime meets its server through one internal seam, as RESTEasy's core does through `HttpRequest` and `HttpResponse` **(src)** (K18):

```scala
package com.anjunar.scalaee.rs.runtime.spi

trait RestExchange:                           // one request, as the floor gives it
  def method: String
  def rawPath: String                         // below the application's path, not decoded, without the query
  def rawQuery: Option[String]
  def baseUri: URI
  def headers: Map[String, Seq[String]]
  def canBlock: Boolean
  def body: RequestBody                       // whole, up to a limit, as a Future; or a stream where canBlock
  def response: ResponseSink                  // status, headers, bytes; or open, a stream, the end, abort
  def execute(task: () => Unit): Unit         // a later turn on the request's execution; a function the floor queues
  def block[T](future: Future[T]): T          // where canBlock: waits, the request's queued turns running meanwhile
  def schedule(millis: Long, task: () => Unit): () => Unit   // a timer whose task is a turn; gives its cancel
  def attribute[T](key: ExchangeKey[T]): Option[T]   // what the floor carries: its request, the security seam, its attributes
  def report(cause: Throwable): Unit          // what no mapper answered (7.6), for the floor's error report
```

**The servlet adapter** (ADR-RS01). That the floor is the servlet container is decided **[D]** (Q-RS1); the adapter's shape is **[P]**, and RS0 built it in 115 lines on Servlet's S5 **[V]** (E-RS8, experiment 6). `scala-ee-jax-rs-servlet` has one servlet, `RestServlet`, in the role of RESTEasy's `HttpServlet30Dispatcher` **(src)** (K17), asynchronous:

* **Registration** is explicit **[V]** (C104): `RestServlet.info(application, options)` maps the one servlet, asynchronous, to `@ApplicationPath` + `/*`, and `RestServlet.initializer(application, options)` wraps it in a `ServletContainerInitializer` for a deployment that takes initializers. There is no servlet named after the `Application` subclass, no `web.xml` and no class named in a string, which is what replaces the specification's pluggability in a servlet container **(doc)** (E-RS5, S27; Spec 2.3.2; C21). Draft 0.7 had the adapter register itself from an initializer found as Reflection's subtype (Servlet 11.3); RS4 left that out: such an initializer would build an application of its own without CDI's instances, and where CDI's module registers too, the order of the initializers would decide which one serves.
* **The path.** The path below the prefix is taken from the request URI as sent, with the context path and the mapping's pattern; a request whose prefix is written with escapes reaches the servlet and gets 404 from the adapter, as from RESTEasy **[V]** (C62). An encoded `/` in a path never arrives: Servlet's core answers 400 before any servlet, so a path parameter cannot carry a `/` on this floor, where on Undertow it can **[V]** (C61). Servlet's answer to XR-RS1's fifth point is an option, `ServerOptions.AllowEncodedSlash`, off by default: with it on, the `%2F` reaches the servlet and a path parameter binds `a/b`, as on Undertow **[V]** (C125).
* **The body.** The adapter reads it in one loop over the input stream, up to the layer's limit and 413 beyond, on both engines **[V]** (C63). RS0's adapter read even an absent body and compared each header name with `equalsIgnoreCase`, which cost 2.8 µs of a request on Node.js; RS4's reads a body only when the request has one, into an array of its length, and compares header names without it (C70).
* **A result that waits** ends the servlet's turn with `startAsync()`; stages 8 to 11 run in a turn of the request's own through `AsyncContext.start`, which writes and calls `complete()`. On the JVM the adapter holds a continuation that arrives before `startAsync` has been called until it has **[V]** (C64). Servlet's `completeWith` would complete after the future and not run the stages in a turn of the request (8.1). A request whose plan cannot wait is answered within `service`.
* **`HEAD`** answered by a `GET` method relies on the container to drop the body, which both engines do **[V]** (C65). **[V]** (C107, F-RS4-8, fixed after RS4) Its `Content-Length` is the `GET`'s: the adapter declares the length of the body it would send and, for a `HEAD`, commits the head with it (`flushBuffer`), since the runtime gives a `HEAD` no body and would otherwise commit a length of 0. `servletCheck` shows the same length for `HEAD` and `GET` on the JVM and on Node.js.
* **Turns, timers and failures** as RS4 built them **[V]** (C104, E-RS13): a queue of turns of the adapter's own per exchange (XR-RS1's fourth point), drained by the turn that runs or by one turn asked for with `AsyncContext.start`, with Servlet's asynchronous timeout off, since the runtime owns `AsyncResponse`'s; `block` on the exchange's monitor on the JVM and with JSPI on WebAssembly; timers on the request's own scheduler, `ServletRequest.scheduler`, which the test kit's manual clock drives, replaceable through `RestServletOptions.timers` (F-RS4-3, C110); `abort` thrown from the turn that fails, in which Servlet closes the connection in every turn, so that the client sees the response cut (F-RS4-2, C111); 413 above `maxBodySize`, 10 MiB by default; the security context from Servlet's authentication: its principal, `isUserInRole`, its scheme (F-RS4-5, C112); a client that goes away while a request is suspended: Servlet's `onError` with `ClientAbortException`, on which the runtime calls the `ConnectionCallback`s and ends the request at stage 11 (F-RS4-11, C113). **[V]** (E-RS14)
* The servlet request is an attribute of the exchange and injectable (12.2).
* **The request's properties** are the servlet request's attributes since 1.1, as the specification says of a Servlet container (Spec 6.2, `ContainerRequestContext.getProperty`) and as RESTEasy 7.0.5 does **(src)** (its `PreMatchContainerRequestContext` asks `HttpServletInputMessage.getAttribute`): the adapter gives the runtime `ExchangeKey.Attributes`, a `RequestAttributes` over the servlet request, and the properties of the request's filters and interceptors read and write through it, so that a servlet filter in front of the REST servlet and a REST filter or interceptor see what the other sets. Without that key, as on the in-memory floor, the runtime keeps a map of the request's own. A property set to `null` is removed on every floor, as the specification says **[V]** (C153; F-ORS-1, from the ORM's `scala-ee-orm-rs`; `servletCheck`'s scenario `servlet-properties`, with a servlet filter and a request attribute listener, on four hosts).

**The in-memory floor** is the runtime's own (`runtime.memory`), the test kit's floor (12.3, 18.3). Since 1.1 it runs each turn of a request through a `TurnScope` it is given, `TurnScope.Plain` by default; the CDI module's `RestCdi.turns` binds CDI's request context around them as Servlet's CDI module does on the container's floor **[V]** (C151; 12.3).

**Why the servlet container first.** The application runs RESTEasy in a servlet deployment beside three servlets and Weld's listener (K17), and injects the servlet request in 37 files (Servlet E-S1). CDI's request and session contexts are driven by Servlet's CDI module (Servlet 12.2), and a REST layer on the core alone would have to drive them a second time. Servlet waited for a REST spike on its container before it froze its API (Servlet R-S8); RS0's experiment 6 was that spike, and found its prototype on the container at parity with RESTEasy on Undertow (B-RS1). The seam keeps the other floor possible: an adapter on `scala-ee-http` is a second implementation of `RestExchange` and no change of the runtime.

**Starting.** With CDI, `main` is one line, `SeContainerInitializer().initialize()`: Servlet's CDI module starts the server at `Startup` (Servlet 12.2, Q-S10, on by default), and this module's `DeploymentCustomizer`, a synthetic singleton, adds the REST servlet of the deployed application, with the options of a `RestServletOptions` bean where there is one **[V]** (C109, E-RS14). An application that builds its server by hand produces `ServerStartup.Disabled` and registers the servlet itself, `RestCdi(container).install(ServletCdi(container).install(info))`, as the CDI program does (C104). Without CDI, `SeBootstrap.start(application, configuration)`, Jakarta REST's name for it, builds a server and a deployment with the one servlet and returns when it listens; it is the successor of RESTEasy's embedded server, which the application starts today (F11).

---

## 10. Public API: Jakarta REST in Scala types

All of this section is **[P]** (ADR-RS07). The rule is CDI's and Servlet's (CDI 11, Servlet 11): same names in the same roles, Scala types, legacy removed.

### 10.1 Type mapping

| Jakarta REST (Java) | Scala EE JAX-RS | Reason |
|---|---|---|
| `null` for "absent" (`getHeaderString`, `getMediaType`, `getLanguage`, `getEntity`, a parameter that was not sent) | `Option` | No nulls in the API |
| `List`, `Set`, `Map`, and a `MultivaluedMap<String, String>` that is only read (`getQueryParameters`, `getPathParameters`, `getRequestHeaders`) | `Seq`, `Set`, `Map[String, Seq[String]]` | Scala collections, as Servlet 11.1 |
| A `MultivaluedMap` that is written to (a response's headers, `Form`) | `MultivaluedMap[K, V]`, a small mutable class of the API: `add`, `putSingle`, `getFirst: Option[V]`, `apply(key): Seq[V]`; header names compare without case | The name a JAX-RS developer types; Scala's library has nothing with these semantics |
| Getters without parameters, setters | Members and assignable members: `requestContext.method`, `responseContext.status = 404`. Getters with parameters keep their names: `getHeaderString(name)` | Decided for Servlet (Q-S8) and for this project **[D]** (Q-RS6) |
| `Class<?> type, Type genericType, Annotation[] annotations`, side by side in readers, writers, converter providers and interceptor contexts | `tpe: Type, annotations: Seq[Annotation]`, Reflection's | One description of a type (3.3) |
| `GenericEntity<T>`, subclassed anonymously to capture `T`; `GenericType<T>` | `GenericEntity[T](entity)(using TypeToken[T])`; `TypeToken[T]` | No reflection on a superclass's type argument |
| `Class<T>` for a resource or a provider (`Application.getClasses`, `register(Class)`, `UriBuilder.fromResource`, `ResourceInfo.getResourceClass`) | `ClassDescriptor[T]` | As CDI 11.1 |
| `java.lang.reflect.Method` (`ResourceInfo.getResourceMethod`, `UriBuilder.path(Method)`) | Reflection's `Method[?]` | |
| `CompletionStage<T>` | `Future[T]` | Scala's type, on every platform. A callback registered on a pending future runs with the contexts of whoever completes it, unless a snapshot is taken (8.4, C55) |
| `AsyncResponse`, `CompletionCallback`, `TimeoutHandler`, `TimeUnit` | Kept by name; durations are `FiniteDuration` | |
| `java.util.Locale` | `LanguageTag` | `Locale` does not link on Scala.js without a further library (Servlet 11.1); XR-RS1 |
| `java.util.Date` (`lastModified`, `expires`, `evaluatePreconditions`, a cookie's expiry) | Epoch milliseconds, `Long`, as the Servlet API's date headers | No `java.time` in shared code (Servlet 5.2) |
| `java.security.Principal` | `UserPrincipal` | Servlet 11.1; XR-RS1 |
| `java.net.URI`, `InputStream`, `OutputStream` | Kept | In Scala.js's library **[V]** (A-RS5; the streams, Servlet E-S5) |
| Annotation arrays: `@Produces({"a", "b"})` | A repeated parameter: `@Produces("a", "b")` | Reflection's annotation model |
| `RuntimeDelegate`, `HeaderDelegate`, `valueOf` and `toString` through them **(src)** (K22) | Gone. `MediaType.parse(text)`, `mediaType.render`; `toString` is for people | A complete API (3.3); 4.0 deprecates those `valueOf` and `toString` itself (K23) |
| `Response.Status`, `Response.Status.Family` | Scala enums | |
| `@Priority` of `jakarta.annotation` | `Priority` of `scala-ee-annotation`, the one CDI uses **(src)** | One annotation in the family |
| Checked `IOException` in readers and writers | Unchecked | Scala has no checked exceptions |

### 10.2 Annotations

`@Path(value)`; `@GET`, `@POST`, `@PUT`, `@DELETE`, `@PATCH`, `@HEAD`, `@OPTIONS`, each carrying `@HttpMethod(name)`, which an application may put on an annotation of its own; `@Consumes(values*)`, `@Produces(values*)`; `@PathParam`, `@QueryParam`, `@HeaderParam`, `@CookieParam`, `@MatrixParam`, `@FormParam`, each with an optional name **[D]** (Q-RS13); `@BeanParam`; `@DefaultValue(value)`; `@Encoded`; `@Context`, on a resource method's parameters **[D]** (Q-RS7); `@Suspended`; `@ApplicationPath(value)`; `@Provider`; `@PreMatching`; `@NameBinding`; `@ConstrainedTo(runtimeType)`, which keeps a provider to the server or to the client. All are Scala annotation classes with `@reflect`, so that their carriers are roots under `reflectionScope := Annotated` (Refl. guide 2).

One annotation is not Jakarta's: `@RestClient`, which marks a trait as the description of a remote service (11.3). It carries Reflection's `@proxied` directive besides `@reflect`, so that the build writes the trait's proxy shape (K31).

### 10.3 Traits and classes

| Name | Role | Notes |
|---|---|---|
| `Application`, `Configuration`, `Feature`, `FeatureContext`, `DynamicFeature` | 9.1, 9.2, 7.4 | |
| `Response`, `Response.ResponseBuilder`, `Response.Status` | 7.5 | Immutable once built; the builder as in Jakarta |
| `MediaType`, `Variant`, `EntityTag`, `CacheControl`, `Cookie`, `NewCookie`, `Link`, `PathSegment`, `Form` | Value types | Case classes or final classes with builders; they parse and render themselves |
| `UriInfo`, `UriBuilder`, `HttpHeaders`, `Request`, `SecurityContext` | Context types | Traits, so that CDI can put them behind client proxies (12.3); described where they are declared, through an annotation that carries `@reflect`, so that those proxies can be generated **[V]** (C56) |
| `ContainerRequestContext`, `ContainerResponseContext`, `ContainerRequestFilter`, `ContainerResponseFilter`, `ResourceInfo` | 7.4 | With the counterparts of 8.2 |
| `MessageBodyReader[T]`, `MessageBodyWriter[T]`, `ReaderInterceptor`, `WriterInterceptor` and their contexts | 7.3 | |
| `ExceptionMapper[E]` | 7.6 | |
| `ParamConverter[T]`, `ParamConverterProvider`, `ParameterBinder[T]` | 7.2, 10.7 | `ParamConverter.toString` is what the client uses for a parameter (11.3) |
| `AsyncResponse`, `CompletionCallback`, `TimeoutHandler`, `StreamingOutput` | 7.5, 8.3 | |
| `Providers` | Lookup of readers, writers and mappers by an application's provider | Read-only |
| `SeBootstrap` | 9.5 | In the servlet adapter's module |
| `Client`, `WebTarget`, `Invocation`, `Invocation.Builder`, `SyncInvoker`, `RxInvoker`, `Entity`, `ClientRequestContext`, `ClientResponseContext`, `ClientRequestFilter`, `ClientResponseFilter`, `ResponseProcessingException` | 11.2 | In the package `…rs.client`, as in Jakarta; with the counterparts of 8.2 for the two filters |
| `RuntimeType`, `Configurable[C]` | 11.2, 11.6 | `SERVER` and `CLIENT`; what `Client`, `WebTarget` and `FeatureContext` share for `register` and `property` |
| `Cancellation`, `RestClient` | 11.3, 11.4 | Not Jakarta's |
| `ClientBuilder` | 11.2 | In the client's module, as `SeBootstrap` is in the adapter's: an entry point is a class of an implementation, and nothing is looked up |

### 10.4 Legacy removed

| Not in Scala EE JAX-RS | Why |
|---|---|
| `@Context` on fields and setters; injection of parameter annotations into fields | Injection is CDI's (12.3), through the constructor only, which is a recorded difference (9.3, C25); since 1.1 the annotation on a provider's member is a deployment problem, where 1.0 ignored it (9.4, C146); Jakarta REST itself announces the end of `@Context` **(src)** (K20, K25) **(doc)** (E-RS5, S81; Spec 1.1.1) |
| `ContextResolver` | A bean does it; 4.0 announces its end and 5.0 plans to deprecate it **(doc)** (E-RS5, S81; K25) |
| `Application.getSingletons` | Deprecated in 4.0 **(src)** (K23) |
| `RuntimeDelegate` and the service lookups of the API | 10.1 |
| JAXB, `Source`, `DataSource`, `File` and image providers; the `application/xml` constants as defaults | N-RS2; no file system in shared code |
| EJB and managed-bean integration, `@ManagedAsync`-style executors | No such thing in the family |
| `SecurityContext`'s authentication schemes as constants of the container, `@RolesAllowed` | Q-RS10 |
| `Link.JaxbLink` and the XML adapters | JAXB |
| `MediaType`'s members that 4.0 marks for removal **(src)** (K23) | Removed there next |
| Sub-resource locators, `ResourceContext`, `Sse` and its types, `EntityPart` | After 1.0 **[D]** (Q-RS9) |
| Of the client API: `AsyncInvoker`, `InvocationCallback`, `CompletionStageRxInvoker`, `RxInvokerProvider`, the executor services and the SSL settings of `ClientBuilder` | `rx()` returns a `Future` and is the one asynchronous form (11.2); TLS is the engine's (11.4) |

### 10.5 An example from end to end

```scala
import com.anjunar.scalaee.rs.*, core.*
import com.anjunar.scalaee.rs.json.mapper.UseView

@Path("/blog/posts")
final class BlogPostController(process: BlogPostProcess):       // the primary constructor is the injection point (CDI 6)

  @GET @Path("/{id}") @Produces("application/json") @Public @UseView(BlogPost.full)
  def read(@PathParam("id") post: BlogPost): BlogPost = process.read(post)    // the entity is loaded by a converter (12.4)

  @GET @Produces("application/json") @Public @UseView(BlogPost.list)
  def list(@QueryParam @DefaultValue("20") limit: Int, @QueryParam tag: Option[String]): Seq[BlogPost] =
    process.list(limit, tag)                                    // the names default to "limit" and "tag" (Q-RS13)

  @PUT @Path("/{id}") @Consumes("application/json") @Produces("application/json") @UseView(BlogPost.full)
  def update(@PathParam("id") change: PreparedChange[BlogPost]): BlogPost = process.update(change)

object Main:
  def main(args: Array[String]): Unit =
    SeContainerInitializer.newInstance().initialize()           // CDI starts; the server is deployed and serves (9.5)
```

Against the application's source today, a resource class loses `Array(…)` in `@Produces`, may lose the repeated names of its parameters, and names an object that holds a view where it named an entity graph by a string (12.4; `BlogPost.full` is such an object in the companion, not a `val`, F-RS0-1). `@Public` is the application's annotation, unchanged. This program is the same source on the JVM and in a native image; on Node.js it is, if what `process` does can run there (8.3).

### 10.6 Exceptions

`WebApplicationException` with its response, and Jakarta's subclasses by their names: `BadRequestException`, `NotAuthorizedException`, `ForbiddenException`, `NotFoundException`, `NotAllowedException`, `NotAcceptableException`, `NotSupportedException`, `InternalServerErrorException`, `ServiceUnavailableException`, with `ClientErrorException`, `ServerErrorException` and `RedirectionException` above them. `ProcessingException` for failures of the runtime itself. `DeploymentException` with the collected problems of 9.4, the name Servlet uses (Servlet 11.6). The client throws the same classes for the statuses it receives (11.3), and `ResponseProcessingException` when a response arrived and could not be read.

### 10.7 What is added to Jakarta REST

Jakarta's API is taken over smaller than it is (10.4) and extended in five places on the server's side; what the client adds is in 11.3 and 11.4. Each addition answers something the application built around RESTEasy (2.2), and each has a counterpart in RESTEasy's own API, which shows that the gap is not this application's alone. All are **[P]**.

| Addition | What it is | The application's version today | RESTEasy's counterpart **(src)** |
|---|---|---|---|
| The public resource model (5) | `ResourceModel`, `ResourceMethod`, `ResourceParameter` as values; `ResourceInfo.resource` | `RestEndpoint`, `LinkBuilder`, `RestActions` | `spi.metadata` (K7), internal in practice |
| Parameter binders (7.2) | `ParameterBinder[T]`: a provider that supplies a parameter from the whole request, chosen by the parameter's type and annotations, with the bound path values and the entity's bytes at hand | `PreparedChangeParamConverterProvider`, which reads the body in a parameter converter | `ContextInjector` (K12) |
| Counterparts that wait (8.2) | `Async…` forms of six extension points | A blocked thread | `SuspendableContainerRequestContext`, `CompletionStage` arguments (K5, K12) |
| Validation and report (9.4) | Problems at deployment; with CDI at build time; `ModelValidator` for an application's own rules | Tests of the application over its controllers | `resteasy.fail.fast.on.multiple.resources.matching`, for one of the problems |
| A parameter's name from its declaration (7.2) | `@PathParam id: UUID` | — | `org.jboss.resteasy.annotations.jaxrs.PathParam` (K16) |

RS0's mapper glue used two of them as planned, binders for `PreparedChange[T]` and a `ModelValidator` for its views, and needed nothing else of the runtime **[V]** (C44).

Two further things are wanted by the application. They were experimental **[E]** until the pilot (RS7), which carried both unchanged; they are part of the frozen API **[V]** (C133; `docs/rs7/report.md` 3):

* **Calling a resource method outside HTTP.** `application.invoker(resourceMethod)` creates the instance as a request would, takes arguments by position and returns the method's result, through the same dispatcher or CDI invoker and so with the same interceptors, and without matching, filters and entity providers. It is what the application's MCP tools need of `RestActions` (2.2). What a call outside a request means for request-scoped beans was the open part (A-RS7). RS5 built it as a prototype **[V]** (C120, E-RS15): `ResourceInvoker.invoke(args*)` with stage 6 and without exception mappers, so an exception reaches the caller and a `Future` stays one; the instance is the instance factory's, with CDI the bean, else the class's constructor where it takes nothing from a request; one that does is an `IllegalStateException` that says so (F-RS5-9).
* **Typed links.** `Links.to[BlogPostController](_.read(post))`: a macro of this project that turns a method reference into the model's `ResourceMethod` and the argument expressions, and expands the template at run time. It replaces the application's `LinkBuilder` macro and its lookup by `Class.forName`. Whether a link is offered at all, by what the caller may do, stays the application's (12.8). RS5 built it as a prototype **[V]** (C120, E-RS15): `application.link(Links.to[C](_.m(args)))` gives a `Link` with the HTTP method, the address under the application's path and the `ResourceMethod`, whose annotations carry the policy; path and query values, a bean parameter's among them, become text through their parameter's converter, so an entity becomes the id its loader gives; a variable that a bound parameter reads, such as a prepared change's target, is given with `.variable("id", post)`. RS7's pilot used both on the application's case: an MCP tool calls its resource method through the invoker in the MCP request's contexts and asks the method's own policy; outside every request the caller activates a request context through CDI, in which the REST request's own beans say that there is no request (F-RS7-3); the platform's `LinkBuilder` becomes 46 lines over `Links.to`, its helper `inline` (F-RS7-4). Both are API since RS7, as Q-RS16 decided (C133).

---

## 11. The client

**[R]** The owner's word of 2026-12-06, given while scalajs-ui 2.0 was planned: the browser side uses five members of Scala EE, the fifth of them a "jax-rs-client" (E-RS3, part 1). It was passed on as: a JAX-RS client fit for Scala.js and for browsers, after the Jakarta REST client API. So the client is a second product of this project and not a question. The architecture of scalajs-ui 2.0, written the same day, says what its first user needs of it: nine points (scalajs-ui 9.2, XR-U5), which 12.9 answers one by one. That user is now Scala EE UI's browser module, whose `scala-ee-ui-rest` stands on the client on the JVM and on Scala.js (UI Q-UI1, 5.1, 11.4). How the client is built is this section's proposal **[P]** (ADR-RS12, ADR-RS13). When it is built the owner has decided: first, before the server **[D]** (Q-RS4, E-RS4), and as far as Scala EE UI needs it (E-RS4, section 5).

**What CL1 and CL2 have built** **[V]** (E-RS9): the fluent API with `rx()`, and the synchronous invoker where the platform can block; filters and writer interceptors with their waiting counterparts; cancellation, timeouts and forms; proxies over `@RestClient` traits, planned and checked when the proxy is made; the engines on `fetch`, with JSPI on WebAssembly, and on the JDK's client; `-json`, and of `-json-mapper` the client's half (`JsonMapperFeature`, `mergeInto`). Nineteen conformance scenarios, ported from RS0's experiment 8 with forms added, give the logs of their golden files on HotSpot, in a native image, on Node.js with both backends and in headless Chromium. **What RS5 has built of the client** **[V]** (C121, E-RS15): the client's CDI module (11.7), `@UseView` on a trait's method and `Problems` read back (11.6), the comparison of a trait with the server's model (11.3). **Not built**: the browser's own types as entities and upload progress (11.4), the comparison with RESTEasy's proxies (18.3). They come when Scala EE UI's REST phase needs them (18.2).

### 11.1 Starting point

**On the JVM** the application calls nine outside APIs through RESTEasy's client and its proxies **[V]** (E-RS3, F13):

```scala
@Path("/api/chat")
trait OllamaChatApi {
  @POST @Consumes(Array("application/json")) @Produces(Array("application/json"))
  def chat(@HeaderParam("Authorization") authorization: String, request: OllamaChatRequest): Response
}

private lazy val ollama = target.proxy(classOf[OllamaChatApi])
```

**In the browser** it has nothing of the kind and writes the same contract by hand **[V]** (F14 to F18): one wrapper of `fetch`, `HttpJson`, with 106 call sites in 42 files, and 25 classes like this one, with the path literal `"/service/` in 106 files:

```scala
final class HttpGalleryService {
  private val base = "/service/gallery"
  private def encode(value: String): String = js.URIUtils.encodeURIComponent(value)

  def picture(id: String): Future[GalleryImage] =
    HttpJson.getMapped[GalleryData](s"$base/${encode(id)}").map(_.data)

  def delete(item: GalleryImage): Future[Unit] =
    HttpJson.request(s"$base/${encode(item.id.get)}", "DELETE").map(_ => ())
}
```

The path is a string put together and encoded by hand, the HTTP method is a string, the type of the answer is named at the call, and nothing compares any of it with the resource method on the server.

| The model **(src)** | What it shows | Here |
|---|---|---|
| Jakarta REST's client API, 18 files (K28) | `ClientBuilder`, `Client`, `WebTarget`, `Invocation.Builder`; three invokers with the same 25 methods, of which one blocks, one returns a `java.util.concurrent.Future` and one a `CompletionStage`; `Entity`; request and response filters with their contexts | The names and roles (11.2). One type for a result that comes later, `Future` |
| RESTEasy's proxies (K29) | `ProxyBuilder` makes a `java.lang.reflect.Proxy` over an interface. For each method an invoker is built once, with one processor per parameter and an extractor for the result type. A status outside 2xx becomes the exception of that status | The same structure over Reflection's target-less proxies (11.3) |
| RESTEasy's engines (K30) | `ClientHttpEngine.invoke` blocks a thread; the asynchronous engine is an extension of it; Apache's client is the default | An engine returns a `Future`: `fetch`, or the JDK's client (11.4) |
| RESTEasy's modules (K30) | `resteasy-client` requires `resteasy-core`: a client carries the server's dispatcher, registry and providers | A common module below both sides (4.1); a browser program links no server |

### 11.2 The API

The package `com.anjunar.scalaee.rs.client` of the API artifact, by Jakarta's names. The type mapping of 10.1 applies, and besides it:

| Jakarta REST (Java) **(src)** (K28) | Scala EE JAX-RS | Reason |
|---|---|---|
| `ClientBuilder.newBuilder()` and `newClient()`, which find the implementation by a service lookup | `ClientBuilder` is a class of the client's module, as `SeBootstrap` is of the adapter's (10.3) | Nothing is looked up by name (3.3) |
| `rx()`, which gives a `CompletionStageRxInvoker` | `rx()` gives the invoker whose methods return a `Future`: `rx().get[T]` | 10.1. The form that works on every platform |
| `SyncInvoker`: `get()`, `post(entity)` and the others on `Invocation.Builder`, which block | Kept, for the platforms that can block (11.4) | Jakarta's shape, and the JVM's callers of today (F13); decided **[D]** (Q-RS17) |
| `async()` with `AsyncInvoker`, `java.util.concurrent.Future` and `InvocationCallback` | Gone | A Scala `Future` has callbacks; the Java one can only be blocked on |
| `RxInvokerProvider`, `rx(Class)` | Gone | One result type |
| `get(Class<T>)`, `get(GenericType<T>)`, `Response.readEntity(Class<T>)` | `get[T]`, `readEntity[T]`, with the `TypeToken[T]` the compiler gives | 10.1 |
| `Entity.entity(value, mediaType)`, `Entity.json(value)`, `Entity.form(form)` | Kept; the entity's type is captured as a `Type` | |
| `connectTimeout(long, TimeUnit)`, `readTimeout` | With a `FiniteDuration` | 10.1 |
| `sslContext`, `keyStore`, `trustStore`, `hostnameVerifier` | Options of the JVM's engine, not of the shared builder | A browser has none of them |
| `executorService`, `scheduledExecutorService` | Gone | This layer owns no pool (8.1) |
| `Client.target(Link)`, `Client.invocation(Link)` | Kept | The application's frontend moves along links the server sends (F16) |
| `ClientRequestFilter`, `ClientResponseFilter` and their contexts | Kept, each with a counterpart that returns a `Future`, by the mechanism of 8.2 | A filter that renews a token has to wait for it |
| `@ConstrainedTo(RuntimeType.CLIENT)`, `Configuration.runtimeType` | Kept | One feature can be registered on both sides and add to each what belongs there (12.4) |

**Since 1.1** **[V]** (C147, C148; E-RS18), the stack's A-RS3: `ClientBuilder.connectTimeout(d)`, `proxy(host, port)` and `maxResponseBytes(n)`; `Client.close()`, after which `target` and a call that has not begun fail with an `IllegalStateException`, and which closes the engine the client made itself but not one a program gave it; `Client.target(Link)` and `invocation(Link)`, with the API's `core.Link` (RFC 8288: its URI, relation types, title, media type and other parameters, parsed and rendered), `Response.links` and `link(rel)` on a received response and `ResponseBuilder.links` on the server's. In 1.0 the row above said kept, and neither was built (12.9). A proxy is the JDK's engine's alone: a client with one on the `fetch` engine is not built, a problem that says a browser uses its own settings and Node.js its environment.


```scala
val client = ClientBuilder.newBuilder
  .readTimeout(10.seconds)
  .register(JsonMapperFeature(JsonMapper.permitAll))        // scala-ee-jax-rs-json-mapper (12.4)
  .build()

val posts: Future[Seq[BlogPost]] =
  client.target("/service/blog/posts").queryParam("limit", 20)
    .request("application/json")
    .rx().get[Seq[BlogPost]]
```

### 11.3 Proxies over annotated traits

Proxies are RESTEasy's addition to Jakarta REST, and the only form in which the application uses a client (F13). MicroProfile Rest Client made a specification of the idea **(doc)** (E-RS5, M3; MP 4.0), which RS0's survey read for its names and for what it adds (E-RS5, MP1 to MP22): what it has beyond this section is left out or a candidate for later (17.3.5, Q-RS18). Proxies are also what replaces the 25 hand-written classes of the frontend:

```scala
@RestClient @Path("/blog/posts")
trait BlogPostApi:
  @GET @Path("/{id}") @Produces("application/json")
  def read(@PathParam id: String): Future[BlogPost]

  @GET @Produces("application/json")
  def list(@QueryParam limit: Int, @QueryParam tag: Option[String]): Future[Seq[BlogPost]]

  @PUT @Path("/{id}") @Consumes("application/json") @Produces("application/json")
  def update(@PathParam id: String, post: BlogPost): Future[BlogPost]

  @DELETE @Path("/{id}")
  def delete(@PathParam id: String): Future[Unit]

val api = client.target("/service").proxy[BlogPostApi]
api.read("4711")                                            // GET /service/blog/posts/4711
```

* **How a proxy is made.** `@RestClient` is an annotation of this project whose class carries Reflection's directives `@reflect` and `@proxied`. A trait that carries it is described, and the generator writes its proxy shape at build time **(doc)** (Refl. guide for framework authors, 2 and 4). `proxy[T]` takes the shape from the registry and creates a target-less proxy, whose handler receives the member and the arguments of every call, which is the use that guide names for it. Where RESTEasy calls `java.lang.reflect.Proxy` **(src)** (K29), nothing is generated at run time here **[V]** (A-RS13, F-RS0-7). The specification's rule on annotation inheritance holds for traits: the `@Path` and `@RestClient` of a parent trait do not count for a child (5.3).
* **One plan per method**, made when the proxy is created, as RESTEasy's `ClientInvoker` is **(src)** (K29) and as the server's plan is (5.5): the template of the trait and of the method; for each parameter its source, in the model's own terms (`ParameterSource`, 5.1), and its conversion to a string, which is the inverse of 7.2 (a `ParamConverter`'s `toString`, the built-in types, an empty `Option` left out, a collection repeated); as built in 1.0 only `String`, `Int`, `Long`, `Boolean` and `UUID`, alone, in an `Option` or in a `Seq`, and any other type was a problem; since 1.1 a client's registered `ParamConverterProvider`s come first, then the built-in types and an enum's case name, also inside `java.util.Optional` and the `java.util` collections, and a type none of them converts is a problem when the proxy is created, which names `ParamConverterProvider` **[V]** (C149; the stack's A-RS3; DR-42); the entity parameter with its body writer, or the `@FormParam` parameters, which together make a form entity as in the application's OAuth calls (F13); `@MatrixParam` on the path's last segment, as `UriBuilder.matrixParam` puts it; `@CookieParam` in one `Cookie` header, a value RFC 6265 can carry or a failure of the call (C124); `Accept` from `@Produces` and `Content-Type` from the first of `@Consumes`, JSON for an entity where the method names none, a list in one string split as on the server (C123); the body reader of the result type. A value is encoded as a whole: every character outside RFC 3986's unreserved ones, so a path parameter is one segment and a `/` in it is `%2F` (DR-32). A call fills in values and does no lookup by class.
* **Bean parameters** (since 1.1, the stack plan's A-RS9; C156). A `@BeanParam` is sent as its parts, as the server binds them (7.2): the primary constructor's parameters and the members that carry a parameter annotation, a nested bean's too, each read from the bean by the property of its name, as a typed link reads them (10.7). A constructor's parameter is read only where it is a `val`. A bean that is `null` sends none of its parts. The parts are planned with the method, so their problems are the method's **[V]** (`proxy-beans`, five hosts). RESTEasy's proxies read a bean's annotated fields and getters by Java reflection and leave out a `@Context` one **(src)** (`FormProcessor`, `ProcessorFactory`; DR-45).
* **Deferred calls** (since 1.1, the stack plan's A-RS10; C157). The trait a resource class implements (5.3) is written without `Future`, as the server implements it, and carries `@Path` and no `@RestClient`. A proxy of it cannot be made, and where the platform cannot block a proxy of a method without `Future` would be refused (Q-RS17). `target.calls[PostApi]` gives its calls instead, each one's result a `Future` on every platform: `posts(_.read(id))` is a `Future[BlogPost]`, and `posts(_.read(id), cancellation)` cancels it with the caller's `Cancellation` where the method has no parameter of that type. A call is a lambda that calls one method of the trait on its parameter. A macro, after the server's `LinkMacro` (10.7), takes it apart where it is written into the method's name and its arguments, evaluated there; anything else, and a name that two methods share with the same number of arguments, does not compile. The method's own plan, a proxy's, sends it without waiting; a method that returns a `Future` gives that `Future`, and a concrete method of the trait is no call, a failed `Future`. Its problems are a proxy's, all together in one `DeploymentException` from `calls`, except that a result without `Future` is none. No proxy shape is needed, so nothing is generated for the trait beyond its description **[V]** (`deferred-calls`, five hosts). RESTEasy has no such call (DR-46).
* **Problems are found when the proxy is created**, all together, in a `DeploymentException` (10.6): an abstract method without an HTTP method, or with more than one; a path parameter without a variable in the template, or a variable without a parameter; two entity parameters, or an entity parameter beside `@FormParam` parameters; `@Context` or `@Suspended`, on a parameter or on a bean's part, and `@BeanParam` until 1.1 (until RS6 they were taken as the entity without a word, F-RS6-7); since 1.1 a bean parameter whose class is not described or contains itself, a part without a parameter annotation or that the client cannot read, and two values for one path variable; a `@CookieParam` in a browser, whose cookies are its own; a parameter type that has no conversion to a string; an entity or result type that no registered provider writes or reads; a header the platform does not let a program set (11.5); a result that is not a `Future` on a platform that cannot block, but for deferred calls. With CDI they are deployment problems of the container, and fail the build where its check runs (11.7).

| A method of the trait returns | The call |
|---|---|
| `Future[T]` | On 2xx the entity, read as `T`. Any other status fails the future with the exception of that status (10.6), which carries the response with its entity buffered, as in RESTEasy **(src)** (K29) |
| `Future[Response]` | Completes with the response whatever its status. The application's `OllamaChatApi` returns `Response` for this reason **(src)** |
| `Future[Unit]` | On 2xx; else fails |
| `Future[Option[T]]` | `None` for a 204, the mirror of 7.5 **[D]** (Q-RS15) |
| `T`, `Response`, `Unit` | The same without a `Future`, where the platform blocks (11.4) |
| Any of these, called through `calls` (since 1.1) | The same in a `Future`, on every platform; a `Future` as it is (A-RS10) |

**Where the traits come from** was a question of scalajs-ui 2.0 with three options, and the owner decided it on 2026-12-06: written in the frontend, for now **[D]** (scalajs-ui Q-U16). This client carries all three:

| scalajs-ui's option | Here |
|---|---|
| A. Traits written in the frontend. Decided, for now | `@RestClient` traits as above. They are a second copy of the server's contract (scalajs-ui R-U10). Since both sides are described in the same terms (5.1), a check can compare them: it reports a client method for which the server has no resource method of the same HTTP method and template, a parameter the server does not take, a media type it does not produce. It runs in a test of the application, where both are on the class path: `ClientContracts.compare[T](model, client, prefix)` of the test kit, built in RS5 on every platform. Header parameters are not compared, since a filter may read a header that no resource method names (F-RS5-5) **[V]** (C121) |
| B. One trait shared by server and browser, implemented by the resource class. scalajs-ui's proposal for the time the server moves to this runtime | Possible where a method's parameters and result are the same on both sides: a resource class inherits the trait's annotations (5.3), and a resource method may return a `Future` (8.3). It does not fit the application's resource methods as they are: their most frequent parameter is a loaded entity or a prepared change where the browser has an id (`@PathParam("id") post: BlogPost`, F4), and they return their result where a browser's call returns a `Future`. It also needs models shared by both sides, which scalajs-ui has put after the ORM **[D]** (its Q-U7) |
| C. No traits: calls by link and by target. How the frontend works today | The fluent API of 11.2, with `client.target(link)` |

Generating the traits from the server's model would be a fourth way; it is not proposed (N-RS7).

**Against RESTEasy's proxies** (CL2's comparison, run in RS6): the same 28 calls through the same traits, to one recording server, give the same method, target, headers and body but for four kept differences, each in `docs/differences-from-resteasy.md`: a path parameter encoded as one segment where RESTEasy leaves `/`, sub-delimiters, `:` and `@` (DR-32), `%20` for a space in a query or a form where RESTEasy writes `+`, and `?` encoded (DR-33, DR-34), and the cookies in one header (DR-35). RESTEasy's proxy builder refuses two traits this client takes: an entity without `@Consumes` and a comma list in one string (DR-36, DR-37) **[V]** (E-RS16; `docs/rs6/report.md` 2.2).

### 11.4 Execution and engines

A call passes these stages, in Jakarta REST's order **(doc)** (E-RS5, M5; Spec 6.2, appendix C, figure 2) and RESTEasy's **(src)** (K29):

| | Stage | May wait |
|---|---|---|
| 1 | The request is built: the URI from the target and the template's values, each percent-encoded for its place; the headers; the entity | No |
| 2 | The client request filters, by ascending priority. `abortWith` answers without a call; that response passes the response filters (MATERIAL C2) | Yes |
| 3 | The writer interceptors, by ascending priority, and one body writer make the body (7.3; MATERIAL C1) | Interceptors |
| 4 | The engine sends, and gives the response's head | Always |
| 5 | The client response filters, by descending priority | Yes |
| 6 | The body is read whole, up to a limit; the reader interceptors and one body reader make the entity | Interceptors |
| 7 | The result by the table of 11.3 | No |

The client meets HTTP through one seam, as the server meets its floor (9.5):

```scala
package com.anjunar.scalaee.rs.client.spi

trait ClientEngine:
  def canBlock: Boolean
  def send(request: EngineRequest): EngineCall        // returns at once

trait EngineCall:
  def response: Future[EngineResponse]                // status, headers, the body whole or as a stream
  def cancel(): Unit
```

The request's body and the response's are bytes, which the common module's writers produce and its readers consume; in CL1 they were strings **[V]** (C90; E-RS11).

| Engine | Platform | Stands on | Notes |
|---|---|---|---|
| `FetchEngine` | Scala.js: browsers and Node.js | The global `fetch`, looked up at every call | A host's wrapper then applies: the application's server-side rendering installs one that admits only `GET` to its own `/service/` (F19) |
| `JdkEngine` | JVM, native image | `java.net.http.HttpClient.sendAsync` | TLS and proxy options are this engine's; TLS works in a native image with no option **[V]** (A-RS12) |
| `InMemoryEngine` | All; part of the test kit | A `RestApplication` in the same process, through the seam of 9.5 | Client code and server code tested together without a socket |

* **Where the stages run.** Stages 1 to 3 begin where the call is made, in the caller's turn on Scala.js and on the caller's thread on the JVM, and stay there as long as no request filter waits. A request filter that reads something bound to the caller therefore sees it: in a server-side render, the cookies of the request the render works for (scalajs-ui 9.6). Stages 5 to 7 run where the engine completes: on Scala.js in a later turn of the event loop, on the JVM on a virtual thread, which the JDK engine gives the JDK's client as its executor. The client has no pool, and carries nothing from the first part of a call to the second; with CDI its module does (11.7). A call of the synchronous invoker runs all of its stages on the caller's thread.
* **What a completed `Future` carries.** Nothing of a server's request: a resource method that returns a client's `Future` is continued by the runtime on its request's execution (8.1), and a callback the application attaches itself is not.
* **Blocking.** `rx()` and results typed `Future` work on every platform. The synchronous invoker and results without a `Future` work where the engine can block: on the JVM, in a native image, and on WebAssembly with JSPI under the family's conditions (Servlet 7.4) **[V]** (E-RS9). On the JavaScript backend the synchronous invoker throws an `IllegalStateException` that names `rx()`.
* **Cancellation.** A Scala `Future` cannot be cancelled, and the frontend cancels calls, for instance a search the user has typed past (F15). `Cancellation` is a small class of the API: `request.cancellation(c)`, or a parameter of that type in a trait's method, which is not sent; `c.cancel()` stops the call through the engine (`AbortController`, or the JDK's future) and fails its `Future` with a `ProcessingException` of its own kind.
* **Timeouts.** `readTimeout` bounds a call on every engine. `connectTimeout` is the JDK engine's: Fetch has no timeout at all, and on the `fetch` engine `readTimeout` is a timer and an abort, a limit on the whole call **(doc)** (E-RS5, M7, W9). As built since 1.1 **[V]** (C147): `connectTimeout` exists on both engines; on the JDK's it is `HttpClient`'s, on `fetch`, which has no stage of its own for the connection, a timer until the response's headers arrive. Either fails the call with a `CallTimeoutException` that says no connection came within the time.
* **Bodies.** A request's and a response's body are in memory, as on the server (7.3). Beyond that the platform's own types were to pass through: an `InputStream` where the platform blocks; in a browser a `Blob`, a `File`, a `FormData` or an `ArrayBuffer` as an entity and a `Blob` as a result, in the client's Scala.js part and without a dependency on a DOM facade. As built **[V]** (C147, C150; E-RS18): a response's body has a limit since 1.1, `maxResponseBytes`, none by default, checked against `Content-Length` before the body is read and while it arrives, a `ProcessingException` that names the limit (DR-43). An engine says whether it streams (`ClientEngine.streams`): the JDK's sends an `InputStream` entity as it is read, chunked, and gives a result typed `InputStream`, from `get[InputStream]` or a proxy's `Future[InputStream]`, as soon as the headers are there, its body read as it arrives and its read failing with an `IOException` past the limit; `fetch` streams neither and gives both whole, which a program does not notice but in time and memory. The browser's own types are not built; they wait for a user (12.9).
* **Upload progress** is what the application leaves `fetch` for: three services use `XMLHttpRequest`, because `fetch` reports no progress of a request's body (F17). The browser's engine would use it for a call that registers a progress listener **[E]**.

### 11.5 What a browser changes

The rules of this table are the Fetch standard's (E-RS5, W1 to W11), and RS0 measured each of them on HotSpot, in a native image, on Node.js with both backends and in Chromium **[V]** (E-RS6, report 3.3).

| | In a browser | The client |
|---|---|---|
| Cookies and sessions | The browser keeps them; a program can neither read `Set-Cookie` nor set `Cookie`; a same-origin call carries the page's cookies, `credentials("omit")` none | No cookie jar on any platform. `credentials` is an option of a call (`omit`, `same-origin`, `include`), with `same-origin` as the default, which is what the application sends (F15) |
| Headers a program may not set (the Fetch standard's list, W1) | `fetch` drops 13 of the 15 names RS0 tried without a word and replaces `Host`, `Referer`, `User-Agent`, `Accept-Encoding`, `Connection` with its own | In a browser a problem when a proxy is created (a `@HeaderParam` of such a name), and a `ProcessingException` before the call in the fluent API and from a filter. Node.js's `fetch` sends `Cookie`, `Origin`, `Referer`, `Sec-*` and `Proxy-*`, replaces `Host` and fails on `Keep-Alive`; the JDK's client refuses `Host` and `Connection` and drops `Proxy-*` (F-RS0-9). A server-side render needs only `Cookie`, which both send: its filter copies the cookies of the request it renders for (scalajs-ui 9.6). The engine knows which of the two it runs in |
| Other origins | A response shows only the headers the server exposes; a missing CORS answer looks like a network error | A `ProcessingException` that says so, not a response with status 0. On the JVM and Node.js every header is visible and CORS does not apply |
| Redirects | Followed by the browser; a redirect to another origin drops `Authorization` and keeps the other headers | Followed on every engine. The JDK's client drops `Authorization` on another origin as well (F-RS0-11), so the client needs no rule of its own. `RedirectionException` exists on the JVM's engine only |
| TLS, key stores, proxies | The browser's | Not in the shared builder (11.2) |
| The base address | The page's origin | `client.target("/service")` is relative to the page's origin; elsewhere a target needs an absolute address |
| A response that arrives in pieces | A stream of the platform | Not in 1.0; server-sent events come with the server's, after it **[D]** (Q-RS9) |
| The language of the page, the token of a session | The application's | A client request filter of the application; `HttpJson` sets `Accept-Language` from the page today (F15) |

### 11.6 Providers, JSON and problems

* **The same providers on both sides.** `MessageBodyReader`, `MessageBodyWriter`, the interceptors and `ParamConverterProvider` are the API's, and their registry, order and selection (7.3) are the common module's. `client.register(…)` and `target.register(…)` are Jakarta's `Configurable`. Nothing is discovered: a browser program contains what it registers. With CDI the beans are registered (11.7).
* **JSON.** `scala-ee-jax-rs-json` reads and writes `Json` values on both sides. `scala-ee-jax-rs-json-mapper` reads and writes objects through the mapper, in a browser through `JsonMapper.permitAll` **[D]** (JM 15.1); `@UseView` on a method of the trait names the view a result is read with and an entity that names none is written with, a parameter's own `@UseView` its own (12.4) **[V]** (C121).
* **Reading into an existing object.** scalajs-ui 2.0 merges the answer to a save into the model its form holds, so that bindings, validation and the user's focus survive (scalajs-ui 9.4). Jakarta's `readEntity` only creates. Two ways, neither of which changes Jakarta's API **[P]**: the caller reads the tree and merges it (`response.readEntity[Json]`, then `mapper.merge`, JM 9), which is what a form session that handles documents does (scalajs-ui 9.5); and, for a call that names the model's type, a setting of the glue for that call, `request.mergeInto(model)`, by which its reader interceptor merges the answer into that object instead of creating one, and the call completes with it.
* **Changed-only documents.** A difference is a `Json` value and travels as one (`Entity.json(document)`). Making it is the mapper's `track`, its phase J6 (JM 12; scalajs-ui XR-U4).
* **Failures.** The exception of a status carries the response with its status, its headers and its entity, buffered, so that it can be read more than once: as `Json` whatever it is, `application/problem+json` included, which is what the application's server sends today (F15); and as `Problems` when it has the mapper's form, which is also Validation's (JM 14.3, Val. 7.3). The server's glue answers a document it cannot accept as an RFC 9457 problem document whose member `errors` holds the mapper's problems (12.4, C48), and the client's half reads them back from there, so that a form can show each message at its member: `MappedProblems.of(exception)`, from a problem document's `errors` or a bare array, built in RS5 **[V]** (C121). A path element of a problem is a string or a number, since the mapper writes a list's index as a number (JM 14.1) **[V]** (C49). Today the frontend reads the `errors` of the same document into `HttpFieldError`s, with every path element as a string, and drops what lies below a list (F15).
* **What stays the application's, or scalajs-ui's**: the page's language; the `version` a changed document carries, which scalajs-ui's form session adds through a view (scalajs-ui 9.5); what a failure looks like on a page; and the links (N-RS5).

### 11.7 With CDI

scalajs-ui 2.0 assembles an application with CDI, by the owner's decision, and its REST clients are beans **[D]** (scalajs-ui 10.1, its Q-U3). `scala-ee-jax-rs-client-cdi` is the module for that; a program without a container leaves it out.

* `Client` is a `@Singleton` bean, built from the `ClientCustomizer` beans of the application, as Servlet's server is from its customizers (Servlet 12.2).
* Providers and client filters that are beans are registered with it. A filter is a singleton and reaches what belongs to one request through a client proxy, as a provider does on the server (12.3). In a server-side render the bean that holds the incoming request's cookies is request-scoped, one per render (scalajs-ui 9.6, 10.3).
* **The context of a call.** The request stages run where the call is made (11.4), so the caller's request context is active in them. For the stages after the engine's answer the module takes a snapshot of the contexts when the call starts and runs them inside it (`Contexts.snapshot`, `Snapshot.run`) **(src)**, so that a response filter and a reader see the same request. What the application does with the completed `Future` is carried by whoever owns its continuations, in scalajs-ui the render (scalajs-ui 10.3, its A-U5).
* Every `@RestClient` trait is a bean. The extension finds the traits by `annotatedWith[RestClient]` and adds one synthetic bean each (`AfterBeanDiscovery.addBean`) **(src)**, application-wide and without a client proxy of CDI's, since a REST proxy holds nothing of a request: `final class GalleryView(api: GalleryApi)`, or `inject[GalleryApi]` in a component (scalajs-ui 10.1). Which target a trait's proxy is made on, the page's origin or an outside service, is set where the trait is declared or by a customizer (Q-RS18). The frontend passes its services by hand today **(doc)** (scalajs-ui 10.1).
* **The calls of a contract are a bean** (since 1.1, A-RS10; C157). For every trait with `@Path`, its own or a parent trait's, the extension adds a `@Singleton` synthetic bean `DeferredCalls[T]`: `final class TaskView(tasks: DeferredCalls[TaskApi])`, or `inject[DeferredCalls[TaskApi]]` in a component. Its target is found as a proxy's (Q-RS18): a `ClientTargets` bean names it, else `@RestClient`'s value, which a contract does not carry, so `declared` is `""` and a frontend names its server's base address in one `ClientTargets` bean. The problems of a contract whose calls an injection point asks for are deployment problems, as a proxy's are; one that only a programmatic lookup asks for is checked when its calls are first made. In `cdi-tests` the program's own `ShelfApi`, which its resource class implements, is called through that bean outside a request and from a resource method while its request waits, whose client response filter sees that request; `cdi-broken` fails `cdiValidate` with a contract a bean asks for whose method takes `@Context` **[V]** (`cdi-rest-client`, four hosts; `cdiValidateCheck`).
* The problems of 11.3 are CDI deployment problems, so `cdiValidate` fails the frontend's build for a trait that cannot work (CDI 12.5), as far as that check can run for a program whose libraries exist for Scala.js only, which scalajs-ui asks CDI about (scalajs-ui 10.4, its XR-U1). Until then they are reported when the container starts.

**As built in RS5** **[V]** (C121, E-RS15), with Q-RS18 decided as recommended (E-RS4, section 6): `RestClientCdiExtension` adds the `Client` bean, built from the `ClientCustomizer` beans with the `ClientRequestFilter` and `ClientResponseFilter` beans registered, and since 1.1 closed when the container shuts down (C147; F-RS11-5), and one `@Singleton` synthetic bean per `@RestClient` trait, on the target of `@RestClient("/service")`, or the one a `ClientTargets` bean names for it. The engine the customizers chose is wrapped in a `ContextEngine`, which takes `Contexts.snapshot()` when a call is sent and completes the call inside `Snapshot.run`; the client's stages after the answer run on the completing thread, so the response filters, the reader and what the caller chains without an executor see the request the call was made in. In `cdi-tests` a resource method calls the application's own service through such a bean while its request waits, the answer arrives from outside every request, and the client's response filter sees the waiting request's bean. The problems of a trait are deployment problems in `AfterDeploymentValidation`, as the server's are (12.3). A validation bootstrap creates no instance, so it runs no customizer and leaves a trait's problems that a customizer's providers may solve to the start (F-RS5-7), as it leaves the server's providers with dependencies (F-RS4-7).

### 11.8 What the client is not

No cookie jar and no cache: RESTEasy's `BrowserCache` is not taken over, and a browser has its own. No retries and no circuit breakers. No OAuth flows; the application's JVM clients do theirs by hand through the same proxies (F13). No generated clients and no OpenAPI (N-RS7). No WebSocket (N-RS6). No sub-resources through a proxy while the server has no locators (Q-RS9). Multipart on the JVM is Q-RS9's; in a browser a `FormData` passes through (11.4).

---

## 12. Integration

What this layer does in this section is **[P]**; what the siblings fix is cited.

### 12.1 Reflection

| This layer needs | Reflection 1.0 **(doc)** (its guides) |
|---|---|
| The resource classes, providers and `Application` subclasses | `annotatedWith[Path]`, `annotatedWith[Provider]`, `subtypesOf[Application]` |
| HTTP method annotations and name bindings, which are annotations on annotations | Typed annotation instances with their meta-annotations; `memberMetaAnnotatedWith`, `metaAnnotatedWith` |
| A method's annotations by the specification's inheritance rule | `declaredAnnotations`; else `annotations`, where each inherited one is marked `isInherited` (5.3) **[V]** (A-RS2, F-RS0-2) |
| Parameters with names, types and annotations | `Parameter` |
| The declared type of a result and of an entity parameter, with its arguments | `Type` |
| The exception class of a mapper, the entity type of a reader or writer | `ClassDescriptor.baseTypes` |
| To call a resource method, a constructor, a companion's `valueOf` | `Method.invoke`, `Constructor.newInstance`; an exception passes unchanged (Refl. ADR-014) |
| To set a bean parameter's `var` | `Property.set` |
| An object as an annotation's argument (`@UseView(BlogPost.full)`) | A stable object as an argument yields that object **[V]** (Val. E-V2). A `val` of an object, which is what `BlogPost.full` is when `full` is a `View`, is not: for an annotation class marked `@reflect` the generator refuses it with error R102 **[V]** (E-RS6, F-RS0-1). The view is therefore named by an object that holds it: `object FullPost extends ViewOf[BlogPost] { val view = View[BlogPost](…) }` and `@UseView(FullPost)`. RR-RS1 asks Reflection whether a `val` of a final class can be admitted (17.4) |
| Client proxies over `@RestClient` traits (11.3) | A proxy shape written at build time for a type whose annotation's class carries the directive `@proxied`; `ProxyFactory.newTargetless`, whose handler receives the member and the arguments, the use the guide names for it (K31) **[V]** (A-RS13, F-RS0-7), and CL2's proxies stand on it (E-RS9) |
| The run-time class of an entity or an exception, for the cases the plan cannot decide (5.5, 7.6) | `ClassDescriptor.isInstance` |

**Two small requests to Reflection come from RS0, neither blocking** (17.4): RR-RS1, a `val` of an object as an annotation argument (F-RS0-1); RR-RS2, its TASTy inspector fails on a call of `js.Promise#then` in a Scala.js module, which the engine avoids by calling `fetch` dynamically (F-RS0-10). Two findings change how the model reads Reflection: inherited annotations come from `annotations`, where each is marked `isInherited`, because `Method.overridden` is empty when the trait that declares the method is not described (F-RS0-2); an exception mapper for a class no module describes, a JDK exception, gets its class from a `ClassTag` its trait asks for, since `typeArgumentsOf` gives the type but no descriptor (F-RS0-3). Known limits that the design respects: members with refinement-typed parameters are not invocable (Refl. 16.6), so such a resource method is a deployment problem; parameters have no source positions in 1.0 (CDI E-C50), so a problem of a parameter points to its method. Under `reflectionScope := Annotated`, bean parameter classes, entity classes and the mapper's type arguments are described without configuration, because a described class's signatures reach them; a class used only in a method body is not, nor a trait whose only annotations are on its methods **[V]** (A-RS3, F-RS0-5). Every described class costs bytes in a Scala.js program (JM's J5 report, F-J5-1); the context traits that CDI proxies are the ones this layer adds on the server (B-RS6), and in a browser the `@RestClient` traits with their proxy shapes are (B-RS8).

### 12.2 Servlet and the HTTP core

The floor of 9.5. What the adapter takes from the container, by Servlet's own list (Servlet 12.7):

| The adapter needs | In Servlet | State |
|---|---|---|
| One servlet under a prefix, registered from an initializer | 8.2, 8.4, 11.3 | S2, built; RS0's adapter is registered so (C21); RS4's registers explicitly (9.5, C104) |
| The request path and query as sent, the headers | 8.8 | S2, built; the path below the prefix is the adapter's to compute (C62) |
| The body as a whole with a limit, also when the request completes later; as a stream where the platform blocks | 7.3, 10.3 | S2 and S4, built; one loop over the input stream serves both engines (C63) |
| Completion by a `Future`; later turns on the request's execution | 10.1 `completeWith`, 7.1 | S4, built; RS0's adapter uses `startAsync`, `AsyncContext.start` and `complete` (C64) |
| The servlet request as an injectable object; CDI's contexts around every turn | 12.2 | S5, built |
| The request's attributes, as the properties of the REST filters and interceptors | 8.8 | S2, built; used since 1.1 (9.5, C153) |
| A deployment the CDI module starts, which a bean can extend | 12.2 `DeploymentCustomizer`, `Startup` | Built for XR-RS1 (point 7, Servlet `b70196c`); used (C109) |
| The exchange's scheduler and clock, from a servlet | 7.1 | Built for XR-RS1 (point 9): `ServletRequest.scheduler`, `AsyncContext.schedule`; used (C110) |
| A failure in a later turn after the commit | 10.7 | Built for XR-RS1 (point 8): the connection closes in every turn; used (C111) |
| A user principal and roles | 8.8 | Built for XR-RS1 (point 10): `Authentication`, `isUserInRole`; used (C112) |
| A sign that the client went away | 7.5 | Built for XR-RS1 (point 10): `onError` with `ClientAbortException`; `ConnectionCallback` built on it (C113) |
| An encoded slash in a path; a client that half-closes | 5.5 | Built for XR-RS1 (points 5 and 6, Servlet `637cd32`): `ServerOptions.AllowEncodedSlash` and `AllowHalfOpen`, off by default; probed (C125) |
| An application's principal | 11.1 | XR-RS1 (point 1): no shared type; the adapter passes a principal of both APIs through (C125) |
| `Content-Type` as written | 8.8 | Servlet writes it again with its charset, `text/plain;charset=UTF-8` (F-RS4-4); harmless |
| An engine without a socket, for tests | 6.4 | S1, built |

**XR-RS1, to Servlet**, as experiment 6 left it (E-RS8; `docs/rs0/exp6.md` 5), as Servlet answered points 7 to 10 on 2026-12-08 (its `docs/xr-rs1/report.md`, commit `b70196c`; E-RS14), and points 1, 4, 5 and 6 the same day in its S7, as its owner decided them (its draft 0.13, `docs/s7/report.md`, commit `637cd32`; E-RS16). **Every point is answered.**

1. **`LanguageTag` and `UserPrincipal`** are types of `scala-ee-servlet-api` **(src)**. The REST API needs both and should not need the Servlet API, nor `scala-ee-http` with its engines, because the client's programs link it in a browser (4.1, 11). Asked: a place both APIs can depend on, such as a small artifact of values beside the core; or the decision that each API has its own and the adapter converts. CL1 did not need it: the API as built has no type that names a language or a principal, and a call sets `Accept-Language` as a header **[V]** (E-RS9). The server's `HttpHeaders` and `SecurityContext` do (RS1); until the answer comes, RS1 gives the API two types of its own, the second option, and the adapter converts (RS4), so that the answer changes an import and not the phase. **Answered** in Servlet's S7: no shared artifact of values, each API keeps its own types (this one's `LanguageTag` carries a quality and `*`, so it is another type), and the adapter passes an application's principal through unchanged when it implements both APIs' `UserPrincipal` **[V]** (C125; `servlet-tests`, the principal of the application).
2. **The whole body under the asynchronous contract**: **withdrawn**. One loop over the input stream, up to the limit, serves both engines, and the adapter needs no `ReadListener` of its own (C63).
3. **The REST spike** that Servlet's S7 waited for (R-S8, A-S9): **done**, as RS0's experiment 6, on the container as S5 left it and again on S6 (E-RS8). What it missed are the next three points.
4. **A wait inside `proceed()` on the JVM** (C40): `ExchangeConnection.block` runs the exchange's queued tasks while it waits, so that a chain that waits inside `proceed()` does not wait for itself. RS3 made this the seam's rule, `RestExchange.block` (8.1, 9.5); where Servlet's `block` does not run the queue, RS4's adapter keeps a queue of its own per exchange **[V]** (F-RS3-2). **Answered** in S7: Servlet's `block` does not run the queue, since a turn inside a waiting turn would break its rule, and on the JVM it now waits for a later completion, bounded by the request's timeout; the adapter's own queue stays (C125).
5. **The encoded slash** (C61): Servlet refuses a request whose path holds `%2F` before any servlet sees it, where Undertow lets RESTEasy bind `a/b` to one parameter. Asked: an option that lets it through to the servlets as sent, or Servlet's word that it stays refused, which 14 then lists as a limit of the floor. **Answered and used**: `ServerOptions.AllowEncodedSlash`, off by default; on, the `%2F` stays in the decoded path, so it never separates segments, and a path parameter binds `a/b` **[V]** (C125; `servlet-tests` with `--allow`, the section `servlet-options`, on four hosts).
6. **A client that half-closes** (C66): Node.js's engine closes the connection when the client ends its side before a result that waits is written, which is `node:http`'s default. Asked: `server.httpAllowHalfOpen = true`, as the JVM engine answers. **Answered and used**: `ServerOptions.AllowHalfOpen`, off by default, on both engines; on, a client that ends its side after its request gets its answer **[V]** (C125; the same section).

7. **`Startup` and `DeploymentCustomizer`** (F-RS4-1), new from RS4: Servlet's S5 report says they were not built, though 12.2 had them as built. Asked: both, so that this project's CDI module adds its servlet to the deployment Servlet's CDI module starts, and `main` is one line. **Answered and used** (C109).
8. **A failure in a later turn after the commit** (F-RS4-2), new from RS4: `RequestLife.fail` reports it and ends the response normally, a chunked body with its last chunk, where a failure in the first turn closes the connection. A client then takes a broken stream for a whole one. Asked: the same in every turn, the connection closed, or the response ended unfinished. **Answered** (the connection closes) **and verified** (C111).
9. **The scheduler and the clock for a servlet** (F-RS4-3), new from RS4: a servlet cannot reach the exchange's scheduler, so the adapter keeps timers of its own, which the servlet test kit's manual clock drives only if a test passes them in. Asked: the exchange's scheduler through the request or the `AsyncContext`. **Answered and used** (C110).
10. **Roles, a principal, and a sign that a client left** (F-RS4-5, F-RS4-11), new from RS4: `userPrincipal` is always empty and there are no roles, and the core's exchange-complete listeners are not exposed, so `ConnectionCallback` (Spec 8.2.1, optional) cannot be built. Asked: what Servlet's authentication phase gives, and a listener for the exchange's end. **Answered and used** (C112, C113).

Nothing here blocked the phases RS1 to RS3, which ran on the seam's in-memory implementation and are built, nor the client's phases, which need no floor (18.2). RS4 begins without an answer: the fourth point has its stand-in in the adapter, and the others change what RS4 builds only where they are answered.

### 12.3 CDI

`scala-ee-jax-rs-cdi` has the role of `resteasy-cdi` **(src)** (K15, K16), with what CDI offers here. The client's CDI module is a second, smaller one and is described with the client (11.7).

| Concern | RESTEasy with Weld | Here |
|---|---|---|
| Resource classes become beans | `ProcessAnnotatedType` adds `@RequestScoped` to a class without a scope | The extension declares `@Path` a stereotype whose default scope is `@Dependent`, and `@Provider` one whose scope is `@Singleton` (`BeforeBeanDiscovery.addStereotype`), and adds every class that carries either, which the model finds in the registry (`addAnnotatedType`). The stereotype gives such a bean its scope but makes no class a bean: CDI as built discovers through the bean-defining annotations, as the specification counts them **[V]** (A-RS8, C51). A class that declares a scope keeps it |
| The instance of a request | The request-scoped bean, through a client proxy | A dependent instance, obtained when stage 4 is reached, after the request filters, and destroyed with its dependent objects at stage 11, once, in the request's own turn; none for a request a filter aborted **[V]** (C53). No client proxy, no proxy shape per resource class **[D]** (Q-RS8) |
| The call | `Method.invoke` on the bean instance; interceptors apply because the instance is Weld's proxy | CDI's method invoker, built for every resource method in `ProcessManagedBean.createInvoker` during the bootstrap (CDI 10.6) **(src)**: a business method invocation, intercepted and decorated as a direct call would be, through Reflection's intercepted subclass **[V]** (C52). A final resource class with an intercepted method is CDI's own definition error (its C125) |
| Constructors | `@Inject` added by the application's extension | The primary constructor is the injection point (CDI 6). With CDI a resource class's constructor takes beans; request values are method parameters |
| Context types | Producers, request-scoped | Synthetic beans (`AfterBeanDiscovery.addBean`): `UriInfo`, `HttpHeaders`, `Request`, `SecurityContext`, `ResourceInfo` request-scoped; `Configuration` a singleton. **[V]** (C106) RS4 built these six; `ResourceModel` and `Providers`, which draft 0.7 listed too, are not beans, since nothing asked for them. They are traits, and their proxy shapes are registered through `cdiProxyShapes` by the module's build (CDI 12.4). The request-scoped ones are produced from a request-scoped bean of the module that holds the request's context, `CurrentRestRequest`, set through `InstanceFactory.entered` in the request's first turn, before stage 1, as Servlet holds its request bean, and the traits are described through an annotation that carries `@reflect` **[V]** (C56) |
| Parameter annotations as qualifiers | Yes (K16) | No. Parameters are bound by the runtime, where their conversion is planned (5.5) |
| Providers | `@ApplicationScoped`, behind client proxies | `@Singleton`, no proxy, as the mapper's bean (JM 16.3). A singleton provider reaches request-bound state through the context beans' client proxies |
| The request context | Weld's servlet listener | Servlet's CDI module (Servlet 12.2). This module adds nothing: a request that waits goes on in a turn whose context the set-up action has bound again **[V]** (C57) |
| Problems | At the first request, or at the server's start | **[V]** (C105, E-RS13) The deployment of 9.2 runs in `AfterDeploymentValidation`, because it needs provider instances (readers, converters, binders), which CDI gives from there on, and each of its problems is a CDI deployment problem (`addDeploymentProblem`), so `cdiValidate` fails the build of the application's module with it. Draft 0.7 planned definition errors at the class's line, a resource class's on its bean and the deployment's own in `AfterBeanDiscovery` (CDI 12.5, C54); as built the position is the extension's, and a definition error of CDI's hides them (F-RS4-6: kept as built, at the owner's word of 2026-12-07, C114). In a validation bootstrap CDI creates no instance: the deployment runs with the providers the runtime makes by constructors without parameters, and the problems of a provider that is a bean with injected dependencies are left out, listed by `skippedInValidation`, and appear when the application starts (F-RS4-7) |
| The server | The embedded server builds Weld, Undertow and RESTEasy together (K17) | **[V]** (C109, E-RS14) Servlet's CDI module starts the server at `Startup`, and this module's `DeploymentCustomizer` adds `RestServlet` of the deployed application; `main` is `SeContainerInitializer().initialize()`. By hand, with `ServerStartup.Disabled`: `RestCdi(container).install(info)` beside `ServletCdi(container).install(info)` (C104) |

**The test kit with CDI** (since 1.1, the stack's A-RS6) **[V]** (C151; E-RS18). The in-memory floor of 9.5 runs a request's turns through a `TurnScope` it is given, and `RestCdi(container).turns` is the one that does what Servlet's CDI module does around a servlet's turns (Servlet 12.2): the first turn of a request activates a request context of its own through CDI's `RequestContextController`, outside any context that was bound (`Contexts.unbound`); a turn that leaves the request waiting takes a `Contexts.snapshot()`, and the next turn runs inside it; the turn that answers the request deactivates the context, so that its request-scoped beans are destroyed then. `RestTestKit.serve(rest.application, rest.turns)` then serves the container's application without a server, its requests interleaved as on the floor; a test that keeps CDI's `Startup` from starting the server gives the container a `ServerStartup.Disabled` bean. `cdi-tests` runs this as its scenario `cdi-test-kit` on four hosts: request-scoped beans per request, a request that waits keeps its own across its turns while another runs, and a client of the test kit calls the same application.

**XR-RS2, to CDI**, which drafts 0.1 to 0.3 had as none, proposed by RS0 (E-RS8) and **met** by CDI on 2026-12-08 (its drafts 0.38 to 0.40, `ff713f4`; its 16.7):

1. **Callbacks on a pending future** (C55). A callback the application registers on a future that another request completes runs with the completer's contexts under `Contexts.propagating(ec)`, which captures when a task is submitted, and a `Future` submits its callback on completion. Asked: CDI's documentation names the case, as Scala EE UI asks too (its XR-UI6, UI 21.4), and an execution context that captures when it is made would let `map(f)(using …)` carry the registering code's contexts. CDI's README and its 7.5 name the case since its draft 0.39, and `Contexts.capturing(ec)` (draft 0.40) takes one snapshot when it is made and runs every task submitted to it inside it; this project's guide shows it beside the snapshot taken where the callback is registered (8.4).
2. **The container on a Scala.js row** (C58). `sbt-scala-ee-cdi` adds the container as a Runtime dependency, which Scala.js does not link, so the module's Scala.js rows moved it to Compile, as Servlet's did. Asked: the plugin does it itself, which it does since CDI's draft 0.38 (Scala EE UI's XR-UI9).

A-RS8 is verified on four targets with the change of the first row, and R-RS10 did not occur (C51, C53). The client's module uses synthetic beans and context snapshots, both of which exist **(src)**. Whether `cdiValidate` can check a program that exists for Scala.js only is Scala EE UI's request to CDI (2.0's XR-U1, which Scala EE UI keeps, UI 21.4), not this project's: every library here has a JVM variant, and `cdiValidate` of a Scala.js row gives the JVM row's report (C58).

### 12.4 The JSON layer and the mapper

**`scala-ee-jax-rs-json`** needs `scala-ee-json` only: a body reader and writer for `Json` values, for `application/json` and types ending in `+json`, and a mapper of `JsonSyntaxException` to a 400. It replaces the application's `JsonNodeMessageBodyReader` and `JsonNodeMessageBodyWriter`. It stands on the common module and serves both sides (4.1): the reader and the writer are the same classes for the server and for the client; the exception mapper is the server's (`@ConstrainedTo`, 10.2).

**`scala-ee-jax-rs-json-mapper`** (ADR-RS09) is a module of this project by the owner's decision **[D]** (Q-RS3); what it contains is **[P]**. It is the glue Servlet's Q-S9 places in the REST layer, "where views, parameters and entity types are known". What each part of the application's glue becomes (compare JM 16.5, which this revises). RS0's experiment 7 built the server's rows against the mapper as built, on the seams 7.2, 7.3, 9.4 and 10.7 plan, in 109 lines, on four targets **[V]** (C44):

| Today **(src)** | In the module |
|---|---|
| `MapperMessageBodyWriter` | A body writer: `mapper.write` in the form that takes a `Type` (JM 15.1), with the declared type of the entity and the view of the resource method; `json.render` as UTF-8, through the platform's encoder (C69) |
| `MapperMessageBodyReader` | A body reader: `Json.parse`, then `mapper.read` with the parameter's type and the view |
| `@EntityGraph("BlogPost.full")`, read by reflection on every request | `@UseView(FullPost)` on the resource method, where `FullPost` is an object that holds the view (12.1, F-RS0-1; draft 0.2 wrote `BlogPost.full`, which Reflection refuses). It is read once at deployment and preloaded (`mapper.preload`), so a view that does not resolve fails the deployment, not a request **[V]**. The module compares each view's root with the method's entity types, through `Seq`, `Option` and `PreparedChange`, because the mapper's forms that take a `Type` accept a view of any class (C45, XR-RS3) |
| `PreparedChangeMessageBodyReader` | A parameter binder for `PreparedChange[T]` without a binding annotation: `mapper.prepareNew` **[V]** (C46) |
| `PreparedChangeParamConverterProvider`, which reads the body in a converter | A parameter binder for `@PathParam("id") change: PreparedChange[T]`: the target through the `EntityLoader`, a missing one 404 before the body is read; then `mapper.prepare(json, target, view)`, with the resolver's rounds inside. The resource method checks and applies (`change.orThrow().apply()`), as today; a stale change is 409 with nothing written **[V]** (C46) |
| `EntityParamConverterProvider` over `entityManager.find` | A parameter converter over the module's SPI `EntityLoader`: `load(tpe, id)`, in a synchronous and a waiting form. No entity is a 404. Who implements it: the application over JPA today, the ORM's integration later (12.7) |
| `ErrorRequestExceptionMapper` | Exception mappers that answer RFC 9457 problem details in the application's form, `application/problem+json` with `type`, `title`, `status`, `detail`, `instance` and the mapper's problems (JM 14.3) as the member `errors`: `JsonMappingException` as `/problems/validation-failed`, 400; `JsonSyntaxException` in the same form through `Problems.of`; `StaleChangeException` as `/problems/conflict`, 409. The problem types are the module's configuration, the application's by default; `instance` comes from `UriInfo` (12.3). Draft 0.3's bare array of problems reaches the application's frontend as "Service answered 400" without a field error **[V]** (C48) |
| `RestMapperSupport`'s rule beans | The mapper bean with its request-scoped `AccessControl` and `EntityResolver` behind client proxies (JM 16.3). The module takes the mapper as it is injected |
| `EntityChanges`: the client's `version`, compare, lock | Stays the application's until an ORM guards the version (JM 16.5). It needs the document, which the binder does not hand on, so the binder calls a hook of the module with the target and the parsed document before `prepare`, where `EntityChanges` runs: `ChangeCheck`, with a waiting form, built in RS5 **[V]** (C47, C118) |

**One view for both directions** is what the application's graphs do, and under `permitAll` a view that refuses a property also leaves it out of the answer: a create answers without the version it set (C50). RS5 answers it without a second argument: `@UseView` on a parameter names that parameter's view, so `@UseView(FullPost) def create(@UseView(NewPost) change: PreparedChange[BlogPost]): BlogPost` reads the narrower view and answers with the full one, its `version` included **[V]** (C118, F-RS5-4).

Two rules the module keeps:

* **It never waits inside the mapper's phase 2.** It prepares; the resource method applies. So no suspension point lies inside a batch (8.4).
* **Preparation is a hook, not a dependency.** Before the writer runs, and before a binder or reader calls the mapper, the module calls the beans of its SPI `CallPreparation`, in a response filter and in the binder, both of which may wait. The Policy's bridge prepares facts there (12.6); an application without a policy has no such bean.

On Node.js with the JavaScript backend the mapper has no asynchronous entry point yet (JM A-J10), so a document whose references the resolver must load cannot be read there without direct style; the module fails such a request closed, as the bridge does (Policy 11.2).

**As built in RS5** **[V]** (C118, E-RS15): `JsonMapperFeature(mapper)` with `.loader`, `.check`, `.preparation` (each in a synchronous and a waiting form) and `.problemTypes`. The reader and writer take the parameter's `@UseView`, else the method's, which a reader interceptor per method hands to an entity parameter that names none; `PreparedChange[T]` is bound new or on a loaded target, a waiting loader or check making it the binder that waits; `CallPreparation` runs in a request filter before the body is read and in a response filter before the entity is written, registered per method by a dynamic feature only where the application has a preparation; `JsonMappingException` is 400 and `StaleChangeException` 409, each a problem document whose `instance` a response filter fills from the request's path; a body that is no JSON is 400 with one error of the code `syntax`, its line and column as parameters. A reader's exception that a mapper maps reaches it (C117). At deployment every view is preloaded and compared with its entities, and a prepared change on a path parameter needs a loader. The application's blog feature passes as a test on four hosts (`mapperCheck`), and a document of 10 MB goes through the floor and the mapper and back.

**The module on the client**. It is one feature for both sides, `JsonMapperFeature(mapper)`, which adds to each what belongs there (`configuration.runtimeType`, 11.2): the body reader and writer on both; the binders, the exception mappers and the hook on the server; on the client what 11.6 describes, reading into an existing object and `Problems` read back from a failure's entity. `@UseView` on a method of a `@RestClient` trait names the view its entity is written with and its result is read with. In a browser the mapper is `JsonMapper.permitAll` and links no policy **[D]** (JM 15.1, Q-J4). This half is what scalajs-ui 2.0 counts on, and with it Scala EE UI's `scala-ee-ui-rest` (UI 11.4): the owner decided that the mapper runs as the provider for JSON under this client **[D]** (scalajs-ui 9.1, its Q-U15). It is built with the client and not with the server (18.2), which was a second reason for the recommendation of Q-RS3 that the owner followed. CL1 built the feature with the body reader and writer and `mergeInto` **[V]** (E-RS9); RS5 has built `@UseView` on a trait's method and `Problems` read back (`MappedProblems`) **[V]** (C121).

**XR-RS3, to the mapper:** to revise JM 16.5, now that Q-RS3 is answered yes; the inverse of `Problems.toJson`, so that the form of JM 14.3 is written and read in one place (`Problems` has no reader today **(src)**, and scalajs-ui's XR-U4 asks for a violation document readable on the client as well; a path element is a string or a number, C49); `Json.parse` from bytes, to save the decoding copy of a large body, which Servlet's XR-S5 also mentions, as a measurement of RS5 and not a request yet; A-J10, which is the mapper's own; and, from experiment 7 and proposed (C45), that its forms that take a `Type` refuse a view whose root is neither the class written nor one of its superclasses, looking through collections, `Option` and holders. Experiment 6 adds a measurement and no request: on Node.js the mapper writes the 1 KiB entity in 6.3 µs, building the `Json` tree and then rendering it (C68). **Since draft 0.16** the mapper's 1.1 has met the first three points: JM 16.5 is revised (its draft 0.25), and `Problems.fromJson`, `Problem.fromJson` and the refused view are built (its draft 0.26, `74dd034`). `master` uses the mapper's 1.1: `MappedProblems` reads the form through the mapper's reader and keeps only what HTTP wraps around it, RFC 9457's `errors` and a failed call's response; the module's own check of a view at deployment stays, since it fails before the first request **[V]** (C154).

### 12.5 Validation

Validation's document says what a REST layer should do: "validate a request object rather than parameters" (Val. 3.4) **[D]**. `scala-ee-jax-rs-validation` does exactly that, and nothing of method validation:

* `@Valid` on the entity parameter or on a bean parameter: stage 6 calls `validator.validate(value)` and stops with the violations.
* `ConstraintViolationException`, thrown there or by application code (`orThrow()`), becomes a 400 problem document whose `errors` are the violations in Validation's JSON form (Val. 7.3), which is also the mapper's (JM 14.3): the document the mapper's glue answers with, for the reason of C48 **[V]** (C119, F-RS5-3). It replaces the application's `BeanConstraintViolationExceptionMapper`.
* A constraint annotation on a parameter itself is a build error of Validation's already (V103).

The application has no `@Valid` on a resource method (F6), because the mapper validates what it reads (JM 10). The module is for command objects and bean parameters that never pass the mapper. **XR-RS5: none.**

**As built in RS5** **[V]** (C116, C119, E-RS15): stage 6 is the API's SPI `ParameterValidator`, which the runtime asks once per parameter at deployment and calls before the method; the runtime does not depend on Validation, and the module depends on the JSON module and Validation, not on the mapper. `ValidationFeature(validator)` registers the validator of `@Valid` parameters, the mapper of `ConstraintViolationException` and a model validator for which `@Valid` on any other parameter is a deployment problem. Behind the application's mapper an entity is validated by the mapper first, with the same document (F-RS5-2).

### 12.6 The Policy and security

**The seam** **[P]** (ADR-RS10, Q-RS10). Jakarta's `SecurityContext` is kept: the user's principal, `isUserInRole`, whether the request is secure, the scheme. Nothing in this layer authenticates. A request filter of the application at `Priorities.AUTHENTICATION` sets it (`requestContext.securityContext = …`); later filters and resource methods read it, by injection or from the context. It is the REST view of the seam Servlet proposes (Servlet Q-S7), and where the floor carries a principal the adapter passes it on. There is no `@RolesAllowed` filter: the application has its own annotations and its own filter (F10), which need the resource method's annotations with their meta-annotations as values, and get them from the model (5.4).

**Not exposing by omission.** A resource class answers requests as soon as it is in the model. The application's rule that every resource method carries exactly one endpoint policy becomes a `ModelValidator` (9.4), and so a failure of the build.

**The Policy.** Its document names what the glue does per request (Policy 11.5) **[D]**; here is where each lands:

| Per request | Where |
|---|---|
| The caller is built from what authentication established | The application's request-scoped producer of the `Caller`, from the `SecurityContext` |
| The session is made | The application's `PolicySession` bean, request-scoped (Policy 11.4) |
| Facts are prepared before a mapper call that needs them | A `CallPreparation` bean of the application over the bridge's `prepare` and `prepareAsync` (12.4); on Node.js it waits, which is why the stages around the mapper may (8.2) |
| Links are written from `describe` | The application's response filter or hull, with the model and `PathTemplate.expand` (5.4) |

This layer has no module for the Policy and no dependency on it. **XR-RS4: none.**

**The client** has no part in any of this: a client holds no policy, by the owner's decision for the mapper (JM Q-J4 **[D]**), and what a user may do reaches it as the links and documents the server sends. What the client must not do to its user is in 14.

### 12.7 The ORM

Scala EE ORM exists: its 1.0 is prepared and its 1.1 on its `master` (its draft 0.31, cited as "ORM"). It answered **XR-RS6** in the design of its unit of work for 1.1 (`scala-ee-orm/docs/uow/design.md`, cited as "UoW"), whose section 5 asks this layer for stages and builds the provider itself, in a module of its own, `scala-ee-orm-rs` (UoW 5, the stack's A-RS2). Drafts up to 0.13 said here that the ORM was two undecided drafts (F-AS11).

| Meeting point | What XR-RS6 asked | The ORM's answer | This layer's part |
|---|---|---|---|
| The entity behind a path parameter | An `EntityLoader` (12.4) over the session; one statement per request where several entities of a path are loaded | In `scala-ee-orm-rs`, over the request's session; outside the unit of work's gate (UoW 5) | None beyond 12.4's SPI |
| The unit of work of a request | Servlet's set-up action or a pair of REST stages; the ORM chooses | REST stages, because only they see the resource method and the response's status before the body: a request filter opens the unit by the method's mode, a stage before the body commits or rolls back, a stage after it ends the unit (UoW 4, 5). One unit per request, shared with the servlet filter and CDI | **Built in 1.1** **[V]** (C143, C144; E-RS18): `ContainerRequestContext.resourceInfo` for the request filter (UoW 5, point 3); `RequestCompletion.beforeWrite`, after the response filters and before the status and the headers go out, whose exception becomes the response through the mappers, for the commit (point 1); `RequestCompletion.afterCompletion`, once per request, also for a 204, a `HEAD` and a response whose writing failed, for the end (point 2); the unmapped exception's 500 through the response filters and these stages (point 4). 7.1 |
| Waiting | Counterparts that wait on Node.js, unless the ORM is direct style only | Direct style on every runtime (ORM Q-O5), so its provider is synchronous (UoW 5, point 5) | `RequestCompletion` is synchronous; a request filter may still wait (8.2) |
| The mapper's resolver | The ORM's, through the mapper (JM 16.4) | Unchanged | None |

Two points of the built stages that the ORM's provider has to know. `beforeWrite` may run twice for one request: when it throws, the mapped answer passes the response filters and `beforeWrite` again, so a provider that has committed or rolled back does nothing the second time. And `afterCompletion` is given the exception that ended the request, or none, never the one a mapper answered, which the response's status shows already. The scenario `completion` of `server-tests` plays both, with a stand-in unit that commits writes and fails on request (C143).

A third point came back from the ORM's module once it was built on these stages (F-ORS-1, its `docs/orm-rs/report.md`): behind the REST servlet a request's properties were the runtime's own map, so the ORM's servlet filter and its REST provider could not find the unit the other had opened, and the module said to map only one of them. Since draft 0.15 they are the servlet request's attributes (9.5) **[V]** (C153).

Until the ORM's module is used, the application keeps its JPA code and its `TransactionFilter` (12.8).

### 12.8 The application

The migration is out of scope. For orientation, what each part of today's stack becomes:

| Today **(src)** | With Scala EE |
|---|---|
| RESTEasy's core; 123 resource classes and 504 methods at `38b80ce8`, 117 and 486 at `7ea314cd` (2.2) | This runtime. A class changes its imports, `Array(…)` in annotations, its `null` checks (A-RS6). RS0 deployed all 117 on three targets and sized them (B-RS5, B-RS6) |
| `ResteasyComponentExtension`, `ResteasyComponentIndex`, `ServerApplication` | Gone: discovery (9.1), nothing to switch off (7.3) |
| `UndertowCdiEmbeddedServer` in `ApplicationMain` | Servlet's CDI module starts the server; this project's adds the servlet (9.5) |
| Eight classes of mapper glue | `scala-ee-jax-rs-json` and `-json-mapper` (12.4) |
| `RestEndpoint`, `LinkBuilder`, the binding half of `RestActions` | The model (5.4); the invoker and typed links, if they stay (10.7) |
| `TransactionFilter` | Unchanged in shape: a request filter, a response filter, a writer interceptor. Later the ORM's (12.7) |
| `ProcessGateFilter`, `RestProcess`, `RestPresentation`, `ContentAnswers` | Stay the application's, on the model and on `Request.evaluatePreconditions` |
| 24 exception mappers; `SecurityInterceptor`, `FeatureGateFilter`, `RateLimitFilter` | Unchanged in shape; annotations are read as typed values |
| RESTEasy's client and its proxies for nine outside APIs, with Jackson (F13) | The client on the JDK's engine (11). A trait keeps its annotations, gains `@RestClient` and loses `Array(…)`; its synchronous results stay possible on the JVM (Q-RS17). The classes Jackson reads by its annotations become classes the mapper reads, or trees; that is the larger part of the change |
| `HttpJson` and the 25 `Http…Service` classes of the frontend (F14, F15) | The client in the browser, with Scala EE UI's `scala-ee-ui-rest` above it (12.9): `@RestClient` traits or calls by link, the language of the page as a request filter, failures as exceptions that carry their entity |
| Uploads through `XMLHttpRequest` in three services (F17) | The browser engine, if upload progress holds **[E]** (11.4); until then they stay as they are |
| Tests on RESTEasy's mock dispatcher | The test kit (4.1) |

### 12.9 Scala EE UI

The client's first user is the browser side of scalajs-ui 2.0, which the owner has since placed in Scala EE UI: its browser module *is* scalajs-ui 2.0, on a kernel it shares with the other platforms, and scalajs-ui itself stays at 1.1.x **[D]** (UI Q-UI1, ADR-UI12). What 2.0 decided about REST is built there, in `scala-ee-ui-rest` for the JVM and Scala.js, which stands on this client and through it on the mapper (UI 5.1, 11.4), and 2.0's requests to the siblings stand as they were (UI 21.4). 2.0's architecture decides that the browser calls the server through this client and states what it needs (scalajs-ui 9.2, XR-U5) **[D]**. Point by point, with what CL1 and CL2 have built (E-RS9):

| scalajs-ui 2.0 needs | In this design |
|---|---|
| Artifacts for Scala.js that link in a browser and on Node.js | The API, the common module, the client and the JSON modules are built for the JVM and for Scala.js (4.1); the `fetch` engine serves both hosts (11.4); the client's programs run in a browser as part of the build (18.3) **[V]**: `clientCheck` runs them on five hosts, headless Chromium among them |
| Every call asynchronous | `rx()` and results typed `Future` on every platform (11.2, 11.3). The synchronous invoker does not work on the JavaScript backend and says so at once (11.4) **[V]** |
| A connector on `fetch`, with cancellation | `FetchEngine`; `Cancellation`, which a disposed component or a newer request triggers (11.4) **[V]** |
| JSON through the mapper built with `permitAll`: reading into a new model, merging into an existing one, a difference document as a request entity | The client's half of the mapper's glue (12.4): the body reader and writer, `mergeInto` or the caller's own `mapper.merge`, a `Json` value as an entity (11.6). The difference itself is the mapper's `track`, its J6 |
| Client request and response filters | Jakarta's, with counterparts that wait (11.2). A request filter runs in the caller's turn, and with CDI the later stages run in the caller's contexts (11.4, 11.7), which is what the filter of a server-side render needs |
| A failure that carries status, headers and entity; problem documents and violation documents readable | The exception of a status carries its response, buffered, readable as `Json` **[V]**; as the mapper's problems with `MappedProblems.of(exception)` (11.6), built in RS5 **[V]** (C121), where a path element is a string or a number (C49) |
| Calls to a URL that a document supplied, besides calls through a resource interface | `client.target(uri)` and the fluent API; proxies over `@RestClient` traits (11.2, 11.3) **[V]**. `client.target(link)` and `invocation(link)` with the API's `Link`, and `response.links`, since 1.1 **[V]** (C148); drafts up to 0.13 counted `target(link)` as built, which it was not (F-AS11) |
| Clients and proxies obtainable as CDI beans | `scala-ee-jax-rs-client-cdi` (11.7), built in RS5 **[V]** (C121; E-RS15): the `Client` bean from the `ClientCustomizer` beans, every `@RestClient` trait a bean |
| Nothing of it in a page that makes no call | Nothing registers itself: no service lookup, no code that runs when a module is loaded, so a program that never reaches the client links none of it. With CDI a bean is part of every program that discovers it; a page without calls then has to be a program without the client's CDI module, which is the application's bundling and scalajs-ui's budget (its B-U1a). What the client costs a program that does use it is B-RS8 |

What 2.0 keeps for itself is its module `scalajs-ui-rest` (scalajs-ui 9.3), in Scala EE UI `scala-ee-ui-rest` (UI 5.1): a call that belongs to a component and is cancelled with it, form sessions, remote lists, the request of a server-side render, and failures as something a page shows. Nothing of that is asked of this project, and its own request value, `RestRequest` (F20), ends there.

Two of 2.0's decisions of 2026-12-06 meet this design: the mapper is used through the client, as its provider for JSON (its Q-U15 **[D]**), which is the client's half of 12.4; and the browser's resource interfaces are written in the frontend for now (its Q-U16 **[D]**), which is the first row of 11.3's table. Its roadmap set the date: its REST phase "starts when its first usable phase exists" (its R-U9, A-U12). In Scala EE UI that phase is UI5, CDI and REST, which needs the client (UI 22.1). CL1 and CL2 have built what it needs but the client's CDI module and the reading of the mapper's problems (E-RS9; 18.2), which RS5 built since (E-RS15), and UI1's sample already makes the proxy of its `@RestClient` trait `TaskApi` with it and runs against an in-memory server, on the JVM and Node.js (UI 22.4).

Scala EE UI asks one thing that 2.0 did not: client engines for Android, on the platform's HTTP stack, and for Scala Native, beside those on `fetch` and on the JDK's client (its XR-UI3, UI 21.4). The engine is an SPI (11.4), so each would be an engine of its own and no change of the client. Neither platform has a row of this project in 1.0 (13); both engines are candidates for later (18.2). **XR-RS7, to Scala EE UI: nothing is asked.**

---

## 13. Platforms

**[P]**, following Servlet 13:

| | JVM | Native image | Node.js, JavaScript | Node.js, WebAssembly with JSPI | Browser |
|---|---|---|---|---|---|
| The API and the common module | Yes | Yes | Yes | Yes | Yes |
| **The server** | | | | | |
| The runtime; synchronous resource methods | Yes | Yes | Yes, where they do not wait | Yes | — |
| `Future` results; stages that wait (8.2) | Yes | Yes | Yes | Yes | — |
| Providers and resource methods that block | Yes | Yes | No | Yes | — |
| A request body as it arrives | Yes | Yes | Buffered | Yes | — |
| The CDI module | Yes | Yes | Yes | Yes | — |
| The mapper's module, the server's half | Yes | Yes | Yes; a resolver that loads needs JM A-J10 or direct style | Yes | — |
| **The client** | | | | | |
| `rx()`, results typed `Future`, filters, proxies over traits (11.2, 11.3) | Yes | Yes | Yes | Yes | Yes |
| The engine (11.4) | The JDK's `HttpClient` | The same, TLS included **[V]** (A-RS12) | `fetch` | `fetch` | `fetch`; `XMLHttpRequest` for upload progress **[E]** |
| The synchronous invoker; results without a `Future` | Yes | Yes | No: an exception that names `rx()` | Yes **[V]** (E-RS9) | No |
| Cancellation; a read timeout | Yes | Yes | Yes | Yes | Yes |
| A connect timeout; TLS and proxy settings | Yes | Yes | — | — | The browser's |
| Headers such as `Cookie` set by the program (11.5) | Yes, but `Host` and `Connection`, which the JDK's client refuses, and `Proxy-*`, which it drops | The same | Yes, but `Host`, which `fetch` replaces, and `Keep-Alive`, on which it fails **[V]** (F-RS0-9) | The same | No |
| The mapper's module, the client's half; the client's CDI module | Yes | Yes | Yes | Yes | Yes |
| The in-memory engine of the test kit | Yes | Yes | Yes | Yes | — |

* **Shared code** uses what Scala.js's library has: `java.net.URI`, `java.util.UUID`, `java.util.regex` within its dialect, the streams, the charsets Servlet guarantees (Servlet 11.1) **[V]** (A-RS5). Text becomes bytes through the platform's encoder, not through Scala.js's emulated charsets, which cost ten times as much (C69, 7.3).
* **The CDI modules on a Scala.js row** need the container on the Compile class path, which Scala.js's linker links. RS0 found CDI's plugin adding it as a Runtime dependency and set the scope by hand (C58); since CDI's answer to Scala EE UI's XR-UI9 (its `dbe2a6e`, with XR-RS2) the plugin adds it in Compile on Scala.js and in Runtime on the JVM, and this build sets nothing (C127). Percent-encoding and decoding by RFC 3986 are code of the API's own, since `UriBuilder` encodes by component, which no platform class does.
* **No `java.time`, no `Locale`, no thread, no `synchronized`** that the floor does not hide; a class-file scan checks it (18.3).
* **The browser** is a target of the client and of what it stands on, not of the server. A browser program is linked to JavaScript here; WebAssembly in a browser is not a row of this table **[U]**. The client's Scala.js part reaches `fetch`, `AbortController`, `XMLHttpRequest`, `Blob` and `FormData` through small facades of its own and depends on no DOM library (11.4).
* **A server-side render** is the Node.js column: the same bundle as the browser's, with the host's `fetch` (11.4, F19).
* **Scala Native** has no rows in 1.0 **[U]**, and neither has Android, where the JDK's `HttpClient` does not exist. Scala EE UI asks for an engine on each (its XR-UI3; 12.9).

---

## 14. Security of the layer itself

This section is about what the layer must not do to its application **[P]**; who may call what is 12.6.

| Threat | Answer |
|---|---|
| An error response that tells an attacker about the inside | An unmapped exception is a 500 without an entity (7.6). RESTEasy's default disclosed the message until 7.0.6 **(doc)** (K26) |
| A parser the application did not ask for | No XML, no image and no data-source provider (7.3); RESTEasy's XML source provider was this year's vulnerability **(doc)** (K27) |
| A type chosen by the request | Types come from the model: the declared type of a parameter decides the reader. Nothing is instantiated by a name in a request |
| Large or slow input | The floor's limits apply to the head and the body (Servlet 14). They bound what this layer parses itself: the query and the path by the request line's limit, a form by the entity limit (`maxEntitySize`, 8.5), the headers by the header section's. Drafts up to 0.13 promised a limit of this layer's own for the number of form and query parameters and for the length of a matched path value; none was built, and none is planned while the floor's limits bound them, since the runtime parses a query or a form only when something asks for it (F-AS11; C152). Servlet's own `maxParameters` counts what the servlet API parses, which this layer does not use |
| A regular expression that takes exponential time | A variable with the default pattern is matched without an engine (6). A pattern is the application's own code; the deployment report lists every pattern, so that it can be reviewed |
| Header injection through a value the application sets | The floor refuses a header value with a line break (Servlet 14); `Response`'s builders hand values on unchanged |
| A resource method exposed by omission | A `ModelValidator` makes the application's rule a build failure (12.6) |
| A method the application did not write | `OPTIONS` and `HEAD` are answered from the model (6, 7.1): they show `Allow` and what `GET` shows, nothing else. `HEAD`'s body is dropped by the floor, on both engines **[V]** (C20, C65) |
| A separator hidden in a path | Servlet's container refuses a path with `%2F` with 400 before any servlet sees it, where Undertow lets RESTEasy bind `a/b` to one parameter **[V]** (C61). That is the default; `ServerOptions.AllowEncodedSlash` lets it through as `%2F`, which never separates segments (12.2, C125). The in-memory floor has none of the container's checks of a request target and hands such a request to the runtime, which answers 404 or 405 without an exception; through the servlet the container answers 400 (DR-31, C126) |
| A request's path that leaves its base | `UriInfo`'s absolute path and request URI are the base URI with the path as sent appended, never resolved against it, so `//host/x` below the base stays a path below it, where an application builds a `Location` from it **[V]** (C140, F-RS7-8) |

Cross-origin rules, rate limits and CSRF protection are the application's filters and handlers, as today.

The client is code in somebody's browser, or a server's way out to other servers. What it must not do **[P]**:

| Threat | Answer |
|---|---|
| A value that changes where a request goes | The values of a template and of a query are percent-encoded for their place (11.4), so a value cannot add a segment, a parameter or another host. The frontend's 25 services do this by hand today, call by call (F14) |
| Header injection through a value | The client refuses a header name or value with a line break before the engine sees it |
| Credentials sent where they do not belong | In a browser `credentials` is `same-origin` unless a call says otherwise (11.5). On the JVM there is no cookie jar (11.8). A redirect is not followed from `https` to `http`, which is the JDK client's own rule and in a browser the rule against mixed content; and `Authorization` does not travel to another origin, which is the Fetch standard's rule for that one header **(doc)** (E-RS5, M13). The JDK's client keeps it by itself, so no engine follows redirects with code of its own **[V]** (F-RS0-11). A header of the application's own that carries a token, such as `X-Api-Key`, travels on under both: it belongs on the target it is for (the last row) |
| An answer larger than the program expects | A limit for a response's body, as for a request's on the server (11.4): `maxResponseBytes` since 1.1, none by default, as Jakarta's client and RESTEasy's have none **[V]** (C147; DR-43). Up to draft 0.13 this row stood without a limit built |
| A server certificate nobody checked | No switch for it. RESTEasy ships a `PassthroughTrustManager` among its engines **(src)** (K30), for a builder option that turns the checks off, `ResteasyClientBuilder.disableTrustManager()` **(src)** (E-RS5, M28, R11); here trust is the JVM's `SSLContext`, which the application may give the JDK engine, and in a browser the browser's. The default engine refuses a certificate nobody vouches for, and one of the application's own works through its `SSLContext`, in a native image too **[V]** (E-RS6, report 3.3; A-RS12) |
| A type chosen by the response | As on the server: the declared result type decides the reader; nothing is instantiated by a name in a response |
| A link in a response followed blindly | `client.target(link)` calls what the server sent. In a browser the same-origin rule and `credentials` bound it; on the JVM the application decides which origins it follows. The links are the application's (N-RS5) |
| A token in a request to the wrong server | Request filters are registered per client or per target (11.6); a filter that adds a token belongs on the target of the service it is for |

A CSRF token, where the server wants one, is a request filter of the application.

---

## 15. Performance and budgets

### 15.1 Concept

**[P]** What can be decided at deployment is decided there (5.5): a request walks one tree by its path segments, takes the plan of its resource method, and runs its stages in one method over arrays that the plan sorts by form, the members that answer at once apart from those that may wait (8.2). It asks no map by class, reads no annotation, tests no type against a trait, and builds no object for a stage that does not exist. RS0 measured why the last two count: a type test against a trait is a megamorphic lookup in V8, and a loop that calls a method per stage costs about as much again. The runtime as draft 0.3 described it kept 0.72 to 0.77 of the synchronous path on JavaScript, without the type tests 0.86 to 0.89, with its stages in one method 0.95 **[V]** (C37, C38; 8.2). `UriInfo`, the header views and the negotiation results are computed when first asked, in plain fields, not `lazy val`s. Text becomes bytes through the platform's encoder, which on Node.js costs a tenth of Scala.js's emulated charsets (C69). The client follows the same rule: a proxy's plans are made once, when it is created (11.3), and a call fills in values. Its own time is small against a round trip over a network; what counts for it in a browser is its size (B-RS8).

### 15.2 Budgets

RS0 has measured every subject (E-RS6, E-RS8), and the proposals below are set from its figures, as the siblings set theirs (CDI Q-C16, Servlet Q-S16). Each was **[P]** until the owner's word, which he gave on 2026-12-08: the proposals stand **[D]**, B-RS7 is profiled in RS6 and, if it stays short, its reached figure is put to him with its reason (E-RS4, section 6). The comparison is RESTEasy 7.0.5 on Undertow on the same machine, for a request of the application's kind: `GET` with one path parameter, one global filter, a JSON entity of about a kilobyte. The figures of B-RS1, B-RS2 and B-RS7 are ratios within one run: absolute rates on the development machine depend on where Windows puts the processes of its hybrid processor (`docs/rs0/exp6.md` 4), and the ratios on the processors a run has. Measured on Servlet's S5 and all 28 logical processors; on S6 and the performance cores alone the verdicts are the same, with B-RS1 at 1.11 to 1.15 and B-RS2 at 0.83 to 0.86, where S5 run in turn with S6 is alike **[V]** (`docs/rs0/exp6.md` 4.1). RS6 measured every budget again on the product, in one announced run on the performance cores: B-RS1 to B-RS4 and B-RS6 per class and per method are met, B-RS7 is missed and has been profiled, and B-RS5, B-RS6's fixed share and B-RS9 are above their lines; the reached figures are with the owner **[V]** (C128, E-RS16; `docs/rs6/report.md` 4). The owner took them as the lines for 1.0 with headroom, and B-RS7's 0.8 as an aim after 1.0 **[D]** (E-RS4, section 7; C132): RS6's reached figures plus about a quarter, rounded outwards.

| | Subject | RS0 measured **[V]** | Proposal |
|---|---|---|---|
| B-RS1 | Throughput on the JVM through the servlet adapter, against RESTEasy on Undertow | 0.985 to 1.020 over five rounds of 64 connections, 1.000 on average; p99 670 to 733 µs against 1878 to 2527 µs (experiment 6) | At least 1.0 with a p99 no worse, on the mean of three rounds (C67). **[V]** The product in RS4: 1.178 and 1.203 at 64 connections, p99 929 and 932 µs against 6,902 and 6,679; 0.985 at 4 connections with the same p99 (C102, E-RS13) In RS6: 1.196 and 1.358 at 64 connections, p99 744 and 783 µs against 6,263 and 2,265; 0.932 at 4 connections (C128, E-RS16) |
| B-RS2 | The same request against a bare servlet of this family that writes the same bytes | 0.888 to 0.934, 0.920 on average | At least 0.8: the cost of matching, binding and the pipeline, on the mean of three rounds (C67). **[V]** The product in RS4: 0.882, 0.877 and 0.862; the string form 0.91 to 0.92 (C102, E-RS13) In RS6: 0.904, 0.952 and 0.809; the string form 0.942, 0.999 and 0.817 (C128, E-RS16) |
| B-RS3 | Time of a match with 500 resource methods against 5 | 1.05 on HotSpot, 1.02 to 1.05 on Node.js; 0.7 µs and 3 µs a match (experiment 5). The runtime's tree in RS1: 1.06 on HotSpot, 1.03 in a native image, 1.04 on Node.js; 0.55 µs, 0.90 µs and 2.5 µs a match among 486 **[V]** (C79; E-RS10) | At most 1.5 times (C35) **[V]** In RS6: 1.04 on HotSpot, 1.02 in a native image, 1.05 on Node.js (C128, E-RS16) |
| B-RS4 | The synchronous path with and without waiting counterparts in the application | No allocation by the mechanism; noise on HotSpot, in a native image and on WebAssembly; 2 to 5 % on Node.js with JavaScript, after C37 and C38 (experiment 4). The real runtime in RS3: 1.00 on the four targets, alone and mixed, and exactly the same bytes with the counterparts as without; against RS2's runtime, which has none, noise on HotSpot, JavaScript and WebAssembly and 2 to 4 % in a native image, 40 to 50 ns a request of RS3's runtime, not yet located (`docs/rs3/report.md` 4.2) **[V]** (C100; E-RS12) | No allocation; no difference beyond noise, and at most 5 % on JavaScript (C43) **[V]** In RS6: 1.00 on the four targets, alone and mixed, and the same bytes with the counterparts as without (C128, E-RS16) |
| B-RS5 | Building and validating the model of 500 resource methods | The application's 486, cold: 239 ms on HotSpot, 8.5 ms in a native image, 90 ms on Node.js. The runtime's whole deployment in RS1, with the plans, the converters, the templates compiled and the report: 282 ms, 11.4 ms and 104 ms cold, 8.6, 6.8 and 25.5 ms warm **[V]** (C79; E-RS10). Added to CDI's cold bootstrap: 217 ms on HotSpot (165 to 382), 10.3 ms in a native image (2.3 to 12.6), 100 ms on Node.js | RS1's figures as the line, measured again by RS4 with CDI. **[V]** In RS6: 340 ms, 13.2 ms and 140 ms cold, 8.8, 7.5 and 33.0 ms warm, above the line by 16 to 35 % cold, the deployment work of RS2 to RS5; RS6's figures are put to the owner as the new line (C128, F-RS6-5; `docs/rs6/report.md` 4.4, 8). **[D]** The line for 1.0 (the owner, 2026-12-08, E-RS4 section 7: RS6's figures with headroom): at most 450 ms on HotSpot, 18 ms in a native image and 200 ms on Node.js cold, 11, 10 and 45 ms warm (C132) |
| B-RS6 | The API and the runtime in a Scala.js program, `fullLinkJS`, gzip; the cost per resource class | 35.4 KiB without the mapper; 0.31 KiB per resource class with its first method, 0.08 KiB per further method; the application's 117 classes 65.7 KiB (JM's J5 report, F-J5-1, in mind) | These figures as the line. **[V]** In RS6, unminified: 0.29 KiB per class with its first method, 0.07 per further method, the application's 117 classes 61.3 KiB, met; the runtime's fixed share beside the mapper 157.0 KiB, missed, since `build()` reaches the whole pipeline of RS1 to RS5; put to the owner as the new line (C128, F-RS6-4; report 4.4, 8). **[D]** The line for 1.0 (E-RS4 section 7): the fixed share at most 200 KiB; per class and per method as before (C132) |
| B-RS7 | Throughput on Node.js, JavaScript, against a bare servlet there | 0.505 to 0.566, 0.539 on average; the `String` form 0.656 to 0.699. Of a request's 47 µs the adapter takes 8, the mapper 6.3, the REST layer 5 (experiment 6) | At least 0.8 for the `String` form, the entity form reported beside it; about 0.8 is expected after C69 and C70 (C68). **[V]** The product in RS4, with C69 and C70 built: the string form 0.662, 0.667 and 0.645, the entity form 0.52 to 0.53: **missed**, not located; RS6 profiles it or revises the proposal (C102, F-RS4-12 of `docs/rs4/report.md`). **[V]** In RS6, profiled: the string form 0.694, 0.570 and 0.672, the entity 0.50 to 0.56; no hotspot, the REST layer's 14.6 µs of a request's 43.8 µs of CPU spread over Scala.js's object methods, Scala's collections and the runtime's steps; the reached figure, 0.65 to 0.69, is put to the owner with 0.8 as an aim after 1.0 (C128, F-RS6-3; report 4.3, 8). **[D]** The line for 1.0 (E-RS4 section 7): at least 0.55 for the string form and 0.45 for the entity, below every round RS6 measured; 0.8 for the string form stays the aim after 1.0 (C132) |
| B-RS8 | The client in a browser program, `fullLinkJS`, gzip: the API, the common module, the client and `scala-ee-jax-rs-json`; then with the mapper's module; then the cost of one `@RestClient` trait and of one of its methods | Gzip, with Closure and unminified as the two bounds: the fluent API with the JSON tree +31 to +56 KiB over a program with Reflection's plugin (75 to 129 KiB); the mapper +117 to +198 KiB; the first `@RestClient` trait +17 to +20 KiB; a further method nearly nothing (E-RS6, report 4). The client's test program, with the mapper, `fullLinkJS`: 456.1 KiB gzip after RS1, 483.1 KiB after RS2, +27.0 for the shared selection, chains and built-in providers and the API's `Response` **[V]** (C91; E-RS11) | Figures. What they are weighed against: the frontend's `HttpJson` is 240 lines (F14), and scalajs-ui sets ceilings for its bundles after its own measurements (its B-U1, Q-U11), which Scala EE UI keeps (A-RS14). The mapper's and CDI's own sizes are theirs (JM B-J4, scalajs-ui B-U4). **[V]** In RS6, on the product, unminified: the fluent API with the JSON tree +174.7 KiB over 128.9, the mapper +139.5, the first trait +20.5, a further method +0.2 (C128; report 4.4) |
| B-RS9 | The client's own time for a call through a proxy, without the engine: the plan, the filters, the conversions | 0.8 to 1.3 µs on HotSpot, 2 to 6.5 µs on Node.js with JavaScript, 2 to 8 µs with WebAssembly, the mapper's reading the larger part; a proxy's creation 18 to 34 µs (E-RS6, report 4) | A figure in microseconds per platform: these. **[V]** In RS6: 1.2 to 1.4 µs on HotSpot, 2.4 to 8.0 µs on JavaScript, 2.5 to 9.5 µs on WebAssembly, a proxy made in 18 to 33 µs; above RS0's by microseconds, the pipeline the client shares with the server; put to the owner as the new line (C128; report 4.4, 8). **[D]** The line for 1.0 (E-RS4 section 7): at most 2 µs on HotSpot, 10 µs on JavaScript and 12 µs on WebAssembly a call, 45 µs for a proxy's creation (C132) |

---

## 16. Decision records

Each is *Proposed* until the owner's answer to the question it names, or his word on the document, makes it *Accepted*. **Accepted** on 2026-12-07 with his yes to the recommendations (E-RS4, section 2): ADR-RS01 (Q-RS1), ADR-RS05 (Q-RS2), ADR-RS07 (Q-RS5, Q-RS6), ADR-RS09 (Q-RS3) and ADR-RS12 (Q-RS17, with his word that there is a client, E-RS3); and the same day with his yes to the server's six (E-RS4, section 3): ADR-RS08 (Q-RS7, Q-RS8) and ADR-RS11 (Q-RS14). ADR-RS10 waits for Q-RS10. ADR-RS02, -RS03, -RS04, -RS06 and -RS13 name no question and are **Proposed** until his word on the document; RS0 has revised two of them (ADR-RS03, ADR-RS06). **Accepted** on 2026-12-08 with his "alles wie empfohlen" to the seven points put to him for 1.0 (E-RS4, section 6): ADR-RS10 (Q-RS10), and ADR-RS02, -RS03, -RS04, -RS06 and -RS13 as they stand.

**ADR-RS01 — The floor is the servlet container, behind a seam** (Q-RS1; 9.5, 12.2).
*Context.* RESTEasy's core is independent of its server. The application runs it in a servlet deployment and injects the servlet request. CDI's contexts are driven by Servlet's CDI module. *Decision.* The runtime is written against `RestExchange`; the adapter of 1.0 is a servlet. *Consequences.* The first phases need no floor at all. A second adapter on the HTTP core is possible without touching the runtime. *Rejected.* The core only: CDI's contexts and the servlet request would have to be provided a second time. Both from the start: two adapters to keep equal before one is proven.

**ADR-RS02 — The resource model is built once from Reflection and is public** (5).
*Context.* No run-time reflection; the application derives the same contract three times. *Decision.* An immutable model, the only source of the runtime's decisions, readable by application code. *Consequences.* Its shape is API and frozen with 1.0. *Rejected.* An internal model with `ResourceInfo` alone: it is what forced the application's glue.

**ADR-RS03 — The specification's matching, compiled** (6).
*Decision.* A segment tree with precomputed order; no wider matching; the readings D1 to D9 where the text is silent; an ambiguity that no request can resolve fails the deployment, a tie on a wildcard is a warning, and literal templates that shadow variable ones are reported (C32 to C34). *Consequences.* Requests match as the specification says, which RESTEasy's default does not in four points; on the application's own 486 methods the two agree on every request **[V]** (C31). *Rejected.* A simpler "longest literal prefix wins" router: it would answer some requests with another method than JAX-RS does. RESTEasy's default as the model: it departs from the text in four points (M17), each of which the corpus shows (C31).

**ADR-RS04 — One pipeline, one plan per resource method** (5.5, 7).
*Decision.* Jakarta's order of stages; everything a stage needs is selected at deployment. *Consequences.* Providers cannot be added after deployment. *Rejected.* Lookup per request with a cache, as RESTEasy: more to tune, and class-keyed maps on every platform.

**ADR-RS05 — Six extension points may wait** (Q-RS2; 8.2).
*Context.* Providers are synchronous in Jakarta REST; the application's reach the database; Node.js cannot block. *Decision.* Counterparts that return a `Future`; a completed future continues in the same turn. *Consequences.* Part of the provider API exists twice. The same application code can run on the JavaScript backend. *Rejected.* Direct style only: it makes the whole REST layer on Node.js depend on one backend, against the baseline Servlet decided (Q-S1). Suspend and resume on the contexts, as RESTEasy: imperative, easy to leave a request hanging, and no result type.

**ADR-RS06 — A closed world, validated at deployment and at build time** (9).
*Decision.* Discovery through the registry or a list; one exception with all problems; under CDI, CDI definition errors on the resource class's bean, so that they come with CDI's own **[V]** (C54). *Rejected.* A build task of this project's own: CDI's already runs the bootstrap. Deployment problems in `AfterDeploymentValidation`: they vanish behind any definition error of CDI's.

**ADR-RS07 — Jakarta REST 4.0 in Scala types** (Q-RS5, Q-RS6; 10).
*Decision.* Names and roles of 4.0; the type mapping of 10.1; value types complete in the API; the legacy of 10.4 removed. *Rejected.* Jakarta's API over this runtime: it is shaped by `null`, `Class` and reflection, and compatibility is not a goal. 5.0 as the model: it is at its first milestone.

**ADR-RS08 — Injection is CDI's; a resource instance per request is dependent** (Q-RS7, Q-RS8; 9.3, 12.3).
*Decision.* `@Inject` everywhere but on parameters; `@Path` and `@Provider` as stereotypes, whose classes the extension adds itself (C51); invocation through CDI's invokers. *Consequences.* Interceptors work on resource methods without a client proxy **[V]** (C52, C53). Without CDI the runtime still works, with `@Context` parameters only. *Rejected.* `@RequestScoped` resources as in RESTEasy: a client proxy and a proxy shape for each of 123 classes, and classes that Reflection cannot proxy would fail.

**ADR-RS09 — The mapper's glue is a module of this project** (Q-RS3; 12.4).
*Decision.* Reader, writer, `@UseView`, binders for prepared changes, problems; loading and preparation behind SPIs. *Consequences.* The mapper's document changes its 16.5. The module is the first user of binders and of waiting stages. *Rejected.* In the application: every application writes it again. In the mapper's repository: the mapper would depend on a REST API.

**ADR-RS10 — Security is a seam; errors do not leak** (Q-RS10; 7.6, 12.6, 14).
*Decision.* `SecurityContext`, set by the application; no role annotations; a 500 without an entity for what nobody maps.

**ADR-RS11 — A parameter is required unless its type or a default says otherwise** (Q-RS14; 7.2).
*Decision.* `Option`, a collection or `@DefaultValue` make a parameter optional; else its absence is a 400. *Consequences.* A recorded difference from Jakarta REST, where the value would be `null` or zero. *Rejected.* Zero and `null` as defaults: there is no `null` in this API, and a silent zero is a bug waiting.

**ADR-RS12 — The client: Jakarta's client API over engines that return a `Future`, with proxies from Reflection** (Q-RS17; 11).
*Context.* The owner names a JAX-RS client among the members the browser side of scalajs-ui 2.0 uses (E-RS3), now Scala EE UI's browser module, and scalajs-ui states what it needs (12.9). A browser cannot block. The application's JVM clients are synchronous proxies over annotated traits (F13); its frontend writes each call by hand (F14). *Decision.* Jakarta's names and roles. `rx()` with a `Future` is the asynchronous form on every platform; the synchronous invoker stays where the platform blocks. Proxies over `@RestClient` traits, from shapes written at build time, planned and checked when they are created. One seam to HTTP, with engines for `fetch` and for the JDK's client. Cancellation as a value. *Consequences.* One trait and one set of providers work in a browser, on Node.js, on the JVM and in a native image. A part of Jakarta's client API is gone (10.4). A browser's rules show in the API (11.5). *Rejected.* RESTEasy's structure, engines that block with an asynchronous extension: none of it runs in a browser. An API of `Future`s only, without Jakarta's shape: the JVM's callers would change more than they must, and the project's name would promise what the API does not keep. Clients generated from the server's model or from OpenAPI: a generator and a second source of truth, where a comparison gives the check (11.3).

**ADR-RS13 — The runtime and the client share a common module, and neither contains the other** (4.1, 4.2).
*Context.* RESTEasy's client requires its core, so every client carries the dispatcher and the registry (K30). A browser program pays for what it links, and scalajs-ui wants nothing of the client in a page that makes no call (12.9). *Decision.* What both sides need is `scala-ee-jax-rs-common`: the reading of annotated members, parameter conversion in both directions, the provider registry with its order, the built-in entity providers, the mechanism for stages that wait. The runtime and the client depend on it and not on each other; only the test kit knows both. *Consequences.* One more artifact, which is not API. A provider module such as `scala-ee-jax-rs-json` serves both sides by standing on the common module alone. *Rejected.* The client on the runtime, as RESTEasy: the server in every browser bundle that the linker cannot prove unused. Two copies of the shared code: two behaviours for one annotation.

---

## 17. Risks, assumptions and open questions

### 17.1 Risks

| | Risk | Likelihood, impact | Answer |
|---|---|---|---|
| R-RS1 | Matching, negotiation or the order of providers deviates from the specification in a corner, and another method answers than on RESTEasy | Low since RS0, high | The specification read by chapter in RS0; a corpus of templates and requests sent to RESTEasy as well (18.3); every difference recorded. Measured: every difference from RESTEasy on 2103 requests has its reason, and none lies in the application's own requests **[V]** (C31) |
| R-RS2 | Stages that wait make the provider API twice as large and the pipeline slower or harder to reason about | Occurred in RS0 and removed, medium | Six points, not all; one rule for chains, verified on both sides (A-RS4); B-RS4. The mechanism as draft 0.3 described it cost JavaScript a quarter of the synchronous path; the plan's arrays per form and the stages in one method brought it to 5 % at most (C37, C38), and the real runtime to nothing measurable (C100) |
| R-RS3 | The floor is built (Servlet's S2, S4 to S6) and RS0 ran on it, with three gaps (XR-RS1); the ORM is undecided, and the owner has set it aside for now (E-RS4, section 5), so the mapper's glue meets an ORM that does not exist. Since 2026-12-08 the ORM exists and has answered XR-RS6 (12.7), which leaves the risk to the mapper's side | Medium, medium | The runtime needs no floor until RS4 (18.2); the adapter is small (115 lines in RS0); loading and the unit of work are SPIs the application fills, over JPA until the ORM exists (12.4, 12.7) |
| R-RS4 | Reflection lacks something the model needs, or describing the application's resource classes and their parameter types costs too much in a Scala.js program | Low, medium | RS0, experiments 1 and 2 (A-RS1, A-RS3); B-RS6. Measured: all 117 classes at `7ea314cd` with their 486 methods add 65.7 KiB gzip **[V]** (B-RS6) |
| R-RS5 | The mapper's module is designed against questions the mapper and the ORM have not answered (views against fetch plans, JM Q-J2; the asynchronous entry point, A-J10; references) | Medium, medium | The server's half of the module is late in the roadmap (RS5) and small, and its SPIs are the places that change. The half the client needs early (reader, writer, merging, problems) touches none of those questions |
| R-RS6 | The API is frozen before the application has moved a feature onto it | Medium, high | No freeze before the pilot (RS7), as Servlet (R-S8) |
| R-RS7 | Jakarta REST 5.0 takes a direction that makes this API look dated the year it appears | Low, low | Injection is already CDI's here; 5.0 is reviewed before the freeze (Q-RS5) |
| R-RS8 | Scope: the application's `RestProcess` and `RestActions` are 77 kB of glue, and every part of it looks like a feature this layer could have | Medium, medium | N-RS5; the two candidates are experimental and decided with the pilot (10.7) |
| R-RS9 | A difference from Jakarta REST that was chosen for Scala (required parameters, `None` as 204, no field injection) surprises the developer G-RS1 is written for | Medium, low | Few, each recorded in `docs/differences-from-resteasy.md` with its reason (18.3); Q-RS14, Q-RS15 |
| R-RS10 | CDI's stereotypes, invokers and dependent instances do not combine as 12.3 assumes | Did not occur in RS0, high | RS0, experiment 3 (A-RS8): they combine on four targets once the extension adds the classes itself **[V]** (C51, C53). The fallback was `Unmanaged` with `InterceptionFactory`, or `@RequestScoped` as RESTEasy |
| R-RS11 | A browser's rules (cookies, headers a program may not set, failures of other origins that show no reason, no connect timeout, no blocking) make the client behave differently from Jakarta's API and from itself on the JVM, and a developer finds out late | Medium, medium | The differences are one table of the document and of the guide (11.5); what cannot work on a platform fails when a proxy is created, not at a call (11.3); the client's programs run in a browser as part of the build (18.3, A-RS11) |
| R-RS12 | The client is built first (Q-RS4) and finished long before the server. When the family publishes, the API artifact is published with the client, and its server half is frozen before any application has used it | Medium, high | Q-RS11 decides what is published when. If the client's artifacts are published before the server's: the types only the server uses are outside the compatibility promise until the server's pilot (RS7), marked so in the API and left out of `apiCheck`; the types both sides share (the annotations, `Response`, `MediaType`, the provider traits) are exercised by the client itself |
| R-RS13 | Scala EE UI's browser module, which is scalajs-ui 2.0, builds on the client while this project's API still moves, and each change of it costs work there | High, medium | The same holds for every sibling it builds on, and it pins what is in the local repository per phase (scalajs-ui R-U4, which Scala EE UI carries as its R-UI11). The client's API is not frozen before Scala EE UI's phase UI5 has used it, as the server's is not before its pilot (R-RS6) |

### 17.2 Assumptions

| | Assumption | Verified in | State |
|---|---|---|---|
| A-RS1 | Reflection's registry gives the model everything of 12.1, identically on all four targets | RS0 | Verified (E-RS6, F-RS0-6) |
| A-RS2 | The specification's annotation inheritance can be had from `declaredAnnotations` and `Method.overridden` | RS0 | Verified, through `annotations`, which holds the inherited ones marked `isInherited`; `overridden` is empty where the trait is not described (F-RS0-2) |
| A-RS3 | Bean parameter classes and the other types a plan names are described under `reflectionScope := Annotated` without configuration per class; if not, a setting of the build names them | RS0 | Verified (F-RS0-5) |
| A-RS4 | The rule for chains with a waiting member (8.2) can be explained in a paragraph and implemented without cost to synchronous chains | RS0 | Verified for the client's filters and writer chain, with the narrower rule of 8.2 (F-RS0-8), and for the server's chains on four targets (C39), with two additions: on the JVM a wait inside `proceed()` must let the request's own turns run (C40), and reader interceptors have no counterpart (C41) |
| A-RS5 | `java.net.URI`, `java.util.UUID` and `java.util.regex`, for the patterns people write in templates, are sufficient on Scala.js | RS0 | Verified, but for `\p{…}` classes and lookbehind on the JavaScript backend with ES2015 output (F-RS0-4) |
| A-RS6 | The application's resource classes move with changes of imports, annotation arguments, `null` checks and names only | RS7 | **Verified** in RS7's pilot: 54 of the patch's 63 removed lines are imports and annotation arguments, the rest two names and two `null` checks; no type changed since the mapper's 1.0 (F-RS7-1, C141); no method body changed but one argument (C136; `docs/rs7/report.md` 2.4) |
| A-RS7 | A call of a resource method outside a request has a meaning for request-scoped beans that the application's MCP tools can live with | RS5, RS7 | **Verified** in RS7's pilot: inside the MCP endpoint's request the call has that request's identity, and the tool asks the method's own policy; outside every request a method without request-scoped beans answers, and with a request context the caller activates through CDI the REST request's own beans say that there is none (F-RS7-3, C136; `docs/rs7/report.md` 2.5). RS5's prototype: no request outside HTTP, so a resource whose constructor takes from one is refused with its reason, and with CDI the call runs in the caller's contexts (F-RS5-9) |
| A-RS8 | CDI as built lets an extension make `@Path` and `@Provider` classes beans by a stereotype, build invokers for their methods, and hold one dependent instance for the stages of a request, on every target | RS0, RS4 | Verified on four targets, with one change: the stereotype gives the scope, and the extension adds the classes itself (C51 to C53). Verified again by the product's module in RS4, with a native image without metadata (E-RS13) |
| A-RS9 | The servlet container as S2 to S4 build it gives the adapter what 12.2 lists; where not, XR-RS1 | RS0, RS4 | Verified for the adapter's four rows on S5 and again on S6 (experiment 6), with three gaps: the prefix as sent is the adapter's to compute (C62), and the encoded slash and a client that half-closes are XR-RS1's points 5 and 6 (C61, C66). RS4 on S6 (E-RS13): the adapter has everything it needs for the seam of 9.5, with its own queue of turns and its own timers; the rows of CDI hold but for `Startup` and `DeploymentCustomizer`, and a later turn's failure, roles and a client's leaving are XR-RS1's points 7 to 10. RS6 on S7 (E-RS16): the four open points answered, the encoded slash and the half-close as options, probed on four hosts |
| A-RS10 | The specification says what drafts 0.1 to 0.3 marked (k) | RS0, the survey | Verified with corrections: of the client's, part 1's M1 to M13; of the server's, M17, M21, M22, M23 and M25 corrected (C14 to C18) and M15 no statement of the specification (C22). No (k) is left |
| A-RS11 | `fetch` in a browser and on Node.js behaves as 11.5 says, the headers a program may set on each included; and a run of the client's programs in a headless browser fits this project's build, as scalajs-ui's Playwright suite fits that project's | RS0, CL1 | Verified: 11.5 as measured; the browser run is one more host of the conformance task (E-RS6) |
| A-RS12 | The JDK's `HttpClient`, TLS included, works in a native image built with `--exact-reachability-metadata` and without a metadata file of this project's; if it needs an option of the image build, that option is all | RS0 | Verified: TLS with an own `SSLContext` in a native image with no option and no metadata file |
| A-RS13 | Reflection writes a proxy shape for a trait that carries an annotation whose class has `@proxied`, also when that annotation comes from another artifact; the handler of a target-less proxy sees the called member with its parameters and its declared result type, `Future[Seq[BlogPost]]` with its arguments; the same on every target and in a browser | RS0 | Verified on all five hosts (F-RS0-7) |
| A-RS14 | What the client, the described traits and the entity classes add to a browser bundle stays within the ceiling scalajs-ui sets for a page that calls the server (B-RS8; scalajs-ui B-U1, Q-U11). A size above it is work in this project, not a reason against the client (E-RS3) | RS0, Scala EE UI's UI5 | Open. The client's share is measured (B-RS8). scalajs-ui 2.0 is now Scala EE UI's browser module (UI Q-UI1), and the ceiling the owner set there is for a form page with Validation and the mapper, 477 KiB gzip (2.0's Q-U11; UI B-UI5); none is stated for a page that calls the server. UI5 judges it. RS2 adds about 27 KiB gzip to the client's test program, likely as much to a page that calls the server, to be measured there when the client is next published to Scala EE UI (C91) |

### 17.3 Questions for the owner

Four questions shape the design and the order of its work. Each has options, a recommendation and what depends on it. The owner has answered all four **[D]** (E-RS4): Q-RS4 on 2026-12-06 in his own words, Q-RS1 to Q-RS3 on 2026-12-07 with his yes to the recommendations. The options stay as the record of what was weighed. Of the further questions ten are decided and four are open (17.3.5).

#### 17.3.1 Q-RS1 — What does the REST layer stand on? (decided)

Servlet leaves it to this document: "A REST layer could also stand on the core alone … That choice is its architecture's; both floors are public" (Servlet 12.7).

| | Option | For | Against |
|---|---|---|---|
| (a) | **The servlet container**, behind an internal seam; the HTTP core as a possible second adapter | It is how the application runs today. CDI's contexts, the injectable servlet request and the deployment are there (Servlet 12.2). It gives Servlet the spike it waits for (R-S8). The seam costs one small trait | A servlet request and response are created per REST request. As built that is about 2 kB per request beyond the core's, and a servlet path at 283,000 to 285,000 requests per second where the core alone reached 294,000 in its own run **[V]** (Servlet B-S1, B-S4): little, and not nothing |
| (b) | **The HTTP core only**, a handler | One layer less; nothing of the Servlet API in a REST application | CDI's request and session contexts would be driven a second time, by this project; `HttpServletRequest` could not be injected, which the application does in 37 files; servlets and REST would be two deployments |
| (c) | **Both, from the start** | Each application takes its floor | Two adapters before either is proven; twice the conformance runs |

**Decided by the owner [D]: (a)**, as recommended (E-RS4, section 2). The seam keeps (b) open at the price of a second small module, and RS0 measures what the servlet layer costs a REST request (B-RS2), which is the fact (b) would have to be justified by. RS0 measured the REST layer on it: at parity with RESTEasy on Undertow, with a third of its p99, and at 0.89 to 0.93 of a bare servlet on the same container **[V]** (B-RS1, B-RS2; experiment 6). What the servlet layer itself costs against the core is Servlet's figure in the table.

**What depends on it.** 4.1, 9.5, 12.2, 12.3; when RS4 can start; XR-RS1.

#### 17.3.2 Q-RS2 — How does a provider wait where nothing can block? (decided)

Servlet decided the same question for servlets (Q-S1): a baseline that works on every backend, and direct style on WebAssembly beside it. A REST layer has more places than a servlet where application code runs: filters, converters, readers, interceptors.

| | Option | For | Against |
|---|---|---|---|
| (a) | **Counterparts that return a `Future`** for six extension points (8.2), on every platform | The baseline works on the JavaScript backend and holds under either answer to the ORM's Q-O5. A provider written this way is correct everywhere. The JVM's synchronous providers are untouched | Six traits exist twice; a rule for chains is needed; application code that wants both platforms writes the waiting form |
| (b) | **Direct style only**: providers stay synchronous; on Node.js the program is linked for WebAssembly with JSPI | The API is Jakarta's, once. One way to write a provider | The REST layer on Node.js then stands on one backend and its conditions (Servlet 7.1); on the JavaScript backend no provider could load anything. It goes beyond what Q-S1 decided |
| (c) | **Suspend and resume** on the request and response contexts, as RESTEasy **(src)** (K12) | No second set of traits | A filter that forgets to resume hangs its request; no place for a converter's or a reader's result |

**Decided by the owner [D]: (a)**, as recommended (E-RS4, section 2), with (b) available beside it wherever Servlet's direct style is. RS0 builds the mechanism and measures that the synchronous path does not pay (B-RS4) before the API is written down. It did, on four targets: no allocation by the mechanism, noise but on JavaScript, and there at most 5 % after two changes of the runtime **[V]** (C37, C38, C43). The real runtime of RS3 measured it again: noise on JavaScript too (C100).

**What depends on it.** 7.1, 8.2, 10.3; the size of RS3; what the ORM's integration looks like (12.7).

**The client** would have needed the waiting form under every option. Its two filters have it: a program linked to JavaScript cannot block, in a browser as little as on Node.js, and a filter that renews a token has to wait (11.2). CL1 therefore builds the mechanism of 8.2 for them and for the interceptors both sides share; under (b) or (c) it would have served the client alone.

#### 17.3.3 Q-RS3 — Is the glue between the JSON mapper and HTTP a module of this project? (decided)

The mapper's document keeps the glue in the application "until that layer exists" (JM 16.5, Servlet Q-S9). This is that layer. For the client the owner has decided, in scalajs-ui's planning, that the mapper runs as the provider for JSON under this project's client **[D]** (scalajs-ui Q-U15). That such glue exists on the client's side is therefore settled; where it lives, and whether the server's side has the same, is this question.

| | Option | For | Against |
|---|---|---|---|
| (a) | **A module here**, `scala-ee-jax-rs-json-mapper`: reader, writer, `@UseView`, binders for prepared changes, problems; entity loading and preparation behind SPIs (12.4) | Eight classes of the application become a dependency. The view is checked at deployment. It is the test that binders and waiting stages are the right additions. scalajs-ui 2.0 counts on the same module's client half (12.9) | It commits this project to the mapper's open questions (R-RS5); a second family member to keep in step |
| (b) | **The application's**, with examples in the guide | Nothing to maintain here; every application shapes it as it likes | Every application writes the same 600 lines, and gets the body-in-a-converter trick wrong in its own way |
| (c) | **A module in the mapper's repository** | Next to the mapper's own tests | The mapper's build would depend on a REST API, against its rule that it depends on its foundations only (JM 4.2) |

**Decided by the owner [D]: (a)**, as recommended (E-RS4, section 2). The server's half is built late (RS5); the mapper's bridge to the Policy, which it meets, exists since the mapper's phase J5b. The half both sides share and the client's are built with the client (CL1), because scalajs-ui 2.0 expects the mapper as the client's provider for JSON; CL1 built them **[V]** (E-RS9). RS0's experiment 7 built the server's half against the mapper as built, in 109 lines, and found nothing the mapper lacks (C44). The plain JSON module, which needs `scala-ee-json` only, is not in question.

**What depends on it.** 4.1, 7.2, 10.7, 11.6, 12.4, 12.9; XR-RS3; the ORM's `EntityLoader`.

#### 17.3.4 Q-RS4 — Is the client built ahead of the server? (decided)

**Decided by the owner [D]** on 2026-12-06, in this project's thread, while draft 0.1 was written (E-RS4, section 1):

> Bitte in der implementierung mit JaxRS Client anfangen, den brauchen wir zuerst

The implementation begins with the JAX-RS client, because it is needed first. That is option (a) of the table below, which stays as the record of what was weighed.

That a client is part of this project is the owner's word as well (E-RS3), and what it has to offer is written down (12.9). The question was the order. scalajs-ui 2.0 is planned in phases, of which the first four do not need the client and the fifth, REST, cannot start without it (scalajs-ui R-U9); its measurements start on 2026-12-08 **[D]**. The server's later phases wait for others: the servlet container is built (Servlet's S2), and the adapter needs its S4 and S5 (R-RS3). The client waits for nothing that is not built: Reflection, CDI and the mapper exist.

| | Option | For | Against |
|---|---|---|---|
| (a) | **The client first**: RS0 with the experiments the client needs, then CL1 and CL2, then RS1 to RS7. After each client phase its artifacts go to the local repository at the owner's word, and scalajs-ui 2.0 builds against them as it builds against the other members | scalajs-ui's REST phase finds its client. The client is the smaller product and stands on what exists. It proves the half of the API both sides share (the annotations, `Response`, media types, the provider traits, the common module) before the server builds on it | The application's server stays on RESTEasy longer. The server's half of the API is designed and not used while the client is built (R-RS12) |
| (b) | **The server first**, the client after RS5 | The server is what the first request asked for. The mapper's glue exists whole when the client needs its half | scalajs-ui 2.0 waits at its fifth phase for five of this project's, of which the later ones wait for Servlet; or it writes a layer of its own in between, which its architecture has just withdrawn (its ADR-U08) |
| (c) | **Interleaved**: CL1 first, which is enough for scalajs-ui's REST phase to start; then RS1 to RS3, which need no floor; CL2 when scalajs-ui wants interfaces | Both users move. The common module is exercised from both sides early | Three changes of subject in one repository, for an owner who works on one thing at a time |

**The recommendation was (a)**, and (c) if the application's server becomes urgent while scalajs-ui is still in its first phases.

**What the decision fixes, and what this project reads into it.** It fixes where the work begins. Read into it **[P]**, and the owner's to correct: the client's part of RS0 comes before the client's first phase, because it is the client's proof of concept (18.1); CL2 follows CL1 directly, as in (a), where (c) would place the server's first phases between them; and the server's phases follow the client's, unless he places another repository in between (18.2). None of this publishes anything outside the machine: scalajs-ui 2.0 follows the family's joint publication **[D]** (its Q-U14), and what that publication contains of this project is Q-RS11.

**What happened since** (E-RS4, section 5). At the owner's word the proxy client came first, as far as Scala EE UI needs it: CL1 and CL2 were built in that scope and published to the local repository (`60fc8d1`, E-RS9). His word to go on with everything but the ORM then began the server's part of RS0, which RS1 follows.

**What depends on it.** 18.1, where the experiments the client needs come first; 18.2; the first item of XR-RS1, which the client's first phase turned out not to need (12.2); Scala EE UI's roadmap, which took over scalajs-ui's; R-RS12, R-RS13.

#### 17.3.5 Further questions

Ten of these are decided **[D]**: Q-RS5, Q-RS6, Q-RS12 and Q-RS17 with the owner's yes of 2026-12-07 to the recommendations (E-RS4, section 2), and Q-RS7, Q-RS8, Q-RS9, Q-RS13, Q-RS14 and Q-RS15 with his yes of the same day to the server's six (E-RS4, section 3). The last four, Q-RS10, Q-RS11, Q-RS16 and Q-RS18, are decided **[D]** with his "alles wie empfohlen" of 2026-12-08 to the seven points put to him for 1.0 (E-RS4, section 6). None is open.

| Id | Question | Recommendation | Depends on it |
|---|---|---|---|
| Q-RS5 | Which version is the model: Jakarta REST 4.0 (Jakarta EE 11), or 5.0, which is at its first milestone for Jakarta EE 12 and whose main change is the alignment with CDI **(doc)** (K25, K26)? | **Decided [D]** as recommended: 4.0, as CDI stays on 4.1 (CDI Q-C11) and Servlet on 6.1 (Servlet Q-S4), and the application compiles against 4.0.0. From 5.0 only what the family's rules bring anyway: injection through CDI. Review 5.0 before the API freeze | 10; the conformance suite's chapters |
| Q-RS6 | Accessor style as decided for Servlet (Q-S8): members for getters without parameters, assignments for setters, getters with parameters kept? | **Decided [D]** as recommended: yes, the same rule in the same family | 10.1; A-RS6 |
| Q-RS7 | `@Context`: kept on parameters only, with `@Inject` for everything else? | **Decided [D]** as recommended (E-RS4, section 3): yes. Dropping it entirely is where 5.0 is heading, and would leave no REST without CDI; keeping it on fields would need injection by this runtime beside CDI's | 7.2, 9.3, 10.4, 12.3 |
| Q-RS8 | Under CDI, what is a resource class without a scope: one dependent instance per request, or `@RequestScoped` as in RESTEasy? | **Decided [D]** as recommended (E-RS4, section 3): dependent. The runtime sees the same lifecycle, and no client proxy is needed for 123 classes; RS0 verified it (C53). The difference shows only where another bean injects a resource class | 9.3, 12.3; R-RS10 |
| Q-RS9 | May the first release leave out sub-resource locators, server-sent events and multipart entities? The application uses none of them in JAX-RS (F2, F3, F7) | **Decided [D]** as recommended (E-RS4, section 3): yes, they come after 1.0. Each can be added without changing what exists. Locators need a rule for the class of the returned object in a closed world; a locator is a deployment problem until then | 6, 10.4; the size of RS1 to RS3 |
| Q-RS10 | Security: a seam only, without `@RolesAllowed`, `@PermitAll` and `@DenyAll`? | **Decided [D]** as recommended (E-RS4, section 6): yes, the seam `SecurityContext`, from Servlet's authentication or a filter of the application, as Servlet built Q-S7. The application uses none of them and has its own (F10) | 12.6; a later Scala EE Security |
| Q-RS11 | Does the rule that nothing is published until every member is at 1.0 include this project, which was not a project when it was made (Servlet Q-S12 and the mapper's Q-J10 ask the same)? And is this project one member or two: scalajs-ui 2.0, now Scala EE UI's browser module, follows the family's publication **[D]** (its Q-U14) and needs the client, not the server | **Decided [D]** (E-RS4, section 6): this project is one member, client and server together, published with the family as 1.0. The recommendation of draft 0.4, now withdrawn: the client's artifacts (the API, the common module, the client, the JSON modules, the client's CDI module) count as a member of their own, at 1.0 after Scala EE UI's REST phase (UI5) has used them, and are published with the family; the server's follow after its pilot in the application, with the mapper's recommendation for late members. Until then the API's server-only types are outside the compatibility promise (R-RS12) | 18; when the family and scalajs-ui 2.0 can be published |
| Q-RS12 | Names: project `scala-ee-jax-rs`; packages `com.anjunar.scalaee.rs` and below, after `jakarta.ws.rs`; artifacts as in 4.1, with `scala-ee-jax-rs` for the server's runtime, `scala-ee-jax-rs-client` for the client, the owner's word for it, and `scala-ee-jax-rs-common` below both? Or `scala-ee-rest` and `…scalaee.rest`, after the specification's present name? And the annotation on a client's trait: `@RestClient`, or `@RegisterRestClient` as in MicroProfile Rest Client, where `@RestClient` is the qualifier at the injection point **(doc)** (E-RS5, M4; required on the bean since its 4.0)? | **Decided [D]** as recommended: the names stand. The guide says that MicroProfile uses the name `@RestClient` for its qualifier (M4, MP1). `jax-rs` is the request's word and what a developer searches for; `rs` mirrors Jakarta's package as CDI's packages mirror theirs; the project's name for the runtime is the family's pattern (CDI, Servlet), with `scala-ee-jax-rs-server` as the alternative if two sides under one name confuse. `@RestClient`: short, and true without CDI, where nothing is registered; no qualifier is needed here, since the trait's type finds the bean | Everything that is published |
| Q-RS13 | May a parameter annotation omit its name and take the parameter's (`@QueryParam limit: Int`)? | **Decided [D]** as recommended (E-RS4, section 3): yes, with the explicit form kept. The price: renaming a Scala parameter renames a query parameter. Path parameters are checked against the template; for the others the deployment report is the record | 7.2, 10.2 |
| Q-RS14 | Is a parameter required unless its type is `Option` or a collection or it has a `@DefaultValue` (ADR-RS11)? | **Decided [D]** as recommended (E-RS4, section 3): yes; a missing one is 400 with its name. The alternative, Jakarta's zero for a missing number, needs no `Option` but hides a missing value | 7.2; R-RS9 |
| Q-RS15 | A resource method returns `Option[T]` and the value is `None`: 204, as Jakarta REST answers `null`, or 404? | **Decided [D]** as recommended (E-RS4, section 3): 204, the faithful translation; a missing resource is `NotFoundException`, as in the application today. 404 is what some frameworks do and what a `GET` usually means | 7.5 |
| Q-RS16 | Do the two experimental additions of 10.7, the call outside HTTP and typed links, belong to 1.0? | **Decided [D]** as recommended (E-RS4, section 6): both are built and ship with 1.0, marked experimental and outside the API freeze until the pilot carries them. The pilot carried both unchanged: they are API since RS7 (C133). Before: decide with the pilot. They are what the application's own glue needs, and nothing else depends on them | 10.7, 12.8; R-RS8 |
| Q-RS17 | Does the client keep Jakarta's synchronous invoker (`get()` and `post(entity)` without `rx()`; results without a `Future` in a trait), which cannot work on the JavaScript backend? | **Decided [D]** as recommended: yes. It is Jakarta's shape and what the application's nine JVM clients are written in (F13). Where the platform cannot block, a proxy is refused when it is created and a fluent call throws at once, naming `rx()`. The alternative, a client of `Future`s only, is one API on every platform and makes every caller on the JVM wait in so many words | 11.2 to 11.4; ADR-RS12; 12.8 |
| Q-RS18 | Under CDI, is every `@RestClient` trait a bean (11.7), and where does such a bean's target come from? | **Decided [D]** as recommended (E-RS4, section 6), and built in RS5 with a `ClientTargets` bean as the bean that replaces a target (11.7). Yes, in the client's CDI module, which scalajs-ui 2.0 asks for (12.9). The target is an optional argument of the annotation, a path under the page's origin or an absolute address (`@RestClient("/service")`), which a customizer bean may replace, for services whose address is configuration | 11.7; scalajs-ui 10.1 |

### 17.4 Requirements on the sibling projects

* **XR-RS1 Servlet** (12.2): a home for `LanguageTag` and `UserPrincipal` that a REST API can depend on without the Servlet API and without the engines, which RS1 can do without for now; withdrawn, the whole body as a `Future` (C63); done, the REST spike, as RS0's experiment 6; new from RS0, a wait inside `proceed()` on the JVM that runs the exchange's queued tasks (C40), the encoded slash let through or its refusal confirmed (C61), and `httpAllowHalfOpen` in the Node.js engine (C66); new from RS4 (C103), `Startup` and `DeploymentCustomizer`, which 12.2 had as built (F-RS4-1), a failure in a later turn that ends the response unfinished (F-RS4-2), the exchange's scheduler and clock for a servlet (F-RS4-3), and a principal, roles and a sign that a client left (F-RS4-5, F-RS4-11). Passed on by the coordinator; **every point answered** by Servlet on 2026-12-08, points 7 to 10 in its draft 0.12 and points 1, 4, 5 and 6 in its S7 (draft 0.13), and used here (C109 to C113, C125). Its parser review's fixes (its F-2 and F-4), released on 2026-12-08, are used as well (C139).
* **XR-RS2 CDI** (12.3), proposed by RS0, **met** on 2026-12-08 (CDI drafts 0.38 to 0.40): `Contexts.propagating` and a callback on a pending future in its documentation, and `Contexts.capturing(ec)`, an execution context that captures when it is made (C55); the runtime in Compile on a Scala.js row by the plugin itself, with Scala EE UI's XR-UI9 (C58). A-RS8 is verified in RS0 against CDI as built.
* **XR-RS3 The JSON mapper** (12.4): JM 16.5 revised, now that Q-RS3 is yes; the inverse of `Problems.toJson`, for the client's half of the glue and for scalajs-ui (its XR-U4), with a path element that is a string or a number (C49); proposed from RS0, its forms that take a `Type` refuse a view of an unrelated class (C45); new from RS7, and moved into the mapper's 1.0 by the owner (E-RS4, section 8), a polymorphic position whose subtypes include a class with type parameters of its own (the application's service root writes its modules as `Seq[DTO]`, and `DTO`'s subtypes include `Table[C]`): JM 6.7's **[U]** failed every write there; **met** in the mapper's 1.0, where such a subtype is no candidate of the position and a value of it is refused with its reason, so the pilot writes the application's position unchanged **[V]** (F-RS7-1, C137, C141). JM 16.5 is revised (its draft 0.25); the inverse and the refused view are **met** in the mapper's 1.1 (`74dd034`, its draft 0.26), and `master` uses both since draft 0.16 **[V]** (C154). Possibly later: `Json.parse` from bytes; the asynchronous entry point of A-J10 is the mapper's own.
* **XR-RS4 The Policy**: none. Its 11.5 can name this layer at its next revision. The id means this request here and nothing else: CDI's table of the requests it received lists "XR-RS4, JAX-RS, none" beside XR-J3 and XR-PP3, as that nothing more was asked of CDI, while this project's request to CDI is XR-RS2, met (F-AS11; C152).
* **XR-RS5 Validation**: none.
* **XR-RS6 The ORM**, to its architecture (12.7): an `EntityLoader`; the unit of work of a request as REST stages or as Servlet's set-up action; both in a waiting form on Node.js unless Q-O5 says direct style only. **Answered** by the ORM's design of its unit of work for 1.1 (UoW 4, 5): REST stages, direct style, the provider and the loader in its module `scala-ee-orm-rs`; the stages it asks of this layer are built in 1.1 **[V]** (C143, C144; the request below).
* **XR-RS7 Scala EE UI** (12.9): nothing is asked. It asks this project through scalajs-ui 2.0's XR-U5, which it keeps, and through its own XR-UI3, engines for Android and Scala Native; 12.9 is the answer. Its phase UI5 is the client's pilot (R-RS13).
* **RR-RS Reflection**, from RS0 (E-RS6), proposed and not sent: **RR-RS1**, a `val` of a stable object whose type is a final class as an argument of a `@reflect` annotation (F-RS0-1; the object form works meanwhile); **RR-RS2**, the TASTy inspector cannot read a Scala.js file that calls `js.Promise#then` with its static type (error R111; F-RS0-10; a dynamic call works meanwhile); Reflection 1.0.1, on which the family stands since 2026-12-08, reads such a file (the ORM's browser module calls `then` statically on it), and the `fetch` engine keeps its dynamic calls, which cost nothing. A-RS2, A-RS3 and A-RS13 needed nothing, and the server's part of RS0 asked nothing new (E-RS8). From RS1 (E-RS10): **RR-RS3**, a described class names its members that carry annotations but are not described, a protected or private resource method of a class without `PrivateAccess` among them, so that a framework can report what it cannot see (F-RS1-4; C74).


**Requests this project received** (F-AS1; C152). The requests the siblings and the stack's plan put to this project, recorded here as well as where they were asked, so that none is lost at the receiver. The stack's plan names its items for this project A-RS1 to A-RS7, the ids of this document's assumptions (17.2); here they are always "the stack's A-RS*n*":

| Request | From | What is asked | State |
|---|---|---|---|
| XR-U5 | scalajs-ui 2.0 (its 9.2), now Scala EE UI's browser module | A client for the browser side: Scala.js in a browser and on Node.js, every call asynchronous, `fetch` with cancellation, JSON through the mapper, filters, failures with their documents, calls by link, beans with CDI, nothing in a page that makes no call | **Answered** point by point in 12.9 and built: CL1, CL2, RS5 (E-RS9, E-RS15); calls by link since 1.1 (C148) |
| XR-UI3 | Scala EE UI (its 21.4) | Client engines for Android, on the platform's HTTP stack, and for Scala Native | **Open, after 1.1**: each is an engine of its own behind the SPI of 11.4, no change of the client; neither platform has a row here (13) |
| UoW 5 | The ORM, its design of the unit of work (`docs/uow/design.md` 5), its answer to XR-RS6 | A stage after the response filters and before the body that may replace the response; a stage after the body, also for 204, `HEAD` and a failed write; the resource method in the request filter; the unmapped exception through the response filters | **Built in 1.1** **[V]** (12.7; C143, C144) |
| A-RS1 to A-RS7 | The stack's plan of 2026-12-08 (`ANJUNAR-STACK-PLAN.md` 3, from the audit's 6.7), approved by the owner | Request filters without the body; the unit of work's stages; the client's connect time-out, proxy, response limit, `close`, `target(Link)`, converters in proxies, streamed bodies; Java's containers and `java.time` as parameters; `@Context` on a provider's field a problem; the test kit with CDI; these documents | **Built in 1.1** **[V]** (E-RS18; C142 to C152); its A-RS2 is the row above |
| A-SE3 | The stack's plan, for the security member `scala-ee-security` (its own repository) | `SecurityContext`'s `userPrincipal` and `isUserInRole` answered from that member, so that the stack's `@AccessPolicy` filters can ask | **Met without a change here** (the member's `0d5ba65`, 2026-12-08, local): its `CallerPrincipal` implements Servlet's `UserPrincipal` and this API's `core.UserPrincipal`, so `RestServlet`'s security context passes it through unchanged, `isUserInRole` answers the caller's groups, and the scheme is `SCALA_EE_SECURITY`. What this layer keeps for it: the pass-through of a principal that implements both traits (9.5, 12.6; `RestServlet`'s security context), which a change must not break |
| F-ORS-1 | The ORM's module `scala-ee-orm-rs` (its `docs/orm-rs/report.md`), 2026-12-08 | A request's properties synchronized with the servlet request's attributes behind the REST servlet, as the specification says for a Servlet container, so that the ORM's servlet filter and its REST provider share one unit of work | **Built in 1.1** **[V]** (9.5, 12.7; C153) |

---

## 18. Roadmap and acceptance criteria

All of this section is **[P]**.

### 18.1 Survey and proof of concept RS0

**Goal.** To replace knowledge by readings and assumptions by measurements before the product is designed in detail, as CDI's AP0, the mapper's J0 and Servlet's S0 did. RS0's code is throwaway; its results revise this document.

**Step 1, the survey** (`docs/MATERIAL.md`): the Jakarta REST 4.0 specification read by chapter, with every statement drafts 0.1 to 0.3 marked (k) confirmed or corrected (A-RS10), and a list of its requirements with "kept", "changed" or "dropped" for each; RESTEasy's dispatcher, registry, injectors, provider factory and CDI module read in full, beyond the classes of E-RS2; the list of the application's resource classes sorted by what each needs (E-RS1's last section). For the client: the specification's chapter on it; the Fetch standard for the rules of 11.5; MicroProfile Rest Client, for its names and for what it adds to proxies (Q-RS12); the frontend's calls sorted by what each needs of the client (E-RS3).

**Step 2, the experiments.**

1. **One program, four targets.** A resource model built from the registry, matching, converted parameters, a filter, an exception mapper, a JSON entity in and out, on the seam's in-memory implementation: one log on HotSpot, in a native image without metadata, on Node.js linked to JavaScript and to WebAssembly (A-RS1, A-RS5).
2. **The annotation model.** `@GET` through `@HttpMethod`, a name binding, an application's meta-annotated policy annotation, a view object as an annotation's argument, inherited annotations of a trait's method, a bean parameter class under `reflectionScope := Annotated` (A-RS2, A-RS3).
3. **CDI.** Resource classes as beans by a stereotype, an interceptor on a resource method through an invoker, a dependent instance per request, the context types as request-scoped beans in a singleton provider, a wrong path parameter that fails `cdiValidate` (A-RS8).
4. **Stages that wait.** A waiting converter, a `Future` result and a waiting writer interceptor; two requests interleaved on Node.js, each with its own request-scoped bean; the chain rule of 8.2; the synchronous path measured with and without the mechanism (A-RS4, B-RS4).
5. **Matching.** The specification's examples and a corpus of templates and requests, sent to RESTEasy as well (`spikes/resteasy-compare`, JVM only, from the local cache and offline, C28); 5 against 500 resource methods (R-RS1, B-RS3).
6. **The floor.** The same application behind a servlet on Servlet's container as S2 left it, and on Undertow with RESTEasy: throughput and latency; what the adapter missed (A-RS9, B-RS1, B-RS2). Among its requests, dot segments, `%2F` and lowercase escapes, since a container may normalize or refuse them before a dispatcher sees them, and experiment 5's mock dispatcher has none in front (C36). This is Servlet's REST spike (XR-RS1).
7. **The mapper's glue.** `@UseView`, a prepared change bound from a path id and the body with a loader, problems as a response, against the mapper as built (Q-RS3).
8. **The client.** The fluent API and one `@RestClient` trait against a small server: through `fetch` on Node.js and in a headless browser, through the JDK's client on HotSpot and in a native image. In it: a result read through the mapper with `permitAll` and one merged into an existing object; a status that becomes an exception whose entity is read; a cancelled call; a request filter that sets `Cookie`, on Node.js and in the browser; a request filter that waits for a token, between two that do not, which is the chain rule of 8.2 on the client; a redirect to another origin with an `Authorization` header; the bundle of the browser program, measured (A-RS4, A-RS11 to A-RS14, B-RS8, B-RS9).

**Two parts.** The client is built first **[D]** (Q-RS4), so RS0 has two parts. The first is the survey's chapters on the client and experiments 1, 2 and 8, and CL1 follows it. The second is the rest of the survey and experiments 3 to 7, and it precedes RS1. Each part ends with its own report, and the criteria below apply to each part for what it holds.

**Both parts are done** **[V]**: the first on 2026-12-07 (`docs/rs0/report.md`, E-RS6), the second the same day (`docs/rs0/report-part-two.md`, E-RS8), on the floor at Servlet's S5, with experiment 6 run again on S6. Every exit criterion is met but for A-RS14, which stays open because its ceiling belongs to Scala EE UI now (17.2). No kill criterion was reached: Reflection gave the model everything on every target; CDI invokes a resource method on a dependent instance with interception on all four (C52, C53); the waiting mechanism did cost JavaScript more than a tenth at first, and two changes, each explained, removed it (C37, C38, C43); the prototype is at parity with RESTEasy on the JVM (B-RS1).

**Exit criteria.** The logs of experiment 1 are identical on all four targets, or the differences are understood and listed. The log of experiment 8 is the same on its four hosts but for the rules of 11.5, each of which shows as the line that table predicts. Every request of experiment 5's corpus is answered by the method RESTEasy chooses, or the difference is recorded with its reason. Each assumption of 17.2 that names RS0 is marked verified or refuted, with its evidence. The budgets of 15.2 have figures. XR-RS1 is written as a request with what experiment 6 found, or withdrawn.

**Kill criteria**, each of which sends the design back: Reflection cannot give the model a parameter's annotations or a method's generic types on some target; CDI cannot invoke a resource method on a dependent instance with interception, and neither fallback of R-RS10 works; the waiting mechanism costs the synchronous path more than a tenth of its throughput with no explanation an optimisation removes; the prototype is more than twice as slow as RESTEasy on the JVM for the reference request. For the client there is no criterion that ends it: the owner's word is that scalajs-ui 2.0 uses it and that suitability is not examined (E-RS3, part 1; scalajs-ui E-U3). If Reflection cannot write a proxy shape for an annotated trait on some target, or the handler cannot see a method's result type, that is a request to Reflection (RR-RS), and the fluent API goes ahead; a bundle above scalajs-ui's ceiling is work in this project (A-RS14).

### 18.2 Phases

| Phase | Content | Needs | Acceptance |
|---|---|---|---|
| RS0 | **Done** (E-RS6, E-RS8). The survey and the proof of concept, in two parts: the client's before CL1, the server's before RS1 (18.1) | Reflection 1.0, CDI and the mapper as published locally; for the second part Servlet's container, at S5 (experiment 6) | 18.1; `docs/MATERIAL.md`, `docs/rs0/report.md` for the first part and `docs/rs0/report-part-two.md` for the second |
| CL1 | **Built** (`60fc8d1`, E-RS9), its CDI module in RS5 (E-RS15). **The client: calls.** Of `scala-ee-jax-rs-api` the types both sides share and the package `client`; `scala-ee-jax-rs-common`; `scala-ee-jax-rs-client` with the fluent API, the engines for `fetch` and for the JDK's client, filters and interceptors with their waiting counterparts, cancellation, timeouts, the built-in entities; `scala-ee-jax-rs-json`; of `scala-ee-jax-rs-json-mapper` what both sides share and the client's half; of `scala-ee-jax-rs-client-cdi` the `Client` bean, providers as beans and the contexts of a call | RS0's first part; the first item of XR-RS1; CDI and the mapper as published locally. Its questions are answered (Q-RS3, Q-RS5, Q-RS6, Q-RS12, Q-RS17) | Conformance programs for the client against a scripted engine, identical on HotSpot, in a native image and on Node.js on both backends; the same against a real server through each engine, in a headless browser too; every point of scalajs-ui's list but interfaces (12.9); B-RS8 |
| CL2 | **Built in part** (`60fc8d1`, E-RS9): the proxies, as far as Scala EE UI needs them (E-RS4, section 5); `@UseView` on a trait's method, the traits as beans and the comparison with the server's model in RS5 (E-RS15); cookies and matrix parameters, the problems of `@BeanParam`, `@Context` and `@Suspended`, and the comparison with RESTEasy's proxies in RS6, 22 of 28 calls alike and 6 kept by four reasons (E-RS16); the rest when its REST phase UI5 asks for it. **The client: interfaces.** `@RestClient` and proxies with their plans and checks; `@UseView` on a trait's method; the traits as beans; the browser's own types as entities, and upload progress **[E]**; the comparison with RESTEasy's proxies; the guide for a frontend | CL1; Q-RS13, Q-RS15, Q-RS18 | Every problem of 11.3 as a negative test; one service of the frontend (`HttpGalleryService`) and one client of the JVM (`OllamaChatApi`) rewritten as tests; a wrong trait failing the container's start, and `cdiValidate` where it can run; the requests of a proxy equal to those of RESTEasy's on the wire; B-RS9 |
| RS1 | **Built** (E-RS10): `serverCheck` passes on four hosts with experiment 5's corpus, 9.4's problems are negative tests but the two of RS2 and RS3, B-RS3 is met and B-RS5 measured. Of `scala-ee-jax-rs-api` the server's types, and whatever CL1 has not built of the API and the common module; the runtime's model, its validation and report, matching, converted parameters, bean parameters, context parameters, the call, results; the seam and its in-memory implementation | RS0's second part, done; Q-RS7 to Q-RS9, Q-RS13 to Q-RS15, decided. What RS0 settles for it: matching after 6 with D1 to D9, the ambiguity rule and the report of shadowed templates, experiment 5's corpus as its conformance program; the plan's arrays per form and the stages in one method (C37, C38); the converters' order (C19) and `+` as a space (C59); the model's problems in a form CDI's module adds as definition errors (C54) | Conformance programs for resources and matching, identical on all targets; every deployment problem of 9.4 as a negative test; B-RS3, B-RS5 |
| RS2 | **Built** (E-RS11): `serverCheck` passes on four hosts with seven more scenarios, `clientCheck` on five on the shared selection, and the comparison with RESTEasy leaves twelve kept differences and none unexplained. Providers: entity readers and writers with the built-in ones, interceptors, filters with name binding and dynamic features, exception mappers, content negotiation, preconditions, `Response`, `UriBuilder`, `Feature` | RS1 | Conformance programs for providers, filters and negotiation; the comparison corpus against RESTEasy |
| RS3 | **Built** (E-RS12): `serverCheck` passes on four hosts with seven more scenarios, two requests interleave in all 252 orders of their stages that wait, `clientCheck` passes on five, and B-RS4 is met on the real runtime. Asynchronous processing: `Future` results, `AsyncResponse`, the counterparts that wait, parameter binders, streams in and out; Node.js on both backends | RS2 | Interleaving tests on the in-memory seam; the same programs on JavaScript and WebAssembly; B-RS4 |
| RS4 | **Built** (E-RS13): programs through the servlet pass on Servlet's JVM and Node.js engines, the CDI program on four hosts with a native image without metadata, `cdiValidate` fails on a wrong resource method, B-RS1 and B-RS2 are met and B-RS7 is missed. `scala-ee-jax-rs-servlet` with `SeBootstrap`; `scala-ee-jax-rs-cdi`; the test kit, with the client's in-memory engine | RS3; Servlet S4 for the adapter and S5 for the CDI module; CDI 1.0 | The conformance programs through the servlet on both engines; a native image with CDI and no metadata; a wrong resource method failing `cdiValidate`; B-RS1, B-RS2, B-RS7 |
| RS5 | **Built** (E-RS15): `mapperCheck` passes on four hosts with the application's blog feature, problems in the mapper's form and a document of 10 MB; `cdiCheck` with the client's CDI module; the experimental additions as prototypes. The server's half of `scala-ee-jax-rs-json-mapper`, and whatever CL1 has not built of the JSON modules; `scala-ee-jax-rs-validation`; the model's public API settled; the two experimental additions as prototypes, and the comparison of client traits with the server's model (11.3) | RS4 | The application's `BlogPostController` as a test, with a loader over a map; problems in the mapper's form; the body of a 10 MB document within the floor's budget |
| RS6 | **Built** (E-RS16): RESTEasy answers the server's twelve remaining scenarios alike but for 46 of 114 requests, by 14 reasons, and the client's proxies send the same but for 6 of 28 calls, by four, none unexplained, all in `docs/differences-from-resteasy.md` (DR-1 to DR-38); `rs6-hardening` passes on four hosts with templates and media types at the edge of their grammars and 4000 seeded malformed requests, through the servlet too; every budget is measured again, B-RS7 profiled, and the reached figures of B-RS5, B-RS6's fixed share, B-RS7 and B-RS9 are with the owner (15.2); `docs/guide.md`. The comparison with RESTEasy and `docs/differences-from-resteasy.md`; hardening: malformed templates, headers and media types; benchmarks; the guide | RS5 | Every budget of 15.2; every difference recorded and either accepted or fixed |
| RS7 | **Built** (E-RS17): the application's blog REST module, eleven of its fourteen files, moved onto the server as a copy with a patch (`pilot/`), on stand-ins, the same log on four hosts (`pilotCheck`); A-RS6 and A-RS7 verified; the invoker and typed links API (Q-RS16); the path canonicalized as Servlet 6.1 does (DR-39); the API of both sides frozen under `apiCheck`; the build's parts for the publication. Was: a pilot, one feature's REST module of the application on a branch, at the owner's word; the experimental additions decided; the freeze of the server's API, `apiCheck` | RS6; the application | A-RS6, A-RS7; every **[E]** decided |
| 1.1, the stack's package | **Built on `master`** (E-RS18), 1.1.0-SNAPSHOT, beside `1.0.x`, which holds 1.0: A-RS1 to A-RS7 of the stack's plan of 2026-12-08, the requests of 17.4 that came with it. Request filters without the body and `@ReadsEntity`; `RequestCompletion` and `resourceInfo` for the ORM's unit of work, the unmapped exception through the response filters; Java's containers and `java.time` as parameters, the module `scala-ee-jax-rs-time`; `@Context` on a provider's member a problem; the client's connect time-out, proxy, response limit, `close`, links, converters in proxies, streamed bodies; the test kit with CDI's contexts; these documents | 1.0 frozen; the ORM's design of its unit of work (UoW 5) | `serverCheck`, `cdiCheck`, `testkitCheck`, `mapperCheck`, `pilotCheck` on four hosts, `servletCheck` on four, `clientCheck` on five, `cdiValidateCheck`; `apiCheck` against 1.0.0 without a break of 1.0's API; the new scenarios `filters-body`, `completion`, `parameters-java`, `cdi-test-kit` and seven of the client's |
| 1.1, one API | **Being built on `master`** (E-RS19): the stack plan's A-RS8 to A-RS12, the owner's decision of 2026-12-08 for one trait that the server's resource class implements and a client calls. Built: a class's `@Path` from its trait (A-RS8, C155), `@BeanParam` in a client's call (A-RS9, C156), deferred calls and their bean with CDI (A-RS10, C157; Scala EE UI's A-U6 builds on them). To come: a type for a change (A-RS11, designed, the mapper's answers taken), the conformance on five hosts and the documents (A-RS12) | 1.1's package | `serverCheck` and `cdiCheck` on four hosts, with `one-trait`, a request through a trait in `cdi-test-kit` and a contract's calls in `cdi-rest-client`; `cdiValidateCheck` with a contract's problem; `clientCheck` on five hosts with `proxy-beans` and `deferred-calls`; `apiCheck` against 1.0.0 |
| later | Sub-resource locators, server-sent events and multipart, on both sides, after 1.0 **[D]** (Q-RS9); a response read as a stream in a browser (11.5); a second floor on the HTTP core (Q-RS1); a `restValidate` for builds without CDI; client engines for Android and Scala Native, which Scala EE UI asks for (its XR-UI3; 12.9) | | |

The table lists the client's phases first because that is the order the owner decided **[D]** (Q-RS4). CL1 and CL2 need no servlet container and no ORM, and CDI only for the client's CDI module. RS1 to RS3 need no servlet container and no CDI, so they do not wait for Servlet's phases. The API and the common module are begun by CL1; RS1 adds what only the server needs.

Each side has its own pilot and its own freeze. The client's API is frozen after Scala EE UI's REST phase, UI5, has used it (R-RS13), the server's after a feature of the application has moved onto it (RS7); `apiCheck` guards each from then on (R-RS12). The in-memory engine that lets client and server meet without a socket belongs to the test kit and so to RS4; until then the client's tests use a scripted engine, which answers from a list, and a real server.

The order between this project's phases and the siblings' is the owner's. On 2026-12-07 he set it: the proxy client as far as Scala EE UI needs it, then everything but the ORM, which for this project is RS0's second part, its report, this draft and RS1 (E-RS4, section 5).

### 18.3 Tests and conformance

* **Conformance programs** are `main` programs on the seam's in-memory implementation whose logs are compared with golden files on HotSpot, in a native image and on Node.js, as in the siblings (4.4). They are organised by chapter of the specification, each case naming the requirement it shows.
* **The comparison with RESTEasy** (`spikes/resteasy-compare`, JVM only, never published, from the local cache and offline, C28): the same resource classes with Jakarta's annotations on RESTEasy and Undertow, the same requests, the responses compared. Experiment 5's corpus is its first set (6). `docs/differences-from-resteasy.md` records every difference with its reason, as CDI's `differences-from-weld.md` does. Known already: required parameters (ADR-RS11); `None` as a result (Q-RS15); injection by the constructor only, none into fields (10.4, C25); ambiguity as a deployment problem, refined into an error and a warning (6, C32); no wider matching; the points where RESTEasy's matching leaves the text, its greedy default group among them, its skipped normalization by RFC 3986 and its order in 3.8, each measured (C29, C31: R1, R2, R4, R5, D9); an unmapped exception without an entity (7.6), where RESTEasy 7.0.5 still writes its message (R7) and 7.0.6 no longer does. RS2's corpus (`spikes/resteasy-compare`, `rc.rs2`, `server-compare.mjs`) sends 78 requests of providers, filters, mappers, variants, preconditions and the response builder to both: 66 alike, and twelve differences kept, each listed with its reason in the script, which fails on any other: 3.8 with the writers (406, not 500); the declared type written, a `GenericEntity`'s too; a body that does not read is 400; an unmapped exception and a mapper that throws; `de-CH` against `de`; four preconditions by RFC 9110 **[V]** (C92; `docs/rs2/report.md` 4). RS6's corpus (`rc.rs6`, the same script) sends the twelve scenarios of `server-tests` the first two had not, 114 requests: 68 alike and 46 kept by 14 reasons, none unexplained, none a bug **[V]** (C129; `docs/rs6/report.md` 2.1).
* **The client's conformance programs** are of the same kind: `main` programs against a scripted engine, with golden logs on every target. A second set runs against a real server through each engine: `fetch` on Node.js and in a headless browser, the JDK's client on HotSpot and in a native image. The browser run is new in the family's builds; scalajs-ui has one with Playwright **(doc)** (its `AGENTS.md`), and this project's is modelled on it and uses that installation **[V]** (A-RS11; `sbt clientCheck`, E-RS9).
* **The comparison with RESTEasy's client** (JVM only, in the same spike): the same traits as RESTEasy's proxies and as this client's, against one server that records what arrives; method, path, query, headers and body are compared. Run in RS6: 28 calls, 22 alike, 6 kept by four reasons (DR-32 to DR-35), none unexplained; writing it found that a trait's cookies and matrix parameters were sent as the entity (F-RS6-7) **[V]** (C129; `docs/rs6/report.md` 2.2).
* **Hardening** (`rs6-hardening` in `server-tests`): templates and media types at the edge of their grammars, and 4000 requests from a fixed seed with hostile paths, queries, methods, headers and bodies; no answer may be 5xx, reported as an error, carry a body where none belongs, lack `Allow` with 405 or a `Content-Type` that parses. The same digest on four hosts; through the servlet the container refuses 922 of them with 400, its request-target rules (DR-31) **[V]** (C126; `docs/rs6/report.md` 3).
* **The pilot** (`pilot/`, `pilotCheck`, RS7): the application's blog REST module at `52314401`, eleven of its fourteen files, moved onto the server as a copy that Git does not keep, with a patch that Git does (`pilot/blog-rest.patch`, made again by `pilot/copy.sh`), on stand-ins for the platform and the domain; twelve scenarios, 101 requests through Servlet's test kit, the server deployed by CDI, the same log on HotSpot, in a native image and on Node.js with both backends **[V]** (C136; `docs/rs7/report.md` 2).
* **The API check** (`apiCheck`, RS7): MiMa and TASTy-MiMa, a self-test on a fixture, every published module against itself and, once 1.0 is published, against the release `SCALA_EE_API_BASELINE` names **[V]** (C134; `docs/rs7/report.md` 5).
* **The servlet's conformance** (`servletCheck`): the adapter behind `SeBootstrap` probed over sockets on the JVM's engine (HotSpot, a native image) and Node's (JavaScript, WebAssembly with `DirectStyle`); and `server-tests` replayed through the REST servlet on Servlet's test kit on four hosts, whose differences from the floor are the container's by design and listed in `servlet-tests/golden/replay.log` **[V]** (E-RS15, `docs/rs5/report.md` 7).
* **Negative tests**: every problem of 9.4 and of 11.3, each with its message.
* **Interleaving tests** on the in-memory seam's scheduler: two requests whose stages alternate in every order, for stages that wait and, with CDI, for contexts. RS3's `interleaving` scenario opens the gates of two requests through a request filter, a converter, a `Future` result, a response filter and a writer interceptor that wait in all 252 orders: the same responses in every order, each request answered right after its last gate, no member of one seeing the other **[V]** (C101; E-RS12). The contexts follow with CDI: `cdi-every-order` runs the same five stages with every member a bean that injects a request-scoped bean, in all 252 orders on Servlet's test kit, and no member sees another request's bean **[V]** (E-RS15, `docs/rs5/report.md` 7). For the client: two calls of two request contexts whose answers arrive in the other order (11.7).
* **A scan of the class files** of shared code finds no thread, no reflection, no `java.time`, no `jakarta.` and no `javax.` (4.2); of the client's Scala.js part, no DOM library.
* **`apiCheck`** guards the public API of each side from its freeze on (18.2).

---

## Appendix A — Evidence

| Id | Kind | What | Where |
|---|---|---|---|
| E-RS1 | count | The application's use of JAX-RS and RESTEasy at `38b80ce8`: imports, annotations, resource methods with their parameters and results, media types, providers; findings F1 to F12; the script | `docs/evidence/E-RS1-usage-counts.txt`, `docs/evidence/E-RS1-jaxrs-survey.mjs` |
| E-RS2 | reading | RESTEasy 7.0.5.Final and the Jakarta REST API 4.0.0 in source (K1 to K24), public pages on Jakarta REST 5.0 and RESTEasy's releases (K25 to K27), the application's REST glue; for the client Jakarta's client API, RESTEasy's client and Reflection's proxies (K28 to K31) | `docs/evidence/E-RS2-readings.md` |
| E-RS3 | requirement, count | The owner's word on the client, as he wrote it; the client side of the application at `38b80ce8`: RESTEasy's proxies on the JVM, `HttpJson` and the hand-written services in the browser, with the patterns counted; findings F13 to F20 | `docs/evidence/E-RS3-client-survey.txt` |
| E-RS4 | decision | The owner's decisions on the questions of 17.3, in his words, with what this project reads into them: the implementation begins with the client (Q-RS4, 2026-12-06); his yes to the recommendations on Q-RS1 to Q-RS3, Q-RS5, Q-RS6, Q-RS12 and Q-RS17 (2026-12-07); his yes to the server's six, Q-RS7 to Q-RS9 and Q-RS13 to Q-RS15 (2026-12-07); his words on the order of the work after the client's first part (2026-12-07) | `docs/evidence/E-RS4-owner-decisions.md` |
| E-RS5 | reading | The survey of RS0. The client's part: Jakarta REST 4.0 (the specification and the API in source), the Fetch standard, MicroProfile Rest Client 4.0; statements M1 to M13, rules W1 to W11, MP1 to MP22, the frontend's calls U1 to U15, corrections C1 to C13. The server's part: the specification's chapters on the server but chapter 9; statements M14 to M28, requirements S24 to S81, RESTEasy's readings R1 to R11, the application's needs A1 to A15, corrections C14 to C30 | `docs/MATERIAL.md` |
| E-RS6 | experiment | RS0, the client's part: experiments 1, 2 and 8 with their logs on every host, the findings F-RS0-1 to F-RS0-11, B-RS8, B-RS9 | `docs/rs0/report.md`, `docs/rs0/evidence/`, `rs0/` |
| E-RS7 | count | The application's resource classes at `7ea314cd`, sorted by what each needs of the server: 117 classes, 486 methods (2.2; MATERIAL.md 13) | `docs/evidence/E-RS7-resource-needs.txt`, `docs/evidence/E-RS7-resource-needs.mjs` |
| E-RS8 | experiment | RS0, the server's part: experiments 5, 4, 7, 3 and 6 with their reports, logs and golden files, budgets B-RS1 to B-RS7, changes C31 to C70; experiment 6 on Servlet at S5 and again at S6 | `docs/rs0/report-part-two.md`, `docs/rs0/exp3.md` to `exp7.md`, `docs/rs0/evidence/`, `rs0/` |
| E-RS9 | build | CL1 and CL2 as built and published to the local repository: the modules `api`, `common`, `client`, `json`, `json-mapper`; `client-tests` with 19 scenarios, whose logs equal the golden files on HotSpot, in a native image, on Node.js with both backends and in headless Chromium (`sbt clientCheck`) | commit `60fc8d1`, `README.md`, `client-tests/golden/` |
| E-RS11 | build, comparison | RS2 as built: the providers in the API, the common module and the runtime; `server-tests` with 57 scenarios, seven of them RS2's, equal to the golden files on four hosts; `clientCheck` on five; the corpus against RESTEasy 7.0.5 with its twelve kept differences; the client's bundle; findings F-RS2-1 to F-RS2-10, changes C81 to C93 | `docs/rs2/report.md`, `docs/rs2/evidence/`, `spikes/resteasy-compare/` |
| E-RS13 | build, measurement | RS4 as built: `scala-ee-jax-rs-servlet` with `SeBootstrap`, `scala-ee-jax-rs-cdi`, `scala-ee-jax-rs-testkit`; `servletCheck` on Servlet's JVM and Node.js engines, `cdiCheck` and `testkitCheck` on four hosts with a native image without metadata, `cdiValidateCheck`; B-RS1, B-RS2 and B-RS7 on the product; findings F-RS4-1 to F-RS4-12, changes C102 to C108 | `docs/rs4/report.md`, `docs/rs4/evidence/`, `servlet-tests/`, `cdi-tests/`, `cdi-broken/`, `testkit-tests/`, `bench/` |
| E-RS14 | build | XR-RS1's points 7 to 10 as Servlet built them (`b70196c`), used here: the CDI module's `DeploymentCustomizer`, the request's scheduler, the principal and roles, `ConnectionCallback`, the late failure; `HEAD`'s length (F-RS4-8); `servletCheck` on two engines, `cdiCheck` on four hosts with the scenarios `cdi-client-gone` and `cdi-auto-start`; changes C109 to C114 | `docs/xr-rs1/report.md`, `servlet-tests/golden/`, `cdi-tests/golden/` |
| E-RS15 | build | RS5 as built, and RS4's leftovers after it (`servletCheck` on four hosts, the replay through the servlet, `cdi-every-order`): `ProblemDetails` and the problem types in `-json`; the server's half of `-json-mapper` (loaders, `ChangeCheck`, `CallPreparation`, prepared changes, views per parameter, problems); `-validation` on the API's SPI `ParameterValidator` of stage 6; a reader's exception to the mappers; `ResourceInvoker` and typed links, experimental; `@UseView` on a trait's method, `MappedProblems`, `ClientContracts`; `-client-cdi`. `mapperCheck` with ten scenarios and `cdiCheck` with `cdi-rest-client` equal to their golden files on HotSpot, in a native image without metadata and on Node.js with both backends; findings F-RS5-1 to F-RS5-10, changes C115 to C122 | `docs/rs5/report.md`, `mapper-tests/`, `cdi-tests/` |
| E-RS16 | comparison, build, measurement | RS6: RESTEasy 7.0.5 against the server's twelve remaining scenarios (114 requests, 68 alike, 46 kept by 14 reasons) and against the client's proxies (28 calls, 22 alike, 6 kept by four), none unexplained; `rs6-hardening` with 4000 seeded malformed requests, the same digest on four hosts and 922 refused by Servlet's container through the servlet; every budget of 15.2 in one announced run on the performance cores, B-RS7 profiled with V8's sampling profiler; cookies and matrix parameters on traits; an application's principal through the adapter; CDI's `Contexts.capturing` in `cdi-tests`; findings F-RS6-1 to F-RS6-10, changes C123 to C130 | `docs/rs6/report.md`, `docs/rs6/evidence/`, `docs/differences-from-resteasy.md`, `spikes/resteasy-compare/`, `spikes/client-compare/`, `bench/` |
| E-RS17 | build, pilot | RS7: the application's blog REST module moved onto the server with a patch of 63 removed and 62 added lines (65 and 64 before the mapper's 1.0, C141), on stand-ins, twelve scenarios and 101 requests with the same log on four hosts; A-RS6 and A-RS7 verified; the invoker and typed links API; the path canonicalized as Servlet 6.1 does (DR-39); `apiCheck` (MiMa and TASTy-MiMa) on the eleven published modules; the publishing parts and the 22 rows published to the local repository; findings F-RS7-1 to F-RS7-7, changes C131 to C138 | `docs/rs7/report.md`, `pilot/`, `api-check/`, `docs/release.md`, `CHANGELOG.md` |
| E-RS19 | build | 1.1 on `master`: the one API, the stack plan's A-RS8 to A-RS12, as far as built; `server-tests` with `one-trait`, `cdi-tests` with a resource through its trait in `cdi-test-kit` and a contract's calls in `cdi-rest-client`, `cdi-broken` with a contract's problem, `client-tests` with `proxy-beans` and `deferred-calls`; the changes from C155 on | `docs/one-api/report.md`, `server-tests/`, `cdi-tests/`, `client-tests/` |
| E-RS18 | build | 1.1 on `master`: the stack's package A-RS1 to A-RS7 of 2026-12-08 as built, with the stages of the ORM's unit of work (UoW 5); `server-tests` with `filters-body`, `completion` and `parameters-java`, `client-tests` with seven scenarios more, `cdi-tests` with `cdi-test-kit`, each equal to its golden files on every host of its program; `apiCheck` against 1.0.0; decisions D-11-1 to D-11-10 under the owner's delegation, findings F-RS11-1 to F-RS11-11, changes C142 to C152 | `docs/stack-1.1/report.md`, `server-tests/`, `client-tests/`, `cdi-tests/`, `time/` |
| E-RS12 | build, measurement | RS3 as built: the counterparts that wait, `AsyncResponse`, binders and streams in the API, the common module and the runtime; the seam's `block`, `schedule`, `stream`, `open` and `abort`; `server-tests` with 64 scenarios, seven of them RS3's with the interleaving test, equal to the golden files on four hosts; `clientCheck` on five; B-RS4 on four targets; findings F-RS3-1 to F-RS3-8, changes C94 to C101 | `docs/rs3/report.md`, `docs/rs3/evidence/`, `server-tests/bench-rs4.ps1` |
| E-RS10 | build, measurement | RS1 as built: the server's types of the API, the module `server` (`scala-ee-jax-rs`); `server-tests` with 50 scenarios, 35 of them experiment 5's corpus, whose logs equal the golden files on HotSpot, in a native image and on Node.js with both backends (`sbt serverCheck`); the corpus equal to experiment 5's golden files; 9.4's problems as negative tests; B-RS3 and B-RS5; findings F-RS1-1 to F-RS1-9, changes C71 to C80 | `docs/rs1/report.md`, `docs/rs1/evidence/`, `server-tests/` |

Evidence of the siblings cited here by their own ids: Servlet's E-S1, E-S5, E-S6; CDI's E-C50; Validation's E-V2; scalajs-ui's E-U3.

## Appendix B — Sources

* **The request**: the owner's, of 2026-12-06, through the project's coordinator; his message of the same day on the members the browser side of scalajs-ui 2.0 uses (E-RS3, part 1); his message of the same day in this project's thread on where the implementation begins, his yes of 2026-12-07 to the recommendations and to the server's six, and his words of the same day on the order of the work (E-RS4).
* **RESTEasy** 7.0.5.Final: the source JARs of `resteasy-core`, `resteasy-core-spi`, `resteasy-cdi`, `resteasy-client`, `resteasy-client-api`, `resteasy-undertow`, `resteasy-undertow-cdi` (E-RS2, part 1), read further in RS0 where this document relies on them: the registry package, the URI info, the exception handling, the default content type, the CDI injector (E-RS5, R1 to R11). Its release notes: https://resteasy.dev/2026/11/09/releases/, https://resteasy.dev/2026/09/01/releases/.
* **Jakarta REST**: the source JAR of `jakarta.ws.rs:jakarta.ws.rs-api` 4.0.0 (E-RS2, part 2). The specification 4.0, https://jakarta.ee/specifications/restful-ws/4.0/, read in RS0 by chapter but chapter 9, on server-sent events (E-RS5). 5.0: https://jakarta.ee/specifications/restful-ws/5.0/, https://projects.eclipse.org/projects/ee4j.rest/releases/5.0.0/plan.
* **The client's models**: `jakarta/ws/rs/client` of the same API JAR and `resteasy-client`, `resteasy-client-api` in source (E-RS2, part 5). Read in RS0's first part (E-RS5): the Fetch standard, https://fetch.spec.whatwg.org/; MicroProfile Rest Client 4.0, https://github.com/eclipse/microprofile-rest-client.
* **The application**: `anjunar-stack` at `38b80ce8`; the files of E-RS2, part 4, and of E-RS3; `ARCHITEKTUR-JAVET-SSR.md` beside it; at `7ea314cd` for RS0's second part (E-RS7).
* **scalajs-ui**: `architecture/2.0/ARCHITECTURE.md` (draft 0.3 of 2026-12-06), `MATERIAL.md` and `evidence/E-U3-owner-decisions.md` beside it; `AGENTS.md`; `ui.core.remote` in source.
* **Scala EE UI**: `scala-ee-ui/docs/ARCHITECTURE.md`, draft 0.6 of 2026-12-07 ("UI"), for the client's first user since the owner's answer to its Q-UI1.
* **The siblings**, as they were on 2026-12-06: `scala-ee-servlet/docs/ARCHITECTURE.md` (draft 0.5 when read; 0.6 since, for its phase S2) and the sources of `scala-ee-http` and `scala-ee-servlet-api`; `scala-ee-cdi/docs/ARCHITECTURE.md` (draft 0.37) and the sources of `scala-ee-cdi-api` and `scala-ee-annotation`; `scala-ee-reflection/docs/guide/` (the user guide, the guide for framework authors, the API of 1.0); `scala-ee-json-mapper/docs/ARCHITECTURE.md` (draft 0.11 when read; 0.12 since, for its phase J5b) and `Problems.scala` of its mapper; `scala-ee-property/docs/policy/ARCHITECTURE.md` (draft 0.7); `scala-ee-validation/docs/ARCHITECTURE.md` (draft 0.15). For RS0's second part, as built and published to the local repository: Scala EE Servlet at `8e78ea4` (S5, its draft 0.10) and at `d6a8c25` (S6, its draft 0.11); CDI 1.0.0-SNAPSHOT (its phase C6); Reflection 1.0.0; Property 1.0.0-SNAPSHOT; the mapper and the JSON layer at `f1b425a`. RESTEasy 7.0.5.Final, Undertow and Jackson came from the local Coursier cache, offline (C28). For RS6: Scala EE Servlet at S7 (`637cd32`, its draft 0.13) and with its CDI integration on CDI's answers (`a7d354b`, draft 0.14), its parser review (`bc1c8b6`); CDI at `ff713f4` (its draft 0.40); RESTEasy's client 7.0.5.Final with Apache HttpClient 4.5.14 and Jackson 2.21.7, from the same cache.

## Appendix C — Change log

| Draft | Date | What changed and why |
|---|---|---|
| 0.1 | 2026-12-06 | The first architecture, at the owner's request; and, at his word of the same day, with a client for the JVM, Node.js and the browser (11), written against what scalajs-ui 2.0 asks of it (12.9). Nothing built. Eighteen questions for the owner, four of them shaping (17.3). One of the four he decided while the draft was written: the implementation begins with the client (Q-RS4, E-RS4); seventeen are open; fourteen assumptions (17.2); the surveys of the application (E-RS1, E-RS3) and the readings (E-RS2) |
| 0.2 | 2026-12-07 | The owner decided Q-RS1, Q-RS2 and Q-RS3 as recommended, and with them Q-RS5, Q-RS6, Q-RS12 and Q-RS17 (E-RS4, his "Passt alles so"). Status; the markers' table; 1 (the table of the four decisions, the next step); the places that named these questions as open (8.2, 9.5, 10.1, 11.2, 12.4); 16 (ADR-RS01, ADR-RS05, ADR-RS07, ADR-RS09 and ADR-RS12 accepted); 17.3 (the options kept as a record); 17.4 (XR-RS3); 18.2 (what each phase still needs). Ten questions are open. No change of the design |
| 0.3 | 2026-12-07 | RS0, the client's part (E-RS5, E-RS6): the survey's corrections C1 to C13 to the client's sections; 8.2's chain rule narrowed (a synchronous member after the last waiting one needs nothing); 11.4's order of writer interceptors (ascending); 11.5 replaced by the rules as measured on five hosts; 12.4's `@UseView` takes an object that holds the view (Reflection refuses a `val` as the argument of a `@reflect` annotation); annotation inheritance read from `annotations`, not `overridden`; an exception mapper's class from a `ClassTag`; assumptions A-RS1 to A-RS5, A-RS11 to A-RS13 verified (17.2); B-RS8 and B-RS9 measured; RR-RS1 and RR-RS2 proposed. The owner's priority of 2026-12-07: the proxy client for scala-ee-ui first |
| 0.18 | 2026-12-08 | The change C157 of `docs/one-api/report.md` 6: deferred calls, `target.calls[T]` and `calls(_.read(id))`, a `Future` on every platform for a trait written without one, and the bean `DeferredCalls[T]` of every contract with CDI, its problems deployment problems where an injection point asks for it (status, 11.3, 11.7, 18.2, App. A); DR-46 |
| 0.17 | 2026-12-08 | The changes C155 and C156 of `docs/one-api/report.md` 6: a client's call sends a bean parameter as its parts (7.2, 11.3); the one API begins, a class takes `@Path`, its media types and its name bindings from the trait it implements, two paths are a deployment problem, CDI's invokers by the model's reading (F-OA-1), the client's reading of a parent trait corrected (status, 5.3, 18.2, App. A) |
| 0.16 | 2026-12-08 | The change C154 of `docs/stack-1.1/report.md` 10: `master` on the JSON mapper's 1.1 (`jsonV` 1.1.0-SNAPSHOT, the mapper's `74dd034`), `MappedProblems` through its `Problems.fromJson` and `Problem.fromJson`; XR-RS3's open points met (status, "Builds on", 1, 12.4, 17.4) |
| 0.15 | 2026-12-08 | The change C153 of `docs/stack-1.1/report.md` 9, at the ORM's finding F-ORS-1: a request's properties are the servlet request's attributes behind the REST servlet, through `ExchangeKey.Attributes` in the floor's seam, and a property set to `null` is removed on every floor (status, 9.5, 12.2, 12.7, 17.4) |
| 0.14 | 2026-12-08 | 1.1 begun on `master` (E-RS18), the changes C142 to C152 of `docs/stack-1.1/report.md` 8: request filters without the body and `@ReadsEntity` (7.1, 7.4, 8.5); `RequestCompletion` and `resourceInfo` for the ORM's unit of work, the unmapped exception through the response filters (7.1, 7.6, 12.7); Java's containers and `java.time` as parameters, the module `scala-ee-jax-rs-time` (4.1, 7.2); `@Context` on a provider's member a problem (9.4, 10.4); the client's settings, `close`, links, converters in proxies and streams (11.2 to 11.4, 14); the test kit with CDI (12.3); the documents: 12.7 now that the ORM exists, 12.9's rows, 14's limits, XR-RS4's meaning, the requests received, 1.1 in the roadmap (status, "Builds on", 1, 17.1, 17.4, 18.2, App. A) |
| 0.13 | 2026-12-08 | After RS7, the changes C139 to C141 of `docs/rs7/report.md` 10: Servlet's parser fixes used, the wire case of its F-4 passes through the REST servlet on four hosts, parameters on the prefix dropped as the container drops them (5.5, 12.2); `UriInfo`'s absolute path and request URI kept below the base URI (14; F-RS7-8); XR-RS3's point from RS7 met in the mapper's 1.0, the pilot without the narrowing, A-RS6 without a change of a type (17.2, 17.4; F-RS7-1) |
| 0.12 | 2026-12-08 | RS7 as built (E-RS17), the changes C131 to C138 of `docs/rs7/report.md` 10: the request path canonicalized as Servlet 6.1 does, after Servlet's parser review (5.5, 14; DR-39); the owner's lines for 1.0 for B-RS5, B-RS6's fixed share, B-RS7 and B-RS9 (15.2); the invoker and typed links API, as Q-RS16 decided once the pilot carried them (10.7, 17.3); `apiCheck` and the API frozen (4.4, 18.2, 18.3); the build's parts for the publication (4.4); the pilot, A-RS6 and A-RS7 verified (17.2, 18.2, 18.3); a new point of XR-RS3 for the mapper, after 1.0 (17.4); RS7 built, 1.0 prepared (status, 1, 18.2, App. B, App. C) |
| 0.11 | 2026-12-08 | RS6 as built (E-RS16), the changes C123 to C130 of `docs/rs6/report.md` 9: a list of media types in one `@Produces` or `@Consumes` string split on both sides (5.1, 9.4, 11.3); a trait's cookies and matrix parameters built, `@BeanParam`, `@Context` and `@Suspended` problems, and the comparison with RESTEasy's proxies (11.3, 18.3); XR-RS1's points 1, 4, 5 and 6 as Servlet's S7 answered them, the principal passed through (9.5, 12.2, 14, 17.2, 17.4); the floor's leniency with request targets the container refuses, and the hardening (14, 18.3); CDI's XR-RS2 met with `Contexts.capturing`, the runtime in Compile by CDI's plugin (8.4, 12.3, 13, 17.4); RS6's figures for every budget, four of them with the owner (15.2); RS6 built, RS7 next, "Builds on" (status, 1, 18.2, App. A, App. B) |
| 0.10 | 2026-12-08 | RS5 as built (E-RS15), the changes C115 to C122 of `docs/rs5/report.md` 6: the modules `-validation` and `-client-cdi` as built, neither of the two JSON glues on the runtime (4.1); stage 6 as the SPI `ParameterValidator` (7.1); a reader's exception to the mappers, revising C84 (7.3); the experimental additions as built (10.7); the client's built state, the trait comparison without headers, `@UseView` on a trait and problems read back, the client's CDI module with Q-RS18 as recommended (11, 11.3, 11.6, 11.7); the mapper's glue as built, `ChangeCheck` for C47 and a parameter's own view for C50 (12.4); violations as a problem document (12.5); A-RS7 with RS5's prototype (17.2); RS5 built, RS6 next (status, 1, 18.2, App. A) |
| 0.9 | 2026-12-08 | Servlet's answer to XR-RS1's points 7 to 10 used, and `HEAD`'s length fixed (E-RS14), the changes C109 to C114 of `docs/xr-rs1/report.md`: status; 9.5 (the adapter's timers, failures, security context and the client gone; starting with one line); 8.5 (`HEAD`, C107 done); 12.2 rows and XR-RS1 answered; 12.3's server row; `ConnectionCallback` and `AsyncResponse.registerDisconnect` in the API; `SeBootstrap.Configuration.deployment`. F-RS4-6 kept as it is, at the owner's word (C114) |
| 0.8 | 2026-12-07 | RS4 as built (E-RS13), the changes C102 to C108 of `docs/rs4/report.md` 7: B-RS1 and B-RS2 met on the product, B-RS7 missed (1, 15.2); registration explicit, no `@HandlesTypes` initializer, the adapter's turns, timers and failures, starting with CDI by `RestCdi.install` (9.5); 12.2's rows as built, `Startup` and `DeploymentCustomizer` not built, and XR-RS1's points 7 to 10 (12.2, 17.4); problems as CDI deployment problems and the validation bootstrap's limit, the context types as built (12.3); `HEAD`'s `Content-Length` to fix (9.5); A-RS8 and A-RS9 again (17.2); RS4 built, RS5 next (1, 18.2, App. A) |
| 0.7 | 2026-12-07 | RS3 as built (E-RS12), the changes C94 to C101 of `docs/rs3/report.md` 7: binders as built and `Bound` by the binder's name (5.1, 7.2, 10.7); `AsyncResponse` as built (7.5, 8.3); the seam's `block` lets queued turns run, with `schedule`, `stream`, `open` and `abort` (8.1, 9.5); the stages that wait as built, the order of waiting parameters, what a request keeps while a stage waits in an object of its own (8.2); the response's buffer, the commit and a failure after it, the `InputStream` entity (8.5); `blocking`, the new problems and a resource method without a parameter list, the report's `waits:` lines (9.2, 9.4); B-RS4 met on the real runtime (1, 8.2, 15.2); RS3 built, the interleaving test, RS4 next (1, 18.2, 18.3) |
| 0.6 | 2026-12-07 | RS2 as built (E-RS11), the changes C81 to C93 of `docs/rs2/report.md` 8: the selection of readers and writers as built, in the common module for both sides (7.3, 4.1); the charset on any text-like response entity in stage 8, the writers adding none (7.3); 3.8 with the writers' types (7.5); a body that does not read is 400 (7.3); name binding, dynamic features, pre-matching filters and features as built (7.4); the mappers' order and a `null` mapper response (7.6); variants by RFC 4647 and preconditions by RFC 9110 (7.7); a relative `Location` and `UriBuilder`'s slash (7.5); a binding that binds nothing is a warning, an `AsyncWriterInterceptor` a problem until RS3 (9.4); the engine's bodies as bytes (11.4); the bundle (15.2, 17.2); RS2's corpus (18.3); RS2 built and RS3 next (1, 18.2) |
| 0.5 | 2026-12-07 | RS1 as built (E-RS10), the changes C71 to C80 of `docs/rs1/report.md` 8: matching leaves the response type open without `@Produces` and stage 8 applies 3.8 with the writers' types (6, 7.5); `RestExchange.execute` takes a function and the seam gains `report`, `rawPath` has no query (9.5); rule 3 of the converters needs the companion described (7.2); a method that is not public is seen only with `PrivateAccess`, RR-RS3 proposed (9.4, 17.4); `@Context` on a setter checked (9.4); the runtime's own answers carry a message (7.2); the server's conversion from a string in the runtime, the directory `server/` (4.1); step 1's shadowing reported (6); B-RS3 and B-RS5 with RS1's figures (15.2); RS1 built and RS2 next (1, 18.2) |
| 0.4 | 2026-12-07 | RS0, the server's part (E-RS5, part 2; E-RS7; E-RS8), CL1 and CL2 as built (E-RS9), and the owner's words of the same day (E-RS4, sections 3 and 5). The changes C14 to C70 of `docs/rs0/report-part-two.md` 8, each at its place: every former (k) replaced by a reading or corrected, none left (A-RS10); 6 rewritten after 3.7.3, with the readings D1 to D9, an ambiguity rule of error and warning, the report of shadowed templates, and RESTEasy's four points measured on 2103 requests; 7 with the automatic `OPTIONS` and `HEAD`, the converters' order, writer interceptors ascending and the response's media type by 3.8; 8.2 with the plan's arrays per form and the stages in one method, and 8.4 with callbacks on pending futures; 9.5 and 12.2 with the adapter as experiment 6 built it; 12.3 with the extension that adds the classes and reports definition errors; 12.4 with RFC 9457 problem details and two proposals for RS5; 15.2 with every budget measured and figures proposed; 17 with A-RS4, A-RS8, A-RS9 and A-RS10 verified, R-RS2 removed and R-RS10 not occurred, XR-RS1 revised, XR-RS2 and a point of XR-RS3 proposed. The six server questions decided (Q-RS7 to Q-RS9, Q-RS13 to Q-RS15), ADR-RS08 and ADR-RS11 accepted, four questions open. The client's first user is Scala EE UI's browser module, which is scalajs-ui 2.0 (12.9); its XR-UI3 asks for two engines more. RS1 is next |
