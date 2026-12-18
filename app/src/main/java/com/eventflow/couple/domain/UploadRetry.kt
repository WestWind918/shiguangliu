package com.eventflow.couple.domain

/**
 * 照片上传的客户端排队/退避策略（v4.4）：
 * - 同一客户端同一时间只传一张（由 SyncManager 的上传互斥锁保证）；
 * - 遇到网络异常或平台限流（429/5xx/408）时自动指数退避重试，不把第一次失败直接甩给用户；
 * - 业务错误（413 图太大、401 未登录、409 冲突等）不重试。
 */
object UploadRetry {
    /** 总尝试次数：首次 + 3 次重试。 */
    const val MAX_ATTEMPTS = 4

    private const val BASE_DELAY_MS = 800L
    private const val MAX_DELAY_MS = 3200L
    private const val MAX_JITTER_MS = 300L

    /**
     * 是否值得重试。传 null 表示没有 HTTP 状态码的网络异常（IOException / 超时等）。
     * 只有 408、429、5xx 视为「拥堵/临时故障」；业务 4xx 或无状态码的非法响应不重试。
     */
    fun isRetriable(httpStatus: Int?): Boolean {
        if (httpStatus == null) return true
        return httpStatus == 408 || httpStatus == 429 || httpStatus in 500..599
    }

    /**
     * 第 [failedAttempt] 次尝试失败后要等多久（毫秒）：0.8s → 1.6s → 3.2s，封顶 3.2s，
     * 再叠加 0..300ms 的随机抖动，避免 10 个人同时失败后同步撞回来。
     */
    fun backoffMillis(failedAttempt: Int, jitterMillis: Long = 0L): Long {
        val exp = (failedAttempt - 1).coerceIn(0, 2)
        val base = (BASE_DELAY_MS shl exp).coerceAtMost(MAX_DELAY_MS)
        return base + jitterMillis.coerceIn(0L, MAX_JITTER_MS)
    }
}
