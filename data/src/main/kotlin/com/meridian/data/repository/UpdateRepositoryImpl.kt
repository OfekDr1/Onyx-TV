package com.meridian.data.repository

import android.content.Context
import com.meridian.data.common.AppException
import com.meridian.data.common.httpError
import com.meridian.data.common.outcomeOf
import com.meridian.data.remote.github.GithubReleaseDto
import com.meridian.data.remote.github.GithubReleaseMapper
import com.meridian.domain.model.AppError
import com.meridian.domain.model.AppRelease
import com.meridian.domain.model.Outcome
import com.meridian.domain.model.ReleaseAsset
import com.meridian.domain.repository.UpdateRepository
import com.meridian.domain.util.AppDispatchers
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

/** The newest release of the app on GitHub, and the download of its package into the app's cache folder. */
@Singleton
class UpdateRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val client: OkHttpClient,
    private val json: Json,
    private val dispatchers: AppDispatchers,
) : UpdateRepository {
    override suspend fun latestRelease(): Outcome<AppRelease> = withContext(dispatchers.io) {
        outcomeOf {
            val request = Request.Builder()
                .url(LATEST_RELEASE_URL)
                .header("Accept", "application/vnd.github+json")
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw AppException(httpError(response.code))
                val dto = json.decodeFromString(GithubReleaseDto.serializer(), response.body.string())
                GithubReleaseMapper.toRelease(dto) ?: throw AppException(AppError.InvalidResponse)
            }
        }
    }

    override suspend fun download(asset: ReleaseAsset, onProgress: (Float?) -> Unit): Outcome<String> =
        withContext(dispatchers.io) {
            outcomeOf {
                val folder = File(context.cacheDir, UPDATE_FOLDER).apply { mkdirs() }
                folder.listFiles()?.forEach { it.delete() }
                val target = File(folder, safeFileName(asset.name))
                val request = Request.Builder().url(asset.downloadUrl).build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw AppException(httpError(response.code))
                    val body = response.body
                    val total = body.contentLength().takeIf { it > 0 } ?: asset.sizeBytes.takeIf { it > 0 }
                    var written = 0L
                    onProgress(if (total != null) 0f else null)
                    target.outputStream().use { output ->
                        body.byteStream().use { input ->
                            val buffer = ByteArray(BUFFER_BYTES)
                            while (true) {
                                currentCoroutineContext().ensureActive()
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                written += read
                                onProgress(total?.let { (written.toFloat() / it).coerceIn(0f, 1f) })
                            }
                        }
                    }
                }
                target.absolutePath
            }
        }

    private fun safeFileName(name: String): String {
        val cleaned = name.replace(Regex("""[^A-Za-z0-9._-]"""), "_").trimStart('.')
        return cleaned.ifEmpty { "update.apk" }
    }

    private companion object {
        const val LATEST_RELEASE_URL = "https://api.github.com/repos/OfekDr1/Onyx-TV/releases/latest"

        /** The folder the FileProvider exposes (`cache-path` `updates/`). */
        const val UPDATE_FOLDER = "updates"
        const val BUFFER_BYTES = 64 * 1024
    }
}
