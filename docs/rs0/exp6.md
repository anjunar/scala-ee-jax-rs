# Scala EE JAX-RS — RS0, experiment 6: the floor

Experiment 6 of `docs/ARCHITECTURE.md` 18.1: the same application behind a servlet on Scala EE Servlet's container and,
as RESTEasy 7.0.5, behind a servlet on Undertow; what the adapter of 9.5 and 12.2 found and missed on the container
(A-RS9, C36), the budgets B-RS1, B-RS2 and B-RS7 (15.2), and what XR-RS1 asks of Servlet after it. It is the REST spike
that Servlet's S7 waits for (XR-RS1's third point, Servlet's R-S8 and A-S9). The code is throwaway, in `rs0/exp6`,
`rs0/exp6-resteasy` and `rs0/exp6-bench`, with one line changed in `rs0/server`; nothing is published.

Date 2026-12-07. Scala 3.9.0, sbt 2.1.2, Scala.js 1.23 (JavaScript), Node.js 26.4.0, Oracle GraalVM 25.0.4.1 (HotSpot
with its default JIT, the Graal compiler), Windows 11, Intel Core i7-14700KF with 28 logical processors. Scala EE
Servlet at `8e78ea4` (S5, its draft 0.10), published to `~/.ivy2/local` as 1.0.0-SNAPSHOT (`scala-ee-http`,
`scala-ee-servlet-api`, `scala-ee-servlet`, JVM and Scala.js) from a clean `git archive` export of that commit, while S6
was not committed yet. S6 (`d6a8c25`, its draft 0.11), committed and published the same day, changes `scala-ee-http`
only, and this experiment ran on it again (4.1). RESTEasy 7.0.5.Final with
`resteasy-jackson2-provider` on Undertow 2.3.26.Final (`undertow-servlet`, XNIO 3.8.16), resolved offline from the local
Coursier cache, which lacks two of its jars: Jackson core and databind run as 2.21.7 instead of 2.21.6, jboss-threads as
3.9.2 (the version Undertow 2.4 pairs with the same XNIO) instead of 3.7.0.Final (`build.sbt`, `exp6Resteasy`).

## 1. Result

| | Result |
|---|---|
| Probes | 9 scenarios, 39 requests as raw bytes over sockets, against the REST servlet on Servlet's container on HotSpot and on Node.js: `exp6Check` PASS, 10 golden files, one scenario of them per platform by design (3.4). RESTEasy on Undertow answers the same requests beside them (`resteasy.log`, not compared). **The entity's bytes are the same in all three**: the mapper and Jackson write the same 1055 bytes |
| A-RS9 | **Holds for the four rows of 12.2 that are the adapter's** (one servlet under a prefix from an initializer; the request as sent; the body with a limit; completion by a `Future` with later turns), on both platforms, with an adapter of 115 lines. Two gaps, both by Servlet's design: an encoded slash never reaches a servlet (C61), and the path below the servlet's prefix as sent is the adapter's to compute (C62). One gap of Servlet's Node.js engine: a client that half-closes gets no answer to a request that waits (C66). The rows of CDI are RS4's; not exercised |
| C36 | Dot segments reach the REST layer as sent on both containers, and both REST layers answer 404; escapes in lower case decode as in upper case; an escaped letter does not match a literal, in RESTEasy either. **An encoded slash is 400 from Servlet's core before any servlet**, where Undertow lets it through and RESTEasy binds `a/b` (3.6, C61) |
| B-RS1 | **Parity**: 0.985 to 1.020 of RESTEasy over five rounds with 64 connections, 1.000 on average; the judged round of the first run missed 1.0 by 1.5 %, the second run's met it. The p99 is a third of RESTEasy's (670 to 733 µs against 1878 to 2527 µs), the p50 twice its (about 220 µs against 100): both are the containers' (4) |
| B-RS2 | **Met**: 0.888 to 0.934 of the bare servlet on the same container, 0.920 on average; RESTEasy does 0.859 to 0.911 of Undertow's bare servlet (4) |
| B-RS7 | **Missed**: 0.505 to 0.566 on Node.js (0.539), 0.656 to 0.699 for the `String` form. A request costs 44 µs against the bare servlet's 24: the adapter 8 (its UTF-8 encoding 4.8), the mapper 6.3, the REST layer 5 (4) |
| On S6 | The same probe logs. The same verdicts, measured on the performance cores alone, where every ratio moves; S5 and S6 run in turn there are alike (4.1) |
| Beside them | A `+` in a query is a space to RESTEasy and a `+` to RS0 (C59); RESTEasy writes `text/plain;charset=UTF-8`, RS0 `text/plain` (C60); the container drops a `HEAD` response's body on both platforms, which C20's automatic `HEAD` can rely on (C65); an empty body is 400 in RS0 and 500 in RESTEasy, which passes `null` to the method |

Evidence: `docs/rs0/evidence/exp6/`: the summary of `exp6Check`, the three probe logs and RESTEasy's standard error;
both load runs; the profiles of the REST servlet and the bare one on Node.js; the timing of Node.js's encoders; the
half-close check on bare `node:http`; the checks of the other experiments after the server's change; the check and the
load runs on S6, with S5 against S6 (4.1). Golden logs: `rs0/exp6/golden/`.

## 2. What ran

**The adapter** (`rs0/exp6`, `RestServlet.scala`, JVM and Scala.js): RS4's servlet of 9.5 as it would be written on what
S5 offers.

* `RestServlet.service`: the path below the servlet's prefix as sent (`relative`, 3.7), the body as a whole up to a
  limit of 64 KiB (`body`, 413 beyond), the headers, then `RestApplication.handle` with the floor's `execute`; the
  response written once, with its `Content-Length`.
* `Turns`: the rendezvous of a request's turns. If the response is written when the servlet's turn ends, nothing more;
  otherwise the turn ends with `startAsync()`, and the continuation that `handle` hands to `execute` runs as a turn of
  the request's own (`AsyncContext.start`), which calls `complete()` after writing. On the JVM the future may complete on
  another thread before the servlet's turn has called `startAsync`: the continuation waits in `Turns` until it has.
* `RestInitializer`: a `ServletContainerInitializer` that registers the servlet under `/api/*` with asynchronous support,
  as RS4's `SeBootstrap` would (12.2's first row).

**The application** (`App.scala`): 15.2's request, `GET /posts/{id}` with a UUID, one global response filter
(`X-Content-Type-Options: nosniff`) and a `Post` of 1055 bytes as JSON (ASCII only, so that every writer writes the same
bytes); `/posts/{id}/raw`, the same document as a `String`; `POST /posts` (version + 1) and `DELETE /posts/{id}`; C36's
literal `/n/x` and variable `/p/{v}`; `/` and `/lang` with a header and a query parameter; `/async/{ms}`, a `Future`
completed by a timer of the platform.

**The servers** (`Main.scala`): `serve rest|bare|all` on Servlet's container on the platform's engine. `bare` is a bare
servlet under `/api/*` that writes, for every request, the bytes the REST layer writes for 15.2's request, with the same
headers; `all` has both, the bare one under `/bare/*`. **The same application for RESTEasy** (`rs0/exp6-resteasy`, Java):
the same classes and methods, `HttpServlet30Dispatcher` under `/api/*` as `resteasy-undertow` deploys it, Jackson as
the JSON provider, and the same bare servlet, on Undertow's servlet module with its defaults.

**The probe** (`rs0/exp6/probe.mjs`): starts a server, sends each request as raw bytes on a connection of its own with
`Connection: close`, and prints the status, the headers that tell the floors apart and the body (in full up to 160
bytes, else its length and FNV-1a hash). The client keeps its side of the connection open until the server closes it,
as browsers and curl do; `exp6-half-close` ends it right after the request.

| Scenario | What it sends |
|---|---|
| `exp6-entity` | 15.2's request, as an entity and as a `String`; the bare servlet; an unknown query parameter |
| `exp6-methods` | A path parameter that is no UUID, `DELETE`, `PUT`, `HEAD`, `Accept: text/html`, no resource |
| `exp6-bodies` | The document as `POST`, also chunked; `text/plain`; an empty body; 100 KiB of spaces |
| `exp6-async` | A result that waits 30 ms; one that is complete |
| `exp6-root-and-parameters` | `/api`, `/api/`; `Accept-Language` and a query with `%20`, `+` and `%2B` |
| `exp6-c36-dots` | `/n/./x`, `/n/../n/x`, `/./n/x`, a trailing slash |
| `exp6-c36-escapes` | `%78` for a literal `x`; `ä` escaped in lower and upper case; `%2F` and `%2f`; `%20`, `+`, `%7e`; `%zz` |
| `exp6-half-close` | The two results of `exp6-async`, the client ending its side after the request (per platform) |
| `exp6-prefix` | The prefix written with an escape (`/a%70i`), and in upper case |

**The load** (`rs0/exp6-bench`): Servlet's load generator (`Load.scala`, copied unchanged from its `http-bench` at
`8e78ea4`) and the servers as processes of their own, as Servlet's B-S1 runs them: JVMs with `-Xms1g -Xmx1g`, the load
from a JVM on the same machine, kept-alive connections, 8 s of warm-up and 12 s measured per row, rounds with 64, 64 and
4 connections; a fresh server for every row. The rows: RS0's servlet with the entity and with the `String`, its bare
servlet; RESTEasy with both forms, Undertow's bare servlet; the same three on Node.js.

**The server's change** (`rs0/server`, one line): a `String` result takes the matched method's first `@Produces`, as
Spec 3.8 says, instead of `text/plain` always. `/raw` answers `application/json`, as RESTEasy does. The other
experiments' checks pass unchanged after it (`exp1Check`, `exp3Check`, `exp4Check`, `exp5Check`, `exp7Check`,
`exp8Check`); the server's size in a Scala.js program grows by 0.03 KiB gzip (B-RS6's 35.42 KiB becomes 35.45).
`budgetCheck` was not run again: its logs hold no response of a `String`.

Re-run: in `rs0/`, `sbt exp6Check`, `sbt exp6Load` (about ten minutes, on a machine otherwise idle). Then the profiles
on Node.js, from a shell pinned to the performance cores (4), with `JAVA` naming the JVM that puts the load on:
`node exp6/profile.mjs target/out/sjs1/scala-3.9.0/rs0-exp6/rs0-exp6-opt/main.js target/rs0/exp6/exp6-bench.args rest
/api/posts/3f2b8c4e-1d6a-4e5b-9c7d-2a1b0c9d8e7f 64 10 <dir>`, and the same with `bare`; `exp6Load` writes the argument
file. The encoders: `node exp6/encode.mjs`. The half-close check: `node exp6/half-close.mjs`.

## 3. What the probes show

The logs of HotSpot and Node.js are the same but for `exp6-half-close`. Lines quoted from them are RS0's; RESTEasy's
where they differ.

### 3.1 The entity

```
GET /api/posts/3f2b8c4e-1d6a-4e5b-9c7d-2a1b0c9d8e7f: 200 content-type=application/json content-length=1055 x-content-type-options=nosniff
  body 1055 bytes fnv1a dc34eff4
```

The same line for `/raw`, for the bare servlet, for an unknown query parameter, and from RESTEasy for all four: the mapper
and Jackson write the same 1055 bytes, so B-RS1 compares the same work. `POST` of that document answers 1055 bytes with
the version raised, again the same in all three (`ceed798d`), and so does the same document sent chunked.

### 3.2 Methods, errors and `HEAD`

| Request | RS0 on Servlet | RESTEasy on Undertow |
|---|---|---|
| `GET /api/posts/not-a-uuid` | 404, a JSON body | 404, no body |
| `PUT` on `/posts/{id}` | 405, `Allow: DELETE, GET` | 405, `Allow: HEAD, DELETE, GET, OPTIONS` |
| `HEAD` on `/posts/{id}` | 405 | 200, `Content-Length: 1055` |
| `Accept: text/html` | 406 | 406 |
| `/api/no/such` | 404 | 404 |

The statuses agree but for `HEAD`: RS0's server has no automatic `HEAD` and `OPTIONS` yet (C20, Spec 3.3.5). What the
floor adds to C20: **both of Servlet's engines send no byte after the head of a `HEAD` response** and keep the
`Content-Length` of the body they drop (RS0's 405 says 44, the length of its error body), as Undertow does. RS0's server
answers its own errors with a small JSON body, RESTEasy with none.

### 3.3 Bodies

| Request | RS0 on Servlet | RESTEasy on Undertow |
|---|---|---|
| `POST` of the document, `Content-Length` and chunked | 200 | 200 |
| `Content-Type: text/plain` | 415 | 415 |
| An empty body | 400 `the entity is not JSON` | 500 |
| 100 KiB of spaces | 413 from the adapter's limit | 500 |

The adapter reads the body in one loop over the request's input stream on both platforms: on the JVM the read blocks the
connection's virtual thread, on which Servlet's JVM engine runs the request's turns; on Node.js the container has
buffered the body before the servlet runs (Servlet 7.3, contract B). Chunked bodies arrive whole on both. Past its limit
the adapter answers 413 and reads no further. RESTEasy has no limit by default; for an empty body or one of spaces
Jackson's provider gives `null`, the method fails on it, and RESTEasy answers 500 with the exception's message as the
body, labelled `application/json` (`Cannot read field "version" because "<parameter1>" is null`).

### 3.4 Results that wait, and a client that half-closes

`GET /api/async/30` and `/api/async/0` answer `waited 30` and `waited 0` on both platforms: the first through
`startAsync`, `AsyncContext.start` and `complete`, the second within the servlet's turn.

The first version of the probe ended its side of the connection after each request (`socket.end`). On Node.js the
request that waits then got no answer: the connection closed with 0 bytes. The JVM engine and Undertow answer it.
`exp6-half-close` keeps the case, per platform:

```
GET /api/async/30 (the client ends its side after the request): no response, 0 bytes, the connection closed by the server
```

The cause is `node:http`'s default, checked without Servlet (`rs0/exp6/half-close.mjs`, its output in
`evidence/exp6/half-close-node-http.txt`): a server whose
handler answers 30 ms later sends nothing to a client that half-closed, because `server.httpAllowHalfOpen` is `false`;
set to `true`, it answers 200. Browsers and curl do not half-close, so the case is rare; it is a difference between
Servlet's two engines (C66).

### 3.5 The root and the parameters

`/api` and `/api/` both reach `@Path("/")`: the adapter makes an empty path below the prefix `/`.

```
GET /api/lang?q=a%20b+c: 200 content-type=text/plain content-length=32 x-content-type-options=nosniff
  body language=de-CH, en;q=0.5 q=a b+c
```

RESTEasy answers `q=a b c`: it decodes a `+` in a query as a space, as the form encoding does, and RS0's `parseQuery`
does not (C59). `q=a%2Bb` is `a+b` to both. RS0's client is safe either way: `Uris.encode` escapes `+` as `%2B`. Every
`String` from RESTEasy is `text/plain;charset=UTF-8`, from RS0 `text/plain` (C60).

### 3.6 C36: dot segments and escapes

| Path below `/api` | RS0 on Servlet, both platforms | RESTEasy on Undertow |
|---|---|---|
| `/n/./x`, `/n/../n/x`, `/./n/x` | 404 from the REST layer | 404 |
| `/n/x/` | 200 `literal x` | 200 |
| `/n/%78` | 404 | 404 |
| `/p/%c3%a4`, `/p/%C3%A4` | 200 `v=[ä]` | 200 `v=[ä]` |
| `/p/a%2Fb`, `/p/a%2fb` | **400 from the container, before any servlet** | 200 `v=[a/b]` |
| `/p/a%20b`, `/p/a+b`, `/p/%7e` | `v=[a b]`, `v=[a+b]`, `v=[~]` | the same |
| `/p/%zz` | 400 from the container | 400 from the container |

**Dot segments.** Servlet's container maps the decoded and normalised path, `/api/n/x`, to the REST servlet, while
`requestURI` keeps the path as sent; the REST layer matches that (Spec 3.7.3, experiment 5) and answers 404, as RESTEasy
on Undertow does. A dot segment that leaves the root, or one written escaped, the core refuses with 400.

**Escapes.** Lower case decodes as upper case. An escaped unreserved letter does not match a literal of the template
(`%78` against `x`) in either: the template's text is compared with the path as sent. In a path a `+` is a `+`.

**The encoded slash.** Servlet's core refuses `%2F` and `%5C` in a path with 400 before any handler sees the request
(`RequestTarget` in `scala-ee-http`; Servlet's ARCHITECTURE.md 14, "Paths"). There is no option. A REST API whose path
parameter may hold a `/`, such as a key or a file name, cannot be served on this floor; on Undertow it can (C61).

### 3.7 The prefix as sent

```
GET /a%70i/n/x: 404 content-type=text/plain content-length=67
  body the request's path does not start with the servlet's prefix as sent
```

The container decodes `%70` and maps the request to the REST servlet under `/api/*`; the URI as sent does not start with
`/api`, so there is no path below the prefix as sent, and the adapter answers 404 itself. RESTEasy answers 404 as well.
Servlet gives the servlet path decoded only, so the adapter takes the path below the prefix from `requestURI`, the
context path and the mapping's pattern (`httpServletMapping.pattern`), which works for a mapping `prefix/*` (C62).
`/API/n/x` is 404 from both containers: mappings compare case.

## 4. B-RS1, B-RS2 and B-RS7

Two runs of `exp6Load`: the first with rounds of 64, 64 and 4 connections, the second with three rounds of 64
(`RS0_BENCH_ROUNDS=64,64,64`). Ratios of throughput; "bare" is the bare servlet on the same container.

| Round | B-RS1 | p99 RS0 / RESTEasy | B-RS2 | RESTEasy / Undertow's bare | Bare: ours / Undertow's | B-RS7 | B-RS7, `String` |
|---|---|---|---|---|---|---|---|
| Run 1, round 1 (judged) | 0.985 | 703 / 1878 µs | 0.888 | 0.862 | 0.956 | 0.546 | 0.656 |
| Run 1, round 2 | 1.004 | 691 / 2527 µs | 0.934 | 0.869 | 0.934 | 0.566 | 0.699 |
| Run 2, round 1 (judged) | 1.020 | 670 / 2040 µs | 0.926 | 0.859 | 0.946 | 0.538 | 0.664 |
| Run 2, round 2 | 1.006 | 697 / 2150 µs | 0.933 | 0.895 | 0.965 | 0.538 | 0.669 |
| Run 2, round 3 | 0.987 | 733 / 2220 µs | 0.917 | 0.911 | 0.981 | 0.505 | 0.661 |
| Run 1, round 3, 4 connections | 0.952 | 73 / 82 µs | 1.111 | 0.825 | 0.707 | 0.546 | 0.679 |

Rates of run 1's first round: RS0 267,031 requests a second, RESTEasy 271,165, the bare servlets 300,831 (Servlet) and
314,594 (Undertow); on Node.js RS0 22,719, its `String` form 27,268, the bare servlet 41,575.

**B-RS1.** Parity: the rounds spread by about 2 %, more than the judged round's miss. RS0's layer costs less on its
container (B-RS2, 0.920 on average) than RESTEasy's on Undertow (0.879), which makes up for a container that is 0.956 of
Undertow's. The latencies are the containers': the bare servlets show the same picture (Servlet's p50 about 205 µs and
p99 about 600 µs, Undertow's about 90 µs and 1800 µs). Servlet's JVM engine gives each connection a virtual thread;
Undertow answers from its IO threads and a pool of workers. With 4 connections, one round only, Servlet's bare servlet
was 0.707 of Undertow's and slower than the REST servlet on the same container; not examined.

**B-RS2** is met with a margin of 0.09 to 0.13.

**B-RS7.** Where the time goes: `rs0/exp6/profile.mjs` runs the server under V8's CPU profiler with the same load (64
connections, 3 s of warm-up, 10 s) and gives each sample to the innermost layer of ours on its stack. Under the profiler
the REST servlet did 21,143 requests a second and the bare one 39,507 (0.535); the server is busy throughout, so a
request costs 1/rate: 47.3 and 25.3 µs (`profile-rest.txt`, `profile-bare.txt`).

| Where, µs per request | REST servlet | Bare servlet |
|---|---|---|
| Below the servlet: Node.js writes the response to the socket (`writev`, `node:http`) | 14.4 | 13.5 |
| The container's request and response, called from the servlet | 5.6 | 4.9 |
| Outside the servlet: Node.js and V8 (the socket, `node:http`'s parser, garbage collection) | 4.6 | 4.1 |
| Outside the servlet: the container (parsing, dispatch, finishing the response) | 3.2 | 2.6 |
| **The adapter** | **8.0** | – |
| **The mapper writes the entity** | **6.3** | – |
| **The REST layer**: matching, binding, the filter chain, the response | **5.0** | – |
| The application, or the bare servlet's own code | 0.1 | 0.1 |

The floor costs both about the same (27.8 µs against 25.1; the REST servlet leaves more garbage). The REST side adds
19.4 µs:

* **The adapter, 8.0 µs.** 4.8 encode the response's `String` with `getBytes(UTF_8)`, which on Scala.js runs through the
  emulated charsets (`CharBuffer`, `HeapByteBuffer`, one `charAt` a character) and copies into an array of the exact
  length; Node.js's `TextEncoder` does the same 1 KiB in 0.4 µs, 0.5 with the copy into a new `Int8Array`
  (`rs0/exp6/encode.mjs`, `encode-node.txt`). 2.0 read the body a `GET` does not have: an 8 KiB buffer and a
  `ByteArrayOutputStream` a request. 0.8 compare each header's name with `equalsIgnoreCase`, which goes through
  `Character` a letter. 0.4 the rest.
* **The mapper, 6.3 µs**: it builds the `Json` tree of the post, then `JsonWriter` renders it into a `StringBuilder`
  (escaping strings a character at a time, 1.6 µs).
* **The REST layer, 5.0 µs**, without a hot spot: `RestApplication.process` 1.6, the template's regular expression
  (`UriTemplate`) 0.8, the UUID's conversion 0.6, the response 0.6, `handle` 0.5.

What RS1 and RS4 can take off: the adapter's 8 µs down to about 1 (C69, C70); the regular expression, by experiment 5's
tree. That puts the `String` form at about 0.8 and the entity form at about 0.65: against a bare servlet that writes bytes
rendered once, on a floor of 24 µs a request, the mapper's 6 to 7 µs alone take a fifth off the ratio. Hence C68.

Windows put the processes on the efficiency cores of the hybrid processor at times, which made both Node.js servers
three to four times slower; the profiles ran pinned to the performance cores (processor affinity 0 to 15 of the shell
that starts them). The load runs' rates on Node.js agree with the pinned ones, so they ran on the performance cores.

### 4.1 On S6

S6 (`d6a8c25`) changes `scala-ee-http` alone; `servlet-s6-jars.txt` lists the jars the runs below used. On this
experiment's path every part of a response body passes the exchange's `writeBody`, which first asks whether a body
transformation applies (`BodyTransform`, through which `EncodingHandler` compresses; none is set here). On the JVM a
connection writes through a buffer of its own, 16 KiB as `BufferedOutputStream`'s was, which it gives up with its input
buffer after a second idle, and a body read that times out is 408. Node.js's engine imports `node:https` besides
`node:http`. TLS and the new handlers are not used.

**The probes** give the same logs on S6 as on S5, byte for byte on both platforms (`exp6Check-summary-s6.txt`, whose
title still names S5, as the build's string did when it ran).

**The load** ran three ways. Ratios of throughput, every round of 64 connections:

| Run | Processors | B-RS1 | B-RS2 | B-RS7 (`String`) | Bare servlets, ours / Undertow's | RS0 on the JVM, requests a second |
|---|---|---|---|---|---|---|
| 4: S5, not pinned, two runs | 28 | 0.985 to 1.020 | 0.888 to 0.934 | 0.505 to 0.566 (0.656 to 0.699) | 0.934 to 0.981 | 267,031 to 275,031 |
| S6, pinned to the performance cores, two runs (`load-s6-pinned-1.md`, `-2.md`) | 16 | 1.112 to 1.145 | 0.827 to 0.860 | 0.486 to 0.558 (0.628 to 0.676) | 1.155 to 1.222 | 227,043 to 233,366 |
| S6, not pinned (`load-s6-unpinned.md`) | 28, run on the efficiency cores | 1.198 to 1.299 | 0.825 to 0.844 | 0.527 to 0.562 (0.668 to 0.681) | 1.065 to 1.184 | 109,954 to 117,988 |

Pinned to logical processors 0 to 15 (the affinity of the shell that starts the bench, which every process it starts
inherits), every server on the JVM is slower than on all 28 and every ratio between them moves: RESTEasy and Undertow
lose a quarter of their rate, Servlet's bare servlet 8 % and RS0 15 %. So B-RS1 rises and B-RS2 falls, and in these two
runs the p99s move apart (RS0 959 to 1024 µs, RESTEasy 6229 to 8015). The servers on Node.js run about as fast as in 4,
whose Node.js rows had run on the performance cores already, and B-RS7 stays where it was. The run that was not pinned,
meant to repeat 4's setting on S6, ran on the efficiency cores, as the profiles once had (4): every server at a third to
a half of its rate in 4 on the JVM and under a third on Node.js, RESTEasy and Undertow included. Its ratios compare with
neither.

**S5 against S6.** Whether B-RS2's fall from about 0.92 to about 0.84 is S6's or the processors' the runs above cannot
tell, so S5 and S6 ran in turn in one session, pinned the same way, with the rows RS0 entity, RS0 `String`, the bare
servlet and RESTEasy as a control, three rounds of 64 connections each. S5's jars were built from a `git archive` of
`8e78ea4` outside Servlet's repository and put in place of S6's in the server's class path. Other sessions ran builds
and benchmarks on the same machine meanwhile. One S6 run is left out whole (`ab-s6-2.md`): in two of its rounds one row
ran at a third of its rate, in the third RESTEasy at three quarters, while another session's build, a native image
among it, ran beside it. For the third pair `rs0/exp6-bench/ab.ps1` started
each run only on a quiet machine and logged every other process above half a processor (`ab-foreign.txt`); a row during
which one used more than two processors is left out, with the ratios of its round that use it (7 of the pair's 24
rows). A fourth S6 run was dropped, to leave the machine to another benchmark. Means of the rounds kept
(`ab-summary.mjs`, `ab-summary.txt`; the runs in `ab-s5-1.md` to `ab-s6-3.md`):

| | S5, three runs | S6, two runs | S6 / S5 |
|---|---|---|---|
| RS0, entity, requests a second | 219,084 (8 rounds) | 229,960 (5) | 1.050 |
| RS0, `String` | 235,984 (8) | 239,983 (6) | 1.017 |
| The bare servlet | 266,811 (8) | 269,811 (5) | 1.011 |
| RESTEasy, the control | 191,108 (8) | 193,082 (5) | 1.010 |
| B-RS1: mean, median, range | 1.148, 1.161, 1.044 to 1.198 | 1.192, 1.195, 1.141 to 1.246 | |
| B-RS2: mean, median, range | 0.821, 0.838, 0.742 to 0.862 | 0.852, 0.845, 0.809 to 0.909 | |

**S6 costs nothing measurable here.** Its means are at or above S5's in every row: by 1 to 2 %, as the control's, and
in RS0's entity row by 5 %, within the spread of S5's rounds (198,158 to 234,386). The two runs with the log
agree most closely: RS0 at 233,576 and 227,282 requests a second in S5's rounds 2 and 3, at 232,023 and 233,517 in
S6's. B-RS2's fall is the processors': S5 shows it as well. The budgets judge on S6 as on S5: B-RS1 met, B-RS2 met,
B-RS7 missed. On the performance cores alone B-RS2's margin is a few hundredths: single rounds fall below 0.8, the mean
of a run's three rounds, which C67 judges, does not (0.808 at the lowest).

Re-run: `sbt exp6Load` once, for its argument files; then, in PowerShell, `rs0/exp6-bench/ab.ps1 -OlderArgs <file>
-Java <java>`, and `node rs0/exp6-bench/ab-summary.mjs rs0/target/rs0/exp6 rs0/target/rs0/exp6/ab-foreign.txt <runs>`.
The first two pairs ran before the script logged other processes.

## 5. A-RS9 and XR-RS1

12.2's table, row by row, on S5:

| The adapter needs | On S5 (`8e78ea4`) | Verdict |
|---|---|---|
| One servlet under a prefix, registered from an initializer | `Servlets.initializer`; `addServlet` gives an `Option` of the registration, `addMapping` the conflicting patterns; `setAsyncSupported(true)` | Holds |
| The request path and query as sent, the headers | `requestURI` and `queryString` as sent, `headerNames` and `getHeaders`. The path below the prefix as sent is the adapter's to compute (3.7); an encoded slash never arrives (3.6) | Holds, with C61 and C62 |
| The body as a whole with a limit, also when the request completes later; as a stream where the platform blocks | One loop over `inputStream` serves both engines (3.3), chunked bodies included. `ServletInfo.setBufferRequestBody` and `DeploymentInfo.maxEntitySize` exist; the registration an initializer gets has neither | Holds (C63) |
| Completion by a `Future`; later turns on the request's execution | `startAsync`, `AsyncContext.start`, `complete` (3.4); the rendezvous for the JVM's race is the adapter's; `completeWith` is not needed | Holds (C64) |
| The servlet request as an injectable object; CDI's contexts around every turn | S5 has `servlet-cdi`; not exercised here | RS4 |
| A deployment the CDI module starts, which a bean can extend | The same | RS4 |
| An engine without a socket, for tests | S1; not used, the probes go over sockets | – |

**A-RS9 is verified** for the adapter's rows, with C61, C62 and C66 as what it missed. XR-RS1 for draft 0.4:

1. `LanguageTag` and `UserPrincipal`: unchanged; this experiment does not touch them.
2. **The whole body as a `Future`: withdrawn.** The adapter needs neither a `ReadListener` nor a `Future` on S5 (C63).
3. **The REST spike: done**, this report. It ran on S5, later than the S2 the item names.
4. C40's point, Servlet's `ExchangeConnection.block`: unchanged; the adapter here never waits inside a turn.
5. **New: the encoded slash** (C61). Asked: an option of the deployment or the listener that lets `%2F` through to the
   servlets as sent, the decoded path keeping it escaped; or Servlet's word that it stays refused, which the REST layer
   then documents as a limit of the floor.
6. **New: a client that half-closes** (C66). Asked: `server.httpAllowHalfOpen = true` in the Node.js engine, so that it
   answers as the JVM engine does.

## 6. What changes in the architecture

For draft 0.4, in addition to MATERIAL.md's C14 to C30, experiment 5's C31 to C36, experiment 4's C37 to C43,
experiment 7's C44 to C50 and experiment 3's C51 to C58:

| # | Where | Change |
|---|---|---|
| C59 | 7.2 | A `+` in a query decodes as a space, for `@QueryParam` and for `UriInfo`'s decoded query parameters, as the form encoding has it and as RESTEasy does (3.5). RS0's server keeps it a `+`. The client is not affected: it escapes `+` in a query as `%2B` |
| C60 | 7.3 | The built-in writer of `String` adds `charset=UTF-8` to a `text/*` type that names no charset, as RESTEasy does; without it, a client takes the bytes of a `text/plain` answer in its own default charset (3.5) |
| C61 | 9.5, 12.2, 14, XR-RS1 | An encoded slash in a path is 400 from Servlet's core before any servlet (3.6): a path parameter cannot carry `/` on this floor, on Undertow it can. XR-RS1's fifth point; until Servlet answers, 14 lists it as a limit of the floor |
| C62 | 9.5, 12.2 | The adapter maps one servlet under `prefix/*` and takes the path below the prefix from the request URI as sent, the context path and the mapping's pattern; a request whose prefix is written with escapes reaches the servlet and gets 404 from the adapter, as from RESTEasy (3.7) |
| C63 | 8.5, 9.5, 12.2, XR-RS1 | The adapter reads the body in one loop over the input stream up to its limit, 413 beyond, on both engines (3.3). XR-RS1 withdraws its second point. On Node.js the container has buffered the body before the servlet runs, up to the deployment's `maxEntitySize`, which RS4's bootstrap sets to the REST layer's limit when it builds the deployment |
| C64 | 8.1, 9.5, 12.2 | 12.2's fourth row as built: a request whose result waits ends the servlet's turn with `startAsync()`; stages 8 to 11 run in a turn of the request's own through `AsyncContext.start`, which writes and calls `complete()`; on the JVM the adapter holds a continuation that arrives before `startAsync` until it has been called (`Turns`, 3.4). `completeWith` would complete after the future, not run the stages in a turn (C42, C57) |
| C65 | 7.5, 9.5 | C20's automatic `HEAD` runs the `GET` method and writes as for `GET`: both of Servlet's engines drop the body of a `HEAD` response and keep its `Content-Length` (3.2) |
| C66 | 12.2, XR-RS1 | Servlet's Node.js engine closes a connection whose client ended its side before a result that waits is written; its JVM engine and Undertow answer (3.4). XR-RS1's sixth point |
| C67 | 15.2 | B-RS1 and B-RS2 keep their proposals (1.0 with a p99 no worse; 0.8); RS0 measured parity and 0.92 (4). Judged on the mean of three rounds with 64 connections instead of the first round: the rounds spread by about 2 %, B-RS1's margin is nil |
| C68 | 15.2 | B-RS7 is judged on the `String` form, at least 0.8 (RS0: 0.66 to 0.70, about 0.8 expected after C69 and C70); the entity form is reported beside it (RS0: 0.51 to 0.57), since the mapper's 6 to 7 µs on Node.js's floor of 24 µs a request are the mapper's, not the REST layer's (4) |
| C69 | 7.3, 12.4, 15.1 | Text becomes bytes through the platform's UTF-8 encoder, a function of the common module with a JVM and a JavaScript side: the built-in writer of `String`, `json.render` as UTF-8, the adapter. On Scala.js `getBytes(UTF_8)` costs 4.8 µs for 1 KiB, `TextEncoder` with the copy 0.5 µs (4) |
| C70 | 9.5 | The adapter reads a body only when the request has one, into an array of its length, and compares header names without `equalsIgnoreCase` for each: 2.8 µs of a request on Node.js in RS0 (4) |

## 7. Limits

* RS0's server is the stand-in of the phases RS1 to RS3: synchronous but for experiment 4's mechanism, its own errors as a
  small JSON body, no automatic `HEAD` or `OPTIONS` (C20), no CDI. The comparison with RESTEasy is of the layer as RS0
  has it.
* The adapter is RS4's as far as this experiment needs it: no `SeBootstrap`, no CDI module, no security, no response
  streaming (every response is written once, with its length), no request body larger than its limit.
* Undertow and RESTEasy run with their defaults, as `resteasy-undertow` would deploy them; Servlet's container with its
  own, the JVM engine's virtual thread per connection included. Two of RESTEasy's jars are a patch version later than
  its POMs name (the heading).
* The load runs on one machine, the load generator beside the servers, as Servlet's own budgets are measured. Only HTTP/1.1
  without TLS.
* The figures of 4 are S5's. On S6 the probes ran again, and the load only on the performance cores, where the JVM's
  ratios differ from the runs on all 28 processors; S5 against S6 is measured there alone (4.1).
* The profile gives a sample to the class the linker wrote its function in; `fullLinkJS` inlines small methods across
  classes, so a layer's share is approximate, to a few tenths of a microsecond. It covers the warm-up as well, and its
  microseconds assume the server busy throughout, which a single thread under 64 connections is.
