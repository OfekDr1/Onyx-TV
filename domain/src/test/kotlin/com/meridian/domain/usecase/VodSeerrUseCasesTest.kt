package com.meridian.domain.usecase

import com.meridian.domain.model.AppError
import com.meridian.domain.model.DiscoverItem
import com.meridian.domain.model.DiscoverMediaType
import com.meridian.domain.model.MediaItem
import com.meridian.domain.model.MediaType
import com.meridian.domain.model.Outcome
import com.meridian.domain.model.PersonDetail
import com.meridian.domain.model.SimilarItem
import com.meridian.domain.model.getOrNull
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class VodSeerrUseCasesTest {
    private val jellyfinSimilar = SimilarItem("jf-1", "Jellyfin Pick", null, "2001", null, isMovie = true)
    private val seerrTitle = DiscoverItem(DiscoverMediaType.MOVIE, 603, "The Matrix", year = 1999)

    private fun movie(id: String, tmdbId: Int? = 603) = MediaItem(id, MediaType.MOVIE, "Film $id", tmdbId = tmdbId)

    @Test
    fun seerrRecommendationsComeFirstWhenTheTitleHasATmdbId() = runTest {
        val jellyfin = FakeJellyfinRepository().apply {
            detail = movie("m1")
            similarTitles = listOf(jellyfinSimilar)
        }
        val seerr = FakeSeerrRepository().apply { recommendedTitles = Outcome.Ok(listOf(seerrTitle)) }

        val titles = GetSimilarUseCase(jellyfin, seerr)("m1").getOrNull().orEmpty()

        assertEquals(listOf("603"), titles.map { it.id })
        assertTrue(titles.single().fromSeerr)
    }

    @Test
    fun jellyfinSimilarTitlesFillInWithoutATmdbId() = runTest {
        val jellyfin = FakeJellyfinRepository().apply {
            detail = movie("m1", tmdbId = null)
            similarTitles = listOf(jellyfinSimilar)
        }
        val seerr = FakeSeerrRepository().apply { recommendedTitles = Outcome.Ok(listOf(seerrTitle)) }

        assertEquals(listOf(jellyfinSimilar), GetSimilarUseCase(jellyfin, seerr)("m1").getOrNull())
    }

    @Test
    fun jellyfinSimilarTitlesFillInWhenSeerrHasNoRecommendations() = runTest {
        val jellyfin = FakeJellyfinRepository().apply {
            detail = movie("m1")
            similarTitles = listOf(jellyfinSimilar)
        }
        val seerr = FakeSeerrRepository().apply { recommendedTitles = Outcome.Ok(emptyList()) }

        assertEquals(listOf(jellyfinSimilar), GetSimilarUseCase(jellyfin, seerr)("m1").getOrNull())
    }

    @Test
    fun jellyfinSimilarTitlesFillInWhenSeerrIsNotConfigured() = runTest {
        val jellyfin = FakeJellyfinRepository().apply {
            detail = movie("m1")
            similarTitles = listOf(jellyfinSimilar)
        }

        assertEquals(listOf(jellyfinSimilar), GetSimilarUseCase(jellyfin, FakeSeerrRepository())("m1").getOrNull())
    }

    @Test
    fun continueWatchingKeepsMoviesPartlyWatched() = runTest {
        val partial = MediaItem("m1", MediaType.MOVIE, "Partial", runtimeMs = 7_200_000, resumePositionMs = 600_000)
        val jellyfin = FakeJellyfinRepository().apply {
            resumable = listOf(
                partial,
                partial.copy(id = "m2", played = true),
                partial.copy(id = "m3", resumePositionMs = 2_000),
                MediaItem("s1", MediaType.SERIES, "Show", resumePositionMs = 600_000),
            )
        }

        assertEquals(listOf("m1"), GetResumableMoviesUseCase(jellyfin)().getOrNull().orEmpty().map { it.id })
    }

    private val person = PersonDetail(287, "Brad Pitt", null, null, emptyList(), emptyList())

    @Test
    fun seerrCastIdsOpenTheirPersonDirectly() = runTest {
        val seerr = FakeSeerrRepository().apply { personResult = Outcome.Ok(person) }

        GetPersonUseCase(seerr)("287", "Brad Pitt")

        assertEquals(listOf(287), seerr.personRequests)
    }

    @Test
    fun jellyfinCastAreFoundInSeerrByName() = runTest {
        val seerr = FakeSeerrRepository().apply {
            foundPersonId = Outcome.Ok(287)
            personResult = Outcome.Ok(person)
        }

        assertEquals(person, GetPersonUseCase(seerr)("3f2a9c", "Brad Pitt").getOrNull())
        assertEquals(listOf(287), seerr.personRequests)
    }

    @Test
    fun anActorSeerrDoesNotListIsNotFound() = runTest {
        val seerr = FakeSeerrRepository()

        assertEquals(Outcome.Err(AppError.NotFound), GetPersonUseCase(seerr)("3f2a9c", "Nobody"))
        assertTrue(seerr.personRequests.isEmpty())
    }
}
