package com.example.island

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.database.ContentObserver
import android.graphics.Rect
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.accessibility.AccessibilityEvent
import androidx.compose.runtime.mutableFloatStateOf
import com.example.DynamicIslandApp
import com.example.keepalive.IslandKeepAliveService
import com.example.ocr.MediaProjectionCaptureService
import com.example.ocr.MediaProjectionPromptActivity
import com.example.ocr.OcrBitmapHolder
import com.example.ocr.OcrPrivacyGate
import com.example.ocr.TierAAccessibilityReader
import com.example.ocr.TierAResult
import com.example.ocr.TierBMlKitOcr
import com.example.system.IslandSettings
import com.example.system.WhenIdleMode
import android.graphics.Bitmap
import android.os.Build
import android.view.Display
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * AccessibilityService hosting the Dynamic Island TYPE_ACCESSIBILITY_OVERLAY (with automatic
 * TYPE_APPLICATION_OVERLAY fallback when Settings.canDrawOverlays is granted).
 */
class IslandService : AccessibilityService() {

    companion object {
        const val LIFECYCLE_LOG_TAG = "IslandServiceLifecycle"
        private val serviceStartCounter = java.util.concurrent.atomic.AtomicInteger(0)

        fun currentStartCount(): Int = serviceStartCounter.get()

        @Volatile
        private var activeInstance: IslandService? = null

        private val _isRunning = MutableStateFlow(false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        /**
         * Locks the screen via AccessibilityService GLOBAL_ACTION_LOCK_SCREEN (API 28+).
         * Degrades gracefully (returns false) when Accessibility service is not active (§12-2).
         */
        fun performLockScreenAction(): Boolean {
            val svc = activeInstance ?: return false
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
            return runCatching {
                svc.performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
            }.getOrDefault(false)
        }

        private val _isHostingOverlay = MutableStateFlow(false)
        val isHostingOverlay: StateFlow<Boolean> = _isHostingOverlay.asStateFlow()

        private val _detectedCutout = MutableStateFlow<Rect?>(null)
        val detectedCutout: StateFlow<Rect?> = _detectedCutout.asStateFlow()

        private val _liveExclusionZone = MutableStateFlow<ExclusionZone?>(null)
        val liveExclusionZone: StateFlow<ExclusionZone?> = _liveExclusionZone.asStateFlow()

        private val _crossWindowBlurSupported = MutableStateFlow(false)
        val crossWindowBlurSupported: StateFlow<Boolean> = _crossWindowBlurSupported.asStateFlow()

        private val _currentForegroundApp = MutableStateFlow<String?>(null)
        val currentForegroundApp: StateFlow<String?> = _currentForegroundApp.asStateFlow()

        private val ignoredForegroundPackages = setOf(
            "com.android.systemui",
            "com.miui.home",
            "com.miui.securitycenter",
            "com.google.android.inputmethod.latin",
            "com.emoji.keyboard.touchpal",
            "com.sohu.inputmethod.sogou.xiaomi"
        )
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val pullDownFractionState = mutableFloatStateOf(0f)

    private var overlayHost: OverlayWindowHost? = null
    private var latestSettings: IslandSettings = IslandSettings()
    private var latestState: IslandState = IslandState()
    private var latestKeepAwake: Boolean = false

    private var screenshotObserver: ContentObserver? = null
    private var screenshotCheckJob: Job? = null
    private var lastTreePromptTimeMs: Long = 0L
    private var postedInitialWelcome = false
    private var landscapeDebounceJob: Job? = null
    private var displayListener: android.hardware.display.DisplayManager.DisplayListener? = null
    private var keyguardLockedListener: KeyguardManager.KeyguardLockedStateListener? = null

    private var screenReceiverRegistered = false
    private val lockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val app = applicationContext as? DynamicIslandApp ?: return
            val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            val locked = km?.isKeyguardLocked == true
            app.islandController.setDeviceLocked(locked)
            app.liveBackdropManager.setDeviceLocked(locked)
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    app.islandController.setDwellPaused(DwellPauseReason.SCREEN_OFF, true)
                    app.islandController.setFlashlightCardOpen(false)
                    app.liveBackdropManager.setDeviceLocked(true)
                }
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> {
                    app.islandController.setDwellPaused(DwellPauseReason.SCREEN_OFF, false)
                    app.liveBackdropManager.setDeviceLocked(locked)
                }
            }
        }
    }

    private fun logLifecycle(message: String) {
        android.util.Log.i(LIFECYCLE_LOG_TAG, message)
        lifecycleLogSinkForTest?.add(message)
    }

    @androidx.annotation.VisibleForTesting
    internal var lifecycleLogSinkForTest: MutableList<String>? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        val startCount = serviceStartCounter.incrementAndGet()
        logLifecycle("onServiceConnected startCount=$startCount")
        activeInstance = this
        _isRunning.value = true

        val app = applicationContext as? DynamicIslandApp ?: return
        overlayHost = OverlayWindowHost(
            serviceContext = this,
            scope = serviceScope,
            preferAccessibilityOverlay = true,
            pullDownFractionState = pullDownFractionState,
            liveExclusionZone = liveExclusionZone,
            crossWindowBlurSupported = crossWindowBlurSupported,
            onBlurSupportedChanged = { _crossWindowBlurSupported.value = it },
            onSelectModePoint = { x, y -> handleSelectModePoint(app, x, y) }
        )

        app.mediaHub.start()
        measureDisplayCutout()
        registerLockReceiver()
        registerKeyguardStateListener(app)
        registerDisplayListener(app)
        registerScreenshotObserver(app)
        IslandKeepAliveService.start(this)

        serviceScope.launch {
            val initialSettings = runCatching { app.settingsRepository.settingsFlow.first() }
                .getOrDefault(IslandSettings())
            latestSettings = initialSettings
            app.settingsRepository.update { it.copy(accessibilityWasEnabled = true) }

            measureDisplayCutout()
            val landscapeBlocked = isLandscapeHideActive(initialSettings, latestState)
            app.islandController.setLandscapeHidden(landscapeBlocked)
            if (initialSettings.islandEnabled && !landscapeBlocked) {
                val attached = overlayHost?.attach(app, latestSettings, latestState, latestKeepAwake) == true
                _isHostingOverlay.value = attached
            }
            val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            app.islandController.setDeviceLocked(km?.isKeyguardLocked == true)
            updateTiltMonitorGuards(app)
            observeStateAndSettings(app)
            observeLiveBackdropConsentTrigger(app)
        }
    }

    private fun isLandscapeHideActive(settings: IslandSettings, state: IslandState): Boolean {
        val zone = _liveExclusionZone.value ?: DeadZoneGeometry.measureLive(this, settings)
        return settings.hideInLandscape && zone.isLandscape && !state.isCalibrationPreview
    }

    private fun handleOrientationChangedDebounced(app: DynamicIslandApp, immediate: Boolean = false) {
        landscapeDebounceJob?.cancel()
        landscapeDebounceJob = serviceScope.launch {
            if (!immediate) delay(300L)
            measureDisplayCutout()
            val shouldHide = isLandscapeHideActive(latestSettings, latestState)
            val wasHidden = latestState.isLandscapeHidden
            if (shouldHide) {
                if (overlayHost?.isAttached?.value == true) {
                    overlayHost?.detach()
                    _isHostingOverlay.value = false
                }
                app.islandController.setLandscapeHidden(true)
                app.islandController.setHiddenReason("Hidden in landscape", serviceAlive = true)
            } else {
                app.islandController.setLandscapeHidden(false)
                if (latestSettings.islandEnabled && overlayHost?.isAttached?.value != true) {
                    val attached = overlayHost?.attach(app, latestSettings, latestState, latestKeepAwake) == true
                    _isHostingOverlay.value = attached
                }
                overlayHost?.updateLayout(
                    state = latestState,
                    settings = latestSettings,
                    keepAwake = latestKeepAwake,
                    zone = _liveExclusionZone.value,
                    forceTouch = true
                )
                if (wasHidden) {
                    replayQueuedLandscapeNotifications(app)
                }
            }
            updateTiltMonitorGuards(app)
        }
    }

    private fun replayQueuedLandscapeNotifications(app: DynamicIslandApp) {
        val activeKeys = com.example.notifications.NotificationActionBridge.getActiveNotificationKeys()
        val (toReplay, missed) = app.islandController.drainQueuedAfterPortraitReturn(activeKeys)
        toReplay.forEach { queued ->
            app.islandController.upsertActivity(
                queued.activity,
                autoShowCompact = true,
                autoDismissMs = queued.dwellMs,
                autoExpandToFull = queued.autoExpand
            )
        }
        if (missed.isNotEmpty()) {
            serviceScope.launch(Dispatchers.IO) {
                missed.forEach { m ->
                    app.database.notificationDao().insert(
                        com.example.notifications.NotificationEntity(
                            notificationKey = m.activity.notificationKey.ifBlank { m.activity.id },
                            packageName = m.activity.packageName,
                            appName = m.activity.appName,
                            title = m.activity.title,
                            text = m.activity.text,
                            channelId = m.activity.channelId,
                            channelName = m.activity.channelName,
                            timestamp = m.queuedAtMs,
                            statusBadge = "Missed while rotated"
                        )
                    )
                }
            }
        }
    }

    private fun updateTiltMonitorGuards(app: DynamicIslandApp) {
        val zone = _liveExclusionZone.value
        val isPortrait = !(zone?.isLandscape ?: (resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE))
        app.tiltRotateMonitor.updateGuards(
            featureEnabled = latestSettings.autoRotateButtonEnabled,
            portraitScreen = isPortrait,
            landscapeHidden = latestState.isLandscapeHidden,
            activeOtpVisible = latestState.hasActiveVisibleOtp
        )
    }

    private fun registerDisplayListener(app: DynamicIslandApp) {
        val dm = getSystemService(Context.DISPLAY_SERVICE) as? android.hardware.display.DisplayManager ?: return
        val listener = object : android.hardware.display.DisplayManager.DisplayListener {
            override fun onDisplayAdded(displayId: Int) = Unit
            override fun onDisplayRemoved(displayId: Int) = Unit
            override fun onDisplayChanged(displayId: Int) {
                if (displayId == Display.DEFAULT_DISPLAY) {
                    handleOrientationChangedDebounced(app, immediate = false)
                }
            }
        }
        displayListener = listener
        dm.registerDisplayListener(listener, Handler(Looper.getMainLooper()))
    }

    private fun unregisterDisplayListener() {
        val dm = getSystemService(Context.DISPLAY_SERVICE) as? android.hardware.display.DisplayManager ?: return
        displayListener?.let { runCatching { dm.unregisterDisplayListener(it) } }
        displayListener = null
    }

    private fun registerKeyguardStateListener(app: DynamicIslandApp) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val listener = KeyguardManager.KeyguardLockedStateListener { isLocked ->
                serviceScope.launch(Dispatchers.Main.immediate) {
                    app.islandController.setDeviceLocked(isLocked)
                    app.liveBackdropManager.setDeviceLocked(isLocked)
                }
            }
            keyguardLockedListener = listener
            runCatching { km.addKeyguardLockedStateListener(mainExecutor, listener) }
        }
    }

    private fun unregisterKeyguardStateListener() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val km = getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager ?: return
        keyguardLockedListener?.let { runCatching { km.removeKeyguardLockedStateListener(it) } }
        keyguardLockedListener = null
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val type = event?.eventType ?: return
        val app = applicationContext as? DynamicIslandApp
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString()
            if (!pkg.isNullOrBlank() && pkg != packageName && pkg !in ignoredForegroundPackages) {
                _currentForegroundApp.value = pkg
                app?.islandController?.setForegroundPackage(pkg)
            }
        }
        // Live backdrop captures are orchestrated on panel/compact transitions by MediaProjectionCaptureService
    }

    override fun onInterrupt() = Unit

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val app = applicationContext as? DynamicIslandApp
        if (app != null) {
            handleOrientationChangedDebounced(app, immediate = false)
        } else {
            measureDisplayCutout()
            overlayHost?.updateLayout(
                state = latestState,
                settings = latestSettings,
                keepAwake = latestKeepAwake,
                zone = _liveExclusionZone.value,
                forceTouch = true
            )
        }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        logLifecycle("onUnbind action=${intent?.action ?: "none"}")
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        val store = (applicationContext as? DynamicIslandApp)?.runtimeStateStore
        val epoch = serviceStartCounter.get()
        store?.recordServiceDeath(epoch)
        val deathCount = store?.getServiceDeathCount() ?: 0
        logLifecycle("onDestroy deathCount=$deathCount")
        if (activeInstance === this) activeInstance = null
        _isRunning.value = false
        _isHostingOverlay.value = false
        landscapeDebounceJob?.cancel()
        liveBackdropConsentJob?.cancel()
        liveBackdropConsentJob = null
        liveBackdropConsentInFlight = false
        unregisterDisplayListener()
        unregisterKeyguardStateListener()
        unregisterLockReceiver()
        unregisterScreenshotObserver()
        overlayHost?.detach()
        overlayHost = null
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun measureDisplayCutout() {
        val zone = DeadZoneGeometry.measureLive(this, latestSettings)
        _liveExclusionZone.value = zone
        _detectedCutout.value = zone.cutoutRectPx
    }

    private var liveBackdropConsentJob: Job? = null
    private var liveBackdropConsentInFlight: Boolean = false

    /**
     * Follow-up #18.1 §1a: Auto-requests live-backdrop MediaProjection consent ONCE after the
     * overlay is attached and the island stays continuously pure-IDLE for
     * [MediaProjectionCaptureService.LIVE_BACKDROP_CONSENT_IDLE_DEBOUNCE_MS] (>= 3 s).
     * Never re-prompts after grant or decline (manual recovery lives on the Look screen).
     */
    private fun observeLiveBackdropConsentTrigger(app: DynamicIslandApp) {
        liveBackdropConsentJob?.cancel()
        liveBackdropConsentJob = serviceScope.launch {
            combine(
                _isHostingOverlay,
                app.islandController.state,
                app.settingsRepository.settingsFlow,
                app.liveBackdropManager.snapshot
            ) { hosting, state, settings, snap ->
                if (settings.liveBackdropConsentAsked && liveBackdropConsentInFlight) {
                    liveBackdropConsentInFlight = false
                }
                if (!hosting || liveBackdropConsentInFlight) {
                    false
                } else {
                    MediaProjectionCaptureService.shouldRequestLiveBackdropConsent(
                        state = state,
                        settings = settings,
                        isSessionActive = snap.isProjectionSessionActive
                    )
                }
            }.collectLatest { eligible ->
                if (!eligible) return@collectLatest
                delay(MediaProjectionCaptureService.LIVE_BACKDROP_CONSENT_IDLE_DEBOUNCE_MS)
                val curState = app.islandController.state.value
                val curSettings = app.settingsRepository.settingsState.value
                val curSnap = app.liveBackdropManager.snapshot.value
                if (
                    _isHostingOverlay.value &&
                    !liveBackdropConsentInFlight &&
                    MediaProjectionCaptureService.shouldRequestLiveBackdropConsent(
                        state = curState,
                        settings = curSettings,
                        isSessionActive = curSnap.isProjectionSessionActive
                    )
                ) {
                    liveBackdropConsentInFlight = true
                    val isProcessDeathRegrant = curSettings.liveBackdropConsentAsked && curSettings.liveBackdropSessionWasActive
                    if (curSettings.liveBackdropSessionWasActive) {
                        app.settingsRepository.update { it.copy(liveBackdropSessionWasActive = false) }
                    }
                    android.util.Log.d(
                        "LiveBackdropTrigger",
                        "auto-launching live-backdrop consent prompt style=${curSettings.pillStyle} " +
                            "reason=${if (isProcessDeathRegrant) "process-death-regrant" else "initial"}"
                    )
                    runCatching {
                        MediaProjectionPromptActivity.launchForLiveBackdrop(this@IslandService)
                    }.onFailure { err ->
                        liveBackdropConsentInFlight = false
                        android.util.Log.w("LiveBackdropTrigger", "consent prompt launch failed", err)
                    }
                }
            }
        }
    }

    private fun observeStateAndSettings(app: DynamicIslandApp) {
        serviceScope.launch {
            app.settingsRepository.settingsFlow.collectLatest { settings ->
                latestSettings = settings
                measureDisplayCutout()
                val host = overlayHost ?: return@collectLatest
                val landscapeBlocked = isLandscapeHideActive(settings, latestState)
                app.islandController.setLandscapeHidden(landscapeBlocked)
                updateTiltMonitorGuards(app)
                if (settings.islandEnabled && !landscapeBlocked) {
                    if (!host.isAttached.value) {
                        val attached = host.attach(app, settings, latestState, latestKeepAwake)
                        _isHostingOverlay.value = attached
                        app.islandController.setHiddenReason(
                            if (attached) "Visible" else "Overlay permission blocked",
                            serviceAlive = true
                        )
                    } else {
                        host.updateLayout(latestState, settings, latestKeepAwake, _liveExclusionZone.value, forceTouch = true)
                        val hiddenMsg = when {
                            latestState.isDeviceLocked && settings.lockScreenPreset == com.example.system.LockScreenPreset.HIDDEN ->
                                "Hidden on lock screen"
                            latestState.mode == IslandMode.IDLE && settings.whenIdleMode == WhenIdleMode.HIDDEN ->
                                "Idle mode set to Hidden"
                            else -> "Visible"
                        }
                        app.islandController.setHiddenReason(hiddenMsg, serviceAlive = true)
                    }
                } else {
                    if (host.isAttached.value) {
                        host.detach()
                        _isHostingOverlay.value = false
                    }
                    val reason = if (landscapeBlocked) "Hidden in landscape" else "Master switch turned OFF in Home Hub"
                    app.islandController.setHiddenReason(reason, serviceAlive = true)
                }
            }
        }
        serviceScope.launch {
            app.islandController.state.collectLatest { state ->
                latestState = state
                app.clipboardMonitor.setForegroundActive(
                    state.mode == IslandMode.EXPANDED && latestSettings.clipboardHistoryEnabled
                )
                updateTiltMonitorGuards(app)
                if (!isLandscapeHideActive(latestSettings, state)) {
                    overlayHost?.updateLayout(state, latestSettings, latestKeepAwake, _liveExclusionZone.value)
                }
                val updatedReason = when {
                    !latestSettings.islandEnabled -> "Master switch turned OFF in Home Hub"
                    state.isLandscapeHidden -> "Hidden in landscape"
                    overlayHost?.isAttached?.value != true -> "Overlay permission blocked"
                    state.isDeviceLocked && latestSettings.lockScreenPreset == com.example.system.LockScreenPreset.HIDDEN ->
                        "Hidden on lock screen"
                    state.mode == IslandMode.IDLE && latestSettings.whenIdleMode == WhenIdleMode.HIDDEN ->
                        "Idle mode set to Hidden"
                    else -> "Visible"
                }
                app.islandController.setHiddenReason(updatedReason, serviceAlive = true)
            }
        }
        serviceScope.launch {
            app.quickTogglesManager.state.collectLatest { toggles ->
                if (latestKeepAwake != toggles.isKeepAwakeOn) {
                    latestKeepAwake = toggles.isKeepAwakeOn
                    overlayHost?.updateLayout(latestState, latestSettings, latestKeepAwake, _liveExclusionZone.value)
                }
            }
        }
    }

    private fun handleSelectModePoint(app: DynamicIslandApp, rawX: Int, rawY: Int) {
        serviceScope.launch {
            app.soundManager.playTap()
            val allowed = OcrPrivacyGate.isScreenReadingAllowed(app.settingsRepository)

            overlayHost?.hideTouchForSelectCapture()
            app.islandController.setSelectMode(false)

            try {
                if (!allowed) {
                    app.islandController.showTransientBanner("Refused: Screen Reading is OFF")
                    return@launch
                }

                delay(65L)

                val result = TierAAccessibilityReader.readNodeAtPoint(
                    service = this@IslandService,
                    screenReadingAllowed = true,
                    x = rawX,
                    y = rawY,
                    ownPackageName = packageName,
                    context = this@IslandService
                )

                when (result) {
                    is TierAResult.DelegatedToHost -> {
                        app.soundManager.playCopy()
                        app.islandController.showTransientBanner("Copied: ${result.copiedText.take(40)}")
                    }
                    is TierAResult.TextFound -> {
                        OcrBitmapHolder.clear()
                        app.islandController.setOcrSelection(result.selectionState)
                    }
                    is TierAResult.Refused -> {
                        app.islandController.showTransientBanner(result.reason)
                    }
                    is TierAResult.NoText -> {
                        val tierBAllowed = OcrPrivacyGate.isTierBAllowed(app.settingsRepository)
                        if (!tierBAllowed) {
                            app.islandController.showTransientBanner("No text at pressed point (Enable Tier B OCR for image text)")
                            return@launch
                        }

                        // §10-4: Pass block-level bounds to Tier B, falling back to smallestBounds
                        val targetBounds = result.blockBounds ?: result.bounds

                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            overlayHost?.setOverlayHiddenForCapture(true)
                            delay(60L)
                            val captured = captureDisplayScreenshotR()
                            overlayHost?.setOverlayHiddenForCapture(false)
                            if (captured != null) {
                                val recognized = TierBMlKitOcr.recognizeSelectionAtPoint(
                                    fullFrame = captured,
                                    elementBounds = targetBounds,
                                    tapX = rawX,
                                    tapY = rawY,
                                    preserveFrozenFrameForOverlay = true
                                )
                                if (recognized != null) {
                                    app.soundManager.playTap()
                                    app.islandController.setOcrSelection(recognized.selectionState)
                                } else {
                                    OcrBitmapHolder.clear()
                                    if (!captured.isRecycled) captured.recycle()
                                    app.islandController.showTransientBanner("No text detected at pressed point")
                                }
                                return@launch
                            }
                        }

                        MediaProjectionPromptActivity.launchForTierBOcr(
                            context = this@IslandService,
                            bounds = targetBounds,
                            tapX = rawX,
                            tapY = rawY
                        )
                    }
                }
            } finally {
                // §4-3: Always restore touch window on every OCR select exit path (including Tier A)
                overlayHost?.updateLayout(
                    state = app.islandController.state.value,
                    settings = latestSettings,
                    keepAwake = latestKeepAwake,
                    zone = _liveExclusionZone.value,
                    forceTouch = true
                )
            }
        }
    }

    private suspend fun captureDisplayScreenshotR(): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return suspendCancellableCoroutine { cont ->
            runCatching {
                takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    mainExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            val bmp = runCatching {
                                val hw = screenshot.hardwareBuffer
                                val cs = screenshot.colorSpace
                                val wrapped = Bitmap.wrapHardwareBuffer(hw, cs)
                                val soft = wrapped?.copy(Bitmap.Config.ARGB_8888, false)
                                wrapped?.recycle()
                                hw.close()
                                soft
                            }.getOrNull()
                            if (cont.isActive) cont.resume(bmp)
                        }

                        override fun onFailure(errorCode: Int) {
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                )
            }.onFailure {
                if (cont.isActive) cont.resume(null)
            }
        }
    }

    private fun registerScreenshotObserver(app: DynamicIslandApp) {
        unregisterScreenshotObserver()
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                val settings = latestSettings
                if (!settings.vaultEnabled || !settings.vaultAutoCapture3Finger) return

                screenshotCheckJob?.cancel()
                screenshotCheckJob = serviceScope.launch(Dispatchers.IO) {
                    delay(420L)

                    val treeStr = latestSettings.vaultScreenshotsTreeUri
                    if (!treeStr.isNullOrBlank()) {
                        val saved = app.vaultManager.ingestRecentScreenshotFromTree(Uri.parse(treeStr))
                        if (saved != null) return@launch
                    }

                    if (uri != null && uri != MediaStore.Images.Media.EXTERNAL_CONTENT_URI) {
                        val looksLikeScreenshot = checkUriIsReadableScreenshot(uri)
                        if (looksLikeScreenshot) {
                            app.vaultManager.saveFromUri(uri, sourceType = "SCREENSHOT_AUTO")
                            return@launch
                        }
                    }

                    if (treeStr.isNullOrBlank()) {
                        val now = System.currentTimeMillis()
                        if (now - lastTreePromptTimeMs > 300_000L) {
                            lastTreePromptTimeMs = now
                            app.islandController.showTransientBanner(
                                "Allow Screenshots folder in Shelf for 10m auto-store",
                                durationMs = 3200L
                            )
                        }
                    }
                }
            }
        }
        screenshotObserver = observer
        runCatching {
            contentResolver.registerContentObserver(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                true,
                observer
            )
        }
    }

    private fun checkUriIsReadableScreenshot(uri: Uri): Boolean {
        return runCatching {
            val cols = arrayOf(
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.RELATIVE_PATH
            )
            contentResolver.query(uri, cols, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val name = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME).let { if (it >= 0) c.getString(it).orEmpty() else "" }
                    val rel = c.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH).let { if (it >= 0) c.getString(it).orEmpty() else "" }
                    val combined = "$name $rel".lowercase()
                    combined.contains("screenshot")
                } else false
            } ?: false
        }.getOrDefault(false)
    }

    private fun unregisterScreenshotObserver() {
        screenshotCheckJob?.cancel()
        screenshotObserver?.let { runCatching { contentResolver.unregisterContentObserver(it) } }
        screenshotObserver = null
    }

    private fun registerLockReceiver() {
        if (screenReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        registerReceiver(lockReceiver, filter)
        screenReceiverRegistered = true
    }

    private fun unregisterLockReceiver() {
        if (!screenReceiverRegistered) return
        runCatching { unregisterReceiver(lockReceiver) }
        screenReceiverRegistered = false
    }
}
