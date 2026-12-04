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
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.example.DynamicIslandApp
import com.example.R
import com.example.island.AlertKind
import com.example.island.IslandActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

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

    private var mediaRecorder: MediaRecorder? = null
    private var recordingJob: Job? = null
    private var liveBackdropJob: Job? = null
    private var activeMode: String = ""
    private var outputUri: Uri? = null
    private var outputPfd: ParcelFileDescriptor? = null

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

        if (activeMode == MediaProjectionPromptActivity.MODE_LIVE_BACKDROP &&
            mode != MediaProjectionPromptActivity.MODE_LIVE_BACKDROP
        ) {
            tearDownProjectionOnly()
            (applicationContext as? DynamicIslandApp)?.liveBackdropManager?.onProjectionSessionStopped(
                "Blur-only fallback active (switched to single-frame capture)"
            )
        }
        activeMode = mode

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

        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
        val mp = mgr?.getMediaProjection(resultCode, data)
        if (mp == null) {
            cleanupAndStop()
            return START_NOT_STICKY
        }
        projection = mp

        when (mode) {
            MediaProjectionPromptActivity.MODE_SCREEN_RECORD -> startScreenRecording(mp)
            MediaProjectionPromptActivity.MODE_LIVE_BACKDROP -> startLiveBackdropCapture(mp)
            else -> captureSingleFrame(mp, mode, bounds, tapX, tapY)
        }
        return START_NOT_STICKY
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
            app?.islandController?.collapse()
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

    private fun captureSingleFrame(mp: MediaProjection, mode: String, bounds: Rect?, tapX: Int, tapY: Int) {
        val dm = resources.displayMetrics
        val width = dm.widthPixels.coerceAtLeast(1)
        val height = dm.heightPixels.coerceAtLeast(1)
        val density = dm.densityDpi

        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        imageReader = reader

        val mainHandler = Handler(Looper.getMainLooper())
        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                cleanupAndStop()
            }
        }
        projectionCallback = callback
        runCatching { mp.registerCallback(callback, mainHandler) }

        mainHandler.postDelayed({
            if (projection !== mp) return@postDelayed
            virtualDisplay = runCatching {
                mp.createVirtualDisplay(
                    "DynamicIslandSingleCapture",
                    width,
                    height,
                    density,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                    reader.surface,
                    null,
                    mainHandler
                )
            }.getOrNull()
            if (virtualDisplay == null) {
                cleanupAndStop()
                return@postDelayed
            }

            reader.setOnImageAvailableListener({ r ->
                r.setOnImageAvailableListener(null, null)
                val image = r.acquireLatestImage()
                if (image != null) {
                    val plane = image.planes[0]
                    val pixelStride = plane.pixelStride
                    val rowStride = plane.rowStride
                    val rowPadding = rowStride - pixelStride * width
                    val bmp = Bitmap.createBitmap(
                        width + rowPadding / pixelStride,
                        height,
                        Bitmap.Config.ARGB_8888
                    )
                    bmp.copyPixelsFromBuffer(plane.buffer)
                    image.close()

                    val croppedScreen = Bitmap.createBitmap(bmp, 0, 0, width, height)
                    if (croppedScreen !== bmp) bmp.recycle()

                    processCapturedBitmap(croppedScreen, mode, bounds, tapX, tapY)
                } else {
                    cleanupAndStop()
                }
            }, Handler(Looper.getMainLooper()))
        }, 180L)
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
        val screenW = dm.widthPixels.coerceAtLeast(2)
        val screenH = dm.heightPixels.coerceAtLeast(2)
        val downW = (screenW / com.example.ui.theme.LiveBackdropManager.DOWNSCALE_FACTOR).coerceAtLeast(2)
        val downH = (screenH / com.example.ui.theme.LiveBackdropManager.DOWNSCALE_FACTOR).coerceAtLeast(2)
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
        liveBackdropJob?.cancel()
        liveBackdropJob = scope.launch {
            var latestSettings = app.settingsRepository.settingsState.value
            val settingsCollectJob = launch {
                app.settingsRepository.settingsState.collect { latestSettings = it }
            }
            var wasCapturing = false
            try {
                while (isActive && projection === mp) {
                    val islandState = app.islandController.state.value
                    val isPanelOpen = islandState.mode == com.example.island.IslandMode.LINE ||
                        islandState.mode == com.example.island.IslandMode.MEDIUM ||
                        islandState.mode == com.example.island.IslandMode.EXPANDED
                    val shouldCaptureLiveBackdrop = isPanelOpen &&
                        latestSettings.islandEnabled &&
                        !latestSettings.solidFallback &&
                        !latestSettings.reduceGlass &&
                        latestSettings.pillStyle == com.example.system.PillStyle.LIQUID_GLASS &&
                        !islandState.isDeviceLocked &&
                        !islandState.isLandscapeHidden

                    if (!shouldCaptureLiveBackdrop) {
                        wasCapturing = false
                        // Drain any queued buffer without hiding overlay or spinning CPU while idle
                        runCatching { reader.acquireLatestImage()?.close() }
                        kotlinx.coroutines.flow.combine(
                            app.islandController.state,
                            app.settingsRepository.settingsState
                        ) { st, cfg ->
                            val open = st.mode == com.example.island.IslandMode.LINE ||
                                st.mode == com.example.island.IslandMode.MEDIUM ||
                                st.mode == com.example.island.IslandMode.EXPANDED
                            open && cfg.islandEnabled && !cfg.solidFallback && !cfg.reduceGlass &&
                                cfg.pillStyle == com.example.system.PillStyle.LIQUID_GLASS &&
                                !st.isDeviceLocked && !st.isLandscapeHidden
                        }.first { it }
                        continue
                    }

                    if (!wasCapturing) {
                        wasCapturing = true
                        app.liveBackdropManager.onPanelOpened()
                        delay(20L)
                    } else {
                        app.liveBackdropManager.evaluateStaleness()
                    }

                    val frameBmp = app.liveBackdropManager.runGuardedCapturePass {
                        // Drain any pre-hide frame so next acquired frame is strictly post-hide background only
                        runCatching { reader.acquireLatestImage()?.close() }
                        delay(28L)
                        var image = runCatching { reader.acquireLatestImage() }.getOrNull()
                        if (image == null) {
                            delay(24L)
                            image = runCatching { reader.acquireLatestImage() }.getOrNull()
                        }
                        if (image != null) {
                            try {
                                copyImageToBitmap(image, downW, downH)
                            } finally {
                                runCatching { image.close() }
                            }
                        } else {
                            null
                        }
                    }

                    if (frameBmp != null) {
                        app.liveBackdropManager.publishCapturedFrame(frameBmp, screenW, screenH)
                    } else {
                        app.liveBackdropManager.evaluateStaleness()
                    }

                    delay(180L)
                }
            } finally {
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
        liveBackdropJob?.cancel()
        liveBackdropJob = null
        (applicationContext as? DynamicIslandApp)?.liveBackdropManager?.onProjectionSessionStopped(reason)
        cleanupAndStop()
    }

    private fun tearDownProjectionOnly() {
        liveBackdropJob?.cancel()
        liveBackdropJob = null
        val mp = projection
        val cb = projectionCallback
        projection = null
        projectionCallback = null
        runCatching { virtualDisplay?.release() }
        runCatching { imageReader?.close() }
        if (mp != null && cb != null) {
            runCatching { mp.unregisterCallback(cb) }
        }
        runCatching { mp?.stop() }
        virtualDisplay = null
        imageReader = null
    }

    private fun cleanupAndStop() {
        liveBackdropJob?.cancel()
        liveBackdropJob = null
        tearDownProjectionOnly()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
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
