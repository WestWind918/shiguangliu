package com.eventflow.couple.domain

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 悄悄话的「定时解锁」时间预设（M9）：
 * 写的人选一个解锁时刻，到点前收件人只能看到信封；写于时间用于表达「那时想跟你说但没直说」。
 */
object WhisperPresets {
    const val ONE_HOUR = 0
    const val TONIGHT = 1
    const val TOMORROW_MORNING = 2
    const val THREE_DAYS = 3
    const val CUSTOM = 4

    val labels = listOf("1 小时后", "今晚 21:00", "明早 9:00", "3 天后", "自定义")

    private val TIME_FORMATTER = DateTimeFormatter.ofPattern("H:mm")

    /**
     * 计算解锁毫秒时间戳；自定义格式错误或结果不在未来时返回 null（由调用方提示）。
     * - ONE_HOUR：now + 1 小时
     * - TONIGHT：今天 21:00，已过则顺延到明天 21:00
     * - TOMORROW_MORNING：明天 09:00
     * - THREE_DAYS：now + 3 天
     * - CUSTOM：customDate(yyyy-MM-dd) + customTime(H:mm)
     */
    fun resolve(
        index: Int,
        now: LocalDateTime,
        zone: ZoneId = ZoneId.systemDefault(),
        customDate: String = "",
        customTime: String = ""
    ): Long? {
        val target: LocalDateTime = when (index) {
            ONE_HOUR -> now.plusHours(1)
            TONIGHT -> {
                val todayNine = now.toLocalDate().atTime(21, 0)
                if (todayNine.isAfter(now)) todayNine else now.toLocalDate().plusDays(1).atTime(21, 0)
            }
            TOMORROW_MORNING -> now.toLocalDate().plusDays(1).atTime(9, 0)
            THREE_DAYS -> now.plusDays(3)
            CUSTOM -> {
                val date = runCatching { LocalDate.parse(customDate.trim()) }.getOrNull() ?: return null
                val time = runCatching { LocalTime.parse(customTime.trim(), TIME_FORMATTER) }.getOrNull() ?: return null
                date.atTime(time)
            }
            else -> return null
        }
        val nowMillis = now.atZone(zone).toInstant().toEpochMilli()
        val targetMillis = target.atZone(zone).toInstant().toEpochMilli()
        return if (targetMillis > nowMillis) targetMillis else null
    }
}
