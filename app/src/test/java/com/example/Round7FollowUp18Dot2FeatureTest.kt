package com.example

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Looper
import androidx.test.core.app.ApplicationProvider
import com.example.island.AlertKind
import com.example.island.IslandActivity
import com.example.island.IslandController
import com.example.island.IslandMode
import com.example.island.IslandState
import com.example.ocr.MediaProjectionCaptureService
import com.example.ocr.MediaProjectionPromptActivity
import com.example.setup.resolveLiveBendStatusText
import com.example.setup.shouldShowGrantLiveBendAction
import com.example.system.IslandSettings
import com.example.system.PillStyle
import com.example.system.TimerEngine
import com.example.ui.theme.LiveBackdropManager
import com.example.vault.VaultDao
import com.example.vault.VaultItemEntity
import com.example.vault.VaultManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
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
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

/**
 * Round 7 Follow-Up #18.2 verification tests:
 * - Listener + generation gate replaces blind polling + drain in the live capture path (§1b)
 * - Late frames (200 ms after hide) are acquired and published, never dropped by an 83 ms window (§1b)
 * - Structured LiveBackdropLoop diagnostic logs exist across the acquisition lifecycle (§1a)
 * - Auto-resume live backdrop after a single-frame Shelf Snap without a new consent prompt (§2)
 * - Deterministic expiry & Timer Done alert deduplication (§3)
 * - Grant capture action hides immediately on session active (§4.1)
 * - In-flight consent flag resets once liveBackdropConsentAsked becomes true (§4.2)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class Round7FollowUp18Dot2FeatureTest {

    private fun mainSourceFile(relativePath: String): File {
        val direct = File("src/main/$relativePath")
        if (direct.exists()) return direct
        val nested = File("app/src/main/$relativePath")
        if (nested.exists()) return nested
        error("Could not locate main source file: $relativePath")
    }

    private fun brightTestBitmap(w: Int = 32, h: Int = 32): Bitmap =
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(84, 152, 232))
        }

    @Test
    fun `followUp18Dot2_1 live path registers listener on background handler and removes polling drains`() {
        val src = mainSourceFile("java/com/example/ocr/MediaProjectionCaptureService.kt").readText()

        val liveStartIdx = src.indexOf("private fun startLiveBackdropCapture(")
        assertTrue("startLiveBackdropCapture must exist", liveStartIdx > 0)
        val liveEndIdx = src.indexOf("private fun copyImageToBitmap(", liveStartIdx)
        assertTrue("copyImageToBitmap must follow startLiveBackdropCapture", liveEndIdx > liveStartIdx)
        val liveBody = src.substring(liveStartIdx, liveEndIdx)

        // Listener registered in startLiveBackdropCapture on the background capture handler (not main thread)
        assertTrue(
            "startLiveBackdropCapture must register setOnImageAvailableListener",
            liveBody.contains("reader.setOnImageAvailableListener(")
        )
        assertTrue(
            "Live listener must run on ensureCaptureHandler() background handler",
            liveBody.contains("val bgHandler = ensureCaptureHandler()") &&
                liveBody.contains("}, bgHandler)")
        )

        // Listener records generation bump only and does NOT call acquireLatestImage() itself
        val listenerIdx = liveBody.indexOf("reader.setOnImageAvailableListener(")
        val listenerEndIdx = liveBody.indexOf("}, bgHandler)", listenerIdx)
        assertTrue(listenerEndIdx > listenerIdx)
        val listenerBlock = liveBody.substring(listenerIdx, listenerEndIdx)
        assertTrue("Listener must bump liveFrameGeneration", listenerBlock.contains("liveFrameGeneration.incrementAndGet()"))
        assertFalse("Listener must NOT acquire frames itself", listenerBlock.contains("acquireLatestImage"))

        // Drain lines must be completely removed from the live loop and pre-morph handler
        assertFalse(
            "Drain line acquireLatestImage()?.close() must be removed from live path",
            liveBody.contains("acquireLatestImage()?.close()")
        )
        val primitiveIdx = src.indexOf("private suspend fun acquireAndPublishLiveFrame(")
        assertTrue("Shared acquireAndPublishLiveFrame primitive must exist", primitiveIdx > 0)
        val primitiveBody = src.substring(primitiveIdx, liveStartIdx)
        val beforeHideIdx = primitiveBody.indexOf("runGuardedCapturePassOrNull")
        assertTrue("runGuardedCapturePassOrNull must exist in acquireAndPublishLiveFrame", beforeHideIdx > 0)
        assertFalse(
            "Shared primitive must NOT contain a blind pass-start acquireLatestImage()?.close() drain before hide",
            primitiveBody.substring(0, beforeHideIdx).contains("acquireLatestImage()?.close()")
        )

        // Both pre-morph handler and live loop must share acquireAndPublishLiveFrame
        val preMorphIdx = liveBody.indexOf("registerPreMorphCaptureHandler")
        val loopIdx = liveBody.indexOf("liveBackdropJob = scope.launch")
        assertTrue(preMorphIdx > 0 && loopIdx > preMorphIdx)
        assertTrue(
            "Pre-morph handler must call shared acquireAndPublishLiveFrame",
            liveBody.substring(preMorphIdx, loopIdx).contains("acquireAndPublishLiveFrame(")
        )
        assertTrue(
            "Live loop must call shared acquireAndPublishLiveFrame",
            liveBody.substring(loopIdx).contains("acquireAndPublishLiveFrame(")
        )

        // Snap path keeps its own listener
        val snapIdx = src.indexOf("private fun captureSingleFrame(")
        val snapBody = src.substring(snapIdx, primitiveIdx)
        assertTrue("Single-frame snap path must keep its listener", snapBody.contains("reader.setOnImageAvailableListener("))
    }

    @Test
    fun `followUp18Dot2_2 early frame held then superseded by post-hide frame arriving 30ms after hide`() {
        // Source & constant assertions (updated for #18.3 vsync-aware floor + hold-and-decide)
        assertTrue(
            "LIVE_FRAME_WAIT_TIMEOUT_MS must be >= 500 ms (spec >= 1000 ms)",
            MediaProjectionCaptureService.LIVE_FRAME_WAIT_TIMEOUT_MS >= 1_000L
        )
        assertEquals(50L, MediaProjectionCaptureService.postHideSettleFloorMs(60f))
        assertEquals(33L, MediaProjectionCaptureService.postHideSettleFloorMs(90f))
        assertEquals(25L, MediaProjectionCaptureService.postHideSettleFloorMs(120f))
        assertEquals(21L, MediaProjectionCaptureService.postHideSettleFloorMs(144f))
        assertEquals(33L, MediaProjectionCaptureService.postHideSettleGraceMs(60f))
        assertEquals(17L, MediaProjectionCaptureService.postHideSettleGraceMs(120f))

        val src = mainSourceFile("java/com/example/ocr/MediaProjectionCaptureService.kt").readText()
        assertFalse(
            "Retired hardcoded LIVE_FRAME_POST_HIDE_MIN_SETTLE_MS constant must be deleted",
            src.contains("LIVE_FRAME_POST_HIDE_MIN_SETTLE_MS")
        )
        assertTrue(src.contains("private suspend fun awaitGenerationAndAcquire("))
        assertTrue(src.contains("liveFrameSignal.first { it > baselineGen }"))

        // Behavioural test at 120 Hz (floor 25 ms, grace 17 ms, deadline 42 ms):
        // frame 1 at 20 ms is held (< 25 ms), frame 2 at 30 ms supersedes it inside the grace window.
        val controller = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
        val service = controller.get()
        service.displayRefreshRateHzForTest = 120f
        var nowMs = 10_000L
        val mgr = LiveBackdropManager(clockMs = { nowMs })
        mgr.onProjectionSessionStarted()

        val hideEvents = mutableListOf<Boolean>()
        mgr.registerOverlayHideHandler { hideEvents.add(it) }

        val testBitmap = brightTestBitmap(64, 64)
        var acquireCalls = 0
        var acquireNowMs = 0L

        val acquired: Bitmap? = runBlocking {
            val emitter = launch(Dispatchers.Default) {
                delay(20L)
                nowMs = 10_020L // < 25 ms floor at 120 Hz -> held
                service.notifyLiveFrameAvailableForTest(atMs = nowMs)
                delay(10L)
                nowMs = 10_030L // inside 42 ms grace deadline (12 ms margin) -> supersedes frame 1
                service.notifyLiveFrameAvailableForTest(atMs = nowMs)
            }
            val result = service.awaitAndCopyPostHideFrameForTest(
                manager = mgr,
                timeoutMs = MediaProjectionCaptureService.LIVE_FRAME_WAIT_TIMEOUT_MS,
                clockMs = { nowMs },
                isStillSafeIdle = { true },
                onAcquireFrame = {
                    acquireCalls++
                    acquireNowMs = nowMs
                    testBitmap
                }
            )
            emitter.join()
            result
        }

        assertNotNull("Superseding post-hide frame arriving 30 ms after hide must be acquired", acquired)
        assertEquals("Only the superseding frame should be acquired", 1, acquireCalls)
        assertTrue(
            "Expected second frame (>= 10_030 ms) to be acquired, got $acquireNowMs",
            acquireNowMs >= 10_030L
        )
        assertEquals("Overlay must hide before capture and restore in finally", listOf(true, false), hideEvents)

        val published = mgr.publishCapturedFrame(
            bitmap = acquired!!,
            screenWidthPx = 1080,
            screenHeightPx = 2400,
            capturedAtMs = nowMs,
            capturedWhileIdle = true
        )
        assertTrue("Acquired post-hide frame must publish cleanly", published)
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

        testBitmap.recycle()
        controller.destroy()
    }

    @Test
    fun `followUp18Dot2_3 LiveBackdropLoop diagnostic log tag and required messages exist`() {
        val src = mainSourceFile("java/com/example/ocr/MediaProjectionCaptureService.kt").readText()
        assertEquals("LiveBackdropLoop", MediaProjectionCaptureService.LIVE_BACKDROP_LOOP_TAG)
        assertTrue(src.contains("LIVE_BACKDROP_LOOP_TAG = \"LiveBackdropLoop\""))

        val requiredTokens = listOf(
            "session-started",
            "virtual-display-created",
            "first-frame-acquired",
            "frame-published",
            "no-frame-timeout",
            "skip-reason=gate-closed:",
            "skip-reason=grace-active",
            "skip-reason=no-frame-in-window",
            "skip-reason=non-idle-at-publish",
            "skip-reason=uniform-black",
            "skip-reason=frozen",
            "copy-ok",
            "copy-failed:",
            "live-vd-dead",
            "get-media-projection-failed"
        )
        requiredTokens.forEach { token ->
            assertTrue("Missing required LiveBackdropLoop log token: $token", src.contains(token))
        }

        // Verify firstUnsafeIdleCaptureReason names the FIRST failing condition
        val baseSettings = IslandSettings(
            islandEnabled = true,
            solidFallback = false,
            reduceGlass = false,
            pillStyle = PillStyle.BLACK
        )
        assertEquals(
            "mode=MEDIUM",
            MediaProjectionCaptureService.firstUnsafeIdleCaptureReason(
                IslandState(mode = IslandMode.MEDIUM, isDeviceLocked = true),
                baseSettings
            )
        )
        assertEquals(
            null,
            MediaProjectionCaptureService.firstUnsafeIdleCaptureReason(
                IslandState(mode = IslandMode.IDLE),
                baseSettings
            )
        )
    }

    @Test
    fun `followUp18Dot2_4 single-frame snap auto-resumes live backdrop without new consent prompt`() {
        // Superseded in #18.5 §1c: instead of tearing down and resuming via stored grant (SecurityException
        // on Android 14+), single-frame snaps use separate fields so the live session stays alive untouched.
        val src = mainSourceFile("java/com/example/ocr/MediaProjectionCaptureService.kt").readText()
        val cleanupIdx = src.indexOf("private fun finishSingleFrameCleanup()")
        assertTrue("finishSingleFrameCleanup must exist", cleanupIdx > 0)
        val cleanupEndIdx = src.indexOf("private fun captureSingleFrame(", cleanupIdx)
        val cleanupBlock = src.substring(cleanupIdx, cleanupEndIdx)
        assertTrue("Snap cleanup must release single-frame resources", cleanupBlock.contains("releaseSingleFrameResources()"))
        assertTrue("Snap cleanup must release snap projection only", cleanupBlock.contains("releaseSnapProjectionOnly()"))
        assertTrue("Snap cleanup must keep live session running without stopSelf", cleanupBlock.contains("if (hadLiveSession)"))

        val controller = Robolectric.buildService(MediaProjectionCaptureService::class.java).create()
        val service = controller.get()
        service.singleFrameTimeoutMsForTest = 50L
        service.singleFrameStartDelayMsForTest = 0L
        service.allowNullVirtualDisplayForTimeoutTest = true

        val liveMp = org.robolectric.shadow.api.Shadow.newInstanceOf(android.media.projection.MediaProjection::class.java)
        val liveReader = android.media.ImageReader.newInstance(16, 16, android.graphics.PixelFormat.RGBA_8888, 2)
        service.attachLiveSessionForTest(liveMp, null, liveReader)

        var resumedSignalCount = 0
        service.backdropResumeCallbackForTest = { resumedSignalCount++ }

        service.beginSingleFrameCaptureForTest(
            mp = null,
            mode = MediaProjectionPromptActivity.MODE_VAULT_SCREENSHOT,
            wasLiveBackdropActive = true
        )

        val mainLooper = Shadows.shadowOf(Looper.getMainLooper())
        repeat(12) {
            if (resumedSignalCount > 0) return@repeat
            mainLooper.idleFor(Duration.ofMillis(20L))
        }
        mainLooper.idle()

        assertEquals("Live backdrop must be notified once after snap finishes", 1, resumedSignalCount)
        assertEquals(
            "activeMode must remain MODE_LIVE_BACKDROP without stopping the service",
            MediaProjectionPromptActivity.MODE_LIVE_BACKDROP,
            service.activeModeForTest()
        )
        assertTrue("Live projection must remain attached", service.liveProjectionForTest() === liveMp)
        assertFalse(
            "Service must NOT call stopSelf() while live session is active",
            Shadows.shadowOf(service).isStoppedBySelf
        )

        liveReader.close()
        controller.destroy()
    }

    @Test
    fun `followUp18Dot2_5 concurrent processExpirations emits exactly one Shelf expired inbox card`() {
        val context = ApplicationProvider.getApplicationContext<DynamicIslandApp>()
        val controller = IslandController()

        // Fake DAO with an intentional delay in moveToTrash to expose concurrent interleaving if unguarded
        val items = CopyOnWriteArrayList(
            listOf(
                VaultItemEntity(
                    id = 42L,
                    filePath = File(context.cacheDir, "expired_snap_42.png").absolutePath,
                    mimeType = "image/png",
                    displayName = "snap_42.png",
                    sourceType = "CAPTURED",
                    createdAt = 1_000L,
                    expiresAt = 2_000L,
                    isTrashed = false
                )
            )
        )
        val fakeDao = object : VaultDao {
            override fun observeActive(): Flow<List<VaultItemEntity>> = MutableStateFlow(items.filter { !it.isTrashed })
            override fun observeTrashed(): Flow<List<VaultItemEntity>> = MutableStateFlow(items.filter { it.isTrashed })
            override suspend fun getById(id: Long): VaultItemEntity? = items.firstOrNull { it.id == id }
            override suspend fun getActiveOldestFirst(): List<VaultItemEntity> = items.filter { !it.isTrashed }
            override suspend fun findExpiredActive(now: Long): List<VaultItemEntity> =
                items.filter { !it.isTrashed && it.expiresAt <= now }
            override suspend fun findReadyToPurge(now: Long): List<VaultItemEntity> = emptyList()
            override suspend fun insert(item: VaultItemEntity): Long {
                items.add(item)
                return item.id
            }
            override suspend fun moveToTrash(id: Long, now: Long, purgeAt: Long) {
                delay(40L)
                val idx = items.indexOfFirst { it.id == id }
                if (idx >= 0) {
                    items[idx] = items[idx].copy(isTrashed = true, trashedAt = now, purgeAt = purgeAt)
                }
            }
            override suspend fun restore(id: Long, newExpiresAt: Long) {}
            override suspend fun updateFilePath(id: Long, filePath: String, mimeType: String) {}
            override suspend fun deleteById(id: Long) { items.removeAll { it.id == id } }
            override suspend fun getAllSnapshot(): List<VaultItemEntity> = items.toList()
            override suspend fun clearAll() { items.clear() }
        }

        val vaultManager = VaultManager(context = context, vaultDao = fakeDao, islandController = controller)

        runBlocking {
            listOf(
                async(Dispatchers.IO) { vaultManager.processExpirations() },
                async(Dispatchers.IO) { vaultManager.processExpirations() }
            ).awaitAll()
        }

        // Also re-upsert if the same item id set were somehow re-processed (e.g. after relaunch)
        val expiryCards = controller.state.value.alertsHistory.filter { it.kind == AlertKind.VAULT_EXPIRING }
        assertEquals("Expected exactly ONE Shelf expired inbox card", 1, expiryCards.size)
        assertEquals("shelf_expired_42", expiryCards.first().id)

        // Verify deterministic id source in VaultManager (no System.currentTimeMillis() timestamp id)
        val vaultSrc = mainSourceFile("java/com/example/vault/VaultManager.kt").readText()
        assertFalse(vaultSrc.contains("shelf_expired_\${System.currentTimeMillis()}"))
        assertTrue(vaultSrc.contains("shelf_expired_\${expired.map { it.id }.sorted().joinToString(\"_\")}"))
    }

    @Test
    fun `followUp18Dot2_6 Timer Done dedupes ticker plus alarm and cross-restart alarm re-emission`() {
        val context = ApplicationProvider.getApplicationContext<DynamicIslandApp>()
        val controller = IslandController()
        val soundCount = AtomicInteger(0)

        val engine = TimerEngine(
            context = context,
            islandController = controller,
            onTimerCompletedSound = { soundCount.incrementAndGet() }
        )

        engine.setPickerDuration(hours = 0, minutes = 0, seconds = 1)
        engine.startTimer()

        // Complete via ticker path
        engine.onTimerCompletedFromAlarm(fromTicker = true)
        assertEquals(1, soundCount.get())
        assertTrue(engine.state.value.isDone)

        // Duplicate alarm delivery for the SAME run must be ignored (no second card, no second sound)
        engine.onTimerCompletedFromAlarm(fromTicker = false)
        assertEquals("Completion sound must play once", 1, soundCount.get())
        val timerDoneCards = controller.state.value.alertsHistory.filter { it.kind == AlertKind.TIMER_DONE }
        assertEquals("Expected exactly ONE Timer Done inbox card", 1, timerDoneCards.size)
        assertTrue("Deterministic id must start with alert_timer_done_", timerDoneCards.first().id.startsWith("alert_timer_done_"))

        // Cross-restart simulation: fresh TimerEngine (timerEndWallMs = 0L, isDone = false) sharing inbox
        val restartedSoundCount = AtomicInteger(0)
        val restartedEngine = TimerEngine(
            context = context,
            islandController = controller,
            onTimerCompletedSound = { restartedSoundCount.incrementAndGet() }
        )
        restartedEngine.onTimerCompletedFromAlarm(fromTicker = false)
        assertEquals(
            "Cross-restart alarm re-emission must NOT add a second Timer Done card",
            1,
            controller.state.value.alertsHistory.count { it.kind == AlertKind.TIMER_DONE }
        )
        assertEquals("Cross-restart duplicate alarm must NOT replay completion sound", 0, restartedSoundCount.get())

        // Verify timestamp ids are gone from TimerEngine
        val timerSrc = mainSourceFile("java/com/example/system/TimerEngine.kt").readText()
        assertFalse(timerSrc.contains("alert_timer_done_\${System.currentTimeMillis()}"))
        assertFalse(timerSrc.contains("alert_focus_cycle_\${System.currentTimeMillis()}"))
        assertTrue(timerSrc.contains("alert_focus_cycle_\${nextCycles}_\${if (nextIsBreak) \"break\" else \"focus\"}"))
    }

    @Test
    fun `followUp18Dot2_7 Grant capture button hides as soon as session is active`() {
        // Session active WITHOUT bitmap yet -> MUST be hidden (prevents duplicate consent tap in ~380 ms window)
        assertFalse(
            shouldShowGrantLiveBendAction(
                pillStyle = PillStyle.BLACK,
                solidFallback = false,
                isSessionActive = true,
                hasBitmap = false
            )
        )
        assertFalse(
            shouldShowGrantLiveBendAction(
                pillStyle = PillStyle.LIQUID_GLASS,
                solidFallback = false,
                isSessionActive = true,
                hasBitmap = false
            )
        )
        // Session active WITH bitmap -> hidden
        assertFalse(
            shouldShowGrantLiveBendAction(
                pillStyle = PillStyle.BLACK,
                solidFallback = false,
                isSessionActive = true,
                hasBitmap = true
            )
        )
        // Session NOT active on eligible styles with solidFallback OFF -> visible
        assertTrue(
            shouldShowGrantLiveBendAction(
                pillStyle = PillStyle.BLACK,
                solidFallback = false,
                isSessionActive = false,
                hasBitmap = false
            )
        )
        assertTrue(
            shouldShowGrantLiveBendAction(
                pillStyle = PillStyle.LIQUID_GLASS,
                solidFallback = false,
                isSessionActive = false,
                hasBitmap = false
            )
        )
        // Ineligible style or solidFallback ON -> hidden
        assertFalse(
            shouldShowGrantLiveBendAction(
                pillStyle = PillStyle.BLACK,
                solidFallback = true,
                isSessionActive = false,
                hasBitmap = false
            )
        )
        assertFalse(
            shouldShowGrantLiveBendAction(
                pillStyle = PillStyle.APPLE_GLASS,
                solidFallback = false,
                isSessionActive = false,
                hasBitmap = false
            )
        )
    }

    @Test
    fun `followUp18Dot2_8 IslandService resets liveBackdropConsentInFlight once liveBackdropConsentAsked is true`() {
        val src = mainSourceFile("java/com/example/island/IslandService.kt").readText()
        val fnIdx = src.indexOf("private fun observeLiveBackdropConsentTrigger(")
        assertTrue("observeLiveBackdropConsentTrigger must exist", fnIdx > 0)
        val fnEndIdx = src.indexOf("private fun observeStateAndSettings(", fnIdx)
        assertTrue(fnEndIdx > fnIdx)
        val fnBody = src.substring(fnIdx, fnEndIdx)

        val combineEndIdx = fnBody.indexOf(".collectLatest")
        assertTrue(combineEndIdx > 0)
        val combineBlock = fnBody.substring(0, combineEndIdx)
        assertTrue(
            "Collector must check settings.liveBackdropConsentAsked and clear liveBackdropConsentInFlight",
            combineBlock.contains("settings.liveBackdropConsentAsked") &&
                combineBlock.contains("liveBackdropConsentInFlight = false")
        )
    }
}
