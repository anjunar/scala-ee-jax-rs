package com.anjunar.scalaee.rs.servlet

import java.util.concurrent.{ScheduledThreadPoolExecutor, ThreadFactory, TimeUnit}

import scala.concurrent.{ExecutionContext, Future}

/** The JVM's side of the adapter: blocking on the exchange's monitor, timers on a daemon executor. */
private[servlet] object Platform:
  /** Waits until `future` completes, running the request's queued turns meanwhile so that what it waits for can
    * complete (8.1, C40). On JDK 24 and later `synchronized` does not pin a virtual thread (JEP 491).
    */
  def block[T](exchange: ServletExchange, future: Future[T]): T =
    future.onComplete(_ => exchange.wake())(using ExecutionContext.parasitic)
    while !future.isCompleted do
      val task = exchange.next()
      if task != null then
        try task.nn()
        catch case scala.util.control.NonFatal(t) => exchange.report(t)
      else exchange.awaitWork(() => future.isCompleted)
    future.value.get.get

  private lazy val executor: ScheduledThreadPoolExecutor =
    val factory: ThreadFactory = r =>
      val t = new Thread(r, "scala-ee-jax-rs-timer")
      t.setDaemon(true)
      t
    val e = new ScheduledThreadPoolExecutor(1, factory)
    e.setRemoveOnCancelPolicy(true)
    e

  val timers: Timers = new Timers:
    def schedule(millis: Long, task: () => Unit): () => Unit =
      val f = executor.schedule((() => task()): Runnable, millis, TimeUnit.MILLISECONDS)
      () => { f.cancel(false); () }
