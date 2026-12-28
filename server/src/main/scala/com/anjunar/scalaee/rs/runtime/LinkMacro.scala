package com.anjunar.scalaee.rs.runtime

import scala.quoted.*

import com.anjunar.scalaee.reflection.{Type as ReflectedType, TypeToken}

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

    /** The method's symbol and its arguments, every parameter list in order; the receiver must be the parameter. */
    def calls(t: Term, args: List[Term]): (Symbol, List[Term]) = strip(t) match
      case Apply(fn, as)                                             => calls(fn, as ++ args)
      case TypeApply(fn, _)                                          => calls(fn, args)
      case selected @ Select(receiver, _) if strip(receiver).symbol == param => (selected.symbol, args)
      case _                                                         => fail()

    def parameterTypes(t: TypeRepr): List[TypeRepr] = t match
      case m: MethodType => m.paramTypes ++ parameterTypes(m.resType)
      case _: PolyType   => report.errorAndAbort("a generic overloaded method cannot be linked", call)
      case _             => Nil

    val (method, args) = calls(body, Nil)
    val name           = method.name
    val same           = TypeRepr.of[C].typeSymbol.methodMember(name).filter(_.paramSymss.flatten.count(!_.isTypeParam) == args.size)
    val values         = Varargs(args.map(_.asExpr))
    if same.size <= 1 then '{ LinkCall($token, ${ Expr(name) }, Vector[Any]($values*)) }
    else
      val types = Expr.ofSeq(parameterTypes(TypeRepr.of[C].memberType(method)).map { t =>
        t.asType match
          case '[p] => '{ TypeToken[p].tpe }
      })
      '{ LinkCall($token, ${ Expr(name) }, Vector[Any]($values*), Some($types.toVector)) }
