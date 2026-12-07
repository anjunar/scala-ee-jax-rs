package com.anjunar.scalaee.rs.rs0.exp8

import scala.scalajs.js
import scala.scalajs.js.wasm.JSPI.allowOrphanJSAwait

import com.anjunar.scalaee.rs.rs0.client.{DirectStyle, FetchEngine}

/** The suspension primitive on Scala.js's WebAssembly backend with JSPI, as Servlet's S0 found it (its experiment 4): a
  * turn is a `js.async` block, `await` an orphan `js.await`, legal only on this backend and only with no JavaScript
  * frame between it and its block. This file links only to WebAssembly.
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
