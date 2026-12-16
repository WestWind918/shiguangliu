package com.eventflow.couple.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MilestoneMathTest {

    private fun d(text: String): LocalDate = LocalDate.parse(text)

    @Test
    fun togetherDayNumber_startsAtOne_andFutureReturnsZero() {
        val start = d("2026-12-01")
        assertEquals(1L, MilestoneMath.togetherDayNumber(start, d("2026-12-01")))
        assertEquals(2L, MilestoneMath.togetherDayNumber(start, d("2026-12-02")))
        assertEquals(31L, MilestoneMath.togetherDayNumber(start, d("2026-12-31")))
        assertEquals(0L, MilestoneMath.togetherDayNumber(start, d("2026-11-30")))
        assertEquals(1L, MilestoneMath.daysUntilTogether(start, d("2026-11-30")))
        assertEquals(0L, MilestoneMath.daysUntilTogether(start, d("2026-12-01")))
    }

    @Test
    fun milestones_monthly30Days_thenYearlyAnniversary() {
        val start = d("2026-12-01")
        val all = MilestoneMath.milestones(start)
        val full = all.first { it.label == "满月" }
        assertEquals(30L, full.dayNumber)
        assertEquals(d("2026-12-30"), full.target)

        val month3 = all.first { it.label == "3 个月" }
        assertEquals(90L, month3.dayNumber)
        assertEquals(d("2027-02-28"), month3.target)

        val day100 = all.first { it.label == "100 天" }
        assertEquals(100L, day100.dayNumber)
        assertEquals(d("2027-03-10"), day100.target)

        val day520 = all.first { it.label == "520 天" }
        assertEquals(520L, day520.dayNumber)
        assertEquals(d("2028-05-03"), day520.target)

        val firstYear = all.first { it.label.startsWith("1 周年") }
        assertEquals(d("2027-12-01"), firstYear.target)
        assertEquals(366L, firstYear.dayNumber) // 2027-12-01 ~ 2026-12-01 跨 2027 非闰?见下方独立用例

        // 满月只到 11 个月：不存在 12 个月 / 360 天
        assertTrue(all.none { it.label == "12 个月" })
    }

    @Test
    fun yearlyAnniversary_isCalendarYear_handlesLeapDay() {
        val leap = d("2024-02-29")
        val all = MilestoneMath.milestones(leap)
        val first = all.first { it.label.startsWith("1 周年") }
        assertEquals(d("2025-02-28"), first.target)
        val second = all.first { it.label == "2 周年" }
        assertEquals(d("2026-02-28"), second.target)
        val fourth = all.first { it.label == "4 周年" }
        assertEquals(d("2028-02-29"), fourth.target)
    }

    @Test
    fun status_todayHitsAndUpcoming() {
        val start = d("2026-12-01")
        // 第 30 天 = 2026-12-30
        val s = MilestoneMath.status(start, d("2026-12-30"))
        assertEquals(1, s.today.size)
        assertEquals("满月", s.today.first().label)
        // 下一个未到的里程碑是第 60 天（2027-01-29）
        assertEquals("2 个月", s.upcoming?.label)
        assertEquals(d("2027-01-29"), s.upcoming?.target)

        // 在生日/里程碑之间普通一天
        val mid = MilestoneMath.status(start, d("2026-12-10"))
        assertTrue(mid.today.isEmpty())
        assertEquals("满月", mid.upcoming?.label)

        // 1 周年当天：命中周年，第 100 天(2027-03-10) 已过去
        val anniv = MilestoneMath.status(start, d("2027-12-01"))
        assertTrue(anniv.today.any { it.label.startsWith("1 周年") })
        // 下一个里程碑应是 520 天？520 天 = 2028-05-03 晚于 2028-12-01 的 2 周年？比对顺序
        val expectedNext = MilestoneMath.milestones(start).first { it.target > d("2027-12-01") }
        assertEquals(expectedNext, anniv.upcoming)
    }

    @Test
    fun birthdayOrdinal_countsFromFirstBirthdayAfterTogether() {
        val birthday = d("1998-12-20")
        // 在一起 2026-12-01，今年生日 12-20 是第 1 个
        assertEquals(1, MilestoneMath.birthdayOrdinal(birthday, d("2026-12-01"), d("2026-12-20")))
        // 第二年就是第 2 个
        assertEquals(2, MilestoneMath.birthdayOrdinal(birthday, d("2026-12-01"), d("2027-12-20")))
        // 在一起 2026-12-25（今年生日已过），明年才是第 1 个
        assertEquals(1, MilestoneMath.birthdayOrdinal(birthday, d("2026-12-25"), d("2027-12-20")))
        // 落点早于在一起日期：不算
        assertNull(MilestoneMath.birthdayOrdinal(birthday, d("2026-12-25"), d("2026-12-20")))
    }

    @Test
    fun birthdayOrdinal_sameDayAsTogether_isFirst() {
        val birthday = d("2000-12-01")
        assertEquals(1, MilestoneMath.birthdayOrdinal(birthday, d("2026-12-01"), d("2026-12-01")))
    }

    @Test
    fun birthdayOrdinalNote_distinguishesWhoAndFutureTense() {
        // 还没到生日：说「这将是」，不说成已经陪 TA 过了
        assertEquals(
            "这将是你陪 TA 过的第 2 个生日",
            MilestoneMath.birthdayOrdinalNote(forSelf = false, ordinal = 2, isToday = false)
        )
        assertEquals(
            "这将是 TA 陪你过的第 2 个生日",
            MilestoneMath.birthdayOrdinalNote(forSelf = true, ordinal = 2, isToday = false)
        )
        // 当天
        assertEquals(
            "今天是你陪 TA 过的第 1 个生日",
            MilestoneMath.birthdayOrdinalNote(forSelf = false, ordinal = 1, isToday = true)
        )
        assertEquals(
            "今天是 TA 陪你过的第 1 个生日",
            MilestoneMath.birthdayOrdinalNote(forSelf = true, ordinal = 1, isToday = true)
        )
    }
}
