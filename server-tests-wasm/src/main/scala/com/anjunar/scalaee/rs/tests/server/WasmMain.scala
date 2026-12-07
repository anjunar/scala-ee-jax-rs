package com.anjunar.scalaee.rs.tests.server

/** The conformance program linked to WebAssembly. The floor in memory runs every turn on the caller's stack, so nothing
  * suspends and no JSPI is needed.
  */
object WasmMain:
  def main(args: Array[String]): Unit = Main.main(args)
