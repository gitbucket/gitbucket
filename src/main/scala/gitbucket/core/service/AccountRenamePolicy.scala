package gitbucket.core.service

import gitbucket.core.plugin.{PluginInfo, PluginRegistry}
import gitbucket.core.service.SystemSettingsService.SystemSettings
import org.slf4j.LoggerFactory

/**
 * Who may rename accounts, given LDAP and the installed plugins that don't support renaming accounts (see
 * [[gitbucket.core.plugin.AccountHookV2]]).
 *
 *   - Users can't rename their own account if LDAP authentication is enabled, or if a plugin doesn't support it and
 *     the system settings don't allow renaming anyway.
 *   - Administrators can always rename accounts. They are warned about the plugins that don't support it, unless the
 *     system settings allow renaming anyway.
 */
object AccountRenamePolicy {

  private val logger = LoggerFactory.getLogger(getClass)

  /**
   * The plugins to warn administrators about when they rename an account: those that don't support it, unless the
   * system settings allow renaming anyway.
   */
  def pluginsToWarnAbout(
    settings: SystemSettings,
    pluginsWithoutSupport: => List[PluginInfo] = PluginRegistry().getPluginsWithoutAccountRenameSupport
  ): List[PluginInfo] =
    if (settings.basicBehavior.allowAccountRenameWithoutPluginSupport) Nil else pluginsWithoutSupport

  /**
   * Why users can't rename their own account, or None if they can.
   */
  def selfServiceBlockedReason(
    settings: SystemSettings,
    pluginsWithoutSupport: => List[PluginInfo] = PluginRegistry().getPluginsWithoutAccountRenameSupport
  ): Option[String] =
    if (settings.ldapAuthentication) {
      Some("Account rename disabled because LDAP is enabled.")
    } else if (pluginsToWarnAbout(settings, pluginsWithoutSupport).nonEmpty) {
      Some(
        "Account rename disabled because some installed plugins don't support it. An administrator can rename your account."
      )
    } else {
      None
    }

  /**
   * Describes plugins for a warning, e.g. "Gist (gist 4.26.0), Notifications (notifications 1.11.0)".
   */
  def describe(plugins: List[PluginInfo]): String =
    plugins.map(plugin => s"${plugin.pluginName} (${plugin.pluginId} ${plugin.pluginVersion})").mkString(", ")

  /**
   * Logs a warning when an administrator renames an account in a case where they are warned.
   */
  def logAdminRename(
    settings: SystemSettings,
    oldUserName: String,
    newUserName: String,
    adminUserName: String,
    pluginsWithoutSupport: => List[PluginInfo] = PluginRegistry().getPluginsWithoutAccountRenameSupport
  ): Unit = {
    val plugins = pluginsToWarnAbout(settings, pluginsWithoutSupport)
    if (plugins.nonEmpty) {
      logger.warn(
        s"$adminUserName renamed the account $oldUserName to $newUserName, but these installed plugins don't support " +
          s"renaming accounts: ${describe(plugins)}"
      )
    }
  }
}
