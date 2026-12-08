package com.example

import android.app.Notification
import android.app.PendingIntent
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.OrientationEventListener
import android.view.Surface
import androidx.compose.animation.core.VectorConverter
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.island.DeadZoneGeometry
import com.example.island.IslandActivity
import com.example.island.IslandController
import com.example.island.IslandMode
import com.example.island.NotificationActionItem
import com.example.island.OverlayWindowHost
import com.example.notes.ClipboardMonitor
import com.example.notifications.AppIconAccentEntity
import com.example.notifications.ChannelInfoItem
import com.example.notifications.ChannelRuleEntity
import com.example.notifications.LocalTaskEntity
import com.example.notifications.NotificationActionBridge
import com.example.notifications.OtpExtractor
import com.example.notifications.SpamEvaluationInput
import com.example.notifications.SpamSuppressionEngine
import com.example.notifications.TaskConstants
import com.example.ocr.MediaProjectionCaptureService
import com.example.system.AppDatabase
import com.example.system.BatteryMonitor
import com.example.system.BatteryUiState
import com.example.system.CalendarEventSnapshot
import com.example.system.CalendarMonitor
import com.example.system.IslandSettings
import com.example.system.PillStyle
import com.example.system.TiltRotateMonitor
import com.example.system.WhenIdleMode
import com.example.ui.theme.IslandColors
import com.example.ui.theme.LIQUID_EDGE_AGSL
import com.example.ui.theme.LiveBackdropManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Round7FollowUp4FeatureTest {

    // -------------------------------------------------------------------------
    // F1: Notification actions — Approve/Deny classification, Double Confirm,
    //     PendingIntent.CanceledException graceful fallback
    // -------------------------------------------------------------------------
    @Test
    fun `f1 approve deny classification double confirm and canceled pending intent handling`() {
        val context = ApplicationProvider.getApplicationContext<Context>()

        assertTrue(NotificationActionBridge.isApproveAction("Approve sign-in"))
        assertTrue(NotificationActionBridge.isApproveAction("Allow"))
        assertTrue(NotificationActionBridge.isApproveAction("Confirm"))
        assertFalse(NotificationActionBridge.isApproveAction("Archive"))

        assertTrue(NotificationActionBridge.isDenyAction("Deny"))
        assertTrue(NotificationActionBridge.isDenyAction("Reject"))
        assertTrue(NotificationActionBridge.isDenyAction("Block"))
        assertFalse(NotificationActionBridge.isDenyAction("Reply"))

        assertTrue(NotificationActionBridge.requiresDoubleConfirm("Approve", "Bank", "Pay ₹2,500 now"))
        assertTrue(NotificationActionBridge.requiresDoubleConfirm("Allow", "Security", "Approve sign-in from Chrome"))
        assertTrue(NotificationActionBridge.requiresDoubleConfirm("Confirm", "UPI", "Transfer request"))
        assertFalse(NotificationActionBridge.requiresDoubleConfirm("Mark read", "Chat", "Hey there"))

        val nullResult = NotificationActionBridge.executeAction(
            NotificationActionItem(index = 0, title = "Approve", pendingIntent = null)
        )
        assertFalse(nullResult.success)
        assertEquals("Action unavailable", nullResult.message)

        val pi = PendingIntent.getActivity(
            context,
            901,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        pi.cancel()
        val canceledResult = NotificationActionBridge.executeAction(
            NotificationActionItem(index = 0, title = "Approve", pendingIntent = pi)
        )
        assertFalse(canceledResult.success)
        assertTrue(
            "Expected CanceledException to report expired/failed, got ${canceledResult.message}",
            canceledResult.message?.contains("expired", ignoreCase = true) == true ||
                canceledResult.message?.contains("failed", ignoreCase = true) == true
        )
    }

    // -------------------------------------------------------------------------
    // F2: Screen Recording filename Screen_YYYY-MM-DD_HHMM.mp4 + collision suffixes
    // -------------------------------------------------------------------------
    @Test
    fun `f2 screen recording filename matches Screen_YYYY-MM-DD_HHMM mp4 with collision suffix`() {
        val fixedDate = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).parse("2026-12-03 14:07")!!
        val first = MediaProjectionCaptureService.formatScreenRecordingFilename(
            date = fixedDate,
            existingNames = emptySet()
        )
        assertEquals("Screen_2026-12-03_1407.mp4", first)

        val second = MediaProjectionCaptureService.formatScreenRecordingFilename(
            date = fixedDate,
            existingNames = setOf("Screen_2026-12-03_1407.mp4")
        )
        assertEquals("Screen_2026-12-03_1407_2.mp4", second)

        val third = MediaProjectionCaptureService.formatScreenRecordingFilename(
            date = fixedDate,
            existingNames = setOf(
                "Screen_2026-12-03_1407.mp4",
                "Screen_2026-12-03_1407_2.mp4"
            )
        )
        assertEquals("Screen_2026-12-03_1407_3.mp4", third)
    }

    // -------------------------------------------------------------------------
    // F3: OTP Extractor, EXTRA_IS_SENSITIVE copy (never writes Room ClipboardDao),
    //     and lock-screen OTP redaction
    // -------------------------------------------------------------------------
    @Test
    fun `f3 sensitive otp copy sets EXTRA_IS_SENSITIVE skips ClipboardDao and redacts when locked`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val code = OtpExtractor.extract("HDFC Bank", "OTP is 739104 to authorize txn")
            assertEquals("739104", code)

            val clipMonitor = ClipboardMonitor(context, db.clipboardDao())
            clipMonitor.copySensitiveOtp(code!!)

            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip
            assertNotNull(clip)
            assertEquals("739104", clip!!.getItemAt(0).text.toString())
            val sensitiveKey = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ClipDescription.EXTRA_IS_SENSITIVE
            } else {
                "android.content.extra.IS_SENSITIVE"
            }
            assertTrue(
                "Sensitive OTP clip must mark EXTRA_IS_SENSITIVE=true",
                clip.description.extras?.getBoolean(sensitiveKey, false) == true
            )

            // Wait briefly for any async coroutine dispatch, then verify ClipboardDao remained empty
            kotlinx.coroutines.delay(80L)
            assertTrue(
                "Sensitive OTP must NEVER be persisted to ClipboardDao",
                db.clipboardDao().observeRecent().first().isEmpty()
            )

            // Verify lock-screen redaction in IslandController
            val controller = IslandController()
            controller.upsertActivity(
                IslandActivity.NotificationPreview(
                    id = "otp_notif_1",
                    packageName = "com.bank.app",
                    appName = "Bank",
                    title = "Login OTP",
                    text = "Your verification code is 739104",
                    otpCode = "739104",
                    otpExpiresAtMs = System.currentTimeMillis() + 15_000L
                )
            )
            assertTrue((controller.state.value.primaryActivity as IslandActivity.NotificationPreview).hasVisibleOtp)

            controller.setDeviceLocked(true)
            assertTrue(controller.state.value.isDeviceLocked)
            val redacted = controller.state.value.primaryActivity as IslandActivity.NotificationPreview
            assertNull(redacted.otpCode)
            assertTrue(redacted.isOtpRedacted)
            assertFalse(redacted.hasVisibleOtp)
            assertEquals("Verification code received", redacted.title)
            assertEquals("Unlock device to view", redacted.text)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // F5: App Icon Accent Extraction & Room AppIconAccentDao caching
    // -------------------------------------------------------------------------
    @Test
    fun `f5 palette extracts vibrant accent from bitmap and caches in AppIconAccentDao`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val greenBmp = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888)
            greenBmp.eraseColor(AndroidColor.rgb(37, 211, 102)) // vibrant WhatsApp green
            val extracted = IslandColors.extractVibrantColorFromBitmap(greenBmp)
            greenBmp.recycle()
            assertNotNull("Expected vibrant green accent from solid green icon", extracted)
            assertNotEquals(IslandColors.ElectricBlue, extracted)

            val dao = db.appIconAccentDao()
            val key = "com.whatsapp|12345"
            val argb = extracted!!.value.toInt()
            dao.upsert(AppIconAccentEntity(cacheKey = key, argb = argb, updatedAt = 1000L))
            val loaded = dao.get(key)
            assertNotNull(loaded)
            assertEquals(argb, loaded!!.argb)

            // Monochrome bitmap falls back gracefully
            val grayBmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
            grayBmp.eraseColor(AndroidColor.rgb(180, 180, 180))
            val monoExtracted = IslandColors.extractVibrantColorFromBitmap(grayBmp)
            grayBmp.recycle()
            assertNull(monoExtracted)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // F6: SpamSuppressionEngine burst, 30s dup, ladder, and exemptions
    // -------------------------------------------------------------------------
    @Test
    fun `f6 spam suppression engine detects 60s burst duplicate and respects otp call and allowlist exemptions`() {
        var now = 1_000_000L
        val engine = SpamSuppressionEngine(
            ownPackageName = "com.aistudio.dynamicisland.k7m2px",
            clockMs = { now }
        )
        val allowSet = setOf("com.vip.app")

        // 1st and 2nd distinct messages pass; 3rd within 60s triggers 60s burst cooldown
        val d1 = engine.evaluate(
            SpamEvaluationInput("com.spam.app", "Promo", "Deal 1", Notification.CATEGORY_MESSAGE, false, true, now),
            antiSpamEnabled = true,
            neverSuppressPackages = allowSet
        )
        assertFalse(d1.shouldSuppress)

        now += 5_000L
        val d2 = engine.evaluate(
            SpamEvaluationInput("com.spam.app", "Promo", "Deal 2", Notification.CATEGORY_MESSAGE, false, true, now),
            antiSpamEnabled = true,
            neverSuppressPackages = allowSet
        )
        assertFalse(d2.shouldSuppress)

        now += 5_000L
        val d3 = engine.evaluate(
            SpamEvaluationInput("com.spam.app", "Promo", "Deal 3", Notification.CATEGORY_MESSAGE, false, true, now),
            antiSpamEnabled = true,
            neverSuppressPackages = allowSet
        )
        assertTrue(d3.shouldSuppress)
        assertTrue(d3.isFirstTriggerOfBurst)
        assertEquals("burst_60s", d3.reason)
        assertEquals(1, engine.suppressedCountLastHour(now))

        // Duplicate normalized text within 30s suppresses immediately even on 2nd ping
        now += 200_000L
        val dup1 = engine.evaluate(
            SpamEvaluationInput("com.dup.app", "Order", "Preparing", Notification.CATEGORY_STATUS, false, true, now),
            antiSpamEnabled = true,
            neverSuppressPackages = allowSet
        )
        assertFalse(dup1.shouldSuppress)

        now += 4_000L
        val dup2 = engine.evaluate(
            SpamEvaluationInput("com.dup.app", "  order ", "PREPARING", Notification.CATEGORY_STATUS, false, true, now),
            antiSpamEnabled = true,
            neverSuppressPackages = allowSet
        )
        assertTrue(dup2.shouldSuppress)
        assertEquals("duplicate_30s", dup2.reason)

        // Exemptions: OTP, CATEGORY_CALL, neverSuppressPackages, and own app NEVER suppress
        val otpRes = engine.evaluate(
            SpamEvaluationInput("com.spam.app", "OTP", "Code 112233", Notification.CATEGORY_MESSAGE, true, true, now),
            antiSpamEnabled = true,
            neverSuppressPackages = allowSet
        )
        assertFalse(otpRes.shouldSuppress)
        assertEquals("exempt_category_or_otp", otpRes.reason)

        val callRes = engine.evaluate(
            SpamEvaluationInput("com.spam.app", "Call", "Incoming", Notification.CATEGORY_CALL, false, true, now),
            antiSpamEnabled = true,
            neverSuppressPackages = allowSet
        )
        assertFalse(callRes.shouldSuppress)

        val vipRes = engine.evaluate(
            SpamEvaluationInput("com.vip.app", "Ping", "Same", Notification.CATEGORY_MESSAGE, false, true, now),
            antiSpamEnabled = true,
            neverSuppressPackages = allowSet
        )
        assertFalse(vipRes.shouldSuppress)
        assertEquals("exempt_allowlist", vipRes.reason)

        val ownRes = engine.evaluate(
            SpamEvaluationInput("com.aistudio.dynamicisland.k7m2px", "Self", "Test", Notification.CATEGORY_MESSAGE, false, true, now),
            antiSpamEnabled = true,
            neverSuppressPackages = emptySet()
        )
        assertFalse(ownRes.shouldSuppress)
        assertEquals("exempt_allowlist", ownRes.reason)
    }

    // -------------------------------------------------------------------------
    // F8: BatteryMonitor wattage math, stale/bogus guards, trickle & ETA fields
    // -------------------------------------------------------------------------
    @Test
    fun `f8 battery monitor computes real watts rejects invalid current and preserves eta state`() {
        // 3.5A * 4.2V = 14.7W
        val fastWatts = BatteryMonitor.computeWatts(currentMicroAmps = 3_500_000, voltageMilliVolts = 4200)
        assertNotNull(fastWatts)
        assertEquals(14.7f, fastWatts!!, 0.05f)

        // Negative sign convention on some kernels should still produce positive magnitude
        val negSignWatts = BatteryMonitor.computeWatts(currentMicroAmps = -2_000_000, voltageMilliVolts = 4000)
        assertNotNull(negSignWatts)
        assertEquals(8.0f, negSignWatts!!, 0.05f)

        // Invalid readings rejected cleanly
        assertNull(BatteryMonitor.computeWatts(0, 4200))
        assertNull(BatteryMonitor.computeWatts(Int.MIN_VALUE, 4200))
        assertNull(BatteryMonitor.computeWatts(1_000_000, 0))
        assertNull(BatteryMonitor.computeWatts(200_000_000, 5000)) // > 150W outlier rejected

        val uiState = BatteryUiState(
            levelPercent = 65,
            isCharging = true,
            isFull = false,
            pluggedLabel = "Fast AC",
            wattageWatts = 24.5f,
            isTrickleCharging = false,
            estimatedMinutesToFull = 34,
            isEstimatingChargeTime = false
        )
        assertEquals(34, uiState.estimatedMinutesToFull)
        assertEquals(24.5f, uiState.wattageWatts!!, 0.01f)
    }

    // -------------------------------------------------------------------------
    // F10: ChannelRuleDao persistence & ChannelInfoItem compoundKey / block check
    // -------------------------------------------------------------------------
    @Test
    fun `f10 channel rule dao persists per channel mute state and package fallback`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.channelRuleDao()
            val info = ChannelInfoItem(
                packageName = "com.example.chat",
                channelId = "promo_ch",
                channelName = "Promotions",
                importance = android.app.NotificationManager.IMPORTANCE_NONE
            )
            assertEquals("com.example.chat|promo_ch", info.compoundKey)
            assertTrue(info.isSystemBlocked)

            dao.upsert(
                ChannelRuleEntity(
                    compoundKey = info.compoundKey,
                    packageName = info.packageName,
                    channelId = info.channelId,
                    channelName = info.channelName,
                    muted = true,
                    mutedAt = 42_000L
                )
            )
            // Package-wide fallback key for MIUI channels=empty
            dao.upsert(
                ChannelRuleEntity(
                    compoundKey = "com.miui.app|",
                    packageName = "com.miui.app",
                    channelId = "",
                    channelName = "All notifications",
                    muted = false,
                    mutedAt = 0L
                )
            )

            val mutedList = dao.observeMuted().first()
            assertEquals(1, mutedList.size)
            assertEquals("com.example.chat|promo_ch", mutedList.first().compoundKey)

            dao.setMuted("com.example.chat|promo_ch", muted = false, mutedAt = 0L)
            assertFalse(dao.getByKey("com.example.chat|promo_ch")!!.muted)
            assertTrue(dao.observeMuted().first().isEmpty())
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // F12: CalendarMonitor URL extraction & Join <= 5 min rule + Controller sync
    // -------------------------------------------------------------------------
    @Test
    fun `f12 calendar monitor extracts meeting urls and enables Join strictly inside 5 minutes`() {
        val meetUrl = CalendarMonitor.extractMeetingUrl(
            location = "https://meet.google.com/abc-defg-hij",
            description = "Monthly sync"
        )
        assertEquals("https://meet.google.com/abc-defg-hij", meetUrl)

        val zoomUrl = CalendarMonitor.extractMeetingUrl(
            location = "Conf Room",
            description = "Join here: https://us04web.zoom.us/j/123456789?pwd=xyz)."
        )
        assertEquals("https://us04web.zoom.us/j/123456789?pwd=xyz", zoomUrl)

        val now = 1_700_000_000_000L
        val snapshotSoon = CalendarEventSnapshot(
            eventId = 77L,
            title = "Design Review",
            startTimeMs = now + 4 * 60_000L,
            endTimeMs = now + 34 * 60_000L,
            location = "",
            meetingUrl = meetUrl,
            calendarEventUri = Uri.parse("content://com.android.calendar/events/77")
        )
        assertEquals(4, snapshotSoon.minutesUntilStart(now))
        assertTrue(snapshotSoon.isJoinEnabled(now))

        val snapshotLater = snapshotSoon.copy(startTimeMs = now + 22 * 60_000L)
        assertEquals(22, snapshotLater.minutesUntilStart(now))
        assertFalse(snapshotLater.isJoinEnabled(now))

        // Controller sync keeps quiet in IDLE until expanded (autoShowCompact = false)
        val controller = IslandController()
        controller.syncCalendarEvent(snapshotSoon)
        assertEquals(IslandMode.IDLE, controller.state.value.mode)
        assertTrue(controller.state.value.activityQueue.any { it is IslandActivity.CalendarEvent })
        controller.syncCalendarEvent(null)
        assertFalse(controller.state.value.activityQueue.any { it is IslandActivity.CalendarEvent })
    }

    // -------------------------------------------------------------------------
    // F14: Landscape hide + portrait return queue TTL (60s OTP / 120s normal)
    // -------------------------------------------------------------------------
    @Test
    fun `f14 landscape hides island and drains queued notifications respecting ttl and active keys`() {
        val controller = IslandController()
        controller.expand()
        assertEquals(IslandMode.EXPANDED, controller.state.value.mode)

        controller.setLandscapeHidden(true)
        assertTrue(controller.state.value.isLandscapeHidden)
        assertEquals(IslandMode.IDLE, controller.state.value.mode)

        // Incoming notifications while hidden in landscape do not pop the pill
        val normalFresh = IslandActivity.NotificationPreview(
            id = "n_fresh",
            notificationKey = "key_fresh",
            packageName = "com.msg",
            appName = "Messages",
            title = "Alex",
            text = "Ping"
        )
        controller.upsertActivity(normalFresh, autoShowCompact = true)
        assertEquals(IslandMode.IDLE, controller.state.value.mode)

        val baseMs = 5_000_000L
        val otpExpired = IslandActivity.NotificationPreview(
            id = "otp_old",
            notificationKey = "key_otp_old",
            packageName = "com.bank",
            appName = "Bank",
            title = "Code",
            text = "123456",
            otpCode = "123456"
        )
        val dismissedInShade = IslandActivity.NotificationPreview(
            id = "n_dismissed",
            notificationKey = "key_gone",
            packageName = "com.msg",
            appName = "Messages",
            title = "Gone",
            text = "Cleared from shade"
        )

        controller.queueWhileLandscape(normalFresh, dwellMs = 2000L, autoExpand = false, isOtp = false, nowMs = baseMs)
        controller.queueWhileLandscape(otpExpired, dwellMs = 4500L, autoExpand = false, isOtp = true, nowMs = baseMs)
        controller.queueWhileLandscape(dismissedInShade, dwellMs = 2000L, autoExpand = false, isOtp = false, nowMs = baseMs)

        // Drain 90s later: OTP (>60s) & dismissed key go to missed; normal (<120s & active) replays
        val (toReplay, missed) = controller.drainQueuedAfterPortraitReturn(
            activeSystemKeys = setOf("key_fresh", "key_otp_old"),
            nowMs = baseMs + 90_000L
        )
        assertEquals(listOf("n_fresh"), toReplay.map { it.activity.id })
        assertEquals(setOf("otp_old", "n_dismissed"), missed.map { it.activity.id }.toSet())

        controller.setLandscapeHidden(false)
        assertFalse(controller.state.value.isLandscapeHidden)
    }

    // -------------------------------------------------------------------------
    // F15: Local-only Tasks CRUD & strict <= 4 visible rows constant
    // -------------------------------------------------------------------------
    @Test
    fun `f15 task constants and TaskDao enforce 4 visible island rows cap and full crud`() = runBlocking {
        assertEquals(4, TaskConstants.MAX_VISIBLE_ISLAND_ROWS)
        assertEquals(4, TaskConstants.MAX_TASKS)
        assertEquals(50, TaskConstants.MAX_STORED_TASKS)

        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.taskDao()
            repeat(6) { idx ->
                dao.upsert(
                    LocalTaskEntity(
                        id = "task_$idx",
                        title = "Task #$idx",
                        isDone = false,
                        createdAt = 1000L + idx,
                        sortOrder = idx
                    )
                )
            }
            assertEquals(6, dao.countAll())
            assertEquals(6, dao.countIncomplete())

            val islandVisibleSlice = dao.observeIncomplete().first().take(TaskConstants.MAX_VISIBLE_ISLAND_ROWS)
            assertEquals(4, islandVisibleSlice.size)

            dao.setDone("task_0", true)
            assertEquals(5, dao.countIncomplete())
            dao.deleteById("task_1")
            assertEquals(5, dao.countAll())
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // 16th Feature: Tilt-to-Rotate target classification, 700ms hold, and guards
    // -------------------------------------------------------------------------
    @Test
    fun `16th tilt rotate monitor classifies angles requires 700ms hold and clears on portrait or otp`() {
        assertEquals(Surface.ROTATION_270, TiltRotateMonitor.classifyTiltTargetRotation(90))
        assertEquals(Surface.ROTATION_90, TiltRotateMonitor.classifyTiltTargetRotation(270))
        assertNull(TiltRotateMonitor.classifyTiltTargetRotation(180))
        assertNull(TiltRotateMonitor.classifyTiltTargetRotation(OrientationEventListener.ORIENTATION_UNKNOWN))
        assertTrue(TiltRotateMonitor.isPortraitOrFlat(0))
        assertTrue(TiltRotateMonitor.isPortraitOrFlat(350))
        assertFalse(TiltRotateMonitor.isPortraitOrFlat(90))

        val context = ApplicationProvider.getApplicationContext<Context>()
        Settings.System.putInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0)

        var clock = 10_000L
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val monitor = TiltRotateMonitor(context, scope, clockMs = { clock })
        try {
            monitor.updateGuards(
                featureEnabled = true,
                portraitScreen = true,
                landscapeHidden = false,
                activeOtpVisible = false
            )

            // Initial sample starts hold timer (< 700ms -> not visible yet)
            monitor.handleOrientationSample(90)
            assertFalse(monitor.state.value.visible)

            clock += 400L
            monitor.handleOrientationSample(95)
            assertFalse(monitor.state.value.visible)

            // Crossing 700ms surfaces the Tilt-to-Rotate chip with ROTATION_270
            clock += 350L
            monitor.handleOrientationSample(92)
            assertTrue(monitor.state.value.visible)
            assertEquals(Surface.ROTATION_270, monitor.state.value.targetRotation)

            // Returning flat hides immediately
            monitor.handleOrientationSample(5)
            assertFalse(monitor.state.value.visible)

            // Active OTP hides / blocks chip
            clock += 1000L
            monitor.handleOrientationSample(270)
            clock += 800L
            monitor.handleOrientationSample(270)
            assertTrue(monitor.state.value.visible)
            assertEquals(Surface.ROTATION_90, monitor.state.value.targetRotation)

            monitor.updateGuards(
                featureEnabled = true,
                portraitScreen = true,
                landscapeHidden = false,
                activeOtpVisible = true
            )
            assertFalse(monitor.state.value.visible)
        } finally {
            monitor.stop()
            scope.cancel()
        }
    }

    // -------------------------------------------------------------------------
    // Room Migrations: MIGRATION_1_2 -> MIGRATION_2_3 schema & data preservation
    // -------------------------------------------------------------------------
    @Test
    fun `room migrations 1 to 2 to 3 preserve rows and validate cleanly under Room`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_test_${System.nanoTime()}.db"
        context.deleteDatabase(dbName)

        try {
            // 1. Open v1 database manually and create exact v1 tables + seed rows
            val config = SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS `notifications_inbox` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `notificationKey` TEXT NOT NULL, `packageName` TEXT NOT NULL, `appName` TEXT NOT NULL, `title` TEXT NOT NULL, `text` TEXT NOT NULL, `category` TEXT NOT NULL, `channelId` TEXT NOT NULL, `channelName` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, `isRead` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `app_rules` (`packageName` TEXT NOT NULL, `appName` TEXT NOT NULL, `allowIslandPreview` INTEGER NOT NULL, `isExemptFromAutoCollapse` INTEGER NOT NULL, `allowFloatingWindow` INTEGER NOT NULL, PRIMARY KEY(`packageName`))")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `notes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `content` TEXT NOT NULL, `isPinned` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `voice_memos` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `filePath` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `clipboard_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `content` TEXT NOT NULL, `contentHash` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `saved_links` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `urlOrUri` TEXT NOT NULL, `title` TEXT NOT NULL, `itemType` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `vault_items` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `filePath` TEXT NOT NULL, `mimeType` TEXT NOT NULL, `displayName` TEXT NOT NULL, `sourceType` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `expiresAt` INTEGER NOT NULL, `isTrashed` INTEGER NOT NULL, `trashedAt` INTEGER, `purgeAt` INTEGER)")
                    }

                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()

            val helper = FrameworkSQLiteOpenHelperFactory().create(config)
            val sqliteDb = helper.writableDatabase
            sqliteDb.execSQL(
                "INSERT INTO notifications_inbox (notificationKey, packageName, appName, title, text, category, channelId, channelName, timestamp, isRead) VALUES ('k1', 'com.test', 'Test', 'Hello', 'Body', 'msg', 'ch1', 'General', 1000, 0)"
            )

            // 2. Apply MIGRATION_1_2 and seed a v2 local_tasks row using the fixed entity schema
            AppDatabase.MIGRATION_1_2.migrate(sqliteDb)
            sqliteDb.execSQL(
                "INSERT INTO local_tasks (id, title, isDone, createdAt, sortOrder) VALUES ('uuid-task-1', 'Migrated Task', 1, 5555, 0)"
            )
            sqliteDb.execSQL(
                "INSERT INTO channel_rules (compoundKey, packageName, channelId, channelName, muted, mutedAt) VALUES ('com.test|ch1', 'com.test', 'ch1', 'General', 1, 1234)"
            )

            // 3. Apply MIGRATION_2_3 directly and check migrated rows & schema
            AppDatabase.MIGRATION_2_3.migrate(sqliteDb)
            sqliteDb.execSQL("PRAGMA user_version = 3")
            sqliteDb.close()
            helper.close()

            // 4. Open via Room v3 without calling fallbackToDestructiveMigration — Room verifies exact schema!
            val roomDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
                .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3)
                .allowMainThreadQueries()
                .build()
            try {
                val tasks = roomDb.taskDao().observeAll().first()
                assertEquals(1, tasks.size)
                assertEquals("uuid-task-1", tasks.first().id)
                assertEquals("Migrated Task", tasks.first().title)
                assertTrue(tasks.first().isDone)

                val muted = roomDb.channelRuleDao().observeMuted().first()
                assertEquals(1, muted.size)
                assertEquals("com.test|ch1", muted.first().compoundKey)
                assertEquals(1234L, muted.first().mutedAt)

                val inbox = roomDb.notificationDao().observeAll().first()
                assertEquals(1, inbox.size)
                assertEquals("", inbox.first().statusBadge)
                assertEquals(0, inbox.first().suppressedCount)

                roomDb.appIconAccentDao().upsert(AppIconAccentEntity("com.test|1", 0xFF00AAFF.toInt(), 999L))
                assertEquals(0xFF00AAFF.toInt(), roomDb.appIconAccentDao().get("com.test|1")?.argb)
            } finally {
                roomDb.close()
            }
        } finally {
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `room migration 1_2 creates correct local_tasks TEXT id isDone mutedAt and app_icon_accents directly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_v1_direct_${System.nanoTime()}.db"
        context.deleteDatabase(dbName)
        try {
            val config = SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(1) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS `notifications_inbox` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `notificationKey` TEXT NOT NULL, `packageName` TEXT NOT NULL, `appName` TEXT NOT NULL, `title` TEXT NOT NULL, `text` TEXT NOT NULL, `category` TEXT NOT NULL, `channelId` TEXT NOT NULL, `channelName` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, `isRead` INTEGER NOT NULL)")
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
            val helper = FrameworkSQLiteOpenHelperFactory().create(config)
            val sqliteDb = helper.writableDatabase
            try {
                AppDatabase.MIGRATION_1_2.migrate(sqliteDb)

                val taskCols = mutableMapOf<String, String>()
                sqliteDb.query("PRAGMA table_info(`local_tasks`)").use { c ->
                    val nameIdx = c.getColumnIndex("name")
                    val typeIdx = c.getColumnIndex("type")
                    while (c.moveToNext()) {
                        taskCols[c.getString(nameIdx)] = c.getString(typeIdx)
                    }
                }
                assertEquals("TEXT", taskCols["id"])
                assertTrue(taskCols.containsKey("isDone"))
                assertTrue(taskCols.containsKey("sortOrder"))
                assertFalse(taskCols.containsKey("isCompleted"))

                val chCols = mutableSetOf<String>()
                sqliteDb.query("PRAGMA table_info(`channel_rules`)").use { c ->
                    val nameIdx = c.getColumnIndex("name")
                    while (c.moveToNext()) chCols.add(c.getString(nameIdx))
                }
                assertTrue(chCols.contains("mutedAt"))

                var accentTableExists = false
                sqliteDb.query("SELECT name FROM sqlite_master WHERE type='table' AND name='app_icon_accents'").use { c ->
                    accentTableExists = c.moveToFirst()
                }
                assertTrue(accentTableExists)
            } finally {
                sqliteDb.close()
                helper.close()
            }
        } finally {
            context.deleteDatabase(dbName)
        }
    }

    @Test
    fun `room legacy v2 with isCompleted upgrades cleanly to v3 via MIGRATION_2_3`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val dbName = "migration_legacy_v2_${System.nanoTime()}.db"
        context.deleteDatabase(dbName)
        try {
            val config = SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(object : SupportSQLiteOpenHelper.Callback(2) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        db.execSQL("CREATE TABLE IF NOT EXISTS `notifications_inbox` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `notificationKey` TEXT NOT NULL, `packageName` TEXT NOT NULL, `appName` TEXT NOT NULL, `title` TEXT NOT NULL, `text` TEXT NOT NULL, `category` TEXT NOT NULL, `channelId` TEXT NOT NULL, `channelName` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, `isRead` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `app_rules` (`packageName` TEXT NOT NULL, `appName` TEXT NOT NULL, `allowIslandPreview` INTEGER NOT NULL, `isExemptFromAutoCollapse` INTEGER NOT NULL, `allowFloatingWindow` INTEGER NOT NULL, PRIMARY KEY(`packageName`))")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `channel_rules` (`compoundKey` TEXT NOT NULL, `packageName` TEXT NOT NULL, `channelId` TEXT NOT NULL, `channelName` TEXT NOT NULL, `muted` INTEGER NOT NULL, PRIMARY KEY(`compoundKey`))")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `local_tasks` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `isCompleted` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `notes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `content` TEXT NOT NULL, `isPinned` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `voice_memos` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `title` TEXT NOT NULL, `filePath` TEXT NOT NULL, `durationMs` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `clipboard_history` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `content` TEXT NOT NULL, `contentHash` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `saved_links` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `urlOrUri` TEXT NOT NULL, `title` TEXT NOT NULL, `itemType` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)")
                        db.execSQL("CREATE TABLE IF NOT EXISTS `vault_items` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `filePath` TEXT NOT NULL, `mimeType` TEXT NOT NULL, `displayName` TEXT NOT NULL, `sourceType` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `expiresAt` INTEGER NOT NULL, `isTrashed` INTEGER NOT NULL, `trashedAt` INTEGER, `purgeAt` INTEGER)")
                    }
                    override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
                })
                .build()
            val helper = FrameworkSQLiteOpenHelperFactory().create(config)
            val sqliteDb = helper.writableDatabase
            sqliteDb.execSQL("INSERT INTO local_tasks (title, isCompleted, createdAt) VALUES ('Legacy Row', 1, 7777)")
            AppDatabase.MIGRATION_2_3.migrate(sqliteDb)
            sqliteDb.execSQL("PRAGMA user_version = 3")
            sqliteDb.close()
            helper.close()

            val roomDb = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
                .addMigrations(AppDatabase.MIGRATION_1_2, AppDatabase.MIGRATION_2_3)
                .allowMainThreadQueries()
                .build()
            try {
                val tasks = roomDb.taskDao().observeAll().first()
                assertEquals(1, tasks.size)
                assertEquals("Legacy Row", tasks.first().title)
                assertTrue(tasks.first().isDone)
            } finally {
                roomDb.close()
            }
        } finally {
            context.deleteDatabase(dbName)
        }
    }

    // -------------------------------------------------------------------------
    // Step 1: LiveBackdropManager self-capture guard, sparse dedupe,
    //         FLAG_SECURE/SurfaceView black fallback, stale >1200ms, lock fallback
    // -------------------------------------------------------------------------
    @Test
    fun `live backdrop self capture guard dedupe black frame and stale fallbacks work`() = runBlocking {
        var now = 5_000L
        val mgr = LiveBackdropManager(clockMs = { now })

        // Self-capture guard hides before capture and restores in finally even on exception
        val hideEvents = mutableListOf<Boolean>()
        mgr.registerOverlayHideHandler { hideEvents.add(it) }
        mgr.runGuardedCapturePass {
            assertTrue(mgr.snapshot.value.isCapturingOverlayHidden)
            "ok"
        }
        assertFalse(mgr.snapshot.value.isCapturingOverlayHidden)
        assertEquals(listOf(true, false), hideEvents)

        hideEvents.clear()
        runCatching {
            mgr.runGuardedCapturePass<Unit> { error("capture boom") }
        }
        assertFalse(mgr.snapshot.value.isCapturingOverlayHidden)
        assertEquals(listOf(true, false), hideEvents)

        // Identical frame sparse hash skips redraw; changed frame publishes
        val redBmp1 = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(AndroidColor.rgb(210, 40, 40)) }
        assertTrue(mgr.publishCapturedFrame(redBmp1, 1080, 2400, now))
        assertTrue(mgr.isLiveFrameUsableNow())

        val redBmp2 = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(AndroidColor.rgb(210, 40, 40)) }
        assertFalse(mgr.publishCapturedFrame(redBmp2, 1080, 2400, now + 50L))
        assertTrue(mgr.isLiveFrameUsableNow())

        val blueBmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(AndroidColor.rgb(30, 120, 240)) }
        now += 100L
        assertTrue(mgr.publishCapturedFrame(blueBmp, 1080, 2400, now))
        assertTrue(mgr.isLiveFrameUsableNow())

        // Stale frame (> 1200ms) falls back to blur-only
        now += 1_300L
        assertTrue(mgr.evaluateStaleness(now))
        assertTrue(mgr.snapshot.value.isStale)
        assertNull(mgr.snapshot.value.bitmap)
        assertFalse(mgr.isLiveFrameUsableNow())

        // Recover with fresh frame, then test uniform-black FLAG_SECURE / SurfaceView fallback
        val freshBmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(AndroidColor.rgb(40, 200, 90)) }
        assertTrue(mgr.publishCapturedFrame(freshBmp, 1080, 2400, now))
        assertTrue(mgr.isLiveFrameUsableNow())

        val blackBmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(AndroidColor.BLACK) }
        now += 40L
        assertTrue(mgr.publishCapturedFrame(blackBmp, 1080, 2400, now))
        assertTrue(mgr.snapshot.value.isUniformBlack)
        assertNull(mgr.snapshot.value.bitmap)
        assertFalse(mgr.isLiveFrameUsableNow())

        // Lock-screen drops session to blur-only
        val unlockedBmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(AndroidColor.rgb(90, 90, 220)) }
        now += 40L
        assertTrue(mgr.publishCapturedFrame(unlockedBmp, 1080, 2400, now))
        mgr.setDeviceLocked(true)
        assertNull(mgr.snapshot.value.bitmap)
        assertFalse(mgr.isLiveFrameUsableNow())
    }

    @Test
    fun `followUp9 capture loop stops when any panel opens and produces no frames while open`() {
        var now = 10_000L
        val mgr = LiveBackdropManager(clockMs = { now })
        mgr.onProjectionSessionStarted()
        val controller = IslandController()
        val settings = com.example.system.IslandSettings(
            islandEnabled = true,
            solidFallback = false,
            reduceGlass = false,
            pillStyle = com.example.system.PillStyle.LIQUID_GLASS
        )

        // Start in IDLE: capture is permitted and clean idle frame publishes
        assertEquals(IslandMode.IDLE, controller.state.value.mode)
        assertTrue(com.example.ocr.MediaProjectionCaptureService.isSafeIdleCaptureState(controller.state.value, settings))
        val idleBmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(AndroidColor.rgb(45, 140, 210)) }
        assertTrue(mgr.publishCapturedFrame(idleBmp, 1080, 2400, now, capturedWhileIdle = true))
        val frozenHash = mgr.snapshot.value.sparseHash

        // Open MEDIUM (IDLE -> MEDIUM): capture gating immediately becomes false and backdrop freezes
        controller.openFromPill(twoStageOpen = true)
        assertEquals(IslandMode.MEDIUM, controller.state.value.mode)
        assertFalse(com.example.ocr.MediaProjectionCaptureService.isSafeIdleCaptureState(controller.state.value, settings))
        assertFalse(com.example.ocr.MediaProjectionCaptureService.isActivelyCapturingBackdrop.value)
        mgr.onPanelOpened()
        assertTrue(mgr.snapshot.value.isFrozenForOpenPanel)

        // Attempt to publish another frame while MEDIUM or EXPANDED is open -> rejected, bitmap recycled, hash unchanged
        val openPanelBmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(AndroidColor.rgb(220, 60, 120)) }
        now += 250L
        assertFalse(mgr.publishCapturedFrame(openPanelBmp, 1080, 2400, now, capturedWhileIdle = false))
        assertTrue(openPanelBmp.isRecycled)
        assertEquals(frozenHash, mgr.snapshot.value.sparseHash)

        // Expand further to EXPANDED & open flashlight card -> capture still stopped
        controller.expand()
        assertEquals(IslandMode.EXPANDED, controller.state.value.mode)
        assertFalse(com.example.ocr.MediaProjectionCaptureService.isSafeIdleCaptureState(controller.state.value, settings))

        controller.collapseToIdle()
        assertEquals(IslandMode.IDLE, controller.state.value.mode)
        assertTrue(com.example.ocr.MediaProjectionCaptureService.isSafeIdleCaptureState(controller.state.value, settings))

        controller.setFlashlightCardOpen(true)
        assertFalse(com.example.ocr.MediaProjectionCaptureService.isSafeIdleCaptureState(controller.state.value, settings))
        controller.setFlashlightCardOpen(false)
        assertTrue(com.example.ocr.MediaProjectionCaptureService.isSafeIdleCaptureState(controller.state.value, settings))
    }

    @Test
    fun `followUp9 open panel uses frozen idle frame across long duration and falls back cleanly to blur-only without idle frame`() {
        var now = 20_000L
        val mgr = LiveBackdropManager(clockMs = { now })
        mgr.onProjectionSessionStarted()

        // Case 1: Session started while panel already open (no clean idle frame) -> clean blur-only fallback
        mgr.onPanelOpened()
        assertNull(mgr.snapshot.value.bitmap)
        assertFalse(mgr.snapshot.value.isFrozenForOpenPanel)
        assertFalse(mgr.isLiveFrameUsableNow())

        // Even if an accidental non-idle frame arrives, it is discarded -> stays blur-only
        val dirtyBmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(AndroidColor.rgb(180, 90, 40)) }
        assertFalse(mgr.publishCapturedFrame(dirtyBmp, 1080, 2400, now, capturedWhileIdle = false))
        assertTrue(dirtyBmp.isRecycled)
        assertNull(mgr.snapshot.value.bitmap)
        assertFalse(mgr.isLiveFrameUsableNow())

        // Case 2: Return to IDLE, capture clean idle frame, then open panel and hold open for 5s (> 1200ms)
        mgr.onPanelClosed()
        now += 100L
        val cleanIdleBmp = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888).apply { eraseColor(AndroidColor.rgb(65, 175, 115)) }
        assertTrue(mgr.publishCapturedFrame(cleanIdleBmp, 1080, 2400, now, capturedWhileIdle = true))
        mgr.onPanelOpened()

        now += 5_000L
        assertFalse(mgr.evaluateStaleness(now))
        assertTrue(mgr.snapshot.value.isFrozenForOpenPanel)
        assertTrue(cleanIdleBmp === mgr.snapshot.value.bitmap)
        assertTrue(mgr.isLiveFrameUsableNow())

        // Closing panel unfreezes so fresh idle captures can resume
        mgr.onPanelClosed()
        assertFalse(mgr.snapshot.value.isFrozenForOpenPanel)
        assertTrue(mgr.isLiveFrameUsableNow())
    }

    // -------------------------------------------------------------------------
    // F3 expiry: expireOtp clears otpCode from queue & history and collapses pill
    // -------------------------------------------------------------------------
    @Test
    fun `f3 otp expiry clears state and collapses pill`() {
        val controller = IslandController()
        controller.upsertActivity(
            IslandActivity.NotificationPreview(
                id = "otp_exp_1",
                packageName = "com.bank.app",
                appName = "Bank",
                title = "Bank OTP",
                text = "Your OTP is 482910",
                otpCode = "482910",
                otpExpiresAtMs = System.currentTimeMillis() + 60_000L
            ),
            autoShowCompact = true
        )
        controller.expand()
        assertEquals(IslandMode.EXPANDED, controller.state.value.mode)
        assertEquals("482910", (controller.state.value.primaryActivity as IslandActivity.NotificationPreview).otpCode)

        controller.expireOtp("otp_exp_1")
        assertEquals(IslandMode.IDLE, controller.state.value.mode)
        assertTrue(controller.state.value.activityQueue.none { it.id == "otp_exp_1" })
        val hist = controller.state.value.notificationsHistory.first { it.id == "otp_exp_1" }
        assertNull(hist.otpCode)
        assertEquals(0L, hist.otpExpiresAtMs)
    }

    // -------------------------------------------------------------------------
    // F6 exact ladder (60s -> extend once 5m -> 3rd burst 15m) + per-app list
    // -------------------------------------------------------------------------
    @Test
    fun `f6 exact cooldown ladder 60s extend once 5m third burst 15m and per app list`() {
        var now = 2_000_000L
        val engine = SpamSuppressionEngine(ownPackageName = "com.aistudio.dynamicisland.k7m2px", clockMs = { now })

        // Burst #1 -> 60s cooldown
        engine.evaluate(SpamEvaluationInput("com.chat.spam", "T", "1", Notification.CATEGORY_MESSAGE, false, true, now, "ChatSpam"), true, emptySet())
        now += 2_000L
        engine.evaluate(SpamEvaluationInput("com.chat.spam", "T", "2", Notification.CATEGORY_MESSAGE, false, true, now, "ChatSpam"), true, emptySet())
        now += 2_000L
        val b1 = engine.evaluate(SpamEvaluationInput("com.chat.spam", "T", "3", Notification.CATEGORY_MESSAGE, false, true, now, "ChatSpam"), true, emptySet())
        assertTrue(b1.shouldSuppress)
        assertEquals(now + 60_000L, b1.cooldownUntilMs)

        // Post during cooldown -> extends ONCE to 5m
        now += 10_000L
        val ext1 = engine.evaluate(SpamEvaluationInput("com.chat.spam", "T", "4", Notification.CATEGORY_MESSAGE, false, true, now, "ChatSpam"), true, emptySet())
        assertTrue(ext1.shouldSuppress)
        val expectedExtendedUntil = now + 300_000L
        assertEquals(expectedExtendedUntil, ext1.cooldownUntilMs)

        // Another post during same cooldown does NOT extend again
        now += 20_000L
        val ext2 = engine.evaluate(SpamEvaluationInput("com.chat.spam", "T", "5", Notification.CATEGORY_MESSAGE, false, true, now, "ChatSpam"), true, emptySet())
        assertTrue(ext2.shouldSuppress)
        assertEquals(expectedExtendedUntil, ext2.cooldownUntilMs)

        // After cooldown expires, next notification passes normally & counter resets
        now = expectedExtendedUntil + 1_000L
        val afterCooldown = engine.evaluate(SpamEvaluationInput("com.chat.spam", "T", "6", Notification.CATEGORY_MESSAGE, false, true, now, "ChatSpam"), true, emptySet())
        assertFalse(afterCooldown.shouldSuppress)

        // Trigger Burst #2 + cooldown expiry, then Burst #3 within 10m -> 15m cooldown
        now += 1_000L
        engine.evaluate(SpamEvaluationInput("com.chat.spam", "T", "7", Notification.CATEGORY_MESSAGE, false, true, now, "ChatSpam"), true, emptySet())
        now += 1_000L
        val b2 = engine.evaluate(SpamEvaluationInput("com.chat.spam", "T", "8", Notification.CATEGORY_MESSAGE, false, true, now, "ChatSpam"), true, emptySet())
        assertTrue(b2.shouldSuppress)
        assertEquals(now + 60_000L, b2.cooldownUntilMs)

        now += 65_000L
        engine.evaluate(SpamEvaluationInput("com.chat.spam", "T", "9", Notification.CATEGORY_MESSAGE, false, true, now, "ChatSpam"), true, emptySet())
        now += 1_000L
        engine.evaluate(SpamEvaluationInput("com.chat.spam", "T", "10", Notification.CATEGORY_MESSAGE, false, true, now, "ChatSpam"), true, emptySet())
        now += 1_000L
        val b3 = engine.evaluate(SpamEvaluationInput("com.chat.spam", "T", "11", Notification.CATEGORY_MESSAGE, false, true, now, "ChatSpam"), true, emptySet())
        assertTrue(b3.shouldSuppress)
        assertEquals(now + 900_000L, b3.cooldownUntilMs)

        val perApp = engine.suppressedPerAppLastHour(now)
        assertEquals(1, perApp.size)
        assertEquals("ChatSpam", perApp.first().appName)
        assertEquals(5, perApp.first().countLastHour)
    }

    // -------------------------------------------------------------------------
    // F8 labels, F12 description-first + strict providers + dismissal expiry,
    // F15 ordering + 24h cleanup, 16th Tier A/B rotation
    // -------------------------------------------------------------------------
    @Test
    fun `f8 labels and f12 strict meeting url description first and dismissal expiry`() {
        assertEquals("Fast charging", BatteryMonitor.resolvePluggedLabel(isCharging = true, watts = 18.4f))
        assertEquals("Slow charging", BatteryMonitor.resolvePluggedLabel(isCharging = true, watts = 4.2f))
        assertEquals("Charging", BatteryMonitor.resolvePluggedLabel(isCharging = true, watts = 10.0f))
        assertEquals("Charging", BatteryMonitor.resolvePluggedLabel(isCharging = true, watts = null))
        assertEquals("Battery", BatteryMonitor.resolvePluggedLabel(isCharging = false, watts = null))

        // Description is checked BEFORE location
        val descFirst = CalendarMonitor.extractMeetingUrl(
            location = "https://meet.google.com/loc-abcd-efg",
            description = "Use https://teams.microsoft.com/l/meetup-join/room1"
        )
        assertEquals("https://teams.microsoft.com/l/meetup-join/room1", descFirst)

        // Generic non-meeting URLs must be rejected (catch-all removed)
        assertNull(
            CalendarMonitor.extractMeetingUrl(
                location = "https://example.com/agenda",
                description = "Read https://docs.company.internal/notes before sync"
            )
        )

        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val cal = CalendarMonitor(ApplicationProvider.getApplicationContext(), scope)
        try {
            val now = 10_000_000L
            cal.dismissEvent(eventId = 55L, endTimeMs = now + 60_000L)
            assertTrue(cal.isEventDismissed(55L, now + 30_000L))
            assertFalse(cal.isEventDismissed(55L, now + 60_001L))
        } finally {
            cal.stop()
            scope.cancel()
        }
    }

    @Test
    fun `f15 consistent ordering and deleteCompletedOlderThan 24h`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.taskDao()
            val now = 10_000_000_000L
            dao.upsert(LocalTaskEntity(id = "t_b", title = "B", isDone = false, createdAt = now - 5_000L, sortOrder = 1))
            dao.upsert(LocalTaskEntity(id = "t_a", title = "A", isDone = false, createdAt = now - 2_000L, sortOrder = 0))
            dao.upsert(LocalTaskEntity(id = "t_old_done", title = "OldDone", isDone = true, createdAt = now - 90_000_000L, sortOrder = 0))
            dao.upsert(LocalTaskEntity(id = "t_new_done", title = "NewDone", isDone = true, createdAt = now - 1_000_000L, sortOrder = 0))

            val incIds = dao.observeIncomplete().first().map { it.id }
            val allActiveIds = dao.observeAll().first().filter { !it.isDone }.map { it.id }
            assertEquals(allActiveIds, incIds)
            assertEquals(listOf("t_a", "t_b"), incIds)

            val deleted = dao.deleteCompletedOlderThan(now - 86_400_000L)
            assertEquals(1, deleted)
            val remainingIds = dao.observeAll().first().map { it.id }.toSet()
            assertFalse(remainingIds.contains("t_old_done"))
            assertTrue(remainingIds.contains("t_new_done"))
            assertTrue(remainingIds.contains("t_a"))
        } finally {
            db.close()
        }
    }

    @Test
    fun `16th tier A toggles ACCELEROMETER_ROTATION to 1 and tier B invokes activity callback`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        Settings.System.putInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0)
        var clock = 50_000L
        var canWrite = false
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val monitor = TiltRotateMonitor(
            context = context,
            scope = scope,
            clockMs = { clock },
            orientationProvider = { Configuration.ORIENTATION_PORTRAIT },
            canWriteProvider = { canWrite }
        )
        try {
            // Tier B when WRITE_SETTINGS is not granted and MainActivity callback attached
            canWrite = false
            val tierBCalls = mutableListOf<Boolean>()
            monitor.attachActivityFallback { tierBCalls.add(it) }
            assertTrue(monitor.onRotateChipTapped())
            assertEquals(listOf(true), tierBCalls)
            assertTrue(monitor.state.value.isLockedLandscape)
            assertTrue(monitor.onRotateChipTapped())
            assertEquals(listOf(true, false), tierBCalls)
            assertFalse(monitor.state.value.isLockedLandscape)

            // Tier A when WRITE_SETTINGS is granted: sets ACCELEROMETER_ROTATION = 1
            monitor.detachActivityFallback()
            canWrite = true
            assertTrue(monitor.onRotateChipTapped())
            assertEquals(
                1,
                Settings.System.getInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0)
            )
            assertTrue(monitor.state.value.isVerifyingRotation)
            assertEquals("Rotating…", monitor.state.value.statusMessage)
        } finally {
            monitor.stop()
            scope.cancel()
        }
    }

    // -------------------------------------------------------------------------
    // Follow-up #7: Idle tap -> Medium -> Expanded, exact cutout touch bounds,
    //               and expanded bend-glass shader visibility invariants
    // -------------------------------------------------------------------------
    @Test
    fun `idle tap routes through medium before expanded while split still steps via line`() {
        val controller = IslandController()
        assertEquals(IslandMode.IDLE, controller.state.value.mode)

        // First tap on idle pill opens medium view
        controller.openFromPill(twoStageOpen = true)
        assertEquals(IslandMode.MEDIUM, controller.state.value.mode)

        // Second tap opens expanded view fully
        controller.openFromPill(twoStageOpen = true)
        assertEquals(IslandMode.EXPANDED, controller.state.value.mode)

        // Single-stage open goes straight from IDLE -> EXPANDED
        controller.collapseToIdle()
        controller.openFromPill(twoStageOpen = false)
        assertEquals(IslandMode.EXPANDED, controller.state.value.mode)
    }

    @Test
    fun `touch window fallback bounds match exact drawn pill geometry across arbitrary cutouts`() {
        val cutoutA = DeadZoneGeometry.fromSyntheticHole(
            holeWidthDp = 24f,
            holeHeightDp = 30f,
            screenWidthDp = 360f,
            screenHeightDp = 800f,
            density = 3.0f,
            holeTopDp = 12f
        )
        val settingsCam = IslandSettings(
            whenIdleMode = WhenIdleMode.CAMERA_ONLY,
            idleRingDiameterDp = 26f,
            appleWidthIdlePill = false
        )
        val ringRect = OverlayWindowHost.computeFallbackTouchBoundsPx(
            state = com.example.island.IslandState(mode = IslandMode.IDLE),
            settings = settingsCam,
            zone = cutoutA
        )
        // S11 / §4-2: Drawn ring stays 26dp, while IDLE touch window expands to >=48dp (144px @ 3.0x) centered on ring
        assertTrue("Expected IDLE ring touch width >= 144px, got ${ringRect.width()}", ringRect.width() >= 144)
        assertTrue("Expected IDLE ring touch height >= 144px, got ${ringRect.height()}", ringRect.height() >= 144)

        val settingsApple = settingsCam.copy(appleWidthIdlePill = true)
        val appleRect = OverlayWindowHost.computeFallbackTouchBoundsPx(
            state = com.example.island.IslandState(mode = IslandMode.IDLE),
            settings = settingsApple,
            zone = cutoutA
        )
        assertEquals((125f * 3f).toInt(), appleRect.width())
        assertTrue("Expected IDLE apple pill touch height >= 144px, got ${appleRect.height()}", appleRect.height() >= 144)

        // Expanded & Hidden modes yield empty touch bounds (drawing window handles expanded directly)
        val expandedRect = OverlayWindowHost.computeFallbackTouchBoundsPx(
            state = com.example.island.IslandState(mode = IslandMode.EXPANDED),
            settings = settingsCam,
            zone = cutoutA
        )
        assertTrue(expandedRect.isEmpty)

        val hiddenRect = OverlayWindowHost.computeFallbackTouchBoundsPx(
            state = com.example.island.IslandState(mode = IslandMode.IDLE),
            settings = settingsCam.copy(whenIdleMode = WhenIdleMode.HIDDEN),
            zone = cutoutA
        )
        assertTrue(hiddenRect.isEmpty)
    }

    @Test
    fun `expanded liquid glass shader scales rim width proportionally and keeps bend defaults`() {
        assertTrue(LIQUID_EDGE_AGSL.contains("float rimWidth = clamp(minHalf * 0.22, 28.0, 72.0);"))
        assertTrue(LIQUID_EDGE_AGSL.contains("float specBand = max(rimWidth * 0.45, 14.0);"))
        assertTrue(LIQUID_EDGE_AGSL.contains("uniform float iBendScale;"))
        assertTrue(LIQUID_EDGE_AGSL.contains("uniform float iChroma;"))
        assertTrue(
            IslandColors.glassAlphaRange(PillStyle.LIQUID_GLASS, 0.5f, false).first <= 0.34f
        )
    }

    @Test
    fun `followUp10 collapseToIdle with queued activity lands on IDLE for safe capture`() {
        val controller = IslandController()
        val settings = com.example.system.IslandSettings(
            islandEnabled = true,
            solidFallback = false,
            reduceGlass = false,
            pillStyle = PillStyle.LIQUID_GLASS
        )

        // Enqueue active Music + Timer activities (queued background activities)
        controller.upsertActivity(
            IslandActivity.Music(
                packageName = "com.spotify.music",
                title = "Midnight City",
                artist = "M83",
                isPlaying = true,
                positionMs = 15_000L,
                durationMs = 240_000L
            ),
            autoShowCompact = true
        )
        controller.upsertActivity(
            IslandActivity.Timer(
                id = "timer_7",
                label = "Focus",
                remainingMs = 120_000L,
                totalMs = 300_000L,
                isRunning = true
            ),
            autoShowCompact = true
        )
        controller.expand()
        assertEquals(IslandMode.EXPANDED, controller.state.value.mode)

        // Regular collapse() falls back to SPLIT/COMPACT when activities are queued
        controller.collapse()
        assertTrue(
            "Expected collapse() to land on COMPACT or SPLIT, got ${controller.state.value.mode}",
            controller.state.value.mode == IslandMode.COMPACT || controller.state.value.mode == IslandMode.SPLIT
        )
        assertFalse(
            com.example.ocr.MediaProjectionCaptureService.isSafeIdleCaptureState(controller.state.value, settings)
        )

        // Re-expand and call collapseToIdle() (used by Shelf Snap & Record) -> lands strictly on IDLE
        controller.expand()
        assertEquals(IslandMode.EXPANDED, controller.state.value.mode)
        controller.collapseToIdle()
        assertEquals(IslandMode.IDLE, controller.state.value.mode)
        assertTrue(
            com.example.ocr.MediaProjectionCaptureService.isSafeIdleCaptureState(controller.state.value, settings)
        )
    }

    @Test
    fun `followUp10 captureSingleFrame timeout with no frame cleans up shows error banner and resumes backdrop`() {
        val app = ApplicationProvider.getApplicationContext<com.example.DynamicIslandApp>()
        val controller = org.robolectric.Robolectric.buildService(com.example.ocr.MediaProjectionCaptureService::class.java).create()
        val service = controller.get()
        var backdropResumed = false
        service.singleFrameTimeoutMsForTest = 60L
        service.singleFrameStartDelayMsForTest = 0L
        service.allowNullVirtualDisplayForTimeoutTest = true
        service.backdropResumeCallbackForTest = { backdropResumed = true }

        app.liveBackdropManager.onProjectionSessionStarted()
        app.liveBackdropManager.onPanelOpened()

        service.beginSingleFrameCaptureForTest(
            mp = null,
            mode = com.example.ocr.MediaProjectionPromptActivity.MODE_VAULT_SCREENSHOT,
            wasLiveBackdropActive = true
        )
        assertTrue(
            "Single-frame resources should be active while waiting for frame",
            service.hasActiveSingleFrameResourcesForTest()
        )

        // Advance Robolectric main looper virtual clock past 60ms timeout so coroutine timeout fires deterministically
        val mainLooper = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
        repeat(12) {
            if (!service.hasActiveSingleFrameResourcesForTest()) return@repeat
            mainLooper.idleFor(java.time.Duration.ofMillis(25L))
        }
        mainLooper.idle()

        assertFalse("Expected single-frame resources released after timeout", service.hasActiveSingleFrameResourcesForTest())
        assertTrue("Expected ImageReader closed on timeout", service.imageReaderCloseCountForTest >= 1)
        assertEquals("", service.activeModeForTest())
        assertTrue("Expected live backdrop resume signal after timeout", backdropResumed)
        assertEquals(
            com.example.ocr.MediaProjectionCaptureService.SCREENSHOT_FAILED_BANNER,
            app.islandController.state.value.statusBanner
        )

        controller.destroy()
    }

    @Test
    fun `followUp10 pressing Shelf Snap twice in a row leaks nothing and keeps island usable`() {
        val app = ApplicationProvider.getApplicationContext<com.example.DynamicIslandApp>()
        val controller = org.robolectric.Robolectric.buildService(com.example.ocr.MediaProjectionCaptureService::class.java).create()
        val service = controller.get()
        service.singleFrameTimeoutMsForTest = 80L
        service.singleFrameStartDelayMsForTest = 250L
        service.allowNullVirtualDisplayForTimeoutTest = true

        // First Shelf Snap tap
        app.islandController.collapseToIdle()
        service.beginSingleFrameCaptureForTest(
            mp = null,
            mode = com.example.ocr.MediaProjectionPromptActivity.MODE_VAULT_SCREENSHOT
        )
        assertTrue(service.hasActiveSingleFrameResourcesForTest())
        assertEquals(0, service.imageReaderCloseCountForTest)

        // Second Shelf Snap tap immediately before first finishes -> must release first ImageReader immediately
        app.islandController.collapseToIdle()
        service.beginSingleFrameCaptureForTest(
            mp = null,
            mode = com.example.ocr.MediaProjectionPromptActivity.MODE_VAULT_SCREENSHOT
        )
        assertTrue(
            "Expected first ImageReader to be closed before creating second, got ${service.imageReaderCloseCountForTest}",
            service.imageReaderCloseCountForTest >= 1
        )

        // Advance Robolectric main looper virtual clock so second request times out and cleans up completely
        val mainLooper = org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper())
        repeat(16) {
            if (!service.hasActiveSingleFrameResourcesForTest()) return@repeat
            mainLooper.idleFor(java.time.Duration.ofMillis(25L))
        }
        mainLooper.idle()

        assertFalse("Expected zero leaked single-frame resources", service.hasActiveSingleFrameResourcesForTest())
        assertTrue(
            "Expected both ImageReaders closed, got ${service.imageReaderCloseCountForTest}",
            service.imageReaderCloseCountForTest >= 2
        )
        assertEquals("", service.activeModeForTest())

        // Verify island remains fully interactive after back-to-back captures
        app.islandController.openFromPill(twoStageOpen = true)
        assertEquals(IslandMode.MEDIUM, app.islandController.state.value.mode)
        app.islandController.expand()
        assertEquals(IslandMode.EXPANDED, app.islandController.state.value.mode)
        app.islandController.collapseToIdle()
        assertEquals(IslandMode.IDLE, app.islandController.state.value.mode)

        controller.destroy()
    }

    @Test
    fun `followUp10 pill stays visible through close with post-close grace and zero spring overshoot`() = kotlinx.coroutines.runBlocking {
        // 1. Critically damped close spring & smooth content fade duration
        assertEquals(1.0f, com.example.ui.theme.MotionTokens.ROUND7_CLOSE_DAMPING, 0.0001f)
        assertTrue(
            "Expected CLOSE_CONTENT_FADE_MS in 240..360ms, got ${com.example.ui.theme.MotionTokens.CLOSE_CONTENT_FADE_MS}",
            com.example.ui.theme.MotionTokens.CLOSE_CONTENT_FADE_MS in 240..360
        )

        // Sample vectorized close spring from 1f -> 0f across 1000ms and assert ZERO overshoot below 0f
        val closeSpec = com.example.ui.theme.MotionTokens.round7CloseSpec<Float>(
            style = com.example.system.AnimationStyle.FRUIT,
            durationScale = 1.0f
        ).vectorize(Float.VectorConverter)
        val initialVec = androidx.compose.animation.core.AnimationVector1D(1f)
        val targetVec = androidx.compose.animation.core.AnimationVector1D(0f)
        val zeroVel = androidx.compose.animation.core.AnimationVector1D(0f)
        var minVal = Float.POSITIVE_INFINITY
        for (ms in 0L..1000L step 8L) {
            val v = closeSpec.getValueFromNanos(ms * 1_000_000L, initialVec, targetVec, zeroVel).value
            if (v < minVal) minVal = v
        }
        assertTrue("Expected critically damped close spring with no overshoot below 0f, min=$minVal", minVal >= -0.0005f)

        // 2. Post-close grace period blocks capture hiding for 650ms after onPanelClosed()
        var now = 50_000L
        val mgr = LiveBackdropManager(clockMs = { now })
        mgr.onProjectionSessionStarted()
        mgr.onPanelOpened()
        mgr.onPanelClosed()
        assertTrue(mgr.isWithinPostCloseGrace())

        var hideCalledCount = 0
        val skipped = mgr.runGuardedCapturePassOrNull(
            setOverlayHidden = { hideCalledCount++ },
            captureBlock = { "should_not_run" }
        )
        assertNull("Capture pass must be skipped inside post-close grace window", skipped)
        assertEquals("Overlay content must not be hidden inside post-close grace window", 0, hideCalledCount)

        // After 650ms grace elapses, guarded capture pass runs normally
        now += LiveBackdropManager.POST_CLOSE_CAPTURE_GRACE_MS
        assertFalse(mgr.isWithinPostCloseGrace())
        val executed = mgr.runGuardedCapturePassOrNull(
            setOverlayHidden = { hideCalledCount++ },
            captureBlock = { "captured" }
        )
        assertEquals("captured", executed)
        assertEquals(2, hideCalledCount) // hide(true) + hide(false)

        // 3. OverlayWindowHost hides content via graphicsLayer alpha and never sets drawingComposeView to View.INVISIBLE
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<com.example.DynamicIslandApp>()
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.Main.immediate)
        val host = OverlayWindowHost(
            serviceContext = app,
            scope = scope,
            preferAccessibilityOverlay = false,
            pullDownFractionState = androidx.compose.runtime.mutableFloatStateOf(0f),
            liveExclusionZone = kotlinx.coroutines.flow.MutableStateFlow(null),
            crossWindowBlurSupported = kotlinx.coroutines.flow.MutableStateFlow(true),
            onBlurSupportedChanged = {},
            onSelectModePoint = { _, _ -> }
        )
        try {
            host.setOverlayVisualHiddenForCapture(true)
            assertTrue(host.isContentHiddenForCaptureForTest())
            host.drawingViewForTest()?.let { dv ->
                assertEquals(android.view.View.VISIBLE, dv.visibility)
            }
            host.setOverlayVisualHiddenForCapture(false)
            assertFalse(host.isContentHiddenForCaptureForTest())
        } finally {
            host.detach()
        }
    }

    // =========================================================================
    // Follow-up #11 regression tests (11 tests)
    // =========================================================================

    @Test
    fun `followUp11_1 close with queued activity honors 1500ms grace zero overshoot and zero idle blink`(): Unit = kotlinx.coroutines.runBlocking {
        assertEquals(1500L, LiveBackdropManager.POST_CLOSE_CAPTURE_GRACE_MS)
        assertEquals(300, com.example.ui.theme.MotionTokens.CLOSE_CONTENT_FADE_MS)

        var now = 100_000L
        val mgr = LiveBackdropManager(clockMs = { now })
        mgr.onProjectionSessionStarted()
        mgr.onPanelOpened()
        mgr.onPanelClosed()

        // Still guarded at 1499ms
        now += 1499L
        assertTrue(mgr.isWithinPostCloseGrace())
        var hideCalls = 0
        val skipped = mgr.runGuardedCapturePassOrNull(
            setOverlayHidden = { hideCalls++ },
            captureBlock = { "blocked" }
        )
        assertNull(skipped)
        assertEquals(0, hideCalls)

        // Released at 1500ms
        now += 1L
        assertFalse(mgr.isWithinPostCloseGrace())

        // Compact dwell frame stays usable up to COMPACT_STALE_THRESHOLD_MS (10s)
        assertEquals(10_000L, LiveBackdropManager.COMPACT_STALE_THRESHOLD_MS)
        val bmp = android.graphics.Bitmap.createBitmap(8, 8, android.graphics.Bitmap.Config.ARGB_8888)
        bmp.eraseColor(android.graphics.Color.rgb(40, 80, 120))
        val compactFrame = com.example.ui.theme.LiveBackdropSnapshot(
            bitmap = bmp,
            frameTimestampMs = now - 9_500L,
            isProjectionSessionActive = true,
            capturedWhileIdle = true,
            isUniformBlack = false,
            isCompactDwell = true
        )
        assertTrue(compactFrame.isCompactDwell)
        assertTrue(compactFrame.isUsableForCompactAt(now))
        assertFalse(compactFrame.copy(frameTimestampMs = now - 10_500L).isUsableForCompactAt(now))
        bmp.recycle()

        // Controller close with queued music stays in COMPACT (never flickers empty IDLE)
        val controller = com.example.island.IslandController()
        controller.upsertActivity(
            com.example.island.IslandActivity.Music(
                id = "music_1",
                packageName = "com.example.music",
                title = "Midnight City",
                artist = "M83",
                isPlaying = true,
                positionMs = 10_000L,
                durationMs = 240_000L
            )
        )
        controller.expand(com.example.system.IslandTab.MUSIC)
        assertEquals(com.example.island.IslandMode.EXPANDED, controller.state.value.mode)
        controller.collapse()
        assertEquals(com.example.island.IslandMode.COMPACT, controller.state.value.mode)
        assertNotNull(controller.state.value.primaryActivity)
    }

    @Test
    fun `followUp11_2 full expand close freezes measured heights and drops 220dp floor snap`() {
        assertTrue(
            com.example.island.shouldFreezeMeasuredHeight(
                currentState = com.example.island.IslandMode.EXPANDED,
                targetState = com.example.island.IslandMode.IDLE
            )
        )
        assertTrue(
            com.example.island.shouldFreezeMeasuredHeight(
                currentState = com.example.island.IslandMode.MEDIUM,
                targetState = com.example.island.IslandMode.COMPACT
            )
        )
        assertFalse(
            com.example.island.shouldFreezeMeasuredHeight(
                currentState = com.example.island.IslandMode.IDLE,
                targetState = com.example.island.IslandMode.EXPANDED
            )
        )

        // While opening/open, EXPANDED applies the 220dp floor when measured height is small
        val openHeight = com.example.island.resolveMorphTargetHeightDp(
            mode = com.example.island.IslandMode.EXPANDED,
            idleHeightDp = 34f,
            compactHeightDp = 36f,
            measuredMediumHeightDp = 120f,
            measuredExpandedHeightDp = 140f,
            isClosing = false
        )
        assertEquals(220f, openHeight, 0.01f)

        // While closing, EXPANDED keeps the frozen measured height without snapping up to 220dp
        val closingHeight = com.example.island.resolveMorphTargetHeightDp(
            mode = com.example.island.IslandMode.EXPANDED,
            idleHeightDp = 34f,
            compactHeightDp = 36f,
            measuredMediumHeightDp = 120f,
            measuredExpandedHeightDp = 140f,
            isClosing = true
        )
        assertEquals(140f, closingHeight, 0.01f)

        // Target IDLE / COMPACT resolves cleanly to pill height
        assertEquals(
            34f,
            com.example.island.resolveMorphTargetHeightDp(
                mode = com.example.island.IslandMode.IDLE,
                idleHeightDp = 34f,
                compactHeightDp = 36f,
                measuredMediumHeightDp = 240f,
                measuredExpandedHeightDp = 380f,
                isClosing = true
            ),
            0.01f
        )
    }

    @Test
    fun `followUp11_3 song disk spins at constant bounded rate and morphs on unified zero-overshoot spring`() {
        var angle = 0f
        val dt = 1f / 60f
        repeat(6000) {
            val next = com.example.media.advanceDiscAngleDeg(angle, dt)
            assertTrue("Angle must stay in [0, 360), got $next", next >= 0f && next < 360f)
            val delta = ((next - angle) + 360f) % 360f
            assertEquals(
                com.example.media.DISC_DEGREES_PER_SECOND * dt,
                delta,
                0.01f
            )
            angle = next
        }

        // Unified morph helper couples scale & corner progress monotonically
        val (s0, c0) = com.example.media.computeDiscMorphValues(0f, rotateAlbumArt = true)
        val (sMid, cMid) = com.example.media.computeDiscMorphValues(0.5f, rotateAlbumArt = true)
        val (s1, c1) = com.example.media.computeDiscMorphValues(1f, rotateAlbumArt = true)
        assertTrue(sMid in minOf(s0, s1)..maxOf(s0, s1))
        assertTrue(cMid in minOf(c0, c1)..maxOf(c0, c1))

        // discMorphSpec has zero overshoot past 1f
        val discSpec = com.example.ui.theme.MotionTokens.discMorphSpec<Float>()
            .vectorize(Float.VectorConverter)
        val v0 = androidx.compose.animation.core.AnimationVector1D(0f)
        val v1 = androidx.compose.animation.core.AnimationVector1D(1f)
        val vz = androidx.compose.animation.core.AnimationVector1D(0f)
        for (ms in 0L..1000L step 8L) {
            val v = discSpec.getValueFromNanos(ms * 1_000_000L, v0, v1, vz).value
            assertTrue("discMorphSpec overshot 1f: $v at ${ms}ms", v <= 1.0005f)
        }
    }

    @Test
    fun `followUp11_4 idle ring ON OFF toggle paints black when off and keeps visibility toggle independent`() {
        val defaultOn = com.example.system.IslandSettings()
        assertTrue(defaultOn.idleRingOn)
        assertEquals(
            androidx.compose.ui.graphics.Color(defaultOn.idleRingColorArgb.toInt()),
            com.example.island.resolveIdleRingColor(defaultOn)
        )

        val ringOff = defaultOn.copy(idleRingOn = false, energyRingEnabled = true)
        assertEquals(
            androidx.compose.ui.graphics.Color.Black,
            com.example.island.resolveIdleRingColor(ringOff)
        )
        assertTrue("Visibility toggle energyRingEnabled must stay independent", ringOff.energyRingEnabled)
    }

    @Test
    fun `followUp11_5 alert lifecycle disables cross-window blur on every path and alert entrance has zero overshoot`() {
        val settings = com.example.system.IslandSettings(
            pillStyle = com.example.system.PillStyle.LIQUID_GLASS,
            reduceGlass = false,
            solidFallback = false
        )
        val alert = com.example.island.IslandActivity.Alert(
            id = "alert_1",
            kind = com.example.island.AlertKind.LOW_BATTERY,
            title = "Low battery",
            subtitle = "15%"
        )
        for (mode in listOf(
            com.example.island.IslandMode.COMPACT,
            com.example.island.IslandMode.LINE,
            com.example.island.IslandMode.MEDIUM,
            com.example.island.IslandMode.EXPANDED
        )) {
            val alertState = com.example.island.IslandState(
                mode = mode,
                activityQueue = listOf(alert)
            )
            assertFalse(
                "Blur must be OFF for Alert in $mode",
                OverlayWindowHost.shouldEnableCrossWindowBlur(alertState, settings, isHoldingBlurForClose = false)
            )
            assertFalse(
                "Blur must be OFF for Alert in $mode even during close hold",
                OverlayWindowHost.shouldEnableCrossWindowBlur(alertState, settings, isHoldingBlurForClose = true)
            )
        }

        // Critically damped alert entrance spring has zero overshoot past 1f
        val alertSpec = com.example.ui.theme.MotionTokens.alertEntranceSpec<Float>()
            .vectorize(Float.VectorConverter)
        val v0 = androidx.compose.animation.core.AnimationVector1D(0f)
        val v1 = androidx.compose.animation.core.AnimationVector1D(1f)
        val vz = androidx.compose.animation.core.AnimationVector1D(0f)
        for (ms in 0L..800L step 8L) {
            val v = alertSpec.getValueFromNanos(ms * 1_000_000L, v0, v1, vz).value
            assertTrue("alertEntranceSpec overshot 1f: $v at ${ms}ms", v <= 1.0005f)
        }
    }

    @Test
    fun `followUp11_6 ocr select mode hides compact pill while active and restores on exit`() {
        val normal = com.example.island.IslandState(
            mode = com.example.island.IslandMode.COMPACT,
            isSelectModeActive = false,
            ocrSelection = null
        )
        assertFalse(com.example.island.shouldHideCompactPillForOcr(normal))

        val selecting = normal.copy(isSelectModeActive = true)
        assertTrue(com.example.island.shouldHideCompactPillForOcr(selecting))

        val withSelection = normal.copy(
            ocrSelection = com.example.island.OcrSelectionState(
                fullText = "hello",
                elementBounds = android.graphics.Rect(10, 10, 80, 40),
                tokens = listOf(
                    com.example.island.OcrTextToken("hello", 0, 5, 10, 10, 80, 40)
                ),
                startTokenIndex = 0,
                endTokenIndex = 0,
                anchorX = 45f,
                anchorY = 25f
            )
        )
        assertTrue(com.example.island.shouldHideCompactPillForOcr(withSelection))
        assertFalse(com.example.island.shouldHideCompactPillForOcr(withSelection.copy(ocrSelection = null)))
    }

    @Test
    fun `followUp11_7 bluetooth acl connect fires BLUETOOTH_CONNECTED alert even when battery level is minus one`() {
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<com.example.DynamicIslandApp>()
        val controller = com.example.island.IslandController()
        val monitor = com.example.system.BatteryMonitor(app, controller)

        val intent = android.content.Intent(android.bluetooth.BluetoothDevice.ACTION_ACL_CONNECTED).apply {
            putExtra("android.bluetooth.device.extra.BATTERY_LEVEL", -1)
        }
        monitor.handleBluetoothIntent(intent)

        val alert = controller.state.value.activityQueue
            .filterIsInstance<com.example.island.IslandActivity.Alert>()
            .firstOrNull { it.kind == com.example.island.AlertKind.BLUETOOTH_CONNECTED }
        assertNotNull("Expected BLUETOOTH_CONNECTED alert even with battery level -1", alert)
    }

    @Test
    fun `followUp11_8 ocr selects entire hit multi-line paragraph block and stops sentence at block boundary`() {
        val text = "First line alpha beta\nSecond line gamma delta\n\nSecond paragraph omega"
        val bounds = android.graphics.Rect(0, 0, 600, 320)
        // Tap on first line (y = 20)
        val selection = com.example.ocr.TierAAccessibilityReader.buildSelectionState(
            text = text,
            bounds = bounds,
            tapX = 80,
            tapY = 20
        )
        val selectedText = selection.selectedText
        assertTrue("Expected first line in selected block, got '$selectedText'", selectedText.contains("First"))
        assertTrue("Expected second line of same block in selected block, got '$selectedText'", selectedText.contains("delta"))
        assertFalse("Must NOT include second paragraph below, got '$selectedText'", selectedText.contains("omega"))

        // findSentenceRange stops at blockId boundary even without terminal punctuation
        val tokens = listOf(
            com.example.island.OcrTextToken("Header", 0, 6, 0, 0, 80, 30, blockId = 0),
            com.example.island.OcrTextToken("Title", 7, 12, 90, 0, 160, 30, blockId = 0),
            com.example.island.OcrTextToken("Body", 14, 18, 0, 60, 80, 90, blockId = 1),
            com.example.island.OcrTextToken("Text", 19, 23, 90, 60, 160, 90, blockId = 1)
        )
        val (sStart, sEnd) = com.example.ocr.findSentenceRange(tokens, 0)
        assertEquals(0, sStart)
        assertEquals(1, sEnd)
    }

    @Test
    fun `followUp11_9 drag stretch produces zero at rest and partial arc stretch toward drag vector`() {
        val (restAngle, restStretch) = com.example.island.computeRingArcStretch(0f, 0f)
        assertEquals(0f, restAngle, 0.001f)
        assertEquals(0f, restStretch, 0.001f)

        val (dragAngle, dragStretch) = com.example.island.computeRingArcStretch(18f, 12f)
        assertTrue("Expected stretchDp in 0.5..10f, got $dragStretch", dragStretch in 0.5f..10f)
        val expectedCenterDeg = Math.toDegrees(kotlin.math.atan2(12.0, 18.0)).toFloat()
        assertEquals(expectedCenterDeg - 36f, dragAngle, 0.25f)

        // Clamped at 10dp for extreme drags
        val (_, maxStretch) = com.example.island.computeRingArcStretch(500f, 0f)
        assertEquals(10f, maxStretch, 0.001f)
    }

    @Test
    fun `followUp11_10 island eye only renders when enabled and purely idle with empty queue`() {
        val enabled = com.example.system.IslandSettings(islandEyeEnabled = true)
        val disabled = com.example.system.IslandSettings(islandEyeEnabled = false)
        val pureIdle = com.example.island.IslandState(
            mode = com.example.island.IslandMode.IDLE,
            activityQueue = emptyList(),
            isSelectModeActive = false,
            ocrSelection = null,
            isCalibrationPreview = false
        )

        assertTrue(com.example.island.shouldShowIslandEye(enabled, pureIdle))
        assertFalse(com.example.island.shouldShowIslandEye(disabled, pureIdle))
        assertFalse(
            com.example.island.shouldShowIslandEye(
                enabled,
                pureIdle.copy(mode = com.example.island.IslandMode.COMPACT)
            )
        )
        assertFalse(
            com.example.island.shouldShowIslandEye(
                enabled,
                pureIdle.copy(
                    activityQueue = listOf(
                        com.example.island.IslandActivity.Music(
                            id = "m1",
                            packageName = "com.example.music",
                            title = "Song",
                            artist = "Artist",
                            isPlaying = true,
                            positionMs = 0L,
                            durationMs = 180_000L
                        )
                    )
                )
            )
        )
        assertFalse(com.example.island.shouldShowIslandEye(enabled, pureIdle.copy(isSelectModeActive = true)))
        assertFalse(com.example.island.shouldShowIslandEye(enabled, pureIdle.copy(isCalibrationPreview = true)))
    }

    @Test
    fun `followUp11_11 lock screen fallback and focus timer 25_5 cycling`() {
        // 1. Lock screen action degrades gracefully when AccessibilityService is inactive
        assertFalse(com.example.island.IslandService.performLockScreenAction())

        // 2. Focus timer cycles work -> break -> work firing AlertKind.FOCUS_CYCLE_DONE
        val app = androidx.test.core.app.ApplicationProvider.getApplicationContext<com.example.DynamicIslandApp>()
        val controller = com.example.island.IslandController()
        val engine = com.example.system.TimerEngine(app, controller)

        engine.startFocusTimer(workMs = 25 * 60_000L, breakMs = 5 * 60_000L)
        assertTrue(engine.state.value.isFocusMode)
        assertFalse(engine.state.value.isFocusBreak)

        // Complete work cycle -> transitions to break + posts FOCUS_CYCLE_DONE alert
        engine.onTimerCompletedFromAlarm()
        assertTrue(engine.state.value.isFocusMode)
        assertTrue(engine.state.value.isFocusBreak)
        assertEquals(1, engine.state.value.focusCycleCount)
        assertTrue(
            controller.state.value.activityQueue
                .filterIsInstance<com.example.island.IslandActivity.Alert>()
                .any { it.kind == com.example.island.AlertKind.FOCUS_CYCLE_DONE }
        )

        // Complete break cycle -> transitions back to work
        engine.onTimerCompletedFromAlarm()
        assertTrue(engine.state.value.isFocusMode)
        assertFalse(engine.state.value.isFocusBreak)

        engine.cancelTimer()
    }

    @Test
    fun `followUp12_1 daily data meter removed while NET_SPEED kept`() {
        val widgetNames = com.example.system.IdleWidgetType.entries.map { it.name }
        assertTrue("NET_SPEED widget must remain", "NET_SPEED" in widgetNames)
        assertFalse("DATA_USAGE widget must be removed", "DATA_USAGE" in widgetNames)

        val alertNames = com.example.island.AlertKind.entries.map { it.name }
        assertFalse("DATA_USAGE_WARNING alert must be removed", "DATA_USAGE_WARNING" in alertNames)
    }

    @Test
    fun `followUp12_2 lock screen quick tile placed in first row without take6 truncation`() {
        // Superseded by follow-up #18 §1 (Alex phone test): LOCK_SCREEN is excluded from the
        // island Tools grid so default toggles form 6 aligned tiles (2 rows of 3, no scroll).
        // The lock action remains reachable from the app Tools tab bento tile and Settings toggle.
        val defaults = IslandSettings().includedQuickToggles
        val resolvedOn = com.example.island.resolveToolsGridToggles(defaults, lockScreenActionEnabled = true)
        assertFalse("LOCK_SCREEN must be excluded from island grid (#18 §1)", com.example.system.QuickToggleType.LOCK_SCREEN in resolvedOn)
        assertEquals("Default island Tools grid must have 6 tiles (2 rows of 3)", 6, resolvedOn.size)

        val resolvedOff = com.example.island.resolveToolsGridToggles(defaults, lockScreenActionEnabled = false)
        assertFalse("LOCK_SCREEN must be excluded when disabled", com.example.system.QuickToggleType.LOCK_SCREEN in resolvedOff)
        assertEquals(6, resolvedOff.size)
    }

    @Test
    fun `followUp12_3 medium live home hero priority and non-stale header badge`() {
        val fallback = com.example.island.resolveMediumLiveHero(
            alertSubtitle = null,
            mediaTitle = "",
            mediaArtist = "",
            hasMediaSession = false,
            isTimerActive = false,
            timerRemainingLabel = "00:00",
            isFocusMode = false,
            latestNotifApp = null,
            latestNotifText = null,
            nextAlarmLabel = null
        )
        assertEquals(com.example.island.MediumLiveHeroKind.FALLBACK, fallback.kind)
        assertEquals("Nothing playing — Open PixelMusic", fallback.title)

        val musicWins = com.example.island.resolveMediumLiveHero(
            alertSubtitle = "Alert",
            mediaTitle = "Midnight City",
            mediaArtist = "M83",
            hasMediaSession = true,
            isTimerActive = true,
            timerRemainingLabel = "12:00",
            isFocusMode = false,
            latestNotifApp = "Chat",
            latestNotifText = "Hey",
            nextAlarmLabel = "07:00"
        )
        assertEquals(com.example.island.MediumLiveHeroKind.MUSIC, musicWins.kind)

        val timerWins = com.example.island.resolveMediumLiveHero(
            alertSubtitle = null,
            mediaTitle = "",
            mediaArtist = "",
            hasMediaSession = false,
            isTimerActive = true,
            timerRemainingLabel = "05:30",
            isFocusMode = true,
            latestNotifApp = "Chat",
            latestNotifText = "Hey",
            nextAlarmLabel = "07:00"
        )
        assertEquals(com.example.island.MediumLiveHeroKind.TIMER, timerWins.kind)

        // S10: Header badge never shows stale activeTab.title when no primary activity
        val idleState = com.example.island.IslandState(
            mode = IslandMode.MEDIUM,
            activeTab = com.example.system.IslandTab.NOTES,
            batteryLevelPercent = 72
        )
        val badge = com.example.island.resolveMediumHeaderBadgeLabel(
            primary = null,
            mediaAppLabel = "",
            state = idleState,
            nowClockLabel = "09:41"
        )
        assertNotEquals("Notes", badge)
        assertEquals("09:41", badge)
    }

    @Test
    fun `followUp12_4 stronger AGSL refraction full-res downscale and adaptive fallback`() {
        assertEquals(1, com.example.ui.theme.LiveBackdropManager.DOWNSCALE_FACTOR)
        assertEquals(1.0f, com.example.ui.theme.LiveBackdropManager.resolveAdaptiveDownscaleFactor(12L), 0.001f)
        assertEquals(1.5f, com.example.ui.theme.LiveBackdropManager.resolveAdaptiveDownscaleFactor(40L), 0.001f)

        assertEquals(24f, com.example.ui.theme.LIQUID_REFRACT_PANEL_PX, 0.001f)
        assertEquals(18f, com.example.ui.theme.LIQUID_REFRACT_PILL_PX, 0.001f)
        assertEquals(-140f, com.example.ui.theme.LIQUID_BEND_SCALE, 0.001f)
        assertEquals(8.0f, com.example.ui.theme.LIQUID_CHROMA, 0.001f)
        assertTrue(com.example.ui.theme.DARK_STYLE_TOP_SHEEN_ALPHA > 0f)
    }

    @Test
    fun `followUp12_5 pre-morph capture fires before openFromPill when snapshot older than 100ms`() {
        var now = 5_000L
        val mgr = com.example.ui.theme.LiveBackdropManager(clockMs = { now })
        var captureCalls = 0
        mgr.registerPreMorphCaptureHandler { captureCalls++ }

        val controller = com.example.island.IslandController(
            onBeforeOpenFromIdle = { mgr.requestPreMorphCaptureIfNeeded() }
        )
        controller.openFromPill(twoStageOpen = true)
        assertEquals(1, captureCalls)
        assertEquals(IslandMode.MEDIUM, controller.state.value.mode)

        // Fresh snapshot (<=100ms old) skips redundant capture
        val bmp = android.graphics.Bitmap.createBitmap(8, 8, android.graphics.Bitmap.Config.ARGB_8888)
        bmp.eraseColor(android.graphics.Color.rgb(60, 120, 200))
        mgr.publishCapturedFrame(bmp, screenWidthPx = 1080, screenHeightPx = 2400, capturedWhileIdle = true)
        now += 40L
        assertFalse(mgr.requestPreMorphCaptureIfNeeded())
        now += 120L
        assertTrue(mgr.requestPreMorphCaptureIfNeeded())
        assertEquals(2, captureCalls)
        if (!bmp.isRecycled) bmp.recycle()
    }

    @Test
    fun `followUp12_6 zero unwanted cross-window blur and delayed stage swap on close`() {
        val settings = IslandSettings(pillStyle = com.example.system.PillStyle.LIQUID_GLASS)
        for (mode in IslandMode.entries) {
            assertFalse(
                "Cross-window blur must stay OFF in $mode",
                OverlayWindowHost.shouldEnableCrossWindowBlur(
                    com.example.island.IslandState(mode = mode),
                    settings,
                    isHoldingBlurForClose = false
                )
            )
        }
        assertTrue(
            "S6: Return-to-pill stage swap delay must be >= 200ms",
            com.example.island.STAGE_RETURN_TO_PILL_DELAY_MS >= 200
        )
    }

    @Test
    fun `followUp12_7 island eye hidden during recording vault capture and approvalPrompt`() {
        val enabled = IslandSettings(islandEyeEnabled = true)
        val pureIdle = com.example.island.IslandState(mode = IslandMode.IDLE)
        assertTrue(com.example.island.shouldShowIslandEye(enabled, pureIdle))
        assertFalse(com.example.island.shouldShowIslandEye(enabled, pureIdle.copy(isScreenRecording = true)))
        assertFalse(com.example.island.shouldShowIslandEye(enabled, pureIdle.copy(isCapturingOverlayHidden = true)))
        assertFalse(
            com.example.island.shouldShowIslandEye(
                enabled,
                pureIdle.copy(
                    approvalPrompt = com.example.island.ApprovalPromptState(
                        permissionKey = "ap_1",
                        title = "Allow action",
                        reason = "Confirm"
                    )
                )
            )
        )
    }

    @Test
    fun `followUp12_8 ocr path A paragraph expansion and tap-cycle tier rebase`() {
        val multiPara = "First line paragraph with multiple words here.\nSecond paragraph starts here."
        val (s, e) = com.example.ocr.TierAAccessibilityReader.findParagraphCharRange(multiPara, 6, 10)
        assertEquals("First line paragraph with multiple words here.", multiPara.substring(s, e))

        // S9: Initial block selection starts at tier 2, so first tap inside advances to tier 3 (All), not tier 1 (sentence)
        val blockTier = com.example.ocr.initialOcrCycleTier(startIdx = 2, endIdx = 7, totalTokens = 15)
        assertEquals(2, blockTier)
        assertEquals(3, (blockTier + 1) % 4)
        assertEquals(0, com.example.ocr.initialOcrCycleTier(startIdx = 3, endIdx = 3, totalTokens = 15))
    }

    @Test
    fun `followUp12_9 pill length clearance expanded corner margin and visualizer reactivity`() {
        // Expanded card leaves >=14dp on both left and right edges at 393dp (no corner clipping)
        val cardW = DeadZoneGeometry.boundedCardWidthDp(
            screenWidthPx = 1080,
            density = 2.75f,
            desiredMaxDp = DeadZoneGeometry.FULL_MAX_WIDTH_DP
        )
        val screenW = 1080f / 2.75f
        assertTrue("Expected >=14dp edge margin per side, cardW=$cardW screenW=$screenW", (screenW - cardW) / 2f >= 13.9f)

        // Custom pill length clamps away from left/right status bar icons and preserves cutout symmetry
        val base = DeadZoneGeometry.compactLineMetrics(holeWidthDp = 27f, holeHeightDp = 34f)
        val stretched = DeadZoneGeometry.applyCustomPillLength(
            base = base,
            customPillLengthDp = 350f,
            screenWidthDp = 393f,
            holeWidthDp = 27f
        )
        assertTrue("Custom pill must stay <= 240dp", stretched.totalWidthDp <= 240.1f)
        assertTrue(DeadZoneGeometry.isSafe(stretched.leftSlotDp, stretched.rightSlotDp, 27f))

        // Compact music visualizer advances step with liveTick even when positionMs is static
        val stepA = com.example.media.computeCompactWaveformStep(isPlaying = true, positionMs = 12_000L, liveTick = 0)
        val stepB = com.example.media.computeCompactWaveformStep(isPlaying = true, positionMs = 12_000L, liveTick = 1)
        assertNotEquals(stepA, stepB)
        assertFalse(
            com.example.media.computeCompactWaveformTargets(true, stepA)
                .contentEquals(com.example.media.computeCompactWaveformTargets(true, stepB))
        )
        // Paused state stays frozen
        assertEquals(0, com.example.media.computeCompactWaveformStep(isPlaying = false, positionMs = 12_000L, liveTick = 5))
    }

    @Test
    fun `followUp12_10 spotlight unit percentage tip and bill split converter`() {
        val len = com.example.search.UnitConverter.evaluate("5 km to mi")
        assertNotNull(len)
        assertEquals("Length", len!!.category)
        assertTrue(len.formattedValue.startsWith("3.1069") && len.formattedValue.endsWith("mi"))

        val temp = com.example.search.UnitConverter.evaluate("98.6 f to c")
        assertNotNull(temp)
        assertEquals("Temperature", temp!!.category)
        assertEquals("37 °C", temp.formattedValue)

        val storage = com.example.search.UnitConverter.evaluate("2.5 gb in mb")
        assertNotNull(storage)
        assertEquals("2560 MB", storage!!.formattedValue)

        val pct = com.example.search.UnitConverter.evaluate("15% of 1200")
        assertNotNull(pct)
        assertEquals("180", pct!!.copyValue)

        val tip = com.example.search.UnitConverter.evaluate("tip 15% on 800")
        assertNotNull(tip)
        assertEquals("120 tip", tip!!.formattedValue)
        assertEquals("920", tip.copyValue)
        assertEquals("Total 920", tip.detailHint)

        val split = com.example.search.UnitConverter.evaluate("split 1200 by 4")
        assertNotNull(split)
        assertEquals("300 each", split!!.formattedValue)
        assertEquals("300", split.copyValue)

        // Reject mismatched categories, divide-by-zero, and over-length queries
        assertNull(com.example.search.UnitConverter.evaluate("5 km to kg"))
        assertNull(com.example.search.UnitConverter.evaluate("split 100 by 0"))
        assertNull(com.example.search.UnitConverter.evaluate("a".repeat(80)))
    }

    @Test
    fun `followUp12_11 quick ringer mode switcher cycles safely and gates silent on dnd policy`() {
        assertEquals(
            android.media.AudioManager.RINGER_MODE_VIBRATE,
            com.example.system.QuickTogglesManager.nextRingerMode(
                android.media.AudioManager.RINGER_MODE_NORMAL,
                hasDndPermission = false
            )
        )
        assertEquals(
            android.media.AudioManager.RINGER_MODE_NORMAL,
            com.example.system.QuickTogglesManager.nextRingerMode(
                android.media.AudioManager.RINGER_MODE_VIBRATE,
                hasDndPermission = false
            )
        )
        assertEquals(
            android.media.AudioManager.RINGER_MODE_SILENT,
            com.example.system.QuickTogglesManager.nextRingerMode(
                android.media.AudioManager.RINGER_MODE_VIBRATE,
                hasDndPermission = true
            )
        )
        assertEquals("Ring", com.example.system.QuickTogglesManager.ringerModeLabel(android.media.AudioManager.RINGER_MODE_NORMAL))
        assertEquals("Vibrate", com.example.system.QuickTogglesManager.ringerModeLabel(android.media.AudioManager.RINGER_MODE_VIBRATE))
        assertEquals("Silent", com.example.system.QuickTogglesManager.ringerModeLabel(android.media.AudioManager.RINGER_MODE_SILENT))

        val context = ApplicationProvider.getApplicationContext<Context>()
        val mgr = com.example.system.QuickTogglesManager(context)
        assertTrue(mgr.setRingerMode(android.media.AudioManager.RINGER_MODE_VIBRATE))
        assertEquals(android.media.AudioManager.RINGER_MODE_VIBRATE, mgr.state.value.ringerMode)
        // Silent rejected cleanly when DND policy access is not granted
        assertFalse(mgr.setRingerMode(android.media.AudioManager.RINGER_MODE_SILENT))
    }

    @Test
    fun `followUp12_12 timer addTime extends active and paused countdowns and caps at 24h`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val controller = IslandController()
        val engine = com.example.system.TimerEngine(context, controller)
        try {
            // No-op when idle or non-positive delta
            assertFalse(engine.addTime(60_000L))
            engine.setPickerDuration(0, 2, 0)
            engine.startTimer()
            assertFalse(engine.addTime(0L))
            assertFalse(engine.addTime(-1_000L))

            // Pause so remainingMs is deterministic, then boost +1m and +5m
            engine.pauseTimer()
            val before = engine.state.value.remainingMs
            assertTrue(engine.addTime(60_000L))
            assertEquals(before + 60_000L, engine.state.value.remainingMs)
            assertTrue(engine.addTime(300_000L))
            assertEquals(before + 360_000L, engine.state.value.remainingMs)

            // Cap at 24 hours max
            assertTrue(engine.addTime(48L * 3_600_000L))
            assertEquals(24L * 3_600_000L, engine.state.value.remainingMs)
        } finally {
            engine.cancelTimer()
        }
    }
}
