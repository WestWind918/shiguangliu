package com.eventflow.couple.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class WhisperPresetsTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = LocalDateTime.of(2026, 12, 16, 19, 30)

    @Test fun oneHourLater() {
        val t = WhisperPresets.resolve(WhisperPresets.ONE_HOUR, now, zone)
        assertEquals(LocalDateTime.of(2026, 12, 16, 20, 30), toLocal(t!!))
    }

    @Test fun tonightBeforeNine() {
        val t = WhisperPresets.resolve(WhisperPresets.TONIGHT, now, zone)
        assertEquals(LocalDateTime.of(2026, 12, 16, 21, 0), toLocal(t!!))
    }

    @Test fun tonightAfterNineRollsToTomorrow() {
        val late = LocalDateTime.of(2026, 12, 16, 22, 5)
        val t = WhisperPresets.resolve(WhisperPresets.TONIGHT, late, zone)
        assertEquals(LocalDateTime.of(2026, 12, 17, 21, 0), toLocal(t!!))
    }

    @Test fun tomorrowMorningIsNine() {
        val t = WhisperPresets.resolve(WhisperPresets.TOMORROW_MORNING, now, zone)
        assertEquals(LocalDateTime.of(2026, 12, 17, 9, 0), toLocal(t!!))
    }

    @Test fun threeDaysLater() {
        val t = WhisperPresets.resolve(WhisperPresets.THREE_DAYS, now, zone)
        assertEquals(LocalDateTime.of(2026, 12, 19, 19, 30), toLocal(t!!))
    }

    @Test fun customFutureTime() {
        val t = WhisperPresets.resolve(WhisperPresets.CUSTOM, now, zone, "2026-12-24", "21:05")
        assertEquals(LocalDateTime.of(2026, 12, 24, 21, 5), toLocal(t!!))
    }

    @Test fun customPastOrInvalidReturnsNull() {
        assertNull(WhisperPresets.resolve(WhisperPresets.CUSTOM, now, zone, "2026-12-16", "19:00"))
        assertNull(WhisperPresets.resolve(WhisperPresets.CUSTOM, now, zone, "2026-12-16", "19:30"))
        assertNull(WhisperPresets.resolve(WhisperPresets.CUSTOM, now, zone, "2026-13-40", "25:00"))
        assertNull(WhisperPresets.resolve(WhisperPresets.CUSTOM, now, zone, "", ""))
    }

    @Test fun labelsMatchPresetCount() {
        assertTrue(WhisperPresets.labels.size == 5)
    }

    private fun toLocal(millis: Long): LocalDateTime =
        java.time.Instant.ofEpochMilli(millis).atZone(zone).toLocalDateTime()
}
