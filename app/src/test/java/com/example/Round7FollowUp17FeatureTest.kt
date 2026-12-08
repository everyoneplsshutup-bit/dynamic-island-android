package com.example

import android.graphics.Rect
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.island.AlertKind
import com.example.island.CompactPillView
import com.example.island.DeadZoneGeometry
import com.example.island.DpRect
import com.example.island.ExclusionZone
import com.example.island.IslandActivity
import com.example.island.IslandMode
import com.example.island.IslandState
import com.example.island.OverlayWindowHost
import com.example.island.SPLIT_BADGE_OVERHANG_DP
import com.example.island.SPLIT_CLEARANCE_SAFETY_INSET_DP
import com.example.island.SplitSecondaryBubble
import com.example.island.computeConstrainedSplitLayout
import com.example.system.IslandSettings
import com.example.system.PillStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.roundToInt

/**
 * Round 7 follow-up #17 regression tests.
 *
 * **Density rule for future testers (§2-3):**
 * The former 858 px SPLIT clearance rule is retired — it assumed a 360 dp @ density 3.0 screen
 * that matches neither Alex's phone nor the Revyl emulator. Cloud emulator density also varies
 * between sessions (e.g., #14 was ~3.0 while #16 was 2.625). Always read the session's actual
 * `DisplayMetrics.density` (or `SplitBounds` logcat, which logs dp directly) at the start of
 * every test session and convert px using THAT density:
 * - Effective SPLIT clearance rule (device-independent): `rightEdgeDp <= screenWidthDp - 76 dp`
 *   (`STATUS_BAR_SIDE_CLEARANCE_DP = 74f` + `SPLIT_CLEARANCE_SAFETY_INSET_DP = 2f`).
 * - COMPACT bar widths are `142 / 204 / 237 dp` (`px = dp * density`).
 * - Chevron/clock insets are `13.5 / 14.9 dp` on Alex's phone (2.75) and `14.1 / 15.6 dp` on
 *   the emulator (2.625) — both `>= 12 dp`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.TIRAMISU], qualifiers = "w420dp-h900dp-xxxhdpi")
class Round7FollowUp17FeatureTest {

    @get:Rule
    val composeRule = createComposeRule()

    private data class DeviceConfig(
        val name: String,
        val screenWidthDp: Float,
        val density: Float,
        val anchorCenterXDp: Float,
        val holeWidthDp: Float = 26.91f,
        val holeHeightDp: Float = 33.82f
    ) {
        val effectiveClearanceDp: Float
            get() = DeadZoneGeometry.STATUS_BAR_SIDE_CLEARANCE_DP + SPLIT_CLEARANCE_SAFETY_INSET_DP
        val expectedMaxRowDp: Float
            get() = (2f * minOf(
                anchorCenterXDp - effectiveClearanceDp,
                screenWidthDp - effectiveClearanceDp - anchorCenterXDp
            )).coerceAtLeast(180f)
        val maxRightDp: Float
            get() = screenWidthDp - effectiveClearanceDp
        val maxRightPx: Float
            get() = maxRightDp * density
        val anchorOffsetFromCenterDp: Float
            get() = anchorCenterXDp - (screenWidthDp / 2f)

        fun toExclusionZone(): ExclusionZone {
            val base = DeadZoneGeometry.fromSyntheticHole(
                holeWidthDp = holeWidthDp,
                holeHeightDp = holeHeightDp,
                screenWidthDp = screenWidthDp,
                density = density
            )
            val dxDp = anchorCenterXDp - base.cutoutRectDp.centerX
            val dxPx = (dxDp * density).roundToInt()
            return base.copy(
                screenWidthPx = (screenWidthDp * density).roundToInt(),
                cutoutRectDp = DpRect(
                    left = base.cutoutRectDp.left + dxDp,
                    top = base.cutoutRectDp.top,
                    right = base.cutoutRectDp.right + dxDp,
                    bottom = base.cutoutRectDp.bottom
                ),
                cutoutRectPx = Rect(
                    base.cutoutRectPx.left + dxPx,
                    base.cutoutRectPx.top,
                    base.cutoutRectPx.right + dxPx,
                    base.cutoutRectPx.bottom
                ),
                exclusionRectDp = DpRect(
                    left = base.exclusionRectDp.left + dxDp,
                    top = base.exclusionRectDp.top,
                    right = base.exclusionRectDp.right + dxDp,
                    bottom = base.exclusionRectDp.bottom
                ),
                exclusionRectPx = Rect(
                    base.exclusionRectPx.left + dxPx,
                    base.exclusionRectPx.top,
                    base.exclusionRectPx.right + dxPx,
                    base.exclusionRectPx.bottom
                )
            )
        }
    }

    private val alexPhone = DeviceConfig(
        name = "Alex Redmi Note 10 Pro (392.73dp @ 2.75)",
        screenWidthDp = 1080f / 2.75f, // 392.72726 dp
        density = 2.75f,
        anchorCenterXDp = 540f / 2.75f, // 196.36363 dp (centred)
        holeWidthDp = 74f / 2.75f, // 26.91 dp
        holeHeightDp = 93f / 2.75f // 33.82 dp
    )

    private val revylEmulator = DeviceConfig(
        name = "Revyl emulator #16 (411.43dp @ 2.625)",
        screenWidthDp = 1080f / 2.625f, // 411.42856 dp
        density = 2.625f,
        anchorCenterXDp = 552f / 2.625f, // 210.28572 dp (+4.57 dp right)
        holeWidthDp = 27f,
        holeHeightDp = 34f
    )

    private val generic360 = DeviceConfig(
        name = "Generic 360dp @ 3.0 (+4dp offset)",
        screenWidthDp = 360f,
        density = 3.0f,
        anchorCenterXDp = 184f,
        holeWidthDp = 27f,
        holeHeightDp = 34f
    )

    private val allConfigs = listOf(alexPhone, revylEmulator, generic360)

    @Test
    fun `followUp17_1 computeConstrainedSplitLayout enforces 76dp effective clearance across all three device configs`() {
        assertEquals(74f, DeadZoneGeometry.STATUS_BAR_SIDE_CLEARANCE_DP, 0.001f)
        assertEquals(2f, SPLIT_CLEARANCE_SAFETY_INSET_DP, 0.001f)
        assertEquals(0f, SPLIT_BADGE_OVERHANG_DP, 0.001f)

        assertEquals(240.73f, alexPhone.expectedMaxRowDp, 0.02f)
        assertEquals(250.29f, revylEmulator.expectedMaxRowDp, 0.02f)
        assertEquals(200.00f, generic360.expectedMaxRowDp, 0.01f)

        for (cfg in allConfigs) {
            for (primaryW in listOf(204f, 236f, 240f, 143f)) {
                val layout = computeConstrainedSplitLayout(
                    screenWidthDp = cfg.screenWidthDp,
                    primaryWidthDp = primaryW,
                    showCompanion = true,
                    companionCount = 1,
                    anchorCenterXDp = cfg.anchorCenterXDp
                )
                assertTrue(
                    "${cfg.name} primary=$primaryW: maxAllowedRowWidthDp (${layout.maxAllowedRowWidthDp}) must be <= ${cfg.expectedMaxRowDp}",
                    layout.maxAllowedRowWidthDp <= cfg.expectedMaxRowDp + 0.02f
                )
                val guardedMaxRow = cfg.expectedMaxRowDp - com.example.island.SPLIT_PIXEL_ROUNDING_GUARD_DP
                assertEquals(
                    "${cfg.name} primary=$primaryW: expected guarded maxRow $guardedMaxRow",
                    guardedMaxRow,
                    layout.maxAllowedRowWidthDp,
                    0.02f
                )
                assertTrue(
                    "${cfg.name} primary=$primaryW: totalRowWidthDp (${layout.totalRowWidthDp}) must be <= ${cfg.expectedMaxRowDp}",
                    layout.totalRowWidthDp <= cfg.expectedMaxRowDp + 0.02f
                )
                val rightEdgeDp = cfg.anchorCenterXDp + layout.totalRowWidthDp / 2f
                assertTrue(
                    "${cfg.name} primary=$primaryW: rightEdgeDp ($rightEdgeDp) must be <= ${cfg.maxRightDp}",
                    rightEdgeDp <= cfg.maxRightDp + 0.02f
                )
            }
        }
    }

    @Test
    fun `followUp17_2 drawn SPLIT row stays inside 76dp line at real densities on Alex 393dp and Revyl 411dp and proves forced width shrink`() {
        val alert = IslandActivity.Alert(
            id = "a_17_2",
            kind = AlertKind.VAULT_EXPIRING,
            title = "Saved to Shelf",
            subtitle = "Tap to open Shelf"
        )
        val timer = IslandActivity.Timer(
            id = "t_17_2",
            label = "Focus",
            remainingMs = 235_000L, // 3:55
            totalMs = 600_000L,
            isRunning = true
        )
        val state = IslandState(
            mode = IslandMode.SPLIT,
            activityQueue = listOf(alert, timer)
        )

        val cases = listOf(
            alexPhone to 236f,     // 871.0 px line; proves forced shrink (236 -> 202.73 dp = 33.27 dp)
            revylEmulator to 233f  // 880.5 px line; proves forced shrink (233 -> 212.29 dp = 20.71 dp)
        )

        val cfgState = mutableStateOf(alexPhone)
        val zoneState = mutableStateOf(alexPhone.toExclusionZone())
        val settingsState = mutableStateOf(IslandSettings(pillLengthDp = 236f))
        val clampedPrimaryState = mutableFloatStateOf(202.73f)
        val gapState = mutableFloatStateOf(5f)
        val bubbleSizeState = mutableFloatStateOf(33f)
        val totalRowWidthState = mutableFloatStateOf(240.73f)

        var rowRightPx = 0f
        var bubbleRightPx = 0f
        var pillWidthPx = 0f

        composeRule.setContent {
            val cfg = cfgState.value
            CompositionLocalProvider(LocalDensity provides Density(cfg.density, fontScale = 1f)) {
                Box(
                    modifier = Modifier
                        .width(cfg.screenWidthDp.dp)
                        .clipToBounds(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Row(
                        modifier = Modifier
                            .offset(x = cfg.anchorOffsetFromCenterDp.dp)
                            .width(totalRowWidthState.floatValue.dp)
                            .clipToBounds()
                            .testTag("split_row_17_2")
                            .onGloballyPositioned { coords ->
                                rowRightPx = coords.boundsInRoot().right
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Start
                    ) {
                        Box(
                            modifier = Modifier
                                .width(clampedPrimaryState.floatValue.dp)
                                .clipToBounds()
                        ) {
                            CompactPillView(
                                state = state,
                                settings = settingsState.value,
                                exclusionZone = zoneState.value,
                                accentColor = Color(0xFF0A84FF),
                                forcedWidthDp = clampedPrimaryState.floatValue
                            )
                        }
                        Spacer(modifier = Modifier.width(gapState.floatValue.dp))
                        Box(
                            modifier = Modifier.onGloballyPositioned { coords ->
                                bubbleRightPx = coords.boundsInRoot().right
                            }
                        ) {
                            SplitSecondaryBubble(
                                activity = timer,
                                companionCount = state.companionCount,
                                accentColor = Color(0xFF0A84FF),
                                borderColor = Color.White,
                                effectivePillStyle = PillStyle.BLACK,
                                glassDensity = 0.5f,
                                reduceGlass = false,
                                solidFallback = true,
                                crossWindowBlurActive = false,
                                sizeDp = bubbleSizeState.floatValue,
                                onClick = {}
                            )
                        }
                    }
                }
            }
        }

        for ((cfg, pillLenDp) in cases) {
            val zone = cfg.toExclusionZone()
            val settings = IslandSettings(pillLengthDp = pillLenDp)
            val baseMetrics = DeadZoneGeometry.resolveCompactPillMetrics(
                primaryActivity = alert,
                holeWidthDp = cfg.holeWidthDp,
                holeHeightDp = cfg.holeHeightDp,
                isLandscape = false,
                slotWidthDp = settings.pillSizePreset.slotWidthDp,
                customPillLengthDp = pillLenDp,
                screenWidthDp = cfg.screenWidthDp,
                exemptMusicFromCustomLength = true
            )
            val layout = computeConstrainedSplitLayout(
                screenWidthDp = cfg.screenWidthDp,
                primaryWidthDp = baseMetrics.totalWidthDp,
                showCompanion = true,
                companionCount = state.companionCount,
                anchorCenterXDp = cfg.anchorCenterXDp
            )

            composeRule.runOnIdle {
                cfgState.value = cfg
                zoneState.value = zone
                settingsState.value = settings
                clampedPrimaryState.floatValue = layout.clampedPrimaryWidthDp
                gapState.value = layout.gapDp
                bubbleSizeState.floatValue = layout.companionSizeDp
                totalRowWidthState.floatValue = layout.totalRowWidthDp
            }
            composeRule.waitForIdle()

            val pillBounds = composeRule.onNodeWithTag("compact_pill_portrait", useUnmergedTree = true)
                .fetchSemanticsNode().boundsInRoot
            pillWidthPx = pillBounds.right - pillBounds.left
            val drawnPillWidthDp = pillWidthPx / cfg.density
            val rightmostPx = maxOf(rowRightPx, bubbleRightPx)
            val rightmostDp = rightmostPx / cfg.density

            // Forced-width shrink proof: actual CompactPillView width equals clampedPrimaryWidthDp
            assertEquals(
                "${cfg.name} len=$pillLenDp: drawn pill width ($drawnPillWidthDp dp) must equal clampedPrimaryWidthDp (${layout.clampedPrimaryWidthDp} dp)",
                layout.clampedPrimaryWidthDp,
                drawnPillWidthDp,
                0.5f
            )
            // Allow 1.0px integer layout rounding for odd-pixel row widths centered in Box
            // (e.g., 250.29dp * 2.625 = 657px -> right=881px vs 880.5px exact; 35338d5 is 886px).
            assertTrue(
                "${cfg.name} len=$pillLenDp: drawn right edge ($rightmostDp dp / $rightmostPx px) must be <= ${cfg.maxRightDp} dp (${cfg.maxRightPx} px + 1px rounding)",
                rightmostPx <= cfg.maxRightPx + 1.0f
            )
        }
    }

    @Test
    fun `followUp17_3 SplitSecondaryBubble +1 badge does not intersect 3_55 timer text and stays inside bubble right edge at 33dp and 37dp`() {
        val timer = IslandActivity.Timer(
            id = "t_355",
            label = "Focus",
            remainingMs = 235_000L, // 3:55
            totalMs = 600_000L,
            isRunning = true
        )
        val sizeState = mutableFloatStateOf(33f)

        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(2.75f, fontScale = 1f)) {
                SplitSecondaryBubble(
                    activity = timer,
                    companionCount = 1,
                    accentColor = Color(0xFF0A84FF),
                    borderColor = Color.White,
                    effectivePillStyle = PillStyle.BLACK,
                    glassDensity = 0.5f,
                    reduceGlass = false,
                    solidFallback = true,
                    crossWindowBlurActive = false,
                    sizeDp = sizeState.floatValue,
                    onClick = {}
                )
            }
        }

        for (bubbleSizeDp in listOf(33f, 37f)) {
            composeRule.runOnIdle { sizeState.floatValue = bubbleSizeDp }
            composeRule.waitForIdle()

            val bubbleBounds = composeRule.onNodeWithTag("split_companion_bubble", useUnmergedTree = true)
                .fetchSemanticsNode().boundsInRoot
            val badgeBounds = composeRule.onNodeWithTag("split_companion_badge", useUnmergedTree = true)
                .fetchSemanticsNode().boundsInRoot
            val textBounds = composeRule.onNodeWithTag("split_bubble_timer_text", useUnmergedTree = true)
                .fetchSemanticsNode().boundsInRoot

            val overlaps = badgeBounds.overlaps(textBounds)
            assertFalse(
                "At sizeDp=$bubbleSizeDp: +1 badge ($badgeBounds) must NOT intersect timer text ($textBounds)",
                overlaps
            )
            assertTrue(
                "At sizeDp=$bubbleSizeDp: +1 badge right (${badgeBounds.right}) must be <= bubble right (${bubbleBounds.right}) (no overhang)",
                badgeBounds.right <= bubbleBounds.right + 0.5f
            )
        }
    }

    @Test
    fun `followUp17_4 OverlayWindowHost SPLIT window follows 76dp anchor-aware budget across all three configs for Music and Alert`() {
        val music = IslandActivity.Music(
            packageName = "com.example.music",
            title = "Midnight",
            artist = "Artist",
            isPlaying = true,
            positionMs = 10_000L,
            durationMs = 180_000L
        )
        val alert = IslandActivity.Alert(
            id = "a_17_4",
            kind = AlertKind.VAULT_EXPIRING,
            title = "Saved to Shelf",
            subtitle = "Shelf"
        )
        val timer = IslandActivity.Timer(
            id = "t_17_4",
            label = "Focus",
            remainingMs = 235_000L,
            totalMs = 600_000L,
            isRunning = true
        )
        val states = listOf(
            "Music" to IslandState(
                mode = IslandMode.SPLIT,
                activityQueue = listOf(music, timer),
                promotedPrimaryId = music.id
            ),
            "Alert" to IslandState(
                mode = IslandMode.SPLIT,
                activityQueue = listOf(alert, timer)
            )
        )

        for (cfg in allConfigs) {
            val zone = cfg.toExclusionZone()
            for ((label, state) in states) {
                for (len in listOf(140f, 236f, 240f, 0f)) {
                    val settings = IslandSettings(pillLengthDp = len)
                    val baseMetrics = DeadZoneGeometry.resolveCompactPillMetrics(
                        primaryActivity = state.primaryActivity,
                        holeWidthDp = cfg.holeWidthDp,
                        holeHeightDp = cfg.holeHeightDp,
                        isLandscape = false,
                        slotWidthDp = settings.pillSizePreset.slotWidthDp,
                        customPillLengthDp = len,
                        screenWidthDp = cfg.screenWidthDp,
                        exemptMusicFromCustomLength = true
                    )
                    val expectedSplit = computeConstrainedSplitLayout(
                        screenWidthDp = cfg.screenWidthDp,
                        primaryWidthDp = baseMetrics.totalWidthDp,
                        showCompanion = true,
                        companionCount = state.companionCount,
                        anchorCenterXDp = cfg.anchorCenterXDp
                    )
                    val rect = OverlayWindowHost.computeFallbackTouchBoundsPx(state, settings, zone)
                    val widthDp = rect.width() / cfg.density

                    assertTrue(
                        "${cfg.name} $label len=$len: window widthDp ($widthDp) must be <= maxRow (${cfg.expectedMaxRowDp})",
                        widthDp <= cfg.expectedMaxRowDp + 0.5f
                    )
                    assertTrue(
                        "${cfg.name} $label len=$len: window widthDp ($widthDp) must be >= totalRowWidthDp (${expectedSplit.totalRowWidthDp})",
                        widthDp >= expectedSplit.totalRowWidthDp - 0.5f
                    )
                    assertTrue(
                        "${cfg.name} $label len=$len: rect.right (${rect.right} px) must be <= ${cfg.maxRightPx} px (76 dp line)",
                        rect.right <= cfg.maxRightPx + 1.0f
                    )
                }
            }
        }
    }

    @Test
    fun `followUp17_5 generic 360dp @ 3_0 drawn SPLIT row stays inside 852px (76dp line) at 140 240 and Auto`() {
        val cfg = generic360
        val zone = cfg.toExclusionZone()
        val alert = IslandActivity.Alert(
            id = "a_17_5",
            kind = AlertKind.VAULT_EXPIRING,
            title = "Saved to Shelf",
            subtitle = "Shelf"
        )
        val timer = IslandActivity.Timer(
            id = "t_17_5",
            label = "Focus",
            remainingMs = 235_000L,
            totalMs = 600_000L,
            isRunning = true
        )
        val state = IslandState(
            mode = IslandMode.SPLIT,
            activityQueue = listOf(alert, timer)
        )

        val settingsState = mutableStateOf(IslandSettings(pillLengthDp = 140f))
        val clampedPrimaryState = mutableFloatStateOf(140f)
        val gapState = mutableFloatStateOf(8f)
        val bubbleSizeState = mutableFloatStateOf(37f)
        val totalRowWidthState = mutableFloatStateOf(185f)

        var rowRightPx = 0f
        var bubbleRightPx = 0f

        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(cfg.density, fontScale = 1f)) {
                Box(
                    modifier = Modifier
                        .width(cfg.screenWidthDp.dp)
                        .clipToBounds(),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Row(
                        modifier = Modifier
                            .offset(x = cfg.anchorOffsetFromCenterDp.dp)
                            .width(totalRowWidthState.floatValue.dp)
                            .clipToBounds()
                            .onGloballyPositioned { coords ->
                                rowRightPx = coords.boundsInRoot().right
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Start
                    ) {
                        Box(
                            modifier = Modifier
                                .width(clampedPrimaryState.floatValue.dp)
                                .clipToBounds()
                        ) {
                            CompactPillView(
                                state = state,
                                settings = settingsState.value,
                                exclusionZone = zone,
                                accentColor = Color(0xFF0A84FF),
                                forcedWidthDp = clampedPrimaryState.floatValue
                            )
                        }
                        Spacer(modifier = Modifier.width(gapState.floatValue.dp))
                        Box(
                            modifier = Modifier.onGloballyPositioned { coords ->
                                bubbleRightPx = coords.boundsInRoot().right
                            }
                        ) {
                            SplitSecondaryBubble(
                                activity = timer,
                                companionCount = state.companionCount,
                                accentColor = Color(0xFF0A84FF),
                                borderColor = Color.White,
                                effectivePillStyle = PillStyle.BLACK,
                                glassDensity = 0.5f,
                                reduceGlass = false,
                                solidFallback = true,
                                crossWindowBlurActive = false,
                                sizeDp = bubbleSizeState.floatValue,
                                onClick = {}
                            )
                        }
                    }
                }
            }
        }

        val expectedMaxPx = (cfg.screenWidthDp - 76f) * cfg.density // 852.0 px
        assertEquals(852f, expectedMaxPx, 0.01f)

        for (len in listOf(140f, 240f, 0f)) {
            val settings = IslandSettings(pillLengthDp = len)
            val baseMetrics = DeadZoneGeometry.resolveCompactPillMetrics(
                primaryActivity = alert,
                holeWidthDp = cfg.holeWidthDp,
                holeHeightDp = cfg.holeHeightDp,
                isLandscape = false,
                slotWidthDp = settings.pillSizePreset.slotWidthDp,
                customPillLengthDp = len,
                screenWidthDp = cfg.screenWidthDp,
                exemptMusicFromCustomLength = true
            )
            val layout = computeConstrainedSplitLayout(
                screenWidthDp = cfg.screenWidthDp,
                primaryWidthDp = baseMetrics.totalWidthDp,
                showCompanion = true,
                companionCount = state.companionCount,
                anchorCenterXDp = cfg.anchorCenterXDp
            )

            composeRule.runOnIdle {
                settingsState.value = settings
                clampedPrimaryState.floatValue = layout.clampedPrimaryWidthDp
                gapState.value = layout.gapDp
                bubbleSizeState.floatValue = layout.companionSizeDp
                totalRowWidthState.floatValue = layout.totalRowWidthDp
            }
            composeRule.waitForIdle()

            val rightmostPx = maxOf(rowRightPx, bubbleRightPx)
            assertTrue(
                "Generic 360dp @ 3.0 len=$len: rightmost drawn pixel ($rightmostPx px) must be <= $expectedMaxPx px (76 dp line)",
                rightmostPx <= expectedMaxPx + 0.5f
            )
        }
    }
}
