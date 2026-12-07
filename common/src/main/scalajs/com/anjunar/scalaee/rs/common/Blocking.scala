package com.anjunar.scalaee.rs.common

/** Whether code may wait where it stands (docs/ARCHITECTURE.md 8.1, 8.2): not on Node.js and in a browser by default.
  * WebAssembly with JSPI may, through the floor's suspension primitive (Servlet 7.4); a deployment there says so
  * itself.
  */
object Blocking:
  val possible: Boolean = false
