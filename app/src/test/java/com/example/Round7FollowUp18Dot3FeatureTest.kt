package com.example

import android.graphics.Bitmap
import android.graphics.Color
import com.example.ocr.MediaProjectionCaptureService
import com.example.setup.resolveLiveBendStatusText
import com.example.system.PillStyle
import com.example.ui.theme.LiveBackdropManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Round 7 Follow-Up #18.3 verification tests:
 * - Vsync-aware 3-vsync settle floor + 2-vsync hold-and-decide grace replaces hardcoded 55 ms skip floor
 * - Fast-path single frame at 30 ms on 120 Hz (under old 55 ms, over new 25 ms) is acquired & published
 * - Early single frame at 15 ms on 120 Hz (under new 25 ms floor) is held & accepted after grace (no starvation)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Round7FollowUp18Dot3FeatureTest {

    private fun mainSourceFile(relativePath: String): File {
        val direct = File("src/main/$relativePath")
        if (direct.exists()) return direct
        val nested = File("app/src/main/$relativePath")
        if (nested.exists()) return nested
        error("Could not locate main source file: $relativePath")
    }

    private fun brightTestBitmap(w: Int = 64, h: Int = 64): Bitmap =
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(84, 152, 232))
        }

    private fun assertVsyncFloorAndGraceTable(src: String) {
        assertEquals(50L, MediaProjectionCaptureService.postHideSettleFloorMs(60f))
        assertEquals(33L, MediaProjectionCaptureService.postHideSettleFloorMs(90f))
        assertEquals(25L, MediaProjectionCaptureService.postHideSettleFloorMs(120f))
        assertEquals(21L, MediaProjectionCaptureService.postHideSettleFloorMs(144f))
        assertEquals(33L, MediaProjectionCaptureService.postHideSettleGraceMs(60f))
        assertEquals(22L, MediaProjectionCaptureService.postHideSettleGraceMs(90f))
        assertEquals(17L, MediaProjectionCaptureService.postHideSettleGraceMs(120f))
        assertEquals(14L, MediaProjectionCaptureService.postHideSettleGraceMs(144f))

        // Invalid rates fall back to 60 Hz (50 ms floor / 33 ms grace)
        assertEquals(50L, MediaProjectionCaptureService.postHideSettleFloorMs(0f))
        assertEquals(50L, MediaProjectionCaptureService.postHideSettleFloorMs(-120f))
        assertEquals(50L, MediaProjectionCaptureService.postHideSettleFloorMs(Float.NaN))
        assertEquals(50L, MediaProjectionCaptureService.postHideSettleFloorMs(Float.POSITIVE_INFINITY))

        // Hardcoded 55 ms constant must be gone
        assertFalse(
            "Hardcoded LIVE_FRAME_POST_HIDE_MIN_SETTLE_MS must be deleted",
            src.contains("LIVE_FRAME_POST_HIDE_MIN_SETTLE_MS")
        )
        // Hold-and-decide LiveBackdropLoop log tokens must exist
        assertTrue(src.contains("early-frame-held"))
        assertTrue(src.contains("early-frame-superseded"))
        assertTrue(src.contains("early-frame-accepted-after-grace"))
    }

    @Test
    fun `followUp18Dot3_1 single frame at 30ms on 120Hz is acquired and published on fast path`() {
        val src = mainSourceFile("java/com/example/ocr/MediaProjectionCaptureService.kt").readText()
        assertVsyncFloorAndGraceTable(src)

        // Source assertion: acquireAndPublishLiveFrame computes floor/grace per pass from display refresh rate
        val fnStart = src.indexOf("private suspend fun acquireAndPublishLiveFrame(")
        assertTrue("acquireAndPublishLiveFrame must exist", fnStart > 0)
        val fnEnd = src.indexOf("private fun startLiveBackdropCapture(", fnStart)
        assertTrue(fnEnd > fnStart)
        val fnBody = src.substring(fnStart, fnEnd)
        assertTrue(fnBody.contains("displayRefreshRateHz("))
        assertTrue(fnBody.contains("postHideSettleFloorMs("))
        assertTrue(fnBody.contains("postHideSettleGraceMs("))

        // Behavioural: 120 Hz (floor 25 ms, grace 17 ms), ONE frame at 30 ms (under old 55 ms, over new 25 ms)
        val controller = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
        val service = controller.get()
        service.displayRefreshRateHzForTest = 120f

        var nowMs = 20_000L
        val mgr = LiveBackdropManager(clockMs = { nowMs })
        mgr.onProjectionSessionStarted()
        val hideEvents = mutableListOf<Boolean>()
        mgr.registerOverlayHideHandler { hideEvents.add(it) }

        val testBitmap = brightTestBitmap()
        var acquireCalls = 0

        val acquired: Bitmap? = runBlocking {
            val emitter = launch(Dispatchers.Default) {
                delay(30L)
                nowMs = 20_030L
                service.notifyLiveFrameAvailableForTest(atMs = nowMs)
            }
            val result = service.awaitAndCopyPostHideFrameForTest(
                manager = mgr,
                clockMs = { nowMs },
                isStillSafeIdle = { true },
                onAcquireFrame = {
                    acquireCalls++
                    testBitmap
                }
            )
            emitter.join()
            result
        }

        assertNotNull("Single 30 ms frame at 120 Hz must be acquired, not skipped", acquired)
        assertEquals(1, acquireCalls)
        assertEquals(listOf(true, false), hideEvents)

        val published = mgr.publishCapturedFrame(
            bitmap = acquired!!,
            screenWidthPx = 1080,
            screenHeightPx = 2400,
            capturedAtMs = nowMs,
            capturedWhileIdle = true
        )
        assertTrue("Published frame must succeed", published)
        val snap = mgr.snapshot.value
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

        testBitmap.recycle()
        controller.destroy()
    }

    @Test
    fun `followUp18Dot3_2 single early frame at 15ms on 120Hz is held and acquired after grace without starving`() {
        val src = mainSourceFile("java/com/example/ocr/MediaProjectionCaptureService.kt").readText()
        assertVsyncFloorAndGraceTable(src)

        // Behavioural: 120 Hz (floor 25 ms, grace 17 ms, deadline 42 ms), ONE frame at 15 ms (under floor),
        // no second frame ever arrives -> held until grace expires, then acquired and published.
        val controller = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
        val service = controller.get()
        service.displayRefreshRateHzForTest = 120f

        var nowMs = 30_000L
        val mgr = LiveBackdropManager(clockMs = { nowMs })
        mgr.onProjectionSessionStarted()
        val hideEvents = mutableListOf<Boolean>()
        mgr.registerOverlayHideHandler { hideEvents.add(it) }

        val testBitmap = brightTestBitmap()
        var acquireCalls = 0

        val acquired: Bitmap? = runBlocking {
            val emitter = launch(Dispatchers.Default) {
                delay(15L)
                nowMs = 30_015L // under 25 ms floor; NO second frame follows
                service.notifyLiveFrameAvailableForTest(atMs = nowMs)
            }
            val result = service.awaitAndCopyPostHideFrameForTest(
                manager = mgr,
                clockMs = { nowMs },
                isStillSafeIdle = { true },
                onAcquireFrame = {
                    acquireCalls++
                    testBitmap
                }
            )
            emitter.join()
            result
        }

        assertNotNull("Single 15 ms frame at 120 Hz must be accepted after grace, never starve", acquired)
        assertEquals(1, acquireCalls)
        assertEquals(listOf(true, false), hideEvents)

        val published = mgr.publishCapturedFrame(
            bitmap = acquired!!,
            screenWidthPx = 1080,
            screenHeightPx = 2400,
            capturedAtMs = nowMs,
            capturedWhileIdle = true
        )
        assertTrue("Grace-accepted frame must publish cleanly", published)
        val snap = mgr.snapshot.value
        assertTrue(snap.isProjectionSessionActive)
        assertNotNull(snap.bitmap)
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

        testBitmap.recycle()
        controller.destroy()
    }
}
