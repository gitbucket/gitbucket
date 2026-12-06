package gitbucket.core.servlet

import gitbucket.core.{RawHttp, TestingGitBucketServer}
import org.apache.http.client.config.RequestConfig
import org.apache.http.client.entity.UrlEncodedFormEntity
import org.apache.http.client.methods.HttpPost
import org.apache.http.message.BasicNameValuePair
import org.scalatest.funsuite.AnyFunSuite

import java.nio.charset.StandardCharsets.UTF_8
import scala.util.Using

/**
 * Need to run `sbt package` before running this test.
 */
class RequestBodyLimitFilterSpec extends AnyFunSuite {

  private val Form = "application/x-www-form-urlencoded"

  private def formBody(size: Int): Array[Byte] = ("a=" + "b" * (size - 2)).getBytes(UTF_8)

  test("a form body larger than upload.maxFileSize is refused before it is read") {
    Using.resource(new TestingGitBucketServer(19995)) { server =>
      server.updateSettings("upload.maxFileSize" -> "1000")
      Seq("PATCH" -> "/nonexistent/path", "DELETE" -> "/", "POST" -> "/signin", "PUT" -> "/nonexistent/path").foreach {
        case (method, path) =>
          val status = RawHttp.status(server.port, method, path, Form, formBody(100), Some(1L << 30))
          assert(status.contains(413), s"$method $path")
      }
    }
  }

  test("a chunked form body is refused, its size isn't known before it is read") {
    Using.resource(new TestingGitBucketServer(19995)) { server =>
      server.updateSettings("upload.maxFileSize" -> "1000")
      Seq("PATCH" -> 5000, "DELETE" -> 5000, "POST" -> 300000, "PATCH" -> 100).foreach { case (method, size) =>
        val status = RawHttp.status(server.port, method, "/nonexistent/path", Form, formBody(size), None)
        assert(status.contains(411), s"$method $size bytes")
      }
    }
  }

  test("form bodies within upload.maxFileSize are not affected") {
    Using.resource(new TestingGitBucketServer(19995)) { server =>
      server.updateSettings("upload.maxFileSize" -> "1000000")
      // Above Jetty's own form limit (200 KB), read by Scalatra
      val large = formBody(300000)
      assert(RawHttp.status(server.port, "POST", "/nonexistent/path", Form, large, Some(large.length)).exists(_ != 413))
      assert(
        RawHttp.status(server.port, "PATCH", "/nonexistent/path", Form, large, Some(large.length)).exists(_ != 413)
      )

      server.updateSettings("upload.maxFileSize" -> "1000")
      val body = formBody(1000)
      assert(RawHttp.status(server.port, "PATCH", "/nonexistent/path", Form, body, Some(body.length)).exists(_ != 413))
      // No body at all (neither Content-Length nor Transfer-Encoding), e.g. a DELETE from JavaScript
      assert(
        RawHttp
          .status(server.port, "DELETE", "/nonexistent/path", Form, Array.empty, None)
          .exists(s => s != 411 && s != 413)
      )
      // Other content types are left to their routes
      assert(
        RawHttp
          .status(server.port, "PATCH", "/nonexistent/path", "text/plain", formBody(5000), None)
          .exists(s => s != 411 && s != 413)
      )
      Using.resource(TestingGitBucketServer.webClient()) { client =>
        TestingGitBucketServer.openSigninPage(client, server.port)
        val post = new HttpPost(s"http://localhost:${server.port}/signin")
        post.setEntity(
          new UrlEncodedFormEntity(
            java.util.List.of(
              new BasicNameValuePair("userName", "root"),
              new BasicNameValuePair("password", "root")
            )
          )
        )
        post.setConfig(RequestConfig.custom().setRedirectsEnabled(false).build())
        Using.resource(client.execute(post)) { res =>
          assert(res.getStatusLine.getStatusCode == 302)
          assert(res.getFirstHeader("Location").getValue.endsWith("/"))
        }
      }
    }
  }
}
