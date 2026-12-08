package com.anjunar.scalaee.rs.runtime

import scala.quoted.*

import com.anjunar.scalaee.reflection.TypeToken

/** The macro of [[Links.to]] (10.7 [E]): a lambda whose body calls one method on its parameter, `_.read(post)`, becomes
  * the method's name and the arguments' expressions, evaluated where the link is made.
  */
private[runtime] object LinkMacro:
  def to[C: Type](call: Expr[C => Any], token: Expr[TypeToken[C]])(using Quotes): Expr[LinkCall] =
    import quotes.reflect.*

    def fail(): Nothing =
      report.errorAndAbort(s"Links.to takes a call of one method of ${TypeRepr.of[C].show} on the lambda's parameter, such as _.read(post)", call)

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
      case Apply(fn, as)                                 => calls(fn, as ++ args)
      case TypeApply(fn, _)                              => calls(fn, args)
      case Select(receiver, name) if strip(receiver).symbol == param => (name, args)
      case _                                             => fail()

    val (name, args) = calls(body, Nil)
    val values       = Varargs(args.map(_.asExpr))
    '{ LinkCall($token, ${ Expr(name) }, Vector[Any]($values*)) }
