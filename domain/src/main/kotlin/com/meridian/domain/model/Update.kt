package com.meridian.domain.model

/** A file attached to a published release. */
data class ReleaseAsset(val name: String, val downloadUrl: String, val sizeBytes: Long)

/** A published app release. [apk] is its installable package, when it has one. */
data class AppRelease(
    val tag: String,
    val version: SemanticVersion,
    val name: String,
    val notes: String,
    val apk: ReleaseAsset?,
)

/** The answer to "is there a newer build?". */
sealed interface UpdateCheck {
    data object UpToDate : UpdateCheck

    data class Available(val release: AppRelease) : UpdateCheck

    data class Failed(val error: AppError) : UpdateCheck
}
