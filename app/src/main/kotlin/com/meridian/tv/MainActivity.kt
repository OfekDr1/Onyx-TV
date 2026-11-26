package com.meridian.tv

import android.annotation.SuppressLint
import android.os.Bundle
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.core.os.ConfigurationCompat
import com.meridian.tv.input.LocalRemoteKeys
import com.meridian.tv.input.RemoteKeyRouter
import com.meridian.tv.ui.AppNavigation
import com.meridian.tv.ui.theme.MeridianTheme
import dagger.hilt.android.AndroidEntryPoint
import java.util.Locale

// AppCompatActivity is what applies the in-app language on Android 12 and older.
@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    private val remoteKeys = RemoteKeyRouter()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            // The direction follows the language the app is shown in, not the device's language.
            val locale = ConfigurationCompat.getLocales(LocalConfiguration.current)[0] ?: Locale.getDefault()
            val direction = if (TextUtils.getLayoutDirectionFromLocale(locale) == View.LAYOUT_DIRECTION_RTL) {
                LayoutDirection.Rtl
            } else {
                LayoutDirection.Ltr
            }
            CompositionLocalProvider(LocalRemoteKeys provides remoteKeys, LocalLayoutDirection provides direction) {
                MeridianTheme {
                    AppNavigation()
                }
            }
        }
    }

    // Lint mistakes this ordinary Activity override for a call into a restricted androidx API.
    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val isDown = event.action == KeyEvent.ACTION_DOWN
        if (isDown || event.action == KeyEvent.ACTION_UP) {
            if (remoteKeys.dispatch(event.keyCode, isDown, event.repeatCount)) return true
        }
        return super.dispatchKeyEvent(event)
    }
}
