package gitbucket.core.api
import gitbucket.core.model.{Account, ReleaseAsset, ReleaseTag}
import gitbucket.core.util.{FileUtil, RepositoryName}

import java.util.Date

case class ApiReleaseAsset(name: String, size: Long, content_type: String, created_at: Date, updated_at: Date)(
  tag: String,
  fileName: String,
  repositoryName: RepositoryName
) {
  val label = name
  val file_id = fileName
  val browser_download_url = ApiPath(
    s"/${repositoryName.fullName}/releases/${tag}/assets/${fileName}"
  )
}

object ApiReleaseAsset {
  def apply(asset: ReleaseAsset, repositoryName: RepositoryName): ApiReleaseAsset =
    ApiReleaseAsset(
      asset.label,
      asset.size,
      FileUtil.getMimeType(asset.label),
      asset.registeredDate,
      asset.updatedDate
    )(asset.tag, asset.fileName, repositoryName)
}

case class ApiRelease(
  name: String,
  tag_name: String,
  body: Option[String],
  author: ApiUser,
  assets: Seq[ApiReleaseAsset],
  created_at: Date,
  updated_at: Date
)

object ApiRelease {
  def apply(
    release: ReleaseTag,
    assets: Seq[ReleaseAsset],
    author: Account,
    repositoryName: RepositoryName
  ): ApiRelease =
    ApiRelease(
      release.name,
      release.tag,
      release.content,
      ApiUser(author),
      assets.map { asset =>
        ApiReleaseAsset(asset, repositoryName)
      },
      release.registeredDate,
      release.updatedDate
    )
}
