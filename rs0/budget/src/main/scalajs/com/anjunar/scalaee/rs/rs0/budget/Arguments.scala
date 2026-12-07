package com.anjunar.scalaee.rs.rs0.budget

import scala.scalajs.js

/** The program's arguments: Node.js's, since a Scala.js main receives none. */
object Arguments:
  def of(main: Array[String]): Seq[String] =
    js.Dynamic.global.process.argv.asInstanceOf[js.Array[String]].toSeq.drop(2)
