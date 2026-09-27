package gitbucket.core.servlet

import java.io.File
import java.util
import java.util.Date
import scala.util.Using
import gitbucket.core.api
import gitbucket.core.api.JsonFormat.Context
import gitbucket.core.model.WebHook
import gitbucket.core.plugin.{GitRepositoryRouting, PluginRegistry}
import gitbucket.core.service.IssuesService.IssueSearchCondition
import gitbucket.core.service.WebHookService.*
import gitbucket.core.service.*
import gitbucket.core.util.Implicits.*
import gitbucket.core.util.*
import gitbucket.core.model.Profile.profile.blockingApi.*
import gitbucket.core.model.activity.{
  BaseActivityInfo,
  CloseIssueInfo,
  CreateBranchInfo,
  CreateTagInfo,
  CreateWikiPageInfo,
  DeleteBranchInfo,
  DeleteTagInfo,
  DeleteWikiInfo,
  EditWikiPageInfo,
  PushInfo
}
import gitbucket.core.util.JGitUtil.CommitInfo
// Imported names have higher precedence than names, defined in other files.
// If Database is not bound by explicit import, then "Database" refers to the Database introduced by the wildcard import above.
import gitbucket.core.servlet.Database

import org.eclipse.jgit.api.Git
import org.eclipse.jgit.http.server.GitServlet
import org.eclipse.jgit.lib.*
import org.eclipse.jgit.transport.*
import org.eclipse.jgit.transport.resolver.*
import org.slf4j.LoggerFactory
import javax.servlet.ServletConfig
import javax.servlet.http.{HttpServletRequest, HttpServletResponse}
import org.eclipse.jgit.diff.DiffEntry.ChangeType
import org.eclipse.jgit.internal.storage.file.FileRepository
import org.json4s.Formats
import org.json4s.convertToJsonInput
import org.json4s.jackson.Serialization.*

/**
 * Provides Git repository via HTTP.
 *
 * This servlet provides only Git repository functionality.
 * Authentication is provided by [[GitAuthenticationFilter]].
 */
class GitRepositoryServlet extends GitServlet with SystemSettingsService {

  private implicit val jsonFormats: Formats = gitbucket.core.api.JsonFormat.jsonFormats

  override def init(config: ServletConfig): Unit = {
    setReceivePackFactory(new GitBucketReceivePackFactory())
    setRepositoryResolver(new GitBucketRepositoryResolver)
    super.init(config)
  }

  override def service(req: HttpServletRequest, res: HttpServletResponse): Unit = {
    val agent = req.getHeader("USER-AGENT")
    val index = req.getRequestURI.lastIndexOf(".git")
    if (index >= 0 && (agent == null || agent.toLowerCase.indexOf("git") < 0)) {
      // redirect for browsers
      val paths = req.getRequestURI.substring(0, index).split("/")
      res.sendRedirect(baseUrl(req) + "/" + paths.dropRight(1).last + "/" + paths.last)

    } else if (req.getMethod.toUpperCase == "POST" && req.getRequestURI.endsWith("/info/lfs/objects/batch")) {
      withLockRepository(req) {
        serviceGitLfsBatchAPI(req, res)
      }
    } else {
      // response for git client
      withLockRepository(req) {
        super.service(req, res)
      }
    }
  }

  private def withLockRepository[T](req: HttpServletRequest)(f: => T): T = {
    if (req.hasAttribute(Keys.Request.RepositoryLockOwner)) {
      val owner = req.getAttribute(Keys.Request.RepositoryLockOwner).asInstanceOf[String]
      val repository = req.getAttribute(Keys.Request.RepositoryLockRepository).asInstanceOf[String]
      LockUtil.lockRepository(owner, repository) {
        f
      }
    } else {
      f
    }
  }

  /**
   * Provides GitLFS Batch API
   * https://github.com/git-lfs/git-lfs/blob/master/docs/api/batch.md
   */
  protected def serviceGitLfsBatchAPI(req: HttpServletRequest, res: HttpServletResponse): Unit = {
    val batchRequest = read[GitLfs.BatchRequest](req.getInputStream)
    val settings = loadSystemSettings()

    settings.baseUrl match {
      case None => {
        throw new IllegalStateException("lfs.server_url is not configured.")
      }
      case Some(baseUrl) => {
        val index = req.getRequestURI.lastIndexOf(".git")
        if (index >= 0) {
          req.getRequestURI.substring(0, index).split("/").reverse match {
            case Array(repository, owner, _*) =>
              val timeout = System.currentTimeMillis + (60000 * 10) // 10 min.
              val batchResponse = batchRequest.operation match {
                case "upload" if !req.hasAttribute(Keys.Request.LfsUploadAllowed) =>
                  res.setStatus(HttpServletResponse.SC_UNAUTHORIZED)
                  res.setHeader("LFS-Authenticate", "Basic realm=\"GitBucket\"")
                  GitLfs.BatchUploadResponse("basic", Nil)
                case "upload" =>
                  GitLfs.BatchUploadResponse(
                    "basic",
                    batchRequest.objects.map { requestObject =>
                      GitLfs.BatchResponseObject(
                        requestObject.oid,
                        requestObject.size,
                        authenticated = true,
                        GitLfs.Actions(
                          upload = Some(
                            GitLfs.Action(
                              href = baseUrl + "/git-lfs/" + owner + "/" + repository + "/" + requestObject.oid,
                              header = Map(
                                "Authorization" -> StringUtil.signToken(
                                  s"$timeout $owner/$repository upload ${requestObject.oid}"
                                )
                              ),
                              expires_at = new Date(timeout)
                            )
                          )
                        )
                      )
                    }
                  )
                case "download" =>
                  GitLfs.BatchUploadResponse(
                    "basic",
                    batchRequest.objects.map { requestObject =>
                      GitLfs.BatchResponseObject(
                        requestObject.oid,
                        requestObject.size,
                        authenticated = true,
                        GitLfs.Actions(
                          download = Some(
                            GitLfs.Action(
                              href = baseUrl + "/git-lfs/" + owner + "/" + repository + "/" + requestObject.oid,
                              header = Map(
                                "Authorization" -> StringUtil.signToken(
                                  s"$timeout $owner/$repository download ${requestObject.oid}"
                                )
                              ),
                              expires_at = new Date(timeout)
                            )
                          )
                        )
                      )
                    }
                  )
              }

              res.setContentType("application/vnd.git-lfs+json")
              Using.resource(res.getWriter) { out =>
                out.print(write(batchResponse))
                out.flush()
              }
          }
        }
      }
    }
  }
}

class GitBucketRepositoryResolver extends RepositoryResolver[HttpServletRequest] {

  override def open(req: HttpServletRequest, name: String): Repository = {
    // Rewrite repository path if routing is marched
    PluginRegistry()
      .getRepositoryRouting("/" + name)
      .map { case GitRepositoryRouting(urlPattern, localPath, _) =>
        val path = urlPattern.r.replaceFirstIn(name, localPath)
        new FileRepository(new File(Directory.GitBucketHome, path))
      }
      .getOrElse {
        new FileRepository(new File(Directory.RepositoryHome, name))
      }
  }

}

class GitBucketReceivePackFactory extends ReceivePackFactory[HttpServletRequest] with SystemSettingsService {

  private val logger = LoggerFactory.getLogger(classOf[GitBucketReceivePackFactory])

  override def create(request: HttpServletRequest, db: Repository): ReceivePack = {
    val receivePack = new ReceivePack(db)

    if (PluginRegistry().getRepositoryRouting(request.gitRepositoryPath).isEmpty) {
      val pusher = request.getAttribute(Keys.Request.UserName).asInstanceOf[String]

      logger.debug("requestURI: " + request.getRequestURI)
      logger.debug("pusher:" + pusher)

      val paths = request.paths
      val owner = paths(1)
      val repository = paths(2).stripSuffix(".git")

      logger.debug("repository:" + owner + "/" + repository)

      val settings = loadSystemSettings()
      val baseUrl = settings.baseUrl(request)
      val sshUrl = settings.sshUrl

      if (!repository.endsWith(".wiki")) {
        val hook = new CommitLogHook(owner, repository, pusher, baseUrl, sshUrl)
        receivePack.setPreReceiveHook(hook)
        receivePack.setPostReceiveHook(hook)
      }

      if (repository.endsWith(".wiki")) {
        receivePack.setPostReceiveHook(
          new WikiCommitHook(owner, repository.stripSuffix(".wiki"), pusher, baseUrl, sshUrl)
        )
      }
    }

    receivePack
  }
}

import scala.jdk.CollectionConverters.*

class CommitLogHook(owner: String, repository: String, pusher: String, baseUrl: String, sshUrl: Option[String])
    extends PostReceiveHook
    with PreReceiveHook
    with RepositoryService
    with AccountService
    with IssuesService
    with ActivityService
    with MergeService
    with PullRequestService
    with WebHookService
    with LabelsService
    with PrioritiesService
    with MilestonesService
    with WebHookPullRequestService
    with WebHookPullRequestReviewCommentService
    with CommitsService
    with SystemSettingsService
    with ProtectedBranchService
    with RequestCache {

  private val logger = LoggerFactory.getLogger(classOf[CommitLogHook])
  private var newCommitIds: Seq[String] = Nil

  def onPreReceive(receivePack: ReceivePack, commands: java.util.Collection[ReceiveCommand]): Unit = {
    Database() withTransaction { implicit session =>
      try {
        commands.asScala.foreach { command =>
          // call pre-commit hook
          PluginRegistry().getReceiveHooks
            .flatMap(_.preReceive(owner, repository, receivePack, command, pusher, mergePullRequest = false))
            .headOption
            .foreach { error =>
              command.setResult(ReceiveCommand.Result.REJECTED_OTHER_REASON, error)
            }
        }
        Using.resource(Git.open(Directory.getRepositoryDir(owner, repository))) { git =>
          commands.asScala.foreach { command =>
            val commits = getCommits(git, command)
            if (commits.size < 100) {
              newCommitIds = commits
                .takeWhile { commit =>
                  !existCommit(git, commit)
                }
                .map(_.id)
            } else {
              val allCommits = JGitUtil.getAllCommitIds(git)
              newCommitIds = commits.collect {
                case commit if !allCommits.contains(commit.id) =>
                  commit.id
              }
            }
          }
        }
      } catch {
        case ex: Exception =>
          logger.error(ex.toString, ex)
          throw ex
      }
    }
  }

  private def existCommit(git: Git, commit: CommitInfo): Boolean = {
    JGitUtil.getBranchesOfCommit(git, commit.id).nonEmpty
  }

  private def getCommits(git: Git, command: ReceiveCommand): Seq[CommitInfo] = {
    val refName = command.getRefName.split("/")
    if (refName(1) == "tags") {
      Nil
    } else {
      command.getType match {
        case ReceiveCommand.Type.DELETE => Nil
        case _                          => JGitUtil.getCommitLog(git, command.getOldId, command.getNewId)
      }
    }
  }

  def onPostReceive(receivePack: ReceivePack, commands: java.util.Collection[ReceiveCommand]): Unit = {
    val settings = loadSystemSettings()

    Database() withTransaction { implicit session =>
      try {
        Using.resource(Git.open(Directory.getRepositoryDir(owner, repository))) { git =>
          JGitUtil.removeCache(git)

          commands.asScala.foreach { command =>
            logger.debug(s"commandType: ${command.getType}, refName: ${command.getRefName}")
            implicit val apiContext: Context = api.JsonFormat.Context(baseUrl, sshUrl)
            val refName = command.getRefName.split("/")
            val branchName = refName.drop(2).mkString("/")
            val commits = getCommits(git, command)

            val repositoryInfo = getRepository(owner, repository).get

            // Update default branch if repository is empty and pushed branch is not current default branch
            if (JGitUtil.isEmpty(git) && commits.nonEmpty && branchName != repositoryInfo.repository.defaultBranch) {
              saveRepositoryDefaultBranch(owner, repository, branchName)
              // Change repository HEAD
              Using.resource(Git.open(Directory.getRepositoryDir(owner, repository))) { git =>
                git.getRepository.updateRef(Constants.HEAD, true).link(Constants.R_HEADS + branchName)
              }
            }

            // Retrieve all issue count in the repository
            val issueCount =
              countIssue(IssueSearchCondition(state = "open"), IssueSearchOption.Issues, owner -> repository) +
                countIssue(IssueSearchCondition(state = "closed"), IssueSearchOption.Issues, owner -> repository)

            // Extract new commit and apply issue comment
            val defaultBranch = repositoryInfo.repository.defaultBranch
            val pushedIds = scala.collection.mutable.Set[String]()
            val newCommits = commits.collect {
              case commit if newCommitIds.contains(commit.id) && !pushedIds.contains(commit.id) =>
                if (issueCount > 0) {
                  pushedIds.add(commit.id)
                  createIssueComment(owner, repository, commit)
                  // close issues
                  if (
                    refName(
                      1
                    ) == "heads" && branchName == defaultBranch && command.getType == ReceiveCommand.Type.UPDATE
                  ) {
                    getAccountByUserName(pusher).foreach { pusherAccount =>
                      closeIssuesFromMessage(commit.fullMessage, pusher, owner, repository).foreach { issueId =>
                        getIssue(owner, repository, issueId.toString).foreach { issue =>
                          callIssuesWebHook("closed", repositoryInfo, issue, pusherAccount, settings)
                          val closeIssueInfo =
                            CloseIssueInfo(owner, repository, pusherAccount.userName, issue.issueId, issue.title)
                          recordActivity(closeIssueInfo)
                          PluginRegistry().getIssueHooks
                            .foreach(_.closedByCommitComment(issue, repositoryInfo, commit.fullMessage, pusherAccount))
                        }
                      }
                    }
                  }
                }
                commit
            }.toList

            // set PR as merged
            val pulls = getPullRequestsByBranch(owner, repository, branchName, Some(false))
            pulls.foreach { pull =>
              if (
                commits.exists { c =>
                  c.id == pull.commitIdTo
                }
              ) {
                markMergeAndClosePullRequest(pusher, owner, repository, pull)
                getAccountByUserName(pusher).foreach { pusherAccount =>
                  callPullRequestWebHook("closed", repositoryInfo, pull.issueId, pusherAccount, settings)
                }
              }
            }

            // record activity
            if (refName(1) == "heads") {
              command.getType match {
                case ReceiveCommand.Type.CREATE =>
                  val createBranchInfo = CreateBranchInfo(owner, repository, pusher, branchName)
                  recordActivity(createBranchInfo)
                case ReceiveCommand.Type.UPDATE =>
                  val pushInfo = PushInfo(owner, repository, pusher, branchName, newCommits)
                  recordActivity(pushInfo)
                case ReceiveCommand.Type.DELETE =>
                  val deleteBranchInfo = DeleteBranchInfo(owner, repository, pusher, branchName)
                  recordActivity(deleteBranchInfo)
                case _ =>
              }
            } else if (refName(1) == "tags") {
              command.getType match {
                case ReceiveCommand.Type.CREATE =>
                  val createTagInfo = CreateTagInfo(owner, repository, pusher, branchName)
                  recordActivity(createTagInfo)
                case ReceiveCommand.Type.DELETE =>
                  val deleteTagInfo = DeleteTagInfo(owner, repository, pusher, branchName)
                  recordActivity(deleteTagInfo)
                case _ =>
              }
            }

            if (refName(1) == "heads") {
              command.getType match {
                case ReceiveCommand.Type.CREATE | ReceiveCommand.Type.UPDATE |
                    ReceiveCommand.Type.UPDATE_NONFASTFORWARD =>
                  getAccountByUserName(pusher).foreach { pusherAccount =>
                    updatePullRequests(owner, repository, branchName, pusherAccount, "synchronize", settings)
                  }
                case _ =>
              }
            }

            // call web hook
            callWebHookOf(owner, repository, WebHook.Push, settings) {
              for {
                pusherAccount <- getAccountByUserName(pusher)
                ownerAccount <- getAccountByUserName(owner)
              } yield {
                WebHookPushPayload(
                  git,
                  pusherAccount,
                  command.getRefName,
                  repositoryInfo,
                  newCommits,
                  ownerAccount,
                  newId = command.getNewId,
                  oldId = command.getOldId
                )
              }
            }
            if (command.getType == ReceiveCommand.Type.CREATE) {
              callWebHookOf(owner, repository, WebHook.Create, settings) {
                for {
                  pusherAccount <- getAccountByUserName(pusher)
                  ownerAccount <- getAccountByUserName(owner)
                } yield {
                  val refType = if (refName(1) == "tags") "tag" else "branch"
                  WebHookCreatePayload(
                    pusherAccount,
                    repositoryInfo,
                    ownerAccount,
                    ref = command.getRefName,
                    refType = refType
                  )
                }
              }
            }

            // call post-commit hook
            PluginRegistry().getReceiveHooks
              .foreach(_.postReceive(owner, repository, receivePack, command, pusher, mergePullRequest = false))
          }
        }
        // update repository last modified time.
        updateLastActivityDate(owner, repository)
      } catch {
        case ex: Exception =>
          logger.error(ex.toString, ex)
          throw ex
      }
    }
  }

}

class WikiCommitHook(owner: String, repository: String, pusher: String, baseUrl: String, sshUrl: Option[String])
    extends PostReceiveHook
    with WebHookService
    with AccountService
    with RepositoryService
    with ActivityService
    with SystemSettingsService
    with RequestCache {

  private val logger = LoggerFactory.getLogger(classOf[WikiCommitHook])

  override def onPostReceive(receivePack: ReceivePack, commands: util.Collection[ReceiveCommand]): Unit = {
    val settings = loadSystemSettings()

    Database() withTransaction { implicit session =>
      try {
        commands.asScala.headOption.foreach { command =>
          implicit val apiContext: Context = api.JsonFormat.Context(baseUrl, sshUrl)
          val refName = command.getRefName.split("/")
          val commitIds = if (refName(1) == "tags") {
            None
          } else {
            command.getType match {
              case ReceiveCommand.Type.DELETE => None
              case _                          => Some((command.getOldId, command.getNewId))
            }
          }

          commitIds.foreach { case (oldCommitId, newCommitId) =>
            val commits = Using.resource(Git.open(Directory.getWikiRepositoryDir(owner, repository))) { git =>
              JGitUtil.getCommitLog(git, oldCommitId, newCommitId).flatMap { commit =>
                val diffs =
                  JGitUtil.getDiffs(git = git, from = None, to = commit.id, fetchContent = false, makePatch = false)
                diffs.collect {
                  case diff if diff.newPath.toLowerCase.endsWith(".md") =>
                    val action = mapToAction(diff.changeType)
                    val fileName = diff.newPath
                    updateLastActivityDate(owner, repository)
                    buildWikiRecord(action, owner, repository, commit, fileName).foreach(recordActivity)
                    (action, fileName.dropRight(".md".length), commit.id)
                }
              }
            }

            val pages = commits
              .groupBy { case (_, pageName, _) => pageName }
              .map { case (pageName, commits) =>
                val (commitHeadAction, _, _) = commits.head
                val (_, _, commitLastId) = commits.last
                (commitHeadAction, pageName, commitLastId)
              }

            callWebHookOf(owner, repository, WebHook.Gollum, settings) {
              for {
                pusherAccount <- getAccountByUserName(pusher)
                repositoryUser <- getAccountByUserName(owner)
                repositoryInfo <- getRepository(owner, repository)
              } yield {
                WebHookGollumPayload(pages.toSeq, repositoryInfo, repositoryUser, pusherAccount)
              }
            }
          }
        }
      } catch {
        case ex: Exception =>
          logger.error(ex.toString, ex)
          throw ex
      }
    }
  }

  private[this] def mapToAction(changeType: ChangeType): String = changeType match {
    case ChangeType.ADD | ChangeType.RENAME => "created"
    case ChangeType.MODIFY                  => "edited"
    case ChangeType.DELETE                  => "deleted"
    case other                              =>
      logger.error(s"Unsupported Wiki action: $other")
      "unsupported action"
  }

  private[this] def buildWikiRecord(
    action: String,
    owner: String,
    repo: String,
    commit: CommitInfo,
    fileName: String
  ): Option[BaseActivityInfo] = {
    val pageName = fileName.dropRight(".md".length)
    action match {
      case "created" => Some(CreateWikiPageInfo(owner, repo, commit.committerName, pageName))
      case "edited"  => Some(EditWikiPageInfo(owner, repo, commit.committerName, pageName, commit.id))
      case "deleted" => Some(DeleteWikiInfo(owner, repo, commit.committerName, pageName))
      case other     =>
        logger.info(s"Attempted to build wiki record for unsupported action: $other")
        None
    }
  }
}

object GitLfs {

  case class BatchRequest(
    operation: String,
    transfers: Seq[String],
    objects: Seq[BatchRequestObject]
  )

  case class BatchRequestObject(
    oid: String,
    size: Long
  )

  case class BatchUploadResponse(
    transfer: String,
    objects: Seq[BatchResponseObject]
  )

  case class BatchResponseObject(
    oid: String,
    size: Long,
    authenticated: Boolean,
    actions: Actions
  )

  case class Actions(
    download: Option[Action] = None,
    upload: Option[Action] = None
  )

  case class Action(
    href: String,
    header: Map[String, String] = Map.empty,
    expires_at: Date
  )

  case class Error(
    message: String
  )

}
