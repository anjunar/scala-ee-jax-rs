package com.anjunar.scalaee.rs.rs0.size

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

import com.anjunar.scalaee.json.mapper.JsonMapper
import com.anjunar.scalaee.rs.rs0.api.*
import com.anjunar.scalaee.rs.rs0.client.*
import com.anjunar.scalaee.rs.rs0.client.mapper.JsonMapperFeature

final class BlogPost(var id: String = "", var title: String = "", var tags: Vector[String] = Vector.empty, var version: Int = 0)

@RestClient @Path("/service/posts")
trait BlogPostApi:
  @GET @Path("/{id}") @Produces("application/json")
  def read(@PathParam id: String): Future[BlogPost]

/** B-RS8: the same call through a proxy over a trait with one method. */
object Main:
  def main(args: Array[String]): Unit =
    val client = ClientBuilder.newBuilder.register(JsonMapperFeature(JsonMapper.permitAll)).build()
    client.target("").proxy[BlogPostApi].read("1").foreach(p => println(p.title))
