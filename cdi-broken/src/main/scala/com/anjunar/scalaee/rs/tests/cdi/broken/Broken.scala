package com.anjunar.scalaee.rs.tests.cdi.broken

import com.anjunar.scalaee.cdi.context.Dependent
import com.anjunar.scalaee.rs.{GET, Path, PathParam}
import com.anjunar.scalaee.rs.client.DeferredCalls
import com.anjunar.scalaee.rs.core.{Context, UriInfo}

// A deployment that is wrong on purpose (docs/ARCHITECTURE.md 12.3, 18.2 RS4): a resource method whose @PathParam names
// no variable of its template. `cdiValidate` must fail the build with it as a CDI deployment problem. Since 1.1
// (A-RS10) also a contract whose calls a bean asks for, with a parameter a client cannot fill. Since 1.1.1 a contract
// whose parameter only a customizer's converter writes, which the validation must not report: it makes no customizer.

@Path("broken/{id}")
class Broken:
  @GET def read(@PathParam("missing") missing: String): String = missing

@Path("wrong")
trait WrongContract:
  @GET def where(@Context uri: UriInfo): String

@Dependent
class UsesWrong(val calls: DeferredCalls[WrongContract])

@Path("tuner")
trait TunerContract:
  @GET @Path("{tone}") def tune(@PathParam("tone") tone: Tone): String

@Dependent
class UsesTuner(val calls: DeferredCalls[TunerContract])
