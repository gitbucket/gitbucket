package gitbucket.core.scalatra

import org.scalatra.{FlashMapSupport, ScalatraServlet}
import org.scalatra.test.scalatest.ScalatraFunSuite

/**
 * Tests of [[FlashMapSessionSupport]], with plain Scalatra only (no GitBucket code).
 */
class FlashMapSessionSupportSpec extends ScalatraFunSuite {

  class TestServlet extends ScalatraServlet with FlashMapSupport with FlashMapSessionSupport {
    get("/") { "ok" }
    get("/message") { flash.get("message").getOrElse("none") }
    post("/message") {
      flash("message") = "posted"
      redirect("/message")
    }
    post("/now") {
      flash.now("message") = "now"
      if (params.contains("keep")) flash.keep()
      "now"
    }
    post("/late") {
      response.flushBuffer()
      flash("message") = "late"
      "written"
    }
    get("/session") { session.setAttribute("x", "y"); "session" }
  }

  addServlet(new TestServlet, "/*")

  private def setsSession: Boolean = Option(header("Set-Cookie")).exists(_.startsWith("JSESSIONID="))

  test("a request that doesn't write the flash map creates no session") {
    get("/") {
      assert(status == 200)
      assert(!setsSession, String.valueOf(header("Set-Cookie")))
    }
    get("/message") {
      assert(body == "none")
      assert(!setsSession, String.valueOf(header("Set-Cookie")))
    }
  }

  test("writing the flash map before a redirect creates the session; the next request reads the entry once") {
    session {
      post("/message") {
        assert(status == 302)
        assert(setsSession)
      }
      get("/message") { assert(body == "posted") }
      get("/message") { assert(body == "none") }
    }
  }

  test("flash.now creates no session") {
    post("/now") {
      assert(body == "now")
      assert(!setsSession, String.valueOf(header("Set-Cookie")))
    }
  }

  test("flash.now entries kept for the next request create the session") {
    session {
      post("/now", "keep" -> "true") { assert(setsSession) }
      get("/message") { assert(body == "now") }
    }
  }

  test("writing the flash map after the response is committed without a session does not fail") {
    post("/late") { assert(body == "written") }
  }

  test("with an existing session, the flash map works as before") {
    session {
      get("/session") { assert(setsSession) }
      post("/message") { assert(status == 302) }
      get("/message") { assert(body == "posted") }
      get("/message") { assert(body == "none") }
    }
  }
}
