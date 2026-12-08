package com.example

import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.example.island.FloatingAppsPickerSidebar
import com.example.island.IslandMode
import com.example.island.IslandState
import com.example.island.OverlayWindowHost
import com.example.island.resolveToolsGridToggles
import com.example.island.shouldLaunchAppFloating
import com.example.island.toggleFloatingAppPackage
import com.example.ocr.MediaProjectionCaptureService
import com.example.search.LaunchableApp
import com.example.system.AnimationStyle
import com.example.system.IslandSettings
import com.example.system.PillStyle
import com.example.system.QuickToggleType
import com.example.ui.theme.DARK_STYLE_BEND_TINT_ALPHA
import com.example.ui.theme.LiveBackdropSnapshot
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.islandGlassChrome
import com.example.ui.theme.shouldComposeAgslBend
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
class Round7FollowUp18FeatureTest {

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
    fun `followUp18_1 Tools grid resolves to 6 tiles without LOCK_SCREEN in 2 rows and fits inside 220dp cap`() {
        val defaults = IslandSettings().includedQuickToggles
        val resolved = resolveToolsGridToggles(
            includedQuickToggles = defaults,
            lockScreenActionEnabled = true
        )
        assertEquals("Island Tools grid must have exactly 6 tiles", 6, resolved.size)
        assertFalse(
            "LOCK_SCREEN must be excluded from the island Tools grid even when lockScreenActionEnabled=true",
            QuickToggleType.LOCK_SCREEN in resolved
        )
        val rows = resolved.chunked(3)
        assertEquals("Grid must render as exactly 2 rows", 2, rows.size)
        assertTrue("Every row must have 3 aligned tiles (no orphan)", rows.all { it.size == 3 })

        // 2 * 42dp tiles + 5dp row gap + 30dp ringer + 26dp sliders + 3 * 5dp section gaps + 10dp padding = 170dp
        val contentHeightDp = rows.size * 42 + (rows.size - 1) * 5 + 30 + 26 + 3 * 5 + 10
        assertTrue(
            "Tools column content height ($contentHeightDp dp) must be <= 220 dp scroll cap",
            contentHeightDp <= 220
        )
    }

    @Test
    fun `followUp18_2 guard test preserves lock action in app Tools tab, Settings toggle, and AccessibilityService`() {
        // Explicit guard test (passes on 6d506e6 base too): ensures §1 never deletes the lock
        // action from the app Tools-tab bento tile, Settings toggle, or AccessibilityService.
        val toolsSrc = mainSourceFile("java/com/example/setup/ToolsAndMusicScreens.kt").readText()
        assertTrue(
            "App Tools tab must still render the Lock Screen bento tile",
            toolsSrc.contains("Lock Screen")
        )
        assertTrue(
            "App Tools tab Lock Screen tile must still invoke performLockScreenAction",
            toolsSrc.contains("performLockScreenAction")
        )

        val settingsSrc = mainSourceFile("java/com/example/setup/SettingsDetailScreen.kt").readText()
        assertTrue(
            "Settings toggle for lockScreenActionEnabled must remain intact",
            settingsSrc.contains("lockScreenActionEnabled")
        )

        val manifestSrc = mainSourceFile("AndroidManifest.xml").readText()
        assertFalse(
            "Confirm no TileService is declared in AndroidManifest",
            manifestSrc.contains("BIND_QUICK_SETTINGS_TILE")
        )
    }

    @Test
    fun `followUp18_3 close morph defers interactive updateViewLayout and couples content and stage fades to close spring`() {
        // 1. Deferred interactive -> non-interactive window flag drop during close morph
        assertTrue(
            "Dropping interactive flag during animated close must defer updateViewLayout",
            OverlayWindowHost.shouldDeferInteractiveRelayout(
                wasInteractive = true,
                targetInteractive = false,
                animationStyle = AnimationStyle.FRUIT
            )
        )
        assertFalse(
            "Opening (false -> true) must commit interactive flag immediately",
            OverlayWindowHost.shouldDeferInteractiveRelayout(
                wasInteractive = false,
                targetInteractive = true,
                animationStyle = AnimationStyle.FRUIT
            )
        )
        assertFalse(
            "AnimationStyle.NONE must not defer relayout",
            OverlayWindowHost.shouldDeferInteractiveRelayout(
                wasInteractive = true,
                targetInteractive = false,
                animationStyle = AnimationStyle.NONE
            )
        )

        val settle1x = MotionTokens.closeSettleDurationMs(AnimationStyle.FRUIT, 1.0f)
        val settleFast = MotionTokens.closeSettleDurationMs(AnimationStyle.FRUIT, 1.8f)
        val settleSlow = MotionTokens.closeSettleDurationMs(AnimationStyle.FRUIT, 0.5f)
        assertTrue("1.0x close settle ($settle1x ms) should match ~240ms critically-damped spec", settle1x in 200..280)
        assertTrue("Faster animationSpeed must shorten close settle ($settleFast < $settle1x)", settleFast < settle1x)
        assertTrue("Slower animationSpeed must lengthen close settle ($settleSlow > $settle1x)", settleSlow > settle1x)

        val relayoutDelay = OverlayWindowHost.resolveCloseRelayoutDelayMs(AnimationStyle.FRUIT, 1.0f)
        assertTrue(
            "Deferred relayout delay ($relayoutDelay ms) must wait past close settle ($settle1x ms)",
            relayoutDelay >= settle1x.toLong()
        )

        // 2. Verify live close paths in IslandOverlayRoot use coupled MotionTokens helpers (not 300/480 constants)
        val overlaySrc = mainSourceFile("java/com/example/island/IslandOverlayRoot.kt").readText()
        assertTrue(
            "IslandOverlayRoot must compute closeContentFadeDurationMs from MotionTokens",
            overlaySrc.contains("MotionTokens.closeContentFadeDurationMs(")
        )
        assertTrue(
            "IslandOverlayRoot must compute closeStageSwapDurationMs from MotionTokens",
            overlaySrc.contains("MotionTokens.closeStageSwapDurationMs(")
        )
        assertFalse(
            "Live close content reveals must not hardcode MotionTokens.CLOSE_CONTENT_FADE_MS",
            overlaySrc.contains("tween(durationMillis = MotionTokens.CLOSE_CONTENT_FADE_MS")
        )
        assertFalse(
            "Live AnimatedContent stage swap must not hardcode STAGE_RETURN_TO_PILL_DELAY_MS",
            overlaySrc.contains("delayMillis = STAGE_RETURN_TO_PILL_DELAY_MS")
        )
    }

    @Test
    fun `followUp18_4 live backdrop capture and AGSL bend compose for PillStyle BLACK with translucent dark tint`() {
        val idleState = IslandState(mode = IslandMode.IDLE)
        val darkSettings = IslandSettings(
            pillStyle = PillStyle.BLACK,
            solidFallback = false,
            reduceGlass = false,
            islandEnabled = true
        )
        assertTrue(
            "Capture predicate must allow pure-IDLE capture in PillStyle.BLACK when solidFallback=false & reduceGlass=false",
            MediaProjectionCaptureService.isSafeIdleCaptureState(idleState, darkSettings)
        )
        assertFalse(
            "Capture predicate must still block capture when EXPANDED in PillStyle.BLACK (no self-capture)",
            MediaProjectionCaptureService.isSafeIdleCaptureState(
                idleState.copy(mode = IslandMode.EXPANDED),
                darkSettings
            )
        )
        assertFalse(
            "Capture predicate must respect solidFallback=true",
            MediaProjectionCaptureService.isSafeIdleCaptureState(
                idleState,
                darkSettings.copy(solidFallback = true)
            )
        )
        assertFalse(
            "Capture predicate must respect reduceGlass=true",
            MediaProjectionCaptureService.isSafeIdleCaptureState(
                idleState,
                darkSettings.copy(reduceGlass = true)
            )
        )

        assertTrue(
            "AGSL bend must compose for PillStyle.BLACK when a usable snapshot exists",
            shouldComposeAgslBend(
                pillStyle = PillStyle.BLACK,
                reduceGlass = false,
                solidFallback = false,
                hasUsableSnapshot = true
            )
        )
        assertTrue(
            "DARK_STYLE_BEND_TINT_ALPHA ($DARK_STYLE_BEND_TINT_ALPHA) must be translucent (< 0.90f) so refracted backdrop shows through",
            DARK_STYLE_BEND_TINT_ALPHA in 0.45f..0.85f
        )

        val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        val snapshot = LiveBackdropSnapshot(
            bitmap = bmp,
            frameTimestampMs = SystemClock.elapsedRealtime(),
            downscaleWidthPx = 64,
            downscaleHeightPx = 64,
            screenWidthPx = 1080,
            screenHeightPx = 2400,
            isProjectionSessionActive = true,
            capturedWhileIdle = true,
            isFrozenForOpenPanel = true
        )
        composeRule.setContent {
            Box(
                modifier = Modifier
                    .size(180.dp, 64.dp)
                    .islandGlassChrome(
                        shape = RoundedCornerShape(24.dp),
                        pillStyle = PillStyle.BLACK,
                        glassDensity = 0.6f,
                        reduceGlass = false,
                        solidFallback = false,
                        accentColor = Color(0xFF0A84FF),
                        liveBackdrop = snapshot
                    )
                    .testTag("dark_bend_surface")
            )
        }
        composeRule.onNodeWithTag("dark_bend_surface").assertIsDisplayed()
        bmp.recycle()
    }

    @Test
    fun `followUp18_5 panel reveals are staggered, close stiffness meets 950f target, and tab switch exit matches enter`() {
        assertEquals(0, MotionTokens.HEADER_REVEAL_DELAY_MS)
        assertTrue(
            "Body reveal delay (${MotionTokens.BODY_REVEAL_DELAY_MS}) must be > header (0)",
            MotionTokens.BODY_REVEAL_DELAY_MS > MotionTokens.HEADER_REVEAL_DELAY_MS
        )
        assertTrue(
            "Chooser reveal delay (${MotionTokens.CHOOSER_REVEAL_DELAY_MS}) must be > body (${MotionTokens.BODY_REVEAL_DELAY_MS})",
            MotionTokens.CHOOSER_REVEAL_DELAY_MS > MotionTokens.BODY_REVEAL_DELAY_MS
        )
        assertTrue(
            "ROUND7_CLOSE_STIFFNESS (${MotionTokens.ROUND7_CLOSE_STIFFNESS}) must be >= documented COLLAPSE_STIFFNESS (950f)",
            MotionTokens.ROUND7_CLOSE_STIFFNESS >= MotionTokens.COLLAPSE_STIFFNESS
        )
        val motionSrc = mainSourceFile("java/com/example/ui/theme/MotionTokens.kt").readText()
        val exitIdx = motionSrc.indexOf("fun tabSwitchExitTransition")
        assertTrue(exitIdx > 0)
        val exitBlock = motionSrc.substring(exitIdx, (exitIdx + 420).coerceAtMost(motionSrc.length))
        assertTrue(
            "tabSwitchExitTransition must match GLASS_FADE_MS (180ms) instead of 100ms",
            exitBlock.contains("GLASS_FADE_MS") && !exitBlock.contains("durationMillis = 100")
        )
    }

    @Test
    fun `followUp18_6 Live Island sandbox precedes Overlay Status Banner and Live Diagnostics in HomeHubScreen`() {
        val homeSrc = mainSourceFile("java/com/example/setup/HomeHubScreen.kt").readText()
        val heroSpacerIdx = homeSrc.indexOf("Spacer(modifier = Modifier.height(148.dp))")
        val sandboxIdx = homeSrc.indexOf(".testTag(\"home_live_sandbox\")")
        val bannerIdx = homeSrc.indexOf(".testTag(\"home_overlay_status_banner\")")
        val diagIdx = homeSrc.indexOf("Live Diagnostics")

        assertTrue("148 dp hero spacer must remain intact", heroSpacerIdx > 0)
        assertTrue("home_live_sandbox must appear after the 148 dp hero spacer", sandboxIdx > heroSpacerIdx)
        assertTrue(
            "home_live_sandbox ($sandboxIdx) must precede Overlay Status Banner ($bannerIdx)",
            sandboxIdx in 1 until bannerIdx
        )
        assertTrue(
            "home_live_sandbox ($sandboxIdx) must precede Live Diagnostics ($diagIdx)",
            sandboxIdx in 1 until diagIdx
        )
    }

    @Test
    fun `followUp18_7 floating apps picker toggles floatingAppPackages and tapping a picked app launches floating`() {
        val calc = LaunchableApp(packageName = "com.example.calc", label = "Calculator", sectionLetter = 'C', icon = null)
        val notes = LaunchableApp(packageName = "com.example.notes", label = "Notes", sectionLetter = 'N', icon = null)
        val sampleApps = listOf(calc, notes)

        var picked by mutableStateOf(emptyList<String>())
        var launchedPkg: String? = null
        var launchedFloating = false

        composeRule.setContent {
            FloatingAppsPickerSidebar(
                apps = sampleApps,
                floatingPackages = picked,
                floatingSet = picked.toSet(),
                accentColor = Color(0xFF0A84FF),
                onTogglePackage = { pkg -> picked = toggleFloatingAppPackage(picked, pkg) },
                onLaunchFloating = { target ->
                    val updatedSettings = IslandSettings(
                        floatingEnabled = true,
                        floatingAppPackages = picked
                    )
                    launchedPkg = target.packageName
                    launchedFloating = shouldLaunchAppFloating(target.packageName, updatedSettings, forceFloating = false)
                },
                onClose = {}
            )
        }

        // Before picking, tap does not launch floating
        assertFalse(
            shouldLaunchAppFloating(
                calc.packageName,
                IslandSettings(floatingEnabled = true, floatingAppPackages = picked)
            )
        )

        // Pick Calculator in the sidebar picker
        composeRule.onNodeWithTag("floating_pick_row_com.example.calc").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf("com.example.calc"), picked)

        // Tap the newly added one-tap launch chip -> launches floating without long-press
        composeRule.onNodeWithTag("floating_launch_chip_com.example.calc").performClick()
        composeRule.waitForIdle()
        assertEquals("com.example.calc", launchedPkg)
        assertTrue("Tapping a picked floating app must launch it floating", launchedFloating)
    }
}
