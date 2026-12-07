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

  private lazy val threads: com.sun.management.ThreadMXBean | Null =
    try
      java.lang.management.ManagementFactory.getThreadMXBean match
        case t: com.sun.management.ThreadMXBean if t.isThreadAllocatedMemorySupported && t.isThreadAllocatedMemoryEnabled => t
        case _                                                                                                          => null
    catch case scala.util.control.NonFatal(_) => null

  /** The bytes this thread has allocated so far; -1 where it is not known (B-RS4). */
  def allocatedBytes(): Long =
    val t = threads
    if t == null then -1L
    else
      try t.getCurrentThreadAllocatedBytes
      catch case scala.util.control.NonFatal(_) => -1L
