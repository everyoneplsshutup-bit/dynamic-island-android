package com.example.notifications

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow
import java.util.UUID

@Entity(tableName = "notifications_inbox")
data class NotificationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val notificationKey: String,
    val packageName: String,
    val appName: String,
    val title: String,
    val text: String,
    val category: String = "",
    val channelId: String = "",
    val channelName: String = "",
    val timestamp: Long = System.currentTimeMillis(),
    val isRead: Boolean = false,
    val statusBadge: String = "",
    val suppressedCount: Int = 0
)

@Entity(tableName = "app_rules")
data class AppRuleEntity(
    @PrimaryKey val packageName: String,
    val appName: String,
    val allowIslandPreview: Boolean = true,
    val isExemptFromAutoCollapse: Boolean = false,
    val allowFloatingWindow: Boolean = false
)

@Entity(tableName = "channel_rules")
data class ChannelRuleEntity(
    @PrimaryKey val compoundKey: String,
    val packageName: String,
    val channelId: String,
    val channelName: String,
    val muted: Boolean = false,
    val mutedAt: Long = 0L
)

object TaskConstants {
    const val MAX_VISIBLE_ISLAND_ROWS = 4
    const val MAX_TASKS = 4
    const val MAX_STORED_TASKS = 50
    const val MAX_TITLE_LENGTH = 120
    const val DONE_FADE_RETENTION_MS = 650L
}

@Entity(tableName = "local_tasks")
data class LocalTaskEntity(
    @PrimaryKey val id: String = UUID.randomUUID().toString(),
    val title: String,
    val isDone: Boolean = false,
    val createdAt: Long = System.currentTimeMillis(),
    val sortOrder: Int = 0
)

@Entity(tableName = "app_icon_accents")
data class AppIconAccentEntity(
    @PrimaryKey val cacheKey: String,
    val argb: Int,
    val updatedAt: Long = System.currentTimeMillis()
)

@Dao
interface NotificationDao {
    @Query("SELECT * FROM notifications_inbox ORDER BY timestamp DESC LIMIT 200")
    fun observeAll(): Flow<List<NotificationEntity>>

    @Query("SELECT * FROM notifications_inbox WHERE isRead = 0 ORDER BY timestamp DESC")
    fun observeUnread(): Flow<List<NotificationEntity>>

    @Query("SELECT COALESCE(SUM(suppressedCount), 0) FROM notifications_inbox WHERE timestamp >= :sinceMs AND suppressedCount > 0")
    fun observeSuppressedCountSince(sinceMs: Long): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: NotificationEntity): Long

    @Query("UPDATE notifications_inbox SET isRead = 1 WHERE id = :id")
    suspend fun markRead(id: Long)

    @Query("UPDATE notifications_inbox SET isRead = 1")
    suspend fun markAllRead()

    @Query("DELETE FROM notifications_inbox WHERE notificationKey = :key")
    suspend fun deleteByKey(key: String)

    @Query("DELETE FROM notifications_inbox")
    suspend fun clearAll()
}

@Dao
interface AppRuleDao {
    @Query("SELECT * FROM app_rules ORDER BY appName ASC")
    fun observeAll(): Flow<List<AppRuleEntity>>

    @Query("SELECT * FROM app_rules WHERE packageName = :pkg LIMIT 1")
    suspend fun getByPackage(pkg: String): AppRuleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: AppRuleEntity)

    @Query("UPDATE app_rules SET allowIslandPreview = :allowed WHERE packageName = :pkg")
    suspend fun setIslandPreviewAllowed(pkg: String, allowed: Boolean)

    @Query("UPDATE app_rules SET allowFloatingWindow = :allowed WHERE packageName = :pkg")
    suspend fun setFloatingAllowed(pkg: String, allowed: Boolean)

    @Query("DELETE FROM app_rules")
    suspend fun clearAll()
}

@Dao
interface ChannelRuleDao {
    @Query("SELECT * FROM channel_rules ORDER BY packageName ASC, channelName ASC")
    fun observeAll(): Flow<List<ChannelRuleEntity>>

    @Query("SELECT * FROM channel_rules WHERE packageName = :pkg ORDER BY channelName ASC")
    fun observeForPackage(pkg: String): Flow<List<ChannelRuleEntity>>

    @Query("SELECT * FROM channel_rules WHERE muted = 1 ORDER BY mutedAt DESC")
    fun observeMuted(): Flow<List<ChannelRuleEntity>>

    @Query("SELECT * FROM channel_rules WHERE compoundKey = :compoundKey LIMIT 1")
    suspend fun getByKey(compoundKey: String): ChannelRuleEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(rule: ChannelRuleEntity)

    @Query("UPDATE channel_rules SET muted = :muted, mutedAt = :mutedAt WHERE compoundKey = :compoundKey")
    suspend fun setMuted(compoundKey: String, muted: Boolean, mutedAt: Long = System.currentTimeMillis())

    @Query("DELETE FROM channel_rules")
    suspend fun clearAll()
}

@Dao
interface TaskDao {
    @Query("SELECT * FROM local_tasks ORDER BY isDone ASC, sortOrder ASC, createdAt DESC")
    fun observeAll(): Flow<List<LocalTaskEntity>>

    @Query("SELECT * FROM local_tasks WHERE isDone = 0 ORDER BY isDone ASC, sortOrder ASC, createdAt DESC")
    fun observeIncomplete(): Flow<List<LocalTaskEntity>>

    @Query("SELECT COUNT(*) FROM local_tasks")
    suspend fun countAll(): Int

    @Query("SELECT COUNT(*) FROM local_tasks WHERE isDone = 0")
    suspend fun countIncomplete(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(task: LocalTaskEntity)

    @Query("UPDATE local_tasks SET isDone = :done WHERE id = :id")
    suspend fun setDone(id: String, done: Boolean)

    @Query("DELETE FROM local_tasks WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM local_tasks WHERE isDone = 1 AND createdAt < :cutoffMs")
    suspend fun deleteCompletedOlderThan(cutoffMs: Long): Int

    @Query("DELETE FROM local_tasks")
    suspend fun clearAll()
}

@Dao
interface AppIconAccentDao {
    @Query("SELECT * FROM app_icon_accents WHERE cacheKey = :cacheKey LIMIT 1")
    suspend fun get(cacheKey: String): AppIconAccentEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AppIconAccentEntity)

    @Query("DELETE FROM app_icon_accents")
    suspend fun clearAll()
}
