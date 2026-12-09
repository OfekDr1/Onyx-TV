package com.meridian.domain.usecase

import com.meridian.domain.logic.PinCode
import com.meridian.domain.model.ChannelGroup
import com.meridian.domain.model.PlaybackRequest
import com.meridian.domain.repository.ChannelRepository
import com.meridian.domain.repository.SettingsRepository
import com.meridian.domain.repository.SourceRepository
import javax.inject.Inject

/** Turns Simple Viewing Mode on, locked with [pin]. Returns false, changing nothing, when the PIN is not four digits. */
class EnableSimpleModeUseCase @Inject constructor(private val settings: SettingsRepository) {
    suspend operator fun invoke(pin: String): Boolean {
        val record = PinCode.create(pin) ?: return false
        settings.setSimpleModePin(record)
        settings.update { it.copy(simpleMode = true) }
        return true
    }
}

/**
 * Leaves Simple Viewing Mode when [pin] is the PIN it was locked with. With no PIN on record there is nothing to check
 * against, so leaving is allowed rather than stranding the viewer in the restricted screens.
 */
class ExitSimpleModeUseCase @Inject constructor(private val settings: SettingsRepository) {
    suspend operator fun invoke(pin: String): Boolean {
        val record = settings.simpleModePin()
        if (record != null && !PinCode.matches(pin, record)) return false
        settings.update { it.copy(simpleMode = false) }
        return true
    }
}

/**
 * The live channel Simple Viewing Mode opens on at launch: the one watched last, otherwise the first channel of the
 * active source. Null when the mode is off or there is nothing to play.
 */
class SimpleModeStartUseCase @Inject constructor(
    private val settings: SettingsRepository,
    private val sources: SourceRepository,
    private val channels: ChannelRepository,
    private val liveSelection: LiveSelectionUseCase,
) {
    suspend operator fun invoke(): PlaybackRequest.Live? {
        if (!settings.current().simpleMode) return null
        val watched = settings.lastWatchedChannelId()?.let { channels.getChannel(it) }
        if (watched != null) return PlaybackRequest.Live(watched.id, liveSelection.group(watched.sourceId))
        val source = sources.getActiveSource() ?: return null
        val first = channels.getChannels(source.id, ChannelGroup.All).firstOrNull() ?: return null
        return PlaybackRequest.Live(first.id, ChannelGroup.All)
    }
}
