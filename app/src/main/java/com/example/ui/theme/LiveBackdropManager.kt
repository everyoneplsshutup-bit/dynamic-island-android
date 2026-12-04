package com.example.ui.theme

import android.graphics.Bitmap
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.CopyOnWriteArrayList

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
    val fallbackReason: String? = null
) {
    fun isUsableAt(nowMs: Long, staleThresholdMs: Long = LiveBackdropManager.STALE_THRESHOLD_MS): Boolean {
        val bmp = bitmap ?: return false
        if (bmp.isRecycled) return false
        if (!isProjectionSessionActive || isConsentDeclined || isDeviceLocked || isUniformBlack || isStale) {
            return false
        }
        if (frameTimestampMs <= 0L) return false
        return (nowMs - frameTimestampMs) <= staleThresholdMs
    }
}

/**
 * Manages live downscaled MediaProjection background frames for PillStyle.LIQUID_GLASS.
 *
 * Android API 33 constraint:
 * - Overlay windows cannot read pixels from other apps via RenderEffect or PixelCopy.
 * - Cross-window blur (FLAG_BLUR_BEHIND) is blur-only, never refraction.
 * - Therefore Liquid Glass refraction captures a 2x downscaled background via MediaProjection,
 *   hides the island overlay during the capture pass (isCapturing self-capture guard), hashes a
 *   sparse 8x8 grid so static screens trigger zero repaints, and falls back to blur-only whenever
 *   consent is declined, the device is locked, frames go stale (>1200ms), or FLAG_SECURE /
 *   SurfaceView yields a uniform-black frame.
 */
class LiveBackdropManager(
    private val clockMs: () -> Long = { SystemClock.elapsedRealtime() },
    private val staleThresholdMs: Long = STALE_THRESHOLD_MS
) {
    companion object {
        const val STALE_THRESHOLD_MS = 1200L
        const val DOWNSCALE_FACTOR = 2
        private const val SPARSE_GRID_SIZE = 8
        private const val BLACK_CHANNEL_THRESHOLD = 4
    }

    private val _snapshot = MutableStateFlow(LiveBackdropSnapshot())
    val snapshot: StateFlow<LiveBackdropSnapshot> = _snapshot.asStateFlow()

    @Volatile
    private var lastHeartbeatMs: Long = 0L

    @Volatile
    private var retiredBitmap: Bitmap? = null

    @Volatile
    private var pendingRetireBitmap: Bitmap? = null

    private val overlayHideHandlers = CopyOnWriteArrayList<(Boolean) -> Unit>()

    fun registerOverlayHideHandler(handler: (Boolean) -> Unit) {
        if (!overlayHideHandlers.contains(handler)) {
            overlayHideHandlers.add(handler)
        }
    }

    fun unregisterOverlayHideHandler(handler: (Boolean) -> Unit) {
        overlayHideHandlers.remove(handler)
    }

    fun isLiveFrameUsableNow(): Boolean = _snapshot.value.isUsableAt(clockMs(), staleThresholdMs)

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
        lastHeartbeatMs = clockMs()
        _snapshot.value = cur.copy(
            isProjectionSessionActive = true,
            isConsentDeclined = false,
            isStale = false,
            isUniformBlack = false,
            fallbackReason = null
        )
    }

    fun onPanelOpened() {
        val cur = _snapshot.value
        if (!cur.isProjectionSessionActive || cur.isDeviceLocked || cur.isConsentDeclined) return
        lastHeartbeatMs = clockMs()
        if (cur.isStale) {
            _snapshot.value = cur.copy(isStale = false, fallbackReason = null)
        }
    }

    fun onProjectionSessionStopped(reason: String = "Blur-only fallback active (capture session stopped)") {
        clearCaptureSession(
            consentDeclined = _snapshot.value.isConsentDeclined,
            reason = reason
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
     * Publishes a captured downscaled frame only when its sparse pixel grid hash changes or
     * when transitioning out of stale / FLAG_SECURE black state.
     * Returns true if a new visual state was published (causing a redraw), false if skipped.
     */
    fun publishCapturedFrame(
        bitmap: Bitmap,
        screenWidthPx: Int,
        screenHeightPx: Int,
        capturedAtMs: Long = clockMs()
    ): Boolean {
        val cur = _snapshot.value
        if (cur.isDeviceLocked) {
            if (!bitmap.isRecycled) bitmap.recycle()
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
                    fallbackReason = "Blur-only fallback (FLAG_SECURE or SurfaceView content)"
                )
                rotateRetiredBitmap(prev)
                return true
            }
            return false
        }

        val hashMatches = cur.bitmap != null &&
            !cur.bitmap.isRecycled &&
            !cur.isUniformBlack &&
            !cur.isStale &&
            cur.sparseHash == hash &&
            cur.screenWidthPx == screenWidthPx &&
            cur.screenHeightPx == screenHeightPx

        if (hashMatches) {
            // Static background: refresh heartbeat silently without triggering recomposition/redraw
            if (!bitmap.isRecycled) bitmap.recycle()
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
            fallbackReason = null
        )
        rotateRetiredBitmap(prev)
        return true
    }

    /**
     * Marks any previously captured frame stale once age exceeds [staleThresholdMs], dropping the
     * bitmap so Liquid Glass falls back cleanly to blur-only instead of showing a frozen bend.
     */
    fun evaluateStaleness(nowMs: Long = clockMs()): Boolean {
        val cur = _snapshot.value
        if (!cur.isProjectionSessionActive || cur.isDeviceLocked || cur.isConsentDeclined) {
            return false
        }
        val refTime = maxOf(lastHeartbeatMs, cur.frameTimestampMs)
        if (refTime > 0L && (nowMs - refTime) > staleThresholdMs) {
            if (!cur.isStale || cur.bitmap != null) {
                val prev = cur.bitmap
                _snapshot.value = cur.copy(
                    bitmap = null,
                    isStale = true,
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
        reason: String
    ) {
        val cur = _snapshot.value
        val prev = cur.bitmap
        lastHeartbeatMs = 0L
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
            fallbackReason = reason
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
