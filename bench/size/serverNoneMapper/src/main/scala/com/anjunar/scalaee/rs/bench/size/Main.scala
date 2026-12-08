package com.anjunar.scalaee.rs.bench.size

import com.anjunar.scalaee.json.Json
import com.anjunar.scalaee.json.mapper.{JsonMapper, WriteOptions}
import com.anjunar.scalaee.reflection.{Reflection, TypeToken}
import com.anjunar.scalaee.rs.runtime.RestApplication
import com.anjunar.scalaee.rs.runtime.memory.{InMemoryFloor, MemoryRequest}

/** B-RS6: the runtime without a resource class beside the mapper's write and read of serverMapper, as RS0's server
  * linked the mapper; minus serverMapper, the runtime's own share.
  */
object Main:
  def main(args: Array[String]): Unit =
    val mapper = JsonMapper.permitAll
    val tpe    = Reflection.typeOf[Vector[String]]
    val json   = mapper.write(Vector("a", "b"), tpe, null, WriteOptions.default)
    println(json.render)
    println(mapper.read[Any](Json.parse(json.render))(using new TypeToken[Any](tpe)))
    val app = RestApplication.builder.discover().build()
    println(new InMemoryFloor(app).call(MemoryRequest("GET", "/one")).status)
