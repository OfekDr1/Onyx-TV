package com.meridian.tv.ui.components

import android.content.Context
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.Text
import com.meridian.tv.R
import com.meridian.tv.player.openTrailer
import com.meridian.tv.player.youtubeVideoKey
import com.meridian.tv.ui.theme.Type

/**
 * The trailer an overlay is showing, and the button that opened it. Closing the overlay gives
 * focus back to that button.
 */
class TrailerOverlay internal constructor(
    val url: MutableState<String?>,
    val buttonFocus: FocusRequester,
    private val returnFocus: MutableState<Boolean>,
) {
    /** Plays a YouTube trailer in the overlay. Any other link opens in the TV's own app for it. */
    fun play(context: Context, trailerUrl: String) {
        if (youtubeVideoKey(trailerUrl) != null) url.value = trailerUrl else context.openTrailer(trailerUrl)
    }

    fun close() {
        url.value = null
        returnFocus.value = true
    }
}

@Composable
fun rememberTrailerOverlay(): TrailerOverlay {
    val url = rememberSaveable { mutableStateOf<String?>(null) }
    val returnFocus = rememberSaveable { mutableStateOf(false) }
    val buttonFocus = remember { FocusRequester() }
    LaunchedEffect(returnFocus.value) {
        if (returnFocus.value) {
            buttonFocus.requestFocusSafely()
            returnFocus.value = false
        }
    }
    return remember { TrailerOverlay(url, buttonFocus, returnFocus) }
}

/**
 * A full-screen dark overlay that plays a YouTube trailer straight away. Back and Close dismiss it.
 * "Open in YouTube" is the fallback for a video that refuses to embed.
 */
@Composable
fun TrailerOverlayDialog(title: String, trailerUrl: String, onClose: () -> Unit) {
    val context = LocalContext.current
    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
        ),
    ) {
        BackHandler(onBack = onClose)
        Column(Modifier.fillMaxSize().background(Color.Black)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    title,
                    style = Type.Title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                MButton(
                    text = stringResource(R.string.trailer_open_youtube),
                    icon = Icons.AutoMirrored.Rounded.OpenInNew,
                    onClick = { context.openTrailer(trailerUrl) },
                )
                MButton(
                    text = stringResource(R.string.trailer_close),
                    icon = Icons.Rounded.Close,
                    style = ButtonStyle.PRIMARY,
                    onClick = onClose,
                    modifier = Modifier.initialFocus(),
                )
            }
            youtubeVideoKey(trailerUrl)?.let { key ->
                YouTubePlayer(key, Modifier.weight(1f))
            }
        }
    }
}

/**
 * The embed page in a WebView. YouTube refuses a bare embed URL in a WebView (Error 152-4), so the
 * player is an iframe inside a page that claims to come from YouTube, with a desktop browser agent.
 * The page is not focusable, so the D-pad stays on the overlay's buttons.
 */
@Composable
private fun YouTubePlayer(videoKey: String, modifier: Modifier) {
    val context = LocalContext.current
    val webView = remember(videoKey) {
        WebView(context).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            isFocusable = false
            isFocusableInTouchMode = false
            webViewClient = WebViewClient()
            webChromeClient = WebChromeClient()
            settings.apply {
                userAgentString = DESKTOP_CHROME_USER_AGENT
                javaScriptEnabled = true
                domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = false
            }
            loadDataWithBaseURL(
                "https://www.youtube.com",
                youtubePlayerHtml(videoKey),
                "text/html",
                "UTF-8",
                "https://www.youtube.com",
            )
        }
    }
    DisposableEffect(webView) {
        onDispose {
            webView.stopLoading()
            webView.destroy()
        }
    }
    AndroidView(factory = { webView }, modifier = modifier)
}

private const val DESKTOP_CHROME_USER_AGENT =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

/** A full-viewport page holding the YouTube player iframe for [videoKey]. */
private fun youtubePlayerHtml(videoKey: String): String = """
    <!DOCTYPE html>
    <html>
    <head>
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <style>html, body { margin: 0; height: 100%; background: #000; overflow: hidden; }
    iframe { position: absolute; top: 0; left: 0; width: 100%; height: 100%; border: 0; }</style>
    </head>
    <body>
    <iframe src="https://www.youtube.com/embed/$videoKey?autoplay=1&playsinline=1&rel=0&modestbranding=1&origin=https://www.youtube.com" frameborder="0" allow="autoplay; encrypted-media; fullscreen" allowfullscreen></iframe>
    </body>
    </html>
    """.trimIndent()
