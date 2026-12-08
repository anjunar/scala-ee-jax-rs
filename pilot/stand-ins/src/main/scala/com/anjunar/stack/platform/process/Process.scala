package com.anjunar.stack.platform.process

// Stand-in: the application's process engine (BusinessDefinition) as far as the blog's controllers call it. The
// engine's operations are values with a title, rules, links and MCP actions; here each is a function, and an operation
// on a child is addressed below its parent with `under`, as the application's are.

/** A rejection code with its HTTP meaning. */
trait ProcessRejectionCode:
  def wireName: String
  def status: Int

/** The rejections of a process that declares no domain-specific codes; each one has its HTTP meaning. */
enum Rejection(val wireName: String, val status: Int) extends ProcessRejectionCode:
  case NotFound         extends Rejection("NOT_FOUND", 404)
  case AccessDenied     extends Rejection("ACCESS_DENIED", 403)
  case ValidationFailed extends Rejection("VALIDATION_FAILED", 400)
  case VersionConflict  extends Rejection("VERSION_CONFLICT", 409)

/** Raised by the engine, or by a domain operation, for a standard rejection. */
final class ProcessRejected(val code: Rejection, message: String = "") extends RuntimeException(message)

/** One result page of a domain query: the selected rows and the total number of matches. */
final case class Page[E](items: Seq[E], size: Long)

/** An operation on a child of `P`: the child must belong to the parent, else the engine answers 404. */
final class Under[P, A, R](name: String, belongs: (P, A) => Boolean, body: (P, A) => R):
  def under(parent: P)(argument: A): R =
    if !belongs(parent, argument) then throw new ProcessRejected(Rejection.NotFound, s"$name: not below its parent")
    body(parent, argument)

/** The same with a second argument that is not addressed, such as a moderation's status. */
final class Under2[P, A, B, R](name: String, belongs: (P, A) => Boolean, body: (P, A, B) => R):
  def under(parent: P)(argument: A, more: B): R =
    if !belongs(parent, argument) then throw new ProcessRejected(Rejection.NotFound, s"$name: not below its parent")
    body(parent, argument, more)

/** An operation on a grandchild, addressed below its parent and grandparent. */
final class UnderTwo[P, Q, A, R](name: String, belongs: (P, Q, A) => Boolean, body: (P, Q, A) => R):
  def under(parent: P, child: Q)(argument: A): R =
    if !belongs(parent, child, argument) then throw new ProcessRejected(Rejection.NotFound, s"$name: not below its parents")
    body(parent, child, argument)

final class UnderTwo2[P, Q, A, B, R](name: String, belongs: (P, Q, A) => Boolean, body: (P, Q, A, B) => R):
  def under(parent: P, child: Q)(argument: A, more: B): R =
    if !belongs(parent, child, argument) then throw new ProcessRejected(Rejection.NotFound, s"$name: not below its parents")
    body(parent, child, argument, more)
