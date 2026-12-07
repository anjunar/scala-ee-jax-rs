package com.anjunar.scalaee.rs.runtime.internal

import java.util.UUID

import scala.concurrent.{ExecutionContext, Future}
import scala.util.control.NonFatal

import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.rs.WebApplicationException
import com.anjunar.scalaee.rs.ext.{AsyncParamConverter, ParamConverter, ParamConverterProvider}

// Converted strings (docs/ARCHITECTURE.md 7.2): the converter of a parameter is chosen at deployment, in the
// specification's order (Spec 3.2, C19) with the family's means:
//   1. a ParamConverterProvider of the application that answers for the type, by priority, with a converter or with
//      one that waits (8.2);
//   2. the built-in conversions;
//   3. a described class with a constructor of one String parameter, or a companion's valueOf(String) or
//      fromString(String) (fromString first for an enum), a Scala enum's cases by name, a companion's parse(String);
//   4. Option, Seq, List, Vector and Set of any of these.
// Absent values: Option is None, a collection empty, @DefaultValue converted as if sent, anything else required.

/** One string to one value; to a `Future` of it where the converter waits (8.2). */
final class Converter(val describe: String, val from: String => Any, val later: Boolean = false)

/** Why a value does not convert: answered 404 for a path, query or matrix parameter, 400 for the others (Spec 3.2). */
final class ConversionFailure(val value: String, val target: String, cause: Throwable | Null) extends RuntimeException(s"'$value' does not convert to $target", cause)

/** How a parameter's strings, as many as the request has for its name, become its value. */
final class Conversion(val describe: String, val element: Converter, kind: Int, collect: Seq[Any] => Any):
  def isOptional: Boolean = kind == Conversion.Optional
  def isMany: Boolean     = kind == Conversion.Many

  /** Whether its converter waits, so that the parameter is bound with [[convertLater]] (8.2). */
  def waits: Boolean = element.later

  /** [[convert]] where the converter waits: the futures of the values, gathered without running code of the
    * application's in a callback.
    */
  def convertLater(values: Seq[String]): Future[Any] =
    given ExecutionContext = ExecutionContext.parasitic
    if values.isEmpty then Future.successful(convert(values))
    else
      kind match
        case Conversion.Optional => later(values.head).map(Some(_))
        case Conversion.Many     => Future.sequence(values.map(later)).map(collect)
        case _                   => later(values.head)

  private def later(value: String): Future[Any] = element.from(value).asInstanceOf[Future[Any]]

  /** The value of these strings; null where there is none and the type has no value for none (required). */
  def convert(values: Seq[String]): Any =
    if values.isEmpty then
      kind match
        case Conversion.Optional => None
        case Conversion.Many     => collect(Nil)
        case _                   => null
    else
      kind match
        case Conversion.Optional => Some(element.from(values.head))
        case Conversion.Many     => collect(values.map(element.from))
        case _                   => element.from(values.head)

object Conversion:
  final val Single   = 0
  final val Optional = 1
  final val Many     = 2

/** The converters of one deployment: the application's providers, then the built-in rules. */
final class Converters(registry: ClassRegistry, providers: Seq[ParamConverterProvider]):
  import Types.*

  /** The conversion of a parameter's type, or why there is none. */
  def plan(tpe: Type, annotations: Seq[Annotation]): Either[String, Conversion] =
    def container(symbol: SymbolId, kind: Int, collect: Seq[Any] => Any, name: String): Option[Either[String, Conversion]] =
      argumentOf(tpe, symbol).map(inner => single(inner, annotations).map(c => new Conversion(s"$name of ${c.describe}", c, kind, collect)))
    container(OptionSym, Conversion.Optional, identity, "Option")
      .orElse(container(SeqSym, Conversion.Many, _.toSeq, "Seq"))
      .orElse(container(ListSym, Conversion.Many, _.toList, "List"))
      .orElse(container(VectorSym, Conversion.Many, _.toVector, "Vector"))
      .orElse(container(SetSym, Conversion.Many, _.toSet, "Set"))
      .getOrElse(single(tpe, annotations).map(c => new Conversion(c.describe, c, Conversion.Single, identity)))

  /** One value's converter by the order of 7.2's first three rules. */
  def single(tpe: Type, annotations: Seq[Annotation]): Either[String, Converter] =
    def fromProvider(p: ParamConverterProvider): Option[Converter] =
      val name   = p.getClass.getSimpleName.stripSuffix("$")
      val target = s"${tpe.show} ($name)"
      p.getConverter(tpe, annotations) match
        case Some(c) =>
          val converter = c.asInstanceOf[ParamConverter[Any]]
          Some(new Converter(s"$name's converter", failing(target)(s => converter.fromString(s))))
        case None =>
          p.getAsyncConverter(tpe, annotations).map { c =>
            val converter = c.asInstanceOf[AsyncParamConverter[Any]]
            new Converter(s"$name's converter, which waits", failingLater(target)(s => converter.fromString(s)), later = true)
          }
    providers.iterator.map(fromProvider).collectFirst { case Some(c) => c } match
      case Some(c) => Right(c)
      case None    => builtIn(tpe).orElse(described(tpe)).toRight(s"of type ${tpe.show}, which no converter makes")

  /** A converter's exception as a ConversionFailure; a WebApplicationException is answered as it is (7.2). */
  private def failing(target: String)(f: String => Any): String => Any = s =>
    try f(s)
    catch
      case e: WebApplicationException => throw e
      case e: ConversionFailure       => throw e
      case NonFatal(e)                => throw new ConversionFailure(s, target, e)

  /** A waiting converter's failure, thrown or in its future, as a ConversionFailure; a WebApplicationException as it is. */
  private def failingLater(target: String)(f: String => Future[Any]): String => Any = s =>
    val failed: Throwable => Throwable = {
      case e: WebApplicationException => e
      case e: ConversionFailure       => e
      case e                          => new ConversionFailure(s, target, e)
    }
    try f(s).transform(identity, failed)(using ExecutionContext.parasitic)
    catch case NonFatal(e) => Future.failed(failed(e))

  private def number(target: String, f: String => Any): Converter = new Converter(target, failing(target)(f))

  private def builtIn(tpe: Type): Option[Converter] =
    tpe.classSymbol.flatMap {
      case StringSym     => Some(new Converter("String", s => s))
      case IntSym        => Some(number("Int", java.lang.Integer.parseInt))
      case LongSym       => Some(number("Long", java.lang.Long.parseLong))
      case ShortSym      => Some(number("Short", java.lang.Short.parseShort))
      case ByteSym       => Some(number("Byte", java.lang.Byte.parseByte))
      case DoubleSym     => Some(number("Double", java.lang.Double.parseDouble))
      case FloatSym      => Some(number("Float", java.lang.Float.parseFloat))
      case BigIntSym     => Some(number("BigInt", s => BigInt(s)))
      case BigDecimalSym => Some(number("BigDecimal", s => BigDecimal(s)))
      case UuidSym       => Some(number("UUID", s => if s.length == 36 then UUID.fromString(s) else throw new IllegalArgumentException(s)))
      case BooleanSym =>
        Some(new Converter("Boolean", s => if s.equalsIgnoreCase("true") then true else if s.equalsIgnoreCase("false") then false else throw new ConversionFailure(s, "Boolean", null)))
      case CharSym => Some(new Converter("Char", s => if s.length == 1 then s.charAt(0) else throw new ConversionFailure(s, "Char", null)))
      case _       => None
    }

  /** 7.2's third rule, through Reflection: the class must be described. */
  private def described(tpe: Type): Option[Converter] =
    tpe.classSymbol.flatMap(registry.bySymbol).flatMap { d =>
      val name = d.name
      def stringParameter(e: Executable): Boolean = e.parameters.size == 1 && is(e.parameters.head.tpe, StringSym) && e.visibility == Visibility.Public
      def companionMethod(method: String): Option[Converter] =
        d.companion.flatMap { o =>
          o.methodsNamed(method).find(stringParameter).map { m =>
            val target = o.instance
            new Converter(s"$name.$method", failing(name)(s => m.asInstanceOf[Method[Any]].invoke(target, s)))
          }
        }
      val constructor = d.constructors.find(stringParameter).map(c => new Converter(s"new $name(String)", failing(name)(s => c.newInstance(s))))
      val cases = d match
        case e: EnumDescriptor[?] =>
          Some(new Converter(s"$name's cases by name", s => e.valueOf(s).getOrElse(throw new ConversionFailure(s, name, null))))
        case _ => None
      val isEnum = d.kind == ClassKind.Enum || d.kind == ClassKind.JavaEnum
      if isEnum then companionMethod("fromString").orElse(companionMethod("valueOf")).orElse(cases).orElse(companionMethod("parse"))
      else constructor.orElse(companionMethod("valueOf")).orElse(companionMethod("fromString")).orElse(companionMethod("parse"))
    }
