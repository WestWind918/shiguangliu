package com.eventflow.couple.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        SessionEntity::class,
        RecordEntity::class,
        AnniversaryEntity::class,
        MemberProfileEntity::class,
        WhisperEntity::class,
        CheckinEntity::class,
        CommentEntity::class
    ],
    version = 8,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): AppDao

    companion object {
        /** v2 增加 anniversaries 表；必须显式迁移，不能清空已有登录态与时间线缓存。 */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `anniversaries` (
                        `id` TEXT NOT NULL,
                        `coupleId` TEXT NOT NULL,
                        `ownerUid` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `date` TEXT NOT NULL,
                        `repeatYearly` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `deleted` INTEGER NOT NULL,
                        `deletedAt` INTEGER,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        /** v3：纪念日新增 kind（TOGETHER / BIRTHDAY / COUNTDOWN / OTHER），旧数据归为 OTHER。 */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `anniversaries` ADD COLUMN `kind` TEXT NOT NULL DEFAULT 'OTHER'"
                )
            }
        }

        /** v4（M9）：session 加 partnerNickname；新增 member_profiles 与 whispers 表。 */
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `session` ADD COLUMN `partnerNickname` TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `member_profiles` (
                        `uid` TEXT NOT NULL,
                        `avatarFileId` TEXT NOT NULL,
                        `backgroundFileId` TEXT NOT NULL,
                        PRIMARY KEY(`uid`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `whispers` (
                        `id` TEXT NOT NULL,
                        `coupleId` TEXT NOT NULL,
                        `authorUid` TEXT NOT NULL,
                        `recipientUid` TEXT NOT NULL,
                        `locked` INTEGER NOT NULL,
                        `opened` INTEGER NOT NULL,
                        `content` TEXT NOT NULL,
                        `photoFileId` TEXT NOT NULL,
                        `unlockAt` INTEGER NOT NULL,
                        `openedAt` INTEGER,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `deleted` INTEGER NOT NULL,
                        `deletedAt` INTEGER,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        /** v5：生日纪念日区分是谁的生日（birthdayFor：SELF / PARTNER，旧数据默认 PARTNER）。 */
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `anniversaries` ADD COLUMN `birthdayFor` TEXT NOT NULL DEFAULT 'PARTNER'"
                )
            }
        }

        /** v6（v4.2）：新增「我们的星空」每日点亮记录表 checkins。 */
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `checkins` (
                        `id` TEXT NOT NULL,
                        `coupleId` TEXT NOT NULL,
                        `uid` TEXT NOT NULL,
                        `date` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        /** v7（v4.3）：成员资料新增纸片小人形象 gender / heightCm。 */
        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `member_profiles` ADD COLUMN `gender` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `member_profiles` ADD COLUMN `heightCm` INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** v8（v4.5）：新增帖子轻回应表 comments（长按表情 + 评论）。 */
        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `comments` (
                        `id` TEXT NOT NULL,
                        `coupleId` TEXT NOT NULL,
                        `recordId` TEXT NOT NULL,
                        `authorUid` TEXT NOT NULL,
                        `kind` TEXT NOT NULL,
                        `emoji` TEXT NOT NULL,
                        `content` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `deleted` INTEGER NOT NULL,
                        `deletedAt` INTEGER,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "eventflow.db")
                .addMigrations(
                    MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4,
                    MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8
                )
                .build()
    }
}
