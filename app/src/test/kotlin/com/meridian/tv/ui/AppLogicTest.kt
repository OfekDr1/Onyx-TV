package com.meridian.tv.ui

import com.meridian.domain.logic.RecordingPlanner
import com.meridian.domain.model.ChannelGroup
import com.meridian.domain.model.PlaybackRequest
import com.meridian.tv.recording.ActiveCaptures
import com.meridian.tv.recording.RecordingTrigger
import com.meridian.tv.ui.util.initialsOf
import com.meridian.tv.ui.util.TimeText
import java.io.File
import java.time.ZoneId
import kotlinx.coroutines.Job
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLogicTest {
    // region Playback routes

    @Test
    fun everyPlaybackRequestSurvivesTheRoute() {
        val requests = listOf(
            PlaybackRequest.Live("xtream:1:4021", ChannelGroup.Category("12/ספורט & news")),
            PlaybackRequest.Live("m3u:2:http://host/a b?c=d&e=f", ChannelGroup.Favorites),
            PlaybackRequest.Live("id", ChannelGroup.All),
            PlaybackRequest.Catchup("xtream:1:77", 1_750_000_000_000L, 1_750_003_600_000L, "חדשות הערב / Evening News 100%"),
            PlaybackRequest.Catchup("xtream:1:77", 10L, 20L, ""),
            PlaybackRequest.Vod("5f3c9a0e1b2d4c6f8a7b9c0d1e2f3a4b", fromStart = true),
            PlaybackRequest.Vod("item", fromStart = false),
            PlaybackRequest.RecordingFile(42L),
        )
        for (request in requests) {
            val encoded = PlaybackRoute.encode(request)
            assertTrue("Route must need no escaping: $encoded", encoded.all { it in '0'..'9' || it in 'a'..'f' })
            assertEquals(request, PlaybackRoute.decode(encoded))
        }
    }

    @Test
    fun malformedRoutesDecodeToNothing() {
        assertNull(PlaybackRoute.decode(null))
        assertNull(PlaybackRoute.decode(""))
        assertNull(PlaybackRoute.decode("zz"))
        assertNull(PlaybackRoute.decode("abc"))
        assertNull(PlaybackRoute.decode(PlaybackRoute.hex("live")))
        assertNull(PlaybackRoute.decode(PlaybackRoute.hex("unknown\u001Fx")))
        assertNull(PlaybackRoute.decode(PlaybackRoute.hex("recording\u001Fnot-a-number")))
    }

    @Test
    fun itemIdsRoundTripThroughDetailRoutes() {
        val id = "a1b2/c3 d4"
        assertEquals(id, Routes.itemId(Routes.movie(id).removePrefix("movie/")))
        assertEquals(id, Routes.itemId(Routes.series(id).removePrefix("series/")))
        assertEquals("source?id=-1", Routes.sourceEditor(null))
        assertEquals("source?id=7", Routes.sourceEditor(7))
    }

    // endregion

    // region Recording triggers

    @Test
    fun aFutureRecordingIsArmedSlightlyBeforeItsStart() {
        val now = 1_000_000_000L
        val start = now + 3_600_000L
        val trigger = RecordingTrigger.plan(start, now)
        val armAt = RecordingPlanner.armTimeMs(start)
        assertEquals(RecordingTrigger.ArmAt(armAt, armAt - now + RecordingTrigger.BACKUP_LAG_MS), trigger)
        assertTrue(armAt < start)
    }

    @Test
    fun aRecordingThatIsDueStartsImmediately() {
        val now = 1_000_000_000L
        assertEquals(RecordingTrigger.StartNow, RecordingTrigger.plan(now - 60_000L, now))
        assertEquals(RecordingTrigger.StartNow, RecordingTrigger.plan(now, now))
        // Inside the lead time: there is no point arming an alarm for the past.
        assertEquals(RecordingTrigger.StartNow, RecordingTrigger.plan(now + RecordingPlanner.START_LEAD_MS, now))
    }

    @Test
    fun aRecordingIsCapturedOnlyOnceAndStoppingCancelsIt() {
        val captures = ActiveCaptures()
        val first = Job()
        val second = Job()
        assertTrue(captures.register(7, first))
        assertFalse(captures.register(7, second))
        assertTrue(captures.isActive(7))

        // A job that lost the race must not clear the winner's registration.
        captures.unregister(7, second)
        assertTrue(captures.isActive(7))

        captures.stop(7)
        assertTrue(first.isCancelled)
        assertFalse(second.isCancelled)

        captures.unregister(7, first)
        assertFalse(captures.isActive(7))
        captures.stop(7)
    }

    // endregion

    // region Formatting

    @Test
    fun positionsAreFormattedAsClockTime() {
        assertEquals("0:00", TimeText.position(0))
        assertEquals("0:00", TimeText.position(-500))
        assertEquals("4:31", TimeText.position(271_000))
        assertEquals("1:02:07", TimeText.position(3_727_000))
    }

    @Test
    fun clockUsesTheViewersZone() {
        val zone = ZoneId.of("Asia/Jerusalem")
        // 2025-01-15T18:30:00Z is 20:30 in Israel (UTC+2 in winter).
        val time = 1_736_965_800_000L
        assertEquals("20:30", TimeText.clock(time, zone))
        assertEquals("20:30 – 21:15", TimeText.range(time, time + 45 * 60_000L, zone))
        assertEquals(45, TimeText.minutesOf(45 * 60_000L))
    }

    @Test
    fun channelInitialsFallBackForMissingLogos() {
        assertEquals("K1", initialsOf("Kan 11"))
        assertEquals("SP", initialsOf("sport"))
        assertEquals("?", initialsOf("  "))
    }

    // endregion

    // region Localisation

    private fun stringsOf(folder: String): Map<String, String> {
        val candidates = listOf(File("src/main/res/$folder/strings.xml"), File("app/src/main/res/$folder/strings.xml"))
        val file = candidates.first { it.exists() }
        val pattern = Regex("""<string name="([^"]+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)
        return pattern.findAll(file.readText(Charsets.UTF_8)).associate { it.groupValues[1] to it.groupValues[2] }
    }

    /** Each plural's quantities and their texts, by plural name. */
    private fun pluralsOf(folder: String): Map<String, Map<String, String>> {
        val candidates = listOf(File("src/main/res/$folder/strings.xml"), File("app/src/main/res/$folder/strings.xml"))
        val text = candidates.first { it.exists() }.readText(Charsets.UTF_8)
        val plural = Regex("""<plurals name="([^"]+)">(.*?)</plurals>""", RegexOption.DOT_MATCHES_ALL)
        val item = Regex("""<item quantity="([^"]+)">(.*?)</item>""")
        return plural.findAll(text).associate { match ->
            match.groupValues[1] to item.findAll(match.groupValues[2]).associate { it.groupValues[1] to it.groupValues[2] }
        }
    }

    @Test
    fun pluralsExistInBothLanguagesAndAlwaysCoverTheGeneralCase() {
        val english = pluralsOf("values")
        val hebrew = pluralsOf("values-iw")
        assertEquals(setOf("count_channels", "count_programs", "count_titles", "recording_episode_count"), english.keys)
        assertEquals(english.keys, hebrew.keys)
        for (name in english.keys) {
            assertEquals(listOf("%1\$d"), placeholders(english.getValue(name).getValue("other")))
            assertEquals(listOf("%1\$d"), placeholders(hebrew.getValue(name).getValue("other")))
            // Hebrew has a dual form, which English does not.
            assertTrue(hebrew.getValue(name).keys.containsAll(listOf("one", "two", "other")))
        }
    }

    private fun placeholders(value: String): List<String> =
        Regex("""%\d+\$[sd]""").findAll(value).map { it.value }.sorted().toList()

    @Test
    fun englishAndHebrewDefineExactlyTheSameStrings() {
        val english = stringsOf("values")
        val hebrew = stringsOf("values-iw")
        assertTrue(english.size > 100)
        assertEquals(emptySet<String>(), english.keys - hebrew.keys)
        assertEquals(emptySet<String>(), hebrew.keys - english.keys)
    }

    @Test
    fun translationsKeepTheSameFormatArguments() {
        val english = stringsOf("values")
        val hebrew = stringsOf("values-iw")
        for ((name, value) in english) {
            assertEquals("Format arguments differ for $name", placeholders(value), placeholders(hebrew.getValue(name)))
        }
    }

    @Test
    fun guideActionsCarryTheAgreedLabels() {
        val english = stringsOf("values")
        val hebrew = stringsOf("values-iw")
        assertEquals("Watch Catch-up", english["action_watch_catchup"])
        assertEquals("Watch Live", english["action_watch_live"])
        assertEquals("Record", english["action_record"])
        assertEquals("צפייה בארכיון", hebrew["action_watch_catchup"])
        assertEquals("צפייה בשידור חי", hebrew["action_watch_live"])
        assertEquals("הקלטה", hebrew["action_record"])
    }

    // endregion
}
