package gitbucket.core.servlet

import java.io.{File, FileInputStream, FileOutputStream}
import java.nio.file.{Files, StandardCopyOption}
import java.security.{DigestOutputStream, MessageDigest}
import java.text.MessageFormat
import javax.servlet.http.{HttpServlet, HttpServletRequest, HttpServletResponse}

import gitbucket.core.util.{FileUtil, StringUtil}
import org.apache.commons.io.{FileUtils, IOUtils}
import org.json4s.Formats
import org.json4s.jackson.Serialization._
import org.apache.http.HttpStatus

import scala.util.Using

/**
 * Provides GitLFS Transfer API
 * https://github.com/git-lfs/git-lfs/blob/master/docs/api/basic-transfers.md
 */
class GitLfsTransferServlet extends HttpServlet {

  private implicit val jsonFormats: Formats = gitbucket.core.api.JsonFormat.jsonFormats
  private val LongObjectIdLength = 32
  private val LongObjectIdStringLength = LongObjectIdLength * 2

  override protected def doGet(req: HttpServletRequest, res: HttpServletResponse): Unit = {
    for {
      (owner, repository, oid) <- getPathInfo(req, res) if checkToken(req, owner, repository, "download", oid, res)
    } yield {
      val file = new File(FileUtil.getLfsFilePath(owner, repository, oid))
      if (file.exists()) {
        res.setStatus(HttpStatus.SC_OK)
        res.setContentType("application/octet-stream")
        res.setHeader("Content-Length", file.length.toString)
        Using.resources(new FileInputStream(file), res.getOutputStream) { (in, out) =>
          IOUtils.copy(in, out)
          out.flush()
        }
      } else {
        sendError(res, HttpStatus.SC_NOT_FOUND, MessageFormat.format("Object ''{0}'' not found", oid))
      }
    }
  }

  override protected def doPut(req: HttpServletRequest, res: HttpServletResponse): Unit = {
    for {
      (owner, repository, oid) <- getPathInfo(req, res) if checkToken(req, owner, repository, "upload", oid, res)
    } yield {
      val file = new File(FileUtil.getLfsFilePath(owner, repository, oid))
      if (!oid.matches("[0-9a-f]{64}")) {
        sendError(res, HttpStatus.SC_UNPROCESSABLE_ENTITY, MessageFormat.format("Invalid object ID ''{0}''", oid))
      } else {
        // Write to a temporary file first; the object only replaces the file if its SHA-256 is the oid
        FileUtils.forceMkdir(file.getParentFile)
        val tmpFile = File.createTempFile(s"$oid.", ".tmp", file.getParentFile)
        try {
          val digest = MessageDigest.getInstance("SHA-256")
          Using.resources(req.getInputStream, new DigestOutputStream(new FileOutputStream(tmpFile), digest)) {
            (in, out) =>
              IOUtils.copy(in, out)
          }
          if (digest.digest.map(b => "%02x".format(b)).mkString == oid) {
            Files.move(tmpFile.toPath, file.toPath, StandardCopyOption.REPLACE_EXISTING)
            res.setStatus(HttpStatus.SC_OK)
          } else {
            sendError(
              res,
              HttpStatus.SC_UNPROCESSABLE_ENTITY,
              MessageFormat.format("The content of object ''{0}'' doesn''t match its ID", oid)
            )
          }
        } finally {
          Files.deleteIfExists(tmpFile.toPath)
        }
      }
    }
  }

  /** The token from the batch API is valid for one object, repository and operation until it expires. */
  private def checkToken(
    req: HttpServletRequest,
    owner: String,
    repository: String,
    operation: String,
    oid: String,
    res: HttpServletResponse
  ): Boolean = {
    val valid = Option(req.getHeader("Authorization"))
      .flatMap(token => StringUtil.verifyToken(token).map(_.split(" ")))
      .exists {
        case Array(expireAt, target, targetOperation, targetOid) =>
          target == s"$owner/$repository" && targetOperation == operation && targetOid == oid &&
          expireAt.toLong > System.currentTimeMillis
        case _ => false
      }
    if (!valid) sendError(res, HttpStatus.SC_UNAUTHORIZED, "Invalid or expired token")
    valid
  }

  private def getPathInfo(req: HttpServletRequest, res: HttpServletResponse): Option[(String, String, String)] = {
    req.getRequestURI.substring(1).split("/").reverse match {
      case Array(oid, repository, owner, _*) => Some((owner, repository, oid))
      case _                                 => None
    }
  }

  private def sendError(res: HttpServletResponse, status: Int, message: String): Unit = {
    res.setStatus(status)
    Using.resource(res.getWriter()) { out =>
      out.write(write(GitLfs.Error(message)))
      out.flush()
    }
  }

}
