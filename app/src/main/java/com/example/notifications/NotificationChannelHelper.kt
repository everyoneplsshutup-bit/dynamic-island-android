package com.example.notifications

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import android.provider.Settings
import android.service.notification.NotificationListenerService
import com.example.island.NotificationActionItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.lang.ref.WeakReference
import java.util.Locale

data class ChannelInfoItem(
    val packageName: String,
    val channelId: String,
    val channelName: String,
    val importance: Int
) {
    val compoundKey: String get() = "$packageName|$channelId"
    val isSystemBlocked: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && importance == NotificationManager.IMPORTANCE_NONE
}

data class ActionDispatchResult(
    val success: Boolean,
    val message: String? = null
)

/**
 * Coordinates NotificationListenerService actions (F1) & read-only channel inspection (F10).
 * Hard rule: read-only channel queries only; never mutates system channels.
 */
object NotificationActionBridge {
    @Volatile
    private var listenerRef: WeakReference<NotificationListenerService>? = null

    fun attachListener(service: NotificationListenerService) {
        listenerRef = WeakReference(service)
    }

    fun detachListener(service: NotificationListenerService) {
        if (listenerRef?.get() === service) {
            listenerRef = null
        }
    }

    fun requestRebind(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            runCatching {
                NotificationListenerService.requestRebind(
                    ComponentName(context, IslandNotificationListener::class.java)
                )
            }
        }
    }

    fun isApproveAction(label: String): Boolean {
        val lower = label.trim().lowercase(Locale.ROOT)
        return lower.contains("approve") ||
            lower.contains("allow") ||
            lower.contains("accept") ||
            lower.contains("confirm")
    }

    fun isDenyAction(label: String): Boolean {
        val lower = label.trim().lowercase(Locale.ROOT)
        return lower.contains("deny") ||
            lower.contains("reject") ||
            lower.contains("decline") ||
            lower.contains("block")
    }

    fun requiresDoubleConfirm(label: String, title: String = "", text: String = ""): Boolean {
        val combined = "$label $title $text".lowercase(Locale.ROOT)
        return combined.contains("pay") ||
            combined.contains("transfer") ||
            combined.contains("send $") ||
            combined.contains("upi") ||
            combined.contains("login") ||
            combined.contains("approve sign-in") ||
            combined.contains("sign in")
    }

    fun executeAction(action: NotificationActionItem): ActionDispatchResult {
        val pi = action.pendingIntent ?: return ActionDispatchResult(false, "Action unavailable")
        return try {
            pi.send()
            ActionDispatchResult(true)
        } catch (_: PendingIntent.CanceledException) {
            ActionDispatchResult(false, "Action expired")
        } catch (t: Throwable) {
            ActionDispatchResult(false, t.message ?: "Action failed")
        }
    }

    fun cancelAndVerify(
        key: String,
        scope: CoroutineScope,
        onStillPresentOngoing: () -> Unit
    ) {
        val nls = listenerRef?.get() ?: return
        runCatching { nls.cancelNotification(key) }
        scope.launch {
            delay(600L)
            val stillPresent = runCatching {
                listenerRef?.get()?.activeNotifications?.any { it.key == key } == true
            }.getOrDefault(false)
            if (stillPresent) {
                onStillPresentOngoing()
            }
        }
    }

    fun snoozeNotification(key: String, durationMs: Long): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        val nls = listenerRef?.get() ?: return false
        return runCatching {
            nls.snoozeNotification(key, durationMs)
            true
        }.getOrDefault(false)
    }

    fun getSnoozedKeys(): Set<String> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return emptySet()
        val nls = listenerRef?.get() ?: return emptySet()
        return runCatching {
            nls.snoozedNotifications?.mapNotNull { it.key }?.toSet() ?: emptySet()
        }.getOrDefault(emptySet())
    }

    fun getActiveNotificationKeys(): Set<String> {
        val nls = listenerRef?.get() ?: return emptySet()
        return runCatching {
            nls.activeNotifications?.mapNotNull { it.key }?.toSet() ?: emptySet()
        }.getOrDefault(emptySet())
    }

    /**
     * Read-only channel query via NotificationListenerService.getNotificationChannels (API 26+).
     * Never writes or modifies system channels.
     */
    fun getChannelsForPackage(packageName: String): List<ChannelInfoItem> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || packageName.isBlank()) {
            return emptyList()
        }
        val nls = listenerRef?.get() ?: return emptyList()
        val channels: List<NotificationChannel> = runCatching {
            nls.getNotificationChannels(packageName, Process.myUserHandle())
        }.getOrNull().orEmpty()
        return channels.map { ch ->
            ChannelInfoItem(
                packageName = packageName,
                channelId = ch.id.orEmpty(),
                channelName = ch.name?.toString()?.takeIf { it.isNotBlank() } ?: ch.id.orEmpty(),
                importance = ch.importance
            )
        }.sortedBy { it.channelName.lowercase(Locale.ROOT) }
    }

    fun openSystemChannelSettings(context: Context, packageName: String, channelId: String) {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && channelId.isNotBlank()) {
            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                putExtra(Settings.EXTRA_CHANNEL_ID, channelId)
            }
        } else {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
            }
        }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }
}
