package com.example.ui.theme

import android.graphics.Bitmap
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

data class LiveBackdropSnapshot(
    val bitmap: Bitmap? = null,
    val frameTimestampMs: Long = 0L,
    val sparseHash: Long = 0L,
    val downscaleWidthPx: Int = 0,
    val downscaleHeightPx: Int = 0,
    val screenWidthPx: Int = 0,
    val screenHeightPx: Int = 0,
    val isProjectionSessionActive: Boolean = false,
    val isUniformBlack: Boolean = false,
    val isStale: Boolean = false,
    val isDeviceLocked: Boolean = false,
    val isConsentDeclined: Boolean = false,
    val isCapturingOverlayHidden: Boolean = false,
    val capturedWhileIdle: Boolean = true,
    val isFrozenForOpenPanel: Boolean = false,
    val isCompactDwell: Boolean = false,
    val fallbackReason: String? = null,
    // Follow-up #18.7 §1a.4: UI-visible watchdog diagnostics state collected by Look screen.
    val watchdogArmed: Boolean = false,
    val watchdogLastTickWallMs: Long = 0L,
    val watchdogLastLoopPassMs: Long = 0L,
    val watchdogRecoveries: Int = 0,
    val watchdogMaxRecoveries: Int = 3,
    val watchdogExhausted: Boolean = false,
    val watchdogRestarting: Boolean = false,
    val watchdogRegranting: Boolean = false,
    val diagnosticsTickSeq: Long = 0L
) {
    fun isUsableAt(nowMs: Long, staleThresholdMs: Long = LiveBackdropManager.STALE_THRESHOLD_MS): Boolean {
        val bmp = bitmap ?: return false
        if (bmp.isRecycled) return false
        if (!capturedWhileIdle) return false
        if (!isProjectionSessionActive || isConsentDeclined || isDeviceLocked || isUniformBlack || isStale) {
            return false
        }
        if (frameTimestampMs <= 0L) return false
        if (isFrozenForOpenPanel) return true
        val effectiveWindow = if (isCompactDwell) {
            maxOf(staleThresholdMs, LiveBackdropManager.COMPACT_STALE_THRESHOLD_MS)
        } else {
            staleThresholdMs
        }
        return (nowMs - frameTimestampMs) <= effectiveWindow
    }

    fun isUsableForCompactAt(
        nowMs: Long,
        compactThresholdMs: Long = LiveBackdropManager.COMPACT_STALE_THRESHOLD_MS
    ): Boolean {
        val bmp = bitmap ?: return false
        if (bmp.isRecycled) return false
        if (!capturedWhileIdle) return false
        if (!isProjectionSessionActive || isConsentDeclined || isDeviceLocked || isUniformBlack) {
            return false
        }
        if (frameTimestampMs <= 0L) return false
        return (nowMs - frameTimestampMs) <= compactThresholdMs
    }
}

/**
 * Manages live downscaled MediaProjection background frames for PillStyle.LIQUID_GLASS.
 *
 * Self-capture ghosting prevention:
 * - Captures ONLY while the island is in IDLE mode (small pill only, no panel/card open) with all
 *   overlay windows hidden (`runGuardedCapturePass`).
 * - Immediately freezes the clean idle frame (`onPanelOpened`) when any panel opens and stops
 *   re-capturing until the panel closes (`onPanelClosed`).
 * - Discards any non-idle frame (`capturedWhileIdle == false`) and falls back cleanly to blur-only
 *   whenever no clean idle frame is available, consent is declined, device is locked, idle frames go
 *   stale (>1200ms), or FLAG_SECURE / SurfaceView yields a uniform-black frame.
 */
class LiveBackdropManager(
    private val clockMs: () -> Long = { SystemClock.elapsedRealtime() },
    private val staleThresholdMs: Long = STALE_THRESHOLD_MS
) {
    companion object {
        const val STALE_THRESHOLD_MS = 1200L
        const val COMPACT_STALE_THRESHOLD_MS = 10_000L
        const val POST_CLOSE_CAPTURE_GRACE_MS = 1500L
        const val PRE_MORPH_FRESH_MS = 100L
        const val HIDE_DRAW_TIMEOUT_MS = 2_000L
        const val DOWNSCALE_FACTOR = 1
        const val ADAPTIVE_FALLBACK_DOWNSCALE = 1.5f
        const val COPY_BUDGET_MS = 28L
        private const val SPARSE_GRID_SIZE = 8
        private const val BLACK_CHANNEL_THRESHOLD = 4

        fun resolveAdaptiveDownscaleFactor(lastCopyMs: Long): Float =
            if (lastCopyMs > COPY_BUDGET_MS) ADAPTIVE_FALLBACK_DOWNSCALE else DOWNSCALE_FACTOR.toFloat()
    }

    private val _snapshot = MutableStateFlow(LiveBackdropSnapshot())
    val snapshot: StateFlow<LiveBackdropSnapshot> = _snapshot.asStateFlow()

    @Volatile
    private var lastHeartbeatMs: Long = 0L

    @Volatile
    private var lastPanelClosedAtMs: Long = 0L

    @Volatile
    private var retiredBitmap: Bitmap? = null

    @Volatile
    private var pendingRetireBitmap: Bitmap? = null

    @Volatile
    private var preMorphCaptureHandler: (() -> Unit)? = null

    private val preMorphInFlight = AtomicBoolean(false)

    @Volatile
    private var overlayDrawSignalProvider: (suspend (Long) -> Boolean)? = null

    @Volatile
    var lastFrameCopyDurationMs: Long = 0L
        private set

    private val overlayHideHandlers = CopyOnWriteArrayList<(Boolean) -> Unit>()

    fun registerOverlayHideHandler(handler: (Boolean) -> Unit) {
        if (!overlayHideHandlers.contains(handler)) {
            overlayHideHandlers.add(handler)
        }
    }

    fun unregisterOverlayHideHandler(handler: (Boolean) -> Unit) {
        overlayHideHandlers.remove(handler)
    }

    /**
     * Follow-up #18.4 §1a-1: Registers the drawing view's post-hide draw-signal provider.
     * The provider suspends until a frame containing the hidden overlay state has been drawn.
     */
    fun registerOverlayDrawSignalProvider(provider: (suspend (Long) -> Boolean)?) {
        overlayDrawSignalProvider = provider
    }

    /**
     * Follow-up #18.4 §1a-1: Awaits confirmation that the overlay's hidden state has drawn.
     * Returns true when the frame was drawn (or when no visual overlay provider is attached),
     * false if the render thread timed out past [timeoutMs].
     */
    suspend fun awaitOverlayDrawnAfterHide(timeoutMs: Long = HIDE_DRAW_TIMEOUT_MS): Boolean {
        val provider = overlayDrawSignalProvider ?: return true
        return withTimeoutOrNull(timeoutMs.coerceAtLeast(1L)) {
            provider(timeoutMs)
        } ?: false
    }

    fun registerPreMorphCaptureHandler(handler: (() -> Unit)?) {
        preMorphCaptureHandler = handler
        if (handler == null) {
            preMorphInFlight.set(false)
        }
    }

    /** Clears the one-in-flight pre-morph capture guard after completion, timeout, or skip. */
    fun notifyPreMorphCaptureFinished() {
        preMorphInFlight.set(false)
    }

    fun recordFrameCopyDurationMs(durationMs: Long) {
        lastFrameCopyDurationMs = durationMs.coerceAtLeast(0L)
    }

    /**
     * Triggers a guarded single-frame capture before opening MEDIUM/EXPANDED if the current
     * snapshot is older than [maxAgeMs] (default 100ms), outside the post-close grace window,
     * and no other pre-morph capture is already in flight (#18.4 §1f).
     * Returns true if a pre-morph capture request was dispatched.
     */
    fun requestPreMorphCaptureIfNeeded(maxAgeMs: Long = PRE_MORPH_FRESH_MS): Boolean {
        val now = clockMs()
        if (isWithinPostCloseGrace(now)) return false
        val snap = _snapshot.value
        val ageMs = if (snap.frameTimestampMs > 0L) (now - snap.frameTimestampMs).coerceAtLeast(0L) else Long.MAX_VALUE
        if (snap.bitmap != null && !snap.bitmap.isRecycled && ageMs <= maxAgeMs) {
            return false
        }
        val handler = preMorphCaptureHandler ?: return false
        if (!preMorphInFlight.compareAndSet(false, true)) return false
        return try {
            handler.invoke()
            true
        } catch (t: Throwable) {
            preMorphInFlight.set(false)
            throw t
        }
    }

    fun currentClockMs(): Long = clockMs()

    fun isLiveFrameUsableNow(): Boolean = _snapshot.value.isUsableAt(clockMs(), staleThresholdMs)

    /**
     * Follow-up #18.7 §1a.4: Updates UI-visible watchdog diagnostics on the existing snapshot StateFlow.
     */
    fun updateWatchdogDiagnostics(
        armed: Boolean = _snapshot.value.watchdogArmed,
        lastTickWallMs: Long = _snapshot.value.watchdogLastTickWallMs,
        lastLoopPassMs: Long = _snapshot.value.watchdogLastLoopPassMs,
        recoveries: Int = _snapshot.value.watchdogRecoveries,
        maxRecoveries: Int = _snapshot.value.watchdogMaxRecoveries,
        exhausted: Boolean = _snapshot.value.watchdogExhausted,
        restarting: Boolean = _snapshot.value.watchdogRestarting,
        regranting: Boolean = _snapshot.value.watchdogRegranting,
        bumpTickSeq: Boolean = false
    ) {
        val cur = _snapshot.value
        _snapshot.value = cur.copy(
            watchdogArmed = armed,
            watchdogLastTickWallMs = lastTickWallMs,
            watchdogLastLoopPassMs = lastLoopPassMs,
            watchdogRecoveries = recoveries,
            watchdogMaxRecoveries = maxRecoveries,
            watchdogExhausted = exhausted,
            watchdogRestarting = restarting,
            watchdogRegranting = regranting,
            diagnosticsTickSeq = if (bumpTickSeq) cur.diagnosticsTickSeq + 1L else cur.diagnosticsTickSeq
        )
    }

    fun onConsentGranted() {
        val cur = _snapshot.value
        _snapshot.value = cur.copy(
            isConsentDeclined = false,
            fallbackReason = null
        )
    }

    fun onConsentDeclined() {
        clearCaptureSession(
            consentDeclined = true,
            reason = "Blur-only fallback active (screen capture permission declined)"
        )
    }

    fun onProjectionSessionStarted() {
        val cur = _snapshot.value
        val now = clockMs()
        lastHeartbeatMs = now
        _snapshot.value = cur.copy(
            isProjectionSessionActive = true,
            isConsentDeclined = false,
            isStale = false,
            isUniformBlack = false,
            fallbackReason = null,
            watchdogArmed = true,
            watchdogLastTickWallMs = System.currentTimeMillis(),
            watchdogLastLoopPassMs = now,
            watchdogRecoveries = 0,
            watchdogExhausted = false,
            watchdogRestarting = false,
            watchdogRegranting = false
        )
    }

    /**
     * Called when any panel opens (MEDIUM / EXPANDED / LINE / card).
     * Freezes the last clean idle backdrop frame without re-capturing while the panel is visible.
     * If no clean idle frame exists, drops to clean blur-only fallback.
     */
    fun onPanelOpened() {
        val cur = _snapshot.value
        if (!cur.isProjectionSessionActive || cur.isDeviceLocked || cur.isConsentDeclined) return
        val hasCleanIdleFrame = cur.bitmap != null &&
            !cur.bitmap.isRecycled &&
            cur.capturedWhileIdle &&
            !cur.isUniformBlack &&
            !cur.isStale &&
            cur.frameTimestampMs > 0L

        if (hasCleanIdleFrame) {
            if (!cur.isFrozenForOpenPanel || cur.isCapturingOverlayHidden) {
                _snapshot.value = cur.copy(
                    isFrozenForOpenPanel = true,
                    isCapturingOverlayHidden = false,
                    fallbackReason = null
                )
            }
        } else {
            val prev = cur.bitmap
            _snapshot.value = cur.copy(
                bitmap = null,
                isFrozenForOpenPanel = false,
                isCapturingOverlayHidden = false,
                fallbackReason = cur.fallbackReason ?: "Blur-only fallback (waiting for clean idle frame)"
            )
            rotateRetiredBitmap(prev)
        }
    }

    /**
     * Called when all panels close and the island returns to IDLE.
     * Unfreezes backdrop freshness tracking so idle capture can safely resume.
     */
    /**
     * Called when the island enters COMPACT/SPLIT dwell (e.g. music playback).
     * Keeps the last clean idle frame usable for up to [COMPACT_STALE_THRESHOLD_MS] (10s)
     * without capturing while the compact pill is on screen (#9 self-capture rule preserved).
     */
    fun onCompactEntered() {
        val cur = _snapshot.value
        if (!cur.isProjectionSessionActive || cur.isDeviceLocked || cur.isConsentDeclined) return
        if (!cur.isCompactDwell && cur.bitmap != null && !cur.bitmap.isRecycled && cur.capturedWhileIdle && !cur.isUniformBlack) {
            _snapshot.value = cur.copy(
                isCompactDwell = true,
                isFrozenForOpenPanel = false,
                isStale = false,
                fallbackReason = null
            )
        }
    }

    fun onPanelClosed() {
        val cur = _snapshot.value
        val now = clockMs()
        lastHeartbeatMs = now
        lastPanelClosedAtMs = now
        val hasCleanIdleFrame = cur.bitmap != null && !cur.bitmap.isRecycled && cur.capturedWhileIdle && !cur.isUniformBlack
        if (cur.isFrozenForOpenPanel || cur.isCompactDwell || (hasCleanIdleFrame && cur.isStale)) {
            _snapshot.value = cur.copy(
                isFrozenForOpenPanel = false,
                isCompactDwell = false,
                isStale = false,
                frameTimestampMs = if (hasCleanIdleFrame) now else cur.frameTimestampMs,
                fallbackReason = if (hasCleanIdleFrame) null else cur.fallbackReason
            )
        }
    }

    /**
     * Returns true during the post-close morph settling grace window so live-backdrop capture
     * never hides the pill immediately after a close.
     */
    fun postCloseGraceRemainingMs(nowMs: Long = clockMs()): Long {
        val closedAt = lastPanelClosedAtMs
        if (closedAt <= 0L) return 0L
        return (POST_CLOSE_CAPTURE_GRACE_MS - (nowMs - closedAt)).coerceAtLeast(0L)
    }

    fun isWithinPostCloseGrace(nowMs: Long = clockMs()): Boolean =
        postCloseGraceRemainingMs(nowMs) > 0L

    fun onProjectionSessionStopped(
        reason: String = "Blur-only fallback active (capture session stopped)",
        preserveWatchdogExhausted: Boolean = false
    ) {
        clearCaptureSession(
            consentDeclined = _snapshot.value.isConsentDeclined,
            reason = reason,
            preserveWatchdogExhausted = preserveWatchdogExhausted
        )
    }

    fun setDeviceLocked(locked: Boolean) {
        val cur = _snapshot.value
        if (cur.isDeviceLocked == locked) return
        if (locked) {
            clearCaptureSession(
                consentDeclined = cur.isConsentDeclined,
                locked = true,
                reason = "Blur-only fallback while device is locked"
            )
        } else {
            _snapshot.value = cur.copy(
                isDeviceLocked = false,
                fallbackReason = if (cur.isProjectionSessionActive) null else cur.fallbackReason
            )
        }
    }

    /**
     * Mandatory self-capture guard: hides all attached island overlay windows before acquiring a
     * VirtualDisplay frame and restores visibility strictly inside finally so the pill never
     * samples or warps itself.
     */
    suspend fun <T> runGuardedCapturePass(
        setOverlayHidden: suspend (Boolean) -> Unit = { hidden ->
            overlayHideHandlers.forEach { handler -> handler(hidden) }
        },
        captureBlock: suspend () -> T
    ): T {
        val cur = _snapshot.value
        _snapshot.value = cur.copy(isCapturingOverlayHidden = true)
        setOverlayHidden(true)
        return try {
            captureBlock()
        } finally {
            setOverlayHidden(false)
            _snapshot.value = _snapshot.value.copy(isCapturingOverlayHidden = false)
        }
    }

    /**
     * Runs [runGuardedCapturePass] only when outside the post-close grace window unless
     * [bypassPostCloseGrace] is true (follow-up #18.8 §1c.2: snap forced pass is exempt because
     * the snap's hide is user-initiated; loop idle capture MUST keep `bypassPostCloseGrace = false`).
     */
    suspend fun <T> runGuardedCapturePassOrNull(
        setOverlayHidden: suspend (Boolean) -> Unit = { hidden ->
            overlayHideHandlers.forEach { handler -> handler(hidden) }
        },
        bypassPostCloseGrace: Boolean = false,
        onPostCloseGraceCheck: ((remainingMs: Long, bypassed: Boolean) -> Unit)? = null,
        captureBlock: suspend () -> T?
    ): T? {
        val remainingMs = postCloseGraceRemainingMs()
        if (remainingMs > 0L) {
            onPostCloseGraceCheck?.invoke(remainingMs, bypassPostCloseGrace)
            if (!bypassPostCloseGrace) return null
        }
        return runGuardedCapturePass(setOverlayHidden = setOverlayHidden, captureBlock = captureBlock)
    }

    /**
     * Samples a sparse 8x8 grid on [bitmap].
     * Returns (64-bit FNV-1a color hash, isUniformBlack).
     * Uniform black indicates FLAG_SECURE or protected SurfaceView content.
     */
    fun analyzeSparseGrid(bitmap: Bitmap): Pair<Long, Boolean> {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0 || bitmap.isRecycled) return 0L to true

        var hash = -3750763034362895579L // FNV-1a 64-bit offset basis
        var maxChannel = 0

        for (gy in 0 until SPARSE_GRID_SIZE) {
            val y = (((gy + 0.5f) / SPARSE_GRID_SIZE) * (h - 1)).toInt().coerceIn(0, h - 1)
            for (gx in 0 until SPARSE_GRID_SIZE) {
                val x = (((gx + 0.5f) / SPARSE_GRID_SIZE) * (w - 1)).toInt().coerceIn(0, w - 1)
                val px = bitmap.getPixel(x, y)
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                if (r > maxChannel) maxChannel = r
                if (g > maxChannel) maxChannel = g
                if (b > maxChannel) maxChannel = b

                val quantized = ((r ushr 3) shl 10) or ((g ushr 3) shl 5) or (b ushr 3)
                hash = hash xor quantized.toLong()
                hash *= 1099511628211L
            }
        }
        return hash to (maxChannel < BLACK_CHANNEL_THRESHOLD)
    }

    /**
     * Publishes a captured downscaled frame only when:
     * - It was captured strictly while IDLE (`capturedWhileIdle == true`),
     * - No panel is currently frozen open (`!isFrozenForOpenPanel`),
     * - Its sparse pixel grid hash changes or recovers from stale / FLAG_SECURE black state.
     * Non-idle frames are discarded to eliminate panel self-capture ghosting.
     */
    fun publishCapturedFrame(
        bitmap: Bitmap,
        screenWidthPx: Int,
        screenHeightPx: Int,
        capturedAtMs: Long = clockMs(),
        capturedWhileIdle: Boolean = true
    ): Boolean {
        val cur = _snapshot.value
        if (cur.isDeviceLocked) {
            if (!bitmap.isRecycled) bitmap.recycle()
            return false
        }

        if (!capturedWhileIdle || cur.isFrozenForOpenPanel) {
            if (!bitmap.isRecycled) bitmap.recycle()
            // Discard any stale non-idle bitmap if one existed; keep clean frozen idle frame if present
            if (cur.bitmap != null && !cur.capturedWhileIdle) {
                val prev = cur.bitmap
                _snapshot.value = cur.copy(
                    bitmap = null,
                    capturedWhileIdle = false,
                    isFrozenForOpenPanel = false,
                    fallbackReason = "Blur-only fallback (discarded panel frame)"
                )
                rotateRetiredBitmap(prev)
            }
            return false
        }

        val (hash, isUniformBlack) = analyzeSparseGrid(bitmap)
        lastHeartbeatMs = capturedAtMs

        if (isUniformBlack) {
            if (!bitmap.isRecycled) bitmap.recycle()
            if (!cur.isUniformBlack || cur.bitmap != null) {
                val prev = cur.bitmap
                _snapshot.value = cur.copy(
                    bitmap = null,
                    frameTimestampMs = capturedAtMs,
                    isUniformBlack = true,
                    isStale = false,
                    capturedWhileIdle = true,
                    isFrozenForOpenPanel = false,
                    fallbackReason = "Blur-only fallback (FLAG_SECURE or SurfaceView content)"
                )
                rotateRetiredBitmap(prev)
                return true
            }
            return false
        }

        val hashMatches = cur.bitmap != null &&
            !cur.bitmap.isRecycled &&
            cur.capturedWhileIdle &&
            !cur.isUniformBlack &&
            !cur.isStale &&
            cur.sparseHash == hash &&
            cur.screenWidthPx == screenWidthPx &&
            cur.screenHeightPx == screenHeightPx

        if (hashMatches) {
            // Static background: refresh heartbeat & timestamp quietly using existing bitmap (zero shader churn)
            if (!bitmap.isRecycled) bitmap.recycle()
            if ((capturedAtMs - cur.frameTimestampMs) >= (staleThresholdMs / 2L)) {
                _snapshot.value = cur.copy(frameTimestampMs = capturedAtMs)
            }
            return false
        }

        val prev = cur.bitmap
        _snapshot.value = cur.copy(
            bitmap = bitmap,
            frameTimestampMs = capturedAtMs,
            sparseHash = hash,
            downscaleWidthPx = bitmap.width,
            downscaleHeightPx = bitmap.height,
            screenWidthPx = screenWidthPx.coerceAtLeast(bitmap.width),
            screenHeightPx = screenHeightPx.coerceAtLeast(bitmap.height),
            isProjectionSessionActive = true,
            isUniformBlack = false,
            isStale = false,
            capturedWhileIdle = true,
            isFrozenForOpenPanel = false,
            fallbackReason = null
        )
        rotateRetiredBitmap(prev)
        preMorphInFlight.set(false)
        return true
    }

    /**
     * Marks any unfrozen idle frame stale once age exceeds [staleThresholdMs], dropping the
     * bitmap so Liquid Glass falls back cleanly to blur-only.
     * Frozen open-panel idle frames remain valid until the panel closes.
     */
    fun evaluateStaleness(nowMs: Long = clockMs()): Boolean {
        val cur = _snapshot.value
        if (!cur.isProjectionSessionActive || cur.isDeviceLocked || cur.isConsentDeclined) {
            return false
        }
        if (cur.isFrozenForOpenPanel && cur.capturedWhileIdle) {
            return false
        }
        val threshold = if (cur.isCompactDwell && cur.capturedWhileIdle) {
            maxOf(staleThresholdMs, COMPACT_STALE_THRESHOLD_MS)
        } else {
            staleThresholdMs
        }
        val refTime = maxOf(lastHeartbeatMs, cur.frameTimestampMs)
        if (refTime > 0L && (nowMs - refTime) > threshold) {
            if (!cur.isStale || cur.bitmap != null) {
                val prev = cur.bitmap
                _snapshot.value = cur.copy(
                    bitmap = null,
                    isStale = true,
                    isFrozenForOpenPanel = false,
                    isCompactDwell = false,
                    fallbackReason = "Blur-only fallback (live frame paused or stale)"
                )
                rotateRetiredBitmap(prev)
                return true
            }
        }
        return false
    }

    private fun clearCaptureSession(
        consentDeclined: Boolean,
        locked: Boolean = _snapshot.value.isDeviceLocked,
        reason: String,
        preserveWatchdogExhausted: Boolean = false
    ) {
        val cur = _snapshot.value
        val prev = cur.bitmap
        lastHeartbeatMs = 0L
        lastPanelClosedAtMs = 0L
        preMorphInFlight.set(false)
        _snapshot.value = LiveBackdropSnapshot(
            bitmap = null,
            frameTimestampMs = 0L,
            sparseHash = 0L,
            downscaleWidthPx = 0,
            downscaleHeightPx = 0,
            screenWidthPx = cur.screenWidthPx,
            screenHeightPx = cur.screenHeightPx,
            isProjectionSessionActive = false,
            isUniformBlack = false,
            isStale = false,
            isDeviceLocked = locked,
            isConsentDeclined = consentDeclined,
            isCapturingOverlayHidden = false,
            capturedWhileIdle = true,
            isFrozenForOpenPanel = false,
            fallbackReason = reason,
            watchdogArmed = false,
            watchdogLastTickWallMs = if (preserveWatchdogExhausted) cur.watchdogLastTickWallMs else 0L,
            watchdogLastLoopPassMs = if (preserveWatchdogExhausted) cur.watchdogLastLoopPassMs else 0L,
            watchdogRecoveries = if (preserveWatchdogExhausted) cur.watchdogRecoveries else 0,
            watchdogMaxRecoveries = cur.watchdogMaxRecoveries,
            watchdogExhausted = if (preserveWatchdogExhausted) cur.watchdogExhausted else false,
            watchdogRestarting = false,
            watchdogRegranting = false
        )
        rotateRetiredBitmap(prev)
    }

    private fun rotateRetiredBitmap(nextToRetire: Bitmap?) {
        val oldRetired = retiredBitmap
        retiredBitmap = pendingRetireBitmap
        pendingRetireBitmap = nextToRetire
        if (oldRetired != null &&
            oldRetired !== pendingRetireBitmap &&
            oldRetired !== nextToRetire &&
            !oldRetired.isRecycled
        ) {
            oldRetired.recycle()
        }
    }
}
