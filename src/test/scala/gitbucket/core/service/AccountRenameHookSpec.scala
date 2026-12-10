package gitbucket.core.service

import gitbucket.core.model.Profile.profile.blockingApi.*
import gitbucket.core.plugin.{AccountHook, AccountHookV2, PluginRegistry}
import org.scalatest.funsuite.AnyFunSuite

import java.util.concurrent.ConcurrentLinkedQueue
import scala.jdk.CollectionConverters.*

class AccountRenameHookSpec extends AnyFunSuite with ServiceSpecBase {
  import AccountRenameHookSpec.*

  // The hooks stay registered in the PluginRegistry singleton, so they only act on the account names of this spec
  PluginRegistry().addAccountHook(RecordingHookV2)
  PluginRegistry().addAccountHook(LegacyHook)

  test("renameAccount calls AccountHookV2.renamed after the account has been renamed") {
    withTestDB { implicit session =>
      val account = generateNewAccount(s"${Prefix}alice")

      AccountService.renameAccount(s"${Prefix}alice", s"${Prefix}alice2")

      assert(
        RecordingHookV2.calls.asScala.toList == List((account.accountId, s"${Prefix}alice", s"${Prefix}alice2", true))
      )
      assert(user(s"${Prefix}alice2").accountId == account.accountId)
    }
  }

  test("renameAccount fails if an AccountHookV2 fails, so that the transaction is rolled back") {
    withTestDB { implicit session =>
      generateNewAccount(s"${Prefix}fail")

      val e = intercept[IllegalStateException] {
        AccountService.renameAccount(s"${Prefix}fail", s"${Prefix}fail2")
      }
      assert(e.getMessage == "plugin failed")
    }
  }
}

object AccountRenameHookSpec {
  private val Prefix = "account-rename-hook-spec-"

  object RecordingHookV2 extends AccountHookV2 {
    // (account id, old user name, new user name, whether the account already had the new name)
    val calls = new ConcurrentLinkedQueue[(Long, String, String, Boolean)]

    override def renamed(accountId: Long, oldUserName: String, newUserName: String)(implicit session: Session): Unit =
      if (oldUserName == s"${Prefix}fail") {
        throw new IllegalStateException("plugin failed")
      } else if (oldUserName.startsWith(Prefix)) {
        calls.add((accountId, oldUserName, newUserName, AccountService.getAccountByUserName(newUserName).isDefined))
      }
  }

  // An AccountHook of a plugin that doesn't support renaming: it must not break renaming accounts
  object LegacyHook extends AccountHook
}
