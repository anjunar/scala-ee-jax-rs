package com.anjunar.scalaee.rs.client.internal

import java.util.concurrent.{ScheduledThreadPoolExecutor, TimeUnit}

import com.anjunar.scalaee.rs.client.engine.JdkEngine
import com.anjunar.scalaee.rs.client.spi.ClientEngine

/** What differs by platform (11.5): on the JVM and in a native image, the JDK's client. */
object Platform:
  val name: String       = "jvm"
  val isBrowser: Boolean = false

  def defaultEngine(): ClientEngine = new JdkEngine()

  /** On a virtual thread of its own, since the task may wait: a client's request filters run in it. */
  def schedule(millis: Long, task: () => Unit): () => Unit =
    val f = Timer.executor.schedule((() => { Thread.startVirtualThread(() => task()); () }): Runnable, millis, TimeUnit.MILLISECONDS)
    () => { f.cancel(false); () }

  /** One daemon thread, started with the first stream of events. */
  private object Timer:
    val executor: ScheduledThreadPoolExecutor =
      val e = new ScheduledThreadPoolExecutor(
        1,
        r => {
          val t = new Thread(r, "scala-ee-jax-rs-client-timer")
          t.setDaemon(true)
          t
        }
      )
      e.setRemoveOnCancelPolicy(true)
      e
