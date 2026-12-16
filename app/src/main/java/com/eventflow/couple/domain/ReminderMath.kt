package com.eventflow.couple.domain

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** 提醒计算用的纪念日轻量模型（不依赖 Room/Android，方便 JVM 单测）。 */
data class AnniversaryLite(
    val id: String,
    val title: String,
    val date: String,
    val kind: String,
    val repeatYearly: Boolean,
    /** 生日归属：true=我自己的生日，false=对方的生日（仅 BIRTHDAY 有意义） */
    val forSelf: Boolean = false
)

/** 一条待发通知：key 用于同一天去重，title/message 直接给通知栏。 */
data class ReminderEvent(
    val key: String,
    val title: String,
    val message: String
)

/**
 * 纪念日通知规则（M8，纯函数）：
 * - 生日（BIRTHDAY）：每年按公历月/日，当天 + 提前 1 天；当天按生日归属带「你陪 TA 过的 / TA 陪你过的第 N 个生日」。
 * - 在一起（TOGETHER）：里程碑当天 + 提前 1 天（满月 / 100 天 / 520 天 / 周年，来自 [MilestoneMath]）。
 * - 约定倒计时（COUNTDOWN）：当天 + 提前 1 天。
 * - 其他（OTHER）：按 repeatYearly 走每年重复或一次性，当天 + 提前 1 天。
 */
object ReminderMath {

    private val KIND_TOGETHER = "TOGETHER"
    private val KIND_BIRTHDAY = "BIRTHDAY"
    private val KIND_COUNTDOWN = "COUNTDOWN"

    fun eventsFor(today: LocalDate, items: List<AnniversaryLite>): List<ReminderEvent> {
        val events = LinkedHashMap<String, ReminderEvent>()
        val tomorrow = today.plusDays(1)
        val together = items
            .firstOrNull { it.kind == KIND_TOGETHER }
            ?.let { AnniversaryMath.parseDate(it.date) }

        for (item in items) {
            val date = AnniversaryMath.parseDate(item.date) ?: continue
            when (item.kind) {
                KIND_TOGETHER -> Unit // 统一由里程碑派生，避免与「1 周年」重复
                KIND_BIRTHDAY -> addBirthdayEvents(events, item, date, together, today, tomorrow)
                KIND_COUNTDOWN -> addSingleDayEvents(
                    events, item, date, today, tomorrow,
                    todayTitle = "今天就是约定日",
                    tomorrowTitle = "明天就是约定日"
                )
                else -> if (item.repeatYearly) {
                    addYearlyEvents(events, item, date, today, tomorrow)
                } else {
                    addSingleDayEvents(
                        events, item, date, today, tomorrow,
                        todayTitle = "今天是重要的日子",
                        tomorrowTitle = "明天是重要的日子"
                    )
                }
            }
        }

        if (together != null) {
            val milestoneStatus = MilestoneMath.status(together, today)
            for (m in milestoneStatus.today) {
                events["milestone:${m.label}:${m.target}:today"] = ReminderEvent(
                    key = "milestone:${m.label}:${m.target}:today",
                    title = "今天是在一起第 ${m.dayNumber} 天",
                    message = "${m.label} · 一起纪念一下吧"
                )
            }
            // 明天的里程碑（提前 1 天提醒）
            val tomorrowMilestones = MilestoneMath.milestones(together).filter { it.target == tomorrow }
            for (m in tomorrowMilestones) {
                events["milestone:${m.label}:${m.target}:tomorrow"] = ReminderEvent(
                    key = "milestone:${m.label}:${m.target}:tomorrow",
                    title = "明天是在一起第 ${m.dayNumber} 天",
                    message = "明天就是${m.label}啦"
                )
            }
        }
        return events.values.toList()
    }

    private fun addBirthdayEvents(
        events: MutableMap<String, ReminderEvent>,
        item: AnniversaryLite,
        date: LocalDate,
        together: LocalDate?,
        today: LocalDate,
        tomorrow: LocalDate
    ) {
        val status = AnniversaryMath.status(date, true, today)
        val ordinalFor = { target: LocalDate ->
            together?.let { MilestoneMath.birthdayOrdinal(date, it, target) }
        }
        when {
            status.phase == AnniversaryPhase.TODAY -> {
                val n = ordinalFor(status.targetDate)
                val suffix = when {
                    n == null -> ""
                    item.forSelf -> " · 这也是 TA 陪你过的第 $n 个生日"
                    else -> " · 这也是你陪 TA 过的第 $n 个生日"
                }
                events["birthday:${item.id}:${status.targetDate}:today"] = ReminderEvent(
                    key = "birthday:${item.id}:${status.targetDate}:today",
                    title = "今天是「${item.title}」",
                    message = if (item.forSelf) "生日快乐！$suffix" else "别忘了说生日快乐$suffix"
                )
            }
            status.phase == AnniversaryPhase.UPCOMING && status.days == 1L -> {
                val n = ordinalFor(status.targetDate)
                val suffix = if (n != null) "（第 $n 个）" else ""
                events["birthday:${item.id}:${status.targetDate}:tomorrow"] = ReminderEvent(
                    key = "birthday:${item.id}:${status.targetDate}:tomorrow",
                    title = "明天是「${item.title}」",
                    message = "提前准备一下$suffix"
                )
            }
        }
    }

    private fun addYearlyEvents(
        events: MutableMap<String, ReminderEvent>,
        item: AnniversaryLite,
        date: LocalDate,
        today: LocalDate,
        tomorrow: LocalDate
    ) {
        val status = AnniversaryMath.status(date, true, today)
        when {
            status.phase == AnniversaryPhase.TODAY -> {
                val key = "yearly:${item.id}:${status.targetDate}:today"
                events[key] = ReminderEvent(key, "今天是「${item.title}」", "又到了这一天")
            }
            status.phase == AnniversaryPhase.UPCOMING && status.days == 1L -> {
                val key = "yearly:${item.id}:${status.targetDate}:tomorrow"
                events[key] = ReminderEvent(key, "明天是「${item.title}」", "提前记一下")
            }
        }
    }

    private fun addSingleDayEvents(
        events: MutableMap<String, ReminderEvent>,
        item: AnniversaryLite,
        date: LocalDate,
        today: LocalDate,
        tomorrow: LocalDate,
        todayTitle: String,
        tomorrowTitle: String
    ) {
        val days = ChronoUnit.DAYS.between(today, date)
        when (days) {
            0L -> {
                val key = "single:${item.id}:$date:today"
                events[key] = ReminderEvent(key, todayTitle, "「${item.title}」就是今天")
            }
            1L -> {
                val key = "single:${item.id}:$date:tomorrow"
                events[key] = ReminderEvent(key, tomorrowTitle, "「${item.title}」就在明天")
            }
        }
    }
}
