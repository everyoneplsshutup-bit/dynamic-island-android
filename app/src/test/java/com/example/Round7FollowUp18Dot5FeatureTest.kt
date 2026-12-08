package com.example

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
import com.example.island.IslandService
import com.example.keepalive.IslandKeepAliveService
import com.example.ocr.MediaProjectionCaptureService
import com.example.ocr.MediaProjectionPromptActivity
import com.example.system.RuntimeStateStore
import com.example.ui.theme.LiveBackdropManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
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
import java.io.File
import java.time.Duration
import java.util.ArrayDeque
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

/**
 * Round 7 Follow-Up #18.5 verification tests (10 tests: followUp18Dot5_1 .. followUp18Dot5_10).
 * Every test fails on base e3c5d17 (#18.4) and passes on the fixed tree.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Round7FollowUp18Dot5FeatureTest {

    private fun mainSourceFile(relativePath: String): File {
        val direct = File("src/main/$relativePath")
        if (direct.exists()) return direct
        val nested = File("app/src/main/$relativePath")
        if (nested.exists()) return nested
        error("Could not locate main source file: $relativePath")
    }

    private fun brightTestBitmap(w: Int = 32, h: Int = 32): Bitmap =
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(72, 144, 228))
        }

    private fun freshStore(): RuntimeStateStore {
        val ctx: Context = RuntimeEnvironment.getApplication()
        return RuntimeStateStore(ctx, prefsName = "test_rt_18_5_${UUID.randomUUID()}")
    }

    /**
     * Fails on base e3c5d17 because `awaitGenerationAndAcquire` sampled `lastSeenGen` AFTER
     * `awaitOverlayDrawnAfterHide` returned, swallowing any frame notified during the draw wait
     * into the baseline and causing the pass to time out.
     */
    @Test
    fun `followUp18Dot5_1 frame arriving during draw-gate wait is acquired via baseline-before-hide`() {
        val controller = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
        val service = controller.get()
        service.displayRefreshRateHzForTest = 120f

        var nowMs = 40_000L
        val mgr = LiveBackdropManager(clockMs = { nowMs })
        mgr.onProjectionSessionStarted()
        mgr.registerOverlayHideHandler {}

        val drawRelease = CompletableDeferred<Boolean>()
        mgr.registerOverlayDrawSignalProvider { drawRelease.await() }

        val bmp = brightTestBitmap()
        val acquired = runBlocking {
            val emitter = launch(Dispatchers.Default) {
                delay(15L)
                // Frame arrives BETWEEN overlay hide and draw-signal return!
                nowMs = 40_030L
                service.notifyLiveFrameAvailableForTest(atMs = nowMs)
                delay(15L)
                nowMs = 40_045L
                drawRelease.complete(true)
            }
            val result = service.awaitAndCopyPostHideFrameForTest(
                manager = mgr,
                timeoutMs = 150L,
                clockMs = { nowMs },
                onAcquireFrame = { bmp }
            )
            emitter.join()
            result
        }

        assertNotNull("Frame arriving during draw wait must be acquired, never swallowed into baseline", acquired)
        assertSame(bmp, acquired)

        bmp.recycle()
        controller.destroy()
    }

    /**
     * Fails on base e3c5d17 because `awaitGenerationAndAcquire` neither attempted a non-blocking
     * `acquireLatestImage()` first after the draw wait nor drained the queue on timeout.
     */
    @Test
    fun `followUp18Dot5_2 acquire-first consumes queued frame with no bump and timeout pass drains queue`() {
        val controller = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
        val service = controller.get()
        service.displayRefreshRateHzForTest = 120f

        val mgr = LiveBackdropManager(clockMs = { 50_000L })
        mgr.onProjectionSessionStarted()
        mgr.registerOverlayHideHandler {}
        mgr.registerOverlayDrawSignalProvider { true }

        val queuedFrame = brightTestBitmap()
        val fakeQueue = ArrayDeque<Bitmap>()
        // Simulate a frame left queued in the ImageReader from an earlier notification (no new bump on next pass)
        service.notifyLiveFrameAvailableForTest(atMs = 49_950L)
        fakeQueue.addLast(queuedFrame)

        val acquiredOnNextPass = runBlocking {
            service.awaitAndCopyPostHideFrameForTest(
                manager = mgr,
                timeoutMs = 50L,
                clockMs = { 50_000L },
                tryAcquireQueued = { fakeQueue.pollFirst() },
                drainOnTimeout = { fakeQueue.clear() },
                onAcquireFrame = { fakeQueue.pollFirst() }
            )
        }
        assertSame("Acquire-first must consume already-queued frame without waiting for a new bump", queuedFrame, acquiredOnNextPass)
        assertTrue("Queue must be empty after acquire-first", fakeQueue.isEmpty())

        // Now verify a timeout pass drains any late-arriving frame so nothing remains stuck unacquired.
        val lateFrame = brightTestBitmap()
        val timeoutResult = runBlocking {
            service.awaitAndCopyPostHideFrameForTest(
                manager = mgr,
                timeoutMs = 25L,
                clockMs = { 50_100L },
                tryAcquireQueued = {
                    // Simulate queue empty at pass start, then a late frame lands right before timeout drain
                    fakeQueue.addLast(lateFrame)
                    null
                },
                drainOnTimeout = { fakeQueue.pollFirst()?.recycle() },
                onAcquireFrame = { null }
            )
        }
        assertNull("Timeout pass must return null", timeoutResult)
        assertNull("Timeout drain must leave the queue empty", fakeQueue.pollFirst())

        queuedFrame.recycle()
        controller.destroy()
    }

    /**
     * Fails on base e3c5d17 because `recordLiveTimeoutAndMaybeRecreateForTest` invoked `createNew`
     * on the 3rd consecutive timeout and `startLiveBackdropCapture` called `mp.createVirtualDisplay`
     * a second time from the timeout fallback path (throwing SecurityException on Android 14+).
     */
    @Test
    fun `followUp18Dot5_3 three consecutive timeouts never call createVirtualDisplay again and log live-vd-dead`() {
        val controller = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
        val service = controller.get()
        val logs = mutableListOf<String>()
        service.liveLoopLogSinkForTest = logs

        val createCalls = AtomicInteger(0)
        val releaseCalls = AtomicInteger(0)
        repeat(3) {
            service.recordLiveTimeoutAndMaybeRecreateForTest(
                timedOut = true,
                releaseOld = { releaseCalls.incrementAndGet() },
                createNew = {
                    createCalls.incrementAndGet()
                    true
                }
            )
        }

        assertEquals("VD recreate callback must NEVER be invoked on Android 14+", 0, createCalls.get())
        assertEquals("Old VD must be released once on terminal timeout", 1, releaseCalls.get())
        assertTrue(
            "Logs must contain terminal live-vd-dead line, got: $logs",
            logs.any { it.startsWith("live-vd-dead consecutiveTimeouts=3 listenerInvocations=") }
        )

        // Source-scan: exactly ONE createVirtualDisplay per MediaProjection mode (screen record, snap, live = 3 total)
        // and ZERO in the live timeout loop path.
        val src = mainSourceFile("java/com/example/ocr/MediaProjectionCaptureService.kt").readText()
        val callCount = Regex("""\.createVirtualDisplay\(""").findAll(src).count()
        assertEquals(
            "Service must have exactly 3 createVirtualDisplay() sites (1 recording + 1 snap + 1 live)",
            3,
            callCount
        )
        assertFalse("Deleted vd-recreated fallback must not exist", src.contains("vd-recreated"))
        assertTrue(
            "Truthful stalled status must be defined",
            src.contains("Live capture stalled — tap Grant to restart")
        )

        controller.destroy()
    }

    /**
     * Fails on base e3c5d17 because `captureSingleFrame` / `releaseSingleFrameResources` used the
     * SAME `virtualDisplay` / `imageReader` fields as the live session and destroyed them on snap.
     */
    @Test
    fun `followUp18Dot5_4 snap uses separate VD and reader fields leaving live VD and reader intact`() {
        val controller = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
        val service = controller.get()
        service.singleFrameTimeoutMsForTest = 50L
        service.singleFrameStartDelayMsForTest = 0L
        service.allowNullVirtualDisplayForTimeoutTest = true

        val liveMp = Shadow.newInstanceOf(MediaProjection::class.java)
        val liveVd = Shadow.newInstanceOf(VirtualDisplay::class.java)
        val liveReader = ImageReader.newInstance(32, 32, PixelFormat.RGBA_8888, 2)
        service.attachLiveSessionForTest(liveMp, liveVd, liveReader)

        val snapMp = Shadow.newInstanceOf(MediaProjection::class.java)
        service.beginSingleFrameCaptureForTest(
            mp = snapMp,
            mode = MediaProjectionPromptActivity.MODE_VAULT_SCREENSHOT,
            wasLiveBackdropActive = true
        )

        // While snap is active, snap has its own ImageReader distinct from liveImageReader.
        assertNotNull("Snap must allocate its own ImageReader", service.snapImageReaderForTest())
        assertNotSame("Snap ImageReader must NOT overwrite liveImageReader", liveReader, service.snapImageReaderForTest())
        assertSame("liveVirtualDisplay must remain unchanged during snap", liveVd, service.liveVirtualDisplayForTest())
        assertSame("liveImageReader must remain unchanged during snap", liveReader, service.liveImageReaderForTest())

        // Let snap time out & finish cleanup -> live fields must STILL be intact!
        val mainLooper = Shadows.shadowOf(Looper.getMainLooper())
        repeat(12) {
            if (!service.hasActiveSingleFrameResourcesForTest()) return@repeat
            mainLooper.idleFor(Duration.ofMillis(20L))
        }
        mainLooper.idle()

        assertNull("Snap ImageReader must be cleaned up after snap finishes", service.snapImageReaderForTest())
        assertSame("liveVirtualDisplay must remain same non-null instance after snap", liveVd, service.liveVirtualDisplayForTest())
        assertSame("liveImageReader must remain same non-null instance after snap", liveReader, service.liveImageReaderForTest())

        liveReader.close()
        controller.destroy()
    }

    /**
     * Fails on base e3c5d17 because `beginSingleFrameCaptureForTest` and `startProjectionForMode`
     * overwrote `projection` with the snap's MediaProjection, breaking `while (isActive && projection === mp)`.
     */
    @Test
    fun `followUp18Dot5_5 snap keeps service live projection intact so live loop condition stays true`() {
        val controller = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
        val service = controller.get()
        service.singleFrameTimeoutMsForTest = 50L
        service.singleFrameStartDelayMsForTest = 0L
        service.allowNullVirtualDisplayForTimeoutTest = true

        val liveMp = Shadow.newInstanceOf(MediaProjection::class.java)
        val snapMp = Shadow.newInstanceOf(MediaProjection::class.java)
        val liveReader = ImageReader.newInstance(32, 32, PixelFormat.RGBA_8888, 2)
        service.attachLiveSessionForTest(liveMp, null, liveReader)

        service.beginSingleFrameCaptureForTest(
            mp = snapMp,
            mode = MediaProjectionPromptActivity.MODE_VAULT_SCREENSHOT,
            wasLiveBackdropActive = true
        )
        assertSame("projection must remain liveMp during snap", liveMp, service.liveProjectionForTest())
        assertSame("snapProjection must hold snapMp", snapMp, service.snapProjectionForTest())

        val mainLooper = Shadows.shadowOf(Looper.getMainLooper())
        repeat(12) {
            if (!service.hasActiveSingleFrameResourcesForTest()) return@repeat
            mainLooper.idleFor(Duration.ofMillis(20L))
        }
        mainLooper.idle()

        assertSame("projection must STILL be liveMp after snap cleanup", liveMp, service.liveProjectionForTest())
        assertNull("snapProjection must be cleared after snap cleanup", service.snapProjectionForTest())
        assertFalse("Service must NOT stop itself while live session is active", Shadows.shadowOf(service).isStoppedBySelf)

        liveReader.close()
        controller.destroy()
    }

    /**
     * Fails on base e3c5d17 because `notifyBackdropResumableIfInterrupted` called
     * `startProjectionForMode(storedGrantResultCode, storedGrantData, ...)` -> `getMediaProjection()`.
     */
    @Test
    fun `followUp18Dot5_6 no production stored-grant reuse and zero getMediaProjection calls after snap`() {
        val src = mainSourceFile("java/com/example/ocr/MediaProjectionCaptureService.kt").readText()
        assertFalse(
            "notifyBackdropResumableIfInterrupted must be deleted",
            src.contains("notifyBackdropResumableIfInterrupted")
        )
        assertFalse(
            "No production read of storedGrantResultCode/storedGrantData for getMediaProjection",
            src.contains("val grantCode = storedGrantResultCode") ||
                src.contains("val grantData = storedGrantData")
        )
        assertTrue(
            "Remaining getMediaProjection call must be guarded by runCatching",
            src.contains("runCatching { mgr?.getMediaProjection(resultCode, data) }")
        )

        val controller = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
        val service = controller.get()
        service.singleFrameTimeoutMsForTest = 40L
        service.singleFrameStartDelayMsForTest = 0L
        service.allowNullVirtualDisplayForTimeoutTest = true

        val liveMp = Shadow.newInstanceOf(MediaProjection::class.java)
        val liveReader = ImageReader.newInstance(16, 16, PixelFormat.RGBA_8888, 2)
        service.attachLiveSessionForTest(liveMp, null, liveReader)
        service.setStoredProjectionGrantForTest(android.app.Activity.RESULT_OK, Intent("test.GRANT"))
        service.getMediaProjectionCallCountForTest = 0

        service.beginSingleFrameCaptureForTest(
            mp = Shadow.newInstanceOf(MediaProjection::class.java),
            wasLiveBackdropActive = true
        )
        val mainLooper = Shadows.shadowOf(Looper.getMainLooper())
        repeat(12) {
            if (!service.hasActiveSingleFrameResourcesForTest()) return@repeat
            mainLooper.idleFor(Duration.ofMillis(20L))
        }
        mainLooper.idle()

        assertEquals(
            "Completing a snap during a live session must trigger ZERO getMediaProjection calls",
            0,
            service.getMediaProjectionCallCountForTest
        )

        liveReader.close()
        controller.destroy()
    }

    /**
     * Fails on base e3c5d17 because `dismissNotificationById`, `dismissAppGroup`,
     * `dismissActiveNotification`, and `clearInboxWithUndo` mutated history without calling
     * `persistInboxHistory()`, so dismissed/cleared cards resurrected after restart.
     */
    @Test
    fun `followUp18Dot5_7 inbox removal paths persist across IslandController reconstruction`() {
        val store = freshStore()
        val c1 = IslandController(stateStore = store)
        val alert = IslandActivity.Alert(
            id = "alert_remove_1",
            priority = 110,
            timestamp = 1_700_000_001_000L,
            kind = AlertKind.GENERAL,
            title = "Timer Done",
            subtitle = "00:00"
        )
        val notif = IslandActivity.NotificationPreview(
            id = "notif_remove_1",
            priority = 90,
            timestamp = 1_700_000_002_000L,
            packageName = "com.example.chat",
            appName = "Chat",
            title = "Alex",
            text = "Hello"
        )
        c1.upsertActivity(alert)
        c1.upsertActivity(notif)

        // Dismiss the notification by id -> reload must show only the alert
        c1.dismissNotificationById("notif_remove_1")
        val reloadedAfterDismiss = IslandController(stateStore = store)
        assertTrue(
            "Dismissed notification must stay gone after reload",
            reloadedAfterDismiss.state.value.notificationsHistory.none { it.id == "notif_remove_1" }
        )
        assertTrue(
            "Undismissed alert must still be present",
            reloadedAfterDismiss.state.value.alertsHistory.any { it.id == "alert_remove_1" }
        )

        // Clear all -> reload must be completely empty
        reloadedAfterDismiss.clearInboxWithUndo()
        val reloadedAfterClear = IslandController(stateStore = store)
        assertTrue("Cleared alerts must stay empty after reload", reloadedAfterClear.state.value.alertsHistory.isEmpty())
        assertTrue("Cleared notifications must stay empty after reload", reloadedAfterClear.state.value.notificationsHistory.isEmpty())
    }

    /**
     * Fails on base e3c5d17 because `undoInboxClear()` restored histories in memory without
     * calling `persistInboxHistory()`, so a reload after Undo lost the restored cards.
     */
    @Test
    fun `followUp18Dot5_8 undoInboxClear persists restored cards across restart`() {
        val store = freshStore()
        val c1 = IslandController(stateStore = store)
        c1.upsertActivity(
            IslandActivity.Alert(
                id = "alert_undo_1",
                priority = 110,
                timestamp = 1_700_000_010_000L,
                kind = AlertKind.GENERAL,
                title = "Saved to Shelf",
                subtitle = "Shot"
            )
        )
        c1.upsertActivity(
            IslandActivity.NotificationPreview(
                id = "notif_undo_1",
                priority = 90,
                timestamp = 1_700_000_011_000L,
                packageName = "com.example.mail",
                appName = "Mail",
                title = "Receipt",
                text = "Order confirmed"
            )
        )

        c1.clearInboxWithUndo()
        assertTrue(IslandController(stateStore = store).state.value.alertsHistory.isEmpty())

        c1.undoInboxClear()
        val reloadedAfterUndo = IslandController(stateStore = store)
        assertTrue(
            "Undo-restored alert must survive restart",
            reloadedAfterUndo.state.value.alertsHistory.any { it.id == "alert_undo_1" }
        )
        assertTrue(
            "Undo-restored notification must survive restart",
            reloadedAfterUndo.state.value.notificationsHistory.any { it.id == "notif_undo_1" }
        )
    }

    /**
     * Fails on base e3c5d17 because `IslandService` had no `onUnbind` override, logged nothing in
     * `onDestroy`, and did not persist a `serviceDeathCount` breadcrumb.
     */
    @Test
    fun `followUp18Dot5_9 IslandService logs onServiceConnected onUnbind onDestroy and increments death count`() {
        val app = RuntimeEnvironment.getApplication() as DynamicIslandApp
        val beforeDeaths = app.runtimeStateStore.getServiceDeathCount()

        val controller = Robolectric.buildService(IslandService::class.java).create()
        val service = controller.get()
        val logs = mutableListOf<String>()
        service.lifecycleLogSinkForTest = logs

        // Invoke protected onServiceConnected directly via reflection (standard AccessibilityService callback)
        val onConnected = IslandService::class.java.getDeclaredMethod("onServiceConnected")
        onConnected.isAccessible = true
        onConnected.invoke(service)

        service.onUnbind(Intent("android.accessibilityservice.AccessibilityService"))
        controller.destroy()

        assertTrue(
            "Expected onServiceConnected lifecycle log, got: $logs",
            logs.any { it.startsWith("onServiceConnected startCount=") }
        )
        assertTrue(
            "Expected onUnbind lifecycle log, got: $logs",
            logs.any { it.startsWith("onUnbind action=") }
        )
        assertTrue(
            "Expected onDestroy lifecycle log, got: $logs",
            logs.any { it.startsWith("onDestroy deathCount=") }
        )
        assertEquals(
            "serviceDeathCount must increment by 1 on destroy",
            beforeDeaths + 1,
            app.runtimeStateStore.getServiceDeathCount()
        )

        val svcSrc = mainSourceFile("java/com/example/island/IslandService.kt").readText()
        assertTrue(svcSrc.contains("LIFECYCLE_LOG_TAG = \"IslandServiceLifecycle\""))
        assertFalse("disableSelf() must NOT be called anywhere", svcSrc.contains("disableSelf("))
    }

    /**
     * Fails on base e3c5d17 because `DynamicIslandApp.onCreate` did not start
     * `IslandKeepAliveService` and the keep-alive monitor wrote no `lastHeartbeatMs` breadcrumb.
     * Also records the §1g fallback touchability finding (comment at FLAG_NOT_TOUCHABLE site).
     */
    @Test
    fun `followUp18Dot5_10 app onCreate starts keep-alive service and monitor poll writes lastHeartbeatMs`() {
        val appSrc = mainSourceFile("java/com/example/DynamicIslandApp.kt").readText()
        assertTrue(
            "DynamicIslandApp.onCreate must call IslandKeepAliveService.start(this)",
            appSrc.contains("IslandKeepAliveService.start(this)")
        )
        assertTrue(
            "app-start-unclean log must include lastHeartbeatMs=",
            appSrc.contains("lastHeartbeatMs=")
        )

        // Robolectric verifies Application.onCreate already queued a startService intent for IslandKeepAliveService
        val app = RuntimeEnvironment.getApplication() as DynamicIslandApp
        val shadowApp = Shadows.shadowOf(app)
        var sawKeepAliveStart = false
        while (true) {
            val next = shadowApp.nextStartedService ?: break
            if (next.component?.className == IslandKeepAliveService::class.java.name) {
                sawKeepAliveStart = true
            }
        }
        assertTrue("Application.onCreate must request start of IslandKeepAliveService", sawKeepAliveStart)

        // Drive monitor heartbeat poll once via test seam and verify store persistence
        val keepAliveController = Robolectric.buildService(IslandKeepAliveService::class.java).create()
        val keepAlive = keepAliveController.get()
        keepAlive.pollMonitorHeartbeatOnceForTest(app, elapsedMs = 987_654L)
        assertEquals(987_654L, app.runtimeStateStore.getLastHeartbeatMs())

        // Verify §1g fallback touchability documentation exists at FLAG_NOT_TOUCHABLE site
        val hostSrc = mainSourceFile("java/com/example/island/OverlayWindowHost.kt").readText()
        assertTrue(
            "OverlayWindowHost must document TYPE_APPLICATION_OVERLAY status-bar z-order constraint (§1g)",
            hostSrc.contains("TYPE_STATUS_BAR") && hostSrc.contains("Follow-up #18.5 §1g")
        )

        keepAliveController.destroy()
    }
}
