package com.eventflow.couple.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat

/**
 * 轻量本地偏好（不涉密）：首次启动协议同意状态、通知说明是否已弹过。
 * 与 PhotoUrlCache 一样只存本机，登出不清除（同意记录是设备级行为）。
 */
object UiPrefs {
    private const val PREFS = "eventflow_legal"
    private const val KEY_AGREED = "legal_agreed_v1"
    private const val KEY_NOTIF_PROMPT = "notif_prompt_shown_v1"
    private const val KEY_SEEN_WHISPERS = "seen_whisper_ids_v1"

    /** 协议主版本号：隐私政策/用户协议有实质修改时递增，强制重新同意。 */
    const val LEGAL_VERSION = 1

    fun isLegalAgreed(context: Context): Boolean =
        prefs(context).getBoolean("legal_agreed_v$LEGAL_VERSION", false)

    fun setLegalAgreed(context: Context) {
        prefs(context).edit().putBoolean("legal_agreed_v$LEGAL_VERSION", true).apply()
    }

    fun wasNotifPromptShown(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NOTIF_PROMPT, false)

    fun setNotifPromptShown(context: Context) {
        prefs(context).edit().putBoolean(KEY_NOTIF_PROMPT, true).apply()
    }

    /** Android 13 以下通知默认允许；13+ 需运行时授予 POST_NOTIFICATIONS。 */
    fun hasNotificationPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 33) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    /** 打开系统里本应用的通知设置页（不同 ROM 若跳转失败再退回应用详情页）。 */
    fun openNotificationSettings(context: Context) {
        val appIntent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        try {
            context.startActivity(appIntent)
        } catch (_: Exception) {
            val detail = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            try {
                context.startActivity(detail)
            } catch (_: Exception) {
                // 系统设置不可用时不阻断，用户可自行到系统设置里开启
            }
        }
    }

    /**
     * 同框里程碑庆祝每个「日期 + 档位」只播一次：首次调用返回 true 并记为已看，之后返回 false。
     * 用设备本地偏好记录，换设备重播一次无伤大雅。
     */
    fun markStarMilestoneSeen(context: Context, date: String, days: Int): Boolean {
        val key = "star_milestone_seen"
        val value = "$date:$days"
        val prefs = prefs(context)
        if (prefs.getString(key, "") == value) return false
        prefs.edit().putString(key, value).apply()
        return true
    }

    /** 已点进看过的 TA 的悄悄话 id：查看一次后，信封右上角红心就不再出现（不必等拆封）。 */
    fun seenWhisperIds(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_SEEN_WHISPERS, emptySet())?.toSet() ?: emptySet()

    fun markWhispersSeen(context: Context, ids: Collection<String>) {
        if (ids.isEmpty()) return
        val prefs = prefs(context)
        val merged = prefs.getStringSet(KEY_SEEN_WHISPERS, emptySet())?.toMutableSet() ?: mutableSetOf()
        if (merged.addAll(ids)) {
            prefs.edit().putStringSet(KEY_SEEN_WHISPERS, merged).apply()
        }
    }

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
