package com.anjunar.scalaee.rs.rs0.size

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

import com.anjunar.scalaee.json.Json
import com.anjunar.scalaee.rs.rs0.client.*

/** B-RS8: the client's fluent API with the JSON tree, no mapper, no trait. */
object Main:
  def main(args: Array[String]): Unit =
    ClientBuilder.newBuilder.build().target("/service/posts").path("1").request("application/json").rx().get[Json].foreach(j => println(j.render))
