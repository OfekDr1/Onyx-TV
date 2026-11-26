package com.meridian.tv

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import com.meridian.domain.model.AppLanguage

/** Applies the interface language chosen in Settings to the whole app. */
object AppLocale {
    /**
     * Switches language now and for every later launch. Activities are recreated with the new
     * resources, which also flips the layout direction for Hebrew. An empty tag follows the device.
     */
    fun apply(context: Context, language: AppLanguage) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // Asked of the system directly: AppCompat can only reach it once an activity exists,
            // which is too late for the call made while the application starts.
            val manager = context.getSystemService(LocaleManager::class.java) ?: return
            val wanted = LocaleList.forLanguageTags(language.tag)
            if (manager.applicationLocales != wanted) manager.applicationLocales = wanted
        } else {
            val wanted = LocaleListCompat.forLanguageTags(language.tag)
            if (AppCompatDelegate.getApplicationLocales() != wanted) AppCompatDelegate.setApplicationLocales(wanted)
        }
    }
}
