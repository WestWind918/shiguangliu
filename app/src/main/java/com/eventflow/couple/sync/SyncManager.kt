package com.eventflow.couple.sync

import android.util.Base64
import androidx.room.withTransaction
import com.eventflow.couple.data.ApiClient
import com.eventflow.couple.data.ApiException
import com.eventflow.couple.data.AuthManager
import com.eventflow.couple.data.db.AnniversaryEntity
import com.eventflow.couple.data.db.AnniversaryKind
import com.eventflow.couple.data.db.BirthdayFor
import com.eventflow.couple.data.db.CheckinEntity
import com.eventflow.couple.data.db.AppDatabase
import com.eventflow.couple.data.db.CommentEntity
import com.eventflow.couple.data.db.CommentKind
import com.eventflow.couple.data.db.MemberProfileEntity
import com.eventflow.couple.data.db.RecordEntity
import com.eventflow.couple.data.db.RecordSyncState
import com.eventflow.couple.data.db.SessionEntity
import com.eventflow.couple.data.db.WhisperEntity
import com.eventflow.couple.data.str
import com.eventflow.couple.domain.UploadRetry
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.time.LocalDate
import java.util.UUID
import kotlin.random.Random

data class InviteInfo(val code: String, val expiresAt: Long)

/** 重试结果：本轮成功同步的草稿数 / 仍留在本地的草稿数。 */
data class PendingSyncResult(val synced: Int, val remaining: Int)

/**
 * 同步层：唯一允许发业务 HTTP 请求的地方。
 * 所有成功响应都写回 Room，UI 只观察 Room。
 */
class SyncManager(
    private val api: ApiClient,
    private val db: AppDatabase,
    private val auth: AuthManager
) {
    private val dao = db.dao()

    /** 客户端上传排队：同一进程同一时间只传一张照片，其余上传在这里排队等前一张结束。 */
    private val uploadMutex = Mutex()

    /**
     * 拉取当前用户的配对状态，写入 session。
     * @return true 表示还没有加入任何情侣空间
     */
    suspend fun bootstrap(): Boolean {
        val data = api.post("/session/bootstrap")
        val needCouple = data.optBoolean("needCouple", false)
        val members = data.optJSONArray("members")
        val memberUids = buildList {
            if (members != null) {
                for (i in 0 until members.length()) {
                    val uid = members.optJSONObject(i)?.str("uid").orEmpty()
                    if (uid.isNotEmpty()) add(uid)
                }
            }
        }.joinToString(",")
        val coupleId = data.str("coupleId").ifEmpty { null }
        val ownerUid = data.optJSONObject("couple")?.str("ownerUid")?.ifEmpty { null }
        val partnerNickname = data.str("myPartnerNickname")

        // M9：成员资料（头像/名片背景）+ 我对 TA 的称呼
        val profiles = buildList {
            if (members != null) {
                for (i in 0 until members.length()) {
                    val item = members.optJSONObject(i) ?: continue
                    val uid = item.str("uid")
                    if (uid.isEmpty()) continue
                    add(
                        MemberProfileEntity(
                            uid = uid,
                            avatarFileId = item.str("avatarFileId"),
                            backgroundFileId = item.str("backgroundFileId"),
                            gender = item.str("gender"),
                            heightCm = item.optInt("heightCm", 0)
                        )
                    )
                }
            }
        }
        if (profiles.isNotEmpty()) dao.upsertMemberProfiles(profiles)

        updateSession { current ->
            current.copy(
                coupleId = coupleId,
                ownerUid = ownerUid ?: current.ownerUid,
                memberUids = if (memberUids.isNotEmpty()) memberUids else current.memberUids,
                bootstrapped = true,
                partnerNickname = partnerNickname
            )
        }
        return needCouple
    }

    /** 全量刷新时间线并替换本地缓存（在事务里，UI 不会看到半截数据）。 */
    suspend fun refreshTimeline() {
        val session = dao.getSession() ?: return
        val coupleId = session.coupleId ?: return
        val data = api.get("/timeline?limit=200")
        val array = data.optJSONArray("records") ?: return
        val records = buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val entity = item.toRecordEntity()
                if (entity.id.isNotEmpty()) add(entity)
            }
        }
        // v4.5：轻回应（表情 + 评论）随 time-line 一起下发，服务端已过滤软删除
        val commentArray = data.optJSONArray("comments")
        val comments = buildList {
            if (commentArray != null) {
                for (i in 0 until commentArray.length()) {
                    val item = commentArray.optJSONObject(i) ?: continue
                    val entity = item.toCommentEntity() ?: continue
                    if (entity.coupleId == coupleId && !entity.deleted) add(entity)
                }
            }
        }
        db.withTransaction {
            // 只替换已上云的记录，本地还没同步的草稿必须保留（M5 离线草稿）
            dao.deleteSyncedRecords()
            if (records.isNotEmpty()) dao.upsertRecords(records)
            dao.clearComments()
            if (comments.isNotEmpty()) dao.upsertComments(comments)
        }
        updateSession { it.copy(coupleId = coupleId, bootstrapped = true) }
    }

    // ---------------------------------------------------------------------
    // v4.5 帖子轻回应：长按表情 + 文字评论（仅在线，不入离线草稿队列）
    // ---------------------------------------------------------------------

    /**
     * 点一个表情：服务端按「一人一帖一个」切换（同表情取消、不同表情直接换），
     * 本地同步落地：取消则删掉本地那条，其余用服务端返回覆盖。
     * @return 操作结果（"removed" / "added" / "switched"）
     */
    suspend fun toggleEmoji(recordId: String, emoji: String): String {
        val session = dao.getSession()
            ?: throw ApiException(401, "UNAUTHENTICATED", "请先登录")
        val coupleId = session.coupleId
            ?: throw ApiException(403, "NO_COUPLE", "还没有加入情侣空间")
        val data = api.post(
            "/comments",
            JSONObject()
                .put("recordId", recordId)
                .put("kind", CommentKind.EMOJI)
                .put("emoji", emoji)
        )
        val action = data.str("action")
        if (action == "removed") {
            dao.deleteComment("${recordId}_${session.uid}")
        } else {
            val entity = data.optJSONObject("comment")?.toCommentEntity()
                ?.copy(coupleId = coupleId)
                ?: throw IllegalStateException("服务端返回数据异常")
            dao.upsertComment(entity)
        }
        return action
    }

    /** 发一条评论（≤50 字）：客户端 UUID 幂等；失败直接抛出，由界面保留输入内容。 */
    suspend fun addComment(recordId: String, content: String): CommentEntity {
        val session = dao.getSession()
            ?: throw ApiException(401, "UNAUTHENTICATED", "请先登录")
        val coupleId = session.coupleId
            ?: throw ApiException(403, "NO_COUPLE", "还没有加入情侣空间")
        val id = UUID.randomUUID().toString()
        val data = api.post(
            "/comments",
            JSONObject()
                .put("id", id)
                .put("recordId", recordId)
                .put("kind", CommentKind.TEXT)
                .put("content", content)
        )
        val entity = data.optJSONObject("comment")?.toCommentEntity()
            ?.copy(coupleId = coupleId)
            ?: throw IllegalStateException("服务端返回数据异常")
        dao.upsertComment(entity)
        return entity
    }

    /** 删除自己的评论 / 表情回应（服务端软删，本地直接移除，避免残留）。 */
    suspend fun deleteComment(id: String) {
        api.post("/comments/delete", JSONObject().put("id", id))
        dao.deleteComment(id)
    }

    /** 全量刷新纪念日并替换本地缓存（服务端已过滤软删除，本地仍只展示 deleted = 0）。 */
    suspend fun refreshAnniversaries() {
        val session = dao.getSession() ?: return
        val coupleId = session.coupleId ?: return
        val data = api.get("/anniversaries")
        val array = data.optJSONArray("anniversaries") ?: return
        val items = buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                if (item.optBoolean("deleted", false)) continue
                val entity = item.toAnniversaryEntity()
                if (entity.id.isNotEmpty() && entity.coupleId == coupleId) add(entity)
            }
        }
        db.withTransaction {
            dao.clearAnniversaries()
            if (items.isNotEmpty()) dao.upsertAnniversaries(items)
        }
    }

    /** 先 bootstrap 再按需拉时间线与纪念日；返回是否还没有情侣空间。 */
    suspend fun refreshAll(): Boolean {
        val needCouple = bootstrap()
        val session = dao.getSession()
        if (!needCouple && session?.coupleId != null) {
            refreshTimeline()
            refreshAnniversaries()
            try {
                refreshWhispers()
            } catch (e: Throwable) {
                // 悄悄话刷新失败不阻断主流程；401 仍需上抛触发登录态处理
                if (e is ApiException && e.httpStatus == 401) throw e
            }
            try {
                refreshCheckins()
            } catch (e: Throwable) {
                // 星空点亮记录刷新失败同样不阻断；401 上抛
                if (e is ApiException && e.httpStatus == 401) throw e
            }
        }
        return needCouple
    }

    /** M9：刷新悄悄话列表（未拆封条目服务端只给占位元数据，本地也不会有正文）。 */
    suspend fun refreshWhispers() {
        val session = dao.getSession() ?: return
        val coupleId = session.coupleId ?: return
        val data = api.get("/whispers")
        val array = data.optJSONArray("whispers") ?: return
        val items = buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val entity = item.toWhisperEntity(coupleId)
                if (entity != null) add(entity)
            }
        }
        db.withTransaction {
            dao.clearWhispers()
            if (items.isNotEmpty()) dao.upsertWhispers(items)
        }
    }

    /** M9：写一封定时解锁的悄悄话（必须联网；失败直接抛出，不进草稿队列）。 */
    suspend fun createWhisper(content: String, photoFileId: String?, unlockAt: Long): WhisperEntity {
        val session = dao.getSession()
            ?: throw ApiException(401, "UNAUTHENTICATED", "请先登录")
        val coupleId = session.coupleId
            ?: throw ApiException(403, "NO_COUPLE", "还没有加入情侣空间")
        val id = UUID.randomUUID().toString()
        val body = JSONObject()
            .put("id", id)
            .put("content", content)
            .put("unlockAt", unlockAt)
        if (!photoFileId.isNullOrBlank()) body.put("photoFileId", photoFileId)
        val data = api.post("/whispers", body)
        val entity = data.optJSONObject("whisper")?.toWhisperEntity(coupleId)
            ?: throw IllegalStateException("服务端返回数据异常")
        dao.upsertWhisper(entity)
        return entity
    }

    /** M9：到点后由收件人主动拆封，服务端校验并把正文/图片下发后落库。 */
    suspend fun openWhisper(id: String): WhisperEntity {
        val session = dao.getSession()
            ?: throw ApiException(401, "UNAUTHENTICATED", "请先登录")
        val coupleId = session.coupleId
            ?: throw ApiException(403, "NO_COUPLE", "还没有加入情侣空间")
        val data = api.post("/whispers/open", JSONObject().put("id", id))
        val entity = data.optJSONObject("whisper")?.toWhisperEntity(coupleId)
            ?.copy(locked = false, opened = true)
            ?: throw IllegalStateException("服务端返回数据异常")
        dao.upsertWhisper(entity)
        return entity
    }

    suspend fun deleteWhisper(id: String) {
        api.post("/whispers/delete", JSONObject().put("id", id))
        dao.markWhisperDeleted(id, System.currentTimeMillis())
    }

    // ---------------------------------------------------------------------
    // v4.2 我们的星空：每日点亮（checkins）
    // ---------------------------------------------------------------------

    /** 拉取本空间全部点亮记录并整体替换本地缓存（一年最多 730 条，直接全量）。 */
    suspend fun refreshCheckins() {
        val session = dao.getSession() ?: return
        val coupleId = session.coupleId ?: return
        val data = api.get("/checkins")
        val array = data.optJSONArray("checkins") ?: return
        val items = buildList {
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val entity = item.toCheckinEntity(coupleId) ?: continue
                if (entity.coupleId == coupleId) add(entity)
            }
        }
        db.withTransaction {
            dao.clearCheckins()
            if (items.isNotEmpty()) dao.upsertCheckins(items)
        }
    }

    /** 点亮今天自己的那颗星（服务端按 uid+date 幂等；重复点返回已有记录）。 */
    suspend fun checkIn(date: String): CheckinEntity {
        val session = dao.getSession()
            ?: throw ApiException(401, "UNAUTHENTICATED", "请先登录")
        val coupleId = session.coupleId
            ?: throw ApiException(403, "NO_COUPLE", "还没有加入情侣空间")
        val data = api.post("/checkins", JSONObject().put("date", date))
        val entity = data.optJSONObject("checkin")?.toCheckinEntity(coupleId)
            ?: throw IllegalStateException("服务端返回数据异常")
        dao.upsertCheckin(entity)
        return entity
    }

    /**
     * M9：更新自己的资料（头像 / 名片背景 / 对 TA 的称呼）。
     * 传 null 表示不改该字段；传空串表示清除（如取消头像、清空称呼回退成「TA」）。
     */
    suspend fun updateProfile(
        partnerNickname: String? = null,
        avatarFileId: String? = null,
        backgroundFileId: String? = null,
        gender: String? = null,
        heightCm: Int? = null
    ): JSONObject {
        val body = JSONObject()
        if (partnerNickname != null) body.put("partnerNickname", partnerNickname)
        if (avatarFileId != null) body.put("avatarFileId", avatarFileId)
        if (backgroundFileId != null) body.put("backgroundFileId", backgroundFileId)
        if (gender != null) body.put("gender", gender)
        if (heightCm != null) body.put("heightCm", heightCm)
        val data = api.post("/profile", body)
        val uid = dao.getSession()?.uid.orEmpty()
        val avatar = data.str("avatarFileId")
        val background = data.str("backgroundFileId")
        updateSession { it.copy(partnerNickname = data.str("partnerNickname")) }
        if (uid.isNotEmpty()) {
            dao.upsertMemberProfile(
                MemberProfileEntity(
                    uid = uid,
                    avatarFileId = avatar,
                    backgroundFileId = background,
                    gender = data.str("gender"),
                    heightCm = data.optInt("heightCm", 0)
                )
            )
        }
        return data
    }

    suspend fun createCouple(): String {
        val data = api.post("/couple/create")
        val coupleId = data.str("coupleId")
        if (coupleId.isEmpty()) {
            throw IllegalStateException("创建空间失败")
        }
        val uid = dao.getSession()?.uid.orEmpty()
        updateSession {
            it.copy(
                coupleId = coupleId,
                ownerUid = uid.ifEmpty { it.uid },
                memberUids = uid.ifEmpty { it.uid },
                bootstrapped = true
            )
        }
        return coupleId
    }

    suspend fun createInvite(): InviteInfo {
        val data = api.post("/invite/create")
        val code = data.str("code")
        if (code.isEmpty()) throw IllegalStateException("生成邀请码失败")
        return InviteInfo(code = code, expiresAt = data.optLong("expiresAt", 0L))
    }

    suspend fun redeemInvite(code: String) {
        val normalized = code.trim().uppercase()
        api.post("/invite/redeem", JSONObject().put("code", normalized))
        bootstrap()
        val session = dao.getSession()
        if (session?.coupleId != null) {
            refreshTimeline()
            refreshAnniversaries()
            try {
                refreshCheckins()
            } catch (e: Throwable) {
                if (e is ApiException && e.httpStatus == 401) throw e
            }
        }
    }

    /**
     * 写一条记录：先落本地 Room（PENDING，客户端 UUID），再提交服务端。
     * - 成功：以服务端返回覆盖本地为 SYNCED；
     * - 断网/超时/5xx：本地保留为 FAILED 失败草稿，返回该草稿（调用方据此提示，不丢内容）；
     * - 4xx（内容非法/无权限/登录过期等）：删除本地占位并抛出，草稿文字留在输入框。
     * 重试时沿用同一个 UUID，服务端按 id 幂等 upsert，不会产生重复记录。
     */
    suspend fun addRecord(
        content: String,
        mood: String,
        photoFileIds: List<String> = emptyList()
    ): RecordEntity {
        val session = dao.getSession()
            ?: throw ApiException(401, "UNAUTHENTICATED", "请先登录")
        val coupleId = session.coupleId
            ?: throw ApiException(403, "NO_COUPLE", "还没有加入情侣空间")
        val id = UUID.randomUUID().toString()
        val date = LocalDate.now().toString()
        val now = System.currentTimeMillis()
        val draft = RecordEntity(
            id = id,
            coupleId = coupleId,
            authorUid = session.uid,
            content = content,
            mood = mood,
            date = date,
            photoFileIdsJson = JSONArray(photoFileIds.take(9)).toString(),
            createdAt = now,
            updatedAt = now,
            syncState = RecordSyncState.PENDING
        )
        dao.upsertRecord(draft)
        return try {
            val server = submitRecord(draft)
            dao.upsertRecord(server)
            server
        } catch (e: Throwable) {
            if (isQueueable(e)) {
                val failed = draft.copy(syncState = RecordSyncState.FAILED)
                dao.upsertRecord(failed)
                failed
            } else {
                dao.deleteRecord(id)
                throw e
            }
        }
    }

    /**
     * 手动重试本地未同步草稿（M5）：逐条按原 UUID 提交。
     * 网络类失败立即停止本轮（后续大概率同样失败）；非网络类错误（如服务端 4xx）保留草稿继续下一条。
     */
    suspend fun retryPending(): PendingSyncResult {
        val drafts = dao.getUnsyncedRecords()
        if (drafts.isEmpty()) return PendingSyncResult(0, 0)
        var synced = 0
        for (draft in drafts) {
            try {
                val server = submitRecord(draft)
                dao.upsertRecord(server)
                synced += 1
            } catch (e: Throwable) {
                dao.upsertRecord(draft.copy(syncState = RecordSyncState.FAILED))
                if (isQueueable(e)) break
            }
        }
        val remaining = dao.getUnsyncedRecords().size
        return PendingSyncResult(synced = synced, remaining = remaining)
    }

    private suspend fun submitRecord(draft: RecordEntity): RecordEntity {
        val photoIds = try {
            JSONArray(draft.photoFileIdsJson)
        } catch (_: Exception) {
            JSONArray()
        }
        val data = api.post(
            "/records",
            JSONObject()
                .put("id", draft.id)
                .put("content", draft.content)
                .put("mood", draft.mood)
                .put("date", draft.date)
                .put("photoFileIds", photoIds)
        )
        return data.optJSONObject("record")?.toRecordEntity()
            ?: throw IllegalStateException("服务端返回数据异常")
    }

    /**
     * 上传压缩后的照片（base64 JSON），返回云存储 fileId；仅在线可用。
     * 并发拥堵时的客户端排队（v4.4）：
     * - [uploadMutex] 保证同一客户端一次只传一张；
     * - 超时/断网/HTTP 408·429·5xx 自动指数退避重试（0.8s→1.6s→3.2s + 抖动，最多 4 次），
     *   每次重试前回调 [onRetry]，界面据此显示「网络拥挤，正在重试…」；
     * - 每次重试复用同一个 uploadId，服务端幂等，不会产生重复文件/记录；业务 4xx 不重试。
     */
    suspend fun uploadPhoto(jpegBytes: ByteArray, onRetry: () -> Unit = {}): String = uploadMutex.withLock {
        val uploadId = UUID.randomUUID().toString()
        val body = JSONObject()
            .put("uploadId", uploadId)
            .put("contentType", "image/jpeg")
            .put("base64", Base64.encodeToString(jpegBytes, Base64.NO_WRAP))
        var lastError: Throwable? = null
        for (attempt in 1..UploadRetry.MAX_ATTEMPTS) {
            try {
                val data = api.post("/photos/upload", body)
                return@withLock data.str("fileId").ifEmpty {
                    throw IllegalStateException("照片上传失败")
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                val retriable = when (e) {
                    is IOException -> true
                    is ApiException -> UploadRetry.isRetriable(e.httpStatus)
                    else -> false
                }
                lastError = e
                if (!retriable || attempt >= UploadRetry.MAX_ATTEMPTS) break
                onRetry()
                delay(UploadRetry.backoffMillis(attempt, Random.nextLong(0L, 300L)))
            }
        }
        val err = lastError ?: IllegalStateException("照片上传失败")
        when {
            err is SocketTimeoutException ->
                throw ApiException(408, "UPLOAD_TIMEOUT", "照片上传超时，请检查网络后重试")
            err is ApiException && UploadRetry.isRetriable(err.httpStatus) ->
                throw ApiException(503, "UPLOAD_BUSY", "网络拥挤，请稍后重试")
            else -> throw err
        }
    }

    /** 批量取当前空间照片的限时下载链接（fileId -> url）。 */
    suspend fun photoDownloadUrls(fileIds: List<String>): Map<String, String> {
        if (fileIds.isEmpty()) return emptyMap()
        val data = api.post(
            "/photos/download-urls",
            JSONObject().put("fileIds", JSONArray(fileIds))
        )
        val array = data.optJSONArray("urls") ?: return emptyMap()
        val result = LinkedHashMap<String, String>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val fileId = item.str("fileId")
            val url = item.str("url")
            if (fileId.isNotEmpty() && url.isNotEmpty()) result[fileId] = url
        }
        return result
    }

    /** M7 导出快照：当前情侣空间完整数据 + 照片元数据（含软删除墓碑）。 */
    suspend fun exportSnapshot(): JSONObject = api.get("/export")

    /** 当前本地有效记录引用的全部照片 id（刷新时间线后重取新链接用）。 */
    suspend fun activePhotoFileIds(): List<String> =
        dao.getActiveRecords().flatMap { parsePhotoIds(it.photoFileIdsJson) }.distinct()

    /** 断网、超时、5xx 才进本地失败草稿队列；4xx 是请求本身被拒，不应排队。 */
    private fun isQueueable(e: Throwable): Boolean =
        e is IOException || (e is ApiException && e.httpStatus >= 500)

    suspend fun addAnniversary(
        title: String,
        date: String,
        repeatYearly: Boolean,
        kind: String = AnniversaryKind.OTHER,
        birthdayFor: String = BirthdayFor.PARTNER
    ): AnniversaryEntity {
        val id = UUID.randomUUID().toString()
        val data = api.post(
            "/anniversaries",
            JSONObject()
                .put("id", id)
                .put("title", title)
                .put("date", date)
                .put("repeatYearly", repeatYearly)
                .put("kind", kind)
                .put("birthdayFor", if (kind == AnniversaryKind.BIRTHDAY) BirthdayFor.normalize(birthdayFor) else "")
        )
        val item = data.optJSONObject("anniversary")?.toAnniversaryEntity()
            ?: throw IllegalStateException("服务端返回数据异常")
        dao.upsertAnniversary(item)
        return item
    }

    /** 修改自己创建的记录正文/情绪（照片列表保持原样），走原有幂等 upsert 接口。 */
    suspend fun updateRecord(record: RecordEntity, content: String, mood: String): RecordEntity {
        val photoIds = parsePhotoIds(record.photoFileIdsJson)
        val data = api.post(
            "/records",
            JSONObject()
                .put("id", record.id)
                .put("content", content)
                .put("mood", mood)
                .put("date", record.date)
                .put("photoFileIds", JSONArray(photoIds))
        )
        val server = data.optJSONObject("record")?.toRecordEntity()
        val updated = if (server != null && server.id == record.id) {
            server.copy(syncState = RecordSyncState.SYNCED, photoFileIdsJson = JSONArray(photoIds).toString())
        } else {
            record.copy(content = content, mood = mood, updatedAt = System.currentTimeMillis())
        }
        dao.upsertRecord(updated)
        return updated
    }

    /** 删除自己创建的记录（服务端软删；本地直接移除，避免残留）。 */
    suspend fun deleteRecord(id: String) {
        api.post("/records/delete", JSONObject().put("id", id))
        dao.deleteRecord(id)
    }

    suspend fun deleteAnniversary(id: String) {
        api.post("/anniversaries/delete", JSONObject().put("id", id))
        dao.markAnniversaryDeleted(id, System.currentTimeMillis())
    }

    private suspend fun updateSession(transform: (SessionEntity) -> SessionEntity) {
        val current = dao.getSession() ?: return
        dao.upsertSession(transform(current))
    }
}

private fun JSONObject.toRecordEntity(): RecordEntity {
    val photoArray = optJSONArray("photoFileIds")
    return RecordEntity(
        id = str("_id").ifEmpty { str("id") },
        coupleId = str("coupleId"),
        authorUid = str("authorUid"),
        content = str("content"),
        mood = str("mood"),
        date = str("date"),
        photoFileIdsJson = photoArray?.toString() ?: "[]",
        createdAt = optLong("createdAt", 0L),
        updatedAt = optLong("updatedAt", 0L),
        deleted = optBoolean("deleted", false),
        deletedAt = if (isNull("deletedAt")) null else optLong("deletedAt", 0L),
        syncState = RecordSyncState.SYNCED
    )
}

fun parsePhotoIds(json: String): List<String> {
    if (json.isBlank()) return emptyList()
    return try {
        val array = JSONArray(json)
        val ids = ArrayList<String>(array.length())
        for (i in 0 until array.length()) {
            val id = array.optString(i, "").trim()
            if (id.isNotEmpty()) ids.add(id)
        }
        ids
    } catch (_: Exception) {
        emptyList()
    }
}

private fun JSONObject.toAnniversaryEntity(): AnniversaryEntity = AnniversaryEntity(    id = str("_id").ifEmpty { str("id") },
    coupleId = str("coupleId"),
    ownerUid = str("ownerUid"),
    title = str("title"),
    date = str("date"),
    repeatYearly = optBoolean("repeatYearly", false),
    kind = AnniversaryKind.normalize(str("kind").ifEmpty { null }),
    birthdayFor = BirthdayFor.normalize(str("birthdayFor").ifEmpty { null }),
    createdAt = optLong("createdAt", 0L),
    updatedAt = optLong("updatedAt", 0L),
    deleted = optBoolean("deleted", false),
    deletedAt = if (isNull("deletedAt")) null else optLong("deletedAt", 0L)
)

private fun JSONObject.toCheckinEntity(coupleId: String): CheckinEntity? {
    val id = str("_id").ifEmpty { str("id") }
    val uid = str("uid")
    val date = str("date")
    if (id.isEmpty() || uid.isEmpty() || date.isEmpty()) return null
    return CheckinEntity(
        id = id,
        coupleId = coupleId,
        uid = uid,
        date = date,
        createdAt = optLong("createdAt", 0L)
    )
}

private fun JSONObject.toCommentEntity(): CommentEntity? {
    val id = str("_id").ifEmpty { str("id") }
    if (id.isEmpty()) return null
    return CommentEntity(
        id = id,
        coupleId = str("coupleId"),
        recordId = str("recordId"),
        authorUid = str("authorUid"),
        kind = if (str("kind") == CommentKind.EMOJI) CommentKind.EMOJI else CommentKind.TEXT,
        emoji = str("emoji"),
        content = str("content"),
        createdAt = optLong("createdAt", 0L),
        updatedAt = optLong("updatedAt", 0L),
        deleted = optBoolean("deleted", false),
        deletedAt = if (!has("deletedAt") || isNull("deletedAt")) null else optLong("deletedAt", 0L)
    )
}

private fun JSONObject.toWhisperEntity(coupleId: String): WhisperEntity? {
    val id = str("_id").ifEmpty { str("id") }
    if (id.isEmpty()) return null
    val openedAt = if (!has("openedAt") || isNull("openedAt")) null else optLong("openedAt", 0L)
    return WhisperEntity(
        id = id,
        coupleId = coupleId,
        authorUid = str("authorUid"),
        recipientUid = str("recipientUid"),
        locked = optBoolean("locked", false),
        opened = openedAt != null,
        content = str("content"),
        photoFileId = str("photoFileId"),
        unlockAt = optLong("unlockAt", 0L),
        openedAt = openedAt,
        createdAt = optLong("createdAt", 0L),
        updatedAt = optLong("updatedAt", 0L),
        deleted = optBoolean("deleted", false),
        deletedAt = if (!has("deletedAt") || isNull("deletedAt")) null else optLong("deletedAt", 0L)
    )
}
