package com.meridian.domain.usecase

import com.meridian.domain.model.AppSettings
import com.meridian.domain.model.EpgProgram
import com.meridian.domain.model.KeyAction
import com.meridian.domain.model.KeyBindings
import com.meridian.domain.model.RemoteKey
import com.meridian.domain.model.SyncTarget
import com.meridian.domain.model.VideoQuality
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class SettingsUseCasesTest {
    private val hour = 3_600_000L
    private val now = 1_795_000_000_000L

    @Test
    fun `background sync is scheduled only while auto sync is enabled`() = runTest {
        val sync = FakeSyncRepository()
        val settings = FakeSettingsRepository()
        val start = StartBackgroundSyncUseCase(sync, settings)

        start()
        assertEquals(1 to 0, sync.scheduled to sync.cancelled)

        UpdateSettingsUseCase(settings).invoke { it.copy(autoSyncOnLaunch = false) }
        start()
        assertEquals(1 to 1, sync.scheduled to sync.cancelled)
    }

    @Test
    fun `every launch refreshes the channel list while auto sync is on`() = runTest {
        val sync = FakeSyncRepository()
        val settings = FakeSettingsRepository()
        val start = StartBackgroundSyncUseCase(sync, settings)

        start()
        start()
        assertEquals(2, sync.launchSyncs)

        UpdateSettingsUseCase(settings).invoke { it.copy(autoSyncOnLaunch = false) }
        start()
        assertEquals(2, sync.launchSyncs)
    }

    @Test
    fun `auto sync is on by default`() {
        assertTrue(AppSettings().autoSyncOnLaunch)
    }

    @Test
    fun `reloading the guide clears it and forces an epg sync`() = runTest {
        val sync = FakeSyncRepository()
        val epg = FakeEpgRepository(listOf(EpgProgram(1, 1, "a", "Show", null, now, now + hour)))

        ReloadEpgUseCase(epg, sync)()

        assertNull(epg.bounds(1))
        assertEquals(listOf(setOf(SyncTarget.EPG) to true), sync.requests)
    }

    @Test
    fun `guide window follows the stored programmes`() = runTest {
        val utc = ZoneId.of("UTC")
        val clock = FakeClock(now)
        val empty = GetEpgWindowUseCase(FakeEpgRepository(), clock)(1, utc)
        assertEquals(-1..1, empty.dayOffsets)

        val stored = FakeEpgRepository(
            listOf(EpgProgram(1, 1, "a", "Old", null, now - 5 * 24 * hour, now - 5 * 24 * hour + hour)),
        )
        val window = GetEpgWindowUseCase(stored, clock)(1, utc)
        assertEquals(-5, window.dayOffsets.first)
        assertEquals(1, window.dayOffsets.last)
        assertEquals(-1..1, GetEpgWindowUseCase(stored, clock)(null, utc).dayOffsets)
    }

    @Test
    fun `key bindings default to the documented actions`() {
        val keys = KeyBindings()
        assertEquals(KeyAction.NEXT_CHANNEL, keys[RemoteKey.DPAD_UP])
        assertEquals(KeyAction.PREVIOUS_CHANNEL, keys[RemoteKey.DPAD_DOWN])
        assertEquals(KeyAction.SEEK_BACK, keys[RemoteKey.DPAD_LEFT])
        assertEquals(KeyAction.SEEK_FORWARD, keys[RemoteKey.DPAD_RIGHT])
        assertEquals(KeyAction.CHANNEL_LIST, keys[RemoteKey.OK_SHORT])
        assertEquals(KeyAction.TOGGLE_FAVORITE, keys[RemoteKey.OK_LONG])
        assertEquals(KeyAction.CHANNEL_KEYS_NORMAL, keys[RemoteKey.CHANNEL_KEYS])
        assertEquals(KeyAction.EXIT_PLAYER, keys[RemoteKey.BACK])
        for (key in RemoteKey.entries) assertEquals(KeyBindings.defaultFor(key), KeyBindings.optionsFor(key).first())
    }

    @Test
    fun `key bindings accept only actions a key supports and store only changes`() {
        val keys = KeyBindings()
            .with(RemoteKey.DPAD_UP, KeyAction.SHOW_HUD)
            .with(RemoteKey.BACK, KeyAction.TOGGLE_FAVORITE)
            .with(RemoteKey.OK_SHORT, KeyAction.CHANNEL_LIST)

        assertEquals(KeyAction.SHOW_HUD, keys[RemoteKey.DPAD_UP])
        assertEquals(KeyAction.EXIT_PLAYER, keys[RemoteKey.BACK])
        assertEquals(mapOf(RemoteKey.DPAD_UP to KeyAction.SHOW_HUD), keys.customized)
        assertEquals(KeyBindings(), keys.with(RemoteKey.DPAD_UP, KeyAction.NEXT_CHANNEL))
        // A stored value that is no longer valid for its key falls back to the default.
        assertEquals(KeyAction.EXIT_PLAYER, KeyBindings(mapOf(RemoteKey.BACK to KeyAction.SEEK_BACK))[RemoteKey.BACK])
    }

    @Test
    fun `epg offset snaps to half hours within twelve hours`() {
        assertEquals(0, AppSettings.normalizeEpgOffset(10))
        assertEquals(30, AppSettings.normalizeEpgOffset(20))
        assertEquals(-90, AppSettings.normalizeEpgOffset(-90))
        assertEquals(720, AppSettings.normalizeEpgOffset(5_000))
        assertEquals(-720, AppSettings.normalizeEpgOffset(-5_000))
        assertEquals(90 * 60_000L, AppSettings(epgOffsetMinutes = 90).epgOffsetMs)
    }

    @Test
    fun `auto quality is uncapped and every other quality has a cap`() {
        assertNull(VideoQuality.AUTO.maxBitrate)
        val capped = VideoQuality.entries - VideoQuality.AUTO
        assertEquals(listOf(20_000_000, 8_000_000, 4_000_000, 1_500_000), capped.map { it.maxBitrate })
        assertEquals(listOf(1080, 1080, 720, 480), capped.map { it.maxHeight })
    }
}
