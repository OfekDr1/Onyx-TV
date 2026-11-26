package com.meridian.tv

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import com.meridian.data.di.ApplicationScope
import com.meridian.domain.repository.SettingsRepository
import com.meridian.domain.usecase.RecoverRecordingsUseCase
import com.meridian.domain.usecase.StartBackgroundSyncUseCase
import dagger.Lazy
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient

@HiltAndroidApp
class MeridianApplication : Application(), Configuration.Provider, SingletonImageLoader.Factory {
    @Inject lateinit var workerFactory: HiltWorkerFactory

    @Inject lateinit var startBackgroundSync: StartBackgroundSyncUseCase

    @Inject lateinit var recoverRecordings: RecoverRecordingsUseCase

    @Inject lateinit var settings: SettingsRepository

    @Inject lateinit var okHttpClient: Lazy<OkHttpClient>

    @Inject
    @ApplicationScope
    lateinit var applicationScope: CoroutineScope

    // WorkManager's default initializer is removed in the manifest, so it is configured on first
    // use from here and can build workers that have injected dependencies.
    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()

    override fun onCreate() {
        super.onCreate()
        // Read once, synchronously, so the first frame is already drawn in the chosen language.
        AppLocale.apply(this, runBlocking { settings.current() }.language)
        applicationScope.launch { startBackgroundSync() }
        applicationScope.launch {
            try {
                recoverRecordings()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Recovery is retried on the next process start; it must never take the app down.
            }
        }
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory(callFactory = { okHttpClient.get() })) }
            .crossfade(true)
            .build()
}
