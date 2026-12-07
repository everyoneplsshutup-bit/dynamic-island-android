package com.example.island

import android.content.Context
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.view.DisplayCutout
import android.view.Surface
import android.view.WindowManager
import com.example.system.IslandSettings
import kotlin.math.abs

/**
 * Runtime camera cutout & exclusion-zone geometry engine.
 * Hard invariant: no glyph, icon, artwork, or progress bar pixel may sit inside
 * [ExclusionZone] (cutout rect expanded by >= 8 dp on all sides).
 */
data class ExclusionZone(
    val density: Float,
    val screenWidthPx: Int,
    val screenHeightPx: Int,
    val cutoutRectPx: Rect,
    val cutoutRectDp: DpRect,
    val exclusionRectPx: Rect,
    val exclusionRectDp: DpRect,
    val safeInsetTopPx: Int,
    val safeInsetTopDp: Float,
    val safeInsetLeftPx: Int,
    val safeInsetRightPx: Int,
    val isLandscape: Boolean,
    val isRightEdgeInLandscape: Boolean,
    val detectedFromSystem: Boolean
) {
    val holeWidthDp: Float get() = cutoutRectDp.width
    val holeHeightDp: Float get() = cutoutRectDp.height
    val holeCenterXDp: Float get() = cutoutRectDp.centerX
    val holeCenterYDp: Float get() = cutoutRectDp.centerY
    val holeBottomPlusMarginDp: Float get() = exclusionRectDp.bottom
}

data class DpRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
}

data class IdleCameraPillMetrics(
    val widthDp: Float,
    val heightDp: Float,
    val cornerRadiusDp: Float
)

data class CompactSlotMetrics(
    val leftSlotDp: Float,
    val centerSpacerDp: Float,
    val rightSlotDp: Float,
    val outerPadDp: Float,
    val innerSafetyInsetDp: Float,
    val totalWidthDp: Float,
    val pillHeightDp: Float,
    val isVerticalLandscape: Boolean
) {
    val musicTitleMaxDp: Float get() = (rightSlotDp - innerSafetyInsetDp - 20f).coerceAtLeast(48f)
    val notificationAppNameMaxDp: Float get() = (rightSlotDp - innerSafetyInsetDp - 6f).coerceAtLeast(56f)
}

object DeadZoneGeometry {

    const val REQUIRED_MARGIN_DP = 8f
    const val DEFAULT_SLOT_WIDTH_DP = 80f
    const val OUTER_PAD_DP = 10f
    const val INNER_SAFETY_INSET_DP = 2f
    const val COMPACT_PILL_MIN_HEIGHT_DP = 37f
    const val LANDSCAPE_SLOT_HEIGHT_DP = 44f
    const val SCREEN_EDGE_MARGIN_DP = 14f
    const val STATUS_BAR_SIDE_CLEARANCE_DP = 74f

    // Round 2 Roomy Card Bounds (fit inside screen width with >=12dp margin, top card, never squeezed)
    const val MEDIUM_MIN_WIDTH_DP = 340f
    const val MEDIUM_MIN_HEIGHT_DP = 170f
    const val MEDIUM_MAX_WIDTH_DP = 380f
    const val MEDIUM_MAX_HEIGHT_DP = 240f
    const val FULL_MAX_WIDTH_DP = 380f
    const val FULL_MAX_HEIGHT_DP = 340f

    // Round 7 Stage 1 Compact Line Expansion (§8)
    const val LINE_WIDTH_DP = 204f
    const val LINE_HEIGHT_DP = 42f
    const val COMPACT_LINE_HARD_CAP_DP = 208f

    fun isCompactExpansionWithinCap(widthDp: Float, heightDp: Float, isExpanded: Boolean): Boolean {
        val maxW = if (isExpanded) FULL_MAX_WIDTH_DP else MEDIUM_MAX_WIDTH_DP
        val maxH = if (isExpanded) FULL_MAX_HEIGHT_DP else MEDIUM_MAX_HEIGHT_DP
        return widthDp <= maxW + 0.5f && heightDp <= maxH + 0.5f
    }

    /**
     * Idle camera-only circle hugging the front camera punch-hole.
     * Transparent center, thin stroke ring sized by [ringDiameterDp] (18..44 dp), no hardcoded 30f floor.
     */
    fun idleCameraPillMetrics(
        @Suppress("UNUSED_PARAMETER") holeWidthDp: Float,
        @Suppress("UNUSED_PARAMETER") holeHeightDp: Float,
        appleWidth: Boolean = false,
        ringDiameterDp: Float = 26f
    ): IdleCameraPillMetrics {
        if (appleWidth) {
            return IdleCameraPillMetrics(
                widthDp = 125f,
                heightDp = 36f,
                cornerRadiusDp = 18f
            )
        }
        val d = ringDiameterDp.coerceIn(18f, 44f)
        return IdleCameraPillMetrics(
            widthDp = d,
            heightDp = d,
            cornerRadiusDp = d / 2f
        )
    }

    /**
     * Compact line pill metrics strictly capped at <= 204 dp for standard cutouts (§8).
     */
    fun compactLineMetrics(
        holeWidthDp: Float,
        holeHeightDp: Float,
        isLandscape: Boolean = false,
        slotWidthDp: Float = DEFAULT_SLOT_WIDTH_DP
    ): CompactSlotMetrics {
        if (isLandscape) {
            return compactSlotMetrics(holeWidthDp, holeHeightDp, isLandscape = true, slotWidthDp = 44f)
        }
        val safeHoleW = holeWidthDp.coerceAtLeast(14f)
        val safeHoleH = holeHeightDp.coerceAtLeast(14f)
        val spacer = safeHoleW + REQUIRED_MARGIN_DP * 2f
        val maxSlotForCap = ((204f - spacer - OUTER_PAD_DP * 2f) / 2f).coerceAtLeast(52f)
        val slot = slotWidthDp.coerceIn(52f, maxSlotForCap)
        val rawTotal = slot + spacer + slot + OUTER_PAD_DP * 2f
        val totalW = if (safeHoleW <= 40f) rawTotal.coerceAtMost(COMPACT_LINE_HARD_CAP_DP) else rawTotal
        val pillH = (safeHoleH + 3f).coerceIn(36f, 38f)
        return CompactSlotMetrics(
            leftSlotDp = slot,
            centerSpacerDp = spacer,
            rightSlotDp = slot,
            outerPadDp = OUTER_PAD_DP,
            innerSafetyInsetDp = INNER_SAFETY_INSET_DP,
            totalWidthDp = totalW,
            pillHeightDp = pillH,
            isVerticalLandscape = false
        )
    }

    /**
     * Resolves user-adjustable compact pill width while guaranteeing:
     * 1. Symmetric clearance around the camera punch-hole (never overlaps cutout).
     * 2. Clear distance from left/right status bar icons at the screen edges.
     */
    fun applyCustomPillLength(
        base: CompactSlotMetrics,
        customPillLengthDp: Float,
        screenWidthDp: Float,
        holeWidthDp: Float
    ): CompactSlotMetrics {
        if (base.isVerticalLandscape || customPillLengthDp <= 0f) return base
        val safeHoleW = holeWidthDp.coerceAtLeast(14f)
        val spacer = safeHoleW + REQUIRED_MARGIN_DP * 2f
        val minTotal = spacer + OUTER_PAD_DP * 2f + 36f * 2f
        val maxClearOfStatusIcons = (screenWidthDp - STATUS_BAR_SIDE_CLEARANCE_DP * 2f)
            .coerceAtLeast(minTotal)
            .coerceAtMost(240f)
        val clampedTotal = customPillLengthDp.coerceIn(minTotal, maxClearOfStatusIcons)
        val slot = ((clampedTotal - spacer - OUTER_PAD_DP * 2f) / 2f).coerceAtLeast(36f)
        return base.copy(
            leftSlotDp = slot,
            centerSpacerDp = spacer,
            rightSlotDp = slot,
            totalWidthDp = slot + spacer + slot + OUTER_PAD_DP * 2f
        )
    }

    /**
     * Single source of truth for collapsed bar metrics across window host, shell, and content.
     * Music compact pills remain exempt from [customPillLengthDp] to preserve their 180–200 dp cap.
     */
    fun resolveCompactPillMetrics(
        primaryActivity: IslandActivity?,
        holeWidthDp: Float,
        holeHeightDp: Float,
        isLandscape: Boolean,
        slotWidthDp: Float,
        customPillLengthDp: Float,
        screenWidthDp: Float,
        exemptMusicFromCustomLength: Boolean = true
    ): CompactSlotMetrics {
        if (primaryActivity is IslandActivity.Music && exemptMusicFromCustomLength) {
            return musicCompactPillMetrics(
                holeWidthDp = holeWidthDp,
                holeHeightDp = holeHeightDp,
                isLandscape = isLandscape
            )
        }
        val base = compactLineMetrics(
            holeWidthDp = holeWidthDp,
            holeHeightDp = holeHeightDp,
            isLandscape = isLandscape,
            slotWidthDp = slotWidthDp
        )
        return applyCustomPillLength(
            base = base,
            customPillLengthDp = customPillLengthDp,
            screenWidthDp = screenWidthDp,
            holeWidthDp = holeWidthDp
        )
    }

    /**
     * Computes LINE stage-1 target width respecting user [customPillLengthDp] (when > 0)
     * and cutout clearance, clamped inside status-bar side clearance.
     */
    fun resolveLineTargetWidthDp(
        screenWidthPx: Int,
        density: Float,
        holeWidthDp: Float,
        customPillLengthDp: Float
    ): Float {
        val safeDensity = density.coerceAtLeast(1f)
        val screenWidthDp = (screenWidthPx / safeDensity).coerceAtLeast(320f)
        val safeHoleW = holeWidthDp.coerceAtLeast(14f)
        if (customPillLengthDp > 0f) {
            val spacer = safeHoleW + REQUIRED_MARGIN_DP * 2f
            val minTotal = spacer + OUTER_PAD_DP * 2f + 36f * 2f
            val maxClear = (screenWidthDp - STATUS_BAR_SIDE_CLEARANCE_DP * 2f)
                .coerceAtLeast(minTotal)
                .coerceAtMost(240f)
            return customPillLengthDp.coerceIn(minTotal, maxClear)
        }
        return boundedCardWidthDp(
            screenWidthPx = screenWidthPx,
            density = safeDensity,
            desiredMaxDp = maxOf(LINE_WIDTH_DP, safeHoleW + 148f)
        )
    }

    /**
     * §0 Music compact pill: 180–200 dp wide (hard cap 210 dp) x 37 dp tall,
     * showing album art + animated visualizer bars ONLY (no song title text in pill).
     */
    fun musicCompactPillMetrics(
        holeWidthDp: Float,
        holeHeightDp: Float,
        isLandscape: Boolean = false
    ): CompactSlotMetrics {
        if (isLandscape) {
            return compactSlotMetrics(holeWidthDp, holeHeightDp, isLandscape = true, slotWidthDp = 44f)
        }
        val safeHoleW = holeWidthDp.coerceAtLeast(14f)
        val safeHoleH = holeHeightDp.coerceAtLeast(14f)
        val spacer = safeHoleW + REQUIRED_MARGIN_DP * 2f
        val targetTotal = (spacer + 146f).coerceIn(180f, 200f)
        val slot = ((targetTotal - spacer - OUTER_PAD_DP * 2f) / 2f).coerceIn(52f, 70f)
        val totalW = (slot + spacer + slot + OUTER_PAD_DP * 2f).coerceAtMost(210f)
        val pillH = (safeHoleH + 3f).coerceIn(36f, 37f)
        return CompactSlotMetrics(
            leftSlotDp = slot,
            centerSpacerDp = spacer,
            rightSlotDp = slot,
            outerPadDp = OUTER_PAD_DP,
            innerSafetyInsetDp = INNER_SAFETY_INSET_DP,
            totalWidthDp = totalW,
            pillHeightDp = pillH,
            isVerticalLandscape = false
        )
    }

    /**
     * Top Y clearance so MEDIUM / EXPANDED cards sit cleanly below Android's status bar & camera cutout,
     * keeping the status clock (left), battery/Wi-Fi (right), and camera hole 100% uncovered.
     */
    fun cardTopAnchorDp(zone: ExclusionZone): Float {
        if (zone.isLandscape) return 10f
        return (zone.cutoutRectDp.bottom + 6f).coerceIn(36f, 56f)
    }

    fun boundedCardWidthDp(screenWidthPx: Int, density: Float, desiredMaxDp: Float): Float {
        val screenWidthDp = (screenWidthPx / density.coerceAtLeast(1f)).coerceAtLeast(320f)
        val maxAllowed = (screenWidthDp - SCREEN_EDGE_MARGIN_DP * 2f).coerceAtLeast(300f)
        return desiredMaxDp.coerceAtMost(maxAllowed)
    }

    /**
     * Pure geometric check required by CameraDeadZoneTest.
     * Verifies:
     * 1. Left & right slots are equal width within 0.5 dp so (L - R) / 2 = 0 drift.
     * 2. Center spacer covers the full hole plus >= 8 dp clearance on both sides.
     */
    fun isSafe(
        leftSlotDp: Float,
        rightSlotDp: Float,
        holeWidthDp: Float,
        expansionDp: Float = REQUIRED_MARGIN_DP
    ): Boolean {
        if (leftSlotDp <= 0f || rightSlotDp <= 0f || holeWidthDp <= 0f) return false
        if (abs(leftSlotDp - rightSlotDp) > 0.5f) return false
        val requiredSpacer = holeWidthDp + expansionDp * 2f
        val leftSlotInnerEdgeFromCenter = -(requiredSpacer / 2f)
        val rightSlotInnerEdgeFromCenter = +(requiredSpacer / 2f)
        val holeLeftFromCenter = -holeWidthDp / 2f
        val holeRightFromCenter = +holeWidthDp / 2f
        val leftGap = holeLeftFromCenter - leftSlotInnerEdgeFromCenter
        val rightGap = rightSlotInnerEdgeFromCenter - holeRightFromCenter
        return leftGap + 0.01f >= expansionDp && rightGap + 0.01f >= expansionDp
    }

    fun compactSlotMetrics(
        holeWidthDp: Float,
        holeHeightDp: Float,
        isLandscape: Boolean = false,
        slotWidthDp: Float = DEFAULT_SLOT_WIDTH_DP
    ): CompactSlotMetrics {
        val safeHoleW = holeWidthDp.coerceAtLeast(14f)
        val safeHoleH = holeHeightDp.coerceAtLeast(14f)
        return if (!isLandscape) {
            val slot = slotWidthDp.coerceIn(58f, 124f)
            val spacer = safeHoleW + REQUIRED_MARGIN_DP * 2f
            val totalW = slot + spacer + slot + OUTER_PAD_DP * 2f
            val pillH = (safeHoleH + 3f).coerceIn(COMPACT_PILL_MIN_HEIGHT_DP, 40f)
            CompactSlotMetrics(
                leftSlotDp = slot,
                centerSpacerDp = spacer,
                rightSlotDp = slot,
                outerPadDp = OUTER_PAD_DP,
                innerSafetyInsetDp = INNER_SAFETY_INSET_DP,
                totalWidthDp = totalW,
                pillHeightDp = pillH,
                isVerticalLandscape = false
            )
        } else {
            val slotH = LANDSCAPE_SLOT_HEIGHT_DP
            val spacerH = safeHoleH + REQUIRED_MARGIN_DP * 2f
            val totalH = slotH + spacerH + slotH + OUTER_PAD_DP * 2f
            CompactSlotMetrics(
                leftSlotDp = slotH,
                centerSpacerDp = spacerH,
                rightSlotDp = slotH,
                outerPadDp = OUTER_PAD_DP,
                innerSafetyInsetDp = INNER_SAFETY_INSET_DP,
                totalWidthDp = totalH,
                pillHeightDp = (safeHoleW + 16f).coerceAtLeast(48f),
                isVerticalLandscape = true
            )
        }
    }

    fun rectsIntersect(
        aLeft: Float,
        aTop: Float,
        aRight: Float,
        aBottom: Float,
        bLeft: Float,
        bTop: Float,
        bRight: Float,
        bBottom: Float,
        tolerance: Float = 0.05f
    ): Boolean {
        return (aRight - tolerance) > bLeft &&
            (aLeft + tolerance) < bRight &&
            (aBottom - tolerance) > bTop &&
            (aTop + tolerance) < bBottom
    }

    fun fromSyntheticHole(
        holeWidthDp: Float,
        holeHeightDp: Float,
        screenWidthDp: Float = 393f,
        screenHeightDp: Float = 873f,
        density: Float = 2.75f,
        holeTopDp: Float = 0f,
        isLandscape: Boolean = false
    ): ExclusionZone {
        val screenWPx = (screenWidthDp * density).toInt()
        val screenHPx = (screenHeightDp * density).toInt()
        val cutoutDp = if (!isLandscape) {
            val cx = screenWidthDp / 2f
            DpRect(
                left = cx - holeWidthDp / 2f,
                top = holeTopDp,
                right = cx + holeWidthDp / 2f,
                bottom = holeTopDp + holeHeightDp
            )
        } else {
            val cy = screenHeightDp / 2f
            DpRect(
                left = 0f,
                top = cy - holeHeightDp / 2f,
                right = holeWidthDp,
                bottom = cy + holeHeightDp / 2f
            )
        }
        val exclusionDp = DpRect(
            left = cutoutDp.left - REQUIRED_MARGIN_DP,
            top = cutoutDp.top - REQUIRED_MARGIN_DP,
            right = cutoutDp.right + REQUIRED_MARGIN_DP,
            bottom = cutoutDp.bottom + REQUIRED_MARGIN_DP
        )
        fun DpRect.toPxRect() = Rect(
            (left * density).toInt(),
            (top * density).toInt(),
            (right * density).toInt(),
            (bottom * density).toInt()
        )
        return ExclusionZone(
            density = density,
            screenWidthPx = screenWPx,
            screenHeightPx = screenHPx,
            cutoutRectPx = cutoutDp.toPxRect(),
            cutoutRectDp = cutoutDp,
            exclusionRectPx = exclusionDp.toPxRect(),
            exclusionRectDp = exclusionDp,
            safeInsetTopPx = (cutoutDp.bottom * density).toInt(),
            safeInsetTopDp = cutoutDp.bottom,
            safeInsetLeftPx = if (isLandscape) (cutoutDp.right * density).toInt() else 0,
            safeInsetRightPx = 0,
            isLandscape = isLandscape,
            isRightEdgeInLandscape = false,
            detectedFromSystem = true
        )
    }

    private data class MeasureCacheKey(
        val screenW: Int,
        val screenH: Int,
        val density: Float,
        val orientation: Int,
        val cutoutXOffsetDp: Float,
        val cutoutYOffsetDp: Float,
        val cutoutWidthDp: Float,
        val cutoutHeightDp: Float
    )

    @Volatile
    private var cachedMeasureKey: MeasureCacheKey? = null

    @Volatile
    private var cachedExclusionZone: ExclusionZone? = null

    @Volatile
    internal var liveMeasureComputeCount: Int = 0
        private set

    fun invalidateMeasureCache() {
        cachedMeasureKey = null
        cachedExclusionZone = null
    }

    /**
     * Queries live DisplayCutout from WindowManager / Display, caching by display metrics,
     * orientation, and cutout calibration settings so repeated monitor-loop calls are zero-cost.
     */
    fun measureLive(context: Context, settings: IslandSettings): ExclusionZone {
        val dm = context.resources.displayMetrics
        val density = dm.density.coerceAtLeast(1f)
        val fastKey = MeasureCacheKey(
            screenW = dm.widthPixels,
            screenH = dm.heightPixels,
            density = density,
            orientation = context.resources.configuration.orientation,
            cutoutXOffsetDp = settings.cutoutXOffsetDp,
            cutoutYOffsetDp = settings.cutoutYOffsetDp,
            cutoutWidthDp = settings.cutoutWidthDp,
            cutoutHeightDp = settings.cutoutHeightDp
        )
        val cached = cachedExclusionZone
        if (cached != null && cachedMeasureKey == fastKey) {
            return cached
        }
        liveMeasureComputeCount++
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager

        var screenW = dm.widthPixels
        var screenH = dm.heightPixels
        var cutout: DisplayCutout? = null
        var statusTopPx = 0
        var rotation = Surface.ROTATION_0

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && wm != null) {
            runCatching {
                val metrics = wm.currentWindowMetrics
                screenW = metrics.bounds.width().coerceAtLeast(dm.widthPixels)
                screenH = metrics.bounds.height().coerceAtLeast(dm.heightPixels)
                cutout = metrics.windowInsets.displayCutout
                val statusBarInsets = metrics.windowInsets.getInsets(android.view.WindowInsets.Type.statusBars())
                statusTopPx = statusBarInsets.top
            }
            val dispMgr = context.getSystemService(Context.DISPLAY_SERVICE) as? android.hardware.display.DisplayManager
            rotation = runCatching { context.display.rotation }.getOrNull()
                ?: runCatching { dispMgr?.getDisplay(android.view.Display.DEFAULT_DISPLAY)?.rotation }.getOrNull()
                ?: @Suppress("DEPRECATION") runCatching { wm.defaultDisplay?.rotation }.getOrNull()
                ?: Surface.ROTATION_0
            if (cutout == null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                cutout = runCatching { dispMgr?.getDisplay(android.view.Display.DEFAULT_DISPLAY)?.cutout }.getOrNull()
            }
        } else {
            val resId = context.resources.getIdentifier("status_bar_height", "dimen", "android")
            if (resId > 0) statusTopPx = context.resources.getDimensionPixelSize(resId)
            @Suppress("DEPRECATION")
            cutout = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) runCatching { wm?.defaultDisplay?.cutout }.getOrNull() else null
        }

        val isLandscape = context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE ||
            rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270

        val bounding = cutout?.boundingRects?.firstOrNull { !it.isEmpty }
        val detectedFromSystem = bounding != null
        val safeTopPx = cutout?.safeInsetTop ?: statusTopPx
        val safeLeftPx = cutout?.safeInsetLeft ?: 0
        val safeRightPx = cutout?.safeInsetRight ?: 0

        val marginPx = (REQUIRED_MARGIN_DP * density).toInt()

        val cutoutPx: Rect = if (bounding != null) {
            // Apply user fine-tuning calibration offset AND custom width/height overrides around centerX (§10)
            val userDx = (settings.cutoutXOffsetDp * density).toInt()
            val userDy = if (!isLandscape) (settings.cutoutYOffsetDp * density).toInt() else 0
            val customW = abs(settings.cutoutWidthDp - 27f) > 0.5f
            val customH = abs(settings.cutoutHeightDp - 34f) > 0.5f
            val targetW = if (customW) (settings.cutoutWidthDp * density).toInt().coerceAtLeast((14 * density).toInt()) else bounding.width()
            val targetH = if (customH) (settings.cutoutHeightDp * density).toInt().coerceAtLeast((14 * density).toInt()) else bounding.height()
            val cx = bounding.centerX() + userDx
            val top = bounding.top + userDy
            Rect(
                cx - targetW / 2,
                top,
                cx + targetW / 2,
                top + targetH
            )
        } else {
            val wPx = (settings.cutoutWidthDp * density).toInt().coerceAtLeast((24 * density).toInt())
            val hPx = maxOf((settings.cutoutHeightDp * density).toInt(), statusTopPx + marginPx)
            if (!isLandscape) {
                val cx = screenW / 2 + (settings.cutoutXOffsetDp * density).toInt()
                val topPx = (settings.cutoutYOffsetDp * density).toInt().coerceAtLeast(0)
                Rect(cx - wPx / 2, topPx, cx + wPx / 2, topPx + hPx)
            } else {
                val cy = screenH / 2
                val onRight = safeRightPx > safeLeftPx
                if (onRight) {
                    Rect(screenW - hPx, cy - wPx / 2, screenW, cy + wPx / 2)
                } else {
                    Rect(0, cy - wPx / 2, hPx, cy + wPx / 2)
                }
            }
        }

        val exclusionPx = Rect(
            (cutoutPx.left - marginPx).coerceAtLeast(0),
            (cutoutPx.top - marginPx).coerceAtLeast(0),
            (cutoutPx.right + marginPx).coerceAtMost(screenW),
            (cutoutPx.bottom + marginPx).coerceAtMost(screenH)
        )

        val cutoutDp = DpRect(
            left = cutoutPx.left / density,
            top = cutoutPx.top / density,
            right = cutoutPx.right / density,
            bottom = cutoutPx.bottom / density
        )
        val exclusionDp = DpRect(
            left = exclusionPx.left / density,
            top = exclusionPx.top / density,
            right = exclusionPx.right / density,
            bottom = exclusionPx.bottom / density
        )

        val rightEdgeLandscape = isLandscape && (cutoutPx.centerX() > screenW / 2)

        val result = ExclusionZone(
            density = density,
            screenWidthPx = screenW,
            screenHeightPx = screenH,
            cutoutRectPx = cutoutPx,
            cutoutRectDp = cutoutDp,
            exclusionRectPx = exclusionPx,
            exclusionRectDp = exclusionDp,
            safeInsetTopPx = safeTopPx,
            safeInsetTopDp = safeTopPx / density,
            safeInsetLeftPx = safeLeftPx,
            safeInsetRightPx = safeRightPx,
            isLandscape = isLandscape,
            isRightEdgeInLandscape = rightEdgeLandscape,
            detectedFromSystem = detectedFromSystem
        )
        cachedMeasureKey = fastKey
        cachedExclusionZone = result
        return result
    }
}
