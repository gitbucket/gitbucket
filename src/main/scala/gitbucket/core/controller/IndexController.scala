package gitbucket.core.controller

import com.nimbusds.jwt.JWT

import java.net.URI
import com.nimbusds.oauth2.sdk.id.State
import com.nimbusds.openid.connect.sdk.Nonce
import gitbucket.core.helper.xml
import gitbucket.core.model.Account
import gitbucket.core.service.*
import gitbucket.core.util.Implicits.*
import gitbucket.core.util.*
import gitbucket.core.view.helpers.*
import org.scalatra.Ok
import org.scalatra.forms.*
import gitbucket.core.service.ActivityService.*
import gitbucket.core.view.helpers

class IndexController
    extends IndexControllerBase
    with RepositoryService
    with ActivityService
    with AccountService
    with RepositorySearchService
    with IssuesService
    with LabelsService
    with MilestonesService
    with PrioritiesService
    with UsersAuthenticator
    with ReferrerAuthenticator
    with AccessTokenService
    with AccountFederationService
    with OpenIDConnectService
    with RequestCache

trait IndexControllerBase extends ControllerBase {
  self: RepositoryService & ActivityService & AccountService & RepositorySearchService & IssuesService &
    UsersAuthenticator &
    ReferrerAuthenticator & AccessTokenService & AccountFederationService & OpenIDConnectService =>

  private case class SignInForm(userName: String, password: String, hash: Option[String])

  private val signinForm = mapping(
    "userName" -> trim(label("Username", text(required))),
    "password" -> trim(label("Password", text(required))),
    "hash" -> trim(optional(text()))
  )(SignInForm.apply)

//  val searchForm = mapping(
//    "query"      -> trim(text(required)),
//    "owner"      -> trim(text(required)),
//    "repository" -> trim(text(required))
//  )(SearchForm.apply)
//
//  case class SearchForm(query: String, owner: String, repository: String)

  private case class OidcAuthContext(state: State, nonce: Nonce, redirectBackURI: String)
  private case class OidcSessionContext(token: JWT)

  get("/") {
    context.loginAccount
      .map { account =>
        // val visibleOwnerSet: Set[String] = Set(account.userName) ++ getGroupsByUserName(account.userName)
        if (!isNewsFeedEnabled) {
          redirect("/dashboard/repos")
        } else {
          val repos = getVisibleRepositories(
            Some(account),
            None,
            withoutPhysicalInfo = true,
            limit = false
          )

          gitbucket.core.html.index(
            activities = getRecentActivitiesByRepos(repos.map(x => (x.owner, x.name)).toSet),
            recentRepositories = if (context.settings.basicBehavior.limitVisibleRepositories) {
              repos.filter(x => x.owner == account.userName)
            } else repos,
            showBannerToCreatePersonalAccessToken = hasAccountFederation(account.userName) && !hasAccessToken(
              account.userName
            ),
            enableNewsFeed = isNewsFeedEnabled
          )
        }
      }
      .getOrElse {
        gitbucket.core.html.index(
          activities = getRecentPublicActivities(),
          recentRepositories = getVisibleRepositories(None, withoutPhysicalInfo = true),
          showBannerToCreatePersonalAccessToken = false,
          enableNewsFeed = isNewsFeedEnabled
        )
      }
  }

  get("/_is_renderable") {
    helpers.isRenderable(params("filename"))
  }

  get("/signin") {
    if (context.loginAccount.nonEmpty) {
      redirect("/")
    }
    params.get("redirect").foreach { redirect =>
      if (redirect.startsWith("/")) {
        flash.update(Keys.Flash.Redirect, redirect)
      }
    }
    gitbucket.core.html.signin(flash.get("userName"), flash.get("password"), flash.get("error"))
  }

  post("/signin", signinForm) { form =>
    authenticate(context.settings, form.userName, form.password) match {
      case Some(account) =>
        flash.get(Keys.Flash.Redirect) match {
          case Some(redirectUrl: String) => signin(account, redirectUrl + form.hash.getOrElse(""))
          case _                         => signin(account)
        }
      case None =>
        flash.update("userName", form.userName)
        flash.update("password", form.password)
        flash.update("error", "Sorry, your Username and/or Password is incorrect. Please try again.")
        redirect("/signin")
    }
  }

  /**
   * Initiate an OpenID Connect authentication request.
   */
  post("/signin/oidc") {
    context.settings.oidc.map { oidc =>
      val redirectURI = new URI(s"$baseUrl/signin/oidc")
      val authenticationRequest = createOIDCAuthenticationRequest(oidc.issuer, oidc.clientID, redirectURI)
      val redirectBackURI = flash.get(Keys.Flash.Redirect) match {
        case Some(redirectBackURI: String) => redirectBackURI + params.getOrElse("hash", "")
        case _                             => "/"
      }
      session.setAttribute(
        Keys.Session.OidcAuthContext,
        OidcAuthContext(authenticationRequest.getState, authenticationRequest.getNonce, redirectBackURI)
      )
      redirect(authenticationRequest.toURI.toString)
    } getOrElse {
      NotFound()
    }
  }

  /**
   * Handle an OpenID Connect authentication response.
   */
  get("/signin/oidc") {
    context.settings.oidc.map { oidc =>
      val redirectURI = new URI(s"$baseUrl/signin/oidc")
      session.get(Keys.Session.OidcAuthContext) match {
        case Some(context: OidcAuthContext) =>
          authenticate(params.toMap, redirectURI, context.state, context.nonce, oidc).map { case (jwt, account) =>
            session.setAttribute(Keys.Session.OidcSessionContext, OidcSessionContext(jwt))
            signin(account, context.redirectBackURI)
          } orElse {
            flash.update("error", "Sorry, authentication failed. Please try again.")
            session.invalidate()
            redirect("/signin")
          }
        case _ =>
          flash.update("error", "Sorry, something wrong. Please try again.")
          session.invalidate()
          redirect("/signin")
      }
    } getOrElse {
      NotFound()
    }
  }

  get("/signout") {
    context.settings.oidc.foreach { oidc =>
      session.get(Keys.Session.OidcSessionContext).foreach { case context: OidcSessionContext =>
        val redirectURI = new URI(baseUrl)
        val authenticationRequest = createOIDLogoutRequest(oidc.issuer, oidc.clientID, redirectURI, context.token)
        session.invalidate()
        redirect(authenticationRequest.toURI.toString)
      }
    }
    session.invalidate()
    if (isDevFeatureEnabled(DevFeatures.KeepSession)) {
      deleteLoginAccountFromLocalFile()
    }
    redirect("/")
  }

  get("/activities.atom") {
    contentType = "application/atom+xml; type=feed"
    xml.feed(getRecentPublicActivities())
  }

  post("/sidebar-collapse") {
    if (params("collapse") == "true") {
      session.setAttribute("sidebar-collapse", "true")
    } else {
      session.setAttribute("sidebar-collapse", null)
    }
    Ok()
  }

  get("/user.css") {
    context.settings.userDefinedCss match {
      case Some(css) =>
        contentType = "text/css"
        css
      case None =>
        NotFound()
    }
  }

  /**
   * Set account information into HttpSession and redirect.
   */
  private def signin(account: Account, redirectUrl: String = "/") = {
    // A new session ID on sign-in, so an ID known before sign-in doesn't become a signed-in session
    request.changeSessionId()
    // changeSessionId keeps the attributes: a new CSRF token too, so a token known before sign-in isn't valid after it
    // (Context.csrfToken creates it and sets its cookie in this response)
    gitbucket.core.scalatra.CsrfTokenSupport.resetToken(request)
    context.csrfToken
    session.setAttribute(Keys.Session.LoginAccount, account)
    if (isDevFeatureEnabled(DevFeatures.KeepSession)) {
      saveLoginAccountToLocalFile(account)
    }
    updateLastLoginDate(account.userName)

    if (LDAPUtil.isDummyMailAddress(account)) {
      redirect("/" + account.userName + "/_edit")
    }

    if (redirectUrl.stripSuffix("/") == request.getContextPath) {
      redirect("/")
    } else {
      redirect(redirectUrl)
    }
  }

  /**
   * JSON API for collaborator completion.
   */
  get("/_user/proposals")(usersOnly {
    contentType = formats("json")
    val user = params("user").toBoolean
    val group = params("group").toBoolean
    org.json4s.jackson.Serialization.write(
      Map(
        "options" ->
          getAllUsers(includeRemoved = false)
            .withFilter { t =>
              (user, group) match {
                case (true, true)   => true
                case (true, false)  => !t.isGroupAccount
                case (false, true)  => t.isGroupAccount
                case (false, false) => false
              }
            }
            .map { t =>
              if (t.isGroupAccount) {
                Map(
                  "label" -> s"${avatar(t.userName, 16)} <b>@${StringUtil.escapeHtml(
                      StringUtil.cutTail(t.userName, 25, "...")
                    )}</b>",
                  "value" -> t.userName
                )
              } else {
                Map(
                  "label" -> s"${avatar(t.userName, 16)} <b>@${StringUtil.escapeHtml(
                      StringUtil.cutTail(t.userName, 25, "...")
                    )}</b> (${StringUtil
                      .escapeHtml(StringUtil.cutTail(t.fullName, 25, "..."))})",
                  "value" -> t.userName
                )
              }
            }
      )
    )
  })

  /**
   * JSON API for checking user or group existence.
   *
   * Returns a single string which is any of "group", "user" or "".
   * Additionally, check whether the user is writable to the repository
   * if "owner" and "repository" are given,
   */
  post("/_user/existence")(usersOnly {
    getAccountByUserNameIgnoreCase(params("userName")).map { account =>
      if (!account.isGroupAccount && params.get("repository").isDefined && params.get("owner").isDefined) {
        getRepository(params("owner"), params("repository"))
          .collect {
            case repository if isWritable(repository.repository, Some(account)) => "user"
          }
          .getOrElse("")
      } else {
        if (account.isGroupAccount) "group" else "user"
      }
    } getOrElse ""
  })

  // TODO Move to RepositoryViewerController?
  get("/:owner/:repository/search")(referrersOnly { repository =>
    val query = params.getOrElse("q", "").trim
    val target = params.getOrElse("type", "code")
    val page =
      try {
        val i = params.getOrElse("page", "1").toInt
        if (i <= 0) 1 else i
      } catch {
        case _: NumberFormatException => 1
      }

    target.toLowerCase match {
      case "issues" | "pulls" if !isIssueReadable(repository) => Unauthorized()

      case "issues" =>
        gitbucket.core.search.html.issues(
          if (query.nonEmpty) searchIssues(repository.owner, repository.name, query, pullRequest = false) else Nil,
          pullRequest = false,
          query,
          page,
          repository
        )

      case "pulls" =>
        gitbucket.core.search.html.issues(
          if (query.nonEmpty) searchIssues(repository.owner, repository.name, query, pullRequest = true) else Nil,
          pullRequest = true,
          query,
          page,
          repository
        )

      case "wiki" =>
        gitbucket.core.search.html.wiki(
          if (query.nonEmpty) searchWikiPages(repository.owner, repository.name, query) else Nil,
          query,
          page,
          repository
        )

      case _ =>
        gitbucket.core.search.html.code(
          if (query.nonEmpty) searchFiles(repository.owner, repository.name, query) else Nil,
          query,
          page,
          repository
        )
    }
  })

  get("/search") {
    val query = params.getOrElse("query", "").trim.toLowerCase
    val visibleRepositories =
      getVisibleRepositories(
        context.loginAccount,
        None,
        withoutPhysicalInfo = true,
        limit = context.settings.basicBehavior.limitVisibleRepositories
      )

    val repositories = {
      if (context.settings.basicBehavior.limitVisibleRepositories) {
        getVisibleRepositories(
          context.loginAccount,
          None,
          withoutPhysicalInfo = true,
          limit = false
        )
      } else {
        visibleRepositories
      }
    }.filter { repository =>
      repository.name.toLowerCase.indexOf(query) >= 0 || repository.owner.toLowerCase.indexOf(query) >= 0
    }

    gitbucket.core.search.html.repositories(query, repositories, visibleRepositories)
  }
}
