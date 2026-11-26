package com.meridian.data.common

import com.meridian.domain.model.AppError
import com.meridian.domain.model.Outcome
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.SerializationException
import retrofit2.HttpException

/** Carries a specific [AppError] out of data-layer code that has to throw. */
class AppException(val error: AppError, cause: Throwable? = null) : Exception(error.toString(), cause)

fun httpError(code: Int): AppError = when (code) {
    401, 403 -> AppError.Unauthorized
    404 -> AppError.NotFound
    else -> AppError.Server(code)
}

fun Throwable.toAppError(): AppError = when (this) {
    is AppException -> error
    is HttpException -> httpError(code())
    // Covers SocketTimeoutException and OkHttp's call timeout.
    is InterruptedIOException -> AppError.Timeout
    is UnknownHostException, is ConnectException, is NoRouteToHostException, is SSLException -> AppError.Network
    // SerializationException is an IllegalArgumentException, so it must be tested first.
    is SerializationException -> AppError.InvalidResponse
    is IllegalArgumentException -> AppError.InvalidInput
    is IOException -> AppError.Network
    else -> AppError.Unknown(message)
}

/** Runs [block], turning any failure into an [Outcome.Err] instead of letting it propagate. */
inline fun <T> outcomeOf(block: () -> T): Outcome<T> = try {
    Outcome.Ok(block())
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    Outcome.Err(e.toAppError())
}

/** Escapes a user-typed term for use inside a `LIKE … ESCAPE '\'` pattern. */
fun likeContains(term: String): String {
    val escaped = term.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
    return "%$escaped%"
}
