package com.anjunar.scalaee.rs.common

/** Whether code may wait where it stands (docs/ARCHITECTURE.md 8.1, 8.2): on the JVM and in a native image it may. */
object Blocking:
  val possible: Boolean = true
