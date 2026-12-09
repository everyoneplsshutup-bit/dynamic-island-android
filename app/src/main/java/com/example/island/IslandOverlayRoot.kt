package com.example.island

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.TrafficStats
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.BatteryAlert
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DoNotDisturbOn
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Event
import androidx.compose.material.icons.filled.FiberManualRecord
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Snooze
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.VolumeDown
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.example.BuildConfig
import com.example.DynamicIslandApp
import com.example.media.LocalIslandAnimatedVisibilityScope
import com.example.media.LocalIslandSharedTransitionScope
import com.example.media.MediaUiState
import com.example.media.MusicCompactWaveform
import com.example.media.MusicExpandedView
import com.example.media.musicHeroSharedElementModifier
import com.example.notifications.ChannelRuleEntity
import com.example.notifications.NotificationActionBridge
import com.example.notifications.OtpExtractor
import com.example.ocr.OcrBitmapHolder
import com.example.ocr.OcrSelectionOverlay
import com.example.system.AnimationStyle
import com.example.system.CompanionPosition
import com.example.system.ExpandedSwipeAction
import com.example.system.IdleWidgetType
import com.example.system.IslandSettings
import com.example.system.IslandTab
import com.example.system.LockScreenPreset
import com.example.system.PillStyle
import com.example.system.ScreenRecorderManager
import com.example.system.TimerEngine
import com.example.system.TimerStopwatchPanel
import com.example.system.TimerUiState
import com.example.system.WhenIdleMode
import com.example.ui.theme.IslandColors
import com.example.ui.theme.LiveBackdropSnapshot
import com.example.ui.theme.LocalAppBackdrop
import com.example.ui.theme.LocalLiveBackdropSnapshot
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.ReusableLiquidRefractionPainter
import com.example.ui.theme.WavyProgressBar
import com.example.ui.theme.drawLiveMorphBackdrop
import com.example.ui.theme.islandGlassChrome
import com.example.ui.theme.metaballParentLayer
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur as backdropBlur
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

internal class DeadZoneGuardState(
    var violated: Boolean = false,
    var episodeFrames: Int = 0
)

private val deadZoneGuardStates = java.util.concurrent.ConcurrentHashMap<String, DeadZoneGuardState>()

/**
 * Follow-up #18.8 §1f.2: Pure once-per-episode rate-limiter for [debugCameraDeadZoneGuard].
 * Logs ERROR once on episode entry, counts consecutive intersecting frames silently, and logs a
 * single cleared line with the episode frame count when the intersection ends.
 */
internal fun evaluateDeadZoneGuardEpisode(
    guardState: DeadZoneGuardState,
    label: String,
    hit: Boolean,
    boundsText: String,
    cutoutText: String,
    onViolation: (() -> Unit)? = null,
    logError: (String) -> Unit = { msg -> Log.e("DeadZoneGuard", msg) },
    logCleared: (String) -> Unit = { msg -> Log.i("DeadZoneGuard", msg) }
) {
    if (hit) {
        guardState.episodeFrames += 1
        if (!guardState.violated) {
            guardState.violated = true
            onViolation?.invoke()
            logError("Overlap detected for $label: bounds=$boundsText vs cutout=$cutoutText")
        }
    } else if (guardState.violated) {
        val frames = guardState.episodeFrames
        guardState.violated = false
        guardState.episodeFrames = 0
        logCleared("Overlap cleared for $label frames=$frames")
    }
}

private class MorphCapsuleShape(
    private val widthDpState: State<Float>,
    private val heightDpState: State<Float>,
    private val radiusDpState: State<Float>
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density
    ): Outline {
        val w = (widthDpState.value * density.density).coerceIn(1f, size.width.coerceAtLeast(1f))
        val h = (heightDpState.value * density.density).coerceIn(1f, size.height.coerceAtLeast(1f))
        val r = (radiusDpState.value * density.density).coerceIn(0f, minOf(w, h) / 2f)
        val left = ((size.width - w) / 2f).coerceAtLeast(0f)
        return Outline.Rounded(
            RoundRect(
                left = left,
                top = 0f,
                right = left + w,
                bottom = h,
                cornerRadius = CornerRadius(r, r)
            )
        )
    }
}

private fun DrawScope.drawMorphCapsuleChrome(
    widthDp: Float,
    heightDp: Float,
    radiusDp: Float,
    glassAlpha: Float,
    pillStyle: PillStyle,
    glassDensity: Float,
    reduceGlass: Boolean,
    solidFallback: Boolean,
    accentColor: Color,
    isHighlighted: Boolean,
    livePainter: ReusableLiquidRefractionPainter? = null,
    liveBackdrop: LiveBackdropSnapshot? = null,
    originInScreenPx: Offset = Offset.Zero
) {
    val w = (widthDp * density).coerceIn(1f, size.width.coerceAtLeast(1f))
    val h = (heightDp * density).coerceIn(1f, size.height.coerceAtLeast(1f))
    val r = (radiusDp * density).coerceIn(0f, minOf(w, h) / 2f)
    val left = ((size.width - w) / 2f).coerceAtLeast(0f)
    val corner = CornerRadius(r, r)

    val effectiveStyle = if (solidFallback) PillStyle.BLACK else pillStyle
    val g = glassAlpha.coerceIn(0f, 1f)

    if (effectiveStyle == PillStyle.BLACK) {
        val darkLiveUsable = com.example.ui.theme.shouldComposeAgslBend(
            pillStyle = pillStyle,
            reduceGlass = reduceGlass,
            solidFallback = solidFallback,
            hasUsableSnapshot = liveBackdrop?.isUsableAt(android.os.SystemClock.elapsedRealtime()) == true
        )
        if (darkLiveUsable && g > 0.01f) {
            drawLiveMorphBackdrop(
                painter = livePainter,
                snapshot = liveBackdrop,
                originInScreenPx = originInScreenPx,
                left = left,
                widthPx = w,
                heightPx = h,
                cornerRadius = corner
            )
        }
        val darkTintAlpha = if (darkLiveUsable && g > 0.01f) {
            1.0f * (1f - g) + com.example.ui.theme.DARK_STYLE_BEND_TINT_ALPHA * g
        } else {
            1.0f
        }
        drawRoundRect(
            color = IslandColors.PillBlack.copy(alpha = darkTintAlpha),
            topLeft = Offset(left, 0f),
            size = Size(w, h),
            cornerRadius = corner
        )
        // Subtle top sheen + vertical specular rim so Dark style keeps deep Apple dark-island identity
        drawRoundRect(
            brush = Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to Color.White.copy(alpha = if (darkLiveUsable) 0.14f else 0.09f),
                    0.26f to Color.White.copy(alpha = 0.03f),
                    1.0f to Color.Transparent
                ),
                startY = 0f,
                endY = h
            ),
            topLeft = Offset(left, 0f),
            size = Size(w, h),
            cornerRadius = corner
        )
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = if (isHighlighted) {
                    listOf(Color.White.copy(alpha = 0.42f), accentColor.copy(alpha = 0.72f), Color.White.copy(alpha = 0.14f))
                } else {
                    listOf(
                        Color.White.copy(alpha = if (darkLiveUsable) 0.34f else 0.24f),
                        Color.White.copy(alpha = if (darkLiveUsable) 0.13f else 0.09f),
                        Color.White.copy(alpha = 0.05f)
                    )
                },
                startY = 0f,
                endY = h
            ),
            topLeft = Offset(left, 0f),
            size = Size(w, h),
            cornerRadius = corner,
            style = Stroke(width = (if (isHighlighted) 1.4f else 0.9f).dp.toPx())
        )
        return
    }

    val isLiquid = effectiveStyle == PillStyle.LIQUID_GLASS
    val d = glassDensity.coerceIn(0f, 1f)
    val liveBackdropUsable = isLiquid &&
        !reduceGlass &&
        liveBackdrop?.isUsableAt(android.os.SystemClock.elapsedRealtime()) == true
    val targetBaseAlpha = when {
        liveBackdropUsable -> (0.10f + d * 0.10f).coerceIn(0.10f, 0.20f)
        isLiquid -> (0.16f + d * 0.16f).coerceIn(0.16f, 0.34f)
        else -> (0.68f + d * 0.20f).coerceIn(0.68f, 0.88f)
    }
    val obsidianUnderlayAlpha = if (isLiquid) {
        val fallbackAlpha = if (liveBackdropUsable) 0.20f else 0.34f
        fallbackAlpha * (1f - g) + targetBaseAlpha * g
    } else {
        0.94f * (1f - g) + targetBaseAlpha * g
    }
    val underlayColor = if (isLiquid) Color(0xFF1A2230) else IslandColors.PillBlack

    // For LIQUID_GLASS: refract ONLY the live MediaProjection background bitmap behind the pill,
    // never the pill's own gradient/border/foreground content.
    if (isLiquid && !reduceGlass && g > 0.01f) {
        drawLiveMorphBackdrop(
            painter = livePainter,
            snapshot = liveBackdrop,
            originInScreenPx = originInScreenPx,
            left = left,
            widthPx = w,
            heightPx = h,
            cornerRadius = corner
        )
    }

    // Continuous core smoothly liquefies into translucent glass so background/blur shines through
    drawRoundRect(
        color = underlayColor.copy(alpha = obsidianUnderlayAlpha),
        topLeft = Offset(left, 0f),
        size = Size(w, h),
        cornerRadius = corner
    )

    if (g > 0.01f) {
        // Crisp optical glass sheen without top radial color blobs (prevents weird top color tinting)
        drawRoundRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = (if (isLiquid) 0.10f else 0.11f) * g),
                    Color.White.copy(alpha = 0.02f * g),
                    Color.Black.copy(alpha = (if (isLiquid) 0.08f else 0.06f) * g)
                ),
                startY = 0f,
                endY = h
            ),
            topLeft = Offset(left, 0f),
            size = Size(w, h),
            cornerRadius = corner
        )
        // Curved inner lens bevel ring on medium/expanded Liquid Glass panels
        if (isLiquid && h > 100f) {
            val insetPx = 2.5f.dp.toPx()
            val innerR = (r - insetPx).coerceAtLeast(0f)
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.24f * g),
                        Color.Transparent,
                        accentColor.copy(alpha = 0.14f * g)
                    ),
                    startY = insetPx,
                    endY = h - insetPx
                ),
                topLeft = Offset(left + insetPx, insetPx),
                size = Size((w - insetPx * 2f).coerceAtLeast(1f), (h - insetPx * 2f).coerceAtLeast(1f)),
                cornerRadius = CornerRadius(innerR, innerR),
                style = Stroke(width = 1.4f.dp.toPx())
            )
        }
    }

    val borderBrush = if (isHighlighted) {
        Brush.horizontalGradient(listOf(accentColor, accentColor.copy(alpha = 0.8f)))
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.24f + (if (isLiquid) 0.44f else 0.16f) * g),
                Color.White.copy(alpha = 0.10f + (if (isLiquid) 0.16f else 0.08f) * g),
                accentColor.copy(alpha = (if (isLiquid) 0.30f else 0.16f) * g + 0.06f)
            ),
            startY = 0f,
            endY = h
        )
    }
    drawRoundRect(
        brush = borderBrush,
        topLeft = Offset(left, 0f),
        size = Size(w, h),
        cornerRadius = corner,
        style = Stroke(width = (if (isHighlighted) 1.5f else if (isLiquid) 1.25f else 0.9f).dp.toPx())
    )
}

/**
 * Runtime debug guard ensuring no rendered text/glyph enters the camera cutout exclusion zone.
 * Never paints visible debug boxes on-screen; records collision diagnostics cleanly.
 */
internal fun Modifier.debugCameraDeadZoneGuard(
    exclusionZone: ExclusionZone,
    label: String,
    onViolation: (() -> Unit)? = null
): Modifier {
    if (!BuildConfig.DEBUG) return this
    val guardState = deadZoneGuardStates.getOrPut(label) { DeadZoneGuardState() }
    return this.onGloballyPositioned { coords ->
        val bounds = coords.boundsInWindow()
        val hit = DeadZoneGeometry.rectsIntersect(
            aLeft = bounds.left,
            aTop = bounds.top,
            aRight = bounds.right,
            aBottom = bounds.bottom,
            bLeft = exclusionZone.exclusionRectPx.left.toFloat(),
            bTop = exclusionZone.exclusionRectPx.top.toFloat(),
            bRight = exclusionZone.exclusionRectPx.right.toFloat(),
            bBottom = exclusionZone.exclusionRectPx.bottom.toFloat()
        )
        evaluateDeadZoneGuardEpisode(
            guardState = guardState,
            label = label,
            hit = hit,
            boundsText = bounds.toString(),
            cutoutText = exclusionZone.exclusionRectPx.toString(),
            onViolation = onViolation
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun IslandOverlayRoot(
    app: DynamicIslandApp,
    exclusionZone: ExclusionZone = DeadZoneGeometry.measureLive(LocalContext.current, IslandSettings()),
    crossWindowBlurSupported: Boolean = false,
    pullDownProgressProvider: () -> Float = { 0f },
    isPillPressedProvider: () -> Boolean = { false },
    dragOffsetXProvider: () -> Float = { 0f },
    dragOffsetYProvider: () -> Float = { 0f },
    holdProgressProvider: () -> Float = { 0f },
    onRequestHaptic: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onDrawnPillBoundsChanged: (android.graphics.Rect) -> Unit = {}
) {
    val state by app.islandController.state.collectAsState()
    val settings by app.settingsRepository.settingsState.collectAsState()
    val mediaState by app.mediaHub.state.collectAsState()
    val timerState by app.timerEngine.state.collectAsState()

    val context = LocalContext.current
    val systemAnimScale = remember {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
        }.getOrDefault(1f)
    }
    val reduceMotion = settings.reducedMotion || systemAnimScale == 0f || settings.animationStyle == AnimationStyle.NONE
    val effectiveStyle = if (reduceMotion) AnimationStyle.NONE else settings.animationStyle
    val elasticity = settings.animationElasticity
    val durationScale = settings.animationSpeed

    val accentColor = remember(settings.accentTheme) {
        IslandColors.resolveAccentColor(context, settings.accentTheme)
    }
    val musicAccent = remember(mediaState.artworkAccentArgb, accentColor) {
        mediaState.artworkAccentArgb?.let { Color(it) } ?: accentColor
    }

    if (!settings.islandEnabled && !state.isCalibrationPreview) {
        return
    }

    // F14: hide island cleanly in landscape (unless calibration preview is open)
    if (state.isLandscapeHidden && !state.isCalibrationPreview) {
        return
    }

    // Lock screen visibility policy
    if (state.isDeviceLocked && settings.lockScreenPreset == LockScreenPreset.HIDDEN) {
        return
    }

    // Single M3 Expressive integrator: one updateTransition drives width, height, corner radius, and position
    val holeW = exclusionZone.holeWidthDp.coerceAtLeast(settings.cutoutWidthDp)
    val holeH = exclusionZone.holeHeightDp.coerceAtLeast(settings.cutoutHeightDp)
    val primaryActivity = state.primaryActivity
    val targetNotifAccent = remember(primaryActivity, accentColor, settings.adaptiveAppAccentEnabled) {
        if (settings.adaptiveAppAccentEnabled &&
            primaryActivity is IslandActivity.NotificationPreview &&
            primaryActivity.iconAccentArgb != null
        ) {
            Color(primaryActivity.iconAccentArgb)
        } else {
            accentColor
        }
    }
    val animatedNotifAccent by animateColorAsState(
        targetValue = targetNotifAccent,
        animationSpec = if (reduceMotion) snap() else tween(durationMillis = 180),
        label = "f5_app_accent"
    )
    val effectiveAccentColor = if (primaryActivity is IslandActivity.NotificationPreview) {
        animatedNotifAccent
    } else {
        accentColor
    }
    val screenWidthDp = (exclusionZone.screenWidthPx / exclusionZone.density.coerceAtLeast(1f)).coerceAtLeast(320f)
    val compactMetrics = remember(holeW, holeH, exclusionZone.isLandscape, settings.pillSizePreset, settings.pillLengthDp, screenWidthDp, primaryActivity) {
        DeadZoneGeometry.resolveCompactPillMetrics(
            primaryActivity = primaryActivity,
            holeWidthDp = holeW,
            holeHeightDp = holeH,
            isLandscape = exclusionZone.isLandscape,
            slotWidthDp = settings.pillSizePreset.slotWidthDp,
            customPillLengthDp = settings.pillLengthDp,
            screenWidthDp = screenWidthDp,
            exemptMusicFromCustomLength = true
        )
    }
    val idleMetrics = remember(holeW, holeH, settings.appleWidthIdlePill, settings.idleRingDiameterDp) {
        DeadZoneGeometry.idleCameraPillMetrics(
            holeWidthDp = holeW,
            holeHeightDp = holeH,
            appleWidth = settings.appleWidthIdlePill,
            ringDiameterDp = settings.idleRingDiameterDp
        )
    }
    val idleWidthDp = remember(settings.whenIdleMode, compactMetrics.totalWidthDp, idleMetrics.widthDp) {
        when (settings.whenIdleMode) {
            WhenIdleMode.INFO_PILL -> compactMetrics.totalWidthDp
            WhenIdleMode.CAMERA_ONLY, WhenIdleMode.HIDDEN -> idleMetrics.widthDp
        }
    }
    val idleHeightDp = remember(settings.whenIdleMode, compactMetrics.pillHeightDp, idleMetrics.heightDp) {
        when (settings.whenIdleMode) {
            WhenIdleMode.INFO_PILL -> compactMetrics.pillHeightDp
            WhenIdleMode.CAMERA_ONLY, WhenIdleMode.HIDDEN -> idleMetrics.heightDp
        }
    }
    val lineTargetWidthDp = remember(exclusionZone.screenWidthPx, exclusionZone.density, holeW, settings.pillLengthDp) {
        DeadZoneGeometry.resolveLineTargetWidthDp(
            screenWidthPx = exclusionZone.screenWidthPx,
            density = exclusionZone.density,
            holeWidthDp = holeW,
            customPillLengthDp = settings.pillLengthDp
        )
    }
    val mediumTargetWidthDp = remember(exclusionZone.screenWidthPx, exclusionZone.density) {
        DeadZoneGeometry.boundedCardWidthDp(
            screenWidthPx = exclusionZone.screenWidthPx,
            density = exclusionZone.density,
            desiredMaxDp = DeadZoneGeometry.MEDIUM_MAX_WIDTH_DP
        )
    }
    val fullTargetWidthDp = remember(exclusionZone.screenWidthPx, exclusionZone.density) {
        DeadZoneGeometry.boundedCardWidthDp(
            screenWidthPx = exclusionZone.screenWidthPx,
            density = exclusionZone.density,
            desiredMaxDp = DeadZoneGeometry.FULL_MAX_WIDTH_DP
        )
    }
    val cardTopClearanceDp = remember(exclusionZone) {
        DeadZoneGeometry.cardTopAnchorDp(exclusionZone)
    }
    var measuredMediumHeightDp by remember { mutableFloatStateOf(202f) }
    var measuredExpandedHeightDp by remember { mutableFloatStateOf(316f) }
    val densityPx = androidx.compose.ui.platform.LocalDensity.current.density

    val morphTransition = updateTransition(targetState = state.mode, label = "island_morph")
    val isClosingMorph = shouldFreezeMeasuredHeight(morphTransition.currentState, state.mode)
    var frozenExpandedHeightDp by remember { mutableFloatStateOf(316f) }
    var frozenMediumHeightDp by remember { mutableFloatStateOf(202f) }
    if (!isClosingMorph) {
        frozenExpandedHeightDp = measuredExpandedHeightDp
        frozenMediumHeightDp = measuredMediumHeightDp
    }
    val morphSpringSpec: @Composable Transition.Segment<IslandMode>.() -> FiniteAnimationSpec<Float> = {
        when {
            effectiveStyle == AnimationStyle.NONE -> snap()
            targetState == IslandMode.IDLE || targetState == IslandMode.COMPACT || targetState == IslandMode.SPLIT -> {
                if (initialState == IslandMode.EXPANDED || initialState == IslandMode.MEDIUM || initialState == IslandMode.LINE) {
                    MotionTokens.round7CloseSpec(effectiveStyle, durationScale)
                } else {
                    MotionTokens.pillMorphSpec(effectiveStyle, durationScale)
                }
            }
            targetState == IslandMode.LINE -> {
                if (initialState == IslandMode.EXPANDED || initialState == IslandMode.MEDIUM) {
                    MotionTokens.round7CloseSpec(effectiveStyle, durationScale)
                } else {
                    MotionTokens.lineEntranceSpec(effectiveStyle, durationScale)
                }
            }
            targetState == IslandMode.MEDIUM -> {
                if (initialState == IslandMode.EXPANDED) {
                    MotionTokens.round7CloseSpec(effectiveStyle, durationScale)
                } else {
                    MotionTokens.mediumEntranceSpec(effectiveStyle, durationScale)
                }
            }
            targetState == IslandMode.EXPANDED -> {
                if (settings.openingEffect == com.example.system.OpeningEffect.SPRING) {
                    MotionTokens.round7OpenSpec(effectiveStyle, durationScale)
                } else {
                    MotionTokens.openingEffectSpec(settings.openingEffect, effectiveStyle, elasticity, durationScale)
                }
            }
            else -> MotionTokens.fallbackMorphSpec(effectiveStyle, durationScale)
        }
    }

    val morphWidthDpState = morphTransition.animateFloat(
        transitionSpec = morphSpringSpec,
        label = "morph_width"
    ) { mode ->
        when (mode) {
            IslandMode.IDLE -> idleWidthDp
            IslandMode.COMPACT -> compactMetrics.totalWidthDp
            IslandMode.SPLIT -> compactMetrics.totalWidthDp + 44f
            IslandMode.LINE -> lineTargetWidthDp
            IslandMode.MEDIUM -> mediumTargetWidthDp
            IslandMode.EXPANDED -> fullTargetWidthDp
        }
    }
    val morphHeightDpState = morphTransition.animateFloat(
        transitionSpec = morphSpringSpec,
        label = "morph_height"
    ) { mode ->
        resolveMorphTargetHeightDp(
            mode = mode,
            idleHeightDp = idleHeightDp,
            compactHeightDp = compactMetrics.pillHeightDp,
            measuredMediumHeightDp = if (isClosingMorph) frozenMediumHeightDp else measuredMediumHeightDp,
            measuredExpandedHeightDp = if (isClosingMorph) frozenExpandedHeightDp else measuredExpandedHeightDp,
            isClosing = isClosingMorph
        )
    }
    val morphRadiusDpState = morphTransition.animateFloat(
        transitionSpec = morphSpringSpec,
        label = "morph_radius"
    ) { mode ->
        val expandedRadius = settings.expandedCornerRadiusDp.coerceIn(
            com.example.system.SettingsRepository.MIN_EXPANDED_CORNER_RADIUS_DP,
            com.example.system.SettingsRepository.MAX_EXPANDED_CORNER_RADIUS_DP
        )
        when (mode) {
            IslandMode.IDLE -> idleHeightDp * 0.5f
            IslandMode.COMPACT, IslandMode.SPLIT -> compactMetrics.pillHeightDp * 0.5f
            IslandMode.LINE -> DeadZoneGeometry.LINE_HEIGHT_DP * 0.5f
            IslandMode.MEDIUM -> (expandedRadius * 0.88f).coerceIn(16f, 36f)
            IslandMode.EXPANDED -> expandedRadius
        }
    }
    val morphPosYDpState = morphTransition.animateFloat(
        transitionSpec = morphSpringSpec,
        label = "morph_pos_y"
    ) { mode ->
        when (mode) {
            IslandMode.IDLE, IslandMode.COMPACT, IslandMode.SPLIT, IslandMode.LINE -> 0f
            IslandMode.MEDIUM, IslandMode.EXPANDED -> if (exclusionZone.isLandscape) cardTopClearanceDp else 0f
        }
    }
    val glassAlphaState = morphTransition.animateFloat(
        transitionSpec = {
            when {
                effectiveStyle == AnimationStyle.NONE -> snap()
                targetState == IslandMode.IDLE || targetState == IslandMode.COMPACT || targetState == IslandMode.SPLIT ->
                    // Match close morph spring so glass surface never vanishes before capsule shrinks (eliminates close flash)
                    MotionTokens.round7CloseSpec(effectiveStyle, durationScale)
                else -> tween(durationMillis = (150f / durationScale.coerceIn(0.5f, 1.8f)).roundToInt().coerceIn(80, 260))
            }
        },
        label = "glass_alpha"
    ) { mode ->
        if (mode == IslandMode.LINE || mode == IslandMode.MEDIUM || mode == IslandMode.EXPANDED) 1f else 0f
    }

    // Round 7 Content Handover (>=85% container morph progress) & ultra-crisp <=32ms collapse exit
    val targetContainerHeightDp = when (state.mode) {
        IslandMode.LINE -> DeadZoneGeometry.LINE_HEIGHT_DP
        IslandMode.MEDIUM -> measuredMediumHeightDp.coerceIn(DeadZoneGeometry.MEDIUM_MIN_HEIGHT_DP, DeadZoneGeometry.MEDIUM_MAX_HEIGHT_DP)
        IslandMode.EXPANDED -> measuredExpandedHeightDp.coerceIn(220f, DeadZoneGeometry.FULL_MAX_HEIGHT_DP)
        else -> 1f
    }
    val targetContainerWidthDp = when (state.mode) {
        IslandMode.LINE -> lineTargetWidthDp
        IslandMode.MEDIUM -> mediumTargetWidthDp
        IslandMode.EXPANDED -> fullTargetWidthDp
        else -> 1f
    }
    val isOpenContainerTarget = state.mode == IslandMode.LINE || state.mode == IslandMode.MEDIUM || state.mode == IslandMode.EXPANDED
    val handoverReached = !isOpenContainerTarget ||
        state.mode == IslandMode.LINE ||
        effectiveStyle == AnimationStyle.NONE ||
        (morphHeightDpState.value / targetContainerHeightDp.coerceAtLeast(1f)) >= MotionTokens.HANDOVER_FRACTION_THRESHOLD ||
        (morphWidthDpState.value / targetContainerWidthDp.coerceAtLeast(1f)) >= MotionTokens.HANDOVER_FRACTION_THRESHOLD

    // Follow-up #18 §4a A1: staggered panel reveal gates (header 0ms -> body 70ms -> chooser 140ms)
    // Follow-up #18 §2: close content fade coupled to close-spring settle duration (single clock)
    val closeContentFadeMs = MotionTokens.closeContentFadeDurationMs(effectiveStyle, durationScale)
    var headerRevealGate by remember { mutableStateOf(false) }
    var bodyRevealGate by remember { mutableStateOf(false) }
    var chooserRevealGate by remember { mutableStateOf(false) }
    LaunchedEffect(isOpenContainerTarget, state.mode, handoverReached, effectiveStyle, durationScale) {
        if (!isOpenContainerTarget || !handoverReached) {
            headerRevealGate = false
            bodyRevealGate = false
            chooserRevealGate = false
            return@LaunchedEffect
        }
        val bodyDelay = MotionTokens.scaledRevealDelayMs(MotionTokens.BODY_REVEAL_DELAY_MS, effectiveStyle, durationScale)
        val chooserDelay = MotionTokens.scaledRevealDelayMs(MotionTokens.CHOOSER_REVEAL_DELAY_MS, effectiveStyle, durationScale)
        headerRevealGate = true
        if (bodyDelay > 0L) kotlinx.coroutines.delay(bodyDelay)
        bodyRevealGate = true
        if (state.mode == IslandMode.EXPANDED) {
            val delta = (chooserDelay - bodyDelay).coerceAtLeast(0L)
            if (delta > 0L) kotlinx.coroutines.delay(delta)
            chooserRevealGate = true
        } else {
            chooserRevealGate = false
        }
    }

    val headerRevealState = animateFloatAsState(
        targetValue = if (headerRevealGate) 1f else 0f,
        animationSpec = when {
            effectiveStyle == AnimationStyle.NONE -> snap()
            isOpenContainerTarget -> MotionTokens.round7HandoverSpec(effectiveStyle, durationScale)
            else -> tween(durationMillis = closeContentFadeMs, easing = FastOutLinearInEasing)
        },
        label = "header_reveal"
    )
    val bodyRevealState = animateFloatAsState(
        targetValue = if (bodyRevealGate) 1f else 0f,
        animationSpec = when {
            effectiveStyle == AnimationStyle.NONE -> snap()
            isOpenContainerTarget -> MotionTokens.round7HandoverSpec(effectiveStyle, durationScale)
            else -> tween(durationMillis = closeContentFadeMs, easing = FastOutLinearInEasing)
        },
        label = "body_reveal"
    )
    val chooserRevealState = animateFloatAsState(
        targetValue = if (chooserRevealGate && state.mode == IslandMode.EXPANDED) 1f else 0f,
        animationSpec = when {
            effectiveStyle == AnimationStyle.NONE -> snap()
            state.mode == IslandMode.EXPANDED -> MotionTokens.round7HandoverSpec(effectiveStyle, durationScale)
            else -> tween(durationMillis = closeContentFadeMs, easing = FastOutLinearInEasing)
        },
        label = "chooser_reveal"
    )

    val isPressedNow = isPillPressedProvider()
    val pressScaleState = animateFloatAsState(
        targetValue = if (isPressedNow) MotionTokens.APPLE_TOUCH_CUSHION_SCALE else 1f,
        animationSpec = if (effectiveStyle == AnimationStyle.NONE) snap() else MotionTokens.appleTouchCushionSpec(durationScale),
        label = "press_squish"
    )
    // S2: Single host drag pipeline — no duplicate Compose local drag/hold/pull Animatables.
    val rootScope = rememberCoroutineScope()

    val morphCapsuleShape = remember(morphWidthDpState, morphHeightDpState, morphRadiusDpState) {
        MorphCapsuleShape(
            widthDpState = morphWidthDpState,
            heightDpState = morphHeightDpState,
            radiusDpState = morphRadiusDpState
        )
    }

    val effectivePillStyle = if (settings.solidFallback) PillStyle.BLACK else settings.pillStyle
    val useGlass = effectivePillStyle != PillStyle.BLACK
    val pillBorderColor = when {
        state.isCalibrationPreview -> IslandColors.AccentRed
        state.isDragOverIsland -> accentColor
        useGlass -> IslandColors.GlassSpecularBorder
        else -> Color.White.copy(alpha = 0.16f)
    }

    val isCalibratedOrPreview = settings.calibrationConfirmed || state.isCalibrationPreview
    val showExpandedCard = state.mode == IslandMode.EXPANDED ||
        (effectiveStyle != AnimationStyle.NONE && morphTransition.currentState == IslandMode.EXPANDED && state.mode != IslandMode.MEDIUM && state.mode != IslandMode.LINE)
    val showMediumStage = !showExpandedCard && (
        state.mode == IslandMode.MEDIUM ||
            (effectiveStyle != AnimationStyle.NONE && morphTransition.currentState == IslandMode.MEDIUM && state.mode != IslandMode.LINE)
        )
    val showLineStage = !showExpandedCard && !showMediumStage && (
        state.mode == IslandMode.LINE ||
            (effectiveStyle != AnimationStyle.NONE && morphTransition.currentState == IslandMode.LINE)
        )

    Box(modifier = Modifier.fillMaxSize()) {
        if (state.isSelectModeActive) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = (exclusionZone.holeBottomPlusMarginDp + 8f).dp),
                contentAlignment = Alignment.TopCenter
            ) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(IslandColors.SelectionBlue)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Select Mode ON · Tap any text to adjust & copy",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        if (state.mode == IslandMode.EXPANDED || state.mode == IslandMode.MEDIUM || state.mode == IslandMode.LINE) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        onRequestHaptic()
                        app.islandController.collapse()
                    }
            )
        }

        // Anchor island relative to live DisplayCutout in Portrait or Landscape
        val anchorAlign = when {
            exclusionZone.isLandscape && exclusionZone.isRightEdgeInLandscape -> Alignment.CenterEnd
            exclusionZone.isLandscape -> Alignment.CenterStart
            else -> Alignment.TopCenter
        }
        val anchorOffsetX = if (!exclusionZone.isLandscape) {
            val screenCenterDp = (exclusionZone.screenWidthPx / exclusionZone.density) / 2f
            (exclusionZone.cutoutRectDp.centerX - screenCenterDp).dp
        } else {
            4.dp
        }
        val anchorOffsetY = if (!exclusionZone.isLandscape) {
            (exclusionZone.cutoutRectDp.top - 2f).coerceAtLeast(0f).dp
        } else {
            0.dp
        }
        // S2: Host OverlayWindowHost owns touch, hold, drag, and rubber-band springs exclusively.

        val liveBackdrop = LocalLiveBackdropSnapshot.current
        val liquidPainter = remember {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) ReusableLiquidRefractionPainter() else null
        }
        // Plain non-snapshot array avoids per-frame recomposition during morph/drag (§1-6, §8-2)
        val morphOriginRef = remember { floatArrayOf(0f, 0f) }

        @OptIn(ExperimentalSharedTransitionApi::class)
        val stageKey = when {
            !isCalibratedOrPreview && state.mode != IslandMode.EXPANDED && state.mode != IslandMode.MEDIUM && state.mode != IslandMode.LINE -> 0
            showExpandedCard -> 1
            showMediumStage -> 2
            showLineStage -> 3
            state.mode == IslandMode.IDLE -> 4
            else -> 5
        }
        val isOpenChromeStage = stageKey == 1 || stageKey == 2 || stageKey == 3
        val isIdleVisible = settings.whenIdleMode != WhenIdleMode.HIDDEN || state.isCalibrationPreview || state.isDragOverIsland
        if (stageKey != 0 && stageKey != 4 && stageKey != 5) {
            androidx.compose.runtime.SideEffect {
                onDrawnPillBoundsChanged(android.graphics.Rect())
            }
        } else if ((stageKey == 0 || stageKey == 4) && !isIdleVisible) {
            androidx.compose.runtime.SideEffect {
                onDrawnPillBoundsChanged(android.graphics.Rect())
            }
        }

        // §9-a / S2: Single drag pipeline — host touch handler only
        @OptIn(ExperimentalSharedTransitionApi::class)
        SharedTransitionLayout(
            modifier = Modifier
                .align(anchorAlign)
                .offset(x = anchorOffsetX, y = anchorOffsetY)
        ) {
            val sharedScope = this
            val morphChromeMod = if (isOpenChromeStage) {
                Modifier
                    .offset { IntOffset(0, (morphPosYDpState.value * densityPx).roundToInt()) }
                    .onGloballyPositioned {
                        val p = it.positionInWindow()
                        morphOriginRef[0] = p.x
                        morphOriginRef[1] = p.y
                    }
                    .graphicsLayer {
                        val pull = pullDownProgressProvider().coerceIn(0f, 1f)
                        val hold = holdProgressProvider().coerceIn(0f, 1f)
                        val dx = dragOffsetXProvider()
                        val dy = dragOffsetYProvider()
                        val press = pressScaleState.value
                        val downDenom = when (stageKey) { 1 -> 36f; else -> 38f }
                        val upDenom = when (stageKey) { 1 -> 22f; else -> 24f }
                        val downFrac = (dy.coerceAtLeast(0f) / downDenom).coerceIn(0f, 1f)
                        val upFrac = ((-dy).coerceAtLeast(0f) / upDenom).coerceIn(0f, 1f)
                        val stretchY = when (stageKey) {
                            1 -> downFrac * 0.032f - upFrac * 0.045f
                            2 -> downFrac * 0.048f - upFrac * 0.06f
                            else -> downFrac * 0.08f - upFrac * 0.08f
                        }
                        val squashX = when (stageKey) {
                            1 -> -downFrac * 0.012f + upFrac * 0.018f
                            2 -> -downFrac * 0.018f + upFrac * 0.022f
                            else -> -downFrac * 0.025f + upFrac * 0.03f
                        }
                        val baseScale = when (stageKey) {
                            1 -> press * (1f + pull * 0.03f + hold * 0.045f)
                            2 -> press * (1f + pull * 0.04f + hold * 0.075f)
                            else -> press * (1f + pull * 0.05f + hold * 0.10f)
                        }
                        transformOrigin = TransformOrigin(0.5f, 0f)
                        scaleX = baseScale + squashX
                        scaleY = baseScale + stretchY
                        shape = morphCapsuleShape
                        clip = true
                        translationX = dx * densityPx
                        translationY = when (stageKey) {
                            1 -> pull * 14f + dy * densityPx * 0.55f
                            2 -> pull * 16f + dy * densityPx * 0.65f
                            else -> pull * 18f + dy * densityPx * 0.72f
                        }
                        if (stageKey != 1) {
                            rotationZ = (dx / 26f).coerceIn(-1f, 1f) * (if (stageKey == 2) 1.1f else 1.4f)
                        }
                    }
                    .drawBehind {
                        val holdGlow = holdProgressProvider().coerceIn(0f, 1f) > 0.12f
                        drawMorphCapsuleChrome(
                            widthDp = morphWidthDpState.value,
                            heightDp = morphHeightDpState.value,
                            radiusDp = morphRadiusDpState.value,
                            glassAlpha = glassAlphaState.value,
                            pillStyle = effectivePillStyle,
                            glassDensity = settings.glassDensity,
                            reduceGlass = settings.reduceGlass,
                            solidFallback = settings.solidFallback,
                            accentColor = effectiveAccentColor,
                            isHighlighted = state.isDragOverIsland || holdGlow,
                            livePainter = liquidPainter,
                            liveBackdrop = liveBackdrop,
                            originInScreenPx = Offset(morphOriginRef[0], morphOriginRef[1])
                        )
                    }
            } else {
                Modifier
            }

            Box(modifier = morphChromeMod, contentAlignment = anchorAlign) {
                AnimatedContent(
                    targetState = stageKey,
                    transitionSpec = {
                        // Follow-up #18 §2: Couple stage swap directly to the close spring's settle time
                        // so morph, content fade, and stage swap finish on ONE clock across all speeds.
                        val isReturningToPill = (initialState in 1..3) && (targetState == 0 || targetState == 4 || targetState == 5)
                        val closeStageMs = MotionTokens.closeStageSwapDurationMs(effectiveStyle, durationScale)
                        when {
                            effectiveStyle == AnimationStyle.NONE -> fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                            isReturningToPill -> fadeIn(tween(90, delayMillis = closeStageMs)) togetherWith fadeOut(tween(closeStageMs))
                            else -> fadeIn(tween(140)) togetherWith fadeOut(tween(100))
                        }
                    },
                    contentAlignment = anchorAlign,
                    label = "island_hero_stage_transition"
                ) { currentStage ->
                    CompositionLocalProvider(
                        LocalIslandSharedTransitionScope provides sharedScope,
                        LocalIslandAnimatedVisibilityScope provides this@AnimatedContent
                    ) {
                        when (currentStage) {
                            0 -> {
                                Box(
                                    modifier = Modifier
                                        .onGloballyPositioned { coords ->
                                            if (isIdleVisible) {
                                                val b = coords.boundsInWindow()
                                                onDrawnPillBoundsChanged(
                                                    android.graphics.Rect(
                                                        b.left.roundToInt(),
                                                        b.top.roundToInt(),
                                                        b.right.roundToInt(),
                                                        b.bottom.roundToInt()
                                                    )
                                                )
                                            }
                                        }
                                        .then(
                                            if (isIdleVisible) {
                                                Modifier.clickable(
                                                    interactionSource = remember { MutableInteractionSource() },
                                                    indication = null
                                                ) {
                                                    onRequestHaptic()
                                                    app.islandController.openFromPill(settings.twoStageOpen)
                                                }
                                            } else {
                                                Modifier
                                            }
                                        )
                                ) {
                                    IdlePillView(
                                        settings = settings,
                                        state = state,
                                        exclusionZone = exclusionZone,
                                        accentColor = accentColor,
                                        isCalibrationPreview = false,
                                        isDragOverIsland = state.isDragOverIsland,
                                        isLowBatteryWarning = state.isLowBatteryWarning
                                    )
                                }
                            }

                            1 -> {
                                Box(
                                    modifier = Modifier.onSizeChanged { sz ->
                                        // §1-3: Freeze measured heights while closing to prevent feedback loop / height jump
                                        if (!isClosingMorph) {
                                            val hDp = sz.height / densityPx
                                            if (hDp >= 120f && abs(hDp - measuredExpandedHeightDp) > 2f) {
                                                measuredExpandedHeightDp = hDp.coerceIn(220f, DeadZoneGeometry.FULL_MAX_HEIGHT_DP)
                                            }
                                        }
                                    }
                                ) {
                                    ExpandedIslandCard(
                                        app = app,
                                        state = state,
                                        settings = settings,
                                        exclusionZone = exclusionZone,
                                        accentColor = effectiveAccentColor,
                                        musicAccent = musicAccent,
                                        effectivePillStyle = effectivePillStyle,
                                        crossWindowBlurSupported = crossWindowBlurSupported,
                                        effectiveStyle = effectiveStyle,
                                        elasticity = elasticity,
                                        durationScale = durationScale,
                                        drawOwnChrome = false,
                                        headerAlphaProvider = { headerRevealState.value.coerceIn(0f, 1f) },
                                        contentAlphaProvider = { bodyRevealState.value.coerceIn(0f, 1f) },
                                        contentOffsetYDProvider = { (1f - bodyRevealState.value.coerceIn(0f, 1f)) * 10f },
                                        chooserAlphaProvider = { chooserRevealState.value.coerceIn(0f, 1f) },
                                        onRequestHaptic = onRequestHaptic,
                                        onOpenAppSettings = onOpenAppSettings
                                    )
                                }
                            }

                            2 -> {
                                Box(
                                    modifier = Modifier.onSizeChanged { sz ->
                                        if (!isClosingMorph) {
                                            val hDp = sz.height / densityPx
                                            if (hDp >= 120f && abs(hDp - measuredMediumHeightDp) > 2f) {
                                                measuredMediumHeightDp = hDp.coerceIn(DeadZoneGeometry.MEDIUM_MIN_HEIGHT_DP, DeadZoneGeometry.MEDIUM_MAX_HEIGHT_DP)
                                            }
                                        }
                                    }
                                ) {
                                    MediumPillView(
                                        app = app,
                                        state = state,
                                        settings = settings,
                                        exclusionZone = exclusionZone,
                                        accentColor = effectiveAccentColor,
                                        musicAccent = musicAccent,
                                        effectivePillStyle = effectivePillStyle,
                                        crossWindowBlurSupported = crossWindowBlurSupported,
                                        mediaState = mediaState,
                                        timerState = timerState,
                                        drawOwnChrome = false,
                                        headerAlphaProvider = { headerRevealState.value.coerceIn(0f, 1f) },
                                        bodyAlphaProvider = { bodyRevealState.value.coerceIn(0f, 1f) },
                                        onRequestHaptic = onRequestHaptic
                                    )
                                }
                            }

                            3 -> {
                                LineExpandedPillView(
                                    app = app,
                                    state = state,
                                    settings = settings,
                                    exclusionZone = exclusionZone,
                                    targetWidthDp = lineTargetWidthDp,
                                    accentColor = effectiveAccentColor,
                                    musicAccent = musicAccent,
                                    mediaState = mediaState,
                                    timerState = timerState,
                                    contentAlphaProvider = { bodyRevealState.value.coerceIn(0f, 1f) },
                                    onRequestHaptic = onRequestHaptic
                                )
                            }

                            4 -> {
                                // §9-b/c: Ring stays strictly UNTRANSLATED on the camera cutout;
                                // only a small elastic arc segment stretches toward the drag vector.
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .onGloballyPositioned { coords ->
                                            if (isIdleVisible) {
                                                val b = coords.boundsInWindow()
                                                onDrawnPillBoundsChanged(
                                                    android.graphics.Rect(
                                                        b.left.roundToInt(),
                                                        b.top.roundToInt(),
                                                        b.right.roundToInt(),
                                                        b.bottom.roundToInt()
                                                    )
                                                )
                                            }
                                        }
                                        .then(
                                            if (isIdleVisible) {
                                                Modifier.clickable(
                                                    interactionSource = remember { MutableInteractionSource() },
                                                    indication = null
                                                ) {
                                                    onRequestHaptic()
                                                    app.islandController.openFromPill(settings.twoStageOpen)
                                                }
                                            } else {
                                                Modifier
                                            }
                                        )
                                ) {
                                    IdlePillView(
                                        settings = settings,
                                        state = state,
                                        exclusionZone = exclusionZone,
                                        accentColor = accentColor,
                                        isCalibrationPreview = state.isCalibrationPreview,
                                        isDragOverIsland = state.isDragOverIsland || holdProgressProvider() > 0.18f,
                                        isLowBatteryWarning = state.isLowBatteryWarning,
                                        dragOffsetXProvider = dragOffsetXProvider,
                                        dragOffsetYProvider = dragOffsetYProvider,
                                        onDisableEye = {
                                            rootScope.launch {
                                                app.settingsRepository.update { it.copy(islandEyeEnabled = false) }
                                            }
                                        }
                                    )
                                }
                            }

                            else -> {
                                // §4-3: Hide compact pill completely during OCR Select Mode so no black bar lingers at top
                                if (shouldHideCompactPillForOcr(state)) {
                                    Spacer(Modifier.size(1.dp))
                                    return@CompositionLocalProvider
                                }
                                val showCompanion = state.mode == IslandMode.SPLIT && state.secondaryActivity != null
                                val splitLayout = remember(
                                    exclusionZone.screenWidthPx,
                                    exclusionZone.density,
                                    exclusionZone.cutoutRectDp.centerX,
                                    compactMetrics.totalWidthDp,
                                    showCompanion,
                                    state.companionCount,
                                    settings.companionPosition
                                ) {
                                    computeConstrainedSplitLayout(
                                        screenWidthDp = exclusionZone.screenWidthPx / exclusionZone.density.coerceAtLeast(1f),
                                        primaryWidthDp = compactMetrics.totalWidthDp,
                                        showCompanion = showCompanion,
                                        companionCount = state.companionCount,
                                        anchorCenterXDp = exclusionZone.cutoutRectDp.centerX,
                                        companionOnLeft = settings.companionPosition == CompanionPosition.LEFT
                                    )
                                }
                                // §2 Single unified entrance Animatable shared by BOTH the metaball shell layer
                                // and the foreground CompactPillView so no frame ever draws an opaque empty bar.
                                val splitPrimaryIsAlert = primaryActivity is IslandActivity.Alert
                                val splitSharedEntranceAlpha = remember(primaryActivity?.id) {
                                    Animatable(if (splitPrimaryIsAlert) 0f else 1f)
                                }
                                LaunchedEffect(primaryActivity?.id) {
                                    if (splitPrimaryIsAlert) {
                                        splitSharedEntranceAlpha.snapTo(0f)
                                        splitSharedEntranceAlpha.animateTo(
                                            targetValue = 1f,
                                            animationSpec = tween(durationMillis = SPLIT_ALERT_ENTRANCE_MS, easing = FastOutSlowInEasing)
                                        )
                                    } else {
                                        splitSharedEntranceAlpha.snapTo(1f)
                                    }
                                }
                                val metaballActive = settings.metaballRenderEffect && showCompanion && !reduceMotion
                                val companionView: @Composable () -> Unit = {
                                    AnimatedVisibility(
                                        visible = showCompanion,
                                        enter = if (effectiveStyle == AnimationStyle.NONE) {
                                            fadeIn(tween(0))
                                        } else {
                                            fadeIn(tween(SPLIT_ALERT_ENTRANCE_MS, easing = FastOutSlowInEasing)) + scaleIn(
                                                animationSpec = tween(SPLIT_ALERT_ENTRANCE_MS, easing = FastOutSlowInEasing),
                                                initialScale = SPLIT_BUBBLE_INITIAL_SCALE
                                            )
                                        },
                                        exit = if (effectiveStyle == AnimationStyle.NONE) {
                                            fadeOut(tween(0))
                                        } else {
                                            fadeOut(MotionTokens.effectsFast(durationScale)) + scaleOut(
                                                animationSpec = MotionTokens.collapseSpec(effectiveStyle, durationScale),
                                                targetScale = SPLIT_BUBBLE_INITIAL_SCALE
                                            )
                                        }
                                    ) {
                                        state.secondaryActivity?.let { secondary ->
                                            SplitSecondaryBubble(
                                                activity = secondary,
                                                companionCount = state.companionCount,
                                                accentColor = activityAccent(secondary, accentColor, musicAccent),
                                                borderColor = pillBorderColor,
                                                effectivePillStyle = effectivePillStyle,
                                                glassDensity = settings.glassDensity,
                                                reduceGlass = settings.reduceGlass,
                                                solidFallback = settings.solidFallback,
                                                crossWindowBlurActive = crossWindowBlurSupported,
                                                sizeDp = splitLayout.companionSizeDp,
                                                onClick = {
                                                    onRequestHaptic()
                                                    app.islandController.swapPrimaryAndSecondary()
                                                }
                                            )
                                        }
                                    }
                                }

                                // §1 Split metaball layer: RenderEffect applies ONLY to background pill shells,
                                // NEVER to foreground text, timer digits, or icons.
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .widthIn(max = splitLayout.maxAllowedRowWidthDp.dp)
                                        .clipToBounds()
                                        .offset {
                                            IntOffset(
                                                (splitLayout.rowOffsetXDp * densityPx).roundToInt(),
                                                (morphPosYDpState.value * densityPx).roundToInt()
                                            )
                                        }
                                        .onGloballyPositioned { coords ->
                                            val b = coords.boundsInWindow()
                                            val rect = android.graphics.Rect(
                                                b.left.roundToInt(),
                                                b.top.roundToInt(),
                                                b.right.roundToInt(),
                                                b.bottom.roundToInt()
                                            )
                                            if (showCompanion) {
                                                android.util.Log.d(
                                                    "SplitBounds",
                                                    "base=${compactMetrics.totalWidthDp}dp clamped=${splitLayout.clampedPrimaryWidthDp}dp " +
                                                        "gap=${splitLayout.gapDp}dp bubble=${splitLayout.companionSizeDp}dp " +
                                                        "rowOffsetX=${splitLayout.rowOffsetXDp}dp " +
                                                        "maxRow=${splitLayout.maxAllowedRowWidthDp}dp anchorX=${exclusionZone.cutoutRectDp.centerX}dp " +
                                                        "floatRight=${String.format(Locale.US, "%.2f", b.right)}px " +
                                                        "drawn=[${rect.left},${rect.right}] (${rect.width()}px)"
                                                )
                                            }
                                            onDrawnPillBoundsChanged(rect)
                                        }
                                        .graphicsLayer {
                                            val pull = pullDownProgressProvider()
                                            val hold = holdProgressProvider()
                                            val dx = dragOffsetXProvider()
                                            val dy = dragOffsetYProvider()
                                            val downFrac = (dy.coerceAtLeast(0f) / 42f).coerceIn(0f, 1f)
                                            val boost = pressScaleState.value * (1f + pull * 0.14f + hold * 0.13f)
                                            transformOrigin = TransformOrigin(0.5f, 0f)
                                            scaleX = boost
                                            scaleY = boost * (1f + downFrac * 0.10f)
                                            translationX = dx * densityPx
                                            translationY = pull * 22f + (if (dy < 0f) dy * densityPx * 0.6f else 0f)
                                            rotationZ = (dx / 28f).coerceIn(-1f, 1f) * 1.4f
                                        }
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null
                                        ) {
                                            onRequestHaptic()
                                            app.islandController.openFromPill(settings.twoStageOpen)
                                        }
                                ) {
                                    // Background-only shell layer with metaball RenderEffect (clipped inside status-bar clearance)
                                    // Shares splitSharedEntranceAlpha with the foreground content layer so both enter in lockstep.
                                    if (metaballActive) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(splitLayout.gapDp.dp),
                                            modifier = Modifier
                                                .widthIn(max = splitLayout.maxAllowedRowWidthDp.dp)
                                                .clipToBounds()
                                                .graphicsLayer { alpha = splitSharedEntranceAlpha.value }
                                                .metaballParentLayer(true)
                                                .testTag("split_metaball_shell_layer")
                                        ) {
                                            val shellColor = if (effectivePillStyle == PillStyle.BLACK) {
                                                Color.Black
                                            } else {
                                                Color(0xD80A0C12)
                                            }
                                            if (settings.companionPosition == CompanionPosition.LEFT) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(splitLayout.companionSizeDp.dp)
                                                        .clip(CircleShape)
                                                        .background(shellColor)
                                                )
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .width(splitLayout.clampedPrimaryWidthDp.dp)
                                                    .height(compactMetrics.pillHeightDp.dp)
                                                    .clip(CircleShape)
                                                    .background(shellColor)
                                            )
                                            if (settings.companionPosition == CompanionPosition.RIGHT) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(splitLayout.companionSizeDp.dp)
                                                        .clip(CircleShape)
                                                        .background(shellColor)
                                                )
                                            }
                                        }
                                    }

                                    // Foreground crisp content layer — ZERO RenderEffect / ZERO blur, clamped & clipped inside clearance
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(splitLayout.gapDp.dp),
                                        modifier = Modifier
                                            .then(
                                                if (showCompanion) {
                                                    Modifier.width(splitLayout.totalRowWidthDp.dp)
                                                } else {
                                                    Modifier.widthIn(max = splitLayout.maxAllowedRowWidthDp.dp)
                                                }
                                            )
                                            .clipToBounds()
                                            .testTag("split_content_layer")
                                    ) {
                                        if (settings.companionPosition == CompanionPosition.LEFT) {
                                            companionView()
                                        }
                                        Box(
                                            modifier = if (showCompanion) {
                                                Modifier
                                                    .width(splitLayout.clampedPrimaryWidthDp.dp)
                                                    .clipToBounds()
                                            } else {
                                                Modifier
                                            }
                                        ) {
                                            CompactPillView(
                                                state = state,
                                                settings = settings,
                                                exclusionZone = exclusionZone,
                                                accentColor = effectiveAccentColor,
                                                musicAccent = musicAccent,
                                                isPlaying = mediaState.isPlaying,
                                                albumArt = mediaState.albumArt,
                                                effectivePillStyle = effectivePillStyle,
                                                crossWindowBlurSupported = crossWindowBlurSupported,
                                                forcedWidthDp = if (showCompanion || state.mode == IslandMode.SPLIT) splitLayout.clampedPrimaryWidthDp else null,
                                                externalEntranceAlphaProvider = { splitSharedEntranceAlpha.value },
                                                onCopyOtp = { code ->
                                                    onRequestHaptic()
                                                    app.clipboardMonitor.copySensitiveOtp(code)
                                                    app.soundManager.playCopy()
                                                    app.islandController.showTransientBanner("OTP copied · clears in 60s")
                                                },
                                                onApproveAction = { act, action ->
                                                    onRequestHaptic()
                                                    val res = NotificationActionBridge.executeAction(action)
                                                    app.islandController.showTransientBanner(
                                                        if (res.success) "✓ Approved" else "Open app to act"
                                                    )
                                                    if (res.success) {
                                                        app.islandController.dismissNotificationById(act.id)
                                                        app.islandController.collapse()
                                                    }
                                                },
                                                onDenyAction = { act, action ->
                                                    onRequestHaptic()
                                                    val res = NotificationActionBridge.executeAction(action)
                                                    app.islandController.showTransientBanner(
                                                        if (res.success) "✕ Denied" else "Open app to act"
                                                    )
                                                    if (res.success) {
                                                        app.islandController.dismissNotificationById(act.id)
                                                        app.islandController.collapse()
                                                    }
                                                }
                                            )
                                        }
                                        if (settings.companionPosition == CompanionPosition.RIGHT) {
                                            companionView()
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Privacy Dots indicator (Camera green / Mic orange / Location blue) beside collapsed pill
        if (settings.privacyDotsEnabled &&
            state.privacyIndicator.anyActive &&
            (state.mode == IslandMode.IDLE || state.mode == IslandMode.COMPACT || state.mode == IslandMode.SPLIT) &&
            !exclusionZone.isLandscape
        ) {
            val activeHalfW = when (state.mode) {
                IslandMode.IDLE -> idleWidthDp / 2f
                IslandMode.SPLIT -> (compactMetrics.totalWidthDp + 44f) / 2f
                else -> compactMetrics.totalWidthDp / 2f
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .align(anchorAlign)
                    .offset(x = anchorOffsetX - (activeHalfW + 18f).dp, y = (anchorOffsetY + 11.dp))
                    .testTag("privacy_dots_row")
            ) {
                if (state.privacyIndicator.cameraActive) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(IslandColors.PrivacyCameraGreen))
                }
                if (state.privacyIndicator.micActive) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(IslandColors.PrivacyMicOrange))
                }
                if (state.privacyIndicator.locationActive) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(IslandColors.PrivacyLocBlue))
                }
            }
        }

        // §6 Tilt-to-Rotate Horizontal Bar (clear of cutout, suppressed during OTP & landscape)
        AnimatedVisibility(
            visible = settings.autoRotateButtonEnabled &&
                state.tiltRotateUi.visible &&
                !state.hasActiveVisibleOtp &&
                !state.isLandscapeHidden &&
                !exclusionZone.isLandscape,
            enter = fadeIn(tween(160)) + slideInVertically(tween(200)) { -it / 2 },
            exit = fadeOut(tween(120)) + slideOutVertically(tween(140)) { -it / 2 },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = (exclusionZone.holeBottomPlusMarginDp + 8f).dp)
        ) {
            val canWriteSys = remember(state.tiltRotateUi.visible) { app.tiltRotateMonitor.canWriteSettings() }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .widthIn(min = 176.dp, max = 260.dp)
                    .minimumInteractiveComponentSize()
                    .islandGlassChrome(
                        shape = RoundedCornerShape(20.dp),
                        pillStyle = effectivePillStyle,
                        glassDensity = settings.glassDensity,
                        reduceGlass = settings.reduceGlass,
                        solidFallback = settings.solidFallback,
                        accentColor = IslandColors.AccentCyan,
                        isHighlighted = state.tiltRotateUi.isLockedLandscape,
                        backdrop = LocalAppBackdrop.current,
                        crossWindowBlurActive = crossWindowBlurSupported
                    )
                    .clickable {
                        onRequestHaptic()
                        app.soundManager.playTap()
                        app.tiltRotateMonitor.onRotateChipTapped()
                    }
                    .padding(horizontal = 16.dp, vertical = 9.dp)
                    .debugCameraDeadZoneGuard(exclusionZone, "tilt_rotate_chip")
                    .testTag("tilt_rotate_chip")
            ) {
                Icon(
                    imageVector = if (state.tiltRotateUi.isLockedLandscape) Icons.Filled.Lock else Icons.Filled.ScreenRotation,
                    contentDescription = if (state.tiltRotateUi.isLockedLandscape) "Unlock rotation" else "Rotate screen",
                    tint = IslandColors.AccentCyan,
                    modifier = Modifier.size(18.dp)
                )
                Column(verticalArrangement = Arrangement.Center) {
                    Text(
                        text = when {
                            state.tiltRotateUi.isLockedLandscape -> "Unlock rotation"
                            state.tiltRotateUi.isRotatingAwaitingLock -> "Lock rotation"
                            else -> "Rotate"
                        },
                        color = Color.White,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                    Text(
                        text = if (canWriteSys) "Toggles system auto-rotate" else "Rotates this app only",
                        color = Color.White.copy(alpha = 0.68f),
                        fontSize = 10.sp,
                        maxLines = 1
                    )
                }
            }
        }

        if (state.isFlashlightCardOpen) {
            FlashlightBeamOverlayCard(
                app = app,
                accentColor = accentColor,
                onDismiss = { app.islandController.setFlashlightCardOpen(false) }
            )
        }

        val ocrSel = state.ocrSelection
        if (ocrSel != null) {
            OcrSelectionOverlay(
                selection = ocrSel,
                onUpdateRange = { s, e, h, ax, ay ->
                    app.islandController.updateOcrRange(s, e, h, ax, ay)
                },
                onFinishDrag = { app.islandController.finishOcrHandleDrag() },
                onSelectAll = { app.islandController.selectAllOcrTokens() },
                onCopy = { selected ->
                    app.soundManager.playCopy()
                    app.clipboardMonitor.copyToClipboard(selected)
                    OcrBitmapHolder.clear()
                    app.islandController.dismissOcrSelection()
                    app.islandController.upsertActivity(
                        IslandActivity.Alert(
                            id = "ocr_copied_${System.currentTimeMillis()}",
                            kind = AlertKind.OCR_COPIED,
                            title = "Copied text",
                            subtitle = selected.take(56)
                        ),
                        autoShowCompact = true,
                        autoDismissMs = 2000L
                    )
                },
                onShare = {},
                onDismiss = {
                    OcrBitmapHolder.clear()
                    app.islandController.dismissOcrSelection()
                },
                onHapticTick = onRequestHaptic
            )
        }

        // Floating Liquid Glass Permission Approval Prompt
        val approval = state.approvalPrompt
        AnimatedVisibility(
            visible = approval != null,
            enter = fadeIn(tween(160)) + scaleIn(initialScale = 0.94f),
            exit = fadeOut(tween(120)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = (cardTopClearanceDp + 6f).dp, start = 16.dp, end = 16.dp)
        ) {
            if (approval != null) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .widthIn(max = fullTargetWidthDp.dp)
                        .fillMaxWidth()
                        .islandGlassChrome(
                            shape = RoundedCornerShape(24.dp),
                            pillStyle = effectivePillStyle,
                            glassDensity = settings.glassDensity,
                            reduceGlass = settings.reduceGlass,
                            solidFallback = settings.solidFallback,
                            accentColor = accentColor,
                            isHighlighted = true,
                            backdrop = LocalAppBackdrop.current,
                            crossWindowBlurActive = crossWindowBlurSupported
                        )
                        .padding(16.dp)
                        .testTag("floating_approval_prompt")
                ) {
                    Text(approval.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text(approval.reason, color = Color.White.copy(alpha = 0.78f), fontSize = 13.sp, lineHeight = 18.sp)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .height(40.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.12f))
                                .clickable {
                                    onRequestHaptic()
                                    app.islandController.dismissApprovalPrompt()
                                }
                                .padding(horizontal = 16.dp)
                        ) {
                            Text("Later", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                        }
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .height(40.dp)
                                .clip(CircleShape)
                                .background(accentColor)
                                .clickable {
                                    onRequestHaptic()
                                    val intent = when (approval.permissionKey) {
                                        "overlay" -> Intent(
                                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                            Uri.parse("package:${context.packageName}")
                                        )
                                        "notification_listener" -> Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                                        "accessibility" -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                                        else -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                                    }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    runCatching { context.startActivity(intent) }
                                    app.islandController.dismissApprovalPrompt()
                                }
                                .padding(horizontal = 18.dp)
                        ) {
                            Text(approval.actionLabel, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        val activeStatusBanner = state.statusBanner ?: state.tiltRotateUi.statusMessage
        AnimatedVisibility(
            visible = activeStatusBanner != null,
            enter = fadeIn(tween(140)),
            exit = fadeOut(tween(120)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = (exclusionZone.holeBottomPlusMarginDp + 16f).dp)
        ) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(IslandColors.ObsidianCard)
                    .border(1.dp, effectiveAccentColor.copy(alpha = 0.65f), CircleShape)
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            ) {
                Text(
                    text = activeStatusBanner.orEmpty(),
                    color = IslandColors.TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }
    }
}

private fun activityAccent(
    activity: IslandActivity,
    defaultAccent: Color,
    musicAccent: Color
): Color = when (activity) {
    is IslandActivity.Timer -> defaultAccent
    is IslandActivity.Charging -> IslandColors.AccentGreen
    is IslandActivity.Music -> musicAccent
    is IslandActivity.VoiceRecording, is IslandActivity.ScreenRecording -> IslandColors.AccentRed
    is IslandActivity.DownloadProgress -> IslandColors.AccentCyan
    is IslandActivity.Volume -> if (activity.isMuted) IslandColors.AccentRed else IslandColors.AccentCyan
    is IslandActivity.CalendarEvent -> IslandColors.AccentCyan
    is IslandActivity.NotificationPreview -> activity.iconAccentArgb?.let { Color(it) } ?: defaultAccent
    is IslandActivity.Alert -> when (activity.kind) {
        AlertKind.LOW_BATTERY -> IslandColors.AccentRed
        AlertKind.EARBUDS_BATTERY, AlertKind.BLUETOOTH_CONNECTED -> IslandColors.AccentCyan
        AlertKind.RINGER_MODE -> IslandColors.AccentAmber
        AlertKind.FOCUS_CYCLE_DONE -> IslandColors.AccentGreen
        else -> defaultAccent
    }
}

/**
 * WhenIdleMode: CAMERA_ONLY / INFO_PILL (dual symmetric 88dp slots supporting all 12 widgets) / HIDDEN.
 */
@Composable
fun IdlePillView(
    settings: IslandSettings,
    state: IslandState = IslandState(),
    exclusionZone: ExclusionZone = DeadZoneGeometry.fromSyntheticHole(settings.cutoutWidthDp, settings.cutoutHeightDp),
    accentColor: Color,
    isCalibrationPreview: Boolean,
    isDragOverIsland: Boolean,
    isLowBatteryWarning: Boolean,
    dragOffsetXProvider: () -> Float = { 0f },
    dragOffsetYProvider: () -> Float = { 0f },
    onDisableEye: () -> Unit = {}
) {
    if (settings.whenIdleMode == WhenIdleMode.HIDDEN && !isCalibrationPreview && !isDragOverIsland) {
        return
    }

    val holeW = exclusionZone.holeWidthDp.coerceAtLeast(settings.cutoutWidthDp)
    val holeH = exclusionZone.holeHeightDp.coerceAtLeast(settings.cutoutHeightDp)
    val ringBorderColor = when {
        isCalibrationPreview -> IslandColors.AccentRed
        isDragOverIsland -> accentColor
        isLowBatteryWarning -> IslandColors.AccentRed.copy(alpha = 0.78f)
        else -> Color.White.copy(alpha = 0.24f)
    }
    val strokeWidth = if (isDragOverIsland || isCalibrationPreview || isLowBatteryWarning) 2.dp else 1.dp

    if (settings.whenIdleMode == WhenIdleMode.INFO_PILL && !isCalibrationPreview) {
        val screenWidthDp = (exclusionZone.screenWidthPx / exclusionZone.density.coerceAtLeast(1f)).coerceAtLeast(320f)
        val baseInfoMetrics = DeadZoneGeometry.compactSlotMetrics(
            holeWidthDp = holeW,
            holeHeightDp = holeH,
            isLandscape = exclusionZone.isLandscape,
            slotWidthDp = settings.pillSizePreset.slotWidthDp
        )
        val metrics = DeadZoneGeometry.applyCustomPillLength(
            base = baseInfoMetrics,
            customPillLengthDp = settings.pillLengthDp,
            screenWidthDp = screenWidthDp,
            holeWidthDp = holeW
        )
        var minuteTick by remember { mutableLongStateOf(System.currentTimeMillis()) }
        LaunchedEffect(Unit) {
            while (isActive) {
                minuteTick = System.currentTimeMillis()
                delay(20_000L)
            }
        }
        val effectivePillStyle = if (settings.solidFallback) PillStyle.BLACK else settings.pillStyle
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .height(metrics.pillHeightDp.dp)
                .islandGlassChrome(
                    shape = CircleShape,
                    pillStyle = effectivePillStyle,
                    glassDensity = settings.glassDensity,
                    reduceGlass = settings.reduceGlass,
                    solidFallback = settings.solidFallback,
                    accentColor = accentColor,
                    isHighlighted = isDragOverIsland || isLowBatteryWarning,
                    backdrop = LocalAppBackdrop.current
                )
                .padding(horizontal = metrics.outerPadDp.dp)
                .testTag("idle_info_pill")
        ) {
            Box(
                modifier = Modifier
                    .width(metrics.leftSlotDp.dp)
                    .debugCameraDeadZoneGuard(exclusionZone, "idle_left"),
                contentAlignment = Alignment.CenterStart
            ) {
                IdleWidgetSlot(
                    type = settings.idleLeftWidget,
                    state = state,
                    nowMs = minuteTick,
                    accentColor = accentColor,
                    isLowBattery = isLowBatteryWarning
                )
            }
            Spacer(Modifier.width(metrics.centerSpacerDp.dp))
            Box(
                modifier = Modifier
                    .width(metrics.rightSlotDp.dp)
                    .debugCameraDeadZoneGuard(exclusionZone, "idle_right"),
                contentAlignment = Alignment.CenterEnd
            ) {
                IdleWidgetSlot(
                    type = settings.idleRightWidget,
                    state = state,
                    nowMs = minuteTick,
                    accentColor = accentColor,
                    isLowBattery = isLowBatteryWarning
                )
            }
        }
        return
    }

    val idleMetrics = remember(holeW, holeH, settings.appleWidthIdlePill, settings.idleRingDiameterDp) {
        DeadZoneGeometry.idleCameraPillMetrics(
            holeWidthDp = holeW,
            holeHeightDp = holeH,
            appleWidth = settings.appleWidthIdlePill,
            ringDiameterDp = settings.idleRingDiameterDp
        )
    }
    val hasExplicitBorder = isCalibrationPreview || isDragOverIsland
    val idleBorder = when {
        isCalibrationPreview -> IslandColors.AccentRed.copy(alpha = 0.90f)
        isDragOverIsland -> accentColor
        else -> resolveIdleRingColor(settings)
    }
    val energyRingColor = remember(settings.idleRingOn, settings.idleRingColorArgb) {
        resolveIdleRingColor(settings)
    }
    // §7-8 Live moments on top of CAMERA_ONLY (transient only while charging / low <20% / earbuds connected)
    val liveMoment = remember(state.isBatteryCharging, state.batteryLevelPercent, state.earbudsBatteryPercent, isCalibrationPreview) {
        if (isCalibrationPreview || settings.whenIdleMode != WhenIdleMode.CAMERA_ONLY) null
        else resolveIdleLiveMomentLabel(state)
    }

    // Idle CAMERA_ONLY state: ring stays strictly anchored on camera cutout (§9-b);
    // only a partial arc segment stretches elastically toward any drag (§9-c).
    val idleShape = RoundedCornerShape(idleMetrics.cornerRadiusDp.dp)
    Box(contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .width(idleMetrics.widthDp.dp)
                .height(idleMetrics.heightDp.dp)
                .clip(idleShape)
                .then(
                    if (settings.appleWidthIdlePill) {
                        Modifier.background(IslandColors.PillBlack)
                    } else {
                        Modifier
                    }
                )
                .drawBehind {
                    when {
                        hasExplicitBorder -> {
                            val strokeW = 1.6.dp.toPx()
                            val inset = strokeW * 0.55f
                            drawOval(
                                color = idleBorder,
                                topLeft = Offset(inset, inset),
                                size = Size((size.width - inset * 2f).coerceAtLeast(1f), (size.height - inset * 2f).coerceAtLeast(1f)),
                                style = Stroke(width = strokeW)
                            )
                        }
                        settings.energyRingEnabled -> {
                            val strokeW = 2.dp.toPx()
                            val inset = strokeW * 0.65f
                            val ringAlpha = if (settings.idleRingOn) 0.94f else 1.0f
                            val ovalSize = Size(
                                (size.width - inset * 2f).coerceAtLeast(1f),
                                (size.height - inset * 2f).coerceAtLeast(1f)
                            )
                            drawOval(
                                color = energyRingColor.copy(alpha = ringAlpha),
                                topLeft = Offset(inset, inset),
                                size = ovalSize,
                                style = Stroke(width = strokeW)
                            )
                            // §9-c Elastic partial arc stretching toward the drag vector
                            val dx = dragOffsetXProvider()
                            val dy = dragOffsetYProvider()
                            val (startAngle, stretchDp) = computeRingArcStretch(dx, dy)
                            if (stretchDp > 0.25f) {
                                val stretchPx = stretchDp.dp.toPx()
                                val rad = Math.toRadians((startAngle + 36f).toDouble())
                                val ox = (kotlin.math.cos(rad) * stretchPx).toFloat()
                                val oy = (kotlin.math.sin(rad) * stretchPx).toFloat()
                                drawArc(
                                    color = energyRingColor.copy(alpha = 0.96f),
                                    startAngle = startAngle,
                                    sweepAngle = 72f,
                                    useCenter = false,
                                    topLeft = Offset(inset + ox, inset + oy),
                                    size = ovalSize,
                                    style = Stroke(width = (strokeW * 1.15f), cap = StrokeCap.Round)
                                )
                            }
                        }
                    }
                }
                .testTag("idle_camera_ring")
        )

        // §7-8 Live moment chip (only while charging / low battery <20% / earbuds connected — zero text at rest)
        if (liveMoment != null && !exclusionZone.isLandscape) {
            val (momentText, momentColor) = liveMoment
            Box(
                modifier = Modifier
                    .offset(x = ((idleMetrics.widthDp * 0.5f) + 28f).dp)
                    .clip(CircleShape)
                    .background(Color(0xD80A0C12))
                    .border(0.75.dp, momentColor.copy(alpha = 0.65f), CircleShape)
                    .padding(horizontal = 6.dp, vertical = 2.dp)
                    .testTag("idle_live_moment_chip")
            ) {
                Text(
                    text = momentText,
                    style = TextStyle(
                        color = momentColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFeatureSettings = "tnum"
                    ),
                    maxLines = 1
                )
            }
        }

        // §11 Removable Island Eye: emitted ONLY when enabled + purely IDLE + no queued activity
        if (shouldShowIslandEye(settings, state)) {
            IslandEyeView(
                reducedMotion = settings.reducedMotion,
                offsetXDp = (idleMetrics.widthDp * 0.5f) + 12f,
                onLongPressDisable = onDisableEye
            )
        }
    }
}

@Composable
private fun IdleWidgetSlot(
    type: IdleWidgetType,
    state: IslandState,
    nowMs: Long,
    accentColor: Color,
    isLowBattery: Boolean
) {
    val context = LocalContext.current
    val timeText = remember(nowMs) { SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(nowMs)) }
    val dateText = remember(nowMs) { SimpleDateFormat("EEE d", Locale.getDefault()).format(Date(nowMs)) }

    when (type) {
        IdleWidgetType.NONE -> Spacer(Modifier.width(8.dp))
        IdleWidgetType.TIME, IdleWidgetType.CLOCK -> Text(
            text = timeText,
            style = TextStyle(color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
            maxLines = 1
        )
        IdleWidgetType.DATE -> Text(
            text = dateText,
            color = IslandColors.TextSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
        IdleWidgetType.BATTERY -> Text(
            text = "${state.batteryLevelPercent}%",
            color = if (isLowBattery) IslandColors.AccentRed else IslandColors.AccentGreen,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
        IdleWidgetType.BATTERY_RING -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val frac = (state.batteryLevelPercent / 100f).coerceIn(0.05f, 1f)
            val color = if (isLowBattery) IslandColors.AccentRed else IslandColors.AccentGreen
            Canvas(modifier = Modifier.size(12.dp)) {
                drawArc(color = Color.White.copy(alpha = 0.2f), startAngle = -90f, sweepAngle = 360f, useCenter = false, style = Stroke(2.dp.toPx()))
                drawArc(color = color, startAngle = -90f, sweepAngle = 360f * frac, useCenter = false, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
            }
            Text("${state.batteryLevelPercent}%", color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
        IdleWidgetType.NEXT_ALARM -> {
            val nextAlarm = remember(nowMs) {
                val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager
                val trigger = runCatching { am?.nextAlarmClock?.triggerTime }.getOrNull()
                if (trigger != null && trigger > 0L) SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(trigger)) else "--:--"
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Icon(Icons.Filled.Alarm, contentDescription = "Next alarm", tint = accentColor, modifier = Modifier.size(12.dp))
                Text(nextAlarm, color = Color.White, fontSize = 11.sp, maxLines = 1)
            }
        }
        IdleWidgetType.UNREAD_COUNT -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Icon(Icons.Filled.Notifications, contentDescription = "Unread", tint = accentColor, modifier = Modifier.size(12.dp))
            Text("${state.notificationsHistory.size}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
        IdleWidgetType.DND_STATUS -> {
            val isDndOn = remember(nowMs) {
                runCatching {
                    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    val filter = nm?.currentInterruptionFilter
                    filter != null && filter != NotificationManager.INTERRUPTION_FILTER_ALL
                }.getOrDefault(false)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Icon(
                    Icons.Filled.DoNotDisturbOn,
                    contentDescription = "Do Not Disturb",
                    tint = if (isDndOn) IslandColors.AccentAmber else IslandColors.TextSecondary,
                    modifier = Modifier.size(12.dp)
                )
                Text(
                    text = if (isDndOn) "DND" else "Ring",
                    color = if (isDndOn) IslandColors.AccentAmber else Color.White,
                    fontSize = 11.sp,
                    maxLines = 1
                )
            }
        }
        IdleWidgetType.NET_SPEED -> {
            var prevBytes by remember { mutableLongStateOf(TrafficStats.getTotalRxBytes().coerceAtLeast(0L)) }
            val speedLabel = remember(nowMs) {
                val cur = TrafficStats.getTotalRxBytes().coerceAtLeast(0L)
                val kbps = ((cur - prevBytes).coerceAtLeast(0L) / 20_480L).toInt()
                prevBytes = cur
                "${kbps}K/s"
            }
            Text(speedLabel, color = accentColor, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1)
        }
        IdleWidgetType.SEARCH_SHORTCUT -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Icon(Icons.Filled.Search, contentDescription = "Search", tint = accentColor, modifier = Modifier.size(12.dp))
            Text("Search", color = IslandColors.TextSecondary, fontSize = 11.sp, maxLines = 1)
        }
        IdleWidgetType.QUICK_NOTE -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Icon(Icons.Filled.Edit, contentDescription = "Quick note", tint = IslandColors.AccentLime, modifier = Modifier.size(12.dp))
            Text("Note", color = IslandColors.TextSecondary, fontSize = 11.sp, maxLines = 1)
        }
    }
}

@Composable
fun CompactPillView(
    state: IslandState,
    settings: IslandSettings,
    exclusionZone: ExclusionZone = DeadZoneGeometry.fromSyntheticHole(settings.cutoutWidthDp, settings.cutoutHeightDp),
    accentColor: Color,
    musicAccent: Color = accentColor,
    isPlaying: Boolean = false,
    albumArt: Bitmap? = null,
    effectivePillStyle: PillStyle = if (settings.solidFallback) PillStyle.BLACK else settings.pillStyle,
    crossWindowBlurSupported: Boolean = false,
    forcedWidthDp: Float? = null,
    externalEntranceAlphaProvider: (() -> Float)? = null,
    onCopyOtp: (String) -> Unit = {},
    onApproveAction: (IslandActivity.NotificationPreview, NotificationActionItem) -> Unit = { _, _ -> },
    onDenyAction: (IslandActivity.NotificationPreview, NotificationActionItem) -> Unit = { _, _ -> }
) {
    val activity = state.primaryActivity
    val hideTextOnLock = state.isDeviceLocked && settings.lockScreenPreset == LockScreenPreset.PRIVACY_HIDE_TEXT
    val holeW = exclusionZone.holeWidthDp.coerceAtLeast(settings.cutoutWidthDp)
    val holeH = exclusionZone.holeHeightDp.coerceAtLeast(settings.cutoutHeightDp)
    val screenWidthDp = (exclusionZone.screenWidthPx / exclusionZone.density.coerceAtLeast(1f)).coerceAtLeast(320f)
    val baseMetrics = DeadZoneGeometry.resolveCompactPillMetrics(
        primaryActivity = activity,
        holeWidthDp = holeW,
        holeHeightDp = holeH,
        isLandscape = exclusionZone.isLandscape,
        slotWidthDp = settings.pillSizePreset.slotWidthDp,
        customPillLengthDp = settings.pillLengthDp,
        screenWidthDp = screenWidthDp,
        exemptMusicFromCustomLength = true
    )
    val metrics = if (forcedWidthDp != null && !baseMetrics.isVerticalLandscape) {
        val targetW = forcedWidthDp.coerceAtMost(baseMetrics.totalWidthDp)
        val slot = ((targetW - baseMetrics.centerSpacerDp - baseMetrics.outerPadDp * 2f) / 2f).coerceAtLeast(24f)
        baseMetrics.copy(
            leftSlotDp = slot,
            rightSlotDp = slot,
            totalWidthDp = targetW
        )
    } else {
        baseMetrics
    }
    val context = LocalContext.current

    val notifAppIcon: Bitmap? = remember(activity) {
        val pkg = (activity as? IslandActivity.NotificationPreview)?.packageName ?: return@remember null
        runCatching {
            context.packageManager.getApplicationIcon(pkg).toBitmap(width = 48, height = 48)
        }.getOrNull()
    }

    val isLowBattery = (activity is IslandActivity.Alert && activity.kind == AlertKind.LOW_BATTERY) ||
        (state.isLowBatteryWarning && activity is IslandActivity.Charging)

    val isAlert = activity is IslandActivity.Alert
    val isBluetoothConnect = activity is IslandActivity.Alert && activity.kind == AlertKind.BLUETOOTH_CONNECTED

    // Per-feature signature animations (§4-2, §5, §8-4):
    // - Generic Alert: critically-damped pop from scale 0.94 + fade, zero overshoot, zero wobble
    // - Bluetooth Connect: dramatic bloom with soft overshoot & brief pill widen
    // - Music: crisp stretch-X lead
    // - Charging: one-shot energy sweep
    val entranceScale = remember(activity?.id) {
        Animatable(
            when {
                isBluetoothConnect -> 0.84f
                isAlert -> 0.94f
                else -> 1f
            }
        )
    }
    val entranceAlpha = remember(activity?.id) { Animatable(if (isAlert) 0f else 1f) }
    val musicScaleX = remember(activity?.id) {
        Animatable(
            when {
                isBluetoothConnect -> 1.10f
                activity is IslandActivity.Music -> 0.90f
                else -> 1f
            }
        )
    }
    val chargeSweepFrac = remember(activity?.id) { Animatable(if (activity is IslandActivity.Charging) 0f else 1f) }
    LaunchedEffect(activity?.id) {
        if (isBluetoothConnect) {
            entranceScale.snapTo(0.84f)
            entranceAlpha.snapTo(0f)
            musicScaleX.snapTo(1.10f)
            launch { entranceScale.animateTo(1f, animationSpec = MotionTokens.bluetoothBloomSpec()) }
            launch { entranceAlpha.animateTo(1f, animationSpec = tween(durationMillis = 160)) }
            launch { musicScaleX.animateTo(1f, animationSpec = MotionTokens.bluetoothBloomSpec()) }
        } else if (isAlert) {
            entranceScale.snapTo(0.94f)
            entranceAlpha.snapTo(0f)
            musicScaleX.snapTo(1f)
            launch { entranceScale.animateTo(1f, animationSpec = MotionTokens.alertEntranceSpec()) }
            launch { entranceAlpha.animateTo(1f, animationSpec = tween(durationMillis = 150, easing = FastOutSlowInEasing)) }
        } else if (activity is IslandActivity.Music) {
            entranceScale.snapTo(1f)
            entranceAlpha.snapTo(1f)
            musicScaleX.snapTo(0.90f)
            musicScaleX.animateTo(1f, animationSpec = MotionTokens.musicCompactEntranceSpec())
        } else {
            entranceScale.snapTo(1f)
            entranceAlpha.snapTo(1f)
            musicScaleX.snapTo(1f)
        }
        if (activity is IslandActivity.Charging) {
            chargeSweepFrac.snapTo(0f)
            chargeSweepFrac.animateTo(1f, animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing))
        }
    }

    // §4-1: Alerts render on a clean, solid legible surface (never frosted dark blur over bright status bar)
    val effectiveCompactSolid = settings.solidFallback || isAlert
    val pillModifier = Modifier
        .graphicsLayer {
            scaleX = musicScaleX.value * entranceScale.value
            scaleY = entranceScale.value
            alpha = externalEntranceAlphaProvider?.invoke() ?: entranceAlpha.value
        }
        .drawBehind {
            if (activity is IslandActivity.Charging && chargeSweepFrac.value in 0.01f..0.98f) {
                val sweepX = size.width * chargeSweepFrac.value
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        colors = listOf(
                            Color.Transparent,
                            IslandColors.AccentGreen.copy(alpha = 0.28f),
                            Color.Transparent
                        ),
                        startX = (sweepX - size.width * 0.28f).coerceAtLeast(0f),
                        endX = (sweepX + size.width * 0.12f).coerceAtLeast(1f)
                    ),
                    cornerRadius = CornerRadius(size.height / 2f, size.height / 2f)
                )
            }
        }
        .islandGlassChrome(
            shape = CircleShape,
            pillStyle = if (isAlert) PillStyle.BLACK else effectivePillStyle,
            glassDensity = settings.glassDensity,
            reduceGlass = settings.reduceGlass,
            solidFallback = effectiveCompactSolid,
            accentColor = when {
                isLowBattery -> IslandColors.AccentRed
                isBluetoothConnect -> IslandColors.AccentCyan
                else -> accentColor
            },
            isHighlighted = state.isDragOverIsland || state.isCalibrationPreview || isLowBattery || isBluetoothConnect,
            backdrop = LocalAppBackdrop.current,
            crossWindowBlurActive = if (isAlert) false else crossWindowBlurSupported,
            isCompactDwell = !isAlert
        )

    if (metrics.isVerticalLandscape) {
        // Landscape camera-around vertical pill: top slot (44dp) -> cutout spacer -> bottom slot (44dp)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = pillModifier
                .width(metrics.pillHeightDp.dp)
                .padding(vertical = metrics.outerPadDp.dp)
                .testTag("compact_pill_landscape")
        ) {
            Box(
                modifier = Modifier
                    .height(metrics.leftSlotDp.dp)
                    .debugCameraDeadZoneGuard(exclusionZone, "compact_top"),
                contentAlignment = Alignment.Center
            ) {
                CompactLeftGlyph(
                    activity = activity,
                    albumArt = albumArt,
                    notifAppIcon = notifAppIcon,
                    accentColor = accentColor,
                    musicAccent = musicAccent,
                    isLowBattery = isLowBattery
                )
            }
            Spacer(Modifier.height(metrics.centerSpacerDp.dp))
            Box(
                modifier = Modifier
                    .height(metrics.rightSlotDp.dp)
                    .debugCameraDeadZoneGuard(exclusionZone, "compact_bottom"),
                contentAlignment = Alignment.Center
            ) {
                when (activity) {
                    is IslandActivity.Timer -> Text(
                        text = TimerEngine.formatDuration(activity.remainingMs),
                        color = accentColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                    is IslandActivity.Charging -> Text(
                        text = "${activity.levelPercent}%",
                        color = if (isLowBattery) IslandColors.AccentRed else IslandColors.AccentGreen,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    is IslandActivity.Volume -> Text(
                        text = if (activity.isMuted) "Mute" else "${activity.streamPercent}%",
                        color = if (activity.isMuted) IslandColors.AccentRed else IslandColors.AccentCyan,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    is IslandActivity.CalendarEvent -> Text(
                        text = if (activity.minutesUntilStart <= 0) "Now" else "${activity.minutesUntilStart}m",
                        color = IslandColors.AccentCyan,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                    is IslandActivity.Music -> MusicCompactWaveform(isPlaying = isPlaying, accentColor = musicAccent, positionMs = activity.positionMs)
                    else -> Spacer(Modifier.size(12.dp))
                }
            }
        }
        return
    }

    // Portrait: symmetrical leftSlotDp + centerSpacerDp (holeW+16dp) + rightSlotDp.
    // §0 HARD CAP: Music pill is strictly 180-200 dp (never >210 dp) and displays Album Art + Visualizer ONLY.
    Box(
        modifier = pillModifier
            .width(metrics.totalWidthDp.dp)
            .height(metrics.pillHeightDp.dp)
            .clipToBounds()
            .testTag("compact_pill_portrait")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = metrics.outerPadDp.dp)
        ) {
            Box(
                modifier = Modifier
                    .width(metrics.leftSlotDp.dp)
                    .padding(end = metrics.innerSafetyInsetDp.dp)
                    .debugCameraDeadZoneGuard(exclusionZone, "compact_left"),
                contentAlignment = Alignment.CenterStart
            ) {
                CompactLeftGlyph(
                    activity = activity,
                    albumArt = albumArt,
                    notifAppIcon = notifAppIcon,
                    accentColor = accentColor,
                    musicAccent = musicAccent,
                    isLowBattery = isLowBattery
                )
            }

            Spacer(Modifier.width(metrics.centerSpacerDp.dp))

            Box(
                modifier = Modifier
                    .width(metrics.rightSlotDp.dp)
                    .padding(start = metrics.innerSafetyInsetDp.dp)
                    .debugCameraDeadZoneGuard(exclusionZone, "compact_right"),
                contentAlignment = Alignment.CenterEnd
            ) {
                when (activity) {
                    is IslandActivity.Music -> {
                        // §7-9 COMPACT redesign: compact song title + artist (single line marquee if long) + visualizer within ≤210dp cap
                        val maxSlotW = (metrics.rightSlotDp - metrics.innerSafetyInsetDp).dp
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                            modifier = Modifier
                                .widthIn(max = maxSlotW)
                                .debugCameraDeadZoneGuard(exclusionZone, "music_compact_slot")
                        ) {
                            val labelText = if (!hideTextOnLock) {
                                buildString {
                                    append(activity.title.ifBlank { "Music" })
                                    if (activity.artist.isNotBlank()) {
                                        append(" · ")
                                        append(activity.artist)
                                    }
                                }
                            } else {
                                "Playing"
                            }
                            Text(
                                text = labelText,
                                color = Color.White,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .weight(1f, fill = false)
                                    .basicMarquee(iterations = if (isPlaying) Int.MAX_VALUE else 0)
                            )
                            MusicCompactWaveform(isPlaying = isPlaying, accentColor = musicAccent, positionMs = activity.positionMs)
                        }
                    }
                    is IslandActivity.Timer -> {
                        val secText = TimerEngine.formatDuration(activity.remainingMs)
                        val availSlotDp = (metrics.rightSlotDp - metrics.innerSafetyInsetDp).coerceAtLeast(36f)
                        val timerFontSp = if (availSlotDp < 44f || secText.length > 5) 11.sp else 12.sp
                        AnimatedContent(
                            targetState = secText,
                            transitionSpec = {
                                fadeIn(tween(COMPACT_TIMER_DIGIT_FADE_IN_MS))
                                    .togetherWith(fadeOut(tween(COMPACT_TIMER_DIGIT_FADE_OUT_MS)))
                            },
                            label = "timer_compact_digits"
                        ) { digit ->
                            Text(
                                text = digit,
                                style = TextStyle(
                                    color = accentColor,
                                    fontSize = timerFontSp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFeatureSettings = "tnum"
                                ),
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Visible,
                                modifier = Modifier
                                    .widthIn(min = 36.dp)
                                    .testTag("compact_timer_countdown")
                                    .debugCameraDeadZoneGuard(exclusionZone, "timer_text")
                            )
                        }
                    }
                    is IslandActivity.Charging -> {
                        // §3 P0-3 Glimpse: single live value (e.g. "67% · 18.4W" or "92%") cleanly right of camera
                        val wattsText = activity.wattageWatts?.takeIf { it > 0.5f && activity.levelPercent < 100 }
                            ?.let { " · ${String.format(Locale.US, "%.1fW", it)}" }.orEmpty()
                        val barColor = if (isLowBattery) IslandColors.AccentRed else IslandColors.AccentGreen
                        Text(
                            text = "${activity.levelPercent}%$wattsText",
                            style = TextStyle(
                                color = barColor,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum"
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .widthIn(max = (metrics.rightSlotDp - metrics.innerSafetyInsetDp).dp)
                                .debugCameraDeadZoneGuard(exclusionZone, "charging_text")
                        )
                    }
                    is IslandActivity.NotificationPreview -> {
                        val maxTextW = (metrics.rightSlotDp - metrics.innerSafetyInsetDp).dp
                        val visibleOtp = if (!hideTextOnLock && activity.hasVisibleOtp) activity.otpCode else null
                        if (activity.isOtpRedacted || (hideTextOnLock && !activity.otpCode.isNullOrBlank())) {
                            Column(
                                horizontalAlignment = Alignment.End,
                                verticalArrangement = Arrangement.Center,
                                modifier = Modifier
                                    .widthIn(max = maxTextW)
                                    .debugCameraDeadZoneGuard(exclusionZone, "notif_compact_otp_redacted")
                            ) {
                                Text(
                                    text = "Verification code",
                                    color = IslandColors.TextPrimary,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    lineHeight = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Unlock to view",
                                    color = accentColor,
                                    fontSize = 9.5.sp,
                                    lineHeight = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else if (visibleOtp != null) {
                            val spacedOtp = visibleOtp.chunked(3).joinToString(" ")
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                                modifier = Modifier
                                    .widthIn(max = maxTextW)
                                    .debugCameraDeadZoneGuard(exclusionZone, "notif_compact_otp")
                            ) {
                                Text(
                                    text = spacedOtp,
                                    style = TextStyle(
                                        color = Color.White,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFeatureSettings = "tnum"
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(accentColor.copy(alpha = 0.30f))
                                        .border(0.75.dp, accentColor.copy(alpha = 0.85f), CircleShape)
                                        .clickable { onCopyOtp(visibleOtp) }
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                        .testTag("compact_otp_copy_btn")
                                ) {
                                    Text(
                                        text = "Copy",
                                        color = Color.White,
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                }
                            }
                        } else if (!hideTextOnLock && activity.actions.any {
                                NotificationActionBridge.isApproveAction(it.title) || NotificationActionBridge.isDenyAction(it.title)
                            }
                        ) {
                            // S7: Inline one-tap Approve / Deny orbs directly on the COMPACT pill
                            val approveAct = activity.actions.firstOrNull { NotificationActionBridge.isApproveAction(it.title) }
                            val denyAct = activity.actions.firstOrNull { NotificationActionBridge.isDenyAction(it.title) }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End),
                                modifier = Modifier
                                    .widthIn(max = maxTextW)
                                    .debugCameraDeadZoneGuard(exclusionZone, "notif_compact_approve_deny")
                                    .testTag("compact_notif_inline_actions")
                            ) {
                                if (approveAct != null) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(24.dp)
                                            .clip(CircleShape)
                                            .background(IslandColors.AccentGreen.copy(alpha = 0.88f))
                                            .clickable { onApproveAction(activity, approveAct) }
                                            .testTag("line_notif_approve_btn")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Check,
                                            contentDescription = approveAct.title,
                                            tint = Color.White,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                }
                                if (denyAct != null) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(24.dp)
                                            .clip(CircleShape)
                                            .background(IslandColors.AccentRed.copy(alpha = 0.88f))
                                            .clickable { onDenyAction(activity, denyAct) }
                                            .testTag("line_notif_deny_btn")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.Close,
                                            contentDescription = denyAct.title,
                                            tint = Color.White,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                }
                            }
                        } else {
                            val titleText = if (hideTextOnLock) activity.appName.ifBlank { "Alert" } else activity.title.ifBlank { activity.appName.ifBlank { "Alert" } }
                            val bodySnippet = when {
                                hideTextOnLock -> "Hidden"
                                activity.suppressedCount > 0 -> "${activity.suppressedCount} more"
                                else -> activity.text.takeIf { it.isNotBlank() && it != titleText }
                            }
                            Column(
                                horizontalAlignment = Alignment.End,
                                verticalArrangement = Arrangement.Center,
                                modifier = Modifier
                                    .widthIn(max = maxTextW)
                                    .debugCameraDeadZoneGuard(exclusionZone, "notif_compact_preview")
                            ) {
                                Text(
                                    text = titleText,
                                    color = IslandColors.TextPrimary,
                                    fontSize = if (bodySnippet != null) 11.sp else 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    lineHeight = if (bodySnippet != null) 12.sp else 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (bodySnippet != null) {
                                    Text(
                                        text = bodySnippet,
                                        color = if (activity.suppressedCount > 0) accentColor else IslandColors.TextSecondary,
                                        fontSize = 10.sp,
                                        fontWeight = if (activity.suppressedCount > 0) FontWeight.SemiBold else FontWeight.Normal,
                                        lineHeight = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                    is IslandActivity.CalendarEvent -> {
                        val maxTextW = (metrics.rightSlotDp - metrics.innerSafetyInsetDp).dp
                        Column(
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .widthIn(max = maxTextW)
                                .debugCameraDeadZoneGuard(exclusionZone, "calendar_compact_preview")
                        ) {
                            Text(
                                text = activity.title,
                                color = IslandColors.TextPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                lineHeight = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (activity.minutesUntilStart <= 0) "Now" else "in ${activity.minutesUntilStart}m",
                                color = IslandColors.AccentCyan,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                lineHeight = 11.sp,
                                maxLines = 1
                            )
                        }
                    }
                    is IslandActivity.DownloadProgress -> {
                        val pct = if (activity.max > 0) ((activity.progress * 100) / activity.max).coerceIn(0, 100) else 0
                        Text(
                            text = if (activity.indeterminate) "Saving" else "$pct%",
                            style = TextStyle(
                                color = IslandColors.AccentCyan,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum"
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .widthIn(max = (metrics.rightSlotDp - metrics.innerSafetyInsetDp).dp)
                                .debugCameraDeadZoneGuard(exclusionZone, "download_pct")
                        )
                    }
                    is IslandActivity.ScreenRecording -> {
                        val recText = if (activity.isCountdown) "REC ${activity.countdownSec}" else TimerEngine.formatDuration(activity.elapsedMs)
                        Text(
                            text = recText,
                            style = TextStyle(
                                color = IslandColors.AccentRed,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum"
                            ),
                            maxLines = 1,
                            modifier = Modifier.debugCameraDeadZoneGuard(exclusionZone, "screen_rec_text")
                        )
                    }
                    is IslandActivity.VoiceRecording -> {
                        Text(
                            text = TimerEngine.formatDuration(activity.elapsedMs),
                            style = TextStyle(
                                color = IslandColors.AccentRed,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum"
                            ),
                            maxLines = 1
                        )
                    }
                    is IslandActivity.Volume -> {
                        val volColor = if (activity.isMuted) IslandColors.AccentRed else IslandColors.AccentCyan
                        val animFrac by animateFloatAsState(
                            targetValue = if (activity.isMuted) 0f else (activity.streamPercent / 100f).coerceIn(0f, 1f),
                            animationSpec = MotionTokens.appleDetentPopSpec(),
                            label = "vol_compact_bar"
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier
                                .widthIn(max = (metrics.rightSlotDp - metrics.innerSafetyInsetDp).dp)
                                .debugCameraDeadZoneGuard(exclusionZone, "volume_compact")
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(24.dp)
                                    .height(4.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.16f))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(animFrac.coerceAtLeast(0.05f))
                                        .height(4.dp)
                                        .clip(CircleShape)
                                        .background(volColor)
                                )
                            }
                            Text(
                                text = if (activity.isMuted) "0%" else "${activity.streamPercent}%",
                                style = TextStyle(
                                    color = volColor,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFeatureSettings = "tnum"
                                ),
                                maxLines = 1
                            )
                        }
                    }
                    is IslandActivity.Alert -> {
                        // §1 Show a crisp, whole short label whenever the full sentence won't fit the right slot
                        // (e.g. "Saved" instead of an ellipsised "Saved t…"); full text lives in the inbox card.
                        val availAlertWidthDp = (metrics.rightSlotDp - metrics.innerSafetyInsetDp - 4f).coerceAtLeast(28f)
                        val alertLabel = resolveCompactAlertTitle(
                            title = activity.title,
                            availableWidthDp = availAlertWidthDp,
                            hideTextOnLock = hideTextOnLock
                        )
                        val alertFontSp = if (availAlertWidthDp < 44f || alertLabel.length >= 7) 11.sp else 12.sp
                        Text(
                            text = alertLabel,
                            color = Color.White,
                            fontSize = alertFontSp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Visible,
                            modifier = Modifier
                                .testTag("compact_alert_title")
                                .debugCameraDeadZoneGuard(exclusionZone, "alert_title")
                        )
                    }
                    null -> {
                        // §7-9: Battery % chip when no other activity is primary
                        val batColor = if (state.batteryLevelPercent in 1..19) IslandColors.AccentRed else IslandColors.AccentGreen
                        Text(
                            text = "${state.batteryLevelPercent}%",
                            style = TextStyle(
                                color = batColor,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum"
                            ),
                            maxLines = 1
                        )
                    }
                }
            }
        }

        // Bottom 2 dp smooth 120Hz draining dwell underline for active transient notification/alert
        if (activity != null && state.dwellTargetActivityId == activity.id && state.dwellTotalMs > 0L) {
            val targetStartFrac = (state.dwellRemainingMs.toFloat() / state.dwellTotalMs.toFloat()).coerceIn(0f, 1f)
            val dwellAnimFrac = remember(activity.id, state.dwellTotalMs) { Animatable(targetStartFrac) }
            LaunchedEffect(activity.id, state.dwellTotalMs, state.dwellRemainingMs, state.isDwellPaused) {
                dwellAnimFrac.snapTo(targetStartFrac)
                if (!state.isDwellPaused && state.dwellRemainingMs > 0L) {
                    dwellAnimFrac.animateTo(
                        targetValue = 0f,
                        animationSpec = tween(
                            durationMillis = state.dwellRemainingMs.toInt().coerceAtLeast(80),
                            easing = LinearEasing
                        )
                    )
                }
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth(0.76f * dwellAnimFrac.value.coerceIn(0f, 1f))
                    .height(2.dp)
                    .clip(CircleShape)
                    .background(activityAccent(activity, accentColor, musicAccent).copy(alpha = if (state.isDwellPaused) 0.45f else 0.9f))
            )
        }
    }
}

@Composable
private fun CompactLeftGlyph(
    activity: IslandActivity?,
    albumArt: Bitmap?,
    notifAppIcon: Bitmap?,
    accentColor: Color,
    musicAccent: Color,
    isLowBattery: Boolean
) {
    when (activity) {
        is IslandActivity.Music -> {
            val sharedArtMod = musicHeroSharedElementModifier("music_hero_album_art")
            if (albumArt != null) {
                Image(
                    bitmap = albumArt.asImageBitmap(),
                    contentDescription = "Album art",
                    contentScale = ContentScale.Crop,
                    modifier = sharedArtMod
                        .size(26.dp)
                        .clip(RoundedCornerShape(8.dp))
                )
            } else {
                Icon(Icons.Filled.MusicNote, contentDescription = "Music", tint = musicAccent, modifier = sharedArtMod.size(20.dp))
            }
        }
        is IslandActivity.Timer -> {
            val frac = if (activity.totalMs > 0L) (activity.remainingMs.toFloat() / activity.totalMs.toFloat()).coerceIn(0f, 1f) else 0f
            val pulseAlpha by animateFloatAsState(
                targetValue = if ((activity.remainingMs / 1000L) % 2L == 0L) 1.0f else 0.72f,
                animationSpec = tween(durationMillis = 280),
                label = "timer_ring_pulse"
            )
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(24.dp)) {
                Canvas(modifier = Modifier.matchParentSize()) {
                    drawArc(color = Color.White.copy(alpha = 0.2f), startAngle = -90f, sweepAngle = 360f, useCenter = false, style = Stroke(2.2.dp.toPx()))
                    drawArc(color = IslandColors.AccentRed.copy(alpha = pulseAlpha), startAngle = -90f, sweepAngle = 360f * frac, useCenter = false, style = Stroke(2.2.dp.toPx(), cap = StrokeCap.Round))
                }
                Icon(Icons.Filled.Timer, contentDescription = "Timer", tint = accentColor, modifier = Modifier.size(13.dp))
            }
        }
        is IslandActivity.Charging -> {
            Icon(
                imageVector = if (isLowBattery) Icons.Filled.BatteryAlert else Icons.Filled.BatteryChargingFull,
                contentDescription = "Battery",
                tint = if (isLowBattery) IslandColors.AccentRed else IslandColors.AccentGreen,
                modifier = Modifier.size(20.dp)
            )
        }
        is IslandActivity.NotificationPreview -> {
            if (notifAppIcon != null) {
                Image(
                    bitmap = notifAppIcon.asImageBitmap(),
                    contentDescription = activity.appName,
                    modifier = Modifier
                        .size(22.dp)
                        .clip(RoundedCornerShape(7.dp))
                )
            } else {
                Icon(Icons.Filled.Notifications, contentDescription = activity.appName, tint = accentColor, modifier = Modifier.size(20.dp))
            }
        }
        is IslandActivity.DownloadProgress -> {
            Icon(Icons.Filled.Download, contentDescription = activity.title, tint = IslandColors.AccentCyan, modifier = Modifier.size(20.dp))
        }
        is IslandActivity.ScreenRecording -> {
            Icon(Icons.Filled.FiberManualRecord, contentDescription = "Screen recording", tint = IslandColors.AccentRed, modifier = Modifier.size(18.dp))
        }
        is IslandActivity.VoiceRecording -> {
            Icon(Icons.Filled.Mic, contentDescription = "Voice Recording", tint = IslandColors.AccentRed, modifier = Modifier.size(18.dp))
        }
        is IslandActivity.Volume -> {
            val volIcon = when {
                activity.isMuted -> Icons.Filled.VolumeOff
                activity.streamPercent < 45 -> Icons.Filled.VolumeDown
                else -> Icons.Filled.VolumeUp
            }
            Icon(
                imageVector = volIcon,
                contentDescription = "Volume ${activity.streamPercent}%",
                tint = if (activity.isMuted) IslandColors.AccentRed else IslandColors.AccentCyan,
                modifier = Modifier.size(19.dp)
            )
        }
        is IslandActivity.CalendarEvent -> {
            Icon(Icons.Filled.Event, contentDescription = activity.title, tint = IslandColors.AccentCyan, modifier = Modifier.size(19.dp))
        }
        is IslandActivity.Alert -> {
            val isLow = activity.kind == AlertKind.LOW_BATTERY
            val isBt = activity.kind == AlertKind.BLUETOOTH_CONNECTED
            val btGlyphScale = remember(activity.id) { Animatable(if (isBt) 0.35f else 1f) }
            LaunchedEffect(activity.id) {
                if (isBt) {
                    btGlyphScale.snapTo(0.35f)
                    btGlyphScale.animateTo(1f, animationSpec = MotionTokens.bluetoothBloomSpec())
                }
            }
            val alertIcon = when (activity.kind) {
                AlertKind.LOW_BATTERY -> Icons.Filled.BatteryAlert
                AlertKind.EARBUDS_BATTERY -> Icons.Filled.Headphones
                AlertKind.BLUETOOTH_CONNECTED -> Icons.Filled.Bluetooth
                AlertKind.FOCUS_CYCLE_DONE -> Icons.Filled.Timer
                AlertKind.RINGER_MODE -> when (activity.title) {
                    "Silent" -> Icons.Filled.NotificationsOff
                    "Vibrate" -> Icons.Filled.Vibration
                    else -> Icons.Filled.NotificationsActive
                }
                else -> Icons.Filled.Notifications
            }
            val alertTint = when (activity.kind) {
                AlertKind.LOW_BATTERY -> IslandColors.AccentRed
                AlertKind.EARBUDS_BATTERY, AlertKind.BLUETOOTH_CONNECTED -> IslandColors.AccentCyan
                AlertKind.FOCUS_CYCLE_DONE -> IslandColors.AccentGreen
                AlertKind.RINGER_MODE -> IslandColors.AccentAmber
                else -> accentColor
            }
            Icon(
                imageVector = alertIcon,
                contentDescription = activity.title,
                tint = if (isLow) IslandColors.AccentRed else alertTint,
                modifier = Modifier
                    .size(20.dp)
                    .graphicsLayer {
                        scaleX = btGlyphScale.value
                        scaleY = btGlyphScale.value
                    }
            )
        }
        null -> Spacer(Modifier.width(12.dp))
    }
}

@Composable
internal fun SplitSecondaryBubble(
    activity: IslandActivity,
    companionCount: Int,
    accentColor: Color,
    borderColor: Color,
    effectivePillStyle: PillStyle,
    glassDensity: Float,
    reduceGlass: Boolean,
    solidFallback: Boolean,
    crossWindowBlurActive: Boolean,
    sizeDp: Float = 37f,
    onClick: () -> Unit
) {
    val hasBadge = companionCount >= 1
    val badgeSizeDp = if (sizeDp <= 33f) 11f else 13f
    val badgeFontSp = if (sizeDp <= 33f) 7.5.sp else 8.5.sp
    Box(modifier = Modifier.clickable(onClick = onClick).testTag("split_companion_bubble")) {
        Box(
            modifier = Modifier
                .size(sizeDp.dp)
                .islandGlassChrome(
                    shape = CircleShape,
                    pillStyle = effectivePillStyle,
                    glassDensity = glassDensity,
                    reduceGlass = reduceGlass,
                    solidFallback = solidFallback,
                    accentColor = accentColor,
                    backdrop = LocalAppBackdrop.current,
                    crossWindowBlurActive = crossWindowBlurActive
                ),
            contentAlignment = Alignment.Center
        ) {
            when (activity) {
                is IslandActivity.Timer -> {
                    val bubbleText = formatSplitBubbleTimer(activity.remainingMs)
                    val bubbleFontSp = when {
                        sizeDp <= 33f && bubbleText.length >= 4 -> 8.5.sp
                        bubbleText.length >= 5 -> 9.sp
                        bubbleText.length >= 4 -> 10.sp
                        else -> 11.sp
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .then(
                                if (hasBadge) Modifier.padding(top = badgeSizeDp.dp, bottom = 2.dp) else Modifier
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = bubbleText,
                            style = TextStyle(
                                color = accentColor,
                                fontSize = bubbleFontSp,
                                lineHeight = bubbleFontSp,
                                fontWeight = FontWeight.Bold,
                                fontFeatureSettings = "tnum",
                                letterSpacing = if (bubbleText.length >= 5) (-0.4).sp else 0.sp
                            ),
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Visible,
                            modifier = Modifier.testTag("split_bubble_timer_text")
                        )
                    }
                }
                is IslandActivity.Music -> Icon(Icons.Filled.MusicNote, contentDescription = null, tint = accentColor, modifier = Modifier.size(16.dp))
                is IslandActivity.Charging -> Text("${activity.levelPercent}%", color = IslandColors.AccentGreen, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                is IslandActivity.DownloadProgress -> Icon(Icons.Filled.Download, contentDescription = null, tint = IslandColors.AccentCyan, modifier = Modifier.size(16.dp))
                is IslandActivity.ScreenRecording -> Icon(Icons.Filled.FiberManualRecord, contentDescription = null, tint = IslandColors.AccentRed, modifier = Modifier.size(14.dp))
                is IslandActivity.Volume -> Icon(
                    imageVector = if (activity.isMuted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                    contentDescription = null,
                    tint = if (activity.isMuted) IslandColors.AccentRed else IslandColors.AccentCyan,
                    modifier = Modifier.size(16.dp)
                )
                is IslandActivity.CalendarEvent -> Icon(
                    imageVector = Icons.Filled.Event,
                    contentDescription = null,
                    tint = IslandColors.AccentCyan,
                    modifier = Modifier.size(16.dp)
                )
                else -> Icon(Icons.Filled.Notifications, contentDescription = null, tint = accentColor, modifier = Modifier.size(16.dp))
            }
        }
        if (hasBadge) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(badgeSizeDp.dp)
                    .clip(CircleShape)
                    .background(accentColor)
                    .testTag("split_companion_badge"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "+$companionCount",
                    color = Color.Black,
                    fontSize = badgeFontSp,
                    lineHeight = badgeFontSp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

/**
 * Stage 1 Compact Line Expansion (§8): 204x42 dp horizontal strip hugging the camera cutout,
 * Fresh Batch-3 Liquid Glass UI Stage-1 Compact Line & Preview/Expanded Cards.
 */

@Composable
private fun LiquidGlassOrbButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sizeDp: Float = 40f,
    accentColor: Color,
    highlighted: Boolean = false,
    solidDark: Boolean = false,
    contentDescription: String? = null,
    content: @Composable () -> Unit
) {
    val shape = CircleShape
    val fillBrush = when {
        highlighted -> Brush.radialGradient(
            colors = listOf(
                accentColor.copy(alpha = 0.94f),
                accentColor.copy(alpha = 0.56f)
            )
        )
        solidDark -> Brush.verticalGradient(
            colors = listOf(Color(0xFF282B34), Color(0xFF1A1D24))
        )
        else -> Brush.verticalGradient(
            colors = listOf(Color(0x2EFFFFFF), Color(0x18141A26))
        )
    }
    val rimBrush = if (highlighted) {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.68f),
                accentColor.copy(alpha = 0.85f),
                Color.White.copy(alpha = 0.24f)
            )
        )
    } else {
        Brush.linearGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.42f),
                Color.White.copy(alpha = 0.14f),
                accentColor.copy(alpha = 0.28f)
            )
        )
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(sizeDp.dp)
            .then(
                if (highlighted) {
                    Modifier.drawBehind {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(accentColor.copy(alpha = 0.34f), Color.Transparent)
                            ),
                            radius = this.size.minDimension * 0.72f
                        )
                    }
                } else {
                    Modifier
                }
            )
            .clip(shape)
            .background(fillBrush)
            .border(0.9.dp, rimBrush, shape)
            .clickable(onClick = onClick)
    ) {
        content()
    }
}

@Composable
private fun LiquidGlassActionCapsule(
    label: String,
    accentColor: Color,
    highlighted: Boolean = false,
    solidDark: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val fill = when {
        !enabled -> Brush.verticalGradient(colors = listOf(Color(0x14FFFFFF), Color(0x0E121722)))
        highlighted -> Brush.horizontalGradient(
            colors = listOf(accentColor.copy(alpha = 0.88f), accentColor.copy(alpha = 0.58f))
        )
        solidDark -> Brush.verticalGradient(colors = listOf(Color(0xFF262932), Color(0xFF1A1C22)))
        else -> Brush.verticalGradient(colors = listOf(Color(0x2AFFFFFF), Color(0x16121722)))
    }
    val border = Brush.linearGradient(
        colors = when {
            !enabled -> listOf(Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0.06f))
            highlighted -> listOf(Color.White.copy(alpha = 0.56f), accentColor.copy(alpha = 0.80f))
            else -> listOf(Color.White.copy(alpha = 0.36f), Color.White.copy(alpha = 0.12f))
        }
    )
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(34.dp)
            .clip(CircleShape)
            .background(fill)
            .border(0.85.dp, border, CircleShape)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 13.dp)
    ) {
        Text(
            text = label,
            color = if (enabled) Color.White else Color.White.copy(alpha = 0.42f),
            fontSize = 12.sp,
            fontWeight = if (highlighted && enabled) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun LiquidGlassGaugeRing(
    progress: Float,
    accentColor: Color,
    centerPrimary: String,
    centerCaption: String? = null,
    sizeDp: Float = 80f,
    strokeDp: Float = 5.5f
) {
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = MotionTokens.appleDetentPopSpec(),
        label = "gauge_ring_progress"
    )
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(sizeDp.dp)
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(accentColor.copy(alpha = 0.22f), Color.Transparent)
                    ),
                    radius = size.minDimension * 0.62f
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize().padding(3.dp)) {
            val strokePx = strokeDp.dp.toPx()
            drawArc(
                color = Color.White.copy(alpha = 0.14f),
                startAngle = -90f,
                sweepAngle = 360f,
                useCenter = false,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
            val sweep = 360f * animatedProgress
            if (sweep > 0.5f) {
                drawArc(
                    color = accentColor.copy(alpha = 0.26f),
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    style = Stroke(width = strokePx * 1.8f, cap = StrokeCap.Round)
                )
                drawArc(
                    brush = Brush.sweepGradient(
                        colors = listOf(
                            accentColor.copy(alpha = 0.78f),
                            accentColor,
                            Color.White.copy(alpha = 0.90f),
                            accentColor
                        )
                    ),
                    startAngle = -90f,
                    sweepAngle = sweep,
                    useCenter = false,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                )
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = centerPrimary,
                style = TextStyle(
                    color = Color.White,
                    fontSize = if (sizeDp >= 76f) 18.sp else 15.sp,
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum"
                ),
                maxLines = 1
            )
            if (!centerCaption.isNullOrBlank()) {
                Text(
                    text = centerCaption,
                    color = accentColor.copy(alpha = 0.90f),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.7.sp,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
fun LineExpandedPillView(
    app: DynamicIslandApp,
    state: IslandState,
    settings: IslandSettings,
    exclusionZone: ExclusionZone,
    targetWidthDp: Float = DeadZoneGeometry.LINE_WIDTH_DP,
    accentColor: Color,
    musicAccent: Color,
    mediaState: MediaUiState,
    timerState: TimerUiState,
    contentAlphaProvider: () -> Float = { 1f },
    onRequestHaptic: () -> Unit
) {
    val context = LocalContext.current
    val activity = state.primaryActivity
    val holeW = exclusionZone.holeWidthDp.coerceAtLeast(settings.cutoutWidthDp)
    val spacerDp = (holeW + DeadZoneGeometry.REQUIRED_MARGIN_DP * 2f).coerceAtLeast(36f)
    val screenWidthDp = (exclusionZone.screenWidthPx / exclusionZone.density.coerceAtLeast(1f)).coerceAtLeast(320f)
    val maxLineClearanceDp = (screenWidthDp - DeadZoneGeometry.STATUS_BAR_SIDE_CLEARANCE_DP * 2f)
        .coerceAtLeast(targetWidthDp)
    val effectiveTargetWidthDp = if (activity is IslandActivity.Timer) {
        // Reserve >= 40 dp for "MM:SS" alongside the 22 dp icon + 6 dp gap inside the left slot
        val minTimerSlotDp = 68f
        val desiredTimerLineDp = spacerDp + 20f + minTimerSlotDp * 2f
        maxOf(targetWidthDp, desiredTimerLineDp).coerceAtMost(maxLineClearanceDp)
    } else {
        targetWidthDp
    }
    val sideWidthDp = ((effectiveTargetWidthDp - spacerDp - 20f) / 2f).coerceAtLeast(
        if (activity is IslandActivity.Timer) 66f else 56f
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .width(effectiveTargetWidthDp.dp)
            .height(DeadZoneGeometry.LINE_HEIGHT_DP.dp)
            .padding(horizontal = 10.dp)
            .graphicsLayer { alpha = contentAlphaProvider() }
            .testTag("line_stage1_pill")
    ) {
        // Left of camera cutout: frosted liquid squircle glyph + status title
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier
                .width(sideWidthDp.dp)
                .debugCameraDeadZoneGuard(exclusionZone, "line_left")
        ) {
            when (activity) {
                is IslandActivity.Music -> {
                    val sharedArtMod = musicHeroSharedElementModifier("music_hero_album_art")
                    if (mediaState.albumArt != null) {
                        Image(
                            bitmap = mediaState.albumArt.asImageBitmap(),
                            contentDescription = "Album art",
                            contentScale = ContentScale.Crop,
                            modifier = sharedArtMod
                                .size(24.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .border(0.8.dp, musicAccent.copy(alpha = 0.75f), RoundedCornerShape(7.dp))
                        )
                    } else {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = sharedArtMod
                                .size(24.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(musicAccent.copy(alpha = 0.28f))
                                .border(0.8.dp, musicAccent.copy(alpha = 0.60f), RoundedCornerShape(7.dp))
                        ) {
                            Icon(Icons.Filled.MusicNote, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                        }
                    }
                    Text(
                        text = mediaState.title.ifBlank { "Music" },
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                is IslandActivity.Timer -> {
                    val lineTimerText = TimerEngine.formatDuration(timerState.remainingMs)
                    val availTextDp = sideWidthDp - 28f
                    val lineTimerFontSp = if (availTextDp < 44f || lineTimerText.length > 5) 11.sp else 12.sp
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(accentColor.copy(alpha = 0.28f))
                    ) {
                        Icon(Icons.Filled.Timer, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp))
                    }
                    Text(
                        text = lineTimerText,
                        style = TextStyle(color = Color.White, fontSize = lineTimerFontSp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Visible,
                        modifier = Modifier
                            .weight(1f)
                            .widthIn(min = 40.dp)
                            .testTag("line_timer_countdown")
                    )
                }
                is IslandActivity.NotificationPreview -> {
                    val hideTextOnLock = state.isDeviceLocked && settings.lockScreenPreset == LockScreenPreset.PRIVACY_HIDE_TEXT
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(22.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(accentColor.copy(alpha = 0.28f))
                    ) {
                        Icon(Icons.Filled.Notifications, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp))
                    }
                    Text(
                        text = when {
                            hideTextOnLock -> activity.appName.ifBlank { "Notification" }
                            activity.isOtpRedacted -> "Verification code"
                            activity.hasVisibleOtp -> "OTP ${activity.otpCode}"
                            else -> activity.title.ifBlank { activity.appName }
                        },
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                is IslandActivity.Charging -> {
                    val chargeColor = if (activity.levelPercent <= 15) IslandColors.AccentRed else IslandColors.AccentGreen
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(chargeColor.copy(alpha = 0.28f))
                    ) {
                        Icon(Icons.Filled.Bolt, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp))
                    }
                    Text(
                        text = if (activity.wattageWatts != null && activity.wattageWatts > 0.5f) {
                            "${activity.levelPercent}% · ${String.format(Locale.US, "%.1f W", activity.wattageWatts)}"
                        } else if (activity.isTrickleCharging) {
                            "${activity.levelPercent}% · Trickle"
                        } else {
                            "${activity.levelPercent}%"
                        },
                        style = TextStyle(color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                is IslandActivity.CalendarEvent -> {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(22.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(IslandColors.AccentCyan.copy(alpha = 0.28f))
                    ) {
                        Icon(Icons.Filled.Event, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp))
                    }
                    Text(
                        text = activity.title,
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                is IslandActivity.Volume -> {
                    val volColor = if (activity.isMuted) IslandColors.AccentRed else IslandColors.AccentCyan
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(22.dp)
                            .clip(CircleShape)
                            .background(volColor.copy(alpha = 0.28f))
                    ) {
                        Icon(
                            imageVector = if (activity.isMuted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(13.dp)
                        )
                    }
                    Text(
                        text = if (activity.isMuted) "Muted" else "${activity.streamPercent}%",
                        style = TextStyle(color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                else -> {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(22.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(accentColor.copy(alpha = 0.28f))
                    ) {
                        Icon(tabIcon(state.activeTab), contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp))
                    }
                    val safeLineTitle = resolveLineTabTitle(state.activeTab.title, sideWidthDp)
                    if (safeLineTitle != null) {
                        Text(
                            text = safeLineTitle,
                            style = TextStyle(
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFeatureSettings = "tnum"
                            ),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }
        }

        Spacer(Modifier.width(spacerDp.dp))

        // Right of camera cutout: frosted orb quick action + specular glass expand orb
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.End),
            modifier = Modifier
                .width(sideWidthDp.dp)
                .debugCameraDeadZoneGuard(exclusionZone, "line_right")
        ) {
            when (activity) {
                is IslandActivity.Music -> {
                    LiquidGlassOrbButton(
                        onClick = {
                            onRequestHaptic()
                            if (mediaState.isPlaying) app.soundManager.playMusicPause() else app.soundManager.playMusicPlay()
                            app.mediaHub.togglePlayPause()
                        },
                        sizeDp = 26f,
                        accentColor = musicAccent,
                        highlighted = true
                    ) {
                        Icon(
                            imageVector = if (mediaState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = "Play pause",
                            tint = Color.White,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                is IslandActivity.Timer -> {
                    LiquidGlassOrbButton(
                        onClick = {
                            onRequestHaptic()
                            if (timerState.isRunning) app.timerEngine.pauseTimer() else app.timerEngine.resumeTimer()
                        },
                        sizeDp = 26f,
                        accentColor = accentColor,
                        highlighted = true
                    ) {
                        Icon(
                            imageVector = if (timerState.isRunning) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = "Timer toggle",
                            tint = Color.White,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                is IslandActivity.NotificationPreview -> {
                    val hideTextOnLock = state.isDeviceLocked && settings.lockScreenPreset == LockScreenPreset.PRIVACY_HIDE_TEXT
                    if (!hideTextOnLock && activity.hasVisibleOtp) {
                        LiquidGlassActionCapsule(
                            label = "Copy",
                            accentColor = accentColor,
                            highlighted = true,
                            onClick = {
                                onRequestHaptic()
                                app.clipboardMonitor.copySensitiveOtp(activity.otpCode!!)
                                app.soundManager.playCopy()
                                app.islandController.showTransientBanner("OTP copied · clears in 60s")
                            },
                            modifier = Modifier.height(26.dp)
                        )
                    } else if (!hideTextOnLock) {
                        val approveAct = activity.actions.firstOrNull { NotificationActionBridge.isApproveAction(it.title) }
                        val denyAct = activity.actions.firstOrNull { NotificationActionBridge.isDenyAction(it.title) }
                        if (approveAct != null || denyAct != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                modifier = Modifier.testTag("line_notif_inline_actions")
                            ) {
                                if (approveAct != null) {
                                    LiquidGlassOrbButton(
                                        onClick = {
                                            onRequestHaptic()
                                            val res = NotificationActionBridge.executeAction(approveAct)
                                            app.islandController.showTransientBanner(
                                                if (res.success) "✓ Approved" else "Open app to act"
                                            )
                                            if (res.success) {
                                                app.islandController.dismissNotificationById(activity.id)
                                                app.islandController.collapse()
                                            }
                                        },
                                        sizeDp = 26f,
                                        accentColor = IslandColors.AccentGreen,
                                        highlighted = true,
                                        modifier = Modifier.testTag("line_notif_approve_btn")
                                    ) {
                                        Icon(Icons.Filled.Check, contentDescription = approveAct.title, tint = Color.White, modifier = Modifier.size(14.dp))
                                    }
                                }
                                if (denyAct != null) {
                                    LiquidGlassOrbButton(
                                        onClick = {
                                            onRequestHaptic()
                                            val res = NotificationActionBridge.executeAction(denyAct)
                                            app.islandController.showTransientBanner(
                                                if (res.success) "✕ Denied" else "Open app to act"
                                            )
                                            if (res.success) {
                                                app.islandController.dismissNotificationById(activity.id)
                                                app.islandController.collapse()
                                            }
                                        },
                                        sizeDp = 26f,
                                        accentColor = IslandColors.AccentRed,
                                        highlighted = true,
                                        modifier = Modifier.testTag("line_notif_deny_btn")
                                    ) {
                                        Icon(Icons.Filled.Close, contentDescription = denyAct.title, tint = Color.White, modifier = Modifier.size(14.dp))
                                    }
                                }
                            }
                        }
                    }
                }
                is IslandActivity.Charging -> {
                    val etaLabel = when {
                        activity.isFull || activity.levelPercent >= 100 -> "Full"
                        activity.estimatedMinutesToFull != null -> "≈${activity.estimatedMinutesToFull}m (estimate)"
                        else -> "..."
                    }
                    Text(
                        text = etaLabel,
                        color = IslandColors.AccentGreen,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
                is IslandActivity.CalendarEvent -> {
                    if (activity.isJoinEnabled) {
                        LiquidGlassActionCapsule(
                            label = "Join",
                            accentColor = IslandColors.AccentCyan,
                            highlighted = true,
                            onClick = {
                                onRequestHaptic()
                                val url = activity.joinUrl
                                val uri = if (!url.isNullOrBlank()) Uri.parse(url)
                                else android.content.ContentUris.withAppendedId(android.provider.CalendarContract.Events.CONTENT_URI, activity.eventId)
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                }
                                app.islandController.collapse()
                            },
                            modifier = Modifier.height(26.dp)
                        )
                    } else {
                        Text(
                            text = "in ${activity.minutesUntilStart}m",
                            color = IslandColors.AccentCyan,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
                is IslandActivity.Volume -> {
                    LiquidGlassOrbButton(
                        onClick = {
                            onRequestHaptic()
                            app.audioSystemMonitor.toggleMusicMute()
                        },
                        sizeDp = 26f,
                        accentColor = if (activity.isMuted) IslandColors.AccentRed else IslandColors.AccentCyan,
                        highlighted = activity.isMuted
                    ) {
                        Icon(
                            imageVector = if (activity.isMuted) Icons.Filled.VolumeUp else Icons.Filled.VolumeOff,
                            contentDescription = "Mute volume",
                            tint = Color.White,
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                else -> Unit
            }
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .height(26.dp)
                    .clip(CircleShape)
                    .background(Brush.verticalGradient(listOf(Color(0x32FFFFFF), Color(0x16141A26))))
                    .border(
                        width = 0.85.dp,
                        brush = Brush.linearGradient(listOf(Color.White.copy(alpha = 0.45f), accentColor.copy(alpha = 0.60f))),
                        shape = CircleShape
                    )
                    .clickable {
                        onRequestHaptic()
                        app.islandController.openFromPill(twoStageOpen = true)
                    }
                    .padding(horizontal = 8.dp)
                    .testTag("line_expand_btn")
            ) {
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowDown,
                    contentDescription = "Open full card",
                    tint = Color.White,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}

/**
 * Rebuilt Stage-1 Liquid Glass Card (Music / Timer / Notification / Charging / Download / Recording / Modules)
 * following the batch-3 mockups with radial focal glow, frosted orb buttons, and camera-clear top bevel.
 */
@Composable
fun MediumPillView(
    app: DynamicIslandApp,
    state: IslandState,
    settings: IslandSettings,
    exclusionZone: ExclusionZone = DeadZoneGeometry.fromSyntheticHole(settings.cutoutWidthDp, settings.cutoutHeightDp),
    accentColor: Color,
    musicAccent: Color = accentColor,
    effectivePillStyle: PillStyle = if (settings.solidFallback) PillStyle.BLACK else settings.pillStyle,
    crossWindowBlurSupported: Boolean = false,
    mediaState: MediaUiState = MediaUiState(),
    timerState: TimerUiState = TimerUiState(),
    drawOwnChrome: Boolean = true,
    headerAlphaProvider: () -> Float = { 1f },
    bodyAlphaProvider: () -> Float = { 1f },
    clockNowProvider: () -> Long = { System.currentTimeMillis() },
    onRequestHaptic: () -> Unit = {}
) {
    val context = LocalContext.current
    val primary = state.primaryActivity
    val solidDark = effectivePillStyle == PillStyle.BLACK
    // Single 20 s minute-tick state shared by BOTH the header badge pill and the Live Home status-row clock
    var mediumClockTickMs by remember { mutableLongStateOf(clockNowProvider()) }
    LaunchedEffect(Unit) {
        while (isActive) {
            mediumClockTickMs = clockNowProvider()
            delay(MEDIUM_CLOCK_TICK_MS)
        }
    }
    val mediumNowClockLabel = remember(mediumClockTickMs) {
        formatMediumLiveClock(mediumClockTickMs)
    }
    val holeW = exclusionZone.holeWidthDp.coerceAtLeast(settings.cutoutWidthDp)
    val holeH = exclusionZone.holeHeightDp.coerceAtLeast(settings.cutoutHeightDp)
    val mediumCornerDp = (settings.expandedCornerRadiusDp.coerceIn(
        com.example.system.SettingsRepository.MIN_EXPANDED_CORNER_RADIUS_DP,
        com.example.system.SettingsRepository.MAX_EXPANDED_CORNER_RADIUS_DP
    ) * 0.88f).coerceIn(16f, 36f)
    val shape = RoundedCornerShape(mediumCornerDp.dp)
    val boundedMaxW = remember(exclusionZone.screenWidthPx, exclusionZone.density) {
        DeadZoneGeometry.boundedCardWidthDp(
            screenWidthPx = exclusionZone.screenWidthPx,
            density = exclusionZone.density,
            desiredMaxDp = DeadZoneGeometry.MEDIUM_MAX_WIDTH_DP
        )
    }

    val heroGlowColor = when (primary) {
        is IslandActivity.Music -> musicAccent
        is IslandActivity.Charging -> IslandColors.AccentGreen
        is IslandActivity.DownloadProgress -> IslandColors.AccentCyan
        is IslandActivity.ScreenRecording -> IslandColors.AccentRed
        is IslandActivity.CalendarEvent -> IslandColors.AccentCyan
        is IslandActivity.Volume -> if (primary.isMuted) IslandColors.AccentRed else IslandColors.AccentCyan
        else -> accentColor
    }

    val chromeMod = if (drawOwnChrome) {
        Modifier.islandGlassChrome(
            shape = shape,
            pillStyle = effectivePillStyle,
            glassDensity = settings.glassDensity,
            reduceGlass = settings.reduceGlass,
            solidFallback = settings.solidFallback,
            accentColor = accentColor,
            isHighlighted = state.isDragOverIsland,
            backdrop = LocalAppBackdrop.current,
            crossWindowBlurActive = crossWindowBlurSupported
        )
    } else {
        Modifier
    }

    Column(
        modifier = Modifier
            .widthIn(min = DeadZoneGeometry.MEDIUM_MIN_WIDTH_DP.coerceAtMost(boundedMaxW).dp, max = boundedMaxW.dp)
            .fillMaxWidth()
            .padding(horizontal = if (drawOwnChrome) 12.dp else 0.dp)
            .heightIn(min = DeadZoneGeometry.MEDIUM_MIN_HEIGHT_DP.dp, max = DeadZoneGeometry.MEDIUM_MAX_HEIGHT_DP.dp)
            .then(chromeMod)
            .drawBehind {
                if (!solidDark) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(heroGlowColor.copy(alpha = 0.22f), Color.Transparent),
                            center = Offset(size.width * 0.22f, size.height * 0.56f),
                            radius = size.width * 0.52f
                        ),
                        center = Offset(size.width * 0.22f, size.height * 0.56f),
                        radius = size.width * 0.52f
                    )
                }
            }
            .clickable {
                onRequestHaptic()
                app.islandController.expand()
            }
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("medium_stage1_pill"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Minimal camera-clear top bevel: glowing live dot badge left of cutout, specular glass Open/Full pill right
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height((holeH + 6f).coerceAtLeast(36f).dp)
                .graphicsLayer {
                    val a = headerAlphaProvider()
                    alpha = a
                    translationY = (1f - a) * -4.dp.toPx()
                },
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            val badgeLabel = resolveMediumHeaderBadgeLabel(
                primary = primary,
                mediaAppLabel = mediaState.appLabel,
                state = state,
                nowClockLabel = mediumNowClockLabel
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .widthIn(max = 114.dp)
                    .clip(CircleShape)
                    .background(if (solidDark) Color(0xFF1D2028) else Color(0x20FFFFFF))
                    .border(0.75.dp, heroGlowColor.copy(alpha = 0.45f), CircleShape)
                    .padding(horizontal = 9.dp, vertical = 4.dp)
                    .testTag("medium_header_badge")
                    .debugCameraDeadZoneGuard(exclusionZone, "medium_header_left")
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(heroGlowColor)
                )
                Text(
                    text = badgeLabel,
                    color = Color.White.copy(alpha = 0.92f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.testTag("medium_header_badge_label"),
                    maxLines = 1,
                    softWrap = false,
                    overflow = if (primary is IslandActivity.Alert) TextOverflow.Visible else TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.width((holeW + 16f).dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier
                    .height(28.dp)
                    .clip(CircleShape)
                    .background(
                        if (solidDark) Brush.verticalGradient(listOf(Color(0xFF252830), Color(0xFF1A1C22)))
                        else Brush.verticalGradient(listOf(Color(0x2EFFFFFF), Color(0x16141923)))
                    )
                    .border(
                        width = 0.85.dp,
                        brush = Brush.linearGradient(
                            colors = listOf(Color.White.copy(alpha = 0.42f), accentColor.copy(alpha = 0.62f))
                        ),
                        shape = CircleShape
                    )
                    .clickable {
                        onRequestHaptic()
                        app.islandController.expand()
                    }
                    .padding(horizontal = 10.dp)
                    .debugCameraDeadZoneGuard(exclusionZone, "medium_header_right")
                    .testTag("medium_expand_btn")
            ) {
                Text("Full", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Open full card", tint = accentColor, modifier = Modifier.size(14.dp))
            }
        }

        // Rebuilt Liquid Glass Hero Stage
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    val a = bodyAlphaProvider()
                    val s = 0.96f + 0.04f * a
                    alpha = a
                    scaleX = s
                    scaleY = s
                    translationY = (1f - a) * 8.dp.toPx()
                }
        ) {
            when (primary) {
                is IslandActivity.Music -> {
                    val trackFraction = if (mediaState.durationMs > 0L) {
                        (mediaState.positionMs.toFloat() / mediaState.durationMs.toFloat()).coerceIn(0f, 1f)
                    } else 0f
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(58.dp)
                                    .clip(RoundedCornerShape(15.dp))
                                    .background(
                                        Brush.linearGradient(
                                            listOf(musicAccent.copy(alpha = 0.40f), Color(0xFF151923))
                                        )
                                    )
                                    .border(
                                        width = 1.dp,
                                        brush = Brush.linearGradient(
                                            listOf(Color.White.copy(alpha = 0.45f), musicAccent.copy(alpha = 0.78f))
                                        ),
                                        shape = RoundedCornerShape(15.dp)
                                    )
                            ) {
                                if (mediaState.albumArt != null) {
                                    Image(
                                        bitmap = mediaState.albumArt.asImageBitmap(),
                                        contentDescription = "Album art",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(Icons.Filled.MusicNote, contentDescription = null, tint = Color.White, modifier = Modifier.size(26.dp))
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = mediaState.title.ifBlank { "No track playing" },
                                    color = Color.White,
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 2,
                                    lineHeight = 19.sp,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = mediaState.artist.ifBlank { "Tap to open music" },
                                    color = Color.White.copy(alpha = 0.74f),
                                    fontSize = 12.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.width(6.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                LiquidGlassOrbButton(
                                    onClick = { onRequestHaptic(); app.mediaHub.skipPrevious() },
                                    sizeDp = 34f,
                                    accentColor = musicAccent,
                                    solidDark = solidDark
                                ) {
                                    Icon(Icons.Filled.SkipPrevious, contentDescription = "Previous", tint = Color.White, modifier = Modifier.size(19.dp))
                                }
                                LiquidGlassOrbButton(
                                    onClick = {
                                        onRequestHaptic()
                                        if (mediaState.isPlaying) app.soundManager.playMusicPause() else app.soundManager.playMusicPlay()
                                        app.mediaHub.togglePlayPause()
                                    },
                                    sizeDp = 44f,
                                    accentColor = musicAccent,
                                    highlighted = true,
                                    solidDark = solidDark
                                ) {
                                    Icon(
                                        imageVector = if (mediaState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                        contentDescription = "Play or pause",
                                        tint = Color.White,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                LiquidGlassOrbButton(
                                    onClick = { onRequestHaptic(); app.mediaHub.skipNext() },
                                    sizeDp = 34f,
                                    accentColor = musicAccent,
                                    solidDark = solidDark
                                ) {
                                    Icon(Icons.Filled.SkipNext, contentDescription = "Next", tint = Color.White, modifier = Modifier.size(19.dp))
                                }
                            }
                        }

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (solidDark) Color(0xFF1A1D24) else Color(0x1CFFFFFF))
                                .border(0.65.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = TimerEngine.formatDuration(mediaState.positionMs),
                                style = TextStyle(color = Color.White.copy(alpha = 0.80f), fontSize = 11.sp, fontFeatureSettings = "tnum")
                            )
                            WavyProgressBar(
                                progress = trackFraction,
                                isActiveWave = mediaState.isPlaying,
                                accentColor = musicAccent,
                                height = 14.dp,
                                interactive = mediaState.durationMs > 0L,
                                onSeekFraction = { frac ->
                                    if (mediaState.durationMs > 0L) app.mediaHub.seekTo((mediaState.durationMs * frac).toLong())
                                },
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = TimerEngine.formatDuration(mediaState.durationMs),
                                style = TextStyle(color = Color.White.copy(alpha = 0.72f), fontSize = 11.sp, fontFeatureSettings = "tnum")
                            )
                        }
                    }
                }

                is IslandActivity.NotificationPreview -> {
                    val notifScope = rememberCoroutineScope()
                    val hideTextOnLock = state.isDeviceLocked && settings.lockScreenPreset == LockScreenPreset.PRIVACY_HIDE_TEXT
                    val appIconBmp = remember(primary.packageName) {
                        runCatching { context.packageManager.getApplicationIcon(primary.packageName).toBitmap(64, 64) }.getOrNull()
                    }
                    val richBitmap = remember(primary.id, primary.hasPicture) {
                        if (primary.hasPicture) NotificationMediaCache.getPicture(primary.id)?.takeIf { !it.isRecycled } else null
                    }
                    val otpMatch = remember(primary.id, primary.title, primary.text, primary.otpCode, primary.isOtpRedacted, hideTextOnLock) {
                        if (hideTextOnLock || primary.isOtpRedacted) null
                        else primary.otpCode ?: OtpExtractor.extract(primary.title, primary.text)
                    }
                    var confirmingActionIndex by remember(primary.id) { mutableStateOf<Int?>(null) }
                    var inlineActionFeedback by remember(primary.id) { mutableStateOf<String?>(null) }
                    var inlineFeedbackIsError by remember(primary.id) { mutableStateOf(false) }
                    var showSnoozeChoices by remember(primary.id) { mutableStateOf(false) }
                    var showChannelMuteRow by remember(primary.id) { mutableStateOf(false) }
                    var otpRemainingSec by remember(primary.id, primary.otpExpiresAtMs) {
                        mutableLongStateOf(
                            if (primary.otpExpiresAtMs > 0L) ((primary.otpExpiresAtMs - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
                            else 0L
                        )
                    }
                    LaunchedEffect(primary.id, primary.otpExpiresAtMs) {
                        if (primary.otpExpiresAtMs > 0L && otpMatch != null) {
                            while (isActive) {
                                val rem = ((primary.otpExpiresAtMs - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
                                otpRemainingSec = rem
                                if (rem <= 0L) {
                                    app.islandController.expireOtp(primary.id)
                                    break
                                }
                                delay(1000L)
                            }
                        }
                    }

                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    if (solidDark) Brush.verticalGradient(listOf(Color(0xFF1F222A), Color(0xFF171920)))
                                    else Brush.verticalGradient(listOf(Color(0x24FFFFFF), Color(0x16121622)))
                                )
                                .border(
                                    width = 0.85.dp,
                                    brush = Brush.linearGradient(listOf(accentColor.copy(alpha = 0.55f), Color.White.copy(alpha = 0.16f))),
                                    shape = RoundedCornerShape(16.dp)
                                )
                                .combinedClickable(
                                    onClick = {},
                                    onLongClick = {
                                        onRequestHaptic()
                                        showChannelMuteRow = !showChannelMuteRow
                                    }
                                )
                                .padding(horizontal = 11.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(11.dp)
                        ) {
                            if (appIconBmp != null) {
                                Image(
                                    bitmap = appIconBmp.asImageBitmap(),
                                    contentDescription = primary.appName,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .border(0.85.dp, Color.White.copy(alpha = 0.30f), RoundedCornerShape(12.dp))
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(accentColor.copy(alpha = 0.28f))
                                        .border(0.85.dp, accentColor.copy(alpha = 0.55f), RoundedCornerShape(12.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Filled.Notifications, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                                }
                            }

                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = when {
                                            hideTextOnLock -> primary.appName
                                            primary.isOtpRedacted -> "Verification code received"
                                            else -> primary.title.ifBlank { primary.appName }
                                        },
                                        color = Color.White,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (primary.suppressedCount > 0) {
                                        Box(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(accentColor.copy(alpha = 0.22f))
                                                .padding(horizontal = 6.dp, vertical = 1.dp)
                                        ) {
                                            Text(
                                                text = "+${primary.suppressedCount} more",
                                                color = Color.White,
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = when {
                                        hideTextOnLock || primary.isOtpRedacted -> "Unlock device to view"
                                        otpMatch != null && otpRemainingSec > 0L -> {
                                            val mm = otpRemainingSec / 60L
                                            val ss = otpRemainingSec % 60L
                                            "${primary.text.ifBlank { "Code $otpMatch" }} · Code expires in $mm:${"%02d".format(ss)}"
                                        }
                                        else -> primary.text.ifBlank { "New notification" }
                                    },
                                    color = Color.White.copy(alpha = 0.82f),
                                    fontSize = 12.sp,
                                    lineHeight = 16.sp,
                                    maxLines = if (richBitmap != null) 2 else 3,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        if (showChannelMuteRow) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(IslandColors.AccentAmber.copy(alpha = 0.16f))
                                    .border(0.75.dp, IslandColors.AccentAmber.copy(alpha = 0.50f), RoundedCornerShape(12.dp))
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Channel: ${primary.channelName.ifBlank { primary.appName }}",
                                    color = Color.White,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                LiquidGlassActionCapsule(
                                    label = "Mute this channel",
                                    accentColor = IslandColors.AccentAmber,
                                    highlighted = true,
                                    solidDark = solidDark,
                                    onClick = {
                                        onRequestHaptic()
                                        val chId = primary.channelId
                                        val chName = primary.channelName.ifBlank { primary.appName }
                                        notifScope.launch {
                                            app.database.channelRuleDao().upsert(
                                                ChannelRuleEntity(
                                                    compoundKey = "${primary.packageName}|$chId",
                                                    packageName = primary.packageName,
                                                    channelId = chId,
                                                    channelName = chName,
                                                    muted = true,
                                                    mutedAt = System.currentTimeMillis()
                                                )
                                            )
                                        }
                                        showChannelMuteRow = false
                                        app.islandController.showTransientBanner("Muted channel $chName")
                                        app.islandController.dismissNotificationById(primary.id)
                                    }
                                )
                            }
                        }

                        if (richBitmap != null && !hideTextOnLock) {
                            Image(
                                bitmap = richBitmap.asImageBitmap(),
                                contentDescription = "Notification banner attachment",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(56.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .border(0.85.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(12.dp))
                            )
                        }

                        if (inlineActionFeedback != null) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (inlineFeedbackIsError) IslandColors.AccentRed.copy(alpha = 0.22f)
                                        else IslandColors.AccentGreen.copy(alpha = 0.20f)
                                    )
                                    .border(
                                        0.8.dp,
                                        if (inlineFeedbackIsError) IslandColors.AccentRed.copy(alpha = 0.65f)
                                        else IslandColors.AccentGreen.copy(alpha = 0.65f),
                                        RoundedCornerShape(12.dp)
                                    )
                                    .padding(horizontal = 11.dp, vertical = 7.dp)
                                    .testTag("notif_inline_feedback")
                            ) {
                                Text(
                                    text = inlineActionFeedback.orEmpty(),
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        if (!hideTextOnLock) {
                            val approveAct = primary.actions.firstOrNull { NotificationActionBridge.isApproveAction(it.title) }
                            val denyAct = primary.actions.firstOrNull { NotificationActionBridge.isDenyAction(it.title) }
                            val extraActs = primary.actions.filter {
                                it.index != approveAct?.index && it.index != denyAct?.index
                            }.take(2)

                            val fireApproveOrDeny: (com.example.island.NotificationActionItem, Boolean) -> Unit = { act, isApprove ->
                                onRequestHaptic()
                                val needsDouble = NotificationActionBridge.requiresDoubleConfirm(act.title, primary.title, primary.text)
                                val isConfirming = confirmingActionIndex == act.index
                                if (needsDouble && !isConfirming) {
                                    confirmingActionIndex = act.index
                                } else {
                                    confirmingActionIndex = null
                                    val res = NotificationActionBridge.executeAction(act)
                                    if (!res.success) {
                                        inlineFeedbackIsError = true
                                        inlineActionFeedback = "Couldn't act — open the app"
                                    } else {
                                        inlineFeedbackIsError = false
                                        inlineActionFeedback = if (isApprove) "✓ Approved" else "✕ Denied"
                                        notifScope.launch {
                                            if (primary.notificationKey.isNotBlank()) {
                                                NotificationActionBridge.cancelAndVerify(primary.notificationKey, notifScope) {
                                                    app.islandController.markOngoingNotification(primary.id)
                                                }
                                            }
                                            delay(1200L)
                                            app.islandController.dismissNotificationById(primary.id)
                                            app.islandController.collapse()
                                        }
                                    }
                                }
                            }

                            val triggerSnooze: (Long) -> Unit = { durationMs ->
                                onRequestHaptic()
                                val ok = if (primary.notificationKey.isNotBlank()) {
                                    NotificationActionBridge.snoozeNotification(primary.notificationKey, durationMs)
                                } else false
                                showSnoozeChoices = false
                                if (ok) {
                                    val untilStr = SimpleDateFormat("HH:mm", Locale.getDefault())
                                        .format(Date(System.currentTimeMillis() + durationMs))
                                    inlineFeedbackIsError = false
                                    inlineActionFeedback = "Snoozed until $untilStr"
                                    notifScope.launch {
                                        delay(2000L)
                                        app.islandController.dismissNotificationById(primary.id)
                                        app.islandController.collapse()
                                    }
                                } else {
                                    inlineFeedbackIsError = true
                                    inlineActionFeedback = "Snooze unavailable for this alert"
                                }
                            }

                            // Mandatory F1 2x2 action grid: [✓ Approve] [✕ Deny] / [⏰ Snooze 15m] [🗑 Dismiss]
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("notif_action_grid_2x2"),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val approveConfirming = approveAct != null && confirmingActionIndex == approveAct.index
                                    LiquidGlassActionCapsule(
                                        label = when {
                                            approveConfirming -> "Tap again: ✓ Approve"
                                            else -> "✓ Approve"
                                        },
                                        accentColor = IslandColors.AccentGreen,
                                        highlighted = approveAct != null,
                                        solidDark = solidDark,
                                        enabled = approveAct != null,
                                        onClick = { approveAct?.let { fireApproveOrDeny(it, true) } },
                                        modifier = Modifier.weight(1f).testTag("notif_grid_approve")
                                    )
                                    val denyConfirming = denyAct != null && confirmingActionIndex == denyAct.index
                                    LiquidGlassActionCapsule(
                                        label = when {
                                            denyConfirming -> "Tap again: ✕ Deny"
                                            else -> "✕ Deny"
                                        },
                                        accentColor = IslandColors.AccentRed,
                                        highlighted = denyAct != null,
                                        solidDark = solidDark,
                                        enabled = denyAct != null,
                                        onClick = { denyAct?.let { fireApproveOrDeny(it, false) } },
                                        modifier = Modifier.weight(1f).testTag("notif_grid_deny")
                                    )
                                }

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    LiquidGlassActionCapsule(
                                        label = "⏰ Snooze 15m",
                                        accentColor = IslandColors.AccentCyan,
                                        highlighted = showSnoozeChoices,
                                        solidDark = solidDark,
                                        enabled = primary.notificationKey.isNotBlank(),
                                        onClick = { triggerSnooze(15 * 60_000L) },
                                        modifier = Modifier.weight(1f).testTag("notif_grid_snooze")
                                    )
                                    LiquidGlassActionCapsule(
                                        label = "🗑 Dismiss",
                                        accentColor = accentColor,
                                        highlighted = false,
                                        solidDark = solidDark,
                                        enabled = true,
                                        onClick = {
                                            onRequestHaptic()
                                            if (primary.notificationKey.isNotBlank()) {
                                                NotificationActionBridge.cancelAndVerify(primary.notificationKey, notifScope) {
                                                    app.islandController.markOngoingNotification(primary.id)
                                                }
                                            }
                                            app.islandController.dismissNotificationById(primary.id)
                                        },
                                        modifier = Modifier.weight(1f).testTag("notif_grid_dismiss")
                                    )
                                }

                                if (extraActs.isNotEmpty()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        extraActs.forEach { act ->
                                            val isConfirming = confirmingActionIndex == act.index
                                            val needsDouble = NotificationActionBridge.requiresDoubleConfirm(act.title, primary.title, primary.text)
                                            LiquidGlassActionCapsule(
                                                label = if (isConfirming) "Tap again: ${act.title}" else act.title,
                                                accentColor = accentColor,
                                                highlighted = isConfirming,
                                                solidDark = solidDark,
                                                onClick = {
                                                    onRequestHaptic()
                                                    if (needsDouble && !isConfirming) {
                                                        confirmingActionIndex = act.index
                                                    } else {
                                                        confirmingActionIndex = null
                                                        val res = NotificationActionBridge.executeAction(act)
                                                        if (!res.success) {
                                                            inlineFeedbackIsError = true
                                                            inlineActionFeedback = "Couldn't act — open the app"
                                                        } else {
                                                            app.islandController.collapse()
                                                        }
                                                    }
                                                },
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                }
                            }

                            if (showSnoozeChoices) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    listOf("15m" to 15 * 60_000L, "30m" to 30 * 60_000L, "1h" to 60 * 60_000L).forEach { (lbl, ms) ->
                                        LiquidGlassActionCapsule(
                                            label = "Snooze $lbl",
                                            accentColor = IslandColors.AccentCyan,
                                            highlighted = true,
                                            solidDark = solidDark,
                                            onClick = { triggerSnooze(ms) },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                if (otpMatch != null) {
                                    LiquidGlassActionCapsule(
                                        label = "Copy $otpMatch",
                                        accentColor = accentColor,
                                        highlighted = true,
                                        solidDark = solidDark,
                                        onClick = {
                                            onRequestHaptic()
                                            app.clipboardMonitor.copySensitiveOtp(otpMatch)
                                            app.soundManager.playCopy()
                                            app.islandController.showTransientBanner("OTP copied · clears in 60s")
                                        }
                                    )
                                }
                                if (primary.notificationKey.isNotBlank()) {
                                    LiquidGlassOrbButton(
                                        onClick = {
                                            onRequestHaptic()
                                            showSnoozeChoices = !showSnoozeChoices
                                        },
                                        sizeDp = 34f,
                                        accentColor = IslandColors.AccentCyan,
                                        highlighted = showSnoozeChoices,
                                        solidDark = solidDark,
                                        contentDescription = "More snooze durations"
                                    ) {
                                        Icon(Icons.Filled.Snooze, contentDescription = "More snooze durations", tint = Color.White, modifier = Modifier.size(16.dp))
                                    }
                                }
                                Spacer(Modifier.weight(1f))
                                LiquidGlassActionCapsule(
                                    label = "Open",
                                    accentColor = accentColor,
                                    highlighted = true,
                                    solidDark = solidDark,
                                    onClick = {
                                        onRequestHaptic()
                                        val pi = NotificationMediaCache.getContentIntent(primary.id)
                                        if (pi != null) {
                                            runCatching { pi.send() }
                                        } else {
                                            runCatching {
                                                context.packageManager.getLaunchIntentForPackage(primary.packageName)?.let {
                                                    it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                    context.startActivity(it)
                                                }
                                            }
                                        }
                                        app.islandController.collapse()
                                    }
                                )
                            }
                        }
                    }
                }

                is IslandActivity.Timer -> {
                    // Matches youtubers742-island-timer & new-14-timer: glowing ring left + frosted orbs right
                    val frac = if (timerState.totalMs > 0L) {
                        (timerState.remainingMs.toFloat() / timerState.totalMs.toFloat()).coerceIn(0f, 1f)
                    } else 0f
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            LiquidGlassGaugeRing(
                                progress = frac,
                                accentColor = accentColor,
                                centerPrimary = TimerEngine.formatDuration(timerState.remainingMs),
                                centerCaption = primary.label.ifBlank { "TIMER" }.uppercase(),
                                sizeDp = 86f,
                                strokeDp = 6f
                            )

                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .height(56.dp)
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(Color.Transparent, Color.White.copy(alpha = 0.24f), Color.Transparent)
                                        )
                                    )
                            )

                            Row(
                                modifier = Modifier.weight(1f),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    LiquidGlassOrbButton(
                                        onClick = {
                                            onRequestHaptic()
                                            if (timerState.isRunning) app.timerEngine.pauseTimer() else app.timerEngine.resumeTimer()
                                        },
                                        sizeDp = 48f,
                                        accentColor = accentColor,
                                        highlighted = true,
                                        solidDark = solidDark
                                    ) {
                                        Icon(
                                            imageVector = if (timerState.isRunning) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                            contentDescription = "Toggle timer",
                                            tint = Color.White,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                    Text(
                                        text = if (timerState.isRunning) "Pause" else "Resume",
                                        color = Color.White.copy(alpha = 0.84f),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    LiquidGlassOrbButton(
                                        onClick = { onRequestHaptic(); app.timerEngine.cancelTimer() },
                                        sizeDp = 48f,
                                        accentColor = accentColor,
                                        solidDark = solidDark
                                    ) {
                                        Icon(Icons.Filled.Close, contentDescription = "Cancel timer", tint = Color.White, modifier = Modifier.size(20.dp))
                                    }
                                    Text(
                                        text = "Cancel",
                                        color = Color.White.copy(alpha = 0.80f),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }
                        // §4 Quick timer boost chips (+30s / +1m / +5m / +10m) in MEDIUM timer hero
                        com.example.system.TimerBoostChipRow(
                            accentColor = accentColor,
                            useGlass = !solidDark,
                            onAddTime = { deltaMs ->
                                onRequestHaptic()
                                app.soundManager.playTimerSet()
                                app.timerEngine.addTime(deltaMs)
                            }
                        )
                    }
                }

                is IslandActivity.Charging -> {
                    val chargeColor = if (primary.levelPercent <= 15) IslandColors.AccentRed else IslandColors.AccentGreen
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        LiquidGlassGaugeRing(
                            progress = primary.levelPercent / 100f,
                            accentColor = chargeColor,
                            centerPrimary = "${primary.levelPercent}%",
                            centerCaption = primary.pluggedLabel.uppercase(),
                            sizeDp = 82f,
                            strokeDp = 5.5f
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Icon(Icons.Filled.Bolt, contentDescription = null, tint = chargeColor, modifier = Modifier.size(18.dp))
                                    Text(
                                        text = if (primary.isFull || primary.levelPercent >= 100) "Battery Full" else "Power Active",
                                        color = Color.White,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                if (primary.wattageWatts != null && primary.wattageWatts > 0.5f) {
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(chargeColor.copy(alpha = 0.24f))
                                            .border(0.75.dp, chargeColor.copy(alpha = 0.60f), CircleShape)
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                    ) {
                                        Text("${String.format(Locale.US, "%.1f W", primary.wattageWatts)}", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                    }
                                } else if (primary.isTrickleCharging) {
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(IslandColors.AccentAmber.copy(alpha = 0.22f))
                                            .border(0.75.dp, IslandColors.AccentAmber.copy(alpha = 0.55f), CircleShape)
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                    ) {
                                        Text("Trickle charging", color = Color.White, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.14f))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth((primary.levelPercent / 100f).coerceIn(0.05f, 1f))
                                        .height(7.dp)
                                        .clip(CircleShape)
                                        .background(Brush.horizontalGradient(listOf(chargeColor.copy(alpha = 0.72f), chargeColor)))
                                )
                            }
                            val timeToFullText = when {
                                primary.isFull || primary.levelPercent >= 100 -> "Battery Full · 100%"
                                primary.estimatedMinutesToFull != null -> {
                                    val mins = primary.estimatedMinutesToFull
                                    if (mins >= 60) {
                                        "Full in ~${mins / 60} h ${"%02d".format(mins % 60)} min (estimate)"
                                    } else {
                                        "≈ $mins min to full (estimate)"
                                    }
                                }
                                primary.isEstimatingChargeTime -> "Calculating time to full…"
                                else -> primary.pluggedLabel
                            }
                            Text(
                                text = timeToFullText,
                                color = Color.White.copy(alpha = 0.78f),
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                    }
                }

                is IslandActivity.CalendarEvent -> {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(13.dp))
                                    .background(IslandColors.AccentCyan.copy(alpha = 0.24f))
                                    .border(0.85.dp, IslandColors.AccentCyan.copy(alpha = 0.65f), RoundedCornerShape(13.dp))
                            ) {
                                Icon(Icons.Filled.Event, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp))
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = primary.title,
                                    color = Color.White,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = buildString {
                                        append(if (primary.minutesUntilStart <= 0) "Happening now" else "Starts in ${primary.minutesUntilStart}m")
                                        if (primary.location.isNotBlank()) append(" · ${primary.location}")
                                    },
                                    color = IslandColors.AccentCyan,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (!primary.isJoinEnabled) {
                                Text(
                                    text = "Starts in ${primary.minutesUntilStart.coerceAtLeast(1)} min",
                                    color = Color.White.copy(alpha = 0.68f),
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            LiquidGlassActionCapsule(
                                label = "Dismiss",
                                accentColor = IslandColors.AccentCyan,
                                solidDark = solidDark,
                                onClick = {
                                    onRequestHaptic()
                                    app.calendarMonitor.dismissEvent(primary.eventId)
                                    app.islandController.collapse()
                                }
                            )
                            LiquidGlassActionCapsule(
                                label = "Join",
                                accentColor = IslandColors.AccentCyan,
                                highlighted = primary.isJoinEnabled,
                                solidDark = solidDark,
                                enabled = primary.isJoinEnabled,
                                onClick = {
                                    onRequestHaptic()
                                    val url = primary.joinUrl
                                    val uri = if (!url.isNullOrBlank()) Uri.parse(url)
                                    else android.content.ContentUris.withAppendedId(android.provider.CalendarContract.Events.CONTENT_URI, primary.eventId)
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    }
                                    app.islandController.collapse()
                                },
                                modifier = Modifier.testTag("calendar_join_capsule")
                            )
                        }
                    }
                }

                is IslandActivity.DownloadProgress -> {
                    val pct = if (primary.max > 0) ((primary.progress * 100) / primary.max).coerceIn(0, 100) else 0
                    val frac = if (primary.max > 0) (primary.progress.toFloat() / primary.max.toFloat()).coerceIn(0.04f, 1f) else 0.5f
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        LiquidGlassGaugeRing(
                            progress = frac,
                            accentColor = IslandColors.AccentCyan,
                            centerPrimary = if (primary.indeterminate) "..." else "$pct%",
                            centerCaption = "FILE",
                            sizeDp = 78f,
                            strokeDp = 5.5f
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = primary.title.ifBlank { primary.appName },
                                color = Color.White,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = listOf(primary.appName, primary.speedText, primary.etaText).filter { it.isNotBlank() }.joinToString(" · "),
                                color = Color.White.copy(alpha = 0.76f),
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.14f))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(frac)
                                        .height(6.dp)
                                        .clip(CircleShape)
                                        .background(Brush.horizontalGradient(listOf(IslandColors.AccentCyan.copy(alpha = 0.65f), IslandColors.AccentCyan)))
                                )
                            }
                        }
                    }
                }

                is IslandActivity.ScreenRecording -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .background(if (solidDark) Color(0xFF1E1A20) else Color(0x20FF3B30))
                            .border(0.85.dp, IslandColors.AccentRed.copy(alpha = 0.52f), RoundedCornerShape(18.dp))
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(IslandColors.AccentRed.copy(alpha = 0.24f))
                                    .border(1.dp, IslandColors.AccentRed, CircleShape)
                            ) {
                                Icon(Icons.Filled.FiberManualRecord, contentDescription = null, tint = IslandColors.AccentRed, modifier = Modifier.size(18.dp))
                            }
                            Column {
                                Text("Screen Recording", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    text = if (primary.isCountdown) "Starting in ${primary.countdownSec}..." else TimerEngine.formatDuration(primary.elapsedMs),
                                    style = TextStyle(color = IslandColors.AccentRed, fontSize = 15.sp, fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum")
                                )
                            }
                        }
                        LiquidGlassActionCapsule(
                            label = "Stop REC",
                            accentColor = IslandColors.AccentRed,
                            highlighted = true,
                            solidDark = solidDark,
                            onClick = {
                                onRequestHaptic()
                                app.soundManager.playToggle(isOn = false)
                                ScreenRecorderManager.stopRecording(context)
                                app.islandController.collapse()
                            }
                        )
                    }
                }

                is IslandActivity.Volume -> {
                    val volColor = if (primary.isMuted) IslandColors.AccentRed else IslandColors.AccentCyan
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        LiquidGlassGaugeRing(
                            progress = if (primary.isMuted) 0f else (primary.streamPercent / 100f).coerceIn(0f, 1f),
                            accentColor = volColor,
                            centerPrimary = if (primary.isMuted) "MUTE" else "${primary.streamPercent}%",
                            centerCaption = primary.outputLabel.take(10).uppercase(),
                            sizeDp = 82f,
                            strokeDp = 5.5f
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceEvenly,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                LiquidGlassOrbButton(
                                    onClick = {
                                        onRequestHaptic()
                                        app.audioSystemMonitor.stepMusicVolume(raise = false)
                                    },
                                    sizeDp = 38f,
                                    accentColor = volColor,
                                    solidDark = solidDark
                                ) {
                                    Icon(Icons.Filled.Remove, contentDescription = "Volume down", tint = Color.White, modifier = Modifier.size(18.dp))
                                }
                                LiquidGlassOrbButton(
                                    onClick = {
                                        onRequestHaptic()
                                        app.audioSystemMonitor.toggleMusicMute()
                                    },
                                    sizeDp = 42f,
                                    accentColor = volColor,
                                    highlighted = primary.isMuted,
                                    solidDark = solidDark
                                ) {
                                    Icon(
                                        imageVector = if (primary.isMuted) Icons.Filled.VolumeOff else Icons.Filled.VolumeUp,
                                        contentDescription = "Mute volume",
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                LiquidGlassOrbButton(
                                    onClick = {
                                        onRequestHaptic()
                                        app.audioSystemMonitor.stepMusicVolume(raise = true)
                                    },
                                    sizeDp = 38f,
                                    accentColor = volColor,
                                    solidDark = solidDark
                                ) {
                                    Icon(Icons.Filled.Add, contentDescription = "Volume up", tint = Color.White, modifier = Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                }

                else -> {
                    // §2 Live Home for MEDIUM no-activity state sharing the hoisted 20s mediumClockTickMs ticker
                    val clockText = mediumNowClockLabel
                    val dateText = remember(mediumClockTickMs) {
                        SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(Date(mediumClockTickMs))
                    }
                    val batPct = state.batteryLevelPercent.coerceIn(0, 100)
                    val liveMoment = resolveIdleLiveMomentLabel(state)
                    val batColor = liveMoment?.second
                        ?: if (batPct in 1..19) IslandColors.AccentRed else IslandColors.AccentGreen
                    val batLabel = liveMoment?.first ?: if (batPct > 0) "$batPct%" else "--%"
                    val nextAlarmLabel = remember(mediumClockTickMs) {
                        val am = context.getSystemService(Context.ALARM_SERVICE) as? android.app.AlarmManager
                        val trig = runCatching { am?.nextAlarmClock?.triggerTime }.getOrNull()
                        if (trig != null && trig > 0L) {
                            SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(trig))
                        } else null
                    }
                    val latestNotif = state.notificationsHistory.firstOrNull()
                    val hero = resolveMediumLiveHero(
                        alertSubtitle = (primary as? IslandActivity.Alert)?.subtitle,
                        mediaTitle = mediaState.title,
                        mediaArtist = mediaState.artist,
                        hasMediaSession = mediaState.hasActiveSession && mediaState.title.isNotBlank(),
                        isTimerActive = timerState.isRunning || timerState.remainingMs > 0L,
                        timerRemainingLabel = TimerEngine.formatDuration(timerState.remainingMs),
                        isFocusMode = timerState.isFocusMode,
                        latestNotifApp = latestNotif?.appName,
                        latestNotifText = latestNotif?.text?.ifBlank { latestNotif.title },
                        nextAlarmLabel = nextAlarmLabel
                    )

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("medium_live_home"),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // 1. Live status row: tabular HH:MM clock + date + battery chip
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Text(
                                    text = clockText,
                                    style = TextStyle(
                                        color = Color.White,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFeatureSettings = "tnum"
                                    ),
                                    maxLines = 1,
                                    modifier = Modifier.testTag("medium_live_clock")
                                )
                                Text(
                                    text = dateText,
                                    color = Color.White.copy(alpha = 0.72f),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(batColor.copy(alpha = 0.18f))
                                    .border(0.75.dp, batColor.copy(alpha = 0.52f), CircleShape)
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                                    .testTag("medium_live_battery_chip")
                            ) {
                                if (state.isBatteryCharging) {
                                    Icon(Icons.Filled.Bolt, contentDescription = "Charging", tint = batColor, modifier = Modifier.size(12.dp))
                                }
                                Text(
                                    text = batLabel,
                                    style = TextStyle(
                                        color = batColor,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFeatureSettings = "tnum"
                                    ),
                                    maxLines = 1
                                )
                            }
                        }

                        // 2. Single priority live hero row (now-playing -> timer -> notif -> alarm -> PixelMusic fallback)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 44.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(if (solidDark) Color(0xFF1D2029) else Color(0x1EFFFFFF))
                                .border(0.75.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(14.dp))
                                .clickable {
                                    onRequestHaptic()
                                    when (hero.kind) {
                                        MediumLiveHeroKind.MUSIC, MediumLiveHeroKind.FALLBACK -> {
                                            val pm = context.packageManager
                                            val launch = runCatching { pm.getLaunchIntentForPackage("com.unshoo.pixelmusic") }.getOrNull()
                                            if (hero.kind == MediumLiveHeroKind.FALLBACK && launch != null) {
                                                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                                runCatching { context.startActivity(launch) }
                                                app.islandController.collapse()
                                            } else {
                                                app.islandController.expand(IslandTab.MUSIC)
                                            }
                                        }
                                        MediumLiveHeroKind.TIMER -> app.islandController.expand(IslandTab.TIMER)
                                        MediumLiveHeroKind.NOTIFICATION -> app.islandController.expand(IslandTab.ALERTS)
                                        MediumLiveHeroKind.ALARM -> app.islandController.expand(IslandTab.TIMER)
                                        MediumLiveHeroKind.ALERT -> app.islandController.expand()
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .testTag("medium_live_hero_row")
                        ) {
                            val heroIcon = when (hero.kind) {
                                MediumLiveHeroKind.MUSIC, MediumLiveHeroKind.FALLBACK -> Icons.Filled.MusicNote
                                MediumLiveHeroKind.TIMER -> Icons.Filled.Timer
                                MediumLiveHeroKind.NOTIFICATION, MediumLiveHeroKind.ALERT -> Icons.Filled.Notifications
                                MediumLiveHeroKind.ALARM -> Icons.Filled.Alarm
                            }
                            val heroTint = when (hero.kind) {
                                MediumLiveHeroKind.MUSIC, MediumLiveHeroKind.FALLBACK -> musicAccent
                                MediumLiveHeroKind.TIMER -> IslandColors.AccentRed
                                MediumLiveHeroKind.NOTIFICATION, MediumLiveHeroKind.ALERT -> accentColor
                                MediumLiveHeroKind.ALARM -> IslandColors.AccentAmber
                            }
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(heroTint.copy(alpha = 0.22f))
                            ) {
                                Icon(heroIcon, contentDescription = null, tint = heroTint, modifier = Modifier.size(16.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = hero.title,
                                    style = TextStyle(
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFeatureSettings = if (hero.kind == MediumLiveHeroKind.TIMER || hero.kind == MediumLiveHeroKind.ALARM) "tnum" else null
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (hero.subtitle.isNotBlank()) {
                                    Text(
                                        text = hero.subtitle,
                                        color = Color.White.copy(alpha = 0.72f),
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            if (hero.kind == MediumLiveHeroKind.MUSIC) {
                                LiquidGlassOrbButton(
                                    onClick = {
                                        onRequestHaptic()
                                        app.mediaHub.togglePlayPause()
                                    },
                                    sizeDp = 32f,
                                    accentColor = musicAccent,
                                    highlighted = mediaState.isPlaying,
                                    solidDark = solidDark
                                ) {
                                    Icon(
                                        imageVector = if (mediaState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                        contentDescription = "Play pause",
                                        tint = Color.White,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            } else if (hero.kind == MediumLiveHeroKind.TIMER) {
                                LiquidGlassOrbButton(
                                    onClick = {
                                        onRequestHaptic()
                                        if (timerState.isRunning) app.timerEngine.pauseTimer() else app.timerEngine.resumeTimer()
                                    },
                                    sizeDp = 32f,
                                    accentColor = IslandColors.AccentRed,
                                    highlighted = timerState.isRunning,
                                    solidDark = solidDark
                                ) {
                                    Icon(
                                        imageVector = if (timerState.isRunning) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                        contentDescription = "Toggle timer",
                                        tint = Color.White,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }

                        // 3. Compact Quick Modules row: 5 tiles (40dp icons, >=11sp labels, >=44dp tap targets)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            settings.enabledTabs.filter { settings.isTabMasterEnabled(it) }.take(5).forEach { tab ->
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(3.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 52.dp)
                                        .clip(RoundedCornerShape(13.dp))
                                        .clickable {
                                            onRequestHaptic()
                                            app.islandController.expand(tab)
                                        }
                                        .padding(vertical = 2.dp)
                                        .testTag("medium_quick_${tab.name.lowercase()}")
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(RoundedCornerShape(13.dp))
                                            .background(
                                                if (solidDark) Brush.verticalGradient(listOf(Color(0xFF252832), Color(0xFF191B22)))
                                                else Brush.verticalGradient(listOf(Color(0x2CFFFFFF), Color(0x16121622)))
                                            )
                                            .border(
                                                width = 0.85.dp,
                                                brush = Brush.linearGradient(
                                                    colors = listOf(Color.White.copy(alpha = 0.34f), accentColor.copy(alpha = 0.24f))
                                                ),
                                                shape = RoundedCornerShape(13.dp)
                                            )
                                    ) {
                                        Icon(tabIcon(tab), contentDescription = tab.title, tint = Color.White, modifier = Modifier.size(18.dp))
                                    }
                                    Text(
                                        text = tab.title,
                                        color = Color.White.copy(alpha = 0.84f),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun maxPanelHeightForTab(tab: IslandTab) =
    if (tab == IslandTab.TOOLS) 220.dp else 216.dp

private fun stageAccentForTab(
    tab: IslandTab,
    accentColor: Color,
    musicAccent: Color
): Color = when (tab) {
    IslandTab.MUSIC -> musicAccent
    IslandTab.TIMER -> IslandColors.AccentRed
    IslandTab.TOOLS -> IslandColors.AccentCyan
    IslandTab.VAULT -> IslandColors.ElectricBlue
    IslandTab.NOTES -> IslandColors.AccentLime
    IslandTab.MEMO -> IslandColors.AccentPurple
    IslandTab.ALERTS -> accentColor
    IslandTab.CLIPS -> IslandColors.AccentAmber
    IslandTab.SEARCH -> accentColor
}

/**
 * Stage-2 Expanded Dynamic Island Card rebuilt genuinely new in Liquid Glass UI language:
 * - Optical camera-clear top bezel dock with backlit collapse orb, active tab glass pill, live status peek, and settings orb
 * - Dual-layer frosted stage viewport with specular rim glint, horizontal swipe navigation, and shared 216dp content budget
 * - Luminous single BottomChooserBar dock below
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ExpandedIslandCard(
    app: DynamicIslandApp,
    state: IslandState,
    settings: IslandSettings,
    exclusionZone: ExclusionZone = DeadZoneGeometry.fromSyntheticHole(settings.cutoutWidthDp, settings.cutoutHeightDp),
    accentColor: Color,
    musicAccent: Color = accentColor,
    effectivePillStyle: PillStyle = if (settings.solidFallback) PillStyle.BLACK else settings.pillStyle,
    crossWindowBlurSupported: Boolean = false,
    effectiveStyle: AnimationStyle = AnimationStyle.FRUIT,
    elasticity: Float = settings.animationElasticity,
    durationScale: Float = settings.animationSpeed,
    drawOwnChrome: Boolean = true,
    headerAlphaProvider: () -> Float = { 1f },
    contentAlphaProvider: () -> Float = { 1f },
    contentOffsetYDProvider: () -> Float = { 0f },
    chooserAlphaProvider: () -> Float = { 1f },
    onRequestHaptic: () -> Unit = {},
    onOpenAppSettings: () -> Unit = {}
) {
    val mediaState by app.mediaHub.state.collectAsState()
    val timerState by app.timerEngine.state.collectAsState()

    val holeW = exclusionZone.holeWidthDp.coerceAtLeast(settings.cutoutWidthDp)
    val holeH = exclusionZone.holeHeightDp.coerceAtLeast(settings.cutoutHeightDp)
    val cardCornerDp = settings.expandedCornerRadiusDp.coerceIn(
        com.example.system.SettingsRepository.MIN_EXPANDED_CORNER_RADIUS_DP,
        com.example.system.SettingsRepository.MAX_EXPANDED_CORNER_RADIUS_DP
    )
    val cardShape = RoundedCornerShape(cardCornerDp.dp)
    val useGlassSurface = effectivePillStyle != PillStyle.BLACK
    val solidSurface = !useGlassSurface
    val tabAccent = stageAccentForTab(state.activeTab, accentColor, musicAccent)
    val maxCardWidthDp = remember(exclusionZone.screenWidthPx, exclusionZone.density) {
        DeadZoneGeometry.boundedCardWidthDp(
            screenWidthPx = exclusionZone.screenWidthPx,
            density = exclusionZone.density,
            desiredMaxDp = DeadZoneGeometry.FULL_MAX_WIDTH_DP
        )
    }

    val outerShellChrome = if (drawOwnChrome) {
        Modifier.islandGlassChrome(
            shape = cardShape,
            pillStyle = effectivePillStyle,
            glassDensity = settings.glassDensity,
            reduceGlass = settings.reduceGlass,
            solidFallback = settings.solidFallback,
            accentColor = tabAccent,
            isHighlighted = state.isDragOverIsland,
            backdrop = LocalAppBackdrop.current,
            crossWindowBlurActive = crossWindowBlurSupported
        )
    } else {
        Modifier
    }

    Column(
        modifier = Modifier
            .widthIn(max = maxCardWidthDp.dp)
            .fillMaxWidth()
            .padding(horizontal = if (drawOwnChrome) 12.dp else 0.dp)
            .heightIn(max = DeadZoneGeometry.FULL_MAX_HEIGHT_DP.dp)
            .then(outerShellChrome)
            .drawBehind {
                if (!solidSurface) {
                    // Subtle optical rim aura near bottom corners only (never washes the top bezel)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(tabAccent.copy(alpha = 0.14f), Color.Transparent),
                            center = Offset(size.width * 0.84f, size.height * 0.88f),
                            radius = size.width * 0.44f
                        ),
                        center = Offset(size.width * 0.84f, size.height * 0.88f),
                        radius = size.width * 0.44f
                    )
                }
            }
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
                onLongClick = {
                    onRequestHaptic()
                    when (settings.expandedLongPressGesture) {
                        ExpandedSwipeAction.COLLAPSE -> app.islandController.collapse()
                        ExpandedSwipeAction.DISMISS -> app.islandController.dismissActiveNotification()
                        ExpandedSwipeAction.NEXT_NOTIFICATION -> app.islandController.nextNotification()
                        ExpandedSwipeAction.NONE -> onOpenAppSettings()
                    }
                }
            )
            .padding(bottom = 5.dp)
            .testTag("expanded_island_card")
    ) {
        ExpandedTopGlassBezel(
            holeW = holeW,
            holeH = holeH,
            exclusionZone = exclusionZone,
            activeTab = state.activeTab,
            primaryActivity = state.primaryActivity,
            mediaState = mediaState,
            accentColor = accentColor,
            musicAccent = musicAccent,
            stageAccent = tabAccent,
            solidSurface = solidSurface,
            headerAlphaProvider = headerAlphaProvider,
            onCollapse = {
                onRequestHaptic()
                app.islandController.collapse()
            },
            onSelectLiveTab = { tab ->
                onRequestHaptic()
                app.islandController.selectTab(tab)
            },
            onOpenSettings = {
                onRequestHaptic()
                app.soundManager.playTap()
                app.islandController.collapse()
                onOpenAppSettings()
            }
        )

        ExpandedTabBodyStage(
            app = app,
            state = state,
            settings = settings,
            mediaState = mediaState,
            timerState = timerState,
            accentColor = accentColor,
            musicAccent = musicAccent,
            stageAccent = tabAccent,
            useGlass = useGlassSurface,
            effectiveStyle = effectiveStyle,
            contentAlphaProvider = contentAlphaProvider,
            contentOffsetYDProvider = contentOffsetYDProvider,
            onRequestHaptic = onRequestHaptic,
            onOpenAppSettings = onOpenAppSettings,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .padding(horizontal = 12.dp, vertical = 2.dp)
                .heightIn(max = maxPanelHeightForTab(state.activeTab))
        )

        Spacer(Modifier.height(4.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    val a = chooserAlphaProvider()
                    alpha = a
                    translationY = (1f - a) * 8.dp.toPx()
                }
        ) {
            BottomChooserBar(
                settings = settings,
                activeTab = state.activeTab,
                isMoreOpen = state.isMoreRowOpen,
                accentColor = tabAccent,
                useLightGlass = useGlassSurface,
                onSelectTab = { tab ->
                    onRequestHaptic()
                    app.islandController.selectTab(tab)
                },
                onToggleMore = {
                    onRequestHaptic()
                    app.islandController.toggleMoreRow()
                }
            )
        }
    }
}

@Composable
private fun ExpandedTopGlassBezel(
    holeW: Float,
    holeH: Float,
    exclusionZone: ExclusionZone,
    activeTab: IslandTab,
    primaryActivity: IslandActivity?,
    mediaState: MediaUiState,
    accentColor: Color,
    musicAccent: Color,
    stageAccent: Color,
    solidSurface: Boolean,
    headerAlphaProvider: () -> Float,
    onCollapse: () -> Unit,
    onSelectLiveTab: (IslandTab) -> Unit,
    onOpenSettings: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height((holeH + 10f).coerceAtLeast(42f).dp)
            .padding(horizontal = 14.dp)
            .graphicsLayer {
                val reveal = headerAlphaProvider()
                alpha = reveal
                translationY = (1f - reveal) * -4.dp.toPx()
            },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            modifier = Modifier
                .widthIn(max = 118.dp)
                .debugCameraDeadZoneGuard(exclusionZone, "expanded_header_left")
        ) {
            LiquidGlassOrbButton(
                onClick = onCollapse,
                modifier = Modifier.testTag("expanded_collapse_orb"),
                sizeDp = 28f,
                accentColor = stageAccent,
                solidDark = solidSurface,
                contentDescription = "Collapse island"
            ) {
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowUp,
                    contentDescription = "Collapse island",
                    tint = Color.White,
                    modifier = Modifier.size(17.dp)
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                modifier = Modifier
                    .clip(CircleShape)
                    .background(
                        if (solidSurface) SolidColor(Color(0xFF1E222B))
                        else Brush.horizontalGradient(listOf(stageAccent.copy(alpha = 0.22f), Color(0x16FFFFFF)))
                    )
                    .border(0.75.dp, stageAccent.copy(alpha = 0.56f), CircleShape)
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            ) {
                Icon(tabIcon(activeTab), contentDescription = null, tint = stageAccent, modifier = Modifier.size(12.dp))
                Text(
                    text = activeTab.title,
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(Modifier.width((holeW + 16f).dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
            modifier = Modifier
                .widthIn(max = 154.dp)
                .debugCameraDeadZoneGuard(exclusionZone, "expanded_header_right")
        ) {
            if (primaryActivity != null) {
                val liveTab = when (primaryActivity) {
                    is IslandActivity.Music -> IslandTab.MUSIC
                    is IslandActivity.Timer -> IslandTab.TIMER
                    is IslandActivity.VoiceRecording -> IslandTab.MEMO
                    is IslandActivity.ScreenRecording, is IslandActivity.Volume -> IslandTab.TOOLS
                    else -> IslandTab.ALERTS
                }
                val liveLabel = when (primaryActivity) {
                    is IslandActivity.Music -> if (mediaState.isPlaying) "Playing" else "Paused"
                    is IslandActivity.Timer -> TimerEngine.formatDuration(primaryActivity.remainingMs)
                    is IslandActivity.Charging -> "${primaryActivity.levelPercent}%"
                    is IslandActivity.NotificationPreview -> primaryActivity.appName.ifBlank { primaryActivity.title }
                    is IslandActivity.Alert -> resolveCompactAlertTitle(
                        title = primaryActivity.title,
                        availableWidthDp = EXPANDED_HEADER_LIVE_CHIP_TEXT_MAX_DP
                    )
                    is IslandActivity.VoiceRecording -> TimerEngine.formatDuration(primaryActivity.elapsedMs)
                    is IslandActivity.DownloadProgress -> if (primaryActivity.max > 0) "${(primaryActivity.progress * 100 / primaryActivity.max).coerceIn(0, 100)}%" else "Saving"
                    is IslandActivity.ScreenRecording -> if (primaryActivity.isCountdown) "REC ${primaryActivity.countdownSec}" else TimerEngine.formatDuration(primaryActivity.elapsedMs)
                    is IslandActivity.Volume -> if (primaryActivity.isMuted) "Muted" else "${primaryActivity.streamPercent}%"
                    is IslandActivity.CalendarEvent -> if (primaryActivity.minutesUntilStart <= 0) "Now" else "${primaryActivity.minutesUntilStart}m"
                }
                val liveTint = activityAccent(primaryActivity, accentColor, musicAccent)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier
                        .widthIn(max = 114.dp)
                        .clip(CircleShape)
                        .background(if (solidSurface) Color(0xFF1E222B) else liveTint.copy(alpha = 0.22f))
                        .border(0.75.dp, liveTint.copy(alpha = 0.62f), CircleShape)
                        .clickable { onSelectLiveTab(liveTab) }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Box(Modifier.size(5.dp).clip(CircleShape).background(liveTint))
                    Text(
                        text = liveLabel,
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                        overflow = if (primaryActivity is IslandActivity.Alert) TextOverflow.Visible else TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("expanded_header_live_chip_label")
                    )
                }
            }
            LiquidGlassOrbButton(
                onClick = onOpenSettings,
                modifier = Modifier.testTag("expanded_settings_orb"),
                sizeDp = 28f,
                accentColor = stageAccent,
                solidDark = solidSurface,
                contentDescription = "Open Settings"
            ) {
                Icon(Icons.Filled.Settings, contentDescription = "Open Settings", tint = Color.White.copy(alpha = 0.90f), modifier = Modifier.size(15.dp))
            }
        }
    }
}

@Composable
private fun ExpandedTabBodyStage(
    app: DynamicIslandApp,
    state: IslandState,
    settings: IslandSettings,
    mediaState: MediaUiState,
    timerState: TimerUiState,
    accentColor: Color,
    musicAccent: Color,
    stageAccent: Color,
    useGlass: Boolean,
    effectiveStyle: AnimationStyle,
    contentAlphaProvider: () -> Float,
    contentOffsetYDProvider: () -> Float,
    onRequestHaptic: () -> Unit,
    onOpenAppSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val viewportShape = RoundedCornerShape(IslandColors.ExpandedInnerSheetRadius)
    val viewportBrush = if (!useGlass) {
        Brush.verticalGradient(colors = listOf(Color(0xFF191C24), Color(0xFF12141A)))
    } else {
        Brush.verticalGradient(
            colors = listOf(
                Color(0x16FFFFFF),
                Color(0x0C121622),
                stageAccent.copy(alpha = 0.06f)
            )
        )
    }
    val viewportBorder = Brush.linearGradient(
        colors = if (!useGlass) {
            listOf(Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0.05f))
        } else {
            listOf(Color.White.copy(alpha = 0.34f), stageAccent.copy(alpha = 0.38f), Color.White.copy(alpha = 0.10f))
        }
    )

    val swipeModifier = if (state.activeTab == IslandTab.ALERTS || state.primaryActivity is IslandActivity.NotificationPreview) {
        Modifier.pointerInput(state.activeTab, state.primaryActivity?.id, settings.expandedSwipeLeftGesture, settings.expandedSwipeRightGesture) {
            var accumulatedDx = 0f
            detectHorizontalDragGestures(
                onDragStart = { accumulatedDx = 0f },
                onHorizontalDrag = { _, delta -> accumulatedDx += delta },
                onDragEnd = {
                    val chosen = when {
                        accumulatedDx > 90f -> settings.expandedSwipeRightGesture
                        accumulatedDx < -90f -> settings.expandedSwipeLeftGesture
                        else -> ExpandedSwipeAction.NONE
                    }
                    when (chosen) {
                        ExpandedSwipeAction.NEXT_NOTIFICATION -> {
                            onRequestHaptic()
                            app.islandController.nextNotification()
                        }
                        ExpandedSwipeAction.DISMISS -> {
                            onRequestHaptic()
                            app.islandController.dismissActiveNotification()
                        }
                        ExpandedSwipeAction.COLLAPSE -> {
                            onRequestHaptic()
                            app.islandController.collapse()
                        }
                        ExpandedSwipeAction.NONE -> Unit
                    }
                }
            )
        }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .clip(viewportShape)
            .background(viewportBrush)
            .border(0.85.dp, viewportBorder, viewportShape)
            .drawBehind {
                if (useGlass) {
                    drawLine(
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color.Transparent, Color.White.copy(alpha = 0.38f), Color.Transparent)
                        ),
                        start = Offset(size.width * 0.10f, 1.dp.toPx()),
                        end = Offset(size.width * 0.90f, 1.dp.toPx()),
                        strokeWidth = 0.9.dp.toPx()
                    )
                }
            }
            .graphicsLayer {
                val reveal = contentAlphaProvider()
                val scale = 0.96f + 0.04f * reveal
                alpha = reveal
                scaleX = scale
                scaleY = scale
                translationY = contentOffsetYDProvider() * density
            }
            .then(swipeModifier)
    ) {
        AnimatedContent(
            targetState = state.activeTab,
            transitionSpec = {
                MotionTokens.tabSwitchEnterTransition(effectiveStyle) togetherWith
                    MotionTokens.tabSwitchExitTransition(effectiveStyle)
            },
            label = "island_tab_content"
        ) { activeTab ->
            when (activeTab) {
                IslandTab.MUSIC -> MusicExpandedView(
                    state = mediaState,
                    accentColor = musicAccent,
                    rotateAlbumArt = settings.rotateAlbumArt,
                    expandedMarqueeEnabled = settings.expandedLyricsMarquee,
                    lyricsOffsetMs = settings.lyricsOffsetMs,
                    useGlass = useGlass,
                    onTogglePlayPause = {
                        onRequestHaptic()
                        if (mediaState.isPlaying) app.soundManager.playMusicPause() else app.soundManager.playMusicPlay()
                        app.mediaHub.togglePlayPause()
                    },
                    onPrevious = {
                        onRequestHaptic()
                        app.soundManager.playMusicNext()
                        app.mediaHub.skipPrevious()
                    },
                    onNext = {
                        onRequestHaptic()
                        app.soundManager.playMusicNext()
                        app.mediaHub.skipNext()
                    },
                    onSeekTo = { pos -> app.mediaHub.seekTo(pos) },
                    onToggleShuffle = {
                        onRequestHaptic()
                        app.soundManager.playToggle(!mediaState.isShuffled)
                        app.mediaHub.sendShuffleCommand()
                    },
                    onCycleRepeat = {
                        onRequestHaptic()
                        app.soundManager.playTap()
                        app.mediaHub.sendRepeatCommand()
                    },
                    onToggleLike = {
                        onRequestHaptic()
                        app.soundManager.playToggle(!mediaState.isLiked)
                        app.mediaHub.sendLikeCommand()
                    },
                    onOpenPlayer = {
                        onRequestHaptic()
                        app.soundManager.playTap()
                        app.mediaHub.openPlayerApp()
                        app.islandController.collapse()
                    },
                    onOpenLyricsSettings = {
                        onRequestHaptic()
                        app.islandController.collapse()
                        onOpenAppSettings()
                    }
                )

                IslandTab.TIMER -> TimerStopwatchPanel(
                    state = timerState,
                    accentColor = stageAccent,
                    useGlass = useGlass,
                    onPickerChanged = { h, m, s -> app.timerEngine.setPickerDuration(h, m, s) },
                    onStartTimer = { app.timerEngine.startTimer() },
                    onPauseTimer = { app.timerEngine.pauseTimer() },
                    onResumeTimer = { app.timerEngine.resumeTimer() },
                    onCancelTimer = { app.timerEngine.cancelTimer() },
                    onStartStopwatch = { app.timerEngine.startStopwatch() },
                    onPauseStopwatch = { app.timerEngine.pauseStopwatch() },
                    onResetStopwatch = { app.timerEngine.resetStopwatch() },
                    onLapStopwatch = { app.timerEngine.lapStopwatch() },
                    onHaptic = onRequestHaptic,
                    onTimerSetSound = { app.soundManager.playTimerSet() },
                    onStartSleepTimer = { durationMs -> app.timerEngine.startSleepTimer(durationMs) },
                    focusTimerEnabled = settings.focusTimerEnabled,
                    onStartFocusTimer = { app.timerEngine.startFocusTimer() },
                    onAddTime = { deltaMs -> app.timerEngine.addTime(deltaMs) }
                )

                IslandTab.SEARCH -> SearchIslandPanel(
                    app = app,
                    accentColor = stageAccent,
                    useGlass = useGlass,
                    onCollapse = { app.islandController.collapse() }
                )

                IslandTab.TOOLS -> ToolsIslandPanel(
                    app = app,
                    settings = settings,
                    accentColor = stageAccent,
                    isScreenRecording = state.activityQueue.any { it is IslandActivity.ScreenRecording },
                    useGlass = useGlass,
                    onHaptic = onRequestHaptic,
                    onCollapse = { app.islandController.collapse() }
                )

                IslandTab.VAULT -> VaultIslandPanel(
                    app = app,
                    accentColor = stageAccent,
                    useGlass = useGlass,
                    onCollapse = { app.islandController.collapse() }
                )

                IslandTab.CLIPS -> ClipsIslandPanel(
                    app = app,
                    accentColor = stageAccent,
                    useGlass = useGlass
                )

                IslandTab.NOTES -> NotesIslandPanel(
                    app = app,
                    accentColor = stageAccent,
                    useGlass = useGlass
                )

                IslandTab.MEMO -> MemoIslandPanel(
                    app = app,
                    accentColor = stageAccent,
                    useGlass = useGlass
                )

                IslandTab.ALERTS -> AlertsIslandPanel(
                    app = app,
                    state = state,
                    accentColor = stageAccent,
                    useGlass = useGlass
                )
            }
        }
    }
}

@Composable
fun BottomChooserBar(
    settings: IslandSettings,
    activeTab: IslandTab,
    isMoreOpen: Boolean,
    accentColor: Color,
    useLightGlass: Boolean,
    onSelectTab: (IslandTab) -> Unit,
    onToggleMore: () -> Unit
) {
    val orderedActive = settings.enabledTabs.filter { settings.isTabMasterEnabled(it) }
    val mainTabs = orderedActive.take(5)
    val moreTabs = orderedActive.drop(5)

    // Translucent frosted glass chooser capsule matching bar-v2-01 + sb-02 frame 6 dock styling
    val dockShape = RoundedCornerShape(IslandColors.ExpandedInnerSheetRadius)
    val dockBackdrop = LocalAppBackdrop.current
    val dockBackdropMod = if (useLightGlass && dockBackdrop != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Modifier.drawBackdrop(
            backdrop = dockBackdrop,
            shape = { dockShape },
            effects = { backdropBlur(radius = 16.dp.toPx()) }
        )
    } else {
        Modifier
    }
    val chooserBg = if (!useLightGlass) {
        Brush.verticalGradient(colors = listOf(Color(0xFF1A1B20), Color(0xFF121317)))
    } else {
        Brush.verticalGradient(colors = listOf(Color(0x2EFFFFFF), Color(0x48121622)))
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp, max = 50.dp)
            .padding(horizontal = 10.dp)
            .clip(dockShape)
            .then(dockBackdropMod)
            .background(chooserBg)
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.48f),
                        accentColor.copy(alpha = 0.62f),
                        Color.White.copy(alpha = 0.18f)
                    )
                ),
                shape = dockShape
            )
            .padding(horizontal = 4.dp, vertical = 3.dp)
    ) {
        val showMore = isMoreOpen && moreTabs.isNotEmpty()
        AnimatedContent(
            targetState = showMore,
            transitionSpec = {
                (fadeIn(tween(140)) + slideInVertically(tween(150)) { if (targetState) it / 2 else -it / 2 })
                    .togetherWith(fadeOut(tween(100)))
            },
            label = "bottom_chooser_row_mode"
        ) { morePage ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val visibleTabs = if (morePage) moreTabs else mainTabs
                visibleTabs.forEach { tab ->
                    ChooserChip(
                        tab = tab,
                        selected = activeTab == tab,
                        accentColor = accentColor,
                        onClick = { onSelectTab(tab) }
                    )
                }
                if (moreTabs.isNotEmpty()) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier
                            .widthIn(min = 44.dp)
                            .heightIn(min = 36.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (morePage) Brush.verticalGradient(listOf(accentColor.copy(alpha = 0.34f), accentColor.copy(alpha = 0.14f)))
                                else SolidColor(Color.Transparent)
                            )
                            .clickable(onClick = onToggleMore)
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                            .testTag("chooser_more_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreHoriz,
                            contentDescription = if (morePage) "Main tabs" else "More tabs",
                            tint = if (morePage) Color.White else IslandColors.TextSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (morePage) "Back" else "More",
                            fontSize = 11.sp,
                            lineHeight = 12.sp,
                            color = if (morePage) Color.White else IslandColors.TextSecondary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChooserChip(
    tab: IslandTab,
    selected: Boolean,
    accentColor: Color,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scaleState = animateFloatAsState(
        targetValue = when {
            pressed -> MotionTokens.TAP_SQUISH_SCALE
            selected -> 1.04f
            else -> 1.0f
        },
        animationSpec = MotionTokens.spatialFast(),
        label = "chip_scale"
    )
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .widthIn(min = 46.dp)
            .heightIn(min = 38.dp)
            .graphicsLayer {
                val s = scaleState.value
                scaleX = s
                scaleY = s
            }
            .then(
                if (selected) {
                    Modifier.drawBehind {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(accentColor.copy(alpha = 0.32f), Color.Transparent)
                            ),
                            radius = size.maxDimension * 0.65f
                        )
                    }
                } else {
                    Modifier
                }
            )
            .clip(RoundedCornerShape(13.dp))
            .background(
                if (selected) Brush.verticalGradient(listOf(accentColor.copy(alpha = 0.34f), accentColor.copy(alpha = 0.14f)))
                else SolidColor(Color.Transparent)
            )
            .then(
                if (selected) Modifier.border(0.75.dp, accentColor.copy(alpha = 0.56f), RoundedCornerShape(13.dp))
                else Modifier
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .testTag("chooser_tab_${tab.name.lowercase()}")
    ) {
        Icon(
            imageVector = tabIcon(tab),
            contentDescription = tab.title,
            tint = if (selected) Color.White else IslandColors.TextSecondary,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = tab.title,
            fontSize = 11.sp,
            lineHeight = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) Color.White else IslandColors.TextSecondary,
            maxLines = 1
        )
        Box(
            modifier = Modifier
                .padding(top = 1.dp)
                .width(if (selected) 18.dp else 0.dp)
                .height(2.5.dp)
                .clip(CircleShape)
                .background(if (selected) accentColor else Color.Transparent)
        )
    }
}

fun tabIcon(tab: IslandTab): ImageVector = when (tab) {
    IslandTab.SEARCH -> Icons.Filled.Search
    IslandTab.MUSIC -> Icons.Filled.MusicNote
    IslandTab.TIMER -> Icons.Filled.Timer
    IslandTab.TOOLS -> Icons.Filled.Tune
    IslandTab.VAULT -> Icons.Filled.PhotoLibrary
    IslandTab.CLIPS -> Icons.Filled.ContentPaste
    IslandTab.NOTES -> Icons.Filled.Description
    IslandTab.MEMO -> Icons.Filled.Mic
    IslandTab.ALERTS -> Icons.Filled.Notifications
}

// ---------------------------------------------------------------------------
// Follow-up #11 pure state/geometry helpers & removable Island Eye
// ---------------------------------------------------------------------------

internal fun shouldFreezeMeasuredHeight(
    currentState: IslandMode,
    targetState: IslandMode
): Boolean {
    val isFromExpanded = currentState == IslandMode.MEDIUM || currentState == IslandMode.EXPANDED
    val isToCollapsed = targetState == IslandMode.IDLE ||
        targetState == IslandMode.COMPACT ||
        targetState == IslandMode.SPLIT ||
        targetState == IslandMode.LINE
    return isFromExpanded && isToCollapsed
}

internal fun resolveMorphTargetHeightDp(
    mode: IslandMode,
    idleHeightDp: Float,
    compactHeightDp: Float,
    measuredMediumHeightDp: Float,
    measuredExpandedHeightDp: Float,
    isClosing: Boolean
): Float = when (mode) {
    IslandMode.IDLE -> idleHeightDp
    IslandMode.COMPACT, IslandMode.SPLIT -> compactHeightDp
    IslandMode.LINE -> DeadZoneGeometry.LINE_HEIGHT_DP
    IslandMode.MEDIUM -> if (isClosing) {
        measuredMediumHeightDp.coerceAtLeast(compactHeightDp)
    } else {
        measuredMediumHeightDp.coerceAtLeast(180f)
    }
    IslandMode.EXPANDED -> if (isClosing) {
        // Freeze measured height without snapping to a 220dp floor mid-close.
        measuredExpandedHeightDp.coerceAtLeast(compactHeightDp)
    } else {
        measuredExpandedHeightDp.coerceAtLeast(220f)
    }
}

internal fun resolveIdleRingColor(settings: IslandSettings): Color =
    if (settings.idleRingOn) Color(settings.idleRingColorArgb.toInt()) else Color.Black

/**
 * Returns (startAngleDeg, stretchDp) for the partial 72-degree elastic arc drawn
 * on the camera cutout ring when dragged. The ring center itself remains fixed.
 */
internal fun computeRingArcStretch(dragX: Float, dragY: Float): Pair<Float, Float> {
    val dist = kotlin.math.hypot(dragX.toDouble(), dragY.toDouble()).toFloat()
    if (dist < 1.5f) return 0f to 0f
    val angleDeg = Math.toDegrees(kotlin.math.atan2(dragY.toDouble(), dragX.toDouble())).toFloat()
    val startAngleDeg = angleDeg - 36f // centered 72-degree sweep
    val stretchDp = (dist * 0.24f).coerceIn(0f, 10f)
    return startAngleDeg to stretchDp
}

internal fun shouldHideCompactPillForOcr(state: IslandState): Boolean =
    state.isSelectModeActive || state.ocrSelection != null

internal const val STAGE_RETURN_TO_PILL_DELAY_MS = 480
internal const val MEDIUM_CLOCK_TICK_MS = 20_000L
internal const val COMPACT_TIMER_DIGIT_FADE_IN_MS = 40
internal const val COMPACT_TIMER_DIGIT_FADE_OUT_MS = 35
internal const val SPLIT_ALERT_ENTRANCE_MS = 150
internal const val SPLIT_BUBBLE_INITIAL_SCALE = 0.88f
/**
 * The "+N" count badge inside [SplitSecondaryBubble] is aligned `Alignment.TopEnd` *within*
 * the bubble's own Box, so it adds 0 dp of drawn overhang beyond the bubble's right edge.
 */
internal const val SPLIT_BADGE_OVERHANG_DP = 0f
/**
 * 2 dp safety inset added on top of [DeadZoneGeometry.STATUS_BAR_SIDE_CLEARANCE_DP] (74 dp)
 * so the drawn SPLIT row sits strictly inside the 74 dp status-bar clearance line (effective
 * **76 dp** per side) instead of landing on it with sub-pixel rounding.
 */
internal const val SPLIT_CLEARANCE_SAFETY_INSET_DP = 2f
internal const val MEDIUM_HEADER_BADGE_TEXT_MAX_DP = 84f
internal const val EXPANDED_HEADER_LIVE_CHIP_TEXT_MAX_DP = 88f

internal data class ConstrainedSplitLayout(
    val maxAllowedRowWidthDp: Float,
    val clampedPrimaryWidthDp: Float,
    val companionSizeDp: Float,
    val gapDp: Float,
    val badgeOverhangDp: Float = 0f,
    /**
     * Follow-up #18.8 §1f.1: Horizontal shift applied to the centered SPLIT row so the **primary**
     * pill's center stays anchored on the cutout `anchorCenterXDp` (companion extends outward
     * without shifting `compact_right` into the camera cutout exclusion rect).
     */
    val rowOffsetXDp: Float = 0f
) {
    val totalRowWidthDp: Float
        get() = clampedPrimaryWidthDp + gapDp + companionSizeDp
}

/**
 * Anchor-aware clamp constraining the SPLIT collapsed bar + companion bubble strictly inside
 * the device-independent status-bar side clearance rule in **dp**:
 * `rightEdgeDp <= screenWidthDp - (74 dp + 2 dp safety inset)` (equivalently
 * `totalRowWidthDp <= 2 * min(anchorCenterXDp - 76, screenWidthDp - 76 - anchorCenterXDp)`).
 *
 * The former **858 px** rule is **retired** — it assumed density `3.0` on a `360 dp` viewport,
 * which matches neither the emulator nor Alex's phone. Always express the rule in **dp** and
 * convert to px with the session's actual `DisplayMetrics.density` (also printed in dp by
 * `SplitBounds` logcat):
 * - **Alex's Redmi Note 10 Pro**: `1080×2400`, 440 dpi, density `2.75`, viewport `392.73×872.73 dp`
 *   (~`393×873 dp`), centred cutout `196.36 dp` (`540 px / 2.75`), hole `74×93 px ≈ 26.9×33.8 dp`,
 *   74 dp line `876.5 px`, 76 dp line `871.0 px`, `maxRow = 240.73 dp`.
 * - **Revyl emulator (#16 session)**: `1080×2400`, density `2.625`, viewport `411.43 dp`,
 *   anchor `210.29 dp` (`552 px / 2.625`), 74 dp line `885.75 px`, 76 dp line `880.5 px`,
 *   `maxRow = 250.29 dp`. (Note: Revyl session density can vary across runs — read density from
 *   the device at the start of every session. COMPACT bar widths are `142 / 204 / 237 dp`;
 *   chevron/clock insets are `13.5 / 14.9 dp` @ 2.75 and `14.1 / 15.6 dp` @ 2.625, both `>= 12 dp`.)
 * - **Generic 360 dp @ 3.0** (synthetic test config only): anchor `184 dp` (+4 dp offset),
 *   74 dp line `858 px`, 76 dp line `852 px`, `maxRow = 200 dp` (centred `180 dp` → `208 dp`).
 *
 * Because the "+N" badge is drawn *inside* [SplitSecondaryBubble] (`SPLIT_BADGE_OVERHANG_DP = 0f`),
 * no phantom badge overhang is reserved or allowed to mask an off-center cutout.
 *
 * **Deterministic SPLIT live-verification trigger:**
 * 1. Start a live timer so the collapsed bar rests in `IslandMode.COMPACT`.
 * 2. Trigger **Shelf Snap** (posts the `"Saved to Shelf"` live alert with a 2 s dwell).
 * 3. Capture **burst screenshots within the 2 s dwell window**.
 * 4. Verify the mode entered `IslandMode.SPLIT` (timer companion bubble + alert primary),
 *    read `SplitBounds` logcat in **dp**, and verify the alert auto-dismisses back to
 *    `IslandMode.COMPACT` after ~2 s.
 */
/** Follow-up #18.4 §1e: Covers worst-case 0.5 px roundToInt() edge rounding at any density >= 2.0. */
internal const val SPLIT_PIXEL_ROUNDING_GUARD_DP = 0.5f

internal fun computeConstrainedSplitLayout(
    screenWidthDp: Float,
    primaryWidthDp: Float,
    showCompanion: Boolean,
    companionCount: Int = 0,
    anchorCenterXDp: Float? = null,
    companionOnLeft: Boolean = false
): ConstrainedSplitLayout {
    val effectiveAnchorX = anchorCenterXDp ?: (screenWidthDp / 2f)
    val effectiveClearanceDp =
        DeadZoneGeometry.STATUS_BAR_SIDE_CLEARANCE_DP + SPLIT_CLEARANCE_SAFETY_INSET_DP
    val leftClear = effectiveAnchorX - effectiveClearanceDp
    val rightClear = screenWidthDp - effectiveClearanceDp - effectiveAnchorX
    val maxRow = (2f * minOf(leftClear, rightClear) - SPLIT_PIXEL_ROUNDING_GUARD_DP).coerceAtLeast(180f)
    if (!showCompanion) {
        return ConstrainedSplitLayout(
            maxAllowedRowWidthDp = maxRow,
            clampedPrimaryWidthDp = primaryWidthDp.coerceAtMost(maxRow),
            companionSizeDp = 37f,
            gapDp = 8f,
            badgeOverhangDp = 0f,
            rowOffsetXDp = 0f
        )
    }
    // Follow-up #18.8 §1f.1: Anchor the PRIMARY pill's center on effectiveAnchorX (cutout centerX),
    // not the whole row center, so compact_right never shifts leftward into the camera exclusion rect.
    val companionSideClear = (if (companionOnLeft) leftClear else rightClear) - SPLIT_PIXEL_ROUNDING_GUARD_DP
    val otherSideClear = (if (companionOnLeft) rightClear else leftClear) - SPLIT_PIXEL_ROUNDING_GUARD_DP
    val gap = if (primaryWidthDp / 2f + 8f + 37f > companionSideClear) 5f else 8f
    val bubble = if (primaryWidthDp / 2f + gap + 37f > companionSideClear) 33f else 37f
    val maxPrimaryForCompanionSide = 2f * (companionSideClear - gap - bubble)
    val maxPrimaryForOtherSide = 2f * otherSideClear
    val clampedPrimary = primaryWidthDp.coerceAtMost(
        minOf(maxPrimaryForCompanionSide, maxPrimaryForOtherSide, maxRow - bubble - gap).coerceAtLeast(112f)
    )
    val rowOffsetX = ((gap + bubble) / 2f) * if (companionOnLeft) -1f else 1f
    return ConstrainedSplitLayout(
        maxAllowedRowWidthDp = maxRow,
        clampedPrimaryWidthDp = clampedPrimary,
        companionSizeDp = bubble,
        gapDp = gap,
        badgeOverhangDp = 0f,
        rowOffsetXDp = rowOffsetX
    )
}

/**
 * §1/§2 Never render an ellipsised fragment (such as "Saved t…" or "1 Shelf item(s) …") in the
 * narrow COMPACT/SPLIT right slot or MEDIUM/EXPANDED header badges. Maps sentence-length live
 * alerts to crisp whole short labels when the full title exceeds [availableWidthDp]; the full
 * text remains in the inbox card.
 */
internal fun resolveCompactAlertTitle(
    title: String,
    availableWidthDp: Float,
    hideTextOnLock: Boolean = false
): String {
    if (hideTextOnLock) return "Alert"
    val trimmed = title.trim()
    if (trimmed.isEmpty()) return "Alert"
    val estimatedDp = trimmed.length * 6.8f
    if (estimatedDp <= availableWidthDp) return trimmed
    val lower = trimmed.lowercase(Locale.US)
    val shortForm = when {
        "saved to shelf" in lower || lower.startsWith("saved") -> "Saved"
        "shelf" in lower && "expired" in lower -> {
            if ("Shelf expired".length * 6.0f <= availableWidthDp + 2f) "Shelf expired" else "Expired"
        }
        "expired" in lower -> "Expired"
        "timer done" in lower -> "Done"
        "copied" in lower -> "Copied"
        "bluetooth" in lower || "connected" in lower -> "Paired"
        "low battery" in lower -> "Low"
        "recording" in lower -> "REC"
        else -> trimmed.substringBefore(' ')
    }
    return if (shortForm.length * 6.2f <= availableWidthDp + 4f) shortForm else "Alert"
}

/**
 * §4 Companion-bubble timer readout: plain seconds when <= 99 s ("45"), or "M:SS" when > 99 s
 * ("8:33" for 513 s, "99:59" cap) so long timers are never misread as 99 seconds.
 */
internal fun formatSplitBubbleTimer(remainingMs: Long): String {
    val totalSec = (remainingMs.coerceAtLeast(0L) / 1000L)
    if (totalSec <= 99L) return totalSec.toString()
    val mins = (totalSec / 60L).coerceAtMost(99L)
    val secs = totalSec % 60L
    return String.format(Locale.US, "%d:%02d", mins, secs)
}

/**
 * M2: Never render a truncated fragment (like "Ale…") in the narrow LINE side slot.
 * Hides the label (icon-only) until the slot has enough horizontal room to display it whole.
 */
internal fun resolveLineTabTitle(title: String, availableSideWidthDp: Float): String? {
    val trimmed = title.trim()
    if (trimmed.isEmpty()) return null
    // Approximate width needed: 22dp icon + 5dp gap + ~7dp per char at 11sp SemiBold + 6dp buffer
    val estimatedRequiredDp = 33f + trimmed.length * 7.2f
    return if (availableSideWidthDp >= estimatedRequiredDp) trimmed else null
}

internal fun formatMediumLiveClock(nowMs: Long): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(nowMs))

internal enum class MediumLiveHeroKind {
    MUSIC,
    TIMER,
    NOTIFICATION,
    ALARM,
    ALERT,
    FALLBACK
}

internal data class MediumLiveHero(
    val kind: MediumLiveHeroKind,
    val title: String,
    val subtitle: String
)

internal fun resolveMediumLiveHero(
    alertSubtitle: String?,
    mediaTitle: String,
    mediaArtist: String,
    hasMediaSession: Boolean,
    isTimerActive: Boolean,
    timerRemainingLabel: String,
    isFocusMode: Boolean,
    latestNotifApp: String?,
    latestNotifText: String?,
    nextAlarmLabel: String?
): MediumLiveHero = when {
    hasMediaSession -> MediumLiveHero(
        kind = MediumLiveHeroKind.MUSIC,
        title = mediaTitle,
        subtitle = mediaArtist.ifBlank { "Now playing" }
    )
    isTimerActive -> MediumLiveHero(
        kind = MediumLiveHeroKind.TIMER,
        title = timerRemainingLabel,
        subtitle = if (isFocusMode) "Focus timer" else "Timer running"
    )
    !latestNotifApp.isNullOrBlank() && !latestNotifText.isNullOrBlank() -> MediumLiveHero(
        kind = MediumLiveHeroKind.NOTIFICATION,
        title = latestNotifApp,
        subtitle = latestNotifText
    )
    !nextAlarmLabel.isNullOrBlank() -> MediumLiveHero(
        kind = MediumLiveHeroKind.ALARM,
        title = "Alarm · $nextAlarmLabel",
        subtitle = "Next scheduled"
    )
    !alertSubtitle.isNullOrBlank() -> MediumLiveHero(
        kind = MediumLiveHeroKind.ALERT,
        title = alertSubtitle,
        subtitle = "Tap Full for controls"
    )
    else -> MediumLiveHero(
        kind = MediumLiveHeroKind.FALLBACK,
        title = "Nothing playing — Open PixelMusic",
        subtitle = "Tap to start music"
    )
}

/**
 * S10: MEDIUM header badge shows live activity state or current live status (clock / battery),
 * never a stale [IslandState.activeTab] name when no primary activity exists.
 */
internal fun resolveMediumHeaderBadgeLabel(
    primary: IslandActivity?,
    mediaAppLabel: String,
    state: IslandState,
    nowClockLabel: String
): String = when (primary) {
    is IslandActivity.Music -> mediaAppLabel.ifBlank { "Now Playing" }
    is IslandActivity.Timer -> "Timer"
    is IslandActivity.Charging -> "Charging"
    is IslandActivity.NotificationPreview -> primary.appName.ifBlank { "Notification" }
    is IslandActivity.DownloadProgress -> primary.appName.ifBlank { "Download" }
    is IslandActivity.ScreenRecording -> "Recording"
    is IslandActivity.CalendarEvent -> "Calendar"
    is IslandActivity.Volume -> primary.outputLabel
    is IslandActivity.Alert -> resolveCompactAlertTitle(
        title = primary.title,
        availableWidthDp = MEDIUM_HEADER_BADGE_TEXT_MAX_DP
    )
    else -> resolveIdleLiveMomentLabel(state)?.first ?: nowClockLabel.ifBlank { "Live" }
}

internal fun shouldShowIslandEye(settings: IslandSettings, state: IslandState): Boolean =
    settings.islandEyeEnabled &&
        state.mode == IslandMode.IDLE &&
        state.activityQueue.isEmpty() &&
        !state.isSelectModeActive &&
        state.ocrSelection == null &&
        !state.isCalibrationPreview &&
        !state.isScreenRecording &&
        !state.isCapturingOverlayHidden &&
        state.approvalPrompt == null

/**
 * Transient live-moment micro-chip shown on CAMERA_ONLY idle pill ONLY during
 * active power/audio events. Returns null (zero text) at rest.
 */
internal fun resolveIdleLiveMomentLabel(state: IslandState): Pair<String, Color>? {
    val pct = state.batteryLevelPercent
    if (state.isBatteryCharging && pct in 0..100) {
        return "${pct}%" to IslandColors.AccentGreen
    }
    if (pct in 1..19) {
        return "${pct}%" to IslandColors.AccentRed
    }
    val btPct = state.earbudsBatteryPercent
    if (btPct != null && btPct in 0..100) {
        return "${btPct}%" to IslandColors.AccentCyan
    }
    return null
}

/**
 * Removable animated blue vector eye that peeks briefly from the idle island
 * (4-8 s every 3-7 min), blinks every 3-5 s, and glances subtly. Long-pressing
 * immediately sets `islandEyeEnabled = false`. Never composed when OFF.
 */
@Composable
private fun IslandEyeView(
    reducedMotion: Boolean,
    offsetXDp: Float,
    onLongPressDisable: () -> Unit
) {
    val peekAlpha = remember { Animatable(0f) }
    val lidOpen = remember { Animatable(1f) }
    val pupilX = remember { Animatable(0f) }
    val pupilY = remember { Animatable(0f) }

    LaunchedEffect(reducedMotion) {
        if (reducedMotion) {
            peekAlpha.snapTo(0f)
            return@LaunchedEffect
        }
        val rng = kotlin.random.Random(System.currentTimeMillis())
        // Brief initial peek delay so first impression is calm, then 3-7 min cadence.
        var waitMs = rng.nextLong(180_000L, 420_000L)
        while (isActive) {
            delay(waitMs)
            val showMs = rng.nextLong(4_000L, 8_000L)
            peekAlpha.animateTo(1f, tween(280, easing = FastOutSlowInEasing))
            val startedAt = System.currentTimeMillis()
            while (isActive && System.currentTimeMillis() - startedAt < showMs) {
                val tx = rng.nextFloat() * 2f - 1f
                val ty = (rng.nextFloat() * 2f - 1f) * 0.45f
                pupilX.animateTo(tx, tween(420, easing = FastOutSlowInEasing))
                pupilY.animateTo(ty, tween(260, easing = FastOutSlowInEasing))
                delay(rng.nextLong(1_400L, 2_800L))
                if (System.currentTimeMillis() - startedAt + 360L < showMs) {
                    // Natural blink every ~3-5 s
                    lidOpen.animateTo(0.08f, tween(90))
                    lidOpen.animateTo(1f, tween(130))
                }
            }
            peekAlpha.animateTo(0f, tween(260, easing = FastOutLinearInEasing))
            pupilX.snapTo(0f)
            pupilY.snapTo(0f)
            lidOpen.snapTo(1f)
            waitMs = rng.nextLong(180_000L, 420_000L)
        }
    }

    val alpha = peekAlpha.value
    if (alpha <= 0.01f) return

    Box(
        modifier = Modifier
            .offset(x = offsetXDp.dp)
            .size(16.dp)
            .testTag("island_eye_view")
            .graphicsLayer {
                this.alpha = alpha
                scaleX = 0.85f + 0.15f * alpha
                scaleY = 0.85f + 0.15f * alpha
            }
            .pointerInput(onLongPressDisable) {
                detectTapGestures(onLongPress = { onLongPressDisable() })
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val open = lidOpen.value.coerceIn(0.06f, 1f)
            val cx = size.width * 0.5f
            val cy = size.height * 0.5f
            val rx = size.width * 0.46f
            val ry = size.height * 0.34f * open

            // Sclera glow
            drawOval(
                color = Color(0xFFEAF6FF),
                topLeft = Offset(cx - rx, cy - ry),
                size = Size(rx * 2f, ry * 2f)
            )
            // Blue iris
            val irisR = (ry * 0.82f).coerceAtMost(rx * 0.56f)
            val px = cx + pupilX.value * (rx * 0.32f)
            val py = cy + pupilY.value * (ry * 0.25f)
            drawCircle(
                color = Color(0xFF1E90FF),
                radius = irisR,
                center = Offset(px, py)
            )
            // Pupil
            drawCircle(
                color = Color(0xFF061529),
                radius = irisR * 0.52f,
                center = Offset(px, py)
            )
            // Specular glint
            if (open > 0.35f) {
                drawCircle(
                    color = Color.White.copy(alpha = 0.9f),
                    radius = (irisR * 0.24f).coerceAtLeast(0.8f),
                    center = Offset(px - irisR * 0.24f, py - irisR * 0.24f)
                )
            }
        }
    }
}

