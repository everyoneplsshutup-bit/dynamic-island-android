package com.example.island

import android.os.SystemClock
import com.example.system.IslandSoundEvent
import com.example.system.IslandTab
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Single source of truth for the Dynamic Island StateFlow<IslandState>.
 * Notification listener, media hub, battery monitor, and timer engine only write events into it.
 */
class IslandController(
    private val onSoundEvent: (IslandSoundEvent) -> Unit = {},
    private val onBeforeOpenFromIdle: () -> Unit = {},
    dispatcher: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.Main.immediate,
    private val elapsedTimeProvider: () -> Long = { SystemClock.elapsedRealtime() },
    private val stateStore: com.example.system.RuntimeStateStore? = null
) {

    private val scope = CoroutineScope(SupervisorJob() + dispatcher)

    private val _state = MutableStateFlow(
        if (stateStore != null) {
            val (savedAlerts, savedNotifs) = stateStore.loadInboxHistory()
            IslandState(
                alertsHistory = savedAlerts,
                notificationsHistory = savedNotifs
            )
        } else {
            IslandState()
        }
    )
    val state: StateFlow<IslandState> = _state.asStateFlow()

    private fun persistInboxHistory() {
        val snap = _state.value
        stateStore?.saveInboxHistory(snap.alertsHistory, snap.notificationsHistory)
    }

    private data class PendingDwell(
        val activityId: String,
        val totalMs: Long,
        var remainingMs: Long,
        var resumedAtElapsedMs: Long,
        var job: Job? = null
    )

    private val dwellEntries = java.util.concurrent.ConcurrentHashMap<String, PendingDwell>()
    private var bannerClearJob: Job? = null
    private var undoClearJob: Job? = null
    private var modeBeforeInboxClear: IslandMode? = null
    private val otpExpiryJobs = java.util.concurrent.ConcurrentHashMap<String, Job>()

    private var activeDwellActivityId: String? = null
    private val dwellPauseReasons = mutableSetOf<DwellPauseReason>()

    fun upsertActivity(
        activity: IslandActivity,
        autoShowCompact: Boolean = true,
        autoDismissMs: Long? = null,
        autoExpandToFull: Boolean = false
    ) {
        if ((autoShowCompact || autoExpandToFull) && _state.value.mode == IslandMode.IDLE) {
            onBeforeOpenFromIdle()
        }
        var expandedNow = false
        var actuallyChanged = false
        _state.update { current ->
            val existingIdx = current.activityQueue.indexOfFirst { it.id == activity.id }
            val existing = if (existingIdx >= 0) current.activityQueue[existingIdx] else null

            // NO-FLICKER RULE (ajitpal 2.4.1):
            // 1. If visible content is identical (either currently displayed or just displaced to Inbox),
            //    ignore redundant re-posts (zero redraw, zero accidental re-pop).
            if (existing != null && isVisuallySame(existing, activity)) {
                return@update current
            }
            if (existing == null && activity is IslandActivity.NotificationPreview) {
                val displacedSame = current.notificationsHistory.firstOrNull { it.id == activity.id }
                if (displacedSame != null && isVisuallySame(displacedSame, activity)) {
                    return@update current
                }
            }
            actuallyChanged = true

            // Replace-not-stack transient NotificationPreview pill while keeping replaced items in Inbox
            val baseQueue = if (activity is IslandActivity.NotificationPreview && existing == null) {
                current.activityQueue.filterNot { it is IslandActivity.NotificationPreview && it.id != activity.id }
            } else {
                current.activityQueue
            }

            // 2. Ajitpal rule: existing ongoing activities keep their relative place rather than stealing front;
            //    only a genuinely NEW pop event comes to the front.
            val isNewPop = existing == null
            val updatedQueue = if (!isNewPop && baseQueue.any { it.id == activity.id }) {
                baseQueue.map { if (it.id == activity.id) activity else it }
            } else {
                listOf(activity) + baseQueue
            }

            val nextPromotedId = if (isNewPop) activity.id else current.promotedPrimaryId

            val targetTab = when (activity) {
                is IslandActivity.Timer -> IslandTab.TIMER
                is IslandActivity.Music -> IslandTab.MUSIC
                is IslandActivity.VoiceRecording -> IslandTab.MEMO
                is IslandActivity.ScreenRecording, is IslandActivity.Volume -> IslandTab.TOOLS
                is IslandActivity.Alert, is IslandActivity.NotificationPreview, is IslandActivity.DownloadProgress -> IslandTab.ALERTS
                else -> current.activeTab
            }

            val isExistingUpdate = existing != null
            val suppressPopupsForLandscape = current.isLandscapeHidden && !current.isCalibrationPreview
            val newMode = when {
                suppressPopupsForLandscape -> IslandMode.IDLE
                autoExpandToFull && !isExistingUpdate -> {
                    expandedNow = current.mode != IslandMode.EXPANDED
                    IslandMode.EXPANDED
                }
                current.mode == IslandMode.EXPANDED -> IslandMode.EXPANDED
                current.mode == IslandMode.MEDIUM -> IslandMode.MEDIUM
                current.mode == IslandMode.LINE -> IslandMode.LINE
                !autoShowCompact || isExistingUpdate -> current.mode
                updatedQueue.size >= 2 -> IslandMode.SPLIT
                updatedQueue.isNotEmpty() -> IslandMode.COMPACT
                else -> IslandMode.IDLE
            }

            val updatedAlerts = if (activity is IslandActivity.Alert) {
                (listOf(activity) + current.alertsHistory.filterNot { it.id == activity.id }).take(25)
            } else {
                current.alertsHistory
            }

            val updatedNotifs = if (activity is IslandActivity.NotificationPreview) {
                (listOf(activity) + current.notificationsHistory.filterNot { it.id == activity.id }).take(40)
            } else {
                current.notificationsHistory
            }

            if (newMode == IslandMode.LINE || newMode == IslandMode.MEDIUM || newMode == IslandMode.EXPANDED) {
                dwellPauseReasons.add(DwellPauseReason.EXPANDED)
            } else {
                dwellPauseReasons.remove(DwellPauseReason.EXPANDED)
            }

            current.copy(
                mode = newMode,
                activeTab = if (autoExpandToFull && !isExistingUpdate) targetTab else current.activeTab,
                activityQueue = updatedQueue,
                promotedPrimaryId = nextPromotedId,
                alertsHistory = updatedAlerts,
                notificationsHistory = updatedNotifs
            )
        }

        if (!actuallyChanged) return
        if (activity is IslandActivity.Alert || activity is IslandActivity.NotificationPreview) {
            persistInboxHistory()
        }
        val suppressSoundForLandscape = _state.value.isLandscapeHidden && !_state.value.isCalibrationPreview
        if (!suppressSoundForLandscape) {
            if (expandedNow) {
                onSoundEvent(IslandSoundEvent.EXPAND)
            } else if (activity is IslandActivity.NotificationPreview) {
                onSoundEvent(IslandSoundEvent.NOTIFICATION)
            }
        }

        if (activity is IslandActivity.NotificationPreview && activity.otpExpiresAtMs > 0L) {
            scheduleOtpExpiry(activity.id, activity.otpExpiresAtMs)
        }

        if (autoDismissMs != null && autoDismissMs > 0L) {
            startDwellTimer(activity.id, autoDismissMs)
        }
    }

    internal fun hasScheduledOtpExpiry(activityId: String): Boolean =
        otpExpiryJobs[activityId]?.isActive == true

    private fun scheduleOtpExpiry(activityId: String, expiresAtMs: Long) {
        otpExpiryJobs.remove(activityId)?.cancel()
        val delayMs = (expiresAtMs - System.currentTimeMillis()).coerceAtLeast(0L)
        val job = scope.launch {
            if (delayMs > 0L) delay(delayMs)
            otpExpiryJobs.remove(activityId)
            expireOtp(activityId)
        }
        otpExpiryJobs[activityId] = job
    }

    internal fun hasScheduledDwellRemoval(activityId: String): Boolean {
        val entry = dwellEntries[activityId] ?: return false
        return entry.job?.isActive == true || (dwellPauseReasons.isNotEmpty() && entry.remainingMs > 0L)
    }

    private fun startDwellTimer(activityId: String, durationMs: Long) {
        dwellEntries.remove(activityId)?.job?.cancel()
        val nowElapsed = elapsedTimeProvider()
        val entry = PendingDwell(
            activityId = activityId,
            totalMs = durationMs,
            remainingMs = durationMs,
            resumedAtElapsedMs = nowElapsed
        )
        dwellEntries[activityId] = entry
        activeDwellActivityId = activityId

        val paused = dwellPauseReasons.isNotEmpty()
        _state.update {
            it.copy(
                dwellTargetActivityId = activityId,
                dwellTotalMs = durationMs,
                dwellRemainingMs = durationMs,
                isDwellPaused = paused
            )
        }

        if (!paused) {
            scheduleDwellCountdown(entry)
        }
    }

    private fun scheduleDwellCountdown(entry: PendingDwell) {
        entry.job?.cancel()
        val delayMs = entry.remainingMs.coerceAtLeast(80L)
        entry.resumedAtElapsedMs = elapsedTimeProvider()
        entry.job = scope.launch {
            delay(delayMs)
            if (dwellEntries[entry.activityId] === entry && dwellPauseReasons.isEmpty()) {
                dwellEntries.remove(entry.activityId)
                removeActivity(entry.activityId)
            }
        }
    }

    fun setDwellPaused(reason: DwellPauseReason, paused: Boolean) {
        val wasPaused = dwellPauseReasons.isNotEmpty()
        if (paused) {
            dwellPauseReasons.add(reason)
        } else {
            dwellPauseReasons.remove(reason)
        }
        val nowPaused = dwellPauseReasons.isNotEmpty()
        if (wasPaused == nowPaused) return

        if (dwellEntries.isEmpty()) return
        val nowElapsed = elapsedTimeProvider()
        if (nowPaused) {
            dwellEntries.values.forEach { entry ->
                val elapsed = (nowElapsed - entry.resumedAtElapsedMs).coerceAtLeast(0L)
                entry.remainingMs = (entry.remainingMs - elapsed).coerceAtLeast(300L)
                entry.job?.cancel()
                entry.job = null
            }
            val displayRemaining = activeDwellActivityId?.let { dwellEntries[it]?.remainingMs } ?: 0L
            _state.update {
                it.copy(
                    dwellRemainingMs = displayRemaining,
                    isDwellPaused = true
                )
            }
        } else {
            dwellEntries.values.toList().forEach { entry ->
                scheduleDwellCountdown(entry)
            }
            val displayRemaining = activeDwellActivityId?.let { dwellEntries[it]?.remainingMs } ?: 0L
            _state.update {
                it.copy(
                    dwellRemainingMs = displayRemaining,
                    isDwellPaused = false
                )
            }
        }
    }

    fun removeActivity(id: String) {
        dwellEntries.remove(id)?.job?.cancel()
        if (activeDwellActivityId == id) {
            activeDwellActivityId = dwellEntries.keys.firstOrNull()
        }
        val nextActiveEntry = activeDwellActivityId?.let { dwellEntries[it] }
        _state.update { current ->
            val remaining = current.activityQueue.filterNot { it.id == id }
            val nextPromoted = if (current.promotedPrimaryId == id) null else current.promotedPrimaryId
            val nextMode = when {
                current.mode == IslandMode.EXPANDED -> IslandMode.EXPANDED
                current.mode == IslandMode.MEDIUM && remaining.isNotEmpty() -> IslandMode.MEDIUM
                current.mode == IslandMode.LINE && remaining.isNotEmpty() -> IslandMode.LINE
                remaining.size >= 2 -> IslandMode.SPLIT
                remaining.size == 1 -> IslandMode.COMPACT
                else -> IslandMode.IDLE
            }
            current.copy(
                mode = nextMode,
                activityQueue = remaining,
                promotedPrimaryId = nextPromoted,
                dwellTargetActivityId = if (current.dwellTargetActivityId == id) nextActiveEntry?.activityId else current.dwellTargetActivityId,
                dwellTotalMs = if (current.dwellTargetActivityId == id) (nextActiveEntry?.totalMs ?: 0L) else current.dwellTotalMs,
                dwellRemainingMs = if (current.dwellTargetActivityId == id) (nextActiveEntry?.remainingMs ?: 0L) else current.dwellRemainingMs
            )
        }
    }

    fun openFromPill(twoStageOpen: Boolean, tab: IslandTab? = null) {
        val currentMode = _state.value.mode
        if (currentMode == IslandMode.IDLE) {
            onBeforeOpenFromIdle()
        }
        if (twoStageOpen) {
            val primary = _state.value.primaryActivity
            when (currentMode) {
                IslandMode.IDLE -> expandToMedium(tab)
                IslandMode.COMPACT -> {
                    if (primary is IslandActivity.Alert ||
                        primary is IslandActivity.NotificationPreview ||
                        primary is IslandActivity.Timer
                    ) {
                        expandToMedium(tab)
                    } else {
                        expandToLine(tab)
                    }
                }
                IslandMode.SPLIT -> {
                    if (primary is IslandActivity.Timer) {
                        expandToMedium(tab)
                    } else {
                        expandToLine(tab)
                    }
                }
                else -> expand(tab)
            }
        } else {
            expand(tab)
        }
    }

    fun expandToLine(tab: IslandTab? = null) {
        val wasOpen = _state.value.mode == IslandMode.LINE || _state.value.mode == IslandMode.MEDIUM || _state.value.mode == IslandMode.EXPANDED
        setDwellPaused(DwellPauseReason.EXPANDED, true)
        _state.update { current ->
            val resolvedTab = tab ?: defaultTabForPrimary(current.primaryActivity, current.activeTab)
            current.copy(
                mode = IslandMode.LINE,
                activeTab = resolvedTab,
                isMoreRowOpen = !resolvedTab.isMainRow,
                pullDownProgress = 0f
            )
        }
        if (!wasOpen) {
            onSoundEvent(IslandSoundEvent.EXPAND)
        }
    }

    fun expandToMedium(tab: IslandTab? = null) {
        val wasMediumOrExpanded = _state.value.mode == IslandMode.MEDIUM || _state.value.mode == IslandMode.EXPANDED
        setDwellPaused(DwellPauseReason.EXPANDED, true)
        _state.update { current ->
            val resolvedTab = tab ?: defaultTabForPrimary(current.primaryActivity, current.activeTab)
            current.copy(
                mode = IslandMode.MEDIUM,
                activeTab = resolvedTab,
                isMoreRowOpen = !resolvedTab.isMainRow,
                pullDownProgress = 0f
            )
        }
        if (!wasMediumOrExpanded) {
            onSoundEvent(IslandSoundEvent.EXPAND)
        }
    }

    fun expand(tab: IslandTab? = null) {
        val wasExpanded = _state.value.mode == IslandMode.EXPANDED
        setDwellPaused(DwellPauseReason.EXPANDED, true)
        _state.update { current ->
            val resolvedTab = tab ?: defaultTabForPrimary(current.primaryActivity, current.activeTab)
            current.copy(
                mode = IslandMode.EXPANDED,
                activeTab = resolvedTab,
                isMoreRowOpen = !resolvedTab.isMainRow,
                pullDownProgress = 0f,
                needsKeyboardFocus = (resolvedTab == IslandTab.SEARCH || resolvedTab == IslandTab.NOTES)
            )
        }
        if (!wasExpanded) {
            onSoundEvent(IslandSoundEvent.EXPAND)
        }
    }

    /**
     * Staged collapse for interactive swipe-down / Back (Full -> Line -> Compact/Idle).
     */
    fun stepDownCollapse(twoStageOpen: Boolean) {
        val current = _state.value
        if (twoStageOpen && current.mode == IslandMode.EXPANDED) {
            expandToLine(current.activeTab)
            onSoundEvent(IslandSoundEvent.COLLAPSE)
        } else {
            collapse()
        }
    }

    var lastCloseTimestampMs: Long = 0L
        private set

    fun setCapturingOverlayHidden(hidden: Boolean) {
        _state.update { it.copy(isCapturingOverlayHidden = hidden) }
    }

    fun collapse() {
        lastCloseTimestampMs = System.currentTimeMillis()
        val wasOpen = _state.value.mode == IslandMode.EXPANDED ||
            _state.value.mode == IslandMode.MEDIUM ||
            _state.value.mode == IslandMode.LINE
        setDwellPaused(DwellPauseReason.EXPANDED, false)
        _state.update { current ->
            val nextMode = when {
                current.activityQueue.size >= 2 -> IslandMode.SPLIT
                current.activityQueue.size == 1 -> IslandMode.COMPACT
                else -> IslandMode.IDLE
            }
            current.copy(
                mode = nextMode,
                isMoreRowOpen = false,
                isFlashlightCardOpen = false,
                pullDownProgress = 0f,
                needsKeyboardFocus = false
            )
        }
        if (wasOpen) {
            onSoundEvent(IslandSoundEvent.COLLAPSE)
        }
    }

    fun collapseToIdle() {
        lastCloseTimestampMs = System.currentTimeMillis()
        setDwellPaused(DwellPauseReason.EXPANDED, false)
        _state.update { current ->
            current.copy(
                mode = IslandMode.IDLE,
                isMoreRowOpen = false,
                isFlashlightCardOpen = false,
                pullDownProgress = 0f,
                needsKeyboardFocus = false
            )
        }
    }

    fun swapPrimaryAndSecondary() {
        _state.update { current ->
            val secondary = current.secondaryActivity ?: return@update current
            current.copy(promotedPrimaryId = secondary.id)
        }
        onSoundEvent(IslandSoundEvent.TAP)
    }

    fun nextNotification() {
        _state.update { current ->
            val notifs = current.notificationsHistory
            if (notifs.size <= 1) {
                val activeNotifs = current.activityQueue.filterIsInstance<IslandActivity.NotificationPreview>()
                if (activeNotifs.size <= 1) return@update current
                val curId = current.primaryActivity?.id
                val curIdx = activeNotifs.indexOfFirst { it.id == curId }
                val next = activeNotifs[(curIdx + 1) % activeNotifs.size]
                return@update current.copy(promotedPrimaryId = next.id)
            }
            val curId = current.primaryActivity?.id
            val curIdx = notifs.indexOfFirst { it.id == curId }
            val next = notifs[(curIdx + 1) % notifs.size]
            val updatedQueue = (current.activityQueue.filterNot { it is IslandActivity.NotificationPreview } + next)
                .sortedByDescending { it.priority }
            current.copy(activityQueue = updatedQueue, promotedPrimaryId = next.id)
        }
        onSoundEvent(IslandSoundEvent.TAP)
    }

    fun dismissActiveNotification() {
        val current = _state.value
        val target = (current.primaryActivity as? IslandActivity.NotificationPreview)
            ?: current.activityQueue.filterIsInstance<IslandActivity.NotificationPreview>().firstOrNull()
        if (target != null) {
            dismissNotificationById(target.id)
        } else if (current.alertsHistory.isNotEmpty()) {
            _state.update { it.copy(alertsHistory = it.alertsHistory.drop(1)) }
            persistInboxHistory()
            onSoundEvent(IslandSoundEvent.COLLAPSE)
        }
    }

    fun dismissNotificationById(id: String) {
        _state.update { current ->
            val remainingNotifs = current.notificationsHistory.filterNot { it.id == id }
            val remainingQueue = current.activityQueue.filterNot { it.id == id }
            val nextMode = when {
                current.mode == IslandMode.EXPANDED -> IslandMode.EXPANDED
                current.mode == IslandMode.MEDIUM && remainingQueue.isNotEmpty() -> IslandMode.MEDIUM
                current.mode == IslandMode.LINE && remainingQueue.isNotEmpty() -> IslandMode.LINE
                remainingQueue.size >= 2 -> IslandMode.SPLIT
                remainingQueue.size == 1 -> IslandMode.COMPACT
                else -> IslandMode.IDLE
            }
            current.copy(
                mode = nextMode,
                notificationsHistory = remainingNotifs,
                activityQueue = remainingQueue
            )
        }
        persistInboxHistory()
        onSoundEvent(IslandSoundEvent.COLLAPSE)
    }

    fun dismissAppGroup(packageName: String) {
        _state.update { current ->
            val remainingNotifs = current.notificationsHistory.filterNot { it.packageName == packageName }
            val remainingQueue = current.activityQueue.filterNot {
                it is IslandActivity.NotificationPreview && it.packageName == packageName
            }
            current.copy(
                notificationsHistory = remainingNotifs,
                activityQueue = remainingQueue
            )
        }
        persistInboxHistory()
        onSoundEvent(IslandSoundEvent.COLLAPSE)
    }

    fun clearInboxWithUndo() {
        val previousMode = _state.value.mode
        val wasOpen = previousMode == IslandMode.EXPANDED ||
            previousMode == IslandMode.MEDIUM ||
            previousMode == IslandMode.LINE
        modeBeforeInboxClear = if (wasOpen) previousMode else null
        lastCloseTimestampMs = System.currentTimeMillis()
        setDwellPaused(DwellPauseReason.EXPANDED, false)
        _state.update { current ->
            val snapshot = current.notificationsHistory to current.alertsHistory
            val nonAlerts = current.activityQueue.filterNot {
                it is IslandActivity.Alert || it is IslandActivity.NotificationPreview
            }
            val nextMode = when {
                nonAlerts.size >= 2 -> IslandMode.SPLIT
                nonAlerts.size == 1 -> IslandMode.COMPACT
                else -> IslandMode.IDLE
            }
            current.copy(
                mode = nextMode,
                isMoreRowOpen = false,
                isFlashlightCardOpen = false,
                pullDownProgress = 0f,
                needsKeyboardFocus = false,
                notificationsHistory = emptyList(),
                alertsHistory = emptyList(),
                activityQueue = nonAlerts,
                undoableClearedInbox = if (snapshot.first.isEmpty() && snapshot.second.isEmpty()) null else snapshot
            )
        }
        persistInboxHistory()
        undoClearJob?.cancel()
        undoClearJob = scope.launch {
            delay(5000L)
            modeBeforeInboxClear = null
            _state.update { it.copy(undoableClearedInbox = null) }
        }
        onSoundEvent(IslandSoundEvent.COLLAPSE)
    }

    fun undoInboxClear() {
        undoClearJob?.cancel()
        val restoreMode = modeBeforeInboxClear
        modeBeforeInboxClear = null
        _state.update { current ->
            val snap = current.undoableClearedInbox ?: return@update current
            current.copy(
                mode = restoreMode ?: current.mode,
                notificationsHistory = snap.first,
                alertsHistory = snap.second,
                undoableClearedInbox = null
            )
        }
        persistInboxHistory()
        onSoundEvent(IslandSoundEvent.TAP)
    }

    fun pruneStaleNotifications(activeNotificationIds: Set<String>) {
        _state.update { current ->
            val remaining = current.activityQueue.filter { item ->
                when (item) {
                    is IslandActivity.NotificationPreview -> item.id in activeNotificationIds
                    is IslandActivity.DownloadProgress -> item.id in activeNotificationIds
                    else -> true
                }
            }
            if (remaining.size == current.activityQueue.size) return@update current
            val nextPromoted = if (current.promotedPrimaryId != null && remaining.none { it.id == current.promotedPrimaryId }) {
                null
            } else {
                current.promotedPrimaryId
            }
            val nextMode = when {
                current.mode == IslandMode.EXPANDED -> IslandMode.EXPANDED
                current.mode == IslandMode.MEDIUM && remaining.isNotEmpty() -> IslandMode.MEDIUM
                current.mode == IslandMode.LINE && remaining.isNotEmpty() -> IslandMode.LINE
                remaining.size >= 2 -> IslandMode.SPLIT
                remaining.size == 1 -> IslandMode.COMPACT
                else -> IslandMode.IDLE
            }
            current.copy(
                mode = nextMode,
                activityQueue = remaining,
                promotedPrimaryId = nextPromoted
            )
        }
    }

    fun updateBatteryTelemetry(levelPercent: Int, isCharging: Boolean, isLowBatteryWarning: Boolean) {
        _state.update { current ->
            if (current.batteryLevelPercent == levelPercent &&
                current.isBatteryCharging == isCharging &&
                current.isLowBatteryWarning == isLowBatteryWarning
            ) {
                current
            } else {
                current.copy(
                    batteryLevelPercent = levelPercent,
                    isBatteryCharging = isCharging,
                    isLowBatteryWarning = isLowBatteryWarning
                )
            }
        }
    }

    fun setPullDownProgress(progress: Float) {
        _state.update { current ->
            val clamped = progress.coerceIn(0f, 1f)
            if (current.pullDownProgress == clamped) current else current.copy(pullDownProgress = clamped)
        }
    }

    fun selectTab(tab: IslandTab) {
        _state.update { current ->
            current.copy(
                mode = IslandMode.EXPANDED,
                activeTab = tab,
                isMoreRowOpen = !tab.isMainRow,
                needsKeyboardFocus = (tab == IslandTab.SEARCH || tab == IslandTab.NOTES)
            )
        }
        if (tab == IslandTab.SEARCH) {
            onSoundEvent(IslandSoundEvent.SEARCH_OPEN)
        } else {
            onSoundEvent(IslandSoundEvent.TAP)
        }
    }

    fun toggleMoreRow() {
        _state.update { it.copy(isMoreRowOpen = !it.isMoreRowOpen) }
        onSoundEvent(IslandSoundEvent.TAP)
    }

    fun setKeyboardFocusNeeded(needed: Boolean) {
        _state.update { it.copy(needsKeyboardFocus = needed) }
    }

    fun setSelectMode(enabled: Boolean) {
        _state.update {
            it.copy(
                isSelectModeActive = enabled,
                ocrSelection = if (enabled) null else it.ocrSelection,
                mode = if (enabled) IslandMode.COMPACT else it.mode
            )
        }
    }

    fun setOcrSelection(selection: OcrSelectionState?) {
        _state.update {
            it.copy(
                isSelectModeActive = false,
                ocrSelection = selection
            )
        }
    }

    fun updateOcrRange(startIndex: Int, endIndex: Int, activeHandle: Int, anchorX: Float, anchorY: Float) {
        _state.update { current ->
            val sel = current.ocrSelection ?: return@update current
            if (sel.tokens.isEmpty()) return@update current
            val maxIdx = sel.tokens.lastIndex
            val s = startIndex.coerceIn(0, maxIdx)
            val e = endIndex.coerceIn(0, maxIdx)
            val orderedStart = minOf(s, e)
            val orderedEnd = maxOf(s, e)
            current.copy(
                ocrSelection = sel.copy(
                    startTokenIndex = orderedStart,
                    endTokenIndex = orderedEnd,
                    activeDragHandle = activeHandle,
                    anchorX = anchorX,
                    anchorY = anchorY
                )
            )
        }
    }

    fun finishOcrHandleDrag() {
        _state.update { current ->
            val sel = current.ocrSelection ?: return@update current
            current.copy(ocrSelection = sel.copy(activeDragHandle = 0))
        }
    }

    fun selectAllOcrTokens() {
        _state.update { current ->
            val sel = current.ocrSelection ?: return@update current
            if (sel.tokens.isEmpty()) return@update current
            current.copy(
                ocrSelection = sel.copy(
                    startTokenIndex = 0,
                    endTokenIndex = sel.tokens.lastIndex,
                    activeDragHandle = 0
                )
            )
        }
        onSoundEvent(IslandSoundEvent.TAP)
    }

    fun dismissOcrSelection() {
        _state.update { it.copy(ocrSelection = null, isSelectModeActive = false) }
    }

    fun setFlashlightCardOpen(open: Boolean) {
        _state.update { it.copy(isFlashlightCardOpen = open) }
    }

    fun setFloatingSidebarOpen(@Suppress("UNUSED_PARAMETER") open: Boolean) {
        _state.update { it.copy(isFloatingSidebarOpen = false) }
    }

    fun setFloatingMiniTab(tab: IslandTab?) {
        _state.update {
            it.copy(
                activeFloatingMiniTab = null,
                isFloatingSidebarOpen = false
            )
        }
        if (tab != null) {
            expand(tab)
        }
    }

    fun setDragOverIsland(active: Boolean) {
        _state.update { it.copy(isDragOverIsland = active) }
    }

    fun setCalibrationPreview(active: Boolean) {
        _state.update { it.copy(isCalibrationPreview = active) }
    }

    data class QueuedLandscapeNotification(
        val activity: IslandActivity.NotificationPreview,
        val dwellMs: Long,
        val autoExpand: Boolean,
        val queuedAtMs: Long,
        val isOtp: Boolean
    )

    private val landscapeNotificationQueue = mutableListOf<QueuedLandscapeNotification>()

    fun queueWhileLandscape(
        activity: IslandActivity.NotificationPreview,
        dwellMs: Long,
        autoExpand: Boolean,
        isOtp: Boolean,
        nowMs: Long = System.currentTimeMillis()
    ) {
        synchronized(landscapeNotificationQueue) {
            landscapeNotificationQueue.removeAll { it.activity.id == activity.id }
            landscapeNotificationQueue.add(
                QueuedLandscapeNotification(
                    activity = activity,
                    dwellMs = dwellMs,
                    autoExpand = autoExpand,
                    queuedAtMs = nowMs,
                    isOtp = isOtp
                )
            )
            if (landscapeNotificationQueue.size > 12) {
                landscapeNotificationQueue.removeAt(0)
            }
        }
    }

    fun drainQueuedAfterPortraitReturn(
        activeSystemKeys: Set<String>,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<List<QueuedLandscapeNotification>, List<QueuedLandscapeNotification>> {
        val snapshot = synchronized(landscapeNotificationQueue) {
            landscapeNotificationQueue.toList().also { landscapeNotificationQueue.clear() }
        }
        val toReplay = mutableListOf<QueuedLandscapeNotification>()
        val missed = mutableListOf<QueuedLandscapeNotification>()
        for (item in snapshot) {
            val maxAge = if (item.isOtp) 60_000L else 120_000L
            val age = (nowMs - item.queuedAtMs).coerceAtLeast(0L)
            val stillActive = item.activity.notificationKey.isBlank() || item.activity.notificationKey in activeSystemKeys
            if (stillActive && age <= maxAge) {
                toReplay.add(item)
            } else {
                missed.add(item)
            }
        }
        return toReplay to missed
    }

    fun markOngoingNotification(id: String) {
        _state.update { current ->
            val updatedQueue = current.activityQueue.map {
                if (it is IslandActivity.NotificationPreview && it.id == id) it.copy(isOngoing = true) else it
            }
            val updatedHist = current.notificationsHistory.map {
                if (it.id == id) it.copy(isOngoing = true) else it
            }
            current.copy(activityQueue = updatedQueue, notificationsHistory = updatedHist)
        }
    }

    fun syncCalendarEvent(snapshot: com.example.system.CalendarEventSnapshot?) {
        val existingCalendarIds = _state.value.activityQueue
            .filterIsInstance<IslandActivity.CalendarEvent>()
            .map { it.id }
        if (snapshot == null) {
            existingCalendarIds.forEach { removeActivity(it) }
            return
        }
        val calId = "calendar_${snapshot.eventId}"
        existingCalendarIds.filter { it != calId }.forEach { removeActivity(it) }
        val mins = snapshot.minutesUntilStart()
        upsertActivity(
            IslandActivity.CalendarEvent(
                id = calId,
                eventId = snapshot.eventId,
                title = snapshot.title,
                startTimeMs = snapshot.startTimeMs,
                endTimeMs = snapshot.endTimeMs,
                location = snapshot.location,
                joinUrl = snapshot.meetingUrl,
                minutesUntilStart = mins,
                isJoinEnabled = snapshot.isJoinEnabled()
            ),
            autoShowCompact = false
        )
    }

    fun updateTiltRotateState(uiState: com.example.system.TiltRotateUiState) {
        _state.update { current ->
            if (current.tiltRotateUi == uiState &&
                current.pendingRotateRotation == (if (uiState.visible) uiState.targetRotation else null)
            ) {
                current
            } else {
                current.copy(
                    tiltRotateUi = uiState,
                    pendingRotateRotation = if (uiState.visible) uiState.targetRotation else null
                )
            }
        }
    }

    fun updateSuppressedStats(count: Int, byApp: List<com.example.notifications.AppSuppressionSummary> = emptyList()) {
        _state.update { current ->
            current.copy(
                suppressedLastHourCount = count,
                suppressedByAppLastHour = byApp
            )
        }
    }

    fun updateSuppressedLastHour(count: Int, perApp: List<com.example.notifications.AppSuppressionSummary> = emptyList()) {
        updateSuppressedStats(count, perApp)
    }

    fun expireOtp(activityId: String) {
        otpExpiryJobs.remove(activityId)?.cancel()
        _state.update { current ->
            val newQueue = current.activityQueue.map { act ->
                if (act.id == activityId && act is IslandActivity.NotificationPreview) {
                    act.copy(otpCode = null, otpExpiresAtMs = 0L, isOtpRedacted = false)
                } else act
            }
            val newHist = current.notificationsHistory.map { act ->
                if (act.id == activityId && act is IslandActivity.NotificationPreview) {
                    act.copy(otpCode = null, otpExpiresAtMs = 0L, isOtpRedacted = false)
                } else act
            }
            val filteredQueue = newQueue.filterNot { it.id == activityId && it is IslandActivity.NotificationPreview && it.otpCode == null }
            val nextMode = when {
                filteredQueue.size >= 2 -> IslandMode.SPLIT
                filteredQueue.size == 1 -> IslandMode.COMPACT
                else -> IslandMode.IDLE
            }
            current.copy(
                activityQueue = filteredQueue,
                notificationsHistory = newHist,
                mode = if (current.primaryActivity?.id == activityId) nextMode else current.mode
            )
        }
    }

    fun setDeviceLocked(locked: Boolean) {
        _state.update { current ->
            if (!locked && !current.isDeviceLocked) return@update current
            if (locked) {
                val redactedQueue = current.activityQueue.map { act ->
                    if (act is IslandActivity.NotificationPreview && (!act.otpCode.isNullOrBlank() || act.hasVisibleOtp)) {
                        act.copy(
                            otpCode = null,
                            isOtpRedacted = true,
                            title = "Verification code received",
                            text = "Unlock device to view"
                        )
                    } else act
                }
                val redactedHist = current.notificationsHistory.map { act ->
                    if (!act.otpCode.isNullOrBlank() || act.hasVisibleOtp) {
                        act.copy(
                            otpCode = null,
                            isOtpRedacted = true,
                            title = "Verification code received",
                            text = "Unlock device to view"
                        )
                    } else act
                }
                current.copy(
                    isDeviceLocked = true,
                    activityQueue = redactedQueue,
                    notificationsHistory = redactedHist
                )
            } else {
                current.copy(isDeviceLocked = false)
            }
        }
    }

    fun showTransientBanner(message: String, durationMs: Long = 2400L) {
        _state.update { it.copy(statusBanner = message) }
        bannerClearJob?.cancel()
        bannerClearJob = scope.launch {
            delay(durationMs)
            _state.update { it.copy(statusBanner = null) }
        }
    }

    fun setForegroundPackage(packageName: String?) {
        _state.update { current ->
            if (current.currentForegroundPackage == packageName) current
            else current.copy(currentForegroundPackage = packageName)
        }
    }

    fun showApprovalPrompt(prompt: ApprovalPromptState) {
        _state.update { it.copy(approvalPrompt = prompt) }
        onSoundEvent(IslandSoundEvent.EXPAND)
    }

    fun dismissApprovalPrompt() {
        _state.update { it.copy(approvalPrompt = null) }
    }

    fun updateEarbudsBattery(deviceName: String?, percent: Int?) {
        _state.update { current ->
            current.copy(
                earbudsName = deviceName,
                earbudsBatteryPercent = percent
            )
        }
    }

    fun recordNotificationDiagnostic(appName: String, title: String, timeMs: Long, suppressionReason: String = "None") {
        _state.update { current ->
            current.copy(
                diagnostics = current.diagnostics.copy(
                    lastNotificationApp = appName,
                    lastNotificationTitle = title,
                    lastNotificationTimeMs = timeMs,
                    lastSuppressionReason = suppressionReason
                )
            )
        }
    }

    fun recordSuppressionReason(reason: String) {
        _state.update { current ->
            current.copy(
                diagnostics = current.diagnostics.copy(lastSuppressionReason = reason)
            )
        }
    }

    fun recordDeadZoneCollision() {
        _state.update { current ->
            current.copy(
                diagnostics = current.diagnostics.copy(
                    deadZoneCollisionCount = current.diagnostics.deadZoneCollisionCount + 1
                )
            )
        }
    }

    fun setHiddenReason(reason: String, serviceAlive: Boolean = true) {
        _state.update { current ->
            if (current.diagnostics.hiddenReason == reason && current.diagnostics.serviceAlive == serviceAlive) {
                current
            } else {
                current.copy(
                    diagnostics = current.diagnostics.copy(
                        hiddenReason = reason,
                        serviceAlive = serviceAlive
                    )
                )
            }
        }
    }

    fun updatePrivacyIndicator(indicator: PrivacyIndicatorState) {
        _state.update { current ->
            if (current.privacyIndicator == indicator) current
            else current.copy(privacyIndicator = indicator)
        }
    }

    fun setScreenRecording(active: Boolean) {
        _state.update { current ->
            if (current.isScreenRecording == active) current
            else current.copy(isScreenRecording = active)
        }
    }

    fun clearAlerts() {
        clearInboxWithUndo()
    }

    fun setLandscapeHidden(hidden: Boolean) {
        _state.update { current ->
            if (current.isLandscapeHidden == hidden) return@update current
            if (hidden) {
                dwellPauseReasons.remove(DwellPauseReason.EXPANDED)
                current.copy(
                    isLandscapeHidden = true,
                    mode = IslandMode.IDLE,
                    isMoreRowOpen = false,
                    isFlashlightCardOpen = false,
                    pullDownProgress = 0f,
                    needsKeyboardFocus = false
                )
            } else {
                val restoredMode = when {
                    current.activityQueue.size >= 2 -> IslandMode.SPLIT
                    current.activityQueue.size == 1 -> IslandMode.COMPACT
                    else -> IslandMode.IDLE
                }
                current.copy(
                    isLandscapeHidden = false,
                    mode = if (current.mode == IslandMode.IDLE) restoredMode else current.mode
                )
            }
        }
    }

    fun setPendingRotateRotation(rotation: Int?) {
        _state.update { current ->
            if (current.pendingRotateRotation == rotation) current
            else current.copy(pendingRotateRotation = rotation)
        }
    }

    fun showVolumeHud(percent: Int, isMuted: Boolean, outputLabel: String) {
        val clamped = percent.coerceIn(0, 100)
        upsertActivity(
            IslandActivity.Volume(
                streamPercent = clamped,
                isMuted = isMuted || clamped == 0,
                outputLabel = outputLabel
            ),
            autoShowCompact = true,
            autoDismissMs = 1900L
        )
    }

    private fun defaultTabForPrimary(primary: IslandActivity?, fallback: IslandTab): IslandTab = when (primary) {
        is IslandActivity.Timer -> IslandTab.TIMER
        is IslandActivity.Music -> IslandTab.MUSIC
        is IslandActivity.VoiceRecording -> IslandTab.MEMO
        is IslandActivity.ScreenRecording, is IslandActivity.Volume -> IslandTab.TOOLS
        is IslandActivity.Alert,
        is IslandActivity.NotificationPreview,
        is IslandActivity.DownloadProgress,
        is IslandActivity.CalendarEvent -> IslandTab.ALERTS
        else -> fallback
    }

    private fun isVisuallySame(a: IslandActivity, b: IslandActivity): Boolean = when {
        a is IslandActivity.Music && b is IslandActivity.Music ->
            a.packageName == b.packageName && a.title == b.title && a.artist == b.artist && a.isPlaying == b.isPlaying && a.durationMs == b.durationMs
        a is IslandActivity.Timer && b is IslandActivity.Timer ->
            a.label == b.label && (a.remainingMs / 1000L) == (b.remainingMs / 1000L) && a.isRunning == b.isRunning
        a is IslandActivity.Charging && b is IslandActivity.Charging ->
            a.levelPercent == b.levelPercent && a.isCharging == b.isCharging && a.isFull == b.isFull &&
                a.pluggedLabel == b.pluggedLabel && a.estimatedMinutesToFull == b.estimatedMinutesToFull &&
                a.isTrickleCharging == b.isTrickleCharging && a.isEstimatingChargeTime == b.isEstimatingChargeTime &&
                (a.wattageWatts?.toInt() == b.wattageWatts?.toInt())
        a is IslandActivity.NotificationPreview && b is IslandActivity.NotificationPreview ->
            a.packageName == b.packageName && a.appName == b.appName && a.title == b.title && a.text == b.text &&
                a.channelId == b.channelId && a.otpCode == b.otpCode && a.isOtpRedacted == b.isOtpRedacted &&
                a.suppressedCount == b.suppressedCount
        a is IslandActivity.DownloadProgress && b is IslandActivity.DownloadProgress ->
            a.title == b.title && a.progress == b.progress && a.max == b.max && a.indeterminate == b.indeterminate && a.speedText == b.speedText
        a is IslandActivity.ScreenRecording && b is IslandActivity.ScreenRecording ->
            a.isCountdown == b.isCountdown && a.countdownSec == b.countdownSec && (a.elapsedMs / 1000L) == (b.elapsedMs / 1000L)
        a is IslandActivity.VoiceRecording && b is IslandActivity.VoiceRecording ->
            (a.elapsedMs / 1000L) == (b.elapsedMs / 1000L)
        a is IslandActivity.Volume && b is IslandActivity.Volume ->
            a.streamPercent == b.streamPercent && a.isMuted == b.isMuted && a.outputLabel == b.outputLabel
        a is IslandActivity.CalendarEvent && b is IslandActivity.CalendarEvent ->
            a.eventId == b.eventId && a.title == b.title && a.minutesUntilStart == b.minutesUntilStart &&
                a.joinUrl == b.joinUrl && a.isJoinEnabled == b.isJoinEnabled
        a is IslandActivity.Alert && b is IslandActivity.Alert ->
            a.kind == b.kind && a.title == b.title && a.subtitle == b.subtitle
        else -> false
    }
}
