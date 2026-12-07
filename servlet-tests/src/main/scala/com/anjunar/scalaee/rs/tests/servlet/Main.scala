package com.anjunar.scalaee.rs.tests.servlet

import scala.concurrent.ExecutionContext
import scala.util.{Failure, Success}

import com.anjunar.scalaee.reflection.{ClassDescriptor, Reflection, TypeToken}
import com.anjunar.scalaee.rs.common.Blocking
import com.anjunar.scalaee.rs.runtime.RestApplication
import com.anjunar.scalaee.rs.servlet.{RestServletOptions, SeBootstrap}

/** RS4's server for servletCheck (docs/rs4/report.md): App's resources under `/api`, started with `SeBootstrap` on the
  * platform's engine on a free port. Prints `READY <port>` and serves until the end of standard input, which
  * servlet-tests/probe.mjs closes when it is done. The body limit is 64 KiB, so that 413 is cheap to reach.
  */
object Main:
  private def d[T](using TypeToken[T]): ClassDescriptor[?] = Reflection.registry.resolve[T]

  def main(args: Array[String]): Unit =
    val resources = Seq(d[Echo], d[Security], d[Wait], d[Streams]) ++ (if Blocking.possible then Seq(d[Upload]) else Nil)
    val deployment = RestApplication.builder
      .resources(resources*)
      .providers(d[NoSniff])
      .path("api")
      .deploy()
    if !deployment.isValid then
      System.err.println(deployment.problems.mkString("deployment problems: ", "; ", ""))
      Host.exit(1)
    val options = RestServletOptions.default.withMaxBodySize(64 * 1024).withReport(t => System.err.println(s"reported: $t"))
    SeBootstrap.start(deployment.application.get, SeBootstrap.Configuration(servlet = options)).onComplete {
      case Success(instance) =>
        println(s"READY ${instance.port}")
        Host.flush()
        Host.onStdinEnd(() => instance.stop().onComplete(_ => Host.exit(0))(using ExecutionContext.parasitic))
      case Failure(t) =>
        System.err.println(s"failed: $t")
        Host.exit(1)
    }(using ExecutionContext.parasitic)
    Host.keepAlive()
