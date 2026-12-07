package com.example

import android.os.Build
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.width
import androidx.test.core.app.ApplicationProvider
import com.example.island.AlertKind
import com.example.island.COMPACT_TIMER_DIGIT_FADE_IN_MS
import com.example.island.COMPACT_TIMER_DIGIT_FADE_OUT_MS
import com.example.island.CompactPillView
import com.example.island.DeadZoneGeometry
import com.example.island.DwellPauseReason
import com.example.island.IslandActivity
import com.example.island.IslandController
import com.example.island.IslandMode
import com.example.island.IslandState
import com.example.island.LineExpandedPillView
import com.example.island.MediumPillView
import com.example.island.OverlayWindowHost
import com.example.island.formatMediumLiveClock
import com.example.media.MediaUiState
import com.example.setup.TimerTabScreen
import com.example.setup.resolveSelectedTimerPresetMinutes
import com.example.system.IslandSettings
import com.example.system.TimerUiState
import com.example.system.WhenIdleMode
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.TIRAMISU])
class Round7FollowUp14FeatureTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun mainSourceFile(relPath: String): File {
        val candidates = listOf(
            File("src/main/$relPath"),
            File("app/src/main/$relPath")
        )
        return candidates.first { it.exists() }
    }

    @Test
    fun `followUp14_1 medium header badge clock ticks forward after 75s while panel stays open`() {
        val app = ApplicationProvider.getApplicationContext<DynamicIslandApp>()
        val baseMinuteMs = 1_700_000_100_000L - (1_700_000_100_000L % 60_000L)
        var fakeNowMs = baseMinuteMs
        val expectedInitial = formatMediumLiveClock(baseMinuteMs)
        val expectedNext = formatMediumLiveClock(baseMinuteMs + 75_000L)
        assertNotEquals("Test minutes must differ", expectedInitial, expectedNext)

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            MediumPillView(
                app = app,
                state = IslandState(mode = IslandMode.MEDIUM, batteryLevelPercent = 72),
                settings = IslandSettings(),
                accentColor = Color(0xFF0A84FF),
                clockNowProvider = { fakeNowMs }
            )
        }
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithTag("medium_header_badge_label", useUnmergedTree = true).assertTextEquals(expectedInitial)

        // Advance wall clock by 75s and Compose clock across multiple 20s ticks without re-opening MEDIUM
        fakeNowMs = baseMinuteMs + 75_000L
        composeRule.mainClock.advanceTimeBy(75_000L)
        composeRule.mainClock.advanceTimeByFrame()
        composeRule.onNodeWithTag("medium_header_badge_label", useUnmergedTree = true).assertTextEquals(expectedNext)
    }

    @Test
    fun `followUp14_2 overlay window bounds resize to custom pillLengthDp at 140 240 and Auto`() {
        val density = 2.75f
        val screenWidthDp = 393f
        val zone = DeadZoneGeometry.fromSyntheticHole(
            holeWidthDp = 27f,
            holeHeightDp = 34f,
            screenWidthDp = screenWidthDp,
            density = density
        )
        val timerState = IslandState(
            mode = IslandMode.COMPACT,
            activityQueue = listOf(
                IslandActivity.Timer(
                    id = "t1",
                    label = "Timer",
                    remainingMs = 960_000L,
                    totalMs = 1_200_000L,
                    isRunning = true
                )
            )
        )

        val rect140 = OverlayWindowHost.computeFallbackTouchBoundsPx(
            state = timerState,
            settings = IslandSettings(pillLengthDp = 140f),
            zone = zone
        )
        val rect240 = OverlayWindowHost.computeFallbackTouchBoundsPx(
            state = timerState,
            settings = IslandSettings(pillLengthDp = 240f),
            zone = zone
        )
        val rectAuto = OverlayWindowHost.computeFallbackTouchBoundsPx(
            state = timerState,
            settings = IslandSettings(pillLengthDp = 0f),
            zone = zone
        )
        val baseWidthDp = DeadZoneGeometry.compactLineMetrics(
            holeWidthDp = 27f,
            holeHeightDp = 34f,
            isLandscape = false,
            slotWidthDp = IslandSettings().pillSizePreset.slotWidthDp
        ).totalWidthDp

        assertTrue("140dp setting should yield ~140dp window", abs(rect140.width() / density - 140f) <= 2f)
        assertTrue("240dp setting should yield ~240dp window", abs(rect240.width() / density - 240f) <= 2f)
        assertTrue("Auto should match base width", abs(rectAuto.width() / density - baseWidthDp) <= 2f)
        assertTrue("240dp window must be noticeably wider than 140dp window", rect240.width() > rect140.width() + 200)

        // Also verify IDLE info pill window resizes
        val idleInfoState = IslandState(mode = IslandMode.IDLE)
        val idle240 = OverlayWindowHost.computeFallbackTouchBoundsPx(
            state = idleInfoState,
            settings = IslandSettings(whenIdleMode = WhenIdleMode.INFO_PILL, pillLengthDp = 240f),
            zone = zone
        )
        assertTrue("IDLE info pill should honor 240dp length", abs(idle240.width() / density - 240f) <= 2f)
    }

    @Test
    fun `followUp14_3 CompactPillView drawn width matches custom pillLengthDp at 140 240 and Auto`() {
        val zone = DeadZoneGeometry.fromSyntheticHole(
            holeWidthDp = 27f,
            holeHeightDp = 34f,
            screenWidthDp = 393f,
            density = 2.75f
        )
        val timerActivity = IslandActivity.Timer(
            id = "t1",
            label = "Timer",
            remainingMs = 600_000L,
            totalMs = 900_000L,
            isRunning = true
        )
        val state = IslandState(mode = IslandMode.COMPACT, activityQueue = listOf(timerActivity))

        val settingsState = androidx.compose.runtime.mutableStateOf(IslandSettings(pillLengthDp = 140f))
        composeRule.setContent {
            CompactPillView(
                state = state,
                settings = settingsState.value,
                exclusionZone = zone,
                accentColor = Color(0xFF0A84FF)
            )
        }
        composeRule.waitForIdle()
        val w140 = composeRule.onNodeWithTag("compact_pill_portrait").getUnclippedBoundsInRoot().width.value
        assertTrue("Expected ~140dp, got $w140", abs(w140 - 140f) <= 2f)

        settingsState.value = IslandSettings(pillLengthDp = 240f)
        composeRule.waitForIdle()
        val w240 = composeRule.onNodeWithTag("compact_pill_portrait").getUnclippedBoundsInRoot().width.value
        assertTrue("Expected ~240dp, got $w240", abs(w240 - 240f) <= 2f)

        settingsState.value = IslandSettings(pillLengthDp = 0f)
        composeRule.waitForIdle()
        val baseWidthDp = DeadZoneGeometry.compactLineMetrics(
            holeWidthDp = 27f,
            holeHeightDp = 34f,
            isLandscape = false,
            slotWidthDp = IslandSettings().pillSizePreset.slotWidthDp
        ).totalWidthDp
        val wAuto = composeRule.onNodeWithTag("compact_pill_portrait").getUnclippedBoundsInRoot().width.value
        assertTrue("Expected base ~$baseWidthDp dp, got $wAuto", abs(wAuto - baseWidthDp) <= 2f)
    }

    @Test
    fun `followUp14_4 LineExpandedPillView Timer renders full MM SS without ellipsis on wide 60dp cutout`() {
        val app = ApplicationProvider.getApplicationContext<DynamicIslandApp>()
        val wideZone = DeadZoneGeometry.fromSyntheticHole(
            holeWidthDp = 60f,
            holeHeightDp = 34f,
            screenWidthDp = 393f,
            density = 2.75f
        )
        val timerActivity = IslandActivity.Timer(
            id = "t_wide",
            label = "Timer",
            remainingMs = (16 * 60 + 42) * 1000L,
            totalMs = 1_800_000L,
            isRunning = true
        )
        composeRule.setContent {
            LineExpandedPillView(
                app = app,
                state = IslandState(mode = IslandMode.LINE, activityQueue = listOf(timerActivity)),
                settings = IslandSettings(cutoutWidthDp = 60f),
                exclusionZone = wideZone,
                accentColor = Color(0xFF0A84FF),
                musicAccent = Color(0xFF0A84FF),
                mediaState = MediaUiState(),
                timerState = TimerUiState(
                    label = "Timer",
                    remainingMs = (16 * 60 + 42) * 1000L,
                    totalMs = 1_800_000L,
                    isRunning = true,
                    isActive = true
                ),
                onRequestHaptic = {}
            )
        }
        composeRule.waitForIdle()
        val node = composeRule.onNodeWithTag("line_timer_countdown")
        node.assertTextEquals("16:42")
        val widthDp = node.getUnclippedBoundsInRoot().width.value
        assertTrue("LINE timer countdown slot must reserve >= 40dp (got $widthDp dp)", widthDp >= 40f)

        val src = mainSourceFile("java/com/example/island/IslandOverlayRoot.kt").readText()
        val lineTimerStart = src.indexOf("val lineTimerText = TimerEngine.formatDuration")
        assertTrue(lineTimerStart >= 0)
        val lineTimerEnd = src.indexOf("is IslandActivity.NotificationPreview", lineTimerStart)
            .takeIf { it > lineTimerStart } ?: (lineTimerStart + 1500).coerceAtMost(src.length)
        val block = src.substring(lineTimerStart, lineTimerEnd)
        assertTrue("LINE timer Text must use Modifier.weight(1f)", block.contains(".weight(1f)"))
        assertFalse("LINE timer Text must not use TextOverflow.Ellipsis", block.contains("TextOverflow.Ellipsis"))
    }

    @Test
    fun `followUp14_5 CompactPillView Timer has no Ellipsis overflow and renders full MM SS up to 60dp hole`() {
        val wideZone = DeadZoneGeometry.fromSyntheticHole(
            holeWidthDp = 60f,
            holeHeightDp = 34f,
            screenWidthDp = 393f,
            density = 2.75f
        )
        val timerActivity = IslandActivity.Timer(
            id = "t_compact_wide",
            label = "Timer",
            remainingMs = (18 * 60 + 27) * 1000L,
            totalMs = 1_800_000L,
            isRunning = true
        )
        composeRule.setContent {
            CompactPillView(
                state = IslandState(mode = IslandMode.COMPACT, activityQueue = listOf(timerActivity)),
                settings = IslandSettings(cutoutWidthDp = 60f),
                exclusionZone = wideZone,
                accentColor = Color(0xFF0A84FF)
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("compact_timer_countdown").assertTextEquals("18:27")
        composeRule.onNodeWithText("18:27").assertExists()

        val src = mainSourceFile("java/com/example/island/IslandOverlayRoot.kt").readText()
        val start = src.indexOf("label = \"timer_compact_digits\"")
        assertTrue(start >= 0)
        val block = src.substring(start, (start + 700).coerceAtMost(src.length))
        assertFalse("COMPACT timer countdown must not use TextOverflow.Ellipsis", block.contains("TextOverflow.Ellipsis"))
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `followUp14_6 dwell timer removes first alert when second alert arrives 500ms later`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val controller = IslandController(
            dispatcher = dispatcher,
            elapsedTimeProvider = { testScheduler.currentTime }
        )
        val alertA = IslandActivity.Alert(id = "alert_a", kind = AlertKind.VAULT_EXPIRING, title = "Snap A expired", subtitle = "Open Shelf Trash")
        val alertB = IslandActivity.Alert(id = "alert_b", kind = AlertKind.VAULT_EXPIRING, title = "Snap B expired", subtitle = "Open Shelf Trash")

        controller.upsertActivity(alertA, autoShowCompact = true, autoDismissMs = 2_000L)
        advanceTimeBy(500L)
        runCurrent()
        controller.upsertActivity(alertB, autoShowCompact = true, autoDismissMs = 2_000L)
        assertEquals(IslandMode.SPLIT, controller.state.value.mode)

        // Advance past both 2s dwells (total 3000ms)
        advanceTimeBy(2_500L)
        runCurrent()
        assertFalse(
            "Alert A must be removed and never leaked when alert B arrives",
            controller.state.value.activityQueue.any { it.id == "alert_a" }
        )
        assertFalse(
            "Alert B must also expire on schedule",
            controller.state.value.activityQueue.any { it.id == "alert_b" }
        )
        assertEquals(IslandMode.IDLE, controller.state.value.mode)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `followUp14_7 dwell timer removes both alerts upserted while panel was open after close`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val controller = IslandController(
            dispatcher = dispatcher,
            elapsedTimeProvider = { testScheduler.currentTime }
        )
        // Open panel -> pauses dwell
        controller.expand()
        assertEquals(IslandMode.EXPANDED, controller.state.value.mode)

        val alertA = IslandActivity.Alert(id = "paused_a", kind = AlertKind.VAULT_EXPIRING, title = "Expired A", subtitle = "Open Shelf Trash")
        val alertB = IslandActivity.Alert(id = "paused_b", kind = AlertKind.VAULT_EXPIRING, title = "Expired B", subtitle = "Open Shelf Trash")
        controller.upsertActivity(alertA, autoShowCompact = true, autoDismissMs = 2_000L)
        advanceTimeBy(300L)
        controller.upsertActivity(alertB, autoShowCompact = true, autoDismissMs = 2_000L)

        // Still present while paused
        advanceTimeBy(5_000L)
        runCurrent()
        assertTrue(controller.state.value.activityQueue.any { it.id == "paused_a" })
        assertTrue(controller.state.value.activityQueue.any { it.id == "paused_b" })

        // Close panel -> resumes BOTH paused alerts
        controller.collapse()
        controller.setDwellPaused(DwellPauseReason.EXPANDED, false)
        advanceTimeBy(2_500L)
        runCurrent()

        assertFalse("Paused alert A must disappear <= 2s after panel closes", controller.state.value.activityQueue.any { it.id == "paused_a" })
        assertFalse("Paused alert B must disappear <= 2s after panel closes", controller.state.value.activityQueue.any { it.id == "paused_b" })
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `followUp14_8 per activity dwell tracking keeps first alert scheduled when second upserts`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val controller = IslandController(
            dispatcher = dispatcher,
            elapsedTimeProvider = { testScheduler.currentTime }
        )
        val alertA = IslandActivity.Alert(id = "track_a", kind = AlertKind.VAULT_EXPIRING, title = "A", subtitle = "Sub A")
        val alertB = IslandActivity.Alert(id = "track_b", kind = AlertKind.VAULT_EXPIRING, title = "B", subtitle = "Sub B")

        controller.upsertActivity(alertA, autoShowCompact = true, autoDismissMs = 2_000L)
        assertTrue(controller.hasScheduledDwellRemoval("track_a"))

        controller.upsertActivity(alertB, autoShowCompact = true, autoDismissMs = 2_000L)
        assertTrue("Second upsert must not cancel first alert tracking", controller.hasScheduledDwellRemoval("track_a"))
        assertTrue(controller.hasScheduledDwellRemoval("track_b"))
    }

    @Test
    fun `followUp14_9 compact timer rollover transition is fade only and total duration at most 80ms`() {
        assertTrue(
            "Total compact timer fade duration must be <= 80ms",
            COMPACT_TIMER_DIGIT_FADE_IN_MS + COMPACT_TIMER_DIGIT_FADE_OUT_MS <= 80
        )
        val src = mainSourceFile("java/com/example/island/IslandOverlayRoot.kt").readText()
        val labelIdx = src.indexOf("label = \"timer_compact_digits\"")
        assertTrue(labelIdx >= 0)
        val specBlock = src.substring((labelIdx - 320).coerceAtLeast(0), labelIdx)
        assertFalse("Must not use slideInVertically overlap", specBlock.contains("slideInVertically"))
        assertFalse("Must not use slideOutVertically overlap", specBlock.contains("slideOutVertically"))
    }

    @Test
    fun `followUp14_10 live timer pill tap from COMPACT and SPLIT opens MEDIUM on first tap`() {
        val controller = IslandController()
        val timer = IslandActivity.Timer(
            id = "live_timer",
            label = "Focus",
            remainingMs = 300_000L,
            totalMs = 600_000L,
            isRunning = true
        )
        controller.upsertActivity(timer, autoShowCompact = true)
        assertEquals(IslandMode.COMPACT, controller.state.value.mode)

        // First tap on COMPACT + Timer -> MEDIUM; second tap -> EXPANDED
        controller.openFromPill(twoStageOpen = true)
        assertEquals(IslandMode.MEDIUM, controller.state.value.mode)
        controller.openFromPill(twoStageOpen = true)
        assertEquals(IslandMode.EXPANDED, controller.state.value.mode)

        // Now set up SPLIT with Timer as primary
        controller.collapse()
        val alert = IslandActivity.Alert(id = "saved_snap", kind = AlertKind.VAULT_EXPIRING, title = "Saved to Shelf", subtitle = "Tap to view")
        controller.upsertActivity(alert, autoShowCompact = true)
        assertEquals(IslandMode.SPLIT, controller.state.value.mode)
        // Swap so Timer is primary in SPLIT
        controller.swapPrimaryAndSecondary()
        assertTrue(controller.state.value.primaryActivity is IslandActivity.Timer)

        controller.openFromPill(twoStageOpen = true)
        assertEquals(IslandMode.MEDIUM, controller.state.value.mode)
    }

    @Test
    fun `followUp14_11 TimerTabScreen preset chip highlight tracks TimerEngine duration`() {
        val app = ApplicationProvider.getApplicationContext<DynamicIslandApp>()
        app.timerEngine.setPickerDuration(0, 30, 0)
        assertEquals(30, resolveSelectedTimerPresetMinutes(app.timerEngine.state.value))

        composeRule.setContent {
            TimerTabScreen(app = app)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("timer_preset_30m").assertIsSelected()
        composeRule.onNodeWithTag("timer_preset_5m").assertIsNotSelected()
    }
}
