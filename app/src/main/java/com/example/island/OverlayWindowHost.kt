package com.example.island

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.Display
import android.view.DragEvent
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.example.DynamicIslandApp
import com.example.MainActivity
import com.example.R
import com.example.ocr.OcrPrivacyGate
import com.example.system.AnimationStyle
import com.example.system.HapticsStrength
import com.example.system.IslandGesture
import com.example.system.IslandSettings
import com.example.system.IslandTab
import com.example.system.PillStyle
import com.example.system.PillSwipeAction
import com.example.system.WhenIdleMode
import com.example.ui.theme.DynamicIslandTheme
import com.example.ui.theme.LocalAppBackdrop
import com.example.ui.theme.LocalLiveBackdropSnapshot
import com.example.ui.theme.MotionTokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.function.Consumer
import kotlin.math.roundToInt

/**
 * Reusable overlay window host used by [IslandService] (TYPE_ACCESSIBILITY_OVERLAY with fallback
 * to TYPE_APPLICATION_OVERLAY) and [com.example.keepalive.IslandKeepAliveService]
 * (TYPE_APPLICATION_OVERLAY fallback when MIUI hasn't attached Accessibility yet).
 */
class OverlayWindowHost(
    private val serviceContext: Context,
    private val scope: CoroutineScope,
    private val preferAccessibilityOverlay: Boolean,
    private val pullDownFractionState: MutableFloatState,
    private val liveExclusionZone: StateFlow<ExclusionZone?>,
    private val crossWindowBlurSupported: StateFlow<Boolean>,
    private val onBlurSupportedChanged: (Boolean) -> Unit,
    private val onSelectModePoint: (Int, Int) -> Unit
) {
    private val _isAttached = MutableStateFlow(false)
    val isAttached: StateFlow<Boolean> = _isAttached.asStateFlow()

    private var windowManager: WindowManager? = null
    private var drawingComposeView: ComposeView? = null
    private var drawingParams: WindowManager.LayoutParams? = null
    private var touchView: View? = null
    private var touchParams: WindowManager.LayoutParams? = null
    private var overlayLifecycleOwner: OverlayLifecycleOwner? = null
    private var blurEnabledListener: Consumer<Boolean>? = null

    private var lastTouchSignature: String = ""
    private var lastDrawingSignature: String = ""
    private val pillPressedState = androidx.compose.runtime.mutableStateOf(false)
    private val dragOffsetXState = mutableFloatStateOf(0f)
    private val dragOffsetYState = mutableFloatStateOf(0f)
    private val holdProgressState = mutableFloatStateOf(0f)
    private var holdBloomJob: Job? = null
    private var snapBackJob: Job? = null
    private var activeWindowType: Int = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY

    private var latestSettings: IslandSettings = IslandSettings()
    private var latestState: IslandState = IslandState()
    private var latestKeepAwake: Boolean = false
    private var attachedApp: DynamicIslandApp? = null
    private val hostMeasuredZone = MutableStateFlow<ExclusionZone?>(null)
    private var latestDrawnPillWindowRect: android.graphics.Rect? = null
    private var isTouchGestureActive: Boolean = false
    private var hasPendingTouchBoundsUpdate: Boolean = false
    private val isContentHiddenForCaptureState = androidx.compose.runtime.mutableStateOf(false)
    private var blurReleaseJob: Job? = null
    private var isHoldingBlurForClose: Boolean = false
    private var lastActiveBlurRadius: Int = 0
    private val liveCaptureHideHandler: (Boolean) -> Unit = { hidden ->
        setOverlayVisualHiddenForCapture(hidden)
    }

    private fun resolveOverlayUiContext(windowType: Int): Context {
        if (preferAccessibilityOverlay && windowType == WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY) {
            return ContextThemeWrapper(serviceContext, R.style.Theme_DynamicIsland)
        }
        val dm = serviceContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val display = dm?.getDisplay(Display.DEFAULT_DISPLAY)
        val base = if (display != null) {
            val dispCtx = serviceContext.createDisplayContext(display)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                runCatching { dispCtx.createWindowContext(windowType, null) }.getOrDefault(dispCtx)
            } else {
                dispCtx
            }
        } else {
            serviceContext
        }
        return ContextThemeWrapper(base, R.style.Theme_DynamicIsland)
    }

    @androidx.annotation.VisibleForTesting
    internal fun attachedTouchViewForTest(): View? = touchView

    @androidx.annotation.VisibleForTesting
    internal fun drawingViewForTest(): View? = drawingComposeView

    @androidx.annotation.VisibleForTesting
    internal fun isContentHiddenForCaptureForTest(): Boolean = isContentHiddenForCaptureState.value

    @androidx.annotation.VisibleForTesting
    internal fun drawingParamsForTest(): WindowManager.LayoutParams? = drawingParams

    @SuppressLint("ClickableViewAccessibility")
    fun attach(
        app: DynamicIslandApp,
        initialSettings: IslandSettings,
        initialState: IslandState,
        initialKeepAwake: Boolean
    ): Boolean {
        latestSettings = initialSettings
        latestState = initialState
        latestKeepAwake = initialKeepAwake

        if (!preferAccessibilityOverlay && !Settings.canDrawOverlays(serviceContext)) {
            return false
        }

        val initialType = if (preferAccessibilityOverlay) {
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        } else {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        }

        val triedTypes = buildList {
            add(initialType)
            if (preferAccessibilityOverlay && Settings.canDrawOverlays(serviceContext)) {
                add(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
            }
        }

        for (windowType in triedTypes) {
            if (tryAttachWithType(app, windowType)) {
                return true
            }
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun tryAttachWithType(app: DynamicIslandApp, windowType: Int): Boolean {
        detach()
        val uiCtx = resolveOverlayUiContext(windowType)
        val wm = if (windowType == WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY) {
            (serviceContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)
                ?: (uiCtx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)
        } else {
            (uiCtx.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)
                ?: (serviceContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager)
        } ?: return false
        windowManager = wm
        activeWindowType = windowType

        val owner = OverlayLifecycleOwner()
        owner.onCreate()
        owner.onStart()
        owner.onResume()
        overlayLifecycleOwner = owner

        val density = uiCtx.resources.displayMetrics.density.coerceAtLeast(1f)
        val cutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        } else {
            0
        }

        val dragListener = View.OnDragListener { _, dragEvent ->
            when (dragEvent.action) {
                DragEvent.ACTION_DRAG_STARTED -> true
                DragEvent.ACTION_DRAG_ENTERED -> {
                    app.islandController.setDragOverIsland(true)
                    true
                }
                DragEvent.ACTION_DRAG_EXITED, DragEvent.ACTION_DRAG_ENDED -> {
                    app.islandController.setDragOverIsland(false)
                    true
                }
                DragEvent.ACTION_DROP -> {
                    app.islandController.setDragOverIsland(false)
                    val clip = dragEvent.clipData ?: return@OnDragListener false
                    var savedAny = false
                    for (i in 0 until clip.itemCount) {
                        val item = clip.getItemAt(i)
                        val uri = item.uri ?: item.text?.toString()
                            ?.takeIf { it.startsWith("content://") }
                            ?.let { runCatching { Uri.parse(it) }.getOrNull() }
                        if (uri != null) {
                            savedAny = true
                            scope.launch {
                                app.vaultManager.saveFromUri(uri, sourceType = "DRAGGED")
                            }
                        }
                    }
                    if (savedAny) performSelectionHaptic()
                    savedAny
                }
                else -> true
            }
        }

        val dParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = cutoutMode
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                fitInsetsTypes = 0
                isFitInsetsIgnoringVisibility = true
            }
        }
        drawingParams = dParams

        val initialZoneSnapshot = hostMeasuredZone.value
            ?: liveExclusionZone.value
            ?: DeadZoneGeometry.measureLive(uiCtx, latestSettings)
        val composeView = ComposeView(uiCtx).apply {
            setViewTreeLifecycleOwner(owner)
            setViewTreeViewModelStoreOwner(owner)
            setViewTreeSavedStateRegistryOwner(owner)
            setOnDragListener(dragListener)
            setOnApplyWindowInsetsListener { v, insets ->
                val measured = DeadZoneGeometry.measureLive(uiCtx, latestSettings, insets)
                hostMeasuredZone.value = measured
                updateTouchWindowBounds(latestState, latestSettings, measured, force = true)
                v.onApplyWindowInsets(insets)
            }
            setContent {
                val liveZone by liveExclusionZone.collectAsState()
                val hostZone by hostMeasuredZone.collectAsState()
                val blurSupported by crossWindowBlurSupported.collectAsState()
                val renderBackdropFlow = remember(app.liveBackdropManager) {
                    app.liveBackdropManager.snapshot
                        .map { it.copy(isCapturingOverlayHidden = false) }
                        .distinctUntilChanged()
                }
                val liveBackdrop by renderBackdropFlow.collectAsState(
                    initial = app.liveBackdropManager.snapshot.value.copy(isCapturingOverlayHidden = false)
                )
                val resolvedZone = hostZone ?: liveZone ?: initialZoneSnapshot
                DynamicIslandTheme(darkTheme = true, dynamicColor = false) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                // Never blank the idle camera pill itself during capture (§1-1);
                                // only hide while an open panel/OCR layer is hidden for capture.
                                val shouldHideRoot = isContentHiddenForCaptureState.value &&
                                    latestState.mode != IslandMode.IDLE
                                alpha = if (shouldHideRoot) 0f else 1f
                            }
                    ) {
                        CompositionLocalProvider(
                            LocalAppBackdrop provides null,
                            LocalLiveBackdropSnapshot provides liveBackdrop
                        ) {
                            IslandOverlayRoot(
                                app = app,
                                exclusionZone = resolvedZone,
                                crossWindowBlurSupported = blurSupported,
                                pullDownProgressProvider = { pullDownFractionState.floatValue },
                                isPillPressedProvider = { pillPressedState.value },
                                dragOffsetXProvider = { dragOffsetXState.floatValue },
                                dragOffsetYProvider = { dragOffsetYState.floatValue },
                                holdProgressProvider = { holdProgressState.floatValue },
                                onRequestHaptic = { performSelectionHaptic() },
                                onOpenAppSettings = {
                                    val i = Intent(serviceContext, MainActivity::class.java).apply {
                                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    }
                                    runCatching { serviceContext.startActivity(i) }
                                },
                                onDrawnPillBoundsChanged = { rect ->
                                    handleDrawnPillBoundsChanged(rect)
                                }
                            )
                        }
                    }
                }
            }
        }
        drawingComposeView = composeView

        val initialTouchBounds = computeFallbackTouchBoundsPx(
            state = latestState,
            settings = latestSettings,
            zone = hostMeasuredZone.value ?: liveExclusionZone.value ?: DeadZoneGeometry.measureLive(uiCtx, latestSettings)
        )
        val tParams = WindowManager.LayoutParams(
            initialTouchBounds.width().coerceAtLeast((26 * density).roundToInt().coerceAtLeast(1)),
            initialTouchBounds.height().coerceAtLeast((26 * density).roundToInt().coerceAtLeast(1)),
            windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initialTouchBounds.left
            y = initialTouchBounds.top
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = cutoutMode
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                fitInsetsTypes = 0
                isFitInsetsIgnoringVisibility = true
            }
        }
        touchParams = tParams

        var downRawX = 0f
        var downRawY = 0f
        var lastVolStepX = 0f
        var handledHorizontalDrag = false
        var isPullingDown = false
        var longPressTriggered = false
        var crossedDownDetent = false
        var crossedUpDetent = false
        var crossedHorizDetent = false
        val pullThresholdPx = 36f * density
        val upDismissThresholdPx = 22f * density
        val horizSwipeThresholdPx = 30f * density
        val touchSlopPx = 8f * density
        val volStepPx = 22f * density

        val gestureDetector = GestureDetector(uiCtx, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onSingleTapUp(e: MotionEvent): Boolean {
                holdBloomJob?.cancel()
                pillPressedState.value = false
                if (longPressTriggered) return true
                if (latestState.isSelectModeActive) {
                    onSelectModePoint(e.rawX.toInt(), e.rawY.toInt())
                    return true
                }
                handlePillTap(app)
                return true
            }

            override fun onLongPress(e: MotionEvent) {
                if (longPressTriggered || handledHorizontalDrag || isPullingDown) return
                longPressTriggered = true
                holdBloomJob?.cancel()
                pillPressedState.value = false
                performSelectionHaptic(lightPress = false)
                if (latestState.isSelectModeActive) {
                    onSelectModePoint(e.rawX.toInt(), e.rawY.toInt())
                } else {
                    handlePillLongPress(app)
                }
            }

            override fun onFling(
                e1: MotionEvent?,
                e2: MotionEvent,
                velocityX: Float,
                velocityY: Float
            ): Boolean {
                if (latestState.isSelectModeActive || longPressTriggered) return false
                val absX = kotlin.math.abs(velocityX)
                val absY = kotlin.math.abs(velocityY)
                val sensitivity = latestSettings.gestureSensitivity.coerceIn(0.5f, 1.5f)
                val xThreshold = (190f / sensitivity)
                val yThreshold = (210f / sensitivity)
                if (absX > absY && absX > xThreshold) {
                    performSelectionHaptic()
                    val isLeft = velocityX < 0f
                    val swipeAction = if (isLeft) latestSettings.pillSwipeLeftGesture else latestSettings.pillSwipeRightGesture
                    executePillSwipeAction(app, swipeAction, isLeft = isLeft)
                    return true
                }
                if (velocityY > yThreshold && absY > absX) {
                    performSelectionHaptic()
                    executePillSwipeAction(app, latestSettings.pillSwipeDownGesture, isLeft = false)
                    return true
                }
                if (velocityY < -yThreshold && absY > absX && latestSettings.swipeUpDismissEnabled) {
                    performSelectionHaptic()
                    executePillSwipeAction(app, latestSettings.pillSwipeUpGesture, isLeft = true)
                    return true
                }
                return false
            }
        })

        val invisibleTouch = View(uiCtx).apply {
            isClickable = true
            setBackgroundColor(android.graphics.Color.argb(1, 0, 0, 0))
            setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> isTouchGestureActive = true
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> isTouchGestureActive = false
                }
                val detectorHandled = gestureDetector.onTouchEvent(event)
                if (!latestState.isSelectModeActive) {
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            snapBackJob?.cancel()
                            holdBloomJob?.cancel()
                            dragOffsetXState.floatValue = 0f
                            dragOffsetYState.floatValue = 0f
                            holdProgressState.floatValue = 0f
                            pullDownFractionState.floatValue = 0f
                            downRawX = event.rawX
                            downRawY = event.rawY
                            lastVolStepX = event.rawX
                            handledHorizontalDrag = false
                            isPullingDown = false
                            longPressTriggered = false
                            crossedDownDetent = false
                            crossedUpDetent = false
                            crossedHorizDetent = false
                            pillPressedState.value = true
                            performSelectionHaptic(lightPress = true)
                            app.soundManager.playTap()
                            app.islandController.setDwellPaused(DwellPauseReason.TOUCH, true)

                            holdBloomJob = scope.launch(Dispatchers.Main.immediate) {
                                delay(MotionTokens.HOLD_BLOOM_DELAY_MS)
                                val totalRamp = (MotionTokens.HOLD_BLOOM_THRESHOLD_MS - MotionTokens.HOLD_BLOOM_DELAY_MS)
                                    .coerceAtLeast(120L)
                                val steps = (totalRamp / 8L).toInt().coerceAtLeast(12)
                                for (i in 1..steps) {
                                    if (!isActive || longPressTriggered || handledHorizontalDrag || isPullingDown) break
                                    val lin = i.toFloat() / steps.toFloat()
                                    val eased = 1f - (1f - lin) * (1f - lin) * (1f - lin)
                                    holdProgressState.floatValue = eased
                                    delay(8L)
                                }
                                if (isActive && !longPressTriggered && !handledHorizontalDrag && !isPullingDown) {
                                    longPressTriggered = true
                                    pillPressedState.value = false
                                    performSelectionHaptic(lightPress = false)
                                    handlePillLongPress(app)
                                    animateFloatSafely(
                                        initialValue = holdProgressState.floatValue,
                                        targetValue = 0f,
                                        spec = MotionTokens.appleDetentPopSpec()
                                    ) { value ->
                                        holdProgressState.floatValue = value
                                    }
                                }
                            }
                        }
                        MotionEvent.ACTION_MOVE -> {
                            val dxPx = event.rawX - downRawX
                            val dyPx = event.rawY - downRawY
                            val dxDp = dxPx / density
                            val dyDp = dyPx / density
                            val moveDistPx = kotlin.math.hypot(dxPx, dyPx)

                            if (moveDistPx > touchSlopPx) {
                                holdBloomJob?.cancel()
                                if (holdProgressState.floatValue > 0f) {
                                    holdProgressState.floatValue = (holdProgressState.floatValue * 0.72f)
                                        .takeIf { it > 0.02f } ?: 0f
                                }
                            }

                            dragOffsetXState.floatValue = MotionTokens.rubberBandDrag(dxDp, maxRange = 28f)
                            dragOffsetYState.floatValue = MotionTokens.rubberBandDrag(
                                offset = dyDp,
                                maxRange = if (dyDp >= 0f) 42f else 18f
                            )

                            val horizontalDragVolume = latestSettings.pillSwipeLeftGesture == PillSwipeAction.VOLUME ||
                                latestSettings.pillSwipeRightGesture == PillSwipeAction.VOLUME
                            if (horizontalDragVolume && kotlin.math.abs(dxPx) > kotlin.math.abs(dyPx) &&
                                kotlin.math.abs(event.rawX - lastVolStepX) >= volStepPx
                            ) {
                                handledHorizontalDrag = true
                                pillPressedState.value = false
                                val stepLeft = event.rawX < lastVolStepX
                                lastVolStepX = event.rawX
                                executePillSwipeAction(app, PillSwipeAction.VOLUME, isLeft = stepLeft)
                            } else if (dyPx > 10f * density && dyPx >= kotlin.math.abs(dxPx)) {
                                isPullingDown = true
                                pillPressedState.value = false
                                pullDownFractionState.floatValue = (dyPx / (88f * density)).coerceIn(0f, 1f)
                                if (!crossedDownDetent && dyPx >= pullThresholdPx) {
                                    crossedDownDetent = true
                                    performSelectionHaptic(lightPress = false)
                                }
                            } else if (dyPx < -upDismissThresholdPx && -dyPx > kotlin.math.abs(dxPx)) {
                                if (!crossedUpDetent) {
                                    crossedUpDetent = true
                                    performSelectionHaptic(lightPress = true)
                                }
                            } else if (kotlin.math.abs(dxPx) >= horizSwipeThresholdPx && kotlin.math.abs(dxPx) > kotlin.math.abs(dyPx)) {
                                if (!crossedHorizDetent) {
                                    crossedHorizDetent = true
                                    performSelectionHaptic(lightPress = true)
                                }
                            }
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            holdBloomJob?.cancel()
                            pillPressedState.value = false
                            app.islandController.setDwellPaused(DwellPauseReason.TOUCH, false)
                            if (event.actionMasked == MotionEvent.ACTION_UP && !longPressTriggered) {
                                val dxPx = event.rawX - downRawX
                                val dyPx = event.rawY - downRawY
                                if (isPullingDown) {
                                    if (dyPx >= pullThresholdPx) {
                                        performSelectionHaptic(lightPress = false)
                                        app.islandController.openFromPill(latestSettings.twoStageOpen)
                                    }
                                } else if (!detectorHandled && !handledHorizontalDrag) {
                                    if (dyPx <= -upDismissThresholdPx && latestSettings.swipeUpDismissEnabled && -dyPx > kotlin.math.abs(dxPx)) {
                                        performSelectionHaptic(lightPress = false)
                                        executePillSwipeAction(app, latestSettings.pillSwipeUpGesture, isLeft = true)
                                    } else if (kotlin.math.abs(dxPx) >= horizSwipeThresholdPx && kotlin.math.abs(dxPx) > kotlin.math.abs(dyPx)) {
                                        performSelectionHaptic(lightPress = false)
                                        val isLeft = dxPx < 0f
                                        val action = if (isLeft) latestSettings.pillSwipeLeftGesture else latestSettings.pillSwipeRightGesture
                                        executePillSwipeAction(app, action, isLeft = isLeft)
                                    }
                                }
                            }
                            isPullingDown = false
                            val startX = dragOffsetXState.floatValue
                            val startY = dragOffsetYState.floatValue
                            val startPull = pullDownFractionState.floatValue
                            val startHold = holdProgressState.floatValue
                            if (startX != 0f || startY != 0f || startPull != 0f || startHold != 0f) {
                                snapBackJob?.cancel()
                                snapBackJob = scope.launch(AndroidUiDispatcher.Main) {
                                    coroutineScope {
                                        val spec = MotionTokens.appleRubberSnapBackSpec<Float>(latestSettings.animationSpeed)
                                        if (startX != 0f) launch {
                                            animateFloatSafely(startX, 0f, spec) { value ->
                                                dragOffsetXState.floatValue = value
                                            }
                                        }
                                        if (startY != 0f) launch {
                                            animateFloatSafely(startY, 0f, spec) { value ->
                                                dragOffsetYState.floatValue = value
                                            }
                                        }
                                        if (startPull != 0f) launch {
                                            animateFloatSafely(startPull, 0f, spec) { value ->
                                                pullDownFractionState.floatValue = value
                                            }
                                        }
                                        if (startHold != 0f) launch {
                                            animateFloatSafely(startHold, 0f, MotionTokens.appleHoldBloomSpec()) { value ->
                                                holdProgressState.floatValue = value
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) {
                    isTouchGestureActive = false
                    if (hasPendingTouchBoundsUpdate) {
                        hasPendingTouchBoundsUpdate = false
                        updateTouchWindowBounds(latestState, latestSettings, hostMeasuredZone.value ?: liveExclusionZone.value, force = true)
                    }
                }
                true
            }
            setOnDragListener(dragListener)
        }
        touchView = invisibleTouch

        lastDrawingSignature = ""
        lastTouchSignature = ""

        val added = runCatching {
            wm.addView(composeView, dParams)
            wm.addView(invisibleTouch, tParams)
        }.onFailure { err ->
            Log.e("OverlayWindowHost", "Failed adding overlay windowType=$windowType", err)
            detach()
        }.isSuccess

        if (added) {
            attachedApp = app
            app.liveBackdropManager.registerOverlayHideHandler(liveCaptureHideHandler)
            registerBlurListener(wm)
            _isAttached.value = true
            composeView.requestApplyInsets()
            updateLayout(latestState, latestSettings, latestKeepAwake, hostMeasuredZone.value ?: liveExclusionZone.value, forceTouch = true)
        }
        return added
    }

    fun updateLayout(
        state: IslandState,
        settings: IslandSettings,
        keepAwake: Boolean,
        zone: ExclusionZone?,
        forceTouch: Boolean = false
    ) {
        latestState = state
        latestSettings = settings
        latestKeepAwake = keepAwake
        if (!_isAttached.value) return

        updateDrawingWindowAttributes(state, settings, keepAwake)
        updateTouchWindowBounds(state, settings, zone, force = forceTouch)
    }

    fun hideTouchForSelectCapture() {
        touchView?.setBackgroundColor(android.graphics.Color.TRANSPARENT)
        touchView?.visibility = View.GONE
        lastTouchSignature = "GONE"
    }

    fun setOverlayVisualHiddenForCapture(hidden: Boolean) {
        isContentHiddenForCaptureState.value = hidden
        if (drawingComposeView?.visibility != View.VISIBLE) {
            drawingComposeView?.visibility = View.VISIBLE
        }
    }

    fun setOverlayHiddenForCapture(hidden: Boolean) {
        isContentHiddenForCaptureState.value = hidden
        if (drawingComposeView?.visibility != View.VISIBLE) {
            drawingComposeView?.visibility = View.VISIBLE
        }
        if (hidden) {
            hideTouchForSelectCapture()
        } else {
            updateTouchWindowBounds(latestState, latestSettings, liveExclusionZone.value, force = true)
        }
    }

    fun detach() {
        attachedApp?.liveBackdropManager?.unregisterOverlayHideHandler(liveCaptureHideHandler)
        attachedApp = null
        holdBloomJob?.cancel()
        snapBackJob?.cancel()
        blurReleaseJob?.cancel()
        blurReleaseJob = null
        isHoldingBlurForClose = false
        lastActiveBlurRadius = 0
        isContentHiddenForCaptureState.value = false
        holdProgressState.floatValue = 0f
        dragOffsetXState.floatValue = 0f
        dragOffsetYState.floatValue = 0f
        hostMeasuredZone.value = null
        latestDrawnPillWindowRect = null
        isTouchGestureActive = false
        hasPendingTouchBoundsUpdate = false
        unregisterBlurListener()
        val wm = windowManager
        if (wm != null) {
            drawingComposeView?.let { runCatching { wm.removeViewImmediate(it) }.onFailure { _ -> runCatching { wm.removeView(it) } } }
            touchView?.let { runCatching { wm.removeViewImmediate(it) }.onFailure { _ -> runCatching { wm.removeView(it) } } }
        }
        drawingComposeView = null
        touchView = null
        drawingParams = null
        touchParams = null
        overlayLifecycleOwner?.onDestroy()
        overlayLifecycleOwner = null
        windowManager = null
        lastDrawingSignature = ""
        lastTouchSignature = ""
        _isAttached.value = false
    }

    private fun registerBlurListener(wm: WindowManager) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        onBlurSupportedChanged(runCatching { wm.isCrossWindowBlurEnabled }.getOrDefault(false))
        val listener = Consumer<Boolean> { enabled ->
            onBlurSupportedChanged(enabled)
            updateDrawingWindowAttributes(latestState, latestSettings, latestKeepAwake)
        }
        blurEnabledListener = listener
        runCatching { wm.addCrossWindowBlurEnabledListener(listener) }
    }

    private fun unregisterBlurListener() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val listener = blurEnabledListener ?: return
        runCatching { windowManager?.removeCrossWindowBlurEnabledListener(listener) }
        blurEnabledListener = null
    }

    private fun updateDrawingWindowAttributes(
        state: IslandState,
        settings: IslandSettings,
        keepAwake: Boolean
    ) {
        val wm = windowManager ?: return
        val view = drawingComposeView ?: return
        val params = drawingParams ?: return

        val isInteractive = state.mode == IslandMode.EXPANDED ||
            state.mode == IslandMode.MEDIUM ||
            state.mode == IslandMode.LINE ||
            state.ocrSelection != null ||
            state.isFlashlightCardOpen ||
            state.approvalPrompt != null
        val needsIme = isInteractive && state.needsKeyboardFocus

        // Enable hardware cross-window blur only on interactive expanded panels (never full-screen blur behind compact/idle pills)
        val isAlertOrNotifPrimary = state.primaryActivity is IslandActivity.Alert ||
            state.primaryActivity is IslandActivity.NotificationPreview
        val blurAllowedBySettings = !settings.solidFallback &&
            !settings.reduceGlass &&
            settings.pillStyle != PillStyle.BLACK
        val wantsCrossBlurNow = isInteractive &&
            blurAllowedBySettings &&
            !isAlertOrNotifPrimary

        // Strictly exclude alert/notification primaries on every path including close & LINE (§4-1)
        val canHoldBlurDuringClose = !isInteractive &&
            !isAlertOrNotifPrimary &&
            blurAllowedBySettings &&
            settings.animationStyle != AnimationStyle.NONE &&
            !settings.reducedMotion

        val effectiveBlurRadius: Int
        val applyCrossBlur: Boolean
        if (wantsCrossBlurNow) {
            blurReleaseJob?.cancel()
            blurReleaseJob = null
            isHoldingBlurForClose = false
            effectiveBlurRadius = if (settings.pillStyle == PillStyle.APPLE_GLASS) 26 else 22
            lastActiveBlurRadius = effectiveBlurRadius
            applyCrossBlur = true
        } else if (canHoldBlurDuringClose && (isHoldingBlurForClose || lastActiveBlurRadius > 0)) {
            applyCrossBlur = true
            effectiveBlurRadius = lastActiveBlurRadius.coerceAtLeast(22)
            if (!isHoldingBlurForClose) {
                isHoldingBlurForClose = true
                blurReleaseJob?.cancel()
                val speed = settings.animationSpeed.coerceIn(0.5f, 1.8f)
                val settleMs = (BLUR_RELEASE_SETTLE_DELAY_MS / speed).toLong().coerceIn(360L, 950L)
                blurReleaseJob = scope.launch {
                    delay(settleMs)
                    isHoldingBlurForClose = false
                    lastActiveBlurRadius = 0
                    blurReleaseJob = null
                    updateDrawingWindowAttributes(latestState, latestSettings, latestKeepAwake)
                }
            }
        } else {
            blurReleaseJob?.cancel()
            blurReleaseJob = null
            isHoldingBlurForClose = false
            lastActiveBlurRadius = 0
            applyCrossBlur = false
            effectiveBlurRadius = 0
        }

        val isOtpVisible = state.hasActiveVisibleOtp

        var flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS

        if (isInteractive) {
            flags = flags or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
        } else {
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        if (!needsIme) {
            flags = flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        if (keepAwake) {
            flags = flags or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        }
        if (applyCrossBlur) {
            flags = flags or WindowManager.LayoutParams.FLAG_BLUR_BEHIND
        }
        if (isOtpVisible) {
            flags = flags or WindowManager.LayoutParams.FLAG_SECURE
        }

        val sig = "$flags:$effectiveBlurRadius:$isOtpVisible"
        if (lastDrawingSignature != sig) {
            lastDrawingSignature = sig
            params.flags = flags
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                params.blurBehindRadius = effectiveBlurRadius
            }
            runCatching { wm.updateViewLayout(view, params) }
        }
    }

    private fun handleDrawnPillBoundsChanged(windowRect: android.graphics.Rect) {
        val prev = latestDrawnPillWindowRect
        if (prev != null && prev == windowRect) return
        latestDrawnPillWindowRect = android.graphics.Rect(windowRect)
        if (!_isAttached.value) return
        if (isTouchGestureActive) {
            hasPendingTouchBoundsUpdate = true
            return
        }
        updateTouchWindowBounds(
            state = latestState,
            settings = latestSettings,
            zoneInput = hostMeasuredZone.value ?: liveExclusionZone.value
        )
    }

    private fun updateTouchWindowBounds(
        state: IslandState,
        settings: IslandSettings,
        zoneInput: ExclusionZone?,
        force: Boolean = false
    ) {
        if (isTouchGestureActive && !force) {
            hasPendingTouchBoundsUpdate = true
            return
        }
        val wm = windowManager ?: return
        val view = touchView ?: return
        val params = touchParams ?: return
        val zone = hostMeasuredZone.value
            ?: zoneInput
            ?: liveExclusionZone.value
            ?: DeadZoneGeometry.measureLive(drawingComposeView?.context ?: serviceContext, settings)

        if (!settings.islandEnabled && !state.isCalibrationPreview) {
            if (lastTouchSignature != "DISABLED") {
                lastTouchSignature = "DISABLED"
                view.visibility = View.GONE
            }
            return
        }

        if (state.isSelectModeActive) {
            val sig = "SELECT"
            if (!force && lastTouchSignature == sig) return
            lastTouchSignature = sig

            view.setBackgroundColor(android.graphics.Color.argb(1, 0, 0, 0))
            params.gravity = Gravity.TOP or Gravity.START
            params.width = WindowManager.LayoutParams.MATCH_PARENT
            params.height = WindowManager.LayoutParams.MATCH_PARENT
            params.x = 0
            params.y = 0
            params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
            view.visibility = View.VISIBLE
            runCatching { wm.updateViewLayout(view, params) }
            return
        }

        val hideTouchWindow = state.mode == IslandMode.EXPANDED ||
            state.mode == IslandMode.MEDIUM ||
            state.mode == IslandMode.LINE ||
            state.ocrSelection != null ||
            state.isFlashlightCardOpen ||
            state.approvalPrompt != null ||
            (state.isLandscapeHidden && !state.isCalibrationPreview) ||
            (state.isDeviceLocked && settings.lockScreenPreset == com.example.system.LockScreenPreset.HIDDEN) ||
            (state.mode == IslandMode.IDLE &&
                settings.whenIdleMode == WhenIdleMode.HIDDEN &&
                !state.isCalibrationPreview &&
                !state.isDragOverIsland)

        if (hideTouchWindow) {
            val sig = "GONE"
            if (!force && lastTouchSignature == sig) return
            lastTouchSignature = sig
            view.setBackgroundColor(android.graphics.Color.TRANSPARENT)
            view.visibility = View.GONE
            return
        }

        val drawn = latestDrawnPillWindowRect
        val dView = drawingComposeView
        val resolvedRect = if (drawn != null && !drawn.isEmpty && dView != null && dView.isAttachedToWindow) {
            val loc = IntArray(2)
            dView.getLocationOnScreen(loc)
            android.graphics.Rect(
                loc[0] + drawn.left,
                loc[1] + drawn.top,
                loc[0] + drawn.right,
                loc[1] + drawn.bottom
            )
        } else {
            computeFallbackTouchBoundsPx(state, settings, zone)
        }

        if (resolvedRect.isEmpty) {
            val sig = "EMPTY"
            if (!force && lastTouchSignature == sig) return
            lastTouchSignature = sig
            view.setBackgroundColor(android.graphics.Color.TRANSPARENT)
            view.visibility = View.GONE
            return
        }

        val sig = "EXACT:${resolvedRect.left}:${resolvedRect.top}:${resolvedRect.right}:${resolvedRect.bottom}"
        if (!force && lastTouchSignature == sig) return
        lastTouchSignature = sig

        params.gravity = Gravity.TOP or Gravity.START
        params.x = resolvedRect.left
        params.y = resolvedRect.top
        params.width = resolvedRect.width().coerceAtLeast(1)
        params.height = resolvedRect.height().coerceAtLeast(1)
        params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            params.fitInsetsTypes = 0
            params.isFitInsetsIgnoringVisibility = true
        }
        view.setBackgroundColor(android.graphics.Color.argb(1, 0, 0, 0))
        view.visibility = View.VISIBLE
        runCatching { wm.updateViewLayout(view, params) }
    }

    private fun handlePillTap(app: DynamicIslandApp) {
        val primary = latestState.primaryActivity
        if (latestState.mode == IslandMode.IDLE) {
            app.islandController.openFromPill(latestSettings.twoStageOpen)
            return
        }
        when (latestSettings.tapGesture) {
            IslandGesture.OPEN_APP -> {
                when (primary) {
                    is IslandActivity.Music -> {
                        app.soundManager.playTap()
                        app.mediaHub.openPlayerApp()
                    }
                    is IslandActivity.NotificationPreview -> {
                        app.soundManager.playTap()
                        val i = serviceContext.packageManager.getLaunchIntentForPackage(primary.packageName)
                        i?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let { runCatching { serviceContext.startActivity(it) } }
                    }
                    is IslandActivity.Timer -> app.islandController.openFromPill(latestSettings.twoStageOpen, IslandTab.TIMER)
                    is IslandActivity.VoiceRecording -> app.islandController.openFromPill(latestSettings.twoStageOpen, IslandTab.MEMO)
                    else -> app.islandController.openFromPill(latestSettings.twoStageOpen)
                }
            }
            IslandGesture.TOGGLE_PLAY -> {
                if (primary is IslandActivity.Music) {
                    app.soundManager.playTap()
                    app.mediaHub.togglePlayPause()
                } else {
                    app.islandController.openFromPill(latestSettings.twoStageOpen)
                }
            }
            IslandGesture.EXPAND, IslandGesture.OPEN_CUSTOMISE, IslandGesture.SELECT_OCR -> {
                app.islandController.openFromPill(latestSettings.twoStageOpen)
            }
        }
    }

    private fun executePillSwipeAction(
        app: DynamicIslandApp,
        action: PillSwipeAction,
        isLeft: Boolean
    ) {
        if (latestState.primaryActivity is IslandActivity.NotificationPreview &&
            action == PillSwipeAction.TRACK_OR_NOTIF
        ) {
            if (isLeft) app.islandController.dismissActiveNotification() else app.islandController.nextNotification()
            return
        }
        when (action) {
            PillSwipeAction.TRACK_OR_NOTIF -> {
                when (latestState.primaryActivity) {
                    is IslandActivity.Music -> {
                        app.soundManager.playMusicNext()
                        if (isLeft) app.mediaHub.skipNext() else app.mediaHub.skipPrevious()
                    }
                    is IslandActivity.NotificationPreview -> app.islandController.nextNotification()
                    else -> app.islandController.expand(IslandTab.SEARCH)
                }
            }
            PillSwipeAction.VOLUME -> {
                app.audioSystemMonitor.stepMusicVolume(raise = !isLeft)
            }
            PillSwipeAction.SEARCH -> app.islandController.expand(IslandTab.SEARCH)
            PillSwipeAction.EXPAND -> app.islandController.openFromPill(latestSettings.twoStageOpen)
            PillSwipeAction.COLLAPSE -> {
                if (latestState.primaryActivity is IslandActivity.NotificationPreview) {
                    app.islandController.dismissActiveNotification()
                } else {
                    app.islandController.collapse()
                }
            }
            PillSwipeAction.TORCH -> {
                val ok = app.quickTogglesManager.toggleFlashlight()
                app.soundManager.playToggle(ok && app.quickTogglesManager.state.value.isTorchOn)
            }
            PillSwipeAction.OPEN_SHELF -> app.islandController.expand(IslandTab.VAULT)
            PillSwipeAction.NONE -> Unit
        }
    }

    private fun handlePillLongPress(app: DynamicIslandApp) {
        when (latestSettings.longPressGesture) {
            IslandGesture.SELECT_OCR -> {
                scope.launch {
                    val allowed = OcrPrivacyGate.isScreenReadingAllowed(app.settingsRepository)
                    if (!allowed) {
                        app.islandController.showTransientBanner("Screen Reading is OFF in Privacy Settings")
                    } else {
                        app.islandController.setSelectMode(true)
                    }
                }
            }
            IslandGesture.OPEN_CUSTOMISE -> {
                val i = Intent(serviceContext, MainActivity::class.java).apply {
                    putExtra("open_route", "feature_picker")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { serviceContext.startActivity(i) }
            }
            else -> app.islandController.expand()
        }
    }

    private suspend fun animateFloatSafely(
        initialValue: Float,
        targetValue: Float,
        spec: AnimationSpec<Float>,
        onUpdate: (Float) -> Unit
    ) {
        if (initialValue == targetValue) {
            onUpdate(targetValue)
            return
        }
        try {
            withContext(AndroidUiDispatcher.Main) {
                if (coroutineContext[MonotonicFrameClock] != null) {
                    Animatable(initialValue).animateTo(targetValue, spec) {
                        onUpdate(value)
                    }
                } else {
                    onUpdate(targetValue)
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: IllegalStateException) {
            onUpdate(targetValue)
        }
    }

    private fun performSelectionHaptic(lightPress: Boolean = false) {
        val s = latestSettings
        if (s.hapticsStrength == HapticsStrength.OFF) return
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (serviceContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            serviceContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        } ?: return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val effect = if (!lightPress && s.hapticsStrength == HapticsStrength.MEDIUM) {
                VibrationEffect.EFFECT_CLICK
            } else {
                VibrationEffect.EFFECT_TICK
            }
            vibrator.vibrate(VibrationEffect.createPredefined(effect))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(if (!lightPress && s.hapticsStrength == HapticsStrength.MEDIUM) 16L else 8L)
        }
    }

    private class OverlayLifecycleOwner : LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner {
        private val lifecycleRegistry = LifecycleRegistry(this)
        private val store = ViewModelStore()
        private val savedStateController = SavedStateRegistryController.create(this)

        override val lifecycle: Lifecycle get() = lifecycleRegistry
        override val viewModelStore: ViewModelStore get() = store
        override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

        fun onCreate() {
            savedStateController.performRestore(null)
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        }

        fun onStart() {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        }

        fun onResume() {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        }

        fun onDestroy() {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
            store.clear()
        }
    }

    companion object {
        const val BLUR_RELEASE_SETTLE_DELAY_MS = 620L

        /**
         * Pure helper for unit tests & updateDrawingWindowAttributes: returns true iff
         * FLAG_BLUR_BEHIND should be enabled for [state] + [settings]. Strictly false for
         * Alert and NotificationPreview primaries on every path (arrival, LINE, dismiss).
         */
        fun shouldEnableCrossWindowBlur(
            state: IslandState,
            settings: IslandSettings,
            isHoldingBlurForClose: Boolean = false
        ): Boolean {
            val isAlertOrNotif = state.primaryActivity is IslandActivity.Alert ||
                state.primaryActivity is IslandActivity.NotificationPreview
            if (isAlertOrNotif) return false
            val blurAllowed = !settings.solidFallback &&
                !settings.reduceGlass &&
                settings.pillStyle != PillStyle.BLACK
            if (!blurAllowed) return false
            val isInteractive = state.mode == IslandMode.EXPANDED ||
                state.mode == IslandMode.MEDIUM ||
                state.mode == IslandMode.LINE ||
                state.ocrSelection != null ||
                state.isFlashlightCardOpen ||
                state.approvalPrompt != null
            return isInteractive || isHoldingBlurForClose
        }

        /**
         * Computes the exact drawn pill screen bounds (Gravity.TOP | Gravity.START pixels)
         * matching [IslandOverlayRoot] layout anchor & metrics with zero extra bloat padding.
         */
        fun computeFallbackTouchBoundsPx(
            state: IslandState,
            settings: IslandSettings,
            zone: ExclusionZone
        ): android.graphics.Rect {
            if (!settings.islandEnabled && !state.isCalibrationPreview) return android.graphics.Rect()
            if (state.isLandscapeHidden && !state.isCalibrationPreview) return android.graphics.Rect()
            if (state.isDeviceLocked && settings.lockScreenPreset == com.example.system.LockScreenPreset.HIDDEN) {
                return android.graphics.Rect()
            }
            if (state.mode == IslandMode.EXPANDED || state.mode == IslandMode.MEDIUM || state.mode == IslandMode.LINE) {
                return android.graphics.Rect()
            }
            val isIdleVisible = settings.whenIdleMode != WhenIdleMode.HIDDEN ||
                state.isCalibrationPreview ||
                state.isDragOverIsland
            if (state.mode == IslandMode.IDLE && !isIdleVisible) {
                return android.graphics.Rect()
            }

            val density = zone.density.coerceAtLeast(1f)
            val holeW = zone.holeWidthDp.coerceAtLeast(settings.cutoutWidthDp)
            val holeH = zone.holeHeightDp.coerceAtLeast(settings.cutoutHeightDp)

            val compactMetrics = if (state.primaryActivity is IslandActivity.Music && state.mode == IslandMode.COMPACT) {
                DeadZoneGeometry.musicCompactPillMetrics(holeW, holeH, zone.isLandscape)
            } else {
                DeadZoneGeometry.compactLineMetrics(
                    holeWidthDp = holeW,
                    holeHeightDp = holeH,
                    isLandscape = zone.isLandscape,
                    slotWidthDp = settings.pillSizePreset.slotWidthDp
                )
            }

            val widthDp: Float
            val heightDp: Float
            when (state.mode) {
                IslandMode.IDLE -> {
                    if (settings.whenIdleMode == WhenIdleMode.INFO_PILL && !state.isCalibrationPreview) {
                        val infoMetrics = DeadZoneGeometry.compactSlotMetrics(
                            holeWidthDp = holeW,
                            holeHeightDp = holeH,
                            isLandscape = zone.isLandscape,
                            slotWidthDp = settings.pillSizePreset.slotWidthDp
                        )
                        if (infoMetrics.isVerticalLandscape) {
                            widthDp = infoMetrics.pillHeightDp
                            heightDp = infoMetrics.totalWidthDp
                        } else {
                            widthDp = infoMetrics.totalWidthDp
                            heightDp = infoMetrics.pillHeightDp
                        }
                    } else {
                        val idleCamera = DeadZoneGeometry.idleCameraPillMetrics(
                            holeWidthDp = holeW,
                            holeHeightDp = holeH,
                            appleWidth = settings.appleWidthIdlePill,
                            ringDiameterDp = settings.idleRingDiameterDp
                        )
                        widthDp = idleCamera.widthDp
                        heightDp = idleCamera.heightDp
                    }
                }
                IslandMode.COMPACT -> {
                    if (compactMetrics.isVerticalLandscape) {
                        widthDp = compactMetrics.pillHeightDp
                        heightDp = compactMetrics.totalWidthDp
                    } else {
                        widthDp = compactMetrics.totalWidthDp
                        heightDp = compactMetrics.pillHeightDp
                    }
                }
                IslandMode.SPLIT -> {
                    val hasCompanion = state.secondaryActivity != null
                    if (compactMetrics.isVerticalLandscape) {
                        widthDp = compactMetrics.pillHeightDp
                        heightDp = compactMetrics.totalWidthDp + if (hasCompanion) 8f + compactMetrics.pillHeightDp else 0f
                    } else {
                        widthDp = compactMetrics.totalWidthDp + if (hasCompanion) 8f + compactMetrics.pillHeightDp else 0f
                        heightDp = compactMetrics.pillHeightDp
                    }
                }
                else -> return android.graphics.Rect()
            }

            val wPx = (widthDp * density).roundToInt().coerceAtLeast(1)
            val hPx = (heightDp * density).roundToInt().coerceAtLeast(1)
            return if (!zone.isLandscape) {
                val centerXPx = zone.cutoutRectDp.centerX * density
                val topYPx = (zone.cutoutRectDp.top - 2f).coerceAtLeast(0f) * density
                val left = (centerXPx - wPx / 2f).roundToInt().coerceAtLeast(0)
                val top = topYPx.roundToInt().coerceAtLeast(0)
                android.graphics.Rect(left, top, left + wPx, top + hPx)
            } else {
                val insetPx = (4f * density).roundToInt()
                val left = if (zone.isRightEdgeInLandscape) {
                    (zone.screenWidthPx - insetPx - wPx).coerceAtLeast(0)
                } else {
                    insetPx
                }
                val top = ((zone.screenHeightPx - hPx) / 2f).roundToInt().coerceAtLeast(0)
                android.graphics.Rect(left, top, left + wPx, top + hPx)
            }
        }
    }
}
