package com.example.island

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicBoolean

data class LiveBackdropFrame(
    val bitmap: Bitmap? = null,
    val frameVersion: Long = 0L,
    val sourceWidthPx: Int = 0,
    val sourceHeightPx: Int = 0,
    val downscaleFactor: Int = LiveBackdropCapturer.DOWNSCALE_FACTOR,
    val lastCapturedAtMs: Long = 0L,
    val lastHash: Long = 0L,
    val isUsable: Boolean = false,
    val isCapturingActive: Boolean = false,
    val invalidReason: String? = null
)

val LocalLiveBackdropFrame = staticCompositionLocalOf { LiveBackdropFrame() }

/**
 * Holds the latest 2x-downscaled live screen bitmap behind the Dynamic Island overlay
 * for real-background AGSL refraction (Liquid Glass only).
 *
 * - Never captures synchronously inside draw passes.
 * - Uses atomic self-capture guard and hides overlay briefly during snapshot.
 * - Deduplicates static frames via a sparse 10x10 grid hash so static screens do not churn.
 * - Detects all-black / protected frames (FLAG_SECURE or SurfaceView) and falls back cleanly to blur-only.
 */
class LiveBackdropCapturer(
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    companion object {
        const val DOWNSCALE_FACTOR = 2
        const val STALE_MAX_AGE_MS = 30_000L
        const val MIN_REFRESH_INTERVAL_MS = 500L
    }

    val isCapturing = AtomicBoolean(false)

    @Volatile
    var onHideOverlayForCapture: ((Boolean) -> Unit)? = null

    private val _frame = MutableStateFlow(LiveBackdropFrame())
    val frame: StateFlow<LiveBackdropFrame> = _frame.asStateFlow()

    private val _refreshRequests = MutableSharedFlow<Boolean>(extraBufferCapacity = 1)
    val refreshRequests: SharedFlow<Boolean> = _refreshRequests.asSharedFlow()

    @Volatile
    private var lastRequestAtMs: Long = 0L

    fun setCapturingActive(active: Boolean, reason: String? = null) {
        val current = _frame.value
        if (!active) {
            _frame.value = current.copy(
                bitmap = null,
                frameVersion = current.frameVersion + 1L,
                isUsable = false,
                isCapturingActive = false,
                lastHash = 0L,
                invalidReason = reason ?: "Capture stopped"
            )
        } else if (!current.isCapturingActive) {
            _frame.value = current.copy(
                isCapturingActive = true,
                invalidReason = null
            )
        }
    }

    fun requestRefresh(immediate: Boolean = false) {
        val current = _frame.value
        if (!current.isCapturingActive) return
        val now = clockMs()
        if (!immediate && now - lastRequestAtMs < MIN_REFRESH_INTERVAL_MS) return
        lastRequestAtMs = now
        _refreshRequests.tryEmit(immediate)
    }

    /**
     * Submits a captured bitmap.
     * Returns true if the frame visibly changed and incremented [LiveBackdropFrame.frameVersion].
     */
    fun submitCapturedBitmap(
        bitmap: Bitmap,
        sourceWidthPx: Int = bitmap.width * DOWNSCALE_FACTOR,
        sourceHeightPx: Int = bitmap.height * DOWNSCALE_FACTOR,
        isDeviceLocked: Boolean = false
    ): Boolean {
        val now = clockMs()
        val current = _frame.value
        if (isDeviceLocked) {
            if (!bitmap.isRecycled) bitmap.recycle()
            invalidate(reason = "Device locked", keepActive = current.isCapturingActive)
            return false
        }
        if (detectProtectedBlackFrame(bitmap)) {
            if (!bitmap.isRecycled) bitmap.recycle()
            _frame.value = current.copy(
                bitmap = null,
                frameVersion = current.frameVersion + 1L,
                isUsable = false,
                lastHash = 0L,
                lastCapturedAtMs = now,
                invalidReason = "Protected black frame"
            )
            return false
        }

        val hash = computeSparseGridHash(bitmap)
        if (current.isUsable && current.bitmap != null && hash == current.lastHash) {
            if (!bitmap.isRecycled && bitmap !== current.bitmap) bitmap.recycle()
            _frame.value = current.copy(
                lastCapturedAtMs = now,
                invalidReason = null
            )
            return false
        }

        val prevBmp = current.bitmap
        _frame.value = LiveBackdropFrame(
            bitmap = bitmap,
            frameVersion = current.frameVersion + 1L,
            sourceWidthPx = sourceWidthPx.coerceAtLeast(bitmap.width),
            sourceHeightPx = sourceHeightPx.coerceAtLeast(bitmap.height),
            downscaleFactor = DOWNSCALE_FACTOR,
            lastCapturedAtMs = now,
            lastHash = hash,
            isUsable = true,
            isCapturingActive = true,
            invalidReason = null
        )
        if (prevBmp != null && prevBmp !== bitmap && !prevBmp.isRecycled) {
            prevBmp.recycle()
        }
        return true
    }

    fun invalidate(reason: String, keepActive: Boolean = _frame.value.isCapturingActive) {
        val current = _frame.value
        val prevBmp = current.bitmap
        _frame.value = current.copy(
            bitmap = null,
            frameVersion = current.frameVersion + 1L,
            lastHash = 0L,
            isUsable = false,
            isCapturingActive = keepActive,
            invalidReason = reason
        )
        if (prevBmp != null && !prevBmp.isRecycled) {
            prevBmp.recycle()
        }
    }

    fun isFrameUsable(nowMs: Long = clockMs(), maxAgeMs: Long = STALE_MAX_AGE_MS): Boolean {
        val f = _frame.value
        val bmp = f.bitmap ?: return false
        if (!f.isUsable || !f.isCapturingActive || bmp.isRecycled) return false
        return (nowMs - f.lastCapturedAtMs) <= maxAgeMs
    }

    fun computeSparseGridHash(bitmap: Bitmap): Long {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0 || bitmap.isRecycled) return 0L
        var hash = -3750763034362895579L // FNV-1a offset basis
        val prime = 1099511628211L
        val cols = 10
        val rows = 10
        for (ry in 0 until rows) {
            val y = (((ry + 0.5f) / rows) * h).toInt().coerceIn(0, h - 1)
            for (rx in 0 until cols) {
                val x = (((rx + 0.5f) / cols) * w).toInt().coerceIn(0, w - 1)
                val px = bitmap.getPixel(x, y)
                hash = (hash xor (px.toLong() and 0xFFFFFFFFL)) * prime
            }
        }
        return hash
    }

    fun detectProtectedBlackFrame(bitmap: Bitmap): Boolean {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0 || bitmap.isRecycled) return true
        val cols = 10
        val rows = 10
        var blackCount = 0
        var maxLuma = 0
        val total = cols * rows
        for (ry in 0 until rows) {
            val y = (((ry + 0.5f) / rows) * h).toInt().coerceIn(0, h - 1)
            for (rx in 0 until cols) {
                val x = (((rx + 0.5f) / cols) * w).toInt().coerceIn(0, w - 1)
                val px = bitmap.getPixel(x, y)
                val r = Color.red(px)
                val g = Color.green(px)
                val b = Color.blue(px)
                val luma = ((299 * r + 587 * g + 114 * b) / 1000)
                if (luma <= 4) blackCount++
                if (luma > maxLuma) maxLuma = luma
            }
        }
        return blackCount >= (total - 2) && maxLuma <= 8
    }
}
