package com.meridian.domain.model

/** Failure categories the UI can translate into a localized, actionable message. */
sealed interface AppError {
    data object Network : AppError
    data object Timeout : AppError
    data object Unauthorized : AppError
    data class Server(val code: Int) : AppError
    data object InvalidResponse : AppError
    data object InvalidInput : AppError
    data object NotConfigured : AppError
    data object NotFound : AppError
    data object Storage : AppError
    data class Unknown(val message: String?) : AppError
}

sealed interface Outcome<out T> {
    data class Ok<T>(val value: T) : Outcome<T>
    data class Err(val error: AppError) : Outcome<Nothing>
}

inline fun <T, R> Outcome<T>.map(transform: (T) -> R): Outcome<R> = when (this) {
    is Outcome.Ok -> Outcome.Ok(transform(value))
    is Outcome.Err -> this
}

inline fun <T> Outcome<T>.onOk(block: (T) -> Unit): Outcome<T> {
    if (this is Outcome.Ok) block(value)
    return this
}

inline fun <T> Outcome<T>.onErr(block: (AppError) -> Unit): Outcome<T> {
    if (this is Outcome.Err) block(error)
    return this
}

fun <T> Outcome<T>.getOrNull(): T? = (this as? Outcome.Ok)?.value

fun <T> Outcome<T>.errorOrNull(): AppError? = (this as? Outcome.Err)?.error
