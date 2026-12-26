Directory Structure
========
GitBucket persists all data into __HOME/.gitbucket__ in default (In 1.9 or before, HOME/gitbucket is default).

This directory has following structure:

```
* /HOME/.gitbucket
  * gitbucket.conf
  * database.conf
  * activity.log
  * data.mv.db, data.trace.db (H2 data files if the default embed H2 is used)
  * /repositories 
    * /USER_NAME
      * /REPO_NAME.git (substance of repository. GitServlet sees this directory)
      * /REPO_NAME.wiki.git (wiki repository)
      * /REPO_NAME
        * /comments (files attached to issues and comments)
        * /releases (files attached to releases)
        * /lfs (LFS managed files)
        * /diff (diff fragments of commit comments)
  * /data
    * /USER_NAME
      * /files
        * avatar.xxx (image file of user avatar)
  * /plugins
    * plugin.jar
    * /.installed (copied available plugins from the parent directory automatically)
  * /sessions
    * HTTP session data created (if '--save_sessions' option is used in the standalone mode)
  * /tmp
    * /_upload
      * /SESSION_ID (removed at session timeout)
        * current time millis + random 10 alphanumeric chars (temporary file for file uploading)
    * /USER_NAME
      * /REPO_NAME
         * /download (temporary directories are created under this directory)
```

There are some ways to specify the data directory instead of the default location. The first one that is set wins:

1. Context parameter __gitbucket.home__ in web.xml like below:
```xml
<context-param>
  <param-name>gitbucket.home</param-name>
  <param-value>PATH_TO_DATADIR</param-value>
</context-param>
```
2. System property __gitbucket.home__ (e.g. ```-Dgitbucket.home=PATH_TO_DATADIR```), or the command line option of the embedded Jetty (e.g. ```java -jar gitbucket.war --gitbucket.home=PATH_TO_DATADIR```)
3. Environment variable __GITBUCKET_HOME__

Without any of them, GitBucket uses __HOME/gitbucket__ if it contains a `version` file, otherwise __HOME/.gitbucket__.
Anything started without the data directory set on the same machine and user (another GitBucket version, a test run)
uses the same default directory, so set it explicitly for an instance whose data matters.
