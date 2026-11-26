package com.meridian.domain.logic

import com.meridian.domain.model.IntroSegment
import com.meridian.domain.model.MediaItem
import com.meridian.domain.model.ShelfKind
import com.meridian.domain.model.VodShelf

object GenreShelfBuilder {
    private val itemOrder = compareByDescending<MediaItem> { it.communityRating ?: -1f }
        .thenBy { it.name.lowercase() }

    /**
     * Groups items into one shelf per genre, largest genre first. An item appears on every shelf
     * whose genre it carries; items without genres are collected on a final shelf so that nothing
     * in the library is unreachable.
     */
    fun build(items: List<MediaItem>): List<VodShelf> {
        val names = LinkedHashMap<String, String>()
        val grouped = LinkedHashMap<String, MutableList<MediaItem>>()
        val uncategorized = ArrayList<MediaItem>()

        for (item in items) {
            val keys = LinkedHashSet<String>()
            for (raw in item.genres) {
                val name = raw.trim()
                if (name.isEmpty()) continue
                val key = name.lowercase()
                if (!keys.add(key)) continue
                names.putIfAbsent(key, name)
                grouped.getOrPut(key) { ArrayList() } += item
            }
            if (keys.isEmpty()) uncategorized += item
        }

        val shelves = grouped.entries
            .sortedWith(compareByDescending<Map.Entry<String, List<MediaItem>>> { it.value.size }.thenBy { it.key })
            .map { (key, members) ->
                VodShelf(
                    key = "genre:$key",
                    kind = ShelfKind.GENRE,
                    title = names.getValue(key),
                    items = members.sortedWith(itemOrder),
                )
            }
        if (uncategorized.isEmpty()) return shelves
        return shelves + VodShelf(
            key = "uncategorized",
            kind = ShelfKind.UNCATEGORIZED,
            title = null,
            items = uncategorized.sortedWith(itemOrder),
        )
    }
}

object FeaturedPicker {
    /** The best-rated unwatched titles among recent additions that have artwork to show off. */
    fun pick(recentMovies: List<MediaItem>, recentSeries: List<MediaItem>, limit: Int = 8): List<MediaItem> {
        val pool = (recentMovies + recentSeries).filter { it.backdropUrl != null }
        val unwatched = pool.filterNot { it.played }
        return unwatched.ifEmpty { pool }
            .sortedWith(
                compareByDescending<MediaItem> { it.communityRating ?: 0f }
                    .thenByDescending { it.dateCreatedMs },
            )
            .take(limit)
    }
}

sealed interface SkipIntroOffer {
    data object None : SkipIntroOffer

    /** The server knows where the intro ends. Shown prominently and focused automatically. */
    data class Detected(val seekToMs: Long) : SkipIntroOffer

    /** No intro data exists for this episode, so a fixed jump is offered unobtrusively. */
    data class Estimated(val seekToMs: Long) : SkipIntroOffer
}

object IntroSkipPolicy {
    /** How long into an episode the estimated skip stays on offer. */
    const val ESTIMATE_WINDOW_MS = 180_000L

    /** How far the estimated skip jumps. */
    const val ESTIMATE_SKIP_MS = 85_000L

    private const val INTRO_END_GUARD_MS = 1_000L
    private const val MIN_REMAINING_AFTER_SKIP_MS = 30_000L

    fun offerAt(
        positionMs: Long,
        durationMs: Long?,
        isEpisode: Boolean,
        intro: IntroSegment?,
        introLookupFinished: Boolean,
        estimateUsed: Boolean,
    ): SkipIntroOffer {
        if (intro != null && intro.isValid) {
            val inside = positionMs >= intro.startMs && positionMs < intro.endMs - INTRO_END_GUARD_MS
            if (!inside) return SkipIntroOffer.None
            val target = if (durationMs != null && durationMs > 0) minOf(intro.endMs, durationMs) else intro.endMs
            return SkipIntroOffer.Detected(target)
        }
        if (!isEpisode || !introLookupFinished || estimateUsed) return SkipIntroOffer.None
        if (positionMs < 0 || positionMs >= ESTIMATE_WINDOW_MS) return SkipIntroOffer.None
        val target = positionMs + ESTIMATE_SKIP_MS
        if (durationMs != null && durationMs > 0 && target > durationMs - MIN_REMAINING_AFTER_SKIP_MS) {
            return SkipIntroOffer.None
        }
        return SkipIntroOffer.Estimated(target)
    }
}
