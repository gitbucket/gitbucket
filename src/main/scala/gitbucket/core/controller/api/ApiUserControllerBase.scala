package gitbucket.core.controller.api
import gitbucket.core.api.{ApiError, ApiUser, CreateAUser, JsonFormat, RenameAUser, UpdateAUser}
import gitbucket.core.controller.AccountManagementControllerBase
import gitbucket.core.service.{AccountRenamePolicy, AccountService, RepositoryService}
import gitbucket.core.util.{AdminAuthenticator, Keys, UsersAuthenticator}
import gitbucket.core.util.Implicits._
import gitbucket.core.util.StringUtil._
import org.scalatra.{BadRequest, NoContent}

trait ApiUserControllerBase extends AccountManagementControllerBase {
  self: RepositoryService & AccountService & AdminAuthenticator & UsersAuthenticator =>

  /**
   * i. Get a single user
   * https://developer.github.com/v3/users/#get-a-single-user
   * This API also returns group information (as GitHub).
   */
  get("/api/v3/users/:userName") {
    getAccountByUserName(params("userName")).map { account =>
      JsonFormat(ApiUser(account))
    } getOrElse NotFound()
  }

  /**
   * ii. Get the authenticated user
   * https://developer.github.com/v3/users/#get-the-authenticated-user
   */
  get("/api/v3/user") {
    context.loginAccount.map { account =>
      JsonFormat(ApiUser(account))
    } getOrElse Unauthorized()
  }

  /**
   * ii-b. Get a user using their ID
   * https://docs.github.com/en/rest/users/users#get-a-user-using-their-id
   * This API also returns group information (as GitHub).
   */
  get("/api/v3/user/:id") {
    // Leave other /user/* paths (/user/repos, /user/orgs) to their own routes
    val id = params("id").toLongOption.getOrElse(pass())
    getAccountById(id).map { account =>
      JsonFormat(ApiUser(account))
    } getOrElse NotFound()
  }

  /*
   * iii. Update the authenticated user
   * https://developer.github.com/v3/users/#update-the-authenticated-user
   */
  patch("/api/v3/user")(usersOnly {
    (for {
      data <- extractFromJsonBody[UpdateAUser]
    } yield {
      val loginAccount = context.loginAccount.get
      val updatedAccount = loginAccount.copy(
        mailAddress = data.email.getOrElse(loginAccount.mailAddress)
      )
      updateAccount(updatedAccount)
      JsonFormat(ApiUser(updatedAccount))
    }) getOrElse BadRequest()
  })

  /*
   * iv. Get contextual information about a user
   * https://developer.github.com/v3/users/#get-contextual-information-about-a-user
   */

  /*
   * v. Get all users
   * https://developer.github.com/v3/users/#get-all-users
   */
  get("/api/v3/users") {
    JsonFormat(getAllUsers(false, false).map(a => ApiUser(a)))
  }

  /*
   * ghe: i. Create a new user
   * https://developer.github.com/enterprise/2.14/v3/enterprise-admin/users/#create-a-new-user
   */
  post("/api/v3/admin/users")(adminOnly {
    (for {
      data <- extractFromJsonBody[CreateAUser]
    } yield {
      val user = createAccount(
        data.login,
        pbkdf2_sha256(data.password),
        data.fullName.getOrElse(data.login),
        data.email,
        data.isAdmin.getOrElse(false),
        data.description,
        data.url
      )
      JsonFormat(ApiUser(user))
    }) getOrElse BadRequest()
  })

  /*
   * ghe: Update the username for a user
   * https://docs.github.com/en/enterprise-server@3.14/rest/enterprise-admin/users#update-the-username-for-a-user
   */
  patch("/api/v3/admin/users/:userName")(adminOnly {
    val oldUserName = params("userName")
    getAccountByUserName(oldUserName, includeRemoved = true) match {
      case None          => NotFound()
      case Some(account) =>
        extractFromJsonBody[RenameAUser] match {
          case None       => BadRequest()
          case Some(data) =>
            val newUserName = data.login
            // renameUserName needs the current user name to allow it to be unchanged (or
            // changed only in case); it reads it from a "userName" param, matching the
            // :userName path parameter used by this route.
            val currentUserNameParam = Map("userName" -> Seq(oldUserName))
            val validationError = identifier
              .validate("login", newUserName, messages)
              .orElse(reservedNames.validate("login", newUserName, messages))
              .orElse(renameUserName.validate("login", newUserName, currentUserNameParam, messages))
            validationError match {
              case Some(message) => BadRequest(JsonFormat(ApiError(message)))
              case None          =>
                if (oldUserName != newUserName) {
                  renameAccount(oldUserName, newUserName)
                  context.loginAccount.foreach { admin =>
                    AccountRenamePolicy.logAdminRename(context.settings, oldUserName, newUserName, admin.userName)
                  }
                  // Keep the current session in sync if the signed in admin renamed themself
                  context.loginAccount.withFilter(_.userName == oldUserName).foreach { a =>
                    session.setAttribute(Keys.Session.LoginAccount, a.copy(userName = newUserName))
                  }
                }
                JsonFormat(ApiUser(account.copy(userName = newUserName)))
            }
        }
    }
  })

  /*
   * ghe: vii. Suspend a user
   * https://developer.github.com/enterprise/2.14/v3/enterprise-admin/users/#suspend-a-user
   */
  put("/api/v3/users/:userName/suspended")(
    adminOnly {
      val userName = params("userName")
      getAccountByUserName(userName) match {
        case Some(targetAccount) =>
          removeUserRelatedData(userName)
          updateAccount(targetAccount.copy(isRemoved = true))
          NoContent()
        case None =>
          NotFound()
      }
    }
  )

  /*
   * ghe: vii. Unsuspend a user
   * https://developer.github.com/enterprise/2.14/v3/enterprise-admin/users/#unsuspend-a-user
   */
  delete("/api/v3/users/:userName/suspended")(
    adminOnly {
      val userName = params("userName")
      getAccountByUserName(userName, true) match {
        case Some(targetAccount) =>
          updateAccount(targetAccount.copy(isRemoved = false))
          NoContent()
        case None =>
          NotFound()
      }
    }
  )
}
