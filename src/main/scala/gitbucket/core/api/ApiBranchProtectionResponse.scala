package gitbucket.core.api

import gitbucket.core.model.Account
import gitbucket.core.service.ProtectedBranchService
import org.json4s._

/** https://docs.github.com/en/rest/branches/branch-protection#get-branch-protection */
case class ApiBranchProtectionResponse(
  url: Option[ApiPath], // for output
  enabled: Boolean,
  required_status_checks: Option[ApiBranchProtectionResponse.Status],
  restrictions: Option[ApiBranchProtectionResponse.Restrictions],
  enforce_admins: Option[ApiBranchProtectionResponse.EnforceAdmins]
) {
  def status: ApiBranchProtectionResponse.Status =
    required_status_checks.getOrElse(ApiBranchProtectionResponse.statusNone)
}

object ApiBranchProtectionResponse {

  case class EnforceAdmins(enabled: Boolean)

//  /** form for enabling-and-disabling-branch-protection */
//  case class EnablingAndDisabling(protection: ApiBranchProtectionResponse)

  /** @param restrictionsAccounts the accounts of `info.restrictionsUsers` */
  def apply(
    info: ProtectedBranchService.ProtectedBranchInfo,
    restrictionsAccounts: Seq[Account]
  ): ApiBranchProtectionResponse =
    ApiBranchProtectionResponse(
      url = Some(
        ApiPath(
          s"/api/v3/repos/${info.owner}/${info.repository}/branches/${info.branch}/protection"
        )
      ),
      enabled = info.enabled,
      required_status_checks = requiredStatusChecks(info),
      restrictions = info.restrictionsUsers.map { _ =>
        val path = s"/api/v3/repos/${info.owner}/${info.repository}/branches/${info.branch}/protection/restrictions"
        Restrictions(
          url = ApiPath(path),
          users_url = ApiPath(s"${path}/users"),
          teams_url = ApiPath(s"${path}/teams"),
          apps_url = ApiPath(s"${path}/apps"),
          users = restrictionsAccounts.map(RestrictionsUser(_))
        )
      },
      enforce_admins = if (info.enabled) Some(EnforceAdmins(info.enforceAdmins)) else None
    )

  def requiredStatusChecks(info: ProtectedBranchService.ProtectedBranchInfo): Option[Status] =
    info.contexts.map { contexts =>
      Status(
        Some(
          ApiPath(
            s"/api/v3/repos/${info.owner}/${info.repository}/branches/${info.branch}/protection/required_status_checks"
          )
        ),
        EnforcementLevel(info.enabled && info.contexts.nonEmpty, info.enforceAdmins),
        contexts,
        Some(
          ApiPath(
            s"/api/v3/repos/${info.owner}/${info.repository}/branches/${info.branch}/protection/required_status_checks/contexts"
          )
        )
      )
    }

  val statusNone: Status = Status(None, Off, Seq.empty, None)

  case class Status(
    url: Option[ApiPath], // for output
    enforcement_level: EnforcementLevel,
    contexts: Seq[String],
    contexts_url: Option[ApiPath] // for output
  )

  sealed class EnforcementLevel(val name: String)
  case object Off extends EnforcementLevel("off")
  case object NonAdmins extends EnforcementLevel("non_admins")
  case object Everyone extends EnforcementLevel("everyone")

  object EnforcementLevel {
    def apply(enabled: Boolean, includeAdministrators: Boolean): EnforcementLevel =
      if (enabled) {
        if (includeAdministrators) {
          Everyone
        } else {
          NonAdmins
        }
      } else {
        Off
      }
  }

  /** GitBucket restricts pushes to users only, so `teams` and `apps`, which GitHub always returns, are empty. */
  case class Restrictions(
    url: ApiPath,
    users_url: ApiPath,
    teams_url: ApiPath,
    apps_url: ApiPath,
    users: Seq[RestrictionsUser],
    teams: Seq[String] = Nil,
    apps: Seq[String] = Nil
  )

  /** Unlike [[ApiUser]], has no `name` and `email`, which GitHub doesn't return here. */
  case class RestrictionsUser(
    id: Long,
    login: String,
    `type`: String,
    site_admin: Boolean,
    url: ApiPath,
    html_url: ApiPath,
    avatar_url: ApiPath
  )

  object RestrictionsUser {
    def apply(account: Account): RestrictionsUser = {
      val user = ApiUser(account)
      RestrictionsUser(
        id = user.id,
        login = user.login,
        `type` = user.`type`,
        site_admin = user.site_admin,
        url = user.url,
        html_url = user.html_url,
        avatar_url = user.avatar_url
      )
    }
  }

  implicit val enforcementLevelSerializer: CustomSerializer[EnforcementLevel] =
    new CustomSerializer[EnforcementLevel](format =>
      (
        {
          case JString("off")        => Off
          case JString("non_admins") => NonAdmins
          case JString("everyone")   => Everyone
        },
        { case x: EnforcementLevel =>
          JString(x.name)
        }
      )
    )
}
