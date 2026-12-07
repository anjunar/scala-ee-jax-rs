package com.anjunar.scalaee.rs.rs0.exp5

import scala.scalajs.js

object Platform:
  private def fs: js.Dynamic = js.Dynamic.global.require("fs")
  val name: String = "Node.js"
  def arguments(main: Array[String]): Seq[String]  = js.Dynamic.global.process.argv.asInstanceOf[js.Array[String]].toSeq.drop(2)
  def find(candidates: Seq[String]): Option[String] = candidates.find(p => fs.existsSync(p).asInstanceOf[Boolean])
  def readFile(path: String): String                = fs.readFileSync(path, "utf8").asInstanceOf[String]
