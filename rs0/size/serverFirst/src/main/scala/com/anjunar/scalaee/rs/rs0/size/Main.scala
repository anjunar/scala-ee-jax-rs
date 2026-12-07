package com.anjunar.scalaee.rs.rs0.size

import com.anjunar.scalaee.json.mapper.JsonMapper
import com.anjunar.scalaee.reflection.Reflection
import com.anjunar.scalaee.rs.rs0.server.{RestApplication, RsRequest}

/** B-RS6: the same with the application's 117 resource classes with their first method each (budget-first). */
object Main:
  def main(args: Array[String]): Unit =
    val app = new RestApplication(Reflection.registry, JsonMapper.permitAll)
    println(app.call(new RsRequest("GET", "/audio/files")).show)
