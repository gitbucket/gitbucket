package gitbucket.core.controller.api

import gitbucket.core.{RawHttp, TestingGitBucketServer}
import org.scalatest.funsuite.AnyFunSuite

import java.nio.charset.StandardCharsets.UTF_8
import java.util.Base64
import scala.util.Using

/**
 * JSON request bodies of the REST API: read only from signed-in users and up to the size limit.
 *
 * Need to run `sbt package` before running this test.
 */
class ApiRequestBodySpec extends AnyFunSuite {

  private val Json = "application/json"
  private val RootAuth = "Authorization: Basic " + Base64.getEncoder.encodeToString("root:root".getBytes(UTF_8))

  // Words, not one long word: comment processing is slow on very long words
  private def json(size: Int): Array[Byte] = ("{\"body\":\"" + "ab " * ((size - 11) / 3) + "\"}").getBytes(UTF_8)

  private def withPublicRepository[T](f: TestingGitBucketServer => T): T =
    Using.resource(new TestingGitBucketServer(19996)) { server =>
      server.client("root", "root").createRepository("repo1").autoInit(true).create()
      server.postApi("/api/v3/repos/root/repo1/issues", """{"title":"issue"}""", "root", "root")
      f(server)
    }

  // The tests announce a 1 GiB body and send only its start: the server has to answer without reading it.

  test("anonymous users get 401 before the body is read") {
    withPublicRepository { server =>
      Seq("/api/v3/repos/root/repo1/issues/1/comments", "/api/v3/repos/root/repo1/pulls").foreach { path =>
        assert(RawHttp.status(server.port, "POST", path, Json, json(100), Some(1L << 30)).contains(401), path)
      }
    }
  }

  test("a JSON body above the size limit is refused before it is read") {
    withPublicRepository { server =>
      server.updateSettings("upload.maxFileSize" -> "1000")
      Seq("/api/v3/repos/root/repo1/issues/1/comments", "/api/v3/repos/root/repo1/issues").foreach { path =>
        val status = RawHttp.status(server.port, "POST", path, Json, json(100), Some(1L << 30), headers = Seq(RootAuth))
        assert(status.contains(413), path)
      }
    }
  }

  test("a chunked JSON body is refused, its size isn't known before it is read") {
    withPublicRepository { server =>
      val path = "/api/v3/repos/root/repo1/issues/1/comments"
      assert(RawHttp.status(server.port, "POST", path, Json, json(100), None, headers = Seq(RootAuth)).contains(411))
    }
  }

  test("a JSON body within the size limit is processed") {
    withPublicRepository { server =>
      server.updateSettings("upload.maxFileSize" -> "1000")
      // Room for base64-encoded file content: 1000 * 4 / 3 + 64 KiB
      val body = json(60000)
      val path = "/api/v3/repos/root/repo1/issues/1/comments"
      assert(
        RawHttp.status(server.port, "POST", path, Json, body, Some(body.length), headers = Seq(RootAuth)).contains(200)
      )
    }
  }
}
