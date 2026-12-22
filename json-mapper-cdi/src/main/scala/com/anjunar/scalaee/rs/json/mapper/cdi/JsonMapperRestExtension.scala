package com.anjunar.scalaee.rs.json.mapper.cdi

import scala.annotation.StaticAnnotation
import scala.collection.mutable
import scala.util.control.NonFatal

import com.anjunar.scalaee.annotation.{PostConstruct, Priority}
import com.anjunar.scalaee.cdi.event.Observes
import com.anjunar.scalaee.cdi.inject.{AmbiguousResolutionException, Inject, Instance, UnsatisfiedResolutionException}
import com.anjunar.scalaee.cdi.interceptor.Interceptor
import com.anjunar.scalaee.cdi.spi.*
import com.anjunar.scalaee.json.mapper.JsonMapper
import com.anjunar.scalaee.json.mapper.cdi.{JsonMapperCustomizer, JsonMapperExtension}
import com.anjunar.scalaee.json.mapper.spi.{AccessControl, EntityResolver, NamingStrategy, ObjectValidator, Unwrapper}
import com.anjunar.scalaee.property.resolution.PropertyResolver
import com.anjunar.scalaee.reflection.{ClassDescriptor, Member, Method, ObjectDescriptor, Property, Reflection, SymbolId, Type, TypeToken}
import com.anjunar.scalaee.reflection.annotation.reflect
import com.anjunar.scalaee.rs.cdi.RestCdiExtension
import com.anjunar.scalaee.rs.core.Feature
import com.anjunar.scalaee.rs.json.mapper.JsonMapperFeature

// scala-ee-jax-rs-json-mapper-cdi (docs/ARCHITECTURE.md 12.3, 12.4, C171; since 1.2): the JSON types of the resource
// methods in `cdiValidate`.

/** The check of the JSON types in a validation bootstrap (`cdiValidate`), so that a type the mapper cannot map fails
  * the build instead of the first call:
  *
  *   - **Why.** An application registers the mapper's feature in a feature of its own that has the mapper bean
  *     injected, `@Provider class Json @Inject() (mapper: JsonMapper) extends Feature`. A validation bootstrap creates
  *     no bean, so it leaves that feature out, and with it every check of the mapper's feature.
  *   - **The mapper** is made here, without the container, as `scala-ee-json-mapper-cdi` makes it: from the
  *     `NamingStrategy`, the `Unwrapper`, the `PropertyResolver` and every `JsonMapperCustomizer`, or by the
  *     application's own producer of a `JsonMapper`. Only what needs nothing injected is made: a class with a
  *     constructor without parameters, an object, a producer without parameters or with the access control alone. The
  *     access control is `permitAll`, and there is no entity resolver and no validator, since none of them decides
  *     which types have a JSON form.
  *   - **The feature** on that mapper stands in for the application's in the validation's deployment
  *     (`RestCdiExtension.standIn`). What only the application's own feature knows, its entity loaders, is not checked.
  *   - **Where the mapper cannot be made** so, nothing is checked and one line says why; the application's start, whose
  *     deployment has the real mapper, checks the types in every case.
  *
  * At the application's start this extension does nothing. Found as Reflection's subtype of `Extension`; with discovery
  * disabled, pass it explicitly (`addExtensions(JsonMapperRestExtension())`).
  */
@reflect final class JsonMapperRestExtension extends Extension:
  import JsonMapperRestExtension.*

  private val producers                            = mutable.Map.empty[Bean[?], Member]
  @volatile private var unchecked: Option[String]  = None

  /** Notes the producers of what a mapper is made of. */
  def found(@Observes event: ProcessBean[?]): Unit =
    val member = event match
      case m: ProcessProducerMethod[?, ?] => Some(m.annotatedProducerMethod.member)
      case f: ProcessProducerField[?, ?]  => Some(f.annotatedProducerField.member)
      case _                              => None
    member.filter(_ => event.bean.types.exists(partTypes.contains)).foreach(producers.put(event.bean, _))

  /** Before the deployment of `RestCdiExtension`, which asks for the stand-in. */
  def standIn(@Observes @Priority(Interceptor.Priority.LibraryBefore) event: AfterDeploymentValidation, manager: BeanManager): Unit =
    if manager.bootstrapMode == BootstrapMode.Validate then
      var made = false
      manager.getExtension[RestCdiExtension].standIn { provider =>
        // One mapper's feature serves the deployment; a second would register its providers again.
        if made then null
        else
          mapperOf(provider, manager) match
            case None => null
            case Some(bean) =>
              try
                val feature = JsonMapperFeature(new Making(manager).mapper(bean)).standingIn
                made = true
                unchecked = None
                feature
              catch
                case NonFatal(e) =>
                  val reason = e match
                    case n: NotMade => n.getMessage
                    case _          => s"making the mapper without the container failed: $e"
                  unchecked = Some(reason)
                  println(s"[scala-ee-jax-rs-json-mapper-cdi] the JSON types of the resource methods are checked at the application's start, not here: $reason")
                  null
      }

  /** Why a validation bootstrap did not check the types, where it could not make the mapper. */
  def notChecked: Option[String] = unchecked

  /** The mapper bean that is injected into a feature. */
  private def mapperOf(provider: ClassDescriptor[?], manager: BeanManager): Option[Bean[?]] =
    if !provider.baseTypes.exists(_.classSymbol.contains(featureSymbol)) then None
    else
      for
        feature <- manager.getBeans(Type.Class(provider.id)).find(b => b.beanClass.id == provider.id)
        point   <- feature.injectionPoints.find(_.tpe == mapperType)
        bean    <- resolved(manager, manager.getBeans(point.tpe, point.qualifiers.toSeq.flatMap(_.instance).collect { case q: StaticAnnotation => q }*))
      yield bean

  /** Makes beans without the container, those that need nothing of it. */
  private final class Making(manager: BeanManager):
    def mapper(bean: Bean[?]): JsonMapper =
      if bean.beanClass.id == extensionSymbol then JsonMapperExtension.mapper(new Parts[Any](this, manager, anyType)) else make(bean).asInstanceOf[JsonMapper]

    def make(bean: Bean[?]): Any = producers.get(bean) match
      case None =>
        if bean.beanClass.baseTypes.exists(_.classSymbol.contains(extensionBase)) then throw new NotMade(s"${bean.beanClass.name}, an extension, makes $bean")
        instance(bean.beanClass)
      case Some(member) =>
        val declaring = instance(bean.beanClass)
        member match
          case p: Property[?, ?] => p.asInstanceOf[Property[Any, Any]].get(declaring)
          case m: Method[?] =>
            val arguments = m.parameters.map { p =>
              if p.tpe == accessType then AccessControl.permitAll
              else throw new NotMade(s"the producer ${bean.beanClass.name}.${m.name} has a ${p.tpe.show} injected")
            }
            m.asInstanceOf[Method[Any]].invoke(declaring, arguments*)
          case other => throw new NotMade(s"${bean.beanClass.name}.${other.name} is no producer that can be called")

    private def instance(d: ClassDescriptor[?]): Any = d match
      case o: ObjectDescriptor[?] => o.instance
      case _ =>
        if (d.properties ++ d.methods).exists(_.annotations.exists(_.instance.exists(a => a.isInstanceOf[Inject] || a.isInstanceOf[PostConstruct]))) then
          throw new NotMade(s"${d.name} is set up by the container")
        d.constructors.find(_.parameters.isEmpty).getOrElse(throw new NotMade(s"${d.name} has dependencies injected")).newInstance()

  override def toString: String = "JsonMapperRestExtension"

object JsonMapperRestExtension:
  def apply(): JsonMapperRestExtension = new JsonMapperRestExtension

  private val anyType: Type       = Reflection.typeOf[Any]
  private val mapperType: Type    = Reflection.typeOf[JsonMapper]
  private val accessType: Type    = Reflection.typeOf[AccessControl]
  private val absent: Set[Type]   = Set(Reflection.typeOf[EntityResolver], Reflection.typeOf[ObjectValidator])
  /** What this extension makes: the mapper and what it is built from. */
  private val partTypes: Set[Type] =
    Set(mapperType, Reflection.typeOf[NamingStrategy], Reflection.typeOf[Unwrapper], Reflection.typeOf[PropertyResolver], Reflection.typeOf[JsonMapperCustomizer])

  private def symbol(t: Type): SymbolId = t.classSymbol.getOrElse(sys.error("no class symbol: " + t.show))
  private val featureSymbol             = symbol(Reflection.typeOf[Feature])
  private val extensionBase             = symbol(Reflection.typeOf[Extension])
  private val extensionSymbol           = symbol(Reflection.typeOf[JsonMapperExtension])

  /** A part of the mapper that only the container can make. */
  private final class NotMade(message: String) extends RuntimeException(message)

  private def resolved(manager: BeanManager, beans: Iterable[Bean[?]]): Option[Bean[?]] =
    try manager.resolve[Any](beans.toSet)
    catch case _: AmbiguousResolutionException => None // CDI reports it

  /** The beans `JsonMapperExtension.mapper` asks for, made by [[JsonMapperRestExtension]]: the access control permits
    * all, a resolver and a validator there are none.
    */
  private final class Parts[T](making: JsonMapperRestExtension#Making, manager: BeanManager, tpe: Type) extends Instance[T]:
    private def beans: Vector[Bean[?]] = if absent.contains(tpe) then Vector.empty else manager.getBeans(tpe).toVector

    /** The one bean that resolves; none where there is none or more than one. */
    private def one: Option[Bean[?]] = resolved(manager, beans)

    private def made(bean: Bean[?]): T = making.make(bean).asInstanceOf[T]

    def get: T =
      if tpe == accessType then AccessControl.permitAll.asInstanceOf[T]
      else
        made(required)

    private def required: Bean[?] = one.getOrElse(throw new UnsatisfiedResolutionException(s"no one bean resolves for ${tpe.show}"))

    def select(qualifiers: StaticAnnotation*): Instance[T] =
      if qualifiers.isEmpty then this else throw new NotMade(s"the mapper asks for a ${tpe.show} with qualifiers")
    def select[U <: T](using token: TypeToken[U]): Instance[U] = new Parts[U](making, manager, token.tpe)

    def iterator: Iterator[T]       = beans.iterator.map(made)
    def foreach[U](f: T => U): Unit = iterator.foreach(f)
    def isUnsatisfied: Boolean      = tpe != accessType && beans.isEmpty
    def isAmbiguous: Boolean        = tpe != accessType && beans.nonEmpty && one.isEmpty
    def destroy(instance: T): Unit  = ()

    def handle: Instance.Handle[T]            = new Handle(required)
    def handles: Iterator[Instance.Handle[T]] = beans.iterator.map(new Handle(_))

    private final class Handle(b: Bean[?]) extends Instance.Handle[T]:
      private var instance: Option[T] = None
      def get: T =
        if instance.isEmpty then instance = Some(made(b))
        instance.get
      def bean: Bean[T]   = b.asInstanceOf[Bean[T]]
      def destroy(): Unit = ()
