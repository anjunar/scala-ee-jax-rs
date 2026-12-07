package com.anjunar.scalaee.rs.container

import scala.annotation.StaticAnnotation
import scala.concurrent.Future
import scala.concurrent.duration.FiniteDuration

import com.anjunar.scalaee.reflection.annotation.reflect

// What waits on the server (docs/ARCHITECTURE.md 7.5, 8.2, 8.3, 10.1): a resource method that answers later through an
// `AsyncResponse`, and the filters' counterparts that return a `Future`. Jakarta REST's names, with `FiniteDuration`
// for its durations and `Option` where it gives null.

/** On a resource method's parameter of type [[AsyncResponse]]: the method answers through it, later (7.5). The method
  * returns `Unit`; the response is written when `resume` or `cancel` is called, or when the timeout passes.
  */
@reflect final class Suspended extends StaticAnnotation

/** The response of a suspended request (Spec 8.2.1). Every member may be called from any thread or callback; the
  * response is written in a turn of the request's own (8.1).
  */
trait AsyncResponse:
  /** Answers with a value as the method's result would be answered: a `Response` as built, `null` as 204, anything
    * else as the entity, written by the type of its class (7.5). False where the request was answered already.
    */
  def resume(response: Any): Boolean

  /** Answers with an exception, mapped as one the method threw (7.6). False where the request was answered already. */
  def resume(failure: Throwable): Boolean

  /** Answers 503. False where the request was answered already. */
  def cancel(): Boolean

  /** Answers 503 with `Retry-After` in seconds. */
  def cancel(retryAfterSeconds: Int): Boolean

  def isSuspended: Boolean
  def isCancelled: Boolean
  def isDone: Boolean

  /** Starts the timeout again from now. When it passes, the handler is asked; without a handler, or where the handler
    * neither answers nor sets a new timeout, the request is answered 503 (Spec 8.2.1, C26). False where the request
    * was answered already.
    */
  def setTimeout(time: FiniteDuration): Boolean

  def setTimeoutHandler(handler: TimeoutHandler): Unit

  /** A callback for the end of the request, after its response (stage 11). */
  def register(callback: CompletionCallback): Unit

  /** A callback for a client that goes away while the request waits (Spec 8.2.1, `ConnectionCallback`): where the floor
    * gives that sign, as Scala EE Servlet does (XR-RS1, point 10). A separate name and not an overload of `register`,
    * so that a lambda for either stays unambiguous.
    */
  def registerDisconnect(callback: ConnectionCallback): Unit

/** Asked when a suspended request's timeout passes, in a turn of the request's own. */
trait TimeoutHandler:
  def handleTimeout(asyncResponse: AsyncResponse): Unit

/** Called when a suspended request ends, after its response is sent and the resource instance released (stage 11):
  * with the exception that no mapper answered, or `None`.
  */
trait CompletionCallback:
  def onComplete(failure: Option[Throwable]): Unit

/** Called, in a turn of the request's own, when the client went away while the request waited: the response is not
  * sent, the request ends (stage 11, the completion callbacks after this). A floor that cannot see it never calls it.
  */
trait ConnectionCallback:
  def onDisconnect(disconnected: AsyncResponse): Unit

/** The counterpart of [[ContainerRequestFilter]] that waits (8.2). The stage goes on when the future completes; a
  * failed future is answered as an exception the filter threw (7.6), and `abortWith` is looked at after it completes.
  */
trait AsyncContainerRequestFilter:
  def filter(requestContext: ContainerRequestContext): Future[Unit]

/** The counterpart of [[ContainerResponseFilter]] that waits (8.2). */
trait AsyncContainerResponseFilter:
  def filter(requestContext: ContainerRequestContext, responseContext: ContainerResponseContext): Future[Unit]
