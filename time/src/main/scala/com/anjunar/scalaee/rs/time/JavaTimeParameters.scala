package com.anjunar.scalaee.rs.time

import java.time.{Duration, Instant, LocalDate, LocalDateTime, LocalTime, MonthDay, OffsetDateTime, OffsetTime, Period, Year, YearMonth, ZonedDateTime}

import com.anjunar.scalaee.reflection.{Annotation, SymbolId, Type, TypeToken}
import com.anjunar.scalaee.rs.ext.{ParamConverter, ParamConverterProvider}

// scala-ee-jax-rs-time (docs/ARCHITECTURE.md 7.2, A-RS4): parameters of the java.time types, on the server and in the
// client's proxies, on the JVM and, through scala-java-time, on Scala.js, where an application that converts zones adds
// the time-zone database (scala-java-time-tzdb), as the JSON mapper's -time module has it. A module of its own, so that
// the server does not bring scala-java-time to every application on Scala.js.
//
//   RestApplication.builder.discover().register(JavaTimeParameters)
//   ClientBuilder.newBuilder().register(JavaTimeParameters)
//   @Provider class TimeParameters extends JavaTimeParameters   // discovered, or a bean under CDI

/** The converters of the java.time types, in the ISO 8601 forms that their `parse` reads and their `toString` writes:
  * `Instant`, `OffsetDateTime`, `ZonedDateTime`, `LocalDateTime`, `LocalDate`, `LocalTime`, `OffsetTime`, `Duration`,
  * `Period`, `YearMonth`, `Year` and `MonthDay`, each also inside `Option`, the collections and `java.util.Optional`
  * (7.2, rule 4). A value that does not parse is 404 for a path, query or matrix parameter and 400 for the others, with
  * the parameter's name (7.2). Since 1.1.
  */
class JavaTimeParameters extends ParamConverterProvider:
  def getConverter(tpe: Type, annotations: Seq[Annotation]): Option[ParamConverter[?]] =
    tpe.classSymbol.flatMap(JavaTimeParameters.converters.get)

object JavaTimeParameters extends JavaTimeParameters:
  /** One type's converter: `parse` and `toString`. */
  private final class Iso[T](read: String => T) extends ParamConverter[T]:
    def fromString(value: String): T = read(value)
    def toString(value: T): String   = value.toString

  private def sym[T](using t: TypeToken[T]): SymbolId = t.tpe.classSymbol.getOrElse(sys.error("no class symbol: " + t.tpe.show))

  private val converters: Map[SymbolId, ParamConverter[?]] = Map(
    sym[Instant]        -> new Iso(s => Instant.parse(s)),
    sym[OffsetDateTime] -> new Iso(s => OffsetDateTime.parse(s)),
    sym[ZonedDateTime]  -> new Iso(s => ZonedDateTime.parse(s)),
    sym[LocalDateTime]  -> new Iso(s => LocalDateTime.parse(s)),
    sym[LocalDate]      -> new Iso(s => LocalDate.parse(s)),
    sym[LocalTime]      -> new Iso(s => LocalTime.parse(s)),
    sym[OffsetTime]     -> new Iso(s => OffsetTime.parse(s)),
    sym[Duration]       -> new Iso(s => Duration.parse(s)),
    sym[Period]         -> new Iso(s => Period.parse(s)),
    sym[YearMonth]      -> new Iso(s => YearMonth.parse(s)),
    sym[Year]           -> new Iso(s => Year.parse(s)),
    sym[MonthDay]       -> new Iso(s => MonthDay.parse(s))
  )
