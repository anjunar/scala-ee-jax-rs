package com.anjunar.stack.blog

import java.util.UUID

import scala.compiletime.uninitialized

import com.anjunar.scalaee.json.mapper.annotation.JsonIgnore
import com.anjunar.scalaee.rs.{PathParam, QueryParam}
import com.anjunar.scalaee.validation.constraints.{Min, NotBlank, Pattern, Size}
import com.anjunar.stack.content.structured.StructuredSectionContent
import com.anjunar.stack.platform.hibernate.search.AbstractSearch
import com.anjunar.stack.platform.persistence.AbstractEntity
import com.anjunar.stack.platform.process.ProcessRejectionCode
import com.anjunar.stack.platform.rest.types.{DTO, LinksContainer}
import com.anjunar.stack.user.User

// Stand-in: the blog's domain (features/blog/domain) as far as its REST module needs it, over the repository's map
// instead of JPA, Hibernate Search and Hibernate I18n. Entities keep their names and the properties the REST module
// and its tests read; Lexical documents are text, dates are left out. The search beans are in the form the server takes
// (pilot/README.md): annotated `var`s, `Option` for an absent value, `Seq` for a repeated one.

enum BlogPostStatus:
  case DRAFT, PUBLISHED, ARCHIVED

enum BlogCommentStatus:
  case PENDING, APPROVED, REJECTED, REMOVED

class BlogTag(var slug: String = "", var name: String = "") extends AbstractEntity

class BlogPost(
    var title: String = "",
    var slug: String = "",
    var teaser: String = "",
    var locale: String = "en",
    var status: BlogPostStatus = BlogPostStatus.DRAFT,
    var discussionOpen: Boolean = true,
    var author: Option[User] = None,
    var tags: Vector[BlogTag] = Vector.empty
) extends AbstractEntity:
  /** The discussion; the application maps it with JPA and reads it through its own endpoints. */
  @JsonIgnore var comments: Vector[BlogComment] = Vector.empty

class BlogComment(var editor: String = "") extends AbstractEntity:
  var user: Option[User]                 = None
  var status: BlogCommentStatus          = BlogCommentStatus.APPROVED
  var comments: Vector[BlogCommentReply] = Vector.empty

class BlogCommentReply(var editor: String = "") extends AbstractEntity:
  var user: Option[User]        = None
  var status: BlogCommentStatus = BlogCommentStatus.APPROVED

class BlogCommentReport(var reason: String = "") extends AbstractEntity:
  var resolved: Boolean                      = false
  @JsonIgnore var reporter: Option[User]      = None
  @JsonIgnore var comment: Option[BlogComment] = None
  @JsonIgnore var reply: Option[BlogCommentReply] = None

/** The posts section of a structured page. */
class BlogPostsSectionContent(
    var heading: String = "",
    var lead: String = "",
    var pageSize: Int = 40,
    var showSearch: Boolean = true,
    var variant: String = "default"
) extends StructuredSectionContent

// --- Searches

class BlogPostSearch extends AbstractSearch:
  @QueryParam("q") var query: Option[String] = None

  @QueryParam("status") var status: Option[BlogPostStatus] = None

  @QueryParam("tag") var tag: Option[String] = None

  @QueryParam("locale") var locale: Option[String] = None

class BlogCommentSearch extends AbstractSearch:
  @PathParam("post") var post: BlogPost = uninitialized

  var visible: Boolean = true

class BlogModerationSearch extends AbstractSearch:
  val unresolved: Boolean = true

class BlogTagSearch extends AbstractSearch

// --- Documents

class BlogTagWrite extends DTO:
  @NotBlank @Size(min = 2, max = 80) @Pattern(regexp = "^[a-z0-9]+(?:-[a-z0-9]+)*$") var slug: String = ""

  @NotBlank @Size(min = 2, max = 120) var name: String = ""

/** The slug is immutable; editing a tag changes only its name. */
class BlogTagUpdate extends DTO:
  @Min(0L) var version: Long = -1L

  @NotBlank @Size(min = 2, max = 120) var name: String = ""

/** A comment as a row of its post's discussion, with the actions the reader may take. */
class BlogCommentRow(val data: BlogComment) extends DTO with LinksContainer

class BlogModerationReport(val id: UUID, val reporterName: String, val reason: String)

class BlogModerationItem(
    val kind: String,
    val postId: UUID,
    val commentId: UUID,
    val replyId: Option[UUID],
    val authorName: String,
    val content: String,
    val status: BlogCommentStatus,
    val reports: Seq[BlogModerationReport]
) extends DTO with LinksContainer

object BlogPostRows:
  class AdministrationRequest(var action: String = "", var ids: Seq[UUID] = Nil) extends DTO

  class AdministrationResult(val action: String, val affected: Int) extends DTO

  class BlogPostRow(
      val id: UUID,
      val slug: String,
      val status: BlogPostStatus,
      val title: String,
      val author: String,
      val tags: Seq[String]
  ) extends DTO with LinksContainer

class BlogContentSyncResult extends DTO:
  var operation: String       = ""
  var repositoryPath: String  = ""
  var filesProcessed: Int     = 0
  var postsProcessed: Int     = 0
  var createdPosts: Int       = 0
  var updatedPosts: Int       = 0
  var committed: Boolean      = false
  var summary: String         = ""
  var warnings: Seq[String]   = Nil

/** Business rejection of the blog use cases, shared by the website, MCP and the process engine. */
final class BlogRejected(val code: BlogRejected.Code, message: String = "") extends RuntimeException(message)

object BlogRejected:
  enum Code(val wireName: String, val status: Int) extends ProcessRejectionCode:
    /** The object is in a state that does not allow the action, e.g. a tag still assigned to posts. */
    case Conflict extends Code("STATE_CONFLICT", 409)
