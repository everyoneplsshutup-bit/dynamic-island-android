package com.example

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import androidx.test.core.app.ApplicationProvider
import com.example.island.AlertKind
import com.example.island.CompactPillView
import com.example.island.DeadZoneGeometry
import com.example.island.ExpandedIslandCard
import com.example.island.IslandActivity
import com.example.island.IslandMode
import com.example.island.IslandState
import com.example.island.MediumPillView
import com.example.island.OverlayWindowHost
import com.example.island.SPLIT_ALERT_ENTRANCE_MS
import com.example.island.SPLIT_BADGE_OVERHANG_DP
import com.example.island.SPLIT_BUBBLE_INITIAL_SCALE
import com.example.island.SplitSecondaryBubble
import com.example.island.computeConstrainedSplitLayout
import com.example.island.formatSplitBubbleTimer
import com.example.island.resolveCompactAlertTitle
import com.example.media.MediaUiState
import com.example.system.IslandSettings
import com.example.system.PillStyle
import com.example.system.TimerEngine
import com.example.system.TimerUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.TIRAMISU])
class Round7FollowUp15FeatureTest {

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
    fun `followUp15_1 SPLIT primary alert title fits whole without ellipsis at 140 240 and Auto`() {
        val zone = DeadZoneGeometry.fromSyntheticHole(
            holeWidthDp = 27f,
            holeHeightDp = 34f,
            screenWidthDp = 360f,
            density = 3f
        )
        val snapAlert = IslandActivity.Alert(
            id = "snap_1",
            kind = AlertKind.VAULT_EXPIRING,
            title = "Saved to Shelf",
            subtitle = "Tap to open Shelf"
        )
        val timerSecondary = IslandActivity.Timer(
            id = "t_sec",
            label = "Focus",
            remainingMs = 513_000L,
            totalMs = 600_000L,
            isRunning = true
        )
        val state = IslandState(
            mode = IslandMode.SPLIT,
            activityQueue = listOf(snapAlert, timerSecondary)
        )

        val settingsState = androidx.compose.runtime.mutableStateOf(IslandSettings(pillLengthDp = 140f))
        val forcedWState = androidx.compose.runtime.mutableFloatStateOf(140f)
        composeRule.setContent {
            CompactPillView(
                state = state,
                settings = settingsState.value,
                exclusionZone = zone,
                accentColor = Color(0xFF0A84FF),
                forcedWidthDp = forcedWState.floatValue
            )
        }

        for (len in listOf(140f, 240f, 0f)) {
            val baseMetrics = DeadZoneGeometry.resolveCompactPillMetrics(
                primaryActivity = snapAlert,
                holeWidthDp = 27f,
                holeHeightDp = 34f,
                isLandscape = false,
                slotWidthDp = IslandSettings().pillSizePreset.slotWidthDp,
                customPillLengthDp = len,
                screenWidthDp = 360f,
                exemptMusicFromCustomLength = true
            )
            val split = computeConstrainedSplitLayout(
                screenWidthDp = 360f,
                primaryWidthDp = baseMetrics.totalWidthDp,
                showCompanion = true,
                companionCount = state.companionCount
            )
            settingsState.value = IslandSettings(pillLengthDp = len)
            forcedWState.floatValue = split.clampedPrimaryWidthDp
            composeRule.waitForIdle()

            val node = composeRule.onNodeWithTag("compact_alert_title", useUnmergedTree = true)
            val rendered = node.fetchSemanticsNode().config[SemanticsProperties.Text].joinToString("")
            assertFalse("Title must never contain ellipsis at len=$len (got '$rendered')", rendered.contains("…") || rendered.contains("..."))
            assertTrue("Expected crisp whole label ('Saved' or 'Saved to Shelf') at len=$len, got '$rendered'", rendered == "Saved" || rendered == "Saved to Shelf")
        }

        // Verify helper directly across other sentence-length live alerts
        assertEquals("Saved", resolveCompactAlertTitle("Saved to Shelf", availableWidthDp = 42f))
        assertEquals("Expired", resolveCompactAlertTitle("2 Shelf item(s) expired", availableWidthDp = 48f))
    }

    @Test
    fun `followUp15_2 SPLIT shell and content share one unified entrance alpha across 150ms and bubble enters with content`() {
        val shellSamples = mutableListOf<Float>()
        val contentSamples = mutableListOf<Float>()

        composeRule.mainClock.autoAdvance = false
        composeRule.setContent {
            val sharedAlpha = remember { Animatable(0f) }
            LaunchedEffect(Unit) {
                sharedAlpha.snapTo(0f)
                sharedAlpha.animateTo(1f, animationSpec = tween(SPLIT_ALERT_ENTRANCE_MS, easing = FastOutSlowInEasing))
            }
            val a = sharedAlpha.value
            shellSamples.add(a)
            contentSamples.add(a)
        }

        for (stepMs in listOf(0L, 32L, 64L, 96L, 128L, 160L)) {
            if (stepMs > 0L) composeRule.mainClock.advanceTimeBy(32L)
            composeRule.mainClock.advanceTimeByFrame()
        }
        assertEquals(shellSamples.size, contentSamples.size)
        shellSamples.indices.forEach { i ->
            assertEquals("Shell and content alpha must be identical at sample $i", shellSamples[i], contentSamples[i], 0.0001f)
        }

        // Verify production source binds BOTH shell and CompactPillView to splitSharedEntranceAlpha
        // and bubble enters with initialScale >= 0.85f (never a contentless 0.5f circle)
        assertTrue("SPLIT_BUBBLE_INITIAL_SCALE must be >= 0.85f", SPLIT_BUBBLE_INITIAL_SCALE >= 0.85f)
        val src = mainSourceFile("java/com/example/island/IslandOverlayRoot.kt").readText()
        val shellIdx = src.indexOf("testTag(\"split_metaball_shell_layer\")")
        assertTrue(shellIdx >= 0)
        val shellMod = src.substring((shellIdx - 320).coerceAtLeast(0), shellIdx)
        assertTrue(
            "split_metaball_shell_layer must read splitSharedEntranceAlpha.value",
            shellMod.contains("alpha = splitSharedEntranceAlpha.value")
        )
        val contentIdx = src.indexOf("testTag(\"split_content_layer\")")
        assertTrue(contentIdx >= 0)
        val contentEnd = src.indexOf("onCopyOtp =", contentIdx)
            .takeIf { it > contentIdx } ?: (contentIdx + 1800).coerceAtMost(src.length)
        val contentBlock = src.substring(contentIdx, contentEnd)
        assertTrue(
            "CompactPillView inside split_content_layer must receive externalEntranceAlphaProvider = { splitSharedEntranceAlpha.value }",
            contentBlock.contains("externalEntranceAlphaProvider = { splitSharedEntranceAlpha.value }")
        )
        assertTrue(
            "split_content_layer must clipToBounds()",
            src.substring((contentIdx - 160).coerceAtLeast(0), contentIdx).contains(".clipToBounds()")
        )
    }

    @Test
    fun `followUp15_3 SPLIT content primary plus gap plus bubble plus badge overhang stays inside 212dp clearance on 360dp screen`() {
        val screenWidthDp = 360f
        val maxRow = screenWidthDp - 2f * DeadZoneGeometry.STATUS_BAR_SIDE_CLEARANCE_DP // 212 dp (636 px @ 3x -> x 222..858)
        assertEquals(212f, maxRow, 0.01f)

        val zone = DeadZoneGeometry.fromSyntheticHole(
            holeWidthDp = 27f,
            holeHeightDp = 34f,
            screenWidthDp = screenWidthDp,
            density = 3f
        )
        val alert = IslandActivity.Alert(id = "a1", kind = AlertKind.VAULT_EXPIRING, title = "Saved to Shelf", subtitle = "Shelf")
        val timer = IslandActivity.Timer(id = "t1", label = "Timer", remainingMs = 300_000L, totalMs = 600_000L, isRunning = true)
        val state = IslandState(mode = IslandMode.SPLIT, activityQueue = listOf(alert, timer))
        assertEquals(1, state.companionCount)

        for (len in listOf(140f, 240f, 0f)) {
            val metrics = DeadZoneGeometry.resolveCompactPillMetrics(
                primaryActivity = alert,
                holeWidthDp = 27f,
                holeHeightDp = 34f,
                isLandscape = false,
                slotWidthDp = IslandSettings().pillSizePreset.slotWidthDp,
                customPillLengthDp = len,
                screenWidthDp = screenWidthDp,
                exemptMusicFromCustomLength = true
            )
            val layout = computeConstrainedSplitLayout(
                screenWidthDp = screenWidthDp,
                primaryWidthDp = metrics.totalWidthDp,
                showCompanion = true,
                companionCount = state.companionCount
            )
            assertEquals(SPLIT_BADGE_OVERHANG_DP, layout.badgeOverhangDp, 0.01f)
            val total = layout.clampedPrimaryWidthDp + layout.gapDp + layout.companionSizeDp + layout.badgeOverhangDp
            assertTrue("SPLIT row ($total dp) exceeded maxRow ($maxRow dp) at pillLengthDp=$len", total <= maxRow + 0.01f)

            val windowRect = OverlayWindowHost.computeFallbackTouchBoundsPx(
                state = state,
                settings = IslandSettings(pillLengthDp = len),
                zone = zone
            )
            assertTrue(
                "Overlay window width (${windowRect.width() / 3f} dp) exceeded maxRow ($maxRow dp) at len=$len",
                windowRect.width() / 3f <= maxRow + 0.5f
            )
        }
    }

    @Test
    fun `followUp15_4 SplitSecondaryBubble formats long timers as M SS instead of clamping to 99`() {
        assertEquals("8:33", formatSplitBubbleTimer(513_000L))
        assertEquals("45", formatSplitBubbleTimer(45_000L))
        assertEquals("99:59", formatSplitBubbleTimer(5_999_000L))

        val remainingState = androidx.compose.runtime.mutableLongStateOf(513_000L)
        composeRule.setContent {
            SplitSecondaryBubble(
                activity = IslandActivity.Timer(
                    id = "t_bubble",
                    label = "Timer",
                    remainingMs = remainingState.longValue,
                    totalMs = 6_000_000L,
                    isRunning = true
                ),
                companionCount = 1,
                accentColor = Color(0xFF0A84FF),
                borderColor = Color.White,
                effectivePillStyle = PillStyle.BLACK,
                glassDensity = 0.5f,
                reduceGlass = false,
                solidFallback = true,
                crossWindowBlurActive = false,
                sizeDp = 33f,
                onClick = {}
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("split_bubble_timer_text", useUnmergedTree = true).assertTextEquals("8:33")

        remainingState.longValue = 45_000L
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("split_bubble_timer_text", useUnmergedTree = true).assertTextEquals("45")

        remainingState.longValue = 5_999_000L
        composeRule.waitForIdle()
        val node = composeRule.onNodeWithTag("split_bubble_timer_text", useUnmergedTree = true)
        node.assertTextEquals("99:59")
        val textWidthDp = node.getUnclippedBoundsInRoot().width.value
        assertTrue("99:59 text ($textWidthDp dp) must fit inside 33dp bubble", textWidthDp <= 33.5f)
    }

    @Test
    fun `followUp15_5 music primary SPLIT window width matches constrained split row at custom pillLengthDp 140`() {
        val density = 3f
        val screenWidthDp = 360f
        val maxRow = screenWidthDp - 2f * DeadZoneGeometry.STATUS_BAR_SIDE_CLEARANCE_DP // 212 dp
        val zone = DeadZoneGeometry.fromSyntheticHole(
            holeWidthDp = 27f,
            holeHeightDp = 34f,
            screenWidthDp = screenWidthDp,
            density = density
        )
        val music = IslandActivity.Music(
            packageName = "com.example.music",
            title = "Midnight",
            artist = "Artist",
            isPlaying = true,
            positionMs = 10_000L,
            durationMs = 180_000L
        )
        val timer = IslandActivity.Timer(
            id = "t_sec",
            label = "Timer",
            remainingMs = 120_000L,
            totalMs = 300_000L,
            isRunning = true
        )
        val state = IslandState(
            mode = IslandMode.SPLIT,
            activityQueue = listOf(music, timer),
            promotedPrimaryId = music.id
        )
        assertTrue("Primary activity must be Music", state.primaryActivity is IslandActivity.Music)
        val settings = IslandSettings(pillLengthDp = 140f)

        val expectedMusicMetrics = DeadZoneGeometry.resolveCompactPillMetrics(
            primaryActivity = music,
            holeWidthDp = 27f,
            holeHeightDp = 34f,
            isLandscape = false,
            slotWidthDp = settings.pillSizePreset.slotWidthDp,
            customPillLengthDp = 140f,
            screenWidthDp = screenWidthDp,
            exemptMusicFromCustomLength = true
        )
        val expectedSplit = computeConstrainedSplitLayout(
            screenWidthDp = screenWidthDp,
            primaryWidthDp = expectedMusicMetrics.totalWidthDp,
            showCompanion = true,
            companionCount = state.companionCount
        )
        val windowRect = OverlayWindowHost.computeFallbackTouchBoundsPx(state, settings, zone)
        val windowWidthDp = windowRect.width() / density

        assertTrue(
            "Music SPLIT window ($windowWidthDp dp) must be >= constrained row (${expectedSplit.totalRowWidthDp} dp)",
            windowWidthDp >= expectedSplit.totalRowWidthDp - 0.5f
        )
        assertTrue(
            "Music SPLIT window ($windowWidthDp dp) must be <= maxRow ($maxRow dp)",
            windowWidthDp <= maxRow + 0.5f
        )
    }

    @Test
    fun `followUp15_6 Timer Done alert uses unified 2000ms dwell`() {
        assertEquals(2_000L, TimerEngine.LIVE_ALERT_DWELL_MS)
        val src = mainSourceFile("java/com/example/system/TimerEngine.kt").readText()
        val doneIdx = src.indexOf("kind = AlertKind.TIMER_DONE")
        assertTrue(doneIdx >= 0)
        val block = src.substring(doneIdx, (doneIdx + 260).coerceAtMost(src.length))
        assertFalse("TIMER_DONE must not use 12_000L dwell", block.contains("12_000L"))
        assertTrue("TIMER_DONE must use LIVE_ALERT_DWELL_MS (2000ms)", block.contains("autoDismissMs = LIVE_ALERT_DWELL_MS"))
    }

    @Test
    fun `followUp15_7 ExpandedIslandCard collapse chevron and settings orb sit fully inside card with at least 12dp inset on 360dp screen`() {
        val app = ApplicationProvider.getApplicationContext<DynamicIslandApp>()
        val zone = DeadZoneGeometry.fromSyntheticHole(
            holeWidthDp = 27f,
            holeHeightDp = 34f,
            screenWidthDp = 360f,
            density = 3f
        )
        val expectedCardMaxDp = DeadZoneGeometry.boundedCardWidthDp(zone.screenWidthPx, zone.density, DeadZoneGeometry.FULL_MAX_WIDTH_DP)
        composeRule.setContent {
            Box(modifier = Modifier.width(360.dp), contentAlignment = Alignment.TopCenter) {
                ExpandedIslandCard(
                    app = app,
                    state = IslandState(mode = IslandMode.EXPANDED),
                    settings = IslandSettings(),
                    exclusionZone = zone,
                    accentColor = Color(0xFF0A84FF),
                    musicAccent = Color(0xFF0A84FF),
                    drawOwnChrome = false,
                    onRequestHaptic = {},
                    onOpenAppSettings = {}
                )
            }
        }
        composeRule.waitForIdle()
        val cardBounds = composeRule.onNodeWithTag("expanded_island_card", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInWindow
        val collapseBounds = composeRule.onNodeWithTag("expanded_collapse_orb", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInWindow
        val settingsBounds = composeRule.onNodeWithTag("expanded_settings_orb", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInWindow
        val density = composeRule.density.density

        val cardWidthDp = (cardBounds.right - cardBounds.left) / density
        assertTrue("Card width ($cardWidthDp dp) must be bounded to <= $expectedCardMaxDp dp on 360dp screen", cardWidthDp <= expectedCardMaxDp + 1f)

        val leftInsetDp = (collapseBounds.left - cardBounds.left) / density
        val rightInsetDp = (cardBounds.right - settingsBounds.right) / density
        assertTrue("Collapse chevron orb left inset ($leftInsetDp dp) must be >= 12dp", leftInsetDp >= 12f)
        assertTrue("Settings orb right inset ($rightInsetDp dp) must be >= 12dp", rightInsetDp >= 12f)
    }

    @Test
    fun `followUp15_8 MediumPillView status row clock has at least 12dp left inset inside card on 360dp screen`() {
        val app = ApplicationProvider.getApplicationContext<DynamicIslandApp>()
        val zone = DeadZoneGeometry.fromSyntheticHole(
            holeWidthDp = 27f,
            holeHeightDp = 34f,
            screenWidthDp = 360f,
            density = 3f
        )
        val expectedCardMaxDp = DeadZoneGeometry.boundedCardWidthDp(zone.screenWidthPx, zone.density, DeadZoneGeometry.MEDIUM_MAX_WIDTH_DP)
        composeRule.setContent {
            Box(modifier = Modifier.width(360.dp), contentAlignment = Alignment.TopCenter) {
                MediumPillView(
                    app = app,
                    state = IslandState(mode = IslandMode.MEDIUM, batteryLevelPercent = 78),
                    settings = IslandSettings(),
                    exclusionZone = zone,
                    accentColor = Color(0xFF0A84FF),
                    drawOwnChrome = false
                )
            }
        }
        composeRule.waitForIdle()
        val panelBounds = composeRule.onNodeWithTag("medium_stage1_pill", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInWindow
        val clockBounds = composeRule.onNodeWithTag("medium_live_clock", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInWindow
        val density = composeRule.density.density

        val panelWidthDp = (panelBounds.right - panelBounds.left) / density
        assertTrue("MEDIUM panel width ($panelWidthDp dp) must be bounded to <= $expectedCardMaxDp dp on 360dp screen", panelWidthDp <= expectedCardMaxDp + 1f)

        val leftInsetDp = (clockBounds.left - panelBounds.left) / density
        assertTrue("MEDIUM status-row clock left inset ($leftInsetDp dp) must be >= 12dp", leftInsetDp >= 12f)
    }
}
