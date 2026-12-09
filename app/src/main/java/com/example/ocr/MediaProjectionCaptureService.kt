package com.example.ocr

import android.app.Activity
import android.app.Notification
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import android.view.Display
import android.view.WindowManager
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.DynamicIslandApp
import com.example.R
import com.example.island.AlertKind
import com.example.island.IslandActivity
import com.example.island.IslandMode
import com.example.island.IslandState
import com.example.system.IslandSettings
import com.example.system.PillStyle
import com.example.ui.theme.LiveBackdropManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.roundToLong

/**
 * Handles both:
 * 1. Single-frame MediaProjection capture (Shelf screenshot / <API 30 Tier B OCR fallback)
 * 2. Interactive Screen Recording initiated from Dynamic Island Tools with 3-2-1 countdown & Movies/DynamicIsland MP4 output.
 */
class MediaProjectionCaptureService : Service() {

    companion object {
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val ACTION_STOP_RECORDING = "com.example.action.STOP_SCREEN_RECORDING"
        const val ACTION_STOP_LIVE_BACKDROP = "com.example.action.STOP_LIVE_BACKDROP"
        /** Follow-up #18.6 §1b: Serves a Shelf screenshot directly from the active live session. */
        const val ACTION_SNAP_FROM_LIVE = "com.example.action.SNAP_FROM_LIVE"
        private const val NOTIF_ID = 3042
        const val LIVE_BACKDROP_LOOP_TAG = "LiveBackdropLoop"
        const val IDLE_WAIT_TIMEOUT_MS = 8_000L
        const val SINGLE_FRAME_TIMEOUT_MS = 3_000L
        const val BACKDROP_TEARDOWN_TIMEOUT_MS = 1_000L
        /** Bounded event-driven wait for a post-hide live frame (>= 1000 ms, replaces 83 ms polling window). */
        const val LIVE_FRAME_WAIT_TIMEOUT_MS = 1_000L
        /** Consecutive no-frame-timeout passes before declaring the live VD terminally stalled (#18.5 §1b). */
        const val VD_STARVATION_FALLBACK_THRESHOLD = 3
        /** Follow-up #18.6 §1a: Live-loop liveness watchdog polling interval, stall threshold, and max in-process recoveries. */
        const val LIVE_LOOP_WATCHDOG_POLL_MS = 2_000L
        const val LIVE_LOOP_WATCHDOG_THRESHOLD_MS = 15_000L
        const val LIVE_LOOP_WATCHDOG_MAX_RECOVERIES = 3
        /** Follow-up #18.6 §1c-3: Independent 1 s staleness evaluation ticker while live session is active. */
        const val STALENESS_TICKER_INTERVAL_MS = 1_000L
        /** Follow-up #18.7 §1c: Maximum allowed frame age for snap-from-live (frozen frames do NOT bypass). */
        const val SNAP_MAX_FRAME_AGE_MS = LiveBackdropManager.STALE_THRESHOLD_MS
        /** Follow-up #18.7 §1b: Max wait for an in-process loop pass before tearing down and re-granting. */
        const val STALLED_GRANT_RESTART_WAIT_MS = 5_000L
        const val LIVE_CAPTURE_STALLED_STATUS = "Live capture stalled — tap Grant to restart"

        internal data class SnapLivePassResult(
            val bitmap: Bitmap,
            val frameTimestampMs: Long
        )

        @Volatile
        private var activeInstance: MediaProjectionCaptureService? = null

        fun isLiveLoopAliveNow(): Boolean = activeInstance?.liveBackdropJob?.isActive == true

        fun isLiveProjectionAliveNow(): Boolean = activeInstance?.hasLiveProjectionObjects() == true

        /**
         * Follow-up #18.7 §1b (SUPERSEDES #18.6 stalled-Grant safe-idle gate):
         * Attempts in-process loop restart first when the projection is alive; if no pass arrives
         * within [waitMs] (5 s) or the projection is dead, tears down and launches fresh consent.
         * Never silently no-ops.
         */
        suspend fun requestStalledGrantRecovery(
            context: Context,
            app: DynamicIslandApp,
            modeName: String,
            waitMs: Long = STALLED_GRANT_RESTART_WAIT_MS,
            launchConsent: () -> Unit = { MediaProjectionPromptActivity.launchForLiveBackdrop(context) }
        ): String {
            val instance = activeInstance
            val sessionActive = app.liveBackdropManager.snapshot.value.isProjectionSessionActive ||
                instance?.activeMode == MediaProjectionPromptActivity.MODE_LIVE_BACKDROP
            val loopAlive = instance?.liveBackdropJob?.isActive == true
            val tapLine = "live-grant-tap sessionActive=$sessionActive loopAlive=$loopAlive mode=$modeName"
            Log.i(LIVE_BACKDROP_LOOP_TAG, tapLine)
            instance?.liveLoopLogSinkForTest?.add(tapLine)

            if (instance != null && instance.hasLiveProjectionObjects()) {
                val baselinePasses = instance.liveLoopPassCount.get()
                app.liveBackdropManager.updateWatchdogDiagnostics(
                    restarting = true,
                    regranting = false,
                    bumpTickSeq = true
                )
                val relaunched = instance.tryRestartLiveLoopInProcessForGrant(app)
                if (relaunched) {
                    val passArrived = withTimeoutOrNull(waitMs.coerceAtLeast(1L)) {
                        while (instance.liveLoopPassCount.get() <= baselinePasses) {
                            delay(100L)
                        }
                        true
                    } == true
                    if (passArrived) {
                        app.liveBackdropManager.updateWatchdogDiagnostics(
                            armed = true,
                            restarting = false,
                            regranting = false,
                            exhausted = false,
                            lastLoopPassMs = instance.lastLoopPassAtMs.get(),
                            bumpTickSeq = true
                        )
                        instance.logLiveLoop("live-grant-recovery result=in-process-ok mode=$modeName")
                        return "restarted"
                    }
                }
                instance.logLiveLoop("live-grant-recovery result=in-process-timeout-regrant mode=$modeName")
            }

            app.liveBackdropManager.updateWatchdogDiagnostics(
                armed = false,
                restarting = false,
                regranting = true,
                bumpTickSeq = true
            )
            instance?.tearDownForRegrant("Re-granting screen capture…")
            val launched = runCatching {
                launchConsent()
                true
            }.onFailure { err ->
                val failLine = "live-grant-recovery result=regrant-failed error=${err.javaClass.simpleName}"
                Log.w(LIVE_BACKDROP_LOOP_TAG, failLine)
                instance?.liveLoopLogSinkForTest?.add(failLine)
                app.liveBackdropManager.updateWatchdogDiagnostics(
                    restarting = false,
                    regranting = false,
                    bumpTickSeq = true
                )
            }.getOrDefault(false)

            if (launched) {
                val okLine = "live-grant-recovery result=regrant-launched mode=$modeName"
                Log.i(LIVE_BACKDROP_LOOP_TAG, okLine)
                instance?.liveLoopLogSinkForTest?.add(okLine)
                return "regrant-launched"
            }
            return "failed"
        }

        /**
         * Follow-up #18.8 §1b.1: Hidden, debug-only runtime seam that cancels the live backdrop
         * loop job without relaunching it so the watchdog's own firing + recovery path can be
         * proven on-device. Compiled to a no-op in release builds; no-ops with a log line if the
         * watchdog is disarmed/exhausted or no live loop job is running.
         */
        fun triggerDebugWatchdogLoopKill(source: String = "diagnostics-row"): Boolean {
            if (!com.example.BuildConfig.DEBUG) return false
            val instance = activeInstance
            if (instance == null) {
                android.util.Log.i(
                    LIVE_BACKDROP_LOOP_TAG,
                    "live-loop-watchdog-test-kill-noop source=$source reason=no-service"
                )
                return false
            }
            return instance.triggerDebugWatchdogLoopKillInternal(source)
        }

        /**
         * Follow-up #18.6 §1b: If a healthy live backdrop session is active, routes the Shelf snap
         * straight to this service with [ACTION_SNAP_FROM_LIVE] (no consent prompt, zero new
         * `getMediaProjection()` calls) and returns true.
         */
        fun tryRequestSnapFromLiveSession(context: Context): Boolean {
            val instance = activeInstance ?: return false
            if (!instance.canServeSnapFromLive()) return false
            val intent = Intent(context, MediaProjectionCaptureService::class.java).apply {
                action = ACTION_SNAP_FROM_LIVE
            }
            return runCatching {
                context.startService(intent)
                true
            }.getOrDefault(false)
        }

        /**
         * Follow-up #18.6 §1b.4: Reconciles the live VD bitmap (`maximumWindowMetrics`, e.g. 1080x2400)
         * against the snap VD's `displayMetrics` bounds (e.g. 1080x2201). Full-resolution live frames
         * taller/wider than `displayMetrics` are cropped from (0, 0) to match snap bounds; downscaled
         * live frames (or frames already within bounds) are copied as-is.
         */
        fun reconcileLiveSnapBitmap(
            source: Bitmap,
            targetWidthPx: Int,
            targetHeightPx: Int
        ): Bitmap? {
            if (source.isRecycled || source.width <= 0 || source.height <= 0) return null
            val shouldCrop = targetWidthPx > 0 && targetHeightPx > 0 &&
                source.width >= targetWidthPx &&
                (source.width > targetWidthPx || source.height > targetHeightPx)
            return runCatching {
                if (shouldCrop) {
                    val cropW = minOf(source.width, targetWidthPx)
                    val cropH = minOf(source.height, targetHeightPx)
                    Bitmap.createBitmap(source, 0, 0, cropW, cropH)
                } else {
                    source.copy(Bitmap.Config.ARGB_8888, false)
                }
            }.getOrNull()
        }
        private const val DEFAULT_REFRESH_RATE_HZ = 60f
        private const val MIN_REFRESH_RATE_HZ = 30f
        private const val MAX_REFRESH_RATE_HZ = 240f
        const val SCREENSHOT_FAILED_BANNER = "Screenshot failed, try again"

        /**
         * Follow-up #18.3 §1a: Vsync-aware post-hide settle floor (3 vsyncs at actual display Hz).
         * Invalid rates (<= 0, NaN, infinite) fall back to 60 Hz; clamped to 30–240 Hz.
         * Values: 60 Hz -> 50 ms, 90 Hz -> 33 ms, 120 Hz -> 25 ms, 144 Hz -> 21 ms.
         */
        fun postHideSettleFloorMs(refreshRateHz: Float): Long {
            val validHz = refreshRateHz.takeIf { it.isFinite() && it > 0f } ?: DEFAULT_REFRESH_RATE_HZ
            return (3000f / validHz.coerceIn(MIN_REFRESH_RATE_HZ, MAX_REFRESH_RATE_HZ))
                .roundToLong()
                .coerceAtLeast(1L)
        }

        /**
         * Follow-up #18.3 §1a: Vsync-aware hold-and-decide grace window (2 extra vsyncs after floor).
         * Values: 60 Hz -> 33 ms, 90 Hz -> 22 ms, 120 Hz -> 17 ms, 144 Hz -> 14 ms.
         */
        fun postHideSettleGraceMs(refreshRateHz: Float): Long {
            val validHz = refreshRateHz.takeIf { it.isFinite() && it > 0f } ?: DEFAULT_REFRESH_RATE_HZ
            return (2000f / validHz.coerceIn(MIN_REFRESH_RATE_HZ, MAX_REFRESH_RATE_HZ))
                .roundToLong()
                .coerceAtLeast(1L)
        }

        /** Reads the default display's active refresh rate in Hz (fallback 60 Hz). */
        fun displayRefreshRateHz(context: Context): Float = runCatching {
            (context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager)
                ?.getDisplay(Display.DEFAULT_DISPLAY)
                ?.refreshRate
        }.getOrNull()?.takeIf { it.isFinite() && it > 0f } ?: DEFAULT_REFRESH_RATE_HZ

        private val _isActivelyCapturingBackdrop = MutableStateFlow(false)
        val isActivelyCapturingBackdrop: StateFlow<Boolean> = _isActivelyCapturingBackdrop.asStateFlow()

        /**
         * Returns the FIRST failed [isSafeIdleCaptureState] condition name for diagnostics, or
         * null when pure-IDLE capture is safe.
         */
        fun firstUnsafeIdleCaptureReason(state: IslandState, settings: IslandSettings): String? = when {
            state.mode != IslandMode.IDLE -> "mode=${state.mode}"
            state.isDeviceLocked -> "deviceLocked"
            state.isLandscapeHidden -> "landscapeHidden"
            state.isFlashlightCardOpen -> "flashlightCardOpen"
            state.approvalPrompt != null -> "approvalPrompt"
            state.ocrSelection != null -> "ocrSelection"
            state.isCalibrationPreview -> "calibrationPreview"
            !settings.islandEnabled -> "islandDisabled"
            settings.solidFallback -> "solidFallback"
            settings.reduceGlass -> "reduceGlass"
            settings.pillStyle != PillStyle.LIQUID_GLASS && settings.pillStyle != PillStyle.BLACK ->
                "pillStyle=${settings.pillStyle}"
            else -> null
        }

        /**
         * Live MediaProjection backdrop capture may run ONLY when the island is purely IDLE
         * (small pill only, no expanded/medium/line/compact panel, card, or prompt open).
         * When any panel opens, capture must stop immediately so the panel never self-captures.
         */
        fun isSafeIdleCaptureState(state: IslandState, settings: IslandSettings): Boolean =
            firstUnsafeIdleCaptureReason(state, settings) == null

        /** Continuous pure-IDLE debounce before auto-prompting for live-backdrop consent once. */
        const val LIVE_BACKDROP_CONSENT_IDLE_DEBOUNCE_MS = 3_000L

        /**
         * Follow-up #18.1 §1a + #18.8 §1g (SUPERSEDES #18.1 ONLY for the process-death case):
         * Pure auto-trigger gate for requesting live-backdrop MediaProjection consent. Reuses
         * [isSafeIdleCaptureState] so the #9 self-capture rule is preserved by construction, never
         * fires off-idle, never fires when already live, NEVER re-prompts after a user decline,
         * and re-prompts once after process death when [IslandSettings.liveBackdropSessionWasActive]
         * was still true when the process died.
         */
        fun shouldRequestLiveBackdropConsent(
            state: IslandState,
            settings: IslandSettings,
            isSessionActive: Boolean
        ): Boolean = isSafeIdleCaptureState(state, settings) &&
            !isSessionActive &&
            !settings.liveBackdropDeclined &&
            (!settings.liveBackdropConsentAsked || settings.liveBackdropSessionWasActive)

        fun formatScreenRecordingFilename(
            date: java.util.Date = java.util.Date(),
            existingNames: Set<String> = emptySet()
        ): String {
            val base = "Screen_" + java.text.SimpleDateFormat("yyyy-MM-dd_HHmm", java.util.Locale.US)
                .format(date)
            val firstCandidate = "$base.mp4"
            if (firstCandidate !in existingNames) return firstCandidate
            var suffix = 2
            while (true) {
                val candidate = "${base}_${suffix}.mp4"
                if (candidate !in existingNames) return candidate
                suffix++
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    // Live backdrop (and screen recording when live is not active) projection + live-only VD/reader (#18.5 §1c)
    private var projection: MediaProjection? = null
    private var projectionCallback: MediaProjection.Callback? = null
    private var liveVirtualDisplay: VirtualDisplay? = null
    private var liveImageReader: ImageReader? = null

    // Single-frame snap fields — completely separate from live fields so snaps never touch live (#18.5 §1c)
    private var snapProjection: MediaProjection? = null
    private var snapProjectionCallback: MediaProjection.Callback? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private var mediaRecorder: MediaRecorder? = null
    private var recordingJob: Job? = null
    private var liveBackdropJob: Job? = null
    private var liveLoopWatchdogJob: Job? = null
    private var stalenessTickerJob: Job? = null
    private var singleFrameTimeoutJob: Job? = null
    private var pendingSingleFrameRunnable: Runnable? = null
    private var pendingStartJob: Job? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private var backdropInterruptedBySingleFrame: Boolean = false
    private var activeMode: String = ""
    private var outputUri: Uri? = null
    private var outputPfd: ParcelFileDescriptor? = null
    private var liveDownW: Int = 0
    private var liveDownH: Int = 0
    private var liveScreenW: Int = 0
    private var liveScreenH: Int = 0

    // Follow-up #18.2 §1b / #18.4 §1a-3: Event-driven listener generation & invocation tracking.
    private val liveFrameGeneration = AtomicLong(0L)
    private val liveFrameListenerInvocations = AtomicLong(0L)
    @Volatile
    private var liveFrameAvailableAtMs: Long = 0L
    private val liveFrameSignal = MutableStateFlow(0L)
    private val firstLiveFrameAcquired = AtomicBoolean(false)
    private val liveFramesPublishedCount = AtomicLong(0L)
    private var consecutiveNoFrameTimeouts: Int = 0
    @Volatile
    private var lastPassTimedOut: Boolean = false

    // Follow-up #18.6 §1a / #18.7 §1a: Liveness watchdog heartbeat, pass counter, recovery counter & disarm/exhaustion flags.
    private val lastLoopPassAtMs = AtomicLong(0L)
    private val liveLoopPassCount = AtomicLong(0L)
    private val watchdogRecoveryCount = AtomicInteger(0)
    private val liveVdDead = AtomicBoolean(false)
    private val watchdogDisarmed = AtomicBoolean(false)
    private val watchdogExhausted = AtomicBoolean(false)
    private val liveVdWasAttached = AtomicBoolean(false)
    // Follow-up #18.7 §1c.3: One-shot gate override for a single forced pill-free snap pass while gated.
    private val snapCaptureOverride = AtomicBoolean(false)

    @VisibleForTesting
    internal var singleFrameTimeoutMsForTest: Long = SINGLE_FRAME_TIMEOUT_MS

    @VisibleForTesting
    internal var singleFrameStartDelayMsForTest: Long = 180L

    @VisibleForTesting
    internal var liveFrameWaitTimeoutMsForTest: Long = LIVE_FRAME_WAIT_TIMEOUT_MS

    @VisibleForTesting
    internal var displayRefreshRateHzForTest: Float? = null

    @VisibleForTesting
    internal var allowNullVirtualDisplayForTimeoutTest: Boolean = false

    @VisibleForTesting
    internal var virtualDisplayReleaseCountForTest: Int = 0

    @VisibleForTesting
    internal var imageReaderCloseCountForTest: Int = 0

    @VisibleForTesting
    internal var vdRecreationCountForTest: Int = 0

    @VisibleForTesting
    internal var getMediaProjectionCallCountForTest: Int = 0

    @VisibleForTesting
    internal var backdropResumeCallbackForTest: (() -> Unit)? = null

    @VisibleForTesting
    internal var liveLoopLogSinkForTest: MutableList<String>? = null

    private fun logLiveLoop(message: String) {
        Log.d(LIVE_BACKDROP_LOOP_TAG, message)
        liveLoopLogSinkForTest?.add(message)
    }

    @VisibleForTesting
    internal fun liveFrameListenerInvocationsForTest(): Long = liveFrameListenerInvocations.get()

    @VisibleForTesting
    internal fun attachLiveSessionForTest(
        mp: MediaProjection,
        vd: VirtualDisplay?,
        reader: ImageReader
    ) {
        projection = mp
        liveVirtualDisplay = vd
        liveVdWasAttached.set(vd != null)
        liveImageReader = reader
        liveVdDead.set(false)
        watchdogDisarmed.set(false)
        watchdogExhausted.set(false)
        watchdogRecoveryCount.set(0)
        activeMode = MediaProjectionPromptActivity.MODE_LIVE_BACKDROP
    }

    @VisibleForTesting
    internal fun clearLiveObjectsForTest(
        clearProjection: Boolean = false,
        clearVd: Boolean = false,
        clearReader: Boolean = false
    ) {
        if (clearProjection) projection = null
        if (clearVd) liveVirtualDisplay = null
        if (clearReader) liveImageReader = null
    }

    @VisibleForTesting
    internal fun liveProjectionForTest(): MediaProjection? = projection

    @VisibleForTesting
    internal fun liveVirtualDisplayForTest(): VirtualDisplay? = liveVirtualDisplay

    @VisibleForTesting
    internal fun liveImageReaderForTest(): ImageReader? = liveImageReader

    @VisibleForTesting
    internal fun snapProjectionForTest(): MediaProjection? = snapProjection

    @VisibleForTesting
    internal fun snapVirtualDisplayForTest(): VirtualDisplay? = virtualDisplay

    @VisibleForTesting
    internal fun snapImageReaderForTest(): ImageReader? = imageReader

    /**
     * Follow-up #18.5 §1b: On Android 14+, each MediaProjection allows exactly one
     * `createVirtualDisplay()` call. After [VD_STARVATION_FALLBACK_THRESHOLD] consecutive
     * timeouts, never invoke [createNew] — release resources and log terminal `live-vd-dead`.
     */
    @VisibleForTesting
    internal fun recordLiveTimeoutAndMaybeRecreateForTest(
        timedOut: Boolean,
        releaseOld: () -> Unit,
        @Suppress("UNUSED_PARAMETER") createNew: () -> Boolean
    ): Boolean {
        if (!timedOut) {
            consecutiveNoFrameTimeouts = 0
            return false
        }
        consecutiveNoFrameTimeouts++
        if (consecutiveNoFrameTimeouts >= VD_STARVATION_FALLBACK_THRESHOLD) {
            val count = consecutiveNoFrameTimeouts
            consecutiveNoFrameTimeouts = 0
            liveVdDead.set(true)
            watchdogDisarmed.set(true)
            liveLoopWatchdogJob?.cancel()
            liveLoopWatchdogJob = null
            stalenessTickerJob?.cancel()
            stalenessTickerJob = null
            releaseOld()
            logLiveLoop(
                "live-vd-dead consecutiveTimeouts=$count " +
                    "listenerInvocations=${liveFrameListenerInvocations.get()}"
            )
            return false
        }
        return false
    }

    @VisibleForTesting
    internal fun recordLoopPassHeartbeatForTest(atMs: Long) {
        lastLoopPassAtMs.set(atMs)
        liveLoopPassCount.incrementAndGet()
    }

    @VisibleForTesting
    internal fun lastLoopPassAtMsForTest(): Long = lastLoopPassAtMs.get()

    @VisibleForTesting
    internal fun liveLoopPassCountForTest(): Long = liveLoopPassCount.get()

    @VisibleForTesting
    internal fun isWatchdogDisarmedForTest(): Boolean = watchdogDisarmed.get()

    @VisibleForTesting
    internal fun watchdogRecoveryCountForTest(): Int = watchdogRecoveryCount.get()

    @VisibleForTesting
    internal fun disarmWatchdogForTest(disarmed: Boolean) {
        watchdogDisarmed.set(disarmed)
        liveVdDead.set(disarmed)
    }

    @VisibleForTesting
    internal fun evaluateWatchdogTickForTest(
        nowMs: Long,
        @Suppress("UNUSED_PARAMETER") isSafeIdle: Boolean = true,
        onRestartLoop: () -> Unit,
        onExhausted: (String) -> Unit = {},
        onProjectionDead: (String) -> Unit = {},
        diagnosticsManager: LiveBackdropManager? = null,
        wallClockMs: Long = System.currentTimeMillis()
    ): Boolean = evaluateWatchdogTick(
        nowMs = nowMs,
        wallClockMs = wallClockMs,
        diagnosticsManager = diagnosticsManager,
        onRestartLoop = onRestartLoop,
        onExhausted = onExhausted,
        onProjectionDead = onProjectionDead
    )

    @VisibleForTesting
    internal fun watchdogExhaustedForTest(): Boolean = watchdogExhausted.get()

    @VisibleForTesting
    internal fun startWatchdogJobForTest(
        pollMs: Long = 20L,
        clockMs: () -> Long,
        onRestartLoop: () -> Unit,
        onExhausted: (String) -> Unit = {},
        onProjectionDead: (String) -> Unit = {}
    ): Job {
        liveLoopWatchdogJob?.cancel()
        val job = scope.launch {
            while (isActive && !watchdogDisarmed.get() && !liveVdDead.get()) {
                delay(pollMs)
                evaluateWatchdogTick(
                    nowMs = clockMs(),
                    wallClockMs = System.currentTimeMillis(),
                    diagnosticsManager = null,
                    onRestartLoop = onRestartLoop,
                    onExhausted = onExhausted,
                    onProjectionDead = onProjectionDead
                )
            }
        }
        liveLoopWatchdogJob = job
        return job
    }

    @VisibleForTesting
    internal fun isWatchdogJobActiveForTest(): Boolean = liveLoopWatchdogJob?.isActive == true

    @VisibleForTesting
    internal suspend fun runGatedSkipPassForTest(
        unsafeReason: String,
        onSkipAction: suspend () -> Unit,
        retryDelayMs: Long = 1L
    ): Boolean = executeGatedSkipPass(
        unsafeReason = unsafeReason,
        retryDelayMs = retryDelayMs,
        skipBody = onSkipAction
    )

    @VisibleForTesting
    internal fun attachLiveLoopJobForTest(job: Job, lastPassAtMs: Long, passes: Long = 1L) {
        liveBackdropJob = job
        this.lastLoopPassAtMs.set(lastPassAtMs)
        liveLoopPassCount.set(passes)
    }

    @VisibleForTesting
    internal fun cancelLiveLoopForTest(source: String) {
        cancelLiveBackdropJobWithLog(source)
    }

    internal fun triggerDebugWatchdogLoopKillInternal(source: String = "diagnostics-row"): Boolean {
        if (!com.example.BuildConfig.DEBUG) return false
        if (watchdogDisarmed.get() || watchdogExhausted.get() || liveVdDead.get()) {
            logLiveLoop(
                "live-loop-watchdog-test-kill-noop source=$source " +
                    "disarmed=${watchdogDisarmed.get()} exhausted=${watchdogExhausted.get()} vdDead=${liveVdDead.get()}"
            )
            return false
        }
        if (activeMode != MediaProjectionPromptActivity.MODE_LIVE_BACKDROP || liveBackdropJob == null) {
            logLiveLoop("live-loop-watchdog-test-kill-noop source=$source reason=no-active-loop")
            return false
        }
        logLiveLoop("live-loop-watchdog-test-kill source=$source")
        cancelLiveBackdropJobWithLog("debug-kill")
        return true
    }

    @VisibleForTesting
    internal suspend fun runLiveLoopFinallyForTest(
        reason: String,
        lastPassAtMs: Long,
        passes: Long
    ) {
        this.lastLoopPassAtMs.set(lastPassAtMs)
        liveLoopPassCount.set(passes)
        logLiveLoop(
            "live-loop-exited reason=$reason lastPassAtMs=${this.lastLoopPassAtMs.get()} " +
                "passes=${liveLoopPassCount.get()}"
        )
    }

    @VisibleForTesting
    internal suspend fun requestSnapFromLiveForTest(
        manager: LiveBackdropManager,
        targetWidthPx: Int = resources.displayMetrics.widthPixels,
        targetHeightPx: Int = resources.displayMetrics.heightPixels,
        onRunLivePass: (suspend () -> Bitmap?)? = null,
        onRunLivePassWithTimestamp: (suspend () -> SnapLivePassResult?)? = null,
        onSaveBitmap: (Bitmap) -> Unit,
        onSnapRefused: (Long, String) -> Unit = { _, _ -> },
        onConsentFallback: () -> Unit = {}
    ): Boolean = executeSnapFromLive(
        manager = manager,
        targetWidthPx = targetWidthPx,
        targetHeightPx = targetHeightPx,
        onRunLivePass = onRunLivePassWithTimestamp ?: onRunLivePass?.let { legacy ->
            {
                legacy()?.let { bmp ->
                    SnapLivePassResult(bmp, manager.snapshot.value.frameTimestampMs)
                }
            }
        },
        onSaveBitmap = onSaveBitmap,
        onSnapRefused = onSnapRefused,
        onConsentFallback = onConsentFallback
    )

    @VisibleForTesting
    internal fun invokeStartProjectionForModeForTest(
        resultCode: Int,
        data: Intent,
        mode: String,
        stopOnNullProjection: Boolean = false
    ): Boolean = startProjectionForMode(
        resultCode = resultCode,
        data = data,
        mode = mode,
        bounds = null,
        tapX = -1,
        tapY = -1,
        stopOnNullProjection = stopOnNullProjection
    )

    @VisibleForTesting
    internal fun notifyLiveFrameAvailableForTest(atMs: Long = SystemClock.elapsedRealtime()) {
        liveFrameListenerInvocations.incrementAndGet()
        liveFrameAvailableAtMs = atMs
        val gen = liveFrameGeneration.incrementAndGet()
        liveFrameSignal.value = gen
    }

    @VisibleForTesting
    internal suspend fun awaitAndCopyPostHideFrameForTest(
        manager: LiveBackdropManager,
        timeoutMs: Long = liveFrameWaitTimeoutMsForTest,
        settleFloorMs: Long = postHideSettleFloorMs(displayRefreshRateHzForTest ?: displayRefreshRateHz(this)),
        settleGraceMs: Long = postHideSettleGraceMs(displayRefreshRateHzForTest ?: displayRefreshRateHz(this)),
        drawTimeoutMs: Long = LiveBackdropManager.HIDE_DRAW_TIMEOUT_MS,
        baselineGenOverride: Long? = null,
        clockMs: () -> Long = { SystemClock.elapsedRealtime() },
        isStillSafeIdle: () -> Boolean = { true },
        onBeforeAcquireAfterDraw: (() -> Unit)? = null,
        tryAcquireQueued: suspend () -> Bitmap? = { null },
        drainOnTimeout: () -> Unit = {},
        onAcquireFrame: suspend () -> Bitmap?
    ): Bitmap? {
        // Follow-up #18.5 §1a-1: Sample baseline generation and hide timestamp BEFORE hiding overlay.
        val baselineGen = baselineGenOverride ?: liveFrameGeneration.get()
        val hideStartedAtMs = clockMs()
        return manager.runGuardedCapturePassOrNull {
            val drawStartMs = clockMs()
            val drawn = manager.awaitOverlayDrawnAfterHide(drawTimeoutMs)
            val drawWaitMs = (clockMs() - drawStartMs).coerceAtLeast(0L)
            if (!drawn) {
                logLiveLoop("hide-draw-timeout waitMs=$drawWaitMs source=test")
                return@runGuardedCapturePassOrNull null
            }
            logLiveLoop("hide-drawn waitMs=$drawWaitMs source=test")
            onBeforeAcquireAfterDraw?.invoke()
            awaitGenerationAndAcquire(
                baselineGen = baselineGen,
                hideStartedAtMs = hideStartedAtMs,
                timeoutMs = timeoutMs,
                settleFloorMs = settleFloorMs,
                settleGraceMs = settleGraceMs,
                source = "test",
                clockMs = clockMs,
                isStillSafeIdle = isStillSafeIdle,
                unsafeReason = { "test-unsafe" },
                tryAcquireQueued = tryAcquireQueued,
                drainOnTimeout = drainOnTimeout,
                acquireAndCopy = onAcquireFrame
            )
        }
    }

    @VisibleForTesting
    internal fun activeModeForTest(): String = activeMode

    @VisibleForTesting
    internal fun hasActiveSingleFrameResourcesForTest(): Boolean =
        virtualDisplay != null || imageReader != null || singleFrameTimeoutJob?.isActive == true

    @VisibleForTesting
    internal fun beginSingleFrameCaptureForTest(
        mp: MediaProjection? = null,
        mode: String = MediaProjectionPromptActivity.MODE_VAULT_SCREENSHOT,
        wasLiveBackdropActive: Boolean = false,
        bounds: Rect? = null,
        tapX: Int = -1,
        tapY: Int = -1,
        onVirtualDisplayCreated: ((VirtualDisplay?) -> Unit)? = null
    ) {
        if (wasLiveBackdropActive) {
            backdropInterruptedBySingleFrame = true
        }
        // #18.5 §1c: Single-frame snap uses snapProjection and never overwrites live projection/mode.
        if (projection == null) {
            activeMode = mode
        }
        snapProjection = mp
        captureSingleFrame(mp, mode, bounds, tapX, tapY, onVirtualDisplayCreated)
    }

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_RECORDING) {
            finalizeAndStopRecording(notifySaved = true)
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_STOP_LIVE_BACKDROP) {
            stopLiveBackdropCapture("Blur-only fallback active (stopped)")
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_SNAP_FROM_LIVE) {
            handleSnapFromLiveAction()
            return START_NOT_STICKY
        }

        val mode = intent?.getStringExtra(MediaProjectionPromptActivity.EXTRA_MODE)
            ?: MediaProjectionPromptActivity.MODE_VAULT_SCREENSHOT

        val notif = buildNotification(
            isRecording = mode == MediaProjectionPromptActivity.MODE_SCREEN_RECORD,
            isLiveBackdrop = mode == MediaProjectionPromptActivity.MODE_LIVE_BACKDROP
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIF_ID,
                notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIF_ID, notif)
        }

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        @Suppress("DEPRECATION")
        val data = intent?.getParcelableExtra<Intent>(EXTRA_RESULT_DATA)
        @Suppress("DEPRECATION")
        val bounds = intent?.getParcelableExtra<Rect>(MediaProjectionPromptActivity.EXTRA_BOUNDS)
        val tapX = intent?.getIntExtra(MediaProjectionPromptActivity.EXTRA_TAP_X, -1) ?: -1
        val tapY = intent?.getIntExtra(MediaProjectionPromptActivity.EXTRA_TAP_Y, -1) ?: -1

        if (resultCode != Activity.RESULT_OK || data == null) {
            logLiveLoop(
                "session-start-aborted reason=invalid-result resultCode=$resultCode " +
                    "hasData=${data != null} mode=$mode"
            )
            cleanupAndStop()
            return START_NOT_STICKY
        }

        val isLiveActive = activeMode == MediaProjectionPromptActivity.MODE_LIVE_BACKDROP &&
            projection != null
        val isSingleFrameSnap = mode != MediaProjectionPromptActivity.MODE_LIVE_BACKDROP &&
            mode != MediaProjectionPromptActivity.MODE_SCREEN_RECORD

        pendingStartJob?.cancel()
        when {
            isSingleFrameSnap && mode == MediaProjectionPromptActivity.MODE_VAULT_SCREENSHOT && canServeSnapFromLive() -> {
                // Follow-up #18.6 §1b (SUPERSEDES #18.5 §1c): Obtaining a second MediaProjection while
                // live is active causes Android to stop the live projection at grant time. Serve
                // Shelf snaps from the existing live session without calling getMediaProjection().
                handleSnapFromLiveAction()
            }
            isSingleFrameSnap -> {
                // Consent-backed single-frame snap (used when live backdrop is inactive, dead/stalled,
                // or for Tier B OCR). Field separation keeps snap fields distinct from live fields,
                // though Android allows only one active MediaProjection per app at a time (#18.6 §1b).
                backdropInterruptedBySingleFrame = isLiveActive
                releaseSingleFrameResources()
                releaseSnapProjectionOnly()
                if (!isLiveActive) {
                    activeMode = mode
                }
                startProjectionForMode(
                    resultCode = resultCode,
                    data = data,
                    mode = mode,
                    bounds = bounds,
                    tapX = tapX,
                    tapY = tapY,
                    stopOnNullProjection = !isLiveActive
                )
            }
            mode == MediaProjectionPromptActivity.MODE_SCREEN_RECORD && isLiveActive -> {
                backdropInterruptedBySingleFrame = false
                activeMode = mode
                pendingStartJob = scope.launch {
                    tearDownProjectionAndAwaitBackdrop()
                    (applicationContext as? DynamicIslandApp)?.liveBackdropManager?.onProjectionSessionStopped(
                        "Blur-only fallback active (switched to screen recording)"
                    )
                    startProjectionForMode(resultCode, data, mode, bounds, tapX, tapY)
                }
            }
            mode == MediaProjectionPromptActivity.MODE_LIVE_BACKDROP -> {
                releaseLiveBackdropResources()
                releaseCurrentProjectionOnly()
                activeMode = mode
                startProjectionForMode(resultCode, data, mode, bounds, tapX, tapY)
            }
            else -> {
                releaseSingleFrameResources()
                releaseSnapProjectionOnly()
                releaseCurrentProjectionOnly()
                activeMode = mode
                startProjectionForMode(resultCode, data, mode, bounds, tapX, tapY)
            }
        }
        return START_NOT_STICKY
    }

    private fun startProjectionForMode(
        resultCode: Int,
        data: Intent,
        mode: String,
        bounds: Rect?,
        tapX: Int,
        tapY: Int,
        stopOnNullProjection: Boolean = true
    ): Boolean {
        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        getMediaProjectionCallCountForTest++
        // Follow-up #18.5 §1d-2: Guard getMediaProjection in runCatching so a SecurityException
        // from the platform never crashes the capture service.
        val mp = runCatching { mgr?.getMediaProjection(resultCode, data) }
            .onFailure { err ->
                logLiveLoop("get-media-projection-failed error=${err.javaClass.simpleName} mode=$mode")
            }
            .getOrNull()
        if (mp == null) {
            logLiveLoop("get-media-projection-null mode=$mode stopOnNull=$stopOnNullProjection")
            if (stopOnNullProjection) {
                cleanupAndStop()
            }
            return false
        }

        return when (mode) {
            MediaProjectionPromptActivity.MODE_SCREEN_RECORD -> {
                projection = mp
                startScreenRecording(mp)
                true
            }
            MediaProjectionPromptActivity.MODE_LIVE_BACKDROP -> {
                projection = mp
                startLiveBackdropCapture(mp)
            }
            else -> {
                // Follow-up #18.5 §1c-2: Keep live `projection` untouched during a snap.
                snapProjection = mp
                captureSingleFrame(mp, mode, bounds, tapX, tapY)
                true
            }
        }
    }

    private fun hasMinimumRecordingSpace(): Boolean {
        return runCatching {
            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
                ?.takeIf { it.exists() } ?: filesDir
            val stat = android.os.StatFs(dir.absolutePath)
            stat.availableBytes >= 200L * 1024L * 1024L
        }.getOrDefault(true)
    }

    private fun buildUniqueScreenRecordFilename(): String {
        val date = java.util.Date()
        val base = "Screen_" + java.text.SimpleDateFormat("yyyy-MM-dd_HHmm", java.util.Locale.US)
            .format(date)
        val existingNames = runCatching {
            val cols = arrayOf(MediaStore.Video.Media.DISPLAY_NAME)
            val sel = "${MediaStore.Video.Media.DISPLAY_NAME} LIKE ?"
            val args = arrayOf("${base}%")
            buildSet<String> {
                contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cols, sel, args, null)?.use { c ->
                    val idx = c.getColumnIndex(MediaStore.Video.Media.DISPLAY_NAME)
                    while (idx >= 0 && c.moveToNext()) {
                        c.getString(idx)?.let { add(it) }
                    }
                }
            }
        }.getOrDefault(emptySet())

        return formatScreenRecordingFilename(date = date, existingNames = existingNames)
    }

    private fun startScreenRecording(mp: MediaProjection) {
        val app = applicationContext as? DynamicIslandApp
        if (!hasMinimumRecordingSpace()) {
            app?.soundManager?.playError()
            app?.islandController?.showTransientBanner("Low storage (<200 MB free)")
            cleanupAndStop()
            return
        }
        val mainHandler = Handler(Looper.getMainLooper())
        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                finalizeAndStopRecording(notifySaved = true)
            }
        }
        projectionCallback = callback
        runCatching { mp.registerCallback(callback, mainHandler) }

        recordingJob?.cancel()
        recordingJob = scope.launch {
            app?.islandController?.collapseToIdle()
            for (sec in 3 downTo 1) {
                app?.soundManager?.playTap()
                app?.islandController?.upsertActivity(
                    IslandActivity.ScreenRecording(
                        elapsedMs = 0L,
                        isCountdown = true,
                        countdownSec = sec
                    ),
                    autoShowCompact = true
                )
                delay(850L)
            }

            val started = beginMediaRecorder(mp)
            if (!started) {
                app?.soundManager?.playError()
                app?.islandController?.showTransientBanner("Screen recording failed to start")
                finalizeAndStopRecording(notifySaved = false)
                return@launch
            }

            app?.soundManager?.playSuccess()
            app?.islandController?.setScreenRecording(true)
            val startedAtMs = System.currentTimeMillis()
            while (isActive && projection === mp && mediaRecorder != null) {
                val elapsed = (System.currentTimeMillis() - startedAtMs).coerceAtLeast(0L)
                app?.islandController?.upsertActivity(
                    IslandActivity.ScreenRecording(
                        elapsedMs = elapsed,
                        isCountdown = false,
                        countdownSec = 0
                    ),
                    autoShowCompact = true
                )
                delay(1000L)
            }
        }
    }

    private var savedRecordingFileName: String = ""

    @Suppress("DEPRECATION")
    private fun beginMediaRecorder(mp: MediaProjection): Boolean {
        return runCatching {
            val dm = resources.displayMetrics
            val rawW = (dm.widthPixels.coerceAtLeast(480) / 2) * 2
            val rawH = (dm.heightPixels.coerceAtLeast(640) / 2) * 2
            val density = dm.densityDpi

            val fileName = buildUniqueScreenRecordFilename()
            savedRecordingFileName = fileName
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/DynamicIsland")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }
            val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return false
            val pfd = contentResolver.openFileDescriptor(uri, "rw") ?: return false
            outputUri = uri
            outputPfd = pfd

            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(this)
            } else {
                MediaRecorder()
            }
            recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            recorder.setVideoSize(rawW, rawH)
            recorder.setVideoFrameRate(30)
            recorder.setVideoEncodingBitRate(4_500_000)
            recorder.setOutputFile(pfd.fileDescriptor)
            recorder.prepare()

            virtualDisplay = mp.createVirtualDisplay(
                "DynamicIslandScreenRecord",
                rawW,
                rawH,
                density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                recorder.surface,
                null,
                Handler(Looper.getMainLooper())
            )
            recorder.start()
            mediaRecorder = recorder
            true
        }.getOrDefault(false)
    }

    private fun finalizeAndStopRecording(notifySaved: Boolean) {
        recordingJob?.cancel()
        recordingJob = null
        val hadRecorder = mediaRecorder != null
        // Strict teardown order: MediaRecorder -> VirtualDisplay -> MediaProjection -> PFD
        runCatching { mediaRecorder?.stop() }
        runCatching { mediaRecorder?.reset() }
        runCatching { mediaRecorder?.release() }
        mediaRecorder = null
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null

        val mp = projection
        val cb = projectionCallback
        projection = null
        projectionCallback = null
        if (mp != null && cb != null) {
            runCatching { mp.unregisterCallback(cb) }
        }
        runCatching { mp?.stop() }

        runCatching { outputPfd?.close() }
        outputPfd = null

        val uri = outputUri
        outputUri = null
        var validFile = false
        if (uri != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                runCatching {
                    val values = ContentValues().apply {
                        put(MediaStore.Video.Media.IS_PENDING, 0)
                    }
                    contentResolver.update(uri, values, null, null)
                }
            }
            val sizeBytes = runCatching {
                contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: 0L
            }.getOrDefault(0L)
            if (sizeBytes <= 0L) {
                runCatching { contentResolver.delete(uri, null, null) }
            } else {
                validFile = true
            }
        }

        val app = applicationContext as? DynamicIslandApp
        app?.islandController?.removeActivity("screen_rec")
        app?.islandController?.setScreenRecording(false)
        if (notifySaved && hadRecorder && validFile) {
            app?.soundManager?.playSuccess()
            val label = savedRecordingFileName.ifBlank { "Movies/DynamicIsland" }
            app?.islandController?.upsertActivity(
                IslandActivity.Alert(
                    id = "screen_rec_saved_${System.currentTimeMillis()}",
                    kind = AlertKind.GENERAL,
                    title = "Recording saved",
                    subtitle = label
                ),
                autoShowCompact = true,
                autoDismissMs = 2400L
            )
        }
        cleanupAndStop()
    }

    private fun ensureCaptureHandler(): Handler {
        val existing = captureHandler
        if (existing != null && captureThread?.isAlive == true) return existing
        val thread = HandlerThread("DynamicIslandSingleFrameCapture").apply { start() }
        captureThread = thread
        return Handler(thread.looper).also { captureHandler = it }
    }

    private fun releaseSingleFrameResources() {
        singleFrameTimeoutJob?.cancel()
        singleFrameTimeoutJob = null
        pendingSingleFrameRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingSingleFrameRunnable = null
        virtualDisplay?.let { vd ->
            virtualDisplay = null
            runCatching { vd.release() }
            virtualDisplayReleaseCountForTest++
        }
        imageReader?.let { ir ->
            imageReader = null
            runCatching { ir.setOnImageAvailableListener(null, null) }
            runCatching { ir.close() }
            imageReaderCloseCountForTest++
        }
    }

    private fun releaseSnapProjectionOnly() {
        val mp = snapProjection
        val cb = snapProjectionCallback
        snapProjection = null
        snapProjectionCallback = null
        if (mp != null && cb != null) {
            runCatching { mp.unregisterCallback(cb) }
        }
        runCatching { mp?.stop() }
    }

    private fun releaseLiveBackdropResources() {
        liveVirtualDisplay?.let { vd ->
            liveVirtualDisplay = null
            runCatching { vd.release() }
            virtualDisplayReleaseCountForTest++
        }
        liveImageReader?.let { ir ->
            liveImageReader = null
            runCatching { ir.setOnImageAvailableListener(null, null) }
            runCatching { ir.close() }
            imageReaderCloseCountForTest++
        }
    }

    private fun releaseCurrentProjectionOnly() {
        val mp = projection
        val cb = projectionCallback
        projection = null
        projectionCallback = null
        if (mp != null && cb != null) {
            runCatching { mp.unregisterCallback(cb) }
        }
        runCatching { mp?.stop() }
    }

    private fun promoteForegroundNotificationForLive() {
        runCatching {
            val liveNotif = buildNotification(isRecording = false, isLiveBackdrop = true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this,
                    NOTIF_ID,
                    liveNotif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                )
            } else {
                startForeground(NOTIF_ID, liveNotif)
            }
        }
    }

    /**
     * Follow-up #18.5 §1c: Single-frame snap cleanup only. Because snaps use separate fields
     * (`snapProjection`, `virtualDisplay`, `imageReader`), an active live backdrop session stays
     * alive untouched through the snap — no resume step, no second `createVirtualDisplay`, and
     * no stored-grant `getMediaProjection` reuse.
     */
    private fun finishSingleFrameCleanup() {
        releaseSingleFrameResources()
        releaseSnapProjectionOnly()
        val app = applicationContext as? DynamicIslandApp
        val hadLiveSession = projection != null &&
            activeMode == MediaProjectionPromptActivity.MODE_LIVE_BACKDROP
        if (backdropInterruptedBySingleFrame || hadLiveSession) {
            backdropInterruptedBySingleFrame = false
            app?.liveBackdropManager?.onPanelClosed()
            backdropResumeCallbackForTest?.invoke()
        }
        if (hadLiveSession) {
            promoteForegroundNotificationForLive()
        } else {
            cleanupAndStop()
        }
    }

    private fun captureSingleFrame(
        mp: MediaProjection?,
        mode: String,
        bounds: Rect?,
        tapX: Int,
        tapY: Int,
        onVirtualDisplayCreated: ((VirtualDisplay?) -> Unit)? = null
    ) {
        // Release any prior single-frame VirtualDisplay / ImageReader before creating new ones
        releaseSingleFrameResources()

        val dm = resources.displayMetrics
        val width = dm.widthPixels.coerceAtLeast(1)
        val height = dm.heightPixels.coerceAtLeast(1)
        val density = dm.densityDpi

        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        imageReader = reader
        val completed = AtomicBoolean(false)

        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                if (completed.compareAndSet(false, true)) {
                    finishSingleFrameCleanup()
                }
            }
        }
        snapProjectionCallback = callback
        if (mp != null) {
            runCatching { mp.registerCallback(callback, mainHandler) }
        }

        val timeoutMs = singleFrameTimeoutMsForTest.coerceAtLeast(1L)
        singleFrameTimeoutJob = scope.launch {
            delay(timeoutMs)
            if (completed.compareAndSet(false, true)) {
                val app = applicationContext as? DynamicIslandApp
                app?.soundManager?.playError()
                app?.islandController?.showTransientBanner(SCREENSHOT_FAILED_BANNER)
                finishSingleFrameCleanup()
            }
        }

        val startRunnable = Runnable {
            pendingSingleFrameRunnable = null
            if (completed.get() || snapProjection !== mp || imageReader !== reader) return@Runnable
            val bgHandler = ensureCaptureHandler()
            val vd = runCatching {
                mp?.createVirtualDisplay(
                    "DynamicIslandSingleCapture",
                    width,
                    height,
                    density,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    reader.surface,
                    null,
                    bgHandler
                )
            }.getOrNull()
            virtualDisplay = vd
            onVirtualDisplayCreated?.invoke(vd)
            if (vd == null && !allowNullVirtualDisplayForTimeoutTest) {
                if (completed.compareAndSet(false, true)) {
                    val app = applicationContext as? DynamicIslandApp
                    app?.soundManager?.playError()
                    app?.islandController?.showTransientBanner(SCREENSHOT_FAILED_BANNER)
                    finishSingleFrameCleanup()
                }
                return@Runnable
            }

            reader.setOnImageAvailableListener({ r ->
                if (!completed.compareAndSet(false, true)) {
                    runCatching { r.acquireLatestImage()?.close() }
                    return@setOnImageAvailableListener
                }
                r.setOnImageAvailableListener(null, null)
                // Full-frame bitmap allocation & copy executes off the main thread on captureThread
                val croppedScreen = runCatching {
                    val image = r.acquireLatestImage() ?: return@runCatching null
                    try {
                        copyImageToBitmap(image, width, height)
                    } finally {
                        runCatching { image.close() }
                    }
                }.getOrNull()

                if (croppedScreen != null) {
                    scope.launch {
                        processCapturedBitmap(croppedScreen, mode, bounds, tapX, tapY)
                    }
                } else {
                    scope.launch {
                        val app = applicationContext as? DynamicIslandApp
                        app?.soundManager?.playError()
                        app?.islandController?.showTransientBanner(SCREENSHOT_FAILED_BANNER)
                        finishSingleFrameCleanup()
                    }
                }
            }, bgHandler)
        }
        pendingSingleFrameRunnable = startRunnable
        val startDelay = singleFrameStartDelayMsForTest.coerceAtLeast(0L)
        if (startDelay == 0L) {
            startRunnable.run()
        } else {
            mainHandler.postDelayed(startRunnable, startDelay)
        }
    }

    private fun processCapturedBitmap(frame: Bitmap, mode: String, bounds: Rect?, tapX: Int, tapY: Int) {
        val app = applicationContext as? DynamicIslandApp
        scope.launch {
            try {
                if (app != null) {
                    if (mode == MediaProjectionPromptActivity.MODE_OCR_TIER_B) {
                        val recognized = TierBMlKitOcr.recognizeSelectionAtPoint(
                            fullFrame = frame,
                            elementBounds = bounds,
                            tapX = tapX,
                            tapY = tapY,
                            preserveFrozenFrameForOverlay = true
                        )
                        if (recognized != null) {
                            app.soundManager.playTap()
                            app.islandController.setOcrSelection(recognized.selectionState)
                        } else {
                            OcrBitmapHolder.clear()
                            if (!frame.isRecycled) frame.recycle()
                            app.islandController.showTransientBanner("No text detected at selected point")
                        }
                    } else {
                        saveConsentPromptSnapBitmap(app, frame)
                        if (!frame.isRecycled) frame.recycle()
                    }
                } else {
                    if (!frame.isRecycled) frame.recycle()
                }
            } finally {
                finishSingleFrameCleanup()
            }
        }
    }

    /**
     * Follow-up #18.8 §1d: Saves a consent-prompt (`vault_screenshot`) snap frame and emits the
     * unified `snap-live-frame-saved ... source=consent-prompt` log line. Consent flow unchanged
     * (one grant = one snap; projection released in [finishSingleFrameCleanup]).
     */
    internal suspend fun saveConsentPromptSnapBitmap(app: DynamicIslandApp, frame: Bitmap): Long? {
        val savedW = frame.width
        val savedH = frame.height
        val savedItem = app.vaultManager.saveBitmap(frame, sourceType = "CAPTURED", namePrefix = "island_shot")
        val vaultId = savedItem?.id ?: "none"
        logLiveLoop(
            "snap-live-frame-saved size=${savedW}x${savedH} source=consent-prompt vaultId=$vaultId"
        )
        return savedItem?.id
    }

    /**
     * Follow-up #18.3 §1b: Waits for [liveFrameGeneration] to advance after the overlay is hidden,
     * using vsync-aware hold-and-decide semantics ([settleFloorMs] = 3 vsyncs, [settleGraceMs] = 2
     * extra vsyncs, bounded overall by [timeoutMs] = 1,000 ms).
     *
     * - Fast path: first bump arrives >= [settleFloorMs] after hide -> acquire immediately.
     * - Hold path: first bump arrives < [settleFloorMs] after hide -> hold until
     *   hide + [settleFloorMs] + [settleGraceMs] for a second bump:
     *   - Second bump arrives -> acquire latest (second frame supersedes early in-flight frame).
     *   - No second bump by grace deadline -> acquire first frame (it was the hide's redraw).
     */
    private suspend fun awaitGenerationAndAcquire(
        baselineGen: Long,
        hideStartedAtMs: Long,
        timeoutMs: Long,
        settleFloorMs: Long,
        settleGraceMs: Long,
        source: String,
        clockMs: () -> Long = { SystemClock.elapsedRealtime() },
        isStillSafeIdle: () -> Boolean,
        unsafeReason: () -> String,
        tryAcquireQueued: suspend () -> Bitmap? = { null },
        drainOnTimeout: () -> Unit = {},
        acquireAndCopy: suspend () -> Bitmap?
    ): Bitmap? {
        lastPassTimedOut = false

        // Follow-up #18.5 §1a-2: Acquire-first after draw wait — if a redraw frame is already
        // queued in the ImageReader (e.g. arrived during awaitOverlayDrawnAfterHide), consume
        // and return it immediately without waiting for a new generation bump.
        if (!isStillSafeIdle()) {
            logLiveLoop("skip-reason=gate-closed:${unsafeReason()} source=$source")
            return null
        }
        val queuedBmp = tryAcquireQueued()
        if (queuedBmp != null) {
            val sinceHideMs = (clockMs() - hideStartedAtMs).coerceAtLeast(0L)
            if (firstLiveFrameAcquired.compareAndSet(false, true)) {
                logLiveLoop(
                    "first-frame-acquired waitMs=$sinceHideMs gen=${liveFrameGeneration.get()} source=$source"
                )
            }
            return queuedBmp
        }

        val overallDeadlineMs = hideStartedAtMs + timeoutMs.coerceAtLeast(1L)

        val remainingMs = overallDeadlineMs - clockMs()
        if (remainingMs <= 0L) {
            lastPassTimedOut = true
            drainOnTimeout()
            val waitedMs = (clockMs() - hideStartedAtMs).coerceAtLeast(0L)
            logLiveLoop(
                "no-frame-timeout waitMs=$waitedMs timeoutMs=$timeoutMs source=$source " +
                    "listenerInvocations=${liveFrameListenerInvocations.get()}"
            )
            logLiveLoop("skip-reason=no-frame-in-window source=$source")
            return null
        }

        val arrivedGen = withTimeoutOrNull(remainingMs) {
            liveFrameSignal.first { it > baselineGen }
        }
        if (arrivedGen == null) {
            lastPassTimedOut = true
            // Follow-up #18.5 §1a-3: Bounded timeout drain so no late frame stays stuck unacquired.
            drainOnTimeout()
            val waitedMs = (clockMs() - hideStartedAtMs).coerceAtLeast(0L)
            logLiveLoop(
                "no-frame-timeout waitMs=$waitedMs timeoutMs=$timeoutMs source=$source " +
                    "listenerInvocations=${liveFrameListenerInvocations.get()}"
            )
            logLiveLoop("skip-reason=no-frame-in-window source=$source")
            return null
        }

        if (!isStillSafeIdle()) {
            logLiveLoop("skip-reason=gate-closed:${unsafeReason()} source=$source")
            return null
        }

        val frameAtMs = liveFrameAvailableAtMs.takeIf { it > 0L } ?: clockMs()
        val sinceHideMs = (frameAtMs - hideStartedAtMs).coerceAtLeast(0L)

        if (sinceHideMs >= settleFloorMs) {
            // Fast path: arrived at or after 3-vsync floor -> post-hide frame.
            if (firstLiveFrameAcquired.compareAndSet(false, true)) {
                logLiveLoop("first-frame-acquired waitMs=$sinceHideMs gen=$arrivedGen source=$source")
            }
            return acquireAndCopy()
        }

        // Hold path: arrived under the 3-vsync floor; wait until hide + floor + grace (5 vsyncs) for a second bump.
        logLiveLoop("early-frame-held waitMs=$sinceHideMs floorMs=$settleFloorMs source=$source")
        val graceDeadlineMs = hideStartedAtMs + settleFloorMs.coerceAtLeast(0L) + settleGraceMs.coerceAtLeast(0L)
        val waitUntilMs = minOf(graceDeadlineMs, overallDeadlineMs)
        val graceWaitMs = (waitUntilMs - clockMs()).coerceAtLeast(0L)

        val secondGen = if (graceWaitMs > 0L) {
            withTimeoutOrNull(graceWaitMs) {
                liveFrameSignal.first { it > arrivedGen }
            }
        } else {
            null
        }

        if (secondGen != null) {
            if (!isStillSafeIdle()) {
                logLiveLoop("skip-reason=gate-closed:${unsafeReason()} source=$source")
                return null
            }
            val secondAtMs = liveFrameAvailableAtMs.takeIf { it > 0L } ?: clockMs()
            val secondSinceHideMs = (secondAtMs - hideStartedAtMs).coerceAtLeast(0L)
            logLiveLoop("early-frame-superseded waitMs=$secondSinceHideMs source=$source")
            if (firstLiveFrameAcquired.compareAndSet(false, true)) {
                logLiveLoop("first-frame-acquired waitMs=$secondSinceHideMs gen=$secondGen source=$source")
            }
            return acquireAndCopy()
        }

        // Overall 1,000 ms timeout caps everything: if grace would have exceeded it, time out.
        if (graceDeadlineMs > overallDeadlineMs) {
            lastPassTimedOut = true
            drainOnTimeout()
            val waitedMs = (clockMs() - hideStartedAtMs).coerceAtLeast(0L)
            logLiveLoop(
                "no-frame-timeout waitMs=$waitedMs timeoutMs=$timeoutMs source=$source " +
                    "listenerInvocations=${liveFrameListenerInvocations.get()}"
            )
            logLiveLoop("skip-reason=no-frame-in-window source=$source")
            return null
        }

        if (!isStillSafeIdle()) {
            logLiveLoop("skip-reason=gate-closed:${unsafeReason()} source=$source")
            return null
        }
        logLiveLoop("early-frame-accepted-after-grace waitMs=$sinceHideMs floorMs=$settleFloorMs source=$source")
        if (firstLiveFrameAcquired.compareAndSet(false, true)) {
            logLiveLoop("first-frame-acquired waitMs=$sinceHideMs gen=$arrivedGen source=$source")
        }
        return acquireAndCopy()
    }

    private suspend fun tryAcquireAndCopyLatestLiveImage(
        app: DynamicIslandApp,
        reader: ImageReader,
        downW: Int,
        downH: Int,
        source: String,
        logIfEmpty: Boolean
    ): Bitmap? {
        val image = runCatching { reader.acquireLatestImage() }.getOrNull()
        if (image == null) {
            if (logIfEmpty) {
                Log.d(LIVE_BACKDROP_LOOP_TAG, "skip-reason=no-frame-in-window source=$source")
            }
            return null
        }
        return try {
            val t0 = SystemClock.elapsedRealtime()
            val copyResult = runCatching {
                withContext(Dispatchers.Default) {
                    copyImageToBitmap(image, downW, downH)
                }
            }
            val elapsed = SystemClock.elapsedRealtime() - t0
            app.liveBackdropManager.recordFrameCopyDurationMs(elapsed)
            val copied = copyResult.getOrNull()
            if (copied != null) {
                Log.d(
                    LIVE_BACKDROP_LOOP_TAG,
                    "copy-ok size=${copied.width}x${copied.height} copyMs=$elapsed source=$source"
                )
            } else {
                val errName = copyResult.exceptionOrNull()?.javaClass?.simpleName ?: "null-bitmap"
                Log.d(
                    LIVE_BACKDROP_LOOP_TAG,
                    "copy-failed:$errName copyMs=$elapsed source=$source"
                )
            }
            copied
        } finally {
            runCatching { image.close() }
        }
    }

    /**
     * Shared guarded acquisition primitive used by BOTH the live loop and the pre-morph handler.
     * Samples baseline BEFORE hide (#18.5 §1a-1) -> hides overlay -> awaits overlay draw signal ->
     * tries non-blocking acquireLatestImage() first (#18.5 §1a-2) -> if empty, waits for post-hide
     * generation bump (vsync-aware floor + hold-and-decide) -> drains once on timeout (#18.5 §1a-3)
     * -> copies off main thread -> restores overlay in finally -> publishes if still purely IDLE.
     */
    private suspend fun acquireAndPublishLiveFrame(
        app: DynamicIslandApp,
        reader: ImageReader,
        downW: Int,
        downH: Int,
        screenW: Int,
        screenH: Int,
        source: String
    ): Boolean {
        lastPassTimedOut = false
        if (app.liveBackdropManager.isWithinPostCloseGrace()) {
            logLiveLoop("skip-reason=grace-active source=$source")
            return false
        }

        // §1a: Compute vsync-aware floor/grace per pass so adaptive refresh rate switches (60<->120 Hz) apply immediately.
        val hz = displayRefreshRateHzForTest ?: displayRefreshRateHz(this)
        val floorMs = postHideSettleFloorMs(hz)
        val graceMs = postHideSettleGraceMs(hz)

        // Follow-up #18.5 §1a-1: Sample baseline generation and hide timestamp BEFORE hiding overlay.
        val baselineGen = liveFrameGeneration.get()
        val hideStartedAtMs = SystemClock.elapsedRealtime()

        val frameBmp = app.liveBackdropManager.runGuardedCapturePassOrNull {
            // Follow-up #18.4 §1a-1: Wait for the overlay's own draw signal after hide before awaiting VD frame.
            val drawStartMs = SystemClock.elapsedRealtime()
            val drawn = app.liveBackdropManager.awaitOverlayDrawnAfterHide(LiveBackdropManager.HIDE_DRAW_TIMEOUT_MS)
            val drawWaitMs = (SystemClock.elapsedRealtime() - drawStartMs).coerceAtLeast(0L)
            if (!drawn) {
                logLiveLoop("hide-draw-timeout waitMs=$drawWaitMs source=$source")
                return@runGuardedCapturePassOrNull null
            }
            logLiveLoop("hide-drawn waitMs=$drawWaitMs source=$source")
            awaitGenerationAndAcquire(
                baselineGen = baselineGen,
                hideStartedAtMs = hideStartedAtMs,
                timeoutMs = liveFrameWaitTimeoutMsForTest,
                settleFloorMs = floorMs,
                settleGraceMs = graceMs,
                source = source,
                isStillSafeIdle = {
                    isSafeIdleCaptureState(
                        app.islandController.state.value,
                        app.settingsRepository.settingsState.value
                    )
                },
                unsafeReason = {
                    firstUnsafeIdleCaptureReason(
                        app.islandController.state.value,
                        app.settingsRepository.settingsState.value
                    ) ?: "unknown"
                },
                tryAcquireQueued = {
                    tryAcquireAndCopyLatestLiveImage(
                        app = app,
                        reader = reader,
                        downW = downW,
                        downH = downH,
                        source = source,
                        logIfEmpty = false
                    )
                },
                drainOnTimeout = {
                    runCatching { reader.acquireLatestImage()?.close() }
                },
                acquireAndCopy = {
                    tryAcquireAndCopyLatestLiveImage(
                        app = app,
                        reader = reader,
                        downW = downW,
                        downH = downH,
                        source = source,
                        logIfEmpty = true
                    )
                }
            )
        }

        if (frameBmp != null) {
            val stillIdle = isSafeIdleCaptureState(
                app.islandController.state.value,
                app.settingsRepository.settingsState.value
            )
            val wasFrozen = app.liveBackdropManager.snapshot.value.isFrozenForOpenPanel
            if (!stillIdle) {
                Log.d(LIVE_BACKDROP_LOOP_TAG, "skip-reason=non-idle-at-publish source=$source")
            }
            val published = app.liveBackdropManager.publishCapturedFrame(
                bitmap = frameBmp,
                screenWidthPx = screenW,
                screenHeightPx = screenH,
                capturedWhileIdle = stillIdle
            )
            val postSnap = app.liveBackdropManager.snapshot.value
            when {
                published && !postSnap.isUniformBlack && postSnap.bitmap != null -> {
                    val count = liveFramesPublishedCount.incrementAndGet()
                    Log.d(
                        LIVE_BACKDROP_LOOP_TAG,
                        "frame-published count=$count size=${postSnap.downscaleWidthPx}x${postSnap.downscaleHeightPx} hash=${postSnap.sparseHash} source=$source"
                    )
                }
                postSnap.isUniformBlack -> {
                    Log.d(LIVE_BACKDROP_LOOP_TAG, "skip-reason=uniform-black source=$source")
                }
                stillIdle && wasFrozen -> {
                    Log.d(LIVE_BACKDROP_LOOP_TAG, "skip-reason=frozen source=$source")
                }
            }
            if (!stillIdle) {
                app.liveBackdropManager.onPanelOpened()
            }
            return published
        } else {
            app.liveBackdropManager.evaluateStaleness()
            return false
        }
    }

    private fun hasLiveProjectionObjects(): Boolean {
        val hasProj = projection != null
        val hasReader = liveImageReader != null
        val hasVd = !liveVdWasAttached.get() || liveVirtualDisplay != null
        return hasProj && hasReader && hasVd && !liveVdDead.get()
    }

    private fun tryRestartLiveLoopInProcessForGrant(app: DynamicIslandApp): Boolean {
        val mp = projection ?: return false
        val reader = liveImageReader ?: return false
        if (liveVdWasAttached.get() && liveVirtualDisplay == null) return false
        if (liveDownW <= 1 || liveDownH <= 1) {
            return false
        }
        watchdogDisarmed.set(false)
        watchdogExhausted.set(false)
        launchLiveBackdropLoop(
            app = app,
            mp = mp,
            reader = reader,
            downW = liveDownW,
            downH = liveDownH,
            screenW = liveScreenW,
            screenH = liveScreenH,
            cancelSource = "relaunch"
        )
        startLiveLoopWatchdog(app, mp, reader, liveDownW, liveDownH, liveScreenW, liveScreenH)
        startStalenessTicker(app, mp)
        return true
    }

    private fun tearDownForRegrant(reason: String) {
        releaseCurrentProjectionOnly()
        tearDownProjectionOnly()
        (applicationContext as? DynamicIslandApp)?.liveBackdropManager?.onProjectionSessionStopped(reason)
    }

    /**
     * Follow-up #18.7 §1c.3: One-shot forced pill-free capture pass for Shelf Snap when the cached
     * frame is older than [SNAP_MAX_FRAME_AGE_MS] (even while COMPACT/gated). Always hides the
     * overlay via [LiveBackdropManager.runGuardedCapturePassOrNull] and clears [snapCaptureOverride]
     * in `finally`. Never returns the old snapshot bitmap on failure.
     */
    private suspend fun acquireForcedLiveFrameForSnap(
        app: DynamicIslandApp,
        reader: ImageReader,
        downW: Int,
        downH: Int,
        screenW: Int,
        screenH: Int
    ): SnapLivePassResult? {
        snapCaptureOverride.set(true)
        return try {
            val hz = displayRefreshRateHzForTest ?: displayRefreshRateHz(this)
            val floorMs = postHideSettleFloorMs(hz)
            val graceMs = postHideSettleGraceMs(hz)
            val baselineGen = liveFrameGeneration.get()
            val hideStartedAtMs = SystemClock.elapsedRealtime()
            var sawPostCloseGrace = false
            val frameBmp = app.liveBackdropManager.runGuardedCapturePassOrNull(
                bypassPostCloseGrace = true,
                onPostCloseGraceCheck = { remainingMs, bypassed ->
                    sawPostCloseGrace = true
                    logLiveLoop("snap-forced-post-close-grace graceRemainingMs=$remainingMs bypassed=$bypassed")
                }
            ) {
                val drawStartMs = SystemClock.elapsedRealtime()
                val drawn = app.liveBackdropManager.awaitOverlayDrawnAfterHide(LiveBackdropManager.HIDE_DRAW_TIMEOUT_MS)
                val drawWaitMs = (SystemClock.elapsedRealtime() - drawStartMs).coerceAtLeast(0L)
                if (!drawn) {
                    logLiveLoop("hide-draw-timeout waitMs=$drawWaitMs source=snap-forced")
                    return@runGuardedCapturePassOrNull null
                }
                logLiveLoop("hide-drawn waitMs=$drawWaitMs source=snap-forced")
                awaitGenerationAndAcquire(
                    baselineGen = baselineGen,
                    hideStartedAtMs = hideStartedAtMs,
                    timeoutMs = liveFrameWaitTimeoutMsForTest,
                    settleFloorMs = floorMs,
                    settleGraceMs = graceMs,
                    source = "snap-forced",
                    isStillSafeIdle = {
                        snapCaptureOverride.get() || isSafeIdleCaptureState(
                            app.islandController.state.value,
                            app.settingsRepository.settingsState.value
                        )
                    },
                    unsafeReason = {
                        firstUnsafeIdleCaptureReason(
                            app.islandController.state.value,
                            app.settingsRepository.settingsState.value
                        ) ?: "unknown"
                    },
                    tryAcquireQueued = {
                        tryAcquireAndCopyLatestLiveImage(
                            app = app,
                            reader = reader,
                            downW = downW,
                            downH = downH,
                            source = "snap-forced",
                            logIfEmpty = false
                        )
                    },
                    drainOnTimeout = {
                        runCatching { reader.acquireLatestImage()?.close() }
                    },
                    acquireAndCopy = {
                        tryAcquireAndCopyLatestLiveImage(
                            app = app,
                            reader = reader,
                            downW = downW,
                            downH = downH,
                            source = "snap-forced",
                            logIfEmpty = true
                        )
                    }
                )
            }
            if (frameBmp == null) {
                logLiveLoop(
                    "snap-forced-pass-null reason=acquire sawPostCloseGrace=$sawPostCloseGrace " +
                        "site=acquireForcedLiveFrameForSnap"
                )
                return null
            }
            if (frameBmp.isRecycled) {
                logLiveLoop(
                    "snap-forced-pass-null reason=recycled sawPostCloseGrace=$sawPostCloseGrace " +
                        "site=acquireForcedLiveFrameForSnap"
                )
                return null
            }
            val capturedAtMs = app.liveBackdropManager.currentClockMs()
            val stillIdle = isSafeIdleCaptureState(
                app.islandController.state.value,
                app.settingsRepository.settingsState.value
            )
            if (stillIdle) {
                val publishCopy = runCatching { frameBmp.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull()
                if (publishCopy != null) {
                    app.liveBackdropManager.publishCapturedFrame(
                        bitmap = publishCopy,
                        screenWidthPx = screenW,
                        screenHeightPx = screenH,
                        capturedWhileIdle = stillIdle
                    )
                }
            }
            SnapLivePassResult(bitmap = frameBmp, frameTimestampMs = capturedAtMs)
        } finally {
            snapCaptureOverride.set(false)
        }
    }

    private fun canServeSnapFromLive(): Boolean {
        if (activeMode != MediaProjectionPromptActivity.MODE_LIVE_BACKDROP) return false
        if (!hasLiveProjectionObjects()) return false
        val app = applicationContext as? DynamicIslandApp
        val snap = app?.liveBackdropManager?.snapshot?.value
        val nowMs = app?.liveBackdropManager?.currentClockMs() ?: SystemClock.elapsedRealtime()
        val cachedAgeMs = if (snap != null && snap.frameTimestampMs > 0L) {
            (nowMs - snap.frameTimestampMs).coerceAtLeast(0L)
        } else {
            Long.MAX_VALUE
        }
        val hasFreshCached = app?.liveBackdropManager?.isLiveFrameUsableNow() == true &&
            snap?.bitmap?.isRecycled == false &&
            cachedAgeMs <= SNAP_MAX_FRAME_AGE_MS
        if (hasFreshCached) return true
        val loopAlive = liveBackdropJob?.isActive == true
        if (!loopAlive) return false
        val lastPass = lastLoopPassAtMs.get()
        if (lastPass <= 0L) return true
        val ageMs = (SystemClock.elapsedRealtime() - lastPass).coerceAtLeast(0L)
        return ageMs <= LIVE_LOOP_WATCHDOG_THRESHOLD_MS
    }

    private fun handleSnapFromLiveAction() {
        val app = applicationContext as? DynamicIslandApp
        if (app == null) {
            logLiveLoop("snap-consent-fallback reason=null-app")
            MediaProjectionPromptActivity.launchConsentForVaultScreenshot(this)
            return
        }
        val dm = resources.displayMetrics
        val reader = liveImageReader
        val downW = liveDownW
        val downH = liveDownH
        val screenW = liveScreenW
        val screenH = liveScreenH
        scope.launch {
            executeSnapFromLive(
                manager = app.liveBackdropManager,
                targetWidthPx = dm.widthPixels,
                targetHeightPx = dm.heightPixels,
                onRunLivePass = if (reader != null && downW > 1 && downH > 1) {
                    {
                        acquireForcedLiveFrameForSnap(
                            app = app,
                            reader = reader,
                            downW = downW,
                            downH = downH,
                            screenW = screenW,
                            screenH = screenH
                        )
                    }
                } else {
                    null
                },
                onSaveBitmap = { bmp ->
                    app.vaultManager.saveBitmap(bmp, sourceType = "CAPTURED", namePrefix = "island_shot")
                    if (!bmp.isRecycled) bmp.recycle()
                },
                onSnapRefused = { _, message ->
                    app.soundManager.playError()
                    app.islandController.showTransientBanner(message)
                    mainHandler.post {
                        android.widget.Toast.makeText(
                            applicationContext,
                            message,
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                },
                onConsentFallback = {
                    MediaProjectionPromptActivity.launchConsentForVaultScreenshot(this@MediaProjectionCaptureService)
                }
            )
        }
    }

    /**
     * Follow-up #18.7 §1c (SUPERSEDES #18.6 snap freshness rule):
     * Both cached and live-pass branches MUST satisfy `ageMs <= SNAP_MAX_FRAME_AGE_MS` (1,200 ms).
     * A frozen open-panel backdrop frame does NOT bypass the age check for snaps.
     * When the cached frame is too old, forces one pill-free capture pass (`snap-forced`); if that
     * fails or is still stale, refuses visibly (`snap-refused`) and never saves the stale frame.
     */
    private suspend fun executeSnapFromLive(
        manager: LiveBackdropManager,
        targetWidthPx: Int,
        targetHeightPx: Int,
        onRunLivePass: (suspend () -> SnapLivePassResult?)?,
        onSaveBitmap: suspend (Bitmap) -> Unit,
        onSnapRefused: (Long, String) -> Unit = { _, _ -> },
        onConsentFallback: () -> Unit
    ): Boolean {
        val liveActive = activeMode == MediaProjectionPromptActivity.MODE_LIVE_BACKDROP &&
            hasLiveProjectionObjects()
        if (!liveActive) {
            logLiveLoop("snap-consent-fallback reason=live-inactive")
            onConsentFallback()
            return false
        }
        val nowMs = manager.currentClockMs()
        val cachedSnap = manager.snapshot.value
        val cachedBmp = cachedSnap.bitmap
        val cachedAgeMs = if (cachedSnap.frameTimestampMs > 0L) {
            (nowMs - cachedSnap.frameTimestampMs).coerceAtLeast(0L)
        } else {
            Long.MAX_VALUE
        }
        if (cachedBmp != null && !cachedBmp.isRecycled) {
            // Frozen frames must NOT bypass age check for snaps (#18.7 §1c.1).
            if (manager.isLiveFrameUsableNow() && cachedAgeMs <= SNAP_MAX_FRAME_AGE_MS) {
                logLiveLoop("snap-from-live source=cached-fresh ageMs=$cachedAgeMs")
                val copy = reconcileLiveSnapBitmap(cachedBmp, targetWidthPx, targetHeightPx)
                if (copy != null) {
                    val savedW = copy.width
                    val savedH = copy.height
                    onSaveBitmap(copy)
                    logLiveLoop("snap-live-frame-saved size=${savedW}x${savedH} source=cached-fresh ageMs=$cachedAgeMs")
                    return true
                }
            } else {
                logLiveLoop(
                    "snap-cached-too-old ageMs=$cachedAgeMs frozen=${cachedSnap.isFrozenForOpenPanel} " +
                        "maxAgeMs=$SNAP_MAX_FRAME_AGE_MS"
                )
            }
        } else {
            val missingAgeMs = cachedAgeMs.takeIf { it < Long.MAX_VALUE } ?: -1L
            logLiveLoop(
                "snap-cached-missing ageMs=$missingAgeMs isStale=${cachedSnap.isStale} " +
                    "recycled=${cachedBmp?.isRecycled == true}"
            )
        }
        if (onRunLivePass != null) {
            logLiveLoop("snap-from-live source=snap-forced")
            val passResult = onRunLivePass()
            if (passResult != null && !passResult.bitmap.isRecycled) {
                val passAgeMs = if (passResult.frameTimestampMs > 0L) {
                    (manager.currentClockMs() - passResult.frameTimestampMs).coerceAtLeast(0L)
                } else {
                    Long.MAX_VALUE
                }
                if (passAgeMs <= SNAP_MAX_FRAME_AGE_MS) {
                    logLiveLoop("snap-live-pass-fresh ageMs=$passAgeMs")
                    val copy = reconcileLiveSnapBitmap(passResult.bitmap, targetWidthPx, targetHeightPx)
                    if (passResult.bitmap !== cachedBmp && !passResult.bitmap.isRecycled) {
                        passResult.bitmap.recycle()
                    }
                    if (copy != null) {
                        val savedW = copy.width
                        val savedH = copy.height
                        onSaveBitmap(copy)
                        logLiveLoop(
                            "snap-live-frame-saved size=${savedW}x${savedH} source=snap-forced ageMs=$passAgeMs"
                        )
                        return true
                    }
                } else {
                    logLiveLoop("snap-live-pass-stale ageMs=$passAgeMs maxAgeMs=$SNAP_MAX_FRAME_AGE_MS")
                    if (passResult.bitmap !== cachedBmp && !passResult.bitmap.isRecycled) {
                        passResult.bitmap.recycle()
                    }
                }
            } else {
                val graceRemainingMs = manager.postCloseGraceRemainingMs()
                val nullReason = when {
                    passResult != null && passResult.bitmap.isRecycled -> "recycled"
                    graceRemainingMs > 0L -> "grace"
                    else -> "acquire"
                }
                if (nullReason == "grace") {
                    logLiveLoop("snap-forced-post-close-grace graceRemainingMs=$graceRemainingMs bypassed=false")
                }
                logLiveLoop("snap-forced-pass-null reason=$nullReason")
            }
        } else {
            logLiveLoop("snap-forced-unavailable reason=no-live-reader")
        }
        val refuseAgeMs = cachedAgeMs.takeIf { it < Long.MAX_VALUE } ?: -1L
        val ageSec = if (refuseAgeMs >= 0L) (refuseAgeMs / 1000L).coerceAtLeast(1L) else 0L
        val message = if (ageSec > 0L) {
            "Photo is ${ageSec}s old — retake"
        } else {
            "Could not capture fresh frame — retake"
        }
        logLiveLoop("snap-refused ageMs=$refuseAgeMs")
        onSnapRefused(refuseAgeMs, message)
        return false
    }

    private fun cancelLiveBackdropJobWithLog(source: String) {
        val job = liveBackdropJob
        if (job != null) {
            logLiveLoop("live-loop-cancel source=$source")
            job.cancel()
        }
        liveBackdropJob = null
    }

    /**
     * Follow-up #18.7 §1a.1–§1a.5:
     * - Armed whenever a live session exists (IDLE, COMPACT, SPLIT, or panel open) — NO safe-idle gate.
     * - Verifies projection, VirtualDisplay, and ImageReader liveness before relaunching; never silently no-ops.
     * - Does NOT optimistically refresh [lastLoopPassAtMs] before [onRestartLoop]; heartbeat updates only
     *   when a loop pass actually runs after recovery.
     * - Emits all watchdog log lines from the watchdog's own job and pushes UI-visible state to [diagnosticsManager].
     */
    private fun evaluateWatchdogTick(
        nowMs: Long,
        wallClockMs: Long = System.currentTimeMillis(),
        diagnosticsManager: LiveBackdropManager? = null,
        onRestartLoop: () -> Unit,
        onExhausted: (String) -> Unit,
        onProjectionDead: (String) -> Unit = {}
    ): Boolean {
        if (watchdogDisarmed.get() || liveVdDead.get()) return false
        if (activeMode != MediaProjectionPromptActivity.MODE_LIVE_BACKDROP) {
            return false
        }
        val lastPass = lastLoopPassAtMs.get()
        diagnosticsManager?.updateWatchdogDiagnostics(
            armed = true,
            lastTickWallMs = wallClockMs,
            lastLoopPassMs = lastPass,
            recoveries = watchdogRecoveryCount.get().coerceAtMost(LIVE_LOOP_WATCHDOG_MAX_RECOVERIES),
            maxRecoveries = LIVE_LOOP_WATCHDOG_MAX_RECOVERIES,
            exhausted = watchdogExhausted.get(),
            bumpTickSeq = true
        )

        val projectionAlive = projection != null
        val readerAlive = liveImageReader != null
        val vdAlive = !liveVdWasAttached.get() || liveVirtualDisplay != null
        if (!projectionAlive || !readerAlive || !vdAlive) {
            watchdogDisarmed.set(true)
            liveLoopWatchdogJob?.cancel()
            liveLoopWatchdogJob = null
            logLiveLoop(
                "live-loop-watchdog-projection-dead projectionAlive=$projectionAlive " +
                    "vdAlive=$vdAlive readerAlive=$readerAlive"
            )
            diagnosticsManager?.updateWatchdogDiagnostics(
                armed = false,
                lastTickWallMs = wallClockMs,
                lastLoopPassMs = lastPass,
                bumpTickSeq = true
            )
            onProjectionDead(LIVE_CAPTURE_STALLED_STATUS)
            return false
        }

        if (lastPass <= 0L) return false
        val elapsedMs = (nowMs - lastPass).coerceAtLeast(0L)
        if (elapsedMs <= LIVE_LOOP_WATCHDOG_THRESHOLD_MS) return false

        val elapsedSec = elapsedMs / 1000L
        val attempt = watchdogRecoveryCount.incrementAndGet()
        logLiveLoop(
            "live-loop-watchdog lastPassXsAgo=${elapsedSec}s sessionActive=true " +
                "attempt=$attempt/$LIVE_LOOP_WATCHDOG_MAX_RECOVERIES"
        )
        logLiveLoop(
            "live-loop-watchdog-liveness projectionAlive=true vdAlive=$vdAlive readerAlive=true"
        )
        if (attempt > LIVE_LOOP_WATCHDOG_MAX_RECOVERIES) {
            watchdogDisarmed.set(true)
            watchdogExhausted.set(true)
            liveLoopWatchdogJob?.cancel()
            liveLoopWatchdogJob = null
            logLiveLoop("live-loop-watchdog-exhausted status=$LIVE_CAPTURE_STALLED_STATUS")
            diagnosticsManager?.updateWatchdogDiagnostics(
                armed = false,
                lastTickWallMs = wallClockMs,
                lastLoopPassMs = lastPass,
                recoveries = LIVE_LOOP_WATCHDOG_MAX_RECOVERIES,
                maxRecoveries = LIVE_LOOP_WATCHDOG_MAX_RECOVERIES,
                exhausted = true,
                bumpTickSeq = true
            )
            onExhausted(LIVE_CAPTURE_STALLED_STATUS)
            return false
        }

        // §1a.3: Do NOT optimistically refresh lastLoopPassAtMs here; only a real pass refreshes it.
        val restartResult = runCatching { onRestartLoop() }
        if (restartResult.isSuccess) {
            logLiveLoop(
                "live-loop-watchdog-recovery result=restarted " +
                    "attempt=$attempt/$LIVE_LOOP_WATCHDOG_MAX_RECOVERIES"
            )
            diagnosticsManager?.updateWatchdogDiagnostics(
                armed = true,
                lastTickWallMs = wallClockMs,
                lastLoopPassMs = lastLoopPassAtMs.get(),
                recoveries = attempt,
                maxRecoveries = LIVE_LOOP_WATCHDOG_MAX_RECOVERIES,
                exhausted = false,
                bumpTickSeq = true
            )
            return true
        } else {
            val errName = restartResult.exceptionOrNull()?.javaClass?.simpleName ?: "unknown"
            logLiveLoop(
                "live-loop-watchdog-recovery result=failed:$errName " +
                    "attempt=$attempt/$LIVE_LOOP_WATCHDOG_MAX_RECOVERIES"
            )
            return false
        }
    }

    /**
     * Follow-up #18.7 §1a.6: Hardens the gated skip pass so any non-cancellation exception thrown
     * inside `onCompactEntered()`, `onPanelOpened()`, the idle-wait, or `evaluateStaleness()` is
     * logged (`live-loop-skip-exception`) and retried after [retryDelayMs] (380 ms) instead of
     * escaping to the outer `catch (Throwable)` and killing the live loop job.
     */
    private suspend fun executeGatedSkipPass(
        unsafeReason: String,
        retryDelayMs: Long = 380L,
        skipBody: suspend () -> Unit
    ): Boolean {
        return try {
            logLiveLoop("skip-reason=gate-closed:$unsafeReason source=loop")
            lastLoopPassAtMs.set(SystemClock.elapsedRealtime())
            liveLoopPassCount.incrementAndGet()
            skipBody()
            true
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            logLiveLoop("live-loop-skip-exception error=${t.javaClass.simpleName} reason=$unsafeReason")
            delay(retryDelayMs)
            false
        }
    }

    private fun startLiveBackdropCapture(
        mp: MediaProjection,
        stopServiceOnVdFailure: Boolean = true
    ): Boolean {
        val app = applicationContext as? DynamicIslandApp ?: run {
            logLiveLoop("session-start-aborted reason=null-app")
            if (stopServiceOnVdFailure) cleanupAndStop()
            return false
        }
        val dm = resources.displayMetrics
        val (screenW, screenH) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = runCatching {
                getSystemService(WindowManager::class.java)?.maximumWindowMetrics?.bounds
            }.getOrNull()
            if (bounds != null && bounds.width() > 1 && bounds.height() > 1) {
                bounds.width() to bounds.height()
            } else {
                dm.widthPixels.coerceAtLeast(2) to dm.heightPixels.coerceAtLeast(2)
            }
        } else {
            dm.widthPixels.coerceAtLeast(2) to dm.heightPixels.coerceAtLeast(2)
        }
        val adaptiveScale = com.example.ui.theme.LiveBackdropManager.resolveAdaptiveDownscaleFactor(
            app.liveBackdropManager.lastFrameCopyDurationMs
        )
        val downW = (screenW / adaptiveScale).toInt().coerceAtLeast(2)
        val downH = (screenH / adaptiveScale).toInt().coerceAtLeast(2)
        val densityDpi = dm.densityDpi
        liveDownW = downW
        liveDownH = downH
        liveScreenW = screenW
        liveScreenH = screenH

        liveFrameGeneration.set(0L)
        liveFrameListenerInvocations.set(0L)
        liveFrameAvailableAtMs = 0L
        liveFrameSignal.value = 0L
        firstLiveFrameAcquired.set(false)
        liveFramesPublishedCount.set(0L)
        consecutiveNoFrameTimeouts = 0
        liveLoopPassCount.set(0L)
        watchdogRecoveryCount.set(0)
        liveVdDead.set(false)
        watchdogDisarmed.set(false)
        watchdogExhausted.set(false)
        lastLoopPassAtMs.set(SystemClock.elapsedRealtime())

        val reader = ImageReader.newInstance(downW, downH, PixelFormat.RGBA_8888, 2)
        liveImageReader = reader

        val bgHandler = ensureCaptureHandler()
        if (projectionCallback == null) {
            val callback = object : MediaProjection.Callback() {
                override fun onStop() {
                    logLiveLoop("live-projection-stopped-by-system")
                    stopLiveBackdropCapture("Blur-only fallback active (capture stopped by system/lock)")
                }
            }
            projectionCallback = callback
            runCatching { mp.registerCallback(callback, mainHandler) }
        }

        val vdResult = runCatching {
            mp.createVirtualDisplay(
                "DynamicIslandLiveBackdrop",
                downW,
                downH,
                densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                bgHandler
            )
        }
        val createdVd = vdResult.getOrNull()
        liveVirtualDisplay = createdVd
        liveVdWasAttached.set(createdVd != null)

        if (createdVd == null) {
            val errName = vdResult.exceptionOrNull()?.javaClass?.simpleName ?: "null-virtual-display"
            logLiveLoop("live-vd-create-failed error=$errName size=${downW}x${downH}")
            releaseLiveBackdropResources()
            app.liveBackdropManager.onProjectionSessionStopped("Blur-only fallback active (VirtualDisplay unavailable)")
            if (stopServiceOnVdFailure) {
                cleanupAndStop()
            }
            return false
        }

        logLiveLoop("virtual-display-created size=${downW}x${downH} densityDpi=$densityDpi")

        // §1b-1/2 + #18.4 §1a-3: Register listener once on background capture handler; records generation bumps & count only (never acquires).
        reader.setOnImageAvailableListener({
            liveFrameListenerInvocations.incrementAndGet()
            liveFrameAvailableAtMs = SystemClock.elapsedRealtime()
            val gen = liveFrameGeneration.incrementAndGet()
            liveFrameSignal.value = gen
        }, bgHandler)

        app.liveBackdropManager.onProjectionSessionStarted()
        scope.launch {
            if (!app.settingsRepository.settingsState.value.liveBackdropSessionWasActive) {
                app.settingsRepository.update { it.copy(liveBackdropSessionWasActive = true) }
            }
        }
        logLiveLoop("session-started size=${downW}x${downH} screen=${screenW}x${screenH} densityDpi=$densityDpi")

        app.liveBackdropManager.registerPreMorphCaptureHandler {
            val activeReader = liveImageReader
            if (activeReader == null) {
                app.liveBackdropManager.notifyPreMorphCaptureFinished()
                return@registerPreMorphCaptureHandler
            }
            val currentSettings = app.settingsRepository.settingsState.value
            val initialIslandState = app.islandController.state.value
            val unsafe = firstUnsafeIdleCaptureReason(initialIslandState, currentSettings)
            if (unsafe != null) {
                logLiveLoop("skip-reason=gate-closed:$unsafe source=pre-morph")
                app.liveBackdropManager.notifyPreMorphCaptureFinished()
                return@registerPreMorphCaptureHandler
            }
            scope.launch {
                try {
                    acquireAndPublishLiveFrame(
                        app = app,
                        reader = activeReader,
                        downW = downW,
                        downH = downH,
                        screenW = screenW,
                        screenH = screenH,
                        source = "pre-morph"
                    )
                } finally {
                    app.liveBackdropManager.notifyPreMorphCaptureFinished()
                }
            }
        }
        launchLiveBackdropLoop(
            app = app,
            mp = mp,
            reader = reader,
            downW = downW,
            downH = downH,
            screenW = screenW,
            screenH = screenH,
            cancelSource = "relaunch"
        )
        startLiveLoopWatchdog(app, mp, reader, downW, downH, screenW, screenH)
        startStalenessTicker(app, mp)
        return true
    }

    private fun launchLiveBackdropLoop(
        app: DynamicIslandApp,
        mp: MediaProjection,
        reader: ImageReader,
        downW: Int,
        downH: Int,
        screenW: Int,
        screenH: Int,
        cancelSource: String
    ) {
        cancelLiveBackdropJobWithLog(cancelSource)
        liveBackdropJob = scope.launch {
            val activeReader = reader
            var latestSettings = app.settingsRepository.settingsState.value
            val settingsCollectJob = launch {
                app.settingsRepository.settingsState.collect { latestSettings = it }
            }
            var wasCapturing = false
            var returningFromOpen = false
            var exitReason = "projection-changed"
            try {
                while (isActive && projection === mp) {
                    val islandState = app.islandController.state.value
                    val unsafeReason = firstUnsafeIdleCaptureReason(islandState, latestSettings)

                    if (unsafeReason != null) {
                        var transitionedToIdle = false
                        executeGatedSkipPass(unsafeReason = unsafeReason) {
                            _isActivelyCapturingBackdrop.value = false
                            wasCapturing = false
                            val hasOpenPanel = islandState.mode == IslandMode.LINE ||
                                islandState.mode == IslandMode.MEDIUM ||
                                islandState.mode == IslandMode.EXPANDED ||
                                islandState.isFlashlightCardOpen ||
                                islandState.approvalPrompt != null ||
                                islandState.ocrSelection != null
                            val isCompactOrSplit = islandState.mode == IslandMode.COMPACT ||
                                islandState.mode == IslandMode.SPLIT
                            when {
                                hasOpenPanel -> app.liveBackdropManager.onPanelOpened()
                                isCompactOrSplit -> app.liveBackdropManager.onCompactEntered()
                            }
                            // Stop capturing completely while any panel is open; bounded wait until IDLE (no drain).
                            val becameIdle = withTimeoutOrNull(IDLE_WAIT_TIMEOUT_MS) {
                                combine(
                                    app.islandController.state,
                                    app.settingsRepository.settingsState
                                ) { st, cfg ->
                                    isSafeIdleCaptureState(st, cfg)
                                }.first { it }
                            }
                            lastLoopPassAtMs.set(SystemClock.elapsedRealtime())
                            if (becameIdle != true) {
                                app.liveBackdropManager.evaluateStaleness()
                            } else {
                                transitionedToIdle = true
                            }
                        }
                        if (!transitionedToIdle) {
                            continue
                        }
                        returningFromOpen = true
                        app.liveBackdropManager.onPanelClosed()
                        // Allow panel collapse animation + deferred relayout to finish before any idle capture
                        Log.d(
                            "IslandCloseFlash",
                            "postCloseGraceStart delayMs=${LiveBackdropManager.POST_CLOSE_CAPTURE_GRACE_MS} style=${latestSettings.pillStyle}"
                        )
                        delay(LiveBackdropManager.POST_CLOSE_CAPTURE_GRACE_MS)
                        Log.d(
                            "IslandCloseFlash",
                            "postCloseGraceEnd resumingIdleCapture style=${latestSettings.pillStyle}"
                        )
                        continue
                    }

                    if (!wasCapturing) {
                        wasCapturing = true
                        _isActivelyCapturingBackdrop.value = true
                        if (returningFromOpen) {
                            returningFromOpen = false
                            Log.d("IslandCloseFlash", "postCloseFirstIdleCapturePass")
                        }
                    } else {
                        app.liveBackdropManager.evaluateStaleness()
                    }

                    acquireAndPublishLiveFrame(
                        app = app,
                        reader = activeReader,
                        downW = downW,
                        downH = downH,
                        screenW = screenW,
                        screenH = screenH,
                        source = "loop"
                    )
                    // Heartbeat updates on every completed pass (published, hash-match deduped, or timed-out).
                    lastLoopPassAtMs.set(SystemClock.elapsedRealtime())
                    liveLoopPassCount.incrementAndGet()

                    // Follow-up #18.5 §1b + #18.6 §1a.3: After 3 consecutive timeouts, disarm watchdog,
                    // log terminal live-vd-dead, surface stalled status, release live resources, and stop.
                    if (lastPassTimedOut) {
                        consecutiveNoFrameTimeouts++
                        if (consecutiveNoFrameTimeouts >= VD_STARVATION_FALLBACK_THRESHOLD) {
                            val count = consecutiveNoFrameTimeouts
                            consecutiveNoFrameTimeouts = 0
                            liveVdDead.set(true)
                            watchdogDisarmed.set(true)
                            liveLoopWatchdogJob?.cancel()
                            liveLoopWatchdogJob = null
                            stalenessTickerJob?.cancel()
                            stalenessTickerJob = null
                            logLiveLoop(
                                "live-vd-dead consecutiveTimeouts=$count " +
                                    "listenerInvocations=${liveFrameListenerInvocations.get()}"
                            )
                            releaseLiveBackdropResources()
                            releaseCurrentProjectionOnly()
                            if (activeMode == MediaProjectionPromptActivity.MODE_LIVE_BACKDROP) {
                                activeMode = ""
                            }
                            app.liveBackdropManager.onProjectionSessionStopped(LIVE_CAPTURE_STALLED_STATUS)
                            exitReason = "projection-changed"
                            break
                        }
                    } else {
                        consecutiveNoFrameTimeouts = 0
                    }

                    delay(380L)
                }
                if (!isActive) {
                    exitReason = "cancelled"
                } else if (projection !== mp) {
                    exitReason = "projection-changed"
                }
            } catch (ce: CancellationException) {
                exitReason = "cancelled"
                throw ce
            } catch (t: Throwable) {
                exitReason = "exception"
                logLiveLoop("live-loop-exception error=${t.javaClass.simpleName}")
                throw t
            } finally {
                _isActivelyCapturingBackdrop.value = false
                settingsCollectJob.cancel()
                logLiveLoop(
                    "live-loop-exited reason=$exitReason lastPassAtMs=${lastLoopPassAtMs.get()} " +
                        "passes=${liveLoopPassCount.get()}"
                )
            }
        }
    }

    /**
     * Follow-up #18.7 §1a: Watches [lastLoopPassAtMs] every [LIVE_LOOP_WATCHDOG_POLL_MS] (2 s)
     * whenever a live session exists (IDLE, COMPACT, SPLIT, or panel open — NO safe-idle gate).
     * Runs as a sibling job under [scope]'s SupervisorJob so cancelling the loop job never cancels
     * the watchdog. If no pass completes for [LIVE_LOOP_WATCHDOG_THRESHOLD_MS] (15 s), checks
     * projection/VD/reader liveness and restarts in-process on the existing objects (zero new consent,
     * `createVirtualDisplay()`, or `getMediaProjection()`). If projection/VD/reader is dead, logs
     * `live-loop-watchdog-projection-dead`, tears down, and launches re-grant.
     */
    private fun startLiveLoopWatchdog(
        app: DynamicIslandApp,
        mp: MediaProjection,
        reader: ImageReader,
        downW: Int,
        downH: Int,
        screenW: Int,
        screenH: Int
    ) {
        liveLoopWatchdogJob?.cancel()
        liveLoopWatchdogJob = scope.launch {
            while (isActive && activeMode == MediaProjectionPromptActivity.MODE_LIVE_BACKDROP &&
                !watchdogDisarmed.get() && !liveVdDead.get()
            ) {
                delay(LIVE_LOOP_WATCHDOG_POLL_MS)
                evaluateWatchdogTick(
                    nowMs = SystemClock.elapsedRealtime(),
                    wallClockMs = System.currentTimeMillis(),
                    diagnosticsManager = app.liveBackdropManager,
                    onRestartLoop = {
                        launchLiveBackdropLoop(
                            app = app,
                            mp = mp,
                            reader = reader,
                            downW = downW,
                            downH = downH,
                            screenW = screenW,
                            screenH = screenH,
                            cancelSource = "relaunch"
                        )
                    },
                    onExhausted = { stalledStatus ->
                        app.liveBackdropManager.onProjectionSessionStopped(
                            reason = stalledStatus,
                            preserveWatchdogExhausted = true
                        )
                    },
                    onProjectionDead = { stalledStatus ->
                        tearDownForRegrant(stalledStatus)
                        runCatching { MediaProjectionPromptActivity.launchForLiveBackdrop(this@MediaProjectionCaptureService) }
                    }
                )
            }
        }
    }

    /**
     * Follow-up #18.6 §1c-3 + #18.7 §1a.4: Independent 1 s staleness evaluation & watchdog UI
     * diagnostics ticker so the Look screen recomposes every second (`last loop pass Xs ago`).
     */
    private fun startStalenessTicker(app: DynamicIslandApp, mp: MediaProjection) {
        stalenessTickerJob?.cancel()
        stalenessTickerJob = scope.launch {
            while (isActive && projection === mp) {
                delay(STALENESS_TICKER_INTERVAL_MS)
                app.liveBackdropManager.evaluateStaleness()
                app.liveBackdropManager.updateWatchdogDiagnostics(
                    armed = !watchdogDisarmed.get() && !liveVdDead.get(),
                    lastLoopPassMs = lastLoopPassAtMs.get(),
                    recoveries = watchdogRecoveryCount.get().coerceAtMost(LIVE_LOOP_WATCHDOG_MAX_RECOVERIES),
                    maxRecoveries = LIVE_LOOP_WATCHDOG_MAX_RECOVERIES,
                    exhausted = watchdogExhausted.get(),
                    bumpTickSeq = true
                )
            }
        }
    }

    private fun copyImageToBitmap(image: android.media.Image, targetW: Int, targetH: Int): Bitmap? {
        return runCatching {
            val plane = image.planes[0]
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = (rowStride - pixelStride * targetW).coerceAtLeast(0)
            val rawBmp = Bitmap.createBitmap(
                targetW + rowPadding / pixelStride.coerceAtLeast(1),
                targetH,
                Bitmap.Config.ARGB_8888
            )
            rawBmp.copyPixelsFromBuffer(plane.buffer)
            if (rawBmp.width == targetW && rawBmp.height == targetH) {
                rawBmp
            } else {
                val cropped = Bitmap.createBitmap(rawBmp, 0, 0, targetW, targetH)
                rawBmp.recycle()
                cropped
            }
        }.getOrNull()
    }

    private fun stopLiveBackdropCapture(reason: String) {
        _isActivelyCapturingBackdrop.value = false
        liveLoopWatchdogJob?.cancel()
        liveLoopWatchdogJob = null
        stalenessTickerJob?.cancel()
        stalenessTickerJob = null
        cancelLiveBackdropJobWithLog("stopLiveBackdropCapture")
        (applicationContext as? DynamicIslandApp)?.let { app ->
            app.liveBackdropManager.onProjectionSessionStopped(reason)
            kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                runCatching {
                    if (app.settingsRepository.settingsState.value.liveBackdropSessionWasActive) {
                        app.settingsRepository.update { it.copy(liveBackdropSessionWasActive = false) }
                    }
                }
            }
        }
        cleanupAndStop()
    }

    private suspend fun tearDownProjectionAndAwaitBackdrop() {
        _isActivelyCapturingBackdrop.value = false
        liveLoopWatchdogJob?.cancel()
        liveLoopWatchdogJob = null
        stalenessTickerJob?.cancel()
        stalenessTickerJob = null
        val job = liveBackdropJob
        liveBackdropJob = null
        if (job != null) {
            logLiveLoop("live-loop-cancel source=tearDownProjectionAndAwaitBackdrop")
            job.cancel()
            withTimeoutOrNull(BACKDROP_TEARDOWN_TIMEOUT_MS) {
                job.join()
            }
        }
        releaseLiveBackdropResources()
        releaseCurrentProjectionOnly()
    }

    private fun tearDownProjectionOnly() {
        _isActivelyCapturingBackdrop.value = false
        pendingStartJob?.cancel()
        pendingStartJob = null
        liveLoopWatchdogJob?.cancel()
        liveLoopWatchdogJob = null
        stalenessTickerJob?.cancel()
        stalenessTickerJob = null
        cancelLiveBackdropJobWithLog("tearDownProjectionOnly")
        releaseSingleFrameResources()
        releaseSnapProjectionOnly()
        releaseLiveBackdropResources()
        releaseCurrentProjectionOnly()
        activeMode = ""
    }

    private fun cleanupAndStop() {
        tearDownProjectionOnly()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        if (activeInstance === this) {
            activeInstance = null
        }
        tearDownProjectionOnly()
        captureThread?.quitSafely()
        captureThread = null
        captureHandler = null
        super.onDestroy()
    }

    private fun buildNotification(isRecording: Boolean, isLiveBackdrop: Boolean = false): Notification {
        val title = when {
            isRecording -> "Recording Screen"
            isLiveBackdrop -> "Liquid Glass Live Refraction"
            else -> "Single-Frame Capture"
        }
        val text = when {
            isRecording -> "Tap the island pill to stop"
            isLiveBackdrop -> "Sampling downscaled background behind Dynamic Island"
            else -> "Capturing selected frame on-device"
        }
        return NotificationCompat.Builder(this, DynamicIslandApp.CHANNEL_ACTIVE_RECORDING)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setSilent(true)
            .build()
    }
}
