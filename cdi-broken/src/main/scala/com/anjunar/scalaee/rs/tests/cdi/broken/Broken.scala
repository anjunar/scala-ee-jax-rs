package com.anjunar.scalaee.rs.tests.cdi.broken

import com.anjunar.scalaee.rs.{GET, Path, PathParam}

// A deployment that is wrong on purpose (docs/ARCHITECTURE.md 12.3, 18.2 RS4): a resource method whose @PathParam names
// no variable of its template. `cdiValidate` must fail the build with it as a CDI deployment problem.

@Path("broken/{id}")
class Broken:
  @GET def read(@PathParam("missing") missing: String): String = missing
