package com.anjunar.stack.platform.hibernate.search

import com.anjunar.scalaee.rs.{DefaultValue, QueryParam}

/** Stand-in: the platform's search bean, in the form the server takes (pilot/README.md, "moved form"). The
  * application's has `@QueryParam` on `val`s of `java.util.List[String]` and `Int`, which RESTEasy sets by reflection;
  * Scala EE's server sets a bean parameter's annotated `var`s and refuses an annotated `val` at deployment.
  */
class AbstractSearch:
  @QueryParam("sort") var sort: Seq[String] = Nil

  @QueryParam("index") @DefaultValue("0") var index: Int = 0

  @QueryParam("limit") @DefaultValue("10") var limit: Int = 10

  /** The page of `items` this search selects. */
  def page[E](items: Seq[E]): Seq[E] = items.slice(index, index + limit)
