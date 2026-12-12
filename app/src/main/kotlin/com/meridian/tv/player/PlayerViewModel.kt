@file:OptIn(UnstableApi::class)

package com.meridian.tv.player

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import com.meridian.data.di.ApplicationScope
import com.meridian.domain.logic.ChannelNumberEntry
import com.meridian.domain.logic.ChannelZapper
import com.meridian.domain.logic.IntroSkipPolicy
import com.meridian.domain.logic.SkipIntroOffer
import com.meridian.domain.logic.ZapDirection
import com.meridian.domain.logic.segmentKey
import com.meridian.domain.model.AppError
import com.meridian.domain.model.AppSettings
import com.meridian.domain.model.BufferMode
import com.meridian.domain.model.Channel
import com.meridian.domain.model.ChannelGroup
import com.meridian.domain.model.EpgProgram
import com.meridian.domain.model.IntroSegment
import com.meridian.domain.model.MediaItem
import com.meridian.domain.model.MediaType
import com.meridian.domain.model.NowNext
import com.meridian.domain.model.Outcome
import com.meridian.domain.model.PlayMethod
import com.meridian.domain.model.PlaybackProgress
import com.meridian.domain.model.PlaybackRequest
import com.meridian.domain.model.Recording
import com.meridian.domain.model.StreamSpec
import com.meridian.domain.model.SubtitleAppearance
import com.meridian.domain.model.SubtitleSource
import com.meridian.domain.model.TranscodeReason
import com.meridian.domain.model.VideoQuality
import com.meridian.domain.model.VodPlayback
import com.meridian.domain.model.VodPlayer
import com.meridian.domain.repository.SettingsRepository
import com.meridian.domain.usecase.FindChannelByNumberUseCase
import com.meridian.domain.usecase.GetChannelUseCase
import com.meridian.domain.usecase.GetChannelsUseCase
import com.meridian.domain.usecase.GetIntroSegmentUseCase
import com.meridian.domain.usecase.GetRecapSegmentUseCase
import com.meridian.domain.usecase.GetNextEpisodeUseCase
import com.meridian.domain.usecase.SetItemWatchedUseCase
import com.meridian.domain.model.WATCHED_FRACTION
import com.meridian.domain.usecase.GetNowAndNextUseCase
import com.meridian.domain.usecase.GetNowPlayingUseCase
import com.meridian.domain.usecase.GetRecordingUseCase
import com.meridian.domain.usecase.GetVodPlaybackUseCase
import com.meridian.domain.usecase.LiveSelectionUseCase
import com.meridian.domain.usecase.ObserveChannelRecordingUseCase
import com.meridian.domain.usecase.ReportPlaybackUseCase
import com.meridian.domain.usecase.ResolveCatchupStreamUseCase
import com.meridian.domain.usecase.ResolveExternalVodUseCase
import com.meridian.domain.usecase.ResolveLiveStreamUseCase
import com.meridian.domain.usecase.StartInstantRecordingUseCase
import com.meridian.domain.usecase.StopRecordingUseCase
import com.meridian.domain.usecase.ToggleFavoriteUseCase
import com.meridian.domain.util.WallClock
import com.meridian.tv.ui.PlaybackRoute
import com.meridian.tv.ui.Routes
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import androidx.media3.common.MediaItem as ExoMediaItem

enum class PlayerKind { LIVE, CATCHUP, VOD, RECORDING }

enum class PlayerProblem { NOT_FOUND, STREAM_UNAVAILABLE, PLAYBACK_FAILED }

data class PlayerFailure(val problem: PlayerProblem, val error: AppError? = null)

sealed interface PlayerNotice {
    data class ChannelNotFound(val number: Int) : PlayerNotice
    data object RecordingStarted : PlayerNotice
    data object RecordingStopped : PlayerNotice
    data object FavoriteAdded : PlayerNotice
    data object FavoriteRemoved : PlayerNotice
    data object SwitchedToTranscoding : PlayerNotice
    data object TimeshiftUnavailable : PlayerNotice
}

/** One selectable audio or subtitle track. [key] identifies its track group in the player. */
data class TrackOption(
    val key: String,
    val name: String?,
    val language: String?,
    val detail: String?,
    val ordinal: Int,
    val selected: Boolean,
)

data class PlayerUiState(
    val kind: PlayerKind,
    val title: String = "",
    val channel: Channel? = null,
    val nowNext: NowNext? = null,
    val media: MediaItem? = null,
    /** Start and end of the programme being replayed from the archive. */
    val catchupStartMs: Long = 0,
    val catchupEndMs: Long = 0,
    val loading: Boolean = true,
    val buffering: Boolean = false,
    val playing: Boolean = true,
    val seekable: Boolean = false,
    val failure: PlayerFailure? = null,
    val recording: Recording? = null,
    val audioTracks: List<TrackOption> = emptyList(),
    val textTracks: List<TrackOption> = emptyList(),
    /** How much the subtitles are moved from their timing in the file. Zero at the start of every item. */
    val subtitleOffsetMs: Long = 0,
    val skipOffer: SkipIntroOffer = SkipIntroOffer.None,
    val transcoding: Boolean = false,
    val hasNextEpisode: Boolean = false,
    val notice: PlayerNotice? = null,
    /** Changes every time a channel is tuned, which is what brings up the channel banner. */
    val tuneCount: Int = 0,
    val finished: Boolean = false,
    /** A live channel that is paused or playing behind the live edge. */
    val timeshifted: Boolean = false,
    val quality: VideoQuality = VideoQuality.AUTO,
    /** Set when a movie or episode should open in another video app. Taken by the screen, which then exits. */
    val externalLaunch: ExternalLaunch? = null,
)

data class ExternalLaunch(val url: String, val title: String)

data class PlaybackClock(val positionMs: Long = 0, val durationMs: Long = 0, val bufferedMs: Long = 0)

/** Where a live channel is being watched relative to the broadcast: [behindMs] behind [nowMs]. */
data class LiveClock(val behindMs: Long = 0, val nowMs: Long = 0)

@HiltViewModel
class PlayerViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    savedStateHandle: SavedStateHandle,
    private val httpClient: OkHttpClient,
    @ApplicationScope private val applicationScope: CoroutineScope,
    private val clock: WallClock,
    private val getChannel: GetChannelUseCase,
    private val getChannels: GetChannelsUseCase,
    private val resolveLiveStream: ResolveLiveStreamUseCase,
    private val resolveCatchupStream: ResolveCatchupStreamUseCase,
    private val getNowAndNext: GetNowAndNextUseCase,
    private val getNowPlaying: GetNowPlayingUseCase,
    private val findChannelByNumber: FindChannelByNumberUseCase,
    private val liveSelection: LiveSelectionUseCase,
    private val toggleFavoriteUseCase: ToggleFavoriteUseCase,
    private val observeChannelRecording: ObserveChannelRecordingUseCase,
    private val startInstantRecording: StartInstantRecordingUseCase,
    private val stopRecording: StopRecordingUseCase,
    private val getRecording: GetRecordingUseCase,
    private val getVodPlayback: GetVodPlaybackUseCase,
    private val getIntroSegment: GetIntroSegmentUseCase,
    private val getRecapSegment: GetRecapSegmentUseCase,
    private val getNextEpisode: GetNextEpisodeUseCase,
    private val resolveExternalVod: ResolveExternalVodUseCase,
    private val reportPlayback: ReportPlaybackUseCase,
    private val setItemWatched: SetItemWatchedUseCase,
    private val settingsRepository: SettingsRepository,
) : ViewModel(), Player.Listener {
    // Read before the player is built, because its buffer sizes cannot change afterwards. This
    // does not wait on storage: the application has already loaded the settings at startup.
    private val initialSettings: AppSettings = runBlocking { settingsRepository.current() }

    val settings: StateFlow<AppSettings> =
        settingsRepository.settings.stateIn(viewModelScope, SharingStarted.Eagerly, initialSettings)

    private val request: PlaybackRequest? = PlaybackRoute.decode(savedStateHandle[Routes.ARG_REQUEST])

    private val kind = when (request) {
        is PlaybackRequest.Live, null -> PlayerKind.LIVE
        is PlaybackRequest.Catchup -> PlayerKind.CATCHUP
        is PlaybackRequest.Vod -> PlayerKind.VOD
        is PlaybackRequest.RecordingFile -> PlayerKind.RECORDING
    }

    private val _ui = MutableStateFlow(PlayerUiState(kind))
    val ui: StateFlow<PlayerUiState> = _ui.asStateFlow()

    private val _clock = MutableStateFlow(PlaybackClock())
    val playbackClock: StateFlow<PlaybackClock> = _clock.asStateFlow()

    private val _liveClock = MutableStateFlow(LiveClock(nowMs = clock.now()))
    val liveClock: StateFlow<LiveClock> = _liveClock.asStateFlow()

    private val _channels = MutableStateFlow<List<Channel>>(emptyList())

    /** The channels zapping moves through: the group the viewer was browsing. */
    val channels: StateFlow<List<Channel>> = _channels.asStateFlow()

    private val _nowPlaying = MutableStateFlow<Map<String, EpgProgram>>(emptyMap())
    val nowPlaying: StateFlow<Map<String, EpgProgram>> = _nowPlaying.asStateFlow()

    private val numberEntry = ChannelNumberEntry(viewModelScope, onCommit = ::onNumberEntered)

    /** Digits typed so far on the remote, shown on screen until they are committed. */
    val digits: StateFlow<String> = numberEntry.digits

    /** Sidecar subtitle URLs of the current item. Requests for these are charset-converted. */
    private val subtitleUrls: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private val extractorsFactory = DefaultExtractorsFactory()
        .setTsExtractorFlags(
            DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS,
        )
        // Recordings are raw transport streams with no index; this makes them seekable.
        .setConstantBitrateSeekingEnabled(true)

    /** The subtitle delay in microseconds, read by the renderers on every pass so it can change during playback. */
    private val subtitleDelayUs = AtomicLong(0L)

    private val dialogueBoost = DialogueBoost(::platformAudioBoost)

    val player: ExoPlayer = ExoPlayer.Builder(
        context,
        SubtitleSyncRenderersFactory(context) { subtitleDelayUs.get() }.setEnableDecoderFallback(true),
    )
        .setLoadControl(loadControl(initialSettings.bufferMode))
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
            true,
        )
        .setSeekBackIncrementMs(SEEK_STEP_MS)
        .setSeekForwardIncrementMs(SEEK_STEP_MS)
        .build()

    // What is currently loaded.
    private var stream: StreamSpec? = null
    private var subtitles: List<SubtitleSource> = emptyList()
    private var attempts: StreamAttempts? = null
    private var loadJob: Job? = null
    private var retryJob: Job? = null
    private var noticeJob: Job? = null
    private var lastPositionMs = 0L
    private var readySinceMs = 0L
    private var recoveries = 0
    private var stoppedInBackground = false

    // Live.
    private var sourceId = 0L
    private var previousChannelId: String? = null
    private var streamJob: Job? = null

    // Live timeshift. At the live edge all of these are at rest.
    private var archive: Archive? = null
    private var archiveJob: Job? = null
    private var archiveRetries = 0

    /** How far behind live the viewer is while still on the live stream itself. */
    private var edgeBehindMs = 0L

    /** The lag being aimed for while a jump into the archive is waiting to be opened. */
    private var pendingBehindMs: Long? = null
    private var lastTickAtMs = 0L

    // Video on demand.
    private var vod: VodPlayback? = null
    private var startReported = false
    private var watchMarked = false
    private var lastReportAtMs = 0L
    private var triedTranscode = false
    private var transcodeRetried = false
    private var bufferingSinceMs = 0L
    private var intro: IntroSegment? = null
    private var recap: IntroSegment? = null
    private var introLookupFinished = false
    private var estimateUsed = false

    /** Skip prompts the viewer let lapse during this playback. Keys come from [segmentKey]. */
    private val dismissedSkips = HashSet<String>()
    private var nextEpisode: MediaItem? = null

    init {
        player.addListener(this)
        viewModelScope.launch {
            settings.map { it.nightMode }.distinctUntilChanged().collect { dialogueBoost.setEnabled(it) }
        }
        player.playWhenReady = true
        start()
        viewModelScope.launch {
            while (true) {
                delay(TICK_MS)
                onTick()
            }
        }
    }

    // region Starting playback

    private fun start() {
        when (val current = request) {
            null -> fail(PlayerProblem.NOT_FOUND)
            is PlaybackRequest.Live -> startLive(current)
            is PlaybackRequest.Catchup -> startCatchup(current)
            is PlaybackRequest.Vod ->
                if (initialSettings.vodPlayer == VodPlayer.EXTERNAL) {
                    openInExternalPlayer()
                } else {
                    startVod(current.itemId, if (current.fromStart) 0L else null, null)
                }
            is PlaybackRequest.RecordingFile -> startRecordingFile(current)
        }
    }

    private fun startLive(live: PlaybackRequest.Live) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val channel = getChannel(live.channelId) ?: return@launch fail(PlayerProblem.NOT_FOUND)
            sourceId = channel.sourceId
            var group = live.group
            var list = getChannels(sourceId, group)
            // A channel opened from search may not belong to the group that was being browsed.
            if (list.none { it.id == channel.id }) {
                group = ChannelGroup.All
                list = getChannels(sourceId, group)
            }
            _channels.value = list
            // Not a child of this job, which tune() replaces.
            viewModelScope.launch { liveSelection.rememberGroup(sourceId, group) }
            tune(channel)
        }
    }

    /** Switches to [channel]. Used by zapping, number entry, the channel overlay and retry. */
    fun tune(channel: Channel) {
        val current = _ui.value.channel
        if (current != null && current.id != channel.id) previousChannelId = current.id
        if (current?.id != channel.id) setSubtitleOffset(0L)
        numberEntry.cancel()
        resetPlayback()
        _ui.update {
            it.copy(
                channel = channel,
                title = channel.name,
                nowNext = null,
                recording = null,
                loading = true,
                failure = null,
                tuneCount = it.tuneCount + 1,
            )
        }
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            launch { liveSelection.rememberChannel(channel.sourceId, channel.id) }
            launch {
                while (true) {
                    val nowNext = getNowAndNext(channel, clock.now())
                    _ui.update { if (it.channel?.id == channel.id) it.copy(nowNext = nowNext) else it }
                    delay(NOW_NEXT_REFRESH_MS)
                }
            }
            launch {
                observeChannelRecording(channel.id).collect { recording ->
                    _ui.update { if (it.channel?.id == channel.id) it.copy(recording = recording) else it }
                }
            }
            when (val result = resolveLiveStream(channel)) {
                is Outcome.Ok -> open(result.value, null, emptyList())
                is Outcome.Err -> fail(PlayerProblem.STREAM_UNAVAILABLE, result.error)
            }
        }
    }

    private fun startCatchup(catchup: PlaybackRequest.Catchup) {
        setSubtitleOffset(0L)
        resetPlayback()
        _ui.update {
            it.copy(
                title = catchup.title,
                catchupStartMs = catchup.startMs,
                catchupEndMs = catchup.endMs,
                loading = true,
                failure = null,
            )
        }
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val channel = getChannel(catchup.channelId) ?: return@launch fail(PlayerProblem.NOT_FOUND)
            _ui.update { it.copy(channel = channel, title = catchup.title.ifBlank { channel.name }) }
            when (val result = resolveCatchupStream(channel, catchup.startMs, catchup.endMs)) {
                is Outcome.Ok -> open(result.value, null, emptyList())
                is Outcome.Err -> fail(PlayerProblem.STREAM_UNAVAILABLE, result.error)
            }
        }
    }

    private fun startRecordingFile(file: PlaybackRequest.RecordingFile) {
        setSubtitleOffset(0L)
        resetPlayback()
        _ui.update { it.copy(loading = true, failure = null) }
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val recording = getRecording(file.recordingId)
            val uri = recording?.filePath?.let(::recordingUri) ?: return@launch fail(PlayerProblem.NOT_FOUND)
            _ui.update { it.copy(title = recording.title, recording = recording) }
            open(StreamSpec(uri), null, emptyList())
        }
    }

    /** A recording lives either in a plain file or, when saved to a picked folder, behind a content URI. */
    private fun recordingUri(location: String): String? = when {
        location.isEmpty() -> null
        location.startsWith("content://", ignoreCase = true) -> location
        File(location).exists() -> Uri.fromFile(File(location)).toString()
        else -> null
    }

    /**
     * Loads a Jellyfin item. Direct play is asked for first; [transcode] is set only when direct
     * play has already failed, and makes the server hand back an HLS transcode instead.
     * [sameItem] reloads what is already playing (after a fallback or a quality change), keeping
     * what is known about it.
     */
    private fun startVod(
        itemId: String,
        startPositionMs: Long?,
        transcode: TranscodeReason?,
        sameItem: Boolean = transcode != null,
    ) {
        val fallback = sameItem
        val quality = _ui.value.quality
        if (!fallback) {
            setSubtitleOffset(0L)
            reportStopped()
            triedTranscode = false
            transcodeRetried = false
            intro = null
            recap = null
            introLookupFinished = false
            estimateUsed = false
            dismissedSkips.clear()
            nextEpisode = null
            watchMarked = false
        }
        resetPlayback()
        vod = null
        _ui.update { it.copy(loading = true, failure = null, skipOffer = SkipIntroOffer.None, hasNextEpisode = fallback && it.hasNextEpisode) }
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val playback = when (val result = getVodPlayback(itemId, startPositionMs, transcode, quality)) {
                is Outcome.Ok -> result.value
                is Outcome.Err -> return@launch fail(PlayerProblem.STREAM_UNAVAILABLE, result.error)
            }
            vod = playback
            startReported = false
            // The server may decide on its own that the file needs transcoding.
            if (playback.method == PlayMethod.TRANSCODE) triedTranscode = true
            val item = playback.item
            _ui.update {
                it.copy(
                    media = item,
                    title = if (item.type == MediaType.EPISODE) item.seriesName ?: item.name else item.name,
                    transcoding = playback.method == PlayMethod.TRANSCODE,
                )
            }
            if (!fallback) {
                applyLanguagePreferences(playback)
                launch {
                    if (item.type == MediaType.EPISODE) {
                        coroutineScope {
                            val introLookup = async { getIntroSegment(item.id) }
                            val recapLookup = async { getRecapSegment(item.id) }
                            intro = introLookup.await()
                            recap = recapLookup.await()
                        }
                    }
                    introLookupFinished = true
                }
                launch {
                    nextEpisode = if (item.type == MediaType.EPISODE) getNextEpisode(item) else null
                    _ui.update { it.copy(hasNextEpisode = nextEpisode != null) }
                }
            }
            open(playback.stream, playback.startPositionMs, playback.subtitles)
        }
    }

    private fun resetPlayback() {
        streamJob?.cancel()
        archiveJob?.cancel()
        archive = null
        archiveRetries = 0
        edgeBehindMs = 0L
        pendingBehindMs = null
        resetStream()
        if (kind == PlayerKind.LIVE) publishLive()
    }

    /** Unloads the current stream without touching where in the broadcast the viewer is. */
    private fun resetStream() {
        retryJob?.cancel()
        player.stop()
        player.clearMediaItems()
        stream = null
        attempts = null
        lastPositionMs = 0L
        readySinceMs = 0L
        bufferingSinceMs = 0L
        recoveries = 0
        _clock.value = PlaybackClock()
        _ui.update { it.copy(buffering = false, seekable = false, audioTracks = emptyList(), textTracks = emptyList()) }
    }

    private fun open(spec: StreamSpec, startPositionMs: Long?, sidecars: List<SubtitleSource>) {
        stream = spec
        subtitles = sidecars
        subtitleUrls.clear()
        sidecars.mapTo(subtitleUrls) { it.url }
        attempts = StreamAttempts(spec.candidates)
        playCurrentAttempt(startPositionMs)
    }

    private fun playCurrentAttempt(startPositionMs: Long?) {
        val spec = stream ?: return
        val attempt = attempts?.current ?: return
        // Opening the live stream itself always starts at the live edge.
        if (archive == null) edgeBehindMs = 0L
        val item = ExoMediaItem.Builder()
            .setUri(attempt.url)
            .apply { if (attempt.forceHls) setMimeType(MimeTypes.APPLICATION_M3U8) }
            .setSubtitleConfigurations(
                subtitles.map { subtitle ->
                    val flags = (if (subtitle.isDefault) C.SELECTION_FLAG_DEFAULT else 0) or
                        (if (subtitle.isForced) C.SELECTION_FLAG_FORCED else 0)
                    ExoMediaItem.SubtitleConfiguration.Builder(subtitle.url.toUri())
                        .setMimeType(subtitle.mimeType)
                        .setLanguage(subtitle.language)
                        .setLabel(subtitle.label)
                        .setSelectionFlags(flags)
                        .build()
                },
            )
            .build()
        val source = mediaSourceFactory(spec.headers).createMediaSource(item)
        if (startPositionMs != null && startPositionMs > 0) {
            player.setMediaSource(source, startPositionMs)
        } else {
            player.setMediaSource(source)
        }
        player.prepare()
        player.playWhenReady = true
        _ui.update { it.copy(loading = true, failure = null, playing = true) }
    }

    private fun mediaSourceFactory(headers: Map<String, String>): MediaSource.Factory {
        val http = OkHttpDataSource.Factory(httpClient).setDefaultRequestProperties(headers)
        // DefaultDataSource adds file access for recordings on top of HTTP.
        val upstream = DefaultDataSource.Factory(context, http)
        val converting = SubtitleCharsetDataSource.Factory(upstream) { uri -> uri.toString() in subtitleUrls }
        return DefaultMediaSourceFactory(converting, extractorsFactory)
    }

    private fun fail(problem: PlayerProblem, error: AppError? = null) {
        _ui.update { it.copy(loading = false, buffering = false, failure = PlayerFailure(problem, error)) }
    }

    /** Tries again from where things stood: same channel, or same item at the same position. */
    fun retry() {
        val position = lastPositionMs
        val channel = _ui.value.channel
        val playback = vod
        when {
            kind == PlayerKind.LIVE && channel != null -> tune(channel)
            kind == PlayerKind.VOD && playback != null -> {
                triedTranscode = false
                transcodeRetried = false
                startVod(playback.item.id, position, null)
            }
            else -> start()
        }
    }

    // endregion

    // region Player events

    override fun onPlaybackStateChanged(playbackState: Int) {
        when (playbackState) {
            Player.STATE_BUFFERING -> _ui.update { it.copy(buffering = true) }
            Player.STATE_READY -> {
                if (readySinceMs == 0L) readySinceMs = clock.now()
                archive?.let { if (it.readyAtMs == 0L) it.readyAtMs = clock.now() }
                _ui.update { it.copy(loading = false, buffering = false, failure = null, seekable = canSeek()) }
                val playback = vod
                if (playback != null && !startReported) {
                    startReported = true
                    lastReportAtMs = clock.now()
                    val progress = progressOf(playback)
                    applicationScope.launch { reportPlayback.started(progress) }
                }
            }
            Player.STATE_ENDED -> onEnded()
            Player.STATE_IDLE -> Unit
        }
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (!isPlaying) readySinceMs = 0L else if (readySinceMs == 0L) readySinceMs = clock.now()
        reportProgress()
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        _ui.update { it.copy(playing = playWhenReady) }
        if (kind == PlayerKind.LIVE) publishLive()
    }

    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int,
    ) {
        if (reason == Player.DISCONTINUITY_REASON_SEEK) {
            lastPositionMs = newPosition.positionMs
            publishClock()
            reportProgress()
        }
    }

    override fun onAudioSessionIdChanged(audioSessionId: Int) {
        dialogueBoost.attach(audioSessionId)
    }

    override fun onTracksChanged(tracks: Tracks) {
        _ui.update {
            it.copy(
                audioTracks = trackOptions(tracks, C.TRACK_TYPE_AUDIO),
                textTracks = trackOptions(tracks, C.TRACK_TYPE_TEXT),
            )
        }
        // A file this device cannot decode does not always raise an error: the player may simply
        // carry on without picture or without sound. Either is a reason to transcode.
        val playback = vod ?: return
        if (playback.method != PlayMethod.DIRECT_PLAY || triedTranscode) return
        val undecodable = { type: Int ->
            val groups = tracks.groups.filter { it.type == type }
            groups.isNotEmpty() && groups.none { it.isSupported }
        }
        if (undecodable(C.TRACK_TYPE_VIDEO) || undecodable(C.TRACK_TYPE_AUDIO)) {
            fallBackToTranscoding(TranscodeReason.UNSUPPORTED_FORMAT)
        }
    }

    override fun onPlayerError(error: PlaybackException) {
        if (kind == PlayerKind.VOD) {
            onVodError()
            return
        }
        val unrecognized = error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED
        if (archive != null) {
            onArchiveError(unrecognized)
            return
        }
        if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
            // The paused or rewound position slid out of the stream's own window.
            val channel = _ui.value.channel
            if (kind == PlayerKind.LIVE && channel != null && !Timeshift.isAtLiveEdge(edgeBehindMs)) {
                jumpToArchive(channel, edgeBehindMs, debounce = false)
            } else {
                edgeBehindMs = 0L
                player.seekToDefaultPosition()
                player.prepare()
            }
            return
        }
        val resumeAt = lastPositionMs.takeIf { kind != PlayerKind.LIVE && it > 0 }
        if (attempts?.next(unrecognized) != null) {
            playCurrentAttempt(resumeAt)
            return
        }
        recover(resumeAt)
    }

    /**
     * Every candidate has failed. A stream that was working a moment ago most likely just
     * dropped, so the whole list is tried again a few times before giving up.
     */
    private fun recover(resumeAt: Long?) {
        val limit = if (kind == PlayerKind.LIVE) MAX_LIVE_RECOVERIES else MAX_FILE_RECOVERIES
        if (recoveries >= limit) {
            fail(PlayerProblem.PLAYBACK_FAILED)
            return
        }
        recoveries++
        _ui.update { it.copy(buffering = true) }
        retryJob?.cancel()
        retryJob = viewModelScope.launch {
            delay(RECOVERY_DELAY_MS * recoveries)
            attempts?.restart()
            playCurrentAttempt(resumeAt)
        }
    }

    private fun onEnded() {
        when (kind) {
            // A live stream has no end; reaching one means the connection was closed. An archive
            // stream does end: at the moment it was opened.
            PlayerKind.LIVE -> if (archive != null) onArchiveEnded() else recover(null)
            PlayerKind.VOD -> {
                vod?.let { markWatched(it) }
                reportStopped()
                val next = nextEpisode
                if (next != null && settings.value.autoPlayNextEpisode) startVod(next.id, 0L, null) else finish()
            }
            PlayerKind.CATCHUP, PlayerKind.RECORDING -> finish()
        }
    }

    private fun finish() {
        _ui.update { it.copy(finished = true) }
    }

    private fun onVodError() {
        val playback = vod ?: return fail(PlayerProblem.PLAYBACK_FAILED)
        when {
            !triedTranscode -> fallBackToTranscoding(TranscodeReason.UNSUPPORTED_FORMAT)
            !transcodeRetried -> {
                transcodeRetried = true
                startVod(playback.item.id, lastPositionMs, TranscodeReason.UNSUPPORTED_FORMAT)
            }
            else -> fail(PlayerProblem.PLAYBACK_FAILED)
        }
    }

    private fun fallBackToTranscoding(reason: TranscodeReason) {
        val playback = vod ?: return
        if (triedTranscode) return
        triedTranscode = true
        showNotice(PlayerNotice.SwitchedToTranscoding)
        val position = maxOf(lastPositionMs, player.currentPosition.coerceAtLeast(0), playback.startPositionMs)
        startVod(playback.item.id, position, reason)
    }

    private fun onTick() {
        val state = player.playbackState
        if (state == Player.STATE_READY || state == Player.STATE_BUFFERING) {
            lastPositionMs = player.currentPosition.coerceAtLeast(0)
            publishClock()
        }
        val now = clock.now()
        // Once a stream has played steadily, earlier hiccups no longer count against it.
        if (readySinceMs != 0L && now - readySinceMs > STABLE_AFTER_MS) {
            recoveries = 0
            archiveRetries = 0
        }
        if (kind == PlayerKind.LIVE) {
            // Pausing the live stream itself lets the broadcast run ahead by the time spent paused.
            val active = state == Player.STATE_READY || state == Player.STATE_BUFFERING
            if (archive == null && active && !player.playWhenReady && lastTickAtMs != 0L) {
                edgeBehindMs = (edgeBehindMs + now - lastTickAtMs).coerceAtMost(Timeshift.MAX_BEHIND_MS)
            }
            publishLive(now)
        }
        lastTickAtMs = now

        val playback = vod ?: return
        val buffering = state == Player.STATE_BUFFERING && player.playWhenReady
        bufferingSinceMs = if (!buffering) 0L else if (bufferingSinceMs == 0L) now else bufferingSinceMs
        if (buffering && playback.method == PlayMethod.DIRECT_PLAY && now - bufferingSinceMs > STALL_LIMIT_MS) {
            fallBackToTranscoding(TranscodeReason.STALLED)
            return
        }
        if (state == Player.STATE_READY) {
            val duration = player.duration.takeIf { it > 0 } ?: playback.durationMs
            val offer = IntroSkipPolicy.offerAt(
                positionMs = lastPositionMs,
                durationMs = duration,
                isEpisode = playback.item.type == MediaType.EPISODE,
                intro = intro,
                introLookupFinished = introLookupFinished,
                estimateUsed = estimateUsed,
                recap = recap,
            ).takeUnless { it.isDismissed() } ?: SkipIntroOffer.None
            if (offer != _ui.value.skipOffer) _ui.update { it.copy(skipOffer = offer) }
            if (player.isPlaying && now - lastReportAtMs >= REPORT_INTERVAL_MS) reportProgress()
            if (duration != null && duration > 0 && lastPositionMs >= duration * WATCHED_FRACTION) markWatched(playback)
        }
    }

    /** Marks the title watched on the server once, when it is finished or nearly so. */
    private fun markWatched(playback: VodPlayback) {
        if (watchMarked || playback.item.played) return
        watchMarked = true
        applicationScope.launch { setItemWatched(playback.item.id, true) }
    }

    private fun publishClock() {
        _clock.value = PlaybackClock(
            positionMs = lastPositionMs,
            durationMs = player.duration.takeIf { it > 0 } ?: vod?.durationMs ?: catchupLengthMs(),
            bufferedMs = player.bufferedPosition.coerceAtLeast(0),
        )
        val seekable = canSeek()
        if (seekable != _ui.value.seekable) _ui.update { it.copy(seekable = seekable) }
    }

    private fun isSeekable(): Boolean =
        kind != PlayerKind.LIVE && player.isCurrentMediaItemSeekable && (player.duration > 0 || catchupLengthMs() > 0)

    /** An archive stream reports no length, so the programme's own span stands in for it. */
    private fun catchupLengthMs(): Long =
        if (kind == PlayerKind.CATCHUP) _ui.value.catchupEndMs - _ui.value.catchupStartMs else 0L

    /** A live channel can always be asked to rewind; whether the provider has the archive shows when it is tried. */
    private fun canSeek(): Boolean =
        if (kind == PlayerKind.LIVE) _ui.value.channel != null && _ui.value.failure == null else isSeekable()

    // endregion

    // region Jellyfin progress reporting

    private fun progressOf(playback: VodPlayback, positionMs: Long = lastPositionMs) = PlaybackProgress(
        itemId = playback.item.id,
        mediaSourceId = playback.mediaSourceId,
        playSessionId = playback.playSessionId,
        positionMs = positionMs,
        isPaused = !player.playWhenReady,
        method = playback.method,
    )

    private fun reportProgress() {
        val playback = vod ?: return
        if (!startReported) return
        lastReportAtMs = clock.now()
        val progress = progressOf(playback, player.currentPosition.coerceAtLeast(0))
        applicationScope.launch { reportPlayback.progress(progress) }
    }

    /** Tells the server where playback stopped, which is what makes "Continue Watching" work. */
    private fun reportStopped() {
        val playback = vod ?: return
        if (!startReported) return
        startReported = false
        val progress = progressOf(playback, maxOf(lastPositionMs, player.currentPosition.coerceAtLeast(0)))
        // Outlives this screen: the report must still go out after the player is closed.
        applicationScope.launch { reportPlayback.stopped(progress) }
    }

    // endregion

    // region Remote control

    fun zap(direction: ZapDirection) {
        val list = _channels.value
        val current = _ui.value.channel ?: return
        val index = ChannelZapper.step(ChannelZapper.indexOf(list, current.id), list.size, direction)
        list.getOrNull(index)?.takeIf { it.id != current.id }?.let(::tune)
    }

    /** Returns false when no other channel has been watched yet. */
    fun tunePrevious(): Boolean {
        val id = previousChannelId ?: return false
        viewModelScope.launch {
            (_channels.value.firstOrNull { it.id == id } ?: getChannel(id))?.let(::tune)
        }
        return true
    }

    fun onDigit(digit: Int) {
        if (kind == PlayerKind.LIVE && sourceId != 0L) numberEntry.onDigit(digit)
    }

    /** Switches to the typed number at once. Returns false if nothing was being typed. */
    fun commitDigits(): Boolean {
        if (!numberEntry.isActive) return false
        numberEntry.commit()
        return true
    }

    fun cancelDigits() = numberEntry.cancel()

    private fun onNumberEntered(number: Int) {
        viewModelScope.launch {
            val channel = findChannelByNumber(sourceId, number, _channels.value)
            when {
                channel == null -> showNotice(PlayerNotice.ChannelNotFound(number))
                channel.id != _ui.value.channel?.id -> tune(channel)
            }
        }
    }

    /** Fetches what is on air across the zap list, for the quick channel overlay. */
    fun refreshNowPlaying() {
        val list = _channels.value
        if (list.isEmpty()) return
        viewModelScope.launch { _nowPlaying.value = getNowPlaying(sourceId, list, clock.now()) }
    }

    fun togglePlay() {
        if (kind == PlayerKind.LIVE) {
            if (player.playWhenReady) pause() else play()
            return
        }
        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
        player.playWhenReady = !player.playWhenReady
    }

    fun play() {
        if (kind == PlayerKind.LIVE && !player.playWhenReady) resumeLive() else player.playWhenReady = true
    }

    fun pause() {
        if (kind == PlayerKind.LIVE && (_ui.value.channel == null || _ui.value.failure != null)) return
        player.playWhenReady = false
    }

    fun seekBy(deltaMs: Long) {
        if (kind == PlayerKind.LIVE) {
            seekLive(deltaMs)
            return
        }
        if (!isSeekable()) return
        val length = player.duration.takeIf { it > 0 } ?: catchupLengthMs()
        val target = (player.currentPosition + deltaMs).coerceIn(0L, (length - 1_000L).coerceAtLeast(0L))
        player.seekTo(target)
    }

    fun restart() {
        if (isSeekable()) player.seekTo(0)
    }

    fun skipIntro() {
        when (val offer = _ui.value.skipOffer) {
            SkipIntroOffer.None -> return
            is SkipIntroOffer.Detected -> player.seekTo(offer.seekToMs)
            is SkipIntroOffer.Estimated -> {
                estimateUsed = true
                player.seekTo(offer.seekToMs)
            }
        }
        _ui.update { it.copy(skipOffer = SkipIntroOffer.None) }
    }

    /** Hides the segment named [key] for the rest of this playback. Called once its prompt has gone unanswered. */
    fun dismissSkip(key: String) {
        dismissedSkips += key
        _ui.update { if (it.skipOffer.segmentKey == key) it.copy(skipOffer = SkipIntroOffer.None) else it }
    }

    private fun SkipIntroOffer.isDismissed(): Boolean = segmentKey?.let { it in dismissedSkips } ?: false

    /** Subtitle look, kept in the settings so it applies to every title from now on. */
    fun setSubtitleAppearance(appearance: SubtitleAppearance) {
        viewModelScope.launch { settingsRepository.update { it.copy(subtitleAppearance = appearance) } }
    }

    fun playNextEpisode() {
        val next = nextEpisode ?: return
        startVod(next.id, 0L, null)
    }

    /**
     * Caps the Jellyfin stream at [quality], or lifts the cap with [VideoQuality.AUTO]. The item
     * is reloaded from the server at the position it had reached.
     */
    /** Night Mode on or off. Kept in the settings, so it applies to the next item too. */
    fun setNightMode(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.update { it.copy(nightMode = enabled) } }
    }

    /** Moves the subtitles by [stepMs] from where they are now. Positive shows them later. */
    fun nudgeSubtitleOffset(stepMs: Long) = setSubtitleOffset(SubtitleSync.nudge(_ui.value.subtitleOffsetMs, stepMs))

    fun resetSubtitleOffset() = setSubtitleOffset(0L)

    private fun setSubtitleOffset(offsetMs: Long) {
        subtitleDelayUs.set(offsetMs * 1_000L)
        _ui.update { it.copy(subtitleOffsetMs = offsetMs) }
    }

    fun setQuality(quality: VideoQuality) {
        val playback = vod ?: return
        if (kind != PlayerKind.VOD || quality == _ui.value.quality) return
        val position = maxOf(lastPositionMs, player.currentPosition.coerceAtLeast(0))
        // Ends the old play session, which also frees a transcode the server was running for it.
        reportStopped()
        triedTranscode = false
        transcodeRetried = false
        _ui.update { it.copy(quality = quality) }
        startVod(playback.item.id, position, null, sameItem = true)
    }

    fun toggleFavorite() {
        val channel = _ui.value.channel ?: return
        viewModelScope.launch {
            val favorite = toggleFavoriteUseCase(channel)
            val updated = channel.copy(isFavorite = favorite)
            _ui.update { if (it.channel?.id == channel.id) it.copy(channel = updated) else it }
            _channels.update { list -> list.map { if (it.id == channel.id) updated else it } }
            showNotice(if (favorite) PlayerNotice.FavoriteAdded else PlayerNotice.FavoriteRemoved)
        }
    }

    /**
     * Resolves the movie or episode being shown to a plain URL for another video app. The
     * screen performs the hand-off; if that fails, [onExternalLaunchFailed] takes over.
     */
    fun openInExternalPlayer() {
        if (kind != PlayerKind.VOD) return
        val itemId = currentVodItemId() ?: return
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _ui.update { it.copy(loading = true, failure = null) }
            when (val result = resolveExternalVod(itemId)) {
                is Outcome.Ok -> _ui.update { it.copy(loading = false, externalLaunch = ExternalLaunch(result.value, it.title)) }
                is Outcome.Err -> fail(PlayerProblem.STREAM_UNAVAILABLE, result.error)
            }
        }
    }

    fun externalLaunchConsumed() {
        _ui.update { it.copy(externalLaunch = null) }
    }

    /** No app could open the stream. A hand-off that was meant to replace the player falls back to it. */
    fun onExternalLaunchFailed() {
        if (vod != null) return
        val itemId = currentVodItemId() ?: return
        val fromStart = (request as? PlaybackRequest.Vod)?.fromStart == true
        startVod(itemId, if (fromStart) 0L else null, null)
    }

    private fun currentVodItemId(): String? = vod?.item?.id ?: (request as? PlaybackRequest.Vod)?.itemId

    /** Starts recording the channel being watched, or stops the recording already running on it. */
    fun toggleRecording() {
        val state = _ui.value
        val channel = state.channel ?: return
        if (kind != PlayerKind.LIVE) return
        val active = state.recording
        if (active != null) {
            stopRecording(active.id)
            showNotice(PlayerNotice.RecordingStopped)
        } else {
            viewModelScope.launch {
                startInstantRecording(channel)
                showNotice(PlayerNotice.RecordingStarted)
            }
        }
    }

    private fun showNotice(notice: PlayerNotice) {
        noticeJob?.cancel()
        _ui.update { it.copy(notice = notice) }
        noticeJob = viewModelScope.launch {
            delay(NOTICE_MS)
            _ui.update { it.copy(notice = null) }
        }
    }

    // endregion

    // region Live timeshift

    /**
     * An archive stream standing in for the live one. Its first frame aired at [startMs];
     * playback was asked to begin [offsetMs] into it.
     */
    private class Archive(val startMs: Long, val offsetMs: Long) {
        var readyAtMs = 0L
    }

    /** Whether the live stream carries a window of its own that can be seeked, as HLS does. */
    private fun liveWindowSeekable(): Boolean = archive == null && player.isCurrentMediaItemLive &&
        player.isCurrentMediaItemSeekable && player.duration > MIN_LIVE_WINDOW_MS

    private fun behindLive(now: Long): Long {
        pendingBehindMs?.let { return it }
        val current = archive ?: return edgeBehindMs
        return (now - current.startMs - player.currentPosition.coerceAtLeast(0)).coerceAtLeast(0)
    }

    private fun publishLive(now: Long = clock.now()) {
        val behind = behindLive(now)
        _liveClock.value = LiveClock(behind, now)
        val shifted = !Timeshift.isAtLiveEdge(behind) || (!player.playWhenReady && _ui.value.channel != null)
        if (shifted != _ui.value.timeshifted) _ui.update { it.copy(timeshifted = shifted) }
    }

    /**
     * Moves through the broadcast. A step that fits in what the player holds is an ordinary
     * seek; one that reaches further back switches to the provider's archive for that moment,
     * and one that reaches the present returns to the live stream.
     */
    private fun seekLive(deltaMs: Long) {
        val channel = _ui.value.channel ?: return
        if (_ui.value.failure != null || deltaMs == 0L) return
        val now = clock.now()
        val target = Timeshift.behindAfterSeek(behindLive(now), deltaMs)
        if (deltaMs > 0 && Timeshift.isAtLiveEdge(target)) {
            if (_ui.value.timeshifted) backToLive()
            return
        }
        if (pendingBehindMs == null) {
            val position = player.currentPosition + deltaMs
            val duration = player.duration
            if (archive == null && liveWindowSeekable() && position >= duration) {
                // Forward past the end of the stream's own window can only mean the live edge.
                backToLive()
                return
            }
            val inMemory = if (archive == null) {
                liveWindowSeekable() && position >= LIVE_WINDOW_MARGIN_MS && position < duration
            } else {
                player.isCurrentMediaItemSeekable && duration > 0 && position >= 0 &&
                    position < duration - ARCHIVE_END_MARGIN_MS
            }
            if (inMemory) {
                player.seekTo(position)
                if (archive == null) edgeBehindMs = target
                publishLive(now)
                return
            }
        }
        jumpToArchive(channel, target, debounce = true)
    }

    /**
     * Opens the archive [behindMs] behind live. Repeated key presses each move the target, so
     * with [debounce] the stream is only opened once they stop.
     */
    private fun jumpToArchive(channel: Channel, behindMs: Long, debounce: Boolean) {
        pendingBehindMs = behindMs
        publishLive()
        archiveJob?.cancel()
        archiveJob = viewModelScope.launch {
            if (debounce) delay(ARCHIVE_DEBOUNCE_MS)
            val targetMs = clock.now() - behindMs
            val startMs = Timeshift.archiveStart(targetMs)
            when (val result = resolveCatchupStream(channel, startMs, clock.now())) {
                is Outcome.Ok -> {
                    resetStream()
                    archive = Archive(startMs, targetMs - startMs)
                    pendingBehindMs = null
                    edgeBehindMs = 0L
                    open(result.value, targetMs - startMs, emptyList())
                    publishLive()
                }
                is Outcome.Err -> {
                    // Not cancelled from inside itself: what follows must run to completion.
                    archiveJob = null
                    timeshiftFailed()
                }
            }
        }
    }

    /** The provider has no archive for this moment: say so and carry on with the live stream. */
    private fun timeshiftFailed() {
        showNotice(PlayerNotice.TimeshiftUnavailable)
        backToLive()
    }

    private fun onArchiveError(unrecognizedFormat: Boolean) {
        val current = archive ?: return
        if (attempts?.next(unrecognizedFormat) != null) {
            playCurrentAttempt(current.offsetMs)
            return
        }
        // Every form of the archive address failed. One that had been playing most likely just
        // dropped, and is reopened where it stopped; one that never started is not on offer.
        val channel = _ui.value.channel
        val now = clock.now()
        val played = current.readyAtMs != 0L && now - current.readyAtMs >= MIN_ARCHIVE_PLAY_MS
        if (channel != null && played && archiveRetries < MAX_ARCHIVE_RETRIES) {
            archiveRetries++
            jumpToArchive(channel, behindLive(now), debounce = false)
        } else {
            timeshiftFailed()
        }
    }

    /** An archive stream runs up to the moment it was requested; the next stretch follows on from it. */
    private fun onArchiveEnded() {
        val current = archive ?: return
        val channel = _ui.value.channel ?: return
        val now = clock.now()
        val behind = behindLive(now)
        when {
            current.readyAtMs == 0L || now - current.readyAtMs < MIN_ARCHIVE_PLAY_MS -> timeshiftFailed()
            behind <= ARCHIVE_CAUGHT_UP_MS -> backToLive()
            else -> jumpToArchive(channel, behind, debounce = false)
        }
    }

    private fun resumeLive() {
        val channel = _ui.value.channel
        // A stream with no window of its own only holds what was buffered when it was paused.
        // After a longer pause the archive is what picks up where the viewer left off.
        if (channel != null && archive == null && pendingBehindMs == null && !liveWindowSeekable() &&
            edgeBehindMs > RESUME_IN_PLACE_MAX_MS
        ) {
            jumpToArchive(channel, edgeBehindMs, debounce = false)
        } else {
            player.playWhenReady = true
        }
    }

    /** Jumps straight back to the live edge, from a pause, a rewind or the archive. */
    fun backToLive() {
        if (kind != PlayerKind.LIVE) return
        val channel = _ui.value.channel ?: return
        archiveJob?.cancel()
        archiveJob = null
        pendingBehindMs = null
        val state = player.playbackState
        val onLiveStream = archive == null && (state == Player.STATE_READY || state == Player.STATE_BUFFERING)
        when {
            onLiveStream && liveWindowSeekable() -> {
                edgeBehindMs = 0L
                player.seekToDefaultPosition()
                player.playWhenReady = true
            }
            onLiveStream && edgeBehindMs == 0L -> player.playWhenReady = true
            else -> reopenLive(channel)
        }
        publishLive()
    }

    private fun reopenLive(channel: Channel) {
        resetPlayback()
        _ui.update { it.copy(loading = true, failure = null) }
        streamJob = viewModelScope.launch {
            when (val result = resolveLiveStream(channel)) {
                is Outcome.Ok -> open(result.value, null, emptyList())
                is Outcome.Err -> fail(PlayerProblem.STREAM_UNAVAILABLE, result.error)
            }
        }
    }

    // endregion

    // region Audio and subtitle tracks

    private fun applyLanguagePreferences(playback: VodPlayback) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            .setPreferredAudioLanguage(playback.preferredAudioLanguage)
            .setPreferredTextLanguage(playback.preferredSubtitleLanguage)
            .build()
    }

    fun selectAudioTrack(key: String) = selectTrack(C.TRACK_TYPE_AUDIO, key)

    /** A null [key] turns subtitles off. */
    fun selectTextTrack(key: String?) = selectTrack(C.TRACK_TYPE_TEXT, key)

    private fun selectTrack(type: Int, key: String?) {
        val builder = player.trackSelectionParameters.buildUpon().clearOverridesOfType(type)
        if (key == null) {
            builder.setTrackTypeDisabled(type, true)
        } else {
            val group = key.toIntOrNull()?.let { player.currentTracks.groups.getOrNull(it) } ?: return
            val supported = (0 until group.length).filter { group.isTrackSupported(it) }
            if (supported.isEmpty()) return
            builder.setTrackTypeDisabled(type, false)
                .setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, supported))
        }
        player.trackSelectionParameters = builder.build()
    }

    private fun trackOptions(tracks: Tracks, type: Int): List<TrackOption> {
        val options = ArrayList<TrackOption>()
        tracks.groups.forEachIndexed { index, group ->
            if (group.type != type || !group.isSupported) return@forEachIndexed
            val format = (0 until group.length).firstOrNull { group.isTrackSupported(it) }
                ?.let { group.getTrackFormat(it) } ?: return@forEachIndexed
            options += TrackOption(
                key = index.toString(),
                name = format.label?.takeIf { it.isNotBlank() },
                language = format.language?.takeIf { it.isNotBlank() && it != C.LANGUAGE_UNDETERMINED },
                detail = if (type == C.TRACK_TYPE_AUDIO) audioDetail(format) else null,
                ordinal = options.size + 1,
                selected = group.isSelected,
            )
        }
        return options
    }

    private fun audioDetail(format: Format): String? {
        val codec = when (format.sampleMimeType) {
            MimeTypes.AUDIO_AAC -> "AAC"
            MimeTypes.AUDIO_AC3 -> "Dolby Digital"
            MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> "Dolby Digital+"
            MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD -> "DTS"
            MimeTypes.AUDIO_TRUEHD -> "TrueHD"
            MimeTypes.AUDIO_MPEG, MimeTypes.AUDIO_MPEG_L2 -> "MPEG"
            MimeTypes.AUDIO_OPUS -> "Opus"
            MimeTypes.AUDIO_FLAC -> "FLAC"
            else -> null
        }
        val layout = when (format.channelCount) {
            1 -> "1.0"
            2 -> "2.0"
            6 -> "5.1"
            8 -> "7.1"
            else -> null
        }
        return listOfNotNull(codec, layout).joinToString(" ").takeIf { it.isNotEmpty() }
    }

    // endregion

    // region Lifecycle

    /** The screen is no longer visible: stop pulling a live stream, pause anything else. */
    fun onBackground() {
        if (kind == PlayerKind.LIVE) {
            if (_ui.value.failure == null && _ui.value.channel != null) {
                stoppedInBackground = true
                retryJob?.cancel()
                archiveJob?.cancel()
                player.stop()
            }
        } else {
            player.playWhenReady = false
        }
    }

    fun onForeground() {
        if (!stoppedInBackground) return
        stoppedInBackground = false
        _ui.value.channel?.let(::tune)
    }

    override fun onCleared() {
        reportStopped()
        numberEntry.cancel()
        player.removeListener(this)
        dialogueBoost.release()
        player.release()
    }

    // endregion

    /** Fast zapping starts and resumes on little data; the large buffer rides out a shaky connection. */
    private fun loadControl(mode: BufferMode): DefaultLoadControl {
        val large = mode == BufferMode.LARGE_BUFFER
        return DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                if (large) LARGE_MIN_BUFFER_MS else MIN_BUFFER_MS,
                if (large) LARGE_MAX_BUFFER_MS else MAX_BUFFER_MS,
                if (large) LARGE_START_BUFFER_MS else START_BUFFER_MS,
                if (large) LARGE_REBUFFER_MS else REBUFFER_MS,
            )
            // Keeps the last 30 seconds in memory so a short rewind never has to re-download.
            .setBackBuffer(BACK_BUFFER_MS, true)
            .build()
    }

    private companion object {
        const val LARGE_MIN_BUFFER_MS = 30_000
        const val LARGE_MAX_BUFFER_MS = 120_000
        const val LARGE_START_BUFFER_MS = 5_000
        const val LARGE_REBUFFER_MS = 10_000
        const val MIN_LIVE_WINDOW_MS = 20_000L
        const val LIVE_WINDOW_MARGIN_MS = 2_000L
        const val ARCHIVE_END_MARGIN_MS = 2_000L
        const val ARCHIVE_DEBOUNCE_MS = 700L
        const val ARCHIVE_CAUGHT_UP_MS = 90_000L
        const val MIN_ARCHIVE_PLAY_MS = 5_000L
        const val MAX_ARCHIVE_RETRIES = 2
        const val RESUME_IN_PLACE_MAX_MS = 20_000L
        const val TICK_MS = 500L
        const val BACK_BUFFER_MS = 30_000
        const val MIN_BUFFER_MS = 15_000
        const val MAX_BUFFER_MS = 50_000
        const val START_BUFFER_MS = 1_500
        const val REBUFFER_MS = 3_000
        const val SEEK_STEP_MS = 10_000L
        const val NOW_NEXT_REFRESH_MS = 60_000L
        const val NOTICE_MS = 3_000L
        const val REPORT_INTERVAL_MS = 15_000L
        const val STALL_LIMIT_MS = 25_000L
        const val STABLE_AFTER_MS = 15_000L
        const val RECOVERY_DELAY_MS = 1_500L
        const val MAX_LIVE_RECOVERIES = 5
        const val MAX_FILE_RECOVERIES = 2
    }
}
