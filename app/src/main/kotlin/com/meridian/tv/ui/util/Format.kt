package com.meridian.tv.ui.util

import android.content.Context
import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.meridian.domain.model.AppError
import com.meridian.domain.model.RecordingError
import com.meridian.tv.R
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale
import kotlinx.coroutines.delay

/** Locale-independent pieces of time formatting. */
object TimeText {
    private val clockFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

    fun clock(timeMs: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        clockFormat.format(Instant.ofEpochMilli(timeMs).atZone(zone))

    fun range(startMs: Long, endMs: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        "${clock(startMs, zone)} – ${clock(endMs, zone)}"

    /** A playback position such as `1:02:07` or `4:31`. */
    fun position(positionMs: Long): String {
        val totalSeconds = (positionMs.coerceAtLeast(0) / 1000)
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) {
            String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.ROOT, "%d:%02d", minutes, seconds)
        }
    }

    fun minutesOf(durationMs: Long): Int = ((durationMs + 30_000L) / 60_000L).toInt()

    fun date(timeMs: Long, locale: Locale, zone: ZoneId = ZoneId.systemDefault()): String =
        DateTimeFormatter.ofPattern("EEEE, d MMM", locale).format(Instant.ofEpochMilli(timeMs).atZone(zone))

    /** A compact day label such as `Sat 21`, for days too far off to call yesterday or tomorrow. */
    fun shortDay(timeMs: Long, locale: Locale, zone: ZoneId = ZoneId.systemDefault()): String =
        DateTimeFormatter.ofPattern("EEE d", locale).format(Instant.ofEpochMilli(timeMs).atZone(zone))

    /** A guide time offset such as `+2:30`, `-1:00` or `0:00`. */
    fun offset(minutes: Int): String {
        val sign = if (minutes > 0) "+" else if (minutes < 0) "-" else ""
        val absolute = kotlin.math.abs(minutes)
        return String.format(Locale.ROOT, "%s%d:%02d", sign, absolute / 60, absolute % 60)
    }

    fun dateTime(timeMs: Long, locale: Locale, zone: ZoneId = ZoneId.systemDefault()): String =
        DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
            .format(Instant.ofEpochMilli(timeMs).atZone(zone)) + "  " + clock(timeMs, zone)
}

/** Up to two letters standing in for a channel that has no logo. */
fun initialsOf(name: String): String {
    val words = name.trim().split(' ', '-', '_', '.').filter { it.isNotEmpty() }
    return when {
        words.isEmpty() -> "?"
        words.size == 1 -> words[0].take(2)
        else -> words.take(2).joinToString("") { it.take(1) }
    }.uppercase()
}

fun Context.currentLocale(): Locale = resources.configuration.locales[0] ?: Locale.getDefault()

fun Context.durationText(durationMs: Long): String {
    val minutes = TimeText.minutesOf(durationMs)
    return if (minutes >= 60) {
        getString(R.string.duration_hours_minutes, minutes / 60, minutes % 60)
    } else {
        getString(R.string.duration_minutes, minutes)
    }
}

fun Context.sizeText(bytes: Long): String = Formatter.formatShortFileSize(this, bytes)

fun Context.errorText(error: AppError): String = when (error) {
    AppError.Network -> getString(R.string.error_network)
    AppError.Timeout -> getString(R.string.error_timeout)
    AppError.Unauthorized -> getString(R.string.error_unauthorized)
    is AppError.Server -> getString(R.string.error_server, error.code)
    AppError.InvalidResponse -> getString(R.string.error_invalid_response)
    AppError.InvalidInput -> getString(R.string.error_invalid_input)
    AppError.NotConfigured -> getString(R.string.error_not_configured)
    AppError.NotFound -> getString(R.string.error_not_found)
    AppError.Storage -> getString(R.string.error_storage)
    is AppError.Unknown -> getString(R.string.error_unknown)
}

fun Context.recordingErrorText(error: RecordingError): String = when (error) {
    RecordingError.MISSED -> getString(R.string.recording_error_missed)
    RecordingError.NO_DATA -> getString(R.string.recording_error_no_data)
    RecordingError.STREAM_FAILED -> getString(R.string.recording_error_stream)
    RecordingError.STORAGE_FULL -> getString(R.string.recording_error_storage_full)
    RecordingError.STORAGE_UNAVAILABLE -> getString(R.string.recording_error_storage_unavailable)
    RecordingError.UNSUPPORTED_STREAM -> getString(R.string.recording_error_unsupported)
    RecordingError.INTERRUPTED -> getString(R.string.recording_error_interrupted)
}

/** The current time, refreshed every [periodMs] for as long as the caller is composed. */
@Composable
fun rememberNow(periodMs: Long = 30_000L): State<Long> {
    val now = remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(periodMs) {
        while (true) {
            now.longValue = System.currentTimeMillis()
            delay(periodMs - (System.currentTimeMillis() % periodMs).coerceAtMost(periodMs - 250L))
        }
    }
    return now
}

@Composable
fun currentLocale(): Locale = LocalContext.current.currentLocale()
