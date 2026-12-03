package com.example.notifications

import android.app.Notification

data class SpamEvaluationInput(
    val packageName: String,
    val title: String,
    val text: String,
    val category: String,
    val isOtp: Boolean,
    val isAlerting: Boolean,
    val nowMs: Long = System.currentTimeMillis()
)

data class SpamDecision(
    val shouldSuppress: Boolean,
    val isFirstTriggerOfBurst: Boolean = false,
    val suppressedCountForApp: Int = 0,
    val cooldownUntilMs: Long = 0L,
    val reason: String = ""
)

/**
 * F6 Spam Suppression Engine:
 * - >= 3 notifications from same app in 60s
 * - >= 6 notifications from same app in 5m
 * - Duplicate normalized (packageName, title, text) within 30s
 * - Escalating cooldown ladder: 60s -> 5m -> 15m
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
        private const val WINDOW_1H_MS = 3_600_000L
        private const val INTERACTION_GRACE_MS = 5 * 60_000L

        private val COOLDOWN_LADDER_MS = longArrayOf(60_000L, 300_000L, 900_000L)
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
        val events: MutableList<EventRecord> = mutableListOf(),
        var cooldownUntilMs: Long = 0L,
        var ladderIndex: Int = 0,
        var lastLadderEscalationMs: Long = 0L,
        var suppressedInWindow: Int = 0,
        var interactedUntilMs: Long = 0L
    )

    private val perApp = mutableMapOf<String, AppSpamState>()
    private val suppressedHistoryTimestamps = mutableListOf<Long>()

    @Synchronized
    fun markAppInteracted(packageName: String, nowMs: Long = clockMs()) {
        if (packageName.isBlank()) return
        val state = perApp.getOrPut(packageName) { AppSpamState() }
        state.interactedUntilMs = nowMs + INTERACTION_GRACE_MS
        state.cooldownUntilMs = 0L
        state.ladderIndex = 0
        state.suppressedInWindow = 0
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

        state.events.removeAll { now - it.timestampMs > WINDOW_5M_MS }
        val normalizedSig = normalizeSignature(input.title, input.text)

        // Reset cooldown ladder after 15m of quiet
        if (state.lastLadderEscalationMs > 0L && now - state.lastLadderEscalationMs > 900_000L && now > state.cooldownUntilMs) {
            state.ladderIndex = 0
            state.suppressedInWindow = 0
        }

        val lastSig = state.events.lastOrNull()?.normalizedSig
        // Currently inside cooldown?
        if (now < state.cooldownUntilMs) {
            // Materially different non-duplicate message outside a fresh 60s burst? Allow if ladderIndex == 0 and gap >= 8s
            val count60s = state.events.count { now - it.timestampMs <= WINDOW_60S_MS }
            val isDuplicate = state.events.any { now - it.timestampMs <= WINDOW_DUP_30S_MS && it.normalizedSig == normalizedSig }
            if (!isDuplicate && count60s < 3 && lastSig != null && normalizedSig != lastSig && state.suppressedInWindow >= 1) {
                state.events.add(EventRecord(now, normalizedSig))
                return SpamDecision(shouldSuppress = false, reason = "materially_different")
            }

            state.suppressedInWindow++
            suppressedHistoryTimestamps.add(now)
            // Escalate ladder if spam keeps hammering during cooldown
            if (state.suppressedInWindow % 3 == 0 && state.ladderIndex < COOLDOWN_LADDER_MS.lastIndex) {
                state.ladderIndex++
                val nextDuration = COOLDOWN_LADDER_MS[state.ladderIndex]
                state.cooldownUntilMs = now + nextDuration
                state.lastLadderEscalationMs = now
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
            val cooldownMs = COOLDOWN_LADDER_MS[state.ladderIndex.coerceIn(0, COOLDOWN_LADDER_MS.lastIndex)]
            state.cooldownUntilMs = now + cooldownMs
            state.lastLadderEscalationMs = now
            state.suppressedInWindow++
            suppressedHistoryTimestamps.add(now)
            val wasFirst = state.suppressedInWindow == 1
            if (state.ladderIndex < COOLDOWN_LADDER_MS.lastIndex) {
                state.ladderIndex++
            }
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
