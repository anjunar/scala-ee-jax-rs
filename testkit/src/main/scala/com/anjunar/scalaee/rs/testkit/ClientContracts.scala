package com.anjunar.scalaee.rs.testkit

import com.anjunar.scalaee.reflection.{Reflection, TypeToken}
import com.anjunar.scalaee.rs.client.Client
import com.anjunar.scalaee.rs.client.internal.{ArgumentKind, Proxies}
import com.anjunar.scalaee.rs.core.MediaType
import com.anjunar.scalaee.rs.model.*

/** A `@RestClient` trait is a second copy of the server's contract (docs/ARCHITECTURE.md 11.3, A);
  * both are described in the same terms, so a test of the application compares them: a client method for which the
  * server has no resource method of the same HTTP method and template, a path, query, matrix or form parameter the
  * server does not take, an entity it does not read, a media type it does not produce or consume. Headers and cookies
  * are not compared: a filter reads them as often as a resource method does, and the model knows the methods only. Run
  * where both are on the class path: on the JVM, or in a test program like this project's.
  *
  * {{{
  * assert(ClientContracts.compare[BlogPostApi](server.application.model, server.client, "/api").isEmpty)
  * }}}
  */
object ClientContracts:
  /** The mismatches of the trait against the model, one line each; `prefix` is the path of the client's target from
    * the server's root, `/api` for `http://localhost/api/`.
    */
  def compare[T](model: ResourceModel, client: Client, prefix: String)(using t: TypeToken[T]): Seq[String] =
    val descriptor = Proxies.describe(t.tpe)
    Proxies.plans(descriptor, client) match
      case Left(problems) => problems.map(p => s"the trait does not plan: $p")
      case Right(byMember) =>
        val base = "/" + prefix.split('/').filter(_.nonEmpty).mkString("/")
        byMember.values.toVector.sortBy(_.name).flatMap { plan =>
          val where   = s"${descriptor.name}.${plan.name}"
          val path    = shape(base + "/" + plan.template.template)
          val matches = model.methods.filter(m => shape(model.applicationPath + "/" + m.path.text) == path)
          matches.filter(_.httpMethod == plan.verb) match
            case Seq() =>
              if matches.isEmpty then Seq(s"$where: no resource method has the template ${plan.template.template}")
              else Seq(s"$where: ${plan.verb} ${plan.template.template}: the server has ${matches.map(_.httpMethod).distinct.mkString(", ")} there")
            case Seq(m, _*) => mismatches(where, plan, m)
        }

  private def mismatches(where: String, plan: com.anjunar.scalaee.rs.client.internal.MethodPlan, m: ResourceMethod): Seq[String] =
    val out = Vector.newBuilder[String]
    // A bean parameter's parts on either side (A-RS9), compared one by one.
    val parameters = m.parameters.flatMap(flat)
    def takes(p: ResourceParameter => Option[String], name: String): Boolean = parameters.exists(q => p(q).contains(name))
    val arguments = plan.arguments.toSeq.flatMap(_.leaves)
    for a <- arguments do
      a.kind match
        case ArgumentKind.Path =>
          if !takes(pathOf, a.name) then out += s"$where: the path parameter '${a.name}' is not ${m.name}'s"
        case ArgumentKind.Query =>
          if !takes(q => q.source match { case ParameterSource.Query(n) => Some(n); case _ => None }, a.name) then
            out += s"$where: ${m.name} takes no query parameter '${a.name}'"
        case ArgumentKind.Matrix =>
          if !takes(q => q.source match { case ParameterSource.Matrix(n) => Some(n); case _ => None }, a.name) then
            out += s"$where: ${m.name} takes no matrix parameter '${a.name}'"
        case ArgumentKind.Header | ArgumentKind.Cookie =>
          // Not compared: a filter may read the header or the cookie, and the model does not say.
        case ArgumentKind.Form =>
          if !takes(q => q.source match { case ParameterSource.Form(n) => Some(n); case _ => None }, a.name) then
            out += s"$where: ${m.name} takes no form parameter '${a.name}'"
        case ArgumentKind.Entity =>
          if !parameters.exists(readsBody) then out += s"$where: sends an entity, and ${m.name} reads none"
          else if m.consumes.nonEmpty && !m.consumes.exists(_.isCompatible(plan.contentType)) then
            out += s"$where: sends ${plan.contentType.render}, and ${m.name} consumes ${m.consumes.map(_.render).mkString(", ")}"
        case ArgumentKind.Cancel | ArgumentKind.Bean =>
    for p <- parameters do
      pathOf(p).foreach { n =>
        if !arguments.exists(a => a.kind == ArgumentKind.Path && a.name == n) then out += s"$where: gives no value for ${m.name}'s path variable '$n'"
      }
    if plan.accept.nonEmpty && m.produces.nonEmpty && !plan.accept.exists(a => m.produces.exists(_.isCompatible(MediaType.parse(a)))) then
      out += s"$where: accepts ${plan.accept.mkString(", ")}, and ${m.name} produces ${m.produces.map(_.render).mkString(", ")}"
    out.result()

  /** A template with its variables blank, so that `{id}` and `{postId: [0-9]+}` compare equal. */
  private def shape(path: String): String =
    "/" + path.split('/').filter(_.nonEmpty).map(s => if s.startsWith("{") && s.endsWith("}") then "{}" else s).mkString("/")

  private def pathOf(p: ResourceParameter): Option[String] = p.source match
    case ParameterSource.Path(n) => Some(n)
    case ParameterSource.Bound(_) =>
      p.annotations.iterator.flatMap(_.instance).collectFirst { case pp: com.anjunar.scalaee.rs.PathParam => if pp.value.isEmpty then p.name else pp.value }
    case _ => None

  private def flat(p: ResourceParameter): Seq[ResourceParameter] = p.source match
    case ParameterSource.Bean(_, ps, ms) => (ps ++ ms).flatMap(flat)
    case _                               => Seq(p)

  private def readsBody(p: ResourceParameter): Boolean = p.source match
    case ParameterSource.Entity | ParameterSource.Bound(_) => true
    case _                                                 => false
