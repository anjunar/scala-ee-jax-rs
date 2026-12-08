package com.anjunar.scalaee.rs.bench.size

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** B-RS6 and B-RS8, the baseline: a program that prints a line and completes a Future, nothing of this project's. */
object Main:
  def main(args: Array[String]): Unit = Future("baseline").foreach(println)
