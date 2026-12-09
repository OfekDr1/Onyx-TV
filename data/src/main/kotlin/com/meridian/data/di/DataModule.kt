package com.meridian.data.di

import android.content.Context
import androidx.room.Room
import com.meridian.data.db.MIGRATION_1_2
import com.meridian.data.db.MIGRATION_2_3
import com.meridian.data.db.MIGRATION_3_4
import com.meridian.data.db.MeridianDatabase
import com.meridian.data.recording.StreamRecordingEngine
import com.meridian.data.recording.WorkManagerRecordingExportScheduler
import com.meridian.data.remote.arr.ArrApi
import com.meridian.data.remote.jellyfin.AndroidCodecSupport
import com.meridian.data.remote.jellyfin.CodecSupport
import com.meridian.data.remote.xtream.XtreamApi
import com.meridian.data.repository.ChannelRepositoryImpl
import com.meridian.data.repository.EpgRepositoryImpl
import com.meridian.data.repository.JellyfinRepositoryImpl
import com.meridian.data.repository.NasExportRepositoryImpl
import com.meridian.data.repository.RecordingRepositoryImpl
import com.meridian.data.repository.SeerrRepositoryImpl
import com.meridian.data.repository.SeriesRecordingRepositoryImpl
import com.meridian.data.repository.SourceRepositoryImpl
import com.meridian.data.repository.UpdateRepositoryImpl
import com.meridian.data.security.KeystoreSecretCipher
import com.meridian.data.security.SecretCipher
import com.meridian.data.settings.AppPreferences
import com.meridian.data.sync.SyncCoordinator
import com.meridian.domain.repository.ChannelRepository
import com.meridian.domain.repository.EpgRepository
import com.meridian.domain.repository.JellyfinRepository
import com.meridian.domain.repository.NasExportRepository
import com.meridian.domain.repository.RecordingEngine
import com.meridian.domain.repository.RecordingExportScheduler
import com.meridian.domain.repository.RecordingRepository
import com.meridian.domain.repository.SeerrRepository
import com.meridian.domain.repository.SettingsRepository
import com.meridian.domain.repository.SeriesRecordingRepository
import com.meridian.domain.repository.SourceRepository
import com.meridian.domain.repository.SyncRepository
import com.meridian.domain.repository.UpdateRepository
import com.meridian.domain.util.AppDispatchers
import com.meridian.domain.util.WallClock
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

/** A scope that lives as long as the process, for work that must outlive a screen. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class ApplicationScope

@Module
@InstallIn(SingletonComponent::class)
object DataModule {
    const val USER_AGENT = "MeridianTV/1.0 (Android TV)"

    @Provides
    @Singleton
    fun dispatchers(): AppDispatchers = AppDispatchers(Dispatchers.IO, Dispatchers.Default, Dispatchers.Main.immediate)

    @Provides
    @Singleton
    fun clock(): WallClock = WallClock { System.currentTimeMillis() }

    @Provides
    @Singleton
    @ApplicationScope
    fun applicationScope(dispatchers: AppDispatchers): CoroutineScope =
        CoroutineScope(SupervisorJob() + dispatchers.default)

    @Provides
    @Singleton
    fun json(): Json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        explicitNulls = false
        encodeDefaults = true
    }

    @Provides
    @Singleton
    fun okHttpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .addInterceptor { chain ->
            val request = chain.request()
            chain.proceed(
                if (request.header("User-Agent") == null) {
                    request.newBuilder().header("User-Agent", USER_AGENT).build()
                } else {
                    request
                },
            )
        }
        .build()

    @Provides
    @Singleton
    fun xtreamApi(client: OkHttpClient, json: Json): XtreamApi = Retrofit.Builder()
        // Every Xtream call passes a full URL; Retrofit still requires a base.
        .baseUrl("http://localhost/")
        .client(client)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(XtreamApi::class.java)

    @Provides
    @Singleton
    fun arrApi(client: OkHttpClient, json: Json): ArrApi = Retrofit.Builder()
        // Every Radarr and Sonarr call passes a full URL; Retrofit still requires a base.
        .baseUrl("http://localhost/")
        .client(client)
        .addConverterFactory(json.asConverterFactory("application/json".toMediaType()))
        .build()
        .create(ArrApi::class.java)

    @Provides
    @Singleton
    fun database(@ApplicationContext context: Context): MeridianDatabase =
        Room.databaseBuilder(context, MeridianDatabase::class.java, MeridianDatabase.NAME)
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
            .build()
}

@Module
@InstallIn(SingletonComponent::class)
abstract class DataBindings {
    @Binds abstract fun sources(impl: SourceRepositoryImpl): SourceRepository

    @Binds abstract fun channels(impl: ChannelRepositoryImpl): ChannelRepository

    @Binds abstract fun epg(impl: EpgRepositoryImpl): EpgRepository

    @Binds abstract fun recordings(impl: RecordingRepositoryImpl): RecordingRepository

    @Binds abstract fun jellyfin(impl: JellyfinRepositoryImpl): JellyfinRepository

    @Binds abstract fun settings(impl: AppPreferences): SettingsRepository

    @Binds abstract fun sync(impl: SyncCoordinator): SyncRepository

    @Binds abstract fun recordingEngine(impl: StreamRecordingEngine): RecordingEngine

    @Binds abstract fun secretCipher(impl: KeystoreSecretCipher): SecretCipher

    @Binds abstract fun codecSupport(impl: AndroidCodecSupport): CodecSupport

    @Binds abstract fun seerr(impl: SeerrRepositoryImpl): SeerrRepository

    @Binds abstract fun seriesRecordings(impl: SeriesRecordingRepositoryImpl): SeriesRecordingRepository

    @Binds abstract fun nasExport(impl: NasExportRepositoryImpl): NasExportRepository

    @Binds abstract fun recordingExportScheduler(impl: WorkManagerRecordingExportScheduler): RecordingExportScheduler

    @Binds abstract fun updates(impl: UpdateRepositoryImpl): UpdateRepository
}
