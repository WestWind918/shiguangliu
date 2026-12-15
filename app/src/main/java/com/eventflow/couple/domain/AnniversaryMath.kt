package com.eventflow.couple.domain

import java.time.Duration
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

enum class AnniversaryPhase { TODAY, UPCOMING, PAST }

/**
 * 某个纪念日相对“今天”的状态。
 * - days：TODAY 为 0；UPCOMING 为距目标日还有几天；PAST 为已经过去几天。
 * - targetDate：UPCOMING/TODAY 指向本次/下次落点；PAST 指向原日期。
 */
data class AnniversaryStatus(
    val phase: AnniversaryPhase,
    val days: Long,
    val targetDate: LocalDate,
    val occurrenceYear: Int
) {
    fun headline(): String = when (phase) {
        AnniversaryPhase.TODAY -> "就是今天"
        AnniversaryPhase.UPCOMING -> "还有 $days 天"
        AnniversaryPhase.PAST -> "已经 $days 天"
    }
}

/**
 * 纪念日天数与倒计时的纯计算逻辑（不依赖 Android，方便单测覆盖跨零点、跨年、闰年）。
 * 天按设备本地日历日计算，不按 24 小时整除；日界切换由 UI 层在本地零点重新计算。
 */
object AnniversaryMath {

    private val DATE_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")

    fun parseDate(raw: String): LocalDate? {
        val text = raw.trim()
        if (!DATE_REGEX.matches(text)) return null
        return try {
            LocalDate.parse(text)
        } catch (_: Exception) {
            null
        }
    }

    fun status(date: LocalDate, repeatYearly: Boolean, today: LocalDate): AnniversaryStatus {
        if (!repeatYearly) {
            return when {
                date == today -> AnniversaryStatus(AnniversaryPhase.TODAY, 0L, date, date.year)
                date > today -> AnniversaryStatus(
                    AnniversaryPhase.UPCOMING,
                    ChronoUnit.DAYS.between(today, date),
                    date,
                    date.year
                )
                else -> AnniversaryStatus(
                    AnniversaryPhase.PAST,
                    ChronoUnit.DAYS.between(date, today),
                    date,
                    date.year
                )
            }
        }

        // 每年重复：从 max(今年, 起始年) 起找不早于今天的第一个周年落点
        var year = maxOf(today.year, date.year)
        var occurrence = occurrenceIn(year, date)
        if (occurrence < today) {
            year += 1
            occurrence = occurrenceIn(year, date)
        }
        val days = ChronoUnit.DAYS.between(today, occurrence)
        val phase = if (days == 0L) AnniversaryPhase.TODAY else AnniversaryPhase.UPCOMING
        return AnniversaryStatus(phase, days, occurrence, year)
    }

    /** 每年重复的纪念日在指定年份的落点；2 月 29 日在平年按 2 月 28 日过。 */
    fun occurrenceIn(year: Int, date: LocalDate): LocalDate {
        val lastDay = YearMonth.of(year, date.monthValue).lengthOfMonth()
        return LocalDate.of(year, date.monthValue, minOf(date.dayOfMonth, lastDay))
    }

    /** 距离下一个本地零点的毫秒数（至少 1ms），用于跨零点自动刷新。 */
    fun millisUntilNextMidnight(now: ZonedDateTime): Long {
        val nextMidnight = now.toLocalDate().plusDays(1).atStartOfDay(now.zone)
        return Duration.between(now, nextMidnight).toMillis().coerceAtLeast(1L)
    }
}
