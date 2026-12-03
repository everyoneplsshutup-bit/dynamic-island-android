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
    val statusMessage: String? = null,
    val isVerifyingRotation: Boolean = false
)

/**
 * 16th Feature — Tilt-to-Rotate Suggestion Chip:
 * - Suggests rotation when device is in portrait, ACCELEROMETER_ROTATION == 0,
 *   not landscape-hidden, and no active OTP pill.
 * - Detects tilt 60..120 deg (ROTATION_270) or 240..300 deg (ROTATION_90) held >= 700ms.
 * - Auto-hides after 4000ms or immediately when returned flat/portrait.
 * - Tier A: toggles system auto-rotate ON (Settings.System.ACCELEROMETER_ROTATION = 1) when
 *   Settings.System.canWrite() is true, switches chip label to "Lock rotation", verifies
 *   after 2000ms, and reverts ACCELEROMETER_ROTATION back to 0 ("This app doesn't rotate")
 *   if the foreground screen remains portrait. Tapping "Lock rotation" freezes orientation
 *   by toggling ACCELEROMETER_ROTATION back to 0.
 * - Tier B (in-app fallback only): invokes MainActivity.setRequestedLandscape().
 *   HONESTY NOTE: Activity.setRequestedOrientation() ONLY rotates this app's own Activity window;
 *   an overlay service cannot force third-party foreground apps (YouTube, Chrome, games) to rotate.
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
        const val ROTATION_VERIFY_DELAY_MS = 2_000L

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

    private var pendingTargetRotation: Int? = null
    private var tiltStartedAtMs: Long = 0L
    private var autoHideJob: Job? = null
    private var verifyJob: Job? = null
    private var statusClearJob: Job? = null
    private var listenerStarted = false

    // Tier B: strictly in-app Activity orientation callback (only affects MainActivity window when foreground)
    @Volatile
    private var activityRotateCallback: ((Boolean) -> Unit)? = null

    fun attachActivityFallback(callback: (Boolean) -> Unit) {
        activityRotateCallback = callback
    }

    fun detachActivityFallback() {
        activityRotateCallback = null
    }

    private val orientationListener = object : OrientationEventListener(context) {
        override fun onOrientationChanged(orientation: Int) {
            handleOrientationSample(orientation)
        }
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
            if (!_state.value.isLockedLandscape && !_state.value.isVerifyingRotation) {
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
        val fallbackCb = activityRotateCallback

        // Unlock from landscape (works for both Tier A and Tier B in-app landscape)
        if (current.isLockedLandscape) {
            verifyJob?.cancel()
            autoHideJob?.cancel()
            fallbackCb?.invoke(false)
            val restored = if (canWriteSettings()) writeAutoRotate(false) else true
            _state.value = TiltRotateUiState(
                visible = false,
                targetRotation = Surface.ROTATION_0,
                isLockedLandscape = false,
                isVerifyingRotation = false,
                statusMessage = if (restored) null else "Couldn't unlock rotation"
            )
            return restored
        }

        // Second tap while auto-rotate is active ("Lock rotation"): freeze current orientation
        if (current.isVerifyingRotation) {
            verifyJob?.cancel()
            autoHideJob?.cancel()
            if (canWriteSettings()) {
                writeAutoRotate(false)
            }
            _state.value = current.copy(
                visible = true,
                isLockedLandscape = true,
                isVerifyingRotation = false,
                statusMessage = "Locked in landscape — tap to unlock"
            )
            scheduleStatusClear(3_000L)
            return true
        }

        val target = current.targetRotation
        // Tier B: if app's own Activity is foreground and WRITE_SETTINGS is not granted, rotate our Activity directly
        if (!canWriteSettings()) {
            if (fallbackCb != null) {
                autoHideJob?.cancel()
                fallbackCb.invoke(true)
                _state.value = TiltRotateUiState(
                    visible = true,
                    targetRotation = target,
                    isLockedLandscape = true,
                    isVerifyingRotation = false,
                    statusMessage = "Locked in landscape — tap to unlock"
                )
                scheduleStatusClear(3_000L)
                return true
            }
            openWriteSettingsScreen()
            showTransientStatus("Allow Modify system settings")
            return false
        }

        // Tier A: toggle system auto-rotate ON so the foreground app can rotate naturally
        if (!writeAutoRotate(true)) {
            showTransientStatus("Couldn't toggle auto-rotate")
            return false
        }

        autoHideJob?.cancel()
        _state.value = TiltRotateUiState(
            visible = true,
            targetRotation = target,
            isLockedLandscape = false,
            isVerifyingRotation = true,
            statusMessage = "Rotating…"
        )

        verifyJob?.cancel()
        verifyJob = scope.launch {
            delay(800L)
            val afterShortDelay = currentScreenOrientation()
            if (afterShortDelay == Configuration.ORIENTATION_LANDSCAPE) {
                writeAutoRotate(false)
                _state.value = _state.value.copy(
                    visible = true,
                    isLockedLandscape = true,
                    isVerifyingRotation = false,
                    statusMessage = "Locked in landscape — tap to unlock"
                )
                scheduleStatusClear(3_000L)
                return@launch
            }

            delay(ROTATION_VERIFY_DELAY_MS - 800L)
            val orientation = currentScreenOrientation()
            if (orientation == Configuration.ORIENTATION_PORTRAIT) {
                // App blocked rotation: revert ACCELEROMETER_ROTATION back to 0
                writeAutoRotate(false)
                _state.value = TiltRotateUiState(
                    visible = false,
                    targetRotation = Surface.ROTATION_0,
                    isLockedLandscape = false,
                    isVerifyingRotation = false,
                    statusMessage = "This app doesn't rotate"
                )
                scheduleStatusClear()
            } else {
                writeAutoRotate(false)
                _state.value = _state.value.copy(
                    visible = true,
                    isLockedLandscape = true,
                    isVerifyingRotation = false,
                    statusMessage = "Locked in landscape — tap to unlock"
                )
                scheduleStatusClear(3_000L)
            }
        }
        return true
    }

    fun handleOrientationSample(orientationDeg: Int) {
        if (!enabled || !isPortraitScreen || isLandscapeHidden || hasActiveOtp || !isSystemAutoRotateOff()) {
            if (!_state.value.isLockedLandscape && !_state.value.isVerifyingRotation) clearSuggestion()
            return
        }
        if (_state.value.isLockedLandscape || _state.value.isVerifyingRotation) {
            if (isPortraitOrFlat(orientationDeg)) {
                _state.value = _state.value.copy(visible = true)
            }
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
                isVerifyingRotation = false,
                statusMessage = null
            )
            scheduleAutoHide()
        }
    }

    private fun scheduleAutoHide() {
        autoHideJob?.cancel()
        autoHideJob = scope.launch {
            delay(AUTO_HIDE_MS)
            if (!_state.value.isLockedLandscape && !_state.value.isVerifyingRotation) {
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
        scheduleStatusClear()
    }

    private fun clearSuggestion() {
        autoHideJob?.cancel()
        if (_state.value.visible && !_state.value.isLockedLandscape && !_state.value.isVerifyingRotation) {
            _state.value = _state.value.copy(visible = false)
        }
    }

    private fun writeAutoRotate(enabled: Boolean): Boolean {
        return runCatching {
            Settings.System.putInt(
                context.contentResolver,
                Settings.System.ACCELEROMETER_ROTATION,
                if (enabled) 1 else 0
            )
            true
        }.getOrDefault(false)
    }

    private fun currentScreenOrientation(): Int {
        orientationProvider?.let { return it() }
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
