package com.eventflow.couple.sync

import androidx.room.withTransaction
import com.eventflow.couple.data.ApiClient
import com.eventflow.couple.data.AuthManager
import com.eventflow.couple.data.db.AnniversaryEntity
import com.eventflow.couple.data.db.AppDatabase
import com.eventflow.couple.data.db.RecordEntity
import com.eventflow.couple.data.db.SessionEntity
import com.eventflow.couple.data.str
import org.json.JSONObject
import java.time.LocalDate
import java.util.UUID

data class InviteInfo(val code: String, val expiresAt: Long)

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

        updateSession { current ->
            current.copy(
                coupleId = coupleId,
                ownerUid = ownerUid ?: current.ownerUid,
                memberUids = if (memberUids.isNotEmpty()) memberUids else current.memberUids,
                bootstrapped = true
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
        db.withTransaction {
            dao.clearRecords()
            if (records.isNotEmpty()) dao.upsertRecords(records)
        }
        updateSession { it.copy(coupleId = coupleId, bootstrapped = true) }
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
        }
        return needCouple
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
        }
    }

    suspend fun addRecord(content: String, mood: String): RecordEntity {
        val id = UUID.randomUUID().toString()
        val date = LocalDate.now().toString()
        val data = api.post(
            "/records",
            JSONObject()
                .put("id", id)
                .put("content", content)
                .put("mood", mood)
                .put("date", date)
        )
        val record = data.optJSONObject("record")?.toRecordEntity()
            ?: throw IllegalStateException("服务端返回数据异常")
        dao.upsertRecord(record)
        return record
    }

    suspend fun addAnniversary(title: String, date: String, repeatYearly: Boolean): AnniversaryEntity {
        val id = UUID.randomUUID().toString()
        val data = api.post(
            "/anniversaries",
            JSONObject()
                .put("id", id)
                .put("title", title)
                .put("date", date)
                .put("repeatYearly", repeatYearly)
        )
        val item = data.optJSONObject("anniversary")?.toAnniversaryEntity()
            ?: throw IllegalStateException("服务端返回数据异常")
        dao.upsertAnniversary(item)
        return item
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
        syncState = "SYNCED"
    )
}

private fun JSONObject.toAnniversaryEntity(): AnniversaryEntity = AnniversaryEntity(
    id = str("_id").ifEmpty { str("id") },
    coupleId = str("coupleId"),
    ownerUid = str("ownerUid"),
    title = str("title"),
    date = str("date"),
    repeatYearly = optBoolean("repeatYearly", false),
    createdAt = optLong("createdAt", 0L),
    updatedAt = optLong("updatedAt", 0L),
    deleted = optBoolean("deleted", false),
    deletedAt = if (isNull("deletedAt")) null else optLong("deletedAt", 0L)
)
