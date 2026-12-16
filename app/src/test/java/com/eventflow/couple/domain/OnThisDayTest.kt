package com.eventflow.couple.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class OnThisDayTest {

    private data class Item(val id: String, val date: String)

    private val today = LocalDate.of(2026, 12, 16)

    @Test
    fun matchesSameMonthDayInEarlierYearOnly() {
        val items = listOf(
            Item("lastYear", "2025-12-16"),
            Item("today", "2026-12-16"),
            Item("yesterday", "2025-12-15"),
            Item("nextMonth", "2025-01-16")
        )
        val result = OnThisDay.matches(items, today) { it.date }
        assertEquals(listOf("lastYear"), result.map { it.item.id })
        assertEquals(2025, result.first().year)
        assertEquals(1, result.first().yearsAgo)
    }

    @Test
    fun multipleYearsSortedByMostRecent() {
        val items = listOf(
            Item("old", "2023-12-16"),
            Item("recent", "2025-12-16"),
            Item("mid", "2024-12-16")
        )
        val result = OnThisDay.matches(items, today) { it.date }
        assertEquals(listOf("recent", "mid", "old"), result.map { it.item.id })
        assertEquals(listOf(1, 2, 3), result.map { it.yearsAgo })
    }

    @Test
    fun invalidOrBlankDatesAreSkipped() {
        val items = listOf(
            Item("bad", "2025-13-99"),
            Item("blank", ""),
            Item("ok", "2025-12-16")
        )
        val result = OnThisDay.matches(items, today) { it.date }
        assertEquals(listOf("ok"), result.map { it.item.id })
    }

    @Test
    fun noHistoryReturnsEmpty() {
        val items = listOf(Item("today", "2026-12-16"), Item("future", "2027-12-16"))
        assertTrue(OnThisDay.matches(items, today) { it.date }.isEmpty())
    }

    @Test
    fun limitKeepsMostRecentYears() {
        val items = (2018..2025).map { Item("y$it", "$it-12-16") }
        val result = OnThisDay.matches(items, today, limit = 3) { it.date }
        assertEquals(listOf("y2025", "y2024", "y2023"), result.map { it.item.id })
    }

    @Test
    fun leapDayMatchesOnlyOnFeb29() {
        val items = listOf(Item("leap", "2024-02-29"))
        assertTrue(OnThisDay.matches(items, LocalDate.of(2027, 2, 28)) { it.date }.isEmpty())
        val hit = OnThisDay.matches(items, LocalDate.of(2028, 2, 29)) { it.date }
        assertEquals(listOf("leap"), hit.map { it.item.id })
        assertEquals(4, hit.first().yearsAgo)
    }
}
