package com.example

import android.graphics.Rect
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.island.AlertKind
import com.example.island.CompactPillView
import com.example.island.DeadZoneGeometry
import com.example.island.DpRect
import com.example.island.ExclusionZone
import com.example.island.ExpandedIslandCard
import com.example.island.IslandActivity
import com.example.island.IslandMode
import com.example.island.IslandState
import com.example.island.MediumPillView
import com.example.island.OverlayWindowHost
import com.example.island.SPLIT_BADGE_OVERHANG_DP
import com.example.island.SplitSecondaryBubble
import com.example.island.computeConstrainedSplitLayout
import com.example.island.resolveCompactAlertTitle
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.TIRAMISU], qualifiers = "w360dp-h800dp-xxhdpi")
class Round7FollowUp16FeatureTest {

    @get:Rule
    val composeRule = createComposeRule()

    private fun offCenterZone360(anchorOffsetDp: Float = 4f): ExclusionZone {
        val density = 3f
        val base = DeadZoneGeometry.fromSyntheticHole(
            holeWidthDp = 27f,
            holeHeightDp = 34f,
            screenWidthDp = 360f,
            density = density
        )
        val offsetPx = (anchorOffsetDp * density).toInt()
        return base.copy(
            cutoutRectDp = DpRect(
                left = base.cutoutRectDp.left + anchorOffsetDp,
                top = base.cutoutRectDp.top,
                right = base.cutoutRectDp.right + anchorOffsetDp,
                bottom = base.cutoutRectDp.bottom
            ),
            cutoutRectPx = Rect(
                base.cutoutRectPx.left + offsetPx,
                base.cutoutRectPx.top,
                base.cutoutRectPx.right + offsetPx,
                base.cutoutRectPx.bottom
            ),
            exclusionRectDp = DpRect(
                left = base.exclusionRectDp.left + anchorOffsetDp,
                top = base.exclusionRectDp.top,
                right = base.exclusionRectDp.right + anchorOffsetDp,
                bottom = base.exclusionRectDp.bottom
            ),
            exclusionRectPx = Rect(
                base.exclusionRectPx.left + offsetPx,
                base.exclusionRectPx.top,
                base.exclusionRectPx.right + offsetPx,
                base.exclusionRectPx.bottom
            )
        )
    }

    @Test
    fun `followUp16_1 SPLIT drawn bounds stay at or inside 858px clearance with +4dp cutout offset at 140 240 and Auto`() {
        val density = 3f
        val screenWidthDp = 360f
        val anchorOffsetDp = 4f
        val zone = offCenterZone360(anchorOffsetDp)
        assertEquals(184f, zone.cutoutRectDp.centerX, 0.01f)

        val alert = IslandActivity.Alert(
            id = "a_split",
            kind = AlertKind.VAULT_EXPIRING,
            title = "1 Shelf item(s) expired",
            subtitle = "Tap to review"
        )
        val timer = IslandActivity.Timer(
            id = "t_split",
            label = "Focus",
            remainingMs = 513_000L,
            totalMs = 600_000L,
            isRunning = true
        )
        val state = IslandState(
            mode = IslandMode.SPLIT,
            activityQueue = listOf(alert, timer)
        )
        assertEquals(1, state.companionCount)

        val settingsState = mutableStateOf(IslandSettings(pillLengthDp = 140f))
        val clampedPrimaryState = mutableFloatStateOf(140f)
        val gapState = mutableFloatStateOf(8f)
        val bubbleSizeState = mutableFloatStateOf(37f)
        val totalRowWidthState = mutableFloatStateOf(185f)

        var rowRightPx = 0f
        var primaryRightPx = 0f
        var primaryLeftPx = 0f
        var bubbleLeftPx = 0f
        var bubbleRightPx = 0f

        composeRule.setContent {
            Box(
                modifier = Modifier
                    .width(screenWidthDp.dp)
                    .clipToBounds(),
                contentAlignment = Alignment.TopCenter
            ) {
                Row(
                    modifier = Modifier
                        .offset(x = anchorOffsetDp.dp)
                        .width(totalRowWidthState.floatValue.dp)
                        .clipToBounds()
                        .testTag("split_row_under_test")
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
                            .onGloballyPositioned { coords ->
                                val b = coords.boundsInRoot()
                                primaryLeftPx = b.left
                                primaryRightPx = b.right
                            }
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
                            val b = coords.boundsInRoot()
                            bubbleLeftPx = b.left
                            bubbleRightPx = b.right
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

        for (len in listOf(140f, 236f, 240f, 0f)) {
            val baseMetrics = DeadZoneGeometry.resolveCompactPillMetrics(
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
                primaryWidthDp = baseMetrics.totalWidthDp,
                showCompanion = true,
                companionCount = state.companionCount,
                anchorCenterXDp = zone.cutoutRectDp.centerX
            )

            composeRule.runOnIdle {
                settingsState.value = IslandSettings(pillLengthDp = len)
                clampedPrimaryState.floatValue = layout.clampedPrimaryWidthDp
                gapState.floatValue = layout.gapDp
                bubbleSizeState.floatValue = layout.companionSizeDp
                totalRowWidthState.floatValue = layout.totalRowWidthDp
            }
            composeRule.waitForIdle()

            val drawnPrimaryDp = (primaryRightPx - primaryLeftPx) / density
            val drawnGapDp = (bubbleLeftPx - primaryRightPx) / density
            val rightmostPx = maxOf(rowRightPx, bubbleRightPx)

            // Follow-up #17 §2: 858 px retired (assumed 360 dp @ 3.0 with 74 dp clearance).
            // With SPLIT_CLEARANCE_SAFETY_INSET_DP = 2f (76 dp effective clearance), the
            // 360 dp @ 3.0 line is (360 - 76) * 3 = 852 px. See Round7FollowUp17FeatureTest
            // for density-correct coverage of 392.73 dp @ 2.75 and 411.43 dp @ 2.625.
            val maxRightPx = (screenWidthDp - 76f) * density // 852 px on 360 dp @ 3.0
            assertTrue(
                "At len=$len: rightmost drawn pixel ($rightmostPx px) must be <= $maxRightPx px (76 dp line)",
                rightmostPx <= maxRightPx + 0.5f
            )
            assertTrue(
                "At len=$len: drawn primary width ($drawnPrimaryDp dp) must be <= clamped (${layout.clampedPrimaryWidthDp} dp)",
                drawnPrimaryDp <= layout.clampedPrimaryWidthDp + 0.5f
            )
            assertEquals(
                "At len=$len: drawn gap ($drawnGapDp dp) must match layout.gapDp (${layout.gapDp} dp)",
                layout.gapDp,
                drawnGapDp,
                0.5f
            )
        }
    }

    @Test
    fun `followUp16_2 computeConstrainedSplitLayout is anchor-aware and +N badge sits inside SplitSecondaryBubble`() {
        assertEquals(0f, SPLIT_BADGE_OVERHANG_DP, 0.001f)

        val offCenter = computeConstrainedSplitLayout(
            screenWidthDp = 360f,
            primaryWidthDp = 240f,
            showCompanion = true,
            companionCount = 1,
            anchorCenterXDp = 184f
        )
        // Follow-up #17 §1/§2: effective clearance is 74 + 2 = 76 dp -> 200 dp off-center (+4 dp),
        // 208 dp centered on the synthetic 360 dp config, minus 0.5 dp rounding guard (#18.4 §1e).
        val expectedOffCenterMax = 200f - com.example.island.SPLIT_PIXEL_ROUNDING_GUARD_DP
        assertTrue(
            "Off-center (+4dp) maxAllowedRowWidthDp (${offCenter.maxAllowedRowWidthDp}) must be <= ${expectedOffCenterMax}dp",
            offCenter.maxAllowedRowWidthDp <= expectedOffCenterMax + 0.01f
        )
        assertEquals(expectedOffCenterMax, offCenter.maxAllowedRowWidthDp, 0.01f)
        assertTrue(
            "Off-center totalRowWidthDp (${offCenter.totalRowWidthDp}) must be <= ${expectedOffCenterMax}dp",
            offCenter.totalRowWidthDp <= expectedOffCenterMax + 0.01f
        )

        val centered = computeConstrainedSplitLayout(
            screenWidthDp = 360f,
            primaryWidthDp = 240f,
            showCompanion = true,
            companionCount = 1,
            anchorCenterXDp = 180f
        )
        val expectedCenteredMax = 208f - com.example.island.SPLIT_PIXEL_ROUNDING_GUARD_DP
        assertEquals(expectedCenteredMax, centered.maxAllowedRowWidthDp, 0.01f)
        assertTrue(centered.totalRowWidthDp <= expectedCenteredMax + 0.01f)

        composeRule.setContent {
            SplitSecondaryBubble(
                activity = IslandActivity.Timer(
                    id = "t_b",
                    label = "Focus",
                    remainingMs = 120_000L,
                    totalMs = 300_000L,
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

        val bubbleBounds = composeRule.onNodeWithTag("split_companion_bubble", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val badgeBounds = composeRule.onNodeWithTag("split_companion_badge", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot

        assertTrue(
            "+N badge right (${badgeBounds.right}) must sit inside bubble right (${bubbleBounds.right})",
            badgeBounds.right <= bubbleBounds.right + 0.5f
        )
        assertTrue(
            "+N badge top (${badgeBounds.top}) must sit inside bubble top (${bubbleBounds.top})",
            badgeBounds.top >= bubbleBounds.top - 0.5f
        )
    }

    @Test
    fun `followUp16_3 MediumPillView header badge shows compact whole alert title without ellipsis`() {
        val app = ApplicationProvider.getApplicationContext<DynamicIslandApp>()
        val zone = offCenterZone360(4f)
        val alert = IslandActivity.Alert(
            id = "a_med",
            kind = AlertKind.VAULT_EXPIRING,
            title = "1 Shelf item(s) expired",
            subtitle = "Tap to open Shelf"
        )
        assertEquals("Shelf expired", resolveCompactAlertTitle("1 Shelf item(s) expired", 84f))
        assertEquals("Expired", resolveCompactAlertTitle("2 Shelf item(s) expired", 48f))

        composeRule.setContent {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                MediumPillView(
                    app = app,
                    state = IslandState(
                        mode = IslandMode.MEDIUM,
                        activityQueue = listOf(alert),
                        batteryLevelPercent = 82
                    ),
                    settings = IslandSettings(),
                    exclusionZone = zone,
                    accentColor = Color(0xFF0A84FF),
                    drawOwnChrome = false
                )
            }
        }
        composeRule.waitForIdle()

        val node = composeRule.onNodeWithTag("medium_header_badge_label", useUnmergedTree = true)
        node.assertTextEquals("Shelf expired")
        val text = node.fetchSemanticsNode().config[SemanticsProperties.Text]
            .joinToString("") { it.text }
        assertFalse("MEDIUM header badge must not contain ellipsis", text.contains("…"))
    }

    @Test
    fun `followUp16_4 ExpandedIslandCard header live chip shows compact whole alert title without ellipsis`() {
        val app = ApplicationProvider.getApplicationContext<DynamicIslandApp>()
        val zone = offCenterZone360(4f)
        val alert = IslandActivity.Alert(
            id = "a_exp",
            kind = AlertKind.VAULT_EXPIRING,
            title = "1 Shelf item(s) expired",
            subtitle = "Tap to open Shelf"
        )

        composeRule.setContent {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                ExpandedIslandCard(
                    app = app,
                    state = IslandState(
                        mode = IslandMode.EXPANDED,
                        activityQueue = listOf(alert)
                    ),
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

        val node = composeRule.onNodeWithTag("expanded_header_live_chip_label", useUnmergedTree = true)
        node.assertTextEquals("Shelf expired")
        val text = node.fetchSemanticsNode().config[SemanticsProperties.Text]
            .joinToString("") { it.text }
        assertFalse("EXPANDED header live chip must not contain ellipsis", text.contains("…"))
    }

    @Test
    fun `followUp16_5 OverlayWindowHost SPLIT fallback touch bounds respect anchor-aware 204dp budget for Music and Alert`() {
        val density = 3f
        val screenWidthDp = 360f
        val zone = offCenterZone360(4f)
        // Follow-up #17 §1/§2: 76 dp effective clearance on 360 dp @ 3.0 (+4 dp anchor offset)
        // gives maxRow = 200 dp and right edge <= (360 - 76) * 3 = 852 px (retiring 858/859 px).
        val maxRow = 200f
        val maxRightPx = ((screenWidthDp - 76f) * density).toInt() // 852 px

        val music = IslandActivity.Music(
            packageName = "com.example.music",
            title = "Midnight",
            artist = "Artist",
            isPlaying = true,
            positionMs = 10_000L,
            durationMs = 180_000L
        )
        val alert = IslandActivity.Alert(
            id = "a_win",
            kind = AlertKind.VAULT_EXPIRING,
            title = "1 Shelf item(s) expired",
            subtitle = "Shelf"
        )
        val timer = IslandActivity.Timer(
            id = "t_win",
            label = "Focus",
            remainingMs = 120_000L,
            totalMs = 300_000L,
            isRunning = true
        )

        val cases = listOf(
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

        for ((label, state) in cases) {
            for (len in listOf(140f, 240f, 0f)) {
                val settings = IslandSettings(pillLengthDp = len)
                val baseMetrics = DeadZoneGeometry.resolveCompactPillMetrics(
                    primaryActivity = state.primaryActivity,
                    holeWidthDp = 27f,
                    holeHeightDp = 34f,
                    isLandscape = false,
                    slotWidthDp = settings.pillSizePreset.slotWidthDp,
                    customPillLengthDp = len,
                    screenWidthDp = screenWidthDp,
                    exemptMusicFromCustomLength = true
                )
                val expectedSplit = computeConstrainedSplitLayout(
                    screenWidthDp = screenWidthDp,
                    primaryWidthDp = baseMetrics.totalWidthDp,
                    showCompanion = true,
                    companionCount = state.companionCount,
                    anchorCenterXDp = zone.cutoutRectDp.centerX
                )
                val rect = OverlayWindowHost.computeFallbackTouchBoundsPx(state, settings, zone)
                val widthDp = rect.width() / density

                assertTrue(
                    "$label SPLIT len=$len: widthDp ($widthDp) must be <= $maxRow",
                    widthDp <= maxRow + 0.5f
                )
                assertTrue(
                    "$label SPLIT len=$len: widthDp ($widthDp) must be >= totalRowWidthDp (${expectedSplit.totalRowWidthDp})",
                    widthDp >= expectedSplit.totalRowWidthDp - 0.5f
                )
                assertTrue(
                    "$label SPLIT len=$len: rect.right (${rect.right} px) must be <= $maxRightPx px (76 dp line)",
                    rect.right <= maxRightPx + 1
                )
            }
        }
    }
}
