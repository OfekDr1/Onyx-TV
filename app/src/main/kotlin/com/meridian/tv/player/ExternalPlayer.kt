package com.meridian.tv.player

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.meridian.tv.R

/**
 * Hands a stream to another video app, such as VLC. Returns false, with a notice, when no app
 * on the device can open it, so the caller can carry on with the built-in player.
 */
fun Context.openInExternalPlayer(url: String, title: String): Boolean {
    val intent = Intent(Intent.ACTION_VIEW)
        .setDataAndType(Uri.parse(url), "video/*")
        .putExtra("title", title)
    return try {
        startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, R.string.external_player_missing, Toast.LENGTH_LONG).show()
        false
    }
}

/** Opens a web trailer, such as a YouTube page, in whatever app the TV has for it. */
fun Context.openTrailer(url: String): Boolean {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
    return try {
        startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(this, R.string.trailer_app_missing, Toast.LENGTH_LONG).show()
        false
    }
}
