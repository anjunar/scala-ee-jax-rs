package com.anjunar.stack.platform.mcp

import com.anjunar.scalaee.cdi.inject.Instance
import com.anjunar.scalaee.json.Json
import com.anjunar.scalaee.json.mapper.WriteOptions
import com.anjunar.scalaee.reflection.{Reflection, TypeToken}
import com.anjunar.scalaee.rs.*
import com.anjunar.scalaee.rs.model.ResourceMethod
import com.anjunar.stack.platform.RuntimeContext
import com.anjunar.stack.platform.process.{ProcessRejected, Rejection}
import com.anjunar.stack.platform.rest.PlatformMapper
import com.anjunar.stack.platform.security.{MembersOnly, ProcessAuthorization}

// Stand-in: the platform's MCP tools over REST resource methods. The application's `RestProcess` binds each resource
// method to the process operation of its name and calls it through `java.lang.reflect.Method` (775 lines, not moved);
// here a tool names its resource method by a typed reference and calls it through the server's `ResourceInvoker`
// (docs/ARCHITECTURE.md 10.7 [E]), with the method's own policy. The application speaks JSON-RPC on one endpoint;
// the stand-in takes one POST per tool, which is enough to show the call.

/** A tool: its name, the resource method it calls, and how its JSON arguments become the method's, by position. */
final class McpTool(val name: String, resource: TypeToken[?], methodName: String, val arguments: Json => Seq[Any]):
  def method: ResourceMethod =
    val d = resource.tpe.classSymbol.flatMap(Reflection.registry.bySymbol).getOrElse(throw new IllegalStateException(s"$name: no class"))
    RuntimeContext.application.model.find(d).flatMap(_.methods.find(_.method.name == methodName))
      .getOrElse(throw new IllegalStateException(s"$name: ${d.name} has no resource method $methodName"))

object McpTool:
  def apply[C](name: String, methodName: String)(arguments: Json => Seq[Any])(using t: TypeToken[C]): McpTool =
    new McpTool(name, t, methodName, arguments)

/** A feature's tools; CDI discovers the contributions. */
trait McpToolContribution:
  def tools: Seq[McpTool]

@Path("/mcp")
class McpController(contributions: Instance[McpToolContribution]):
  /** Calls a tool as the signed-in member: the method's own policy decides, then the invoker runs it outside its HTTP
    * binding, without its filters and mappers; its result is written as the REST answer would be.
    */
  @POST @Path("/{tool}") @Consumes("application/json") @Produces("application/json") @MembersOnly
  def call(@PathParam("tool") tool: String, arguments: Json): Json =
    val t      = contributions.iterator.flatMap(_.tools).find(_.name == tool).getOrElse(throw new ProcessRejected(Rejection.NotFound, s"no tool '$tool'"))
    val method = t.method
    if !ProcessAuthorization.allows(method) then throw new ProcessRejected(Rejection.AccessDenied, s"$tool: not allowed")
    RuntimeContext.application.invoker(method).invoke(t.arguments(arguments)*) match
      case () => new Json.Obj(Vector("done" -> Json.Bool(true)))
      case result => PlatformMapper.mapper.write(result, method.method.returnType, null, WriteOptions.default)
