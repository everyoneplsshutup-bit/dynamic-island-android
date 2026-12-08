package com.example.ocr

import android.app.Activity
import android.app.Notification
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.view.WindowManager
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.DynamicIslandApp
import com.example.R
import com.example.island.AlertKind
import com.example.island.IslandActivity
import com.example.island.IslandMode
import com.example.island.IslandState
import com.example.system.IslandSettings
import com.example.system.PillStyle
import com.example.ui.theme.LiveBackdropManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Handles both:
 * 1. Single-frame MediaProjection capture (Shelf screenshot / <API 30 Tier B OCR fallback)
 * 2. Interactive Screen Recording initiated from Dynamic Island Tools with 3-2-1 countdown & Movies/DynamicIsland MP4 output.
 */
class MediaProjectionCaptureService : Service() {

    companion object {
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
        const val ACTION_STOP_RECORDING = "com.example.action.STOP_SCREEN_RECORDING"
        const val ACTION_STOP_LIVE_BACKDROP = "com.example.action.STOP_LIVE_BACKDROP"
        private const val NOTIF_ID = 3042
        const val IDLE_WAIT_TIMEOUT_MS = 8_000L
        const val SINGLE_FRAME_TIMEOUT_MS = 3_000L
        const val BACKDROP_TEARDOWN_TIMEOUT_MS = 1_000L
        const val SCREENSHOT_FAILED_BANNER = "Screenshot failed, try again"

        private val _isActivelyCapturingBackdrop = MutableStateFlow(false)
        val isActivelyCapturingBackdrop: StateFlow<Boolean> = _isActivelyCapturingBackdrop.asStateFlow()

        /**
         * Live MediaProjection backdrop capture may run ONLY when the island is purely IDLE
         * (small pill only, no expanded/medium/line/compact panel, card, or prompt open).
         * When any panel opens, capture must stop immediately so the panel never self-captures.
         */
        fun isSafeIdleCaptureState(state: IslandState, settings: IslandSettings): Boolean {
            return state.mode == IslandMode.IDLE &&
                !state.isDeviceLocked &&
                !state.isLandscapeHidden &&
                !state.isFlashlightCardOpen &&
                state.approvalPrompt == null &&
                state.ocrSelection == null &&
                !state.isCalibrationPreview &&
                settings.islandEnabled &&
                !settings.solidFallback &&
                !settings.reduceGlass &&
                (settings.pillStyle == PillStyle.LIQUID_GLASS || settings.pillStyle == PillStyle.BLACK)
        }

        /** Continuous pure-IDLE debounce before auto-prompting for live-backdrop consent once. */
        const val LIVE_BACKDROP_CONSENT_IDLE_DEBOUNCE_MS = 3_000L

        /**
         * Follow-up #18.1 §1a: Pure auto-trigger gate for requesting live-backdrop MediaProjection
         * consent ONCE. Reuses [isSafeIdleCaptureState] so the #9 self-capture rule is preserved
         * by construction, never fires off-idle, never fires when already live, and never
         * re-prompts after the first grant or decline.
         */
        fun shouldRequestLiveBackdropConsent(
            state: IslandState,
            settings: IslandSettings,
            isSessionActive: Boolean
        ): Boolean = isSafeIdleCaptureState(state, settings) &&
            !settings.liveBackdropConsentAsked &&
            !settings.liveBackdropDeclined &&
            !isSessionActive

        fun formatScreenRecordingFilename(
            date: java.util.Date = java.util.Date(),
            existingNames: Set<String> = emptySet()
        ): String {
            val base = "Screen_" + java.text.SimpleDateFormat("yyyy-MM-dd_HHmm", java.util.Locale.US)
                .format(date)
            val firstCandidate = "$base.mp4"
            if (firstCandidate !in existingNames) return firstCandidate
            var suffix = 2
            while (true) {
                val candidate = "${base}_${suffix}.mp4"
                if (candidate !in existingNames) return candidate
                suffix++
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var projection: MediaProjection? = null
    private var projectionCallback: MediaProjection.Callback? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private var mediaRecorder: MediaRecorder? = null
    private var recordingJob: Job? = null
    private var liveBackdropJob: Job? = null
    private var singleFrameTimeoutJob: Job? = null
    private var pendingSingleFrameRunnable: Runnable? = null
    private var pendingStartJob: Job? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private var backdropInterruptedBySingleFrame: Boolean = false
    private var activeMode: String = ""
    private var outputUri: Uri? = null
    private var outputPfd: ParcelFileDescriptor? = null

    @VisibleForTesting
    internal var singleFrameTimeoutMsForTest: Long = SINGLE_FRAME_TIMEOUT_MS

    @VisibleForTesting
    internal var singleFrameStartDelayMsForTest: Long = 180L

    @VisibleForTesting
    internal var allowNullVirtualDisplayForTimeoutTest: Boolean = false

    @VisibleForTesting
    internal var virtualDisplayReleaseCountForTest: Int = 0

    @VisibleForTesting
    internal var imageReaderCloseCountForTest: Int = 0

    @VisibleForTesting
    internal var backdropResumeCallbackForTest: (() -> Unit)? = null

    @VisibleForTesting
    internal fun activeModeForTest(): String = activeMode

    @VisibleForTesting
    internal fun hasActiveSingleFrameResourcesForTest(): Boolean =
        virtualDisplay != null || imageReader != null || singleFrameTimeoutJob?.isActive == true

    @VisibleForTesting
    internal fun beginSingleFrameCaptureForTest(
        mp: MediaProjection? = null,
        mode: String = MediaProjectionPromptActivity.MODE_VAULT_SCREENSHOT,
        wasLiveBackdropActive: Boolean = false,
        bounds: Rect? = null,
        tapX: Int = -1,
        tapY: Int = -1,
        onVirtualDisplayCreated: ((VirtualDisplay?) -> Unit)? = null
    ) {
        if (wasLiveBackdropActive) {
            backdropInterruptedBySingleFrame = true
        }
        activeMode = mode
        projection = mp
        captureSingleFrame(mp, mode, bounds, tapX, tapY, onVirtualDisplayCreated)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP_RECORDING) {
            finalizeAndStopRecording(notifySaved = true)
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_STOP_LIVE_BACKDROP) {
            stopLiveBackdropCapture("Blur-only fallback active (stopped)")
            return START_NOT_STICKY
        }

        val mode = intent?.getStringExtra(MediaProjectionPromptActivity.EXTRA_MODE)
            ?: MediaProjectionPromptActivity.MODE_VAULT_SCREENSHOT

        val notif = buildNotification(
            isRecording = mode == MediaProjectionPromptActivity.MODE_SCREEN_RECORD,
            isLiveBackdrop = mode == MediaProjectionPromptActivity.MODE_LIVE_BACKDROP
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIF_ID,
                notif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIF_ID, notif)
        }

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        @Suppress("DEPRECATION")
        val data = intent?.getParcelableExtra<Intent>(EXTRA_RESULT_DATA)
        @Suppress("DEPRECATION")
        val bounds = intent?.getParcelableExtra<Rect>(MediaProjectionPromptActivity.EXTRA_BOUNDS)
        val tapX = intent?.getIntExtra(MediaProjectionPromptActivity.EXTRA_TAP_X, -1) ?: -1
        val tapY = intent?.getIntExtra(MediaProjectionPromptActivity.EXTRA_TAP_Y, -1) ?: -1

        if (resultCode != Activity.RESULT_OK || data == null) {
            cleanupAndStop()
            return START_NOT_STICKY
        }

        val switchingFromBackdrop = activeMode == MediaProjectionPromptActivity.MODE_LIVE_BACKDROP &&
            mode != MediaProjectionPromptActivity.MODE_LIVE_BACKDROP

        pendingStartJob?.cancel()
        if (switchingFromBackdrop) {
            backdropInterruptedBySingleFrame = mode != MediaProjectionPromptActivity.MODE_SCREEN_RECORD
            activeMode = mode
            pendingStartJob = scope.launch {
                tearDownProjectionAndAwaitBackdrop()
                (applicationContext as? DynamicIslandApp)?.liveBackdropManager?.onProjectionSessionStopped(
                    "Blur-only fallback active (switched to single-frame capture)"
                )
                startProjectionForMode(resultCode, data, mode, bounds, tapX, tapY)
            }
        } else {
            // Release any prior in-flight single-frame resources so repeated taps never leak displays
            releaseSingleFrameResources()
            releaseCurrentProjectionOnly()
            activeMode = mode
            startProjectionForMode(resultCode, data, mode, bounds, tapX, tapY)
        }
        return START_NOT_STICKY
    }

    private fun startProjectionForMode(
        resultCode: Int,
        data: Intent,
        mode: String,
        bounds: Rect?,
        tapX: Int,
        tapY: Int
    ) {
        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        val mp = mgr?.getMediaProjection(resultCode, data)
        if (mp == null) {
            cleanupAndStop()
            return
        }
        projection = mp

        when (mode) {
            MediaProjectionPromptActivity.MODE_SCREEN_RECORD -> startScreenRecording(mp)
            MediaProjectionPromptActivity.MODE_LIVE_BACKDROP -> startLiveBackdropCapture(mp)
            else -> captureSingleFrame(mp, mode, bounds, tapX, tapY)
        }
    }

    private fun hasMinimumRecordingSpace(): Boolean {
        return runCatching {
            val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
                ?.takeIf { it.exists() } ?: filesDir
            val stat = android.os.StatFs(dir.absolutePath)
            stat.availableBytes >= 200L * 1024L * 1024L
        }.getOrDefault(true)
    }

    private fun buildUniqueScreenRecordFilename(): String {
        val date = java.util.Date()
        val base = "Screen_" + java.text.SimpleDateFormat("yyyy-MM-dd_HHmm", java.util.Locale.US)
            .format(date)
        val existingNames = runCatching {
            val cols = arrayOf(MediaStore.Video.Media.DISPLAY_NAME)
            val sel = "${MediaStore.Video.Media.DISPLAY_NAME} LIKE ?"
            val args = arrayOf("${base}%")
            buildSet<String> {
                contentResolver.query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, cols, sel, args, null)?.use { c ->
                    val idx = c.getColumnIndex(MediaStore.Video.Media.DISPLAY_NAME)
                    while (idx >= 0 && c.moveToNext()) {
                        c.getString(idx)?.let { add(it) }
                    }
                }
            }
        }.getOrDefault(emptySet())

        return formatScreenRecordingFilename(date = date, existingNames = existingNames)
    }

    private fun startScreenRecording(mp: MediaProjection) {
        val app = applicationContext as? DynamicIslandApp
        if (!hasMinimumRecordingSpace()) {
            app?.soundManager?.playError()
            app?.islandController?.showTransientBanner("Low storage (<200 MB free)")
            cleanupAndStop()
            return
        }
        val mainHandler = Handler(Looper.getMainLooper())
        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                finalizeAndStopRecording(notifySaved = true)
            }
        }
        projectionCallback = callback
        runCatching { mp.registerCallback(callback, mainHandler) }

        recordingJob?.cancel()
        recordingJob = scope.launch {
            app?.islandController?.collapseToIdle()
            for (sec in 3 downTo 1) {
                app?.soundManager?.playTap()
                app?.islandController?.upsertActivity(
                    IslandActivity.ScreenRecording(
                        elapsedMs = 0L,
                        isCountdown = true,
                        countdownSec = sec
                    ),
                    autoShowCompact = true
                )
                delay(850L)
            }

            val started = beginMediaRecorder(mp)
            if (!started) {
                app?.soundManager?.playError()
                app?.islandController?.showTransientBanner("Screen recording failed to start")
                finalizeAndStopRecording(notifySaved = false)
                return@launch
            }

            app?.soundManager?.playSuccess()
            app?.islandController?.setScreenRecording(true)
            val startedAtMs = System.currentTimeMillis()
            while (isActive && projection === mp && mediaRecorder != null) {
                val elapsed = (System.currentTimeMillis() - startedAtMs).coerceAtLeast(0L)
                app?.islandController?.upsertActivity(
                    IslandActivity.ScreenRecording(
                        elapsedMs = elapsed,
                        isCountdown = false,
                        countdownSec = 0
                    ),
                    autoShowCompact = true
                )
                delay(1000L)
            }
        }
    }

    private var savedRecordingFileName: String = ""

    @Suppress("DEPRECATION")
    private fun beginMediaRecorder(mp: MediaProjection): Boolean {
        return runCatching {
            val dm = resources.displayMetrics
            val rawW = (dm.widthPixels.coerceAtLeast(480) / 2) * 2
            val rawH = (dm.heightPixels.coerceAtLeast(640) / 2) * 2
            val density = dm.densityDpi

            val fileName = buildUniqueScreenRecordFilename()
            savedRecordingFileName = fileName
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, fileName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/DynamicIsland")
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }
            val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return false
            val pfd = contentResolver.openFileDescriptor(uri, "rw") ?: return false
            outputUri = uri
            outputPfd = pfd

            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(this)
            } else {
                MediaRecorder()
            }
            recorder.setVideoSource(MediaRecorder.VideoSource.SURFACE)
            recorder.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            recorder.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
            recorder.setVideoSize(rawW, rawH)
            recorder.setVideoFrameRate(30)
            recorder.setVideoEncodingBitRate(4_500_000)
            recorder.setOutputFile(pfd.fileDescriptor)
            recorder.prepare()

            virtualDisplay = mp.createVirtualDisplay(
                "DynamicIslandScreenRecord",
                rawW,
                rawH,
                density,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                recorder.surface,
                null,
                Handler(Looper.getMainLooper())
            )
            recorder.start()
            mediaRecorder = recorder
            true
        }.getOrDefault(false)
    }

    private fun finalizeAndStopRecording(notifySaved: Boolean) {
        recordingJob?.cancel()
        recordingJob = null
        val hadRecorder = mediaRecorder != null
        // Strict teardown order: MediaRecorder -> VirtualDisplay -> MediaProjection -> PFD
        runCatching { mediaRecorder?.stop() }
        runCatching { mediaRecorder?.reset() }
        runCatching { mediaRecorder?.release() }
        mediaRecorder = null
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null

        val mp = projection
        val cb = projectionCallback
        projection = null
        projectionCallback = null
        if (mp != null && cb != null) {
            runCatching { mp.unregisterCallback(cb) }
        }
        runCatching { mp?.stop() }

        runCatching { outputPfd?.close() }
        outputPfd = null

        val uri = outputUri
        outputUri = null
        var validFile = false
        if (uri != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                runCatching {
                    val values = ContentValues().apply {
                        put(MediaStore.Video.Media.IS_PENDING, 0)
                    }
                    contentResolver.update(uri, values, null, null)
                }
            }
            val sizeBytes = runCatching {
                contentResolver.openFileDescriptor(uri, "r")?.use { it.statSize } ?: 0L
            }.getOrDefault(0L)
            if (sizeBytes <= 0L) {
                runCatching { contentResolver.delete(uri, null, null) }
            } else {
                validFile = true
            }
        }

        val app = applicationContext as? DynamicIslandApp
        app?.islandController?.removeActivity("screen_rec")
        app?.islandController?.setScreenRecording(false)
        if (notifySaved && hadRecorder && validFile) {
            app?.soundManager?.playSuccess()
            val label = savedRecordingFileName.ifBlank { "Movies/DynamicIsland" }
            app?.islandController?.upsertActivity(
                IslandActivity.Alert(
                    id = "screen_rec_saved_${System.currentTimeMillis()}",
                    kind = AlertKind.GENERAL,
                    title = "Recording saved",
                    subtitle = label
                ),
                autoShowCompact = true,
                autoDismissMs = 2400L
            )
        }
        cleanupAndStop()
    }

    private fun ensureCaptureHandler(): Handler {
        val existing = captureHandler
        if (existing != null && captureThread?.isAlive == true) return existing
        val thread = HandlerThread("DynamicIslandSingleFrameCapture").apply { start() }
        captureThread = thread
        return Handler(thread.looper).also { captureHandler = it }
    }

    private fun releaseSingleFrameResources() {
        singleFrameTimeoutJob?.cancel()
        singleFrameTimeoutJob = null
        pendingSingleFrameRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingSingleFrameRunnable = null
        virtualDisplay?.let { vd ->
            virtualDisplay = null
            runCatching { vd.release() }
            virtualDisplayReleaseCountForTest++
        }
        imageReader?.let { ir ->
            imageReader = null
            runCatching { ir.setOnImageAvailableListener(null, null) }
            runCatching { ir.close() }
            imageReaderCloseCountForTest++
        }
    }

    private fun releaseCurrentProjectionOnly() {
        val mp = projection
        val cb = projectionCallback
        projection = null
        projectionCallback = null
        if (mp != null && cb != null) {
            runCatching { mp.unregisterCallback(cb) }
        }
        runCatching { mp?.stop() }
    }

    private fun notifyBackdropResumableIfInterrupted() {
        if (!backdropInterruptedBySingleFrame) return
        backdropInterruptedBySingleFrame = false
        (applicationContext as? DynamicIslandApp)?.liveBackdropManager?.onPanelClosed()
        backdropResumeCallbackForTest?.invoke()
    }

    private fun captureSingleFrame(
        mp: MediaProjection?,
        mode: String,
        bounds: Rect?,
        tapX: Int,
        tapY: Int,
        onVirtualDisplayCreated: ((VirtualDisplay?) -> Unit)? = null
    ) {
        // Release any prior single-frame VirtualDisplay / ImageReader before creating new ones
        releaseSingleFrameResources()

        val dm = resources.displayMetrics
        val width = dm.widthPixels.coerceAtLeast(1)
        val height = dm.heightPixels.coerceAtLeast(1)
        val density = dm.densityDpi

        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        imageReader = reader
        val completed = AtomicBoolean(false)

        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                if (completed.compareAndSet(false, true)) {
                    notifyBackdropResumableIfInterrupted()
                    cleanupAndStop()
                }
            }
        }
        projectionCallback = callback
        if (mp != null) {
            runCatching { mp.registerCallback(callback, mainHandler) }
        }

        val timeoutMs = singleFrameTimeoutMsForTest.coerceAtLeast(1L)
        singleFrameTimeoutJob = scope.launch {
            delay(timeoutMs)
            if (completed.compareAndSet(false, true)) {
                val app = applicationContext as? DynamicIslandApp
                app?.soundManager?.playError()
                app?.islandController?.showTransientBanner(SCREENSHOT_FAILED_BANNER)
                notifyBackdropResumableIfInterrupted()
                cleanupAndStop()
            }
        }

        val startRunnable = Runnable {
            pendingSingleFrameRunnable = null
            if (completed.get() || projection !== mp || imageReader !== reader) return@Runnable
            val bgHandler = ensureCaptureHandler()
            val vd = runCatching {
                mp?.createVirtualDisplay(
                    "DynamicIslandSingleCapture",
                    width,
                    height,
                    density,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    reader.surface,
                    null,
                    bgHandler
                )
            }.getOrNull()
            virtualDisplay = vd
            onVirtualDisplayCreated?.invoke(vd)
            if (vd == null && !allowNullVirtualDisplayForTimeoutTest) {
                if (completed.compareAndSet(false, true)) {
                    val app = applicationContext as? DynamicIslandApp
                    app?.soundManager?.playError()
                    app?.islandController?.showTransientBanner(SCREENSHOT_FAILED_BANNER)
                    notifyBackdropResumableIfInterrupted()
                    cleanupAndStop()
                }
                return@Runnable
            }

            reader.setOnImageAvailableListener({ r ->
                if (!completed.compareAndSet(false, true)) {
                    runCatching { r.acquireLatestImage()?.close() }
                    return@setOnImageAvailableListener
                }
                r.setOnImageAvailableListener(null, null)
                // Full-frame bitmap allocation & copy executes off the main thread on captureThread
                val croppedScreen = runCatching {
                    val image = r.acquireLatestImage() ?: return@runCatching null
                    try {
                        copyImageToBitmap(image, width, height)
                    } finally {
                        runCatching { image.close() }
                    }
                }.getOrNull()

                if (croppedScreen != null) {
                    scope.launch {
                        processCapturedBitmap(croppedScreen, mode, bounds, tapX, tapY)
                    }
                } else {
                    scope.launch {
                        val app = applicationContext as? DynamicIslandApp
                        app?.soundManager?.playError()
                        app?.islandController?.showTransientBanner(SCREENSHOT_FAILED_BANNER)
                        notifyBackdropResumableIfInterrupted()
                        cleanupAndStop()
                    }
                }
            }, bgHandler)
        }
        pendingSingleFrameRunnable = startRunnable
        val startDelay = singleFrameStartDelayMsForTest.coerceAtLeast(0L)
        if (startDelay == 0L) {
            startRunnable.run()
        } else {
            mainHandler.postDelayed(startRunnable, startDelay)
        }
    }

    private fun processCapturedBitmap(frame: Bitmap, mode: String, bounds: Rect?, tapX: Int, tapY: Int) {
        val app = applicationContext as? DynamicIslandApp
        scope.launch {
            try {
                if (app != null) {
                    if (mode == MediaProjectionPromptActivity.MODE_OCR_TIER_B) {
                        val recognized = TierBMlKitOcr.recognizeSelectionAtPoint(
                            fullFrame = frame,
                            elementBounds = bounds,
                            tapX = tapX,
                            tapY = tapY,
                            preserveFrozenFrameForOverlay = true
                        )
                        if (recognized != null) {
                            app.soundManager.playTap()
                            app.islandController.setOcrSelection(recognized.selectionState)
                        } else {
                            OcrBitmapHolder.clear()
                            if (!frame.isRecycled) frame.recycle()
                            app.islandController.showTransientBanner("No text detected at selected point")
                        }
                    } else {
                        app.vaultManager.saveBitmap(frame, sourceType = "CAPTURED", namePrefix = "island_shot")
                        if (!frame.isRecycled) frame.recycle()
                    }
                } else {
                    if (!frame.isRecycled) frame.recycle()
                }
            } finally {
                notifyBackdropResumableIfInterrupted()
                cleanupAndStop()
            }
        }
    }

    private fun startLiveBackdropCapture(mp: MediaProjection) {
        val app = applicationContext as? DynamicIslandApp ?: run {
            cleanupAndStop()
            return
        }
        val dm = resources.displayMetrics
        val (screenW, screenH) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = runCatching {
                getSystemService(WindowManager::class.java)?.maximumWindowMetrics?.bounds
            }.getOrNull()
            if (bounds != null && bounds.width() > 1 && bounds.height() > 1) {
                bounds.width() to bounds.height()
            } else {
                dm.widthPixels.coerceAtLeast(2) to dm.heightPixels.coerceAtLeast(2)
            }
        } else {
            dm.widthPixels.coerceAtLeast(2) to dm.heightPixels.coerceAtLeast(2)
        }
        val adaptiveScale = com.example.ui.theme.LiveBackdropManager.resolveAdaptiveDownscaleFactor(
            app.liveBackdropManager.lastFrameCopyDurationMs
        )
        val downW = (screenW / adaptiveScale).toInt().coerceAtLeast(2)
        val downH = (screenH / adaptiveScale).toInt().coerceAtLeast(2)
        val densityDpi = dm.densityDpi

        val reader = ImageReader.newInstance(downW, downH, PixelFormat.RGBA_8888, 2)
        imageReader = reader

        val mainHandler = Handler(Looper.getMainLooper())
        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                stopLiveBackdropCapture("Blur-only fallback active (capture stopped by system/lock)")
            }
        }
        projectionCallback = callback
        runCatching { mp.registerCallback(callback, mainHandler) }

        virtualDisplay = runCatching {
            mp.createVirtualDisplay(
                "DynamicIslandLiveBackdrop",
                downW,
                downH,
                densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                mainHandler
            )
        }.getOrNull()

        if (virtualDisplay == null) {
            app.liveBackdropManager.onProjectionSessionStopped("Blur-only fallback active (VirtualDisplay unavailable)")
            cleanupAndStop()
            return
        }

        app.liveBackdropManager.onProjectionSessionStarted()
        app.liveBackdropManager.registerPreMorphCaptureHandler {
            val activeReader = imageReader ?: return@registerPreMorphCaptureHandler
            val currentSettings = app.settingsRepository.settingsState.value
            val initialIslandState = app.islandController.state.value
            if (!isSafeIdleCaptureState(initialIslandState, currentSettings)) return@registerPreMorphCaptureHandler
            scope.launch {
                val frameBmp = app.liveBackdropManager.runGuardedCapturePassOrNull {
                    runCatching { activeReader.acquireLatestImage()?.close() }
                    delay(55L)
                    if (!isSafeIdleCaptureState(app.islandController.state.value, app.settingsRepository.settingsState.value)) {
                        return@runGuardedCapturePassOrNull null
                    }
                    val latest = runCatching { activeReader.acquireLatestImage() }.getOrNull()
                        ?: return@runGuardedCapturePassOrNull null
                    try {
                        val t0 = android.os.SystemClock.elapsedRealtime()
                        val copied = kotlinx.coroutines.withContext(Dispatchers.Default) {
                            copyImageToBitmap(latest, downW, downH)
                        }
                        app.liveBackdropManager.recordFrameCopyDurationMs(android.os.SystemClock.elapsedRealtime() - t0)
                        copied
                    } finally {
                        runCatching { latest.close() }
                    }
                }
                if (frameBmp != null) {
                    val stillIdle = isSafeIdleCaptureState(
                        app.islandController.state.value,
                        app.settingsRepository.settingsState.value
                    )
                    app.liveBackdropManager.publishCapturedFrame(
                        bitmap = frameBmp,
                        screenWidthPx = screenW,
                        screenHeightPx = screenH,
                        capturedWhileIdle = stillIdle
                    )
                }
            }
        }
        liveBackdropJob?.cancel()
        liveBackdropJob = scope.launch {
            var latestSettings = app.settingsRepository.settingsState.value
            val settingsCollectJob = launch {
                app.settingsRepository.settingsState.collect { latestSettings = it }
            }
            var wasCapturing = false
            var returningFromOpen = false
            try {
                while (isActive && projection === mp) {
                    val islandState = app.islandController.state.value
                    val shouldCaptureIdle = isSafeIdleCaptureState(islandState, latestSettings)

                    if (!shouldCaptureIdle) {
                        _isActivelyCapturingBackdrop.value = false
                        wasCapturing = false
                        val hasOpenPanel = islandState.mode == IslandMode.LINE ||
                            islandState.mode == IslandMode.MEDIUM ||
                            islandState.mode == IslandMode.EXPANDED ||
                            islandState.isFlashlightCardOpen ||
                            islandState.approvalPrompt != null ||
                            islandState.ocrSelection != null
                        val isCompactOrSplit = islandState.mode == IslandMode.COMPACT ||
                            islandState.mode == IslandMode.SPLIT
                        when {
                            hasOpenPanel -> app.liveBackdropManager.onPanelOpened()
                            isCompactOrSplit -> app.liveBackdropManager.onCompactEntered()
                        }
                        // Stop capturing completely while any panel is open; bounded wait until IDLE
                        runCatching { reader.acquireLatestImage()?.close() }
                        val becameIdle = withTimeoutOrNull(IDLE_WAIT_TIMEOUT_MS) {
                            combine(
                                app.islandController.state,
                                app.settingsRepository.settingsState
                            ) { st, cfg ->
                                isSafeIdleCaptureState(st, cfg)
                            }.first { it }
                        }
                        if (becameIdle != true) {
                            app.liveBackdropManager.evaluateStaleness()
                            continue
                        }
                        returningFromOpen = true
                        app.liveBackdropManager.onPanelClosed()
                        // Allow panel collapse animation + deferred relayout to finish before any idle capture
                        android.util.Log.d(
                            "IslandCloseFlash",
                            "postCloseGraceStart delayMs=${LiveBackdropManager.POST_CLOSE_CAPTURE_GRACE_MS} style=${latestSettings.pillStyle}"
                        )
                        delay(LiveBackdropManager.POST_CLOSE_CAPTURE_GRACE_MS)
                        android.util.Log.d(
                            "IslandCloseFlash",
                            "postCloseGraceEnd resumingIdleCapture style=${latestSettings.pillStyle}"
                        )
                        continue
                    }

                    if (!wasCapturing) {
                        wasCapturing = true
                        _isActivelyCapturingBackdrop.value = true
                        if (returningFromOpen) {
                            returningFromOpen = false
                            android.util.Log.d("IslandCloseFlash", "postCloseFirstIdleCapturePass")
                        }
                    } else {
                        app.liveBackdropManager.evaluateStaleness()
                    }

                    val frameBmp = app.liveBackdropManager.runGuardedCapturePassOrNull {
                        // Drain queued pre-hide frame, wait >=3 vsyncs after content alpha=0 so pill is never captured
                        runCatching { reader.acquireLatestImage()?.close() }
                        delay(55L)
                        if (!isSafeIdleCaptureState(app.islandController.state.value, latestSettings)) {
                            return@runGuardedCapturePassOrNull null
                        }
                        var image = runCatching { reader.acquireLatestImage() }.getOrNull()
                        if (image == null) {
                            delay(28L)
                            if (isSafeIdleCaptureState(app.islandController.state.value, latestSettings)) {
                                image = runCatching { reader.acquireLatestImage() }.getOrNull()
                            }
                        }
                        if (image != null) {
                            try {
                                val t0 = android.os.SystemClock.elapsedRealtime()
                                val copied = kotlinx.coroutines.withContext(Dispatchers.Default) {
                                    copyImageToBitmap(image, downW, downH)
                                }
                                val elapsed = android.os.SystemClock.elapsedRealtime() - t0
                                app.liveBackdropManager.recordFrameCopyDurationMs(elapsed)
                                copied
                            } finally {
                                runCatching { image.close() }
                            }
                        } else {
                            null
                        }
                    }

                    if (frameBmp != null) {
                        val stillIdle = isSafeIdleCaptureState(app.islandController.state.value, latestSettings)
                        app.liveBackdropManager.publishCapturedFrame(
                            bitmap = frameBmp,
                            screenWidthPx = screenW,
                            screenHeightPx = screenH,
                            capturedWhileIdle = stillIdle
                        )
                        if (!stillIdle) {
                            app.liveBackdropManager.onPanelOpened()
                        }
                    } else {
                        app.liveBackdropManager.evaluateStaleness()
                    }

                    delay(380L)
                }
            } finally {
                _isActivelyCapturingBackdrop.value = false
                settingsCollectJob.cancel()
            }
        }
    }

    private fun copyImageToBitmap(image: android.media.Image, targetW: Int, targetH: Int): Bitmap? {
        return runCatching {
            val plane = image.planes[0]
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = (rowStride - pixelStride * targetW).coerceAtLeast(0)
            val rawBmp = Bitmap.createBitmap(
                targetW + rowPadding / pixelStride.coerceAtLeast(1),
                targetH,
                Bitmap.Config.ARGB_8888
            )
            rawBmp.copyPixelsFromBuffer(plane.buffer)
            if (rawBmp.width == targetW && rawBmp.height == targetH) {
                rawBmp
            } else {
                val cropped = Bitmap.createBitmap(rawBmp, 0, 0, targetW, targetH)
                rawBmp.recycle()
                cropped
            }
        }.getOrNull()
    }

    private fun stopLiveBackdropCapture(reason: String) {
        _isActivelyCapturingBackdrop.value = false
        liveBackdropJob?.cancel()
        liveBackdropJob = null
        (applicationContext as? DynamicIslandApp)?.liveBackdropManager?.onProjectionSessionStopped(reason)
        cleanupAndStop()
    }

    private suspend fun tearDownProjectionAndAwaitBackdrop() {
        _isActivelyCapturingBackdrop.value = false
        val job = liveBackdropJob
        liveBackdropJob = null
        if (job != null) {
            job.cancel()
            withTimeoutOrNull(BACKDROP_TEARDOWN_TIMEOUT_MS) {
                job.join()
            }
        }
        releaseSingleFrameResources()
        releaseCurrentProjectionOnly()
    }

    private fun tearDownProjectionOnly() {
        _isActivelyCapturingBackdrop.value = false
        pendingStartJob?.cancel()
        pendingStartJob = null
        liveBackdropJob?.cancel()
        liveBackdropJob = null
        releaseSingleFrameResources()
        releaseCurrentProjectionOnly()
        activeMode = ""
    }

    private fun cleanupAndStop() {
        tearDownProjectionOnly()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        tearDownProjectionOnly()
        captureThread?.quitSafely()
        captureThread = null
        captureHandler = null
        super.onDestroy()
    }

    private fun buildNotification(isRecording: Boolean, isLiveBackdrop: Boolean = false): Notification {
        val title = when {
            isRecording -> "Recording Screen"
            isLiveBackdrop -> "Liquid Glass Live Refraction"
            else -> "Single-Frame Capture"
        }
        val text = when {
            isRecording -> "Tap the island pill to stop"
            isLiveBackdrop -> "Sampling downscaled background behind Dynamic Island"
            else -> "Capturing selected frame on-device"
        }
        return NotificationCompat.Builder(this, DynamicIslandApp.CHANNEL_ACTIVE_RECORDING)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(text)
            .setSilent(true)
            .build()
    }
}
