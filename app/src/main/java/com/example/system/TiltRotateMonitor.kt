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
    val statusMessage: String? = null
)

/**
 * 16th Feature — Tilt-to-Rotate Suggestion Chip:
 * - Suggests rotation when device is in portrait, ACCELEROMETER_ROTATION == 0,
 *   not landscape-hidden, and no active OTP pill.
 * - Detects tilt 60..120 deg (ROTATION_270) or 240..300 deg (ROTATION_90) held >= 700ms.
 * - Auto-hides after 4000ms or immediately when returned flat/portrait.
 * - Tier A: writes Settings.System.USER_ROTATION if Settings.System.canWrite() is true,
 *   verifying after 2000ms and reverting + showing "This app doesn't rotate" if blocked.
 */
class TiltRotateMonitor(
    private val context: Context,
    private val scope: CoroutineScope,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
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
    private var previousUserRotation: Int = Surface.ROTATION_0
    private var listenerStarted = false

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
            if (!_state.value.isLockedLandscape) {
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
        return Settings.System.canWrite(context)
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
        if (!canWriteSettings()) {
            openWriteSettingsScreen()
            showTransientStatus("Allow Modify system settings")
            return false
        }

        if (current.isLockedLandscape) {
            // Unlock back to portrait
            val restored = writeUserRotation(Surface.ROTATION_0)
            _state.value = TiltRotateUiState(
                visible = false,
                targetRotation = Surface.ROTATION_0,
                isLockedLandscape = false,
                statusMessage = if (restored) null else "Couldn't unlock rotation"
            )
            autoHideJob?.cancel()
            verifyJob?.cancel()
            return restored
        }

        val target = current.targetRotation
        previousUserRotation = runCatching {
            Settings.System.getInt(context.contentResolver, Settings.System.USER_ROTATION, Surface.ROTATION_0)
        }.getOrDefault(Surface.ROTATION_0)

        if (!writeUserRotation(target)) {
            showTransientStatus("Couldn't change rotation")
            return false
        }

        autoHideJob?.cancel()
        _state.value = TiltRotateUiState(
            visible = true,
            targetRotation = target,
            isLockedLandscape = true,
            statusMessage = "Locked in landscape"
        )

        verifyJob?.cancel()
        verifyJob = scope.launch {
            delay(ROTATION_VERIFY_DELAY_MS)
            val orientation = currentScreenOrientation()
            if (orientation == Configuration.ORIENTATION_PORTRAIT) {
                writeUserRotation(previousUserRotation)
                _state.value = TiltRotateUiState(
                    visible = false,
                    targetRotation = previousUserRotation,
                    isLockedLandscape = false,
                    statusMessage = "This app doesn't rotate"
                )
                scheduleStatusClear()
            } else {
                // Keep quiet locked chip available briefly, or clear message
                _state.value = _state.value.copy(statusMessage = null)
            }
        }
        return true
    }

    fun handleOrientationSample(orientationDeg: Int) {
        if (!enabled || !isPortraitScreen || isLandscapeHidden || hasActiveOtp || !isSystemAutoRotateOff()) {
            if (!_state.value.isLockedLandscape) clearSuggestion()
            return
        }
        if (_state.value.isLockedLandscape) {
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
                statusMessage = null
            )
            scheduleAutoHide()
        }
    }

    private fun scheduleAutoHide() {
        autoHideJob?.cancel()
        autoHideJob = scope.launch {
            delay(AUTO_HIDE_MS)
            if (!_state.value.isLockedLandscape) {
                _state.value = _state.value.copy(visible = false)
            }
        }
    }

    private fun scheduleStatusClear() {
        statusClearJob?.cancel()
        statusClearJob = scope.launch {
            delay(2_200L)
            _state.value = _state.value.copy(statusMessage = null)
        }
    }

    private fun showTransientStatus(msg: String) {
        _state.value = _state.value.copy(statusMessage = msg)
        scheduleStatusClear()
    }

    private fun clearSuggestion() {
        autoHideJob?.cancel()
        if (_state.value.visible && !_state.value.isLockedLandscape) {
            _state.value = _state.value.copy(visible = false)
        }
    }

    private fun writeUserRotation(rotation: Int): Boolean {
        return runCatching {
            Settings.System.putInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0)
            Settings.System.putInt(context.contentResolver, Settings.System.USER_ROTATION, rotation)
            true
        }.getOrDefault(false)
    }

    private fun currentScreenOrientation(): Int {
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
