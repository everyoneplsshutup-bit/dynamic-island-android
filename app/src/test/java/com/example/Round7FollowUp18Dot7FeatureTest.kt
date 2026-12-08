package com.example

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import com.example.island.AlertKind
import com.example.island.IslandActivity
import com.example.island.IslandController
import com.example.island.IslandMode
import com.example.island.IslandState
import com.example.ocr.MediaProjectionCaptureService
import com.example.setup.formatWatchdogDiagnosticsText
import com.example.setup.handleLiveBendGrantTap
import com.example.setup.resolveLiveBendStatusText
import com.example.system.IslandSettings
import com.example.system.PillStyle
import com.example.system.RuntimeStateStore
import com.example.system.TimerEngine
import com.example.ui.theme.LiveBackdropManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import kotlin.math.abs

/**
 * Round 7 follow-up #18.7 tests (base e597de9):
 * - Tests 1–7 FAIL on base e597de9 (fix verification for §1a, §1b, §1c).
 * - Tests 8–9 PASS on base e597de9 (explicit pinning / regression guards for §1d SPLIT dwell
 *   and deadline-based timer restore).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Round7FollowUp18Dot7FeatureTest {

    private fun nonUniformBitmap(w: Int = 64, h: Int = 64, tint: Int = Color.rgb(30, 90, 160)): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(tint)
        bmp.setPixel(0, 0, Color.rgb(250, 210, 40))
        bmp.setPixel(w - 1, h - 1, Color.rgb(200, 40, 120))
        return bmp
    }

    private fun freshStore(): RuntimeStateStore {
        val ctx = RuntimeEnvironment.getApplication()
        val store = RuntimeStateStore(ctx)
        store.clearAll()
        return store
    }

    /**
     * FAILS on base e597de9: `evaluateWatchdogTick` returned false immediately while `!isSafeIdle`
     * (COMPACT timer running), so no recovery ever occurred.
     * Also verifies §1a.3: heartbeat is NOT optimistically bumped before a real pass executes.
     */
    @Test
    fun `followUp18Dot7_1 watchdog fires and restarts loop while COMPACT without safe-idle gate`() {
        val controller = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
        val service = controller.get()
        val logs = mutableListOf<String>()
        service.liveLoopLogSinkForTest = logs

        val liveMp = Shadow.newInstanceOf(MediaProjection::class.java)
        val liveVd = Shadow.newInstanceOf(VirtualDisplay::class.java)
        val liveReader = ImageReader.newInstance(32, 32, PixelFormat.RGBA_8888, 2)
        service.attachLiveSessionForTest(liveMp, liveVd, liveReader)

        val loopJob = Job()
        service.attachLiveLoopJobForTest(loopJob, lastPassAtMs = 5_000L, passes = 12L)
        // Kill the loop job while leaving projection/VD/reader alive.
        service.cancelLiveLoopForTest("relaunch")
        assertTrue(loopJob.isCancelled)

        val afterThresholdMs = 5_000L + MediaProjectionCaptureService.LIVE_LOOP_WATCHDOG_THRESHOLD_MS + 1_000L
        var restarted = false
        var heartbeatDuringRestart = 0L
        val fired = service.evaluateWatchdogTickForTest(
            nowMs = afterThresholdMs,
            isSafeIdle = false, // COMPACT timer running — NOT safe-idle!
            onRestartLoop = {
                // §1a.3: heartbeat must still be the old value until a real pass emits.
                heartbeatDuringRestart = service.lastLoopPassAtMsForTest()
                restarted = true
                // Now simulate the restarted loop completing a real pass.
                service.recordLoopPassHeartbeatForTest(afterThresholdMs + 25L)
            }
        )

        assertTrue("Watchdog must fire even while COMPACT (!isSafeIdle)", fired)
        assertTrue("Restart callback must run", restarted)
        assertEquals("Heartbeat must NOT be optimistically bumped before pass runs", 5_000L, heartbeatDuringRestart)
        assertEquals("Heartbeat must advance once real pass runs", afterThresholdMs + 25L, service.lastLoopPassAtMsForTest())
        assertTrue(
            "live-loop-watchdog recovery result must be logged; logs=$logs",
            logs.any { it.contains("live-loop-watchdog-recovery result=restarted") }
        )
        assertSame(liveMp, service.liveProjectionForTest())
        assertSame(liveVd, service.liveVirtualDisplayForTest())
        assertSame(liveReader, service.liveImageReaderForTest())

        liveReader.close()
        controller.destroy()
    }

    /**
     * FAILS on base e597de9: `if (projection == null || liveImageReader == null) return false`
     * silently no-op'd with zero log line and zero status/re-grant callback.
     */
    @Test
    fun `followUp18Dot7_2 watchdog logs projection-dead and signals teardown instead of silent no-op`() {
        val controller = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
        val service = controller.get()
        val logs = mutableListOf<String>()
        service.liveLoopLogSinkForTest = logs

        val liveMp = Shadow.newInstanceOf(MediaProjection::class.java)
        val liveVd = Shadow.newInstanceOf(VirtualDisplay::class.java)
        val liveReader = ImageReader.newInstance(32, 32, PixelFormat.RGBA_8888, 2)
        service.attachLiveSessionForTest(liveMp, liveVd, liveReader)
        service.recordLoopPassHeartbeatForTest(1_000L)

        // Simulate VirtualDisplay dying while live session mode is still active.
        service.clearLiveObjectsForTest(clearVd = true)

        var restartCalled = false
        var projectionDeadStatus: String? = null
        val fired = service.evaluateWatchdogTickForTest(
            nowMs = 1_000L + MediaProjectionCaptureService.LIVE_LOOP_WATCHDOG_THRESHOLD_MS + 500L,
            isSafeIdle = false,
            onRestartLoop = { restartCalled = true },
            onProjectionDead = { status -> projectionDeadStatus = status }
        )

        assertFalse("Must not report in-process restart when VD is dead", fired)
        assertFalse("Must not relaunch onto dead VD", restartCalled)
        assertEquals(MediaProjectionCaptureService.LIVE_CAPTURE_STALLED_STATUS, projectionDeadStatus)
        assertTrue(
            "live-loop-watchdog-projection-dead must be logged; logs=$logs",
            logs.any { it.contains("live-loop-watchdog-projection-dead") && it.contains("vdAlive=false") }
        )
        assertTrue("Watchdog must disarm after projection-dead terminal handoff", service.isWatchdogDisarmedForTest())

        liveReader.close()
        controller.destroy()
    }

    /**
     * FAILS on base e597de9: while the sibling watchdog job survives loop cancellation, it cannot
     * fire in COMPACT mode, so zero recoveries occur.
     */
    @Test
    fun `followUp18Dot7_3 cancelling loop job does not cancel watchdog and watchdog recovers while COMPACT`() {
        runBlocking {
            val controller = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
            val service = controller.get()
            val logs = mutableListOf<String>()
            service.liveLoopLogSinkForTest = logs

            val liveMp = Shadow.newInstanceOf(MediaProjection::class.java)
            val liveVd = Shadow.newInstanceOf(VirtualDisplay::class.java)
            val liveReader = ImageReader.newInstance(32, 32, PixelFormat.RGBA_8888, 2)
            service.attachLiveSessionForTest(liveMp, liveVd, liveReader)

            var fakeNowMs = 10_000L
            val loopJob = Job()
            service.attachLiveLoopJobForTest(loopJob, lastPassAtMs = fakeNowMs, passes = 3L)

            var recoveries = 0
            val watchdogJob = service.startWatchdogJobForTest(
                pollMs = 15L,
                clockMs = { fakeNowMs },
                onRestartLoop = {
                    recoveries++
                    service.recordLoopPassHeartbeatForTest(fakeNowMs)
                }
            )

            // Cancel ONLY the loop job.
            service.cancelLiveLoopForTest("relaunch")
            assertTrue("Loop job should be cancelled", loopJob.isCancelled)
            assertTrue("Sibling watchdog job MUST remain active", watchdogJob.isActive)

            // Advance clock past threshold while in COMPACT mode and pump main looper (watchdog runs on Dispatchers.Main.immediate).
            fakeNowMs += MediaProjectionCaptureService.LIVE_LOOP_WATCHDOG_THRESHOLD_MS + 2_000L
            val mainLooper = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
            repeat(10) {
                if (recoveries > 0) return@repeat
                mainLooper.idleFor(java.time.Duration.ofMillis(20L))
            }
            mainLooper.idle()

            assertTrue("Watchdog must still be alive", service.isWatchdogJobActiveForTest())
            assertEquals("Watchdog must recover the cancelled loop once", 1, recoveries)
            assertTrue(logs.any { it.contains("live-loop-watchdog-recovery result=restarted") })

            watchdogJob.cancel()
            liveReader.close()
            controller.destroy()
        }
    }

    /**
     * FAILS on base e597de9: the gated skip pass had no try/catch around itself, so an exception
     * from `onCompactEntered()` / `evaluateStaleness()` escaped and killed the loop job.
     */
    @Test
    fun `followUp18Dot7_4 skip-path exception logs live-loop-skip-exception and does not kill loop`() {
        runBlocking {
            val controller = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
            val service = controller.get()
            val logs = mutableListOf<String>()
            service.liveLoopLogSinkForTest = logs

            // Pass 1 throws inside the gated skip path.
            val firstOk = service.runGatedSkipPassForTest(
                unsafeReason = "mode=COMPACT",
                retryDelayMs = 1L,
                onSkipAction = { throw IllegalStateException("simulated compact hook failure") }
            )
            assertFalse("Throwing skip pass should return false instead of crashing loop", firstOk)
            assertTrue(
                "live-loop-skip-exception must be logged; logs=$logs",
                logs.any { it.contains("live-loop-skip-exception error=IllegalStateException") }
            )

            // Pass 2 immediately succeeds (loop stayed alive and continued skipping).
            var secondRan = false
            val secondOk = service.runGatedSkipPassForTest(
                unsafeReason = "mode=COMPACT",
                retryDelayMs = 1L,
                onSkipAction = { secondRan = true }
            )
            assertTrue("Subsequent skip pass must run cleanly", secondOk && secondRan)

            controller.destroy()
        }
    }

    /**
     * FAILS on base e597de9: no UI-visible watchdog diagnostics state or `recovered n×` suffix existed.
     */
    @Test
    fun `followUp18Dot7_5 UI-visible watchdog diagnostics StateFlow updates and status appends recovered count`() {
        val controller = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
        val service = controller.get()
        val liveMp = Shadow.newInstanceOf(MediaProjection::class.java)
        val liveVd = Shadow.newInstanceOf(VirtualDisplay::class.java)
        val liveReader = ImageReader.newInstance(32, 32, PixelFormat.RGBA_8888, 2)
        service.attachLiveSessionForTest(liveMp, liveVd, liveReader)

        var fakeNow = 10_000L
        val manager = LiveBackdropManager(clockMs = { fakeNow })
        manager.onProjectionSessionStarted()
        service.recordLoopPassHeartbeatForTest(fakeNow)

        // Initial armed tick (no recovery yet).
        fakeNow += 2_000L
        service.evaluateWatchdogTickForTest(
            nowMs = fakeNow,
            diagnosticsManager = manager,
            wallClockMs = 1_700_000_000_000L,
            onRestartLoop = {}
        )
        val initialSnap = manager.snapshot.value
        assertTrue(initialSnap.watchdogArmed)
        assertEquals(0, initialSnap.watchdogRecoveries)
        val initialRow = formatWatchdogDiagnosticsText(initialSnap, nowElapsedMs = fakeNow)
        assertTrue("Row must start with 'Watchdog: armed • last tick ': $initialRow", initialRow.startsWith("Watchdog: armed • last tick "))
        assertTrue("Row must include last loop pass age: $initialRow", initialRow.contains("last loop pass 2s ago"))
        assertTrue("Row must include recoveries 0/3: $initialRow", initialRow.contains("recoveries 0/3"))

        // Advance past threshold -> recovery #1 increments UI count and appends `• recovered 1×`.
        fakeNow += MediaProjectionCaptureService.LIVE_LOOP_WATCHDOG_THRESHOLD_MS + 1_000L
        assertTrue(
            service.evaluateWatchdogTickForTest(
                nowMs = fakeNow,
                diagnosticsManager = manager,
                wallClockMs = 1_700_000_018_000L,
                onRestartLoop = { service.recordLoopPassHeartbeatForTest(fakeNow) }
            )
        )
        val recoveredSnap = manager.snapshot.value
        assertEquals(1, recoveredSnap.watchdogRecoveries)
        val recoveredRow = formatWatchdogDiagnosticsText(recoveredSnap, nowElapsedMs = fakeNow)
        assertTrue("Row must show recoveries 1/3: $recoveredRow", recoveredRow.contains("recoveries 1/3"))

        val statusText = resolveLiveBendStatusText(
            pillStyle = PillStyle.BLACK,
            solidFallback = false,
            isSessionActive = true,
            hasBitmap = true,
            fallbackReason = null,
            isFrameFresh = true,
            watchdogRecoveries = recoveredSnap.watchdogRecoveries
        )
        assertTrue("Status must append '• recovered 1×': $statusText", statusText.contains("• recovered 1×"))

        manager.onProjectionSessionStopped()
        liveReader.close()
        controller.destroy()
    }

    /**
     * FAILS on base e597de9: `look_grant_live_bend` onClick gated on `isSafeIdleCaptureState` and
     * showed only a toast in COMPACT mode (no restart, no consent launch).
     */
    @Test
    fun `followUp18Dot7_6 stalled Grant acts in COMPACT mode without safe-idle gate`() {
        runBlocking {
            val app = RuntimeEnvironment.getApplication() as DynamicIslandApp
            val controller = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
            val service = controller.get()
            val logs = mutableListOf<String>()
            service.liveLoopLogSinkForTest = logs

            val liveMp = Shadow.newInstanceOf(MediaProjection::class.java)
            val liveVd = Shadow.newInstanceOf(VirtualDisplay::class.java)
            val liveReader = ImageReader.newInstance(32, 32, PixelFormat.RGBA_8888, 2)
            service.attachLiveSessionForTest(liveMp, liveVd, liveReader)
            app.liveBackdropManager.onProjectionSessionStarted()

            // Island is COMPACT (running timer) — NOT safe-idle!
            val compactState = IslandState(mode = IslandMode.COMPACT)
            val settings = IslandSettings(pillStyle = PillStyle.BLACK, islandEnabled = true)
            assertFalse(MediaProjectionCaptureService.isSafeIdleCaptureState(compactState, settings))

            var consentLaunched = false
            val outcome = handleLiveBendGrantTap(
                context = app,
                app = app,
                isStalledSession = true,
                currentState = compactState,
                settings = settings,
                waitMs = 50L,
                launchConsent = { consentLaunched = true }
            )

            assertTrue(
                "Stalled Grant must either restart in-process or launch consent (never blocked-not-idle); outcome=$outcome",
                outcome == "restarted" || (outcome == "regrant-launched" && consentLaunched)
            )
            assertTrue(
                "live-grant-tap must be logged with mode=COMPACT; logs=$logs",
                logs.any { it.contains("live-grant-tap") && it.contains("mode=COMPACT") }
            )

            liveReader.close()
            controller.destroy()
        }
    }

    /**
     * FAILS on base e597de9:
     * - Frozen cached frames bypassed age check via `isUsableAt` (`if (isFrozenForOpenPanel) return true`).
     * - Live-pass branch saved stale snapshot bitmap unconditionally without validating age.
     */
    @Test
    fun `followUp18Dot7_7 snap while gated never stores a frame older than SNAP_MAX_FRAME_AGE_MS`() {
        runBlocking {
            val controller = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
            val service = controller.get()
            val logs = mutableListOf<String>()
            service.liveLoopLogSinkForTest = logs

            val liveMp = Shadow.newInstanceOf(MediaProjection::class.java)
            val liveVd = Shadow.newInstanceOf(VirtualDisplay::class.java)
            val liveReader = ImageReader.newInstance(32, 32, PixelFormat.RGBA_8888, 2)
            service.attachLiveSessionForTest(liveMp, liveVd, liveReader)

            var fakeNow = 10_000L
            val manager = LiveBackdropManager(clockMs = { fakeNow })
            manager.onProjectionSessionStarted()
            val oldFrame = nonUniformBitmap(108, 240, tint = Color.RED)
            assertTrue(manager.publishCapturedFrame(oldFrame, 108, 240, capturedWhileIdle = true))
            // Freeze frame so isLiveFrameUsableNow() would return true forever for backdrop.
            manager.onPanelOpened()

            // Advance 6 minutes (360,000 ms >> SNAP_MAX_FRAME_AGE_MS = 1,200 ms).
            fakeNow += 360_000L
            assertTrue("Backdrop freeze stays usable for panel backdrop", manager.isLiveFrameUsableNow())

            // Case A: forced live pass fails (returns null) -> MUST refuse visibly and save NOTHING.
            val savedA = mutableListOf<Bitmap>()
            var refusedMsg: String? = null
            val okA = service.requestSnapFromLiveForTest(
                manager = manager,
                targetWidthPx = 108,
                targetHeightPx = 220,
                onRunLivePassWithTimestamp = { null },
                onSaveBitmap = { savedA += it },
                onSnapRefused = { _, msg -> refusedMsg = msg }
            )
            assertFalse("Snap must refuse when cached is 6 min old and forced pass fails", okA)
            assertTrue("Zero bitmaps may be saved when refusing stale snap", savedA.isEmpty())
            assertTrue("Refusal message must mention age: $refusedMsg", refusedMsg?.contains("360s old") == true)
            assertTrue("snap-cached-too-old logged", logs.any { it.contains("snap-cached-too-old") })
            assertTrue("snap-refused logged", logs.any { it.contains("snap-refused") })

            // Case B: forced live pass returns a genuinely fresh 108x240 frame -> saves cropped 108x220!
            val savedB = mutableListOf<Bitmap>()
            val freshFrame = nonUniformBitmap(108, 240, tint = Color.GREEN)
            val okB = service.requestSnapFromLiveForTest(
                manager = manager,
                targetWidthPx = 108,
                targetHeightPx = 220,
                onRunLivePassWithTimestamp = {
                    MediaProjectionCaptureService.Companion.SnapLivePassResult(freshFrame, fakeNow)
                },
                onSaveBitmap = { savedB += it }
            )
            assertTrue("Snap must succeed when forced pass yields a fresh frame", okB)
            assertEquals(1, savedB.size)
            assertEquals("Forced pass reconciles width 108", 108, savedB[0].width)
            assertEquals("Forced pass reconciles height 240 -> 220", 220, savedB[0].height)
            assertTrue(logs.any { it.contains("snap-live-frame-saved size=108x220 source=snap-forced ageMs=0") })

            savedB.forEach { if (!it.isRecycled) it.recycle() }
            manager.onProjectionSessionStopped()
            liveReader.close()
            controller.destroy()
        }
    }

    /**
     * PINNING / CHARACTERIZATION TEST — PASSES on base e597de9 by design (§1d).
     * Proves the expiry alert produces SPLIT during its 2 s dwell and returns to COMPACT afterwards.
     */
    @Test
    fun `followUp18Dot7_8 expiry alert produces SPLIT companion during dwell then returns to COMPACT`() {
        val controller = IslandController()
        // Running timer puts island in COMPACT.
        controller.upsertActivity(
            IslandActivity.Timer(
                id = "timer_primary",
                label = "Timer",
                remainingMs = 235_000L,
                totalMs = 600_000L,
                isRunning = true
            ),
            autoShowCompact = true
        )
        assertEquals(IslandMode.COMPACT, controller.state.value.mode)

        // Upsert expiry alert with standard 2 s dwell -> mode MUST be SPLIT during dwell.
        controller.upsertActivity(
            IslandActivity.Alert(
                id = "alert_shelf_expired_test",
                kind = AlertKind.GENERAL,
                title = "1 Shelf item expired",
                subtitle = "Removed from Shelf"
            ),
            autoShowCompact = true,
            autoDismissMs = TimerEngine.LIVE_ALERT_DWELL_MS
        )
        assertEquals(
            "Running timer + active expiry alert must produce IslandMode.SPLIT",
            IslandMode.SPLIT,
            controller.state.value.mode
        )

        // When dwell completes (alert removed), mode returns to timer-only COMPACT.
        controller.removeActivity("alert_shelf_expired_test")
        assertEquals(
            "After alert dwell expires, mode returns to COMPACT",
            IslandMode.COMPACT,
            controller.state.value.mode
        )
    }

    /**
     * PINNING / REGRESSION GUARD — PASSES on base e597de9 by design (§2).
     * Proves restored running timer remaining is computed from absolute `endWallMs - now`,
     * NOT from the stale persisted `remainingMs`.
     */
    @Test
    fun `followUp18Dot7_9 restored timer remaining is computed from absolute endWallMs deadline`() {
        val ctx = RuntimeEnvironment.getApplication()
        val store = freshStore()
        val now = System.currentTimeMillis()
        val expectedRemainingMs = 240_000L // 4 min left
        val endWallMs = now + expectedRemainingMs

        // Persist a deliberately stale remainingMs (9 min) alongside the true 4-min deadline.
        store.saveTimerState(
            endWallMs = endWallMs,
            label = "Timer",
            totalMs = 600_000L,
            isRunning = true,
            remainingMs = 540_000L
        )

        val islandController = IslandController(stateStore = store)
        val engine = TimerEngine(
            context = ctx,
            islandController = islandController,
            stateStore = store,
            onTimerCompletedSound = {}
        )

        val restoredRemainingMs = engine.state.value.remainingMs
        assertTrue(
            "Restored remainingMs ($restoredRemainingMs) must match endWallMs - now (~$expectedRemainingMs), not stale 540000",
            abs(restoredRemainingMs - expectedRemainingMs) <= 1_000L
        )
    }
}
