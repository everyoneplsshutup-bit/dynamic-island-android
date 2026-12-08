package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.media.projection.MediaProjection
import com.example.island.AlertKind
import com.example.island.IslandActivity
import com.example.island.IslandController
import com.example.island.SPLIT_PIXEL_ROUNDING_GUARD_DP
import com.example.island.computeConstrainedSplitLayout
import com.example.notifications.IslandNotificationListener
import com.example.ocr.MediaProjectionCaptureService
import com.example.setup.resolveLiveBendStatusText
import com.example.system.PillStyle
import com.example.system.RuntimeStateStore
import com.example.system.TimerEngine
import com.example.ui.theme.LiveBackdropManager
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Round 7 Follow-Up #18.4 verification tests (11 tests):
 * - §1a-1 Draw-signal gate after overlay hide (OnDrawListener + hide-drawn / hide-draw-timeout)
 * - §1a-2 VD-recreation fallback after 3 consecutive no-frame-timeout passes
 * - §1a-3 OnImageAvailableListener invocation counter in no-frame-timeout logs
 * - §1b Snap teardown parks live MediaProjection instead of stopping it; resume reuses it
 * - §1b Resume failure logs live-resume-failed (never fake live-resume status=started / completed)
 * - §1c-1 Inbox history persistence across IslandController reconstruction
 * - §1c-2 Running countdown timer persistence across TimerEngine reconstruction
 * - §1d System "displaying over other apps" notification filter
 * - §1e SPLIT 0.5 dp pixel-rounding guard + floatRight SplitBounds log
 * - §1f Pre-morph capture one-in-flight dedupe
 * - §1g Unclean process-death flag & uncaught-exception diagnostics
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Round7FollowUp18Dot4FeatureTest {

    private fun mainSourceFile(relativePath: String): File {
        val direct = File("src/main/$relativePath")
        if (direct.exists()) return direct
        val nested = File("app/src/main/$relativePath")
        if (nested.exists()) return nested
        error("Could not locate main source file: $relativePath")
    }

    private fun brightTestBitmap(w: Int = 64, h: Int = 64): Bitmap =
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(84, 152, 232))
        }

    private fun freshStore(): RuntimeStateStore {
        val ctx: Context = RuntimeEnvironment.getApplication()
        return RuntimeStateStore(ctx, prefsName = "test_runtime_state_${UUID.randomUUID()}")
    }

    /**
     * Fails on base 2f64ac4 because LiveBackdropManager had no `registerOverlayDrawSignalProvider`
     * / `awaitOverlayDrawnAfterHide` gate and MediaProjectionCaptureService did not wait for a
     * post-hide ViewTreeObserver.OnDrawListener draw signal before awaiting frames.
     */
    @Test
    fun `followUp18Dot4_1 draw-signal gate blocks acquire until post-hide draw completes and handles timeout`() {
        val overlaySrc = mainSourceFile("java/com/example/island/OverlayWindowHost.kt").readText()
        assertTrue(
            "OverlayWindowHost must register a ViewTreeObserver.OnDrawListener-backed draw signal",
            overlaySrc.contains("registerOverlayDrawSignalProvider") &&
                overlaySrc.contains("OnDrawListener")
        )

        val controller = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
        val service = controller.get()
        service.displayRefreshRateHzForTest = 120f
        val logs = mutableListOf<String>()
        service.liveLoopLogSinkForTest = logs

        var nowMs = 10_000L
        val mgr = LiveBackdropManager(clockMs = { nowMs })
        mgr.onProjectionSessionStarted()
        val hideEvents = mutableListOf<Boolean>()
        mgr.registerOverlayHideHandler { hideEvents.add(it) }

        val drawRelease = CompletableDeferred<Boolean>()
        val drawCompleted = AtomicBoolean(false)
        val acquireStartedBeforeDraw = AtomicBoolean(false)
        mgr.registerOverlayDrawSignalProvider {
            val ok = drawRelease.await()
            drawCompleted.set(ok)
            ok
        }

        val testBitmap = brightTestBitmap()
        val acquired: Bitmap? = runBlocking {
            val driver = launch(Dispatchers.Default) {
                delay(40L)
                nowMs = 10_040L
                drawRelease.complete(true)
                delay(30L)
                nowMs = 10_070L
                service.notifyLiveFrameAvailableForTest(atMs = nowMs)
            }
            val result = service.awaitAndCopyPostHideFrameForTest(
                manager = mgr,
                clockMs = { nowMs },
                isStillSafeIdle = { true },
                onBeforeAcquireAfterDraw = {
                    if (!drawCompleted.get()) {
                        acquireStartedBeforeDraw.set(true)
                    }
                },
                onAcquireFrame = { testBitmap }
            )
            driver.join()
            result
        }

        assertFalse("Acquire must NOT start before overlay draw signal completes", acquireStartedBeforeDraw.get())
        assertNotNull("Frame must be acquired after draw completes", acquired)
        assertTrue("Logs must contain hide-drawn", logs.any { it.startsWith("hide-drawn ") })
        assertEquals(listOf(true, false), hideEvents)

        assertTrue(
            mgr.publishCapturedFrame(
                bitmap = acquired!!,
                screenWidthPx = 1080,
                screenHeightPx = 2400,
                capturedAtMs = nowMs,
                capturedWhileIdle = true
            )
        )
        val snap = mgr.snapshot.value
        assertEquals(
            "Live AGSL rim bend active (Dark tint).",
            resolveLiveBendStatusText(
                pillStyle = PillStyle.BLACK,
                solidFallback = false,
                isSessionActive = snap.isProjectionSessionActive,
                hasBitmap = snap.bitmap != null,
                fallbackReason = snap.fallbackReason
            )
        )
        assertEquals(
            "Live AGSL rim bend active.",
            resolveLiveBendStatusText(
                pillStyle = PillStyle.LIQUID_GLASS,
                solidFallback = false,
                isSessionActive = snap.isProjectionSessionActive,
                hasBitmap = snap.bitmap != null,
                fallbackReason = snap.fallbackReason
            )
        )

        // Timeout path: draw signal returns false -> pass aborts with hide-draw-timeout
        logs.clear()
        mgr.registerOverlayDrawSignalProvider { false }
        val timedOutResult = runBlocking {
            service.awaitAndCopyPostHideFrameForTest(
                manager = mgr,
                drawTimeoutMs = 25L,
                clockMs = { nowMs },
                onAcquireFrame = { testBitmap }
            )
        }
        assertNull("Timed-out draw gate must return null without acquiring", timedOutResult)
        assertTrue("Logs must contain hide-draw-timeout", logs.any { it.startsWith("hide-draw-timeout ") })

        testBitmap.recycle()
        controller.destroy()
    }

    /**
     * Fails on base 2f64ac4 because consecutive `no-frame-timeout` passes never recreated the
     * VirtualDisplay / ImageReader fallback (`VD_STARVATION_FALLBACK_THRESHOLD` did not exist).
     */
    @Test
    fun `followUp18Dot4_2 three consecutive no-frame-timeout passes release old VD then recreate fresh VD`() {
        val src = mainSourceFile("java/com/example/ocr/MediaProjectionCaptureService.kt").readText()
        assertTrue(src.contains("VD_STARVATION_FALLBACK_THRESHOLD = 3"))
        assertTrue(src.contains("vd-recreated reason=starvation-fallback consecutiveTimeouts="))

        val controller = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
        val service = controller.get()
        val logs = mutableListOf<String>()
        service.liveLoopLogSinkForTest = logs

        val order = mutableListOf<String>()
        assertFalse(
            "1st timeout must not trigger VD recreation",
            service.recordLiveTimeoutAndMaybeRecreateForTest(
                timedOut = true,
                releaseOld = { order.add("release") },
                createNew = { order.add("create"); true }
            )
        )
        assertFalse(
            "2nd timeout must not trigger VD recreation",
            service.recordLiveTimeoutAndMaybeRecreateForTest(
                timedOut = true,
                releaseOld = { order.add("release") },
                createNew = { order.add("create"); true }
            )
        )
        assertEquals(0, service.vdRecreationCountForTest)
        assertTrue(order.isEmpty())

        assertTrue(
            "3rd consecutive timeout must recreate VD",
            service.recordLiveTimeoutAndMaybeRecreateForTest(
                timedOut = true,
                releaseOld = { order.add("release") },
                createNew = { order.add("create"); true }
            )
        )
        assertEquals(listOf("release", "create"), order)
        assertEquals(1, service.vdRecreationCountForTest)
        assertTrue(
            "Logs must include vd-recreated reason=starvation-fallback consecutiveTimeouts=3",
            logs.any { it == "vd-recreated reason=starvation-fallback consecutiveTimeouts=3" }
        )

        controller.destroy()
    }

    /**
     * Fails on base 2f64ac4 because `liveFrameListenerInvocations` did not exist and
     * `no-frame-timeout` logs did not include `listenerInvocations=<n>`.
     */
    @Test
    fun `followUp18Dot4_3 listener invocation counter increments and appears on no-frame-timeout log`() {
        val controller = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
        val service = controller.get()
        val logs = mutableListOf<String>()
        service.liveLoopLogSinkForTest = logs

        assertEquals(0L, service.liveFrameListenerInvocationsForTest())
        service.notifyLiveFrameAvailableForTest(atMs = 1_000L)
        assertEquals(1L, service.liveFrameListenerInvocationsForTest())

        val mgr = LiveBackdropManager(clockMs = { 2_000L })
        mgr.onProjectionSessionStarted()
        mgr.registerOverlayHideHandler {}
        mgr.registerOverlayDrawSignalProvider { true }

        val result = runBlocking {
            service.awaitAndCopyPostHideFrameForTest(
                manager = mgr,
                timeoutMs = 20L,
                settleFloorMs = 25L,
                settleGraceMs = 17L,
                clockMs = { 2_000L },
                onAcquireFrame = { null }
            )
        }
        assertNull(result)
        assertTrue(
            "no-frame-timeout log must report listenerInvocations=1, got: $logs",
            logs.any { it.contains("no-frame-timeout") && it.contains("listenerInvocations=1") }
        )

        controller.destroy()
    }

    /**
     * Fails on base 2f64ac4 because single-frame snap teardown called `mp.stop()` on the live
     * MediaProjection instead of parking it, so Android 14+ revoked the single-use grant on resume.
     */
    @Test
    fun `followUp18Dot4_4 snap teardown parks live MediaProjection and resume reuses exact same instance`() {
        val src = mainSourceFile("java/com/example/ocr/MediaProjectionCaptureService.kt").readText()
        assertTrue(
            "tearDownProjectionAndAwaitBackdrop must accept parkLiveProjection and call parkCurrentLiveProjection()",
            src.contains("parkLiveProjection: Boolean") && src.contains("parkCurrentLiveProjection()")
        )
        assertTrue(
            "startProjectionForMode must store grant only when mode == MODE_LIVE_BACKDROP",
            src.contains("if (mode == MediaProjectionPromptActivity.MODE_LIVE_BACKDROP)")
        )

        val controller = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
        val service = controller.get()
        val logs = mutableListOf<String>()
        service.liveLoopLogSinkForTest = logs

        val mp = Shadow.newInstanceOf(MediaProjection::class.java)
        service.parkLiveProjectionForTest(mp)
        assertSame("Parked live projection must hold exact instance", mp, service.parkedLiveProjectionForTest())

        var resumedMp: MediaProjection? = null
        var grantFallbackCalled = false
        service.liveBackdropParkedResumeStarterForTest = { candidate ->
            resumedMp = candidate
            true
        }
        service.liveBackdropResumeStarterForTest = { _, _ ->
            grantFallbackCalled = true
            true
        }

        val resumed = service.triggerResumeAfterSnapForTest()
        assertTrue("Resume from parked projection must succeed", resumed)
        assertSame("Resume must reuse the exact parked MediaProjection", mp, resumedMp)
        assertFalse("Grant fallback must NOT be called when parked projection succeeds", grantFallbackCalled)
        assertTrue(
            "Logs must report live-resume-completed on success, got: $logs",
            logs.any { it.contains("live-resume-completed") }
        )

        controller.destroy()
    }

    /**
     * Fails on base 2f64ac4 because `notifyBackdropResumableIfInterrupted()` logged
     * `live-resume status=started` before verifying that VirtualDisplay creation actually succeeded.
     */
    @Test
    fun `followUp18Dot4_5 failed resume after snap logs live-resume-failed and never fake started`() {
        val controller = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
        val service = controller.get()
        val logs = mutableListOf<String>()
        service.liveLoopLogSinkForTest = logs

        val mp = Shadow.newInstanceOf(MediaProjection::class.java)
        service.parkLiveProjectionForTest(mp)
        service.liveBackdropParkedResumeStarterForTest = { false }

        val resumed = service.triggerResumeAfterSnapForTest()
        assertFalse("Resume must return false when VD creation fails and no stored grant exists", resumed)
        assertTrue(
            "Logs must report live-resume-failed with reason, got: $logs",
            logs.any { it.startsWith("live-resume-failed reason=") }
        )
        assertFalse(
            "Logs must NOT contain fake live-resume status=started",
            logs.any { it.contains("live-resume status=started") }
        )
        assertFalse(
            "Logs must NOT contain live-resume-completed on failure",
            logs.any { it.contains("live-resume-completed") }
        )

        controller.destroy()
    }

    /**
     * Fails on base 2f64ac4 because `IslandController` kept `alertsHistory` / `notificationsHistory`
     * strictly in memory with no `RuntimeStateStore` persistence across restarts.
     */
    @Test
    fun `followUp18Dot4_6 inbox alert persists across IslandController restart`() {
        val store = freshStore()
        val controller1 = IslandController(stateStore = store)
        val alert = IslandActivity.Alert(
            id = "alert_persist_18_4",
            priority = 110,
            timestamp = 1_700_000_000_000L,
            kind = AlertKind.GENERAL,
            title = "Saved to Shelf",
            subtitle = "Screenshot captured"
        )
        controller1.upsertActivity(alert)
        assertTrue(controller1.state.value.alertsHistory.any { it.id == "alert_persist_18_4" })

        val controller2 = IslandController(stateStore = store)
        val restored = controller2.state.value.alertsHistory.firstOrNull { it.id == "alert_persist_18_4" }
        assertNotNull("Alert must survive fresh IslandController reconstruction", restored)
        assertEquals("Saved to Shelf", restored?.title)
        assertEquals("Screenshot captured", restored?.subtitle)
    }

    /**
     * Fails on base 2f64ac4 because `TimerEngine` held countdown state strictly in memory with no
     * `RuntimeStateStore` persistence across process restarts.
     */
    @Test
    fun `followUp18Dot4_7 running countdown timer persists across TimerEngine restart`() {
        val ctx: Context = RuntimeEnvironment.getApplication()
        val store = freshStore()
        val ic1 = IslandController(stateStore = store)
        val engine1 = TimerEngine(context = ctx, islandController = ic1, stateStore = store)
        engine1.setPickerDuration(hours = 0, minutes = 2, seconds = 0)
        engine1.startTimer()
        assertTrue(engine1.state.value.isRunning)

        // Simulate spontaneous process restart by creating fresh IslandController + TimerEngine
        val ic2 = IslandController(stateStore = store)
        val engine2 = TimerEngine(context = ctx, islandController = ic2, stateStore = store)
        val restored = engine2.state.value
        assertTrue("Restored timer must be active", restored.isActive)
        assertTrue("Restored timer must still be running", restored.isRunning)
        assertTrue(
            "Restored remainingMs should be near 120_000 ms, got ${restored.remainingMs}",
            restored.remainingMs in 115_000L..120_000L
        )

        engine1.cancelTimer()
        engine2.cancelTimer()
    }

    /**
     * Fails on base 2f64ac4 because `IslandNotificationListener` did not filter Android's
     * "displaying over other apps" system notice from the inbox.
     */
    @Test
    fun `followUp18Dot4_8 system displaying-over-other-apps notification is filtered`() {
        assertTrue(
            IslandNotificationListener.isSystemOverlayNotice(
                pkg = "android",
                title = "Android System",
                text = "Dynamic Island is displaying over other apps"
            )
        )
        assertTrue(
            IslandNotificationListener.isSystemOverlayNotice(
                pkg = "com.android.systemui",
                title = "Displaying over other apps",
                text = "Tap for details"
            )
        )
        assertFalse(
            "Third-party app mentioning the phrase must NOT be filtered",
            IslandNotificationListener.isSystemOverlayNotice(
                pkg = "com.whatsapp",
                title = "Alex",
                text = "It says displaying over other apps"
            )
        )
        assertFalse(
            "Unrelated android system notification must NOT be filtered",
            IslandNotificationListener.isSystemOverlayNotice(
                pkg = "android",
                title = "USB debugging connected",
                text = "Tap to turn off USB debugging"
            )
        )

        val src = mainSourceFile("java/com/example/notifications/IslandNotificationListener.kt").readText()
        assertTrue(
            "onNotificationPosted must call isSystemOverlayNotice",
            src.contains("if (isSystemOverlayNotice(pkg, title, text)) return")
        )
    }

    /**
     * Fails on base 2f64ac4 because `computeConstrainedSplitLayout` did not shave the 0.5 dp
     * pixel-rounding guard (`SPLIT_PIXEL_ROUNDING_GUARD_DP`) off `maxRow`, letting roundToInt()
     * overshoot the right clearance boundary by 0.5–1 px on 411.43 dp @ 2.625 density, and
     * `SplitBounds` did not log `floatRight=`.
     */
    @Test
    fun `followUp18Dot4_9 split layout rounding guard keeps floatRight inside clearance and logs floatRight`() {
        assertEquals(0.5f, SPLIT_PIXEL_ROUNDING_GUARD_DP, 0.0001f)
        val screenWidthDp = 411.42856f // 1080 px @ 2.625 density
        val density = 2.625f
        val layout = computeConstrainedSplitLayout(
            screenWidthDp = screenWidthDp,
            primaryWidthDp = 235f,
            showCompanion = true
        )
        val centerXDp = screenWidthDp / 2f
        val floatRightPx = (centerXDp + layout.totalRowWidthDp / 2f) * density
        // Budget at 411.42856 dp with 74 dp clearance + 2 dp safety inset = 335.42856 dp = 880.5 px
        assertTrue(
            "floatRightPx ($floatRightPx) must stay strictly below 880.5 px after 0.5 dp guard",
            floatRightPx < 880.5f
        )

        val overlayRootSrc = mainSourceFile("java/com/example/island/IslandOverlayRoot.kt").readText()
        assertTrue(
            "SplitBounds log must include floatRight=",
            overlayRootSrc.contains("floatRight=")
        )
    }

    /**
     * Fails on base 2f64ac4 because `LiveBackdropManager.requestPreMorphCaptureIfNeeded()` had no
     * `preMorphInFlight` atomic gate and dispatched redundant captures while one was already running.
     */
    @Test
    fun `followUp18Dot4_10 rapid pre-morph requests dedupe to one in-flight handler call`() {
        var nowMs = 50_000L
        val mgr = LiveBackdropManager(clockMs = { nowMs })
        mgr.onProjectionSessionStarted()

        val invocations = AtomicInteger(0)
        mgr.registerPreMorphCaptureHandler {
            invocations.incrementAndGet()
        }

        assertTrue("1st request must dispatch", mgr.requestPreMorphCaptureIfNeeded())
        assertFalse("2nd request while in flight must be deduped", mgr.requestPreMorphCaptureIfNeeded())
        assertFalse("3rd request while in flight must be deduped", mgr.requestPreMorphCaptureIfNeeded())
        assertEquals(1, invocations.get())

        mgr.notifyPreMorphCaptureFinished()
        assertTrue("4th request after finish must dispatch", mgr.requestPreMorphCaptureIfNeeded())
        assertEquals(2, invocations.get())
    }

    /**
     * Fails on base 2f64ac4 because `RuntimeStateStore` and `DynamicIslandApp`'s `clean_shutdown`
     * flag, `app-start-unclean` log, and uncaught exception persistence did not exist.
     */
    @Test
    fun `followUp18Dot4_11 unclean-death flag and uncaught exception diagnostics round-trip`() {
        val store = freshStore()

        val firstStart = store.recordAppStartAndCheckUnclean()
        assertTrue("Missing clean_shutdown flag must report wasUnclean = true", firstStart.wasUnclean)

        store.markCleanShutdown()
        val afterClean = store.recordAppStartAndCheckUnclean()
        assertFalse("After markCleanShutdown(), next start must report wasUnclean = false", afterClean.wasUnclean)

        val boom = IllegalStateException("boom")
        store.recordUncaughtException(boom, atMs = 1_700_000_123_000L)
        val afterCrash = store.recordAppStartAndCheckUnclean()
        assertTrue("After uncaught exception, next start must report wasUnclean = true", afterCrash.wasUnclean)
        assertEquals("java.lang.IllegalStateException", afterCrash.lastCrashType)
        assertFalse(
            "lastCrashStackHash must be non-blank",
            afterCrash.lastCrashStackHash.isNullOrBlank()
        )
        assertEquals(1_700_000_123_000L, afterCrash.lastCrashAtMs)

        val appSrc = mainSourceFile("java/com/example/DynamicIslandApp.kt").readText()
        assertTrue(
            "DynamicIslandApp must log app-start-unclean on unclean boot",
            appSrc.contains("app-start-unclean")
        )
    }
}
