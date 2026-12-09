package com.example.system

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.example.DynamicIslandApp
import com.example.island.AlertKind
import com.example.island.IslandActivity
import com.example.island.IslandController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class TimerUiState(
    val label: String = "Timer",
    val selectedHours: Int = 0,
    val selectedMinutes: Int = 5,
    val selectedSeconds: Int = 0,
    val totalMs: Long = 0L,
    val remainingMs: Long = 0L,
    val isRunning: Boolean = false,
    val isActive: Boolean = false,
    val isDone: Boolean = false,
    val mirroredClockLabel: String? = null,
    val mirroredRemainingMs: Long? = null,
    // Stopwatch state in the same panel
    val stopwatchElapsedMs: Long = 0L,
    val isStopwatchRunning: Boolean = false,
    val laps: List<Long> = emptyList(),
    // Pomodoro Focus Timer 25/5 state (§12-3)
    val isFocusMode: Boolean = false,
    val isFocusBreak: Boolean = false,
    val focusCycleCount: Int = 0
)

class TimerEngine(
    private val context: Context,
    private val islandController: IslandController,
    private val settingsRepository: SettingsRepository? = null,
    private val stateStore: RuntimeStateStore? = null,
    private val onTimerCompletedSound: () -> Unit = {}
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(TimerUiState())
    val state: StateFlow<TimerUiState> = _state.asStateFlow()

    @Volatile
    private var latestSettings: IslandSettings = IslandSettings()

    private var timerJob: Job? = null
    private var timerEndWallMs: Long = 0L

    private var stopwatchJob: Job? = null
    private var stopwatchStartWallMs: Long = 0L
    private var stopwatchAccumulatedMs: Long = 0L
    private var focusWorkDurationMs: Long = FOCUS_WORK_MS
    private var focusBreakDurationMs: Long = FOCUS_BREAK_MS

    init {
        settingsRepository?.let { repo ->
            scope.launch {
                repo.settingsFlow.collectLatest { latestSettings = it }
            }
        }
        restorePersistedTimerIfAny()
    }

    private fun restorePersistedTimerIfAny() {
        val saved = stateStore?.loadTimerState() ?: return
        val now = System.currentTimeMillis()
        if (saved.isRunning && saved.endWallMs > now) {
            val remaining = (saved.endWallMs - now).coerceAtLeast(0L)
            timerEndWallMs = saved.endWallMs
            _state.update {
                it.copy(
                    label = saved.label,
                    totalMs = saved.totalMs.coerceAtLeast(remaining),
                    remainingMs = remaining,
                    isRunning = true,
                    isActive = true,
                    isDone = false
                )
            }
            pushTimerToIsland(label = saved.label, isInitialStart = false)
            startTicker(label = saved.label)
        } else if (saved.isRunning && saved.endWallMs > 0L) {
            // Expired while process was dead: route once through existing deduped completion.
            timerEndWallMs = saved.endWallMs
            onTimerCompletedFromAlarm(fromTicker = false)
        } else if (!saved.isRunning && saved.remainingMs > 0L) {
            _state.update {
                it.copy(
                    label = saved.label,
                    totalMs = saved.totalMs.coerceAtLeast(saved.remainingMs),
                    remainingMs = saved.remainingMs,
                    isRunning = false,
                    isActive = true,
                    isDone = false
                )
            }
        }
    }

    fun setPickerDuration(hours: Int, minutes: Int, seconds: Int) {
        _state.update {
            it.copy(
                selectedHours = hours.coerceIn(0, 23),
                selectedMinutes = minutes.coerceIn(0, 59),
                selectedSeconds = seconds.coerceIn(0, 59)
            )
        }
    }

    fun startSleepTimer(durationMs: Long) {
        if (durationMs <= 0L) return
        timerEndWallMs = System.currentTimeMillis() + durationMs
        _state.update {
            it.copy(
                label = "Sleep",
                totalMs = durationMs,
                remainingMs = durationMs,
                isRunning = true,
                isActive = true,
                isDone = false
            )
        }
        scheduleExactAlarm(timerEndWallMs)
        stateStore?.saveTimerState(timerEndWallMs, "Sleep", durationMs, isRunning = true, remainingMs = durationMs)
        pushTimerToIsland(label = "Sleep", isInitialStart = true)
        startTicker(label = "Sleep")
    }

    fun startTimer() {
        val s = _state.value
        val durationMs = ((s.selectedHours * 3600L) + (s.selectedMinutes * 60L) + s.selectedSeconds) * 1000L
        if (durationMs <= 0L) return

        timerEndWallMs = System.currentTimeMillis() + durationMs
        _state.update {
            it.copy(
                label = "Timer",
                totalMs = durationMs,
                remainingMs = durationMs,
                isRunning = true,
                isActive = true,
                isDone = false
            )
        }
        scheduleExactAlarm(timerEndWallMs)
        stateStore?.saveTimerState(timerEndWallMs, "Timer", durationMs, isRunning = true, remainingMs = durationMs)
        pushTimerToIsland(label = "Timer", isInitialStart = true)
        startTicker("Timer")
    }

    fun pauseTimer() {
        if (!_state.value.isRunning) return
        timerJob?.cancel()
        cancelExactAlarm()
        val left = (timerEndWallMs - System.currentTimeMillis()).coerceAtLeast(0L)
        _state.update { it.copy(remainingMs = left, isRunning = false) }
        val cur = _state.value
        stateStore?.saveTimerState(0L, cur.label, cur.totalMs, isRunning = false, remainingMs = left)
        pushTimerToIsland(cur.label)
    }

    fun resumeTimer() {
        val left = _state.value.remainingMs
        if (left <= 0L || _state.value.isRunning) return
        timerEndWallMs = System.currentTimeMillis() + left
        _state.update { it.copy(isRunning = true, isDone = false) }
        val cur = _state.value
        scheduleExactAlarm(timerEndWallMs)
        stateStore?.saveTimerState(timerEndWallMs, cur.label, cur.totalMs, isRunning = true, remainingMs = left)
        startTicker(cur.label)
    }

    /**
     * Extends an active (running or paused) countdown by [deltaMs] (bounded to 24h max).
     * Returns true if time was added, false if no timer is active or [deltaMs] <= 0.
     */
    fun addTime(deltaMs: Long): Boolean {
        val s = _state.value
        if (!s.isActive || deltaMs <= 0L) return false
        val maxDurationMs = 24L * 3_600_000L
        val now = System.currentTimeMillis()
        val currentRemaining = if (s.isRunning) (timerEndWallMs - now).coerceAtLeast(0L) else s.remainingMs
        val newRemaining = (currentRemaining + deltaMs).coerceAtMost(maxDurationMs)
        val newTotal = maxOf(s.totalMs + deltaMs, newRemaining).coerceAtMost(maxDurationMs)
        if (s.isRunning) {
            timerEndWallMs = now + newRemaining
            scheduleExactAlarm(timerEndWallMs)
        }
        _state.update {
            it.copy(
                totalMs = newTotal,
                remainingMs = newRemaining,
                isDone = false
            )
        }
        stateStore?.saveTimerState(
            endWallMs = if (s.isRunning) timerEndWallMs else 0L,
            label = s.label,
            totalMs = newTotal,
            isRunning = s.isRunning,
            remainingMs = newRemaining
        )
        pushTimerToIsland(s.label)
        return true
    }

    fun startFocusTimer(
        workMs: Long = FOCUS_WORK_MS,
        breakMs: Long = FOCUS_BREAK_MS
    ) {
        if (workMs <= 0L || breakMs <= 0L) return
        focusWorkDurationMs = workMs
        focusBreakDurationMs = breakMs
        timerEndWallMs = System.currentTimeMillis() + workMs
        _state.update {
            it.copy(
                label = "Focus",
                totalMs = workMs,
                remainingMs = workMs,
                isRunning = true,
                isActive = true,
                isDone = false,
                isFocusMode = true,
                isFocusBreak = false
            )
        }
        scheduleExactAlarm(timerEndWallMs)
        stateStore?.saveTimerState(timerEndWallMs, "Focus", workMs, isRunning = true, remainingMs = workMs)
        pushTimerToIsland(label = "Focus", isInitialStart = true)
        startTicker(label = "Focus")
    }

    fun cancelTimer() {
        timerJob?.cancel()
        cancelExactAlarm()
        stateStore?.clearTimerState()
        _state.update {
            it.copy(
                totalMs = 0L,
                remainingMs = 0L,
                isRunning = false,
                isActive = false,
                isDone = false,
                isFocusMode = false,
                isFocusBreak = false
            )
        }
        islandController.removeActivity("timer_primary")
    }

    fun onTimerCompletedFromAlarm(fromTicker: Boolean = false) {
        timerJob?.cancel()
        val cur = _state.value
        if (cur.isFocusMode) {
            val nextIsBreak = !cur.isFocusBreak
            val nextDuration = if (nextIsBreak) focusBreakDurationMs else focusWorkDurationMs
            val nextLabel = if (nextIsBreak) "Break" else "Focus"
            val nextCycles = if (nextIsBreak) cur.focusCycleCount + 1 else cur.focusCycleCount
            timerEndWallMs = System.currentTimeMillis() + nextDuration
            _state.update {
                it.copy(
                    label = nextLabel,
                    totalMs = nextDuration,
                    remainingMs = nextDuration,
                    isRunning = true,
                    isActive = true,
                    isDone = false,
                    isFocusMode = true,
                    isFocusBreak = nextIsBreak,
                    focusCycleCount = nextCycles
                )
            }
            onTimerCompletedSound()
            val focusCycleId = "alert_focus_cycle_${nextCycles}_${if (nextIsBreak) "break" else "focus"}"
            android.util.Log.i(
                "TimerEngine",
                "focus-cycle-done-fired id=$focusCycleId fromTicker=$fromTicker nextIsBreak=$nextIsBreak cycle=$nextCycles"
            )
            islandController.upsertActivity(
                IslandActivity.Alert(
                    id = focusCycleId,
                    kind = AlertKind.FOCUS_CYCLE_DONE,
                    title = if (nextIsBreak) "Focus Done · 5m Break" else "Break Over · Focus",
                    subtitle = "Cycle #$nextCycles"
                ),
                autoShowCompact = true,
                autoDismissMs = 3000L
            )
            scheduleExactAlarm(timerEndWallMs)
            pushTimerToIsland(label = nextLabel, isInitialStart = false)
            startTicker(label = nextLabel)
            return
        }
        // §3.2a: Ticker already completed this run — skip duplicate alert and duplicate sound.
        if (cur.isDone) {
            android.util.Log.i(
                "TimerEngine",
                "timer-done-duplicate-skipped id=alert_timer_done_${timerEndWallMs} fromTicker=$fromTicker reason=already-done"
            )
            return
        }

        val completedRunToken = timerEndWallMs
        val deterministicAlertId = "alert_timer_done_${completedRunToken}"

        // Follow-up #18.6 §1g (SUPERSEDES #18.2 title guard): Cross-restart guard matches THIS
        // run's deterministic id BEFORE clearing state or mutating UI, so an earlier Timer Done
        // card from a different run never suppresses a dead-window completion re-fire.
        val duplicateInHistory = !fromTicker && islandController.state.value.alertsHistory.any {
            if (completedRunToken > 0L) {
                it.id == deterministicAlertId
            } else {
                it.id == deterministicAlertId || it.id.startsWith("alert_timer_done_")
            }
        }
        if (duplicateInHistory) {
            android.util.Log.i(
                "TimerEngine",
                "timer-done-duplicate-skipped id=$deterministicAlertId fromTicker=$fromTicker reason=history-match"
            )
            return
        }

        stateStore?.clearTimerState()
        _state.update {
            it.copy(
                remainingMs = 0L,
                isRunning = false,
                isActive = false,
                isDone = true
            )
        }
        islandController.removeActivity("timer_primary")

        onTimerCompletedSound()
        android.util.Log.i(
            "TimerEngine",
            "timer-done-fired id=$deterministicAlertId fromTicker=$fromTicker runToken=$completedRunToken"
        )
        islandController.upsertActivity(
            IslandActivity.Alert(
                id = deterministicAlertId,
                kind = AlertKind.TIMER_DONE,
                title = "Timer Done",
                subtitle = "Countdown finished"
            ),
            autoShowCompact = true,
            autoDismissMs = LIVE_ALERT_DWELL_MS
        )
    }

    fun updateMirroredClockTimer(label: String?, remainingMs: Long?) {
        _state.update {
            it.copy(
                mirroredClockLabel = label,
                mirroredRemainingMs = remainingMs
            )
        }
        if (label != null && remainingMs != null && remainingMs > 0L && !_state.value.isActive) {
            islandController.upsertActivity(
                IslandActivity.Timer(
                    id = "timer_clock_mirror",
                    label = label,
                    remainingMs = remainingMs,
                    totalMs = remainingMs.coerceAtLeast(1000L),
                    isRunning = true,
                    isMirroredFromClock = true
                ),
                autoShowCompact = true
            )
        } else if (label == null) {
            islandController.removeActivity("timer_clock_mirror")
        }
    }

    private fun startTicker(label: String = "Timer") {
        timerJob?.cancel()
        timerJob = scope.launch {
            while (isActive) {
                val left = (timerEndWallMs - System.currentTimeMillis()).coerceAtLeast(0L)
                _state.update { it.copy(remainingMs = left) }
                pushTimerToIsland(label)
                if (left <= 0L) {
                    android.util.Log.i("TimerEngine", "timer-ticker-expired runToken=$timerEndWallMs")
                    onTimerCompletedFromAlarm(fromTicker = true)
                    break
                }
                delay(100L)
            }
        }
    }

    private fun pushTimerToIsland(label: String = "Timer", isInitialStart: Boolean = false) {
        val s = _state.value
        if (!s.isActive) return
        val cfg = latestSettings.eventConfig(EventKind.TIMER)
        if (!latestSettings.timerEnabled || !cfg.enabled) return
        islandController.upsertActivity(
            IslandActivity.Timer(
                id = "timer_primary",
                label = label,
                remainingMs = s.remainingMs,
                totalMs = s.totalMs.coerceAtLeast(1L),
                isRunning = s.isRunning,
                isMirroredFromClock = false
            ),
            autoShowCompact = true,
            autoExpandToFull = cfg.autoExpand && isInitialStart
        )
    }

    // Stopwatch
    fun startStopwatch() {
        if (_state.value.isStopwatchRunning) return
        stopwatchStartWallMs = System.currentTimeMillis()
        _state.update { it.copy(isStopwatchRunning = true) }
        stopwatchJob?.cancel()
        stopwatchJob = scope.launch {
            while (isActive) {
                val total = stopwatchAccumulatedMs + (System.currentTimeMillis() - stopwatchStartWallMs)
                _state.update { it.copy(stopwatchElapsedMs = total) }
                delay(50L)
            }
        }
    }

    fun pauseStopwatch() {
        if (!_state.value.isStopwatchRunning) return
        stopwatchJob?.cancel()
        stopwatchAccumulatedMs += System.currentTimeMillis() - stopwatchStartWallMs
        _state.update {
            it.copy(
                stopwatchElapsedMs = stopwatchAccumulatedMs,
                isStopwatchRunning = false
            )
        }
    }

    fun resetStopwatch() {
        stopwatchJob?.cancel()
        stopwatchAccumulatedMs = 0L
        _state.update {
            it.copy(
                stopwatchElapsedMs = 0L,
                isStopwatchRunning = false,
                laps = emptyList()
            )
        }
    }

    fun lapStopwatch() {
        val current = _state.value.stopwatchElapsedMs
        _state.update { it.copy(laps = listOf(current) + it.laps) }
    }

    private fun scheduleExactAlarm(triggerAtMs: Long) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = alarmPendingIntent()
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (am.canScheduleExactAlarms()) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
                }
            } else {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            }
        } catch (_: SecurityException) {
            am.set(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
        }
    }

    private fun cancelExactAlarm() {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        am.cancel(alarmPendingIntent())
    }

    private fun alarmPendingIntent(): PendingIntent {
        val intent = Intent(context, TimerAlarmReceiver::class.java)
        return PendingIntent.getBroadcast(
            context,
            4012,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    companion object {
        const val FOCUS_WORK_MS = 25 * 60_000L
        const val FOCUS_BREAK_MS = 5 * 60_000L
        /** Unified live-alert auto-dismiss dwell matching VaultManager snap/expiry alerts (2 s rule). */
        const val LIVE_ALERT_DWELL_MS = 2_000L

        fun formatDuration(ms: Long): String {
            val totalSec = ((ms + 500L) / 1000L).coerceAtLeast(0L)
            val h = totalSec / 3600
            val m = (totalSec % 3600) / 60
            val s = totalSec % 60
            return if (h > 0) String.format("%d:%02d:%02d", h, m, s)
            else String.format("%02d:%02d", m, s)
        }

        fun formatStopwatch(ms: Long): String {
            val centis = (ms / 10L) % 100L
            val totalSec = ms / 1000L
            val m = totalSec / 60L
            val s = totalSec % 60L
            return String.format("%02d:%02d.%02d", m, s, centis)
        }
    }
}

class TimerAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val app = context.applicationContext as? DynamicIslandApp ?: return
        app.timerEngine.onTimerCompletedFromAlarm()
    }
}
