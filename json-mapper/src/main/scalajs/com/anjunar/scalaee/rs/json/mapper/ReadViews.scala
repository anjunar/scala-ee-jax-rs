package com.anjunar.scalaee.rs.json.mapper

import scala.scalajs.js
import scala.scalajs.js.annotation.JSGlobal

/** The view each object a client read was read under (F-ER-1), by the object's identity and without keeping it alive:
  * on JavaScript and WebAssembly the platform's `WeakMap`.
  */
private[mapper] final class ReadViews:
  private val map = new WeakMap[AnyRef, ReadView]()

  def put(value: AnyRef, view: ReadView): Unit =
    val _ = map.set(value, view)

  def get(value: AnyRef): ReadView | Null =
    val found = map.get(value)
    if found.isEmpty then null else found.get

/** The platform's `WeakMap`, which the Scala.js library has no facade for. */
@js.native
@JSGlobal("WeakMap")
private class WeakMap[K <: AnyRef, V] extends js.Object:
  def get(key: K): js.UndefOr[V]        = js.native
  def set(key: K, value: V): this.type = js.native
