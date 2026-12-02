package com.example.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.example.island.AlertKind
import com.example.island.IslandActivity
import com.example.island.IslandController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Monitors hardware media volume changes, ringer mode transitions (Silent/Vibrate/Ring),
 * and wired/USB/Bluetooth audio output routing using zero-permission Android AudioManager APIs.
 */
class AudioSystemMonitor(
    private val context: Context,
    private val islandController: IslandController,
    private val settingsRepository: SettingsRepository,
    private val onRingerFeedbackSound: () -> Unit = {}
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private var registered = false
    private var latestSettings = IslandSettings()
    private var lastReportedPercent = -1
    private var lastReportedRingerMode = -1
    private var initialDevicesPrimed = false
    private var lastAudioDeviceLabel: String? = null

    init {
        scope.launch {
            settingsRepository.settingsFlow.collectLatest { settings ->
                latestSettings = settings
            }
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent == null) return
            when (intent.action) {
                ACTION_VOLUME_CHANGED -> {
                    val streamType = intent.getIntExtra(EXTRA_VOLUME_STREAM_TYPE, AudioManager.STREAM_MUSIC)
                    if (streamType == AudioManager.STREAM_MUSIC) {
                        emitCurrentVolumeHud(fromUserScrub = false)
                    }
                }
                AudioManager.RINGER_MODE_CHANGED_ACTION -> {
                    val mode = audioManager?.ringerMode ?: return
                    if (lastReportedRingerMode == -1) {
                        lastReportedRingerMode = mode
                        return
                    }
                    if (mode == lastReportedRingerMode) return
                    lastReportedRingerMode = mode
                    if (!latestSettings.notificationsEnabled) return
                    val (title, subtitle) = when (mode) {
                        AudioManager.RINGER_MODE_SILENT -> "Silent" to "Ringtone & alerts muted"
                        AudioManager.RINGER_MODE_VIBRATE -> "Vibrate" to "Haptic alert mode"
                        else -> "Ring" to "Sound profile active"
                    }
                    onRingerFeedbackSound()
                    islandController.upsertActivity(
                        IslandActivity.Alert(
                            id = "alert_ringer_mode",
                            kind = AlertKind.RINGER_MODE,
                            title = title,
                            subtitle = subtitle
                        ),
                        autoShowCompact = true,
                        autoDismissMs = 1900L
                    )
                }
            }
        }
    }

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
            val external = addedDevices.firstOrNull { it.isSink && isExternalAudioSink(it.type) }
            if (!initialDevicesPrimed) {
                initialDevicesPrimed = true
                lastAudioDeviceLabel = currentOutputLabel()
                return
            }
            if (external == null) return
            val label = deviceLabel(external)
            lastAudioDeviceLabel = label
            islandController.updateEarbudsBattery(label, null)
            if (latestSettings.batteryEnabled) {
                islandController.upsertActivity(
                    IslandActivity.Alert(
                        id = "alert_audio_route",
                        kind = AlertKind.EARBUDS_BATTERY,
                        title = label,
                        subtitle = "Audio output connected"
                    ),
                    autoShowCompact = true,
                    autoDismissMs = 2100L
                )
            }
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
            if (removedDevices.any { it.isSink && isExternalAudioSink(it.type) }) {
                val activeExternal = audioManager?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                    ?.firstOrNull { isExternalAudioSink(it.type) }
                if (activeExternal == null) {
                    lastAudioDeviceLabel = null
                    islandController.updateEarbudsBattery(null, null)
                } else {
                    val label = deviceLabel(activeExternal)
                    lastAudioDeviceLabel = label
                    islandController.updateEarbudsBattery(label, null)
                }
            }
        }
    }

    fun start() {
        if (registered) return
        val am = audioManager ?: return
        lastReportedPercent = currentVolumePercent(am)
        lastReportedRingerMode = am.ringerMode
        val filter = IntentFilter().apply {
            addAction(ACTION_VOLUME_CHANGED)
            addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
        }
        runCatching {
            ContextCompat.registerReceiver(
                context,
                receiver,
                filter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
        }.onFailure {
            runCatching { context.registerReceiver(receiver, filter) }
        }
        runCatching {
            am.registerAudioDeviceCallback(audioDeviceCallback, Handler(Looper.getMainLooper()))
        }
        registered = true
    }

    fun stop() {
        if (!registered) return
        runCatching { context.unregisterReceiver(receiver) }
        runCatching { audioManager?.unregisterAudioDeviceCallback(audioDeviceCallback) }
        registered = false
    }

    /**
     * Adjusts media stream volume up/down and immediately emits the live Island Volume HUD pill.
     */
    fun stepMusicVolume(raise: Boolean) {
        val am = audioManager ?: return
        val dir = if (raise) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        runCatching {
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, 0)
        }
        emitCurrentVolumeHud(fromUserScrub = true)
    }

    fun toggleMusicMute() {
        val am = audioManager ?: return
        val currentlyMuted = currentVolumePercent(am) == 0 ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && am.isStreamMute(AudioManager.STREAM_MUSIC))
        runCatching {
            val dir = if (currentlyMuted) AudioManager.ADJUST_UNMUTE else AudioManager.ADJUST_MUTE
            am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, 0)
        }
        emitCurrentVolumeHud(fromUserScrub = true)
    }

    fun notifyVolumeChanged() {
        emitCurrentVolumeHud(fromUserScrub = true)
    }

    private fun emitCurrentVolumeHud(fromUserScrub: Boolean) {
        val am = audioManager ?: return
        val pct = currentVolumePercent(am)
        val isMuted = pct == 0 || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && am.isStreamMute(AudioManager.STREAM_MUSIC))
        if (!fromUserScrub && pct == lastReportedPercent) return
        lastReportedPercent = pct
        islandController.showVolumeHud(
            percent = pct,
            isMuted = isMuted,
            outputLabel = currentOutputLabel()
        )
    }

    fun currentOutputLabel(): String {
        val am = audioManager ?: return "Speaker"
        val outputs = runCatching { am.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull().orEmpty()
        val ext = outputs.firstOrNull { isExternalAudioSink(it.type) }
        return if (ext != null) deviceLabel(ext) else "Speaker"
    }

    private fun currentVolumePercent(am: AudioManager): Int {
        val max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val cur = am.getStreamVolume(AudioManager.STREAM_MUSIC).coerceIn(0, max)
        return ((cur.toFloat() / max.toFloat()) * 100f).roundToInt().coerceIn(0, 100)
    }

    private fun isExternalAudioSink(type: Int): Boolean {
        if (type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
            type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
            type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
            type == AudioDeviceInfo.TYPE_USB_HEADSET ||
            type == AudioDeviceInfo.TYPE_USB_DEVICE
        ) {
            return true
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            (type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
        ) {
            return true
        }
        return false
    }

    private fun deviceLabel(info: AudioDeviceInfo): String {
        val product = info.productName?.toString()?.trim()?.takeIf { it.isNotBlank() && !it.equals("null", ignoreCase = true) }
        if (product != null && product.length <= 20) return product
        return when (info.type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> "Bluetooth Audio"
            AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Wired Audio"
            AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE -> "USB Audio"
            else -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                (info.type == AudioDeviceInfo.TYPE_BLE_HEADSET || info.type == AudioDeviceInfo.TYPE_BLE_SPEAKER)
            ) {
                "LE Audio"
            } else {
                "External Audio"
            }
        }
    }

    companion object {
        private const val ACTION_VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION"
        private const val EXTRA_VOLUME_STREAM_TYPE = "android.media.EXTRA_VOLUME_STREAM_TYPE"
    }
}
