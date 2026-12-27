package gitbucket.core.api

import gitbucket.core.service.SystemSettingsService.SshAddress
import org.json4s.{Extraction, Formats, JString, JValue, jvalue2extractable, jvalue2monadic}
import org.json4s.jackson.JsonMethods
import org.scalatest.Assertion
import org.scalatest.funsuite.AnyFunSuite

class JsonFormatSpec extends AnyFunSuite {
  import ApiSpecModels.*
  implicit val format: Formats = JsonFormat.jsonFormats

  private def expected(json: String) = json.replaceAll("\n", "")
  def normalizeJson(json: String): JValue = {
    org.json4s.jackson.parseJson(json)
  }
  def assertEqualJson(actual: String, expected: String): Assertion = {
    assert(normalizeJson(actual) == normalizeJson(expected))
  }

  test("apiUser") {
    assert(JsonFormat(apiUser) == expected(jsonUser))
  }
  test("apiRepository") {
    assert(JsonFormat(apiRepository) == expected(jsonRepository))
  }
  test("apiRepository's ssh_url is the web UI's clone URL: scp-style on port 22, ssh:// with the port otherwise") {
    for (
      (port, url) <- Seq(
        22 -> "git@gitbucket.example.com:octocat/Hello-World.git",
        29418 -> "ssh://git@gitbucket.example.com:29418/octocat/Hello-World.git"
      )
    ) {
      val address = SshAddress("gitbucket.example.com", port, "git")
      val context = JsonFormat.Context("https://gitbucket.example.com", Some(address.getUrl))
      val sshUrl = normalizeJson(JsonFormat(apiRepository)(context)) \ "ssh_url"
      assert(sshUrl == JString(url))
      assert(url == address.getUrl(repo1Name.owner, repo1Name.name))
      val formats = JsonFormat.jsonFormats + JsonFormat.sshPathSerializer(context)
      assert(Extraction.extract[SshPath](JString(url))(formats, implicitly) == SshPath("/octocat/Hello-World.git"))
    }
  }
  test("apiRepository of a repository without wiki or issues") {
    val options = repository.options.copy(issuesOption = "DISABLE", wikiOption = "DISABLE")
    val api = ApiRepository(repository.copy(options = options), apiUser)
    assert((api.has_issues, api.has_wiki) == (false, false))
  }
  test("apiCommit") {
    assert(JsonFormat(apiCommit) == expected(jsonCommit(sha1)))
  }
  test("apiComment") {
    assert(JsonFormat(apiComment) == expected(jsonComment))
    assert(JsonFormat(apiCommentPR) == expected(jsonCommentPR))
  }
  test("apiCommitListItem") {
    assert(JsonFormat(apiCommitListItem) == expected(jsonCommitListItem))
  }
  test("apiCommitStatus") {
    assert(JsonFormat(apiCommitStatus) == expected(jsonCommitStatus))
  }
  test("apiCombinedCommitStatus") {
    assert(JsonFormat(apiCombinedCommitStatus) == expected(jsonCombinedCommitStatus))
  }
  test("apiLabel") {
    assert(JsonFormat(apiLabel) == expected(jsonLabel))
  }
  test("apiIssue") {
    assert(JsonFormat(apiIssue) == expected(jsonIssue))
    assert(JsonFormat(apiNotAssignedIssue) == expected(jsonNotAssignedIssue))
    assert(JsonFormat(apiIssuePR) == expected(jsonIssuePR))
  }
  test("apiPullRequest") {
    assert(JsonFormat(apiPullRequest) == expected(jsonPullRequest))
  }
  test("apiPullRequestReviewComment") {
    assert(JsonFormat(apiPullRequestReviewComment) == expected(jsonPullRequestReviewComment))
  }
  test("serialize apiBranchProtection") {
    assert(JsonFormat(apiBranchProtectionOutput) == expected(jsonBranchProtectionOutput))
  }
  test("deserialize apiBranchProtection") {
    assert(
      JsonMethods.parse(jsonBranchProtectionInput).extract[ApiBranchProtectionResponse] == apiBranchProtectionInput
    )
  }
  test("apiBranch") {
    assert(JsonFormat(apiBranch) == expected(jsonBranch))
    assert(JsonFormat(apiBranchForList) == expected(jsonBranchForList))
  }
  test("apiCommits") {
    assert(JsonFormat(apiCommits) == expected(jsonCommits))
  }
  test("apiContents") {
    assert(JsonFormat(apiContents) == expected(jsonContents))
  }
  test("apiEndPoint") {
    assert(JsonFormat(apiEndPoint) == expected(jsonEndPoint))
  }
  test("apiError") {
    assert(JsonFormat(apiError) == expected(jsonError))
  }
  test("apiGroup") {
    assert(JsonFormat(apiGroup) == expected(jsonGroup))
  }
  test("apiPlugin") {
    assert(JsonFormat(apiPlugin) == expected(jsonPlugin))
  }
  test("apiPusher") {
    assert(JsonFormat(apiPusher) == expected(jsonPusher))
  }
  test("apiRefHead") {
    assertEqualJson(JsonFormat(apiRefHeadsMaster)(gitHubContext), jsonRefHeadsMain)
  }
  test("apiRefTag") {
    assertEqualJson(JsonFormat(apiRefTag)(gitHubContext), jsonRefTag)
  }
  test("apiReleaseAsset") {
    assert(JsonFormat(apiReleaseAsset) == expected(jsonReleaseAsset))
  }
  test("apiRelease") {
    assert(JsonFormat(apiRelease) == expected(jsonRelease))
  }
}
