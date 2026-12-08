# resteasy-compare

RS0's comparison with RESTEasy (`docs/ARCHITECTURE.md` 18.1 and 18.3): experiment 5's requests against RESTEasy 7.0.5
through its mock dispatcher, without a server. JVM only and never published; the findings are in `docs/rs0/exp5.md`.

* `src/generated/` is written by `node exp5/gen.mjs` in `rs0/`: one Java class per resource class of the corpus, whose
  methods return `Stub.ok(label, uriInfo)`; the root classes of each scenario (`rc/Scenarios.java`); the requests
  (`requests.tsv`).
* `rc.Compare` gives every scenario a dispatcher of its own and writes the answers in the form of exp5's log:
  `<label> -> <status> [method] [{name=value,…}] [media type] [allow=…] | <RESTEasy's warnings>`.
* The build resolves from the local Coursier cache only: `.jvmopts` sets `-Dcoursier.mode=offline`, and the shell sets
  `COURSIER_MODE=offline` before sbt starts its server for this build. A missing artifact fails the resolution; nothing
  is downloaded.

Run, in this directory, in PowerShell:

    $env:COURSIER_MODE = "offline"
    sbt -batch "run <absolute path>/src/generated/requests.tsv <absolute path>/target/resteasy.log"
    sbt -batch shutdown

Then, in `rs0/`: `node exp5/compare.mjs`.

## RS2's corpus

RS2's comparison (`docs/rs2/report.md` 4): the scenarios `providers-entities`, `providers-filters`,
`providers-mappers`, `variants`, `preconditions` and `response-builder` of `server-tests`, against RESTEasy 7.0.5's mock
dispatcher.

* `src/main/java/rc/rs2/Rs2.java` mirrors `server-tests/.../Rs2.scala` with Jakarta's annotations: the same resources,
  providers, filters, interceptors, bindings, the dynamic feature and the mappers.
* `rc.rs2.Rs2Compare` registers, per scenario, what `server-tests` registers, sends the same requests and writes the
  answers in the conformance program's form: `METHOD target [Name: value]... <n bytes> -> status name=value ... | body`.
* `server-compare.mjs` (`rs2-compare.mjs` until RS6) compares that log with `server-tests/golden/` (or with the
  output of `sbt serverTests/run`): headers as a multiset, `Allow` and `Vary` as sets, `Content-Length` dropped, the
  mock's `Last-Modified` read as an HTTP date. A difference must be in its list of kept differences, each with its
  reason, or the run fails; a listed one that no longer differs fails it too.

Run, in this directory, in PowerShell:

    $env:COURSIER_MODE = "offline"
    sbt -batch "runMain rc.rs2.Rs2Compare <absolute path>/target/rs2-resteasy.log" shutdown
    node server-compare.mjs ../../server-tests/golden target/rs2-resteasy.log

## RS6's corpus

RS6's comparison (`docs/rs6/report.md` 2): the scenarios of `server-tests` that RS0 and RS2 did not compare and that
RESTEasy can answer, `resources`, `negotiation`, `shadowing`, `parameters-converted`, `parameters-bean`,
`constructor`, `results`, `exceptions`, `body`, `async-response` and `streams`, and RS6's own `rs6-readers` (what a
reader throws, F-RS5-1): 114 requests.

* `src/main/java/rc/rs6/Rs6.java` mirrors their resource classes with Jakarta's annotations: an `Option` is a value that
  may be `null`, a `Seq` a `List`, a `Future` a `CompletionStage`; every entity is the same text.
* `rc.rs6.Rs6Compare` gives each request the context a container gives it: an asynchronous context
  (`SynchronousExecutionContext`, which `AsyncResponse` and a `CompletionStage` result need), an empty entity stream
  where the request has none, and no body in the answer to `HEAD`. A suspended request waits in the mock's request
  thread until it is resumed or times out, so each runs in a thread of its own. A class RESTEasy refuses at deployment
  answers its requests with `refused at deployment: <message>`.
* `server-compare.mjs` takes both corpora's logs. In `async-response` our answers are the steps' lines
  `  <name> -> ...`, the last of each name; only the scenarios of the log it is given are checked for stale entries.
  Every kept difference is labelled with its number in `docs/differences-from-resteasy.md` (DR-4 to
  DR-27).

Run, in this directory, in PowerShell:

    $env:COURSIER_MODE = "offline"
    sbt -batch "runMain rc.rs6.Rs6Compare <absolute path>/target/rs6-resteasy.log" shutdown
    node server-compare.mjs ../../server-tests/golden target/rs6-resteasy.log
