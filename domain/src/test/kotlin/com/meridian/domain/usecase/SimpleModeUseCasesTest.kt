package com.meridian.domain.usecase

import com.meridian.domain.model.AppSettings
import com.meridian.domain.model.Channel
import com.meridian.domain.model.ChannelGroup
import com.meridian.domain.model.IptvSource
import com.meridian.domain.model.PlaybackRequest
import com.meridian.domain.model.SourceType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class SimpleModeUseCasesTest {
    private val settings = FakeSettingsRepository(AppSettings())
    private val enable = EnableSimpleModeUseCase(settings)
    private val exit = ExitSimpleModeUseCase(settings)

    private val news = Channel(id = "1:x:10", sourceId = 1, number = 10, name = "News", epgChannelId = "news")
    private val sports = Channel(id = "2:x:20", sourceId = 1, number = 20, name = "Sports", epgChannelId = "sports")
    private val start = SimpleModeStartUseCase(
        settings,
        FakeSourceRepository(IptvSource(id = 1, name = "Test", type = SourceType.M3U)),
        FakeChannelRepository(listOf(news, sports)),
        LiveSelectionUseCase(settings),
    )

    @Test
    fun enablingNeedsAFourDigitPinAndStoresNoDigits() = runTest {
        assertFalse(enable("123"))
        assertFalse(settings.current().simpleMode)
        assertNull(settings.simpleModePin())

        assertTrue(enable("2580"))
        assertTrue(settings.current().simpleMode)
        assertNotNull(settings.simpleModePin())
    }

    @Test
    fun leavingNeedsTheSamePin() = runTest {
        enable("2580")

        assertFalse(exit("1111"))
        assertFalse(exit("258"))
        assertTrue(settings.current().simpleMode)

        assertTrue(exit("2580"))
        assertFalse(settings.current().simpleMode)
    }

    @Test
    fun launchStaysOutOfTheWayWhileTheModeIsOff() = runTest {
        assertNull(start())
    }

    @Test
    fun launchResumesTheLastWatchedChannel() = runTest {
        enable("2580")
        settings.setLastWatchedChannelId("2:x:20")

        assertEquals(PlaybackRequest.Live("2:x:20", ChannelGroup.All), start())
    }

    @Test
    fun launchFallsBackToTheFirstChannel() = runTest {
        enable("2580")

        assertEquals(PlaybackRequest.Live("1:x:10", ChannelGroup.All), start())
    }
}
