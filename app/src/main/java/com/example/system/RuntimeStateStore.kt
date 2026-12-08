package com.example.system

import android.content.Context
import android.content.SharedPreferences
import com.example.island.AlertKind
import com.example.island.IslandActivity
import org.json.JSONArray
import org.json.JSONObject

data class PersistedTimerState(
    val endWallMs: Long,
    val label: String,
    val totalMs: Long,
    val isRunning: Boolean,
    val remainingMs: Long
)

data class UncleanStartReport(
    val wasUnclean: Boolean,
    val lastCrashType: String?,
    val lastCrashStackHash: String?,
    val lastCrashAtMs: Long,
    val lastHeartbeatMs: Long = 0L
)

/**
 * Lightweight SharedPreferences + JSON persistence store matching [SettingsRepository]'s
 * synchronous boot-cache pattern. Survives spontaneous process restarts without requiring a
 * Room schema migration:
 * - Alerts inbox history (max 25) + notifications history (max 40) (#18.4 §1c-1)
 * - Active / paused countdown timer state (#18.4 §1c-2)
 * - Clean-shutdown flag & uncaught-exception diagnostics (#18.4 §1g-1)
 */
class RuntimeStateStore(
    private val prefs: SharedPreferences
) {
    constructor(context: Context, prefsName: String = DEFAULT_PREFS_NAME) : this(
        context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
    )

    companion object {
        const val DEFAULT_PREFS_NAME = "dynamic_island_runtime_state"
        private const val KEY_ALERTS_JSON = "alerts_history_json"
        private const val KEY_NOTIFS_JSON = "notifications_history_json"
        private const val KEY_TIMER_END_WALL_MS = "timer_end_wall_ms"
        private const val KEY_TIMER_LABEL = "timer_label"
        private const val KEY_TIMER_TOTAL_MS = "timer_total_ms"
        private const val KEY_TIMER_IS_RUNNING = "timer_is_running"
        private const val KEY_TIMER_REMAINING_MS = "timer_remaining_ms"
        private const val KEY_HAS_TIMER = "timer_has_state"
        private const val KEY_CLEAN_SHUTDOWN = "clean_shutdown"
        private const val KEY_LAST_CRASH_TYPE = "last_crash_type"
        private const val KEY_LAST_CRASH_STACK_HASH = "last_crash_stack_hash"
        private const val KEY_LAST_CRASH_AT_MS = "last_crash_at_ms"
        private const val KEY_LAST_HEARTBEAT_MS = "last_heartbeat_ms"
        private const val KEY_SERVICE_DEATH_COUNT = "accessibility_service_death_count"
        private const val KEY_LAST_RECORDED_DEATH_EPOCH = "accessibility_last_recorded_death_epoch"
        private const val KEY_APP_START_COUNT = "app_start_count"
        const val MAX_ALERTS = 25
        const val MAX_NOTIFS = 40

        fun computeStackHash(throwable: Throwable): String {
            var hash = -3750763034362895579L
            val topFrames = throwable.stackTrace.take(8)
            for (frame in topFrames) {
                val text = "${frame.className}.${frame.methodName}:${frame.lineNumber}"
                for (ch in text) {
                    hash = hash xor ch.code.toLong()
                    hash *= 1099511628211L
                }
            }
            return java.lang.Long.toHexString(hash)
        }
    }

    fun saveInboxHistory(
        alerts: List<IslandActivity.Alert>,
        notifications: List<IslandActivity.NotificationPreview>
    ) {
        val alertsArr = JSONArray()
        alerts.take(MAX_ALERTS).forEach { alert ->
            alertsArr.put(
                JSONObject().apply {
                    put("id", alert.id)
                    put("priority", alert.priority)
                    put("timestamp", alert.timestamp)
                    put("kind", alert.kind.name)
                    put("title", alert.title)
                    put("subtitle", alert.subtitle)
                }
            )
        }
        val notifsArr = JSONArray()
        notifications.take(MAX_NOTIFS).forEach { n ->
            notifsArr.put(
                JSONObject().apply {
                    put("id", n.id)
                    put("priority", n.priority)
                    put("timestamp", n.timestamp)
                    put("packageName", n.packageName)
                    put("appName", n.appName)
                    put("title", n.title)
                    put("text", n.text)
                    put("channelId", n.channelId)
                    put("channelName", n.channelName)
                    put("notificationKey", n.notificationKey)
                    put("isOtpRedacted", n.isOtpRedacted)
                    put("suppressedCount", n.suppressedCount)
                    put("statusBadge", n.statusBadge)
                    if (n.iconAccentArgb != null) put("iconAccentArgb", n.iconAccentArgb)
                }
            )
        }
        prefs.edit()
            .putString(KEY_ALERTS_JSON, alertsArr.toString())
            .putString(KEY_NOTIFS_JSON, notifsArr.toString())
            .apply()
    }

    fun loadInboxHistory(): Pair<List<IslandActivity.Alert>, List<IslandActivity.NotificationPreview>> {
        val alerts = runCatching {
            val raw = prefs.getString(KEY_ALERTS_JSON, null) ?: return@runCatching emptyList()
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length().coerceAtMost(MAX_ALERTS)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "").ifEmpty { continue }
                    val kindName = obj.optString("kind", AlertKind.GENERAL.name)
                    val kind = runCatching { AlertKind.valueOf(kindName) }.getOrDefault(AlertKind.GENERAL)
                    add(
                        IslandActivity.Alert(
                            id = id,
                            priority = obj.optInt("priority", 100),
                            timestamp = obj.optLong("timestamp", 0L),
                            kind = kind,
                            title = obj.optString("title", ""),
                            subtitle = obj.optString("subtitle", "")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())

        val notifs = runCatching {
            val raw = prefs.getString(KEY_NOTIFS_JSON, null) ?: return@runCatching emptyList()
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length().coerceAtMost(MAX_NOTIFS)) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "").ifEmpty { continue }
                    add(
                        IslandActivity.NotificationPreview(
                            id = id,
                            priority = obj.optInt("priority", 90),
                            timestamp = obj.optLong("timestamp", 0L),
                            packageName = obj.optString("packageName", ""),
                            appName = obj.optString("appName", ""),
                            title = obj.optString("title", ""),
                            text = obj.optString("text", ""),
                            channelId = obj.optString("channelId", ""),
                            channelName = obj.optString("channelName", ""),
                            iconAccentArgb = if (obj.has("iconAccentArgb")) obj.optInt("iconAccentArgb") else null,
                            notificationKey = obj.optString("notificationKey", ""),
                            isOtpRedacted = obj.optBoolean("isOtpRedacted", false),
                            suppressedCount = obj.optInt("suppressedCount", 0),
                            statusBadge = obj.optString("statusBadge", "")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())

        return alerts to notifs
    }

    fun saveTimerState(
        endWallMs: Long,
        label: String,
        totalMs: Long,
        isRunning: Boolean,
        remainingMs: Long
    ) {
        prefs.edit()
            .putBoolean(KEY_HAS_TIMER, true)
            .putLong(KEY_TIMER_END_WALL_MS, endWallMs)
            .putString(KEY_TIMER_LABEL, label)
            .putLong(KEY_TIMER_TOTAL_MS, totalMs)
            .putBoolean(KEY_TIMER_IS_RUNNING, isRunning)
            .putLong(KEY_TIMER_REMAINING_MS, remainingMs)
            .apply()
    }

    fun clearTimerState() {
        prefs.edit()
            .putBoolean(KEY_HAS_TIMER, false)
            .remove(KEY_TIMER_END_WALL_MS)
            .remove(KEY_TIMER_LABEL)
            .remove(KEY_TIMER_TOTAL_MS)
            .remove(KEY_TIMER_IS_RUNNING)
            .remove(KEY_TIMER_REMAINING_MS)
            .apply()
    }

    fun loadTimerState(): PersistedTimerState? {
        if (!prefs.getBoolean(KEY_HAS_TIMER, false)) return null
        return PersistedTimerState(
            endWallMs = prefs.getLong(KEY_TIMER_END_WALL_MS, 0L),
            label = prefs.getString(KEY_TIMER_LABEL, "Timer") ?: "Timer",
            totalMs = prefs.getLong(KEY_TIMER_TOTAL_MS, 0L),
            isRunning = prefs.getBoolean(KEY_TIMER_IS_RUNNING, false),
            remainingMs = prefs.getLong(KEY_TIMER_REMAINING_MS, 0L)
        )
    }

    /**
     * Checks whether the previous process recorded a graceful shutdown (`clean_shutdown == true`),
     * then clears the flag for the new session. Returns `wasUnclean = true` whenever the flag
     * is absent or false.
     */
    fun recordAppStartAndCheckUnclean(): UncleanStartReport {
        val wasClean = prefs.getBoolean(KEY_CLEAN_SHUTDOWN, false)
        val report = UncleanStartReport(
            wasUnclean = !wasClean,
            lastCrashType = prefs.getString(KEY_LAST_CRASH_TYPE, null),
            lastCrashStackHash = prefs.getString(KEY_LAST_CRASH_STACK_HASH, null),
            lastCrashAtMs = prefs.getLong(KEY_LAST_CRASH_AT_MS, 0L),
            lastHeartbeatMs = prefs.getLong(KEY_LAST_HEARTBEAT_MS, 0L)
        )
        prefs.edit().putBoolean(KEY_CLEAN_SHUTDOWN, false).commit()
        return report
    }

    fun recordHeartbeat(elapsedMs: Long = android.os.SystemClock.elapsedRealtime()) {
        prefs.edit().putLong(KEY_LAST_HEARTBEAT_MS, elapsedMs).apply()
    }

    fun getLastHeartbeatMs(): Long = prefs.getLong(KEY_LAST_HEARTBEAT_MS, 0L)

    fun incrementAppStartCount(): Int {
        val next = prefs.getInt(KEY_APP_START_COUNT, 0) + 1
        prefs.edit().putInt(KEY_APP_START_COUNT, next).commit()
        return next
    }

    fun getAppStartCount(): Int = prefs.getInt(KEY_APP_START_COUNT, 0)

    /**
     * Follow-up #18.6 §1e: Records an AccessibilityService death ONCE per [startCountEpoch],
     * deduping between `IslandService.onDestroy` and `IslandKeepAliveService` monitor polling
     * so a single death is never counted twice even when both observers fire.
     *
     * @return true if this epoch had not yet been recorded and the counter was incremented.
     */
    fun recordServiceDeath(startCountEpoch: Int): Boolean {
        val lastEpoch = prefs.getInt(KEY_LAST_RECORDED_DEATH_EPOCH, Int.MIN_VALUE)
        if (lastEpoch == startCountEpoch) return false
        val next = prefs.getInt(KEY_SERVICE_DEATH_COUNT, 0) + 1
        prefs.edit()
            .putInt(KEY_LAST_RECORDED_DEATH_EPOCH, startCountEpoch)
            .putInt(KEY_SERVICE_DEATH_COUNT, next)
            .commit()
        return true
    }

    fun incrementServiceDeathCount(): Int {
        val next = prefs.getInt(KEY_SERVICE_DEATH_COUNT, 0) + 1
        prefs.edit().putInt(KEY_SERVICE_DEATH_COUNT, next).commit()
        return next
    }

    fun getServiceDeathCount(): Int = prefs.getInt(KEY_SERVICE_DEATH_COUNT, 0)

    fun markCleanShutdown() {
        prefs.edit()
            .putBoolean(KEY_CLEAN_SHUTDOWN, true)
            .remove(KEY_LAST_CRASH_TYPE)
            .remove(KEY_LAST_CRASH_STACK_HASH)
            .remove(KEY_LAST_CRASH_AT_MS)
            .commit()
    }

    fun recordUncaughtException(throwable: Throwable, atMs: Long = System.currentTimeMillis()) {
        prefs.edit()
            .putBoolean(KEY_CLEAN_SHUTDOWN, false)
            .putString(KEY_LAST_CRASH_TYPE, throwable.javaClass.name)
            .putString(KEY_LAST_CRASH_STACK_HASH, computeStackHash(throwable))
            .putLong(KEY_LAST_CRASH_AT_MS, atMs)
            .commit()
    }

    fun clearAll() {
        prefs.edit().clear().apply()
    }
}
