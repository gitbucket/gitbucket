package gitbucket.core.util

import org.scalatest.funspec.AnyFunSpec

class StringUtilSpec extends AnyFunSpec {

  describe("urlEncode") {
    it("should encode whitespace to %20") {
      val encoded = StringUtil.urlEncode("aa bb")
      assert(encoded == "aa%20bb")
    }
  }

  describe("urlDecode") {
    it("should decode encoded string to original string") {
      val encoded = StringUtil.urlEncode("あいうえお")
      assert(StringUtil.urlDecode(encoded) == "あいうえお")
    }
    it("should decode en%20 to whitespace") {
      assert(StringUtil.urlDecode("aa%20bb") == "aa bb")
    }
  }

  describe("splitWords") {
    it("should split string by whitespaces") {
      val split = StringUtil.splitWords("aa bb\tcc　dd \t　ee")
      assert(split === Array("aa", "bb", "cc", "dd", "ee"))
    }
  }

  describe("escapeHtml") {
    it("should escape &, <, > and \"") {
      assert(
        StringUtil.escapeHtml("<a href=\"/test\">a & b</a>") == "&lt;a href=&quot;/test&quot;&gt;a &amp; b&lt;/a&gt;"
      )
    }
  }

  describe("md5") {
    it("should generate MD5 hash") {
      assert(StringUtil.md5("abc") == "900150983cd24fb0d6963f7d28e17f72")
    }
  }

  describe("sha1") {
    it("should generate SHA1 hash") {
      assert(StringUtil.sha1("abc") == "a9993e364706816aba3e25717850c26c9cd0d89d")
    }
  }

  describe("extractIssueId") {
    it("should extract '#xxx' and return extracted id") {
      assert(StringUtil.extractIssueId("(refs #123)").toSeq == Seq("123"))
    }
    it("should return Nil from message which does not contain #xxx") {
      assert(StringUtil.extractIssueId("this is test!").toSeq == Nil)
    }
  }

  describe("extractGlobalIssueId") {
    it("should extract '#xxx' and return extracted id") {
      assert(StringUtil.extractGlobalIssueId("(refs #123)").toSeq == List((None, None, Some("123"))))
    }
    it("should extract 'owner/repository#xxx' and return extracted owner, repository and id") {
      assert(
        StringUtil.extractGlobalIssueId("(refs root/test#123)").toSeq == List((Some("root"), Some("test"), Some("123")))
      )
    }
    it("should return Nil from message which does not contain #xxx") {
      assert(StringUtil.extractGlobalIssueId("this is test!").toSeq == Nil)
    }
  }

  describe("extractCloseId") {
    it("should extract 'close #xxx' and return extracted id") {
      assert(StringUtil.extractCloseId("(close #123)").toSeq == Seq("123"))
    }
    it("should returns Nil from message which does not contain close command") {
      assert(StringUtil.extractCloseId("(refs #123)").toSeq == Nil)
    }
    it("should extract 'close #x, #y, #z' and return extracted multi id") {
      assert(StringUtil.extractCloseId("(close #1, #2, #3, wip #4, close #5)").toSeq == Seq("1", "2", "3", "5"))
    }
  }

  describe("getRepositoryViewerUrl") {
    val baseUrl = Some("http://localhost:8080")
    it("should convert GitBucket repository url") {
      assert(
        StringUtil
          .getRepositoryViewerUrl(
            "http://localhost:8080/git/root/gitbucket.git",
            baseUrl
          ) == "http://localhost:8080/root/gitbucket"
      )
      assert(
        StringUtil
          .getRepositoryViewerUrl(
            "http://root@localhost:8080/git/root/gitbucket.git",
            baseUrl
          ) == "http://localhost:8080/root/gitbucket"
      )
    }
    it("should convert GitHub repository url") {
      assert(
        StringUtil
          .getRepositoryViewerUrl(
            "https://github.com/root/gitbucket.git",
            baseUrl
          ) == "https://github.com/root/gitbucket"
      )
      assert(
        StringUtil
          .getRepositoryViewerUrl(
            "https://root@github.com/root/gitbucket.git",
            baseUrl
          ) == "https://github.com/root/gitbucket"
      )
    }
    it("should convert BitBucket repository url") {
      assert(
        StringUtil
          .getRepositoryViewerUrl(
            "https://bitbucket.org/root/gitbucket.git",
            baseUrl
          ) == "https://bitbucket.org/root/gitbucket"
      )
      assert(
        StringUtil
          .getRepositoryViewerUrl(
            "https://root@bitbucket.org/root/gitbucket.git",
            baseUrl
          ) == "https://bitbucket.org/root/gitbucket"
      )
    }
    it("should convert GitLab repository url") {
      assert(
        StringUtil
          .getRepositoryViewerUrl(
            "https://gitlab.com/root/gitbucket.git",
            baseUrl
          ) == "https://gitlab.com/root/gitbucket"
      )
      assert(
        StringUtil
          .getRepositoryViewerUrl(
            "https://root@gitlab.com/root/gitbucket.git",
            baseUrl
          ) == "https://gitlab.com/root/gitbucket"
      )
    }
  }

  describe("hasUtf8Bom") {
    it("should return true for byte array starting with UTF-8 BOM") {
      val withBom = Array[Byte](0xef.toByte, 0xbb.toByte, 0xbf.toByte, 'H'.toByte, 'i'.toByte)
      assert(StringUtil.hasUtf8Bom(withBom) == true)
    }
    it("should return false for byte array without BOM") {
      val withoutBom = Array[Byte]('H'.toByte, 'e'.toByte, 'l'.toByte, 'l'.toByte, 'o'.toByte)
      assert(StringUtil.hasUtf8Bom(withoutBom) == false)
    }
    it("should return false for empty byte array") {
      assert(StringUtil.hasUtf8Bom(Array.emptyByteArray) == false)
    }
    it("should return false for byte array with less than 3 bytes") {
      assert(StringUtil.hasUtf8Bom(Array[Byte](0xef.toByte, 0xbb.toByte)) == false)
    }
  }

  describe("Utf8Bom") {
    it("should be the correct BOM byte sequence") {
      assert(StringUtil.Utf8Bom.length == 3)
      assert((StringUtil.Utf8Bom(0) & 0xff) == 0xef)
      assert((StringUtil.Utf8Bom(1) & 0xff) == 0xbb)
      assert((StringUtil.Utf8Bom(2) & 0xff) == 0xbf)
    }
  }

  describe("signToken and verifyToken") {
    it("should return the value of a signed token") {
      assert(
        StringUtil.verifyToken(StringUtil.signToken("123 root/repo upload abc")) == Some("123 root/repo upload abc")
      )
    }
    it("should refuse a changed token") {
      val Array(value, signature) = StringUtil.signToken("123 root/repo upload abc").split('.')
      val other = StringUtil.signToken("123 root/other upload abc").split('.')
      assert(StringUtil.verifyToken(s"${other(0)}.$signature") == None)
      assert(StringUtil.verifyToken(s"$value.${other(1)}") == None)
      assert(StringUtil.verifyToken(value) == None)
      assert(StringUtil.verifyToken("not a token") == None)
      assert(StringUtil.verifyToken("!!.??") == None)
    }
  }
}
