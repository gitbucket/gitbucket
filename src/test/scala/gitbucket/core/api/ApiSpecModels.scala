package gitbucket.core.api

import java.util.{Calendar, Date, TimeZone}
import gitbucket.core.model.*
import gitbucket.core.plugin.PluginInfo
import gitbucket.core.service.ProtectedBranchService.ProtectedBranchInfo
import gitbucket.core.service.RepositoryService.RepositoryInfo
import gitbucket.core.util.JGitUtil.{CommitInfo, DiffInfo, FileInfo, TagInfo}
import gitbucket.core.util.RepositoryName
import org.eclipse.jgit.diff.DiffEntry.ChangeType
import org.eclipse.jgit.lib.ObjectId

object ApiSpecModels {

  implicit val context: JsonFormat.Context = JsonFormat.Context("http://gitbucket.exmple.com", None)

  val date1: Date = {
    val d = Calendar.getInstance(TimeZone.getTimeZone("UTC"))
    d.set(2011, 3, 14, 16, 0, 49)
    d.getTime
  }

  def date(date: String): Date = {
    val f = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'")
    f.setTimeZone(TimeZone.getTimeZone("UTC"))
    f.parse(date)
  }

  // Models

  val account: Account = Account(
    accountId = 1L,
    userName = "octocat",
    fullName = "The Octocat",
    mailAddress = "octocat@example.com",
    password = "1234",
    isAdmin = false,
    url = None,
    registeredDate = date1,
    updatedDate = date1,
    lastLoginDate = Some(date1),
    image = None,
    isGroupAccount = false,
    isRemoved = false,
    description = None
  )

  val sha1: String = "6dcb09b5b57875f334f61aebed695e2e4193db5e"
  val repo1Name: RepositoryName = RepositoryName("octocat/Hello-World")

  val repository: Repository = Repository(
    userName = repo1Name.owner,
    repositoryName = repo1Name.name,
    isPrivate = false,
    description = Some("This your first repo!"),
    defaultBranch = "main",
    registeredDate = date1,
    updatedDate = date("2011-04-15T10:00:00Z"),
    lastActivityDate = date("2011-04-16T12:30:00Z"),
    originUserName = Some("octopus plus cat"),
    originRepositoryName = Some("Hello World"),
    parentUserName = Some("github"),
    parentRepositoryName = Some("Hello-World"),
    options = RepositoryOptions(
      issuesOption = "PUBLIC",
      externalIssuesUrl = Some("https://external.com/gitbucket"),
      wikiOption = "PUBLIC",
      externalWikiUrl = Some("https://external.com/gitbucket"),
      allowFork = true,
      mergeOptions = "merge-commit,squash,rebase",
      defaultMergeOption = "merge-commit",
      safeMode = true
    ),
    repositoryId = 1L
  )

  val repositoryInfo: RepositoryInfo = RepositoryInfo(
    owner = repo1Name.owner,
    name = repo1Name.name,
    repository = repository,
    issueCount = 1,
    pullCount = 1,
    forkedCount = 1,
    milestoneCount = 1,
    branchList = Seq("main", "develop"),
    tags = Seq(
      TagInfo(
        name = "v1.0",
        time = date("2015-05-05T23:40:27Z"),
        commitId = "id1",
        message = "1.0 released",
        objectId = "id1"
      ),
      TagInfo(
        name = "v2.0",
        time = date("2016-05-05T23:40:27Z"),
        commitId = "id2",
        message = "2.0 released",
        objectId = "id2"
      )
    ),
    managers = Seq("myboss")
  )

  val label: Label = Label(
    userName = repo1Name.owner,
    repositoryName = repo1Name.name,
    labelId = 10,
    labelName = "bug",
    color = "f29513"
  )

  val issue: Issue = Issue(
    userName = repo1Name.owner,
    repositoryName = repo1Name.name,
    issueId = 1347,
    openedUserName = "bear",
    milestoneId = None,
    priorityId = None,
    title = "Found a bug",
    content = Some("I'm having a problem with this."),
    closed = false,
    registeredDate = date1,
    updatedDate = date1,
    isPullRequest = false
  )

  val issuePR: Issue = issue.copy(
    title = "new-feature",
    content = Some("Please pull these awesome changes"),
    closed = true,
    isPullRequest = true
  )

  val issueComment: IssueComment = IssueComment(
    userName = repo1Name.owner,
    repositoryName = repo1Name.name,
    issueId = issue.issueId,
    commentId = 1,
    action = "comment",
    commentedUserName = "bear",
    content = "Me too",
    registeredDate = date1,
    updatedDate = date1
  )

  val pullRequest: PullRequest = PullRequest(
    userName = repo1Name.owner,
    repositoryName = repo1Name.name,
    issueId = issuePR.issueId,
    branch = "main",
    requestUserName = "bear",
    requestRepositoryName = repo1Name.name,
    requestBranch = "new-topic",
    commitIdFrom = sha1,
    commitIdTo = sha1,
    isDraft = true,
    mergedCommitIds = None
  )

  val commitComment: CommitComment = CommitComment(
    userName = repo1Name.owner,
    repositoryName = repo1Name.name,
    commitId = sha1,
    commentId = 29724692,
    commentedUserName = "bear",
    content = "Maybe you should use more emoji on this line.",
    fileName = Some("README.md"),
    oldLine = Some(1),
    newLine = Some(1),
    registeredDate = date("2015-05-05T23:40:27Z"),
    updatedDate = date("2015-05-05T23:40:27Z"),
    issueId = Some(issuePR.issueId),
    originalCommitId = sha1,
    originalOldLine = None,
    originalNewLine = None
  )

  val commitStatus: CommitStatus = CommitStatus(
    commitStatusId = 1,
    userName = repo1Name.owner,
    repositoryName = repo1Name.name,
    commitId = sha1,
    context = "Default",
    state = CommitState.SUCCESS,
    targetUrl = Some("https://ci.example.com/1000/output"),
    description = Some("Build has completed successfully"),
    creator = account.userName,
    registeredDate = date1,
    updatedDate = date1
  )

  val milestone: Milestone = Milestone(
    userName = repo1Name.owner,
    repositoryName = repo1Name.name,
    milestoneId = 1,
    title = "Test milestone",
    description = Some("Milestone description"),
    dueDate = Some(date1),
    closedDate = Some(date1)
  )

  // APIs

  val apiUser: ApiUser = ApiUser(account)

  val apiRepository: ApiRepository = ApiRepository(
    repository = repository,
    owner = apiUser,
    forkedCount = repositoryInfo.forkedCount,
    watchers = 0
  )

  val apiLabel: ApiLabel = ApiLabel(
    label = label,
    repositoryName = repo1Name
  )

  val apiMilestone: ApiMilestone = ApiMilestone(
    repository = repository,
    milestone = milestone,
    open_issue_count = 1,
    closed_issue_count = 1
  )

  val apiIssue: ApiIssue = ApiIssue(
    issue = issue,
    repositoryName = repo1Name,
    user = apiUser,
    assignees = List(apiUser),
    labels = List(apiLabel),
    milestone = Some(apiMilestone)
  )

  val apiNotAssignedIssue: ApiIssue = ApiIssue(
    issue = issue,
    repositoryName = repo1Name,
    user = apiUser,
    assignees = List.empty,
    labels = List(apiLabel),
    milestone = Some(apiMilestone)
  )

  val apiIssuePR: ApiIssue = ApiIssue(
    issue = issuePR,
    repositoryName = repo1Name,
    user = apiUser,
    assignees = List(apiUser),
    labels = List(apiLabel),
    milestone = Some(apiMilestone)
  )

  val apiComment: ApiComment = ApiComment(
    comment = issueComment,
    repositoryName = repo1Name,
    issueId = issueComment.issueId,
    user = apiUser,
    isPullRequest = false
  )

  val apiCommentPR: ApiComment = ApiComment(
    comment = issueComment,
    repositoryName = repo1Name,
    issueId = issueComment.issueId,
    user = apiUser,
    isPullRequest = true
  )

  val apiPullRequest: ApiPullRequest = ApiPullRequest(
    issue = issuePR,
    pullRequest = pullRequest,
    headRepo = apiRepository,
    baseRepo = apiRepository,
    user = apiUser,
    labels = List(apiLabel),
    assignees = List(apiUser),
    mergedComment = Some((issueComment, account))
  )

  val apiPullRequestReviewComment: ApiPullRequestReviewComment = ApiPullRequestReviewComment(
    comment = commitComment,
    commentedUser = apiUser,
    repositoryName = repo1Name,
    issueId = commitComment.issueId.get
  )

  val commitInfo: String => CommitInfo = (id: String) =>
    CommitInfo(
      id = id,
      shortMessage = "short message",
      fullMessage = "full message",
      parents = List("1da452aa92d7db1bc093d266c80a69857718c406"),
      authorTime = date1,
      authorName = account.userName,
      authorEmailAddress = account.mailAddress,
      commitTime = date1,
      committerName = account.userName,
      committerEmailAddress = account.mailAddress,
      None,
      None
    )

  val apiCommitListItem: ApiCommitListItem = ApiCommitListItem(
    commit = commitInfo(sha1),
    repositoryName = repo1Name
  )

  val apiCommit: ApiCommit = {
    val commit = commitInfo(sha1)
    ApiCommit(
      id = commit.id,
      message = commit.fullMessage,
      timestamp = commit.commitTime,
      added = Nil,
      removed = Nil,
      modified = List("README.md"),
      author = ApiPersonIdent.author(commit),
      committer = ApiPersonIdent.committer(commit)
    )(repo1Name)
  }

  val apiCommits: ApiCommits = ApiCommits(
    repositoryName = repo1Name,
    commitInfo = commitInfo(sha1),
    diffs = Seq(
      DiffInfo(
        changeType = ChangeType.MODIFY,
        oldPath = "doc/README.md",
        newPath = "doc/README.md",
        oldContent = None,
        newContent = None,
        oldIsImage = false,
        newIsImage = false,
        oldObjectId = None,
        newObjectId = Some(sha1),
        oldMode = "old_mode",
        newMode = "new_mode",
        tooLarge = false,
        patch = Some("""@@ -1 +1,2 @@
                       |-body1
                       |\ No newline at end of file
                       |+body1
                       |+body2
                       |\ No newline at end of file""".stripMargin)
      )
    ),
    author = Some(account),
    committer = Some(account),
    commentCount = 2
  )

  val apiCommitStatus: ApiCommitStatus = ApiCommitStatus(
    status = commitStatus,
    creator = apiUser
  )

  val apiCombinedCommitStatus: ApiCombinedCommitStatus = ApiCombinedCommitStatus(
    sha = sha1,
    statuses = Iterable((commitStatus, account)),
    repository = apiRepository
  )

  val apiBranchProtectionOutput: ApiBranchProtectionResponse = ApiBranchProtectionResponse(
    info = ProtectedBranchInfo(
      owner = repo1Name.owner,
      repository = repo1Name.name,
      branch = "main",
      enabled = true,
      contexts = Some(Seq("continuous-integration/travis-ci")),
      enforceAdmins = true,
      restrictionsUsers = Some(Seq("octocat"))
    ),
    restrictionsAccounts = Seq(account)
  )

  val apiBranchProtectionInput: ApiBranchProtectionRequest = ApiBranchProtectionRequest(
    enabled = true,
    required_status_checks = Some(
      ApiBranchProtectionRequest.Status(contexts = Seq("continuous-integration/travis-ci"))
    ),
    restrictions = Some(ApiBranchProtectionRequest.Restrictions(users = Seq("admin"))),
    enforce_admins = None
  )

  val apiBranch: ApiBranch = ApiBranch(
    name = "main",
    commit = ApiBranchCommit(sha1),
    protection = apiBranchProtectionOutput
  )(
    repositoryName = repo1Name
  )

  val apiBranchForList: ApiBranchForList = ApiBranchForList(
    name = "main",
    commit = ApiBranchCommit(sha1)
  )

  val apiContents: ApiContents = ApiContents(
    fileInfo = FileInfo(
      id = ObjectId.fromString(sha1),
      isDirectory = false,
      name = "README.md",
      path = "doc/README.md",
      message = "message",
      commitId = sha1,
      time = date1,
      author = account.userName,
      mailAddress = account.mailAddress,
      linkUrl = None
    ),
    repositoryName = repo1Name,
    content = Some("README".getBytes("UTF-8"))
  )

  val apiEndPoint: ApiEndPoint = ApiEndPoint()

  val apiError: ApiError = ApiError(
    message = "A repository with this name already exists on this account",
    documentation_url = Some("https://developer.github.com/v3/repos/#create")
  )

  val apiGroup: ApiGroup = ApiGroup(
    account.copy(
      isAdmin = true,
      isGroupAccount = true,
      description = Some("Admin group")
    )
  )

  val apiPlugin: ApiPlugin = ApiPlugin(
    plugin = PluginInfo(
      pluginId = "gist",
      pluginName = "Gist Plugin",
      pluginVersion = "4.16.0",
      gitbucketVersion = Some("4.30.1"),
      description = "Provides Gist feature on GitBucket.",
      pluginClass = null,
      pluginJar = new java.io.File("gitbucket-gist-plugin-gitbucket_4.30.0-SNAPSHOT-4.17.0.jar"),
      classLoader = null
    )
  )

  val apiPusher: ApiPusher = ApiPusher(account)

  // have both urls as https, as the expected samples are using https
  val gitHubContext: JsonFormat.Context = JsonFormat.Context("https://api.github.com", Some("https://api.github.com"))

  val apiRefHeadsMaster: ApiRef = ApiRef(
    ref = "refs/heads/main",
    url = ApiPath("/repos/gitbucket/gitbucket/git/refs/heads/main"),
    node_id = "MDM6UmVmOTM1MDc0NjpyZWZzL2hlYWRzL21hc3Rlcg==",
    `object` = ApiRefCommit(
      sha = "6b2d124d092402f2c2b7131caada05ead9e7de6d",
      `type` = "commit",
      url = ApiPath("/repos/gitbucket/gitbucket/git/commits/6b2d124d092402f2c2b7131caada05ead9e7de6d")
    )
  )

  val apiRefTag: ApiRef = ApiRef(
    ref = "refs/tags/1.0",
    url = ApiPath("/repos/gitbucket/gitbucket/git/refs/tags/1.0"),
    node_id = "MDM6UmVmOTM1MDc0NjpyZWZzL3RhZ3MvMS4w",
    `object` = ApiRefCommit(
      sha = "1f164ecf2f59190afc8d7204a221c739e707df4c",
      `type` = "tag",
      url = ApiPath("/repos/gitbucket/gitbucket/git/tags/1f164ecf2f59190afc8d7204a221c739e707df4c")
    )
  )

  val assetFileName: String = "010203040a0b0c0d"

  val releaseAsset: ReleaseAsset = ReleaseAsset(
    userName = repo1Name.owner,
    repositoryName = repo1Name.name,
    tag = "tag1",
    fileName = assetFileName,
    label = "release.zip",
    size = 100,
    uploader = account.userName,
    registeredDate = date("2011-04-17T09:00:00Z"),
    updatedDate = date("2011-04-17T09:30:00Z")
  )

  val releaseTag: ReleaseTag = ReleaseTag(
    userName = repo1Name.owner,
    repositoryName = repo1Name.name,
    name = "release1",
    tag = "tag1",
    author = account.userName,
    content = Some("content"),
    registeredDate = date("2011-04-17T08:00:00Z"),
    updatedDate = date("2011-04-18T08:00:00Z")
  )

  val apiReleaseAsset: ApiReleaseAsset = ApiReleaseAsset(releaseAsset, repo1Name)

  val apiRelease: ApiRelease = ApiRelease(releaseTag, Seq(releaseAsset), account, repo1Name)

  // JSON String for APIs

  val jsonUser: String = """{
       |"id":1,
       |"login":"octocat",
       |"name":"The Octocat",
       |"email":"octocat@example.com",
       |"type":"User",
       |"site_admin":false,
       |"created_at":"2011-04-14T16:00:49Z",
       |"url":"http://gitbucket.exmple.com/api/v3/users/octocat",
       |"html_url":"http://gitbucket.exmple.com/octocat",
       |"avatar_url":"http://gitbucket.exmple.com/octocat/_avatar"
       |}""".stripMargin

  val jsonRepository: String = s"""{
       |"id":1,
       |"name":"Hello-World",
       |"full_name":"octocat/Hello-World",
       |"description":"This your first repo!",
       |"fork":true,
       |"watchers":0,
       |"forks":1,
       |"private":false,
       |"default_branch":"main",
       |"owner":$jsonUser,
       |"has_issues":true,
       |"has_wiki":true,
       |"created_at":"2011-04-14T16:00:49Z",
       |"updated_at":"2011-04-15T10:00:00Z",
       |"pushed_at":"2011-04-16T12:30:00Z",
       |"forks_count":1,
       |"watchers_count":0,
       |"url":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World",
       |"clone_url":"http://gitbucket.exmple.com/git/octocat/Hello-World.git",
       |"html_url":"http://gitbucket.exmple.com/octocat/Hello-World"
       |}""".stripMargin

  val jsonLabel: String =
    """{"name":"bug","color":"f29513","url":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World/labels/bug"}"""

  val jsonMilestone: String = """{
      |"url":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World/milestones/1",
      |"html_url":"http://gitbucket.exmple.com/octocat/Hello-World/milestone/1",
      |"id":1,
      |"number":1,
      |"state":"closed",
      |"title":"Test milestone",
      |"description":"Milestone description",
      |"open_issues":1,"closed_issues":1,
      |"closed_at":"2011-04-14T16:00:49Z",
      |"due_on":"2011-04-14T16:00:49Z"
      |}""".stripMargin

  val jsonIssue: String = s"""{
       |"number":1347,
       |"title":"Found a bug",
       |"user":$jsonUser,
       |"assignees":[$jsonUser],
       |"labels":[$jsonLabel],
       |"state":"open",
       |"created_at":"2011-04-14T16:00:49Z",
       |"updated_at":"2011-04-14T16:00:49Z",
       |"body":"I'm having a problem with this.",
       |"milestone":$jsonMilestone,
       |"id":0,
       |"assignee":$jsonUser,
       |"comments_url":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World/issues/1347/comments",
       |"html_url":"http://gitbucket.exmple.com/octocat/Hello-World/issues/1347"
       |}""".stripMargin

  val jsonNotAssignedIssue: String = s"""{
       |"number":1347,
       |"title":"Found a bug",
       |"user":$jsonUser,
       |"assignees":[],
       |"labels":[$jsonLabel],
       |"state":"open",
       |"created_at":"2011-04-14T16:00:49Z",
       |"updated_at":"2011-04-14T16:00:49Z",
       |"body":"I'm having a problem with this.",
       |"milestone":$jsonMilestone,
       |"id":0,
       |"comments_url":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World/issues/1347/comments",
       |"html_url":"http://gitbucket.exmple.com/octocat/Hello-World/issues/1347"
       |}""".stripMargin

  val jsonIssuePR: String = s"""{
       |"number":1347,
       |"title":"new-feature",
       |"user":$jsonUser,
       |"assignees":[$jsonUser],
       |"labels":[$jsonLabel],
       |"state":"closed",
       |"created_at":"2011-04-14T16:00:49Z",
       |"updated_at":"2011-04-14T16:00:49Z",
       |"body":"Please pull these awesome changes",
       |"milestone":$jsonMilestone,
       |"id":0,
       |"assignee":$jsonUser,
       |"comments_url":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World/issues/1347/comments",
       |"html_url":"http://gitbucket.exmple.com/octocat/Hello-World/pull/1347",
       |"pull_request":{
       |"url":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World/pulls/1347",
       |"html_url":"http://gitbucket.exmple.com/octocat/Hello-World/pull/1347"}
       |}""".stripMargin

  val jsonPullRequest: String = s"""{
       |"number":1347,
       |"state":"closed",
       |"updated_at":"2011-04-14T16:00:49Z",
       |"created_at":"2011-04-14T16:00:49Z",
       |"head":{"sha":"6dcb09b5b57875f334f61aebed695e2e4193db5e","ref":"new-topic","repo":$jsonRepository,"label":"new-topic","user":$jsonUser},
       |"base":{"sha":"6dcb09b5b57875f334f61aebed695e2e4193db5e","ref":"main","repo":$jsonRepository,"label":"main","user":$jsonUser},
       |"merged":true,
       |"merged_at":"2011-04-14T16:00:49Z",
       |"merged_by":$jsonUser,
       |"title":"new-feature",
       |"body":"Please pull these awesome changes",
       |"user":$jsonUser,
       |"labels":[$jsonLabel],
       |"assignees":[$jsonUser],
       |"draft":true,
       |"id":0,
       |"assignee":$jsonUser,
       |"html_url":"http://gitbucket.exmple.com/octocat/Hello-World/pull/1347",
       |"url":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World/pulls/1347",
       |"commits_url":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World/pulls/1347/commits",
       |"review_comments_url":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World/pulls/1347/comments",
       |"review_comment_url":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World/pulls/comments/{number}",
       |"comments_url":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World/issues/1347/comments",
       |"statuses_url":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World/statuses/6dcb09b5b57875f334f61aebed695e2e4193db5e"
       |}""".stripMargin

  val jsonPullRequestReviewComment: String = s"""{
       |"id":29724692,
       |"path":"README.md",
       |"commit_id":"6dcb09b5b57875f334f61aebed695e2e4193db5e",
       |"user":$jsonUser,
       |"body":"Maybe you should use more emoji on this line.",
       |"created_at":"2015-05-05T23:40:27Z",
       |"updated_at":"2015-05-05T23:40:27Z",
       |"url":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World/pulls/comments/29724692",
       |"html_url":"http://gitbucket.exmple.com/octocat/Hello-World/pull/1347#discussion_r29724692",
       |"pull_request_url":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World/pulls/1347",
       |"_links":{
         |"self":{"href":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World/pulls/comments/29724692"},
         |"html":{"href":"http://gitbucket.exmple.com/octocat/Hello-World/pull/1347#discussion_r29724692"},
         |"pull_request":{"href":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World/pulls/1347"}}
       |}""".stripMargin

  val jsonComment: String = s"""{
       |"id":1,
       |"user":$jsonUser,
       |"body":"Me too",
       |"created_at":"2011-04-14T16:00:49Z",
       |"updated_at":"2011-04-14T16:00:49Z",
       |"html_url":"http://gitbucket.exmple.com/octocat/Hello-World/issues/1347#comment-1"
       |}""".stripMargin

  val jsonCommentPR: String = s"""{
       |"id":1,
       |"user":$jsonUser,
       |"body":"Me too",
       |"created_at":"2011-04-14T16:00:49Z",
       |"updated_at":"2011-04-14T16:00:49Z",
       |"html_url":"http://gitbucket.exmple.com/octocat/Hello-World/pull/1347#comment-1"
       |}""".stripMargin

  val jsonCommitListItem: String = s"""{
       |"sha":"6dcb09b5b57875f334f61aebed695e2e4193db5e",
       |"commit":{
         |"message":"full message",
         |"author":{"name":"octocat","email":"octocat@example.com","date":"2011-04-14T16:00:49Z"},
         |"committer":{"name":"octocat","email":"octocat@example.com","date":"2011-04-14T16:00:49Z"},
         |"url":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World/git/commits/6dcb09b5b57875f334f61aebed695e2e4193db5e"
       |},
       |"parents":[{
         |"sha":"1da452aa92d7db1bc093d266c80a69857718c406",
         |"url":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World/commits/1da452aa92d7db1bc093d266c80a69857718c406"}],
       |"url":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World/commits/6dcb09b5b57875f334f61aebed695e2e4193db5e"
       |}""".stripMargin

  val jsonCommit: String => String = (id: String) => s"""{
       |"id":"$id",
       |"message":"full message",
       |"timestamp":"2011-04-14T16:00:49Z",
       |"added":[],
       |"removed":[],
       |"modified":["README.md"],
       |"author":{"name":"octocat","email":"octocat@example.com","date":"2011-04-14T16:00:49Z"},
       |"committer":{"name":"octocat","email":"octocat@example.com","date":"2011-04-14T16:00:49Z"},
       |"url":"http://gitbucket.exmple.com/api/v3/octocat/Hello-World/commits/$id",
       |"html_url":"http://gitbucket.exmple.com/octocat/Hello-World/commit/$id"
       |}""".stripMargin

  val jsonCommits: String = s"""{
       |"url":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World/commits/6dcb09b5b57875f334f61aebed695e2e4193db5e",
       |"sha":"6dcb09b5b57875f334f61aebed695e2e4193db5e",
       |"html_url":"http://gitbucket.exmple.com/octocat/Hello-World/commit/6dcb09b5b57875f334f61aebed695e2e4193db5e",
       |"comment_url":"http://gitbucket.exmple.com",
       |"commit":{
         |"url":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World/commits/6dcb09b5b57875f334f61aebed695e2e4193db5e",
         |"author":{"name":"octocat","email":"octocat@example.com","date":"2011-04-14T16:00:49Z"},
         |"committer":{"name":"octocat","email":"octocat@example.com","date":"2011-04-14T16:00:49Z"},
         |"message":"short message",
         |"comment_count":2,
         |"tree":{"url":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World/tree/6dcb09b5b57875f334f61aebed695e2e4193db5e","sha":"6dcb09b5b57875f334f61aebed695e2e4193db5e"}
       |},
       |"author":$jsonUser,
       |"committer":$jsonUser,
       |"parents":[{
         |"url":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World/tree/1da452aa92d7db1bc093d266c80a69857718c406",
         |"sha":"1da452aa92d7db1bc093d266c80a69857718c406"}],
       |"stats":{"additions":2,"deletions":1,"total":3},
       |"files":[{
         |"filename":"doc/README.md",
         |"additions":2,
         |"deletions":1,
         |"changes":3,
         |"status":"modified",
         |"raw_url":"http://gitbucket.exmple.com/octocat/Hello-World/raw/6dcb09b5b57875f334f61aebed695e2e4193db5e/doc/README.md",
         |"blob_url":"http://gitbucket.exmple.com/octocat/Hello-World/blob/6dcb09b5b57875f334f61aebed695e2e4193db5e/doc/README.md",
         |"patch":"@@ -1 +1,2 @@\\n-body1\\n\\\\ No newline at end of file\\n+body1\\n+body2\\n\\\\ No newline at end of file"}]
       |}""".stripMargin

  val jsonCommitStatus: String = s"""{
       |"created_at":"2011-04-14T16:00:49Z",
       |"updated_at":"2011-04-14T16:00:49Z",
       |"state":"success",
       |"target_url":"https://ci.example.com/1000/output",
       |"description":"Build has completed successfully",
       |"id":1,
       |"context":"Default",
       |"creator":$jsonUser,
       |"url":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World/commits/6dcb09b5b57875f334f61aebed695e2e4193db5e/statuses"
       |}""".stripMargin

  val jsonCombinedCommitStatus: String = s"""{
       |"state":"success",
       |"sha":"6dcb09b5b57875f334f61aebed695e2e4193db5e",
       |"total_count":1,
       |"statuses":[$jsonCommitStatus],
       |"repository":$jsonRepository,
       |"url":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World/commits/6dcb09b5b57875f334f61aebed695e2e4193db5e/status"
       |}""".stripMargin

  val jsonBranchProtectionOutput: String =
    """{
       |"url":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World/branches/main/protection",
       |"enabled":true,
       |"required_status_checks":{
         |"url":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World/branches/main/protection/required_status_checks",
         |"enforcement_level":"everyone",
         |"contexts":["continuous-integration/travis-ci"],
         |"contexts_url":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World/branches/main/protection/required_status_checks/contexts"
       |},
       |"restrictions":{
         |"url":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World/branches/main/protection/restrictions",
         |"users_url":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World/branches/main/protection/restrictions/users",
         |"teams_url":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World/branches/main/protection/restrictions/teams",
         |"apps_url":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World/branches/main/protection/restrictions/apps",
         |"users":[{
           |"id":1,
           |"login":"octocat",
           |"type":"User",
           |"site_admin":false,
           |"url":"http://gitbucket.exmple.com/api/v3/users/octocat",
           |"html_url":"http://gitbucket.exmple.com/octocat",
           |"avatar_url":"http://gitbucket.exmple.com/octocat/_avatar"
         |}],
         |"teams":[],
         |"apps":[]
       |},
       |"enforce_admins":{
         |"enabled":true
       |}
       |}""".stripMargin

  val jsonBranchProtectionInput: String =
    """{
      |"enabled":true,
      |"required_status_checks":{
        |"enforcement_level":"everyone",
        |"contexts":["continuous-integration/travis-ci"]
      |},
      |"restrictions":{
        |"users":["admin"]
      |}
    |}""".stripMargin

  val jsonBranch = s"""{
       |"name":"main",
       |"commit":{"sha":"6dcb09b5b57875f334f61aebed695e2e4193db5e"},
       |"protection":$jsonBranchProtectionOutput,
       |"_links":{
         |"self":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World/branches/main",
         |"html":"http://gitbucket.exmple.com/octocat/Hello-World/tree/main"}
       |}""".stripMargin

  val jsonBranchForList: String = """{"name":"main","commit":{"sha":"6dcb09b5b57875f334f61aebed695e2e4193db5e"}}"""

  val jsonContents: String =
    """{
       |"type":"file",
       |"name":"README.md",
       |"path":"doc/README.md",
       |"sha":"6dcb09b5b57875f334f61aebed695e2e4193db5e",
       |"content":"UkVBRE1F",
       |"encoding":"base64",
       |"download_url":"http://gitbucket.exmple.com/api/v3/repos/octocat/Hello-World/raw/6dcb09b5b57875f334f61aebed695e2e4193db5e/doc/README.md"
       |}""".stripMargin

  val jsonEndPoint: String = """{"rate_limit_url":"http://gitbucket.exmple.com/api/v3/rate_limit"}"""

  val jsonError: String = """{
       |"message":"A repository with this name already exists on this account",
       |"documentation_url":"https://developer.github.com/v3/repos/#create"
       |}""".stripMargin

  val jsonGroup: String = """{
       |"id":1,
       |"login":"octocat",
       |"description":"Admin group",
       |"created_at":"2011-04-14T16:00:49Z",
       |"url":"http://gitbucket.exmple.com/api/v3/orgs/octocat",
       |"html_url":"http://gitbucket.exmple.com/octocat",
       |"avatar_url":"http://gitbucket.exmple.com/octocat/_avatar"
       |}""".stripMargin

  val jsonPlugin: String = """{
       |"id":"gist",
       |"name":"Gist Plugin",
       |"version":"4.16.0",
       |"description":"Provides Gist feature on GitBucket.",
       |"jarFileName":"gitbucket-gist-plugin-gitbucket_4.30.0-SNAPSHOT-4.17.0.jar"
       |}""".stripMargin

  val jsonPusher: String = """{"name":"octocat","email":"octocat@example.com"}"""

  // I checked all refs in gitbucket repo, and there appears to be only type "commit" and type "tag"
  val jsonRef: String = """{"ref":"refs/heads/featureA","object":{"sha":"6dcb09b5b57875f334f61aebed695e2e4193db5e"}}"""

  val jsonRefHeadsMain: String =
    """{
      |"ref": "refs/heads/main",
      |"node_id": "MDM6UmVmOTM1MDc0NjpyZWZzL2hlYWRzL21hc3Rlcg==",
      |"url": "https://api.github.com/repos/gitbucket/gitbucket/git/refs/heads/main",
      |"object": {
      |"sha": "6b2d124d092402f2c2b7131caada05ead9e7de6d",
      |"type": "commit",
      |"url": "https://api.github.com/repos/gitbucket/gitbucket/git/commits/6b2d124d092402f2c2b7131caada05ead9e7de6d"
      |}
      |}""".stripMargin

  val jsonRefTag: String =
    """{
      |"ref": "refs/tags/1.0",
      |"node_id": "MDM6UmVmOTM1MDc0NjpyZWZzL3RhZ3MvMS4w",
      |"url": "https://api.github.com/repos/gitbucket/gitbucket/git/refs/tags/1.0",
      |"object": {
      |"sha": "1f164ecf2f59190afc8d7204a221c739e707df4c",
      |"type": "tag",
      |"url": "https://api.github.com/repos/gitbucket/gitbucket/git/tags/1f164ecf2f59190afc8d7204a221c739e707df4c"
      |}
      |}""".stripMargin

  val jsonReleaseAsset: String =
    s"""{
      |"name":"release.zip",
      |"size":100,
      |"content_type":"application/zip",
      |"created_at":"2011-04-17T09:00:00Z",
      |"updated_at":"2011-04-17T09:30:00Z",
      |"label":"release.zip",
      |"file_id":"${assetFileName}",
      |"browser_download_url":"http://gitbucket.exmple.com/octocat/Hello-World/releases/tag1/assets/${assetFileName}"
      |}""".stripMargin

  val jsonRelease: String =
    s"""{
       |"name":"release1",
       |"tag_name":"tag1",
       |"body":"content",
       |"author":${jsonUser},
       |"assets":[${jsonReleaseAsset}],
       |"created_at":"2011-04-17T08:00:00Z",
       |"updated_at":"2011-04-18T08:00:00Z"
       |}""".stripMargin
}
