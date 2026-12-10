package gitbucket.core.plugin

import gitbucket.core.model.Profile._
import profile.api._

trait AccountHook {

  def deleted(userName: String)(implicit session: Session): Unit = ()

}

/**
 * An [[AccountHook]] that also handles renaming an account.
 *
 * Unlike the other hook methods, `renamed` has no default implementation, so that a plugin implementing this trait
 * decides what renaming an account means for its data. GitBucket only allows users to rename their own account if
 * every installed plugin registers at least one account hook, and all of the account hooks it registers implement this
 * trait. A plugin that keeps no data by user name still registers one, with an empty `renamed`. Otherwise, renaming is
 * left to administrators, who are warned about the plugins without support (unless they turned that off in the system
 * settings).
 *
 * When `renamed` is called, the `ACCOUNT` row already has the new user name, in the same database transaction, and the
 * account's repository and upload directories have not been moved yet. If `renamed` throws, the rename is rolled back
 * and the directories are not moved.
 *
 * What a plugin has to do:
 *
 *   - Tables with a foreign key to `ACCOUNT.USER_NAME`: the foreign key needs `ON UPDATE CASCADE`, added by a
 *     migration of the plugin. The database then updates these rows itself. Without it, renaming an account that has
 *     such rows fails. `renamed` can't update them instead: it is called after the `ACCOUNT` row has changed.
 *   - Everything else that refers to the old user name, in `renamed`: columns without such a foreign key, files and
 *     directories named after the user (e.g. under the GitBucket home directory), caches and so on.
 *
 * `accountId` is the account's `ACCOUNT.ACCOUNT_ID`, which doesn't change when the account is renamed. A plugin that
 * keeps its own record of accounts can use it to find the account regardless of its user name.
 *
 * `renamed` is called for user and group (organization) accounts; use `accountId` to tell them apart if needed.
 */
trait AccountHookV2 extends AccountHook {

  /**
   * Called when the account with the id `accountId` has been renamed from `oldUserName` to `newUserName`. See
   * [[AccountHookV2]].
   */
  def renamed(accountId: Long, oldUserName: String, newUserName: String)(implicit session: Session): Unit

}
