package com.anjunar.scalaee.rs.bench.size

import com.anjunar.scalaee.rs.runtime.RestApplication
import com.anjunar.scalaee.rs.runtime.memory.{InMemoryFloor, MemoryRequest}

/** B-RS6, the server's runtime without a resource class: an empty application answers one request (404). */
object Main:
  def main(args: Array[String]): Unit =
    val app = RestApplication.builder.discover().build()
    println(new InMemoryFloor(app).call(MemoryRequest("GET", "/one")).status)
