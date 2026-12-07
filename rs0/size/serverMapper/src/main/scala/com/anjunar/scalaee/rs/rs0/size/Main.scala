package com.anjunar.scalaee.rs.rs0.size

import com.anjunar.scalaee.json.Json
import com.anjunar.scalaee.json.mapper.{JsonMapper, WriteOptions}
import com.anjunar.scalaee.reflection.{Reflection, TypeToken}

/** B-RS6, what RS0's server links of the mapper: a value written and read as the server writes and reads entities, no
  * server. Subtracted from "server, no resource class", it leaves the server's API and runtime.
  */
object Main:
  def main(args: Array[String]): Unit =
    val mapper = JsonMapper.permitAll
    val tpe    = Reflection.typeOf[Vector[String]]
    val json   = mapper.write(Vector("a", "b"), tpe, null, WriteOptions.default)
    println(json.render)
    println(mapper.read[Any](Json.parse(json.render))(using new TypeToken[Any](tpe)))
