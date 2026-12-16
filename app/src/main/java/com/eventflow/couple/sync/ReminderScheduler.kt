package com.eventflow.couple.sync

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.time.Duration
import java.time.LocalTime
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit

/** 每日纪念日提醒的调度：每天约 09:00 本地时间跑一次（WorkManager 周期任务）。 */
object ReminderScheduler {

    private const val UNIQUE_NAME = "daily_anniversary_reminder"
    private const val NOW_NAME = "anniversary_reminder_now"

    fun schedule(context: Context) {
        val now = ZonedDateTime.now()
        val nine = LocalTime.of(9, 0)
        var next = now.toLocalDate().atTime(nine).atZone(now.zone)
        if (!next.isAfter(now)) {
            next = now.toLocalDate().plusDays(1).atTime(nine).atZone(now.zone)
        }
        val initialDelay = Duration.between(now, next).toMillis().coerceAtLeast(0L)
        val request = PeriodicWorkRequestBuilder<ReminderWorker>(1, TimeUnit.DAYS)
            .setInitialDelay(initialDelay, TimeUnit.MILLISECONDS)
            .addTag("anniversary_reminder")
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            UNIQUE_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    /**
     * 立即跑一次提醒检查（打开 App / 新增或删除纪念日后）：
     * 当天命中的生日/里程碑/约定不用等到明天 9 点；Worker 内按日期去重，不会重复弹通知。
     */
    fun runNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<ReminderWorker>()
            .addTag(NOW_NAME)
            .build()
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(
            NOW_NAME,
            ExistingWorkPolicy.KEEP,
            request
        )
    }
}
