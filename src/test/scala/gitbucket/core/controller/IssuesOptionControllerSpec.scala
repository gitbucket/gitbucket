package gitbucket.core.controller

import gitbucket.core.TestingGitBucketServer
import org.scalatest.BeforeAndAfterAll
import org.scalatest.funsuite.AnyFunSuite

/**
 * Comments, edits and the pages around issues and pull requests follow the repository's issuesOption.
 *
 * Need to run `sbt package` before running this test.
 */
class IssuesOptionControllerSpec extends AnyFunSuite with BeforeAndAfterAll {

  // TestingGitBucketServer sets gitbucket.home; later specs in the same JVM (DirectorySpec) expect it unchanged
  private val previousHome = Option(System.getProperty("gitbucket.home"))
  private lazy val server = new TestingGitBucketServer(19991)

  private val Repo = "restricted"
  private val IssueTitle = "SECRET-ISSUE-TITLE"
  private val CommentBody = "SECRET-COMMENT-BODY"
  private val PullTitle = "SECRET-PULL-TITLE"
  private var rootCommentId = ""
  private var guestCommentId = ""

  private def assertStatus(response: server.ApiResponse, expected: Int, label: String): Unit =
    assert(response.status == expected, s"$label: expected $expected but got ${response.status}")

  private def assertCreated(response: server.ApiResponse, label: String): Unit =
    assert(response.status / 100 == 2, s"$label: $response")

  private def commentId(response: server.ApiResponse): String =
    """"id"\s*:\s*(\d+)""".r.findFirstMatchIn(response.body).map(_.group(1)).get

  private def setIssuesOption(repo: String, issuesOption: String): Unit =
    assertStatus(
      server.postForm(
        s"/root/$repo/settings/options",
        Seq(
          "isPrivate" -> "false",
          "issuesOption" -> issuesOption,
          "wikiOption" -> "PUBLIC",
          "allowFork" -> "true",
          "mergeOptions" -> "merge-commit",
          "defaultMergeOption" -> "merge-commit",
          "safeMode" -> "true"
        ),
        "root",
        "root"
      ),
      302,
      s"set issuesOption of $repo"
    )

  private def rootComments(): String = server.getApi(s"/api/v3/repos/root/$Repo/issues/1/comments", "root", "root").body

  override def beforeAll(): Unit = {
    server.createUser("guest", "guest", "guest@example.invalid", "root", "root")
    server.createUser("developer", "developer", "developer@example.invalid", "root", "root")

    // Public repository whose issues are open to every signed-in user at first
    val repo = server.client("root", "root").createRepository(Repo).autoInit(true).create()
    setIssuesOption(Repo, "ALL")
    val api = s"/api/v3/repos/root/$Repo"
    assertStatus(
      server.putApi(s"$api/collaborators/developer", """{"permission":"push"}""", "root", "root"),
      200,
      "add"
    )
    assertCreated(server.postApi(s"$api/milestones", """{"title":"m1"}""", "root", "root"), "milestone")
    assertCreated(
      server.postApi(s"$api/issues", s"""{"title":"$IssueTitle","body":"b","milestone":1}""", "root", "root"),
      "issue 1"
    )
    val rootComment = server.postApi(s"$api/issues/1/comments", s"""{"body":"$CommentBody"}""", "root", "root")
    assertCreated(rootComment, "root comment")
    rootCommentId = commentId(rootComment)
    val guestComment = server.postApi(s"$api/issues/1/comments", """{"body":"guest comment"}""", "guest", "guest")
    assertCreated(guestComment, "guest comment")
    guestCommentId = commentId(guestComment)
    assertCreated(server.postApi(s"$api/issues", """{"title":"guest issue"}""", "guest", "guest"), "issue 2")
    val sha = repo.getBranch("main").getSHA1
    repo.createRef("refs/heads/feature", sha)
    repo.createContent().branch("feature").content("x").message("Change").path("file.txt").commit()
    assert(repo.createPullRequest(PullTitle, "feature", "main", "").getNumber == 3)

    setIssuesOption(Repo, "PRIVATE")
  }

  override def afterAll(): Unit = {
    server.close()
    previousHome.fold(System.clearProperty("gitbucket.home"))(System.setProperty("gitbucket.home", _))
  }

  test("only users who can read the issues can read their comments and labels in the API") {
    val api = s"/api/v3/repos/root/$Repo/issues"
    for (path <- Seq(s"$api/1/comments", s"$api/comments/$rootCommentId", s"$api/1/labels")) {
      val guest = server.getApi(path, "guest", "guest")
      assertStatus(guest, 401, s"guest GET $path")
      assert(!guest.body.contains(CommentBody), path)
      assertStatus(server.getApi(path, "developer", "developer"), 200, s"developer GET $path")
    }
  }

  test("only users who can create issues can comment") {
    val before = rootComments()
    val api = s"/api/v3/repos/root/$Repo/issues/1/comments"
    assertStatus(server.postApi(api, """{"body":"guest via api"}""", "guest", "guest"), 401, "guest API comment")
    val form = Seq("issueId" -> "1", "content" -> "guest via web")
    assertStatus(server.postForm(s"/root/$Repo/issue_comments/new", form, "guest", "guest"), 401, "guest comment")
    assertStatus(server.postForm(s"/root/$Repo/issue_comments/state", form, "guest", "guest"), 401, "guest state")
    assert(rootComments() == before)

    assertStatus(server.postApi(api, """{"body":"developer via api"}""", "developer", "developer"), 200, "developer")
  }

  test("users who can no longer create issues can't change their earlier issues and comments") {
    val before = rootComments()
    val web = s"/root/$Repo"
    val content = Seq("issueId" -> "1", "content" -> "changed")
    assertStatus(server.postForm(s"$web/issue_comments/edit/$guestCommentId", content, "guest", "guest"), 401, "edit")
    assertStatus(server.postForm(s"$web/issue_comments/delete/$guestCommentId", Nil, "guest", "guest"), 401, "delete")
    assertStatus(server.getPage(s"$web/issue_comments/_data/$guestCommentId", "guest", "guest"), 401, "comment data")
    val api = s"/api/v3/repos/root/$Repo/issues/comments/$guestCommentId"
    assertStatus(server.patchApi(api, """{"body":"changed"}""", "guest", "guest"), 401, "API edit")
    assertStatus(server.deleteApi(api, "guest", "guest"), 401, "API delete")
    assert(rootComments() == before)

    assertStatus(
      server.postForm(s"$web/issues/edit_title/2", Seq("title" -> "changed"), "guest", "guest"),
      401,
      "title"
    )
    assertStatus(server.postForm(s"$web/issues/edit/2", Seq("content" -> "changed"), "guest", "guest"), 401, "body")
    assertStatus(server.getPage(s"$web/issues/_data/2", "guest", "guest"), 401, "issue data")
    assert(server.getApi(s"/api/v3/repos/root/$Repo/issues/2", "root", "root").body.contains("guest issue"))
  }

  test("pages that show issues or pull requests need the right to read issues") {
    val web = s"/root/$Repo"
    for (
      path <- Seq(
        s"$web/pull/3/commits",
        s"$web/pull/3/files",
        s"$web/pull/3/mergeguide",
        s"$web/milestone/1",
        s"$web/issues/milestones",
        s"$web/search?q=SECRET&type=issues",
        s"$web/search?q=SECRET&type=pulls"
      )
    ) {
      val guest = server.getPage(path, "guest", "guest")
      assertStatus(guest, 401, s"guest GET $path")
      assert(!guest.body.contains("SECRET"), path)
      assertStatus(server.getPage(path, "developer", "developer"), 200, s"developer GET $path")
    }
    assert(server.getPage(s"$web/milestone/1", "developer", "developer").body.contains(IssueTitle))
    assert(server.getPage(s"$web/pull/3/commits", "developer", "developer").body.contains(PullTitle))
  }

  test("the new issue form needs the right to create issues") {
    server.client("root", "root").createRepository("issues_all").autoInit(true).create()
    server.client("root", "root").createRepository("issues_public").autoInit(true).create()
    setIssuesOption("issues_all", "ALL")
    setIssuesOption("issues_public", "PUBLIC")

    assert(server.getAnonymousApiStatus("/root/issues_all/issues/new") == 401, "anonymous, ALL")
    assert(server.getAnonymousApiStatus("/root/issues_public/issues/new") == 401, "anonymous, PUBLIC")
    assertStatus(server.getPage("/root/issues_public/issues/new", "guest", "guest"), 401, "guest, PUBLIC")
    assertStatus(server.getPage("/root/issues_all/issues/new", "guest", "guest"), 200, "guest, ALL")
    assertStatus(server.getPage(s"/root/$Repo/issues/new", "guest", "guest"), 401, "guest, PRIVATE")
    assertStatus(server.getPage(s"/root/$Repo/issues/new", "developer", "developer"), 200, "developer, PRIVATE")
  }
}
