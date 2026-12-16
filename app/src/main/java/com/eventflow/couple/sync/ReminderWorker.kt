package com.eventflow.couple.sync

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.eventflow.couple.EventFlowApp
import com.eventflow.couple.MainActivity
import com.eventflow.couple.R
import com.eventflow.couple.data.db.BirthdayFor
import com.eventflow.couple.domain.AnniversaryLite
import com.eventflow.couple.domain.ReminderEvent
import com.eventflow.couple.domain.ReminderMath
import com.eventflow.couple.widget.TimelineWidgetProvider
import java.time.LocalDate

/**
 * 每日纪念日提醒（M8）：WorkManager 周期任务（约每天 09:00，不保证准点，国产 ROM 省电可能延迟）。
 * 读 Room 里的纪念日 → 纯函数算今天/明天的提醒 → 本地通知；
 * 同一天同一事件只通知一次（SharedPreferences 按日期去重）。纯本地，无服务端推送。
 */
class ReminderWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? EventFlowApp ?: return Result.success()
        return try {
            val dao = app.database.dao()
            val session = dao.getSession()
            if (session?.coupleId == null) {
                TimelineWidgetProvider.updateAll(app)
                return Result.success()
            }
            val items = dao.getActiveAnniversaries().map {
                AnniversaryLite(
                    id = it.id,
                    title = it.title,
                    date = it.date,
                    kind = it.kind,
                    repeatYearly = it.repeatYearly,
                    forSelf = BirthdayFor.isSubjectSelf(it.birthdayFor, it.ownerUid, session.uid)
                )
            }
            val today = LocalDate.now()
            val events = ReminderMath.eventsFor(today, items)
            val prefs = app.getSharedPreferences(NOTIFY_PREFS, Context.MODE_PRIVATE)
            val dateKey = today.toString()
            val sent = if (prefs.getString(KEY_DATE, "") == dateKey) {
                prefs.getStringSet(KEY_SENT, emptySet())?.toMutableSet() ?: mutableSetOf()
            } else {
                mutableSetOf()
            }
            var changed = false
            val canNotify = canPostNotifications(app)
            for (event in events) {
                if (event.key in sent) continue
                if (canNotify) notify(app, event)
                sent.add(event.key)
                changed = true
            }
            if (changed) {
                prefs.edit()
                    .putString(KEY_DATE, dateKey)
                    .putStringSet(KEY_SENT, sent)
                    .apply()
            }
            // 顺手刷新桌面小组件（跨天后天数需要更新）
            TimelineWidgetProvider.updateAll(app)
            Result.success()
        } catch (_: Throwable) {
            Result.success()
        }
    }

    private fun canPostNotifications(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33) {
            val granted = ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    private fun notify(context: Context, event: ReminderEvent) {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(MainActivity.EXTRA_OPEN_PAGE, MainActivity.PAGE_ANNIVERSARY)
        }
        val pending = PendingIntent.getActivity(
            context,
            event.key.hashCode(),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(event.title)
            .setContentText(event.message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(event.message))
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        try {
            NotificationManagerCompat.from(context).notify(event.key.hashCode(), notification)
        } catch (_: SecurityException) {
            // 权限被撤回时静默跳过
        }
    }

    companion object {
        const val CHANNEL_ID = "anniversary_reminders"
        private const val NOTIFY_PREFS = "eventflow_notify"
        private const val KEY_DATE = "sent_date"
        private const val KEY_SENT = "sent_keys"

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < 26) return
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.notif_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = context.getString(R.string.notif_channel_desc)
            }
            manager.createNotificationChannel(channel)
        }
    }
}
