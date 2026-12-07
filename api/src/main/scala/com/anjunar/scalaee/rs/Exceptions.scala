package com.anjunar.scalaee.rs

import com.anjunar.scalaee.rs.core.Response

/** A call that did not give a response: the network, the other side, a timeout, a cancellation, a refusal of the
  * platform, a provider that failed. In a browser a failure of another origin's rules looks the same (11.5).
  */
class ProcessingException(message: String, cause: Throwable | Null = null) extends RuntimeException(message, cause)

/** A response whose status is not the one asked for. It carries the response, its entity buffered, so that it can be
  * read more than once, as `Json` or as a problem document (11.6).
  */
class WebApplicationException(val response: Response, message: String | Null = null)
    extends RuntimeException(if message == null then s"HTTP ${response.status}" else message)

class RedirectionException(response: Response) extends WebApplicationException(response)
class ClientErrorException(response: Response) extends WebApplicationException(response)
final class BadRequestException(response: Response) extends ClientErrorException(response)
final class NotAuthorizedException(response: Response) extends ClientErrorException(response)
final class ForbiddenException(response: Response) extends ClientErrorException(response)
final class NotFoundException(response: Response) extends ClientErrorException(response)
final class NotAllowedException(response: Response) extends ClientErrorException(response)
final class NotAcceptableException(response: Response) extends ClientErrorException(response)
final class NotSupportedException(response: Response) extends ClientErrorException(response)
class ServerErrorException(response: Response) extends WebApplicationException(response)
final class InternalServerErrorException(response: Response) extends ServerErrorException(response)
final class ServiceUnavailableException(response: Response) extends ServerErrorException(response)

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
