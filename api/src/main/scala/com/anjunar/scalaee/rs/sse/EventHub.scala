package com.anjunar.scalaee.rs.sse

import scala.collection.mutable
import scala.util.control.NonFatal

/** Sends each published event to every stream that is open at that moment: what a resource class returns to tell all its
  * clients what happened (docs/ARCHITECTURE.md 8.6; since 1.2). One hub belongs to one process: an application on
  * several servers publishes on each of them.
  *
  * {{{
  * val hub = new EventHub[TaskChange](keep = 100)
  *
  * def changes(@HeaderParam("Last-Event-ID") last: Option[String]): EventStream[TaskChange] = hub.eventsAfter(last)
  *
  * hub.publish(TaskChange.Added(task))
  * }}}
  *
  * Every event gets an id of the hub's. `keep` is how many of the last events are kept for a client that comes back
  * after its connection was cut: [[eventsAfter]] sends it what it missed first. `publish` may be called from any thread,
  * and every stream gets the events in the order they were published.
  *
  * An application that stops does not close its hubs: a closed hub ends its streams, and a client does not come back to
  * a stream that ended.
  */
final class EventHub[T] private[rs] (keep: Int, epoch: String):
  /** @param keep how many of the last events are kept for [[eventsAfter]] */
  def this(keep: Int = 0) = this(keep, java.lang.Long.toString(System.currentTimeMillis, 36))

  private val streams       = mutable.LinkedHashSet.empty[Opened]
  private val kept          = mutable.Queue.empty[SseEvent[T]]
  private var number: Long  = 0
  private var over: Boolean = false

  /** Sends an event to every open stream. Nothing happens after [[close]]. */
  def publish(data: T): Unit = publish(data, None)

  /** The same with the event's name, for a browser's `EventSource`. */
  def publish(data: T, name: Option[String]): Unit =
    val all = synchronized:
      if over then Nil
      else
        number += 1
        val event = SseEvent(data, Some(idOf(number)), name)
        if keep > 0 then
          kept.enqueue(event)
          if kept.size > keep then kept.dequeue()
        streams.foreach(_.waiting.enqueue(event))
        streams.toList
    all.foreach(_.deliver())

  /** What is published from now on. */
  def events: EventStream[T] = eventsAfter(None)

  /** What was published after the event with the id `last`, then what is published from now on. Where `last` is `None`,
    * as [[events]]. Where the hub no longer has everything after it, the process was started again or more than `keep`
    * events have gone by, `missed` is sent first if it is given: an event that tells the reader to load its state again.
    */
  def eventsAfter(last: Option[String], missed: Option[T] = None): EventStream[T] = reader => open(reader, last, missed)

  /** The id of the last event published, for [[eventsAfter]]: a page that is rendered with it, and opens its stream
    * after it, misses nothing in between.
    */
  def lastId: String = synchronized(idOf(number))

  /** How many streams are open. */
  def readers: Int = synchronized(streams.size)

  /** Ends every stream and those opened later: their clients do not come back. */
  def close(): Unit =
    val all = synchronized:
      over = true
      kept.clear()
      streams.foreach(_.waiting.enqueue(null))
      streams.toList
    all.foreach(_.deliver())

  private def idOf(n: Long): String = s"$epoch-$n"

  private def open(reader: EventReader[T], last: Option[String], missed: Option[T]): AutoCloseable =
    val opened = new Opened(reader)
    synchronized:
      for id <- last do
        val seen = if id.startsWith(epoch + "-") then id.substring(epoch.length + 1).toLongOption.getOrElse(-1L) else -1L
        if seen >= number - kept.size && seen <= number then opened.waiting ++= kept.takeRight((number - seen).toInt)
        else missed.foreach(m => opened.waiting.enqueue(SseEvent(m, Some(idOf(number)))))
      if opened.waiting.isEmpty then opened.waiting.enqueue(new EventHub.Position(idOf(number)))
      if over then opened.waiting.enqueue(null)
      streams += opened
    opened.deliver()
    opened

  /** One open stream. What it has to be told waits in `waiting`, guarded by the hub, `null` for the end; one thread at a
    * time tells it, outside the lock, so that a slow reader holds up neither the hub nor the others' order.
    */
  private final class Opened(reader: EventReader[T]) extends AutoCloseable:
    val waiting: mutable.Queue[SseEvent[T] | EventHub.Position | Null] = mutable.Queue.empty
    private var telling: Boolean                                       = false

    def deliver(): Unit =
      var go = EventHub.this.synchronized:
        val first = !telling && waiting.nonEmpty
        if first then telling = true
        first
      while go do
        val next = EventHub.this.synchronized(if waiting.isEmpty then EventHub.Nothing else waiting.dequeue())
        next match
          case EventHub.Nothing =>
            go = EventHub.this.synchronized:
              telling = waiting.nonEmpty
              telling
          case null =>
            close()
            guarded(reader.onEnd())
          case p: EventHub.Position => guarded(reader.onPosition(p.id))
          case event: SseEvent[?]   => guarded(reader.onEvent(event.asInstanceOf[SseEvent[T]]))

    /** A reader that throws is ended with what it threw; the hub and its other readers go on. */
    private def guarded(tell: => Unit): Unit =
      try tell
      catch
        case NonFatal(e) =>
          close()
          reader.onError(e)

    def close(): Unit = EventHub.this.synchronized:
      waiting.clear()
      streams -= this

object EventHub:
  /** Nothing waits. */
  private object Nothing

  /** Where a stream stands that begins with no event: a client that is cut off before the first one comes back with it. */
  private final class Position(val id: String)
