package com.anjunar.scalaee.rs.bench.size

import com.anjunar.scalaee.json.Json
import com.anjunar.scalaee.json.mapper.{JsonMapper, WriteOptions}
import com.anjunar.scalaee.reflection.{Reflection, TypeToken}

/** B-RS6, the mapper alone: a value written and read as a server writes and reads entities, no server. Subtracted from
  * serverNoneMapper it leaves what the server's runtime adds to a program that has the mapper, RS0's measure.
  */
object Main:
  def main(args: Array[String]): Unit =
    val mapper = JsonMapper.permitAll
    val tpe    = Reflection.typeOf[Vector[String]]
    val json   = mapper.write(Vector("a", "b"), tpe, null, WriteOptions.default)
    println(json.render)
    println(mapper.read[Any](Json.parse(json.render))(using new TypeToken[Any](tpe)))
