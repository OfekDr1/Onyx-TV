package com.meridian.domain.usecase

import com.meridian.domain.model.AppError
import com.meridian.domain.model.CollectionPart
import com.meridian.domain.model.MovieCollection
import com.meridian.domain.model.Outcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.test.runTest

class MovieCollectionUseCasesTest {
    private fun part(id: Int, releaseDate: String?, originalLanguage: String = "en") = CollectionPart(
        tmdbId = id,
        title = "Part $id",
        releaseDate = releaseDate,
        originalLanguage = originalLanguage,
        posterUrl = null,
        rating = null,
    )

    @Test
    fun partsRunInReleaseOrderWithoutHebrewOriginalsAndOwnedOnesAreMarked() = runTest {
        val seerr = FakeSeerrRepository().apply {
            collection = Outcome.Ok(
                MovieCollection(
                    id = 10,
                    name = "Saga",
                    parts = listOf(part(3, "2010-05-01"), part(1, "1999-03-01"), part(4, null), part(2, "2001-01-01", "he")),
                ),
            )
        }
        val jellyfin = FakeJellyfinRepository().apply { ownedTmdbIds = setOf(1, 4) }

        val collection = (GetMovieCollectionUseCase(seerr, jellyfin)(7) as Outcome.Ok).value

        assertEquals(listOf(1, 3, 4), collection?.parts?.map { it.tmdbId })
        assertEquals(listOf(true, false, true), collection?.parts?.map { it.inLibrary })
    }

    @Test
    fun aMovieInNoCollectionHasNoShelf() = runTest {
        val result = GetMovieCollectionUseCase(FakeSeerrRepository(), FakeJellyfinRepository())(7)

        assertEquals(Outcome.Ok(null), result)
    }

    @Test
    fun aSeerrFailureIsReported() = runTest {
        val seerr = FakeSeerrRepository().apply { collection = Outcome.Err(AppError.NotConfigured) }

        assertEquals(Outcome.Err(AppError.NotConfigured), GetMovieCollectionUseCase(seerr, FakeJellyfinRepository())(7))
    }
}
