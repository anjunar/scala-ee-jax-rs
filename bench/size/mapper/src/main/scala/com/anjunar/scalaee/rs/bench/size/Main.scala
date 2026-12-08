package com.anjunar.scalaee.rs.bench.size

import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

import com.anjunar.scalaee.json.mapper.JsonMapper
import com.anjunar.scalaee.rs.client.ClientBuilder
import com.anjunar.scalaee.rs.json.mapper.JsonMapperFeature

final class BlogPost(var id: String = "", var title: String = "", var tags: Vector[String] = Vector.empty, var version: Int = 0)

/** B-RS8: the fluent API with the mapper's feature and permitAll, one entity class. */
object Main:
  def main(args: Array[String]): Unit =
    val client = ClientBuilder.newBuilder.register(JsonMapperFeature(JsonMapper.permitAll)).build()
    client.target("/service/posts").path("1").request("application/json").rx().get[BlogPost].foreach(p => println(p.title))
