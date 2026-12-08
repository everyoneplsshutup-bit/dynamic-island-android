package com.example

import android.content.Context
import android.os.Build
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.island.AlertKind
import com.example.island.CompactPillView
import com.example.island.DeadZoneGeometry
import com.example.island.IslandActivity
import com.example.island.IslandController
import com.example.island.IslandMode
import com.example.island.IslandState
import com.example.island.MEDIUM_CLOCK_TICK_MS
import com.example.island.NotificationActionItem
import com.example.island.STAGE_RETURN_TO_PILL_DELAY_MS
import com.example.island.computeConstrainedSplitLayout
import com.example.island.formatMediumLiveClock
import com.example.island.resolveLineTabTitle
import com.example.notes.computeVisibleIslandTasks
import com.example.notifications.LocalTaskEntity
import com.example.notifications.SpamEvaluationInput
import com.example.notifications.SpamSuppressionEngine
import com.example.notifications.TaskConstants
import com.example.ocr.initialOcrCycleTier
import com.example.setup.resolveLiveBendStatusText
import com.example.system.IslandSettings
import com.example.system.PillStyle
import com.example.system.TimerEngine
import com.example.system.TimerUiState
import com.example.ui.theme.LiveBackdropManager
import com.example.ui.theme.MotionTokens
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.TIRAMISU])
class Round7FollowUp13FeatureTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun mainSourceFile(relativePath: String): File {
        val candidates = listOf(
            File("src/main/$relativePath"),
            File("app/src/main/$relativePath")
        )
        return candidates.first { it.exists() }
    }

    private fun mainSourceRoot(): File {
        val candidates = listOf(
            File("src/main/java/com/example"),
            File("app/src/main/java/com/example")
        )
        return candidates.first { it.exists() }
    }

    @Test
    fun `followUp13_1 dark split metaball applies only to background shell never text and constrains bubble inside side clearance`() {
        val overlaySrc = mainSourceFile("java/com/example/island/IslandOverlayRoot.kt").readText()
        // Metaball RenderEffect must live strictly on split_metaball_shell_layer, NOT on split_content_layer
        assertTrue(overlaySrc.contains("testTag(\"split_metaball_shell_layer\")"))
        assertTrue(overlaySrc.contains("testTag(\"split_content_layer\")"))
        val shellIdx = overlaySrc.indexOf("split_metaball_shell_layer")
        val contentIdx = overlaySrc.indexOf("split_content_layer")
        assertTrue("Shell layer must precede foreground content layer", shellIdx in 1 until contentIdx)
        val contentSection = overlaySrc.substring(contentIdx, (contentIdx + 600).coerceAtMost(overlaySrc.length))
        assertFalse("Foreground content layer must NEVER apply metaballParentLayer", contentSection.contains("metaballParentLayer"))

        // Companion bubble + pill must stay inside STATUS_BAR_SIDE_CLEARANCE_DP (74dp per side) on 393dp screen
        val layout = computeConstrainedSplitLayout(screenWidthDp = 393f, primaryWidthDp = 220f, showCompanion = true)
        val totalSpan = layout.clampedPrimaryWidthDp + layout.gapDp + layout.companionSizeDp
        assertTrue(
            "SPLIT span ($totalSpan dp) must fit within 393 - 2*74 = 245dp",
            totalSpan <= 393f - 2f * DeadZoneGeometry.STATUS_BAR_SIDE_CLEARANCE_DP + 0.1f
        )
    }

    @Test
    fun `followUp13_2 medium live home clock uses ticking key and advances after 75s`() {
        val overlaySrc = mainSourceFile("java/com/example/island/IslandOverlayRoot.kt").readText()
        assertFalse(
            "liveHomeNowMs must not be frozen in keyless remember { System.currentTimeMillis() }",
            overlaySrc.contains("val liveHomeNowMs = remember { System.currentTimeMillis() }")
        )
        assertTrue(overlaySrc.contains("delay(MEDIUM_CLOCK_TICK_MS)"))
        assertTrue(MEDIUM_CLOCK_TICK_MS in 10_000L..30_000L)

        // Advance clock by 75s across a minute boundary (12:55:00 -> 12:56:15)
        val t0 = 1_700_000_100_000L // aligned base
        val minuteStart = t0 - (t0 % 60_000L)
        val before = formatMediumLiveClock(minuteStart)
        val after = formatMediumLiveClock(minuteStart + 75_000L)
        assertNotEquals("Clock must change after 75s advance", before, after)
    }

    @Test
    fun `followUp13_3 pre morph capture routes through runGuardedCapturePassOrNull and never publishes unguarded capturedWhileIdle true`() {
        val src = mainSourceFile("java/com/example/ocr/MediaProjectionCaptureService.kt").readText()
        val start = src.indexOf("registerPreMorphCaptureHandler")
        assertTrue(start >= 0)
        val end = src.indexOf("liveBackdropJob?.cancel()", start).takeIf { it > start } ?: (start + 2500).coerceAtMost(src.length)
        val block = src.substring(start, end)
        val helperStart = src.indexOf("private suspend fun acquireAndPublishLiveFrame(")
        val helperBlock = if (block.contains("acquireAndPublishLiveFrame(") && helperStart >= 0) {
            val helperEnd = src.indexOf("private fun startLiveBackdropCapture(", helperStart)
            src.substring(helperStart, helperEnd)
        } else {
            block
        }
        assertTrue(
            "Pre-morph capture handler must call runGuardedCapturePassOrNull (directly or via shared acquireAndPublishLiveFrame)",
            helperBlock.contains("runGuardedCapturePassOrNull")
        )
        assertFalse(
            "Pre-morph capture must never hardcode capturedWhileIdle = true",
            block.contains("capturedWhileIdle = true") || helperBlock.contains("capturedWhileIdle = true")
        )
        assertTrue(helperBlock.contains("capturedWhileIdle = stillIdle"))
    }

    @Test
    fun `followUp13_4 island active timer views render all four boost chips wired to addTime`() {
        val deltas = mutableListOf<Long>()
        val activeState = TimerUiState(
            label = "Timer",
            totalMs = 120_000L,
            remainingMs = 90_000L,
            isRunning = true,
            isActive = true
        )
        composeRule.setContent {
            com.example.system.ActiveTimerRingView(
                state = activeState,
                accentColor = Color(0xFFFF9F0A),
                useGlass = true,
                onPause = {},
                onResume = {},
                onCancel = {},
                onAddTime = { deltas.add(it) }
            )
        }
        composeRule.waitForIdle()
        listOf("30s" to 30_000L, "1m" to 60_000L, "5m" to 300_000L, "10m" to 600_000L).forEach { (suffix, expectedMs) ->
            composeRule.onNodeWithTag("timer_boost_$suffix").assertIsDisplayed().performClick()
            assertTrue(deltas.contains(expectedMs))
        }

        // Verify MEDIUM timer hero in IslandOverlayRoot also mounts TimerBoostChipRow
        val overlaySrc = mainSourceFile("java/com/example/island/IslandOverlayRoot.kt").readText()
        assertTrue(overlaySrc.contains("TimerBoostChipRow("))
    }

    @Test
    fun `followUp13_5 live bend status text reflects active session consent even before first bitmap`() {
        val text = resolveLiveBendStatusText(
            pillStyle = PillStyle.LIQUID_GLASS,
            solidFallback = false,
            isSessionActive = true,
            hasBitmap = false,
            fallbackReason = null
        )
        assertFalse(
            "Active session without frame yet must NOT ask user to grant screen capture, got: $text",
            text.contains("grant screen capture", ignoreCase = true)
        )
        val noConsentText = resolveLiveBendStatusText(
            pillStyle = PillStyle.LIQUID_GLASS,
            solidFallback = false,
            isSessionActive = false,
            hasBitmap = false,
            fallbackReason = null
        )
        assertTrue(noConsentText.contains("grant screen capture", ignoreCase = true))
    }

    @Test
    fun `followUp13_6 narrow line slot hides title instead of truncating to fragment like Ale`() {
        assertNull(resolveLineTabTitle("Alerts", availableSideWidthDp = 56f))
        assertNull(resolveLineTabTitle("Search", availableSideWidthDp = 62f))
        assertEquals("Alerts", resolveLineTabTitle("Alerts", availableSideWidthDp = 96f))
    }

    @Test
    fun `followUp13_7 clearInboxWithUndo collapses immediately and undo restores items and reopens panel`() {
        val controller = IslandController()
        controller.upsertActivity(
            IslandActivity.Alert(id = "a1", kind = AlertKind.GENERAL, title = "Note", subtitle = "Body"),
            autoShowCompact = true
        )
        controller.expand()
        assertEquals(IslandMode.EXPANDED, controller.state.value.mode)

        controller.clearInboxWithUndo()
        assertEquals(IslandMode.IDLE, controller.state.value.mode)
        assertTrue(controller.state.value.alertsHistory.isEmpty())

        controller.undoInboxClear()
        assertEquals(IslandMode.EXPANDED, controller.state.value.mode)
        assertEquals(1, controller.state.value.alertsHistory.size)

        // When a live Timer remains, Clear all collapses to COMPACT
        controller.upsertActivity(
            IslandActivity.Timer(id = "t1", label = "Timer", remainingMs = 60_000L, totalMs = 60_000L, isRunning = true),
            autoShowCompact = true
        )
        controller.upsertActivity(
            IslandActivity.Alert(id = "a2", kind = AlertKind.GENERAL, title = "Ping", subtitle = "Now"),
            autoShowCompact = true
        )
        controller.expand()
        controller.clearInboxWithUndo()
        assertEquals(IslandMode.COMPACT, controller.state.value.mode)
    }

    @Test
    fun `followUp13_8 dead LiveBackdropCapturer removed and adaptive downscale wired in production`() {
        val root = mainSourceRoot()
        val ktFiles = root.walkTopDown().filter { it.isFile && it.extension == "kt" }.toList()
        assertTrue(
            "LiveBackdropCapturer.kt must be deleted",
            ktFiles.none { it.name == "LiveBackdropCapturer.kt" }
        )
        assertTrue(
            "No reference to LiveBackdropCapturer may remain in app/src/main",
            ktFiles.none { it.readText().contains("LiveBackdropCapturer") }
        )
        val serviceSrc = mainSourceFile("java/com/example/ocr/MediaProjectionCaptureService.kt").readText()
        assertTrue(serviceSrc.contains("resolveAdaptiveDownscaleFactor("))
        assertTrue(serviceSrc.contains("lastFrameCopyDurationMs"))
        assertEquals(1.5f, LiveBackdropManager.resolveAdaptiveDownscaleFactor(40L), 0.001f)
    }

    @Test
    fun `followUp13_9 two deleted CameraDeadZoneTest tests are restored`() {
        val testMethods = CameraDeadZoneTest::class.java.declaredMethods.map { it.name }
        assertTrue(testMethods.any { it.contains("idle pill tap expands to medium view") })
        assertTrue(testMethods.any { it.contains("shared transition scope music_hero_album_art") })
    }

    @Test
    fun `followUp13_10 stage swap delay waits until close morph settles 450 to 550ms`() {
        assertTrue(
            "STAGE_RETURN_TO_PILL_DELAY_MS must be in 450..550ms, got $STAGE_RETURN_TO_PILL_DELAY_MS",
            STAGE_RETURN_TO_PILL_DELAY_MS in 450..550
        )
    }

    @Test
    fun `followUp13_11 tasks done row remains visible for data driven 650ms fade when completed externally`() {
        assertEquals(650L, TaskConstants.DONE_FADE_RETENTION_MS)
        val t1 = LocalTaskEntity(id = "t1", title = "Buy milk", isDone = true, createdAt = 100L, sortOrder = 0)
        val t2 = LocalTaskEntity(id = "t2", title = "Call mom", isDone = false, createdAt = 200L, sortOrder = 1)
        val duringFade = computeVisibleIslandTasks(listOf(t1, t2), recentlyCompletedIds = setOf("t1"))
        assertEquals(listOf("t1", "t2"), duringFade.map { it.id })
        val afterFade = computeVisibleIslandTasks(listOf(t1, t2), recentlyCompletedIds = emptySet())
        assertEquals(listOf("t2"), afterFade.map { it.id })
    }

    @Test
    fun `followUp13_12 vault purge worker runs periodic schedule and purges completed tasks`() {
        val workerSrc = mainSourceFile("java/com/example/vault/VaultExpiryWorker.kt").readText()
        val mgrSrc = mainSourceFile("java/com/example/vault/VaultManager.kt").readText()
        val appSrc = mainSourceFile("java/com/example/DynamicIslandApp.kt").readText()
        assertTrue(workerSrc.split("deleteCompletedOlderThan").size - 1 >= 2)
        assertTrue(mgrSrc.contains("enqueueUniquePeriodicWork"))
        assertTrue(appSrc.contains("vaultManager.schedulePeriodicPurgeWork()"))
    }

    @Test
    fun `followUp13_13 controller schedules OTP expiry for queued non primary activity without card composition`() {
        val controller = IslandController()
        // Occupy primary with an active music session
        controller.upsertActivity(
            IslandActivity.Music(
                packageName = "com.unshoo.pixelmusic",
                title = "Track",
                artist = "Artist",
                isPlaying = true,
                positionMs = 15_000L,
                durationMs = 180_000L
            ),
            autoShowCompact = true
        )
        val futureMs = System.currentTimeMillis() + 60_000L
        controller.upsertActivity(
            IslandActivity.NotificationPreview(
                id = "otp_queued_1",
                packageName = "com.bank.app",
                appName = "Bank",
                title = "Code",
                text = "Your code is 482910",
                otpCode = "482910",
                otpExpiresAtMs = futureMs
            ),
            autoShowCompact = false
        )
        assertTrue(
            "Controller must schedule OTP expiry even when card is never composed",
            controller.hasScheduledOtpExpiry("otp_queued_1")
        )
        controller.expireOtp("otp_queued_1")
        assertFalse(controller.hasScheduledOtpExpiry("otp_queued_1"))
    }

    @Test
    fun `followUp13_14 compact pill renders inline approve and deny buttons for approval notifications`() {
        var approved = false
        var denied = false
        val notif = IslandActivity.NotificationPreview(
            id = "n_appr",
            packageName = "com.auth.app",
            appName = "Auth",
            title = "Sign-in request",
            text = "Tap to approve login",
            actions = listOf(
                NotificationActionItem(index = 0, title = "Approve"),
                NotificationActionItem(index = 1, title = "Deny")
            )
        )
        val state = IslandState(mode = IslandMode.COMPACT, activityQueue = listOf(notif))
        composeRule.setContent {
            CompactPillView(
                state = state,
                settings = IslandSettings(),
                accentColor = Color(0xFF0A84FF),
                onApproveAction = { _, _ -> approved = true },
                onDenyAction = { _, _ -> denied = true }
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("line_notif_approve_btn").assertExists().performClick()
        composeRule.onNodeWithTag("line_notif_deny_btn").assertExists().performClick()
        assertTrue(approved)
        assertTrue(denied)
    }

    @Test
    fun `followUp13_15 per app suppression summary is wired and populated after suppressed notifications`() {
        val listenerSrc = mainSourceFile("java/com/example/notifications/IslandNotificationListener.kt").readText()
        assertTrue(listenerSrc.contains("suppressedByAppLastHour()"))

        val engine = SpamSuppressionEngine("com.aistudio.dynamicisland.k7m2px")
        val input = SpamEvaluationInput(
            packageName = "com.noisy.app",
            title = "Promo",
            text = "Buy now",
            category = "promo",
            isOtp = false,
            isAlerting = true
        )
        repeat(6) {
            engine.evaluate(input = input, antiSpamEnabled = true, neverSuppressPackages = emptySet())
        }
        val controller = IslandController()
        controller.updateSuppressedLastHour(
            count = engine.suppressedCountLastHour(),
            perApp = engine.suppressedByAppLastHour()
        )
        assertTrue(controller.state.value.suppressedLastHourCount > 0)
        assertTrue(controller.state.value.suppressedByAppLastHour.isNotEmpty())
    }

    @Test
    fun `followUp13_16 round7OpenSpec has exactly one call site in IslandOverlayRoot`() {
        val overlaySrc = mainSourceFile("java/com/example/island/IslandOverlayRoot.kt").readText()
        val count = Regex("""MotionTokens\.round7OpenSpec\(""").findAll(overlaySrc).count()
        assertEquals("round7OpenSpec should only be called by the EXPANDED open entrance", 1, count)
        assertNotNull(MotionTokens.lineEntranceSpec<Float>())
        assertNotNull(MotionTokens.mediumEntranceSpec<Float>())
        assertNotNull(MotionTokens.musicCompactEntranceSpec<Float>())
        assertNotNull(MotionTokens.fallbackMorphSpec<Float>())
    }

    @Test
    fun `followUp13_17 mainActivity ON_RESUME dispatches refresh off main thread without fresh MainScope`() {
        val src = mainSourceFile("java/com/example/MainActivity.kt").readText()
        val resumeIdx = src.indexOf("Lifecycle.Event.ON_RESUME")
        assertTrue(resumeIdx >= 0)
        val block = src.substring(resumeIdx, (resumeIdx + 450).coerceAtMost(src.length))
        assertFalse("ON_RESUME must not create a fresh MainScope()", block.contains("MainScope()"))
        assertTrue("ON_RESUME must dispatch refreshSystemStates on Dispatchers.IO", block.contains("Dispatchers.IO"))
        assertTrue(block.contains("lifecycleScope.launch"))
    }

    @Test
    fun `followUp13_18 deadZoneGeometry measureLive caches unchanged rotation cutout and settings`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val settings = IslandSettings()
        DeadZoneGeometry.invalidateMeasureCache()
        val before = DeadZoneGeometry.liveMeasureComputeCount
        DeadZoneGeometry.measureLive(context, settings)
        val afterFirst = DeadZoneGeometry.liveMeasureComputeCount
        assertEquals(before + 1, afterFirst)

        repeat(5) {
            DeadZoneGeometry.measureLive(context, settings)
        }
        assertEquals("Repeated calls with unchanged config must hit cache", afterFirst, DeadZoneGeometry.liveMeasureComputeCount)

        // Changing cutout calibration invalidates cache and recomputes once
        DeadZoneGeometry.measureLive(context, settings.copy(cutoutWidthDp = settings.cutoutWidthDp + 4f))
        assertEquals(afterFirst + 1, DeadZoneGeometry.liveMeasureComputeCount)
    }

    @Test
    fun `followUp13_19 islandService attach does not post unsolicited Dynamic Island Active welcome alert`() {
        val src = mainSourceFile("java/com/example/island/IslandService.kt").readText()
        assertFalse(
            "IslandService must not post unsolicited 'Dynamic Island Active' alert",
            src.contains("Dynamic Island Active")
        )
    }

    @Test
    fun `followUp13_20 ocr single block edge case stays at tier 2 so first tap never shrinks to word`() {
        // Single-paragraph text where block spans all tokens (0..9 of 10)
        val tier = initialOcrCycleTier(startIdx = 0, endIdx = 9, totalTokens = 10)
        assertEquals(2, tier)
        val nextTierAfterFirstTap = (tier + 1) % 4
        assertEquals("First tap must advance to All (3), never shrink to word (0)", 3, nextTierAfterFirstTap)
    }

    @Test
    fun `followUp13_21 tapping live alert compact pill opens MEDIUM directly on first tap`() {
        val controller = IslandController()
        controller.upsertActivity(
            IslandActivity.Alert(id = "al_live", kind = AlertKind.GENERAL, title = "Shelf", subtitle = "1 item"),
            autoShowCompact = true
        )
        assertEquals(IslandMode.COMPACT, controller.state.value.mode)

        // First tap opens MEDIUM (two-stage rule), second tap opens EXPANDED
        controller.openFromPill(twoStageOpen = true)
        assertEquals(IslandMode.MEDIUM, controller.state.value.mode)
        controller.openFromPill(twoStageOpen = true)
        assertEquals(IslandMode.EXPANDED, controller.state.value.mode)
    }
}
