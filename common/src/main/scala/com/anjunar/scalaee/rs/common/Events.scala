package com.anjunar.scalaee.rs.common

import java.io.ByteArrayOutputStream

import scala.concurrent.Future

import com.anjunar.scalaee.reflection.{Annotation, Type}

// The text of server-sent events (docs/ARCHITECTURE.md 8.6, 11.8; the HTML standard's `text/event-stream`), written by
// the server and read by the client; on bytes, since a line's end is a byte of its own in UTF-8.

/** A response filter that also has something to do before each event of a stream is written, as it has for an entity
  * (since 1.2): the JSON mapper's feature, whose access control may wait for its facts (12.4). The event is written once
  * the future has completed.
  */
trait EventPreparation:
  def prepareEvent(data: Any, tpe: Type, annotations: Seq[Annotation]): Future[Unit]

object EventText:
  /** The first line of a stream, a comment that other readers skip: how long the server is silent at most, so that this
    * family's client knows when a connection is dead that nobody closed.
    */
  def announcement(silenceMillis: Long): Array[Byte] = Text.encode(s": $Announced$silenceMillis\n\n")

  /** What the comment of [[announcement]] says; `None` for any other comment. */
  def announced(comment: String): Option[Long] =
    if comment.startsWith(Announced) then comment.substring(Announced.length).toLongOption.filter(_ > 0) else None

  private final val Announced = "silence at most "

  /** Sent where nothing else is, so that a dead connection is noticed and a proxy does not close a silent one. */
  val Heartbeat: Array[Byte] = Text.encode(":\n\n")

  /** An id without an event, which a reader keeps as that of the last. */
  def position(id: String): Array[Byte] = Text.encode(s"id: $id\n\n")

  /** An event; each line of `data` becomes a `data:` line of its own. */
  def event(id: Option[String], name: Option[String], data: Array[Byte]): Array[Byte] =
    val out = new BodyOutput(data.length + 32)
    id.foreach(v => out.writeText(s"id: $v\n"))
    name.filter(_.nonEmpty).foreach(v => out.writeText(s"event: $v\n"))
    var from = 0
    var i    = 0
    def line(): Unit =
      out.write(DataField, 0, DataField.length)
      out.write(data, from, i - from)
      out.write('\n')
    while i < data.length do
      val b = data(i)
      if b == '\n' || b == '\r' then
        line()
        if b == '\r' && i + 1 < data.length && data(i + 1) == '\n' then i += 1
        from = i + 1
      i += 1
    line()
    out.write('\n')
    out.bytes

  private val DataField: Array[Byte] = Text.encode("data: ")

/** Reads the text of events as its pieces arrive, as the HTML standard has it (9.2.6): a line ends with LF, CR or both,
  * an event with an empty line; an event without data is none; the id of the last event stays until another comes. An
  * event larger than `limit` bytes, where it is above 0, throws an [[EventParser.TooLarge]].
  */
final class EventParser(limit: Long, listener: EventParser.Listener):
  private val line                    = new BodyOutput(256)
  private val data                    = new BodyOutput(256)
  private var hasData: Boolean        = false
  private var name: String            = ""
  private var id: String | Null       = null
  private var afterReturn: Boolean    = false
  private var first: Boolean          = true

  def read(bytes: Array[Byte]): Unit =
    var from = 0
    var i    = 0
    while i < bytes.length do
      val b = bytes(i)
      if b == '\n' && afterReturn then
        // The second half of a CRLF, whose first ended the line.
        afterReturn = false
        from = i + 1
      else
        afterReturn = b == '\r'
        if b == '\n' || b == '\r' then
          line.write(bytes, from, i - from)
          from = i + 1
          ended()
      i += 1
    line.write(bytes, from, bytes.length - from)
    if limit > 0 && line.size + data.size > limit then throw new EventParser.TooLarge(limit)

  private def ended(): Unit =
    val raw    = line.toByteArray
    val marked = first && raw.length >= 3 && raw(0) == 0xef.toByte && raw(1) == 0xbb.toByte && raw(2) == 0xbf.toByte
    val start  = if marked then 3 else 0
    line.reset()
    first = false
    if raw.length == start then dispatch()
    else
      val colon = raw.indexOf(':'.toByte, start)
      if colon == start then listener.comment(text(raw, start + 1))
      else
        val field = Text.decode(raw, start, (if colon < 0 then raw.length else colon) - start, null)
        val value = if colon < 0 then raw.length else if colon + 1 < raw.length && raw(colon + 1) == ' ' then colon + 2 else colon + 1
        field match
          case "data" =>
            if hasData then data.write('\n')
            hasData = true
            data.write(raw, value, raw.length - value)
            if limit > 0 && data.size > limit then throw new EventParser.TooLarge(limit)
          case "event" => name = Text.decode(raw, value, raw.length - value, null)
          case "id" =>
            val v = Text.decode(raw, value, raw.length - value, null)
            if v.indexOf(0) < 0 then id = v
          case "retry" =>
            val v = Text.decode(raw, value, raw.length - value, null)
            if v.nonEmpty && v.forall(c => c >= '0' && c <= '9') then v.toLongOption.foreach(listener.retry)
          case _ =>

  /** A comment's text without the one space that may follow the colon. */
  private def text(raw: Array[Byte], from: Int): String =
    val at = if from < raw.length && raw(from) == ' ' then from + 1 else from
    Text.decode(raw, at, raw.length - at, null)

  private def dispatch(): Unit =
    val seen  = id
    id = null
    if seen != null then listener.lastId(seen.nn)
    val event = hasData
    val bytes = data.toByteArray
    val n     = name
    data.reset()
    hasData = false
    name = ""
    if event then listener.event(bytes, Option(seen), if n.isEmpty then None else Some(n))

object EventParser:
  trait Listener:
    def event(data: Array[Byte], id: Option[String], name: Option[String]): Unit

    /** The id to come back with, `Last-Event-ID`; an empty one takes the last away. */
    def lastId(id: String): Unit
    def retry(millis: Long): Unit
    def comment(text: String): Unit

  final class TooLarge(limit: Long) extends java.io.IOException(s"an event passes the limit of $limit bytes")
