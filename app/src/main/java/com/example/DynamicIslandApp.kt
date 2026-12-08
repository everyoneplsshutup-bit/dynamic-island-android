package com.example

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.example.floating.FloatingWindowManager
import com.example.island.IslandController
import com.example.media.MediaHub
import com.example.notes.ClipboardMonitor
import com.example.notes.ShareToIslandActivity
import com.example.notes.VoiceMemoManager
import com.example.search.SearchEngine
import com.example.system.AppDatabase
import com.example.system.AudioSystemMonitor
import com.example.system.BatteryMonitor
import com.example.system.IslandSoundManager
import com.example.system.PrivacyOpsMonitor
import com.example.system.QuickTogglesManager
import com.example.system.SettingsRepository
import com.example.system.TimerEngine
import com.example.vault.VaultManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class DynamicIslandApp : Application() {

    companion object {
        const val APP_LOG_TAG = "DynamicIslandApp"
        const val CHANNEL_KEEP_ALIVE = "island_keep_alive"
        const val CHANNEL_ALERTS = "island_alerts"
        const val CHANNEL_ACTIVE_RECORDING = "island_active_recording"
    }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var settingsRepository: SettingsRepository
        private set
    lateinit var soundManager: IslandSoundManager
        private set
    lateinit var database: AppDatabase
        private set
    lateinit var islandController: IslandController
        private set
    lateinit var timerEngine: TimerEngine
        private set
    lateinit var batteryMonitor: BatteryMonitor
        private set
    lateinit var quickTogglesManager: QuickTogglesManager
        private set
    lateinit var mediaHub: MediaHub
        private set
    lateinit var vaultManager: VaultManager
        private set
    lateinit var voiceMemoManager: VoiceMemoManager
        private set
    lateinit var clipboardMonitor: ClipboardMonitor
        private set
    lateinit var floatingWindowManager: FloatingWindowManager
        private set
    lateinit var searchEngine: SearchEngine
        private set
    lateinit var privacyOpsMonitor: PrivacyOpsMonitor
        private set
    lateinit var audioSystemMonitor: AudioSystemMonitor
        private set
    lateinit var spamSuppressionEngine: com.example.notifications.SpamSuppressionEngine
        private set
    lateinit var calendarMonitor: com.example.system.CalendarMonitor
        private set
    lateinit var tiltRotateMonitor: com.example.system.TiltRotateMonitor
        private set
    lateinit var runtimeStateStore: com.example.system.RuntimeStateStore
        private set
    lateinit var liveBackdropManager: com.example.ui.theme.LiveBackdropManager
        private set

    @androidx.annotation.VisibleForTesting
    internal var lastStartReport: com.example.system.UncleanStartReport? = null
        private set

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()

        runtimeStateStore = com.example.system.RuntimeStateStore(this)
        val appStartCount = runtimeStateStore.incrementAppStartCount()
        android.util.Log.i(
            APP_LOG_TAG,
            "app-start pid=${android.os.Process.myPid()} startCount=$appStartCount"
        )
        val startReport = runtimeStateStore.recordAppStartAndCheckUnclean()
        lastStartReport = startReport
        if (startReport.wasUnclean) {
            android.util.Log.w(
                APP_LOG_TAG,
                "app-start-unclean lastCrashType=${startReport.lastCrashType ?: "none"} " +
                    "stackHash=${startReport.lastCrashStackHash ?: "none"} " +
                    "crashAtMs=${startReport.lastCrashAtMs} " +
                    "lastHeartbeatMs=${startReport.lastHeartbeatMs}"
            )
        }
        val previousHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { runtimeStateStore.recordUncaughtException(throwable) }
            previousHandler?.uncaughtException(thread, throwable)
        }

        settingsRepository = SettingsRepository(this)
        soundManager = IslandSoundManager(this, settingsRepository)
        database = AppDatabase.getInstance(this)
        islandController = IslandController(
            onSoundEvent = { event -> soundManager.playWithHaptic(event) },
            onBeforeOpenFromIdle = {
                if (::liveBackdropManager.isInitialized) {
                    liveBackdropManager.requestPreMorphCaptureIfNeeded()
                }
            },
            stateStore = runtimeStateStore
        )
        timerEngine = TimerEngine(
            context = this,
            islandController = islandController,
            settingsRepository = settingsRepository,
            onTimerCompletedSound = { soundManager.playTimerDone() },
            stateStore = runtimeStateStore
        )
        batteryMonitor = BatteryMonitor(
            context = this,
            islandController = islandController,
            settingsRepository = settingsRepository,
            onChargingSound = { soundManager.playCharging() },
            onLowBatterySound = { soundManager.playLowBattery() }
        )
        quickTogglesManager = QuickTogglesManager(this)
        mediaHub = MediaHub(this, islandController, settingsRepository)
        vaultManager = VaultManager(
            context = this,
            vaultDao = database.vaultDao(),
            islandController = islandController,
            settingsRepository = settingsRepository,
            onVaultAddedSound = { soundManager.playShelfAdd() },
            onSilentScreenshotSound = { soundManager.playScreenshot() }
        )
        voiceMemoManager = VoiceMemoManager(this, database.voiceMemoDao(), islandController)
        clipboardMonitor = ClipboardMonitor(this, database.clipboardDao())
        floatingWindowManager = FloatingWindowManager(this, settingsRepository)
        searchEngine = SearchEngine(this, database.noteDao(), floatingWindowManager)
        privacyOpsMonitor = PrivacyOpsMonitor(this, islandController)
        audioSystemMonitor = AudioSystemMonitor(
            context = this,
            islandController = islandController,
            settingsRepository = settingsRepository,
            onRingerFeedbackSound = { soundManager.playTap() }
        )
        spamSuppressionEngine = com.example.notifications.SpamSuppressionEngine(packageName)
        calendarMonitor = com.example.system.CalendarMonitor(this, appScope)
        tiltRotateMonitor = com.example.system.TiltRotateMonitor(this, appScope)
        liveBackdropManager = com.example.ui.theme.LiveBackdropManager()

        batteryMonitor.start()
        privacyOpsMonitor.start()
        audioSystemMonitor.start()
        calendarMonitor.start()
        publishDirectShareShortcuts()

        vaultManager.schedulePeriodicPurgeWork()
        appScope.launch {
            vaultManager.processExpirations()
            runCatching {
                database.taskDao().deleteCompletedOlderThan(System.currentTimeMillis() - 86_400_000L)
            }
        }
        appScope.launch(Dispatchers.Main.immediate) {
            calendarMonitor.upcomingEvent.collect { event ->
                islandController.syncCalendarEvent(event)
            }
        }
        appScope.launch(Dispatchers.Main.immediate) {
            tiltRotateMonitor.state.collect { tiltState ->
                islandController.updateTiltRotateState(tiltState)
            }
        }
        appScope.launch {
            settingsRepository.settingsFlow.collect { s ->
                calendarMonitor.setEnabled(
                    s.calendarEventsEnabled && s.eventConfig(com.example.system.EventKind.CALENDAR).enabled
                )
                val liquidAllowed = (
                    s.pillStyle == com.example.system.PillStyle.LIQUID_GLASS ||
                        s.pillStyle == com.example.system.PillStyle.BLACK
                    ) &&
                    !s.reduceGlass &&
                    !s.solidFallback
                if (!liquidAllowed) {
                    liveBackdropManager.onProjectionSessionStopped("Live bend disabled")
                    runCatching {
                        stopService(android.content.Intent(this@DynamicIslandApp, com.example.ocr.MediaProjectionCaptureService::class.java))
                    }
                }
            }
        }
        // Follow-up #18.5 §1f-1: Best-effort keep-alive start on process start so monitor,
        // heartbeat, and fallback overlay recover even when no Activity is launched.
        com.example.keepalive.IslandKeepAliveService.start(this)
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        val keepAlive = NotificationChannel(
            CHANNEL_KEEP_ALIVE,
            "Dynamic Island Status",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Keeps the Dynamic Island monitor active"
            setShowBadge(false)
        }

        val alerts = NotificationChannel(
            CHANNEL_ALERTS,
            "Dynamic Island Alerts",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Timer completions, vault alerts, and Accessibility disconnect warnings"
        }

        val recording = NotificationChannel(
            CHANNEL_ACTIVE_RECORDING,
            "Active Recording & Capture",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Shown during active voice memo recording or single-frame capture"
        }

        nm.createNotificationChannels(listOf(keepAlive, alerts, recording))
    }

    private fun publishDirectShareShortcuts() {
        runCatching {
            val vaultShortcut = ShortcutInfoCompat.Builder(this, "direct_save_to_vault")
                .setShortLabel(getString(R.string.action_save_to_vault))
                .setLongLabel(getString(R.string.action_save_to_vault))
                .setIcon(IconCompat.createWithResource(this, R.mipmap.ic_launcher))
                .setCategories(setOf("com.example.category.SAVE_TO_VAULT"))
                .setIntent(Intent(this, ShareToIslandActivity::class.java).setAction(Intent.ACTION_SEND))
                .setLongLived(true)
                .build()

            val linkShortcut = ShortcutInfoCompat.Builder(this, "direct_save_link")
                .setShortLabel(getString(R.string.action_save_link))
                .setLongLabel(getString(R.string.action_save_link))
                .setIcon(IconCompat.createWithResource(this, R.mipmap.ic_launcher))
                .setCategories(setOf("com.example.category.SAVE_LINK"))
                .setIntent(Intent(this, ShareToIslandActivity::class.java).setAction(Intent.ACTION_SEND))
                .setLongLived(true)
                .build()

            ShortcutManagerCompat.addDynamicShortcuts(this, listOf(vaultShortcut, linkShortcut))
        }
    }

    fun markCleanShutdown() {
        if (::runtimeStateStore.isInitialized) {
            runtimeStateStore.markCleanShutdown()
        }
    }

    override fun onTerminate() {
        markCleanShutdown()
        super.onTerminate()
    }

    suspend fun deleteAllUserData() {
        database.notificationDao().clearAll()
        database.appRuleDao().clearAll()
        database.channelRuleDao().clearAll()
        database.taskDao().clearAll()
        database.appIconAccentDao().clearAll()
        database.noteDao().clearAll()
        database.voiceMemoDao().clearAll()
        database.clipboardDao().clearAll()
        database.savedLinkDao().clearAll()
        vaultManager.clearAllVaultFiles()
        runtimeStateStore.clearAll()
        settingsRepository.resetSettings()
    }
}
