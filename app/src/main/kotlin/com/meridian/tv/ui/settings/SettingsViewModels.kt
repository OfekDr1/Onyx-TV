package com.meridian.tv.ui.settings

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil3.SingletonImageLoader
import com.meridian.domain.model.AppError
import com.meridian.domain.model.AppLanguage
import com.meridian.domain.model.AppSettings
import com.meridian.domain.model.IptvSource
import com.meridian.domain.model.JellyfinSession
import com.meridian.domain.model.KeyAction
import com.meridian.domain.model.KeyBindings
import com.meridian.domain.model.Outcome
import com.meridian.domain.model.RemoteKey
import com.meridian.domain.model.SeerrSettings
import com.meridian.domain.model.SeerrUser
import com.meridian.domain.model.SourceDraft
import com.meridian.domain.model.SourceField
import com.meridian.domain.model.SourceType
import com.meridian.domain.model.StorageVolume
import com.meridian.domain.model.SyncStatus
import com.meridian.domain.model.SyncTarget
import com.meridian.domain.repository.SourceRepository
import com.meridian.domain.usecase.ConnectJellyfinUseCase
import com.meridian.domain.usecase.DeleteSourceUseCase
import com.meridian.domain.usecase.DisconnectJellyfinUseCase
import com.meridian.domain.usecase.ObserveActiveSourceUseCase
import com.meridian.domain.usecase.ObserveJellyfinSessionUseCase
import com.meridian.domain.usecase.DisconnectSeerrUseCase
import com.meridian.domain.usecase.ObserveSeerrSettingsUseCase
import com.meridian.domain.usecase.ObserveSettingsUseCase
import com.meridian.domain.usecase.ObserveSourcesUseCase
import com.meridian.domain.usecase.SaveSeerrSettingsUseCase
import com.meridian.domain.usecase.SeerrUsersUseCase
import com.meridian.domain.usecase.TestSeerrConnectionUseCase
import com.meridian.domain.usecase.ObserveSyncStatusUseCase
import com.meridian.domain.usecase.RecordingStorageOptionsUseCase
import com.meridian.domain.usecase.ReloadEpgUseCase
import com.meridian.domain.usecase.RequestSyncUseCase
import com.meridian.domain.usecase.SaveSourceResult
import com.meridian.domain.usecase.SaveSourceUseCase
import com.meridian.domain.usecase.SetActiveSourceUseCase
import com.meridian.domain.usecase.StartBackgroundSyncUseCase
import com.meridian.domain.usecase.SyncSourceUseCase
import com.meridian.domain.usecase.UpdateSettingsUseCase
import com.meridian.domain.util.AppDispatchers
import com.meridian.tv.AppLocale
import com.meridian.tv.ui.Routes
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The result of the last Seerr connection test. */
sealed interface SeerrTestState {
    data object Idle : SeerrTestState
    data object Testing : SeerrTestState
    data class Connected(val version: String?) : SeerrTestState
    data class Failed(val error: AppError) : SeerrTestState
}

data class SettingsUiState(
    val loaded: Boolean = false,
    val sources: List<IptvSource> = emptyList(),
    val activeSourceId: Long? = null,
    val session: JellyfinSession? = null,
)

@HiltViewModel
class SettingsViewModel @Inject constructor(
    observeSources: ObserveSourcesUseCase,
    observeActiveSource: ObserveActiveSourceUseCase,
    observeSession: ObserveJellyfinSessionUseCase,
    observeSyncStatus: ObserveSyncStatusUseCase,
    private val setActiveSource: SetActiveSourceUseCase,
    private val deleteSource: DeleteSourceUseCase,
    private val syncSource: SyncSourceUseCase,
    private val requestSync: RequestSyncUseCase,
    private val disconnectJellyfin: DisconnectJellyfinUseCase,
    observeSettings: ObserveSettingsUseCase,
    private val updateSettings: UpdateSettingsUseCase,
    private val startBackgroundSync: StartBackgroundSyncUseCase,
    private val reloadEpg: ReloadEpgUseCase,
    private val storageOptions: RecordingStorageOptionsUseCase,
    observeSeerr: ObserveSeerrSettingsUseCase,
    private val saveSeerrUseCase: SaveSeerrSettingsUseCase,
    private val disconnectSeerrUseCase: DisconnectSeerrUseCase,
    private val testSeerrUseCase: TestSeerrConnectionUseCase,
    private val seerrUsers: SeerrUsersUseCase,
    private val dispatchers: AppDispatchers,
    @ApplicationContext private val context: Context,
) : ViewModel() {
    val preferences: StateFlow<AppSettings> =
        observeSettings().stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())

    val seerr: StateFlow<SeerrSettings?> = observeSeerr().stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _seerrTest = MutableStateFlow<SeerrTestState>(SeerrTestState.Idle)
    val seerrTest: StateFlow<SeerrTestState> = _seerrTest.asStateFlow()

    private val _seerrUserList = MutableStateFlow<List<SeerrUser>>(emptyList())

    /** The Seerr users offered for requests. Empty until [loadSeerrUsers] has run. */
    val seerrUserList: StateFlow<List<SeerrUser>> = _seerrUserList.asStateFlow()

    /** The Seerr user requests are made as. Null means Seerr's default, which is also what "Auto" stores. */
    val seerrUserId: StateFlow<Int?> = seerrUsers.selectedUserId().stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Stores the Seerr address and key. [onDone] receives false when they are not usable. */
    fun saveSeerrSettings(serverUrl: String, apiKey: String, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            val saved = saveSeerrUseCase(serverUrl, apiKey) is Outcome.Ok
            if (saved) {
                _seerrTest.value = SeerrTestState.Idle
                loadSeerrUsers()
            }
            onDone(saved)
        }
    }

    fun testSeerrConnection() {
        val current = seerr.value ?: return
        viewModelScope.launch {
            _seerrTest.value = SeerrTestState.Testing
            _seerrTest.value = when (val result = testSeerrUseCase(current.serverUrl, current.apiKey)) {
                is Outcome.Ok -> SeerrTestState.Connected(result.value)
                is Outcome.Err -> SeerrTestState.Failed(result.error)
            }
            loadSeerrUsers()
        }
    }

    fun disconnectSeerr() {
        viewModelScope.launch {
            disconnectSeerrUseCase()
            _seerrTest.value = SeerrTestState.Idle
            _seerrUserList.value = emptyList()
        }
    }

    /** Fetches the Seerr users for the picker. A failed fetch leaves the list as it was. */
    fun loadSeerrUsers() {
        viewModelScope.launch { _seerrUserList.value = seerrUsers.list().ifEmpty { _seerrUserList.value } }
    }

    /** Requests will be made as [userId]; null goes back to Seerr's default. */
    fun setSeerrUser(userId: Int?) {
        viewModelScope.launch { seerrUsers.select(userId) }
    }

    private val _volumes = MutableStateFlow<List<StorageVolume>?>(null)

    /** Where recordings can go. Null until [loadVolumes] has looked. */
    val volumes: StateFlow<List<StorageVolume>?> = _volumes.asStateFlow()

    private val _cacheCleared = MutableStateFlow(false)
    val cacheCleared: StateFlow<Boolean> = _cacheCleared.asStateFlow()

    fun update(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch { updateSettings(transform) }
    }

    /** Stores the language and switches to it at once; the screen is redrawn in the new one. */
    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch {
            updateSettings { it.copy(language = language) }
            AppLocale.apply(context, language)
        }
    }

    fun setAutoSync(enabled: Boolean) {
        viewModelScope.launch {
            updateSettings { it.copy(autoSyncOnLaunch = enabled) }
            // Registers or removes the automatic syncs to match.
            startBackgroundSync()
        }
    }

    fun setKey(key: RemoteKey, action: KeyAction) = update { it.copy(keys = it.keys.with(key, action)) }

    fun resetKeys() = update { it.copy(keys = KeyBindings()) }

    /** Empties the image caches and rebuilds the guide from a fresh download. */
    fun clearCaches() {
        viewModelScope.launch {
            val loader = SingletonImageLoader.get(context)
            loader.memoryCache?.clear()
            withContext(dispatchers.io) { runCatching { loader.diskCache?.clear() } }
            reloadEpg()
            _cacheCleared.value = true
        }
    }

    fun dismissCacheNotice() {
        _cacheCleared.value = false
    }

    fun loadVolumes() {
        viewModelScope.launch { _volumes.value = storageOptions.volumes() }
    }

    /**
     * Routes recordings to [location], or back to the built-in storage with null. A location
     * that cannot be written to is refused, which [onResult] reports.
     */
    fun chooseRecordingLocation(location: String?, onResult: (accepted: Boolean) -> Unit) {
        viewModelScope.launch {
            val accepted = location == null || storageOptions.isWritable(location)
            if (accepted) updateSettings { it.copy(recordingLocation = location?.trim()) }
            onResult(accepted)
        }
    }

    val state: StateFlow<SettingsUiState> =
        combine(observeSources(), observeActiveSource(), observeSession()) { sources, active, session ->
            SettingsUiState(loaded = true, sources = sources, activeSourceId = active?.id, session = session)
        }.stateIn(viewModelScope, SharingStarted.Lazily, SettingsUiState())

    val syncStatus: StateFlow<SyncStatus> = observeSyncStatus()

    fun activate(sourceId: Long) {
        viewModelScope.launch { setActiveSource(sourceId) }
    }

    fun delete(sourceId: Long) {
        viewModelScope.launch { deleteSource(sourceId) }
    }

    /** Refreshes one source's channels and guide, whether or not it is the active one. */
    fun syncSource(sourceId: Long) = syncSource.invoke(sourceId)

    /** A manual sync always runs, however recently the data was refreshed. */
    fun syncNow(target: SyncTarget) = requestSync(setOf(target), force = true)

    fun syncEverything() = requestSync(SyncTarget.entries.toSet(), force = true)

    fun disconnect() {
        viewModelScope.launch { disconnectJellyfin() }
    }
}

data class SourceEditorState(
    val loading: Boolean = true,
    val editing: Boolean = false,
    val draft: SourceDraft = SourceDraft(),
    val invalid: Set<SourceField> = emptySet(),
    val saving: Boolean = false,
    val error: AppError? = null,
    val saved: Boolean = false,
)

@HiltViewModel
class SourceEditorViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val sources: SourceRepository,
    private val saveSource: SaveSourceUseCase,
) : ViewModel() {
    private val existingId: Long? = savedStateHandle.get<Long>(Routes.ARG_ID)?.takeIf { it > 0 }
    private val _state = MutableStateFlow(SourceEditorState(editing = existingId != null))
    val state: StateFlow<SourceEditorState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            val existing = existingId?.let { sources.getSource(it) }
            _state.update {
                it.copy(
                    loading = false,
                    draft = existing?.let { source ->
                        SourceDraft(
                            name = source.name,
                            type = source.type,
                            serverUrl = source.serverUrl,
                            username = source.username,
                            password = source.password,
                            playlistUrl = source.playlistUrl,
                            epgUrl = source.epgUrl,
                        )
                    } ?: it.draft,
                )
            }
        }
    }

    fun update(transform: (SourceDraft) -> SourceDraft) {
        _state.update { it.copy(draft = transform(it.draft), invalid = emptySet(), error = null) }
    }

    fun setType(type: SourceType) = update { it.copy(type = type) }

    /** Validates, checks the details against the provider, stores the source and starts its first sync. */
    fun save() {
        val current = _state.value
        if (current.saving) return
        _state.update { it.copy(saving = true, error = null, invalid = emptySet()) }
        viewModelScope.launch {
            val result = saveSource(current.draft, existingId)
            _state.update {
                when (result) {
                    is SaveSourceResult.Saved -> it.copy(saving = false, saved = true)
                    is SaveSourceResult.Invalid -> it.copy(saving = false, invalid = result.fields)
                    is SaveSourceResult.Failed -> it.copy(saving = false, error = result.error)
                }
            }
        }
    }
}

data class JellyfinConnectState(
    val serverUrl: String = "",
    val username: String = "",
    val password: String = "",
    val connecting: Boolean = false,
    val error: AppError? = null,
    val connected: Boolean = false,
)

@HiltViewModel
class JellyfinConnectViewModel @Inject constructor(private val connectJellyfin: ConnectJellyfinUseCase) : ViewModel() {
    private val _state = MutableStateFlow(JellyfinConnectState())
    val state: StateFlow<JellyfinConnectState> = _state.asStateFlow()

    fun setServerUrl(value: String) = _state.update { it.copy(serverUrl = value, error = null) }

    fun setUsername(value: String) = _state.update { it.copy(username = value, error = null) }

    fun setPassword(value: String) = _state.update { it.copy(password = value, error = null) }

    fun connect() {
        val current = _state.value
        if (current.connecting) return
        _state.update { it.copy(connecting = true, error = null) }
        viewModelScope.launch {
            val result = connectJellyfin(current.serverUrl, current.username, current.password)
            _state.update {
                when (result) {
                    is Outcome.Ok -> it.copy(connecting = false, connected = true)
                    is Outcome.Err -> it.copy(connecting = false, error = result.error)
                }
            }
        }
    }
}
