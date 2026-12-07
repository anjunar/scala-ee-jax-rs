package com.anjunar.scalaee.rs.client.internal

import scala.scalajs.js

import com.anjunar.scalaee.rs.client.engine.FetchEngine
import com.anjunar.scalaee.rs.client.spi.ClientEngine

/** What differs by platform (11.5): a browser, Node.js on JavaScript, or WebAssembly; `fetch` everywhere. */
object Platform:
  val isBrowser: Boolean = js.typeOf(js.Dynamic.global.document) != "undefined"
  val name: String       = if isBrowser then "browser" else if scala.scalajs.LinkingInfo.isWebAssembly then "wasm" else "js"

  def defaultEngine(): ClientEngine = new FetchEngine()
