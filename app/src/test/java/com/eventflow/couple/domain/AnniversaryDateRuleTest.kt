package com.eventflow.couple.domain

import com.eventflow.couple.data.db.AnniversaryKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class AnniversaryDateRuleTest {

    private val today = LocalDate.parse("2026-12-17")
    private val yesterday = LocalDate.parse("2026-12-16")
    private val tomorrow = LocalDate.parse("2026-12-18")

    @Test
    fun together_allowsPastAndToday_rejectsFuture() {
        assertTrue(AnniversaryDateRule.isAllowed(AnniversaryKind.TOGETHER, yesterday, today))
        assertTrue(AnniversaryDateRule.isAllowed(AnniversaryKind.TOGETHER, today, today))
        assertFalse(AnniversaryDateRule.isAllowed(AnniversaryKind.TOGETHER, tomorrow, today))
    }

    @Test
    fun birthday_allowsPastAndToday_rejectsFuture() {
        assertTrue(AnniversaryDateRule.isAllowed(AnniversaryKind.BIRTHDAY, LocalDate.parse("2002-05-20"), today))
        assertTrue(AnniversaryDateRule.isAllowed(AnniversaryKind.BIRTHDAY, today, today))
        assertFalse(AnniversaryDateRule.isAllowed(AnniversaryKind.BIRTHDAY, tomorrow, today))
    }

    @Test
    fun countdown_allowsTodayAndFuture_rejectsPast() {
        assertTrue(AnniversaryDateRule.isAllowed(AnniversaryKind.COUNTDOWN, today, today))
        assertTrue(AnniversaryDateRule.isAllowed(AnniversaryKind.COUNTDOWN, LocalDate.parse("2027-01-01"), today))
        assertFalse(AnniversaryDateRule.isAllowed(AnniversaryKind.COUNTDOWN, yesterday, today))
    }

    @Test
    fun other_allowsAnyDate() {
        assertTrue(AnniversaryDateRule.isAllowed(AnniversaryKind.OTHER, yesterday, today))
        assertTrue(AnniversaryDateRule.isAllowed(AnniversaryKind.OTHER, today, today))
        assertTrue(AnniversaryDateRule.isAllowed(AnniversaryKind.OTHER, tomorrow, today))
        assertTrue(AnniversaryDateRule.isAllowed("UNKNOWN_KIND", tomorrow, today))
    }

    @Test
    fun yearRange_followsKind() {
        assertEquals(1900..2026, AnniversaryDateRule.yearRange(AnniversaryKind.BIRTHDAY, today))
        assertEquals(1900..2026, AnniversaryDateRule.yearRange(AnniversaryKind.TOGETHER, today))
        assertEquals(2026..2076, AnniversaryDateRule.yearRange(AnniversaryKind.COUNTDOWN, today))
        assertEquals(1900..2076, AnniversaryDateRule.yearRange(AnniversaryKind.OTHER, today))
    }

    @Test
    fun invalidMessage_onlyForRestrictedKinds() {
        assertNotNull(AnniversaryDateRule.invalidMessage(AnniversaryKind.TOGETHER))
        assertNotNull(AnniversaryDateRule.invalidMessage(AnniversaryKind.BIRTHDAY))
        assertNotNull(AnniversaryDateRule.invalidMessage(AnniversaryKind.COUNTDOWN))
        assertNull(AnniversaryDateRule.invalidMessage(AnniversaryKind.OTHER))
    }
}
