package gitbucket.core.api

import gitbucket.core.model.{Account, Repository}
import gitbucket.core.service.RepositoryService.RepositoryInfo

import java.util.Date

// https://developer.github.com/v3/repos/
case class ApiRepository(
  id: Long,
  name: String,
  full_name: String,
  description: String,
  fork: Boolean,
  watchers: Int,
  forks: Int,
  `private`: Boolean,
  default_branch: String,
  owner: ApiUser,
  has_issues: Boolean,
  has_wiki: Boolean,
  created_at: Date,
  updated_at: Date,
  pushed_at: Date
) {
  val forks_count = forks
  val watchers_count = watchers
  val url = ApiPath(s"/api/v3/repos/${full_name}")
  val clone_url = ApiPath(s"/git/${full_name}.git")
  val html_url = ApiPath(s"/${full_name}")
  val ssh_url = Some(SshPath(s"/${full_name}.git"))
}

object ApiRepository {
  def apply(
    repository: Repository,
    owner: ApiUser,
    forkedCount: Int = 0,
    watchers: Int = 0
  ): ApiRepository =
    ApiRepository(
      name = repository.repositoryName,
      full_name = s"${repository.userName}/${repository.repositoryName}",
      description = repository.description.getOrElse(""),
      fork = repository.originUserName.isDefined,
      watchers = watchers,
      forks = forkedCount,
      `private` = repository.isPrivate,
      default_branch = repository.defaultBranch,
      owner = owner,
      has_issues = if (repository.options.issuesOption == "DISABLE") false else true,
      has_wiki = repository.options.wikiOption != "DISABLE",
      created_at = repository.registeredDate,
      updated_at = repository.updatedDate,
      pushed_at = repository.lastActivityDate,
      id = repository.repositoryId
    )

  def apply(repositoryInfo: RepositoryInfo, owner: ApiUser): ApiRepository =
    ApiRepository(
      repositoryInfo.repository,
      owner,
      forkedCount = repositoryInfo.forkedCount
    )

  def apply(repositoryInfo: RepositoryInfo, owner: Account): ApiRepository =
    this(repositoryInfo, ApiUser(owner))

  def forDummyPayload(owner: ApiUser): ApiRepository =
    ApiRepository(
      name = "dummy",
      full_name = s"${owner.login}/dummy",
      description = "",
      fork = false,
      watchers = 0,
      forks = 0,
      `private` = false,
      default_branch = "main",
      owner = owner,
      has_issues = true,
      has_wiki = true,
      created_at = new Date(0),
      updated_at = new Date(0),
      pushed_at = new Date(0),
      // Non-zero sentinel so this test-only payload is never mistaken for a real repository
      id = -1L
    )
}
