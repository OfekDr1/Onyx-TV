package com.meridian.domain.repository

import com.meridian.domain.model.AppSettings
import com.meridian.domain.model.ChannelGroup
import com.meridian.domain.model.SyncStatus
import com.meridian.domain.logic.PinRecord
import com.meridian.domain.model.SyncTarget
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

interface SettingsRepository {
    val settings: Flow<AppSettings>

    suspend fun current(): AppSettings

    suspend fun update(transform: (AppSettings) -> AppSettings)

    suspend fun lastChannelId(sourceId: Long): String?

    suspend fun setLastChannelId(sourceId: Long, channelId: String)

    /** The channel most recently started or switched to in the player, across every source. */
    suspend fun lastWatchedChannelId(): String?

    suspend fun setLastWatchedChannelId(channelId: String)

    suspend fun liveGroup(sourceId: Long): ChannelGroup

    suspend fun setLiveGroup(sourceId: Long, group: ChannelGroup)

    /** The PIN that locks Simple Viewing Mode, stored only as a salted hash. Null while none has been set. */
    suspend fun simpleModePin(): PinRecord?

    suspend fun setSimpleModePin(record: PinRecord?)
}

interface SyncRepository {
    val status: StateFlow<SyncStatus>

    /**
     * Synchronizes the requested targets and suspends until done. Unless [force] is set, a target
     * that was refreshed recently is skipped.
     */
    suspend fun sync(targets: Set<SyncTarget>, force: Boolean)

    /** Fire-and-forget variant of [sync] that outlives the caller's scope. */
    fun request(targets: Set<SyncTarget>, force: Boolean)

    /** Refreshes one source's channels and guide regardless of age, outliving the caller. */
    fun requestSource(sourceId: Long)

    /**
     * Launch refresh, outliving the caller: the channel list, the guide (followed by the series rules) and the
     * Jellyfin library all run now, whatever their age. Runs in the background and never holds up playback.
     */
    fun requestLaunchSync()

    /** Keeps the periodic refresh registered. */
    fun scheduleBackgroundSync()

    /** Drops the startup and periodic syncs. Manual syncs are unaffected. */
    fun cancelBackgroundSync()
}
