package gitbucket.core.controller

import gitbucket.core.{RawHttp, TestingGitBucketServer}
import gitbucket.core.scalatra.CsrfTokenSupport
import org.apache.http.client.config.RequestConfig
import org.apache.http.client.entity.UrlEncodedFormEntity
import org.apache.http.client.methods.HttpPost
import org.apache.http.entity.ByteArrayEntity
import org.apache.http.impl.client.{BasicCookieStore, CloseableHttpClient}
import org.apache.http.message.BasicNameValuePair
import org.apache.http.util.EntityUtils
import org.scalatest.funsuite.AnyFunSuite

import java.io.File
import java.nio.charset.StandardCharsets.UTF_8
import scala.jdk.CollectionConverters.*
import scala.util.Using

/**
 * Need to run `sbt package` before running this test.
 */
class FileUploadControllerSpec extends AnyFunSuite {

  private val noRedirects = RequestConfig.custom().setRedirectsEnabled(false).build()

  /** A client with a session and its CSRF token, as a browser has after opening a page. */
  private def withClient[T](port: Int)(f: CloseableHttpClient => T): T =
    Using.resource(TestingGitBucketServer.webClient()) { client =>
      TestingGitBucketServer.openSigninPage(client, port)
      f(client)
    }

  private def signin(
    client: CloseableHttpClient,
    port: Int,
    login: String = "root",
    password: String = "root"
  ): Unit = {
    val post = new HttpPost(s"http://localhost:$port/signin")
    post.setConfig(noRedirects)
    post.setEntity(
      new UrlEncodedFormEntity(
        Seq(new BasicNameValuePair("userName", login), new BasicNameValuePair("password", password)).asJava
      )
    )
    Using.resource(client.execute(post)) { res =>
      EntityUtils.consume(res.getEntity)
      assert(res.getStatusLine.getStatusCode == 302, "signin failed")
    }
  }

  private val Boundary = "----upload"
  private val MultipartType = s"multipart/form-data; boundary=$Boundary"

  /** A multipart body with one file of the given size in the field `file`. */
  private def multipartBody(fileName: String, size: Int): Array[Byte] = {
    val head = s"--$Boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"$fileName\"\r\n" +
      "Content-Type: application/octet-stream\r\n\r\n"
    val tail = s"\r\n--$Boundary--\r\n"
    head.getBytes(UTF_8) ++ Array.fill[Byte](size)('a') ++ tail.getBytes(UTF_8)
  }

  /** The session cookies of a signed-in client, for `RawHttp`. */
  private def signedInCookies(port: Int, login: String = "root", password: String = "root"): BasicCookieStore = {
    val cookies = new BasicCookieStore()
    Using.resource(TestingGitBucketServer.webClient(cookies)) { client =>
      TestingGitBucketServer.openSigninPage(client, port)
      signin(client, port, login, password)
    }
    cookies
  }

  /** Uploads a file of the given size and returns the status code. */
  private def upload(client: CloseableHttpClient, url: String, fileName: String, size: Int): Int = {
    val post = new HttpPost(url)
    post.setHeader("Content-Type", MultipartType)
    post.setEntity(new ByteArrayEntity(multipartBody(fileName, size)))
    Using.resource(client.execute(post)) { res =>
      EntityUtils.consume(res.getEntity)
      res.getStatusLine.getStatusCode
    }
  }

  private def uploadedFiles(server: TestingGitBucketServer): Seq[File] = {
    def list(dir: File): Seq[File] =
      Option(dir.listFiles).toSeq.flatten.flatMap(f => if (f.isDirectory) list(f) else Seq(f))
    list(new File(server.getDirectory(), "tmp/_upload"))
  }

  test("anonymous users can't upload files") {
    Using.resource(new TestingGitBucketServer(19993)) { server =>
      withClient(server.port) { client =>
        assert(upload(client, s"http://localhost:${server.port}/upload/tmp", "a.txt", 10) == 400)
        assert(upload(client, s"http://localhost:${server.port}/upload/image", "a.png", 10) == 400)
        assert(uploadedFiles(server).isEmpty)
      }
    }
  }

  test("anonymous users can upload an avatar image if account registration is allowed") {
    Using.resource(new TestingGitBucketServer(19993)) { server =>
      server.updateSettings("allow_account_registration" -> "true")
      withClient(server.port) { client =>
        assert(upload(client, s"http://localhost:${server.port}/upload/image", "a.png", 10) == 200)
        assert(upload(client, s"http://localhost:${server.port}/upload/tmp", "a.txt", 10) == 400)
        assert(uploadedFiles(server).size == 1)
      }
    }
  }

  test("a disabled user can't upload with a session from before") {
    Using.resource(new TestingGitBucketServer(19993)) { server =>
      server.createUser("user1", "user1", "user1@example.invalid", "root", "root")
      withClient(server.port) { client =>
        signin(client, server.port, "user1", "user1")
        val url = s"http://localhost:${server.port}/upload/tmp"
        assert(upload(client, url, "a.txt", 10) == 200)
        server.suspendUser("user1", "root", "root")
        assert(upload(client, url, "a.txt", 10) == 400)
        // The session ended, and with it its uploaded files
        assert(uploadedFiles(server).isEmpty)
      }
    }
  }

  test("files larger than upload.maxFileSize are refused") {
    Using.resource(new TestingGitBucketServer(19993)) { server =>
      server.updateSettings("upload.maxFileSize" -> "1000")
      withClient(server.port) { client =>
        signin(client, server.port)
        val url = s"http://localhost:${server.port}/upload/tmp"
        assert(upload(client, url, "a.txt", 1000) == 200)
        assert(upload(client, url, "a.txt", 1001) == 413)
        assert(uploadedFiles(server).size == 1)
      }
    }
  }

  test("release files are limited by upload.largeMaxFileSize") {
    Using.resource(new TestingGitBucketServer(19993)) { server =>
      server.client("root", "root").createRepository("repo1").autoInit(true).create()
      server.updateSettings("upload.maxFileSize" -> "1000", "upload.largeMaxFileSize" -> "100000")
      withClient(server.port) { client =>
        signin(client, server.port)
        val url = s"http://localhost:${server.port}/upload/release/root/repo1/v1.0"
        assert(upload(client, url, "a.zip", 50000) == 200)
        assert(upload(client, url, "a.zip", 100001) == 413)
      }
    }
  }

  // The tests below announce a 1 GiB body and send only its start: the server has to answer without reading it.

  test("uploads of anonymous users are answered before the body is read") {
    Using.resource(new TestingGitBucketServer(19993)) { server =>
      server.client("root", "root").createRepository("repo1").autoInit(true).create()
      Seq(
        "/upload/tmp" -> 400,
        "/upload/image" -> 400,
        "/upload/file/root/repo1" -> 400,
        "/upload/wiki/root/repo1" -> 400,
        "/upload/release/root/repo1/v1.0" -> 400,
        "/upload/import" -> 302
      ).foreach { case (path, expected) =>
        val status =
          RawHttp.status(server.port, "POST", path, MultipartType, multipartBody("a.png", 100), Some(1L << 30))
        assert(status.contains(expected), path)
      }
    }
  }

  test("uploads above the size limit are refused before the body is read") {
    Using.resource(new TestingGitBucketServer(19993)) { server =>
      server.client("root", "root").createRepository("repo1").autoInit(true).create()
      server.updateSettings(
        "allow_account_registration" -> "true",
        "upload.maxFileSize" -> "1000",
        "upload.largeMaxFileSize" -> "100000"
      )
      val body = multipartBody("a.png", 100)
      // Avatar on the registration page
      assert(RawHttp.status(server.port, "POST", "/upload/image", MultipartType, body, Some(1L << 30)).contains(413))
      val cookies = signedInCookies(server.port)
      Seq("/upload/tmp", "/upload/release/root/repo1/v1.0").foreach { path =>
        val status = RawHttp.status(server.port, "POST", path, MultipartType, body, Some(1L << 30), cookies)
        assert(status.contains(413), path)
      }
      assert(uploadedFiles(server).isEmpty)
    }
  }

  test("chunked uploads are refused when they pass the size limit") {
    Using.resource(new TestingGitBucketServer(19993)) { server =>
      server.client("root", "root").createRepository("repo1").autoInit(true).create()
      server.updateSettings(
        "allow_account_registration" -> "true",
        "upload.maxFileSize" -> "1000",
        "upload.largeMaxFileSize" -> "100000"
      )
      def chunked(path: String, size: Int, cookies: BasicCookieStore = new BasicCookieStore()) =
        RawHttp.status(server.port, "POST", path, MultipartType, multipartBody("a.png", size), None, cookies)
      assert(chunked("/upload/image", 5000).contains(413))
      val cookies = signedInCookies(server.port)
      assert(chunked("/upload/tmp", 5000, cookies).contains(413))
      assert(chunked("/upload/release/root/repo1/v1.0", 150000, cookies).contains(413))
      assert(uploadedFiles(server).isEmpty)
      assert(chunked("/upload/tmp", 500, cookies).contains(200))
      assert(uploadedFiles(server).size == 1)
    }
  }

  test("the data import takes the CSRF token from the URL") {
    Using.resource(new TestingGitBucketServer(19993)) { server =>
      server.createUser("user1", "user1", "user1@example.invalid", "root", "root")
      val cookies = signedInCookies(server.port, "user1", "user1")
      val token = cookies.getCookies.asScala.find(_.getName == "XSRF-TOKEN").map(_.getValue).get
      val body = multipartBody("a.sql", 100)
      def importStatus(path: String) =
        RawHttp.status(server.port, "POST", path, MultipartType, body, Some(body.length), cookies, csrfHeader = false)
      assert(importStatus("/upload/import").contains(403))
      // Not an admin: the route answers with the redirect to the admin page
      assert(importStatus(s"/upload/import?${CsrfTokenSupport.DefaultKey}=$token").contains(302))
    }
  }
}
