package com.anjunar.scalaee.rs.rs0.exp5

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Paths}

object Platform:
  val name: String = "the JVM"
  def arguments(main: Array[String]): Seq[String]  = main.toSeq
  def find(candidates: Seq[String]): Option[String] = candidates.find(p => Files.isRegularFile(Paths.get(p)))
  def readFile(path: String): String                = new String(Files.readAllBytes(Paths.get(path)), UTF_8)
