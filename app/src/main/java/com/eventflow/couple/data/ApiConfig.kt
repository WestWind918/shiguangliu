package com.eventflow.couple.data

/**
 * CloudBase 后端常量。
 *
 * 认证域名（只用于 /auth/v1/ 下各接口，客户端带 publishable key）
 * 业务域名（/api/ 网关路由到 HTTP 云函数 api，客户端带用户 access_token）
 * 两个域名不可混用。
 */
object ApiConfig {
    const val ENV_ID = "eventflow-d8gyq9t96eed07776"

    const val AUTH_BASE = "https://eventflow-d8gyq9t96eed07776.api.tcloudbasegateway.com"

    const val API_BASE =
        "https://eventflow-d8gyq9t96eed07776-1561220949.ap-shanghai.app.tcloudbase.com/api"

    /** 客户端级公开 key（publishable key），可随 APK 分发；不是服务端 API Key。 */
    const val PUBLISHABLE_KEY =
        "eyJhbGciOiJSUzI1NiIsImtpZCI6IjlkMWRjMzFlLWI0ZDAtNDQ4Yi1hNzZmLWIwY2M2M2Q4MTQ5OCJ9.eyJpc3MiOiJodHRwczovL2V2ZW50Zmxvdy1kOGd5cTl0OTZlZWQwNzc3Ni5hcC1zaGFuZ2hhaS50Y2ItYXBpLnRlbmNlbnRjbG91ZGFwaS5jb20iLCJzdWIiOiJhbm9uIiwiYXVkIjoiZXZlbnRmbG93LWQ4Z3lxOXQ5NmVlZDA3Nzc2IiwiZXhwIjo0MTAxMDAyNTc3LCJpYXQiOjE3OTczMTkzNzcsIm5vbmNlIjoickUxcWhLMjdSVGVXaVRCMDE4ZWstQSIsImF0X2hhc2giOiJyRTFxaEsyN1JUZVdpVEIwMThlay1BIiwibmFtZSI6IkFub255bW91cyIsInNjb3BlIjoiYW5vbnltb3VzIiwicHJvamVjdF9pZCI6ImV2ZW50Zmxvdy1kOGd5cTl0OTZlZWQwNzc3NiIsIm1ldGEiOnsicGxhdGZvcm0iOiJQdWJsaXNoYWJsZUtleSJ9LCJ1c2VyX3R5cGUiOiIiLCJjbGllbnRfdHlwZSI6ImNsaWVudF91c2VyIiwiaXNfc3lzdGVtX2FkbWluIjpmYWxzZX0.jsZ97sty6d-YgcY67lhY1N2gPdlV6IzPM_HI3SrrcpybUvbrovzUlnPD0ZowR-TQxH4VxLEUbq_-RBKb7d9z6D6IMcap606kWTnaJMSvpPhNzmVk9f0RhdJZTrzUa2S3_mC2AflVILDP0himH0gACwve1wamMygN2uZa4ZlihfU4WJZrj3bCc7VNRc2CiYclNkauel6rPGWaX8KY_MzrT1M-v9k80g8It7MQy35DRvM4LqgKztrbwxWYcLn9ArBWjqWTbEtyFwTtb6aUWvbCFPQ87Ljzj8tngJAr6XF4DUpEoguNWcSSkbXbgb1u301MlTl3j5_v4B5_NagwJB4n2w"
}

class ApiException(
    val httpStatus: Int,
    val code: String,
    override val message: String
) : Exception(message)

fun Throwable.toUserMessage(): String = when (this) {
    is ApiException -> message.ifBlank { "请求失败（$code）" }
    is java.net.UnknownHostException -> "网络不可用，请检查网络连接"
    is java.net.SocketTimeoutException -> "请求超时，请稍后重试"
    is java.io.IOException -> "网络连接失败，请稍后重试"
    else -> "出了点问题，请稍后重试"
}
