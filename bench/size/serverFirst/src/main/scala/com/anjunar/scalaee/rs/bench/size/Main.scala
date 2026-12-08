package com.anjunar.scalaee.rs.bench.size

import com.anjunar.scalaee.rs.runtime.RestApplication
import com.anjunar.scalaee.rs.runtime.memory.{InMemoryFloor, MemoryRequest}

/** B-RS6: the same with the application's 117 resource classes, with their first method each (Resources.scala). */
object Main:
  def main(args: Array[String]): Unit =
    val app = RestApplication.builder.discover().build()
    println(new InMemoryFloor(app).call(MemoryRequest("GET", "/audio/files")).status)
