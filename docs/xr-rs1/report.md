# Servlet's answer to XR-RS1, used: report

| | |
|---|---|
| Date | 2026-12-08 |
| What | Not a phase of 18.2: Scala EE Servlet built points 7 to 10 of XR-RS1 (its commit `b70196c`, its `docs/xr-rs1/report.md`); this project uses them, and fixes `HEAD`'s `Content-Length` (F-RS4-8). At the owner's "alle mit ja beantwortet" (2026-12-07), passed on by the coordinator |
| Result | Every point used and verified; architecture draft 0.9 (E-RS14) |
| Commits | Local only; nothing pushed |

## 1. The changes

| | Where | What |
|---|---|---|
| C107 (done) | `servlet/…/RestServlet.scala` | `HEAD` names the `GET`'s length: the adapter commits the head with it (`flushBuffer`), since Servlet's `endExchange` commits `Content-Length: 0` for a response with no body. Committed before the rest, `4b49fa2` |
| C109 | `cdi/…/RestCdiExtension.scala`, `RestCdi.scala`; `build.sbt` | A synthetic singleton `DeploymentCustomizer` (`RestInstaller`) adds the REST servlet to the deployment of Servlet's automatic start, with a `RestServletOptions` bean's options where the application produces one. `main` is `SeContainerInitializer().initialize()`. The CDI module now depends on `scala-ee-servlet-cdi` (compile: API only, no container) |
| C110 | `RestServlet.scala` | `RestServletOptions.timers` defaults to `Timers.request`: `ServletRequest.scheduler`, which the test kit's manual clock drives. `Timers.platform` and `Timers.of` stay for an application that wants its own |
| C111 | `RestServlet.scala` (comments), `servlet-tests` | A failure after the commit thrown from a later turn now cuts the response as one from the first turn does: `streams-later` shows it on both engines |
| C112 | `RestServlet.scala`, `SeBootstrap.scala`, `servlet-tests` | The security context reads Servlet's authentication: principal, `isUserInRole`, scheme. `SeBootstrap.Configuration.deployment` lets an application add a mechanism; `servletCheck` adds one in front of the deployment (`X-User`) |
| C113 | API `container/Async.scala`, `runtime/spi/Spi.scala`, `runtime/internal/Async.scala`, `Pipeline.scala`, `RestServlet.scala` | `ConnectionCallback` (Spec 8.2.1) and `AsyncResponse.registerDisconnect`: a separate name, not an overload of `register`, so that a lambda for either stays unambiguous. The seam gains `RestExchange.onClientGone` (default: nothing), asked once when a method suspends; the adapter listens for Servlet's `onError` with `ClientAbortException`. The runtime then runs the connection callbacks, ends the request at stage 11 (the lease released, the completion callbacks) and sends nothing |
| C114 | ARCHITECTURE 12.3 | F-RS4-6 is kept as built, at the owner's word: the deployment's problems stay CDI deployment problems at the extension's line |

## 2. Verification

All on 2026-12-08 after `sbt --server shutdown`, without `SCALA_EE_UPDATE_GOLDEN` (new golden files were written by it first and read line by line):

| Check | Result |
|---|---|
| `servletCheck` | 5 scenarios, identical to the golden files on Servlet's JVM and Node.js engines. New lines: `HEAD` with the `GET`'s length; alice an admin, bob not; the client that goes away (`onDisconnect, done=true; onComplete without a failure`); `streams-later` cut |
| `cdiCheck` | 5 scenarios, 150 lines, identical on HotSpot, a native image, Node.js JavaScript and WebAssembly. New: `cdi-client-gone` (the callback, then the dependent instance, its `Clock` and the request's bean destroyed, the next request served) and `cdi-auto-start` (the server started by `initialize`, the servlet `rest` added by the customizer, requests served, stopped by `close`); `cdi-discovery` gains the method `held` |
| `cdiValidateCheck`, `testkitCheck`, `serverCheck`, `clientCheck`, `test` | PASS, unchanged golden files |

## 3. Findings

* **F-XR1-J1 Servlet's automatic start is on by default** (its Q-S10, not yet decided by its owner): a CDI program that builds its server by hand must produce `ServerStartup.Disabled`. The CDI program here does, through a switch as Servlet's own program has.
* **F-XR1-J2 A half-close counts as the client gone** on both of Servlet's engines now (its finding 3): XR-RS1's sixth point asked the opposite for Node.js. `servletCheck`'s case `disconnect` relies on today's answer; whichever Servlet's owner decides, that line changes with it.
* **F-XR1-J3 `ConnectionCallback` needs a suspended request**: the seam is asked when a method suspends, so a `Future` result has no sign of a client that left. The specification has the callback on `AsyncResponse` only.

## 4. Open

* Points 1, 4, 5 and 6 of XR-RS1 stay with Servlet's owner.
* B-RS7 (F-RS4-12) and the differences F-RS4-9 and F-RS4-10 stay with RS6.
