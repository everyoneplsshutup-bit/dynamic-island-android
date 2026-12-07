package com.example.system

import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.OrientationEventListener
import android.view.Surface
import android.view.WindowManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class TiltRotateUiState(
    val visible: Boolean = false,
    val targetRotation: Int = Surface.ROTATION_90,
    val isLockedLandscape: Boolean = false,
    val isRotatingAwaitingLock: Boolean = false,
    val isInAppLockedLandscape: Boolean = false,
    val statusMessage: String? = null
) {
    val isVerifyingRotation: Boolean
        get() = isRotatingAwaitingLock
}

/**
 * 16th Feature — Tilt-to-Rotate Suggestion Chip:
 * - Suggests rotation when device is in portrait, ACCELEROMETER_ROTATION == 0,
 *   not landscape-hidden, and no active OTP pill.
 * - Detects tilt 60..120 deg (ROTATION_270) or 240..300 deg (ROTATION_90) held >= 700ms.
 * - Auto-hides after 4000ms or immediately when returned flat/portrait.
 * - Tier A: toggles system auto-rotate ON (Settings.System.ACCELEROMETER_ROTATION = 1) when
 *   Settings.System.canWrite() is true, shows "Rotating..." for 800ms, offers "Lock rotation"
 *   second state, verifies orientation after 2000ms and reverts + shows "This app doesn't rotate" if blocked.
 * - Tier B: when our own MainActivity is in the foreground, uses setRequestedLandscape(...) which
 *   rotates ONLY our own app's Activity (an overlay cannot force third-party apps to rotate).
 */
class TiltRotateMonitor(
    private val context: Context,
    private val scope: CoroutineScope,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val orientationProvider: (() -> Int)? = null,
    private val canWriteProvider: (() -> Boolean)? = null
) {
    companion object {
        const val HOLD_DURATION_MS = 700L
        const val AUTO_HIDE_MS = 4_000L
        const val ROTATING_BANNER_MS = 800L
        const val ROTATION_VERIFY_DELAY_MS = 2_000L
        const val LOCKED_BANNER_MS = 3_000L

        fun classifyTiltTargetRotation(orientationDeg: Int): Int? {
            if (orientationDeg == OrientationEventListener.ORIENTATION_UNKNOWN) return null
            val norm = ((orientationDeg % 360) + 360) % 360
            return when (norm) {
                in 60..120 -> Surface.ROTATION_270
                in 240..300 -> Surface.ROTATION_90
                else -> null
            }
        }

        fun isPortraitOrFlat(orientationDeg: Int): Boolean {
            if (orientationDeg == OrientationEventListener.ORIENTATION_UNKNOWN) return true
            val norm = ((orientationDeg % 360) + 360) % 360
            return norm <= 30 || norm >= 330
        }
    }

    private val _state = MutableStateFlow(TiltRotateUiState())
    val state: StateFlow<TiltRotateUiState> = _state.asStateFlow()

    private var enabled = true
    private var isPortraitScreen = true
    private var isLandscapeHidden = false
    private var hasActiveOtp = false
    private var isOwnAppForeground = false
    private var inAppLandscapeHandler: ((Boolean) -> Unit)? = null

    private var pendingTargetRotation: Int? = null
    private var tiltStartedAtMs: Long = 0L
    private var autoHideJob: Job? = null
    private var verifyJob: Job? = null
    private var statusClearJob: Job? = null
    private var listenerStarted = false

    private val orientationListener = object : OrientationEventListener(context) {
        override fun onOrientationChanged(orientation: Int) {
            handleOrientationSample(orientation)
        }
    }

    /**
     * Registers MainActivity's Tier B orientation toggle.
     * Note: setRequestedOrientation() affects ONLY our own MainActivity window, never other apps.
     */
    fun setInAppLandscapeHandler(handler: ((Boolean) -> Unit)?) {
        inAppLandscapeHandler = handler
    }

    fun attachActivityFallback(handler: (Boolean) -> Unit) {
        setInAppLandscapeHandler(handler)
        isOwnAppForeground = true
    }

    fun detachActivityFallback() {
        setInAppLandscapeHandler(null)
        isOwnAppForeground = false
    }

    fun updateForegroundPackage(packageName: String?) {
        isOwnAppForeground = packageName == context.packageName
    }

    fun updateGuards(
        featureEnabled: Boolean,
        portraitScreen: Boolean,
        landscapeHidden: Boolean,
        activeOtpVisible: Boolean
    ) {
        enabled = featureEnabled
        isPortraitScreen = portraitScreen
        isLandscapeHidden = landscapeHidden
        hasActiveOtp = activeOtpVisible

        val shouldListen = enabled && isPortraitScreen && !isLandscapeHidden && !hasActiveOtp
        if (shouldListen && !listenerStarted) {
            if (orientationListener.canDetectOrientation()) {
                orientationListener.enable()
                listenerStarted = true
            }
        } else if (!shouldListen && listenerStarted) {
            orientationListener.disable()
            listenerStarted = false
            clearSuggestion()
        }

        if (!shouldListen) {
            if (!_state.value.isLockedLandscape && !_state.value.isRotatingAwaitingLock) {
                clearSuggestion()
            } else if (isLandscapeHidden || hasActiveOtp || !enabled) {
                _state.value = _state.value.copy(visible = false)
            }
        }
    }

    fun stop() {
        if (listenerStarted) {
            orientationListener.disable()
            listenerStarted = false
        }
        autoHideJob?.cancel()
        verifyJob?.cancel()
        statusClearJob?.cancel()
    }

    fun canWriteSettings(): Boolean {
        return canWriteProvider?.invoke() ?: Settings.System.canWrite(context)
    }

    fun isSystemAutoRotateOff(): Boolean {
        return runCatching {
            Settings.System.getInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 0
        }.getOrDefault(true)
    }

    fun openWriteSettingsScreen(): Boolean {
        val primary = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (runCatching { context.startActivity(primary) }.isSuccess) {
            return true
        }
        // MIUI Display settings fallback
        val fallback = Intent(Settings.ACTION_DISPLAY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return runCatching { context.startActivity(fallback) }.isSuccess
    }

    fun onRotateChipTapped(): Boolean {
        val current = _state.value

        // Unlock from Tier B (own MainActivity only) or Tier A locked landscape
        if (current.isLockedLandscape) {
            verifyJob?.cancel()
            autoHideJob?.cancel()
            if (current.isInAppLockedLandscape) {
                // Tier B: rotates ONLY our own MainActivity back to portrait
                inAppLandscapeHandler?.invoke(false)
                _state.value = TiltRotateUiState(
                    visible = false,
                    targetRotation = Surface.ROTATION_0,
                    isLockedLandscape = false,
                    isInAppLockedLandscape = false,
                    statusMessage = null
                )
                return true
            }
            val lockedOff = setSystemAutoRotate(false) && writeUserRotation(Surface.ROTATION_0)
            _state.value = TiltRotateUiState(
                visible = false,
                targetRotation = Surface.ROTATION_0,
                isLockedLandscape = false,
                isRotatingAwaitingLock = false,
                statusMessage = if (lockedOff) null else "Couldn't unlock rotation"
            )
            return lockedOff
        }

        // Second Tier A state: user taps "Lock rotation" to freeze current orientation (auto-rotate OFF)
        if (current.isRotatingAwaitingLock) {
            verifyJob?.cancel()
            autoHideJob?.cancel()
            val frozen = setSystemAutoRotate(false)
            _state.value = TiltRotateUiState(
                visible = true,
                targetRotation = current.targetRotation,
                isLockedLandscape = true,
                isRotatingAwaitingLock = false,
                statusMessage = if (frozen) "Locked in landscape — tap to unlock" else "Couldn't lock rotation"
            )
            scheduleStatusClear(LOCKED_BANNER_MS)
            return frozen
        }

        // Tier B: when our own MainActivity is foreground, rotate our own Activity directly
        val tierBHandler = inAppLandscapeHandler
        if (isOwnAppForeground && tierBHandler != null) {
            autoHideJob?.cancel()
            verifyJob?.cancel()
            // Tier B rotates ONLY our own MainActivity (never external foreground apps)
            tierBHandler(true)
            _state.value = TiltRotateUiState(
                visible = true,
                targetRotation = current.targetRotation,
                isLockedLandscape = true,
                isInAppLockedLandscape = true,
                statusMessage = "Locked in landscape — tap to unlock"
            )
            scheduleStatusClear(LOCKED_BANNER_MS)
            return true
        }

        // Tier A: toggle system auto-rotate ON so the foreground app rotates if it supports landscape
        if (!canWriteSettings()) {
            openWriteSettingsScreen()
            showTransientStatus("Allow Modify system settings")
            return false
        }

        val target = current.targetRotation
        if (!setSystemAutoRotate(true)) {
            showTransientStatus("Couldn't enable auto-rotate")
            return false
        }

        autoHideJob?.cancel()
        _state.value = TiltRotateUiState(
            visible = true,
            targetRotation = target,
            isLockedLandscape = false,
            isRotatingAwaitingLock = true,
            statusMessage = "Rotating…"
        )

        verifyJob?.cancel()
        verifyJob = scope.launch {
            delay(ROTATING_BANNER_MS)
            if (_state.value.statusMessage == "Rotating…") {
                _state.value = _state.value.copy(statusMessage = null)
            }
            delay((ROTATION_VERIFY_DELAY_MS - ROTATING_BANNER_MS).coerceAtLeast(200L))
            val orientation = currentScreenOrientation()
            if (orientation == Configuration.ORIENTATION_PORTRAIT) {
                setSystemAutoRotate(false)
                _state.value = TiltRotateUiState(
                    visible = false,
                    targetRotation = Surface.ROTATION_0,
                    isLockedLandscape = false,
                    isRotatingAwaitingLock = false,
                    statusMessage = "This app doesn't rotate"
                )
                scheduleStatusClear(2_200L)
            } else {
                setSystemAutoRotate(false)
                _state.value = TiltRotateUiState(
                    visible = true,
                    targetRotation = target,
                    isLockedLandscape = true,
                    isRotatingAwaitingLock = false,
                    statusMessage = "Locked in landscape — tap to unlock"
                )
                scheduleStatusClear(LOCKED_BANNER_MS)
            }
        }
        return true
    }

    fun handleOrientationSample(orientationDeg: Int) {
        if (!enabled || !isPortraitScreen || isLandscapeHidden || hasActiveOtp) {
            if (!_state.value.isLockedLandscape && !_state.value.isRotatingAwaitingLock) clearSuggestion()
            return
        }
        if (_state.value.isLockedLandscape || _state.value.isRotatingAwaitingLock) {
            if (isPortraitOrFlat(orientationDeg)) {
                _state.value = _state.value.copy(visible = true)
            }
            return
        }
        if (!isSystemAutoRotateOff()) {
            clearSuggestion()
            return
        }

        if (isPortraitOrFlat(orientationDeg)) {
            pendingTargetRotation = null
            tiltStartedAtMs = 0L
            clearSuggestion()
            return
        }

        val target = classifyTiltTargetRotation(orientationDeg)
        if (target == null) {
            pendingTargetRotation = null
            tiltStartedAtMs = 0L
            return
        }

        val now = clockMs()
        if (pendingTargetRotation != target) {
            pendingTargetRotation = target
            tiltStartedAtMs = now
            return
        }

        if (now - tiltStartedAtMs >= HOLD_DURATION_MS && !_state.value.visible) {
            _state.value = TiltRotateUiState(
                visible = true,
                targetRotation = target,
                isLockedLandscape = false,
                isRotatingAwaitingLock = false,
                statusMessage = null
            )
            scheduleAutoHide()
        }
    }

    private fun scheduleAutoHide() {
        autoHideJob?.cancel()
        autoHideJob = scope.launch {
            delay(AUTO_HIDE_MS)
            if (!_state.value.isLockedLandscape && !_state.value.isRotatingAwaitingLock) {
                _state.value = _state.value.copy(visible = false)
            }
        }
    }

    private fun scheduleStatusClear(delayMs: Long = 2_200L) {
        statusClearJob?.cancel()
        statusClearJob = scope.launch {
            delay(delayMs)
            _state.value = _state.value.copy(statusMessage = null)
        }
    }

    private fun showTransientStatus(msg: String) {
        _state.value = _state.value.copy(statusMessage = msg)
        scheduleStatusClear(2_200L)
    }

    private fun clearSuggestion() {
        autoHideJob?.cancel()
        if (_state.value.visible && !_state.value.isLockedLandscape && !_state.value.isRotatingAwaitingLock) {
            _state.value = _state.value.copy(visible = false)
        }
    }

    private fun setSystemAutoRotate(enabled: Boolean): Boolean {
        return runCatching {
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.ACCELEROMETER_ROTATION,
                if (enabled) 1 else 0
            )
            true
        }.getOrDefault(false)
    }

    private fun writeUserRotation(rotation: Int): Boolean {
        return runCatching {
            Settings.System.putInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0)
            Settings.System.putInt(context.contentResolver, Settings.System.USER_ROTATION, rotation)
            true
        }.getOrDefault(false)
    }

    private fun currentScreenOrientation(): Int {
        orientationProvider?.let { return it.invoke() }
        val wm = context.getSystemService(WindowManager::class.java)
        @Suppress("DEPRECATION")
        val rot = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { context.display?.rotation }.getOrNull() ?: wm?.defaultDisplay?.rotation
        } else {
            wm?.defaultDisplay?.rotation
        }
        return if (rot == Surface.ROTATION_90 || rot == Surface.ROTATION_270) {
            Configuration.ORIENTATION_LANDSCAPE
        } else {
            context.resources.configuration.orientation
        }
    }
}
