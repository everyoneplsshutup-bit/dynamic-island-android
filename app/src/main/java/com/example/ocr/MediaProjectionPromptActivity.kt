package com.example.ocr

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.VisibleForTesting
import androidx.core.content.ContextCompat
import com.example.DynamicIslandApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * In-context MediaProjection prompt.
 * Never launched at startup and asks fresh user consent per capture / screen recording / live glass session.
 * Self-finishes with an error banner only while RESUMED without a result (never while paused for the system dialog).
 */
class MediaProjectionPromptActivity : ComponentActivity() {

    companion object {
        const val LOG_TAG = "MediaProjectionPrompt"
        const val EXTRA_MODE = "capture_mode"
        const val MODE_VAULT_SCREENSHOT = "vault_screenshot"
        const val MODE_OCR_TIER_B = "ocr_tier_b"
        const val MODE_SCREEN_RECORD = "screen_record"
        const val MODE_LIVE_BACKDROP = "live_backdrop"
        const val EXTRA_BOUNDS = "crop_bounds"
        const val EXTRA_TAP_X = "tap_x"
        const val EXTRA_TAP_Y = "tap_y"
        const val CONSENT_UNFOCUSED_TIMEOUT_MS = 10_000L

        @VisibleForTesting
        internal var consentTimeoutMsForTest: Long = CONSENT_UNFOCUSED_TIMEOUT_MS

        @VisibleForTesting
        internal var logSinkForTest: MutableList<String>? = null

        private fun logPrompt(message: String) {
            Log.i(LOG_TAG, message)
            logSinkForTest?.add(message)
        }

        /**
         * Follow-up #18.6 §1b: When a live backdrop session is active and healthy, serve the
         * Shelf screenshot directly from the live session without launching a second consent
         * prompt or calling `getMediaProjection()` (which Android uses to kill the live session).
         */
        fun launchForVaultScreenshot(context: Context) {
            if (MediaProjectionCaptureService.tryRequestSnapFromLiveSession(context)) {
                logPrompt("launch-vault-screenshot routed=snap-from-live")
                return
            }
            launchConsentForVaultScreenshot(context)
        }

        /**
         * Launches the system MediaProjection consent dialog directly for a vault screenshot.
         * Used when no live session is active or as fallback when a nominally active live loop
         * is dead/stalled (§1b.3).
         */
        fun launchConsentForVaultScreenshot(context: Context) {
            logPrompt("launch-vault-screenshot routed=consent-prompt")
            val intent = Intent(context, MediaProjectionPromptActivity::class.java).apply {
                putExtra(EXTRA_MODE, MODE_VAULT_SCREENSHOT)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }

        fun launchForTierBOcr(context: Context, bounds: Rect?, tapX: Int = -1, tapY: Int = -1) {
            val intent = Intent(context, MediaProjectionPromptActivity::class.java).apply {
                putExtra(EXTRA_MODE, MODE_OCR_TIER_B)
                putExtra(EXTRA_BOUNDS, bounds)
                putExtra(EXTRA_TAP_X, tapX)
                putExtra(EXTRA_TAP_Y, tapY)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }

        fun launchForScreenRecord(context: Context) {
            val intent = Intent(context, MediaProjectionPromptActivity::class.java).apply {
                putExtra(EXTRA_MODE, MODE_SCREEN_RECORD)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }

        fun launchForLiveBackdrop(context: Context) {
            val intent = Intent(context, MediaProjectionPromptActivity::class.java).apply {
                putExtra(EXTRA_MODE, MODE_LIVE_BACKDROP)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }

    private val timeoutHandler = Handler(Looper.getMainLooper())
    private var resultReceived = false
    private var pausedForSystemDialog = false

    private val consentTimeoutRunnable = Runnable {
        if (resultReceived || isFinishing || isDestroyed) return@Runnable
        val mode = intent?.getStringExtra(EXTRA_MODE) ?: MODE_VAULT_SCREENSHOT
        logPrompt("consent-timeout mode=$mode pausedForSystemDialog=$pausedForSystemDialog")
        val app = applicationContext as? DynamicIslandApp
        app?.soundManager?.playError()
        val message = if (mode == MODE_VAULT_SCREENSHOT) {
            MediaProjectionCaptureService.SCREENSHOT_FAILED_BANNER
        } else {
            "Screen capture prompt timed out, try again"
        }
        app?.islandController?.showTransientBanner(message)
        finish()
    }

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        resultReceived = true
        timeoutHandler.removeCallbacks(consentTimeoutRunnable)
        val mode = intent.getStringExtra(EXTRA_MODE) ?: MODE_VAULT_SCREENSHOT
        val app = applicationContext as? DynamicIslandApp
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            logPrompt("result-ok mode=$mode")
            if (mode == MODE_LIVE_BACKDROP) {
                app?.liveBackdropManager?.onConsentGranted()
                CoroutineScope(Dispatchers.IO).launch {
                    app?.settingsRepository?.update {
                        it.copy(liveBackdropConsentAsked = true, liveBackdropDeclined = false)
                    }
                }
            }
            @Suppress("DEPRECATION")
            val bounds = intent.getParcelableExtra<Rect>(EXTRA_BOUNDS)
            val tapX = intent.getIntExtra(EXTRA_TAP_X, -1)
            val tapY = intent.getIntExtra(EXTRA_TAP_Y, -1)
            val serviceIntent = Intent(this, MediaProjectionCaptureService::class.java).apply {
                putExtra(MediaProjectionCaptureService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(MediaProjectionCaptureService.EXTRA_RESULT_DATA, result.data)
                putExtra(EXTRA_MODE, mode)
                putExtra(EXTRA_BOUNDS, bounds)
                putExtra(EXTRA_TAP_X, tapX)
                putExtra(EXTRA_TAP_Y, tapY)
            }
            ContextCompat.startForegroundService(this, serviceIntent)
        } else {
            logPrompt(
                "result-cancelled-or-declined mode=$mode resultCode=${result.resultCode} " +
                    "hasData=${result.data != null}"
            )
            if (mode == MODE_LIVE_BACKDROP) {
                app?.liveBackdropManager?.onConsentDeclined()
                CoroutineScope(Dispatchers.IO).launch {
                    app?.settingsRepository?.update {
                        it.copy(liveBackdropConsentAsked = true, liveBackdropDeclined = true)
                    }
                }
            }
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mode = intent?.getStringExtra(EXTRA_MODE) ?: MODE_VAULT_SCREENSHOT
        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        if (mgr == null) {
            logPrompt("onCreate-manager-null mode=$mode")
            finish()
            return
        }
        val timeoutMs = consentTimeoutMsForTest.coerceAtLeast(1L)
        timeoutHandler.postDelayed(consentTimeoutRunnable, timeoutMs)
        val launchResult = runCatching {
            projectionLauncher.launch(mgr.createScreenCaptureIntent())
        }
        if (launchResult.isSuccess) {
            logPrompt("onCreate-launched mode=$mode timeoutMs=$timeoutMs")
        } else {
            val errName = launchResult.exceptionOrNull()?.javaClass?.simpleName ?: "unknown"
            logPrompt("onCreate-launch-failed mode=$mode error=$errName")
            resultReceived = true
            timeoutHandler.removeCallbacks(consentTimeoutRunnable)
            val app = applicationContext as? DynamicIslandApp
            app?.soundManager?.playError()
            app?.islandController?.showTransientBanner(MediaProjectionCaptureService.SCREENSHOT_FAILED_BANNER)
            finish()
        }
    }

    override fun onPause() {
        super.onPause()
        val mode = intent?.getStringExtra(EXTRA_MODE) ?: MODE_VAULT_SCREENSHOT
        if (!resultReceived && !isFinishing) {
            // Follow-up #18.6 §1d: Never time out while the system consent dialog is open.
            // Cancel the unfocused timeout completely; onResume() re-arms the short timeout
            // if the user returns without a result callback.
            pausedForSystemDialog = true
            timeoutHandler.removeCallbacks(consentTimeoutRunnable)
            logPrompt("onPause mode=$mode pausedForSystemDialog=true timeoutCancelled=true")
        } else {
            logPrompt("onPause mode=$mode resultReceived=$resultReceived isFinishing=$isFinishing")
        }
    }

    override fun onResume() {
        super.onResume()
        val mode = intent?.getStringExtra(EXTRA_MODE) ?: MODE_VAULT_SCREENSHOT
        if (pausedForSystemDialog && !resultReceived && !isFinishing) {
            // Returned to transparent activity without a result callback — arm the short timeout.
            val timeoutMs = consentTimeoutMsForTest.coerceAtLeast(1L)
            timeoutHandler.removeCallbacks(consentTimeoutRunnable)
            timeoutHandler.postDelayed(consentTimeoutRunnable, timeoutMs)
            logPrompt("onResume mode=$mode pausedForSystemDialog=true timeoutRearmedMs=$timeoutMs")
        } else {
            logPrompt("onResume mode=$mode pausedForSystemDialog=$pausedForSystemDialog")
        }
    }

    override fun onDestroy() {
        timeoutHandler.removeCallbacks(consentTimeoutRunnable)
        super.onDestroy()
    }
}
