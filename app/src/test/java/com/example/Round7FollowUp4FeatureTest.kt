package com.example

import android.app.Notification
import android.app.PendingIntent
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.OrientationEventListener
import android.view.Surface
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.island.IslandActivity
import com.example.island.IslandController
import com.example.island.IslandMode
import com.example.island.NotificationActionItem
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
import com.example.system.TiltRotateMonitor
import com.example.ui.theme.IslandColors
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
import org.robolectric.Shadows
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

            // 2. Apply MIGRATION_1_2 and seed a v2 local_tasks row
            AppDatabase.MIGRATION_1_2.migrate(sqliteDb)
            sqliteDb.execSQL(
                "INSERT INTO local_tasks (title, isCompleted, createdAt) VALUES ('Migrated Task', 1, 5555)"
            )
            sqliteDb.execSQL(
                "INSERT INTO channel_rules (compoundKey, packageName, channelId, channelName, muted) VALUES ('com.test|ch1', 'com.test', 'ch1', 'General', 1)"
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
                assertEquals("Migrated Task", tasks.first().title)
                assertTrue(tasks.first().isDone)

                val muted = roomDb.channelRuleDao().observeMuted().first()
                assertEquals(1, muted.size)
                assertEquals("com.test|ch1", muted.first().compoundKey)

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
}
