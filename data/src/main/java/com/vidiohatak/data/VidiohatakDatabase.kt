package com.vidiohatak.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        RecentLinkEntity::class,
        DownloadTaskEntity::class,
        StudioProjectEntity::class,
        AutomationRuleEntity::class,
        NotificationEntity::class,
        BackupRecordEntity::class,
        SmartInboxEntity::class,
        DownloadErrorLogEntity::class,
        MediaMetadataEntity::class,
        MediaCategoryEntity::class,
        MediaBookmarkEntity::class,
        LocalPlaylistEntity::class,
        LinkedFolderEntity::class
    ],
    version = 4,
    exportSchema = false
)
abstract class VidiohatakDatabase : RoomDatabase() {
    abstract fun recentLinkDao(): RecentLinkDao
    abstract fun downloadTaskDao(): DownloadTaskDao
    abstract fun studioProjectDao(): StudioProjectDao
    abstract fun automationRuleDao(): AutomationRuleDao
    abstract fun notificationDao(): NotificationDao
    abstract fun backupRecordDao(): BackupRecordDao
    abstract fun smartInboxDao(): SmartInboxDao
    abstract fun downloadErrorLogDao(): DownloadErrorLogDao
    abstract fun mediaMetadataDao(): MediaMetadataDao
    abstract fun mediaCategoryDao(): MediaCategoryDao
    abstract fun mediaBookmarkDao(): MediaBookmarkDao
    abstract fun localPlaylistDao(): LocalPlaylistDao
    abstract fun linkedFolderDao(): LinkedFolderDao

    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `smart_link_inbox` (
                        `id` TEXT NOT NULL,
                        `url` TEXT NOT NULL,
                        `canonicalUrl` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `platform` TEXT NOT NULL,
                        `contentType` TEXT NOT NULL,
                        `source` TEXT NOT NULL,
                        `analysisStatus` TEXT NOT NULL,
                        `downloadStatus` TEXT,
                        `isQueued` INTEGER NOT NULL,
                        `isDirectDownloadable` INTEGER NOT NULL,
                        `mimeType` TEXT NOT NULL,
                        `thumbnailUrl` TEXT,
                        `restrictionReason` TEXT,
                        `inspectionJson` TEXT,
                        `receivedAtMs` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `download_tasks` ADD COLUMN `platform` TEXT NOT NULL DEFAULT 'DIRECT_MEDIA'")
                db.execSQL("ALTER TABLE `download_tasks` ADD COLUMN `thumbnailUrl` TEXT")
                db.execSQL("ALTER TABLE `download_tasks` ADD COLUMN `qualityLabel` TEXT NOT NULL DEFAULT 'الأصل'")
                db.execSQL("ALTER TABLE `download_tasks` ADD COLUMN `formatExt` TEXT NOT NULL DEFAULT 'mp4'")
                db.execSQL("ALTER TABLE `download_tasks` ADD COLUMN `priority` TEXT NOT NULL DEFAULT 'NORMAL'")
                db.execSQL("ALTER TABLE `download_tasks` ADD COLUMN `queueOrder` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `download_tasks` ADD COLUMN `averageSpeedBytesPerSec` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `download_tasks` ADD COLUMN `etaSeconds` INTEGER")
                db.execSQL("ALTER TABLE `download_tasks` ADD COLUMN `retryCount` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `download_tasks` ADD COLUMN `maxRetries` INTEGER NOT NULL DEFAULT 3")
                db.execSQL("ALTER TABLE `download_tasks` ADD COLUMN `tempFilePath` TEXT")
                db.execSQL("ALTER TABLE `download_tasks` ADD COLUMN `audioTrackUrl` TEXT")
                db.execSQL("ALTER TABLE `download_tasks` ADD COLUMN `requiresMuxing` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `download_tasks` ADD COLUMN `integrityVerified` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `download_tasks` ADD COLUMN `checksumSha256` TEXT")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `download_error_logs` (
                        `id` TEXT NOT NULL,
                        `taskId` TEXT NOT NULL,
                        `taskTitle` TEXT NOT NULL,
                        `url` TEXT NOT NULL,
                        `errorMessage` TEXT NOT NULL,
                        `httpCode` INTEGER,
                        `retryAttempt` INTEGER NOT NULL,
                        `isPermanent` INTEGER NOT NULL,
                        `timestampMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `media_metadata` (
                        `uriString` TEXT NOT NULL,
                        `categoryId` TEXT NOT NULL,
                        `isCategoryAutoSuggested` INTEGER NOT NULL,
                        `tagsJson` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `isFavorite` INTEGER NOT NULL,
                        `watchLater` INTEGER NOT NULL,
                        `collectionName` TEXT,
                        `folderName` TEXT NOT NULL,
                        `lastOpenedAtMs` INTEGER,
                        `openCount` INTEGER NOT NULL,
                        `lastPositionMs` INTEGER NOT NULL,
                        `durationMs` INTEGER NOT NULL,
                        `width` INTEGER NOT NULL,
                        `height` INTEGER NOT NULL,
                        `bitrateBps` INTEGER NOT NULL,
                        `platformHint` TEXT,
                        `qualityHint` TEXT,
                        `fingerprintSha256` TEXT,
                        `visualHashHex` TEXT,
                        `codecSummary` TEXT,
                        `indexedTranscriptText` TEXT NOT NULL,
                        `indexedScreenText` TEXT NOT NULL,
                        `subtitleText` TEXT NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`uriString`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `media_categories` (
                        `id` TEXT NOT NULL,
                        `nameAr` TEXT NOT NULL,
                        `isDefault` INTEGER NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `media_bookmarks` (
                        `id` TEXT NOT NULL,
                        `mediaUri` TEXT NOT NULL,
                        `label` TEXT NOT NULL,
                        `positionMs` INTEGER NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `local_playlists` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `isAudioOnly` INTEGER NOT NULL,
                        `itemUrisJson` TEXT NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `linked_folders` (
                        `treeUri` TEXT NOT NULL,
                        `displayName` TEXT NOT NULL,
                        `addedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`treeUri`)
                    )
                    """.trimIndent()
                )
            }
        }

        @Volatile
        private var INSTANCE: VidiohatakDatabase? = null

        fun getInstance(context: Context): VidiohatakDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    VidiohatakDatabase::class.java,
                    "vidiohatak_core.db"
                ).addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                    .fallbackToDestructiveMigrationOnDowngrade(true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
