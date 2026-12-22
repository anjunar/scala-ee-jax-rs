package com.anjunar.scalaee.rs.client

import scala.concurrent.Future
import scala.quoted.*
import scala.util.{Failure, Success}

import com.anjunar.scalaee.reflection.{Reflection, TypeToken}
import com.anjunar.scalaee.rs.DeploymentException
import com.anjunar.scalaee.rs.client.internal.{MethodPlan, Proxies}
import com.anjunar.scalaee.rs.sse.EventStream

/** The calls of a service's trait on a target, each one's result a `Future` (since 1.1, the stack plan's A-RS10;
  * docs/ARCHITECTURE.md 11.3). One trait declares a service: the server's resource class implements it, written without
  * `Future`, and a client calls it here, where no call waits, in a browser too:
  *
  * {{{
  * val tasks = client.target("/api").calls[TaskApi]
  * tasks(_.read(id)).foreach(task => ...)          // Future[Task]
  * tasks(_.read(id), cancellation)                 // cancelled with the caller's Cancellation
  * }}}
  *
  * A call names one method by a lambda whose body calls it on the lambda's parameter; a macro takes it apart where it is
  * written, as `Links.to` does on the server, and the method's own plan sends it, the same plan as a proxy's. A method
  * that returns a `Future` itself gives that `Future` ([[DeferredCalls.Flat]]). The trait needs `@Path` and no proxy, so
  * it carries no `@RestClient`, which would make it a bean of the client's CDI module on the server too. Its problems
  * are those of a proxy (11.3), all of them in one `DeploymentException` when the calls are made, except that a result
  * without `Future` is none.
  */
final class DeferredCalls[C] private[client] (val target: WebTarget, planned: => Map[(String, Int), MethodPlan]):
  private lazy val plans: Map[(String, Int), MethodPlan] = planned

  /** The method the lambda calls, sent without waiting. */
  inline def apply[R](inline call: C => R)(using flat: DeferredCalls.Flat[R]): Future[flat.Out] =
    val (name, arguments) = DeferredCalls.dissect[C, R](call)
    send[flat.Out](name, arguments, null)

  /** The same, cancelled with the caller's `Cancellation`; a method's own `Cancellation` parameter comes first. */
  inline def apply[R](inline call: C => R, cancellation: Cancellation)(using flat: DeferredCalls.Flat[R]): Future[flat.Out] =
    val (name, arguments) = DeferredCalls.dissect[C, R](call)
    send[flat.Out](name, arguments, cancellation)

  /** The stream of events of the method the lambda calls (since 1.2, 11.8): nothing is sent before it is opened, and each
    * opening is a call of its own.
    *
    * {{{
    * val open = tasks.events(_.changes()).foreach(change => ...)
    * open.close()
    * }}}
    */
  inline def events[T](inline call: C => EventStream[T]): EventStream[T] =
    val (name, arguments) = DeferredCalls.dissect[C, EventStream[T]](call)
    stream[T](name, arguments)

  /** What [[events]] comes to, not meant to be called by hand. */
  def stream[T](name: String, arguments: Vector[Any]): EventStream[T] =
    send[EventStream[T]](name, arguments, null).value match
      case Some(Success(events)) => events
      case Some(Failure(e))      => EventStream.failed(e)
      case None                  => EventStream.failed(new IllegalArgumentException(s"$name gives no stream of events"))

  /** What a call comes to: the method by its name and its number of arguments, which the macro has made sure name one
    * method of the trait, and the arguments' values. Called by [[apply]], not meant to be called by hand.
    */
  def send[R](name: String, arguments: Vector[Any], cancellation: Cancellation | Null): Future[R] =
    // A value the call cannot send, an object without an identity, fails the Future, not the caller; so do the problems
    // of calls that are planned by the first of them.
    try
      plans.get(name -> arguments.size) match
        case Some(plan) => plan.call(target, arguments, cancellation, deferred = true).asInstanceOf[Future[R]]
        case None       => Future.failed(new IllegalArgumentException(s"$name with ${DeferredCalls.arguments(arguments.size)} is not a call of the service"))
    catch case scala.util.control.NonFatal(e) => Future.failed(e)

object DeferredCalls:
  /** The result of a deferred call of a method whose result type is `R`: `R` itself, or `X` where `R` is a `Future[X]`,
    * whose call gives that `Future`.
    */
  sealed trait Flat[R]:
    type Out

  object Flat extends LowFlat:
    given future[X]: (Flat[Future[X]] { type Out = X }) = new Flat[Future[X]] { type Out = X }

  trait LowFlat:
    given plain[R]: (Flat[R] { type Out = R }) = new Flat[R] { type Out = R }

  private[client] def of[C](target: WebTarget, t: TypeToken[C]): DeferredCalls[C] =
    val plans = plan(target, t)
    new DeferredCalls[C](target, plans)

  /** The same, planned by the first call, whose `Future` the trait's problems fail: for the client's CDI module in a
    * browser, where a page's start would pay for the contracts it never calls (11.7).
    */
  private[client] def later[C](target: WebTarget, t: TypeToken[C]): DeferredCalls[C] = new DeferredCalls[C](target, plan(target, t))

  private def plan[C](target: WebTarget, t: TypeToken[C]): Map[(String, Int), MethodPlan] =
    val descriptor = t.tpe.classSymbol.flatMap(Reflection.registry.bySymbol)
      .getOrElse(throw new DeploymentException(Seq(s"${t.tpe.show} is not described: a service's trait carries @Path")))
    Proxies.plans(descriptor, target.client, deferred = true) match
      case Right(byMember) => byMember.values.map(p => (p.name, p.arguments.length) -> p).toMap
      case Left(problems)  => throw new DeploymentException(problems)

  private[client] def arguments(n: Int): String = if n == 1 then "1 argument" else s"$n arguments"

  /** The method's name and the arguments' values of a call written as a lambda, `_.read(id)`. */
  inline def dissect[C, R](inline call: C => R): (String, Vector[Any]) = ${ dissectCall[C, R]('call) }

  /** The macro (after `LinkMacro` of the server): a lambda whose body calls one method on its parameter becomes the
    * method's name and the arguments' expressions, evaluated where the call is written. A name that two methods of the
    * trait share with the same number of arguments is refused here, since the plan is found by both.
    */
  private def dissectCall[C: Type, R: Type](call: Expr[C => R])(using Quotes): Expr[(String, Vector[Any])] =
    import quotes.reflect.*

    def fail(): Nothing =
      report.errorAndAbort(s"a deferred call takes a call of one method of ${TypeRepr.of[C].typeSymbol.name} on the lambda's parameter, such as _.read(id)", call)

    def strip(t: Term): Term = t match
      case Inlined(_, Nil, e) => strip(e)
      case Typed(e, _)        => strip(e)
      case Block(Nil, e)      => strip(e)
      case other              => other

    val (param, body) = strip(call.asTerm) match
      case Lambda(List(p), b) => (p.symbol, strip(b))
      case _                  => fail()

    /** The method's name and its arguments, every parameter list in order; the receiver must be the parameter. */
    def calls(t: Term, args: List[Term]): (String, List[Term]) = strip(t) match
      case Apply(fn, as)                                             => calls(fn, as ++ args)
      case TypeApply(fn, _)                                          => calls(fn, args)
      case Select(receiver, name) if strip(receiver).symbol == param => (name, args)
      case _                                                         => fail()

    val (name, args) = calls(body, Nil)
    val same = TypeRepr.of[C].typeSymbol.methodMember(name).filter(_.paramSymss.flatten.count(!_.isTypeParam) == args.size)
    if same.size > 1 then
      report.errorAndAbort(s"${TypeRepr.of[C].typeSymbol.name} has ${same.size} methods '$name' with ${arguments(args.size)}; a deferred call cannot choose between them", call)
    val values = Varargs(args.map(_.asExpr))
    '{ (${ Expr(name) }, Vector[Any]($values*)) }
