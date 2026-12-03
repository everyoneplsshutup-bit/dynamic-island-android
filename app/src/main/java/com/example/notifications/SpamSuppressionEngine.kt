package com.example.notifications

import android.app.Notification

data class SpamEvaluationInput(
    val packageName: String,
    val title: String,
    val text: String,
    val category: String,
    val isOtp: Boolean,
    val isAlerting: Boolean,
    val nowMs: Long = System.currentTimeMillis(),
    val appName: String = packageName
)

data class SpamDecision(
    val shouldSuppress: Boolean,
    val isFirstTriggerOfBurst: Boolean = false,
    val suppressedCountForApp: Int = 0,
    val cooldownUntilMs: Long = 0L,
    val reason: String = ""
)

data class AppSuppressionSummary(
    val packageName: String,
    val appName: String,
    val countLastHour: Int
)

/**
 * F6 Spam Suppression Engine:
 * - >= 3 notifications from same app in 60s
 * - >= 6 notifications from same app in 5m
 * - Duplicate normalized (packageName, title, text) within 30s
 * - Exact cooldown ladder:
 *   1) First burst -> show first, suppress rest for 60s
 *   2) If app posts again during cooldown -> extend ONCE to 5m
 *   3) 3rd burst in 10m -> 15m for that package
 *   4) After cooldown expires -> next notification shows normally and counter resets
 * - Exemptions: OTP, calls, alarms/timers, interacted apps, own app, neverSuppressPackages
 */
class SpamSuppressionEngine(
    private val ownPackageName: String,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    companion object {
        private const val WINDOW_60S_MS = 60_000L
        private const val WINDOW_5M_MS = 300_000L
        private const val WINDOW_DUP_30S_MS = 30_000L
        private const val WINDOW_10M_MS = 600_000L
        private const val WINDOW_1H_MS = 3_600_000L
        private const val INTERACTION_GRACE_MS = 5 * 60_000L

        private const val COOLDOWN_STAGE1_MS = 60_000L
        private const val COOLDOWN_STAGE2_MS = 300_000L
        private const val COOLDOWN_STAGE3_MS = 900_000L

        private val EXEMPT_CATEGORIES = setOf(
            Notification.CATEGORY_CALL,
            Notification.CATEGORY_ALARM,
            Notification.CATEGORY_REMINDER,
            Notification.CATEGORY_EVENT
        )
    }

    private data class EventRecord(
        val timestampMs: Long,
        val normalizedSig: String
    )

    private data class AppSpamState(
        var appName: String = "",
        val events: MutableList<EventRecord> = mutableListOf(),
        val burstTimestamps10m: MutableList<Long> = mutableListOf(),
        val suppressedTimestamps1h: MutableList<Long> = mutableListOf(),
        var cooldownUntilMs: Long = 0L,
        var extendedOnceInCooldown: Boolean = false,
        var suppressedInWindow: Int = 0,
        var interactedUntilMs: Long = 0L
    )

    private val perApp = mutableMapOf<String, AppSpamState>()
    private val suppressedHistoryTimestamps = mutableListOf<Long>()

    @Synchronized
    fun markAppInteracted(packageName: String, nowMs: Long = clockMs()) {
        if (packageName.isBlank()) return
        val state = perApp.getOrPut(packageName) { AppSpamState(appName = packageName) }
        state.interactedUntilMs = nowMs + INTERACTION_GRACE_MS
        state.cooldownUntilMs = 0L
        state.extendedOnceInCooldown = false
        state.suppressedInWindow = 0
        state.burstTimestamps10m.clear()
    }

    @Synchronized
    fun evaluate(
        input: SpamEvaluationInput,
        antiSpamEnabled: Boolean,
        neverSuppressPackages: Set<String>
    ): SpamDecision {
        val now = input.nowMs
        pruneOldGlobalHistory(now)

        if (!antiSpamEnabled) {
            return SpamDecision(shouldSuppress = false)
        }
        if (input.packageName == ownPackageName || input.packageName in neverSuppressPackages) {
            return SpamDecision(shouldSuppress = false, reason = "exempt_allowlist")
        }
        if (input.isOtp || input.category in EXEMPT_CATEGORIES) {
            return SpamDecision(shouldSuppress = false, reason = "exempt_category_or_otp")
        }
        if (!input.isAlerting) {
            return SpamDecision(shouldSuppress = false, reason = "silent_notification")
        }

        val state = perApp.getOrPut(input.packageName) { AppSpamState(appName = input.appName) }
        if (input.appName.isNotBlank()) {
            state.appName = input.appName
        }
        if (now < state.interactedUntilMs) {
            return SpamDecision(shouldSuppress = false, reason = "exempt_interacted")
        }

        state.events.removeAll { now - it.timestampMs > WINDOW_5M_MS }
        state.burstTimestamps10m.removeAll { now - it > WINDOW_10M_MS }
        state.suppressedTimestamps1h.removeAll { now - it > WINDOW_1H_MS }
        val normalizedSig = normalizeSignature(input.title, input.text)

        // Currently inside cooldown: suppress every post; extend ONCE from 60s -> 5m on re-post
        if (now < state.cooldownUntilMs) {
            state.suppressedInWindow++
            suppressedHistoryTimestamps.add(now)
            state.suppressedTimestamps1h.add(now)
            if (!state.extendedOnceInCooldown && state.burstTimestamps10m.size < 3) {
                state.cooldownUntilMs = now + COOLDOWN_STAGE2_MS
                state.extendedOnceInCooldown = true
            }
            state.events.add(EventRecord(now, normalizedSig))
            return SpamDecision(
                shouldSuppress = true,
                isFirstTriggerOfBurst = false,
                suppressedCountForApp = state.suppressedInWindow,
                cooldownUntilMs = state.cooldownUntilMs,
                reason = "cooldown_active"
            )
        }

        // Cooldown has expired: clear previous cooldown window counter so next notification shows normally
        if (state.cooldownUntilMs > 0L && now >= state.cooldownUntilMs) {
            state.cooldownUntilMs = 0L
            state.suppressedInWindow = 0
            state.extendedOnceInCooldown = false
            state.events.clear()
        }

        val isDup30s = state.events.any {
            now - it.timestampMs <= WINDOW_DUP_30S_MS && it.normalizedSig == normalizedSig
        }
        state.events.add(EventRecord(now, normalizedSig))

        val count60s = state.events.count { now - it.timestampMs <= WINDOW_60S_MS }
        val count5m = state.events.size

        val triggerReason = when {
            isDup30s -> "duplicate_30s"
            count60s >= 3 -> "burst_60s"
            count5m >= 6 -> "burst_5m"
            else -> null
        }

        if (triggerReason != null) {
            state.burstTimestamps10m.add(now)
            val cooldownMs = if (state.burstTimestamps10m.size >= 3) COOLDOWN_STAGE3_MS else COOLDOWN_STAGE1_MS
            state.cooldownUntilMs = now + cooldownMs
            state.extendedOnceInCooldown = false
            state.suppressedInWindow++
            suppressedHistoryTimestamps.add(now)
            state.suppressedTimestamps1h.add(now)
            val wasFirst = state.suppressedInWindow == 1
            return SpamDecision(
                shouldSuppress = true,
                isFirstTriggerOfBurst = wasFirst,
                suppressedCountForApp = state.suppressedInWindow,
                cooldownUntilMs = state.cooldownUntilMs,
                reason = triggerReason
            )
        }

        return SpamDecision(shouldSuppress = false)
    }

    @Synchronized
    fun suppressedCountLastHour(nowMs: Long = clockMs()): Int {
        pruneOldGlobalHistory(nowMs)
        return suppressedHistoryTimestamps.size
    }

    @Synchronized
    fun suppressedPerAppLastHour(nowMs: Long = clockMs()): List<AppSuppressionSummary> {
        pruneOldGlobalHistory(nowMs)
        return perApp.entries.mapNotNull { (pkg, state) ->
            state.suppressedTimestamps1h.removeAll { nowMs - it > WINDOW_1H_MS }
            val count = state.suppressedTimestamps1h.size
            if (count > 0) {
                AppSuppressionSummary(
                    packageName = pkg,
                    appName = state.appName.ifBlank { pkg },
                    countLastHour = count
                )
            } else {
                null
            }
        }.sortedByDescending { it.countLastHour }
    }

    @Synchronized
    fun resetAll() {
        perApp.clear()
        suppressedHistoryTimestamps.clear()
    }

    private fun pruneOldGlobalHistory(nowMs: Long) {
        suppressedHistoryTimestamps.removeAll { nowMs - it > WINDOW_1H_MS }
    }

    private fun normalizeSignature(title: String, text: String): String {
        val cleanTitle = title.trim().lowercase().replace(Regex("\\s+"), " ")
        val cleanText = text.trim().lowercase().replace(Regex("\\s+"), " ")
        return "$cleanTitle|$cleanText"
    }
}
