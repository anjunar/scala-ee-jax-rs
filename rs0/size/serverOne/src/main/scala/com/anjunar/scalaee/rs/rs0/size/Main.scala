package com.anjunar.scalaee.rs.rs0.size

import com.anjunar.scalaee.json.mapper.JsonMapper
import com.anjunar.scalaee.reflection.Reflection
import com.anjunar.scalaee.rs.rs0.api.{GET, Path}
import com.anjunar.scalaee.rs.rs0.server.{RestApplication, RsRequest}

/** B-RS6: the same with one resource class of one method. */
@Path("/one")
class One:
  @GET def get(): String = "one"

object Main:
  def main(args: Array[String]): Unit =
    val app = new RestApplication(Reflection.registry, JsonMapper.permitAll)
    println(app.call(new RsRequest("GET", "/one")).show)
