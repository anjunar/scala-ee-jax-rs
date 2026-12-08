package com.anjunar.stack.platform.rest.types

import com.anjunar.scalaee.json.mapper.annotation.JsonProperty

// Stand-in: the platform's REST types. The application's DTO is its JSON mapper's marker class; with Scala EE's mapper a
// marker trait, whose subtypes the mapper finds in Reflection's registry (JM 6.7, no list of subtypes).

/** A document the REST layer writes: the root of the service root's modules and of the tables. */
trait DTO

/** A link as the browser application reads it: relation, address, HTTP method, and the id of the action. */
final class Link(var rel: String = "", var url: String = "", var method: String = "", var id: Option[String] = None):
  override def toString: String = s"$rel: $method $url${id.fold("")(i => s" [$i]")}"

/** The links of a document under `$links`. */
trait LinksContainer:
  @JsonProperty("$links") var links: Vector[Link] = Vector.empty

  def addLinks(value: Link*): Unit = links = links ++ value.filter(_ != null)

/** One page of rows with the total number of matches; the application's also carries the rows' schema. */
class Table[C](var rows: Seq[C] = Seq.empty, var size: Long = 0L) extends DTO with LinksContainer
