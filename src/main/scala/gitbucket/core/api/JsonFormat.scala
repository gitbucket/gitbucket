package gitbucket.core.api

import java.time._
import java.time.format.DateTimeFormatter
import java.util.Date

import scala.util.Try

import org.json4s._
import org.json4s.jackson.Serialization

object JsonFormat {

  case class Context(baseUrl: String, sshUrl: Option[String])

  val parserISO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss'Z'")

  val jsonFormats = Serialization.formats(NoTypeHints) + new CustomSerializer[Date](format =>
    (
      { case JString(s) =>
        Try(Date.from(Instant.parse(s))).getOrElse(throw new MappingException("Can't convert " + s + " to Date"))
      },
      { case x: Date => JString(OffsetDateTime.ofInstant(x.toInstant, ZoneId.of("UTC")).format(parserISO)) }
    )
  ) + FieldSerializer[ApiUser]() +
    FieldSerializer[ApiGroup]() +
    FieldSerializer[ApiPullRequest]() +
    FieldSerializer[ApiRepository]() +
    FieldSerializer[ApiCommitListItem.Parent]() +
    FieldSerializer[ApiCommitListItem]() +
    FieldSerializer[ApiCommitListItem.Commit]() +
    FieldSerializer[ApiCommitStatus]() +
    FieldSerializer[FieldSerializable]() +
    FieldSerializer[ApiCombinedCommitStatus]() +
    FieldSerializer[ApiPullRequest.Commit]() +
    FieldSerializer[ApiIssue]() +
    FieldSerializer[ApiComment]() +
    FieldSerializer[ApiContents]() +
    FieldSerializer[ApiLabel]() +
    FieldSerializer[ApiCommits]() +
    FieldSerializer[ApiCommits.Commit]() +
    FieldSerializer[ApiCommits.Tree]() +
    FieldSerializer[ApiCommits.Stats]() +
    FieldSerializer[ApiCommits.File]() +
    FieldSerializer[ApiRelease]() +
    FieldSerializer[ApiReleaseAsset]() +
    ApiBranchProtectionResponse.enforcementLevelSerializer

  def apiPathSerializer(c: Context) =
    new CustomSerializer[ApiPath](_ =>
      (
        {
          case JString(s) if s.startsWith(c.baseUrl) => ApiPath(s.substring(c.baseUrl.length))
          case JString(s)                            => throw new MappingException("Can't convert " + s + " to ApiPath")
        },
        { case ApiPath(path) =>
          JString(c.baseUrl + path)
        }
      )
    )

  /**
   * Writes an [[SshPath]] (`/owner/repository.git`) after the context's SSH server URL (`SshAddress.getUrl`) in the
   * form of `SshAddress.getUrl(owner, repository)`, the clone URL that the web UI shows: `ssh://git@host:port` +
   * path when the server URL has a scheme (any port but 22), and scp-style `git@host:owner/repository.git` when it
   * has none (port 22), as GitHub's `ssh_url`. Reads either form back.
   */
  def sshPathSerializer(c: Context) =
    new CustomSerializer[SshPath](_ =>
      (
        {
          case JString(s) if c.sshUrl.exists(sshUrl => s.startsWith(sshUrl)) =>
            val sshUrl = c.sshUrl.get
            val rest = s.substring(sshUrl.length)
            if (isScpStyle(sshUrl)) SshPath("/" + rest.stripPrefix(":")) else SshPath(rest)
          case JString(s) => throw new MappingException("Can't convert " + s + " to ApiPath")
        },
        { case SshPath(path) =>
          c.sshUrl.map { sshUrl =>
            if (isScpStyle(sshUrl)) JString(sshUrl + ":" + path.stripPrefix("/")) else JString(sshUrl + path)
          } getOrElse JNothing
        }
      )
    )

  /** Whether an SSH server URL from `SshAddress.getUrl` is the scheme-less `git@host` of port 22. */
  private def isScpStyle(sshUrl: String): Boolean = !sshUrl.contains("://")

  /**
   * convert object to json string
   */
  def apply(obj: AnyRef)(implicit c: Context): String =
    Serialization.write(obj)(jsonFormats + apiPathSerializer(c) + sshPathSerializer(c))

}
