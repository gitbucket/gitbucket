package gitbucket.core.api

import gitbucket.core.TestingGitBucketServer
import gitbucket.core.util.FileUtil
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.transport.{RefSpec, RemoteRefUpdate, UsernamePasswordCredentialsProvider}
import org.apache.http.client.methods.{HttpGet, HttpPost, HttpPut}
import org.apache.http.entity.StringEntity
import org.apache.http.impl.client.HttpClients
import org.apache.http.util.EntityUtils
import org.json4s.*
import org.json4s.jackson.JsonMethods.parse
import org.scalatest.BeforeAndAfterAll
import org.scalatest.funsuite.AnyFunSuite

import java.util.Base64
import scala.jdk.CollectionConverters.*
import scala.util.Using

/**
 * Write collaborators may push, but not change the repository settings, as in the web UI.
 *
 * Need to run `sbt package` before running this test.
 */
class ApiPermissionSpec extends AnyFunSuite with BeforeAndAfterAll {

  // TestingGitBucketServer sets gitbucket.home; later specs in the same JVM (DirectorySpec) expect it unchanged
  private val previousHome = Option(System.getProperty("gitbucket.home"))
  private lazy val server = new TestingGitBucketServer(19992)

  override def beforeAll(): Unit = {
    server.client("root", "root").createRepository("settings_repo").autoInit(true).create()
    server.createUser("developer", "developer", "developer@example.invalid", "root", "root")
    val added = server.putApi(
      "/api/v3/repos/root/settings_repo/collaborators/developer",
      """{"permission":"push"}""",
      "root",
      "root"
    )
    assert(added.status == 200, s"Expected 200 but got ${added.status}")
  }

  override def afterAll(): Unit = {
    server.close()
    previousHome.fold(System.clearProperty("gitbucket.home"))(System.setProperty("gitbucket.home", _))
  }

  private def assertStatus(response: server.ApiResponse, expected: Int, label: String): Unit =
    assert(response.status == expected, s"$label: expected $expected but got ${response.status}")

  test("webhook APIs require the owner role") {
    val hook = """{"config":{"url":"http://example.invalid/hook","content_type":"json"},"events":["push"]}"""
    val path = "/api/v3/repos/root/settings_repo/hooks"
    assertStatus(server.postApi(path, hook, "root", "root"), 200, "owner creates")
    assertStatus(server.getApi(path, "root", "root"), 200, "owner lists")

    assertStatus(server.getApi(path, "developer", "developer"), 401, "developer lists")
    assertStatus(server.getApi(s"$path/1", "developer", "developer"), 401, "developer gets")
    assertStatus(server.postApi(path, hook, "developer", "developer"), 401, "developer creates")
    assertStatus(server.patchApi(s"$path/1", hook, "developer", "developer"), 401, "developer updates")
    assertStatus(server.deleteApi(s"$path/1", "developer", "developer"), 401, "developer deletes")
    assertStatus(server.getApi(s"$path/1", "root", "root"), 200, "hook still there")
  }

  test("deleting a branch protection requires the owner role") {
    val protect = server.patchApi(
      "/api/v3/repos/root/settings_repo/branches/main",
      """{"protection":{"enabled":true}}""",
      "root",
      "root"
    )
    assertStatus(protect, 200, "owner protects")
    val path = "/api/v3/repos/root/settings_repo/branches/main/protection"
    assertStatus(server.deleteApi(path, "developer", "developer"), 401, "developer deletes")
    assertStatus(server.getApi(path, "root", "root"), 200, "protection still there")
  }

  test("pull requests can't take a branch from a repository the user can't read") {
    server.createUser("alice", "alice", "alice@example.invalid", "root", "root")
    val secret = server.client("alice", "alice").createRepository("same_name").private_(true).autoInit(true).create()
    secret.createRef("refs/heads/secret", secret.getBranch("main").getSHA1)
    secret.createContent().content("secret").path("secret.txt").message("Add secret").branch("secret").commit()
    val secretId = secret.getBranch("secret").getSHA1
    server.createUser("bob", "bob", "bob@example.invalid", "root", "root")
    val own = server.client("bob", "bob").createRepository("same_name").autoInit(true).create()

    val api = server.postApi(
      "/api/v3/repos/bob/same_name/pulls",
      """{"title":"Copy","head":"alice:secret","base":"main"}""",
      "bob",
      "bob"
    )
    assertStatus(api, 404, "API")
    val web = server.postForm(
      "/bob/same_name/pulls/new",
      Seq(
        "title" -> "Copy",
        "targetUserName" -> "bob",
        "targetBranch" -> "main",
        "requestUserName" -> "alice",
        "requestRepositoryName" -> "same_name",
        "requestBranch" -> "secret",
        "commitIdFrom" -> own.getBranch("main").getSHA1,
        "commitIdTo" -> secretId,
        "isDraft" -> "false"
      ),
      "bob",
      "bob"
    )
    assertStatus(web, 401, s"web form (${web.body})")
  }

  test("the compare page doesn't show an origin repository the user can't read") {
    server.createUser("carol", "carol", "carol@example.invalid", "root", "root")
    server.client("carol", "carol").createRepository("compare_repo").autoInit(true).create()
    server.createUser("dave", "dave", "dave@example.invalid", "root", "root")
    val fork = server.forkRepositoryViaApi("carol", "compare_repo", None, "dave", "dave")
    assert(fork.status == 202, s"fork: ${fork.status} ${fork.body}")
    server.waitForRepository(server.client("dave", "dave"), "dave/compare_repo")

    val compare = "/dave/compare_repo/compare/carol:main...dave:main"
    assertStatus(server.getPage(compare, "dave", "dave"), 200, "origin readable")
    val privateOrigin = server.postForm(
      "/carol/compare_repo/settings/options",
      Seq(
        "isPrivate" -> "true",
        "issuesOption" -> "ALL",
        "wikiOption" -> "ALL",
        "allowFork" -> "true",
        "mergeOptions" -> "merge-commit",
        "defaultMergeOption" -> "merge-commit",
        "safeMode" -> "true"
      ),
      "carol",
      "carol"
    )
    assertStatus(privateOrigin, 302, s"make the origin private (${privateOrigin.body})")
    assertStatus(server.getPage("/dave/compare_repo", "dave", "dave"), 200, "own fork")
    assertStatus(server.getPage(compare, "dave", "dave"), 404, "origin private")
  }

  test("Update branch can't push to a protected branch the user may not push to") {
    val repo = server.client("root", "root").createRepository("update_repo").autoInit(true).create()
    assertStatus(
      server.putApi(
        "/api/v3/repos/root/update_repo/collaborators/developer",
        """{"permission":"push"}""",
        "root",
        "root"
      ),
      200,
      "developer added"
    )
    val protect = server.patchApi(
      "/api/v3/repos/root/update_repo/branches/main",
      """{"protection":{"enabled":true,"restrictions":{"users":["root"]}}}""",
      "root",
      "root"
    )
    assertStatus(protect, 200, "owner protects")
    val mainId = repo.getBranch("main").getSHA1
    val asDeveloper = server.client("developer", "developer").getRepository("root/update_repo")
    asDeveloper.createRef("refs/heads/feature", mainId)
    asDeveloper.createContent().content("change").path("change.txt").message("Change").branch("feature").commit()
    val pull = server.postApi(
      "/api/v3/repos/root/update_repo/pulls",
      """{"title":"Into feature","head":"main","base":"feature"}""",
      "developer",
      "developer"
    )
    assertStatus(pull, 200, "developer opens a pull request from main into feature")

    server.postForm("/root/update_repo/pull/1/update_branch", Nil, "developer", "developer")
    assert(repo.getBranch("main").getSHA1 == mainId, "main was changed")
  }

  test("the refs API and git push keep branch protection and refs/pull") {
    val repo = server.client("root", "root").createRepository("refs_repo").autoInit(true).create()
    assertStatus(
      server
        .putApi("/api/v3/repos/root/refs_repo/collaborators/developer", """{"permission":"push"}""", "root", "root"),
      200,
      "developer added"
    )
    val mainId = repo.getBranch("main").getSHA1
    val asDeveloper = server.client("developer", "developer").getRepository("root/refs_repo")
    asDeveloper.createRef("refs/heads/other", mainId)
    asDeveloper.createContent().content("other").path("other.txt").message("Other").branch("other").commit()
    val otherId = asDeveloper.getBranch("other").getSHA1
    asDeveloper.createRef("refs/heads/unrelated", mainId)
    assertStatus(
      server.patchApi(
        "/api/v3/repos/root/refs_repo/branches/main",
        """{"protection":{"enabled":true,"restrictions":{"users":["root"]}}}""",
        "root",
        "root"
      ),
      200,
      "owner protects"
    )

    val workTree = java.nio.file.Files.createTempDirectory("refs_repo").toFile
    val pushed =
      try {
        val credentials = new UsernamePasswordCredentialsProvider("developer", "developer")
        Using.resource(
          Git
            .cloneRepository()
            .setURI(s"http://localhost:${server.port}/git/root/refs_repo.git")
            .setCredentialsProvider(credentials)
            .setDirectory(workTree)
            .call()
        ) { git =>
          git
            .push()
            .setCredentialsProvider(credentials)
            .setRefSpecs(new RefSpec("HEAD:refs/pull/99/merge"))
            .call()
            .asScala
            .flatMap(_.getRemoteUpdates.asScala)
            .exists(_.getStatus == RemoteRefUpdate.Status.OK)
        }
      } finally FileUtil.deleteIfExists(workTree)

    val path = "/api/v3/repos/root/refs_repo/git/refs"
    val accepted = (Seq(
      "update protected" -> server
        .patchApi(s"$path/heads/main", s"""{"sha":"$otherId","force":false}""", "developer", "developer")
        .status,
      "delete protected" -> server.deleteApi(s"$path/heads/main", "developer", "developer").status,
      "create refs/pull" -> server
        .postApi(path, s"""{"ref":"refs/pull/99/head","sha":"$otherId"}""", "developer", "developer")
        .status
    ) ++ Seq("git push to refs/pull" -> (if (pushed) 200 else 400))).filter(_._2 < 400)
    assert(accepted.isEmpty, accepted.map { case (label, status) => s"$label: $status" }.mkString(", "))
    assert(repo.getBranch("main").getSHA1 == mainId, "main was changed")
    assertStatus(server.deleteApi(s"$path/heads/unrelated", "developer", "developer"), 204, "delete unprotected")
  }

  test("branch protection takes login names and returns the users as objects, as GitHub does") {
    server.client("root", "root").createRepository("restricted_repo").autoInit(true).create()
    server.createUser("leaver", "leaver", "leaver@example.invalid", "root", "root")
    val branch = "/api/v3/repos/root/restricted_repo/branches/main"
    val protect = server.patchApi(
      branch,
      """{"protection":{"enabled":true,"required_status_checks":{"contexts":["build","test"]},"restrictions":{"users":["root","leaver"]}}}""",
      "root",
      "root"
    )
    assertStatus(protect, 200, "owner protects")

    def check(json: JValue, label: String): Unit = {
      val restrictions = json \ "restrictions"
      val JArray(users) = restrictions \ "users": @unchecked
      assert(users.map(_ \ "login").toSet == Set(JString("root"), JString("leaver")), label)
      assert(users.sizeIs == 2, label)
      assert(users.forall(user => (user \ "id").isInstanceOf[JInt]), label)
      assert(users.forall(user => user \ "name" == JNothing && user \ "email" == JNothing), label)
      Seq("url" -> "", "users_url" -> "/users", "teams_url" -> "/teams", "apps_url" -> "/apps").foreach {
        case (field, path) =>
          val JString(url) = restrictions \ field: @unchecked
          assert(url.endsWith(s"$branch/protection/restrictions$path"), label)
      }
      assert(restrictions \ "teams" == JArray(Nil), label)
      assert(restrictions \ "apps" == JArray(Nil), label)
      assert((json \ "required_status_checks" \ "contexts").children.sizeIs == 2, label)
    }
    def checkAll(label: String): Unit = {
      check(parse(server.getApi(branch, "root", "root").body) \ "protection", s"$label: branch")
      check(parse(server.getApi(s"$branch/protection", "root", "root").body), s"$label: protection")
      val statusChecks = parse(server.getApi(s"$branch/protection/required_status_checks", "root", "root").body)
      assert((statusChecks \ "contexts").children.toSet == Set(JString("build"), JString("test")), label)
      val page = server.getPage("/root/restricted_repo/settings/branches/main", "root", "root")
      assertStatus(page, 200, s"$label: settings page")
      Seq("root", "leaver").foreach { user =>
        assert(page.body.contains(s"addUserToListHTML('$user', '#restrictions-user-list')"), s"$label: settings page")
      }
    }
    check(parse(protect.body) \ "protection", "reply to the update")
    checkAll("enabled accounts")

    server.suspendUser("leaver", "root", "root")
    checkAll("a disabled account")
  }

  test("merging respects the push restrictions of the base branch") {
    val repo = server.client("root", "root").createRepository("merge_repo").autoInit(true).create()
    assertStatus(
      server
        .putApi("/api/v3/repos/root/merge_repo/collaborators/developer", """{"permission":"push"}""", "root", "root"),
      200,
      "developer added"
    )
    val mainId = repo.getBranch("main").getSHA1
    val asDeveloper = server.client("developer", "developer").getRepository("root/merge_repo")
    asDeveloper.createRef("refs/heads/feature", mainId)
    asDeveloper.createContent().content("feature").path("feature.txt").message("Feature").branch("feature").commit()
    assertStatus(
      server.patchApi(
        "/api/v3/repos/root/merge_repo/branches/main",
        """{"protection":{"enabled":true,"restrictions":{"users":["root"]}}}""",
        "root",
        "root"
      ),
      200,
      "owner protects"
    )
    val pull = server.postApi(
      "/api/v3/repos/root/merge_repo/pulls",
      """{"title":"Feature","head":"feature","base":"main"}""",
      "developer",
      "developer"
    )
    assertStatus(pull, 200, "developer opens a pull request")

    server.putApi(
      "/api/v3/repos/root/merge_repo/pulls/1/merge",
      """{"merge_method":"merge"}""",
      "developer",
      "developer"
    )
    server.postForm(
      "/root/merge_repo/pull/1/merge",
      Seq("message" -> "Merge", "strategy" -> "merge-commit", "isDraft" -> "false"),
      "developer",
      "developer"
    )
    assert(repo.getBranch("main").getSHA1 == mainId, "main was changed")
  }

  /** Calls the LFS batch API like git-lfs; returns the status and the Authorization header of the first action. */
  private def lfsBatch(repository: String, operation: String, oid: String, size: Int, login: Option[String]) = {
    Using.resource(HttpClients.createDefault()) { client =>
      val post = new HttpPost(s"http://localhost:${server.port}/git/root/$repository.git/info/lfs/objects/batch")
      post.setHeader("User-Agent", "git-lfs/3.4.0")
      post.setHeader("Accept", "application/vnd.git-lfs+json")
      login.foreach { l =>
        post.setHeader("Authorization", "Basic " + Base64.getEncoder.encodeToString(s"$l:$l".getBytes("UTF-8")))
      }
      post.setEntity(
        new StringEntity(s"""{"operation":"$operation","objects":[{"oid":"$oid","size":$size}]}""", "UTF-8")
      )
      Using.resource(client.execute(post)) { response =>
        val body = Option(response.getEntity).map(EntityUtils.toString(_, "UTF-8")).getOrElse("")
        val token = "\"Authorization\":\"([^\"]+)\"".r.findFirstMatchIn(body).map(_.group(1))
        (response.getStatusLine.getStatusCode, token)
      }
    }
  }

  private def lfsTransfer(repository: String, oid: String, token: String, upload: Option[String]): (Int, String) =
    Using.resource(HttpClients.createDefault()) { client =>
      val url = s"http://localhost:${server.port}/git-lfs/root/$repository/$oid"
      val request = upload match {
        case Some(content) =>
          val put = new HttpPut(url)
          put.setEntity(new StringEntity(content, "UTF-8"))
          put
        case None => new HttpGet(url)
      }
      request.setHeader("Authorization", token)
      Using.resource(client.execute(request)) { response =>
        val body = Option(response.getEntity).map(EntityUtils.toString(_, "UTF-8")).getOrElse("")
        (response.getStatusLine.getStatusCode, body)
      }
    }

  test("LFS tokens are only valid for their repository and operation") {
    server.updateSettings("base_url" -> s"http://localhost:${server.port}")
    server.client("root", "root").createRepository("lfs_public").autoInit(true).create()
    server.client("root", "root").createRepository("lfs_private").private_(true).autoInit(true).create()
    val content = "private content"
    val oid = java.security.MessageDigest
      .getInstance("SHA-256")
      .digest(content.getBytes("UTF-8"))
      .map("%02x".format(_))
      .mkString
    val (_, ownerUpload) = lfsBatch("lfs_private", "upload", oid, content.length, Some("root"))
    assert(lfsTransfer("lfs_private", oid, ownerUpload.get, Some(content))._1 == 200, "owner uploads")

    // A token for the public repository, which anyone may read
    val (_, publicDownload) = lfsBatch("lfs_public", "download", oid, content.length, None)
    val read = lfsTransfer("lfs_private", oid, publicDownload.get, None)
    assert(read._2 != content, "read another repository's object")
    val overwrite = lfsTransfer("lfs_private", oid, publicDownload.get, Some("replaced"))
    assert(lfsTransfer("lfs_private", oid, ownerUpload.get, None)._2 != content, "download with an upload token")
    val (_, ownerDownload) = lfsBatch("lfs_private", "download", oid, content.length, Some("root"))
    assert(lfsTransfer("lfs_private", oid, ownerDownload.get, None)._2 == content, s"overwritten (${overwrite._1})")

    // Reading a repository doesn't allow uploading to it
    val (status, anonymousUpload) = lfsBatch("lfs_public", "upload", oid, content.length, None)
    assert(anonymousUpload.isEmpty, s"anonymous upload token ($status)")
    assert(status == 401, "git-lfs asks for credentials")
    assert(lfsBatch("lfs_public", "upload", oid, content.length, Some("root"))._2.isDefined, "owner upload token")
  }

  test("LFS uploads are stored only if their content matches the object ID") {
    server.updateSettings("base_url" -> s"http://localhost:${server.port}")
    server.client("root", "root").createRepository("lfs_content").autoInit(true).create()
    val content = "lfs content"
    val oid = java.security.MessageDigest
      .getInstance("SHA-256")
      .digest(content.getBytes("UTF-8"))
      .map("%02x".format(_))
      .mkString
    val (_, upload) = lfsBatch("lfs_content", "upload", oid, content.length, Some("root"))
    val (_, download) = lfsBatch("lfs_content", "download", oid, content.length, Some("root"))

    assert(lfsTransfer("lfs_content", oid, upload.get, Some("other content"))._1 == 422, "content of another object")
    assert(lfsTransfer("lfs_content", oid, download.get, None)._1 == 404, "stored although it didn't match")
    assert(lfsTransfer("lfs_content", oid, upload.get, Some(content))._1 == 200)
    assert(lfsTransfer("lfs_content", oid, download.get, None)._2 == content)
    // A second upload that doesn't match keeps the stored object
    assert(lfsTransfer("lfs_content", oid, upload.get, Some("other content"))._1 == 422)
    assert(lfsTransfer("lfs_content", oid, download.get, None)._2 == content)
    // Not via gitbucket.core.util.Directory: its home is fixed on first use, and DirectorySpec expects the test home
    val lfsFiles =
      Using.resource(java.nio.file.Files.walk(java.nio.file.Paths.get(System.getProperty("gitbucket.home")))) { paths =>
        paths.iterator.asScala
          .filter(p => p.toString.contains("lfs_content") && p.getParent.getFileName.toString == "lfs")
          .map(_.getFileName.toString)
          .toList
      }
    assert(lfsFiles == List(oid), "temporary files left")

    // An object ID that isn't a SHA-256
    val badOid = "not-a-sha256"
    val (_, badUpload) = lfsBatch("lfs_content", "upload", badOid, content.length, Some("root"))
    assert(lfsTransfer("lfs_content", badOid, badUpload.get, Some(content))._1 == 422)
  }

  test("LFS tokens can't be changed") {
    server.updateSettings("base_url" -> s"http://localhost:${server.port}")
    server.client("root", "root").createRepository("lfs_token").autoInit(true).create()
    val oid = "0" * 64
    val (_, upload) = lfsBatch("lfs_token", "upload", oid, 1, Some("root"))
    val Array(value, signature) = upload.get.split('.')
    val decoded = new String(Base64.getUrlDecoder.decode(value), "UTF-8")
    val otherOid = "1" * 64
    val changed = Base64.getUrlEncoder.withoutPadding.encodeToString(decoded.replace(oid, otherOid).getBytes("UTF-8"))
    assert(lfsTransfer("lfs_token", otherOid, s"$changed.$signature", Some("x"))._1 == 401)
  }
}
