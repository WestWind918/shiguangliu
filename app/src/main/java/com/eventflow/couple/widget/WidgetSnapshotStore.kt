package com.eventflow.couple.widget

import android.content.Context
import org.json.JSONObject

/**
 * 桌面小组件的数据快照：App 进程里数据变化时写入 SharedPreferences，
 * 小组件与每日提醒 Worker 只读快照（不直接打开 Room，避免跨进程/多实例问题）。
 * 日期以 YYYY-MM-DD 保存，组件每次刷新时按「今天」重新计算天数，不依赖 App 常驻。
 */
data class WidgetSnapshot(
    val togetherDate: String? = null,
    val nextEventTitle: String? = null,
    val nextEventDate: String? = null,
    val latestRecord: String? = null,
    val latestRecordDate: String? = null
)

class WidgetSnapshotStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("eventflow_widget", Context.MODE_PRIVATE)

    fun save(snapshot: WidgetSnapshot?) {
        if (snapshot == null) {
            prefs.edit().remove(KEY).apply()
            return
        }
        val json = JSONObject()
            .put("togetherDate", snapshot.togetherDate ?: JSONObject.NULL)
            .put("nextEventTitle", snapshot.nextEventTitle ?: JSONObject.NULL)
            .put("nextEventDate", snapshot.nextEventDate ?: JSONObject.NULL)
            .put("latestRecord", snapshot.latestRecord ?: JSONObject.NULL)
            .put("latestRecordDate", snapshot.latestRecordDate ?: JSONObject.NULL)
        prefs.edit().putString(KEY, json.toString()).apply()
    }

    fun load(): WidgetSnapshot? {
        val raw = prefs.getString(KEY, null) ?: return null
        return try {
            val json = JSONObject(raw)
            WidgetSnapshot(
                togetherDate = json.optString("togetherDate", "").ifEmpty { null },
                nextEventTitle = json.optString("nextEventTitle", "").ifEmpty { null },
                nextEventDate = json.optString("nextEventDate", "").ifEmpty { null },
                latestRecord = json.optString("latestRecord", "").ifEmpty { null },
                latestRecordDate = json.optString("latestRecordDate", "").ifEmpty { null }
            )
        } catch (_: Exception) {
            null
        }
    }

    private companion object {
        const val KEY = "snapshot"
    }
}
