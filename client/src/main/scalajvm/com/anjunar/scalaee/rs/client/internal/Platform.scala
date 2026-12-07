package com.anjunar.scalaee.rs.client.internal

import com.anjunar.scalaee.rs.client.engine.JdkEngine
import com.anjunar.scalaee.rs.client.spi.ClientEngine

/** What differs by platform (11.5): on the JVM and in a native image, the JDK's client. */
object Platform:
  val name: String       = "jvm"
  val isBrowser: Boolean = false

  def defaultEngine(): ClientEngine = new JdkEngine()
