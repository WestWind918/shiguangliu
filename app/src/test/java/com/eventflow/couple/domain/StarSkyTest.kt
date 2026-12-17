package com.eventflow.couple.domain

import com.eventflow.couple.data.db.CheckinEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class StarSkyTest {

    private val me = "uid-me"
    private val ta = "uid-ta"
    private val today = LocalDate.parse("2026-12-17")

    private fun star(uid: String, date: String, id: String = "${uid}_$date") =
        CheckinEntity(id = id, coupleId = "c1", uid = uid, date = date, createdAt = 0L)

    @Test
    fun empty_hasNoStarsAndZeroStreak() {
        val s = StarSky.summarize(emptyList(), me, ta, today)
        assertFalse(s.todayMine)
        assertFalse(s.todayPartner)
        assertEquals(0, s.totalStars)
        assertEquals(0, s.togetherDays)
        assertEquals(0, s.continuousDays)
        assertEquals(0, s.litDays)
    }

    @Test
    fun onlyMineToday_lightsOneStarWithoutTogether() {
        val s = StarSky.summarize(listOf(star(me, "2026-12-17")), me, ta, today)
        assertTrue(s.todayMine)
        assertFalse(s.todayPartner)
        assertEquals(1, s.myStars)
        assertEquals(0, s.partnerStars)
        assertEquals(1, s.totalStars)
        assertEquals(0, s.togetherDays)
        assertEquals(0, s.continuousDays)
        assertEquals(1, s.litDays)
    }

    @Test
    fun bothToday_countsTogetherAndStreak() {
        val list = listOf(
            star(me, "2026-12-15"), star(ta, "2026-12-15"),
            star(me, "2026-12-16"), star(ta, "2026-12-16"),
            star(me, "2026-12-17"), star(ta, "2026-12-17")
        )
        val s = StarSky.summarize(list, me, ta, today)
        assertTrue(s.todayBoth)
        assertEquals(3, s.myStars)
        assertEquals(3, s.partnerStars)
        assertEquals(3, s.togetherDays)
        assertEquals(3, s.continuousDays)
        assertEquals(3, s.litDays)
    }

    @Test
    fun streak_keepsYesterdayChain_whenTodayNotFinished() {
        // 今天还没人点：连击只数到昨天，不提前归零
        val list = listOf(
            star(me, "2026-12-14"), star(ta, "2026-12-14"),
            star(me, "2026-12-15"), star(ta, "2026-12-15"),
            star(me, "2026-12-16"), star(ta, "2026-12-16")
        )
        val s = StarSky.summarize(list, me, ta, today)
        assertFalse(s.todayMine)
        assertEquals(3, s.togetherDays)
        assertEquals(3, s.continuousDays)
    }

    @Test
    fun streak_isZero_whenYesterdayIncomplete_andGapBreaksChain() {
        // 昨天只有我点、今天也只有我点 → 没有连续同框
        val single = listOf(
            star(me, "2026-12-16"), star(ta, "2026-12-15"),
            star(me, "2026-12-17"), star(ta, "2026-12-15")
        )
        assertEquals(0, StarSky.summarize(single, me, ta, today).continuousDays)

        // 今天和前天同框，昨天缺 → 连续 1 天，累计 2 天
        val gap = listOf(
            star(me, "2026-12-15"), star(ta, "2026-12-15"),
            star(me, "2026-12-17"), star(ta, "2026-12-17")
        )
        val s = StarSky.summarize(gap, me, ta, today)
        assertEquals(2, s.togetherDays)
        assertEquals(1, s.continuousDays)
    }

    @Test
    fun differentDays_stillCountAsSeparateStarsNotTogether() {
        // 我 15 号点、TA 16 号点：两颗星，但 0 天同框
        val s = StarSky.summarize(
            listOf(star(me, "2026-12-15"), star(ta, "2026-12-16")),
            me, ta, today
        )
        assertEquals(2, s.totalStars)
        assertEquals(0, s.togetherDays)
        assertEquals(2, s.litDays)
    }

    @Test
    fun invalidDatesAndStrangersAreIgnored() {
        val s = StarSky.summarize(
            listOf(
                star(me, "2026-12-17"),
                star(me, "not-a-date", id = "bad"),
                star("uid-other", "2026-12-17"),
                star(me, "2026-02-30", id = "bad2")
            ),
            me, ta, today
        )
        assertEquals(1, s.myStars)
        assertEquals(0, s.partnerStars)
        assertEquals(0, s.togetherDays)
    }

    @Test
    fun milestones_areExactTogetherDays() {
        assertNull(StarSky.milestoneFor(0))
        assertNull(StarSky.milestoneFor(2))
        assertEquals(3, StarSky.milestoneFor(3))
        assertEquals(7, StarSky.milestoneFor(7))
        assertEquals(30, StarSky.milestoneFor(30))
        assertNull(StarSky.milestoneFor(31))
        assertEquals(listOf(3, 7), StarSky.unlockedMilestones(10))
        assertEquals(emptyList<Int>(), StarSky.unlockedMilestones(2))
        assertEquals(listOf(3, 7, 30, 100), StarSky.unlockedMilestones(100))
    }

    @Test
    fun monthWeeks_december2026_startsOnTuesdayColumn() {
        // 2026-12-01 是星期二：周一为第一列 → 第一行 [null, 1, 2, 3, 4, 5, 6]
        val weeks = StarSky.monthWeeks(YearMonth.of(2026, 12))
        assertEquals(5, weeks.size)
        assertEquals(listOf(null, 1, 2, 3, 4, 5, 6), weeks[0].map { it?.dayOfMonth })
        assertEquals(7, weeks[0].size)
        assertEquals(31, weeks.sumOf { row -> row.count { it != null } })
        assertTrue(weeks.last().drop(4).all { it == null }) // 31 号是周四，后面补空
    }

    @Test
    fun monthWeeks_leapFebruary_has29Days() {
        val weeks = StarSky.monthWeeks(YearMonth.of(2024, 2))
        // 2024-02-01 是星期四：前 3 格为空
        assertEquals(listOf(null, null, null, 1, 2, 3, 4), weeks[0].map { it?.dayOfMonth })
        assertEquals(29, weeks.sumOf { row -> row.count { it != null } })
        assertTrue(weeks.all { it.size == 7 })
    }

    @Test
    fun starSlot_isDeterministicAndInsideSkyBand() {
        val a = StarSky.starSlot(42)
        val b = StarSky.starSlot(42)
        assertEquals(a, b)
        for (i in 0 until StarSky.STAR_CAPACITY) {
            val slot = StarSky.starSlot(i)
            assertTrue("x out of band: ${slot.nx}", slot.nx in 0.07f..0.93f)
            assertTrue("y out of band: ${slot.ny}", slot.ny in 0.21f..0.68f)
        }
    }

    @Test
    fun starSlot_prefixesStayApart() {
        // 前 30 颗星两两之间不能太挤（R2 序列保证低差异铺开）
        val pts = (0 until 30).map { StarSky.starSlot(it) }
        var minDist = Float.MAX_VALUE
        for (i in pts.indices) for (j in i + 1 until pts.size) {
            val dx = pts[i].nx - pts[j].nx
            val dy = pts[i].ny - pts[j].ny
            minDist = minOf(minDist, dx * dx + dy * dy)
        }
        assertTrue("stars too close: $minDist", minDist > 0.0004f)
    }

    @Test
    fun starSlot_fillsWholeBandWhenMany() {
        // 满容量时四个象限都要有星，不能只堆在一角
        val pts = (0 until StarSky.STAR_CAPACITY).map { StarSky.starSlot(it) }
        val midX = 0.5f
        val midY = 0.355f
        val quadrants = pts.map { (it.nx >= midX) to (it.ny >= midY) }.toSet()
        assertEquals(4, quadrants.size)
    }
}
