package com.meridian.domain.model

enum class SyncTarget { CHANNELS, EPG, LIBRARY }

sealed interface SyncState {
    data object Idle : SyncState

    /** [progress] is 0..1 when the total is known, null while indeterminate. */
    data class Running(val progress: Float? = null) : SyncState

    data class Done(val atMs: Long, val count: Int) : SyncState

    data class Failed(val atMs: Long, val error: AppError) : SyncState
}

data class SyncStatus(
    val channels: SyncState = SyncState.Idle,
    val epg: SyncState = SyncState.Idle,
    val library: SyncState = SyncState.Idle,
) {
    val isRunning: Boolean
        get() = channels is SyncState.Running || epg is SyncState.Running || library is SyncState.Running

    operator fun get(target: SyncTarget): SyncState = when (target) {
        SyncTarget.CHANNELS -> channels
        SyncTarget.EPG -> epg
        SyncTarget.LIBRARY -> library
    }

    fun with(target: SyncTarget, state: SyncState): SyncStatus = when (target) {
        SyncTarget.CHANNELS -> copy(channels = state)
        SyncTarget.EPG -> copy(epg = state)
        SyncTarget.LIBRARY -> copy(library = state)
    }
}
