package com.meridian.domain.logic

import com.meridian.domain.model.DiscoverItem
import com.meridian.domain.model.CollectionPart
import com.meridian.domain.model.DiscoverMediaType
import com.meridian.domain.model.MediaRequestStatus
import com.meridian.domain.model.RequestProgress
import com.meridian.domain.model.SeerrQualityProfile
import com.meridian.domain.model.TitleRef
import java.time.LocalDate

object DiscoverRules {
    /** Seerr's `mediaInfo.status` codes: 5 available, 4 partly available, 2 and 3 requested. */
    fun statusFromSeerr(code: Int?): MediaRequestStatus = when (code) {
        5 -> MediaRequestStatus.AVAILABLE
        4 -> MediaRequestStatus.PARTIALLY_AVAILABLE
        2, 3 -> MediaRequestStatus.REQUESTED
        else -> MediaRequestStatus.NONE
    }

    /** Seasons Seerr does not fully have yet can be requested; available and requested ones cannot. */
    fun isSeasonRequestable(status: MediaRequestStatus): Boolean =
        status == MediaRequestStatus.NONE || status == MediaRequestStatus.PARTIALLY_AVAILABLE

    /** Asking for more than two seasons at once risks cloud scraping and rate-limit blocks. */
    fun needsMultiSeasonWarning(selectedCount: Int): Boolean = selectedCount > 2

    /** Seerr's request codes: 1 is waiting for approval, which the app approves straight away. */
    fun needsApproval(requestStatus: Int?): Boolean = requestStatus == 1

    /** Seerr's request codes: 1 pending and 2 approved requests are still active and can be cancelled. */
    fun isActiveRequest(requestStatus: Int?): Boolean = requestStatus == 1 || requestStatus == 2

    /** A title can be removed when it has active requests, or when Seerr has a media record for it that Radarr or Sonarr may hold. */
    fun canRemoveTitle(requestIds: List<Int>, mediaId: Int?, status: MediaRequestStatus): Boolean =
        requestIds.isNotEmpty() || (mediaId != null && status != MediaRequestStatus.NONE)

    /**
     * Seerr's `media.status` codes: 5 available, otherwise a title with any active download is
     * downloading. Without downloads, 4 is downloading, 3 is processing and still being searched
     * for on the indexers, and anything else is waiting.
     */
    fun requestProgressFromSeerr(code: Int?, hasDownloads: Boolean = false): RequestProgress = when {
        code == 5 -> RequestProgress.AVAILABLE
        hasDownloads -> RequestProgress.DOWNLOADING
        code == 4 -> RequestProgress.DOWNLOADING
        code == 3 -> RequestProgress.SEARCHING
        else -> RequestProgress.PENDING
    }

    /**
     * A title's request progress as its card shows it, from Seerr's `mediaInfo.status`: 2 pending, 3 processing.
     * A title with downloads is downloading. Null when nothing is requested or processing.
     */
    fun itemRequestProgress(mediaStatus: Int?, hasDownloads: Boolean): RequestProgress? = when {
        mediaStatus == 5 -> RequestProgress.AVAILABLE
        hasDownloads -> RequestProgress.DOWNLOADING
        mediaStatus == 3 -> RequestProgress.SEARCHING
        mediaStatus == 2 -> RequestProgress.PENDING
        else -> null
    }

    /**
     * Whether a title is available to watch: Seerr reports it available, Jellyfin holds it, or Radarr or Sonarr
     * already have its files. Seerr's status can lag behind a finished download, so the other two count too.
     */
    fun isAvailable(mediaStatus: Int?, jellyfinItemId: String?, arrHasFiles: Boolean): Boolean =
        mediaStatus == 5 || jellyfinItemId != null || arrHasFiles

    /** Whether the title can be opened in Jellyfin now, which is when its Watch Now button shows. */
    fun isWatchable(progress: RequestProgress?, jellyfinItemId: String?): Boolean =
        progress == RequestProgress.AVAILABLE || jellyfinItemId != null

    /** Which theatrical notice a title not yet available shows. Movies only. */
    enum class ReleaseNotice { UPCOMING, RECENT_THEATRICAL }

    /** Days after a theatrical release during which a suitable online download may not exist yet. */
    const val RECENT_THEATRICAL_DAYS = 75L

    /**
     * The notice for a movie that is not yet available, judged by its `YYYY-MM-DD` release date against
     * [today]: upcoming when it is still to come, recent when it came out within the last
     * [RECENT_THEATRICAL_DAYS] days. Null for shows, available titles, and unparseable dates.
     */
    fun releaseNotice(
        type: DiscoverMediaType,
        releaseDate: String?,
        watchable: Boolean,
        today: LocalDate,
    ): ReleaseNotice? {
        if (type != DiscoverMediaType.MOVIE || watchable) return null
        val date = runCatching { LocalDate.parse(releaseDate?.trim()) }.getOrNull() ?: return null
        return when {
            date.isAfter(today) -> ReleaseNotice.UPCOMING
            !date.isBefore(today.minusDays(RECENT_THEATRICAL_DAYS)) -> ReleaseNotice.RECENT_THEATRICAL
            else -> null
        }
    }

    /** Whether a title is still on its way to Seerr's available state, so its progress is worth refreshing. */
    fun isInProgress(progress: RequestProgress?): Boolean =
        progress == RequestProgress.PENDING || progress == RequestProgress.SEARCHING || progress == RequestProgress.DOWNLOADING

    /** Whether a poll moved a title from an active download to available, which is when Jellyfin should be asked to rescan. */
    fun downloadCompleted(before: RequestProgress?, after: RequestProgress?): Boolean =
        isInProgress(before) && after == RequestProgress.AVAILABLE

    /** Whether a title has been requested, is downloading or is available, so the Sync Library button applies. */
    fun canSyncLibrary(status: MediaRequestStatus, requestIds: List<Int>, progress: RequestProgress?): Boolean =
        status != MediaRequestStatus.NONE || requestIds.isNotEmpty() || progress != null

    /**
     * Radarr's or Sonarr's live queue is asked only when Seerr lists no download for a title that is still
     * requested or processing, which is when Seerr's own download data lags behind.
     */
    fun needsLiveQueue(hasSeerrDownloads: Boolean, hasActiveRequest: Boolean, mediaStatus: Int?): Boolean =
        !hasSeerrDownloads && (hasActiveRequest || mediaStatus == 2 || mediaStatus == 3)

    /** Share of a download that has arrived, or null when its total size is unknown. */
    fun downloadProgress(totalBytes: Double, bytesLeft: Double): Float? {
        if (totalBytes <= 0.0) return null
        return ((totalBytes - bytesLeft) / totalBytes).coerceIn(0.0, 1.0).toFloat()
    }

    /** Time from [nowMillis] until the estimated completion, never negative. */
    fun remainingMillis(estimatedCompletionMillis: Long?, nowMillis: Long): Long? =
        estimatedCompletionMillis?.let { (it - nowMillis).coerceAtLeast(0L) }

    /** Time until a download finishes: its estimated completion when Seerr gives one, otherwise its time left. */
    fun downloadRemainingMillis(estimatedCompletionMillis: Long?, timeLeft: String?, nowMillis: Long): Long? =
        remainingMillis(estimatedCompletionMillis, nowMillis) ?: timeLeftMillis(timeLeft)

    private val TIME_LEFT = Regex("""(?:(\d+)\.)?(\d+):(\d{1,2}):(\d{1,2})(?:\.\d+)?""", RegexOption.IGNORE_CASE)

    /** Radarr and Sonarr's time left: "HH:MM:SS" or "d.HH:MM:SS". Null when the text does not parse. */
    fun timeLeftMillis(text: String?): Long? {
        val match = TIME_LEFT.matchEntire(text?.trim().orEmpty()) ?: return null
        val (days, hours, minutes, seconds) = match.destructured
        val totalSeconds = (days.toLongOrNull() ?: 0L) * 86_400L +
            hours.toLong() * 3_600L + minutes.toLong() * 60L + seconds.toLong()
        return totalSeconds * 1_000L
    }

    /** Seerr's language for titles and overviews: Hebrew for a Hebrew locale ("he", or the older "iw"), English otherwise. */
    fun seerrLanguage(localeLanguage: String?): String =
        if (localeLanguage == "he" || localeLanguage == "iw") "he" else "en"

    /** True for a title originally made in Hebrew, which Discover leaves out. Its translated metadata still shows in Hebrew. */
    fun isHebrewOriginal(originalLanguage: String?): Boolean =
        originalLanguage.equals("he", ignoreCase = true) || originalLanguage.equals("iw", ignoreCase = true)

    /**
     * The parts a collection shelf shows, in release order: Hebrew originals are left out, as Discover leaves them out.
     * Parts without a release date come last.
     */
    fun collectionParts(parts: List<CollectionPart>): List<CollectionPart> {
        val byRelease = compareBy<CollectionPart, String?>(nullsLast()) { it.releaseDate?.takeIf(String::isNotBlank) }
        return parts.filterNot { isHebrewOriginal(it.originalLanguage) }.sortedWith(byRelease.thenBy { it.title })
    }

    /**
     * Merges per-title recommendation lists into one shelf. Lists are taken round-robin so one
     * seed title cannot fill the shelf; titles already watched and titles already available are
     * left out, and each title appears once.
     */
    fun recommendedFor(lists: List<List<DiscoverItem>>, watched: Collection<TitleRef>, limit: Int): List<DiscoverItem> {
        val excluded = HashSet<TitleRef>(watched)
        val result = ArrayList<DiscoverItem>()
        val iterators = lists.map { it.iterator() }
        while (result.size < limit && iterators.any { it.hasNext() }) {
            for (iterator in iterators) {
                if (result.size >= limit) break
                if (!iterator.hasNext()) continue
                val item = iterator.next()
                if (item.status == MediaRequestStatus.AVAILABLE) continue
                if (excluded.add(TitleRef(item.mediaType, item.tmdbId))) result += item
            }
        }
        return result
    }

    /** How a Radarr or Sonarr quality profile is offered, judged from its name. */
    enum class QualityTier { HIGH, MEDIUM, LOW, CUSTOM }

    private val highKeywords = listOf("high", "ultra", "4k", "2160", "remux", "גבוה")
    private val mediumKeywords = listOf("try", "medium", "mid", "standard", "1080", "בינוני")
    private val lowKeywords = listOf("low", "720", "480", "sd", "fast", "נמוך")

    /**
     * Classifies a profile by its name, ignoring case. High and low names win over medium ones. The
     * active profile counts as medium only when its name matches none of the tiers.
     */
    fun qualityTier(profile: SeerrQualityProfile, activeProfileId: Int?): QualityTier {
        val name = profile.name.lowercase()
        fun has(keywords: List<String>) = keywords.any { name.contains(it) }
        return when {
            has(highKeywords) -> QualityTier.HIGH
            has(lowKeywords) -> QualityTier.LOW
            has(mediumKeywords) -> QualityTier.MEDIUM
            profile.id == activeProfileId -> QualityTier.MEDIUM
            else -> QualityTier.CUSTOM
        }
    }

    /** The profile focused when the picker opens: the active one if it is medium, else the first medium one, else the active one. */
    fun recommendedProfileId(profiles: List<SeerrQualityProfile>, activeProfileId: Int?): Int? {
        val medium = profiles.filter { qualityTier(it, activeProfileId) == QualityTier.MEDIUM }
        val chosen = medium.firstOrNull { it.id == activeProfileId }
            ?: medium.firstOrNull()
            ?: profiles.firstOrNull { it.id == activeProfileId }
            ?: profiles.firstOrNull()
        return chosen?.id
    }
}
