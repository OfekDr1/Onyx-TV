package com.meridian.domain.usecase

import com.meridian.domain.model.AppError
import com.meridian.domain.model.AppRelease
import com.meridian.domain.model.Outcome
import com.meridian.domain.model.SemanticVersion
import com.meridian.domain.model.UpdateCheck
import com.meridian.domain.repository.UpdateRepository
import javax.inject.Inject

/** Compares the newest published release with [currentVersion], the version this build was made from. */
class CheckForUpdateUseCase @Inject constructor(private val updates: UpdateRepository) {
    suspend operator fun invoke(currentVersion: String): UpdateCheck {
        val current = SemanticVersion.parse(currentVersion) ?: return UpdateCheck.Failed(AppError.Unknown(currentVersion))
        return when (val latest = updates.latestRelease()) {
            is Outcome.Err -> UpdateCheck.Failed(latest.error)
            is Outcome.Ok -> if (latest.value.version > current) UpdateCheck.Available(latest.value) else UpdateCheck.UpToDate
        }
    }
}

/** Downloads the installable package of a release. Returns the file's path. */
class DownloadUpdateUseCase @Inject constructor(private val updates: UpdateRepository) {
    suspend operator fun invoke(release: AppRelease, onProgress: (Float?) -> Unit): Outcome<String> {
        val asset = release.apk ?: return Outcome.Err(AppError.NotFound)
        return updates.download(asset, onProgress)
    }
}
