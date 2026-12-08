package com.anjunar.scalaee.rs.bench.size

import com.anjunar.scalaee.rs.{GET, Path}
import com.anjunar.scalaee.rs.runtime.RestApplication
import com.anjunar.scalaee.rs.runtime.memory.{InMemoryFloor, MemoryRequest}

@Path("/one")
class One:
  @GET def get(): String = "one"

/** B-RS6: the same with one resource class of one method. */
object Main:
  def main(args: Array[String]): Unit =
    val app = RestApplication.builder.discover().build()
    println(new InMemoryFloor(app).call(MemoryRequest("GET", "/one")).status)
