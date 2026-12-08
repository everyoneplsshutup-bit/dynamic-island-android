package com.example

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import com.example.island.ApprovalPromptState
import com.example.island.IslandMode
import com.example.island.IslandState
import com.example.island.OcrSelectionState
import com.example.ocr.MediaProjectionCaptureService
import com.example.setup.resolveLiveBendStatusText
import com.example.setup.shouldShowGrantLiveBendAction
import com.example.system.IslandSettings
import com.example.system.PillStyle
import com.example.ui.theme.LiveBackdropManager
import com.example.ui.theme.shouldComposeAgslBend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.TIRAMISU])
class Round7FollowUp18Dot1FeatureTest {

    private fun mainSourceFile(relPath: String): File {
        val candidates = listOf(
            File("src/main/$relPath"),
            File("app/src/main/$relPath")
        )
        return candidates.first { it.exists() }
    }

    private fun baseEligibleSettings(style: PillStyle = PillStyle.BLACK): IslandSettings =
        IslandSettings(
            islandEnabled = true,
            pillStyle = style,
            solidFallback = false,
            reduceGlass = false,
            liveBackdropConsentAsked = false,
            liveBackdropDeclined = false
        )

    private fun brightTestBitmap(w: Int = 64, h: Int = 64): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.rgb(72, 136, 218))
        return bmp
    }

    @Test
    fun `followUp18Dot1_1 auto-trigger fires when pure IDLE, liquid-allowed, never asked, and IslandService calls launchForLiveBackdrop`() {
        val idle = IslandState(mode = IslandMode.IDLE)
        assertTrue(
            "BLACK (Dark) pure-IDLE never-asked must trigger live-backdrop consent",
            MediaProjectionCaptureService.shouldRequestLiveBackdropConsent(
                state = idle,
                settings = baseEligibleSettings(PillStyle.BLACK),
                isSessionActive = false
            )
        )
        assertTrue(
            "LIQUID_GLASS pure-IDLE never-asked must trigger live-backdrop consent",
            MediaProjectionCaptureService.shouldRequestLiveBackdropConsent(
                state = idle,
                settings = baseEligibleSettings(PillStyle.LIQUID_GLASS),
                isSessionActive = false
            )
        )

        val serviceSrc = mainSourceFile("java/com/example/island/IslandService.kt").readText()
        assertTrue(
            "IslandService must wire observeLiveBackdropConsentTrigger calling launchForLiveBackdrop",
            serviceSrc.contains("observeLiveBackdropConsentTrigger") &&
                serviceSrc.contains("MediaProjectionPromptActivity.launchForLiveBackdrop(")
        )
    }

    @Test
    fun `followUp18Dot1_2 trigger NEVER fires off-idle, with flags blocking, on APPLE_GLASS, or after ask or decline`() {
        val idle = IslandState(mode = IslandMode.IDLE)
        val okSettings = baseEligibleSettings(PillStyle.BLACK)

        // Non-IDLE modes
        for (mode in listOf(
            IslandMode.MEDIUM,
            IslandMode.EXPANDED,
            IslandMode.LINE,
            IslandMode.COMPACT,
            IslandMode.SPLIT
        )) {
            assertFalse(
                "Must not fire in mode=$mode",
                MediaProjectionCaptureService.shouldRequestLiveBackdropConsent(
                    state = idle.copy(mode = mode),
                    settings = okSettings,
                    isSessionActive = false
                )
            )
        }

        // Active cards / prompts / lock / landscape / calibration
        assertFalse(
            "Must not fire with approvalPrompt open",
            MediaProjectionCaptureService.shouldRequestLiveBackdropConsent(
                state = idle.copy(
                    approvalPrompt = ApprovalPromptState(
                        permissionKey = "ap_1",
                        title = "Allow?",
                        reason = "Detail"
                    )
                ),
                settings = okSettings,
                isSessionActive = false
            )
        )
        assertFalse(
            "Must not fire with ocrSelection open",
            MediaProjectionCaptureService.shouldRequestLiveBackdropConsent(
                state = idle.copy(
                    ocrSelection = OcrSelectionState(
                        fullText = "sample",
                        elementBounds = android.graphics.Rect(0, 0, 100, 40),
                        tokens = emptyList(),
                        startTokenIndex = 0,
                        endTokenIndex = 0,
                        anchorX = 0f,
                        anchorY = 0f
                    )
                ),
                settings = okSettings,
                isSessionActive = false
            )
        )
        assertFalse(
            "Must not fire with flashlight card open",
            MediaProjectionCaptureService.shouldRequestLiveBackdropConsent(
                state = idle.copy(isFlashlightCardOpen = true),
                settings = okSettings,
                isSessionActive = false
            )
        )
        assertFalse(
            "Must not fire while device locked",
            MediaProjectionCaptureService.shouldRequestLiveBackdropConsent(
                state = idle.copy(isDeviceLocked = true),
                settings = okSettings,
                isSessionActive = false
            )
        )
        assertFalse(
            "Must not fire during calibration preview",
            MediaProjectionCaptureService.shouldRequestLiveBackdropConsent(
                state = idle.copy(isCalibrationPreview = true),
                settings = okSettings,
                isSessionActive = false
            )
        )
        assertFalse(
            "Must not fire while landscape-hidden",
            MediaProjectionCaptureService.shouldRequestLiveBackdropConsent(
                state = idle.copy(isLandscapeHidden = true),
                settings = okSettings,
                isSessionActive = false
            )
        )

        // Settings & session gates
        assertFalse(
            MediaProjectionCaptureService.shouldRequestLiveBackdropConsent(
                state = idle,
                settings = okSettings.copy(islandEnabled = false),
                isSessionActive = false
            )
        )
        assertFalse(
            MediaProjectionCaptureService.shouldRequestLiveBackdropConsent(
                state = idle,
                settings = okSettings.copy(solidFallback = true),
                isSessionActive = false
            )
        )
        assertFalse(
            MediaProjectionCaptureService.shouldRequestLiveBackdropConsent(
                state = idle,
                settings = okSettings.copy(reduceGlass = true),
                isSessionActive = false
            )
        )
        assertFalse(
            "APPLE_GLASS must not trigger live backdrop consent",
            MediaProjectionCaptureService.shouldRequestLiveBackdropConsent(
                state = idle,
                settings = okSettings.copy(pillStyle = PillStyle.APPLE_GLASS),
                isSessionActive = false
            )
        )
        assertFalse(
            MediaProjectionCaptureService.shouldRequestLiveBackdropConsent(
                state = idle,
                settings = okSettings.copy(liveBackdropConsentAsked = true),
                isSessionActive = false
            )
        )
        assertFalse(
            MediaProjectionCaptureService.shouldRequestLiveBackdropConsent(
                state = idle,
                settings = okSettings.copy(liveBackdropDeclined = true),
                isSessionActive = false
            )
        )
        assertFalse(
            MediaProjectionCaptureService.shouldRequestLiveBackdropConsent(
                state = idle,
                settings = okSettings,
                isSessionActive = true
            )
        )
    }

    @Test
    fun `followUp18Dot1_3 session active plus published bitmap flips bend status to Live AGSL rim bend active (Dark tint)`() {
        var now = 10_000L
        val mgr = LiveBackdropManager(clockMs = { now })

        // Before session starts -> Ready status
        val before = mgr.snapshot.value
        assertFalse(before.isProjectionSessionActive)
        assertEquals(
            "Ready — grant screen capture for live bend.",
            resolveLiveBendStatusText(
                pillStyle = PillStyle.BLACK,
                solidFallback = false,
                isSessionActive = before.isProjectionSessionActive,
                hasBitmap = before.bitmap != null,
                fallbackReason = before.fallbackReason
            )
        )

        // Drive session start + publish real non-black idle bitmap
        mgr.onProjectionSessionStarted()
        val bmp = brightTestBitmap()
        val published = mgr.publishCapturedFrame(
            bitmap = bmp,
            screenWidthPx = 1080,
            screenHeightPx = 2400,
            capturedAtMs = now,
            capturedWhileIdle = true
        )
        assertTrue("Non-black pure-IDLE frame must publish", published)

        val snap = mgr.snapshot.value
        assertTrue("isProjectionSessionActive must be true", snap.isProjectionSessionActive)
        assertNotNull("Published bitmap must be non-null", snap.bitmap)
        assertTrue("Published snapshot must be usable at current timestamp", snap.isUsableAt(now))
        assertTrue(
            "AGSL bend must compose for BLACK once usable snapshot exists",
            shouldComposeAgslBend(
                pillStyle = PillStyle.BLACK,
                reduceGlass = false,
                solidFallback = false,
                hasUsableSnapshot = true
            )
        )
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

        // Fail-on-base link: IslandService trigger chain actually exists
        val serviceSrc = mainSourceFile("java/com/example/island/IslandService.kt").readText()
        assertTrue(
            "Trigger chain IslandService -> launchForLiveBackdrop must exist",
            serviceSrc.contains("launchForLiveBackdrop(")
        )
        bmp.recycle()
    }

    @Test
    fun `followUp18Dot1_4 connected trigger chain reaches startLiveBackdropCapture and pre-morph handler dispatches only when stale`() {
        val islandServiceSrc = mainSourceFile("java/com/example/island/IslandService.kt").readText()
        val promptSrc = mainSourceFile("java/com/example/ocr/MediaProjectionPromptActivity.kt").readText()
        val captureSrc = mainSourceFile("java/com/example/ocr/MediaProjectionCaptureService.kt").readText()

        // (a) IslandService -> launchForLiveBackdrop
        assertTrue(islandServiceSrc.contains("MediaProjectionPromptActivity.launchForLiveBackdrop("))
        // (b) PromptActivity MODE_LIVE_BACKDROP -> onConsentGranted() + startForegroundService
        assertTrue(
            promptSrc.contains("MODE_LIVE_BACKDROP") &&
                promptSrc.contains("onConsentGranted()") &&
                promptSrc.contains("startForegroundService")
        )
        // (c) CaptureService MODE_LIVE_BACKDROP -> startLiveBackdropCapture
        assertTrue(captureSrc.contains("MODE_LIVE_BACKDROP") && captureSrc.contains("startLiveBackdropCapture("))
        // (d) startLiveBackdropCapture -> onProjectionSessionStarted() + registerPreMorphCaptureHandler
        val fnIdx = captureSrc.indexOf("private fun startLiveBackdropCapture(")
        assertTrue(fnIdx > 0)
        val fnBody = captureSrc.substring(fnIdx, (fnIdx + 3500).coerceAtMost(captureSrc.length))
        assertTrue(fnBody.contains("onProjectionSessionStarted()"))
        assertTrue(fnBody.contains("registerPreMorphCaptureHandler"))

        // Behavioural pre-morph dispatch check: true when stale/empty, false when fresh (<= 100 ms)
        var now = 50_000L
        val mgr = LiveBackdropManager(clockMs = { now })
        mgr.onProjectionSessionStarted()
        var dispatchCount = 0
        mgr.registerPreMorphCaptureHandler { dispatchCount++ }

        assertTrue("Empty snapshot must dispatch pre-morph capture", mgr.requestPreMorphCaptureIfNeeded())
        assertEquals(1, dispatchCount)

        val bmp = brightTestBitmap()
        mgr.publishCapturedFrame(bmp, 1080, 2400, capturedAtMs = now, capturedWhileIdle = true)
        now += 60L // <= 100 ms fresh
        assertFalse("Fresh snapshot (<=100ms) must NOT dispatch pre-morph capture", mgr.requestPreMorphCaptureIfNeeded())
        assertEquals(1, dispatchCount)

        now += 150L // > 100 ms stale
        assertTrue("Stale snapshot (>100ms) must dispatch pre-morph capture", mgr.requestPreMorphCaptureIfNeeded())
        assertEquals(2, dispatchCount)
        bmp.recycle()
    }

    @Test
    fun `followUp18Dot1_5 Look screen exposes Grant capture action separate from Switch with exact visibility rules`() {
        assertTrue(shouldShowGrantLiveBendAction(PillStyle.BLACK, solidFallback = false, isSessionActive = false, hasBitmap = false))
        assertFalse(shouldShowGrantLiveBendAction(PillStyle.BLACK, solidFallback = false, isSessionActive = true, hasBitmap = false))
        assertFalse(shouldShowGrantLiveBendAction(PillStyle.BLACK, solidFallback = false, isSessionActive = true, hasBitmap = true))
        assertTrue(shouldShowGrantLiveBendAction(PillStyle.LIQUID_GLASS, solidFallback = false, isSessionActive = false, hasBitmap = false))
        assertFalse(shouldShowGrantLiveBendAction(PillStyle.LIQUID_GLASS, solidFallback = false, isSessionActive = true, hasBitmap = true))
        assertFalse(shouldShowGrantLiveBendAction(PillStyle.BLACK, solidFallback = true, isSessionActive = false, hasBitmap = false))
        assertFalse(shouldShowGrantLiveBendAction(PillStyle.APPLE_GLASS, solidFallback = false, isSessionActive = false, hasBitmap = false))

        val settingsSrc = mainSourceFile("java/com/example/setup/SettingsDetailScreen.kt").readText()
        val statusIdx = settingsSrc.indexOf(".testTag(\"look_live_bend_status\")")
        assertTrue("look_live_bend_status row must exist", statusIdx > 0)
        val nextSectionIdx = settingsSrc.indexOf("SettingsSectionHeader(\"Pill Size\")", statusIdx)
        assertTrue("Expected Pill Size section after look_live_bend_status", nextSectionIdx > statusIdx)
        val rowBlock = settingsSrc.substring(statusIdx, nextSectionIdx)

        assertTrue("Grant capture testTag must exist", rowBlock.contains(".testTag(\"look_grant_live_bend\")"))
        assertTrue("Grant capture must call launchForLiveBackdrop", rowBlock.contains("launchForLiveBackdrop(context)"))
        assertTrue("Grant capture must gate on isSafeIdleCaptureState", rowBlock.contains("isSafeIdleCaptureState("))
        assertTrue("Switch button must remain separate", rowBlock.contains(".testTag(\"look_switch_to_liquid_glass\")"))

        val switchIdx = rowBlock.indexOf("text = \"Switch\"")
        assertTrue(switchIdx > 0)
        val switchEndIdx = rowBlock.indexOf(".testTag(\"look_switch_to_liquid_glass\")", switchIdx)
        assertTrue(switchEndIdx > switchIdx)
        val switchBlock = rowBlock.substring(switchIdx, switchEndIdx)
        assertTrue(switchBlock.contains("selectPillStyle(PillStyle.LIQUID_GLASS)"))
        assertFalse("Switch button must NOT call launchForLiveBackdrop", switchBlock.contains("launchForLiveBackdrop"))
    }

    @Test
    fun `followUp18Dot1_6 auto-trigger never re-prompts after liveBackdropConsentAsked and has at least 3s idle debounce`() {
        val idle = IslandState(mode = IslandMode.IDLE)
        val askedSettings = baseEligibleSettings(PillStyle.BLACK).copy(
            liveBackdropConsentAsked = true,
            liveBackdropDeclined = false
        )

        // Granted once, then session died (isSessionActive = false) -> NO auto re-prompt
        assertFalse(
            "Must NOT auto re-prompt after a granted session later dies",
            MediaProjectionCaptureService.shouldRequestLiveBackdropConsent(
                state = idle,
                settings = askedSettings,
                isSessionActive = false
            )
        )
        // Session still active -> NO re-prompt
        assertFalse(
            MediaProjectionCaptureService.shouldRequestLiveBackdropConsent(
                state = idle,
                settings = askedSettings,
                isSessionActive = true
            )
        )
        assertTrue(
            "LIVE_BACKDROP_CONSENT_IDLE_DEBOUNCE_MS (${MediaProjectionCaptureService.LIVE_BACKDROP_CONSENT_IDLE_DEBOUNCE_MS}) must be >= 3000ms",
            MediaProjectionCaptureService.LIVE_BACKDROP_CONSENT_IDLE_DEBOUNCE_MS >= 3_000L
        )
    }
}
