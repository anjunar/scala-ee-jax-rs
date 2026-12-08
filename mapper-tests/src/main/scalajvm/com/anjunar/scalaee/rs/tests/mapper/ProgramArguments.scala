package com.anjunar.scalaee.rs.tests.mapper

/** The program's arguments. */
private[mapper] object ProgramArguments:
  def of(main: Array[String]): Seq[String] = main.toSeq
