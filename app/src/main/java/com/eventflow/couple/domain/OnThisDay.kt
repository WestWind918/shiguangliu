package com.eventflow.couple.domain

import java.time.LocalDate

/**
 * 「那年今日」：从历史记录里挑出往年同月同日的条目（只按 MM-dd 匹配，不要求连续年份）。
 * 纯函数、不落库：只依赖传入的今天日期与每条记录的日期字符串，页面自行从 Room 取候选。
 */
object OnThisDay {

    data class Match<T>(
        val year: Int,
        val yearsAgo: Int,
        val item: T
    )

    /**
     * @param today 今天的本地日期
     * @param dateOf 取条目的 YYYY-MM-DD 日期字符串
     * @param limit 最多返回几条（按距今年份由近到远）
     */
    fun <T> matches(
        items: List<T>,
        today: LocalDate,
        limit: Int = 3,
        dateOf: (T) -> String
    ): List<Match<T>> {
        if (limit <= 0) return emptyList()
        return items.mapNotNull { item ->
            val date = AnniversaryMath.parseDate(dateOf(item)) ?: return@mapNotNull null
            if (date.year >= today.year) return@mapNotNull null
            if (date.monthValue != today.monthValue || date.dayOfMonth != today.dayOfMonth) {
                return@mapNotNull null
            }
            Match(year = date.year, yearsAgo = today.year - date.year, item = item)
        }.sortedBy { it.yearsAgo }.take(limit)
    }
}
