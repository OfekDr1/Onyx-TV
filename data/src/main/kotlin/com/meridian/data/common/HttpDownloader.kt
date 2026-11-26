package com.meridian.data.common

import com.meridian.domain.model.AppError
import java.io.FilterInputStream
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** Plain streaming GETs for payloads that are read incrementally: playlists, guides, streams. */
@Singleton
class HttpDownloader @Inject constructor(private val client: OkHttpClient) {

    /**
     * Opens [url] and hands the successful response to [block] on the calling coroutine, which
     * must be on an IO dispatcher. The response is closed afterwards. Cancelling the coroutine
     * aborts the connection even while a read is blocked.
     */
    suspend fun <T> open(
        url: String,
        headers: Map<String, String> = emptyMap(),
        client: OkHttpClient = this.client,
        block: suspend (Response) -> T,
    ): T {
        val request = try {
            Request.Builder().url(url).apply { headers.forEach { (name, value) -> header(name, value) } }.build()
        } catch (e: IllegalArgumentException) {
            throw AppException(AppError.InvalidInput, e)
        }
        val call = client.newCall(request)
        return cancelling(call) {
            call.execute().use { response ->
                if (!response.isSuccessful) throw AppException(httpError(response.code))
                block(response)
            }
        }
    }

    private suspend fun <T> cancelling(call: Call, block: suspend () -> T): T = coroutineScope {
        // A blocked socket read does not notice coroutine cancellation by itself. This child is
        // cancelled together with the scope and closes the connection, which unblocks the read.
        val watcher = launch {
            try {
                awaitCancellation()
            } finally {
                call.cancel()
            }
        }
        try {
            block()
        } finally {
            watcher.cancel()
        }
    }
}

/** Reports how many bytes have been consumed, for download progress. */
class CountingInputStream(input: InputStream, private val onBytes: (total: Long) -> Unit) : FilterInputStream(input) {
    private var total = 0L

    override fun read(): Int {
        val value = super.read()
        if (value >= 0) onBytes(++total)
        return value
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        val count = super.read(buffer, offset, length)
        if (count > 0) {
            total += count
            onBytes(total)
        }
        return count
    }
}
