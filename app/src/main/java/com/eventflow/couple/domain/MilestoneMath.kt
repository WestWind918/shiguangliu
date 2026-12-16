package com.eventflow.couple.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** 在一起的自动里程碑（不落库，客户端本地按起始日推导，双机/离线一致）。 */
data class Milestone(
    /** 展示名：满月 / 2 个月 / 100 天 / 520 天 / 1 周年 · 一年 … */
    val label: String,
    /** 在一起第几天（起始日 = 第 1 天） */
    val dayNumber: Long,
    val target: LocalDate
)

data class MilestoneStatus(
    /** 今天命中的里程碑（可能同时命中多个，例如周年恰逢整百天） */
    val today: List<Milestone>,
    /** 今天之后的下一个里程碑（严格晚于今天）；没有则 null */
    val upcoming: Milestone?
)

/**
 * M8 纪念日派生逻辑：里程碑、生日第几个、在一起天数。
 * 全部为纯函数，方便单测覆盖闰年、跨年、月底。
 */
object MilestoneMath {

    /** 在一起第几天：起始日当天为第 1 天；今天早于起始日时返回 0。 */
    fun togetherDayNumber(together: LocalDate, today: LocalDate): Long {
        if (today < together) return 0L
        return ChronoUnit.DAYS.between(together, today) + 1
    }

    /** 今天早于起始日时，距离在一起还有几天（正整数）；否则返回 0。 */
    fun daysUntilTogether(together: LocalDate, today: LocalDate): Long {
        if (today >= together) return 0L
        return ChronoUnit.DAYS.between(today, together)
    }

    /**
     * 生成某起始日之后的所有里程碑（按日期排序）：
     * - 满月系列：第 30 / 60 / … / 330 天（每 30 天记为一个月，满 1 年改为周年）
     * - 特殊天数：第 100 天、第 520 天
     * - 周年：按日历加年（1 周年 / 2 周年 …，闰日 2 月 29 日在平年落 2 月 28 日）
     * 第 N 天 = 起始日 + (N - 1) 天，与「在一起第 N 天」口径一致。
     */
    fun milestones(together: LocalDate): List<Milestone> {
        val list = ArrayList<Milestone>()
        for (month in 1..11) {
            val dayNumber = 30L * month
            val label = if (month == 1) "满月" else "$month 个月"
            list.add(Milestone(label, dayNumber, together.plusDays(dayNumber - 1)))
        }
        list.add(Milestone("100 天", 100L, together.plusDays(99)))
        list.add(Milestone("520 天", 520L, together.plusDays(519)))
        for (year in 1..50) {
            val target = together.plusYears(year.toLong())
            val dayNumber = ChronoUnit.DAYS.between(together, target) + 1
            val label = if (year == 1) "1 周年 · 一年" else "$year 周年"
            list.add(Milestone(label, dayNumber, target))
        }
        return list.sortedWith(compareBy<Milestone> { it.target }.thenBy { it.dayNumber })
    }

    fun status(together: LocalDate, today: LocalDate): MilestoneStatus {
        val all = milestones(together)
        val todayHits = all.filter { it.target == today }
        val upcoming = all.firstOrNull { it.target > today }
        return MilestoneStatus(today = todayHits, upcoming = upcoming)
    }

    /** 里程碑距今还有几天（>= 0；今天为 0）。 */
    fun daysUntil(target: LocalDate, today: LocalDate): Long =
        ChronoUnit.DAYS.between(today, target)

    /**
     * 在一起后陪 TA 过的第几个生日。
     * @param birthday 生日（只看月/日，年份随意）
     * @param together 在一起起始日
     * @param occurrence 目标生日落点（通常是下一次/今天）
     * @return 第 N 个（>=1）；落点早于在一起起始日时返回 null
     */
    fun birthdayOrdinal(birthday: LocalDate, together: LocalDate, occurrence: LocalDate): Int? {
        if (occurrence < together) return null
        var firstYear = together.year
        // 在一起那年的生日如果早于在一起日期，就不算「在一起后过的」
        if (AnniversaryMath.occurrenceIn(firstYear, birthday) < together) {
            firstYear += 1
        }
        val n = occurrence.year - firstYear + 1
        return if (n >= 1) n else null
    }

    /**
     * 生日卡片与提醒里的「第 N 个生日」说明：
     * 分是谁的生日（自己=TA 陪我过，对方=我陪 TA 过），且未到当天时用将来语气，不说成已经过了。
     * @param forSelf true=我的生日
     * @param ordinal 在一起后第 N 个（>=1）
     * @param isToday true=生日就是今天
     */
    fun birthdayOrdinalNote(forSelf: Boolean, ordinal: Int, isToday: Boolean): String = when {
        isToday && forSelf -> "今天是 TA 陪你过的第 $ordinal 个生日"
        isToday -> "今天是你陪 TA 过的第 $ordinal 个生日"
        forSelf -> "这将是 TA 陪你过的第 $ordinal 个生日"
        else -> "这将是你陪 TA 过的第 $ordinal 个生日"
    }
}
