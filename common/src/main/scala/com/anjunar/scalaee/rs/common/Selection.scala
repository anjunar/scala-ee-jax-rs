package com.anjunar.scalaee.rs.common

import scala.collection.mutable

import com.anjunar.scalaee.annotation.Priority
import com.anjunar.scalaee.reflection.*
import com.anjunar.scalaee.rs.{Consumes, Produces}
import com.anjunar.scalaee.rs.core.{Form, MediaType, StreamingOutput}
import com.anjunar.scalaee.rs.ext.{AsyncMessageBodyReader, MessageBodyReader, MessageBodyWriter}

// The selection of readers and writers (docs/ARCHITECTURE.md 7.3, 11.6), the same on both sides: a type's candidates
// are found once and kept, ordered by the nearness of their `T`; the media type and `isReadable` or `isWriteable`
// decide among them at each call, without an allocation.

/** How near a provider's `T` is to the type it is asked for: the position of `T` among the type's base types, as the
  * compiler linearised them (0 for the class itself). A `T` that says nothing (`Any`, `AnyRef`, `Matchable`, a type
  * parameter) comes after every other; a type whose class the registry does not know is between.
  */
object Nearness:
  /** `T` is not a base type of the type. */
  final val No = -1

  /** The registry does not know the type's class, or the type says nothing: `isReadable` or `isWriteable` decides. */
  final val Unknown = 500

  /** `T` says nothing about the types it takes. */
  final val Top = 1000

  def distance(subject: Type, providerType: Type, lookup: TypeLookup): Int =
    if Types.isTop(providerType) then Top
    else if Types.isTop(subject) then Unknown
    else
      (subject.classSymbol, providerType.classSymbol) match
        case (Some(s), Some(p)) =>
          if s == p then 0
          else
            lookup.typeInfo(s) match
              case Some(c: TypeInfo.ClassInfo) =>
                val i = c.baseTypes.indexWhere(_.classSymbol.contains(p))
                if i >= 0 then i else No
              case _ => Unknown
        case _ => Unknown

/** A reader or a writer as a side holds it: its `T`, the media types its class names with `@Consumes` or `@Produces`
  * (every type where it names none), its priority, whether it is one of the built-in ones, its place among the
  * registrations, and whether it is a reader that waits (8.2).
  */
final class EntityProvider(val instance: AnyRef, val tpe: Type, val types: Array[MediaType], val priority: Int, val builtIn: Boolean, val index: Int, val waits: Boolean = false):
  /** How exactly it names a media type: 2 by the type itself, 1 by its main type with any subtype, 0 by the wildcard, -1 not at all. */
  def specificity(mediaType: MediaType): Int =
    var best = -1
    var i    = 0
    while i < types.length do
      val t = types(i)
      if t.isCompatible(mediaType) then
        val s = if t.isWildcardType then 0 else if t.isWildcardSubtype then 1 else 2
        if s > best then best = s
      i += 1
    best

  def name: String = instance.getClass.getSimpleName.stripSuffix("$")

/** A provider that names its media types itself, where no descriptor of its class could carry `@Consumes` and
  * `@Produces`: an object of this project's JSON modules (7.3). An application's provider is a class with the
  * annotations. Empty is every type.
  */
trait DeclaresMediaTypes:
  def consumes: Seq[MediaType] = Nil
  def produces: Seq[MediaType] = Nil

/** The providers that may handle one type, in the order they are asked, with their distances (ascending). */
final class Candidates(val providers: Array[EntityProvider], val distances: Array[Int]):
  def isEmpty: Boolean = providers.length == 0

  /** Whether one of them is a reader that waits, so that reading may wait (8.2): known at deployment. */
  val waits: Boolean = providers.exists(_.waits)

/** A side's readers and writers: the application's, then the built-in ones (7.3). Immutable once made; the candidates
  * of a type are computed when it is first asked for and kept.
  */
final class EntityProviders private (val readers: Array[EntityProvider], val writers: Array[EntityProvider], val registry: ClassRegistry):
  @volatile private var readerCache = Map.empty[Type, Candidates]
  @volatile private var writerCache = Map.empty[Type, Candidates]

  /** The readers whose `T` the type conforms to: the nearest first, the application's before the built-in ones, then
    * by priority and registration. A built-in provider needs a type the registry knows (`Unknown` excludes it); its
    * `isReadable` does not look again.
    */
  def readersFor(tpe: Type): Candidates =
    readerCache.get(tpe) match
      case Some(c) => c
      case None =>
        val c = EntityProviders.candidates(readers, tpe, registry)
        if readerCache.size < EntityProviders.CacheLimit then readerCache = readerCache.updated(tpe, c)
        c

  /** The writers whose `T` the type conforms to, ordered as [[readersFor]]. */
  def writersFor(tpe: Type): Candidates =
    writerCache.get(tpe) match
      case Some(c) => c
      case None =>
        val c = EntityProviders.candidates(writers, tpe, registry)
        if writerCache.size < EntityProviders.CacheLimit then writerCache = writerCache.updated(tpe, c)
        c

  /** The reader for an entity (Spec 4.2.1): among the candidates that name the media type, the most exactly named
    * first, then by nearness, the application's first, by priority; the first that `isReadable`. Null where none is.
    */
  def reader(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): MessageBodyReader[?] | Null =
    reader(readersFor(tpe), tpe, annotations, mediaType)

  def reader(c: Candidates, tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): MessageBodyReader[?] | Null =
    val p = pick(c, tpe, annotations, mediaType, waiting = false)
    if p == null then null else p.instance.asInstanceOf[MessageBodyReader[?]]

  /** The reader for an entity as [[reader]] chooses it, those that wait among them (8.2): the provider, whose `waits`
    * says which of the two it is.
    */
  def chosenReader(c: Candidates, tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): EntityProvider | Null =
    pick(c, tpe, annotations, mediaType, waiting = true)

  private def pick(c: Candidates, tpe: Type, annotations: Seq[Annotation], mediaType: MediaType, waiting: Boolean): EntityProvider | Null =
    var spec = 2
    while spec >= 0 do
      var i = 0
      while i < c.providers.length do
        val p = c.providers(i)
        if p.specificity(mediaType) == spec then
          if !p.waits then
            if p.instance.asInstanceOf[MessageBodyReader[?]].isReadable(tpe, annotations, mediaType) then return p
          else if waiting && p.instance.asInstanceOf[AsyncMessageBodyReader[?]].isReadable(tpe, annotations, mediaType) then return p
        i += 1
      spec -= 1
    null

  /** The writer for an entity (Spec 4.2.2): the nearest `T` first, then the most exactly named media type, the
    * application's first, by priority; the first that `isWriteable`. Null where none is.
    */
  def writer(tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): MessageBodyWriter[?] | Null =
    writer(writersFor(tpe), tpe, annotations, mediaType)

  def writer(c: Candidates, tpe: Type, annotations: Seq[Annotation], mediaType: MediaType): MessageBodyWriter[?] | Null =
    val n     = c.providers.length
    var start = 0
    while start < n do
      var end = start + 1
      while end < n && c.distances(end) == c.distances(start) do end += 1
      var spec = 2
      while spec >= 0 do
        var i = start
        while i < end do
          val p = c.providers(i)
          if p.specificity(mediaType) == spec then
            val w = p.instance.asInstanceOf[MessageBodyWriter[?]]
            if w.isWriteable(tpe, annotations, mediaType) then return w
          i += 1
        spec -= 1
      start = end
    null

  /** The media types the writers of a type write it in (Spec 3.8, where neither the method nor its class has
    * `@Produces`): each type a candidate names, a concrete one where the writer `isWriteable` in it, a wildcard as it
    * is, since a writer that names one decides by `isWriteable` when it is asked with a concrete type; in the
    * candidates' order, once each.
    */
  def producible(tpe: Type, annotations: Seq[Annotation]): Seq[MediaType] =
    producible(writersFor(tpe), tpe, annotations)

  def producible(c: Candidates, tpe: Type, annotations: Seq[Annotation]): Seq[MediaType] =
    val out = mutable.ArrayBuffer.empty[MediaType]
    for p <- c.providers; t <- p.types do
      if !out.contains(t) && (t.isWildcardType || t.isWildcardSubtype || p.instance.asInstanceOf[MessageBodyWriter[?]].isWriteable(tpe, annotations, t)) then
        out += t
    out.toSeq

  /** Whether the registry knows the class of a type, so that its base types decide nearness. */
  def knows(tpe: Type): Boolean = tpe.classSymbol.exists(s => registry.typeInfo(s).isDefined)

  /** The type an entity is written as (7.5): the type it was given, unless that says nothing or the registry does not
    * know its class; then the value's class decides, where it is one of the built-in types or described.
    */
  def writtenType(value: Any, declared: Type | Null): Type =
    if declared != null && !Types.isTop(declared) && knows(declared) then declared
    else
      val found = EntityProviders.typeOfValue(value, registry)
      if found != null then found else if declared != null then declared else EntityProviders.AnyType

object EntityProviders:
  private final val CacheLimit = 512

  private val Wildcard: Array[MediaType] = Array(MediaType.WILDCARD_TYPE)

  val AnyType: Type             = summon[TypeToken[Any]].tpe
  val StringType: Type          = summon[TypeToken[String]].tpe
  val BytesType: Type           = summon[TypeToken[Array[Byte]]].tpe
  val InputStreamType: Type     = summon[TypeToken[java.io.InputStream]].tpe
  val StreamingOutputType: Type = summon[TypeToken[StreamingOutput]].tpe
  val FormType: Type            = summon[TypeToken[Form]].tpe
  val IntType: Type             = summon[TypeToken[Int]].tpe
  val LongType: Type            = summon[TypeToken[Long]].tpe
  val DoubleType: Type          = summon[TypeToken[Double]].tpe
  val FloatType: Type           = summon[TypeToken[Float]].tpe
  val BooleanType: Type         = summon[TypeToken[Boolean]].tpe
  val CharType: Type            = summon[TypeToken[Char]].tpe
  val BigIntType: Type          = summon[TypeToken[BigInt]].tpe
  val BigDecimalType: Type      = summon[TypeToken[BigDecimal]].tpe

  /** The type of a value by its class: a built-in type, or a described class. Null where neither. Only where the type
    * an entity was given does not decide (7.5).
    */
  def typeOfValue(value: Any, registry: ClassRegistry): Type | Null = value match
    case null                  => null
    case _: String             => StringType
    case _: Int                => IntType
    case _: Long               => LongType
    case _: Double             => DoubleType
    case _: Float              => FloatType
    case _: Boolean            => BooleanType
    case _: Char               => CharType
    case _: BigInt             => BigIntType
    case _: BigDecimal         => BigDecimalType
    case _: Array[Byte]        => BytesType
    case _: java.io.InputStream => InputStreamType
    case _: StreamingOutput    => StreamingOutputType
    case _: Form               => FormType
    case other: AnyRef         => registry.forClass(other.getClass).fold(null)(_.tpe)
    case _                     => null

  /** A side's providers: those registered, in their order with their priorities, then the built-in ones (7.3, 11.6).
    * A problem of a provider's media types is given to `problem`, and that provider counts as naming every type.
    * Readers that wait are taken where `waitingReaders`: on the server (8.2).
    */
  def apply(registered: Seq[(AnyRef, Int)], registry: ClassRegistry, problem: String => Unit, builtIns: Seq[BuiltIn] = BuiltIns.all, waitingReaders: Boolean = false): EntityProviders =
    val readers = mutable.ArrayBuffer.empty[EntityProvider]
    val writers = mutable.ArrayBuffer.empty[EntityProvider]
    var index   = 0
    for (p, priority) <- registered do
      p match
        case r: MessageBodyReader[?] => readers += new EntityProvider(r, r.readerType, declared(p, registry, consumes = true, problem), priority, false, index)
        case r: AsyncMessageBodyReader[?] if waitingReaders =>
          readers += new EntityProvider(r, r.readerType, declared(p, registry, consumes = true, problem), priority, false, index, waits = true)
        case _ =>
      p match
        case w: MessageBodyWriter[?] => writers += new EntityProvider(w, w.writerType, declared(p, registry, consumes = false, problem), priority, false, index)
        case _                       =>
      index += 1
    for b <- builtIns do
      val types = b.types.toArray
      b.provider match
        case r: MessageBodyReader[?] => readers += new EntityProvider(r, r.readerType, types, Priorities, true, index)
        case _                       =>
      b.provider match
        case w: MessageBodyWriter[?] => writers += new EntityProvider(w, w.writerType, types, Priorities, true, index)
        case _                       =>
      index += 1
    new EntityProviders(readers.toArray, writers.toArray, registry)

  private final val Priorities = 5000

  /** The priority of a provider registered without one: its class's `@Priority`, else Jakarta's `USER`, 5000. */
  def priorityOf(provider: AnyRef, registry: ClassRegistry): Int =
    registry.forClass(provider.getClass).flatMap(_.annotation[Priority]).fold(Priorities)(_.value)

  /** The media types a provider's class names: `@Consumes` for a reader, `@Produces` for a writer; every type where it
    * names none or is not described. A provider that [[DeclaresMediaTypes]] names them itself.
    */
  def declared(provider: AnyRef, registry: ClassRegistry, consumes: Boolean, problem: String => Unit): Array[MediaType] =
    provider match
      case d: DeclaresMediaTypes =>
        val types = if consumes then d.consumes else d.produces
        if types.isEmpty then Wildcard else types.map(_.withoutParameters).toArray
      case _ => annotated(provider, registry, consumes, problem)

  private def annotated(provider: AnyRef, registry: ClassRegistry, consumes: Boolean, problem: String => Unit): Array[MediaType] =
    registry.forClass(provider.getClass) match
      case None => Wildcard
      case Some(d) =>
        val names =
          if consumes then d.annotation[Consumes].fold(Seq.empty[String])(_.value) else d.annotation[Produces].fold(Seq.empty[String])(_.value)
        try
          val types = names.flatMap(MediaType.parseList).map(_.withoutParameters)
          if types.isEmpty then Wildcard else types.toArray
        catch
          case e: IllegalArgumentException =>
            problem(s"${d.name}: @${if consumes then "Consumes" else "Produces"} names a media type that does not parse: ${e.getMessage}")
            Wildcard

  private def candidates(all: Array[EntityProvider], tpe: Type, lookup: TypeLookup): Candidates =
    val distances = new Array[Int](all.length)
    var i         = 0
    while i < all.length do
      val d = Nearness.distance(tpe, all(i).tpe, lookup)
      distances(i) = if d == Nearness.Unknown && all(i).builtIn then Nearness.No else d
      i += 1
    val chosen = all.indices.filter(distances(_) >= 0).sortBy(j => (distances(j), if all(j).builtIn then 1 else 0, all(j).priority, all(j).index))
    new Candidates(chosen.map(all).toArray, chosen.map(distances).toArray)
