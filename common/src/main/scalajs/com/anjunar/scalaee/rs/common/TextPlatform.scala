package com.anjunar.scalaee.rs.common

import scala.scalajs.js
import scala.scalajs.js.typedarray.{Int8Array, Uint8Array, byteArray2Int8Array, int8Array2ByteArray}

/** UTF-8 on Scala.js: the platform's `TextEncoder` and `TextDecoder` with a copy into and out of Scala.js's arrays. The
  * emulated charsets of `getBytes` cost about ten times as much (docs/ARCHITECTURE.md 7.3, C69, B-RS7).
  */
private[common] object TextPlatform:
  private val encoder = js.Dynamic.newInstance(js.Dynamic.global.TextEncoder)()
  private val decoder = js.Dynamic.newInstance(js.Dynamic.global.TextDecoder)("utf-8")

  def encode(text: String): Array[Byte] =
    if text.isEmpty then new Array[Byte](0)
    else
      val u8 = encoder.encode(text).asInstanceOf[Uint8Array]
      int8Array2ByteArray(new Int8Array(u8.buffer, u8.byteOffset, u8.length))

  def decode(bytes: Array[Byte], offset: Int, length: Int): String =
    if length == 0 then ""
    else
      val all = byteArray2Int8Array(bytes)
      val part = if offset == 0 && length == bytes.length then all else all.subarray(offset, offset + length)
      decoder.decode(part).asInstanceOf[String]
