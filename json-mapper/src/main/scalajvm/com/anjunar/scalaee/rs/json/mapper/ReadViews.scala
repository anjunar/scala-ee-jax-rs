package com.anjunar.scalaee.rs.json.mapper

import java.lang.ref.{ReferenceQueue, WeakReference}

/** The view each object a client read was read under (F-ER-1), by the object's identity and without keeping it alive:
  * on the JVM and in a native image weak references, a key cleared with its object and removed at the next use.
  */
private[mapper] final class ReadViews:
  private val queue = new ReferenceQueue[AnyRef]
  private val map   = new java.util.HashMap[Key, ReadView]

  private final class Key(referent: AnyRef, registered: Boolean)
      extends WeakReference[AnyRef](referent, if registered then queue else null):
    private val hash: Int          = System.identityHashCode(referent)
    override def hashCode: Int     = hash
    override def equals(other: Any): Boolean = other match
      case k: Key =>
        (this eq k) || {
          val a = this.get()
          a != null && (a eq k.get())
        }
      case _ => false

  private def expunge(): Unit =
    var r = queue.poll()
    while r != null do
      map.remove(r)
      r = queue.poll()

  def put(value: AnyRef, view: ReadView): Unit = synchronized {
    expunge()
    val _ = map.put(new Key(value, true), view)
  }

  def get(value: AnyRef): ReadView | Null = synchronized {
    expunge()
    map.get(new Key(value, false))
  }
