package com.anjunar.scalaee.rs.tests.mapper

import scala.scalajs.js

/** The program's arguments: Node.js's own, since a Scala.js main gets none. */
private[mapper] object ProgramArguments:
  def of(main: Array[String]): Seq[String] = js.Dynamic.global.process.argv.asInstanceOf[js.Array[String]].toSeq.drop(2)
