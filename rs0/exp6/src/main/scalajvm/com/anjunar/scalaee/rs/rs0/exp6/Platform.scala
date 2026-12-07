package com.anjunar.scalaee.rs.rs0.exp6

import java.util.concurrent.{CountDownLatch, Executors, TimeUnit}

/** The JVM's side of what experiment 6's server needs of its platform. */
object Platform:
  private val timer = Executors.newSingleThreadScheduledExecutor { r =>
    val t = new Thread(r, "exp6-timer")
    t.setDaemon(true)
    t
  }

  /** `body` on the timer's thread after `ms` milliseconds: a `Future` completed by another thread than the request's. */
  def after(ms: Int)(body: => Unit): Unit =
    val _ = timer.schedule((() => body): Runnable, ms.toLong, TimeUnit.MILLISECONDS)

  def arguments(main: Array[String]): Seq[String] = main.toSeq

  def flush(): Unit = System.out.flush()

  def exit(code: Int): Nothing =
    System.out.flush()
    sys.exit(code)

  def onStdinEnd(f: () => Unit): Unit =
    val t = new Thread(() => {
      while System.in.read() >= 0 do ()
      f()
    }, "exp6-stdin")
    t.setDaemon(true)
    t.start()

  /** The main thread waits; `exit` ends the process. */
  def keepAlive(): Unit = new CountDownLatch(1).await()
