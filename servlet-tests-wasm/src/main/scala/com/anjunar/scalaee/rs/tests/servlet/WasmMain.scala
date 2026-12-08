package com.anjunar.scalaee.rs.tests.servlet

/** servletCheck's server linked to WebAssembly with JSPI: the deployment may block, so `SeBootstrap` starts Node's engine
  * with `ServerOptions.DirectStyle`, every turn of an exchange may suspend, and the adapter's `block` and an
  * `InputStream` entity read in blocking style run as they run on the JVM (docs/ARCHITECTURE.md 8.1, 9.5).
  */
object WasmMain:
  def main(args: Array[String]): Unit =
    Main.blocking = true
    Main.main(args)
