package com.eventflow.couple.data

import com.eventflow.couple.data.db.AppDao
import com.eventflow.couple.data.db.SessionEntity
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * 认证与本地会话管理：登录（验证码 → 验证 → 注册/登录）、token 存储与刷新、退出。
 * 登录成功后先在 Room 写入 session（bootstrapped=false），由同步层 bootstrap 补齐空间信息。
 */
class AuthManager(
    private val api: AuthApi,
    private val store: SecureSessionStore,
    private val dao: AppDao
) {
    private val refreshMutex = Mutex()

    suspend fun sendEmailCode(email: String): String = api.sendEmailCode(email)

    suspend fun verifyAndLogin(email: String, verificationId: String, code: String) {
        val verificationToken = api.verifyCode(verificationId, code)

        // 已注册用户走 signIn，新用户走 signUp；先 signUp，失败再尝试 signIn
        val tokens = try {
            api.signUp(email, verificationToken, code)
        } catch (first: ApiException) {
            try {
                api.signIn(email, verificationToken)
            } catch (_: ApiException) {
                throw first
            }
        }
        if (tokens.sub.isEmpty()) {
            throw ApiException(500, "NO_UID", "登录失败，请稍后重试")
        }
        store.save(
            StoredSession(
                uid = tokens.sub,
                email = email,
                accessToken = tokens.accessToken,
                refreshToken = tokens.refreshToken,
                expiresAt = System.currentTimeMillis() + tokens.expiresInSeconds * 1000L
            )
        )
        // 切换账号时先清掉上一个账号在本机的记录缓存，避免任何跨账号残留
        dao.clearRecords()
        dao.clearAnniversaries()
        dao.clearCheckins()
        dao.clearComments()
        dao.upsertSession(
            SessionEntity(uid = tokens.sub, email = email, bootstrapped = false)
        )
    }

    /** 返回可用的 access_token；快过期时自动刷新。只有认证服务明确拒绝 refresh_token 才清本地会话。 */
    suspend fun validAccessToken(): String? {
        val session = store.load() ?: return null
        if (session.expiresAt - System.currentTimeMillis() > REFRESH_MARGIN_MS) {
            return session.accessToken
        }
        return refreshMutex.withLock {
            val latest = store.load() ?: return@withLock null
            if (latest.expiresAt - System.currentTimeMillis() > REFRESH_MARGIN_MS) {
                return@withLock latest.accessToken
            }
            try {
                refreshLocked(latest)
            } catch (e: ApiException) {
                if (e.isAuthRejected()) {
                    clearLocal()
                    null
                } else {
                    // 服务端临时故障不清会话；先拿旧 token 试，后续 401 会再走强制刷新
                    latest.accessToken
                }
            } catch (_: java.io.IOException) {
                // 断网时先拿旧 token 顶着，后续请求失败会提示网络问题
                latest.accessToken
            }
        }
    }

    /**
     * 强制刷新一次（业务接口返回 401 时调用）。
     * 认证服务明确拒绝才返回 null 并清本地会话；网络异常/5xx 直接抛出，会话保留。
     */
    suspend fun forceRefresh(staleAccessToken: String? = null): String? = refreshMutex.withLock {
        val latest = store.load() ?: return@withLock null
        // 并发 401 去重：别的请求已经刷新过，直接用新 token 重试
        if (!staleAccessToken.isNullOrEmpty() &&
            latest.accessToken != staleAccessToken &&
            latest.expiresAt - System.currentTimeMillis() > REFRESH_MARGIN_MS
        ) {
            return@withLock latest.accessToken
        }
        try {
            refreshLocked(latest)
        } catch (e: ApiException) {
            if (e.isAuthRejected()) {
                clearLocal()
                null
            } else {
                throw e
            }
        }
    }

    private fun ApiException.isAuthRejected(): Boolean =
        httpStatus == 401 || httpStatus == 400

    private suspend fun refreshLocked(session: StoredSession): String {
        val tokens = api.refresh(session.refreshToken)
        val updated = StoredSession(
            uid = tokens.sub.ifEmpty { session.uid },
            email = session.email,
            accessToken = tokens.accessToken,
            refreshToken = tokens.refreshToken.ifEmpty { session.refreshToken },
            expiresAt = System.currentTimeMillis() + tokens.expiresInSeconds * 1000L
        )
        store.save(updated)
        return updated.accessToken
    }

    suspend fun clearLocal() {
        store.clear()
        dao.clearSession()
        dao.clearRecords()
        dao.clearAnniversaries()
        dao.clearMemberProfiles()
        dao.clearWhispers()
        dao.clearCheckins()
        dao.clearComments()
    }

    suspend fun logout() {
        clearLocal()
    }

    companion object {
        private const val REFRESH_MARGIN_MS = 5 * 60 * 1000L
    }
}
