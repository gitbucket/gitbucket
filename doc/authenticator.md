Authentication in Controller
========
GitBucket provides many [authenticators](https://github.com/gitbucket/gitbucket/blob/master/src/main/scala/gitbucket/core/util/Authenticator.scala) to access controlling in the controller.

For example, in the case of `RepositoryViewerController`,
it references three authenticators: `ReadableUsersAuthenticator`, `ReferrerAuthenticator` and `WritableUsersAuthenticator`.

```scala
class RepositoryViewerController
    extends RepositoryViewerControllerBase
    with RepositoryService
    with AccountService
    ...
    with ReadableUsersAuthenticator
    with ReferrerAuthenticator
    with WritableUsersAuthenticator
    ...

trait RepositoryViewerControllerBase extends ControllerBase {
  self: RepositoryService & AccountService & ... & ReadableUsersAuthenticator & ReferrerAuthenticator &
    WritableUsersAuthenticator & ... =>

  ...
```

Authenticators provide a method to add guard to actions in the controller:

- `ReadableUsersAuthenticator` provides `readableUsersOnly` method
- `ReferrerAuthenticator` provides `referrersOnly` method
- `WritableUsersAuthenticator` provides `writableUsersOnly` method

These methods are available in each action as below:

```scala
// Allows users who can read the repository.
get("/:owner/:repository/tree/*")(referrersOnly { repository =>
  ...
})

// Allows only signed-in users who can write to the repository.
get("/:owner/:repository/new/*")(writableUsersOnly { repository =>
  ...
})
```

For an action with a form, use the `...WithForm` variant of the method (since 4.48.0):

```scala
post("/:owner/:repository/commit/:id/comment/new", commentForm)(readableUsersOnlyWithForm { (form, repository) =>
  ...
})
```

Currently, GitBucket provides below authenticators:

|Trait                     | Method            | Description                                                                                                   |
|--------------------------|-------------------|---------------------------------------------------------------------------------------------------------------|
|OneselfAuthenticator      |oneselfOnly        |Allows only oneself and administrators.                                                                        |
|OwnerAuthenticator        |ownerOnly          |Allows only the repository owner, group managers, collaborators with the admin role and administrators.        |
|UsersAuthenticator        |usersOnly          |Allows only signed-in users.                                                                                   |
|AdminAuthenticator        |adminOnly          |Allows only administrators.                                                                                    |
|WritableUsersAuthenticator|writableUsersOnly  |Allows only signed-in users who can write to the repository (owner, group members, collaborators with the admin or developer role, administrators).|
|ReferrerAuthenticator     |referrersOnly      |Allows users who can read the repository, including anonymous users for public repositories \[1\].               |
|ReadableUsersAuthenticator|readableUsersOnly  |Same check as `referrersOnly`: users who can read the repository, including anonymous users for public repositories \[1\].|
|GroupManagerAuthenticator |managersOnly       |Allows only the group managers and administrators.                                                             |

\[1\]: Anonymous users only if anonymous access is allowed in the system settings.

Each method has a `...WithForm` variant for actions with a form, e.g. `ownerOnlyWithForm`.

`referrersOnly` and `readableUsersOnly` don't require signing in. An action that needs a signed-in user, e.g. to write
a comment, has to check `context.loginAccount` itself, or use `writableUsersOnly` / `usersOnly`.

Of course, if you make a new plugin, you can implement your own authenticator according to requirement in your plugin.

Checklist for a new action
--------

- Guard it with the authenticator that fits what it does, and check further permissions (e.g. `isIssueEditable`) where an authenticator isn't enough.
- GET requests must not change anything; use POST for changes (see [CSRF Protection](csrf.md)).
- Forms and Ajax requests send the CSRF token (see [CSRF Protection](csrf.md)).
- Requests to URLs that users enter (like webhooks and clone from URL) go through `gitbucket.core.util.OutboundRequests`, so the outbound request settings apply.
- File names taken from a request go through `gitbucket.core.util.FileUtil.checkFilename` before they are used in a path.
