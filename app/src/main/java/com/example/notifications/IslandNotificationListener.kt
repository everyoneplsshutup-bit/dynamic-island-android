package com.example.notifications

import android.app.Notification
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.graphics.drawable.toBitmap
import com.example.DynamicIslandApp
import com.example.island.IslandActivity
import com.example.island.NotificationActionItem
import com.example.island.NotificationMediaCache
import com.example.system.LockScreenPreset
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class IslandNotificationListener : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var staleReaperJob: kotlinx.coroutines.Job? = null

    private val clockPackages = setOf(
        "com.google.android.deskclock",
        "com.android.deskclock",
        "com.miui.clock"
    )

    private val screenshotPackages = setOf(
        "com.miui.screenshot",
        "com.android.systemui"
    )

    override fun onListenerConnected() {
        super.onListenerConnected()
        NotificationActionBridge.attachListener(this)
        val app = applicationContext as? DynamicIslandApp ?: return
        scope.launch(Dispatchers.Main) {
            app.mediaHub.refreshSessions()
        }
        staleReaperJob?.cancel()
        staleReaperJob = scope.launch {
            while (true) {
                kotlinx.coroutines.delay(15_000L)
                val activeList = runCatching { activeNotifications?.toList() }.getOrNull() ?: continue
                val activeRawKeys = activeList.mapTo(HashSet(activeList.size)) { it.key }
                lastPostedFingerprints.keys.retainAll(activeRawKeys)
                val activeIds = HashSet<String>(activeRawKeys.size * 2).apply {
                    activeRawKeys.forEach { key ->
                        add("notif_$key")
                        add("download_$key")
                    }
                }
                kotlinx.coroutines.withContext(Dispatchers.Main) {
                    app.islandController.pruneStaleNotifications(activeIds)
                }
            }
        }
    }

    private val lastPostedFingerprints = java.util.concurrent.ConcurrentHashMap<String, String>()

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        NotificationActionBridge.detachListener(this)
        staleReaperJob?.cancel()
        staleReaperJob = null
        lastPostedFingerprints.clear()
        val app = applicationContext as? DynamicIslandApp ?: return
        scope.launch(Dispatchers.Main) {
            app.mediaHub.stop()
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        val pkg = sbn.packageName ?: return
        if (pkg == packageName) return

        val notification = sbn.notification ?: return
        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()

        val app = applicationContext as? DynamicIslandApp ?: return

        // 1. Clock timer mirroring
        if (pkg in clockPackages && (title.contains("Timer", ignoreCase = true) || text.contains(":"))) {
            val parsedMs = parseChronometerOrClock(notification, "$title $text")
            if (parsedMs != null && parsedMs > 0L) {
                app.timerEngine.updateMirroredClockTimer(title.ifEmpty { "Clock Timer" }, parsedMs)
            }
            return
        }

        // 2. 3-finger screenshot capture via MIUI / SystemUI screenshot notification URI, BigPicture, or actions
        if (pkg in screenshotPackages && isScreenshotNotification(pkg, title, text, notification)) {
            scope.launch {
                val settings = app.settingsRepository.settingsFlow.first()
                if (settings.vaultEnabled && settings.vaultAutoCapture3Finger) {
                    val uri = extractImageUri(notification)
                    val savedFromUri = if (uri != null) {
                        app.vaultManager.saveFromUri(uri, sourceType = "SCREENSHOT_3FINGER")
                    } else null

                    if (savedFromUri == null) {
                        val bmp = extractPictureBitmap(notification)
                        if (bmp != null) {
                            app.vaultManager.saveBitmap(bmp, sourceType = "SCREENSHOT_3FINGER", namePrefix = "screenshot")
                        } else if (!settings.vaultScreenshotsTreeUri.isNullOrBlank()) {
                            runCatching {
                                app.vaultManager.ingestRecentScreenshotFromTree(Uri.parse(settings.vaultScreenshotsTreeUri))
                            }
                        }
                    }
                }
            }
            return
        }

        // Ignore media-style notifications (handled cleanly by MediaHub)
        if (extras.containsKey(Notification.EXTRA_MEDIA_SESSION)) {
            scope.launch(Dispatchers.Main) { app.mediaHub.refreshSessions() }
            return
        }

        // 3. Progress / download / upload notifications -> IslandActivity.DownloadProgress
        val progressMax = extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
        val progressVal = extras.getInt(Notification.EXTRA_PROGRESS, 0)
        val progressIndet = extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false)
        val isProgressNotif = (notification.category == Notification.CATEGORY_PROGRESS) ||
            progressIndet ||
            (progressMax > 0 && progressVal in 0..progressMax)

        if (isProgressNotif) {
            val rawAppName = runCatching {
                val ai = packageManager.getApplicationInfo(pkg, 0)
                packageManager.getApplicationLabel(ai).toString().trim()
            }.getOrDefault("")
            val appName = rawAppName.ifBlank { "Transfer" }
            val dlId = "download_${sbn.key}"
            val dlTitle = title.ifEmpty { text.ifEmpty { appName } }
            val detail = "$text $subText"
            val speed = Regex("""\d+(?:[.,]\d+)?\s*(?:KB|MB|GB)/s""", RegexOption.IGNORE_CASE).find(detail)?.value.orEmpty()
            val eta = Regex("""\d+\s*(?:sec|min|hr|s|m|h)\s*(?:left|remaining)?""", RegexOption.IGNORE_CASE).find(detail)?.value.orEmpty()
            scope.launch(Dispatchers.Main) {
                val settings = app.settingsRepository.settingsFlow.first()
                if (!settings.notificationsEnabled) return@launch
                if (!progressIndet && progressMax > 0 && progressVal >= progressMax) {
                    app.islandController.removeActivity(dlId)
                    app.islandController.upsertActivity(
                        IslandActivity.Alert(
                            id = "dl_done_${sbn.key}",
                            kind = com.example.island.AlertKind.GENERAL,
                            title = "Download complete",
                            subtitle = dlTitle
                        ),
                        autoShowCompact = true,
                        autoDismissMs = 2000L
                    )
                } else {
                    app.islandController.upsertActivity(
                        IslandActivity.DownloadProgress(
                            id = dlId,
                            packageName = pkg,
                            appName = appName,
                            title = dlTitle,
                            progress = progressVal.coerceAtLeast(0),
                            max = progressMax.coerceAtLeast(100),
                            indeterminate = progressIndet,
                            speedText = speed,
                            etaText = eta
                        ),
                        autoShowCompact = true
                    )
                }
            }
            return
        }

        if (title.isEmpty() && text.isEmpty()) return

        // F1 group summary deduplication: suppress bare summary banner when group children arrive individually
        val isGroupSummary = (notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0
        if (isGroupSummary && !sbn.groupKey.isNullOrBlank()) {
            val hasChildrenInSameGroup = runCatching {
                activeNotifications?.any {
                    it.groupKey == sbn.groupKey &&
                        it.key != sbn.key &&
                        (it.notification.flags and Notification.FLAG_GROUP_SUMMARY) == 0
                } == true
            }.getOrDefault(false)
            if (hasChildrenInSameGroup) return
        }

        // Ajitpal no-flicker rule: skip identical re-posts before hitting DB or controller
        val resolvedTitle = title
        val resolvedText = text.ifEmpty { subText }
        val fingerprint = "$pkg|$resolvedTitle|$resolvedText"
        if (lastPostedFingerprints[sbn.key] == fingerprint) {
            return
        }
        lastPostedFingerprints[sbn.key] = fingerprint

        scope.launch {
            val settings = app.settingsRepository.settingsFlow.first()
            val notifCfg = settings.eventConfig(com.example.system.EventKind.NOTIFICATIONS)
            if (!settings.notificationsEnabled || !notifCfg.enabled) return@launch

            val rawAppName = runCatching {
                val ai = packageManager.getApplicationInfo(pkg, 0)
                packageManager.getApplicationLabel(ai).toString().trim()
            }.getOrDefault("")
            val appName = rawAppName.ifBlank { "Notification" }

            val existingRule = app.database.appRuleDao().getByPackage(pkg)
            if (existingRule == null) {
                app.database.appRuleDao().upsert(
                    AppRuleEntity(packageName = pkg, appName = appName, allowIslandPreview = true)
                )
            } else if (!existingRule.allowIslandPreview) {
                return@launch
            }

            val channelId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                notification.channelId.orEmpty()
            } else {
                ""
            }
            val channelName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && channelId.isNotBlank()) {
                NotificationActionBridge.getChannelsForPackage(pkg)
                    .firstOrNull { it.channelId == channelId }
                    ?.channelName
                    .orEmpty()
            } else {
                ""
            }

            val notifId = "notif_${sbn.key}"
            val notifTitle = resolvedTitle.ifEmpty { appName }

            // F10: Local-only per-channel mute check (read-only system channels)
            val channelRule = if (channelId.isNotBlank()) {
                app.database.channelRuleDao().getByKey("$pkg|$channelId")
            } else {
                null
            } ?: app.database.channelRuleDao().getByKey("$pkg|")
            val isChannelMuted = channelRule?.muted == true

            // F3: OTP extraction (notification-only, never stored in Clipboard DB)
            val detectedOtp = OtpExtractor.extract(notifTitle, resolvedText)
            val isOtp = !detectedOtp.isNullOrBlank()

            if (isChannelMuted && !isOtp) {
                app.database.notificationDao().insert(
                    NotificationEntity(
                        notificationKey = sbn.key,
                        packageName = pkg,
                        appName = appName,
                        title = notifTitle,
                        text = resolvedText,
                        category = notification.category ?: "",
                        channelId = channelId,
                        channelName = channelName,
                        timestamp = sbn.postTime,
                        statusBadge = "Muted channel"
                    )
                )
                app.islandController.recordNotificationDiagnostic(
                    appName = appName,
                    title = notifTitle,
                    timeMs = sbn.postTime,
                    suppressionReason = "Muted channel (${channelName.ifBlank { channelId }})"
                )
                return@launch
            }

            // F6: Spam suppression engine
            val isAlertingNotif = (notification.flags and Notification.FLAG_ONLY_ALERT_ONCE) == 0 ||
                detectedOtp == null
            val spamDecision = app.spamSuppressionEngine.evaluate(
                input = SpamEvaluationInput(
                    packageName = pkg,
                    title = notifTitle,
                    text = resolvedText,
                    category = notification.category ?: "",
                    isOtp = isOtp,
                    isAlerting = isAlertingNotif
                ),
                antiSpamEnabled = settings.antiSpamEnabled,
                neverSuppressPackages = settings.neverSuppressPackages
            )
            app.islandController.updateSuppressedLastHour(app.spamSuppressionEngine.suppressedCountLastHour())

            if (spamDecision.shouldSuppress && !spamDecision.isFirstTriggerOfBurst) {
                app.database.notificationDao().insert(
                    NotificationEntity(
                        notificationKey = sbn.key,
                        packageName = pkg,
                        appName = appName,
                        title = notifTitle,
                        text = resolvedText,
                        category = notification.category ?: "",
                        channelId = channelId,
                        channelName = channelName,
                        timestamp = sbn.postTime,
                        statusBadge = "Suppressed ×${spamDecision.suppressedCountForApp}",
                        suppressedCount = spamDecision.suppressedCountForApp
                    )
                )
                app.islandController.recordNotificationDiagnostic(
                    appName = appName,
                    title = notifTitle,
                    timeMs = sbn.postTime,
                    suppressionReason = "Anti-spam (${spamDecision.reason})"
                )
                return@launch
            }

            val entity = NotificationEntity(
                notificationKey = sbn.key,
                packageName = pkg,
                appName = appName,
                title = notifTitle,
                text = resolvedText,
                category = notification.category ?: "",
                channelId = channelId,
                channelName = channelName,
                timestamp = sbn.postTime,
                statusBadge = if (spamDecision.shouldSuppress) "Suppressed ×${spamDecision.suppressedCountForApp}" else "",
                suppressedCount = if (spamDecision.shouldSuppress) spamDecision.suppressedCountForApp else 0
            )
            app.database.notificationDao().insert(entity)

            // Polite rules: hide banner if user is currently inside that exact app
            val fgPkg = app.islandController.state.value.currentForegroundPackage
            if (settings.hideNotifInForegroundApp && fgPkg == pkg && !isOtp) {
                app.islandController.recordNotificationDiagnostic(
                    appName = appName,
                    title = notifTitle,
                    timeMs = sbn.postTime,
                    suppressionReason = "Suppressed: $appName open in foreground"
                )
                return@launch
            }

            // Lock-screen privacy rules (F3 & general)
            val km = getSystemService(android.app.KeyguardManager::class.java)
            val isLocked = (km?.isKeyguardLocked == true) || app.islandController.state.value.isDeviceLocked
            if (isLocked && settings.lockScreenPreset == LockScreenPreset.HIDDEN && !isOtp) {
                app.islandController.recordNotificationDiagnostic(
                    appName = appName,
                    title = notifTitle,
                    timeMs = sbn.postTime,
                    suppressionReason = "Suppressed: hidden on lock screen"
                )
                return@launch
            }
            val visibleText = when {
                isOtp && isLocked -> "Unlock device to view"
                isLocked && settings.lockScreenPreset == LockScreenPreset.PRIVACY_HIDE_TEXT -> "Notification content hidden"
                else -> resolvedText
            }
            val displayTitle = when {
                isOtp && isLocked -> "Verification code received"
                spamDecision.shouldSuppress && spamDecision.isFirstTriggerOfBurst ->
                    "$appName • ${spamDecision.suppressedCountForApp} more"
                else -> notifTitle
            }

            // Extract rich BigPicture + non-reply actions + contentIntent for opened notification card
            val bigPicture = extractBigPictureOnly(notification)?.let { downscaleNotifPicture(it) }
            NotificationMediaCache.putPicture(notifId, bigPicture)
            NotificationMediaCache.putContentIntent(notifId, notification.contentIntent)

            // F5: Palette extraction off main thread cached by packageName|versionCode
            val iconAccent = if (settings.adaptiveAppAccentEnabled) {
                com.example.ui.theme.IslandColors.extractAppIconAccentCached(
                    context = this@IslandNotificationListener,
                    packageName = pkg,
                    dao = app.database.appIconAccentDao(),
                    fallbackColorInt = notification.color
                )
            } else {
                null
            }
            val iconAccentArgb = iconAccent?.let { (it.value shr 32).toInt() }

            // Rule §9: NO inline reply — exclude actions that attach RemoteInput
            val safeActions = notification.actions.orEmpty()
                .filter { action -> action.remoteInputs.isNullOrEmpty() && !action.title.isNullOrBlank() }
                .take(4)
                .mapIndexed { idx, action ->
                    NotificationActionItem(
                        index = idx,
                        title = action.title.toString().trim(),
                        pendingIntent = action.actionIntent
                    )
                }

            val preview = IslandActivity.NotificationPreview(
                id = notifId,
                packageName = pkg,
                appName = appName,
                title = displayTitle,
                text = visibleText,
                hasPicture = bigPicture != null,
                actions = safeActions,
                channelId = channelId,
                channelName = channelName,
                iconAccentArgb = iconAccentArgb,
                notificationKey = sbn.key,
                otpCode = if (isOtp && !isLocked) detectedOtp else null,
                otpExpiresAtMs = if (isOtp) System.currentTimeMillis() + 60_000L else 0L,
                isOtpRedacted = isOtp && isLocked,
                suppressedCount = if (spamDecision.shouldSuppress) spamDecision.suppressedCountForApp else 0,
                statusBadge = if (spamDecision.shouldSuppress) "Suppressed ×${spamDecision.suppressedCountForApp}" else "",
                isOngoing = (notification.flags and Notification.FLAG_ONGOING_EVENT) != 0,
                isGroupChild = !sbn.groupKey.isNullOrBlank() && !isGroupSummary,
                groupKey = sbn.groupKey,
                timestamp = sbn.postTime
            )

            val dwellMs = if (isOtp) 60_000L else settings.alertsDwellMs.coerceIn(1500L, 10000L)

            // F14: Queue while hidden in landscape instead of popping over fullscreen landscape apps
            if (app.islandController.state.value.isLandscapeHidden) {
                app.islandController.queueWhileLandscape(
                    activity = preview,
                    dwellMs = dwellMs,
                    autoExpand = notifCfg.autoExpand && !spamDecision.shouldSuppress,
                    isOtp = isOtp
                )
                return@launch
            }

            app.islandController.recordNotificationDiagnostic(
                appName = appName,
                title = notifTitle,
                timeMs = sbn.postTime,
                suppressionReason = if (isLocked && visibleText != resolvedText) "Redacted text on lock screen" else "None"
            )

            app.islandController.upsertActivity(
                preview,
                autoShowCompact = true,
                autoDismissMs = dwellMs,
                autoExpandToFull = notifCfg.autoExpand && !spamDecision.shouldSuppress
            )
        }
    }

    private fun androidx.compose.ui.graphics.Color.toArgbCompat(): Int {
        return android.graphics.Color.argb(
            (alpha * 255f).toInt().coerceIn(0, 255),
            (red * 255f).toInt().coerceIn(0, 255),
            (green * 255f).toInt().coerceIn(0, 255),
            (blue * 255f).toInt().coerceIn(0, 255)
        )
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        sbn ?: return
        lastPostedFingerprints.remove(sbn.key)
        NotificationMediaCache.remove("notif_${sbn.key}")
        val app = applicationContext as? DynamicIslandApp ?: return
        if (sbn.packageName in clockPackages) {
            app.timerEngine.updateMirroredClockTimer(null, null)
        }
        app.islandController.removeActivity("notif_${sbn.key}")
        app.islandController.removeActivity("download_${sbn.key}")
    }

    @Suppress("DEPRECATION")
    private fun extractBigPictureOnly(notification: Notification): Bitmap? {
        val extras = notification.extras ?: return null
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            extras.getParcelable(Notification.EXTRA_PICTURE, Bitmap::class.java)
        } else {
            extras.getParcelable(Notification.EXTRA_PICTURE)
        }
    }

    private fun downscaleNotifPicture(src: Bitmap): Bitmap? = runCatching {
        val maxSide = 512
        val w = src.width.coerceAtLeast(1)
        val h = src.height.coerceAtLeast(1)
        if (w <= maxSide && h <= maxSide) src
        else {
            val scale = maxSide.toFloat() / maxOf(w, h).toFloat()
            Bitmap.createScaledBitmap(src, (w * scale).toInt().coerceAtLeast(16), (h * scale).toInt().coerceAtLeast(16), true)
        }
    }.getOrNull()

    private fun isScreenshotNotification(
        pkg: String,
        title: String,
        text: String,
        notification: Notification
    ): Boolean {
        val combined = "$title $text".lowercase()
        if (combined.contains("screenshot") || combined.contains("screen capture")) return true
        return pkg == "com.miui.screenshot" && extractPictureBitmap(notification) != null
    }

    @Suppress("DEPRECATION")
    private fun extractImageUri(notification: Notification): Uri? {
        val extras = notification.extras ?: return null
        val streamUri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            extras.getParcelable(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            extras.getParcelable(Intent.EXTRA_STREAM)
        }
        if (streamUri != null) return streamUri

        notification.actions?.forEach { action ->
            val pi = action.actionIntent ?: return@forEach
            val intentUri = runCatching {
                val m = android.app.PendingIntent::class.java.getMethod("getIntent")
                val target = m.invoke(pi) as? Intent
                target?.data ?: target?.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
            }.getOrNull()
            if (intentUri != null && intentUri.scheme == "content") return intentUri
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun extractPictureBitmap(notification: Notification): Bitmap? {
        val extras = notification.extras ?: return null
        val bigPic = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            extras.getParcelable(Notification.EXTRA_PICTURE, Bitmap::class.java)
        } else {
            extras.getParcelable(Notification.EXTRA_PICTURE)
        }
        if (bigPic != null) return bigPic

        val largeIconBmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            extras.getParcelable(Notification.EXTRA_LARGE_ICON_BIG, Bitmap::class.java)
                ?: extras.getParcelable(Notification.EXTRA_LARGE_ICON, Bitmap::class.java)
        } else {
            extras.getParcelable(Notification.EXTRA_LARGE_ICON_BIG)
                ?: extras.getParcelable(Notification.EXTRA_LARGE_ICON)
        }
        if (largeIconBmp != null) return largeIconBmp

        return runCatching {
            notification.getLargeIcon()?.loadDrawable(this)?.toBitmap()
        }.getOrNull()
    }

    private fun parseChronometerOrClock(notification: Notification, text: String): Long? {
        if (notification.`when` > System.currentTimeMillis()) {
            return (notification.`when` - System.currentTimeMillis()).coerceAtLeast(0L)
        }
        val match = Regex("""(\d{1,2}):(\d{2})(?::(\d{2}))?""").find(text) ?: return null
        val groups = match.groupValues
        return if (groups[3].isNotEmpty()) {
            val h = groups[1].toLongOrNull() ?: 0L
            val m = groups[2].toLongOrNull() ?: 0L
            val s = groups[3].toLongOrNull() ?: 0L
            ((h * 3600L) + (m * 60L) + s) * 1000L
        } else {
            val m = groups[1].toLongOrNull() ?: 0L
            val s = groups[2].toLongOrNull() ?: 0L
            ((m * 60L) + s) * 1000L
        }
    }
}
