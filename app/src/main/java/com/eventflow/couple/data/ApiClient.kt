package com.eventflow.couple.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/**
 * 业务接口客户端：只走默认网关域名下的 /api/ 下各接口（云函数 api）。
 * 统一带用户 access_token；401 时刷新一次 token 再重试，仍失败则清会话。
 */
class ApiClient(private val auth: AuthManager) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .build()

    // 照片上传请求体约 1MB+（base64），移动网络下给更宽裕的连接/写入/读取时间
    private val uploadClient = client.newBuilder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .build()

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    suspend fun get(path: String): JSONObject = request("GET", path, null)

    suspend fun post(path: String, body: JSONObject? = null): JSONObject = request("POST", path, body)

    private suspend fun request(method: String, path: String, body: JSONObject?): JSONObject =
        withContext(Dispatchers.IO) {
            val token = auth.validAccessToken()
                ?: throw ApiException(401, "UNAUTHENTICATED", "请先登录")
            val (status, json) = execute(method, path, body, token)
            if (status == 401) {
                val freshToken = auth.forceRefresh(token)
                    ?: throw ApiException(401, "UNAUTHENTICATED", "登录已过期，请重新登录")
                val (retryStatus, retryJson) = execute(method, path, body, freshToken)
                if (retryStatus == 401) {
                    auth.clearLocal()
                    throw ApiException(401, "UNAUTHENTICATED", "登录已过期，请重新登录")
                }
                return@withContext unwrap(retryStatus, retryJson)
            }
            unwrap(status, json)
        }

    private fun execute(
        method: String,
        path: String,
        body: JSONObject?,
        token: String
    ): Pair<Int, JSONObject> {
        val builder = Request.Builder()
            .url(ApiConfig.API_BASE + path)
            .header("Authorization", "Bearer $token")
            .header("Accept", "application/json")
        if (method == "POST") {
            builder.post((body ?: JSONObject()).toString().toRequestBody(jsonType))
        } else {
            builder.get()
        }
        val httpClient = if (path == "/photos/upload") uploadClient else client
        httpClient.newCall(builder.build()).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            val json = try {
                if (raw.isBlank()) JSONObject() else JSONObject(raw)
            } catch (_: Exception) {
                JSONObject()
            }
            return response.code to json
        }
    }

    private fun unwrap(status: Int, json: JSONObject): JSONObject {
        if (status !in 200..299) {
            val code = json.str("code").ifEmpty { "HTTP_$status" }
            val message = json.str("message").ifEmpty { "请求失败（$status）" }
            throw ApiException(status, code, message)
        }
        if (!json.optBoolean("ok", false)) {
            val code = json.str("code").ifEmpty { "UNKNOWN" }
            val message = json.str("message").ifEmpty { "请求失败" }
            throw ApiException(status, code, message)
        }
        return json.optJSONObject("data") ?: JSONObject()
    }
}
