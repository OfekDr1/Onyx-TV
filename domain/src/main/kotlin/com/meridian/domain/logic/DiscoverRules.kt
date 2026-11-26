package com.meridian.domain.logic

import com.meridian.domain.model.DiscoverItem
import com.meridian.domain.model.MediaRequestStatus
import com.meridian.domain.model.TitleRef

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
}
