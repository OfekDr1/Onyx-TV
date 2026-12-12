@file:OptIn(UnstableApi::class)

package com.meridian.tv.player

import android.os.SystemClock
import android.view.KeyEvent
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FiberManualRecord
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.meridian.domain.logic.SkipIntroOffer
import com.meridian.domain.logic.SkipKind
import com.meridian.domain.logic.ZapDirection
import com.meridian.domain.logic.segmentKey
import com.meridian.domain.model.Channel
import com.meridian.domain.model.EpgProgram
import com.meridian.domain.model.KeyAction
import com.meridian.domain.model.MediaType
import com.meridian.domain.model.PlaybackRequest
import com.meridian.domain.model.RemoteKey
import com.meridian.domain.model.SubtitleAppearance
import com.meridian.domain.model.VideoQuality
import com.meridian.tv.R
import com.meridian.tv.input.PressTracker
import com.meridian.tv.input.RemoteKeyHandler
import com.meridian.tv.input.RemoteKeys
import com.meridian.tv.ui.components.Badge
import com.meridian.tv.ui.components.ButtonStyle
import com.meridian.tv.ui.components.ChannelLogo
import com.meridian.tv.ui.components.ChannelRowContent
import com.meridian.tv.ui.components.FocusGate
import com.meridian.tv.ui.components.ListRow
import com.meridian.tv.ui.components.MButton
import com.meridian.tv.ui.components.MIconButton
import com.meridian.tv.ui.components.PillShape
import com.meridian.tv.ui.components.ProgressLine
import com.meridian.tv.ui.components.SectionLabel
import com.meridian.tv.ui.components.Spinner
import com.meridian.tv.ui.components.SubtitlePreview
import com.meridian.tv.ui.components.dimContent
import com.meridian.tv.ui.components.initialFocus
import com.meridian.tv.ui.components.requestFocusSafely
import com.meridian.tv.ui.theme.Palette
import com.meridian.tv.ui.theme.Type
import com.meridian.tv.ui.util.TimeText
import com.meridian.tv.ui.util.currentLocale
import com.meridian.tv.ui.util.errorText
import com.meridian.tv.ui.util.rememberNow
import com.meridian.tv.ui.vod.episodeLabel
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class Overlay { NONE, HUD, CHANNELS, TRACKS, QUALITY }

private enum class HudFocus { PRIMARY, SEEK, SKIP, TRACKS, QUALITY }

private const val HUD_TIMEOUT_MS = 6_000L
private const val BANNER_MS = 4_500L
private const val SEEK_STEP_MS = 10_000L
private const val MEDIA_KEY_SEEK_MS = 30_000L
private const val DOUBLE_BACK_MS = 1_500L
private const val SKIP_PROMPT_MS = 10_000L
private val PanelColor = Color(0xF005070C)
private val ActionButtonSize = 46.dp

/**
 * Full-screen playback for live channels, catch-up, recordings and Jellyfin titles.
 *
 * With nothing on screen the remote drives playback directly (zapping, digits, seeking), and
 * those keys are taken before the focus system sees them. On a live channel what each of them
 * does is the viewer's choice, read from the key bindings in Settings. Once the controls or a
 * panel are showing, the D-pad moves focus through them as it does anywhere else, and Back
 * closes them.
 */
@Composable
fun PlayerScreen(
    onExit: () -> Unit,
    onOpenGuide: () -> Unit,
    onPlay: (PlaybackRequest) -> Unit,
    viewModel: PlayerViewModel = hiltViewModel(),
) {
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val digits by viewModel.digits.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val keys = settings.keys
    val live = ui.kind == PlayerKind.LIVE
    val failed = ui.failure != null
    val detectedIntro = ui.skipOffer is SkipIntroOffer.Detected
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val context = LocalContext.current

    var overlay by remember { mutableStateOf(Overlay.NONE) }
    var epgChannel by remember { mutableStateOf<Channel?>(null) }
    var hudFocus by remember { mutableStateOf(HudFocus.PRIMARY) }
    var focusRequest by remember { mutableIntStateOf(0) }
    var activity by remember { mutableIntStateOf(0) }
    var bannerVisible by remember { mutableStateOf(false) }
    var channelsFromBack by remember { mutableStateOf(false) }
    var lastBackAtMs by remember { mutableLongStateOf(0L) }
    val okPress = remember { PressTracker() }
    val primaryFocus = remember { FocusRequester() }
    val seekFocus = remember { FocusRequester() }
    val skipFocus = remember { FocusRequester() }
    val tracksFocus = remember { FocusRequester() }
    val qualityFocus = remember { FocusRequester() }

    fun showHud(focus: HudFocus = HudFocus.PRIMARY) {
        hudFocus = if (focus == HudFocus.SEEK && !ui.seekable) HudFocus.PRIMARY else focus
        focusRequest++
        overlay = Overlay.HUD
    }

    /** Carries out what a remote key is bound to on a live channel. */
    fun perform(action: KeyAction, firstPress: Boolean, scrubTick: Boolean) {
        when (action) {
            KeyAction.NEXT_CHANNEL -> if (firstPress) viewModel.zap(ZapDirection.NEXT)
            KeyAction.PREVIOUS_CHANNEL -> if (firstPress) viewModel.zap(ZapDirection.PREVIOUS)
            KeyAction.SHOW_HUD -> if (firstPress) showHud()
            KeyAction.CHANNEL_LIST -> if (firstPress) overlay = Overlay.CHANNELS
            KeyAction.SEEK_BACK -> {
                if (scrubTick) viewModel.seekBy(-SEEK_STEP_MS)
                if (firstPress) showHud(HudFocus.SEEK)
            }
            KeyAction.SEEK_FORWARD -> {
                if (scrubTick) viewModel.seekBy(SEEK_STEP_MS)
                if (firstPress) showHud(HudFocus.SEEK)
            }
            KeyAction.OPEN_GUIDE -> if (firstPress) onOpenGuide()
            KeyAction.PLAY_PAUSE -> if (firstPress) {
                viewModel.togglePlay()
                showHud()
            }
            KeyAction.TRACKS -> if (firstPress) overlay = Overlay.TRACKS
            KeyAction.TOGGLE_FAVORITE -> if (firstPress) viewModel.toggleFavorite()
            KeyAction.INSTANT_RECORD -> if (firstPress) viewModel.toggleRecording()
            else -> Unit
        }
    }

    LaunchedEffect(ui.finished) { if (ui.finished) onExit() }
    // A catch-up programme opens with its title and timeline showing.
    LaunchedEffect(ui.kind) { if (ui.kind == PlayerKind.CATCHUP) showHud() }
    LaunchedEffect(ui.externalLaunch) {
        val launch = ui.externalLaunch ?: return@LaunchedEffect
        viewModel.externalLaunchConsumed()
        if (context.openInExternalPlayer(launch.url, launch.title)) onExit() else viewModel.onExternalLaunchFailed()
    }
    LifecycleStartEffect(viewModel) {
        viewModel.onForeground()
        onStopOrDispose { viewModel.onBackground() }
    }
    LaunchedEffect(failed) { if (failed) overlay = Overlay.NONE }
    // The controls step aside after a few seconds without a key press, unless playback is paused.
    LaunchedEffect(overlay, activity, ui.playing) {
        if (overlay == Overlay.HUD && ui.playing) {
            delay(HUD_TIMEOUT_MS)
            overlay = Overlay.NONE
        }
    }
    LaunchedEffect(ui.tuneCount) {
        if (ui.tuneCount > 0) {
            bannerVisible = true
            delay(BANNER_MS)
            bannerVisible = false
        }
    }
    LaunchedEffect(overlay, focusRequest) {
        if (overlay == Overlay.HUD) {
            when (hudFocus) {
                HudFocus.PRIMARY -> primaryFocus
                HudFocus.SEEK -> seekFocus
                HudFocus.SKIP -> skipFocus
                HudFocus.TRACKS -> tracksFocus
                HudFocus.QUALITY -> qualityFocus
            }.requestFocusSafely()
        }
    }
    // A detected intro puts its button under the viewer's thumb without any navigation.
    LaunchedEffect(detectedIntro, overlay) {
        if (detectedIntro && overlay == Overlay.NONE) skipFocus.requestFocusSafely()
    }
    val skipVisible = ui.skipOffer != SkipIntroOffer.None && !failed && overlay != Overlay.TRACKS && overlay != Overlay.QUALITY
    // The prompt is keyed on its segment, not its offer: an estimated offer's target moves with playback.
    // Unanswered for SKIP_PROMPT_MS, it is dismissed for the rest of this playback.
    val skipKey = if (skipVisible) ui.skipOffer.segmentKey else null
    LaunchedEffect(skipKey) {
        if (skipKey != null) {
            delay(SKIP_PROMPT_MS)
            viewModel.dismissSkip(skipKey)
        }
    }
    LaunchedEffect(overlay) {
        if (overlay == Overlay.CHANNELS) {
            viewModel.refreshNowPlaying()
        } else {
            channelsFromBack = false
            epgChannel = null
        }
    }

    val backAction = keys[RemoteKey.BACK]
    BackHandler(
        enabled = overlay != Overlay.NONE || digits.isNotEmpty() ||
            (live && !failed && backAction != KeyAction.EXIT_PLAYER),
    ) {
        when {
            digits.isNotEmpty() -> viewModel.cancelDigits()
            epgChannel != null -> epgChannel = null
            overlay == Overlay.TRACKS -> showHud(HudFocus.TRACKS)
            overlay == Overlay.QUALITY -> showHud(HudFocus.QUALITY)
            overlay == Overlay.CHANNELS && channelsFromBack -> onExit()
            overlay != Overlay.NONE -> overlay = Overlay.NONE
            backAction == KeyAction.CHANNEL_LIST_THEN_EXIT -> {
                overlay = Overlay.CHANNELS
                channelsFromBack = true
            }
            backAction == KeyAction.LAST_CHANNEL -> {
                // Back twice in quick succession still leaves, so the player can always be closed.
                val now = SystemClock.uptimeMillis()
                val again = now - lastBackAtMs <= DOUBLE_BACK_MS
                lastBackAtMs = now
                if (again || !viewModel.tunePrevious()) onExit()
            }
            else -> onExit()
        }
    }

    RemoteKeyHandler(
        onKeyUp = { keyCode ->
            // A short press of OK acts on release, once it is known not to be a long one.
            if (RemoteKeys.isSelect(keyCode) && okPress.onUp()) {
                perform(keys[RemoteKey.OK_SHORT], firstPress = true, scrubTick = true)
            }
        },
    ) { keyCode, repeatCount ->
        activity++
        val firstPress = repeatCount == 0
        // A held key repeats some twenty times a second; scrubbing acts on every fourth repeat.
        val scrubTick = repeatCount % 4 == 0
        val digit = RemoteKeys.digitOf(keyCode)
        when {
            // Digits build a channel number in every live state.
            digit != null && live -> {
                if (firstPress) viewModel.onDigit(digit)
                true
            }
            (keyCode == KeyEvent.KEYCODE_CHANNEL_UP || keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN) && live -> {
                val up = keyCode == KeyEvent.KEYCODE_CHANNEL_UP
                when (keys[RemoteKey.CHANNEL_KEYS]) {
                    KeyAction.CHANNEL_KEYS_SEEK -> {
                        if (scrubTick) viewModel.seekBy(if (up) MEDIA_KEY_SEEK_MS else -MEDIA_KEY_SEEK_MS)
                        if (firstPress && overlay == Overlay.NONE && !failed) showHud(HudFocus.SEEK)
                    }
                    KeyAction.CHANNEL_KEYS_INVERTED ->
                        if (firstPress) viewModel.zap(if (up) ZapDirection.PREVIOUS else ZapDirection.NEXT)
                    else -> if (firstPress) viewModel.zap(if (up) ZapDirection.NEXT else ZapDirection.PREVIOUS)
                }
                true
            }
            keyCode == KeyEvent.KEYCODE_LAST_CHANNEL && live -> {
                if (firstPress) viewModel.tunePrevious()
                true
            }
            keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE && !failed -> {
                if (firstPress) {
                    viewModel.togglePlay()
                    if (overlay == Overlay.NONE) showHud()
                }
                true
            }
            keyCode == KeyEvent.KEYCODE_MEDIA_PLAY && !failed -> {
                viewModel.play()
                true
            }
            keyCode == KeyEvent.KEYCODE_MEDIA_PAUSE && !failed -> {
                viewModel.pause()
                if (overlay == Overlay.NONE) showHud()
                true
            }
            keyCode == KeyEvent.KEYCODE_MEDIA_STOP -> {
                if (firstPress) onExit()
                true
            }
            keyCode == KeyEvent.KEYCODE_MEDIA_REWIND && !failed -> {
                if (scrubTick) viewModel.seekBy(-MEDIA_KEY_SEEK_MS)
                if (overlay == Overlay.NONE) showHud(HudFocus.SEEK)
                true
            }
            keyCode == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD && !failed -> {
                if (scrubTick) viewModel.seekBy(MEDIA_KEY_SEEK_MS)
                if (overlay == Overlay.NONE) showHud(HudFocus.SEEK)
                true
            }
            // Controls or a panel are open: the D-pad belongs to the focus system.
            overlay != Overlay.NONE -> false
            failed -> when {
                // A dead channel must never strand the viewer: zapping still works from the error.
                live && keyCode == KeyEvent.KEYCODE_DPAD_UP -> {
                    if (firstPress) viewModel.zap(ZapDirection.NEXT)
                    true
                }
                live && keyCode == KeyEvent.KEYCODE_DPAD_DOWN -> {
                    if (firstPress) viewModel.zap(ZapDirection.PREVIOUS)
                    true
                }
                else -> false
            }
            live -> when {
                keyCode == KeyEvent.KEYCODE_DPAD_UP -> {
                    perform(keys[RemoteKey.DPAD_UP], firstPress, scrubTick)
                    true
                }
                keyCode == KeyEvent.KEYCODE_DPAD_DOWN -> {
                    perform(keys[RemoteKey.DPAD_DOWN], firstPress, scrubTick)
                    true
                }
                keyCode == KeyEvent.KEYCODE_DPAD_LEFT -> {
                    perform(keys[RemoteKey.DPAD_LEFT], firstPress, scrubTick)
                    true
                }
                keyCode == KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    perform(keys[RemoteKey.DPAD_RIGHT], firstPress, scrubTick)
                    true
                }
                RemoteKeys.isSelect(keyCode) -> {
                    if (firstPress) {
                        okPress.reset()
                        // OK confirms a number being typed; otherwise it starts a short or long press.
                        if (!viewModel.commitDigits()) okPress.onDown(0)
                    } else if (okPress.onDown(repeatCount)) {
                        perform(keys[RemoteKey.OK_LONG], firstPress = true, scrubTick = true)
                    }
                    true
                }
                keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_INFO -> {
                    if (firstPress) showHud()
                    true
                }
                else -> false
            }
            else -> when {
                RemoteKeys.isSelect(keyCode) -> {
                    if (firstPress) {
                        if (detectedIntro) {
                            viewModel.skipIntro()
                        } else {
                            viewModel.togglePlay()
                            showHud()
                        }
                    }
                    true
                }
                keyCode == KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (scrubTick) viewModel.seekBy(-SEEK_STEP_MS)
                    if (firstPress) showHud(HudFocus.SEEK)
                    true
                }
                keyCode == KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (scrubTick) viewModel.seekBy(SEEK_STEP_MS)
                    if (firstPress) showHud(HudFocus.SEEK)
                    true
                }
                keyCode == KeyEvent.KEYCODE_DPAD_UP -> {
                    if (firstPress) showHud(if (ui.skipOffer != SkipIntroOffer.None) HudFocus.SKIP else HudFocus.PRIMARY)
                    true
                }
                keyCode == KeyEvent.KEYCODE_DPAD_DOWN || keyCode == KeyEvent.KEYCODE_MENU ||
                    keyCode == KeyEvent.KEYCODE_INFO -> {
                    if (firstPress) showHud()
                    true
                }
                else -> false
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        VideoSurface(viewModel.player, settings.subtitleAppearance)

        if ((ui.loading || ui.buffering) && !failed) {
            Spinner(Modifier.align(Alignment.Center), size = 60.dp, color = Color.White)
        }

        val clockVisible = live && settings.showLiveClock && digits.isEmpty()
        if (clockVisible) LiveClockOverlay()

        AnimatedVisibility(
            visible = live && !failed && (overlay == Overlay.HUD || (bannerVisible && overlay == Overlay.NONE)),
            enter = fadeIn() + slideInVertically { it / 3 },
            exit = fadeOut() + slideOutVertically { it / 3 },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            LiveBar(
                ui = ui,
                viewModel = viewModel,
                showControls = overlay == Overlay.HUD,
                showHint = keys.customized.isEmpty(),
                primaryFocus = primaryFocus,
                seekFocus = seekFocus,
                tracksFocus = tracksFocus,
                onChannels = { overlay = Overlay.CHANNELS },
                onTracks = { overlay = Overlay.TRACKS },
                onInteraction = { activity++ },
            )
        }

        AnimatedVisibility(
            visible = !live && !failed && overlay == Overlay.HUD,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            PlaybackHud(
                ui = ui,
                viewModel = viewModel,
                primaryFocus = primaryFocus,
                seekFocus = seekFocus,
                tracksFocus = tracksFocus,
                qualityFocus = qualityFocus,
                onTracks = { overlay = Overlay.TRACKS },
                onQuality = { overlay = Overlay.QUALITY },
                // The catch-up was opened from the live player, which is still underneath.
                onBackToLive = onExit,
                onInteraction = { activity++ },
            )
        }

        if (skipVisible) {
            val bottom by animateDpAsState(if (overlay == Overlay.HUD) 178.dp else 60.dp, label = "skip")
            MButton(
                text = stringResource(skipLabel(ui.skipOffer)),
                icon = if (detectedIntro || overlay == Overlay.HUD) Icons.Rounded.SkipNext else Icons.Rounded.KeyboardArrowUp,
                style = if (detectedIntro) ButtonStyle.PRIMARY else ButtonStyle.SUBTLE,
                onClick = viewModel::skipIntro,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 48.dp, bottom = bottom)
                    .focusRequester(skipFocus),
            )
        }

        AnimatedVisibility(
            visible = overlay == Overlay.CHANNELS,
            enter = fadeIn() + slideInHorizontally { -it / 4 },
            exit = fadeOut() + slideOutHorizontally { -it / 4 },
            modifier = Modifier.align(Alignment.CenterStart),
        ) {
            ChannelOverlay(
                viewModel = viewModel,
                currentId = ui.channel?.id,
                epgChannel = epgChannel,
                onOpenEpg = { epgChannel = it },
                onCloseEpg = { epgChannel = null },
                onPick = { channel ->
                    overlay = Overlay.NONE
                    if (channel.id != ui.channel?.id) viewModel.tune(channel)
                },
                onCatchup = { channel, program ->
                    overlay = Overlay.NONE
                    onPlay(PlaybackRequest.Catchup(channel.id, program.startMs, program.endMs, program.title))
                },
                onWatchLive = { channel ->
                    overlay = Overlay.NONE
                    if (channel.id == ui.channel?.id) viewModel.backToLive() else viewModel.tune(channel)
                },
            )
        }

        AnimatedVisibility(
            visible = overlay == Overlay.TRACKS,
            enter = fadeIn() + slideInHorizontally { it / 4 },
            exit = fadeOut() + slideOutHorizontally { it / 4 },
            modifier = Modifier.align(Alignment.CenterEnd),
        ) {
            TrackPanel(
                ui = ui,
                nightMode = settings.nightMode,
                onAudio = viewModel::selectAudioTrack,
                onText = viewModel::selectTextTrack,
                onNightMode = viewModel::setNightMode,
                onNudge = viewModel::nudgeSubtitleOffset,
                onResetOffset = viewModel::resetSubtitleOffset,
                subtitles = settings.subtitleAppearance,
                onSubtitles = viewModel::setSubtitleAppearance,
            )
        }

        AnimatedVisibility(
            visible = overlay == Overlay.QUALITY,
            enter = fadeIn() + slideInHorizontally { it / 4 },
            exit = fadeOut() + slideOutHorizontally { it / 4 },
            modifier = Modifier.align(Alignment.CenterEnd),
        ) {
            QualityPanel(ui.quality) { quality ->
                viewModel.setQuality(quality)
                showHud(HudFocus.QUALITY)
            }
        }

        TopStatus(
            ui = ui,
            digits = digits,
            // In a right-to-left layout the start corner is where the clock sits.
            startInset = if (clockVisible && rtl) 72.dp else 28.dp,
        ) {
            if (live && ui.timeshifted && !failed && overlay != Overlay.HUD) TimeshiftPill(viewModel, ui.playing)
        }

        ui.failure?.let { failure ->
            FailurePanel(failure, live, onRetry = viewModel::retry, onExit = onExit)
        }
    }
}

/**
 * The time of day, pinned to the physical top-right corner in every layout direction and
 * visible whether or not the controls are. Translucent, so it never competes with the picture.
 */
@Composable
private fun BoxScope.LiveClockOverlay() {
    val now by rememberNow()
    Box(
        Modifier
            .align(AbsoluteAlignment.TopRight)
            .absolutePadding(top = 28.dp, right = 48.dp)
            .clip(PillShape)
            .background(Color.Black.copy(alpha = 0.4f))
            .padding(horizontal = 12.dp, vertical = 5.dp),
    ) {
        Text(
            TimeText.clock(now),
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White.copy(alpha = 0.85f),
            maxLines = 1,
        )
    }
}

/** How far behind live the channel is, shown while the controls are hidden. */
@Composable
private fun TimeshiftPill(viewModel: PlayerViewModel, playing: Boolean) {
    val clock by viewModel.liveClock.collectAsStateWithLifecycle()
    Row(
        modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.6f))
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            if (playing) Icons.Rounded.History else Icons.Rounded.Pause,
            contentDescription = null,
            tint = Palette.Accent,
            modifier = Modifier.size(14.dp),
        )
        Text(Timeshift.offsetLabel(clock.behindMs), style = Type.Overline, color = Color.White)
    }
}
@Composable
private fun VideoSurface(player: ExoPlayer, subtitles: SubtitleAppearance) {
    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { context ->
            PlayerView(context).apply {
                layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                // All controls are drawn in Compose; this view only shows video and subtitles.
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                setShutterBackgroundColor(android.graphics.Color.BLACK)
                keepScreenOn = true
                isFocusable = false
                isFocusableInTouchMode = false
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                this.player = player
            }
        },
        update = { view ->
            if (view.player !== player) view.player = player
            view.subtitleView?.applyAppearance(subtitles)
        },
        onRelease = { view -> view.player = null },
    )
}

/** Typed channel digits, transient notices and the time shift position, along the top edge. */
@Composable
private fun BoxScope.TopStatus(
    ui: PlayerUiState,
    digits: String,
    startInset: Dp,
    timeshift: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier.align(Alignment.TopStart).padding(start = 48.dp, top = startInset),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        timeshift()
    }
    if (digits.isNotEmpty()) {
        Column(
            modifier = Modifier.align(Alignment.TopEnd).padding(end = 48.dp, top = 28.dp)
                .clip(RoundedCornerShape(16.dp)).background(PanelColor).padding(horizontal = 26.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringResource(R.string.player_channel_entry), style = Type.Overline, color = Palette.Accent)
            Text(digits, style = Type.Display, color = Color.White, fontWeight = FontWeight.Bold)
        }
    }
    val notice = ui.notice
    if (notice != null) {
        val text = when (notice) {
            is PlayerNotice.ChannelNotFound -> stringResource(R.string.player_channel_not_found, notice.number)
            PlayerNotice.RecordingStarted -> stringResource(R.string.player_recording_started)
            PlayerNotice.RecordingStopped -> stringResource(R.string.player_recording_stopped)
            PlayerNotice.FavoriteAdded -> stringResource(R.string.player_favorite_added)
            PlayerNotice.FavoriteRemoved -> stringResource(R.string.player_favorite_removed)
            PlayerNotice.SwitchedToTranscoding -> stringResource(R.string.player_transcoding_notice)
            PlayerNotice.TimeshiftUnavailable -> stringResource(R.string.player_timeshift_unavailable)
        }
        Box(
            Modifier.align(Alignment.TopCenter).padding(top = 28.dp)
                .clip(RoundedCornerShape(50)).background(PanelColor).padding(horizontal = 24.dp, vertical = 12.dp),
        ) {
            Text(text, style = Type.Label, color = Color.White)
        }
    }
}

/** The live channel banner. It appears alone after a zap, and with buttons when the controls are open. */
@Composable
private fun LiveBar(
    ui: PlayerUiState,
    viewModel: PlayerViewModel,
    showControls: Boolean,
    showHint: Boolean,
    primaryFocus: FocusRequester,
    seekFocus: FocusRequester,
    tracksFocus: FocusRequester,
    onChannels: () -> Unit,
    onTracks: () -> Unit,
    onInteraction: () -> Unit,
) {
    val channel = ui.channel ?: return
    val now by rememberNow(15_000)
    val program = ui.nowNext?.now
    val next = ui.nowNext?.next
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(0f to Color.Transparent, 0.45f to Color.Black.copy(alpha = 0.8f), 1f to Color.Black.copy(alpha = 0.96f)))
            .padding(start = 48.dp, end = 48.dp, top = 56.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            ChannelLogo(channel.logoUrl, channel.name, width = 104.dp, height = 70.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(channel.number.toString(), style = Type.Headline, color = Palette.Accent, maxLines = 1)
                    Text(
                        channel.name,
                        style = Type.Headline,
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (channel.isFavorite) Icon(Icons.Rounded.Star, null, tint = Palette.Accent, modifier = Modifier.size(22.dp))
                    if (ui.recording != null) {
                        Row(
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).background(Color.Black.copy(alpha = 0.6f))
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(Icons.Rounded.FiberManualRecord, contentDescription = null, tint = Palette.Live, modifier = Modifier.size(14.dp))
                            Text(stringResource(R.string.badge_rec), style = Type.Overline, color = Color.White)
                        }
                    }
                }
                if (program != null) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Badge(stringResource(R.string.badge_now), Palette.Live)
                        Text(
                            program.title,
                            style = Type.Title,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Text(TimeText.range(program.startMs, program.endMs), style = Type.Label, color = Palette.TextDim, maxLines = 1)
                    }
                    ProgressLine(program.progressAt(now), Modifier.fillMaxWidth(0.7f).padding(vertical = 3.dp))
                } else {
                    Text(stringResource(R.string.epg_no_information), style = Type.Body, color = Palette.TextDim)
                }
                if (next != null) {
                    Text(
                        stringResource(R.string.player_next, next.title, TimeText.clock(next.startMs)),
                        style = Type.Caption,
                        color = Palette.TextDim,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Text(TimeText.clock(now), style = Type.Headline, color = Color.White, maxLines = 1)
        }
        if (showControls) {
            // Broadcast time runs left to right in every language, like the transport of a film.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                LiveSeekBar(viewModel, ui, seekFocus) { delta ->
                    onInteraction()
                    viewModel.seekBy(delta)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                MIconButton(
                    icon = if (ui.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(if (ui.playing) R.string.player_pause else R.string.action_play),
                    onClick = viewModel::togglePlay,
                )
                if (ui.timeshifted) {
                    MButton(
                        text = stringResource(R.string.player_back_to_live),
                        icon = Icons.Rounded.SkipNext,
                        style = ButtonStyle.PRIMARY,
                        onClick = viewModel::backToLive,
                    )
                }
                MButton(
                    stringResource(R.string.player_channels),
                    onChannels,
                    Modifier.focusRequester(primaryFocus),
                    Icons.AutoMirrored.Rounded.ViewList,
                )
                // One button whose label flips, so focus stays on it when it is pressed.
                MButton(
                    text = stringResource(if (ui.recording == null) R.string.action_record else R.string.action_stop_recording),
                    icon = if (ui.recording == null) Icons.Rounded.FiberManualRecord else Icons.Rounded.Stop,
                    style = if (ui.recording == null) ButtonStyle.SECONDARY else ButtonStyle.DANGER,
                    onClick = viewModel::toggleRecording,
                )
                MButton(
                    text = stringResource(if (channel.isFavorite) R.string.player_remove_favorite else R.string.player_add_favorite),
                    icon = if (channel.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                    onClick = viewModel::toggleFavorite,
                )
                MButton(
                    stringResource(R.string.player_tracks),
                    onTracks,
                    Modifier.focusRequester(tracksFocus),
                    Icons.Rounded.Subtitles,
                )
            }
        } else if (showHint) {
            Text(stringResource(R.string.player_live_hint), style = Type.Caption, color = Palette.TextFaint, maxLines = 1)
        }
    }
}

/**
 * The live channel's place in the broadcast: a bar ending at (or, inside a programme, passing
 * through) the live edge, with the playhead wherever the viewer has rewound or paused to. It is
 * a focus stop of its own; Left and Right move through time while it has focus.
 */
@Composable
private fun LiveSeekBar(
    viewModel: PlayerViewModel,
    ui: PlayerUiState,
    focusRequester: FocusRequester,
    onSeekBy: (Long) -> Unit,
) {
    val clock by viewModel.liveClock.collectAsStateWithLifecycle()
    val program = ui.nowNext?.now
    val timeline = Timeshift.timeline(clock.nowMs, clock.behindMs, program?.startMs, program?.endMs)
    var focused by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(TimeText.clock(timeline.startMs), style = Type.Label, color = Palette.TextDim, maxLines = 1)
        Box(
            modifier = Modifier
                .weight(1f)
                .height(32.dp)
                .focusRequester(focusRequester)
                .onFocusChanged { focused = it.isFocused }
                .onKeyEvent { event ->
                    val forward = event.key == Key.DirectionRight
                    if (!forward && event.key != Key.DirectionLeft) return@onKeyEvent false
                    val repeat = event.nativeKeyEvent.repeatCount
                    if (event.type == KeyEventType.KeyDown && repeat % 4 == 0) {
                        val step = SEEK_STEP_MS * (1 + repeat / 12).coerceAtMost(6)
                        onSeekBy(if (forward) step else -step)
                    }
                    true
                }
                .focusable(ui.seekable),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val thickness = (if (focused) 10.dp else 5.dp).toPx()
                val top = (size.height - thickness) / 2f
                val radius = CornerRadius(thickness / 2f)
                val liveX = size.width * timeline.liveFraction
                val playheadX = size.width * timeline.playheadFraction
                drawRoundRect(Color.White.copy(alpha = 0.22f), Offset(0f, top), Size(size.width, thickness), radius)
                // What has aired so far can be rewound into; what lies past the live edge cannot.
                drawRoundRect(Color.White.copy(alpha = 0.4f), Offset(0f, top), Size(liveX, thickness), radius)
                drawRoundRect(Palette.Accent, Offset(0f, top), Size(playheadX, thickness), radius)
                drawCircle(Palette.Live, 6.dp.toPx(), Offset(liveX, size.height / 2f))
                if (focused) {
                    val center = Offset(playheadX, size.height / 2f)
                    drawCircle(Palette.Accent, 15.dp.toPx(), center)
                    drawCircle(Color.White, 11.dp.toPx(), center)
                }
            }
        }
        Text(TimeText.clock(timeline.endMs), style = Type.Label, color = Palette.TextDim, maxLines = 1)
        Box(Modifier.widthIn(min = 76.dp), contentAlignment = Alignment.Center) {
            if (ui.timeshifted) {
                Text(
                    Timeshift.offsetLabel(clock.behindMs),
                    style = Type.Label,
                    color = Palette.Accent,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            } else {
                Badge(stringResource(R.string.badge_live), Palette.Live)
            }
        }
    }
}

/** Title, seek bar and transport buttons for anything that is not a live channel. */
@Composable
private fun PlaybackHud(
    ui: PlayerUiState,
    viewModel: PlayerViewModel,
    primaryFocus: FocusRequester,
    seekFocus: FocusRequester,
    tracksFocus: FocusRequester,
    qualityFocus: FocusRequester,
    onTracks: () -> Unit,
    onQuality: () -> Unit,
    onBackToLive: () -> Unit,
    onInteraction: () -> Unit,
) {
    val clock by viewModel.playbackClock.collectAsStateWithLifecycle()
    val locale = currentLocale()
    Box(Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.85f), Color.Transparent)))
                .padding(start = 48.dp, end = 48.dp, top = 28.dp, bottom = 56.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(ui.title, style = Type.Headline, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val media = ui.media
            val subtitle = when {
                media != null && media.type == MediaType.EPISODE -> episodeLabel(media)
                media != null -> media.year?.toString()
                ui.kind == PlayerKind.CATCHUP -> listOfNotNull(
                    ui.channel?.name,
                    stringResource(R.string.player_catchup),
                    TimeText.date(ui.catchupStartMs, locale),
                    TimeText.range(ui.catchupStartMs, ui.catchupEndMs),
                ).joinToString("  ·  ")
                ui.kind == PlayerKind.RECORDING -> listOfNotNull(
                    ui.recording?.channelName,
                    stringResource(R.string.player_recording),
                    ui.recording?.let { TimeText.date(it.startMs, locale) },
                ).joinToString("  ·  ")
                else -> null
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!subtitle.isNullOrBlank()) {
                    Text(subtitle, style = Type.Body, color = Palette.TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                if (ui.transcoding) Badge(stringResource(R.string.badge_transcoding), Palette.SurfaceBright)
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.92f))))
                .padding(start = 48.dp, end = 48.dp, top = 64.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Media time runs left to right in every language, so the transport is never mirrored.
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                SeekBar(clock, ui.seekable, seekFocus) { delta ->
                    onInteraction()
                    viewModel.seekBy(delta)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    MIconButton(Icons.Rounded.Replay10, stringResource(R.string.player_rewind), { viewModel.seekBy(-SEEK_STEP_MS) })
                    MIconButton(
                        icon = if (ui.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(if (ui.playing) R.string.player_pause else R.string.action_play),
                        onClick = viewModel::togglePlay,
                        size = 64.dp,
                        modifier = Modifier.focusRequester(primaryFocus),
                    )
                    MIconButton(Icons.Rounded.Forward10, stringResource(R.string.player_forward), { viewModel.seekBy(SEEK_STEP_MS) })
                    Spacer(Modifier.width(18.dp))
                    if (ui.seekable) {
                        ActionIconButton(
                            icon = Icons.Rounded.RestartAlt,
                            label = stringResource(R.string.action_play_from_start),
                            onClick = viewModel::restart,
                        )
                    }
                    ActionIconButton(
                        icon = Icons.Rounded.Subtitles,
                        label = stringResource(R.string.player_tracks),
                        onClick = onTracks,
                        modifier = Modifier.focusRequester(tracksFocus),
                    )
                    if (ui.kind == PlayerKind.VOD) {
                        ActionIconButton(
                            icon = Icons.Rounded.HighQuality,
                            label = stringResource(R.string.player_quality_value, stringResource(qualityLabel(ui.quality))),
                            onClick = onQuality,
                            modifier = Modifier.focusRequester(qualityFocus),
                        )
                        ActionIconButton(
                            icon = Icons.Rounded.OpenInNew,
                            label = stringResource(R.string.action_open_external),
                            onClick = viewModel::openInExternalPlayer,
                        )
                    }
                    if (ui.hasNextEpisode) {
                        ActionIconButton(
                            icon = Icons.Rounded.SkipNext,
                            label = stringResource(R.string.player_next_episode),
                            onClick = viewModel::playNextEpisode,
                        )
                    }
                    if (ui.kind == PlayerKind.CATCHUP) {
                        ActionIconButton(
                            icon = Icons.Rounded.LiveTv,
                            label = stringResource(R.string.player_back_to_live),
                            onClick = onBackToLive,
                        )
                    }
                }
            }
        }
    }
}

/**
 * A compact round control for the action row. Its label appears under it while it holds D-pad focus, so the
 * remote's position is always named. The label is laid out outside the button and takes no room in the row.
 */
@Composable
private fun ActionIconButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var focused by remember { mutableStateOf(false) }
    Box(Modifier.size(ActionButtonSize).onFocusChanged { focused = it.hasFocus }) {
        MIconButton(icon, label, onClick, modifier = modifier, size = ActionButtonSize)
        if (focused) {
            Text(
                label,
                style = Type.Label,
                color = Color.White,
                maxLines = 1,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = ActionButtonSize + 4.dp)
                    .wrapContentWidth(unbounded = true)
                    .clip(PillShape)
                    .background(PanelColor)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }
    }
}

private fun skipLabel(offer: SkipIntroOffer): Int =
    if (offer is SkipIntroOffer.Detected && offer.kind == SkipKind.RECAP) R.string.skip_recap else R.string.skip_intro

/**
 * The seek bar is a focus stop of its own. While it has focus, Left and Right scrub, taking
 * bigger steps the longer the key is held.
 */
@Composable
private fun SeekBar(clock: PlaybackClock, seekable: Boolean, focusRequester: FocusRequester, onSeekBy: (Long) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            TimeText.position(clock.positionMs),
            style = Type.Label,
            color = Color.White,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.Medium,
            textAlign = TextAlign.End,
            maxLines = 1,
            modifier = Modifier.widthIn(min = 64.dp),
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(32.dp)
                .focusRequester(focusRequester)
                .onFocusChanged { focused = it.isFocused }
                .onKeyEvent { event ->
                    val forward = event.key == Key.DirectionRight
                    if (!forward && event.key != Key.DirectionLeft) return@onKeyEvent false
                    val repeat = event.nativeKeyEvent.repeatCount
                    if (event.type == KeyEventType.KeyDown && repeat % 4 == 0) {
                        val step = SEEK_STEP_MS * (1 + repeat / 12).coerceAtMost(6)
                        onSeekBy(if (forward) step else -step)
                    }
                    true
                }
                .focusable(seekable),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val thickness = (if (focused) 10.dp else 5.dp).toPx()
                val top = (size.height - thickness) / 2f
                val radius = CornerRadius(thickness / 2f)
                val duration = clock.durationMs.coerceAtLeast(1L).toFloat()
                val played = if (clock.durationMs > 0) (clock.positionMs / duration).coerceIn(0f, 1f) else 0f
                val buffered = if (clock.durationMs > 0) (clock.bufferedMs / duration).coerceIn(0f, 1f) else 0f
                drawRoundRect(Color.White.copy(alpha = 0.22f), Offset(0f, top), Size(size.width, thickness), radius)
                drawRoundRect(Color.White.copy(alpha = 0.4f), Offset(0f, top), Size(size.width * buffered, thickness), radius)
                drawRoundRect(Palette.Accent, Offset(0f, top), Size(size.width * played, thickness), radius)
                if (focused) {
                    val center = Offset(size.width * played, size.height / 2f)
                    drawCircle(Palette.Accent, 15.dp.toPx(), center)
                    drawCircle(Color.White, 11.dp.toPx(), center)
                }
            }
        }
        Text(
            if (clock.durationMs > 0) TimeText.position(clock.durationMs) else "--:--",
            style = Type.Label,
            color = Palette.TextDim,
            maxLines = 1,
            modifier = Modifier.widthIn(min = 64.dp),
        )
    }
}

/**
 * The quick channel list, anchored to the start edge, opened with OK while watching. Pressing
 * towards the content opens the highlighted channel's schedule in a panel beside the list; Back
 * or pressing towards the list closes it and returns focus to that channel.
 */
@Composable
private fun ChannelOverlay(
    viewModel: PlayerViewModel,
    currentId: String?,
    epgChannel: Channel?,
    onOpenEpg: (Channel) -> Unit,
    onCloseEpg: () -> Unit,
    onPick: (Channel) -> Unit,
    onCatchup: (Channel, EpgProgram) -> Unit,
    onWatchLive: (Channel) -> Unit,
) {
    val channels by viewModel.channels.collectAsStateWithLifecycle()
    val nowPlaying by viewModel.nowPlaying.collectAsStateWithLifecycle()
    val now by rememberNow()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val towardsSchedule = if (rtl) Key.DirectionLeft else Key.DirectionRight
    val currentIndex = remember(channels, currentId) { channels.indexOfFirst { it.id == currentId } }
    val focusIndex = currentIndex.coerceAtLeast(0)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (focusIndex - 3).coerceAtLeast(0))
    val rowFocus = remember { HashMap<String, FocusRequester>() }
    fun rowRequester(id: String): FocusRequester = rowFocus.getOrPut(id) { FocusRequester() }
    val epgPanelFocus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    var epgOwnerId by remember { mutableStateOf<String?>(null) }
    var shownEpg by remember { mutableStateOf<Channel?>(null) }

    LaunchedEffect(channels.isEmpty()) {
        if (channels.isNotEmpty()) channels.getOrNull(focusIndex)?.let { rowRequester(it.id).requestFocusSafely() }
    }
    LaunchedEffect(epgChannel) {
        if (epgChannel != null) {
            epgOwnerId = epgChannel.id
            shownEpg = epgChannel
        } else {
            epgOwnerId?.let { rowRequester(it).requestFocusSafely() }
        }
    }

    Row(Modifier.fillMaxHeight()) {
        Column(
            modifier = Modifier.fillMaxHeight().width(480.dp).background(PanelColor).padding(top = 28.dp),
        ) {
            Text(
                stringResource(R.string.player_channels),
                style = Type.Headline,
                color = Color.White,
                modifier = Modifier.padding(start = 36.dp, end = 20.dp, bottom = 12.dp),
            )
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 28.dp, end = 14.dp, bottom = 28.dp, top = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(channels, key = { it.id }) { channel ->
                    ListRow(
                        onClick = { onPick(channel) },
                        selected = channel.id == currentId,
                        modifier = Modifier
                            .focusRequester(rowRequester(channel.id))
                            .onKeyEvent { event ->
                                if (event.type == KeyEventType.KeyDown && event.key == towardsSchedule) {
                                    // Already open: focus is still on the list, so move it into the schedule.
                                    if (epgChannel != null) {
                                        scope.launch { epgPanelFocus.requestFocusSafely() }
                                    } else {
                                        onOpenEpg(channel)
                                    }
                                    true
                                } else {
                                    false
                                }
                            },
                    ) {
                        ChannelRowContent(channel, nowPlaying[channel.id], now)
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = epgChannel != null,
            enter = fadeIn(),
            exit = fadeOut(),
        ) {
            shownEpg?.let { channel ->
                VerticalEpgPanel(
                    channel = channel,
                    focusRequester = epgPanelFocus,
                    onCatchup = { onCatchup(channel, it) },
                    onWatchLive = { onWatchLive(channel) },
                    onLeave = onCloseEpg,
                )
            }
        }
    }
}

@Composable
private fun TrackPanel(
    ui: PlayerUiState,
    nightMode: Boolean,
    onAudio: (String) -> Unit,
    onText: (String?) -> Unit,
    onNightMode: (Boolean) -> Unit,
    onNudge: (Long) -> Unit,
    onResetOffset: () -> Unit,
    subtitles: SubtitleAppearance,
    onSubtitles: (SubtitleAppearance) -> Unit,
) {
    val subtitlesOff = ui.textTracks.none { it.selected }
    // Focus opens on the audio track in use, or on "Off" when the stream has a single soundtrack.
    val focusKey = ui.audioTracks.firstOrNull { it.selected }?.key ?: ui.audioTracks.firstOrNull()?.key
    val focusGate = remember { FocusGate() }
    Column(Modifier.fillMaxHeight().width(440.dp).background(PanelColor).padding(top = 28.dp)) {
        Text(
            stringResource(R.string.player_tracks),
            style = Type.Headline,
            color = Color.White,
            modifier = Modifier.padding(start = 28.dp, end = 36.dp, bottom = 8.dp),
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 14.dp, end = 28.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            item(key = "audio-header") {
                SectionLabel(stringResource(R.string.player_audio), Modifier.padding(start = 14.dp, top = 10.dp, bottom = 4.dp))
            }
            if (ui.audioTracks.isEmpty()) {
                item(key = "audio-none") {
                    Text(stringResource(R.string.player_no_audio_tracks), style = Type.Body, color = Palette.TextDim, modifier = Modifier.padding(14.dp))
                }
            }
            items(ui.audioTracks, key = { "audio-${it.key}" }) { track ->
                TrackRow(trackLabel(track), track.detail, track.selected, { onAudio(track.key) }, Modifier.initialFocus(enabled = track.key == focusKey, gate = focusGate))
            }
            item(key = "night-mode") {
                TrackRow(stringResource(R.string.player_night_mode), null, nightMode, { onNightMode(!nightMode) })
            }
            item(key = "text-header") {
                SectionLabel(stringResource(R.string.player_subtitles), Modifier.padding(start = 14.dp, top = 18.dp, bottom = 4.dp))
            }
            item(key = "text-off") {
                TrackRow(stringResource(R.string.player_subtitles_off), null, subtitlesOff, { onText(null) }, Modifier.initialFocus(enabled = focusKey == null, gate = focusGate))
            }
            items(ui.textTracks, key = { "text-${it.key}" }) { track ->
                TrackRow(trackLabel(track), track.detail, track.selected, { onText(track.key) })
            }
            item(key = "text-sync") {
                SubtitleSyncRow(ui.subtitleOffsetMs, onNudge, onResetOffset)
            }
            item(key = "style-header") {
                SectionLabel(stringResource(R.string.subtitle_style), Modifier.padding(start = 14.dp, top = 18.dp, bottom = 4.dp))
            }
            item(key = "style-size") {
                TrackRow(
                    stringResource(R.string.subtitle_size),
                    stringResource(subtitleSizeLabel(subtitles.size)),
                    false,
                    { onSubtitles(subtitles.copy(size = subtitles.size.next())) },
                )
            }
            item(key = "style-background") {
                TrackRow(
                    stringResource(R.string.subtitle_background),
                    stringResource(subtitleBackgroundLabel(subtitles.background)),
                    false,
                    { onSubtitles(subtitles.copy(background = subtitles.background.next())) },
                )
            }
            item(key = "style-edge") {
                TrackRow(
                    stringResource(R.string.subtitle_edge),
                    stringResource(subtitleEdgeLabel(subtitles.edge)),
                    false,
                    { onSubtitles(subtitles.copy(edge = subtitles.edge.next())) },
                )
            }
            item(key = "style-color") {
                TrackRow(
                    stringResource(R.string.subtitle_color),
                    stringResource(subtitleColorLabel(subtitles.color)),
                    false,
                    { onSubtitles(subtitles.copy(color = subtitles.color.next())) },
                )
            }
            item(key = "style-preview") {
                SubtitlePreview(subtitles, Modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 8.dp))
            }
        }
    }
}

/** Shifts the subtitles in steps; the centre button returns them to the timing in the file. */
@Composable
private fun SubtitleSyncRow(offsetMs: Long, onNudge: (Long) -> Unit, onReset: () -> Unit) {
    Column(Modifier.padding(start = 14.dp, top = 12.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(stringResource(R.string.player_subtitle_sync, SubtitleSync.label(offsetMs)), style = Type.Body, color = Color.White)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MButton("-0.5s", { onNudge(-SubtitleSync.STEP_MS) })
            MButton("0.0s", onReset)
            MButton("+0.5s", { onNudge(SubtitleSync.STEP_MS) })
        }
    }
}

fun qualityLabel(quality: VideoQuality): Int = when (quality) {
    VideoQuality.AUTO -> R.string.quality_auto
    VideoQuality.P1080_20M -> R.string.quality_1080p_20
    VideoQuality.P1080_8M -> R.string.quality_1080p_8
    VideoQuality.P720_4M -> R.string.quality_720p_4
    VideoQuality.P480_1_5M -> R.string.quality_480p_1_5
}

/** The Jellyfin streaming quality. Picking one reloads the stream at the current position. */
@Composable
private fun QualityPanel(selected: VideoQuality, onPick: (VideoQuality) -> Unit) {
    val focusGate = remember { FocusGate() }
    Column(Modifier.fillMaxHeight().width(440.dp).background(PanelColor).padding(top = 28.dp)) {
        Text(
            stringResource(R.string.player_quality),
            style = Type.Headline,
            color = Color.White,
            modifier = Modifier.padding(start = 28.dp, end = 36.dp, bottom = 8.dp),
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 14.dp, end = 28.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(VideoQuality.entries, key = { it.name }) { quality ->
                TrackRow(
                    label = stringResource(qualityLabel(quality)),
                    detail = null,
                    selected = quality == selected,
                    onClick = { onPick(quality) },
                    modifier = Modifier.initialFocus(enabled = quality == selected, gate = focusGate),
                )
            }
        }
    }
}

@Composable
private fun trackLabel(track: TrackOption): String {
    val locale = currentLocale()
    val language = track.language?.let { code ->
        Locale.forLanguageTag(code).getDisplayLanguage(locale).takeIf { it.isNotBlank() } ?: code
    }
    return when {
        track.name != null && language != null && !track.name.contains(language, ignoreCase = true) -> "${track.name} ($language)"
        track.name != null -> track.name
        language != null -> language
        else -> stringResource(R.string.player_track_number, track.ordinal)
    }
}

@Composable
private fun TrackRow(label: String, detail: String?, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    ListRow(onClick, modifier, selected = selected) {
        Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) {
            if (selected) Icon(Icons.Rounded.Check, contentDescription = stringResource(R.string.track_selected), modifier = Modifier.size(22.dp))
        }
        Text(label, style = Type.Body, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (detail != null) Text(detail, style = Type.Caption, color = dimContent(), maxLines = 1)
    }
}

@Composable
private fun BoxScope.FailurePanel(failure: PlayerFailure, live: Boolean, onRetry: () -> Unit, onExit: () -> Unit) {
    val context = LocalContext.current
    Column(
        modifier = Modifier
            .align(Alignment.Center)
            .widthIn(max = 560.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(PanelColor)
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = Palette.Accent, modifier = Modifier.size(48.dp))
        Text(stringResource(R.string.player_error_title), style = Type.Headline, color = Color.White, textAlign = TextAlign.Center)
        val message = failure.error?.let { context.errorText(it) } ?: stringResource(
            when (failure.problem) {
                PlayerProblem.NOT_FOUND -> R.string.player_error_not_found
                PlayerProblem.STREAM_UNAVAILABLE -> R.string.player_error_stream
                PlayerProblem.PLAYBACK_FAILED -> R.string.player_error_playback
            },
        )
        Text(message, style = Type.Body, color = Palette.TextDim, textAlign = TextAlign.Center)
        if (live) {
            Text(stringResource(R.string.player_error_zap_hint), style = Type.Caption, color = Palette.TextFaint, textAlign = TextAlign.Center)
        }
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            MButton(stringResource(R.string.action_retry), onRetry, Modifier.initialFocus(), style = ButtonStyle.PRIMARY)
            MButton(stringResource(R.string.action_back), onExit)
        }
    }
}
