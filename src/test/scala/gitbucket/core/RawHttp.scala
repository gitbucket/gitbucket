package gitbucket.core

import org.apache.http.impl.client.BasicCookieStore

import java.io.{BufferedReader, IOException, InputStreamReader}
import java.net.{Socket, SocketTimeoutException}
import java.nio.charset.StandardCharsets.UTF_8
import scala.jdk.CollectionConverters.*
import scala.util.Using

/**
 * Sends a request through a plain socket, for tests that need control over the body: an announced `Content-Length`
 * larger than what is sent, or a chunked body.
 */
object RawHttp {

  /**
   * Sends the request head and `body`. With `contentLength` the head announces that length, which may be larger than
   * `body`; without it the body is sent chunked and terminated, or, if `body` is empty, the request has neither
   * `Content-Length` nor `Transfer-Encoding` (no body). The cookies are sent with the CSRF token of their
   * `XSRF-TOKEN` cookie in the `X-CSRF-TOKEN` header, unless `csrfHeader` is false.
   *
   * @return
   *   the status the server answers with within 5 seconds, or `None` if it waits for the rest of the body
   */
  def status(
    port: Int,
    method: String,
    path: String,
    contentType: String,
    body: Array[Byte],
    contentLength: Option[Long],
    cookies: BasicCookieStore = new BasicCookieStore(),
    headers: Seq[String] = Nil,
    csrfHeader: Boolean = true
  ): Option[Int] =
    Using.resource(new Socket("localhost", port)) { socket =>
      socket.setSoTimeout(5000)
      val cookieList = cookies.getCookies.asScala.toSeq
      val head = Seq(
        s"$method $path HTTP/1.1",
        s"Host: localhost:$port",
        s"Content-Type: $contentType"
      ) ++ contentLength
        .map(length => s"Content-Length: $length")
        .orElse(
          Option.when(body.nonEmpty)("Transfer-Encoding: chunked")
        ) ++ Option.when(cookieList.nonEmpty)(
        "Cookie: " + cookieList.map(c => s"${c.getName}=${c.getValue}").mkString("; ")
      ) ++ cookieList
        .find(_.getName == "XSRF-TOKEN")
        .filter(_ => csrfHeader)
        .map(c => s"X-CSRF-TOKEN: ${c.getValue}") ++
        headers
      val out = socket.getOutputStream
      try {
        out.write(head.mkString("", "\r\n", "\r\n\r\n").getBytes(UTF_8))
        if (contentLength.isDefined) out.write(body)
        else if (body.nonEmpty) {
          body.grouped(8192).foreach { chunk =>
            out.write(f"${chunk.length}%x\r\n".getBytes(UTF_8))
            out.write(chunk)
            out.write("\r\n".getBytes(UTF_8))
          }
          out.write("0\r\n\r\n".getBytes(UTF_8))
        }
        out.flush()
      } catch {
        case _: IOException => // the server answered and closed the connection before the whole body was sent
      }
      try {
        val statusLine = new BufferedReader(new InputStreamReader(socket.getInputStream, UTF_8)).readLine()
        Option(statusLine).map(_.split(" ")(1).toInt)
      } catch {
        case _: SocketTimeoutException => None
      }
    }
}
