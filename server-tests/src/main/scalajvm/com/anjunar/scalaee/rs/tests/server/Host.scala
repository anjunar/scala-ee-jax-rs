package com.anjunar.scalaee.rs.tests.server

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Paths}

/** What the program needs of its host: HotSpot and the native image. */
object Host:
  // GraalVM sets this property in an image, at build time and at run time ("runtime").
  val name: String = if System.getProperty("org.graalvm.nativeimage.imagecode") == "runtime" then "a native image" else "HotSpot"

  def arguments(main: Array[String]): Seq[String] = main.toSeq

  def find(candidates: Seq[String]): Option[String] = candidates.find(p => Files.isRegularFile(Paths.get(p)))

  def readFile(path: String): String = new String(Files.readAllBytes(Paths.get(path)), UTF_8)

  def nanoTime(): Long = System.nanoTime()
