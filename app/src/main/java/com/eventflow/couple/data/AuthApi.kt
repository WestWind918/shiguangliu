package com.eventflow.couple.data

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class AuthTokens(
    val accessToken: String,
    val refreshToken: String,
    val expiresInSeconds: Long,
    val sub: String
)

/**
 * CloudBase 平台认证接口（邮箱验证码）。
 * 验证码由 CloudBase 生成并发送，本 App 与自建云函数都不接触验证码。
 */
class AuthApi(private val deviceIdProvider: () -> String) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .build()

    private val jsonType = "application/json; charset=utf-8".toMediaType()

    suspend fun sendEmailCode(email: String): String = withContext(Dispatchers.IO) {
        val json = post(
            "/auth/v1/verification",
            JSONObject().put("email", email).put("usage", "email")
        )
        json.str("verification_id").ifEmpty {
            throw ApiException(500, "NO_VERIFICATION_ID", "验证码发送失败，请稍后重试")
        }
    }

    suspend fun verifyCode(verificationId: String, code: String): String = withContext(Dispatchers.IO) {
        val json = try {
            post(
                "/auth/v1/verification/verify",
                JSONObject()
                    .put("verification_id", verificationId)
                    .put("verification_code", code)
            )
        } catch (e: ApiException) {
            // 平台原始错误会带 %!(EXTRA string=rpc error: ...) 这类内部串，不能直接给用户看
            val raw = e.message.lowercase()
            if (raw.contains("verification code") || raw.contains("verification_code") ||
                raw.contains("invalidargument") || raw.contains("expired")
            ) {
                throw ApiException(400, "INVALID_CODE", "验证码错误或已过期，请重新获取")
            }
            throw e
        }
        json.str("verification_token").ifEmpty {
            throw ApiException(400, "INVALID_CODE", "验证码校验失败，请重新获取")
        }
    }

    suspend fun signUp(email: String, verificationToken: String, code: String): AuthTokens =
        withContext(Dispatchers.IO) {
            val json = post(
                "/auth/v1/signup",
                JSONObject()
                    .put("email", email)
                    .put("verification_token", verificationToken)
                    .put("verification_code", code)
            )
            parseTokens(json, email)
        }

    suspend fun signIn(email: String, verificationToken: String): AuthTokens =
        withContext(Dispatchers.IO) {
            val json = post(
                "/auth/v1/signin",
                JSONObject()
                    .put("username", email)
                    .put("verification_token", verificationToken)
            )
            parseTokens(json, email)
        }

    suspend fun refresh(refreshToken: String): AuthTokens = withContext(Dispatchers.IO) {
        // client_id 必须是环境 ID（不是 publishable key）；同时放在 query 与 body 兼容网关校验。
        // 关键：不能用网关的 post() 带 Authorization: Bearer <publishable_key> 头，
        // 否则网关按「客户端凭证刷新」解析，报 401 token hash not match（实测）。
        val json = post(
            "/auth/v1/token?client_id=${ApiConfig.ENV_ID}",
            JSONObject()
                .put("grant_type", "refresh_token")
                .put("refresh_token", refreshToken)
                .put("client_id", ApiConfig.ENV_ID),
            includePublishableKey = false
        )
        parseTokens(json, "")
    }

    private fun post(
        path: String,
        body: JSONObject,
        includePublishableKey: Boolean = true
    ): JSONObject {
        val builder = Request.Builder()
            .url(ApiConfig.AUTH_BASE + path)
            .header("X-SDK-Version", "eventflow-android/0.2.0")
            .header("x-device-id", deviceIdProvider())
            .post(body.toString().toRequestBody(jsonType))
        if (includePublishableKey) {
            builder.header("Authorization", "Bearer " + ApiConfig.PUBLISHABLE_KEY)
        }
        val request = builder.build()

        client.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            val json = try {
                if (raw.isBlank()) JSONObject() else JSONObject(raw)
            } catch (_: Exception) {
                JSONObject()
            }
            if (!response.isSuccessful) {
                val code = json.str("code").ifEmpty {
                    json.str("error_code").ifEmpty { json.str("error") }
                }.ifEmpty { "AUTH_ERROR" }
                val message = json.str("message").ifEmpty {
                    json.str("error_description").ifEmpty { json.str("msg") }
                        .ifEmpty { json.str("error") }
                }.ifEmpty { "请求失败（${response.code}）" }
                throw ApiException(response.code, code, message)
            }
            return json
        }
    }

    private fun parseTokens(json: JSONObject, email: String): AuthTokens {
        val source = json.optJSONObject("data") ?: json
        val accessToken = source.str("access_token")
        if (accessToken.isEmpty()) {
            throw ApiException(500, "NO_TOKEN", "登录失败，请稍后重试")
        }
        val refreshToken = source.str("refresh_token")
        val expiresIn = source.optLong("expires_in", 7200L).coerceAtLeast(60L)
        var sub = source.str("sub")
        if (sub.isEmpty()) {
            sub = source.optJSONObject("user")?.str("uid").orEmpty()
        }
        if (sub.isEmpty()) {
            sub = jwtSubject(accessToken)
        }
        return AuthTokens(
            accessToken = accessToken,
            refreshToken = refreshToken,
            expiresInSeconds = expiresIn,
            sub = sub
        )
    }

    private fun jwtSubject(token: String): String {
        return try {
            val payload = token.split(".").getOrNull(1) ?: return ""
            val padded = payload + "=".repeat((4 - payload.length % 4) % 4)
            val decoded = Base64.decode(padded, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
            JSONObject(String(decoded, Charsets.UTF_8)).str("sub")
        } catch (_: Exception) {
            ""
        }
    }
}

internal fun JSONObject.str(name: String): String {
    if (!has(name) || isNull(name)) return ""
    return optString(name, "")
}
