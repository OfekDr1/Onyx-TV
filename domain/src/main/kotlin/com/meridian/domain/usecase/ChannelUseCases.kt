package com.meridian.domain.usecase

import com.meridian.domain.logic.ChannelZapper
import com.meridian.domain.model.Channel
import com.meridian.domain.model.ChannelCategory
import com.meridian.domain.model.ChannelGroup
import com.meridian.domain.model.PlaybackRequest
import com.meridian.domain.model.StartScreen
import com.meridian.domain.repository.ChannelRepository
import com.meridian.domain.repository.SettingsRepository
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow

class ObserveCategoriesUseCase @Inject constructor(private val channels: ChannelRepository) {
    operator fun invoke(sourceId: Long): Flow<List<ChannelCategory>> = channels.observeCategories(sourceId)
}

class ObserveChannelsUseCase @Inject constructor(private val channels: ChannelRepository) {
    operator fun invoke(sourceId: Long, group: ChannelGroup): Flow<List<Channel>> =
        channels.observeChannels(sourceId, group)
}

class GetChannelsUseCase @Inject constructor(private val channels: ChannelRepository) {
    suspend operator fun invoke(sourceId: Long, group: ChannelGroup): List<Channel> =
        channels.getChannels(sourceId, group)
}

class GetChannelUseCase @Inject constructor(private val channels: ChannelRepository) {
    suspend operator fun invoke(channelId: String): Channel? = channels.getChannel(channelId)
}

class ToggleFavoriteUseCase @Inject constructor(private val channels: ChannelRepository) {
    /** Returns the new favorite state. */
    suspend operator fun invoke(channel: Channel): Boolean {
        val favorite = !channel.isFavorite
        channels.setFavorite(channel.id, favorite)
        return favorite
    }
}

/** Resolves a typed channel number, preferring the list currently being zapped through. */
class FindChannelByNumberUseCase @Inject constructor(private val channels: ChannelRepository) {
    suspend operator fun invoke(sourceId: Long, number: Int, activeList: List<Channel>): Channel? =
        ChannelZapper.findByNumber(activeList, number) ?: channels.findByNumber(sourceId, number)
}

/** Remembers where the viewer left Live TV so it reopens in the same place. */
class LiveSelectionUseCase @Inject constructor(private val settings: SettingsRepository) {
    suspend fun lastChannelId(sourceId: Long): String? = settings.lastChannelId(sourceId)

    /** Also records the channel as the last watched one, which the "Last Watched Channel" startup option opens. */
    suspend fun rememberChannel(sourceId: Long, channelId: String) {
        settings.setLastChannelId(sourceId, channelId)
        settings.setLastWatchedChannelId(channelId)
    }

    suspend fun group(sourceId: Long): ChannelGroup = settings.liveGroup(sourceId)

    suspend fun rememberGroup(sourceId: Long, group: ChannelGroup) = settings.setLiveGroup(sourceId, group)
}

/**
 * The live channel a cold launch should open straight into, when Settings asks for the last watched
 * channel. Null when another start screen is chosen, nothing was watched, or the channel no longer exists.
 */
class LastChannelStartUseCase @Inject constructor(
    private val settings: SettingsRepository,
    private val channels: ChannelRepository,
    private val liveSelection: LiveSelectionUseCase,
) {
    suspend operator fun invoke(): PlaybackRequest.Live? {
        if (settings.current().startScreen != StartScreen.LAST_CHANNEL) return null
        val channel = settings.lastWatchedChannelId()?.let { channels.getChannel(it) } ?: return null
        return PlaybackRequest.Live(channel.id, liveSelection.group(channel.sourceId))
    }
}
