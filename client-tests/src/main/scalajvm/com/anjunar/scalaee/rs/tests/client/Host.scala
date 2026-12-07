package com.anjunar.scalaee.rs.tests.client

import java.util.concurrent.Executors

import scala.concurrent.duration.Duration
import scala.concurrent.{Await, ExecutionContext, Future}

import com.anjunar.scalaee.rs.client.engine.JdkEngine
import com.anjunar.scalaee.rs.client.spi.ClientEngine

/** What the program needs of its host beside the client: HotSpot and a native image. */
object Host:
  val isBrowser: Boolean = false

  private val virtual = Executors.newVirtualThreadPerTaskExecutor()

  /** Where the program's own continuations run. */
  val executionContext: ExecutionContext = ExecutionContext.fromExecutor(virtual)

  def delay(millis: Int): Future[Unit] = Future(Thread.sleep(millis))(using executionContext)

  /** Runs `body` where a call can be waited for. */
  def direct(body: => Unit): Future[Unit] = Future(body)(using executionContext)

  /** The program's end: waits for it. */
  def runMain(program: Future[Unit]): Unit = Await.result(program, Duration.Inf)

  def nanoTime(): Double = System.nanoTime().toDouble

  /** An engine that trusts the server's certificate. */
  def engineTrusting(pem: String): Option[ClientEngine] = Some(JdkEngine.trusting(pem))
