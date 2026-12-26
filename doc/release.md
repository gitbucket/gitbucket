Release Operation
========

Update version number
--------

Note to update version number in files below:

### build.sbt

```scala
val Organization = "io.github.gitbucket"
val Name = "gitbucket"
val GitBucketVersion = "4.48.0" // <---- update version!!
```

### src/main/scala/gitbucket/core/GitBucketCoreModule.scala

```scala
object GitBucketCoreModule
    extends Module(
      "gitbucket-core",
      ...
      new Version("4.47.1"),
      // add new version definition (or keep the one that a migration has added already)
      new Version("4.48.0", new LiquibaseMigration("update/gitbucket-core_4.48.0.xml"))
    )
```

### CHANGELOG.md and README.md

Add the release to `CHANGELOG.md` and to "What's New" in `README.md`.

Generate release files
--------

### Deploy assembly jar file

For plugin development, we have to publish the GitBucket jar file to the Maven central repository before releasing GitBucket itself.
 
First, stage artifacts on your machine:

```bash
./sbt publishSigned
```

Next, upload artifacts to Sonatype's Central Portal with the following command:

```bash
./sbt sonaUpload
```

Then log in to https://central.sonatype.com/ and publish the deployment.

You need to wait up to a day for the default bundled plugins to be updated:

- https://github.com/gitbucket/gitbucket-notifications-plugin
- https://github.com/gitbucket/gitbucket-gist-plugin
- https://github.com/gitbucket/gitbucket-pages-plugin
- https://github.com/gitbucket/gitbucket-emoji-plugin

Then update their versions in `src/main/resources/bundle-plugins.txt`; `./sbt executable` downloads the listed releases into the war file.

### Make release war file

Run `./sbt executable`. The release war file and fingerprint are generated into `target/executable/gitbucket.war`.

```bash
./sbt executable
```
Create new release from the corresponding tag on GitHub, then upload the generated war file and fingerprints to the release.

### Update docker image

When you release a new version of GitBucket, you also need to update the docker image managed in the following repository:

- https://github.com/gitbucket/gitbucket-docker

Update `Dockerfile` in the same was as [this PR](https://github.com/gitbucket/gitbucket-docker/pull/87) and create the same tag as the GitBucket release.
