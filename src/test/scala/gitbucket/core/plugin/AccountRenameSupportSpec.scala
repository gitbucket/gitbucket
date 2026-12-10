package gitbucket.core.plugin

import gitbucket.core.model.Profile.*
import gitbucket.core.service.AccountRenamePolicy
import gitbucket.core.service.SystemSettingsService.SystemSettings
import gitbucket.core.service.ServiceSpecBase
import io.github.gitbucket.solidbase.model.Version
import javax.servlet.ServletContext
import org.scalatest.funsuite.AnyFunSuite
import profile.api.*

class AccountRenameSupportSpec extends AnyFunSuite with ServiceSpecBase {
  import AccountRenameSupportSpec.*

  private def registryWith(plugins: Plugin*): PluginRegistry = {
    val registry = new PluginRegistry()
    plugins.foreach { plugin =>
      registry.initializePlugin(plugin, null, createSystemSettings())
      registry.addPlugin(
        PluginInfo(plugin.pluginId, plugin.pluginName, "1.0.0", None, plugin.description, plugin, null, null)
      )
    }
    registry
  }

  test("a plugin supports renaming accounts if it registers account hooks, and all of them are AccountHookV2") {
    val registry = registryWith(
      TestPlugin("no-hooks"),
      TestPlugin("legacy", Seq(new AccountHook {})),
      TestPlugin("v2", Seq(V2Hook)),
      TestPlugin("v2-from-method", hooksFromMethod = Seq(V2Hook)),
      TestPlugin("v2-and-legacy", Seq(V2Hook, new AccountHook {}))
    )

    assert(
      registry.getPluginsWithoutAccountRenameSupport.map(_.pluginId) == List("no-hooks", "legacy", "v2-and-legacy")
    )
    // All hooks are registered, whether or not their plugin supports renaming accounts
    assert(registry.getAccountHooks.size == 5)
  }

  test("supportsAccountRename") {
    assert(!PluginRegistry.supportsAccountRename(Nil))
    assert(!PluginRegistry.supportsAccountRename(Seq(new AccountHook {})))
    assert(!PluginRegistry.supportsAccountRename(Seq(V2Hook, new AccountHook {})))
    assert(PluginRegistry.supportsAccountRename(Seq(V2Hook)))
    assert(PluginRegistry.supportsAccountRename(Seq(V2Hook, V2Hook)))
  }

  test("AccountRenamePolicy without plugins that don't support renaming accounts") {
    val settings = createSystemSettings()
    assert(AccountRenamePolicy.pluginsToWarnAbout(settings, Nil).isEmpty)
    assert(AccountRenamePolicy.selfServiceBlockedReason(settings, Nil).isEmpty)
  }

  test("AccountRenamePolicy with plugins that don't support renaming accounts") {
    val unsupported = registryWith(TestPlugin("legacy", Seq(new AccountHook {}))).getPluginsWithoutAccountRenameSupport
    val settings = createSystemSettings()

    assert(AccountRenamePolicy.pluginsToWarnAbout(settings, unsupported) == unsupported)
    assert(AccountRenamePolicy.describe(unsupported) == "Plugin legacy (legacy 1.0.0)")
    assert(AccountRenamePolicy.selfServiceBlockedReason(settings, unsupported).exists(_.contains("plugins")))

    // The administrator allowed renaming anyway
    val allowed = allowRename(settings)
    assert(AccountRenamePolicy.pluginsToWarnAbout(allowed, unsupported).isEmpty)
    assert(AccountRenamePolicy.selfServiceBlockedReason(allowed, unsupported).isEmpty)
  }

  test("AccountRenamePolicy with LDAP authentication") {
    val unsupported = registryWith(TestPlugin("legacy", Seq(new AccountHook {}))).getPluginsWithoutAccountRenameSupport
    val ldap = createSystemSettings().copy(ldapAuthentication = true)

    assert(AccountRenamePolicy.selfServiceBlockedReason(ldap, Nil).exists(_.contains("LDAP")))
    // Allowing renaming with plugins that don't support it doesn't allow it with LDAP
    assert(AccountRenamePolicy.selfServiceBlockedReason(allowRename(ldap), unsupported).exists(_.contains("LDAP")))
  }

  private def allowRename(settings: SystemSettings): SystemSettings =
    settings.copy(basicBehavior = settings.basicBehavior.copy(allowAccountRenameWithoutPluginSupport = true))
}

object AccountRenameSupportSpec {

  object V2Hook extends AccountHookV2 {
    override def renamed(accountId: Long, oldUserName: String, newUserName: String)(implicit session: Session): Unit =
      ()
  }

  case class TestPlugin(
    id: String,
    hooks: Seq[AccountHook] = Nil,
    hooksFromMethod: Seq[AccountHook] = Nil
  ) extends Plugin {
    override val pluginId: String = id
    override val pluginName: String = s"Plugin $id"
    override val description: String = s"Plugin $id"
    override val versions: Seq[Version] = Seq(new Version("1.0.0"))
    override val accountHooks: Seq[AccountHook] = hooks
    override def accountHooks(
      registry: PluginRegistry,
      context: ServletContext,
      settings: SystemSettings
    ): Seq[AccountHook] = hooksFromMethod
  }
}
