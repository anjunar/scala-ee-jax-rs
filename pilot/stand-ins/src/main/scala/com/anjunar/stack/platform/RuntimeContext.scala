package com.anjunar.stack.platform

import scala.collection.mutable

import com.anjunar.scalaee.cdi.spi.CDI
import com.anjunar.scalaee.reflection.TypeToken
import com.anjunar.scalaee.rs.cdi.RestCdiExtension
import com.anjunar.scalaee.rs.runtime.RestApplication

// Stand-in (pilot/README.md): the platform as far as the blog's REST module needs it, of the same package names as the
// application's, so that the patch of the moved files shows only what the move changes. Over maps, without JPA, Git
// or a mail server; on every host the server runs on.

/** The application's `RuntimeContext`: beans for code outside the container's reach, here through CDI's `CDI.current`,
  * and the deployed REST application, which the application reached through RESTEasy's registry.
  */
object RuntimeContext:
  def bean[T](using t: TypeToken[T]): T = CDI.current.select[T].get
  def application: RestApplication      = CDI.current.beanManager.getExtension[RestCdiExtension].application

/** What happened, in order, for the pilot's log: the platform's transactions, entity graphs and rate limits. */
object Events:
  private val log = mutable.ArrayBuffer.empty[String]
  def add(event: String): Unit = log += event
  def take(): Seq[String] =
    val out = log.toVector
    log.clear()
    out

extension (s: String)
  /** `BlogPostsController` as `blog-posts-controller`, as the application's link ids are formed. */
  def toKebabCase(): String =
    val b = new StringBuilder
    for (c, i) <- s.zipWithIndex do
      if c.isUpper then
        if i > 0 then b += '-'
        b += c.toLower
      else b += c
    b.result()
