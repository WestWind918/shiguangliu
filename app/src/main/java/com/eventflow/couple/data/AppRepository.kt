package com.eventflow.couple.data

import com.eventflow.couple.data.db.AnniversaryEntity
import com.eventflow.couple.data.db.AppDatabase
import com.eventflow.couple.data.db.CheckinEntity
import com.eventflow.couple.data.db.CommentEntity
import com.eventflow.couple.data.db.MemberProfileEntity
import com.eventflow.couple.data.db.RecordEntity
import com.eventflow.couple.data.db.SessionEntity
import com.eventflow.couple.data.db.WhisperEntity
import com.eventflow.couple.sync.ExportManager
import com.eventflow.couple.sync.ExportResult
import com.eventflow.couple.sync.InviteInfo
import com.eventflow.couple.sync.PendingSyncResult
import com.eventflow.couple.sync.SyncManager
import kotlinx.coroutines.flow.Flow

/**
 * UI 层唯一数据入口：读走 Room Flow，写/同步委托给 AuthManager / SyncManager。
 * ViewModel 不直接碰网络或 DAO。
 */
class AppRepository(
    db: AppDatabase,
    private val auth: AuthManager,
    private val sync: SyncManager,
    private val exporter: ExportManager
) {
    private val dao = db.dao()

    val session: Flow<SessionEntity?> = dao.observeSession()
    val records: Flow<List<RecordEntity>> = dao.observeRecords()
    val anniversaries: Flow<List<AnniversaryEntity>> = dao.observeAnniversaries()
    val memberProfiles: Flow<List<MemberProfileEntity>> = dao.observeMemberProfiles()
    val whispers: Flow<List<WhisperEntity>> = dao.observeWhispers()
    val checkins: Flow<List<CheckinEntity>> = dao.observeCheckins()
    val comments: Flow<List<CommentEntity>> = dao.observeComments()

    suspend fun sendEmailCode(email: String): String = auth.sendEmailCode(email)

    suspend fun login(email: String, verificationId: String, code: String) =
        auth.verifyAndLogin(email, verificationId, code)

    suspend fun logout() = auth.logout()

    suspend fun refreshAll(): Boolean = sync.refreshAll()

    suspend fun refreshTimeline() = sync.refreshTimeline()

    suspend fun createCouple(): String = sync.createCouple()

    suspend fun createInvite(): InviteInfo = sync.createInvite()

    suspend fun redeemInvite(code: String) = sync.redeemInvite(code)

    suspend fun addRecord(content: String, mood: String, photoFileIds: List<String>): RecordEntity =
        sync.addRecord(content, mood, photoFileIds)

    suspend fun retryPendingRecords(): PendingSyncResult = sync.retryPending()

    suspend fun updateRecord(record: RecordEntity, content: String, mood: String): RecordEntity =
        sync.updateRecord(record, content, mood)

    suspend fun deleteRecord(id: String) = sync.deleteRecord(id)

    // v4.5 帖子轻回应（长按表情 / 评论，仅在线）
    suspend fun toggleEmoji(recordId: String, emoji: String): String = sync.toggleEmoji(recordId, emoji)

    suspend fun addComment(recordId: String, content: String): CommentEntity = sync.addComment(recordId, content)

    suspend fun deleteComment(id: String) = sync.deleteComment(id)

    suspend fun uploadPhoto(jpegBytes: ByteArray, onRetry: () -> Unit = {}): String =
        sync.uploadPhoto(jpegBytes, onRetry)

    suspend fun photoDownloadUrls(fileIds: List<String>): Map<String, String> =
        sync.photoDownloadUrls(fileIds)

    suspend fun activePhotoFileIds(): List<String> = sync.activePhotoFileIds()

    suspend fun addAnniversary(
        title: String,
        date: String,
        repeatYearly: Boolean,
        kind: String,
        birthdayFor: String
    ): AnniversaryEntity = sync.addAnniversary(title, date, repeatYearly, kind, birthdayFor)

    suspend fun deleteAnniversary(id: String) = sync.deleteAnniversary(id)

    /** M7 导出：拉快照 + 下载原图 + 打 zip 写入下载目录。 */
    suspend fun exportPackage(): ExportResult = exporter.exportPackage()

    // ---------------------------------------------------------------------
    // M9：资料与悄悄话
    // ---------------------------------------------------------------------

    suspend fun updateProfile(
        partnerNickname: String? = null,
        avatarFileId: String? = null,
        backgroundFileId: String? = null,
        gender: String? = null,
        heightCm: Int? = null
    ) = sync.updateProfile(partnerNickname, avatarFileId, backgroundFileId, gender, heightCm)

    suspend fun refreshWhispers() = sync.refreshWhispers()

    suspend fun createWhisper(content: String, photoFileId: String?, unlockAt: Long): WhisperEntity =
        sync.createWhisper(content, photoFileId, unlockAt)

    suspend fun openWhisper(id: String): WhisperEntity = sync.openWhisper(id)

    suspend fun deleteWhisper(id: String) = sync.deleteWhisper(id)

    // ---------------------------------------------------------------------
    // v4.2 我们的星空：每日点亮
    // ---------------------------------------------------------------------

    suspend fun refreshCheckins() = sync.refreshCheckins()

    suspend fun checkIn(date: String): CheckinEntity = sync.checkIn(date)
}
