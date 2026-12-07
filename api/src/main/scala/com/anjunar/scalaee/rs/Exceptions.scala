package com.anjunar.scalaee.rs

import com.anjunar.scalaee.rs.core.Response

/** A call that did not give a response: the network, the other side, a timeout, a cancellation, a refusal of the
  * platform, a provider that failed. In a browser a failure of another origin's rules looks the same (11.5).
  */
class ProcessingException(message: String, cause: Throwable | Null = null) extends RuntimeException(message, cause)

/** A response whose status is not the one asked for. On the client it carries the response, its entity buffered, so
  * that it can be read more than once, as `Json` or as a problem document (11.6). On the server it is thrown to answer
  * with its response (7.6); the message is for logs and mappers, and does not reach the client.
  */
class WebApplicationException(val response: Response, message: String | Null = null)
    extends RuntimeException(if message == null then s"HTTP ${response.status}" else message):
  def this(status: Int) = this(Response.status(status).build(), null)
  def this(status: Int, message: String) = this(Response.status(status).build(), message)

class RedirectionException(response: Response, message: String | Null = null) extends WebApplicationException(response, message)
class ClientErrorException(response: Response, message: String | Null = null) extends WebApplicationException(response, message)
final class BadRequestException(response: Response, message: String | Null) extends ClientErrorException(response, message):
  def this(response: Response) = this(response, null)
  def this() = this(Response.status(400).build(), null)
  def this(message: String) = this(Response.status(400).build(), message)
final class NotAuthorizedException(response: Response, message: String | Null) extends ClientErrorException(response, message):
  def this(response: Response) = this(response, null)
  def this() = this(Response.status(401).build(), null)
  def this(message: String) = this(Response.status(401).build(), message)
final class ForbiddenException(response: Response, message: String | Null) extends ClientErrorException(response, message):
  def this(response: Response) = this(response, null)
  def this() = this(Response.status(403).build(), null)
  def this(message: String) = this(Response.status(403).build(), message)
final class NotFoundException(response: Response, message: String | Null) extends ClientErrorException(response, message):
  def this(response: Response) = this(response, null)
  def this() = this(Response.status(404).build(), null)
  def this(message: String) = this(Response.status(404).build(), message)
final class NotAllowedException(response: Response, message: String | Null) extends ClientErrorException(response, message):
  def this(response: Response) = this(response, null)
  def this() = this(Response.status(405).build(), null)
  def this(message: String) = this(Response.status(405).build(), message)
final class NotAcceptableException(response: Response, message: String | Null) extends ClientErrorException(response, message):
  def this(response: Response) = this(response, null)
  def this() = this(Response.status(406).build(), null)
  def this(message: String) = this(Response.status(406).build(), message)
final class NotSupportedException(response: Response, message: String | Null) extends ClientErrorException(response, message):
  def this(response: Response) = this(response, null)
  def this() = this(Response.status(415).build(), null)
  def this(message: String) = this(Response.status(415).build(), message)
class ServerErrorException(response: Response, message: String | Null = null) extends WebApplicationException(response, message)
final class InternalServerErrorException(response: Response, message: String | Null) extends ServerErrorException(response, message):
  def this(response: Response) = this(response, null)
  def this() = this(Response.status(500).build(), null)
  def this(message: String) = this(Response.status(500).build(), message)
final class ServiceUnavailableException(response: Response, message: String | Null) extends ServerErrorException(response, message):
  def this(response: Response) = this(response, null)
  def this() = this(Response.status(503).build(), null)
  def this(message: String) = this(Response.status(503).build(), message)

object WebApplicationException:
  /** The exception of a status: its own class where Jakarta REST has one, else its family's (MATERIAL C5). */
  def of(response: Response): WebApplicationException = response.status match
    case 400                      => new BadRequestException(response)
    case 401                      => new NotAuthorizedException(response)
    case 403                      => new ForbiddenException(response)
    case 404                      => new NotFoundException(response)
    case 405                      => new NotAllowedException(response)
    case 406                      => new NotAcceptableException(response)
    case 415                      => new NotSupportedException(response)
    case 500                      => new InternalServerErrorException(response)
    case 503                      => new ServiceUnavailableException(response)
    case s if s >= 300 && s < 400 => new RedirectionException(response)
    case s if s >= 400 && s < 500 => new ClientErrorException(response)
    case s if s >= 500            => new ServerErrorException(response)
    case _                        => new WebApplicationException(response)

/** Problems found when something is built: a client's providers, a proxy's trait. All of them, together. */
final class DeploymentException(val problems: Seq[String]) extends RuntimeException(problems.mkString("; "))
