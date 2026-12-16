package com.eventflow.couple.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.eventflow.couple.MainActivity
import com.eventflow.couple.R
import com.eventflow.couple.domain.AnniversaryMath
import com.eventflow.couple.domain.MilestoneMath
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/**
 * 桌面小组件（M8，4x2）：
 * 第一行：在一起第 N 天 / 距离下一个里程碑；
 * 第二行：今天的里程碑或最近的生日/约定倒计时；
 * 第三行：最新一条时间线记录摘要；
 * 点击打开 App（纪念日页）。
 * 只读 [WidgetSnapshotStore] 快照 + 本地日期计算，不联网。
 */
class TimelineWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (id in appWidgetIds) updateWidget(context, appWidgetManager, id)
    }

    companion object {
        fun updateAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val ids = manager.getAppWidgetIds(ComponentName(context, TimelineWidgetProvider::class.java))
            for (id in ids) updateWidget(context, manager, id)
        }

        private fun updateWidget(context: Context, manager: AppWidgetManager, widgetId: Int) {
            val snapshot = WidgetSnapshotStore(context).load()
            val today = LocalDate.now()
            val views = RemoteViews(context.packageName, R.layout.widget_timeline)

            val together = snapshot?.togetherDate?.let { AnniversaryMath.parseDate(it) }
            val mainText: String
            val milestoneText: String
            if (together == null) {
                mainText = "时光流"
                milestoneText = snapshot?.nextEventTitle?.let { title ->
                    val days = snapshot.nextEventDate?.let { AnniversaryMath.parseDate(it) }
                        ?.let { ChronoUnit.DAYS.between(today, it) }
                    when {
                        days == null -> "记下你们的日子"
                        days == 0L -> "今天「$title」"
                        days > 0L -> "「$title」还有 $days 天"
                        else -> "记下你们的日子"
                    }
                } ?: "还没有在一起的日子"
            } else if (today < together) {
                val days = MilestoneMath.daysUntilTogether(together, today)
                mainText = "距离在一起还有 $days 天"
                milestoneText = "在一起的日子：${together.monthValue} 月 ${together.dayOfMonth} 日"
            } else {
                val dayNumber = MilestoneMath.togetherDayNumber(together, today)
                mainText = "在一起第 $dayNumber 天"
                val status = MilestoneMath.status(together, today)
                milestoneText = when {
                    status.today.isNotEmpty() -> "今天就是「${status.today.first().label}」"
                    status.upcoming != null -> {
                        val days = MilestoneMath.daysUntil(status.upcoming!!.target, today)
                        "距离「${status.upcoming!!.label}」还有 $days 天"
                    }
                    else -> "每一天都值得记住"
                }
            }
            views.setTextViewText(R.id.widget_main, mainText)
            views.setTextViewText(R.id.widget_milestone, milestoneText)
            views.setTextViewText(
                R.id.widget_record,
                snapshot?.latestRecord?.let { "「$it」" } ?: "还没有记录，去写下第一件小事吧"
            )

            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(MainActivity.EXTRA_OPEN_PAGE, MainActivity.PAGE_ANNIVERSARY)
            }
            val pending = PendingIntent.getActivity(
                context,
                widgetId,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, pending)
            manager.updateAppWidget(widgetId, views)
        }
    }
}
