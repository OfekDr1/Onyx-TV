package com.meridian.domain.model

/** Interface language. [tag] is the BCP 47 tag handed to the platform; empty follows the device. */
enum class AppLanguage(val tag: String) { SYSTEM(""), ENGLISH("en"), HEBREW("he") }

enum class StartScreen { LIVE_TV, LAST_CHANNEL, GUIDE, VOD }

enum class BufferMode { FAST_ZAPPING, LARGE_BUFFER }

/** Where Jellyfin movies and episodes play. Live TV always uses the built-in player. */
enum class VodPlayer { BUILT_IN, EXTERNAL }

/** A remote button whose behaviour during Live TV playback can be chosen by the viewer. */
enum class RemoteKey { DPAD_UP, DPAD_DOWN, DPAD_LEFT, DPAD_RIGHT, OK_SHORT, OK_LONG, CHANNEL_KEYS, BACK }

enum class KeyAction {
    NEXT_CHANNEL,
    PREVIOUS_CHANNEL,
    SHOW_HUD,
    CHANNEL_LIST,
    SEEK_BACK,
    SEEK_FORWARD,
    OPEN_GUIDE,
    PLAY_PAUSE,
    TRACKS,
    TOGGLE_FAVORITE,
    INSTANT_RECORD,
    DISABLED,

    /** Channel Up / Down keys: next / previous, the reverse, or a 30 second seek. */
    CHANNEL_KEYS_NORMAL,
    CHANNEL_KEYS_INVERTED,
    CHANNEL_KEYS_SEEK,

    /** Back button. */
    EXIT_PLAYER,
    CHANNEL_LIST_THEN_EXIT,
    LAST_CHANNEL,
}

/** What each [RemoteKey] does. Keys the viewer never changed are absent and use their default. */
data class KeyBindings(private val overrides: Map<RemoteKey, KeyAction> = emptyMap()) {
    operator fun get(key: RemoteKey): KeyAction =
        overrides[key]?.takeIf { it in optionsFor(key) } ?: defaultFor(key)

    fun with(key: RemoteKey, action: KeyAction): KeyBindings {
        if (action !in optionsFor(key)) return this
        return KeyBindings(if (action == defaultFor(key)) overrides - key else overrides + (key to action))
    }

    /** Only the bindings that differ from the defaults, which is all that needs storing. */
    val customized: Map<RemoteKey, KeyAction>
        get() = overrides.filter { (key, action) -> action in optionsFor(key) && action != defaultFor(key) }

    companion object {
        private val options: Map<RemoteKey, List<KeyAction>> = mapOf(
            RemoteKey.DPAD_UP to listOf(
                KeyAction.NEXT_CHANNEL,
                KeyAction.PREVIOUS_CHANNEL,
                KeyAction.SHOW_HUD,
                KeyAction.CHANNEL_LIST,
                KeyAction.DISABLED,
            ),
            RemoteKey.DPAD_DOWN to listOf(
                KeyAction.PREVIOUS_CHANNEL,
                KeyAction.NEXT_CHANNEL,
                KeyAction.SHOW_HUD,
                KeyAction.CHANNEL_LIST,
                KeyAction.DISABLED,
            ),
            RemoteKey.DPAD_LEFT to listOf(
                KeyAction.SEEK_BACK,
                KeyAction.SHOW_HUD,
                KeyAction.PREVIOUS_CHANNEL,
                KeyAction.OPEN_GUIDE,
                KeyAction.DISABLED,
            ),
            RemoteKey.DPAD_RIGHT to listOf(
                KeyAction.SEEK_FORWARD,
                KeyAction.SHOW_HUD,
                KeyAction.NEXT_CHANNEL,
                KeyAction.OPEN_GUIDE,
                KeyAction.DISABLED,
            ),
            RemoteKey.OK_SHORT to listOf(
                KeyAction.CHANNEL_LIST,
                KeyAction.PLAY_PAUSE,
                KeyAction.SHOW_HUD,
                KeyAction.TRACKS,
            ),
            RemoteKey.OK_LONG to listOf(
                KeyAction.TOGGLE_FAVORITE,
                KeyAction.INSTANT_RECORD,
                KeyAction.SHOW_HUD,
                KeyAction.TRACKS,
            ),
            RemoteKey.CHANNEL_KEYS to listOf(
                KeyAction.CHANNEL_KEYS_NORMAL,
                KeyAction.CHANNEL_KEYS_INVERTED,
                KeyAction.CHANNEL_KEYS_SEEK,
            ),
            RemoteKey.BACK to listOf(
                KeyAction.EXIT_PLAYER,
                KeyAction.CHANNEL_LIST_THEN_EXIT,
                KeyAction.LAST_CHANNEL,
            ),
        )

        /** The actions a key can be given, default first. */
        fun optionsFor(key: RemoteKey): List<KeyAction> = options.getValue(key)

        fun defaultFor(key: RemoteKey): KeyAction = optionsFor(key).first()
    }
}

/**
 * Jellyfin streaming quality. [AUTO] direct plays at full quality; every other choice makes the
 * server transcode to HLS under [maxBitrate] bits per second and [maxHeight] lines.
 */
enum class VideoQuality(val maxBitrate: Int?, val maxHeight: Int?) {
    AUTO(null, null),
    P1080_20M(20_000_000, 1080),
    P1080_8M(8_000_000, 1080),
    P720_4M(4_000_000, 720),
    P480_1_5M(1_500_000, 480),
}

/**
 * How subtitles look in the player. The defaults are white text with a black outline and no box behind it.
 */
data class SubtitleAppearance(
    val size: SubtitleSize = SubtitleSize.NORMAL,
    val background: SubtitleBackground = SubtitleBackground.NONE,
    val edge: SubtitleEdge = SubtitleEdge.OUTLINE,
    val color: SubtitleColor = SubtitleColor.WHITE,
)

/** Subtitle text size, as a multiple of the player's default size. */
enum class SubtitleSize(val scale: Float) { SMALL(0.85f), NORMAL(1.0f), LARGE(1.2f), EXTRA_LARGE(1.4f) }

enum class SubtitleBackground { NONE, SEMI_TRANSPARENT, SOLID }

enum class SubtitleEdge { OUTLINE, DROP_SHADOW, NONE }

enum class SubtitleColor { WHITE, YELLOW }

data class AppSettings(
    val language: AppLanguage = AppLanguage.SYSTEM,
    val autoSyncOnLaunch: Boolean = true,
    val startScreen: StartScreen = StartScreen.LIVE_TV,
    /** Added to every guide time before it is shown. Whole half hours within [EPG_OFFSET_RANGE]. */
    val epgOffsetMinutes: Int = 0,
    val autoPlayNextEpisode: Boolean = true,
    val bufferMode: BufferMode = BufferMode.FAST_ZAPPING,
    val vodPlayer: VodPlayer = VodPlayer.BUILT_IN,
    val showLiveClock: Boolean = false,
    /** Night Mode (Dialogue Boost): lifts quiet speech in the player with a loudness enhancer. */
    val nightMode: Boolean = false,
    /** A directory path or a document-tree URI. Null records to the app's own storage. */
    val recordingLocation: String? = null,
    /** Simple Viewing Mode: only Live TV and the guide are offered. Leaving it needs the PIN. */
    val simpleMode: Boolean = false,
    val keys: KeyBindings = KeyBindings(),
    val subtitleAppearance: SubtitleAppearance = SubtitleAppearance(),
) {
    val epgOffsetMs: Long get() = epgOffsetMinutes * 60_000L

    companion object {
        const val EPG_OFFSET_STEP_MINUTES = 30
        val EPG_OFFSET_RANGE = -12 * 60..12 * 60

        /** Snaps to the nearest half hour inside the allowed range. */
        fun normalizeEpgOffset(minutes: Int): Int {
            val clamped = minutes.coerceIn(EPG_OFFSET_RANGE)
            return Math.round(clamped / EPG_OFFSET_STEP_MINUTES.toFloat()) * EPG_OFFSET_STEP_MINUTES
        }
    }
}

/** A place recordings can be written to, as offered by the storage picker. */
data class StorageVolume(
    /** What to store as [AppSettings.recordingLocation]. Null is the built-in default. */
    val location: String?,
    /** The volume's mount point or name, for display. Null for the built-in default. */
    val name: String?,
    val freeBytes: Long,
    val totalBytes: Long,
    val writable: Boolean,
    val removable: Boolean,
)
