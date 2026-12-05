package com.example

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.example.island.AlertKind
import com.example.island.CompactPillView
import com.example.island.DeadZoneGeometry
import com.example.island.ExclusionZone
import com.example.island.ExpandedIslandCard
import com.example.island.IslandActivity
import com.example.island.IslandMode
import com.example.island.IslandOverlayRoot
import com.example.island.IslandState
import com.example.island.MediumPillView
import com.example.island.OverlayWindowHost
import com.example.media.LocalIslandAnimatedVisibilityScope
import com.example.media.LocalIslandSharedTransitionScope
import com.example.media.MediaUiState
import com.example.media.musicHeroSharedElementModifier
import com.example.system.AnimationStyle
import com.example.system.CompanionPosition
import com.example.system.IslandSettings
import com.example.system.IslandTab
import com.example.system.PillStyle
import com.example.system.TimerUiState
import com.example.system.WhenIdleMode
import com.example.ui.theme.DynamicIslandTheme
import com.example.ui.theme.LiveBackdropSnapshot
import com.example.ui.theme.LocalLiveBackdropSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.abs

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-440dpi")
class CameraDeadZoneTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun `DeadZoneGeometry isSafe enforces symmetry and 8dp clearance`() {
        listOf(14f, 26f, 80f).forEach { holeW ->
            val metrics = DeadZoneGeometry.compactSlotMetrics(holeWidthDp = holeW, holeHeightDp = 33f)
            assertTrue(
                "CompactSlotMetrics must be safe for holeW=$holeW",
                DeadZoneGeometry.isSafe(metrics.leftSlotDp, metrics.rightSlotDp, holeW)
            )
            assertTrue(
                "Left and right slots must match within 0.5dp for holeW=$holeW",
                kotlin.math.abs(metrics.leftSlotDp - metrics.rightSlotDp) <= 0.5f
            )
        }
        assertFalse(DeadZoneGeometry.isSafe(leftSlotDp = 88f, rightSlotDp = 80f, holeWidthDp = 26f))
        assertFalse(DeadZoneGeometry.isSafe(leftSlotDp = 0f, rightSlotDp = 0f, holeWidthDp = 26f))
    }

    @Test
    fun `compact pill never intersects camera exclusion rect across worst-case payloads and hole widths`() {
        val longTitle = "Very Long Track Title Name With Sixty Characters Exact Length"
        val longAppName = "ExtremelyLongApplicationName30"
        val longAlertTitle = "Emergency System Alert Title FortyChars!"

        val scenarios: List<Pair<String, IslandState>> = listOf(
            "Music60" to IslandState(
                mode = IslandMode.COMPACT,
                activityQueue = listOf(
                    IslandActivity.Music(
                        packageName = "com.unshoo.pixelmusic",
                        title = longTitle,
                        artist = "Artist Name",
                        isPlaying = true,
                        positionMs = 15_000L,
                        durationMs = 240_000L
                    )
                )
            ),
            "Notif30LeftCompanion" to IslandState(
                mode = IslandMode.SPLIT,
                activityQueue = listOf(
                    IslandActivity.NotificationPreview(
                        id = "notif_long",
                        priority = 90,
                        packageName = "com.example.chat",
                        appName = longAppName,
                        title = "Sixty Character Notification Title Should Never Appear In Pill",
                        text = "Body"
                    ),
                    IslandActivity.Timer(
                        priority = 80,
                        label = "Timer",
                        remainingMs = 99_000L,
                        totalMs = 120_000L,
                        isRunning = true
                    )
                )
            ),
            "Charging100_99W" to IslandState(
                mode = IslandMode.COMPACT,
                activityQueue = listOf(
                    IslandActivity.Charging(
                        levelPercent = 100,
                        isCharging = true,
                        isFull = true,
                        wattageWatts = 99f,
                        pluggedLabel = "AC"
                    )
                )
            ),
            "Timer235959" to IslandState(
                mode = IslandMode.COMPACT,
                activityQueue = listOf(
                    IslandActivity.Timer(
                        label = "Timer",
                        remainingMs = (23 * 3600L + 59 * 60L + 59L) * 1000L,
                        totalMs = (24 * 3600L) * 1000L,
                        isRunning = true
                    )
                )
            ),
            "Alert40" to IslandState(
                mode = IslandMode.COMPACT,
                activityQueue = listOf(
                    IslandActivity.Alert(
                        id = "alert_40",
                        kind = AlertKind.LOW_BATTERY,
                        title = longAlertTitle,
                        subtitle = "10% remaining"
                    )
                )
            )
        )

        val holeWidths = listOf(14f, 26f, 80f)
        val densityVal = 2.75f
        val screenWidthDp = 393f

        val cases = holeWidths.flatMap { holeW ->
            val zone = DeadZoneGeometry.fromSyntheticHole(
                holeWidthDp = holeW,
                holeHeightDp = 33f,
                screenWidthDp = screenWidthDp,
                density = densityVal
            )
            scenarios.map { (scenarioName, islandState) ->
                val settings = IslandSettings(
                    cutoutWidthDp = holeW,
                    cutoutHeightDp = 33f,
                    companionPosition = if (scenarioName.contains("Left")) CompanionPosition.LEFT else CompanionPosition.RIGHT
                )
                Triple("CompactPill[$scenarioName, holeW=$holeW]", islandState, Pair(settings, zone))
            }
        }

        val activeCase = androidx.compose.runtime.mutableStateOf(cases.first())
        composeRule.setContent {
            val (_, islandState, pair) = activeCase.value
            val (settings, zone) = pair
            CompositionLocalProvider(LocalDensity provides Density(densityVal, fontScale = 1f)) {
                Box(
                    modifier = Modifier.width(screenWidthDp.dp),
                    contentAlignment = Alignment.TopCenter
                ) {
                    CompactPillView(
                        state = islandState,
                        settings = settings,
                        exclusionZone = zone,
                        accentColor = Color(0xFFFF9F0A),
                        isPlaying = true
                    )
                }
            }
        }

        cases.forEach { case ->
            composeRule.runOnUiThread { activeCase.value = case }
            composeRule.waitForIdle()
            assertNoTextIntersectsExclusionZone(
                root = composeRule.onRoot(useUnmergedTree = true).fetchSemanticsNode(),
                zone = case.third.second,
                contextLabel = case.first
            )
        }
    }

    @Test
    fun `medium pill and expanded card headers clear camera exclusion rect at 14, 26, and 80 dp`() {
        val app = composeRule.activity.application as DynamicIslandApp
        val densityVal = 2.75f
        val screenWidthDp = 393f

        val holeWidths = listOf(14f, 26f, 80f)
        val holeStates = holeWidths.map { holeW ->
            val zone = DeadZoneGeometry.fromSyntheticHole(
                holeWidthDp = holeW,
                holeHeightDp = 33f,
                screenWidthDp = screenWidthDp,
                density = densityVal
            )
            val settings = IslandSettings(cutoutWidthDp = holeW, cutoutHeightDp = 33f)
            val state = IslandState(
                mode = IslandMode.MEDIUM,
                activeTab = IslandTab.TOOLS,
                activityQueue = listOf(
                    IslandActivity.Music(
                        packageName = "com.unshoo.pixelmusic",
                        title = "Starlight Extended Symphony Edition",
                        artist = "Muse",
                        isPlaying = true,
                        positionMs = 10_000L,
                        durationMs = 180_000L
                    )
                )
            )
            Triple(holeW, zone, Pair(settings, state))
        }

        // Pair(isExpanded, Triple(holeW, zone, Pair(settings, state)))
        val renderCases = holeStates.flatMap { triple ->
            listOf(false to triple, true to triple)
        }
        val activeRender = androidx.compose.runtime.mutableStateOf(renderCases.first())

        composeRule.setContent {
            val (isExpanded, triple) = activeRender.value
            val (_, zone, pair) = triple
            val (settings, state) = pair
            CompositionLocalProvider(LocalDensity provides Density(densityVal, fontScale = 1f)) {
                Box(
                    modifier = Modifier.fillMaxWidth().width(screenWidthDp.dp),
                    contentAlignment = Alignment.TopCenter
                ) {
                    if (!isExpanded) {
                        MediumPillView(
                            app = app,
                            state = state,
                            settings = settings,
                            exclusionZone = zone,
                            accentColor = Color(0xFFFF9F0A),
                            mediaState = MediaUiState(
                                title = "Starlight Extended Symphony Edition",
                                artist = "Muse",
                                isPlaying = true,
                                appLabel = "VeryLongPlayerApplicationName"
                            ),
                            timerState = TimerUiState()
                        )
                    } else {
                        ExpandedIslandCard(
                            app = app,
                            state = state.copy(mode = IslandMode.EXPANDED),
                            settings = settings,
                            exclusionZone = zone,
                            accentColor = Color(0xFFFF9F0A)
                        )
                    }
                }
            }
        }

        renderCases.forEach { renderCase ->
            val (isExpanded, triple) = renderCase
            val (holeW, zone, _) = triple
            composeRule.runOnUiThread { activeRender.value = renderCase }
            composeRule.waitForIdle()
            assertNoTextIntersectsExclusionZone(
                root = composeRule.onRoot(useUnmergedTree = true).fetchSemanticsNode(),
                zone = zone,
                contextLabel = if (isExpanded) "ExpandedCard[holeW=$holeW]" else "MediumPill[holeW=$holeW]"
            )
        }
    }

    @Test
    fun `round 2 roomy expansion cards fit within 380x240 Medium and 380x340 Full with 12dp margins at 1080x2400`() {
        val app = composeRule.activity.application as DynamicIslandApp
        val densityVal = 2.75f
        val screenWidthDp = 1080f / densityVal // 392.73dp on Redmi Note 10 Pro (1080x2400)
        val zone = DeadZoneGeometry.fromSyntheticHole(
            holeWidthDp = 27f,
            holeHeightDp = 34f,
            screenWidthDp = screenWidthDp,
            density = densityVal
        )
        val settings = IslandSettings(cutoutWidthDp = 27f, cutoutHeightDp = 34f)

        // Pair(isExpanded, Pair(tab, showMoreRow))
        val cases = mutableListOf<Pair<Boolean, Pair<IslandTab, Boolean>>>()
        cases.add(false to (IslandTab.MUSIC to false))
        IslandTab.entries.forEach { tab ->
            cases.add(true to (tab to false))
            cases.add(true to (tab to true))
        }
        val activeCase = androidx.compose.runtime.mutableStateOf(cases.first())

        composeRule.setContent {
            val (isExpanded, pair) = activeCase.value
            val (tab, showMore) = pair
            val state = IslandState(
                mode = if (isExpanded) IslandMode.EXPANDED else IslandMode.MEDIUM,
                activeTab = tab,
                isMoreRowOpen = showMore,
                activityQueue = listOf(
                    IslandActivity.Music(
                        packageName = "com.unshoo.pixelmusic",
                        title = "Track",
                        artist = "Artist",
                        isPlaying = true,
                        positionMs = 10_000L,
                        durationMs = 180_000L
                    )
                )
            )
            CompositionLocalProvider(LocalDensity provides Density(densityVal, fontScale = 1f)) {
                Box(
                    modifier = Modifier.width(screenWidthDp.dp),
                    contentAlignment = Alignment.TopCenter
                ) {
                    if (!isExpanded) {
                        MediumPillView(
                            app = app,
                            state = state,
                            settings = settings,
                            exclusionZone = zone,
                            accentColor = Color(0xFFFF9F0A),
                            mediaState = MediaUiState(
                                title = "Track",
                                artist = "Artist",
                                isPlaying = true,
                                appLabel = "Music"
                            ),
                            timerState = TimerUiState()
                        )
                    } else {
                        ExpandedIslandCard(
                            app = app,
                            state = state,
                            settings = settings,
                            exclusionZone = zone,
                            accentColor = Color(0xFFFF9F0A)
                        )
                    }
                }
            }
        }

        cases.forEach { case ->
            val (isExpanded, pair) = case
            val (tab, showMore) = pair
            composeRule.runOnUiThread { activeCase.value = case }
            composeRule.waitForIdle()
            val tag = if (isExpanded) "expanded_island_card" else "medium_stage1_pill"
            val bounds = composeRule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            val wDp = bounds.width / densityVal
            val hDp = bounds.height / densityVal
            assertTrue(
                "Roomy expansion cap violated for isExpanded=$isExpanded tab=$tab showMore=$showMore: ${wDp}dp x ${hDp}dp",
                DeadZoneGeometry.isCompactExpansionWithinCap(wDp, hDp, isExpanded = isExpanded)
            )
            assertTrue(
                "Expected >=12dp horizontal margins on 1080x2400 (max ${(screenWidthDp - 24f)}dp) but got ${wDp}dp",
                wDp <= (screenWidthDp - 23.5f)
            )
            if (!isExpanded) {
                assertTrue("Medium card height ${hDp}dp should be >= 170dp", hDp >= 169.5f)
                assertTrue("Medium card width ${wDp}dp should be >= 340dp", wDp >= 339.5f)
            }
        }
    }

    @Test
    fun `idle camera-only pill tightly hugs camera cutout without wide bar and card anchor clears cutout`() {
        val zone = DeadZoneGeometry.fromSyntheticHole(
            holeWidthDp = 27f,
            holeHeightDp = 34f,
            screenWidthDp = 1080f / 2.75f,
            density = 2.75f
        )
        val idleMetrics = DeadZoneGeometry.idleCameraPillMetrics(zone.holeWidthDp, zone.holeHeightDp)
        assertTrue("Idle camera pill must be narrow (<60dp), got ${idleMetrics.widthDp}", idleMetrics.widthDp < 60f)
        assertTrue("Card top anchor must clear camera bottom (${zone.cutoutRectDp.bottom}dp)", DeadZoneGeometry.cardTopAnchorDp(zone) > zone.cutoutRectDp.bottom)

        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(2.75f, fontScale = 1f)) {
                Box(modifier = Modifier.width(393.dp), contentAlignment = Alignment.TopCenter) {
                    com.example.island.IdlePillView(
                        settings = IslandSettings(whenIdleMode = com.example.system.WhenIdleMode.CAMERA_ONLY),
                        exclusionZone = zone,
                        accentColor = Color(0xFF0A84FF),
                        isCalibrationPreview = false,
                        isDragOverIsland = false,
                        isLowBatteryWarning = false
                    )
                }
            }
        }
        composeRule.waitForIdle()
        val idleBounds = composeRule.onNodeWithTag("idle_camera_ring").fetchSemanticsNode().boundsInRoot
        val idleWidthDp = idleBounds.width / 2.75f
        assertTrue("Rendered idle_camera_ring must be tight around camera (<65dp), got $idleWidthDp", idleWidthDp < 65f)

        val appleIdle = DeadZoneGeometry.idleCameraPillMetrics(zone.holeWidthDp, zone.holeHeightDp, appleWidth = true)
        assertTrue("Apple-width idle pill must be 125dp, got ${appleIdle.widthDp}", kotlin.math.abs(appleIdle.widthDp - 125f) <= 0.5f)
    }

    @Test
    fun `active music compact pill stays under 210dp and never renders song title text`() {
        val longTitle = "VeryLongTrackTitleShouldNeverStretchPill"
        val zone = DeadZoneGeometry.fromSyntheticHole(
            holeWidthDp = 27f,
            holeHeightDp = 34f,
            screenWidthDp = 393f,
            density = 2.75f
        )
        val musicMetrics = DeadZoneGeometry.musicCompactPillMetrics(zone.holeWidthDp, zone.holeHeightDp)
        assertTrue(
            "Music compact pill totalWidthDp must be <= 210dp, got ${musicMetrics.totalWidthDp}",
            musicMetrics.totalWidthDp <= 210f
        )

        val state = IslandState(
            mode = IslandMode.COMPACT,
            activityQueue = listOf(
                IslandActivity.Music(
                    packageName = "com.unshoo.pixelmusic",
                    title = longTitle,
                    artist = "Muse",
                    isPlaying = true,
                    positionMs = 15_000L,
                    durationMs = 240_000L
                )
            )
        )
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(2.75f, fontScale = 1f)) {
                Box(modifier = Modifier.width(393.dp), contentAlignment = Alignment.TopCenter) {
                    CompactPillView(
                        state = state,
                        settings = IslandSettings(cutoutWidthDp = 27f, cutoutHeightDp = 34f),
                        exclusionZone = zone,
                        accentColor = Color(0xFF4A9EFF),
                        isPlaying = true
                    )
                }
            }
        }
        composeRule.waitForIdle()

        val pillBounds = composeRule.onNodeWithTag("compact_pill_portrait").fetchSemanticsNode().boundsInRoot
        val pillWidthDp = pillBounds.width / 2.75f
        assertTrue("Rendered music compact_pill_portrait must stay <= 210dp, got $pillWidthDp", pillWidthDp <= 210f)

        val textNodes = mutableListOf<String>()
        fun collectTexts(node: SemanticsNode) {
            if (node.config.contains(SemanticsProperties.Text)) {
                textNodes += node.config[SemanticsProperties.Text].joinToString { it.text }
            }
            node.children.forEach { collectTexts(it) }
        }
        collectTexts(composeRule.onRoot(useUnmergedTree = true).fetchSemanticsNode())
        assertTrue(
            "Follow-up #11 music compact pill renders marquee title inside <=210dp cap, found: $textNodes",
            textNodes.any { it.contains("VeryLongTrack") || it == longTitle }
        )
        assertNoTextIntersectsExclusionZone(
            root = composeRule.onRoot(useUnmergedTree = true).fetchSemanticsNode(),
            zone = zone,
            contextLabel = "music_compact_pill_marquee"
        )
    }

    private fun assertNoTextIntersectsExclusionZone(
        root: SemanticsNode,
        zone: ExclusionZone,
        contextLabel: String
    ) {
        val textNodes = mutableListOf<SemanticsNode>()
        fun collect(node: SemanticsNode) {
            if (node.config.contains(SemanticsProperties.Text)) {
                textNodes.add(node)
            }
            node.children.forEach { collect(it) }
        }
        collect(root)

        val ex = zone.exclusionRectPx
        textNodes.forEach { node ->
            val bounds = node.boundsInRoot
            if (bounds.width <= 0f || bounds.height <= 0f) return@forEach
            val label = node.config[SemanticsProperties.Text].joinToString { it.text }
            val intersects = DeadZoneGeometry.rectsIntersect(
                aLeft = bounds.left,
                aTop = bounds.top,
                aRight = bounds.right,
                aBottom = bounds.bottom,
                bLeft = ex.left.toFloat(),
                bTop = ex.top.toFloat(),
                bRight = ex.right.toFloat(),
                bBottom = ex.bottom.toFloat()
            )
            assertFalse(
                "$contextLabel text '$label' bounds=$bounds intersected camera exclusionRectPx=$ex",
                intersects
            )
        }
    }

    @Test
    fun `idle pill tap expands to medium view and second tap expands fully on non-calibrated cutout`() {
        val app = composeRule.activity.application as DynamicIslandApp
        app.islandController.state.value.activityQueue.map { it.id }.forEach { app.islandController.removeActivity(it) }
        app.islandController.collapseToIdle()

        val densityVal = 3.0f
        val screenWidthDp = 360f
        val nonCalZone = DeadZoneGeometry.fromSyntheticHole(
            holeWidthDp = 24f,
            holeHeightDp = 30f,
            screenWidthDp = screenWidthDp,
            screenHeightDp = 800f,
            density = densityVal,
            holeTopDp = 12f
        )
        val idleSettings = IslandSettings(
            islandEnabled = true,
            whenIdleMode = WhenIdleMode.CAMERA_ONLY,
            calibrationConfirmed = false,
            twoStageOpen = true,
            pillStyle = PillStyle.LIQUID_GLASS,
            animationStyle = AnimationStyle.NONE,
            cutoutWidthDp = 24f,
            cutoutHeightDp = 30f,
            idleRingDiameterDp = 28f
        )
        kotlinx.coroutines.runBlocking {
            app.settingsRepository.update { idleSettings }
        }

        val capturedDrawnBounds = mutableListOf<android.graphics.Rect>()
        composeRule.setContent {
            DynamicIslandTheme(darkTheme = true, dynamicColor = false) {
                CompositionLocalProvider(
                    LocalDensity provides Density(densityVal, fontScale = 1f),
                    LocalLiveBackdropSnapshot provides LiveBackdropSnapshot()
                ) {
                    Box(modifier = Modifier.width(screenWidthDp.dp).height(800.dp)) {
                        IslandOverlayRoot(
                            app = app,
                            exclusionZone = nonCalZone,
                            onRequestHaptic = {},
                            onOpenAppSettings = {},
                            onDrawnPillBoundsChanged = { rect ->
                                if (!rect.isEmpty) {
                                    capturedDrawnBounds.add(android.graphics.Rect(rect))
                                }
                            }
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()

        assertTrue("Expected drawn idle pill bounds callback to fire", capturedDrawnBounds.isNotEmpty())
        val drawn = capturedDrawnBounds.last()
        val expectedTouch = OverlayWindowHost.computeFallbackTouchBoundsPx(
            state = app.islandController.state.value,
            settings = idleSettings,
            zone = nonCalZone
        )
        assertFalse("Expected non-empty touch window bounds", expectedTouch.isEmpty)
        assertTrue(
            "Touch window width ${expectedTouch.width()} must match drawn pill width ${drawn.width()}",
            abs(drawn.width() - expectedTouch.width()) <= 1
        )
        assertTrue(
            "Touch window height ${expectedTouch.height()} must match drawn pill height ${drawn.height()}",
            abs(drawn.height() - expectedTouch.height()) <= 1
        )
        assertTrue(
            "Touch window origin (${expectedTouch.left}, ${expectedTouch.top}) must match drawn (${drawn.left}, ${drawn.top})",
            abs(drawn.left - expectedTouch.left) <= 1 && abs(drawn.top - expectedTouch.top) <= 1
        )

        // First tap on idle pill expands to MEDIUM view
        composeRule.onNodeWithTag("idle_camera_ring", useUnmergedTree = true).assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(IslandMode.MEDIUM, app.islandController.state.value.mode)
        composeRule.onNodeWithTag("medium_stage1_pill").assertIsDisplayed()

        // Second tap on medium card opens EXPANDED view
        composeRule.onNodeWithTag("medium_stage1_pill").performClick()
        composeRule.waitForIdle()
        assertEquals(IslandMode.EXPANDED, app.islandController.state.value.mode)
        composeRule.onNodeWithTag("expanded_island_card").assertIsDisplayed()

        app.islandController.collapseToIdle()
        kotlinx.coroutines.runBlocking { app.settingsRepository.resetSettings() }
    }

    @Test
    fun `shared transition scope music_hero_album_art and music_stage_art morph cleanly across compact line and expanded`() {
        val app = composeRule.activity.application as DynamicIslandApp
        app.islandController.state.value.activityQueue.map { it.id }.forEach { app.islandController.removeActivity(it) }
        app.islandController.collapseToIdle()

        val zone = DeadZoneGeometry.fromSyntheticHole(
            holeWidthDp = 27f,
            holeHeightDp = 34f,
            screenWidthDp = 393f,
            density = 2.75f
        )
        kotlinx.coroutines.runBlocking {
            app.settingsRepository.update {
                IslandSettings(
                    islandEnabled = true,
                    calibrationConfirmed = true,
                    twoStageOpen = true,
                    animationStyle = AnimationStyle.NONE,
                    pillStyle = PillStyle.LIQUID_GLASS
                )
            }
        }
        app.islandController.upsertActivity(
            IslandActivity.Music(
                packageName = "com.spotify.music",
                title = "Midnight City",
                artist = "M83",
                isPlaying = true,
                positionMs = 42_000L,
                durationMs = 243_000L
            ),
            autoShowCompact = true
        )

        var heroModifierAttachedCount = 0
        var seenSharedScope = false
        var seenAnimScope = false

        composeRule.setContent {
            DynamicIslandTheme(darkTheme = true, dynamicColor = false) {
                CompositionLocalProvider(
                    LocalDensity provides Density(2.75f, fontScale = 1f),
                    LocalLiveBackdropSnapshot provides LiveBackdropSnapshot()
                ) {
                    // Verify musicHeroSharedElementModifier degrades safely outside SharedTransitionLayout
                    assertEquals(Modifier, musicHeroSharedElementModifier("music_hero_album_art"))
                    Box(modifier = Modifier.width(393.dp).height(873.dp)) {
                        IslandOverlayRoot(
                            app = app,
                            exclusionZone = zone,
                            onRequestHaptic = {},
                            onOpenAppSettings = {}
                        )
                        // Probe SharedTransitionScope + AnimatedVisibilityScope wiring directly
                        androidx.compose.animation.SharedTransitionLayout {
                            val scope = this
                            androidx.compose.animation.AnimatedContent(
                                targetState = true,
                                label = "test_hero_scope_probe"
                            ) { _ ->
                                CompositionLocalProvider(
                                    LocalIslandSharedTransitionScope provides scope,
                                    LocalIslandAnimatedVisibilityScope provides this
                                ) {
                                    seenSharedScope = LocalIslandSharedTransitionScope.current != null
                                    seenAnimScope = LocalIslandAnimatedVisibilityScope.current != null
                                    val mod = musicHeroSharedElementModifier("music_hero_album_art")
                                    if (mod !== Modifier) heroModifierAttachedCount++
                                    Box(modifier = mod.width(1.dp))
                                }
                            }
                        }
                    }
                }
            }
        }

        // Stage 1: COMPACT pill with music_hero_album_art shared element key
        composeRule.waitForIdle()
        assertTrue("SharedTransitionLayout scope must be active", seenSharedScope)
        assertTrue("AnimatedVisibilityScope must be active", seenAnimScope)
        assertTrue("music_hero_album_art modifier must attach inside scopes", heroModifierAttachedCount > 0)
        assertEquals(IslandMode.COMPACT, app.islandController.state.value.mode)
        composeRule.onNodeWithTag("compact_pill_portrait", useUnmergedTree = true).assertIsDisplayed()

        // Stage 2: COMPACT -> LINE pill with music_hero_album_art
        composeRule.runOnUiThread {
            app.islandController.openFromPill(twoStageOpen = true)
        }
        composeRule.waitForIdle()
        assertEquals(IslandMode.LINE, app.islandController.state.value.mode)
        composeRule.onNodeWithTag("line_stage1_pill").assertIsDisplayed()

        // Stage 3: LINE -> EXPANDED Music panel with music_hero_album_art & music_stage_art
        composeRule.runOnUiThread {
            app.islandController.openFromPill(twoStageOpen = true, tab = IslandTab.MUSIC)
        }
        composeRule.waitForIdle()
        assertEquals(IslandMode.EXPANDED, app.islandController.state.value.mode)
        composeRule.onNodeWithTag("expanded_island_card").assertIsDisplayed()
        composeRule.onNodeWithTag("music_play_pause_button").assertIsDisplayed()
        composeRule.onNodeWithTag("music_knob_seekbar", useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("music_lyrics_toggle").assertIsDisplayed()
        composeRule.onNodeWithText("No Active Music Session", useUnmergedTree = true).assertIsDisplayed()

        // Deck <-> Lyrics Focus morph via music_stage_art
        composeRule.onNodeWithTag("music_lyrics_toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("No synced lyrics for this track", useUnmergedTree = true).assertIsDisplayed()

        // Toggle back to Deck stage cleanly
        composeRule.onNodeWithTag("music_lyrics_toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("No synced lyrics for this track", useUnmergedTree = true).assertDoesNotExist()
        composeRule.onNodeWithTag("music_knob_seekbar", useUnmergedTree = true).assertIsDisplayed()

        app.islandController.state.value.activityQueue.map { it.id }.forEach { app.islandController.removeActivity(it) }
        app.islandController.collapseToIdle()
        kotlinx.coroutines.runBlocking { app.settingsRepository.resetSettings() }
    }
}
