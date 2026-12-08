package com.anjunar.stack.blog.rest

import com.anjunar.scalaee.cdi.context.ApplicationScoped
import com.anjunar.scalaee.json.Json
import com.anjunar.stack.blog.{BlogModerationSearch, BlogTagSearch, BlogTagWrite}
import com.anjunar.stack.platform.mcp.{McpTool, McpToolContribution}
import com.anjunar.stack.platform.persistence.Repository
import com.anjunar.stack.platform.process.{ProcessRejected, Rejection}
import com.anjunar.stack.platform.rest.PlatformMapper

/** Stand-in for the REST module's `BlogRest.scala`, which is not moved: it binds the controllers to the processes
  * through the platform's `RestProcess` on `java.lang.reflect`. Here five of the blog's MCP tools, each a resource
  * method of the moved controllers called through the server's invoker (docs/ARCHITECTURE.md 10.7 [E]).
  */
@ApplicationScoped
class BlogTools extends McpToolContribution:
  private def member(json: Json, name: String): Option[Json] = json match
    case o: Json.Obj => o.get(name)
    case _           => None

  private def text(json: Json, name: String): Option[String] = member(json, name).collect { case Json.Str(s) => s }

  def tools: Seq[McpTool] = Seq(
    McpTool[BlogTagsController]("blog.tags.list", "list") { json =>
      val search = new BlogTagSearch
      member(json, "limit").collect { case Json.Num(n) => n.toInt }.foreach(search.limit = _)
      Seq(search)
    },
    McpTool[BlogTagsController]("blog.tags.create", "create")(json => Seq(PlatformMapper.mapper.read[BlogTagWrite](json))),
    McpTool[BlogPostController]("blog.post.read", "read") { json =>
      Seq(text(json, "id").flatMap(Repository.parse).flatMap(Repository.find).getOrElse(throw new ProcessRejected(Rejection.NotFound, "no such post")))
    },
    McpTool[BlogContentSyncController]("blog.content-sync.import", "import")(json => Seq(member(json, "pull").collect { case Json.Bool(b) => b })),
    McpTool[BlogModerationController]("blog.moderation.queue", "queue")(_ => Seq(new BlogModerationSearch))
  )
