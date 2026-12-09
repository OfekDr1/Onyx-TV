package com.meridian.domain.repository

import com.meridian.domain.model.AppRelease
import com.meridian.domain.model.Outcome
import com.meridian.domain.model.ReleaseAsset

interface UpdateRepository {
    /** The newest published release of the app. */
    suspend fun latestRelease(): Outcome<AppRelease>

    /** Downloads [asset] into the app's update folder, reporting progress as a fraction (null while unknown). Returns its path. */
    suspend fun download(asset: ReleaseAsset, onProgress: (Float?) -> Unit): Outcome<String>
}
