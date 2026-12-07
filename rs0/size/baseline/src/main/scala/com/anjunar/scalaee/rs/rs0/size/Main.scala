package com.anjunar.scalaee.rs.rs0.size

import scala.concurrent.Future
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** B-RS8, the baseline: a program that prints a line and completes a Future, nothing of the client. */
object Main:
  def main(args: Array[String]): Unit = Future("baseline").foreach(println)
