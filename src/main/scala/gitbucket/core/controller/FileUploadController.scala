package gitbucket.core.controller

import java.io.File
import gitbucket.core.model.Account
import gitbucket.core.service.{AccountService, ReleaseService, RepositoryService}
import gitbucket.core.servlet.Database
import gitbucket.core.util.*
import gitbucket.core.util.Directory.*
import gitbucket.core.util.Implicits.*
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.dircache.DirCache
import org.eclipse.jgit.lib.{Constants, FileMode}
import org.scalatra.*
import org.scalatra.servlet.FileItem
import org.apache.commons.io.{FileUtils, IOUtils}

import javax.servlet.MultipartConfigElement
import scala.util.{Failure, Success, Try, Using}
import gitbucket.core.service.SystemSettingsService
import slick.jdbc.JdbcBackend.Session

/**
 * Provides Ajax based file upload functionality.
 *
 * This servlet saves uploaded file.
 */
class FileUploadController
    extends ScalatraServlet
    with RepositoryService
    with AccountService
    with ReleaseService
    with SystemSettingsService {

  post("/image") {
    // Anonymous users can upload only an avatar on the registration page
    if (
      session.get(Keys.Session.LoginAccount).isDefined || loadSystemSettings().basicBehavior.allowAccountRegistration
    ) {
      execute(
        { (file, fileId) =>
          FileUtils
            .writeByteArrayToFile(new File(getTemporaryDir(session.getId), FileUtil.checkFilename(fileId)), file.get())
          session += Keys.Session.Upload(fileId) -> file.name
        },
        FileUtil.isImage(_)
      )
    } else BadRequest()
  }

  post("/tmp") {
    // Don't accept not logged-in users
    session.get(Keys.Session.LoginAccount).collect { case _: Account =>
      execute(
        { (file, fileId) =>
          FileUtils
            .writeByteArrayToFile(new File(getTemporaryDir(session.getId), FileUtil.checkFilename(fileId)), file.get())
          session += Keys.Session.Upload(fileId) -> file.name
        },
        _ => true
      )
    } getOrElse BadRequest()
  }

  post("/file/:owner/:repository") {
    // Don't accept not logged-in users
    session.get(Keys.Session.LoginAccount).collect { case loginAccount: Account =>
      val owner = params("owner")
      val repository = params("repository")

      // Check whether logged-in user can read the repository
      onlyRepositoryReadableUser(owner, repository, loginAccount) {
        execute(
          { (file, fileId) =>
            FileUtils.writeByteArrayToFile(
              new File(
                getAttachedDir(owner, repository),
                FileUtil.checkFilename(fileId + "." + FileUtil.getExtension(file.getName))
              ),
              file.get()
            )
          },
          _ => true
        )
      }
    } getOrElse BadRequest()
  }

  post("/wiki/:owner/:repository") {
    // Don't accept not logged-in users
    session.get(Keys.Session.LoginAccount).collect { case loginAccount: Account =>
      val owner = params("owner")
      val repository = params("repository")

      // Check whether logged-in user can edit Wiki
      onlyWikiEditableUser(owner, repository, loginAccount) {
        execute(
          { (file, fileId) =>
            val fileName = file.getName
            LockUtil.lock(s"$owner/$repository/wiki") {
              Using.resource(Git.open(Directory.getWikiRepositoryDir(owner, repository))) { git =>
                val builder = DirCache.newInCore.builder()
                val inserter = git.getRepository.newObjectInserter()
                val headId = git.getRepository.resolve(Constants.HEAD + "^{commit}")

                if (headId != null) {
                  JGitUtil.processTree(git, headId) { (path, tree) =>
                    if (path != fileName) {
                      builder.add(JGitUtil.createDirCacheEntry(path, tree.getEntryFileMode, tree.getEntryObjectId))
                    }
                  }
                }

                val bytes = IOUtils.toByteArray(file.getInputStream)
                builder.add(
                  JGitUtil.createDirCacheEntry(
                    fileName,
                    FileMode.REGULAR_FILE,
                    inserter.insert(Constants.OBJ_BLOB, bytes)
                  )
                )
                builder.finish()

                JGitUtil.createNewCommit(
                  git,
                  inserter,
                  headId,
                  builder.getDirCache.writeTree(inserter),
                  Constants.HEAD,
                  loginAccount.fullName,
                  loginAccount.mailAddress,
                  s"Uploaded $fileName"
                )

                fileName
              }
            }
          },
          _ => true
        )
      }
    } getOrElse BadRequest()
  }

  post("/release/:owner/:repository/*") {
    session
      .get(Keys.Session.LoginAccount)
      .collect { case loginAccount: Account =>
        val owner = params("owner")
        val repository = params("repository")
        val tag = multiParams("splat").head
        onlyRepositoryWritableUser(owner, repository, loginAccount) {
          execute(
            { (file, fileId) =>
              FileUtils.writeByteArrayToFile(
                new File(getReleaseFilesDir(owner, repository), FileUtil.checkFilename(tag + "/" + fileId)),
                file.get()
              )
            },
            _ => true,
            loadSystemSettings().upload.largeMaxFileSize
          )
        }
      }
      .getOrElse(BadRequest())
  }

  post("/import") {
    import JDBCUtil.*
    session.get(Keys.Session.LoginAccount).collect {
      case loginAccount: Account if loginAccount.isAdmin =>
        execute(
          { (file, fileId) =>
            request2Session(request).conn.importAsSQL(file.getInputStream)
          },
          _ => true,
          Long.MaxValue // Admins only; a database export can be larger than the upload limit
        )
    }
    redirect("/admin/data")
  }

  private def onlyRepositoryReadableUser(owner: String, repository: String, loginAccount: Account)(
    action: => Any
  ): Any = {
    implicit val session: Session = Database.getSession(request)
    getRepository(owner, repository) match {
      case Some(x) if isReadable(x.repository, Some(loginAccount)) => action
      case _                                                       => BadRequest()
    }
  }

  private def onlyRepositoryWritableUser(owner: String, repository: String, loginAccount: Account)(
    action: => Any
  ): Any = {
    implicit val session: Session = Database.getSession(request)
    getRepository(owner, repository) match {
      case Some(x) if isWritable(x.repository, Some(loginAccount)) => action
      case _                                                       => BadRequest()
    }
  }

  private def onlyWikiEditableUser(owner: String, repository: String, loginAccount: Account)(action: => Any): Any = {
    implicit val session: Session = Database.getSession(request)
    getRepository(owner, repository) match {
      case Some(x) =>
        x.repository.options.wikiOption match {
          case "ALL" if !x.repository.isPrivate                                     => action
          case "PUBLIC" if hasGuestRole(owner, repository, Some(loginAccount))      => action
          case "PRIVATE" if hasDeveloperRole(owner, repository, Some(loginAccount)) => action
          case _                                                                    => BadRequest()
        }
      case None => BadRequest()
    }
  }

  // The body is parsed here, after the route's checks: the servlet has no multipart config, so no filter parses it
  // before. Jetty reads the config from the request attribute; Tomcat uses its maxPostSize (META-INF/context.xml).
  private def execute(
    f: (FileItem, String) => Unit,
    mimeTypeChecker: String => Boolean,
    maxFileSize: Long = loadSystemSettings().upload.maxFileSize
  ) = {
    val limit = if (maxFileSize == Long.MaxValue) -1L else maxFileSize // no limit for the data import
    val maxRequestSize = if (limit < 0) -1L else limit + 64 * 1024 // plus boundaries and part headers
    if (maxRequestSize >= 0 && request.getContentLengthLong > maxRequestSize) {
      RequestEntityTooLarge()
    } else {
      val config = new MultipartConfigElement("", limit, maxRequestSize, 1024 * 1024)
      request.setAttribute("org.eclipse.jetty.multipartConfig", config)
      Try(Option(request.getPart("file")).map(FileItem(_))) match {
        case Failure(_: IllegalStateException)                 => RequestEntityTooLarge() // a size limit
        case Success(Some(file)) if file.size > maxFileSize    => RequestEntityTooLarge()
        case Success(Some(file)) if mimeTypeChecker(file.name) =>
          val fileId = FileUtil.generateFileId
          f(file, fileId)
          contentType = "text/plain"
          Ok(fileId)
        case _ => BadRequest()
      }
    }
  }

}
