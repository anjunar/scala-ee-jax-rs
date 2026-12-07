package com.anjunar.scalaee.rs.common

import java.io.{InputStream, OutputStream}

import scala.collection.mutable
import scala.concurrent.Future
import scala.util.control.NonFatal

import com.anjunar.scalaee.reflection.{Annotation, Type}
import com.anjunar.scalaee.rs.core.{MediaType, MultivaluedMap}
import com.anjunar.scalaee.rs.ext.*

// The reader chain and the writer chain (docs/ARCHITECTURE.md 7.3, 7.4, 8.2), the same on both sides: the
// interceptors by ascending priority, then one provider, chosen when the chain reaches it by the type, the annotations
// and the media type the interceptors left. A member of the writer chain is synchronous or waits; the arrays hold one
// of the two at each place, the other null, so that no member's type is tested.

/** The properties of a request or a call, as an interceptor sees them. */
trait ChainProperties:
  protected def properties: mutable.Map[String, Any]
  def property(name: String): Option[Any]         = properties.get(name)
  def setProperty(name: String, value: Any): Unit = properties(name) = value
  def removeProperty(name: String): Unit          = properties.remove(name)
  def propertyNames: Seq[String]                  = properties.keys.toSeq

/** One entity read through the reader interceptors and a reader. `missing` makes the side's failure where no reader
  * takes the entity: 415 on the server, a `ProcessingException` on the client.
  */
final class ReaderChain(
    interceptors: Array[ReaderInterceptor],
    providers: EntityProviders,
    var tpe: Type,
    var annotations: Seq[Annotation],
    var mediaType: MediaType,
    val headers: MultivaluedMap[String, String],
    var inputStream: InputStream,
    protected val properties: mutable.Map[String, Any],
    missing: (Type, MediaType) => Throwable
) extends ReaderInterceptorContext, ChainProperties:
  private var next = 0

  /** The candidates of the type the chain began with, found at deployment; others are looked up. */
  private var known: Candidates | Null = null
  private var knownType: Type | Null   = null

  def withCandidates(candidates: Candidates): this.type =
    known = candidates
    knownType = tpe
    this

  /** Runs the chain: the entity. */
  def read(): Any =
    next = 0
    proceed()

  def proceed(): Any =
    if next < interceptors.length then
      val i = interceptors(next)
      next += 1
      i.aroundReadFrom(this)
    else
      val reader =
        if known != null && (knownType eq tpe) then providers.reader(known.nn, tpe, annotations, mediaType)
        else providers.reader(tpe, annotations, mediaType)
      if reader == null then throw missing(tpe, mediaType)
      reader.asInstanceOf[MessageBodyReader[Any]].readFrom(tpe, annotations, mediaType, headers, inputStream)

/** One entity written through the writer interceptors and a writer. A chain without a member that waits runs with
  * [[write]]; one with such a member with [[writeWaiting]], by the rule of 8.2: up to its last waiting member in the
  * waiting form, a synchronous member before that one waiting inside its `proceed()` through `block`, which only a
  * platform that blocks can give.
  */
final class WriterChain(
    sync: Array[WriterInterceptor | Null],
    waiting: Array[AsyncWriterInterceptor | Null],
    lastWaiting: Int,
    providers: EntityProviders,
    var entity: Any,
    var tpe: Type,
    var annotations: Seq[Annotation],
    var mediaType: MediaType,
    val headers: MultivaluedMap[String, String],
    var outputStream: OutputStream,
    protected val properties: mutable.Map[String, Any],
    missing: (Type, MediaType) => Throwable,
    block: Future[Unit] => Unit
) extends WriterInterceptorContext, ChainProperties:
  /** The next member to run in the synchronous form. */
  private var position = 0

  private var known: Candidates | Null = null
  private var knownType: Type | Null   = null

  def withCandidates(candidates: Candidates): this.type =
    known = candidates
    knownType = tpe
    this

  /** Runs a chain in which no member waits. */
  def write(): Unit =
    position = 0
    runNow()

  /** Runs a chain with members that wait. */
  def writeWaiting(): Future[Unit] = runWaiting(0)

  def proceed(): Unit =
    if position > lastWaiting then runNow() else block(runWaiting(position))

  private def runNow(): Unit =
    if position == sync.length then writeEntity()
    else
      val i = position
      position += 1
      sync(i).nn.aroundWriteTo(this)

  private def runWaiting(from: Int): Future[Unit] =
    try
      if from > lastWaiting then
        position = from
        runNow()
        Future.unit
      else
        val w = waiting(from)
        if w != null then w.aroundWriteTo(new WaitingView(from))
        else
          position = from + 1
          sync(from).nn.aroundWriteTo(this)
          Future.unit
    catch case NonFatal(e) => Future.failed(e)

  private def writeEntity(): Unit =
    val writer =
      if known != null && (knownType eq tpe) then providers.writer(known.nn, tpe, annotations, mediaType)
      else providers.writer(tpe, annotations, mediaType)
    if writer == null then throw missing(tpe, mediaType)
    writer.asInstanceOf[MessageBodyWriter[Any]].writeTo(entity, tpe, annotations, mediaType, headers, outputStream)

  /** What a waiting member at `at` sees: the chain's state, and the rest of the chain behind `proceed()`. */
  private final class WaitingView(at: Int) extends AsyncWriterInterceptorContext:
    def proceed(): Future[Unit] = runWaiting(at + 1)

    def entity: Any                                  = WriterChain.this.entity
    def entity_=(value: Any): Unit                   = WriterChain.this.entity = value
    def outputStream: OutputStream                   = WriterChain.this.outputStream
    def outputStream_=(value: OutputStream): Unit    = WriterChain.this.outputStream = value
    def headers: MultivaluedMap[String, String]      = WriterChain.this.headers
    def tpe: Type                                    = WriterChain.this.tpe
    def tpe_=(value: Type): Unit                     = WriterChain.this.tpe = value
    def annotations: Seq[Annotation]                 = WriterChain.this.annotations
    def annotations_=(value: Seq[Annotation]): Unit  = WriterChain.this.annotations = value
    def mediaType: MediaType                         = WriterChain.this.mediaType
    def mediaType_=(value: MediaType): Unit          = WriterChain.this.mediaType = value
    def property(name: String): Option[Any]          = WriterChain.this.property(name)
    def setProperty(name: String, value: Any): Unit  = WriterChain.this.setProperty(name, value)
    def removeProperty(name: String): Unit           = WriterChain.this.removeProperty(name)
    def propertyNames: Seq[String]                   = WriterChain.this.propertyNames

object WriterChain:
  /** The interceptors in the two arrays of a chain, and the index of the last one that waits (-1 for none). */
  final class Members(val sync: Array[WriterInterceptor | Null], val waiting: Array[AsyncWriterInterceptor | Null], val lastWaiting: Int):
    def isEmpty: Boolean = sync.length == 0

  /** Splits interceptors, already in their order, into the two forms. */
  def members(interceptors: Seq[AnyRef]): Members =
    val sync    = new Array[WriterInterceptor | Null](interceptors.size)
    val waiting = new Array[AsyncWriterInterceptor | Null](interceptors.size)
    var last    = -1
    for (p, i) <- interceptors.zipWithIndex do
      p match
        case a: AsyncWriterInterceptor =>
          waiting(i) = a
          last = i
        case s: WriterInterceptor => sync(i) = s
        case other                => throw new IllegalArgumentException(s"${other.getClass.getName} is not a writer interceptor")
    new Members(sync, waiting, last)

  val NoMembers: Members = new Members(Array.empty, Array.empty, -1)
