package com.eventflow.couple.domain

import com.eventflow.couple.data.db.CheckinEntity
import java.time.LocalDate
import java.time.YearMonth

/** 某一天的点亮情况：mine=我点亮，partner=TA 点亮。 */
data class DayStar(val mine: Boolean, val partner: Boolean) {
    val count: Int get() = (if (mine) 1 else 0) + (if (partner) 1 else 0)
    val both: Boolean get() = mine && partner
}

data class StarSummary(
    val todayMine: Boolean = false,
    val todayPartner: Boolean = false,
    val myStars: Int = 0,
    val partnerStars: Int = 0,
    /** 两个人在同一天都点亮过星星的天数（累计同框） */
    val togetherDays: Int = 0,
    /** 连续同框天数：今天双方都点了算今天；今天还没结束就从昨天往前数，不提前判负 */
    val continuousDays: Int = 0,
    /** 至少有一人点亮的天数 */
    val litDays: Int = 0
) {
    val totalStars: Int get() = myStars + partnerStars
    val todayBoth: Boolean get() = todayMine && todayPartner
}

/** 夜空里一个固定星位（归一化坐标，0..1）。 */
data class StarSlot(val nx: Float, val ny: Float)

/**
 * 「我们的星空」纯逻辑（v4.2）：每天每人点一颗星（checkin），同一天两人都点就是同框。
 * 所有统计、月历排布、星星站位都放这里，方便单测覆盖跨月/闰年/断签。
 */
object StarSky {

    /**
     * 夜空能容纳的「日子星」上限（v4.2.1）。
     * 每个点亮过的日子按先后顺序占一个固定星位：新日子只会落到空位上，已有的星永远不动、不重排；
     * 超出上限的旧日子在界面上退化成极暗的远星，统计也不丢。
     */
    const val STAR_CAPACITY = 600

    /** 星位带占夜空高度的 0.17..0.55，下方留空给 v4.3 的纸片小人站位。 */
    private const val BAND_X0 = 0.07f
    private const val BAND_X1 = 0.93f
    private const val BAND_Y0 = 0.17f
    private const val BAND_Y1 = 0.55f

    /**
     * 第 [index] 个日子的星位（v4.2.1）：R2 低差异序列（黄金比例二维版）铺满星位带。
     * 好处：任意前缀数量都均匀散开、不会挤成一团；位置只跟序号有关，不需要碰撞检测也不重排。
     */
    fun starSlot(index: Int): StarSlot {
        val i = index.coerceAtLeast(0)
        val u = frac(0.62f + i * 0.7548777f)
        val v = frac(0.30f + i * 0.5698403f)
        // 小幅抖动打散规则的准晶格感（仍在星位带内，不会互相压住）
        val jx = (frac(0.11f + i * 0.5698403f) - 0.5f) * 0.034f
        val jy = (frac(0.73f + i * 0.7548777f) - 0.5f) * 0.030f
        return StarSlot(
            nx = (BAND_X0 + (BAND_X1 - BAND_X0) * u + jx).coerceIn(BAND_X0, BAND_X1),
            ny = (BAND_Y0 + (BAND_Y1 - BAND_Y0) * v + jy).coerceIn(BAND_Y0, BAND_Y1)
        )
    }

    private fun frac(x: Float): Float = x - kotlin.math.floor(x)

    /** 同框里程碑：3 天流星 / 7 天爱心星座 / 30 天纸片横幅 / 100 天百日横幅 / 365 天四季星空 */
    val MILESTONES = listOf(3, 7, 30, 100, 365)

    /** 按天聚合：同一天的两人记录合成一个 DayStar；非法日期与无关 uid 忽略。 */
    fun dayMap(
        checkins: List<CheckinEntity>,
        myUid: String,
        partnerUid: String
    ): Map<LocalDate, DayStar> {
        val out = HashMap<LocalDate, DayStar>()
        for (c in checkins) {
            val date = parseDate(c.date) ?: continue
            val mine = c.uid == myUid
            val partner = partnerUid.isNotEmpty() && c.uid == partnerUid
            if (!mine && !partner) continue
            val old = out[date] ?: DayStar(false, false)
            out[date] = DayStar(old.mine || mine, old.partner || partner)
        }
        return out
    }

    fun summarize(
        checkins: List<CheckinEntity>,
        myUid: String,
        partnerUid: String,
        today: LocalDate
    ): StarSummary {
        val map = dayMap(checkins, myUid, partnerUid)
        val todayStar = map[today] ?: DayStar(false, false)
        val bothDates = map.filterValues { it.both }.keys
        // 今天双方都点了就从今天数；否则从昨天数（今天还没过完，不提前把连击判没）
        var cursor = if (bothDates.contains(today)) today else today.minusDays(1)
        var streak = 0
        while (bothDates.contains(cursor)) {
            streak += 1
            cursor = cursor.minusDays(1)
        }
        return StarSummary(
            todayMine = todayStar.mine,
            todayPartner = todayStar.partner,
            myStars = map.values.count { it.mine },
            partnerStars = map.values.count { it.partner },
            togetherDays = bothDates.size,
            continuousDays = streak,
            litDays = map.size
        )
    }

    /** 今天刚好达成哪个里程碑（累计同框天数）；不是里程碑返回 null。 */
    fun milestoneFor(togetherDays: Int): Int? = MILESTONES.firstOrNull { it == togetherDays }

    /** 已经解锁过的全部里程碑（累计同框天数 >= 档位）。 */
    fun unlockedMilestones(togetherDays: Int): List<Int> = MILESTONES.filter { it <= togetherDays }

    /** 月历（周一为一周第一天）：每行 7 格，月外为 null；末尾补齐整周。 */
    fun monthWeeks(month: YearMonth): List<List<LocalDate?>> {
        val first = month.atDay(1)
        val leading = first.dayOfWeek.value - 1
        val cells = ArrayList<LocalDate?>()
        repeat(leading) { cells.add(null) }
        for (day in 1..month.lengthOfMonth()) cells.add(month.atDay(day))
        while (cells.size % 7 != 0) cells.add(null)
        return cells.chunked(7)
    }

    private fun parseDate(raw: String): LocalDate? = try {
        LocalDate.parse(raw)
    } catch (_: Exception) {
        null
    }
}
