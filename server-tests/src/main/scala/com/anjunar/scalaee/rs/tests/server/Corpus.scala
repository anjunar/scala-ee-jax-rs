package com.anjunar.scalaee.rs.tests.server

import com.anjunar.scalaee.json.Json
import com.anjunar.scalaee.rs.core.MediaType
import com.anjunar.scalaee.rs.runtime.internal.{ClassSpec, MatchRequest, MethodSpec}

/** One scenario of experiment 5's corpus (corpus/corpus.json, written by rs0/exp5/gen.mjs): classes as matching sees
  * them, requests with their labels.
  */
final case class Scenario(name: String, source: String, classes: Vector[ClassSpec], requests: Vector[(String, MatchRequest)])

/** The corpus is the conformance program of matching (docs/ARCHITECTURE.md 6, 18.3): read here as RS0's experiment 5 read
  * it, its media types as the API's values.
  */
object Corpus:
  val candidates: Seq[String] = Seq("server-tests/corpus/corpus.json", "corpus/corpus.json", "../server-tests/corpus/corpus.json")

  def load(): Vector[Scenario] =
    read(Host.readFile(Host.find(candidates).getOrElse(sys.error("server-tests: the corpus server-tests/corpus/corpus.json is not found; run the program in the repository"))))

  def read(text: String): Vector[Scenario] = obj(Json.parse(text))("scenarios") match
    case a: Json.Arr => a.elements.map(scenario)
    case other       => sys.error("scenarios is not an array")

  private def obj(j: Json): Json.Obj = j match
    case o: Json.Obj => o
    case other       => sys.error(s"not an object: $other")
  private def str(j: Json): String = j match
    case Json.Str(s) => s
    case other       => sys.error(s"not a string: $other")
  private def opt(j: Json): Option[String] = j match
    case Json.Null   => None
    case Json.Str(s) => Some(s)
    case other       => sys.error(s"not a string or null: $other")
  private def types(j: Json): Vector[MediaType] = j match
    case a: Json.Arr => a.elements.map(e => MediaType.parse(str(e)))
    case other       => sys.error(s"not an array: $other")
  private def arr(j: Json): Vector[Json] = j match
    case a: Json.Arr => a.elements
    case other       => sys.error(s"not an array: $other")

  private def scenario(j: Json): Scenario =
    val o = obj(j)
    val classes = arr(o("classes")).map { c =>
      val co = obj(c)
      val methods = arr(co("methods")).map { m =>
        val mo = obj(m)
        MethodSpec(str(mo("id")), opt(mo("http")), opt(mo("path")), types(mo("produces")), types(mo("consumes")), opt(mo("target")))
      }
      ClassSpec(str(co("id")), opt(co("path")), types(co("produces")), types(co("consumes")), methods)
    }
    val requests = arr(o("requests")).map { r =>
      val ro = obj(r)
      // The path as a floor gives it to the runtime: without the query (RestExchange.rawPath).
      val target = str(ro("path"))
      val path   = target.indexOf('?') match
        case -1 => target
        case i  => target.substring(0, i)
      str(ro("label")) -> MatchRequest(str(ro("method")), path, str(ro("accept")), str(ro("contentType")))
    }
    Scenario(str(o("name")), str(o("source")), classes, requests)
