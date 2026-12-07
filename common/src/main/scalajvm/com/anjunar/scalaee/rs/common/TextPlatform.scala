package com.anjunar.scalaee.rs.common

import java.nio.charset.StandardCharsets.UTF_8

/** UTF-8 on the JVM: the JDK's own encoder (docs/ARCHITECTURE.md 7.3, C69). */
private[common] object TextPlatform:
  def encode(text: String): Array[Byte] = text.getBytes(UTF_8)

  def decode(bytes: Array[Byte], offset: Int, length: Int): String = new String(bytes, offset, length, UTF_8)
