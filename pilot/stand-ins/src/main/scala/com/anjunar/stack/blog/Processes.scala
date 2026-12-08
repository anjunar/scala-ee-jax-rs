package com.anjunar.stack.blog

import java.util.UUID

import com.anjunar.scalaee.json.mapper.PreparedChange
import com.anjunar.stack.blog.BlogPostRows.{AdministrationRequest, AdministrationResult, BlogPostRow}
import com.anjunar.stack.blog.rest.{BlogCommentController, BlogModerationController, BlogPostController}
import com.anjunar.stack.content.structured.StructuredSection
import com.anjunar.stack.platform.{Events, RuntimeContext}
import com.anjunar.stack.platform.persistence.Repository
import com.anjunar.stack.platform.process.{Page, ProcessRejected, Rejection, Under, Under2, UnderTwo, UnderTwo2}
import com.anjunar.stack.platform.rest.LinkBuilder
import com.anjunar.stack.platform.rest.types.Table
import com.anjunar.stack.platform.tenant.CurrentTenant
import com.anjunar.stack.user.User
import com.anjunar.stack.user.security.CurrentIdentity

// Stand-in: the blog's processes, each operation the function its REST entry calls. The application's are business
// definitions with rules, links and MCP actions on its process engine, over JPA; these keep the decisions the REST
// module's behaviour shows: what a reader may see, what belongs below what, what conflicts.

private def identity: CurrentIdentity = RuntimeContext.bean[CurrentIdentity]
private def isAdmin: Boolean           = identity.hasRole("Administrator")
private def notFound(what: String): Nothing = throw new ProcessRejected(Rejection.NotFound, what)
private def slugOf(title: String): String =
  title.toLowerCase.map(c => if c.isLetterOrDigit then c else '-').split('-').filter(_.nonEmpty).mkString("-")

object BlogPostProcess:
  /** A draft is the administrators'; to anyone else it does not exist. */
  def read(post: BlogPost): BlogPost =
    if post.status != BlogPostStatus.PUBLISHED && !isAdmin then notFound(s"no post ${post.id}") else post

  def readBySlug(slug: String): BlogPost =
    Repository.all[BlogPost].find(p => p.slug == slug && (p.status == BlogPostStatus.PUBLISHED || isAdmin)).getOrElse(notFound(s"no post '$slug'"))

  def editor(post: BlogPost): BlogPost = post

  def create(change: PreparedChange[BlogPost]): BlogPost =
    val post = change.orThrow().apply().target
    if post.slug.isEmpty then post.slug = slugOf(post.title)
    post.author = Some(identity.user)
    Repository.persist(post)

  def update(change: PreparedChange[BlogPost]): BlogPost =
    val post = change.orThrow().apply().target
    post.version += 1
    post

  def delete(post: BlogPost): Unit = Repository.remove(post)

object BlogPostsProcess:
  private def rows(posts: Seq[BlogPost]): Seq[BlogPostRow] = posts.map { p =>
    val row = new BlogPostRow(p.id, p.slug, p.status, p.title, p.author.fold("")(_.nickName), p.tags.map(_.slug))
    row.addLinks(
      LinkBuilder.create[BlogPostController](_.read(p)).withRel("read").build(),
      LinkBuilder.create[BlogPostController](_.update(null)).withVariable("id", p).withRel("update").build(),
      LinkBuilder.create[BlogPostController](_.delete(p)).withRel("delete").build()
    )
    row
  }

  private def matching(search: BlogPostSearch)(p: BlogPost): Boolean =
    search.query.forall(q => p.title.toLowerCase.contains(q.toLowerCase) || p.slug.contains(q.toLowerCase)) &&
      search.status.forall(_ == p.status) &&
      search.tag.forall(t => p.tags.exists(_.slug == t)) &&
      search.locale.forall(_ == p.locale)

  private def sorted(search: BlogPostSearch, posts: Seq[BlogPost]): Seq[BlogPost] =
    search.sort.headOption match
      case Some("title")  => posts.sortBy(_.title)
      case Some("-title") => posts.sortBy(_.title).reverse
      case _              => posts.sortBy(_.slug)

  /** The feed: published posts only. */
  def list(search: BlogPostSearch): Page[BlogPostRow] =
    val found = sorted(search, Repository.all[BlogPost].filter(p => p.status == BlogPostStatus.PUBLISHED && matching(search)(p)))
    Page(rows(search.page(found)), found.size.toLong)

  def administration(search: BlogPostSearch): Page[BlogPostRow] =
    val found = sorted(search, Repository.all[BlogPost].filter(matching(search)))
    Page(rows(search.page(found)), found.size.toLong)

  def administer(request: AdministrationRequest): AdministrationResult =
    val posts = request.ids.flatMap(id => Repository.find(id).collect { case p: BlogPost => p })
    request.action match
      case "publish" => posts.foreach(_.status = BlogPostStatus.PUBLISHED)
      case "archive" => posts.foreach(_.status = BlogPostStatus.ARCHIVED)
      case "delete"  => posts.foreach(Repository.remove)
      case other     => throw new ProcessRejected(Rejection.ValidationFailed, s"no action '$other'")
    new AdministrationResult(request.action, posts.size)

object BlogCommentsProcess:
  /** The visible discussion: approved comments, a member's own as well, every one for an administrator. */
  def list(post: BlogPost, search: BlogCommentSearch): Table[BlogCommentRow] =
    search.post = BlogPostProcess.read(post)
    val me      = if identity.isAuthenticated then Some(identity.user) else None
    val visible = post.comments.filter(c => isAdmin || c.status == BlogCommentStatus.APPROVED || (me.isDefined && c.user == me))
    val rows = search.page(visible).map { c =>
      val row = new BlogCommentRow(c)
      row.addLinks(
        LinkBuilder.create[BlogCommentController](_.update(post, null)).withVariable("comment", c).withRel("update").build(),
        LinkBuilder.create[BlogCommentController](_.reply(post, c, null)).withRel("reply").build(),
        LinkBuilder.create[BlogCommentController](_.moderate(post, c, BlogCommentStatus.REJECTED)).withRel("reject").build()
      )
      row
    }
    new Table(rows, visible.size.toLong)

object BlogCommentProcess:
  private def onPost(post: BlogPost, comment: Any): Boolean           = post.comments.exists(_ == comment)
  private def onComment(comment: BlogComment, reply: Any): Boolean    = comment.comments.exists(_ == reply)
  private def mine(user: Option[User]): Unit =
    if !isAdmin && user != Some(identity.user) then throw new ProcessRejected(Rejection.AccessDenied, "not the writer's")
  private def open(post: BlogPost): Unit =
    if !post.discussionOpen then throw new BlogRejected(BlogRejected.Code.Conflict, "the discussion of this post is closed")

  val create = new Under[BlogPost, PreparedChange[BlogComment], BlogComment](
    "create",
    (post, _) => BlogPostProcess.read(post) eq post,
    (post, change) =>
      open(post)
      val comment = change.orThrow().apply().target
      comment.user = Some(identity.user)
      comment.status = BlogCommentStatus.APPROVED
      comment.comments = Vector.empty
      post.comments = post.comments :+ Repository.persist(comment)
      comment
  )

  val update = new Under[BlogPost, PreparedChange[BlogComment], BlogComment](
    "update",
    (post, change) => onPost(post, change.target),
    (_, change) =>
      mine(change.target.user)
      val comment = change.orThrow().apply().target
      comment.version += 1
      comment
  )

  val delete = new Under[BlogPost, BlogComment, Unit](
    "delete",
    onPost,
    (post, comment) =>
      mine(comment.user)
      post.comments = post.comments.filterNot(_ eq comment)
      Repository.remove(comment)
  )

  val reply = new UnderTwo[BlogPost, BlogComment, PreparedChange[BlogCommentReply], BlogCommentReply](
    "reply",
    (post, comment, _) => onPost(post, comment),
    (post, comment, change) =>
      open(post)
      val reply = change.orThrow().apply().target
      reply.user = Some(identity.user)
      comment.comments = comment.comments :+ Repository.persist(reply)
      reply
  )

  val updateReply = new UnderTwo[BlogPost, BlogComment, PreparedChange[BlogCommentReply], BlogCommentReply](
    "updateReply",
    (post, comment, change) => onPost(post, comment) && onComment(comment, change.target),
    (_, _, change) =>
      mine(change.target.user)
      val reply = change.orThrow().apply().target
      reply.version += 1
      reply
  )

  val deleteReply = new UnderTwo[BlogPost, BlogComment, BlogCommentReply, Unit](
    "deleteReply",
    (post, comment, reply) => onPost(post, comment) && onComment(comment, reply),
    (_, comment, reply) =>
      mine(reply.user)
      comment.comments = comment.comments.filterNot(_ eq reply)
      Repository.remove(reply)
  )

  val moderate = new Under2[BlogPost, BlogComment, BlogCommentStatus, Unit](
    "moderate",
    onPost,
    (_, comment, status) =>
      Events.add(s"comment ${comment.id} ${comment.status} -> $status")
      comment.status = status
  )

  val moderateReply = new UnderTwo2[BlogPost, BlogComment, BlogCommentReply, BlogCommentStatus, Unit](
    "moderateReply",
    (post, comment, reply) => onPost(post, comment) && onComment(comment, reply),
    (_, _, reply, status) =>
      Events.add(s"reply ${reply.id} ${reply.status} -> $status")
      reply.status = status
  )

  val report = new Under2[BlogPost, BlogComment, PreparedChange[BlogCommentReport], Unit](
    "report",
    onPost,
    (_, comment, change) =>
      val report = change.orThrow().apply().target
      report.reporter = Some(identity.user)
      report.comment = Some(comment)
      Events.add(s"report ${Repository.persist(report).id} on comment ${comment.id}: ${report.reason}")
  )

  val reportReply = new UnderTwo2[BlogPost, BlogComment, BlogCommentReply, PreparedChange[BlogCommentReport], Unit](
    "reportReply",
    (post, comment, reply) => onPost(post, comment) && onComment(comment, reply),
    (_, comment, reply, change) =>
      val report = change.orThrow().apply().target
      report.reporter = Some(identity.user)
      report.comment = Some(comment)
      report.reply = Some(reply)
      Events.add(s"report ${Repository.persist(report).id} on reply ${reply.id}: ${report.reason}")
  )

object BlogModerationProcess:
  /** Pending comments and replies, and those with unresolved reports. */
  def queue(search: BlogModerationSearch): Table[BlogModerationItem] =
    val reports = Repository.all[BlogCommentReport].filter(!_.resolved)
    val items = for
      post    <- Repository.all[BlogPost]
      comment <- post.comments
      target  <- (None +: comment.comments.map(Some(_)))
      status = target.fold(comment.status)(_.status)
      open   = reports.filter(r => r.comment.contains(comment) && r.reply == target)
      if status == BlogCommentStatus.PENDING || open.nonEmpty
    yield
      val author = target.fold(comment.user)(_.user).fold("")(_.nickName)
      val item = new BlogModerationItem(
        if target.isEmpty then "comment" else "reply",
        post.id,
        comment.id,
        target.map(_.id),
        author,
        target.fold(comment.editor)(_.editor),
        status,
        open.map(r => new BlogModerationReport(r.id, r.reporter.fold("")(_.nickName), r.reason))
      )
      item.addLinks(open.map(r => LinkBuilder.create[BlogModerationController](_.dismiss(r)).withRel("dismiss").build())*)
      item
    new Table(search.page(items), items.size.toLong)

  def dismiss(report: BlogCommentReport): Unit =
    report.resolved = true
    Events.add(s"report ${report.id} dismissed")

object BlogTagsProcess:
  def list(search: BlogTagSearch): Page[BlogTag] =
    val all = Repository.all[BlogTag].sortBy(_.slug)
    val tags = if search.sort.headOption.contains("-slug") then all.reverse else all
    Page(search.page(tags), tags.size.toLong)

  def readBySlug(slug: String): BlogTag = Repository.all[BlogTag].find(_.slug == slug).getOrElse(notFound(s"no tag '$slug'"))

  def create(write: BlogTagWrite): BlogTag =
    if Repository.all[BlogTag].exists(_.slug == write.slug) then throw new BlogRejected(BlogRejected.Code.Conflict, s"the tag '${write.slug}' exists")
    Repository.persist(new BlogTag(write.slug, write.name))

  def update(tag: BlogTag, write: BlogTagUpdate): BlogTag =
    if write.version != tag.version then throw new ProcessRejected(Rejection.VersionConflict, s"version ${write.version}, but the stored one is ${tag.version}")
    tag.name = write.name
    tag.version += 1
    tag

  /** A tag still assigned to posts is not deleted. */
  def delete(tag: BlogTag): Unit =
    val using = Repository.all[BlogPost].count(_.tags.exists(_ eq tag))
    if using > 0 then throw new BlogRejected(BlogRejected.Code.Conflict, s"the tag '${tag.slug}' is assigned to $using posts")
    Repository.remove(tag)

object BlogPostsSectionProcess:
  private def content(slot: StructuredSection): BlogPostsSectionContent =
    slot.content.collect { case c: BlogPostsSectionContent => c }.getOrElse(notFound(s"section ${slot.id} holds no posts"))

  def public(slot: StructuredSection): BlogPostsSectionContent     = content(slot)
  def editorSlot(slot: StructuredSection): BlogPostsSectionContent = content(slot)

  def update(change: PreparedChange[BlogPostsSectionContent]): BlogPostsSectionContent =
    val section = change.orThrow().apply().target
    section.version += 1
    section

/** Posts as Markdown files in a Git repository; the stand-in has no Git and says what it would have done. */
object BlogContentSyncProcess:
  private def result(operation: String, summary: String): BlogContentSyncResult =
    val r = new BlogContentSyncResult
    r.operation = operation
    r.repositoryPath = s"/var/blog/${RuntimeContext.bean[CurrentTenant].id}"
    r.summary = summary
    r

  def pull(): BlogContentSyncResult = result("pull", "Pulled (stand-in: no Git)")

  /** The application commits with the message, or with its default message where none is given. */
  def push(message: String): BlogContentSyncResult =
    val r = result("push", "Committed: " + Option(message).map(_.trim).filter(_.nonEmpty).getOrElse("Blog content (default message)"))
    r.committed = true
    r

  def `import`(pull: Option[Boolean]): BlogContentSyncResult =
    val r = result("import", s"Imported${if pull.contains(true) then " after a pull" else ""}")
    r.postsProcessed = Repository.all[BlogPost].size
    r

  def `export`(push: Option[Boolean]): BlogContentSyncResult =
    val r = result("export", s"Exported${if push.contains(true) then " and pushed" else ""}")
    r.filesProcessed = Repository.all[BlogPost].size
    r

/** The seed: three members, three tags, three posts, a discussion with a pending comment and a report, a section. */
object BlogData:
  final class Ids(val users: Seq[UUID], val tags: Seq[UUID], val posts: Seq[UUID], val comments: Seq[UUID], val reply: UUID, val report: UUID, val section: UUID)

  def seed(): Ids =
    Repository.reset()
    val ada  = Repository.persist(new User("ada"))
    val bob  = Repository.persist(new User("bob"))
    val cy   = Repository.persist(new User("cy"))
    val scala = Repository.persist(new BlogTag("scala", "Scala"))
    val rest  = Repository.persist(new BlogTag("rest", "REST"))
    val other = Repository.persist(new BlogTag("unused", "Unused"))
    val first  = Repository.persist(new BlogPost("First post", "first", "Hello", "en", BlogPostStatus.PUBLISHED, true, Some(ada), Vector(scala, rest)))
    val second = Repository.persist(new BlogPost("Second post", "second", "More", "de", BlogPostStatus.PUBLISHED, false, Some(ada), Vector(scala)))
    val draft  = Repository.persist(new BlogPost("A draft", "draft", "Soon", "en", BlogPostStatus.DRAFT, true, Some(ada), Vector.empty))
    val c1 = Repository.persist(new BlogComment("Nice post"))
    c1.user = Some(bob)
    val c2 = Repository.persist(new BlogComment("Buy cheap watches"))
    c2.user = Some(cy)
    c2.status = BlogCommentStatus.PENDING
    val r1 = Repository.persist(new BlogCommentReply("Thanks"))
    r1.user = Some(ada)
    c1.comments = Vector(r1)
    first.comments = Vector(c1, c2)
    val report = Repository.persist(new BlogCommentReport("spam"))
    report.reporter = Some(bob)
    report.comment = Some(c2)
    val content = Repository.persist(new BlogPostsSectionContent("Latest posts", "What we wrote", 5))
    val section = Repository.persist(new StructuredSection("blog-posts"))
    section.content = Some(content)
    new Ids(Seq(ada.id, bob.id, cy.id), Seq(scala.id, rest.id, other.id), Seq(first.id, second.id, draft.id), Seq(c1.id, c2.id), r1.id, report.id, section.id)
