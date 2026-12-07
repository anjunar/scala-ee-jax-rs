package com.anjunar.scalaee.rs.core

import com.anjunar.scalaee.reflection.{Type, TypeToken}

/** The media types the client names most; a media type is a string here, compared without its parameters. */
object MediaType:
  val APPLICATION_JSON         = "application/json"
  val APPLICATION_PROBLEM_JSON = "application/problem+json"
  val APPLICATION_FORM         = "application/x-www-form-urlencoded"
  val TEXT_PLAIN               = "text/plain"
  val WILDCARD                 = "*/*"

  /** `application/json; charset=utf-8` as `application/json`, in lower case. */
  def essence(mediaType: String): String = mediaType.takeWhile(_ != ';').trim.toLowerCase

  /** `application/json` and every `+json` type, problem documents included. */
  def isJson(mediaType: String): Boolean =
    val m = essence(mediaType)
    m == APPLICATION_JSON || m.endsWith("+json")

/** Reads an entity from a body; given to a response by the client that made it. */
trait EntityReading:
  def read(tpe: Type, mediaType: String, body: String, properties: collection.Map[String, Any]): Any

/** A response whose entity is in memory and can be read more than once (11.6). Header names are in lower case. */
final class Response(val status: Int, val headers: Vector[(String, String)], val body: String):
  private var reading: EntityReading | Null             = null
  private var callProperties: collection.Map[String, Any] = Map.empty

  /** Called by the client that processed the response. */
  def withReading(reading: EntityReading, properties: collection.Map[String, Any]): Response =
    this.reading = reading
    this.callProperties = properties
    this

  def header(name: String): Option[String] = headers.collectFirst { case (n, v) if n.equalsIgnoreCase(name) => v }
  def headerValues(name: String): Seq[String] = headers.collect { case (n, v) if n.equalsIgnoreCase(name) => v }
  def mediaType: String                    = header("content-type").getOrElse("")
  def hasEntity: Boolean                   = body.nonEmpty
  def statusFamily: Int                    = status / 100

  def readEntity[T](using t: TypeToken[T]): T = readEntity(t.tpe).asInstanceOf[T]

  def readEntity(tpe: Type): Any =
    val r = reading
    if r == null then throw new IllegalStateException("a response that no client has processed has no readers")
    r.read(tpe, mediaType, body, callProperties)

  override def toString: String = s"Response($status, ${mediaType})"

object Response:
  /** A response made by a request filter's `abortWith` (11.4). */
  def of(status: Int, body: String = "", headers: Seq[(String, String)] = Nil): Response =
    new Response(status, headers.map((n, v) => n.toLowerCase -> v).toVector, body)

/** Several providers under one registration, as Jakarta's `Feature` adds them (11.6). */
trait Feature:
  def providers: Seq[AnyRef]
