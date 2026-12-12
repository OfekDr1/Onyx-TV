package com.meridian.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.meridian.data.security.SecretCipher
import com.meridian.domain.logic.PinRecord
import com.meridian.domain.model.AppLanguage
import com.meridian.domain.model.AppSettings
import com.meridian.domain.model.BufferMode
import com.meridian.domain.model.ChannelGroup
import com.meridian.domain.model.JellyfinSession
import com.meridian.domain.model.KeyAction
import com.meridian.domain.model.KeyBindings
import com.meridian.domain.model.NasExportSettings
import com.meridian.domain.model.RemoteKey
import com.meridian.domain.model.SeerrSettings
import com.meridian.domain.model.StartScreen
import com.meridian.domain.model.SubtitleAppearance
import com.meridian.domain.model.SubtitleBackground
import com.meridian.domain.model.SubtitleColor
import com.meridian.domain.model.SubtitleEdge
import com.meridian.domain.model.SubtitleSize
import com.meridian.domain.model.VodPlayer
import com.meridian.domain.repository.SettingsRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.meridianStore: DataStore<Preferences> by preferencesDataStore(name = "meridian")

/** Small persistent key-value state: the active source, the Jellyfin session, and UI memory. */
@Singleton
class AppPreferences @Inject constructor(
    @ApplicationContext context: Context,
    private val cipher: SecretCipher,
) : SettingsRepository {
    private val store = context.meridianStore

    val activeSourceId: Flow<Long?> = store.data.map { it[ACTIVE_SOURCE] }.distinctUntilChanged()

    val jellyfinSession: Flow<JellyfinSession?> = store.data.map(::readSession).distinctUntilChanged()

    override val settings: Flow<AppSettings> = store.data.map(::readSettings).distinctUntilChanged()

    /** The Seerr server, or null while Discover is not configured. The key is stored encrypted. */
    val seerrSettings: Flow<SeerrSettings?> = store.data.map(::readSeerr).distinctUntilChanged()

    suspend fun saveSeerr(settings: SeerrSettings) {
        store.edit { prefs ->
            prefs[SEERR_URL] = settings.serverUrl
            prefs[SEERR_KEY] = cipher.encrypt(settings.apiKey)
        }
    }

    /** The Seerr user requests are made as, or null for Seerr's default. */
    val seerrUserId: Flow<Int?> = store.data.map { it[SEERR_USER_ID] }.distinctUntilChanged()

    suspend fun saveSeerrUserId(userId: Int?) {
        store.edit { prefs ->
            if (userId == null) prefs.remove(SEERR_USER_ID) else prefs[SEERR_USER_ID] = userId
        }
    }

    suspend fun clearSeerr() {
        store.edit { prefs ->
            prefs.remove(SEERR_URL)
            prefs.remove(SEERR_KEY)
            prefs.remove(SEERR_USER_ID)
        }
    }

    private fun readSeerr(prefs: Preferences): SeerrSettings? {
        val url = prefs[SEERR_URL] ?: return null
        val key = prefs[SEERR_KEY]?.let(cipher::decrypt)?.takeIf { it.isNotEmpty() } ?: return null
        return SeerrSettings(url, key)
    }

    /** The NAS share recordings are exported to. The password is stored encrypted. */
    val nasExport: Flow<NasExportSettings> = store.data.map(::readNasExport).distinctUntilChanged()

    suspend fun saveNasExport(settings: NasExportSettings) {
        store.edit { prefs ->
            prefs[NAS_ENABLED] = settings.enabled
            prefs[NAS_HOST] = settings.host.trim()
            prefs[NAS_SHARE] = settings.share.trim()
            prefs[NAS_BASE_FOLDER] = settings.baseFolder.trim()
            prefs[NAS_USERNAME] = settings.username.trim()
            if (settings.password.isEmpty()) prefs.remove(NAS_PASSWORD) else prefs[NAS_PASSWORD] = cipher.encrypt(settings.password)
            prefs[NAS_DELETE_LOCAL] = settings.deleteLocalAfterUpload
        }
    }

    private fun readNasExport(prefs: Preferences): NasExportSettings = NasExportSettings(
        enabled = prefs[NAS_ENABLED] ?: false,
        host = prefs[NAS_HOST].orEmpty(),
        share = prefs[NAS_SHARE].orEmpty(),
        baseFolder = prefs[NAS_BASE_FOLDER].orEmpty(),
        username = prefs[NAS_USERNAME].orEmpty(),
        password = prefs[NAS_PASSWORD]?.let(cipher::decrypt).orEmpty(),
        deleteLocalAfterUpload = prefs[NAS_DELETE_LOCAL] ?: false,
    )

    override suspend fun simpleModePin(): PinRecord? {
        val prefs = store.data.first()
        return PinRecord(prefs[SIMPLE_PIN_SALT] ?: return null, prefs[SIMPLE_PIN_HASH] ?: return null)
    }

    override suspend fun setSimpleModePin(record: PinRecord?) {
        store.edit { prefs ->
            if (record == null) {
                prefs.remove(SIMPLE_PIN_SALT)
                prefs.remove(SIMPLE_PIN_HASH)
            } else {
                prefs[SIMPLE_PIN_SALT] = record.salt
                prefs[SIMPLE_PIN_HASH] = record.hash
            }
        }
    }

    override suspend fun current(): AppSettings = settings.first()

    override suspend fun update(transform: (AppSettings) -> AppSettings) {
        store.edit { prefs -> writeSettings(prefs, transform(readSettings(prefs))) }
    }

    private fun readSettings(prefs: Preferences): AppSettings {
        val keys = RemoteKey.entries.mapNotNull { key ->
            enumOrNull<KeyAction>(prefs[stringPreferencesKey(KEY_PREFIX + key.name)])?.let { key to it }
        }.toMap()
        return AppSettings(
            language = enumOrNull<AppLanguage>(prefs[LANGUAGE]) ?: AppLanguage.SYSTEM,
            autoSyncOnLaunch = prefs[AUTO_SYNC] ?: true,
            startScreen = enumOrNull<StartScreen>(prefs[START_SCREEN]) ?: StartScreen.LIVE_TV,
            epgOffsetMinutes = AppSettings.normalizeEpgOffset(prefs[EPG_OFFSET] ?: 0),
            autoPlayNextEpisode = prefs[AUTO_PLAY_NEXT] ?: true,
            bufferMode = enumOrNull<BufferMode>(prefs[BUFFER_MODE]) ?: BufferMode.FAST_ZAPPING,
            vodPlayer = enumOrNull<VodPlayer>(prefs[VOD_PLAYER]) ?: VodPlayer.BUILT_IN,
            showLiveClock = prefs[SHOW_CLOCK] ?: false,
            nightMode = prefs[NIGHT_MODE] ?: false,
            recordingLocation = prefs[RECORDING_LOCATION]?.takeIf { it.isNotBlank() },
            simpleMode = prefs[SIMPLE_MODE] ?: false,
            keys = KeyBindings(keys),
            subtitleAppearance = SubtitleAppearance(
                size = enumOrNull<SubtitleSize>(prefs[SUBTITLE_SIZE]) ?: SubtitleSize.NORMAL,
                background = enumOrNull<SubtitleBackground>(prefs[SUBTITLE_BACKGROUND]) ?: SubtitleBackground.NONE,
                edge = enumOrNull<SubtitleEdge>(prefs[SUBTITLE_EDGE]) ?: SubtitleEdge.OUTLINE,
                color = enumOrNull<SubtitleColor>(prefs[SUBTITLE_COLOR]) ?: SubtitleColor.WHITE,
            ),
        )
    }

    private fun writeSettings(prefs: MutablePreferences, value: AppSettings) {
        prefs[LANGUAGE] = value.language.name
        prefs[AUTO_SYNC] = value.autoSyncOnLaunch
        prefs[START_SCREEN] = value.startScreen.name
        prefs[EPG_OFFSET] = AppSettings.normalizeEpgOffset(value.epgOffsetMinutes)
        prefs[AUTO_PLAY_NEXT] = value.autoPlayNextEpisode
        prefs[BUFFER_MODE] = value.bufferMode.name
        prefs[VOD_PLAYER] = value.vodPlayer.name
        prefs[SHOW_CLOCK] = value.showLiveClock
        prefs[NIGHT_MODE] = value.nightMode
        val location = value.recordingLocation?.trim()
        if (location.isNullOrEmpty()) prefs.remove(RECORDING_LOCATION) else prefs[RECORDING_LOCATION] = location
        prefs[SIMPLE_MODE] = value.simpleMode
        prefs[SUBTITLE_SIZE] = value.subtitleAppearance.size.name
        prefs[SUBTITLE_BACKGROUND] = value.subtitleAppearance.background.name
        prefs[SUBTITLE_EDGE] = value.subtitleAppearance.edge.name
        prefs[SUBTITLE_COLOR] = value.subtitleAppearance.color.name
        val customized = value.keys.customized
        for (key in RemoteKey.entries) {
            val preference = stringPreferencesKey(KEY_PREFIX + key.name)
            val action = customized[key]
            if (action == null) prefs.remove(preference) else prefs[preference] = action.name
        }
    }

    private inline fun <reified T : Enum<T>> enumOrNull(name: String?): T? =
        name?.let { stored -> enumValues<T>().firstOrNull { it.name == stored } }

    suspend fun setActiveSourceId(id: Long?) {
        store.edit { prefs ->
            if (id == null) prefs.remove(ACTIVE_SOURCE) else prefs[ACTIVE_SOURCE] = id
        }
    }

    /** A random identifier for this installation, created on first use. */
    suspend fun deviceId(): String {
        store.data.first()[DEVICE_ID]?.let { return it }
        val generated = UUID.randomUUID().toString()
        return store.edit { prefs -> if (prefs[DEVICE_ID] == null) prefs[DEVICE_ID] = generated }[DEVICE_ID] ?: generated
    }

    suspend fun saveSession(session: JellyfinSession) {
        store.edit { prefs ->
            prefs[JF_SERVER_URL] = session.serverUrl
            prefs[JF_SERVER_NAME] = session.serverName
            prefs[JF_SERVER_VERSION] = session.serverVersion.orEmpty()
            prefs[JF_USER_ID] = session.userId
            prefs[JF_USER_NAME] = session.userName
            prefs[JF_TOKEN] = cipher.encrypt(session.accessToken)
            prefs.remove(LIBRARY_SYNCED_AT)
        }
    }

    suspend fun clearSession() {
        store.edit { prefs ->
            listOf(JF_SERVER_URL, JF_SERVER_NAME, JF_SERVER_VERSION, JF_USER_ID, JF_USER_NAME, JF_TOKEN)
                .forEach(prefs::remove)
            prefs.remove(LIBRARY_SYNCED_AT)
        }
    }

    suspend fun librarySyncedAt(): Long = store.data.first()[LIBRARY_SYNCED_AT] ?: 0L

    suspend fun setLibrarySyncedAt(atMs: Long) {
        store.edit { it[LIBRARY_SYNCED_AT] = atMs }
    }

    override suspend fun lastChannelId(sourceId: Long): String? =
        store.data.first()[stringPreferencesKey(LAST_CHANNEL_PREFIX + sourceId)]

    override suspend fun setLastChannelId(sourceId: Long, channelId: String) {
        store.edit { it[stringPreferencesKey(LAST_CHANNEL_PREFIX + sourceId)] = channelId }
    }

    override suspend fun lastWatchedChannelId(): String? = store.data.first()[LAST_WATCHED_CHANNEL]

    override suspend fun setLastWatchedChannelId(channelId: String) {
        store.edit { it[LAST_WATCHED_CHANNEL] = channelId }
    }

    override suspend fun liveGroup(sourceId: Long): ChannelGroup =
        ChannelGroup.decode(store.data.first()[stringPreferencesKey(LIVE_GROUP_PREFIX + sourceId)])

    override suspend fun setLiveGroup(sourceId: Long, group: ChannelGroup) {
        store.edit { it[stringPreferencesKey(LIVE_GROUP_PREFIX + sourceId)] = group.encode() }
    }

    suspend fun forgetSource(sourceId: Long) {
        store.edit { prefs ->
            prefs.remove(stringPreferencesKey(LAST_CHANNEL_PREFIX + sourceId))
            prefs.remove(stringPreferencesKey(LIVE_GROUP_PREFIX + sourceId))
        }
    }

    private fun readSession(prefs: Preferences): JellyfinSession? {
        val serverUrl = prefs[JF_SERVER_URL] ?: return null
        val userId = prefs[JF_USER_ID] ?: return null
        val token = prefs[JF_TOKEN]?.let(cipher::decrypt)?.takeIf { it.isNotEmpty() } ?: return null
        return JellyfinSession(
            serverUrl = serverUrl,
            serverName = prefs[JF_SERVER_NAME].orEmpty(),
            serverVersion = prefs[JF_SERVER_VERSION]?.takeIf { it.isNotEmpty() },
            userId = userId,
            userName = prefs[JF_USER_NAME].orEmpty(),
            accessToken = token,
        )
    }

    private companion object {
        val ACTIVE_SOURCE = longPreferencesKey("active_source_id")
        val DEVICE_ID = stringPreferencesKey("device_id")
        val JF_SERVER_URL = stringPreferencesKey("jellyfin_server_url")
        val JF_SERVER_NAME = stringPreferencesKey("jellyfin_server_name")
        val JF_SERVER_VERSION = stringPreferencesKey("jellyfin_server_version")
        val JF_USER_ID = stringPreferencesKey("jellyfin_user_id")
        val JF_USER_NAME = stringPreferencesKey("jellyfin_user_name")
        val JF_TOKEN = stringPreferencesKey("jellyfin_token")
        val SEERR_URL = stringPreferencesKey("seerr_server_url")
        val SEERR_KEY = stringPreferencesKey("seerr_api_key")
        val SEERR_USER_ID = intPreferencesKey("seerr_user_id")
        val LAST_WATCHED_CHANNEL = stringPreferencesKey("last_watched_channel_id")
        val LIBRARY_SYNCED_AT = longPreferencesKey("library_synced_at")
        val LANGUAGE = stringPreferencesKey("language")
        val AUTO_SYNC = booleanPreferencesKey("auto_sync_on_launch")
        val START_SCREEN = stringPreferencesKey("start_screen")
        val EPG_OFFSET = intPreferencesKey("epg_offset_minutes")
        val AUTO_PLAY_NEXT = booleanPreferencesKey("auto_play_next_episode")
        val BUFFER_MODE = stringPreferencesKey("buffer_mode")
        val VOD_PLAYER = stringPreferencesKey("vod_player")
        val SHOW_CLOCK = booleanPreferencesKey("show_live_clock")
        val NIGHT_MODE = booleanPreferencesKey("night_mode")
        val RECORDING_LOCATION = stringPreferencesKey("recording_location")
        val SIMPLE_MODE = booleanPreferencesKey("simple_viewing_mode")
        val SIMPLE_PIN_SALT = stringPreferencesKey("simple_viewing_pin_salt")
        val SIMPLE_PIN_HASH = stringPreferencesKey("simple_viewing_pin_hash")
        val NAS_ENABLED = booleanPreferencesKey("nas_export_enabled")
        val NAS_HOST = stringPreferencesKey("nas_export_host")
        val NAS_SHARE = stringPreferencesKey("nas_export_share")
        val NAS_BASE_FOLDER = stringPreferencesKey("nas_export_base_folder")
        val NAS_USERNAME = stringPreferencesKey("nas_export_username")
        val NAS_PASSWORD = stringPreferencesKey("nas_export_password")
        val NAS_DELETE_LOCAL = booleanPreferencesKey("nas_export_delete_local")
        val SUBTITLE_SIZE = stringPreferencesKey("subtitle_size")
        val SUBTITLE_BACKGROUND = stringPreferencesKey("subtitle_background")
        val SUBTITLE_EDGE = stringPreferencesKey("subtitle_edge")
        val SUBTITLE_COLOR = stringPreferencesKey("subtitle_color")
        const val KEY_PREFIX = "key_"
        const val LAST_CHANNEL_PREFIX = "last_channel_"
        const val LIVE_GROUP_PREFIX = "live_group_"
    }
}
