package gitbucket.core.util

import org.scalatest.funsuite.AnyFunSuite

import java.net.InetAddress

class HttpClientUtilSpec extends AnyFunSuite {

  test("isPrivateAddress") {
    assert(HttpClientUtil.isPrivateAddress("localhost") == true)
    assert(HttpClientUtil.isPrivateAddress("192.168.10.2") == true)
    assert(HttpClientUtil.isPrivateAddress("169.254.169.254") == true)
    assert(HttpClientUtil.isPrivateAddress("www.google.com") == false)
  }

  test("isPrivateAddress covers the unspecified address and the shared address space") {
    assert(HttpClientUtil.isPrivateAddress("0.0.0.0") == true)
    assert(HttpClientUtil.isPrivateAddress("0") == true)
    assert(HttpClientUtil.isPrivateAddress("::") == true)
    assert(HttpClientUtil.isPrivateAddress("[::]") == true)
    assert(HttpClientUtil.isPrivateAddress("100.64.0.0") == true)
    assert(HttpClientUtil.isPrivateAddress("100.64.0.1") == true)
    assert(HttpClientUtil.isPrivateAddress("100.127.255.255") == true)
    assert(HttpClientUtil.isPrivateAddress("100.63.255.255") == false)
    assert(HttpClientUtil.isPrivateAddress("100.128.0.0") == false)
  }

  test("isPrivateAddress covers IPv6 unique local addresses (fc00::/7)") {
    assert(HttpClientUtil.isPrivateAddress("fc00::") == true)
    assert(HttpClientUtil.isPrivateAddress("fd12:3456::1") == true)
    assert(HttpClientUtil.isPrivateAddress("[fd12:3456::1]") == true)
    assert(HttpClientUtil.isPrivateAddress("fdff:ffff:ffff:ffff:ffff:ffff:ffff:ffff") == true)
    assert(HttpClientUtil.isPrivateAddress("fbff:ffff:ffff:ffff:ffff:ffff:ffff:ffff") == false)
    assert(HttpClientUtil.isPrivateAddress("fe00::") == false)
    assert(HttpClientUtil.isPrivateAddress("2001:db8::1") == false)
  }

  test("isPrivateAddress of a resolved address") {
    assert(HttpClientUtil.isPrivateAddress(InetAddress.getByAddress("host.example", Array[Byte](8, 8, 8, 8))) == false)
    assert(HttpClientUtil.isPrivateAddress(InetAddress.getByAddress("host.example", Array[Byte](127, 0, 0, 1))) == true)
  }

}
