package com.example

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Looper
import com.example.island.AlertKind
import com.example.island.IslandActivity
import com.example.island.IslandController
import com.example.keepalive.IslandKeepAliveService
import com.example.ocr.MediaProjectionCaptureService
import com.example.ocr.MediaProjectionPromptActivity
import com.example.setup.resolveLiveBendStatusText
import com.example.setup.shouldShowGrantLiveBendAction
import com.example.system.PillStyle
import com.example.system.RuntimeStateStore
import com.example.system.TimerEngine
import com.example.ui.theme.LiveBackdropManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowLog
import java.io.File
import java.time.Duration

/**
 * Round 7 follow-up #18.6 tests (base 49ea383):
 * - §1a Liveness watchdog + loop-exit logging (_1, _2, _3, _12)
 * - §1b Snap FROM live session — no second MediaProjection (_4, _5)
 * - §1c Status from frame flow + staleness ticker (_6)
 * - §1d Consent timeout must never fire while dialog is open + branch/early-return logs (_11)
 * - §1e Monitor-side Accessibility death recording (_8)
 * - §1f Unconditional app-start line + startCount breadcrumb (_7)
 * - §1g Timer Done guard: title-match -> deterministic-id match (_9, _10)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Round7FollowUp18Dot6FeatureTest {

    private fun mainSourceFile(relativePath: String): File {
        val candidates = listOf(
            File("src/main/$relativePath"),
            File("app/src/main/$relativePath")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate main source file: $relativePath")
    }

    private fun freshStore(): RuntimeStateStore {
        val ctx = RuntimeEnvironment.getApplication()
        val store = RuntimeStateStore(ctx)
        store.clearAll()
        return store
    }

    private fun nonUniformBitmap(w: Int = 64, h: Int = 64): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.rgb(30, 80, 140))
        bmp.setPixel(0, 0, Color.rgb(240, 200, 50))
        bmp.setPixel(w - 1, h - 1, Color.rgb(180, 40, 120))
        return bmp
    }

    /**
     * Fails on base 49ea383 because no watchdog exists: when the loop job dies leaving
     * projection/VD/reader alive, the loop stays dead and no recovery pass ever runs.
     */
    @Test
    fun `followUp18Dot6_1 watchdog fires and restarts loop in-process when passes stop`() {
        val controller = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
        val service = controller.get()
        val logs = mutableListOf<String>()
        service.liveLoopLogSinkForTest = logs

        val liveMp = Shadow.newInstanceOf(MediaProjection::class.java)
        val liveVd = Shadow.newInstanceOf(VirtualDisplay::class.java)
        val liveReader = ImageReader.newInstance(32, 32, PixelFormat.RGBA_8888, 2)
        service.attachLiveSessionForTest(liveMp, liveVd, liveReader)
        service.getMediaProjectionCallCountForTest = 0
        service.vdRecreationCountForTest = 0

        val initialLoopJob = Job()
        service.attachLiveLoopJobForTest(initialLoopJob, lastPassAtMs = 1_000L, passes = 5L)
        service.recordLoopPassHeartbeatForTest(2_000L)
        service.recordLoopPassHeartbeatForTest(3_400L)

        // Simulate loop job dying while projection/VD/reader stay alive.
        service.cancelLiveLoopForTest("relaunch")
        assertTrue("Simulated loop job should be cancelled", initialLoopJob.isCancelled)

        var restarts = 0
        var newPassCompleted = false
        val afterThresholdMs = 3_400L + MediaProjectionCaptureService.LIVE_LOOP_WATCHDOG_THRESHOLD_MS + 500L
        val recovered = service.evaluateWatchdogTickForTest(
            nowMs = afterThresholdMs,
            isSafeIdle = true,
            onRestartLoop = {
                restarts++
                // New loop runs a pass in-process on the SAME projection/VD/reader.
                service.recordLoopPassHeartbeatForTest(afterThresholdMs + 100L)
                newPassCompleted = true
            }
        )

        assertTrue("Watchdog must trigger recovery after threshold", recovered)
        assertEquals("Exactly one in-process restart expected", 1, restarts)
        assertTrue("New pass must complete after in-process restart", newPassCompleted)
        assertTrue(
            "live-loop-watchdog line must be logged; logs=$logs",
            logs.any { it.contains("live-loop-watchdog") && it.contains("sessionActive=true") }
        )
        assertEquals("Zero getMediaProjection calls allowed on recovery", 0, service.getMediaProjectionCallCountForTest)
        assertEquals("Zero VD recreations allowed on recovery", 0, service.vdRecreationCountForTest)
        assertSame("Same live projection retained", liveMp, service.liveProjectionForTest())
        assertSame("Same live VirtualDisplay retained", liveVd, service.liveVirtualDisplayForTest())
        assertSame("Same live ImageReader retained", liveReader, service.liveImageReaderForTest())

        liveReader.close()
        controller.destroy()
    }

    /**
     * Fails on base 49ea383 because no pass heartbeat or watchdog tick exists.
     */
    @Test
    fun `followUp18Dot6_2 watchdog does not fire during healthy loop passes`() {
        val controller = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
        val service = controller.get()
        val logs = mutableListOf<String>()
        service.liveLoopLogSinkForTest = logs

        val liveMp = Shadow.newInstanceOf(MediaProjection::class.java)
        val liveReader = ImageReader.newInstance(32, 32, PixelFormat.RGBA_8888, 2)
        service.attachLiveSessionForTest(liveMp, null, liveReader)

        var nowMs = 1_000L
        var restarts = 0
        var previousHeartbeat = 0L
        // 16 passes at 1.4 s intervals = 22.4 s (> 15 s watchdog threshold).
        repeat(16) {
            nowMs += 1_400L
            service.recordLoopPassHeartbeatForTest(nowMs)
            val currentHeartbeat = service.lastLoopPassAtMsForTest()
            assertTrue("Heartbeat must advance on every pass", currentHeartbeat > previousHeartbeat)
            previousHeartbeat = currentHeartbeat

            val fired = service.evaluateWatchdogTickForTest(
                nowMs = nowMs + 500L,
                isSafeIdle = true,
                onRestartLoop = { restarts++ }
            )
            assertFalse("Watchdog must stay quiet during healthy loop", fired)
        }

        assertEquals(0, restarts)
        assertEquals(0, service.watchdogRecoveryCountForTest())
        assertTrue(
            "Zero watchdog lines expected; logs=$logs",
            logs.none { it.contains("live-loop-watchdog") }
        )

        liveReader.close()
        controller.destroy()
    }

    /**
     * Fails on base 49ea383 because the watchdog-disarm flag does not exist on live-vd-dead.
     */
    @Test
    fun `followUp18Dot6_3 watchdog is disarmed when live-vd-dead fires after 3 timeouts`() {
        val controller = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
        val service = controller.get()
        val logs = mutableListOf<String>()
        service.liveLoopLogSinkForTest = logs

        val liveMp = Shadow.newInstanceOf(MediaProjection::class.java)
        val liveReader = ImageReader.newInstance(32, 32, PixelFormat.RGBA_8888, 2)
        service.attachLiveSessionForTest(liveMp, null, liveReader)
        service.recordLoopPassHeartbeatForTest(1_000L)

        var released = false
        var createNewCalls = 0
        repeat(MediaProjectionCaptureService.VD_STARVATION_FALLBACK_THRESHOLD) {
            service.recordLiveTimeoutAndMaybeRecreateForTest(
                timedOut = true,
                releaseOld = { released = true },
                createNew = {
                    createNewCalls++
                    true
                }
            )
        }

        assertTrue("Old resources must be released on live-vd-dead", released)
        assertEquals("VD recreate must never be called", 0, createNewCalls)
        assertTrue("live-vd-dead must be logged", logs.any { it.contains("live-vd-dead") })
        assertTrue("Watchdog must be disarmed after live-vd-dead", service.isWatchdogDisarmedForTest())

        var restarts = 0
        val firedAfterDead = service.evaluateWatchdogTickForTest(
            nowMs = 1_000L + MediaProjectionCaptureService.LIVE_LOOP_WATCHDOG_THRESHOLD_MS + 10_000L,
            isSafeIdle = true,
            onRestartLoop = { restarts++ }
        )
        assertFalse("Disarmed watchdog must not fire", firedAfterDead)
        assertEquals(0, restarts)
        assertTrue(
            "No watchdog recovery line allowed after live-vd-dead",
            logs.none { it.contains("live-loop-watchdog") }
        )

        liveReader.close()
        controller.destroy()
    }

    /**
     * Fails on base 49ea383 because snaps issued a second getMediaProjection() call (which causes
     * Android to kill the active live projection) instead of serving from the live session.
     */
    @Test
    fun `followUp18Dot6_4 snap serves from live session with zero getMediaProjection calls and reconciles size`() {
        runBlocking {
        val controller = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
        val service = controller.get()
        val logs = mutableListOf<String>()
        service.liveLoopLogSinkForTest = logs

        val liveMp = Shadow.newInstanceOf(MediaProjection::class.java)
        val liveVd = Shadow.newInstanceOf(VirtualDisplay::class.java)
        val liveReader = ImageReader.newInstance(32, 32, PixelFormat.RGBA_8888, 2)
        service.attachLiveSessionForTest(liveMp, liveVd, liveReader)
        service.getMediaProjectionCallCountForTest = 0

        var fakeNow = 10_000L
        val manager = LiveBackdropManager(clockMs = { fakeNow })
        manager.onProjectionSessionStarted()
        // Simulate 1080x2400-aspect live frame reconciled against 1080x2201 snap displayMetrics bounds.
        val liveFrame = nonUniformBitmap(w = 108, h = 240)
        assertTrue(manager.publishCapturedFrame(liveFrame, 108, 240, capturedWhileIdle = true))

        val savedBitmaps = mutableListOf<Bitmap>()
        var fallbackCalls = 0
        val ok = service.requestSnapFromLiveForTest(
            manager = manager,
            targetWidthPx = 108,
            targetHeightPx = 220,
            onSaveBitmap = { savedBitmaps += it },
            onConsentFallback = { fallbackCalls++ }
        )

        assertTrue("Snap must succeed directly from live session", ok)
        assertEquals("Zero getMediaProjection calls allowed while live is active", 0, service.getMediaProjectionCallCountForTest)
        assertEquals("No consent fallback expected when live frame is fresh", 0, fallbackCalls)
        assertEquals("Exactly one bitmap must be saved to Shelf vault", 1, savedBitmaps.size)
        assertEquals("Reconciled width matches displayMetrics target", 108, savedBitmaps[0].width)
        assertEquals("Reconciled height cropped to displayMetrics target", 220, savedBitmaps[0].height)
        assertSame("Live projection unchanged", liveMp, service.liveProjectionForTest())
        assertSame("Live VD unchanged", liveVd, service.liveVirtualDisplayForTest())
        assertSame("Live ImageReader unchanged", liveReader, service.liveImageReaderForTest())
        assertTrue("snap-from-live logged", logs.any { it.contains("snap-from-live") })
        assertTrue("snap-live-frame-saved logged", logs.any { it.contains("snap-live-frame-saved size=108x220") })
        assertFalse("Service must NOT call stopSelf()", Shadows.shadowOf(service).isStoppedBySelf)

        savedBitmaps.forEach { if (!it.isRecycled) it.recycle() }
        manager.onProjectionSessionStopped()
        liveReader.close()
        controller.destroy()
        }
    }

    /**
     * Fails on base 49ea383 because snap obtained a second MediaProjection / tore down the live session.
     */
    @Test
    fun `followUp18Dot6_5 live loop continues completing passes after snap with no manual grant`() {
        runBlocking {
        val controller = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
        val service = controller.get()
        val logs = mutableListOf<String>()
        service.liveLoopLogSinkForTest = logs
        service.displayRefreshRateHzForTest = 60f

        val liveMp = Shadow.newInstanceOf(MediaProjection::class.java)
        val liveVd = Shadow.newInstanceOf(VirtualDisplay::class.java)
        val liveReader = ImageReader.newInstance(32, 32, PixelFormat.RGBA_8888, 2)
        service.attachLiveSessionForTest(liveMp, liveVd, liveReader)
        service.getMediaProjectionCallCountForTest = 0

        var fakeNow = 20_000L
        val manager = LiveBackdropManager(clockMs = { fakeNow })
        manager.onProjectionSessionStarted()
        val initialFrame = nonUniformBitmap(48, 48)
        assertTrue(manager.publishCapturedFrame(initialFrame, 48, 48, capturedWhileIdle = true))

        var savedCount = 0
        assertTrue(
            service.requestSnapFromLiveForTest(
                manager = manager,
                targetWidthPx = 48,
                targetHeightPx = 48,
                onSaveBitmap = {
                    savedCount++
                    if (!it.isRecycled) it.recycle()
                }
            )
        )
        assertEquals(1, savedCount)

        // Drive next post-snap live loop pass without any new Grant.
        fakeNow += 400L
        manager.registerOverlayHideHandler {}
        manager.registerOverlayDrawSignalProvider { true }
        val nextFrame = nonUniformBitmap(48, 48)
        nextFrame.setPixel(2, 2, Color.GREEN)
        val acquired = service.awaitAndCopyPostHideFrameForTest(
            manager = manager,
            clockMs = { fakeNow },
            tryAcquireQueued = { nextFrame },
            onAcquireFrame = { nextFrame }
        )

        assertNotNull("Post-snap live pass must acquire a new frame", acquired)
        assertTrue("hide-drawn must be logged on post-snap pass", logs.any { it.contains("hide-drawn") })
        assertTrue("Session must remain active after snap", manager.snapshot.value.isProjectionSessionActive)
        assertSame("Live projection still attached", liveMp, service.liveProjectionForTest())
        assertEquals("Zero getMediaProjection calls needed", 0, service.getMediaProjectionCallCountForTest)

        if (acquired != null && !acquired.isRecycled) acquired.recycle()
        manager.onProjectionSessionStopped()
        liveReader.close()
        controller.destroy()
        }
    }

    /**
     * Fails on base 49ea383 because resolveLiveBendStatusText returned "Live AGSL rim bend active"
     * from isSessionActive && hasBitmap regardless of frame age, and Grant stayed hidden.
     */
    @Test
    fun `followUp18Dot6_6 Look status reports stalled and reveals Grant when frame is stale`() {
        var fakeNow = 10_000L
        val manager = LiveBackdropManager(clockMs = { fakeNow })
        manager.onProjectionSessionStarted()
        val bmp = nonUniformBitmap(32, 32)
        assertTrue(manager.publishCapturedFrame(bmp, 32, 32, capturedWhileIdle = true))

        // While fresh: active + Grant hidden.
        assertTrue(manager.isLiveFrameUsableNow())
        val freshStatus = resolveLiveBendStatusText(
            pillStyle = PillStyle.BLACK,
            solidFallback = false,
            isSessionActive = true,
            hasBitmap = true,
            fallbackReason = null,
            isFrameFresh = true,
            lastFrameAgeMs = 100L,
            isStale = false
        )
        assertTrue("Fresh status should report active", freshStatus.contains("active"))
        assertFalse(
            shouldShowGrantLiveBendAction(
                pillStyle = PillStyle.BLACK,
                solidFallback = false,
                isSessionActive = true,
                hasBitmap = true,
                isFrameFresh = true,
                isStale = false
            )
        )

        // Advance clock past STALE_THRESHOLD_MS (1200 ms) with no new frame.
        fakeNow += LiveBackdropManager.STALE_THRESHOLD_MS + 3_000L
        assertFalse("Frame must no longer be usable past STALE_THRESHOLD_MS", manager.isLiveFrameUsableNow())

        // Case A: before evaluateStaleness() drops bitmap.
        val stalledWithBmp = resolveLiveBendStatusText(
            pillStyle = PillStyle.BLACK,
            solidFallback = false,
            isSessionActive = true,
            hasBitmap = true,
            fallbackReason = null,
            isFrameFresh = false,
            lastFrameAgeMs = 4_200L,
            isStale = false
        )
        assertTrue("Stalled status must contain 'stalled': $stalledWithBmp", stalledWithBmp.contains("stalled", ignoreCase = true))
        assertFalse("Stalled status must NOT contain 'active': $stalledWithBmp", stalledWithBmp.contains("active", ignoreCase = true))
        assertTrue(
            "Grant action must be visible when stalled",
            shouldShowGrantLiveBendAction(
                pillStyle = PillStyle.BLACK,
                solidFallback = false,
                isSessionActive = true,
                hasBitmap = true,
                isFrameFresh = false,
                isStale = false
            )
        )

        // Case B: after 1 s staleness ticker runs evaluateStaleness() and drops bitmap (isStale=true, bitmap=null).
        manager.evaluateStaleness()
        val snap = manager.snapshot.value
        assertTrue("evaluateStaleness must mark snapshot stale", snap.isStale)
        val stalledAfterDrop = resolveLiveBendStatusText(
            pillStyle = PillStyle.BLACK,
            solidFallback = false,
            isSessionActive = snap.isProjectionSessionActive,
            hasBitmap = snap.bitmap != null,
            fallbackReason = snap.fallbackReason,
            isFrameFresh = manager.isLiveFrameUsableNow(),
            lastFrameAgeMs = 4_200L,
            isStale = snap.isStale
        )
        assertTrue("Post-drop status must contain 'stalled': $stalledAfterDrop", stalledAfterDrop.contains("stalled", ignoreCase = true))
        assertFalse("Post-drop status must NOT contain 'active': $stalledAfterDrop", stalledAfterDrop.contains("active", ignoreCase = true))
        assertTrue(
            "Grant action must stay visible after bitmap drop",
            shouldShowGrantLiveBendAction(
                pillStyle = PillStyle.BLACK,
                solidFallback = false,
                isSessionActive = snap.isProjectionSessionActive,
                hasBitmap = snap.bitmap != null,
                isFrameFresh = manager.isLiveFrameUsableNow(),
                isStale = snap.isStale
            )
        )
        manager.onProjectionSessionStopped()
    }

    /**
     * Fails on base 49ea383 because no unconditional app-start line exists (only app-start-unclean
     * inside `if (startReport.wasUnclean)`).
     */
    @Test
    fun `followUp18Dot6_7 unconditional app-start line fires even after clean shutdown`() {
        val app = RuntimeEnvironment.getApplication() as DynamicIslandApp
        val store = RuntimeStateStore(app)
        store.markCleanShutdown()
        val beforeCount = store.getAppStartCount()

        ShadowLog.clear()
        app.onCreate()

        val afterCount = store.getAppStartCount()
        assertEquals("startCount must increment on every onCreate", beforeCount + 1, afterCount)
        val logs = ShadowLog.getLogsForTag(DynamicIslandApp.APP_LOG_TAG).map { it.msg }
        assertTrue(
            "Unconditional app-start line must fire after clean shutdown; logs=$logs",
            logs.any { it.contains("app-start pid=") && it.contains("startCount=$afterCount") }
        )
        assertTrue(
            "app-start-unclean must NOT fire after clean shutdown; logs=$logs",
            logs.none { it.contains("app-start-unclean") }
        )
    }

    /**
     * Fails on base 49ea383 because IslandKeepAliveService monitor only posted a notification on
     * active->inactive and never recorded an Accessibility death without onDestroy.
     */
    @Test
    fun `followUp18Dot6_8 keep-alive monitor records Accessibility death once per startCount epoch`() {
        val app = RuntimeEnvironment.getApplication() as DynamicIslandApp
        app.runtimeStateStore.clearAll()
        assertEquals(0, app.runtimeStateStore.getServiceDeathCount())

        val controller = Robolectric.buildService(IslandKeepAliveService::class.java).create()
        val keepAlive = controller.get()
        val logs = mutableListOf<String>()
        keepAlive.monitorLogSinkForTest = logs

        // Active -> inactive transition WITHOUT IslandService.onDestroy being called.
        val firstRecorded = keepAlive.recordAccessibilityLostIfNewEpoch(app, startCountEpoch = 7)
        assertTrue("First observation for epoch 7 must record death", firstRecorded)
        assertEquals(1, app.runtimeStateStore.getServiceDeathCount())
        assertTrue(
            "accessibility-service-lost line must be logged; logs=$logs",
            logs.any { it.contains("accessibility-service-lost startCount=7") }
        )

        // Second observation for the SAME epoch (e.g. duplicate poll or late onDestroy) must NOT double count.
        val secondRecorded = keepAlive.recordAccessibilityLostIfNewEpoch(app, startCountEpoch = 7)
        assertFalse("Duplicate observation for epoch 7 must dedupe", secondRecorded)
        assertFalse("onDestroy sharing same epoch 7 must also dedupe", app.runtimeStateStore.recordServiceDeath(7))
        assertEquals(1, app.runtimeStateStore.getServiceDeathCount())

        // Subsequent new epoch DOES increment.
        assertTrue(keepAlive.recordAccessibilityLostIfNewEpoch(app, startCountEpoch = 8))
        assertEquals(2, app.runtimeStateStore.getServiceDeathCount())

        controller.destroy()
    }

    /**
     * Fails on base 49ea383 because TimerEngine suppressed Timer Done whenever ANY card with
     * title "Timer Done" was in alertsHistory (title match instead of deterministic run id).
     */
    @Test
    fun `followUp18Dot6_9 dead-window Timer Done re-fires when earlier run card is already in inbox`() {
        val ctx = RuntimeEnvironment.getApplication()
        val store = freshStore()
        val earlierEndMs = 1_700_000_060_000L
        val newEndMs = 1_700_000_180_000L // past System.currentTimeMillis() in 2026

        // Seed persisted inbox with an EARLIER run's Timer Done card.
        val earlierCard = IslandActivity.Alert(
            id = "alert_timer_done_$earlierEndMs",
            priority = 95,
            timestamp = earlierEndMs,
            kind = AlertKind.TIMER_DONE,
            title = "Timer Done",
            subtitle = "01:00 finished"
        )
        store.saveInboxHistory(listOf(earlierCard), emptyList())

        // Seed a persisted running timer whose endWallMs fell inside a dead window.
        store.saveTimerState(
            endWallMs = newEndMs,
            label = "Timer",
            totalMs = 60_000L,
            isRunning = true,
            remainingMs = 30_000L
        )

        val islandController = IslandController(stateStore = store)
        TimerEngine(
            context = ctx,
            islandController = islandController,
            stateStore = store,
            onTimerCompletedSound = {}
        )

        val timerDoneCards = islandController.state.value.alertsHistory.filter { it.kind == AlertKind.TIMER_DONE }
        assertEquals("Both earlier and new run Timer Done cards must exist", 2, timerDoneCards.size)
        assertTrue(timerDoneCards.any { it.id == "alert_timer_done_$earlierEndMs" })
        assertTrue(timerDoneCards.any { it.id == "alert_timer_done_$newEndMs" })
    }

    /**
     * Fails on base 49ea383 because card id_B never appears after relaunch (suppressed by title match on id_A).
     */
    @Test
    fun `followUp18Dot6_10 Timer Done appears exactly once per run across two relaunches`() {
        val ctx = RuntimeEnvironment.getApplication()
        val store = freshStore()
        val endMsA = 1_700_000_010_000L
        val endMsB = 1_700_000_090_000L

        // Run 1: complete timer A live (card id_A persisted).
        val cardA = IslandActivity.Alert(
            id = "alert_timer_done_$endMsA",
            priority = 95,
            timestamp = endMsA,
            kind = AlertKind.TIMER_DONE,
            title = "Timer Done",
            subtitle = "01:00 finished"
        )
        store.saveInboxHistory(listOf(cardA), emptyList())

        // Run 2: timer B was running when process died, and endMsB passed before relaunch #1.
        store.saveTimerState(
            endWallMs = endMsB,
            label = "Timer",
            totalMs = 120_000L,
            isRunning = true,
            remainingMs = 45_000L
        )

        // Relaunch #1: id_B fires once; id_A untouched (2 total).
        val controller1 = IslandController(stateStore = store)
        TimerEngine(ctx, controller1, stateStore = store, onTimerCompletedSound = {})
        val afterFirstRelaunch = controller1.state.value.alertsHistory.filter { it.kind == AlertKind.TIMER_DONE }
        assertEquals("Expected 2 cards (id_A and id_B) after relaunch #1", 2, afterFirstRelaunch.size)
        assertEquals(1, afterFirstRelaunch.count { it.id == "alert_timer_done_$endMsA" })
        assertEquals(1, afterFirstRelaunch.count { it.id == "alert_timer_done_$endMsB" })

        // Even if timer B persisted state were somehow still present on relaunch #2, id_B guard suppresses duplicate.
        store.saveTimerState(
            endWallMs = endMsB,
            label = "Timer",
            totalMs = 120_000L,
            isRunning = true,
            remainingMs = 45_000L
        )
        val controller2 = IslandController(stateStore = store)
        TimerEngine(ctx, controller2, stateStore = store, onTimerCompletedSound = {})
        val afterSecondRelaunch = controller2.state.value.alertsHistory.filter { it.kind == AlertKind.TIMER_DONE }
        assertEquals("Still exactly 2 cards after relaunch #2 (no double-fire)", 2, afterSecondRelaunch.size)
        assertEquals(1, afterSecondRelaunch.count { it.id == "alert_timer_done_$endMsB" })
    }

    /**
     * Fails on base 49ea383 because MediaProjectionPromptActivity.onPause() posted a 45 s timeout
     * while paused for the system dialog (finishing silently), and service early returns logged nothing.
     */
    @Test
    fun `followUp18Dot6_11 prompt never times out while paused-for-dialog and early returns all log`() {
        val promptLogs = mutableListOf<String>()
        MediaProjectionPromptActivity.logSinkForTest = promptLogs
        MediaProjectionPromptActivity.consentTimeoutMsForTest = 500L
        try {
            val intent = Intent(RuntimeEnvironment.getApplication(), MediaProjectionPromptActivity::class.java).apply {
                putExtra(MediaProjectionPromptActivity.EXTRA_MODE, MediaProjectionPromptActivity.MODE_LIVE_BACKDROP)
            }
            val actController = Robolectric.buildActivity(MediaProjectionPromptActivity::class.java, intent)
                .create()
                .start()
                .resume()
                .pause()
            val activity = actController.get()
            val mainLooper = Shadows.shadowOf(Looper.getMainLooper())

            // Advance well past old 45 s timeout (135 s) while paused for the system consent dialog.
            mainLooper.idleFor(Duration.ofSeconds(135))
            assertFalse("Prompt activity must NOT finish while paused for system dialog", activity.isFinishing)
            assertTrue(
                "No consent-timeout log allowed while paused; logs=$promptLogs",
                promptLogs.none { it.contains("consent-timeout") }
            )
            assertTrue(
                "onPause transition must be logged; logs=$promptLogs",
                promptLogs.any { it.contains("onPause") && it.contains("timeoutCancelled=true") }
            )

            // Resume without a result callback -> short timeout re-arms and logs consent-timeout.
            actController.resume()
            assertTrue(
                "onResume re-arm must be logged; logs=$promptLogs",
                promptLogs.any { it.contains("onResume") && it.contains("timeoutRearmedMs=500") }
            )
            mainLooper.idleFor(Duration.ofMillis(600))
            assertTrue("Short timeout must fire after resuming without result", activity.isFinishing)
            assertTrue(
                "consent-timeout must be logged after resume timeout; logs=$promptLogs",
                promptLogs.any { it.contains("consent-timeout") }
            )
            actController.destroy()
        } finally {
            MediaProjectionPromptActivity.logSinkForTest = null
            MediaProjectionPromptActivity.consentTimeoutMsForTest = MediaProjectionPromptActivity.CONSENT_UNFOCUSED_TIMEOUT_MS
        }

        // Service-side silent early returns must all log.
        val svcController = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
        val service = svcController.get()
        val svcLogs = mutableListOf<String>()
        service.liveLoopLogSinkForTest = svcLogs

        // 1) startProjectionForMode returning null projection logs get-media-projection-null.
        val started = service.invokeStartProjectionForModeForTest(
            resultCode = Activity.RESULT_OK,
            data = Intent("test.EMPTY"),
            mode = MediaProjectionPromptActivity.MODE_LIVE_BACKDROP,
            stopOnNullProjection = false
        )
        assertFalse(started)
        assertTrue(
            "Null projection must log get-media-projection-null; logs=$svcLogs",
            svcLogs.any { it.contains("get-media-projection-null") }
        )

        // 2) onStartCommand with cancelled result logs session-start-aborted.
        val cancelledIntent = Intent(RuntimeEnvironment.getApplication(), MediaProjectionCaptureService::class.java).apply {
            putExtra(MediaProjectionCaptureService.EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            putExtra(MediaProjectionPromptActivity.EXTRA_MODE, MediaProjectionPromptActivity.MODE_LIVE_BACKDROP)
        }
        service.onStartCommand(cancelledIntent, 0, 1)
        assertTrue(
            "Cancelled result must log session-start-aborted; logs=$svcLogs",
            svcLogs.any { it.contains("session-start-aborted reason=invalid-result") }
        )

        svcController.destroy()
    }

    /**
     * Fails on base 49ea383 because the live loop's finally block logged nothing and no cancel/exit
     * lines existed.
     */
    @Test
    fun `followUp18Dot6_12 loop-exit and cancel logging record reason and lastPassAtMs`() {
        runBlocking {
        val src = mainSourceFile("java/com/example/ocr/MediaProjectionCaptureService.kt").readText()
        assertTrue("finally block must log live-loop-exited", src.contains("live-loop-exited reason="))
        assertTrue("live projection onStop must log live-projection-stopped-by-system", src.contains("live-projection-stopped-by-system"))
        assertTrue("escaping exception must log live-loop-exception", src.contains("live-loop-exception error="))
        assertTrue("dead storedGrantResultCode must be deleted", !src.contains("storedGrantResultCode"))
        assertTrue("dead storedGrantData must be deleted", !src.contains("storedGrantData"))

        val controller = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
        val service = controller.get()
        val logs = mutableListOf<String>()
        service.liveLoopLogSinkForTest = logs

        val loopJob = CompletableDeferred<Unit>()
        service.attachLiveLoopJobForTest(loopJob, lastPassAtMs = 42_500L, passes = 19L)
        service.cancelLiveLoopForTest("stopLiveBackdropCapture")
        assertTrue(loopJob.isCancelled)
        service.runLiveLoopFinallyForTest(reason = "cancelled", lastPassAtMs = 42_500L, passes = 19L)

        assertTrue(
            "live-loop-cancel source must be logged; logs=$logs",
            logs.any { it == "live-loop-cancel source=stopLiveBackdropCapture" }
        )
        assertTrue(
            "live-loop-exited must record reason, lastPassAtMs, and passes; logs=$logs",
            logs.any { it == "live-loop-exited reason=cancelled lastPassAtMs=42500 passes=19" }
        )

        controller.destroy()
        }
    }
}
