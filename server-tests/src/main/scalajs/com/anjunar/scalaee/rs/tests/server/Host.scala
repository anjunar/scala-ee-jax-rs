package com.anjunar.scalaee.rs.tests.server

import scala.scalajs.js

/** What the program needs of its host: Node.js, as a script (JavaScript) and as an ES module (WebAssembly), where
  * `require` is not defined and `process.getBuiltinModule` is.
  */
object Host:
  val name: String = "Node.js"

  private def fs: js.Dynamic = js.Dynamic.global.process.getBuiltinModule("fs")

  def arguments(main: Array[String]): Seq[String] = js.Dynamic.global.process.argv.asInstanceOf[js.Array[String]].toSeq.drop(2)

  def find(candidates: Seq[String]): Option[String] = candidates.find(p => fs.existsSync(p).asInstanceOf[Boolean])

  def readFile(path: String): String = fs.readFileSync(path, "utf8").asInstanceOf[String]

  def nanoTime(): Long = System.nanoTime()

  /** Node.js counts no allocation per thread (B-RS4). */
  def allocatedBytes(): Long = -1L
