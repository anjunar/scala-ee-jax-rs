package com.anjunar.scalaee.rs.rs0.size

import com.anjunar.scalaee.json.mapper.JsonMapper
import com.anjunar.scalaee.reflection.Reflection
import com.anjunar.scalaee.rs.rs0.server.{RestApplication, RsRequest}

/** B-RS6, the runtime without a resource class: RS0's server deploys an empty application and answers one request
  * (404). RS0's server writes entities through the mapper, so the mapper is linked too.
  */
object Main:
  def main(args: Array[String]): Unit =
    val app = new RestApplication(Reflection.registry, JsonMapper.permitAll)
    println(app.call(new RsRequest("GET", "/one")).show)
