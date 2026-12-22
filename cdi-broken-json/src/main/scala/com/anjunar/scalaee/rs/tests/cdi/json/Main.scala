package com.anjunar.scalaee.rs.tests.cdi.json

import com.anjunar.scalaee.cdi.inject.{Produces, Singleton}
import com.anjunar.scalaee.cdi.runtime.{Level, Validation}
import com.anjunar.scalaee.json.mapper.JsonMapper
import com.anjunar.scalaee.json.mapper.cdi.{JsonMapperCustomizer, JsonMapperExtension}
import com.anjunar.scalaee.json.mapper.spi.AccessControl
import com.anjunar.scalaee.reflection.{ClassDescriptor, Reflection}
import com.anjunar.scalaee.rs.cdi.RestCdiExtension
import com.anjunar.scalaee.rs.json.mapper.cdi.JsonMapperRestExtension
import com.anjunar.scalaee.servlet.cdi.ServletCdiExtension

// The ways an application gives the mapper its settings, each in a validation bootstrap of its own: what
// scala-ee-jax-rs-json-mapper-cdi can make without the container, and what it cannot, which it says in one line and
// then reports nothing of. No class here has a bean defining annotation, so that `cdiValidate` of this project has
// Cards.scala's beans alone.

/** An own mapper, by a producer that has the access control injected. */
class OwnMapper:
  @Produces @Singleton def mapper(access: AccessControl): JsonMapper =
    val builder = JsonMapper.builder.access(access)
    new Codecs().customize(builder)
    builder.build()

/** An own mapper in a property of an object of the application. */
class OwnMapperValue:
  @Produces @Singleton val mapper: JsonMapper =
    val builder = JsonMapper.builder.access(AccessControl.permitAll)
    new Codecs().customize(builder)
    builder.build()

/** An own mapper that takes what only the container has. */
class DeskMapper:
  @Produces @Singleton def mapper(desk: Desk): JsonMapper = JsonMapper.permitAll

/** A customizer with a dependency. */
class DeskCodecs(desk: Desk) extends JsonMapperCustomizer:
  def customize(builder: JsonMapper.Builder): Unit = ()

/** A customizer that fails outside the application. */
class FailingCodecs extends JsonMapperCustomizer:
  def customize(builder: JsonMapper.Builder): Unit = throw new IllegalStateException("no configuration here")

object Main:
  private def d[T](using t: com.anjunar.scalaee.reflection.TypeToken[T]): ClassDescriptor[?] = Reflection.registry.bySymbol(t.tpe.classSymbol.get).get

  def main(args: Array[String]): Unit =
    validate("mapper-bean", d[Codecs])
    validate("own-mapper", d[OwnMapper])
    validate("own-mapper-property", d[OwnMapperValue])
    validate("own-mapper-injected", d[DeskMapper])
    validate("customizer-injected", d[Codecs], d[DeskCodecs])
    validate("customizer-fails", d[FailingCodecs])

  private def validate(name: String, beans: ClassDescriptor[?]*): Unit =
    println(s"=== $name")
    val json    = JsonMapperRestExtension()
    val rest    = new RestCdiExtension
    val classes = Seq(d[Beans]) ++ beans
    val result  = Validation.runSelected(Level.Deployment, classes, Seq(new ServletCdiExtension, rest, JsonMapperExtension(), json))
    result.diagnostics.foreach(d => println(s"  ${d.render}"))
    println(s"  not checked: ${json.notChecked.getOrElse("no")}")
    println(s"  left out: ${rest.skippedInValidation.size}")
