Activity Timeline
========
GitBucket records several types of user activity to ```GITBUCKET_HOME/activity.log``` (until 4.33, to the ```ACTIVITY``` table). Each line is one activity as JSON with the fields of `gitbucket.core.model.Activity`: `userName`, `repositoryName`, `activityUserName`, `activityType`, `message`, `additionalInfo`, `activityDate` and `activityId`. The activity classes are in `gitbucket.core.model.activity`.

Activity types are shown below. In the stored message, user, repository, issue and other names are marked up for links, e.g. `[user:$user]` or `[repo:$owner/$repo]`.

type                |message                                                  | additional information
--------------------|---------------------------------------------------------|------------------------
create_repository   |$user created $owner/$repo                               |-
delete_repository   |$user deleted $owner/$repo                               |-
rename_repository   |$user renamed $owner/$oldRepo at $owner/$repo            |-
transfer_repository |$user transferred $oldOwner/$repo to $owner/$repo        |-
fork                |$user forked $owner/$repo to $forkedOwner/$repo          |-
open_issue          |$user opened issue $owner/$repo#$issueId                 |$title
close_issue         |$user closed issue $owner/$repo#$issueId                 |$title
close_issue         |$user closed pull request $owner/$repo#$issueId          |$title
reopen_issue        |$user reopened issue $owner/$repo#$issueId               |$title
reopen_issue        |$user reopened pull request $owner/$repo#$issueId        |$title
comment_issue       |$user commented on issue $owner/$repo#$issueId           |$comment (first 200 characters)
comment_issue       |$user commented on pull request $owner/$repo#$issueId    |$comment (first 200 characters)
comment_commit      |$user commented on commit $owner/$repo@$commitId         |$comment (first 200 characters)
open_pullreq        |$user opened pull request $owner/$repo#$issueId          |$title
merge_pullreq       |$user merged pull request $owner/$repo#$issueId          |$message
create_wiki         |$user created the $owner/$repo wiki                      |$page
edit_wiki           |$user edited the $owner/$repo wiki                       |$page:$commitId
delete_wiki         |$user deleted the page $page in the $owner/$repo wiki    |-
push                |$user pushed to $owner/$repo#$branch at $owner/$repo     |$commitId:$shortMessage per line (up to 5 commits)
create_tag          |$user created tag $tag at $owner/$repo                   |-
delete_tag          |$user deleted tag $tag at $owner/$repo                   |-
create_branch       |$user created branch $branch at $owner/$repo             |-
delete_branch       |$user deleted branch $branch at $owner/$repo             |-
release             |$user released $owner/$repo/$tag:$releaseName at $owner/$repo |-
