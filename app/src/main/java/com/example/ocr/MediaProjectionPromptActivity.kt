package com.example.ocr

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
 * Self-finishes with an error banner if the system dialog fails to appear or never returns a result.
 */
class MediaProjectionPromptActivity : ComponentActivity() {

    companion object {
        const val EXTRA_MODE = "capture_mode"
        const val MODE_VAULT_SCREENSHOT = "vault_screenshot"
        const val MODE_OCR_TIER_B = "ocr_tier_b"
        const val MODE_SCREEN_RECORD = "screen_record"
        const val MODE_LIVE_BACKDROP = "live_backdrop"
        const val EXTRA_BOUNDS = "crop_bounds"
        const val EXTRA_TAP_X = "tap_x"
        const val EXTRA_TAP_Y = "tap_y"
        const val CONSENT_UNFOCUSED_TIMEOUT_MS = 10_000L
        const val CONSENT_MAX_TIMEOUT_MS = 45_000L

        @VisibleForTesting
        internal var consentTimeoutMsForTest: Long = CONSENT_UNFOCUSED_TIMEOUT_MS

        fun launchForVaultScreenshot(context: Context) {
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
        val app = applicationContext as? DynamicIslandApp
        app?.soundManager?.playError()
        val mode = intent?.getStringExtra(EXTRA_MODE) ?: MODE_VAULT_SCREENSHOT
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
        } else if (mode == MODE_LIVE_BACKDROP) {
            app?.liveBackdropManager?.onConsentDeclined()
            CoroutineScope(Dispatchers.IO).launch {
                app?.settingsRepository?.update {
                    it.copy(liveBackdropConsentAsked = true, liveBackdropDeclined = true)
                }
            }
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        if (mgr == null) {
            finish()
            return
        }
        timeoutHandler.postDelayed(consentTimeoutRunnable, consentTimeoutMsForTest.coerceAtLeast(1L))
        val launched = runCatching {
            projectionLauncher.launch(mgr.createScreenCaptureIntent())
        }.isSuccess
        if (!launched) {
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
        if (!resultReceived && !isFinishing) {
            pausedForSystemDialog = true
            timeoutHandler.removeCallbacks(consentTimeoutRunnable)
            timeoutHandler.postDelayed(consentTimeoutRunnable, CONSENT_MAX_TIMEOUT_MS)
        }
    }

    override fun onResume() {
        super.onResume()
        if (pausedForSystemDialog && !resultReceived && !isFinishing) {
            // Returned to transparent activity without a result callback — arm the short timeout
            timeoutHandler.removeCallbacks(consentTimeoutRunnable)
            timeoutHandler.postDelayed(consentTimeoutRunnable, consentTimeoutMsForTest.coerceAtLeast(1L))
        }
    }

    override fun onDestroy() {
        timeoutHandler.removeCallbacks(consentTimeoutRunnable)
        super.onDestroy()
    }
}
