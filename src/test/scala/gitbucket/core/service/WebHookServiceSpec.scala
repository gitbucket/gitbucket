package gitbucket.core.service

import com.sun.net.httpserver.{HttpExchange, HttpHandler, HttpServer}
import gitbucket.core.api.JsonFormat
import gitbucket.core.model.{WebHook, RepositoryWebHook}
import org.scalatest.funsuite.AnyFunSuite
import gitbucket.core.model.WebHookContentType

import java.net.InetSocketAddress
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.{CountDownLatch, TimeUnit}

class WebHookServiceSpec extends AnyFunSuite with ServiceSpecBase {
  lazy val service = new WebHookPullRequestService
    with AccountService
    with ActivityService
    with RepositoryService
    with MergeService
    with ProtectedBranchService
    with PullRequestService
    with IssuesService
    with CommitsService
    with LabelsService
    with MilestonesService
    with PrioritiesService
    with WebHookPullRequestReviewCommentService
    with RequestCache

  test("WebHookPullRequestService.getPullRequestsByRequestForWebhook") {
    withTestDB { implicit session =>
      val user1 = generateNewUserWithDBRepository("user1", "repo1")
      val user2 = generateNewUserWithDBRepository("user2", "repo2")
      val user3 = generateNewUserWithDBRepository("user3", "repo3")
      val issueUser = user("root")
      val (issue1, pullreq1) = generateNewPullRequest("user1/repo1/master1", "user2/repo2/master2", loginUser = "root")
      val (issue3, pullreq3) = generateNewPullRequest("user3/repo3/master3", "user2/repo2/master2", loginUser = "root")
      val (issue32, pullreq32) =
        generateNewPullRequest("user3/repo3/master32", "user2/repo2/master2", loginUser = "root")
      generateNewPullRequest("user2/repo2/master2", "user1/repo1/master2", loginUser = "root")
      service.addWebHook("user1", "repo1", "webhook1-1", Set(WebHook.PullRequest), WebHookContentType.FORM, Some("key"))
      service.addWebHook("user1", "repo1", "webhook1-2", Set(WebHook.PullRequest), WebHookContentType.FORM, Some("key"))
      service.addWebHook("user2", "repo2", "webhook2-1", Set(WebHook.PullRequest), WebHookContentType.FORM, Some("key"))
      service.addWebHook("user2", "repo2", "webhook2-2", Set(WebHook.PullRequest), WebHookContentType.FORM, Some("key"))
      service.addWebHook("user3", "repo3", "webhook3-1", Set(WebHook.PullRequest), WebHookContentType.FORM, Some("key"))
      service.addWebHook("user3", "repo3", "webhook3-2", Set(WebHook.PullRequest), WebHookContentType.FORM, Some("key"))

      assert(service.getPullRequestsByRequestForWebhook("user1", "repo1", "master1") == Map.empty)

      val r = service.getPullRequestsByRequestForWebhook("user2", "repo2", "master2").view.mapValues(_.map(_.url).toSet)

      assert(r.size == 3)
      assert(r((issue1, issueUser, pullreq1, user1, user2)) == Set("webhook1-1", "webhook1-2"))
      assert(r((issue3, issueUser, pullreq3, user3, user2)) == Set("webhook3-1", "webhook3-2"))
      assert(r((issue32, issueUser, pullreq32, user3, user2)) == Set("webhook3-1", "webhook3-2"))

      // when closed, it not founds.
      service.updateClosed("user1", "repo1", issue1.issueId, true)

      val r2 =
        service.getPullRequestsByRequestForWebhook("user2", "repo2", "master2").view.mapValues(_.map(_.url).toSet)
      assert(r2.size == 2)
      assert(r2((issue3, issueUser, pullreq3, user3, user2)) == Set("webhook3-1", "webhook3-2"))
      assert(r2((issue32, issueUser, pullreq32, user3, user2)) == Set("webhook3-1", "webhook3-2"))
    }
  }

  test("add and get and update and delete") {
    withTestDB { implicit session =>
      val user1 = generateNewUserWithDBRepository("user1", "repo1")
      val formType = WebHookContentType.FORM
      val jsonType = WebHookContentType.JSON
      service.addWebHook("user1", "repo1", "http://example.com", Set(WebHook.PullRequest), formType, Some("key"))
      assert(
        service.getWebHooks("user1", "repo1") == List(
          (
            RepositoryWebHook("user1", "repo1", 1, "http://example.com", formType, Some("key")),
            Set(WebHook.PullRequest)
          )
        )
      )
      assert(
        service.getWebHook("user1", "repo1", "http://example.com") == Some(
          (
            RepositoryWebHook("user1", "repo1", 1, "http://example.com", formType, Some("key")),
            Set(WebHook.PullRequest)
          )
        )
      )
      assert(
        service.getWebHooksByEvent("user1", "repo1", WebHook.PullRequest) == List(
          (RepositoryWebHook("user1", "repo1", 1, "http://example.com", formType, Some("key")))
        )
      )
      assert(service.getWebHooksByEvent("user1", "repo1", WebHook.Push) == Nil)
      assert(service.getWebHook("user1", "repo1", "http://example.com2") == None)
      assert(service.getWebHook("user2", "repo1", "http://example.com") == None)
      assert(service.getWebHook("user1", "repo2", "http://example.com") == None)
      service.updateWebHook(
        "user1",
        "repo1",
        "http://example.com",
        Set(WebHook.Push, WebHook.Issues),
        jsonType,
        Some("key")
      )
      assert(
        service.getWebHook("user1", "repo1", "http://example.com") == Some(
          (
            RepositoryWebHook("user1", "repo1", 1, "http://example.com", jsonType, Some("key")),
            Set(WebHook.Push, WebHook.Issues)
          )
        )
      )
      assert(service.getWebHooksByEvent("user1", "repo1", WebHook.PullRequest) == Nil)
      assert(
        service.getWebHooksByEvent("user1", "repo1", WebHook.Push) == List(
          (RepositoryWebHook("user1", "repo1", 1, "http://example.com", jsonType, Some("key")))
        )
      )
      service.deleteWebHook("user1", "repo1", "http://example.com")
      assert(service.getWebHook("user1", "repo1", "http://example.com") == None)
    }
  }

  test("getWebHooks, getWebHooksByEvent") {
    withTestDB { implicit session =>
      val user1 = generateNewUserWithDBRepository("user1", "repo1")
      val ctype = WebHookContentType.FORM
      service.addWebHook("user1", "repo1", "http://example.com/1", Set(WebHook.PullRequest), ctype, Some("key"))
      service.addWebHook("user1", "repo1", "http://example.com/2", Set(WebHook.Push), ctype, Some("key"))
      service.addWebHook(
        "user1",
        "repo1",
        "http://example.com/3",
        Set(WebHook.PullRequest, WebHook.Push),
        ctype,
        Some("key")
      )
      assert(
        service.getWebHooks("user1", "repo1") == List(
          RepositoryWebHook("user1", "repo1", 1, "http://example.com/1", ctype, Some("key")) -> Set(
            WebHook.PullRequest
          ),
          RepositoryWebHook("user1", "repo1", 2, "http://example.com/2", ctype, Some("key")) -> Set(WebHook.Push),
          RepositoryWebHook("user1", "repo1", 3, "http://example.com/3", ctype, Some("key")) -> Set(
            WebHook.PullRequest,
            WebHook.Push
          )
        )
      )
      assert(
        service.getWebHooksByEvent("user1", "repo1", WebHook.PullRequest) == List(
          RepositoryWebHook("user1", "repo1", 1, "http://example.com/1", ctype, Some("key")),
          RepositoryWebHook("user1", "repo1", 3, "http://example.com/3", ctype, Some("key"))
        )
      )
    }
  }

  test("repository webhook ID operations are scoped to the repository") {
    withTestDB { implicit session =>
      val ctype = WebHookContentType.FORM
      generateNewUserWithDBRepository("user1", "repo1")
      generateNewUserWithDBRepository("user2", "repo2")
      service.addWebHook("user1", "repo1", "http://example.com/1", Set(WebHook.Push), ctype, Some("key1"))
      service.addWebHook("user2", "repo2", "http://example.com/2", Set(WebHook.Issues), ctype, Some("key2"))

      assert(service.getWebHookById("user1", "repo1", 2).isEmpty)
      assert(
        !service.updateWebHookByApi(
          2,
          "user1",
          "repo1",
          "http://example.com/updated",
          Set(WebHook.PullRequest),
          WebHookContentType.JSON,
          Some("updated")
        )
      )
      assert(!service.deleteWebHookById("user1", "repo1", 2))
      assert(
        service.getWebHookById("user2", "repo2", 2) == Some(
          RepositoryWebHook("user2", "repo2", 2, "http://example.com/2", ctype, Some("key2")) -> Set(WebHook.Issues)
        )
      )
    }
  }

  test("saving a webhook with events that GitBucket doesn't send logs a warning") {
    import ch.qos.logback.classic.{Level, Logger}
    import ch.qos.logback.classic.spi.ILoggingEvent
    import ch.qos.logback.core.read.ListAppender
    import org.slf4j.LoggerFactory
    import scala.jdk.CollectionConverters.*

    val logger = LoggerFactory.getLogger(classOf[WebHookService]).asInstanceOf[Logger]
    def warnings(f: => Unit): List[String] = {
      val appender = new ListAppender[ILoggingEvent]()
      appender.start()
      logger.addAppender(appender)
      try f
      finally logger.detachAppender(appender)
      appender.list.asScala.filter(_.getLevel == Level.WARN).map(_.getFormattedMessage).toList
    }

    withTestDB { implicit session =>
      val ctype = WebHookContentType.JSON
      val url = "https://hooks.example.com/services/secret-token"
      generateNewUserWithDBRepository("user1", "repo1")
      val unsent = Set[WebHook.Event](WebHook.Push, WebHook.Release, WebHook.Delete)
      def warning(target: String, host: String, events: String) =
        List(s"Webhook of $target to $host subscribes to events that GitBucket doesn't send: $events")
      val repo = "repository user1/repo1"
      val host = "hooks.example.com"

      assert(warnings(service.addWebHook("user1", "repo1", url, Set(WebHook.Push), ctype, None)).isEmpty)
      assert(
        warnings(service.updateWebHook("user1", "repo1", url, unsent, ctype, None)) ==
          warning(repo, host, "delete, release")
      )
      assert(
        warnings(service.updateWebHookByApi(1, "user1", "repo1", url, unsent, ctype, None)) ==
          warning(repo, host, "delete, release")
      )
      assert(
        warnings(service.addAccountWebHook("user1", url, unsent, ctype, None)) ==
          warning("account user1", host, "delete, release")
      )
      assert(warnings(service.updateAccountWebHook("user1", url, WebHook.Event.sent, ctype, None)).isEmpty)
      assert(
        warnings(service.addWebHook("user1", "repo1", "not a url", Set(WebHook.Status), ctype, None)) ==
          warning(repo, "an invalid URL", "status")
      )
    }
  }

  test("callWebHook keeps the response body, up to MaxResponseBodySize") {
    import com.sun.net.httpserver.HttpServer
    import gitbucket.core.api.JsonFormat
    import java.net.InetSocketAddress
    import org.apache.http.util.EntityUtils
    import scala.concurrent.Await
    import scala.concurrent.duration.*

    val smallBody = """{"message": "ok"}"""
    val largeBody = "x" * (WebHookService.MaxResponseBodySize + 1000)

    val server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0)
    server.createContext(
      "/",
      exchange => {
        exchange.getRequestBody.readAllBytes()
        val body = (if (exchange.getRequestURI.getPath == "/large") largeBody else smallBody).getBytes("UTF-8")
        exchange.sendResponseHeaders(200, body.length)
        exchange.getResponseBody.write(body)
        exchange.close()
      }
    )
    server.start()
    try {
      implicit val context: JsonFormat.Context = JsonFormat.Context("http://gitbucket.example.com", None)
      def callAndReadBody(path: String): String = {
        val url = s"http://127.0.0.1:${server.getAddress.getPort}$path"
        val webHook = RepositoryWebHook("user1", "repo1", 0, url, WebHookContentType.JSON, None)
        val (_, _, _, resFuture) = service
          .callWebHook(WebHook.Push, List(webHook), WebHookServiceSpec.TestPayload("test"), createSystemSettings())
          .head
        val res = Await.result(resFuture, 20.seconds)
        assert(res.getStatusLine.getStatusCode == 200)
        EntityUtils.toString(res.getEntity)
      }

      assert(callAndReadBody("/small") == smallBody)
      assert(callAndReadBody("/large") == largeBody.take(WebHookService.MaxResponseBodySize))
    } finally {
      server.stop(0)
    }
  }

  test("an account webhook registered before an account rename still receives deliveries") {
    val delivered = new CountDownLatch(1)
    val receivedEvent = new AtomicReference[String]
    val server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0)
    server.createContext(
      "/",
      new HttpHandler {
        override def handle(exchange: HttpExchange): Unit = {
          receivedEvent.set(exchange.getRequestHeaders.getFirst("X-Github-Event"))
          exchange.getRequestBody.close()
          exchange.sendResponseHeaders(204, -1)
          exchange.close()
          delivered.countDown()
        }
      }
    )
    server.start()

    try {
      withTestDB { implicit session =>
        implicit val context: JsonFormat.Context = JsonFormat.Context("http://localhost:8080", None)
        val oldOwner = "webhook-owner"
        val newOwner = "renamed-webhook-owner"
        val url = s"http://127.0.0.1:${server.getAddress.getPort}/"

        generateNewAccount(oldOwner)
        service.addAccountWebHook(oldOwner, url, Set(WebHook.Push), WebHookContentType.JSON, None)
        service.renameAccount(oldOwner, newOwner)

        service.callWebHookOf(newOwner, "repository", WebHook.Push, createSystemSettings())(
          Some(WebHookService.WebHookPushPayload.createDummyPayload(user(newOwner)))
        )

        assert(delivered.await(5, TimeUnit.SECONDS))
        assert(receivedEvent.get == "push")
      }
    } finally {
      server.stop(0)
    }
  }

  test("callWebHook gives up on a receiver that doesn't answer within the timeout") {
    import ch.qos.logback.classic.Logger
    import ch.qos.logback.classic.spi.ILoggingEvent
    import ch.qos.logback.core.read.ListAppender
    import com.sun.net.httpserver.HttpServer
    import gitbucket.core.api.JsonFormat
    import java.net.InetSocketAddress
    import java.util.concurrent.CountDownLatch
    import org.slf4j.LoggerFactory
    import scala.concurrent.Await
    import scala.concurrent.duration.*
    import scala.jdk.CollectionConverters.*

    val release = new CountDownLatch(1)
    val server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0)
    server.createContext("/", _ => release.await()) // accepts the request, never answers
    server.start()
    val logger = LoggerFactory.getLogger(classOf[WebHookService]).asInstanceOf[Logger]
    val appender = new ListAppender[ILoggingEvent]()
    appender.start()
    logger.addAppender(appender)
    try {
      implicit val context: JsonFormat.Context = JsonFormat.Context("http://gitbucket.example.com", None)
      val url = s"http://127.0.0.1:${server.getAddress.getPort}/"
      val webHook = RepositoryWebHook("user1", "repo1", 0, url, WebHookContentType.JSON, None)
      val settings = createSystemSettings()
      val oneSecond = settings.copy(webHook = settings.webHook.copy(timeout = 1))

      val start = System.currentTimeMillis
      val (_, _, _, resFuture) =
        service.callWebHook(WebHook.Push, List(webHook), WebHookServiceSpec.TestPayload("test"), oneSecond).head
      intercept[java.net.SocketTimeoutException](Await.result(resFuture, 10.seconds))
      assert(System.currentTimeMillis - start < 5000)

      // The failure is logged after the future completes
      val expected = s"Timed out after 1 s: web hook request to $url"
      val deadline = System.currentTimeMillis + 2000
      def logged = appender.list.asScala.exists(_.getFormattedMessage == expected)
      while (!logged && System.currentTimeMillis < deadline) Thread.sleep(50)
      assert(logged)
    } finally {
      logger.detachAppender(appender)
      release.countDown()
      server.stop(0)
    }
  }

  test("callWebHook returns a redirect as the response and doesn't follow it") {
    import com.sun.net.httpserver.HttpServer
    import gitbucket.core.api.JsonFormat
    import java.net.InetSocketAddress
    import java.util.concurrent.atomic.AtomicInteger
    import scala.concurrent.Await
    import scala.concurrent.duration.*

    val targetCalls = new AtomicInteger()
    val server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0)
    server.createContext(
      "/hook",
      exchange => {
        exchange.getRequestBody.readAllBytes()
        exchange.getResponseHeaders.add("Location", "/target")
        exchange.sendResponseHeaders(303, -1)
        exchange.close()
      }
    )
    server.createContext(
      "/target",
      exchange => {
        targetCalls.incrementAndGet()
        exchange.sendResponseHeaders(200, -1)
        exchange.close()
      }
    )
    server.start()
    try {
      implicit val context: JsonFormat.Context = JsonFormat.Context("http://gitbucket.example.com", None)
      val url = s"http://127.0.0.1:${server.getAddress.getPort}/hook"
      val webHook = RepositoryWebHook("user1", "repo1", 0, url, WebHookContentType.JSON, None)
      val (_, _, reqFuture, resFuture) = service
        .callWebHook(WebHook.Push, List(webHook), WebHookServiceSpec.TestPayload("test"), createSystemSettings())
        .head
      val res = Await.result(resFuture, 20.seconds)
      assert(res.getStatusLine.getStatusCode == 303)
      assert(res.getFirstHeader("Location").getValue == "/target")
      assert(Await.result(reqFuture, 1.second).getRequestLine.getUri.endsWith("/hook"))
      assert(targetCalls.get == 0)
    } finally {
      server.stop(0)
    }
  }
}

object WebHookServiceSpec {
  case class TestPayload(message: String) extends WebHookService.WebHookPayload
}
