package com.meridian.data.repository

import com.meridian.data.db.VodProviderIds
import com.meridian.data.di.DataModule
import com.meridian.data.remote.jellyfin.ItemsResponseDto
import com.meridian.data.remote.jellyfin.JellyfinMapper
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.Test

class JellyfinSyncTest {
    private val json = DataModule.json()
    private val mapper = JellyfinMapper("http://jf.local:8096/")

    private fun rows(vararg items: String, stamp: Long = 2L) = json
        .decodeFromString(ItemsResponseDto.serializer(), """{"Items":[${items.joinToString(",")}],"TotalRecordCount":${items.size}}""")
        .items
        .mapNotNull { mapper.toEntity(it, stamp) }

    @Test
    fun fullAndChangesSyncsBothAskForProviderIds() {
        val full = JellyfinRepositoryImpl.libraryQuery("u1", "Movie,Series", since = null)
        val changes = JellyfinRepositoryImpl.libraryQuery("u1", "Movie,Series", since = changesSinceParam(1_000_000L))

        assertTrue("ProviderIds" in full.getValue("fields").split(","))
        assertTrue("ProviderIds" in changes.getValue("fields").split(","))
        assertNull(full["minDateLastSaved"])
        assertEquals(changesSinceParam(1_000_000L), changes["minDateLastSaved"])
    }

    @Test
    fun providerIdsAreReadIntoTheCachedRowAndItsMediaItem() {
        val row = rows("""{"Id":"m1","Name":"The Matrix","Type":"Movie","ProviderIds":{"Tmdb":"603","Imdb":"tt0133093"}}""").single()

        assertEquals(603, row.tmdbId)
        assertEquals("tt0133093", row.imdbId)
        assertEquals(603, mapper.toMediaItem(row).tmdbId)
    }

    @Test
    fun incrementalPageWithoutProviderIdsPreservesCachedTmdbId() {
        val cached = listOf(VodProviderIds("m1", tmdbId = 603, imdbId = "tt0133093"))
        val page = rows("""{"Id":"m1","Name":"The Matrix","Type":"Movie"}""", stamp = 5L)

        val merged = page.keepingProviderIds(cached).single()

        assertEquals(603, merged.tmdbId)
        assertEquals("tt0133093", merged.imdbId)
        assertEquals(5L, merged.syncStamp)
    }

    @Test
    fun blankProviderIdsDoNotOverwriteStoredOnes() {
        val cached = listOf(VodProviderIds("m1", tmdbId = 603, imdbId = "tt0133093"))
        val page = rows("""{"Id":"m1","Type":"Movie","ProviderIds":{"Tmdb":"","Imdb":"  "}}""")

        val merged = page.keepingProviderIds(cached).single()

        assertEquals(603, merged.tmdbId)
        assertEquals("tt0133093", merged.imdbId)
    }

    @Test
    fun freshProviderIdsReplaceTheCachedOnes() {
        val cached = listOf(VodProviderIds("m1", tmdbId = 603, imdbId = "tt0133093"))
        val page = rows("""{"Id":"m1","Type":"Movie","ProviderIds":{"Tmdb":"700","Imdb":"tt7777777"}}""")

        val merged = page.keepingProviderIds(cached).single()

        assertEquals(700, merged.tmdbId)
        assertEquals("tt7777777", merged.imdbId)
    }

    @Test
    fun titlesNotYetCachedAreLeftAsTheyAre() {
        val page = rows("""{"Id":"m2","Name":"Arrival","Type":"Movie"}""")

        assertEquals(page, page.keepingProviderIds(emptyList()))
    }
}
