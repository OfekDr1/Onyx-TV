package com.meridian.domain.repository

import com.meridian.domain.model.CastMember
import com.meridian.domain.model.DiscoverMediaType
import com.meridian.domain.model.IntroSegment
import com.meridian.domain.model.JellyfinSession
import com.meridian.domain.model.MediaItem
import com.meridian.domain.model.MediaType
import com.meridian.domain.model.Outcome
import com.meridian.domain.model.PlaybackProgress
import com.meridian.domain.model.SimilarItem
import com.meridian.domain.model.TitleRef
import com.meridian.domain.model.Season
import com.meridian.domain.model.TranscodeReason
import com.meridian.domain.model.VideoQuality
import com.meridian.domain.model.VodTrailer
import com.meridian.domain.model.VodPlayback
import kotlinx.coroutines.flow.Flow

interface JellyfinRepository {
    fun observeSession(): Flow<JellyfinSession?>

    suspend fun currentSession(): JellyfinSession?

    suspend fun connectWithPassword(serverUrl: String, username: String, password: String): Outcome<JellyfinSession>

    suspend fun disconnect()

    /** Mirrors all movies and series into the local cache. Returns the item count. */
    suspend fun syncLibrary(onProgress: (Float?) -> Unit): Outcome<Int>

    /**
     * Upserts the movies and series the server saved since [sinceMs], plus the parent series of any episode added
     * since then, and drops cached titles the server no longer has. Other cached entries are kept. Returns the number
     * of items updated.
     */
    suspend fun syncLibraryChanges(sinceMs: Long, onProgress: (Float?) -> Unit): Outcome<Int>

    /** How many movies and series the local cache holds. */
    suspend fun cachedLibraryCount(): Int

    fun observeLibrary(type: MediaType): Flow<List<MediaItem>>

    /** Newest first by the server's `DateCreated`. */
    fun observeRecentlyAdded(type: MediaType, limit: Int): Flow<List<MediaItem>>

    fun observeContinueWatching(): Flow<List<MediaItem>>

    suspend fun refreshContinueWatching(): Outcome<Unit>

    /** Movies the viewer started but did not finish, most recently played first. */
    suspend fun getResumableMovies(): Outcome<List<MediaItem>>

    suspend fun getItem(itemId: String): Outcome<MediaItem>

    suspend fun getSeasons(seriesId: String): Outcome<List<Season>>

    suspend fun getEpisodes(seriesId: String, seasonId: String): Outcome<List<MediaItem>>

    /** The episode that follows [episode] in its series, if there is one. */
    suspend fun getNextEpisode(episode: MediaItem): MediaItem?

    /** The next unwatched or in-progress episode of each series the viewer follows. */
    suspend fun getNextUpEpisodes(): Outcome<List<MediaItem>>

    /** Marks an item watched or unwatched on the server, and updates the local cache to match. */
    suspend fun setItemWatched(itemId: String, watched: Boolean): Outcome<Unit>

    /**
     * Resolves how to play an item. Direct play is used unless [transcode] says it already failed.
     * A null [startPositionMs] resumes from the server-side position. Any [quality] other than
     * [VideoQuality.AUTO] forces an HLS transcode capped at that quality.
     */
    suspend fun getPlayback(
        itemId: String,
        startPositionMs: Long?,
        transcode: TranscodeReason?,
        quality: VideoQuality = VideoQuality.AUTO,
    ): Outcome<VodPlayback>

    /**
     * A plain URL another video app can open, with the session's credentials carried in the
     * address because such apps receive no request headers. Direct play when the server allows it.
     */
    suspend fun getExternalStreamUrl(itemId: String): Outcome<String>

    /** A local trailer on the server if there is one, otherwise the first remote trailer, otherwise null. */
    suspend fun getTrailer(itemId: String): Outcome<VodTrailer?>

    /** Movies and series the viewer recently watched or favourited, with their TMDB ids where known. */
    suspend fun watchedTitles(limit: Int): Outcome<List<TitleRef>>

    /** The actors of an item, top-billed first. Empty when the server lists none. */
    suspend fun getCast(itemId: String): Outcome<List<CastMember>>

    /** Titles the server considers similar to an item. */
    suspend fun getSimilar(itemId: String): Outcome<List<SimilarItem>>

    /** The TMDB id the server holds for one item, from its single-item record. Null when it has none. */
    suspend fun resolveTmdbId(itemId: String): Outcome<Int?>

    /**
     * The Jellyfin item for a movie or show with this TMDB id, or null when the library does not hold it
     * or Jellyfin is unreachable.
     */
    suspend fun libraryIdForTmdb(type: DiscoverMediaType, tmdbId: Int): String?

    /** Asks the server to scan its libraries for new files, so a freshly downloaded title can appear. */
    suspend fun requestLibraryScan(): Outcome<Unit>

    /** The intro range reported by the server or its Intro Skipper plugin, if any. */
    suspend fun getIntroSegment(itemId: String): IntroSegment?

    /** The recap range the server reports as a media segment, if any. */
    suspend fun getRecapSegment(itemId: String): IntroSegment?

    suspend fun reportStart(progress: PlaybackProgress)

    suspend fun reportProgress(progress: PlaybackProgress)

    suspend fun reportStopped(progress: PlaybackProgress)

    suspend fun search(query: String, type: MediaType, limit: Int): List<MediaItem>
}
