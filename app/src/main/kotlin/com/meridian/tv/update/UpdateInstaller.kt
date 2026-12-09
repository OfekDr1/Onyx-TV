package com.meridian.tv.update

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File

/** Hands a downloaded update package to the system installer, which asks the viewer to confirm it. */
object UpdateInstaller {
    private const val MIME_PACKAGE = "application/vnd.android.package-archive"

    /** Returns false when the package cannot be shared or no installer is available to open it. */
    fun install(context: Context, path: String): Boolean = try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", File(path))
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, MIME_PACKAGE)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: IllegalArgumentException) {
        false
    }
}
