About Action in Issue Comment
========
After the issue creation at GitBucket, users can add comments or close it.
The details are saved at `ISSUE_COMMENT` table.

To determine if it was any operation, you see the `ACTION` column.
And in the case of some actions, `CONTENT` column value contains additional information.

|ACTION          |CONTENT                   |
|----------------|--------------------------|
|comment         |comment                   |
|close_comment   |comment                   |
|reopen_comment  |comment                   |
|close           |"Close"                   |
|reopen          |"Reopen"                  |
|commit          |comment commitId          |
|merge           |comment                   |
|delete_branch   |branchName                |
|refer           |issueId:title             |
|refer_global    |issueId:owner:repository:title|
|add_label       |labelName                 |
|delete_label    |labelName                 |
|change_priority |oldPriority:priority      |
|change_milestone|oldMilestone:milestone    |
|add_assignee    |userName                  |
|delete_assignee |userName                  |
|delete_assign   |"All assignees"           |
|assign          |oldAssigned:assigned \[2\] |
|change_title    |oldTitle(CRLF)title \[1\] |
|change_base_branch|oldBranch(CRLF)branch \[1\]|
|delete_comment  |(empty)                   |

\[1\]: (CRLF) is "\r\n"

\[2\]: Only in data of older versions; it's still displayed.


### comment

This value is saved when users have made a normal comment.

### close_comment, reopen_comment

These values are saved when users have reopened or closed the issue with comments.

### close, reopen

These values are saved when users have reopened or closed the issue.
At the same time, store the fixed value(i.e. "Close" or "Reopen") to the `CONTENT` column.
Therefore, this comment is not displayed, and not counted as a comment.

### commit

This value is saved when users have pushed including the `#issueId` to the commit message.
At the same time, store it to the `CONTENT` column with its commit id.
This comment is displayed. But it can not be edited by all users, and also not counted as a comment.

### merge

This value is saved when users have merged the pull request.
At the same time, store the message to the `CONTENT` column.
This comment is displayed. But it can not be edited by all users, and also not counted as a comment.

### delete_branch

This value is saved when users have deleted the branch. Users can delete branch after merging pull request which is requested from the same repository.
At the same time, store it to the `CONTENT` column with the deleted branch name.
Therefore, this comment is not displayed, and not counted as a comment.

### refer

This value is saved when other issue or issue comment contains reference to the issue like `#issueId`.
At the same time, store id and title of the referrer issue as `id:title`.

### refer_global

This value is saved when an issue or issue comment in another repository contains reference to the issue like `owner/repository#issueId`.
At the same time, store id, repository and title of the referrer issue as `id:owner:repository:title`.

### add_label

This value is saved when users have added the label.

### delete_label

This value is saved when users have deleted the label.

### change_priority

This value is saved when users have changed the priority.

### change_milestone

This value is saved when users have changed the milestone.

### add_assignee, delete_assignee

These values are saved when users have added or removed an assignee of the issue/PR.
At the same time, store the user name of the assignee to the `CONTENT` column.

### delete_assign

This value is saved when all assignees have been removed at once.

### assign

This value was saved by older versions when users assigned the issue/PR to a user or removed the assignee.

### change_title

This value is saved when users have changed the title.

### change_base_branch

This value is saved when users have changed the base branch of the pull request.

### delete_comment

This value is saved in place of a comment that users have deleted.
If the deleted comment was a `close_comment` or `reopen_comment`, it becomes `close` or `reopen` instead.
