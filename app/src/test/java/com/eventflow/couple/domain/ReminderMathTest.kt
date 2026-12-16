package com.eventflow.couple.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class ReminderMathTest {

    private fun d(text: String): LocalDate = LocalDate.parse(text)
    private fun item(id: String, title: String, date: String, kind: String, repeat: Boolean = false) =
        AnniversaryLite(id, title, date, kind, repeat)

    @Test
    fun birthday_todayIncludesOrdinal_afterTogether() {
        val items = listOf(
            AnniversaryLite("t", "在一起", "2026-12-01", "TOGETHER", true),
            item("b", "TA 的生日", "1998-12-20", "BIRTHDAY", true)
        )
        val events = ReminderMath.eventsFor(d("2026-12-20"), items)
        val b = events.first { it.key.startsWith("birthday:b:2026-12-20:today") }
        assertTrue(b.message.contains("第 1 个生日"))
        // 当天 + 明天两种提醒不会同时出现
        assertTrue(events.none { it.key.startsWith("birthday:b:2026-12-20:tomorrow") })
    }

    @Test
    fun birthday_tomorrowReminder() {
        val items = listOf(item("b", "TA 的生日", "1998-12-20", "BIRTHDAY", true))
        val events = ReminderMath.eventsFor(d("2026-12-19"), items)
        assertEquals(1, events.size)
        assertEquals("明天是「TA 的生日」", events.first().title)
    }

    @Test
    fun together_milestoneTodayAndTomorrow() {
        val items = listOf(AnniversaryLite("t", "在一起", "2026-12-01", "TOGETHER", true))
        // 满月 = 第 30 天 = 2026-12-30
        val today = ReminderMath.eventsFor(d("2026-12-30"), items)
        assertTrue(today.any { it.title == "今天是在一起第 30 天" && it.message.contains("满月") })
        // 提前一天只发一次「明天满月」
        val eve = ReminderMath.eventsFor(d("2026-12-29"), items)
        assertTrue(eve.any { it.title == "明天是在一起第 30 天" })
        // 普通一天：无提醒
        assertTrue(ReminderMath.eventsFor(d("2026-12-15"), items).isEmpty())
    }

    @Test
    fun together_yearlyLeapHandledByMilestone() {
        val items = listOf(AnniversaryLite("t", "在一起", "2024-02-29", "TOGETHER", true))
        val events = ReminderMath.eventsFor(d("2025-02-28"), items)
        assertTrue(events.any { it.message.contains("1 周年") })
    }

    @Test
    fun countdown_todayAndTomorrow_only() {
        val items = listOf(item("c", "去旅行", "2027-01-10", "COUNTDOWN"))
        val day = ReminderMath.eventsFor(d("2027-01-10"), items)
        assertEquals(1, day.size)
        assertEquals("今天就是约定日", day.first().title)
        val eve = ReminderMath.eventsFor(d("2027-01-09"), items)
        assertEquals("明天就是约定日", eve.first().title)
        assertTrue(ReminderMath.eventsFor(d("2027-01-11"), items).isEmpty())
    }

    @Test
    fun other_repeatYearly_vs_oneOff() {
        val yearly = listOf(item("o", "第一次见面", "2025-05-20", "OTHER", true))
        assertTrue(ReminderMath.eventsFor(d("2026-05-20"), yearly).any { it.title == "今天是「第一次见面」" })
        val once = listOf(item("o", "第一次见面", "2025-05-20", "OTHER", false))
        assertTrue(ReminderMath.eventsFor(d("2026-05-20"), once).isEmpty())
        assertTrue(ReminderMath.eventsFor(d("2025-05-20"), once).any { it.title == "今天是重要的日子" })
    }

    @Test
    fun birthday_selfWordingDoesNotSayAccompanyTa() {
        val items = listOf(
            AnniversaryLite("t", "在一起", "2026-12-01", "TOGETHER", true),
            AnniversaryLite("b", "我的生日", "1998-12-20", "BIRTHDAY", true, forSelf = true)
        )
        val events = ReminderMath.eventsFor(d("2026-12-20"), items)
        val b = events.first { it.key.startsWith("birthday:b:2026-12-20:today") }
        assertTrue(b.message.contains("TA 陪你过的第 1 个生日"))
        assertTrue(b.message.startsWith("生日快乐"))
    }

    @Test
    fun birthday_partnerWordingSaysAccompanyTa() {
        val items = listOf(
            AnniversaryLite("t", "在一起", "2026-12-01", "TOGETHER", true),
            AnniversaryLite("b", "TA 的生日", "1998-12-20", "BIRTHDAY", true, forSelf = false)
        )
        val events = ReminderMath.eventsFor(d("2026-12-20"), items)
        val b = events.first { it.key.startsWith("birthday:b:2026-12-20:today") }
        assertTrue(b.message.contains("你陪 TA 过的第 1 个生日"))
    }

    @Test
    fun together_togetherDateNotDuplicatedAsYearlyAnniversary() {
        // 在一起起始日当天不重复发「某纪念日」事件；周年由里程碑统一发
        val items = listOf(AnniversaryLite("t", "在一起", "2026-12-01", "TOGETHER", true))
        val events = ReminderMath.eventsFor(d("2026-12-01"), items)
        assertTrue(events.none { it.key.startsWith("yearly:t") })
    }
}
