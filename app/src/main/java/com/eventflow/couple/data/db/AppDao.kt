package com.eventflow.couple.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AppDao {

    @Query("SELECT * FROM session WHERE id = 1")
    fun observeSession(): Flow<SessionEntity?>

    @Query("SELECT * FROM session WHERE id = 1")
    suspend fun getSession(): SessionEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSession(session: SessionEntity)

    @Query("DELETE FROM session")
    suspend fun clearSession()

    @Query("SELECT * FROM records WHERE deleted = 0 ORDER BY updatedAt DESC LIMIT 300")
    fun observeRecords(): Flow<List<RecordEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecords(records: List<RecordEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecord(record: RecordEntity)

    @Query("DELETE FROM records")
    suspend fun clearRecords()

    @Query("DELETE FROM records WHERE syncState = 'SYNCED'")
    suspend fun deleteSyncedRecords()

    @Query("SELECT * FROM records WHERE syncState != 'SYNCED' AND deleted = 0 ORDER BY createdAt ASC")
    suspend fun getUnsyncedRecords(): List<RecordEntity>

    @Query("DELETE FROM records WHERE id = :id")
    suspend fun deleteRecord(id: String)

    @Query("SELECT * FROM records WHERE deleted = 0 ORDER BY updatedAt DESC LIMIT 300")
    suspend fun getActiveRecords(): List<RecordEntity>

    @Query("DELETE FROM records WHERE coupleId != :coupleId")
    suspend fun deleteRecordsOutside(coupleId: String)

    @Query("SELECT * FROM anniversaries WHERE deleted = 0 ORDER BY date ASC, createdAt ASC LIMIT 200")
    fun observeAnniversaries(): Flow<List<AnniversaryEntity>>

    @Query("SELECT * FROM anniversaries WHERE deleted = 0 ORDER BY date ASC, createdAt ASC LIMIT 200")
    suspend fun getActiveAnniversaries(): List<AnniversaryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAnniversaries(items: List<AnniversaryEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAnniversary(item: AnniversaryEntity)

    @Query("DELETE FROM anniversaries")
    suspend fun clearAnniversaries()

    @Query("UPDATE anniversaries SET deleted = 1, deletedAt = :now, updatedAt = :now WHERE id = :id")
    suspend fun markAnniversaryDeleted(id: String, now: Long)

    @Query("SELECT * FROM member_profiles")
    fun observeMemberProfiles(): Flow<List<MemberProfileEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMemberProfiles(items: List<MemberProfileEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMemberProfile(item: MemberProfileEntity)

    @Query("DELETE FROM member_profiles")
    suspend fun clearMemberProfiles()

    @Query("SELECT * FROM whispers ORDER BY createdAt DESC LIMIT 100")
    fun observeWhispers(): Flow<List<WhisperEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWhispers(items: List<WhisperEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWhisper(item: WhisperEntity)

    @Query("DELETE FROM whispers")
    suspend fun clearWhispers()

    @Query("UPDATE whispers SET deleted = 1, deletedAt = :now, updatedAt = :now WHERE id = :id")
    suspend fun markWhisperDeleted(id: String, now: Long)

    // v4.2「我们的星空」每日点亮
    @Query("SELECT * FROM checkins ORDER BY date ASC")
    fun observeCheckins(): Flow<List<CheckinEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCheckins(items: List<CheckinEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCheckin(item: CheckinEntity)

    @Query("DELETE FROM checkins")
    suspend fun clearCheckins()

    // v4.5 帖子轻回应（表情 + 评论）
    @Query("SELECT * FROM comments WHERE deleted = 0 ORDER BY createdAt ASC LIMIT 2000")
    fun observeComments(): Flow<List<CommentEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertComments(items: List<CommentEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertComment(item: CommentEntity)

    @Query("DELETE FROM comments")
    suspend fun clearComments()

    @Query("DELETE FROM comments WHERE id = :id")
    suspend fun deleteComment(id: String)
}
