package gitbucket.core.controller

import gitbucket.core.TestingGitBucketServer
import org.apache.http.client.config.RequestConfig
import org.apache.http.client.entity.UrlEncodedFormEntity
import org.apache.http.client.methods.{HttpGet, HttpPost}
import org.apache.http.impl.client.{BasicCookieStore, HttpClients}
import org.apache.http.message.BasicNameValuePair
import org.apache.http.util.EntityUtils
import org.scalatest.funsuite.AnyFunSuite

import scala.jdk.CollectionConverters.*
import scala.util.Using

/**
 * Anonymous requests that don't need a session (pages without a form, API, assets, git) get none, so crawlers, API
 * clients and git clients don't leave sessions behind. Need to run `sbt package` before running this test.
 */
class AnonymousSessionControllerSpec extends AnyFunSuite {

  private val noRedirects = RequestConfig.custom().setRedirectsEnabled(false).build()

  /** Sends a GET without cookies and returns the status and the Set-Cookie headers. */
  private def anonymousGet(port: Int, path: String): (Int, Seq[String]) =
    Using.resource(HttpClients.custom().setDefaultCookieStore(new BasicCookieStore()).build()) { client =>
      val get = new HttpGet(s"http://localhost:$port$path")
      get.setConfig(noRedirects)
      // Git URLs redirect clients that aren't git (browsers) to the repository page
      if (path.startsWith("/git/")) get.setHeader("User-Agent", "git/2.43.0")
      Using.resource(client.execute(get)) { res =>
        EntityUtils.consume(res.getEntity)
        (res.getStatusLine.getStatusCode, res.getHeaders("Set-Cookie").toSeq.map(_.getValue))
      }
    }

  private def sessionCookies(cookies: Seq[String]): Seq[String] = cookies.filter(_.startsWith("JSESSIONID="))

  test("anonymous requests without a form create no session; the sign-in page does, and its flash works") {
    Using.resource(new TestingGitBucketServer(19999)) { server =>
      server.client("root", "root").createRepository("anonymous_session_test").autoInit(true).create()
      val repo = "/root/anonymous_session_test"

      Seq(
        "/",
        "/root",
        repo,
        s"$repo/issues",
        s"$repo/pulls",
        s"$repo/commits/main",
        s"$repo/blob/main/README.md",
        s"$repo/raw/main/README.md",
        "/api/v3/repos/root/anonymous_session_test",
        "/api/v3/repos/root/anonymous_session_test/issues",
        "/assets/common/css/gitbucket.css",
        s"/git$repo.git/info/refs?service=git-upload-pack"
      ).flatMap { path =>
        val (status, cookies) = anonymousGet(server.port, path)
        if (status != 200) Some(s"$path: status $status")
        else if (sessionCookies(cookies).nonEmpty) Some(s"$path: ${cookies.mkString("; ")}")
        else None
      } match {
        case Nil      =>
        case failures => fail(failures.mkString("\n"))
      }

      // The sign-in form needs the session's CSRF token
      val (status, cookies) = anonymousGet(server.port, "/signin")
      assert(status == 200)
      assert(sessionCookies(cookies).nonEmpty, cookies.mkString("; "))

      // A failed sign-in shows its error through the flash map after the redirect
      val store = new BasicCookieStore()
      Using.resource(TestingGitBucketServer.webClient(store)) { client =>
        TestingGitBucketServer.openSigninPage(client, server.port)
        val post = new HttpPost(s"http://localhost:${server.port}/signin")
        post.setConfig(noRedirects)
        post.setEntity(
          new UrlEncodedFormEntity(
            Seq(new BasicNameValuePair("userName", "root"), new BasicNameValuePair("password", "wrong")).asJava
          )
        )
        Using.resource(client.execute(post)) { res =>
          EntityUtils.consume(res.getEntity)
          assert(res.getStatusLine.getStatusCode == 302)
        }
        val page = Using.resource(client.execute(new HttpGet(s"http://localhost:${server.port}/signin"))) { res =>
          EntityUtils.toString(res.getEntity)
        }
        assert(page.contains("Sorry, your Username and/or Password is incorrect"))
      }
    }
  }
}
