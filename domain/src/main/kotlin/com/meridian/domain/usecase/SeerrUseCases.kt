package com.meridian.domain.usecase

import com.meridian.domain.logic.DiscoverRules
import com.meridian.domain.logic.SourceInput
import com.meridian.domain.model.AppError
import com.meridian.domain.model.DiscoverItem
import com.meridian.domain.model.DiscoverMediaType
import com.meridian.domain.model.DiscoverPage
import com.meridian.domain.model.DiscoverSource
import com.meridian.domain.model.MyRequest
import com.meridian.domain.model.Outcome
import com.meridian.domain.model.PersonDetail
import com.meridian.domain.model.SeerrCreatedRequest
import com.meridian.domain.model.SeerrGenre
import com.meridian.domain.model.SeerrRequestOptions
import com.meridian.domain.model.SeerrServer
import com.meridian.domain.model.SeerrSettings
import com.meridian.domain.model.SeerrUser
import com.meridian.domain.model.SimilarItem
import com.meridian.domain.model.asSimilar
import com.meridian.domain.model.getOrNull
import com.meridian.domain.model.map
import com.meridian.domain.repository.JellyfinRepository
import com.meridian.domain.repository.SeerrRepository
import javax.inject.Inject
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

class ObserveSeerrSettingsUseCase @Inject constructor(private val seerr: SeerrRepository) {
    operator fun invoke(): Flow<SeerrSettings?> = seerr.observeSettings()

    /** Whether Discover is available: a Seerr server has been configured. */
    fun configured(): Flow<Boolean> = seerr.observeSettings().map { it != null }
}

/** Normalizes and checks the address before storing it. */
class SaveSeerrSettingsUseCase @Inject constructor(
    private val seerr: SeerrRepository,
    private val users: SeerrUsersUseCase,
) {
    suspend operator fun invoke(serverUrl: String, apiKey: String): Outcome<SeerrSettings> {
        val settings = normalize(serverUrl, apiKey) ?: return Outcome.Err(AppError.InvalidInput)
        seerr.save(settings)
        users.autoSelect()
        return Outcome.Ok(settings)
    }

    companion object {
        fun normalize(serverUrl: String, apiKey: String): SeerrSettings? {
            val url = SourceInput.normalizeBaseUrl(serverUrl)
            val key = apiKey.trim()
            if (!SourceInput.isHttpUrl(url) || key.isEmpty()) return null
            return SeerrSettings(url, key)
        }
    }
}

class TestSeerrConnectionUseCase @Inject constructor(
    private val seerr: SeerrRepository,
    private val users: SeerrUsersUseCase,
) {
    /** Returns the server version on success. A successful check also re-selects the Seerr user. */
    suspend operator fun invoke(serverUrl: String, apiKey: String): Outcome<String?> {
        val settings = SaveSeerrSettingsUseCase.normalize(serverUrl, apiKey) ?: return Outcome.Err(AppError.InvalidInput)
        val result = seerr.testConnection(settings)
        if (result is Outcome.Ok) users.autoSelect()
        return result
    }
}

/** Lists the Seerr users and chooses which one requests are made as. */
class SeerrUsersUseCase @Inject constructor(
    private val seerr: SeerrRepository,
    private val jellyfin: JellyfinRepository,
) {
    fun selectedUserId(): Flow<Int?> = seerr.observeUserId()

    suspend fun list(): List<SeerrUser> = seerr.users().getOrNull().orEmpty()

    suspend fun select(userId: Int?) = seerr.saveUserId(userId)

    /**
     * Selects the Seerr user whose Jellyfin, Seerr or display name matches the signed-in Jellyfin user.
     * When nothing matches, a selection that Seerr no longer lists is cleared so Seerr's default applies.
     */
    suspend fun autoSelect() {
        val users = seerr.users().getOrNull() ?: return
        val name = jellyfin.currentSession()?.userName.orEmpty()
        val match = users.firstOrNull { it.isNamed(name) }
        val current = seerr.observeUserId().first()
        when {
            match != null -> seerr.saveUserId(match.id)
            current != null && users.none { it.id == current } -> seerr.saveUserId(null)
        }
    }
}

class DisconnectSeerrUseCase @Inject constructor(private val seerr: SeerrRepository) {
    suspend operator fun invoke() = seerr.disconnect()
}

/** Everything the Discover screen browses, one call per shelf. */
class DiscoverCatalogUseCase @Inject constructor(
    private val seerr: SeerrRepository,
    private val users: SeerrUsersUseCase,
    private val jellyfin: JellyfinRepository,
) {
    suspend fun trending(page: Int = 1): Outcome<DiscoverPage> = seerr.trending(page)

    suspend fun feed(source: DiscoverSource, page: Int): Outcome<DiscoverPage> = seerr.feed(source, page)

    suspend fun myRequests(take: Int = REQUEST_COUNT): Outcome<List<MyRequest>> = seerr.myRequests(take)

    suspend fun genres(type: DiscoverMediaType): Outcome<List<SeerrGenre>> = seerr.genres(type)

    suspend fun search(query: String): Outcome<DiscoverPage> = seerr.search(query.trim(), 1)

    suspend fun details(type: DiscoverMediaType, tmdbId: Int): Outcome<DiscoverItem> = seerr.details(type, tmdbId)

    /** Titles similar to this one, as Seerr recommends them. */
    suspend fun similar(type: DiscoverMediaType, tmdbId: Int): Outcome<List<SimilarItem>> =
        seerr.recommendations(type, tmdbId).map { titles -> titles.map { it.asSimilar() } }

    /**
     * Finds the title in the Jellyfin library after asking the server to scan for it. A title the library
     * still lacks after the scan returns null, since Jellyfin may not have picked up the new file yet.
     */
    suspend fun findInLibraryAfterScan(type: DiscoverMediaType, tmdbId: Int): String? {
        jellyfin.requestLibraryScan()
        return jellyfin.libraryIdForTmdb(type, tmdbId)
    }

    /** Asks Jellyfin to rescan its libraries, so a finished download or a removed title shows up at once. */
    suspend fun refreshLibrary(): Outcome<Unit> = jellyfin.requestLibraryScan()

    suspend fun requestServers(type: DiscoverMediaType): Outcome<List<SeerrServer>> = seerr.requestServers(type)

    /** Creates the request and, when Seerr holds it for approval, approves it so the download starts now. */
    suspend fun request(
        type: DiscoverMediaType,
        tmdbId: Int,
        seasons: List<Int>,
        options: SeerrRequestOptions,
    ): Outcome<SeerrCreatedRequest> {
        if (seerr.observeUserId().first() == null) users.autoSelect()
        val created = when (val result = seerr.request(type, tmdbId, seasons, options)) {
            is Outcome.Ok -> result.value
            is Outcome.Err -> return result
        }
        val id = created.id
        if (id != null && DiscoverRules.needsApproval(created.status)) {
            val approved = seerr.approve(id)
            if (approved is Outcome.Err) return approved
        }
        return Outcome.Ok(created)
    }

    suspend fun cancel(requestIds: List<Int>): Outcome<Unit> = seerr.cancel(requestIds)

    /**
     * Removes the title from Radarr or Sonarr directly, which cancels its download even while Seerr still
     * reports it. Seerr's own files and record are cleared too, but a failure there never stops the Arr removal.
     * The Arr failure is reported first, then the Seerr one.
     */
    suspend fun deleteFromArr(mediaId: Int?, tmdbId: Int, isMovie: Boolean): Outcome<Unit> {
        val seerrResult = if (mediaId == null) {
            Outcome.Ok(Unit)
        } else {
            val files = seerr.deleteMediaFile(mediaId)
            if (files is Outcome.Err) files else seerr.deleteMedia(mediaId)
        }
        val arrResult = seerr.removeFromArr(tmdbId, isMovie)
        return if (arrResult is Outcome.Err) arrResult else seerrResult
    }

    private companion object {
        const val REQUEST_COUNT = 20
    }
}

/**
 * An actor's page. Seerr cast carry their TMDB person id, so it is used as it is. Jellyfin cast carry the server's
 * own id, so the actor is first found in Seerr by [name].
 */
class GetPersonUseCase @Inject constructor(private val seerr: SeerrRepository) {
    suspend operator fun invoke(castId: String, name: String): Outcome<PersonDetail> {
        val personId = castId.toIntOrNull() ?: when (val found = seerr.findPersonId(name)) {
            is Outcome.Ok -> found.value ?: return Outcome.Err(AppError.NotFound)
            is Outcome.Err -> return found
        }
        return seerr.person(personId)
    }
}

/**
 * Titles similar to what the viewer watched in Jellyfin. Empty when Jellyfin is not connected,
 * has no TMDB history, or Seerr cannot be reached, so the shelf can simply be hidden.
 */
class RecommendedForYouUseCase @Inject constructor(
    private val jellyfin: JellyfinRepository,
    private val seerr: SeerrRepository,
) {
    suspend operator fun invoke(limit: Int = SHELF_SIZE): List<DiscoverItem> {
        val watched = jellyfin.watchedTitles(HISTORY_SIZE).getOrNull().orEmpty()
        if (watched.isEmpty()) return emptyList()
        val lists = coroutineScope {
            watched.take(SEED_COUNT).map { title ->
                async {
                    val seed = seerr.details(title.mediaType, title.tmdbId).getOrNull()
                    if (DiscoverRules.isHebrewOriginal(seed?.originalLanguage)) {
                        emptyList()
                    } else {
                        seerr.recommendations(title.mediaType, title.tmdbId).getOrNull().orEmpty()
                    }
                }
            }.awaitAll()
        }
        return DiscoverRules.recommendedFor(lists, watched, limit)
    }

    private companion object {
        const val HISTORY_SIZE = 20
        const val SEED_COUNT = 6
        const val SHELF_SIZE = 20
    }
}
