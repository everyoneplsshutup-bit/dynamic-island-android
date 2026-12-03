package com.example.system

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.notes.ClipboardDao
import com.example.notes.ClipboardEntity
import com.example.notes.NoteDao
import com.example.notes.NoteEntity
import com.example.notes.SavedLinkDao
import com.example.notes.SavedLinkEntity
import com.example.notes.VoiceMemoDao
import com.example.notes.VoiceMemoEntity
import com.example.notifications.AppIconAccentDao
import com.example.notifications.AppIconAccentEntity
import com.example.notifications.AppRuleDao
import com.example.notifications.AppRuleEntity
import com.example.notifications.ChannelRuleDao
import com.example.notifications.ChannelRuleEntity
import com.example.notifications.LocalTaskEntity
import com.example.notifications.NotificationDao
import com.example.notifications.NotificationEntity
import com.example.notifications.TaskDao
import com.example.vault.VaultDao
import com.example.vault.VaultItemEntity

@Database(
    entities = [
        NotificationEntity::class,
        AppRuleEntity::class,
        ChannelRuleEntity::class,
        LocalTaskEntity::class,
        AppIconAccentEntity::class,
        NoteEntity::class,
        VoiceMemoEntity::class,
        ClipboardEntity::class,
        SavedLinkEntity::class,
        VaultItemEntity::class
    ],
    version = 3,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun notificationDao(): NotificationDao
    abstract fun appRuleDao(): AppRuleDao
    abstract fun channelRuleDao(): ChannelRuleDao
    abstract fun taskDao(): TaskDao
    abstract fun appIconAccentDao(): AppIconAccentDao
    abstract fun noteDao(): NoteDao
    abstract fun voiceMemoDao(): VoiceMemoDao
    abstract fun clipboardDao(): ClipboardDao
    abstract fun savedLinkDao(): SavedLinkDao
    abstract fun vaultDao(): VaultDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `channel_rules` (`compoundKey` TEXT NOT NULL, `packageName` TEXT NOT NULL, `channelId` TEXT NOT NULL, `channelName` TEXT NOT NULL, `muted` INTEGER NOT NULL, `mutedAt` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`compoundKey`))"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `local_tasks` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `isDone` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `sortOrder` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `app_icon_accents` (`cacheKey` TEXT NOT NULL, `argb` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`cacheKey`))"
                )
            }
        }

        private fun hasColumn(db: SupportSQLiteDatabase, table: String, column: String): Boolean {
            db.query("PRAGMA table_info(`$table`)").use { cursor ->
                val nameIdx = cursor.getColumnIndex("name")
                while (cursor.moveToNext()) {
                    if (nameIdx >= 0 && cursor.getString(nameIdx) == column) return true
                }
            }
            return false
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                if (!hasColumn(db, "notifications_inbox", "statusBadge")) {
                    db.execSQL("ALTER TABLE notifications_inbox ADD COLUMN statusBadge TEXT NOT NULL DEFAULT ''")
                }
                if (!hasColumn(db, "notifications_inbox", "suppressedCount")) {
                    db.execSQL("ALTER TABLE notifications_inbox ADD COLUMN suppressedCount INTEGER NOT NULL DEFAULT 0")
                }
                if (!hasColumn(db, "channel_rules", "mutedAt")) {
                    db.execSQL("ALTER TABLE channel_rules ADD COLUMN mutedAt INTEGER NOT NULL DEFAULT 0")
                }
                val hasIsDone = hasColumn(db, "local_tasks", "isDone")
                val hasSortOrder = hasColumn(db, "local_tasks", "sortOrder")
                val hasLegacyIsCompleted = hasColumn(db, "local_tasks", "isCompleted")
                if (!hasIsDone || !hasSortOrder || hasLegacyIsCompleted) {
                    db.execSQL(
                        "CREATE TABLE IF NOT EXISTS `local_tasks_new` (`id` TEXT NOT NULL, `title` TEXT NOT NULL, `isDone` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, `sortOrder` INTEGER NOT NULL, PRIMARY KEY(`id`))"
                    )
                    val doneExpr = if (hasIsDone) "`isDone`" else if (hasLegacyIsCompleted) "`isCompleted`" else "0"
                    val sortExpr = if (hasSortOrder) "`sortOrder`" else "0"
                    db.execSQL(
                        "INSERT OR IGNORE INTO `local_tasks_new` (`id`, `title`, `isDone`, `createdAt`, `sortOrder`) SELECT CAST(`id` AS TEXT), `title`, $doneExpr, `createdAt`, $sortExpr FROM `local_tasks`"
                    )
                    db.execSQL("DROP TABLE IF EXISTS `local_tasks`")
                    db.execSQL("ALTER TABLE `local_tasks_new` RENAME TO `local_tasks`")
                }
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `app_icon_accents` (`cacheKey` TEXT NOT NULL, `argb` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`cacheKey`))"
                )
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "dynamic_island.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
