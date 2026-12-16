package com.eventflow.couple.data

import android.content.Context
import org.json.JSONObject

/**
 * 上次成功获取的照片签名链接（fileId → URL）本地缓存。
 *
 * 只用于 App 冷启动时预填 photoUrls，让 Coil 按 fileId 命中磁盘缓存直接显示。
 * 签名链接约 2 分钟过期：若 Coil 磁盘缓存未命中，会加载失败并触发 onPhotoExpired
 * 自动换新链接，不会把过期链接当成有效资源。
 * 退出登录时连同 Coil 图片缓存一起清空。
 */
class PhotoUrlCache(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("eventflow_photo_urls", Context.MODE_PRIVATE)

    fun load(): Map<String, String> {
        val raw = prefs.getString(KEY, null) ?: return emptyMap()
        return try {
            val json = JSONObject(raw)
            val out = LinkedHashMap<String, String>()
            json.keys().forEach { id ->
                val url = json.optString(id, "")
                if (id.isNotBlank() && url.isNotBlank()) out[id] = url
            }
            out
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    /** 合并写入（只保留最近 [MAX_ENTRIES] 条，避免无限增长）。 */
    fun merge(fetched: Map<String, String>) {
        if (fetched.isEmpty()) return
        val merged = LinkedHashMap(load())
        // 重新插入到末尾，让最近使用的排在最后
        fetched.forEach { (id, url) ->
            if (id.isNotBlank() && url.isNotBlank()) {
                merged.remove(id)
                merged[id] = url
            }
        }
        val trimmed = if (merged.size > MAX_ENTRIES) {
            LinkedHashMap<String, String>().apply {
                merged.entries.drop(merged.size - MAX_ENTRIES).forEach { put(it.key, it.value) }
            }
        } else {
            merged
        }
        val json = JSONObject()
        trimmed.forEach { (id, url) -> json.put(id, url) }
        prefs.edit().putString(KEY, json.toString()).apply()
    }

    fun clear() {
        prefs.edit().clear().apply()
    }

    companion object {
        private const val KEY = "urls"
        private const val MAX_ENTRIES = 120
    }
}
