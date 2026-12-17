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

/**
 * 「我们的星空」纯逻辑（v4.2）：每天每人点一颗星（checkin），同一天两人都点就是同框。
 * 所有统计、月历排布都放这里，方便单测覆盖跨月/闰年/断签。
 */
object StarSky {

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
