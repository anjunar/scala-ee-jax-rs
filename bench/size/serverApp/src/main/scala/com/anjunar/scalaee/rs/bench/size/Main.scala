package com.anjunar.scalaee.rs.bench.size

import com.anjunar.scalaee.rs.runtime.RestApplication
import com.anjunar.scalaee.rs.runtime.memory.{InMemoryFloor, MemoryRequest}

/** B-RS6: the same with the application's 117 resource classes and all 486 resource methods (Resources.scala). */
object Main:
  def main(args: Array[String]): Unit =
    val app = RestApplication.builder.discover().build()
    println(new InMemoryFloor(app).call(MemoryRequest("GET", "/audio/files")).status)
