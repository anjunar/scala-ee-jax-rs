package com.anjunar.scalaee.rs.tests.client

import scala.scalajs.js
import scala.scalajs.js.wasm.JSPI.allowOrphanJSAwait

import com.anjunar.scalaee.rs.client.engine.{DirectStyle, FetchEngine}

/** The suspension primitive on Scala.js's WebAssembly backend with JSPI, as Servlet's S0 found it: a turn is a
  * `js.async` block, `await` an orphan `js.await`, legal only on this backend and only with no JavaScript frame between
  * it and its block. This file links only to WebAssembly; an application linked there writes the same few lines.
  */
object Jspi extends DirectStyle:
  def turn(body: () => Unit): js.Promise[Unit] =
    js.async {
      body()
      ()
    }

  def await[T](promise: js.Promise[T]): T = js.await(promise)

object WasmMain:
  def main(args: Array[String]): Unit =
    FetchEngine.direct = Jspi
    Main.main(args)
