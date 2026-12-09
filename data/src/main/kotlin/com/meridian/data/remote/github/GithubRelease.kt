package com.meridian.data.remote.github

import com.meridian.domain.model.AppRelease
import com.meridian.domain.model.ReleaseAsset
import com.meridian.domain.model.SemanticVersion
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** The parts of a GitHub release the updater reads. */
@Serializable
data class GithubReleaseDto(
    @SerialName("tag_name") val tagName: String? = null,
    @SerialName("name") val name: String? = null,
    @SerialName("body") val body: String? = null,
    @SerialName("assets") val assets: List<GithubAssetDto> = emptyList(),
)

@Serializable
data class GithubAssetDto(
    @SerialName("name") val name: String? = null,
    @SerialName("browser_download_url") val downloadUrl: String? = null,
    @SerialName("size") val size: Long = 0,
)

object GithubReleaseMapper {
    /** Null when the release has no readable version tag. The first `.apk` asset is the installable package. */
    fun toRelease(dto: GithubReleaseDto): AppRelease? {
        val tag = dto.tagName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val version: SemanticVersion = SemanticVersion.parse(tag) ?: return null
        val apk = dto.assets.firstOrNull { asset ->
            asset.name?.endsWith(".apk", ignoreCase = true) == true && !asset.downloadUrl.isNullOrBlank()
        }?.let { asset ->
            ReleaseAsset(name = asset.name.orEmpty(), downloadUrl = asset.downloadUrl.orEmpty(), sizeBytes = asset.size)
        }
        return AppRelease(
            tag = tag,
            version = version,
            name = dto.name?.takeIf { it.isNotBlank() } ?: tag,
            notes = dto.body.orEmpty().trim(),
            apk = apk,
        )
    }
}
