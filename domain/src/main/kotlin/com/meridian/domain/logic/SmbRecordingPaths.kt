package com.meridian.domain.logic

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Where a finished recording is stored on an SMB share, in a layout a media server can read:
 *
 * - An episode with a season and an episode number: `{base}/{Show}/Season 02/{Show} - S02E05.ts`
 * - An episode with a season and a name: `{base}/{Show}/Season 02/{Show} - S02 - {Name}.ts`
 * - Anything else, such as a movie or a standalone program: `{base}/{Show}/{Show} (2026-12-09_20-00).ts`
 *
 * Names are sanitized: `\ / : * ? " < > |` and control characters become spaces, and leading or trailing dots and
 * spaces are dropped. The base folder may nest with `/` or `\`.
 */
object SmbRecordingPaths {
    private val illegal = Regex("""[\\/:*?"<>|\p{Cntrl}]""")
    private val whitespace = Regex("""\s+""")
    private const val MAX_NAME_LENGTH = 120
    private const val FALLBACK_SHOW = "Recording"
    private val stampFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm", Locale.ROOT)

    /** One path element with illegal characters removed. Empty when nothing is left. */
    fun sanitize(name: String): String =
        name.replace(illegal, " ")
            .replace(whitespace, " ")
            .trim(::isTrimmed)
            .take(MAX_NAME_LENGTH)
            .trim(::isTrimmed)

    /** The folders a base folder setting names, from its non-empty parts. */
    fun baseFolders(baseFolder: String): List<String> =
        baseFolder.split('/', '\\').map(::sanitize).filter { it.isNotEmpty() }

    /** The path of a recording on the share, relative to its root, with `/` between its elements. */
    fun remotePath(baseFolder: String, title: ParsedRecordingTitle, startMs: Long, zone: ZoneId): String {
        val show = sanitize(title.baseShowTitle).ifEmpty { FALLBACK_SHOW }
        val showFolders = baseFolders(baseFolder) + show
        val season = title.seasonNumber
        val episode = title.episodeNumber
        val subtitle = sanitize(title.episodeSubtitle)
        val (folders, file) = when {
            season > 0 && episode > 0 -> (showFolders + seasonFolder(season)) to
                "$show - S${twoDigits(season)}E${twoDigits(episode)}.ts"
            season > 0 && subtitle.isNotEmpty() -> (showFolders + seasonFolder(season)) to
                "$show - S${twoDigits(season)} - $subtitle.ts"
            else -> showFolders to "$show (${stampFormat.format(Instant.ofEpochMilli(startMs).atZone(zone))}).ts"
        }
        return (folders + file).joinToString("/")
    }

    private fun seasonFolder(season: Int): String = "Season ${twoDigits(season)}"

    private fun twoDigits(number: Int): String = String.format(Locale.ROOT, "%02d", number)

    private fun isTrimmed(char: Char): Boolean = char == ' ' || char == '.'
}
