package com.eventflow.couple.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

class AnniversaryMathTest {

    private fun d(text: String): LocalDate = LocalDate.parse(text)

    private fun assertStatus(
        expectedPhase: AnniversaryPhase,
        expectedDays: Long,
        expectedTarget: String,
        date: LocalDate,
        repeatYearly: Boolean,
        today: LocalDate
    ) {
        val s = AnniversaryMath.status(date, repeatYearly, today)
        assertEquals(expectedPhase, s.phase)
        assertEquals(expectedDays, s.days)
        assertEquals(d(expectedTarget), s.targetDate)
    }

    @Test
    fun nonRepeating_today_tomorrow_yesterday() {
        val date = d("2026-12-25")
        assertStatus(AnniversaryPhase.TODAY, 0, "2026-12-25", date, false, d("2026-12-25"))
        assertStatus(AnniversaryPhase.UPCOMING, 1, "2026-12-25", date, false, d("2026-12-24"))
        assertStatus(AnniversaryPhase.PAST, 1, "2026-12-25", date, false, d("2026-12-26"))
        assertStatus(AnniversaryPhase.PAST, 365, "2025-12-15", d("2025-12-15"), false, d("2026-12-15"))
    }

    @Test
    fun nonRepeating_crossYearAndCrossMidnightBoundary() {
        // 跨年倒计时：12 月 31 日看 1 月 1 日
        assertStatus(AnniversaryPhase.UPCOMING, 1, "2027-01-01", d("2027-01-01"), false, d("2026-12-31"))
        // 零点之后同一条记录从“还有 1 天”变成“就是今天”，再到“已经 1 天”
        assertStatus(AnniversaryPhase.TODAY, 0, "2027-01-01", d("2027-01-01"), false, d("2027-01-01"))
        assertStatus(AnniversaryPhase.PAST, 1, "2027-01-01", d("2027-01-01"), false, d("2027-01-02"))
        assertStatus(AnniversaryPhase.PAST, 1, "2026-12-31", d("2026-12-31"), false, d("2027-01-01"))
    }

    @Test
    fun repeating_findsNextOccurrenceAcrossYear() {
        val date = d("2020-12-31")
        // 生日在 12 月 31 日：12 月 30 日看是明天，12 月 31 日是今天
        assertStatus(AnniversaryPhase.UPCOMING, 1, "2026-12-31", date, true, d("2026-12-30"))
        assertStatus(AnniversaryPhase.TODAY, 0, "2026-12-31", date, true, d("2026-12-31"))
        // 12 月 31 日一过，滚到明年 12 月 31 日
        assertStatus(AnniversaryPhase.UPCOMING, 364, "2027-12-31", date, true, d("2027-01-01"))
    }

    @Test
    fun repeating_crossYearDay() {
        // 每年 1 月 1 日：今天 12 月 31 日
        assertStatus(AnniversaryPhase.UPCOMING, 1, "2027-01-01", d("1995-01-01"), true, d("2026-12-31"))
        // 每年 12 月 31 日：今天 1 月 1 日，要等 364 天
        assertStatus(AnniversaryPhase.UPCOMING, 364, "2027-12-31", d("2000-12-31"), true, d("2027-01-01"))
    }

    @Test
    fun repeating_feb29_fallsBackToFeb28InCommonYears() {
        val leapDay = d("2024-02-29")
        // 平年 2027：2 月 27 日看还有 1 天，落到 2 月 28 日
        assertStatus(AnniversaryPhase.UPCOMING, 1, "2027-02-28", leapDay, true, d("2027-02-27"))
        assertStatus(AnniversaryPhase.TODAY, 0, "2027-02-28", leapDay, true, d("2027-02-28"))
        // 平年 2 月 28 日之后，下一个落点是闰年 2028-02-29
        assertStatus(AnniversaryPhase.UPCOMING, 365, "2028-02-29", leapDay, true, d("2027-03-01"))
        // 闰年当天
        assertStatus(AnniversaryPhase.UPCOMING, 1, "2028-02-29", leapDay, true, d("2028-02-28"))
        assertStatus(AnniversaryPhase.TODAY, 0, "2028-02-29", leapDay, true, d("2028-02-29"))
    }

    @Test
    fun repeating_futureStartDate_doesNotPointBeforeStart() {
        // 起始日期在未来的每年重复：第一次落点不能早于起始日期
        val future = d("2028-03-01")
        val s = AnniversaryMath.status(future, true, d("2026-12-15"))
        assertEquals(AnniversaryPhase.UPCOMING, s.phase)
        assertEquals(d("2028-03-01"), s.targetDate)
        assertEquals(442L, s.days)
    }

    @Test
    fun headlineTexts() {
        assertEquals("就是今天", AnniversaryMath.status(d("2026-12-15"), false, d("2026-12-15")).headline())
        assertEquals("还有 2 天", AnniversaryMath.status(d("2026-12-17"), false, d("2026-12-15")).headline())
        assertEquals("已经 2 天", AnniversaryMath.status(d("2026-12-13"), false, d("2026-12-15")).headline())
    }

    @Test
    fun parseDate_rejectsInvalidAndImpossibleDays() {
        assertEquals(d("2026-12-25"), AnniversaryMath.parseDate("2026-12-25"))
        assertEquals(d("2024-02-29"), AnniversaryMath.parseDate(" 2024-02-29 "))
        assertNull(AnniversaryMath.parseDate("2026-02-29")) // 平年没有 2 月 29 日
        assertNull(AnniversaryMath.parseDate("2026-13-01"))
        assertNull(AnniversaryMath.parseDate("2026-2-3"))
        assertNull(AnniversaryMath.parseDate("2026/12/25"))
        assertNull(AnniversaryMath.parseDate(""))
    }

    @Test
    fun millisUntilNextMidnight_beforeAndAtMidnight() {
        val zone = ZoneId.of("Asia/Shanghai")
        val before = ZonedDateTime.of(2026, 12, 31, 23, 59, 30, 500_000_000, zone)
        assertEquals(29_500L, AnniversaryMath.millisUntilNextMidnight(before))

        val exactly = ZonedDateTime.of(2027, 1, 1, 0, 0, 0, 0, zone)
        assertEquals(86_400_000L, AnniversaryMath.millisUntilNextMidnight(exactly))
    }
}
