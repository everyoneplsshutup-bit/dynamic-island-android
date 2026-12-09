package com.example

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import com.example.island.AlertKind
import com.example.island.DeadZoneGeometry
import com.example.island.DeadZoneGuardState
import com.example.island.IslandActivity
import com.example.island.IslandController
import com.example.island.IslandMode
import com.example.island.IslandState
import com.example.island.SPLIT_CLEARANCE_SAFETY_INSET_DP
import com.example.island.computeConstrainedSplitLayout
import com.example.island.evaluateDeadZoneGuardEpisode
import com.example.island.resolveCompactAlertTitle
import com.example.ocr.MediaProjectionCaptureService
import com.example.setup.handleLiveBendGrantTap
import com.example.setup.resolveHeldBackdropStatusText
import com.example.setup.resolveLiveBendStatusText
import com.example.setup.shouldShowGrantLiveBendAction
import com.example.system.IslandSettings
import com.example.system.PillStyle
import com.example.system.RuntimeStateStore
import com.example.system.TimerEngine
import com.example.ui.theme.LiveBackdropManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowLog
import java.io.File

/**
 * Round 7 follow-up #18.8 tests (base ee5bbfa):
 * - Tests 1–10 FAIL on base ee5bbfa (note: test 3 fails on base for the status half, not the
 *   in-process restart half).
 * - Test 11 PASSES on base ee5bbfa (explicit pinning / regression guard confirming the snap
 *   post-close grace exemption in §1c.2 does NOT leak into the loop's idle capture path).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class Round7FollowUp18Dot8FeatureTest {

    private fun nonUniformBitmap(w: Int = 64, h: Int = 64, tint: Int = Color.rgb(35, 110, 175)): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(tint)
        bmp.setPixel(0, 0, Color.rgb(255, 220, 40))
        bmp.setPixel(w - 1, h - 1, Color.rgb(210, 45, 130))
        return bmp
    }

    private fun mainSourceFile(relativePath: String): File {
        val direct = File("src/main/$relativePath")
        if (direct.exists()) return direct
        return File("app/src/main/$relativePath")
    }

    /**
     * FAILS on base ee5bbfa: `resolveLiveBendStatusText` keyed on frame freshness alone and
     * returned `"Live bend stalled — last frame …s ago. Tap Grant to restart."` with Grant shown
     * whenever a timer ran longer than ~10 s in COMPACT.
     */
    @Test
    fun `followUp18Dot8_1 stalled status distinguishes loop-dead from frame-stale-while-gated`() {
        val nowMs = 100_000L
        val recentPassMs = nowMs - 800L // loop alive (0.8s ago <= 15s threshold)

        val timerState = IslandState(
            mode = IslandMode.COMPACT,
            activityQueue = listOf(
                IslandActivity.Timer(
                    id = "timer_primary",
                    label = "Timer",
                    remainingMs = 45_000L,
                    totalMs = 60_000L,
                    isRunning = true
                )
            )
        )
        val musicState = IslandState(
            mode = IslandMode.COMPACT,
            activityQueue = listOf(
                IslandActivity.Music(
                    id = "music_primary",
                    title = "Track",
                    artist = "Artist",
                    isPlaying = true,
                    packageName = "com.example.music",
                    positionMs = 10_000L,
                    durationMs = 180_000L
                )
            )
        )
        val splitState = IslandState(
            mode = IslandMode.SPLIT,
            activityQueue = listOf(
                IslandActivity.Alert(
                    id = "alert_1",
                    kind = AlertKind.GENERAL,
                    title = "Saved to Shelf",
                    subtitle = "Done"
                )
            )
        )

        val timerStatus = resolveLiveBendStatusText(
            pillStyle = PillStyle.LIQUID_GLASS,
            solidFallback = false,
            isSessionActive = true,
            hasBitmap = false,
            fallbackReason = null,
            isFrameFresh = false,
            lastFrameAgeMs = 240_000L,
            isStale = true,
            watchdogLastLoopPassMs = recentPassMs,
            nowElapsedMs = nowMs,
            heldStatusText = resolveHeldBackdropStatusText(timerState)
        )
        assertEquals("Live — backdrop held while timer runs.", timerStatus)
        assertTrue(timerStatus.contains("held", ignoreCase = true))
        assertFalse(timerStatus.contains("stalled", ignoreCase = true))

        assertEquals(
            "Live — backdrop held during playback.",
            resolveHeldBackdropStatusText(musicState)
        )
        assertEquals(
            "Live — backdrop held for alert.",
            resolveHeldBackdropStatusText(splitState)
        )
        assertEquals(
            "Live capture running — backdrop held.",
            resolveLiveBendStatusText(
                pillStyle = PillStyle.BLACK,
                solidFallback = false,
                isSessionActive = true,
                hasBitmap = true,
                fallbackReason = null,
                isFrameFresh = false,
                lastFrameAgeMs = 15_000L,
                isStale = true,
                watchdogLastLoopPassMs = recentPassMs,
                nowElapsedMs = nowMs
            )
        )

        // Starting session (watchdogLastLoopPassMs == 0) is NOT stalled.
        val startingStatus = resolveLiveBendStatusText(
            pillStyle = PillStyle.LIQUID_GLASS,
            solidFallback = false,
            isSessionActive = true,
            hasBitmap = false,
            fallbackReason = null,
            isFrameFresh = false,
            lastFrameAgeMs = 0L,
            isStale = false,
            watchdogLastLoopPassMs = 0L,
            nowElapsedMs = nowMs
        )
        assertFalse(startingStatus.contains("stalled", ignoreCase = true))

        // No Grant button while loop is alive and gated.
        assertFalse(
            "Grant button must be hidden when loop is alive while gated",
            shouldShowGrantLiveBendAction(
                pillStyle = PillStyle.LIQUID_GLASS,
                solidFallback = false,
                isSessionActive = true,
                hasBitmap = false,
                isFrameFresh = false,
                isStale = true,
                watchdogExhausted = false,
                watchdogLastLoopPassMs = recentPassMs,
                nowElapsedMs = nowMs
            )
        )
    }

    /**
     * FAILS on base ee5bbfa: restarting an alive loop while COMPACT produced no fresh frame while
     * gated, so status stayed `"Live bend stalled …"` with Grant button still present 5+ s later.
     */
    @Test
    fun `followUp18Dot8_2 grant on stalled-but-alive loop moves to truthful held status without grant button`() {
        runBlocking {
            val ctx = RuntimeEnvironment.getApplication()
            val app = ctx as DynamicIslandApp
            var clockMs = 200_000L
            var lastPassMs = clockMs - 500L
            val compactTimerState = IslandState(
                mode = IslandMode.COMPACT,
                activityQueue = listOf(
                    IslandActivity.Timer(
                        id = "timer_primary",
                        label = "Timer",
                        remainingMs = 120_000L,
                        totalMs = 180_000L,
                        isRunning = true
                    )
                )
            )

            val controller = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
            val service = controller.get()
            val liveMp = Shadow.newInstanceOf(MediaProjection::class.java)
            val liveVd = Shadow.newInstanceOf(VirtualDisplay::class.java)
            val liveReader = ImageReader.newInstance(32, 32, PixelFormat.RGBA_8888, 2)
            service.attachLiveSessionForTest(liveMp, liveVd, liveReader)
            val loopJob = Job()
            service.attachLiveLoopJobForTest(loopJob, lastPassAtMs = lastPassMs, passes = 50L)

            var consentLaunched = false
            val result = handleLiveBendGrantTap(
                context = ctx,
                app = app,
                isStalledSession = true,
                currentState = compactTimerState,
                settings = IslandSettings(pillStyle = PillStyle.LIQUID_GLASS),
                waitMs = 150L,
                launchConsent = { consentLaunched = true }
            )
            assertTrue(
                "Stalled Grant tap must attempt recovery; got result=$result consentLaunched=$consentLaunched",
                result == "in-process-ok" || result == "regrant-launched"
            )
            liveReader.close()
            controller.destroy()

            // Advance +6 s while still gated (no new frame published, loop alive via skip pass).
            clockMs += 6_000L
            lastPassMs = clockMs - 400L
            val statusAfter6s = resolveLiveBendStatusText(
                pillStyle = PillStyle.LIQUID_GLASS,
                solidFallback = false,
                isSessionActive = true,
                hasBitmap = false,
                fallbackReason = null,
                isFrameFresh = false,
                lastFrameAgeMs = 180_000L,
                isStale = true,
                watchdogLastLoopPassMs = lastPassMs,
                nowElapsedMs = clockMs,
                heldStatusText = resolveHeldBackdropStatusText(compactTimerState)
            )
            assertFalse("Status must leave stalled after restart; got $statusAfter6s", statusAfter6s.contains("stalled", ignoreCase = true))
            assertTrue("Status must reflect held state while gated; got $statusAfter6s", statusAfter6s.contains("held", ignoreCase = true))
            assertFalse(
                "Grant must NOT stay visible once loop is alive",
                shouldShowGrantLiveBendAction(
                    pillStyle = PillStyle.LIQUID_GLASS,
                    solidFallback = false,
                    isSessionActive = true,
                    hasBitmap = false,
                    isFrameFresh = false,
                    isStale = true,
                    watchdogExhausted = false,
                    watchdogLastLoopPassMs = lastPassMs,
                    nowElapsedMs = clockMs
                )
            )
        }
    }

    /**
     * FAILS on base ee5bbfa **for the status half, not the restart half**: on base, the in-process
     * restart succeeded, but the status remained stuck on `"stalled"` while gated in COMPACT.
     */
    @Test
    fun `followUp18Dot8_3 grant on genuinely dead loop restarts it and leaves stalled state`() {
        runBlocking {
        val ctx = RuntimeEnvironment.getApplication()
        val app = ctx as DynamicIslandApp
        var clockMs = 300_000L
        var lastPassMs = clockMs - MediaProjectionCaptureService.LIVE_LOOP_WATCHDOG_THRESHOLD_MS - 3_000L // 18s dead
        val compactTimerState = IslandState(
            mode = IslandMode.COMPACT,
            activityQueue = listOf(
                IslandActivity.Timer(
                    id = "timer_primary",
                    label = "Timer",
                    remainingMs = 90_000L,
                    totalMs = 120_000L,
                    isRunning = true
                )
            )
        )

        // Before tap: genuinely dead loop MUST show stalled + Grant button.
        val beforeStatus = resolveLiveBendStatusText(
            pillStyle = PillStyle.LIQUID_GLASS,
            solidFallback = false,
            isSessionActive = true,
            hasBitmap = false,
            fallbackReason = null,
            isFrameFresh = false,
            lastFrameAgeMs = 45_000L,
            isStale = true,
            watchdogLastLoopPassMs = lastPassMs,
            nowElapsedMs = clockMs,
            heldStatusText = resolveHeldBackdropStatusText(compactTimerState)
        )
        assertTrue("Dead loop must show stalled before Grant; got $beforeStatus", beforeStatus.contains("Live bend stalled"))
        assertTrue(
            "Dead loop must show Grant button",
            shouldShowGrantLiveBendAction(
                pillStyle = PillStyle.LIQUID_GLASS,
                solidFallback = false,
                isSessionActive = true,
                hasBitmap = false,
                isFrameFresh = false,
                isStale = true,
                watchdogExhausted = false,
                watchdogLastLoopPassMs = lastPassMs,
                nowElapsedMs = clockMs
            )
        )

        val controller = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
        val service = controller.get()
        val liveMp = Shadow.newInstanceOf(MediaProjection::class.java)
        val liveVd = Shadow.newInstanceOf(VirtualDisplay::class.java)
        val liveReader = ImageReader.newInstance(32, 32, PixelFormat.RGBA_8888, 2)
        service.attachLiveSessionForTest(liveMp, liveVd, liveReader)
        val deadJob = Job()
        service.attachLiveLoopJobForTest(deadJob, lastPassAtMs = lastPassMs, passes = 12L)
        service.cancelLiveLoopForTest("relaunch")

        var restarted = false
        val fired = service.evaluateWatchdogTickForTest(
            nowMs = clockMs,
            isSafeIdle = false,
            onRestartLoop = {
                restarted = true
                lastPassMs = clockMs + 50L
                service.recordLoopPassHeartbeatForTest(lastPassMs)
            }
        )
        assertTrue(fired)
        assertTrue(restarted)
        liveReader.close()
        controller.destroy()

        // While still gated, status leaves "stalled" -> held.
        clockMs += 1_000L
        val afterGatedStatus = resolveLiveBendStatusText(
            pillStyle = PillStyle.LIQUID_GLASS,
            solidFallback = false,
            isSessionActive = true,
            hasBitmap = false,
            fallbackReason = null,
            isFrameFresh = false,
            lastFrameAgeMs = 46_000L,
            isStale = true,
            watchdogLastLoopPassMs = lastPassMs,
            nowElapsedMs = clockMs,
            heldStatusText = resolveHeldBackdropStatusText(compactTimerState)
        )
        assertEquals("Live — backdrop held while timer runs.", afterGatedStatus)

        // Once gate opens and a fresh frame publishes, status flips to active.
        val afterFreshStatus = resolveLiveBendStatusText(
            pillStyle = PillStyle.LIQUID_GLASS,
            solidFallback = false,
            isSessionActive = true,
            hasBitmap = true,
            fallbackReason = null,
            isFrameFresh = true,
            lastFrameAgeMs = 120L,
            isStale = false,
            watchdogLastLoopPassMs = clockMs,
            nowElapsedMs = clockMs,
            heldStatusText = resolveHeldBackdropStatusText(IslandState(mode = IslandMode.IDLE))
        )
        assertEquals("Live AGSL rim bend active.", afterFreshStatus)
        }
    }

    /**
     * FAILS on base ee5bbfa: no debug-only runtime seam existed to kill the loop job on-device
     * (only unit-test-only `cancelLiveLoopForTest`).
     */
    @Test
    fun `followUp18Dot8_4 watchdog recovery is provable via debug-only runtime seam`() {
        val controller = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
        val service = controller.get()
        val logs = mutableListOf<String>()
        service.liveLoopLogSinkForTest = logs

        val liveMp = Shadow.newInstanceOf(MediaProjection::class.java)
        val liveVd = Shadow.newInstanceOf(VirtualDisplay::class.java)
        val liveReader = ImageReader.newInstance(32, 32, PixelFormat.RGBA_8888, 2)
        service.attachLiveSessionForTest(liveMp, liveVd, liveReader)

        val loopJob = Job()
        val startMs = 10_000L
        service.attachLiveLoopJobForTest(loopJob, lastPassAtMs = startMs, passes = 20L)

        // Invoke the debug-only seam (same entrypoint as long-press on look_watchdog_state).
        val killed = MediaProjectionCaptureService.triggerDebugWatchdogLoopKill("diagnostics-row")
        assertTrue("Debug seam must kill active loop in debug build", killed)
        assertTrue("Loop job must be cancelled", loopJob.isCancelled)
        assertTrue(
            "Must log live-loop-watchdog-test-kill; logs=$logs",
            logs.any { it.contains("live-loop-watchdog-test-kill source=diagnostics-row") }
        )

        // Second call with no active loop no-ops cleanly with log line.
        assertFalse(MediaProjectionCaptureService.triggerDebugWatchdogLoopKill("diagnostics-row"))
        assertTrue(logs.any { it.contains("live-loop-watchdog-test-kill-noop") })

        // Watchdog fires after 15 s threshold while COMPACT (!isSafeIdle) and recovers -> 1/3.
        val mgr = LiveBackdropManager(clockMs = { startMs + 16_000L })
        mgr.onProjectionSessionStarted()
        val tickMs = startMs + MediaProjectionCaptureService.LIVE_LOOP_WATCHDOG_THRESHOLD_MS + 1_000L
        var restarted = false
        val fired = service.evaluateWatchdogTickForTest(
            nowMs = tickMs,
            isSafeIdle = false,
            diagnosticsManager = mgr,
            onRestartLoop = {
                restarted = true
                service.recordLoopPassHeartbeatForTest(tickMs + 20L)
            }
        )
        assertTrue(fired)
        assertTrue(restarted)
        assertTrue(logs.any { it.contains("live-loop-watchdog") && it.contains("attempt=1/3") })
        assertTrue(logs.any { it.contains("live-loop-watchdog-recovery result=restarted") })

        val statusWithSuffix = resolveLiveBendStatusText(
            pillStyle = PillStyle.LIQUID_GLASS,
            solidFallback = false,
            isSessionActive = true,
            hasBitmap = false,
            fallbackReason = null,
            isFrameFresh = false,
            lastFrameAgeMs = 20_000L,
            isStale = true,
            watchdogRecoveries = 1,
            watchdogLastLoopPassMs = tickMs + 20L,
            nowElapsedMs = tickMs + 100L,
            heldStatusText = "Live — backdrop held while timer runs."
        )
        assertTrue(
            "Status must append recovered suffix; got $statusWithSuffix",
            statusWithSuffix.endsWith("• recovered 1×")
        )

        // Verify UI seam is gated on BuildConfig.DEBUG and wired to look_watchdog_state.
        val settingsSrc = mainSourceFile("java/com/example/setup/SettingsDetailScreen.kt").readText()
        assertTrue(settingsSrc.contains("triggerDebugWatchdogLoopKill(\"diagnostics-row\")"))
        assertTrue(settingsSrc.contains("if (com.example.BuildConfig.DEBUG)"))

        liveReader.close()
        controller.destroy()
    }

    /**
     * FAILS on base ee5bbfa: when cached bitmap was dropped as stale (`null`) and forced pass
     * returned null inside the 1.5 s post-close grace, ZERO reason lines were logged before
     * `snap-refused`.
     */
    @Test
    fun `followUp18Dot8_5 forced snap pass logs reason on every failure outcome`() {
        runBlocking {
        var nowMs = 50_000L
        val mgr = LiveBackdropManager(clockMs = { nowMs })
        mgr.onProjectionSessionStarted()
        val oldBmp = nonUniformBitmap()
        mgr.publishCapturedFrame(oldBmp, screenWidthPx = 1080, screenHeightPx = 2400, capturedWhileIdle = true)
        oldBmp.recycle()

        // Age past staleness so bitmap is dropped (bitmap == null, isStale == true).
        nowMs += 20_000L
        mgr.evaluateStaleness()
        assertNull(mgr.snapshot.value.bitmap)
        assertTrue(mgr.snapshot.value.isStale)

        // Close panel -> opens 1,500 ms post-close grace window.
        mgr.onPanelClosed()
        nowMs += 10L
        assertTrue(mgr.isWithinPostCloseGrace())

        val controller = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
        val service = controller.get()
        val logs = mutableListOf<String>()
        service.liveLoopLogSinkForTest = logs
        val liveMp = Shadow.newInstanceOf(MediaProjection::class.java)
        val liveVd = Shadow.newInstanceOf(VirtualDisplay::class.java)
        val liveReader = ImageReader.newInstance(32, 32, PixelFormat.RGBA_8888, 2)
        service.attachLiveSessionForTest(liveMp, liveVd, liveReader)

        // Case A: forced pass returns null while inside post-close grace.
        var refused = false
        val savedA = service.requestSnapFromLiveForTest(
            manager = mgr,
            onRunLivePassWithTimestamp = { null },
            onSaveBitmap = {},
            onSnapRefused = { _, _ -> refused = true }
        )
        assertFalse(savedA)
        assertTrue(refused)
        assertTrue("Expected snap-cached-missing; logs=$logs", logs.any { it.contains("snap-cached-missing") })
        assertTrue("Expected snap-forced-post-close-grace; logs=$logs", logs.any { it.contains("snap-forced-post-close-grace") })
        assertTrue("Expected snap-forced-pass-null reason=grace; logs=$logs", logs.any { it.contains("snap-forced-pass-null reason=grace") })

        // Case B: no live reader callback (onRunLivePass == null).
        logs.clear()
        val savedB = service.requestSnapFromLiveForTest(
            manager = mgr,
            onRunLivePass = null,
            onRunLivePassWithTimestamp = null,
            onSaveBitmap = {}
        )
        assertFalse(savedB)
        assertTrue(
            "Expected snap-forced-unavailable reason=no-live-reader; logs=$logs",
            logs.any { it.contains("snap-forced-unavailable reason=no-live-reader") }
        )

        liveReader.close()
        controller.destroy()
        }
    }

    /**
     * FAILS on base ee5bbfa: `runGuardedCapturePassOrNull` returned null inside the 1.5 s
     * post-close grace window, refusing snaps fired right after tapping Snap in the panel.
     */
    @Test
    fun `followUp18Dot8_6 snap fired inside post-close grace window bypasses grace and saves fresh frame`() {
        runBlocking {
        var nowMs = 80_000L
        val mgr = LiveBackdropManager(clockMs = { nowMs })
        mgr.onProjectionSessionStarted()
        // Panel just closed 5 ms ago (inside 1,500 ms post-close grace).
        mgr.onPanelClosed()
        nowMs += 5L
        assertTrue(mgr.isWithinPostCloseGrace())

        val controller = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
        val service = controller.get()
        val logs = mutableListOf<String>()
        service.liveLoopLogSinkForTest = logs
        val liveMp = Shadow.newInstanceOf(MediaProjection::class.java)
        val liveVd = Shadow.newInstanceOf(VirtualDisplay::class.java)
        val liveReader = ImageReader.newInstance(32, 32, PixelFormat.RGBA_8888, 2)
        service.attachLiveSessionForTest(liveMp, liveVd, liveReader)

        var hideTransitions = mutableListOf<Boolean>()
        var savedBitmap: Bitmap? = null
        val saved = service.requestSnapFromLiveForTest(
            manager = mgr,
            targetWidthPx = 64,
            targetHeightPx = 64,
            onRunLivePassWithTimestamp = {
                val bmp = mgr.runGuardedCapturePassOrNull(
                    setOverlayHidden = { hidden -> hideTransitions.add(hidden) },
                    bypassPostCloseGrace = true,
                    onPostCloseGraceCheck = { remainingMs, bypassed ->
                        logs.add("snap-forced-post-close-grace graceRemainingMs=$remainingMs bypassed=$bypassed")
                    }
                ) {
                    nonUniformBitmap(64, 64)
                }
                bmp?.let { MediaProjectionCaptureService.Companion.SnapLivePassResult(it, nowMs) }
            },
            onSaveBitmap = { savedBitmap = it }
        )

        assertTrue("Snap inside post-close grace must save", saved)
        assertNotNull(savedBitmap)
        assertEquals(listOf(true, false), hideTransitions)
        assertTrue(logs.any { it.contains("snap-forced-post-close-grace") && it.contains("bypassed=true") })
        assertTrue(logs.any { it.contains("snap-live-frame-saved") && it.contains("source=snap-forced") })

        // Verify production acquireForcedLiveFrameForSnap passes bypassPostCloseGrace = true.
        val serviceSrc = mainSourceFile("java/com/example/ocr/MediaProjectionCaptureService.kt").readText()
        assertTrue(serviceSrc.contains("bypassPostCloseGrace = true"))

        savedBitmap?.recycle()
        liveReader.close()
        controller.destroy()
        }
    }

    /**
     * FAILS on base ee5bbfa: `processCapturedBitmap`'s non-OCR branch saved the screenshot with
     * zero log line.
     */
    @Test
    fun `followUp18Dot8_7 consent-prompt snap path logs snap-live-frame-saved with source consent-prompt`() {
        runBlocking {
        val app = RuntimeEnvironment.getApplication() as DynamicIslandApp
        val controller = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
        val service = controller.get()
        val logs = mutableListOf<String>()
        service.liveLoopLogSinkForTest = logs

        val frame = nonUniformBitmap(48, 48)
        service.saveConsentPromptSnapBitmap(app, frame)
        if (!frame.isRecycled) frame.recycle()

        assertTrue(
            "Expected snap-live-frame-saved ... source=consent-prompt; logs=$logs",
            logs.any {
                it.contains("snap-live-frame-saved") &&
                    it.contains("size=48x48") &&
                    it.contains("source=consent-prompt") &&
                    it.contains("vaultId=")
            }
        )
        controller.destroy()
        }
    }

    /**
     * FAILS on base ee5bbfa: `TimerEngine.onTimerCompletedFromAlarm` had zero `Log` lines.
     */
    @Test
    fun `followUp18Dot8_8 timer done re-fire logs timer-done-fired and duplicate skip`() {
        ShadowLog.clear()
        val ctx = RuntimeEnvironment.getApplication()
        val store = RuntimeStateStore(ctx)
        store.clearAll()
        val expiredEndWallMs = System.currentTimeMillis() - 5_000L
        store.saveTimerState(
            endWallMs = expiredEndWallMs,
            label = "Timer",
            totalMs = 60_000L,
            isRunning = true,
            remainingMs = 5_000L
        )

        val islandController = IslandController(stateStore = store)
        // Constructor invokes private restorePersistedTimerIfAny(), firing onTimerCompletedFromAlarm(fromTicker = false).
        val engine = TimerEngine(
            context = ctx,
            islandController = islandController,
            stateStore = store,
            onTimerCompletedSound = {}
        )

        val timerLogs = ShadowLog.getLogsForTag("TimerEngine").map { it.msg }
        val expectedId = "alert_timer_done_$expiredEndWallMs"
        assertTrue(
            "Expected timer-done-fired id=$expectedId fromTicker=false; logs=$timerLogs",
            timerLogs.any {
                it.contains("timer-done-fired") &&
                    it.contains("id=$expectedId") &&
                    it.contains("fromTicker=false")
            }
        )
        assertEquals(
            "Timer Done card must be created exactly once",
            1,
            islandController.state.value.alertsHistory.count { it.id == expectedId }
        )

        // Second completion call logs duplicate-skipped and does not add a duplicate card.
        engine.onTimerCompletedFromAlarm(fromTicker = false)
        val afterDupLogs = ShadowLog.getLogsForTag("TimerEngine").map { it.msg }
        assertTrue(
            "Expected timer-done-duplicate-skipped; logs=$afterDupLogs",
            afterDupLogs.any { it.contains("timer-done-duplicate-skipped") && it.contains("fromTicker=false") }
        )
        assertEquals(
            1,
            islandController.state.value.alertsHistory.count { it.id == expectedId }
        )
    }

    /**
     * FAILS on base ee5bbfa: `computeConstrainedSplitLayout` centered the whole row on the cutout
     * anchor (`rowOffsetXDp == 0`), shifting `compact_right` leftward into the system cutout rect
     * (480–624 px / exclusion 459–645 px). Also verifies once-per-episode DeadZoneGuard logging.
     */
    @Test
    fun `followUp18Dot8_9 split layout anchors primary on cutout center and clears exclusion rect and 76dp line`() {
        // Revyl cloud device geometry from §0 Defect 6: 1080px @ 2.625 density.
        val revylDensity = 2.625f
        val revylScreenDp = 1080f / revylDensity // 411.42856 dp
        val revylCutoutLeftPx = 480f
        val revylCutoutRightPx = 624f
        val revylExclusionRightPx = 645f // 624 + 8dp * 2.625 = 645 px
        val revylAnchorDp = ((revylCutoutLeftPx + revylCutoutRightPx) / 2f) / revylDensity // 552 / 2.625 = 210.29 dp
        val effectiveClearanceDp = DeadZoneGeometry.STATUS_BAR_SIDE_CLEARANCE_DP + SPLIT_CLEARANCE_SAFETY_INSET_DP

        val revylLayout = computeConstrainedSplitLayout(
            screenWidthDp = revylScreenDp,
            primaryWidthDp = 237f,
            showCompanion = true,
            companionCount = 1,
            anchorCenterXDp = revylAnchorDp
        )

        // Row center is shifted right by rowOffsetXDp so PRIMARY pill center == revylAnchorDp.
        val rowCenterDp = revylAnchorDp + revylLayout.rowOffsetXDp
        val rowLeftDp = rowCenterDp - revylLayout.totalRowWidthDp / 2f
        val rowRightDp = rowCenterDp + revylLayout.totalRowWidthDp / 2f
        val primaryCenterDp = rowLeftDp + revylLayout.clampedPrimaryWidthDp / 2f

        assertEquals(
            "Primary pill center must sit on cutout anchorCenterXDp",
            revylAnchorDp,
            primaryCenterDp,
            0.01f
        )
        assertTrue(
            "rowOffsetXDp must shift row rightward when companion is on right",
            revylLayout.rowOffsetXDp > 0f
        )

        // Because primary is centered on anchor, compact_right starts at anchor + (holeW/2 + margin) = 645 px.
        val holePlusMarginHalfPx = (revylCutoutRightPx - revylCutoutLeftPx) / 2f + DeadZoneGeometry.REQUIRED_MARGIN_DP * revylDensity
        val compactRightLeftPx = primaryCenterDp * revylDensity + holePlusMarginHalfPx
        assertTrue(
            "compact_right left edge ($compactRightLeftPx px) must be >= exclusion right ($revylExclusionRightPx px)",
            compactRightLeftPx >= revylExclusionRightPx - 0.01f
        )

        // Row right edge stays strictly inside 76 dp clearance line (880.5 px).
        val revylMaxRightPx = (revylScreenDp - effectiveClearanceDp) * revylDensity
        val revylRowRightPx = rowRightDp * revylDensity
        assertTrue(
            "SPLIT row right edge ($revylRowRightPx px) must be <= $revylMaxRightPx px",
            revylRowRightPx <= revylMaxRightPx
        )

        // Whole-word alert title still fits in the wing outside the exclusion rect.
        val wingDp = (revylLayout.clampedPrimaryWidthDp / 2f) - (holePlusMarginHalfPx / revylDensity)
        val shortSaved = resolveCompactAlertTitle("Saved to Shelf", wingDp - 8f)
        assertFalse("Must never return an ellipsised fragment: $shortSaved", shortSaved.contains("…"))
        assertTrue("Expected whole word 'Saved' or 'Alert', got $shortSaved", shortSaved == "Saved" || shortSaved == "Alert")

        // Verify once-per-episode DeadZoneGuard rate-limiter (§1f.2).
        val guardState = DeadZoneGuardState()
        val errors = mutableListOf<String>()
        val cleared = mutableListOf<String>()
        repeat(48) {
            evaluateDeadZoneGuardEpisode(
                guardState = guardState,
                label = "compact_right",
                hit = true,
                boundsText = "Rect(585,0,700,100)",
                cutoutText = "Rect(459,0,645,157)",
                logError = { errors.add(it) },
                logCleared = { cleared.add(it) }
            )
        }
        assertEquals("48 consecutive hit frames must log ERROR exactly once", 1, errors.size)
        assertEquals(0, cleared.size)

        evaluateDeadZoneGuardEpisode(
            guardState = guardState,
            label = "compact_right",
            hit = false,
            boundsText = "Rect(645,0,760,100)",
            cutoutText = "Rect(459,0,645,157)",
            logError = { errors.add(it) },
            logCleared = { cleared.add(it) }
        )
        assertEquals("Ending episode must emit one cleared line", 1, cleared.size)
        assertTrue(cleared.first().contains("frames=48"))
    }

    /**
     * FAILS on base ee5bbfa: `shouldRequestLiveBackdropConsent` required `!liveBackdropConsentAsked`
     * with no process-death recovery disjunct, so it returned false forever after the first grant.
     */
    @Test
    fun `followUp18Dot8_10 live session re-prompts after process death when session was active`() {
        val idle = IslandState(mode = IslandMode.IDLE)

        // Granted previously, session was active at process death -> MUST re-prompt once.
        val afterProcessDeath = IslandSettings(
            pillStyle = PillStyle.LIQUID_GLASS,
            solidFallback = false,
            liveBackdropConsentAsked = true,
            liveBackdropDeclined = false,
            liveBackdropSessionWasActive = true
        )
        assertTrue(
            "Must re-prompt after process death when a live session was active",
            MediaProjectionCaptureService.shouldRequestLiveBackdropConsent(
                state = idle,
                settings = afterProcessDeath,
                isSessionActive = false
            )
        )

        // User explicitly declined -> NEVER re-prompt even if flag were set.
        assertFalse(
            "Decline must NEVER re-prompt",
            MediaProjectionCaptureService.shouldRequestLiveBackdropConsent(
                state = idle,
                settings = afterProcessDeath.copy(liveBackdropDeclined = true),
                isSessionActive = false
            )
        )

        // Clean stop cleared liveBackdropSessionWasActive -> do NOT re-prompt.
        assertFalse(
            "Clean stop must NOT re-prompt",
            MediaProjectionCaptureService.shouldRequestLiveBackdropConsent(
                state = idle,
                settings = afterProcessDeath.copy(liveBackdropSessionWasActive = false),
                isSessionActive = false
            )
        )

        // Already active session -> do NOT re-prompt.
        assertFalse(
            MediaProjectionCaptureService.shouldRequestLiveBackdropConsent(
                state = idle,
                settings = afterProcessDeath,
                isSessionActive = true
            )
        )
    }

    /**
     * PINNING / REGRESSION GUARD — **PASSES on base ee5bbfa** (included intentionally per §2).
     * Verifies the snap forced-pass grace exemption (§1c.2) does NOT leak into the loop's idle
     * capture path (`bypassPostCloseGrace` defaults to `false`).
     */
    @Test
    fun `followUp18Dot8_11 loop idle capture still respects post-close grace window`() {
        runBlocking {
        var nowMs = 90_000L
        val mgr = LiveBackdropManager(clockMs = { nowMs })
        mgr.onProjectionSessionStarted()
        mgr.onPanelClosed()
        nowMs += 200L // inside 1,500 ms post-close grace

        var overlayHiddenCalled = false
        var blockRan = false
        val duringGrace = mgr.runGuardedCapturePassOrNull(
            setOverlayHidden = { overlayHiddenCalled = true }
        ) {
            blockRan = true
            "frame"
        }
        assertNull("Loop idle capture must return null during post-close grace", duringGrace)
        assertFalse("Overlay must NOT be hidden during post-close grace for loop idle capture", overlayHiddenCalled)
        assertFalse("Capture block must NOT run during post-close grace", blockRan)

        // Once grace expires (>= 1,500 ms), idle capture proceeds normally.
        nowMs += LiveBackdropManager.POST_CLOSE_CAPTURE_GRACE_MS
        val afterGrace = mgr.runGuardedCapturePassOrNull(
            setOverlayHidden = { overlayHiddenCalled = true }
        ) {
            blockRan = true
            "frame"
        }
        assertEquals("frame", afterGrace)
        assertTrue(overlayHiddenCalled)
        assertTrue(blockRan)
        }
    }
}
