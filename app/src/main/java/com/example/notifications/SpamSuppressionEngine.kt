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
    val appName: String = ""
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
    val suppressedCount: Int
) {
    val countLastHour: Int get() = suppressedCount
}

typealias AppSpamSummary = AppSuppressionSummary

/**
 * F6 Spam Suppression Engine:
 * - >= 3 notifications from same app in 60s
 * - >= 6 notifications from same app in 5m
 * - Duplicate normalized (packageName, title, text) within 30s
 * - Exact cooldown ladder:
 *   1) First burst -> show first summary, suppress rest for 60s
 *   2) If app posts again during 60s cooldown -> extend ONCE to 5 min
 *   3) A third burst within 10 min -> 15 min cooldown
 *   After cooldown expires, next notification shows normally and burst counter resets.
 * - Exemptions: OTP, calls, alarms/timers, interacted apps, own app, neverSuppressPackages
 */
class SpamSuppressionEngine(
    private val ownPackageName: String,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    companion object {
        private const val WINDOW_60S_MS = 60_000L
        private const val WINDOW_5M_MS = 300_000L
        private const val WINDOW_10M_MS = 600_000L
        private const val WINDOW_DUP_30S_MS = 30_000L
        private const val WINDOW_1H_MS = 3_600_000L
        private const val INTERACTION_GRACE_MS = 5 * 60_000L

        const val COOLDOWN_60S_MS = 60_000L
        const val COOLDOWN_5M_MS = 300_000L
        const val COOLDOWN_15M_MS = 900_000L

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

    private data class SuppressedRecord(
        val timestampMs: Long,
        val packageName: String,
        val appName: String
    )

    private data class AppSpamState(
        val events: MutableList<EventRecord> = mutableListOf(),
        val burstTimestamps: MutableList<Long> = mutableListOf(),
        var cooldownUntilMs: Long = 0L,
        var extendedTo5mThisCooldown: Boolean = false,
        var suppressedInWindow: Int = 0,
        var interactedUntilMs: Long = 0L
    )

    private val perApp = mutableMapOf<String, AppSpamState>()
    private val suppressedHistory = mutableListOf<SuppressedRecord>()

    @Synchronized
    fun markAppInteracted(packageName: String, nowMs: Long = clockMs()) {
        if (packageName.isBlank()) return
        val state = perApp.getOrPut(packageName) { AppSpamState() }
        state.interactedUntilMs = nowMs + INTERACTION_GRACE_MS
        state.cooldownUntilMs = 0L
        state.extendedTo5mThisCooldown = false
        state.suppressedInWindow = 0
        state.events.clear()
        state.burstTimestamps.clear()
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

        val state = perApp.getOrPut(input.packageName) { AppSpamState() }
        if (now < state.interactedUntilMs) {
            return SpamDecision(shouldSuppress = false, reason = "exempt_interacted")
        }

        state.burstTimestamps.removeAll { now - it > WINDOW_10M_MS }

        // Once cooldown ends, reset counter & active burst window so next notification shows normally
        if (state.cooldownUntilMs > 0L && now >= state.cooldownUntilMs) {
            state.cooldownUntilMs = 0L
            state.extendedTo5mThisCooldown = false
            state.suppressedInWindow = 0
            state.events.clear()
        }

        state.events.removeAll { now - it.timestampMs > WINDOW_5M_MS }
        val normalizedSig = normalizeSignature(input.title, input.text)
        val displayApp = input.appName.ifBlank { input.packageName }

        // Currently inside cooldown: extend ONCE from 60s to 5m on re-post
        if (now < state.cooldownUntilMs) {
            if (!state.extendedTo5mThisCooldown) {
                state.extendedTo5mThisCooldown = true
                state.cooldownUntilMs = now + COOLDOWN_5M_MS
            }
            state.suppressedInWindow++
            suppressedHistory.add(SuppressedRecord(now, input.packageName, displayApp))
            state.events.add(EventRecord(now, normalizedSig))
            return SpamDecision(
                shouldSuppress = true,
                isFirstTriggerOfBurst = false,
                suppressedCountForApp = state.suppressedInWindow,
                cooldownUntilMs = state.cooldownUntilMs,
                reason = "cooldown_active"
            )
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
            state.burstTimestamps.add(now)
            val isThirdBurstIn10m = state.burstTimestamps.size >= 3
            val cooldownMs = if (isThirdBurstIn10m) COOLDOWN_15M_MS else COOLDOWN_60S_MS
            state.cooldownUntilMs = now + cooldownMs
            state.extendedTo5mThisCooldown = isThirdBurstIn10m
            state.suppressedInWindow++
            suppressedHistory.add(SuppressedRecord(now, input.packageName, displayApp))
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
        return suppressedHistory.size
    }

    @Synchronized
    fun suppressedByAppLastHour(nowMs: Long = clockMs()): List<AppSuppressionSummary> {
        pruneOldGlobalHistory(nowMs)
        return suppressedHistory
            .groupBy { it.packageName }
            .map { (pkg, entries) ->
                val resolvedName = entries.lastOrNull { it.appName.isNotBlank() }?.appName ?: pkg
                AppSuppressionSummary(
                    packageName = pkg,
                    appName = resolvedName,
                    suppressedCount = entries.size
                )
            }
            .sortedByDescending { it.suppressedCount }
    }

    @Synchronized
    fun suppressedPerAppLastHour(nowMs: Long = clockMs()): List<AppSuppressionSummary> =
        suppressedByAppLastHour(nowMs)

    @Synchronized
    fun resetAll() {
        perApp.clear()
        suppressedHistory.clear()
    }

    private fun pruneOldGlobalHistory(nowMs: Long) {
        suppressedHistory.removeAll { nowMs - it.timestampMs > WINDOW_1H_MS }
    }

    private fun normalizeSignature(title: String, text: String): String {
        val cleanTitle = title.trim().lowercase().replace(Regex("\\s+"), " ")
        val cleanText = text.trim().lowercase().replace(Regex("\\s+"), " ")
        return "$cleanTitle|$cleanText"
    }
}
