package com.eventflow.couple.domain

import com.eventflow.couple.data.db.AnniversaryKind
import java.time.LocalDate

/**
 * 纪念日日期选择约束（v4.1 日历选择器与保存校验共用）：
 * - 在一起 / 生日：不晚于今天（起始日、出生日都在过去或今天）
 * - 倒计时：不早于今天
 * - 其他：不限（可为过去的纪念，也可为将来的约定）
 */
object AnniversaryDateRule {

    fun isAllowed(kind: String, date: LocalDate, today: LocalDate): Boolean =
        when (AnniversaryKind.normalize(kind)) {
            AnniversaryKind.TOGETHER, AnniversaryKind.BIRTHDAY -> !date.isAfter(today)
            AnniversaryKind.COUNTDOWN -> !date.isBefore(today)
            else -> true
        }

    /** 日历选择器可切换的年份范围（按类型收敛，减少翻年成本）。 */
    fun yearRange(kind: String, today: LocalDate): IntRange =
        when (AnniversaryKind.normalize(kind)) {
            AnniversaryKind.BIRTHDAY, AnniversaryKind.TOGETHER -> 1900..today.year
            AnniversaryKind.COUNTDOWN -> today.year..(today.year + 50)
            else -> 1900..(today.year + 50)
        }

    /** 不满足约束时的提示文案；其他类型恒为 null。 */
    fun invalidMessage(kind: String): String? =
        when (AnniversaryKind.normalize(kind)) {
            AnniversaryKind.TOGETHER -> "在一起的日子不能晚于今天"
            AnniversaryKind.BIRTHDAY -> "生日不能晚于今天"
            AnniversaryKind.COUNTDOWN -> "约定的日子不能早于今天"
            else -> null
        }
}
