# E-RS21 — Streams of events, 1.2

2026-12-22, for the owner's roadmap, phase 3, package 1: "done when a REST contract can give a stream". The design is in
`docs/ARCHITECTURE.md`, 8.6 and 11.8; this file says what was run and what was found on the way.

Hosts: JDK 25 (GraalVM 25.0.1, for the native image too), Node.js 26.8 with JavaScript and with WebAssembly, Chromium
without a window. Linux, 4 cores.

## 1. What runs

| Program | What it does | Hosts |
|---|---|---|
| `testkit-tests`, `events-server` | The response: headers, ids, names, lines, `HEAD`, 204, 404 and 406; an end, a failure before and after the first event; heartbeats on the floor's clock; the unit of work closed when the stream is open; a slow client; `stopStreams` | HotSpot, native image, JavaScript, WebAssembly |
| `testkit-tests`, `events-client` | The client against that server: contract, proxy and address, connections that are lost and made again, `eventsAfter` and `missed`, closing | the same |
| `testkit-tests`, `events-text` | The format byte by byte, the client's clock, statuses and media types, against an engine that answers from a script | the same |
| `mapper-tests`, `event-streams` | Views, the access control's turn before each event, the version of a read object, problems of the deployment | the same |
| `client-tests`, `events` | The client over the network against a server in Node.js that is not this project's | HotSpot, JavaScript, WebAssembly, Chromium |
| `servlet-tests`, `servlet-events` | The server over sockets, read by a probe in Node.js that is not this project's client: when each event arrives, how a response ends, a client that leaves, one that does not read, a server that stops | HotSpot, native image, JavaScript, WebAssembly |
| `cdi-tests`, `cdi-auto-start` | A container that closes with an open stream | HotSpot, native image, JavaScript, WebAssembly |

The logs are equal on every host of a program.

## 2. What was found

1. **A server that stopped waited for its streams.** Servlet waits for running requests, 30 s by default, and an open
   stream is one. With one open page a restart took 20 to 30 s. Hence `RestApplication.stopStreams()`, which
   `SeBootstrap` and the CDI module call (C175); the server of `servlet-events` now ends within 5 s, with a stream open.
2. **On Node.js with JavaScript the server kept what a client did not read.** A client that opened a stream of 4,000
   events of 64 KB each and read nothing was cut on HotSpot, where a write blocks, and on WebAssembly with JSPI. With
   JavaScript a write returns at once, and the container keeps what is unread, up to 16 MB for each client: the server
   had 35 MB more in use for the one client, and nothing said that it was slow. Hence `ResponseSink.whenWritable` (C176):
   2 MB more, and the stream is cut and reported on all four hosts.
3. **A client cut off before the first event missed what came next.** It had no id to come back with. A hub now says
   where a stream stands before its first event, as an `id:` line of its own (C174).
4. **An event that is sent in the moment a connection breaks can be lost on the way**, as with any connection. A client
   that comes back with the last id it saw gets it again, if the server keeps it.
5. **A test's own `EventReader` between a stream and its sink** must pass `onPosition` on. The streams that `map` and
   `filter` give do.

6. **Servlet reports every connection it cuts.** A server that stops with open streams says so once for each, without a
   trace. A cut that nobody hears of would need a change there.

## 3. In an application

The application template with a database, a form and pages rendered on the server, extended by a stream of its tasks'
changes: `EventHub.publish` in the ORM session's `afterCommit`, a list that follows it. Two windows of Chrome, the
server on the JVM on the same computer:

| What | Result |
|---|---|
| A task added in one window is in the other | after 50 to 59 ms, from the click |
| A task ticked in the other is ticked in the first | after 38 to 75 ms |
| A task removed by a third client is gone from both | after 2 to 4 ms, from the answer |
| The server is stopped and started | both windows are live again by themselves, 6 s after the stop, and hear the next change |
| Behind `EncodingHandler`, Servlet's gzip | the same: each event is sent when it happens |
| Behind the proxy of `sbt dev` | the same; a change of the server's code is live after 3.7 s, the page loaded again |

A browser writes a line of its own to its console for a connection that was cut or refused (Chrome's
`ERR_INCOMPLETE_CHUNKED_ENCODING`, `ERR_CONNECTION_REFUSED`); no program can keep it from that.

## 4. Compatible with 1.1

`apiCheck` compares the class files and the TASTy with the published 1.1. New members of traits that others
implement, `ResponseSink.whenWritable`, `ClientEngine.follow` and `ClientEngine.schedule`, have a default. `ResultKind`
has a case more, `Events`: a `match` over all its cases that names no default gets a warning and fails for such a method.
