package gitbucket.core

import java.net.InetSocketAddress
import java.nio.file.Files
import java.io.File

import gitbucket.core.util.{FileUtil, HttpClientUtil}
import org.apache.http.{HttpRequest, HttpRequestInterceptor}
import org.apache.http.client.entity.UrlEncodedFormEntity
import org.apache.http.client.methods.{HttpDelete, HttpGet, HttpPatch, HttpPost, HttpPut}
import org.apache.http.entity.{ByteArrayEntity, ContentType, StringEntity}
import org.apache.http.impl.client.{BasicCookieStore, CloseableHttpClient, HttpClients}
import org.apache.http.message.BasicNameValuePair
import org.apache.http.protocol.HttpContext
import org.apache.http.util.EntityUtils
import org.eclipse.jetty.server.handler.StatisticsHandler
import org.eclipse.jetty.server.{Handler, Server}
import org.eclipse.jetty.webapp.WebAppContext
import org.kohsuke.github.{GHRepository, GitHub, GitHubBuilder}

import java.util.{Arrays => JArrays}
import java.util.Base64
import scala.jdk.CollectionConverters.*
import scala.util.Using

class TestingGitBucketServer(val port: Int = 19999) extends AutoCloseable {
  case class ApiResponse(status: Int, body: String)

  private var server: Server = null
  private var dir: File = null
  // Restored on close, so that later tests in this JVM don't get this server's (deleted) home as Directory.GitBucketHome
  private val previousHome = System.getProperty("gitbucket.home")

  start()

  private def start(): Unit = {
    System.setProperty("java.awt.headless", "true")

    dir = Files.createTempDirectory("gitbucket-test-").toFile
    System.setProperty("gitbucket.home", dir.getAbsolutePath)

    val address = new InetSocketAddress(port)
    server = new Server(address)

    val context = new WebAppContext
    context.setResourceBase("./target/webapp")
    context.setContextPath("")
    context.setInitParameter("org.eclipse.jetty.servlet.Default.dirAllowed", "false")
    context.setServer(server)

    val handler = addStatisticsHandler(context)
    server.setHandler(handler)

    server.start()

    HttpClientUtil.withHttpClient(None) { httpClient =>
      var launched = false
      var count = 0
      while (!launched && count < 10) {
        Thread.sleep(500)
        Using.resource(httpClient.execute(new HttpGet(s"http://localhost:${port}/"))) { res =>
          launched = res.getStatusLine.getStatusCode == 200
        }
        count += 1
      }
    }
  }

  def client(login: String, password: String): GitHub =
    new GitHubBuilder()
      .withEndpoint(s"http://localhost:${port}/api/v3")
      .withPassword(login, password)
      .build()

  def getDirectory(): File = dir

  /** Create a user account via the admin REST API. */
  def createUser(login: String, password: String, email: String, adminLogin: String, adminPassword: String): Unit = {
    HttpClientUtil.withHttpClient(None) { httpClient =>
      val post = new HttpPost(s"http://localhost:$port/api/v3/admin/users")
      val credentials = Base64.getEncoder.encodeToString(s"$adminLogin:$adminPassword".getBytes("UTF-8"))
      post.setHeader("Authorization", s"Basic $credentials")
      post.setHeader("Content-Type", "application/json")
      post.setEntity(
        new StringEntity(
          s"""{"login":"$login","password":"$password","email":"$email"}""",
          "UTF-8"
        )
      )
      val response = httpClient.execute(post)
      EntityUtils.consume(response.getEntity)
      val status = response.getStatusLine.getStatusCode
      assert(status == 200, s"createUser failed with status $status")
    }
  }

  /** Create an organization via the admin REST API. */
  def createOrganization(login: String, adminLogin: String, adminPassword: String): Unit = {
    HttpClientUtil.withHttpClient(None) { httpClient =>
      val post = new HttpPost(s"http://localhost:$port/api/v3/admin/organizations")
      val credentials = Base64.getEncoder.encodeToString(s"$adminLogin:$adminPassword".getBytes("UTF-8"))
      post.setHeader("Authorization", s"Basic $credentials")
      post.setHeader("Content-Type", "application/json")
      post.setEntity(
        new StringEntity(
          s"""{"login":"$login","admin":"$adminLogin"}""",
          "UTF-8"
        )
      )
      val response = httpClient.execute(post)
      EntityUtils.consume(response.getEntity)
      val status = response.getStatusLine.getStatusCode
      assert(status == 200, s"createOrganization failed with status $status")
    }
  }

  /** Fork a repository as the given user via the web UI form endpoint. */
  def forkRepository(owner: String, repository: String, asLogin: String, asPassword: String): Unit = {
    withWebSession(asLogin, asPassword) { httpClient =>
      val fork = new HttpPost(s"http://localhost:$port/$owner/$repository/fork")
      fork.setEntity(new UrlEncodedFormEntity(JArrays.asList(new BasicNameValuePair("account", asLogin))))
      val forkResponse = httpClient.execute(fork)
      EntityUtils.consume(forkResponse.getEntity)
      assert(forkResponse.getStatusLine.getStatusCode == 302, "fork request failed")
    }
  }

  /** Rename a repository via the web settings form. */
  def renameRepository(owner: String, oldName: String, newName: String, login: String, password: String): Unit = {
    withWebSession(login, password) { httpClient =>
      val rename = new HttpPost(s"http://localhost:$port/$owner/$oldName/settings/rename")
      rename.setEntity(new UrlEncodedFormEntity(JArrays.asList(new BasicNameValuePair("repositoryName", newName))))
      val renameResponse = httpClient.execute(rename)
      EntityUtils.consume(renameResponse.getEntity)
      assert(renameResponse.getStatusLine.getStatusCode == 302, "rename request failed")
    }
  }

  /** Rename an account via user's profile edit page. */
  def renameAccount(oldLogin: String, newLogin: String, login: String, password: String): Unit = {
    withWebSession(login, password) { httpClient =>
      val rename = new HttpPost(s"http://localhost:$port/$oldLogin/_rename")
      rename.setEntity(new UrlEncodedFormEntity(JArrays.asList(new BasicNameValuePair("newUserName", newLogin))))
      val renameResponse = httpClient.execute(rename)
      EntityUtils.consume(renameResponse.getEntity)
      assert(renameResponse.getStatusLine.getStatusCode == 302, "rename account request failed")
    }
  }

  /** Rename another user's account via the admin user management UI. */
  def renameAccountAsAdmin(oldLogin: String, newLogin: String, adminLogin: String, adminPassword: String): Unit = {
    withWebSession(adminLogin, adminPassword) { httpClient =>
      val rename = new HttpPost(s"http://localhost:$port/admin/users/$oldLogin/_rename")
      rename.setEntity(new UrlEncodedFormEntity(JArrays.asList(new BasicNameValuePair("newUserName", newLogin))))
      val renameResponse = httpClient.execute(rename)
      EntityUtils.consume(renameResponse.getEntity)
      assert(renameResponse.getStatusLine.getStatusCode == 302, "admin rename account request failed")
    }
  }

  /** Delete a repository via the web settings form. */
  def deleteRepository(owner: String, name: String, login: String, password: String): Unit = {
    withWebSession(login, password) { httpClient =>
      val delete = new HttpPost(s"http://localhost:$port/$owner/$name/settings/delete")
      delete.setEntity(new UrlEncodedFormEntity(JArrays.asList()))
      val deleteResponse = httpClient.execute(delete)
      EntityUtils.consume(deleteResponse.getEntity)
      assert(deleteResponse.getStatusLine.getStatusCode == 302, "delete request failed")
    }
  }

  /** Fork a repository via the REST API; returns the HTTP status code and response body. */
  def forkRepositoryViaApi(
    owner: String,
    repository: String,
    organization: Option[String],
    login: String,
    password: String
  ): ApiResponse = {
    HttpClientUtil.withHttpClient(None) { httpClient =>
      val post = new HttpPost(s"http://localhost:$port/api/v3/repos/$owner/$repository/forks")
      val credentials = Base64.getEncoder.encodeToString(s"$login:$password".getBytes("UTF-8"))
      post.setHeader("Authorization", s"Basic $credentials")
      post.setHeader("Content-Type", "application/json")
      val body = organization.map(org => s"""{"organization":"$org"}""").getOrElse("{}")
      post.setEntity(new StringEntity(body, "UTF-8"))
      val response = httpClient.execute(post)
      val responseBody = Option(response.getEntity).map(EntityUtils.toString(_, "UTF-8")).getOrElse("")
      ApiResponse(response.getStatusLine.getStatusCode, responseBody)
    }
  }

  /** Perform an authenticated GET request and return the status code and response body. */
  def getApi(path: String, login: String, password: String): ApiResponse = {
    HttpClientUtil.withHttpClient(None) { httpClient =>
      val get = new HttpGet(s"http://localhost:$port$path")
      val credentials = Base64.getEncoder.encodeToString(s"$login:$password".getBytes("UTF-8"))
      get.setHeader("Authorization", s"Basic $credentials")
      val response = httpClient.execute(get)
      val responseBody = Option(response.getEntity).map(EntityUtils.toString(_, "UTF-8")).getOrElse("")
      ApiResponse(response.getStatusLine.getStatusCode, responseBody)
    }
  }

  /** Perform an authenticated POST request with a JSON body and return the status code and response body. */
  def postApi(path: String, body: String, login: String, password: String): ApiResponse = {
    HttpClientUtil.withHttpClient(None) { httpClient =>
      val post = new HttpPost(s"http://localhost:$port$path")
      val credentials = Base64.getEncoder.encodeToString(s"$login:$password".getBytes("UTF-8"))
      post.setHeader("Authorization", s"Basic $credentials")
      post.setHeader("Content-Type", "application/json")
      post.setEntity(new StringEntity(body, "UTF-8"))
      val response = httpClient.execute(post)
      val responseBody = Option(response.getEntity).map(EntityUtils.toString(_, "UTF-8")).getOrElse("")
      ApiResponse(response.getStatusLine.getStatusCode, responseBody)
    }
  }

  /** Perform an authenticated POST request with a binary body and return the status code and response body. */
  def postBytesApi(path: String, body: Array[Byte], login: String, password: String): ApiResponse = {
    HttpClientUtil.withHttpClient(None) { httpClient =>
      val post = new HttpPost(s"http://localhost:$port$path")
      val credentials = Base64.getEncoder.encodeToString(s"$login:$password".getBytes("UTF-8"))
      post.setHeader("Authorization", s"Basic $credentials")
      post.setEntity(new ByteArrayEntity(body, ContentType.APPLICATION_OCTET_STREAM))
      val response = httpClient.execute(post)
      val responseBody = Option(response.getEntity).map(EntityUtils.toString(_, "UTF-8")).getOrElse("")
      ApiResponse(response.getStatusLine.getStatusCode, responseBody)
    }
  }

  /** Perform an anonymous GET request and return the status code and the response body as bytes. */
  def getAnonymousBytes(path: String): (Int, Array[Byte]) = {
    HttpClientUtil.withHttpClient(None) { httpClient =>
      val response = httpClient.execute(new HttpGet(s"http://localhost:$port$path"))
      val responseBody = Option(response.getEntity).map(EntityUtils.toByteArray).getOrElse(Array.emptyByteArray)
      (response.getStatusLine.getStatusCode, responseBody)
    }
  }

  /** Perform an authenticated GET request with an Accept header and return the status code and the body as bytes. */
  def getApiBytes(path: String, accept: String, login: String, password: String): (Int, Array[Byte]) = {
    HttpClientUtil.withHttpClient(None) { httpClient =>
      val get = new HttpGet(s"http://localhost:$port$path")
      val credentials = Base64.getEncoder.encodeToString(s"$login:$password".getBytes("UTF-8"))
      get.setHeader("Authorization", s"Basic $credentials")
      get.setHeader("Accept", accept)
      val response = httpClient.execute(get)
      val responseBody = Option(response.getEntity).map(EntityUtils.toByteArray).getOrElse(Array.emptyByteArray)
      (response.getStatusLine.getStatusCode, responseBody)
    }
  }

  /** Perform an authenticated PATCH request with a JSON body and return the status code and response body. */
  def patchApi(path: String, body: String, login: String, password: String): ApiResponse = {
    HttpClientUtil.withHttpClient(None) { httpClient =>
      val patch = new HttpPatch(s"http://localhost:$port$path")
      val credentials = Base64.getEncoder.encodeToString(s"$login:$password".getBytes("UTF-8"))
      patch.setHeader("Authorization", s"Basic $credentials")
      patch.setHeader("Content-Type", "application/json")
      patch.setEntity(new StringEntity(body, "UTF-8"))
      val response = httpClient.execute(patch)
      val responseBody = Option(response.getEntity).map(EntityUtils.toString(_, "UTF-8")).getOrElse("")
      ApiResponse(response.getStatusLine.getStatusCode, responseBody)
    }
  }

  /** Perform an authenticated PUT request with no body and return the status code and response body. */
  def putApi(path: String, login: String, password: String): ApiResponse = {
    HttpClientUtil.withHttpClient(None) { httpClient =>
      val put = new HttpPut(s"http://localhost:$port$path")
      val credentials = Base64.getEncoder.encodeToString(s"$login:$password".getBytes("UTF-8"))
      put.setHeader("Authorization", s"Basic $credentials")
      val response = httpClient.execute(put)
      val responseBody = Option(response.getEntity).map(EntityUtils.toString(_, "UTF-8")).getOrElse("")
      ApiResponse(response.getStatusLine.getStatusCode, responseBody)
    }
  }

  /** Perform an authenticated PUT request with a JSON body and return the status code and response body. */
  def putApi(path: String, body: String, login: String, password: String): ApiResponse = {
    HttpClientUtil.withHttpClient(None) { httpClient =>
      val put = new HttpPut(s"http://localhost:$port$path")
      val credentials = Base64.getEncoder.encodeToString(s"$login:$password".getBytes("UTF-8"))
      put.setHeader("Authorization", s"Basic $credentials")
      put.setHeader("Content-Type", "application/json")
      put.setEntity(new StringEntity(body, "UTF-8"))
      val response = httpClient.execute(put)
      val responseBody = Option(response.getEntity).map(EntityUtils.toString(_, "UTF-8")).getOrElse("")
      ApiResponse(response.getStatusLine.getStatusCode, responseBody)
    }
  }

  /** Perform an authenticated DELETE request and return the status code and response body. */
  def deleteApi(path: String, login: String, password: String): ApiResponse = {
    HttpClientUtil.withHttpClient(None) { httpClient =>
      val delete = new HttpDelete(s"http://localhost:$port$path")
      val credentials = Base64.getEncoder.encodeToString(s"$login:$password".getBytes("UTF-8"))
      delete.setHeader("Authorization", s"Basic $credentials")
      val response = httpClient.execute(delete)
      val responseBody = Option(response.getEntity).map(EntityUtils.toString(_, "UTF-8")).getOrElse("")
      ApiResponse(response.getStatusLine.getStatusCode, responseBody)
    }
  }

  /** Post a web form as the given user; returns the status code and the Location header (or the body). */
  def postForm(path: String, form: Seq[(String, String)], login: String, password: String): ApiResponse = {
    withWebSession(login, password) { httpClient =>
      val post = new HttpPost(s"http://localhost:$port$path")
      post.setEntity(new UrlEncodedFormEntity(JArrays.asList(form.map { case (k, v) =>
        new BasicNameValuePair(k, v)
      }*)))
      val response = httpClient.execute(post)
      val body = Option(response.getFirstHeader("Location"))
        .map(_.getValue)
        .getOrElse(Option(response.getEntity).map(EntityUtils.toString(_, "UTF-8")).getOrElse(""))
      EntityUtils.consume(response.getEntity)
      ApiResponse(response.getStatusLine.getStatusCode, body)
    }
  }

  /** Get a web page as the given user; returns the status code and the body. */
  def getPage(path: String, login: String, password: String): ApiResponse = {
    withWebSession(login, password) { httpClient =>
      val response = httpClient.execute(new HttpGet(s"http://localhost:$port$path"))
      val body = Option(response.getEntity).map(EntityUtils.toString(_, "UTF-8")).getOrElse("")
      ApiResponse(response.getStatusLine.getStatusCode, body)
    }
  }

  /** Suspend a user via the admin REST API. */
  def suspendUser(login: String, adminLogin: String, adminPassword: String): Unit = {
    val response = putApi(s"/api/v3/users/$login/suspended", adminLogin, adminPassword)
    assert(response.status == 204, s"suspendUser failed with status ${response.status}")
  }

  /** Wait for a repository to appear via the API. Forking may be asynchronous, so
   *  callers cannot rely on the fork POST completing synchronously. */
  def waitForRepository(client: GitHub, fullName: String, timeoutMillis: Long = 10000): GHRepository = {
    val deadline = System.currentTimeMillis() + timeoutMillis
    while (System.currentTimeMillis() < deadline) {
      try return client.getRepository(fullName)
      catch { case _: java.io.IOException => Thread.sleep(500) }
    }
    throw new AssertionError(s"Repository $fullName did not appear within ${timeoutMillis}ms")
  }

  /** Make an unauthenticated GET request and return the HTTP status code. */
  def getAnonymousApiStatus(path: String): Int = {
    HttpClientUtil.withHttpClient(None) { httpClient =>
      val response = httpClient.execute(new HttpGet(s"http://localhost:$port$path"))
      EntityUtils.consume(response.getEntity)
      response.getStatusLine.getStatusCode
    }
  }

  /** Perform an unauthenticated GET request and return the status code and response body. */
  def getAnonymousApi(path: String): ApiResponse = {
    HttpClientUtil.withHttpClient(None) { httpClient =>
      val response = httpClient.execute(new HttpGet(s"http://localhost:$port$path"))
      val responseBody = Option(response.getEntity).map(EntityUtils.toString(_, "UTF-8")).getOrElse("")
      ApiResponse(response.getStatusLine.getStatusCode, responseBody)
    }
  }

  /** Set system settings in gitbucket.conf; it is read on every request. */
  def updateSettings(settings: (String, String)*): Unit = {
    val conf = new File(dir, "gitbucket.conf")
    val props = new java.util.Properties()
    if (conf.exists) {
      Using.resource(new java.io.FileInputStream(conf))(props.load)
    }
    settings.foreach { case (key, value) => props.setProperty(key, value) }
    Using.resource(new java.io.FileOutputStream(conf))(props.store(_, null))
  }

  /** Create a repository by cloning from a URL via the web form and return the status code and response body. */
  def createRepositoryByClone(
    owner: String,
    name: String,
    sourceUrl: String,
    login: String,
    password: String
  ): ApiResponse = {
    withWebSession(login, password) { httpClient =>
      val post = new HttpPost(s"http://localhost:$port/new")
      post.setEntity(
        new UrlEncodedFormEntity(
          JArrays.asList(
            new BasicNameValuePair("owner", owner),
            new BasicNameValuePair("name", name),
            new BasicNameValuePair("isPrivate", "false"),
            new BasicNameValuePair("initOption", "COPY"),
            new BasicNameValuePair("sourceUrl", sourceUrl)
          )
        )
      )
      val response = httpClient.execute(post)
      val responseBody = Option(response.getEntity).map(EntityUtils.toString(_, "UTF-8")).getOrElse("")
      ApiResponse(response.getStatusLine.getStatusCode, responseBody)
    }
  }

  /** Disable forking on a repository via the web settings options form. */
  def disableFork(owner: String, name: String, login: String, password: String): Unit = {
    withWebSession(login, password) { httpClient =>
      val post = new HttpPost(s"http://localhost:$port/$owner/$name/settings/options")
      post.setEntity(
        new UrlEncodedFormEntity(
          JArrays.asList(
            new BasicNameValuePair("issuesOption", "PUBLIC"),
            new BasicNameValuePair("wikiOption", "PUBLIC"),
            new BasicNameValuePair("mergeOptions", "merge-commit"),
            new BasicNameValuePair("defaultMergeOption", "merge-commit"),
            new BasicNameValuePair("safeMode", "true"),
            new BasicNameValuePair("allowFork", "false")
          )
        )
      )
      val response = httpClient.execute(post)
      EntityUtils.consume(response.getEntity)
      assert(response.getStatusLine.getStatusCode == 302, "disableFork settings update failed")
    }
  }

  private def withWebSession[T](login: String, password: String)(f: CloseableHttpClient => T): T = {
    Using.resource(TestingGitBucketServer.webClient()) { httpClient =>
      TestingGitBucketServer.openSigninPage(httpClient, port)
      val signin = new HttpPost(s"http://localhost:$port/signin")
      signin.setEntity(
        new UrlEncodedFormEntity(
          JArrays.asList(
            new BasicNameValuePair("userName", login),
            new BasicNameValuePair("password", password)
          )
        )
      )
      val signinResponse = httpClient.execute(signin)
      EntityUtils.consume(signinResponse.getEntity)
      assert(signinResponse.getStatusLine.getStatusCode < 400, "signin failed")
      f(httpClient)
    }
  }

  private def addStatisticsHandler(handler: Handler) = { // The graceful shutdown is implemented via the statistics handler.
    // See the following: https://bugs.eclipse.org/bugs/show_bug.cgi?id=420142
    val statisticsHandler = new StatisticsHandler
    statisticsHandler.setHandler(handler)
    statisticsHandler
  }

  def close(): Unit = {
    server.stop()
    FileUtil.deleteIfExists(dir)
    if (previousHome == null) System.clearProperty("gitbucket.home")
    else System.setProperty("gitbucket.home", previousHome)
  }
}

object TestingGitBucketServer {

  /**
   * Opens the sign-in page, as a browser does before signing in: the session and its CSRF token come from it, and a
   * sign-in without them is refused.
   */
  def openSigninPage(httpClient: CloseableHttpClient, port: Int): Unit =
    Using.resource(httpClient.execute(new HttpGet(s"http://localhost:$port/signin"))) { response =>
      EntityUtils.consume(response.getEntity)
    }

  /**
   * A client that keeps cookies and sends the CSRF token from the XSRF-TOKEN cookie with requests that change
   * something, like gitbucket.js does in the browser.
   */
  def webClient(cookies: BasicCookieStore = new BasicCookieStore()): CloseableHttpClient =
    HttpClients
      .custom()
      .setDefaultCookieStore(cookies)
      .addInterceptorLast(new HttpRequestInterceptor {
        override def process(request: HttpRequest, context: HttpContext): Unit =
          if (request.getRequestLine.getMethod != "GET") {
            cookies.getCookies.asScala.find(_.getName == "XSRF-TOKEN").foreach { cookie =>
              request.setHeader("X-CSRF-TOKEN", cookie.getValue)
            }
          }
      })
      .build()
}
