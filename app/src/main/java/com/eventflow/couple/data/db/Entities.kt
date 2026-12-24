package com.eventflow.couple.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * 当前登录用户 + 情侣空间状态（单行，id 固定为 1）。
 * 业务数据一律以 Room 为准，UI 只观察这里。
 */
@Entity(tableName = "session")
data class SessionEntity(
    @PrimaryKey val id: Int = 1,
    val uid: String,
    val email: String,
    val coupleId: String? = null,
    val ownerUid: String? = null,
    /** 逗号分隔的成员 uid 列表（最多 2 个） */
    val memberUids: String = "",
    /** 是否已经成功拉取过 bootstrap */
    val bootstrapped: Boolean = false,
    /** M9：我自己给对方设置的称呼（只存本账号的，未设置时为空，显示兜底「TA」） */
    @ColumnInfo(defaultValue = "")
    val partnerNickname: String = ""
)

/**
 * 时间线记录。服务端为真相；本地缓存用于离线查看和 UI 观察。
 * syncState 预留：SYNCED / PENDING / FAILED（M5 失败草稿用）。
 */
@Entity(tableName = "records")
data class RecordEntity(
    @PrimaryKey val id: String,
    val coupleId: String,
    val authorUid: String,
    val content: String,
    val mood: String,
    val date: String,
    @ColumnInfo(name = "photo_file_ids") val photoFileIdsJson: String = "[]",
    val createdAt: Long,
    val updatedAt: Long,
    val deleted: Boolean = false,
    val deletedAt: Long? = null,
    /** SYNCED：已上云；PENDING：正在提交；FAILED：网络失败存为草稿待重试 */
    val syncState: String = RecordSyncState.SYNCED
)

/** 记录同步状态取值（与服务端无关，仅客户端草稿队列使用）。 */
object RecordSyncState {
    const val SYNCED = "SYNCED"
    const val PENDING = "PENDING"
    const val FAILED = "FAILED"
}

/** 纪念日类型取值（M8）：在一起起始日 / 生日 / 约定倒计时 / 其他（旧数据默认）。 */
object AnniversaryKind {
    const val TOGETHER = "TOGETHER"
    const val BIRTHDAY = "BIRTHDAY"
    const val COUNTDOWN = "COUNTDOWN"
    const val OTHER = "OTHER"

    val ALL = listOf(TOGETHER, BIRTHDAY, COUNTDOWN, OTHER)

    fun normalize(raw: String?): String =
        if (raw != null && raw in ALL) raw else OTHER

    /** 类型决定的固定重复规则：在一起/生日按年；倒计时一次性；其他保留用户选择。 */
    fun defaultRepeatYearly(kind: String, current: Boolean): Boolean = when (kind) {
        TOGETHER, BIRTHDAY -> true
        COUNTDOWN -> false
        else -> current
    }
}

/**
 * 生日归属（v2.7）：过生日的是自己还是对方；仅 BIRTHDAY 有意义，旧数据默认 PARTNER。
 * 存储值是**相对创建者 ownerUid** 的：SELF=创建者自己的生日，PARTNER=创建者另一半的生日。
 * 展示/提醒必须按观看者视角换算（[isSubjectSelf]），否则换到对方手机「我/TA」会反过来。
 */
object BirthdayFor {
    const val SELF = "SELF"
    const val PARTNER = "PARTNER"

    fun normalize(raw: String?): String = if (raw == SELF) SELF else PARTNER

    /** 观看者视角：这条生日的寿星是不是观看者本人。 */
    fun isSubjectSelf(birthdayFor: String, ownerUid: String, viewerUid: String): Boolean =
        if (ownerUid == viewerUid) birthdayFor == SELF else birthdayFor != SELF
}

/**
 * 纪念日（软删除；仅 deleted = 0 展示）。
 * repeatYearly = true 时按每年同月同日计算下一个周年（2 月 29 日在平年落到 2 月 28 日）。
 * kind（M8）区分在一起起始日 / 生日 / 约定倒计时 / 其他。
 * birthdayFor（v2.7）生日归属：SELF=自己的生日，PARTNER=对方的生日（非生日为空或忽略）。
 */
@Entity(tableName = "anniversaries")
data class AnniversaryEntity(
    @PrimaryKey val id: String,
    val coupleId: String,
    val ownerUid: String,
    val title: String,
    val date: String,
    val repeatYearly: Boolean = false,
    val kind: String = AnniversaryKind.OTHER,
    val birthdayFor: String = BirthdayFor.PARTNER,
    val createdAt: Long,
    val updatedAt: Long,
    val deleted: Boolean = false,
    val deletedAt: Long? = null
)

/** 成员资料（M9）：头像与名片背景的云存储 fileId（uid 主键）。 */
@Entity(tableName = "member_profiles")
data class MemberProfileEntity(
    @PrimaryKey val uid: String,
    val avatarFileId: String = "",
    val backgroundFileId: String = "",
    /** v4.3 纸片小人形象：'M' 男生 / 'F' 女生 / '' 中性默认 */
    val gender: String = "",
    /** v4.3 纸片小人身高（140..210cm；0 = 未设置，按 170cm 显示） */
    val heightCm: Int = 0
)

/**
 * 每日点亮记录（v4.2「我们的星空」）：每人每天最多一条（id = uid + "_" + date + "_" + coupleId? 直接用服务端 _id）；
 * 同一天两人都有记录 = 同框（双星）。
 */
@Entity(tableName = "checkins")
data class CheckinEntity(
    @PrimaryKey val id: String,
    val coupleId: String,
    val uid: String,
    /** 本地日期 YYYY-MM-DD（客户端本地时区） */
    val date: String,
    val createdAt: Long
)

/** 轻回应类型（v4.5）：长按表情 EMOJI / 文字评论 TEXT。 */
object CommentKind {
    const val EMOJI = "EMOJI"
    const val TEXT = "TEXT"
}

/**
 * 帖子的轻回应（v4.5）：
 * - EMOJI：一人一帖只有一个（id = recordId_uid），点同一个取消、点别的直接换；
 * - TEXT：评论 ≤50 字，仅作者本人可删（软删除，服务端留痕；本地查询只展示未删的）。
 */
@Entity(tableName = "comments")
data class CommentEntity(
    @PrimaryKey val id: String,
    val coupleId: String,
    val recordId: String,
    val authorUid: String,
    val kind: String = CommentKind.TEXT,
    val emoji: String = "",
    val content: String = "",
    val createdAt: Long,
    val updatedAt: Long,
    val deleted: Boolean = false,
    val deletedAt: Long? = null
)

/**
 * 悄悄话（M9）：收件人未拆封时 locked=true 且 content 为空（服务端不下发正文/图片）；
 * openedAt 非空表示收件人已拆封（opened=true）。
 */
@Entity(tableName = "whispers")
data class WhisperEntity(
    @PrimaryKey val id: String,
    val coupleId: String,
    val authorUid: String,
    val recipientUid: String,
    val locked: Boolean,
    val opened: Boolean,
    val content: String,
    val photoFileId: String,
    val unlockAt: Long,
    val openedAt: Long? = null,
    val createdAt: Long,
    val updatedAt: Long,
    val deleted: Boolean = false,
    val deletedAt: Long? = null
)
