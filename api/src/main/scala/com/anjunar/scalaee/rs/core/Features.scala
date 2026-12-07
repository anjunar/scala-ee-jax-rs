package com.anjunar.scalaee.rs.core

import com.anjunar.scalaee.reflection.ClassDescriptor
import com.anjunar.scalaee.reflection.annotation.reflect

// Configuration (docs/ARCHITECTURE.md 9.2, 10.3, 11.6): what a deployment or a client was given, and how a library
// adds its providers to either, by Jakarta REST's names.

/** The side a configuration belongs to. */
enum RuntimeType:
  case SERVER, CLIENT

/** Jakarta's priorities for filters and interceptors (7.4): smaller first, response filters in reverse. */
object Priorities:
  final val AUTHENTICATION   = 1000
  final val AUTHORIZATION    = 2000
  final val HEADER_DECORATOR = 3000
  final val ENTITY_CODER     = 4000
  final val USER             = 5000

/** What an application or a client was configured with: read-only (9.2). */
@reflect trait Configuration:
  def runtimeType: RuntimeType
  def properties: Map[String, Any]
  def property(name: String): Option[Any]
  def propertyNames: Seq[String] = properties.keys.toSeq
  /** The resource classes and providers, by their descriptors. */
  def classes: Seq[ClassDescriptor[?]]
  /** The providers registered as instances, features among them. */
  def instances: Seq[AnyRef]
  /** Whether this instance was registered, by identity. */
  def isRegistered(component: AnyRef): Boolean = instances.exists(_ eq component)
  /** Whether this feature was registered and enabled itself. */
  def isEnabled(feature: Feature): Boolean

/** What can be given providers and properties (11.2): a client's builder, a feature's context. */
trait Configurable[C <: Configurable[C]]:
  def configuration: Configuration
  def property(name: String, value: Any): C
  /** A provider, a filter, an interceptor or a feature; its priority from its class's `@Priority`, else 5000. */
  def register(component: AnyRef): C
  def register(component: AnyRef, priority: Int): C

/** What a feature registers its providers with. */
trait FeatureContext extends Configurable[FeatureContext]

/** Several providers under one registration (9.2, 11.6): `configure` registers them, and answers whether the feature
  * is enabled.
  */
trait Feature:
  def configure(context: FeatureContext): Boolean
