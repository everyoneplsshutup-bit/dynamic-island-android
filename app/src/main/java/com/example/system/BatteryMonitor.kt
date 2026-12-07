package com.example.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import com.example.island.AlertKind
import com.example.island.IslandActivity
import com.example.island.IslandController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

data class BatteryUiState(
    val levelPercent: Int = 100,
    val isCharging: Boolean = false,
    val isFull: Boolean = false,
    val pluggedLabel: String = "Battery",
    val wattageWatts: Float? = null,
    val isTrickleCharging: Boolean = false,
    val estimatedMinutesToFull: Int? = null,
    val isEstimatingChargeTime: Boolean = false
)

/**
 * F8 BatteryMonitor:
 * - Real battery watts from BATTERY_PROPERTY_CURRENT_NOW (µA) * EXTRA_VOLTAGE (mV), ignoring 0 / Int.MIN_VALUE
 * - EMA alpha = 0.3f sampled every 3.5s while visible charging capsule active
 * - < 0.5 W flagged as Trickle charging; > 10s stale reading invalidates watts to null
 * - computeChargeTimeRemaining() (API 28+) -> rounded minutes, 30s "Calculating..." warm-up, local-rate fallback
 * - 2-second plug/unplug debounce
 */
class BatteryMonitor(
    private val context: Context,
    private val islandController: IslandController,
    private val settingsRepository: SettingsRepository? = null,
    private val onChargingSound: () -> Unit = {},
    private val onLowBatterySound: () -> Unit = {}
) {
    companion object {
        private const val EMA_ALPHA = 0.3f
        private const val SAMPLE_INTERVAL_MS = 3_500L
        private const val STALE_WATTS_MS = 10_000L
        private const val DEBOUNCE_PLUG_MS = 2_000L
        private const val CALCULATING_WINDOW_MS = 30_000L

        fun resolvePluggedLabel(isCharging: Boolean, watts: Float?): String {
            if (!isCharging) return "Battery"
            return when {
                watts != null && watts >= 15.0f -> "Fast charging"
                watts != null && watts in 0.1f..5.0f -> "Slow charging"
                else -> "Charging"
            }
        }

        fun computeWatts(currentMicroAmps: Int, voltageMilliVolts: Int): Float? {
            if (currentMicroAmps == 0 || currentMicroAmps == Int.MIN_VALUE || voltageMilliVolts <= 0) {
                return null
            }
            val amps = abs(currentMicroAmps) / 1_000_000f
            val volts = voltageMilliVolts / 1_000f
            val watts = amps * volts
            return watts.takeIf { it > 0f && it <= 150f }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val batteryManager = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager

    private val _state = MutableStateFlow(BatteryUiState())
    val state: StateFlow<BatteryUiState> = _state.asStateFlow()

    @Volatile
    private var latestSettings: IslandSettings = IslandSettings()

    private var registered = false
    private var lastChargingState: Boolean? = null
    private var lastVoltageMv: Int = -1
    private var smoothedWatts: Float? = null
    private var lastValidWattsAtMs: Long = 0L
    private var chargeStartedAtMs: Long = 0L
    private var chargeStartPercent: Int = 0
    private var lastFullNotified = false
    private var shownLow20 = false
    private var shownLow15 = false
    private var shownLow10 = false

    private var samplingJob: Job? = null
    private var unplugDebounceJob: Job? = null
    private var plugDebounceJob: Job? = null

    init {
        settingsRepository?.let { repo ->
            scope.launch {
                repo.settingsFlow.collectLatest { latestSettings = it }
            }
        }
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent == null) return
            when (intent.action) {
                Intent.ACTION_BATTERY_CHANGED -> handleBatteryChanged(intent)
                Intent.ACTION_POWER_CONNECTED -> {
                    unplugDebounceJob?.cancel()
                    plugDebounceJob?.cancel()
                    plugDebounceJob = scope.launch {
                        delay(DEBOUNCE_PLUG_MS)
                        val cur = _state.value
                        shownLow20 = false
                        shownLow15 = false
                        shownLow10 = false
                        if (chargeStartedAtMs == 0L) {
                            chargeStartedAtMs = System.currentTimeMillis()
                            chargeStartPercent = cur.levelPercent
                        }
                        islandController.updateBatteryTelemetry(cur.levelPercent, isCharging = true, isLowBatteryWarning = false)
                        emitChargingCapsule(
                            pct = cur.levelPercent,
                            isFull = cur.isFull,
                            wattage = cur.wattageWatts,
                            isTrickle = cur.isTrickleCharging,
                            pluggedLabel = cur.pluggedLabel,
                            etaMin = cur.estimatedMinutesToFull,
                            isEstimating = cur.isEstimatingChargeTime,
                            isFreshConnect = true
                        )
                        ensureSamplingLoop()
                    }
                }
                Intent.ACTION_POWER_DISCONNECTED -> {
                    plugDebounceJob?.cancel()
                    unplugDebounceJob?.cancel()
                    unplugDebounceJob = scope.launch {
                        delay(DEBOUNCE_PLUG_MS)
                        if (!_state.value.isCharging) {
                            lastFullNotified = false
                            smoothedWatts = null
                            chargeStartedAtMs = 0L
                            stopSamplingLoop()
                            islandController.removeActivity("battery_charging")
                            val cur = _state.value
                            islandController.updateBatteryTelemetry(
                                cur.levelPercent,
                                isCharging = false,
                                isLowBatteryWarning = cur.levelPercent <= 15
                            )
                        }
                    }
                }
                android.bluetooth.BluetoothDevice.ACTION_ACL_CONNECTED,
                "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED" -> {
                    handleBluetoothIntent(intent)
                }
            }
        }
    }

    internal fun handleBluetoothIntent(intent: Intent) {
        val action = intent.action ?: return
        val lvl = intent.getIntExtra("android.bluetooth.device.extra.BATTERY_LEVEL", -1)
        @Suppress("DEPRECATION")
        val device = intent.getParcelableExtra<android.bluetooth.BluetoothDevice>(
            android.bluetooth.BluetoothDevice.EXTRA_DEVICE
        )
        val devName = runCatching { device?.name }.getOrNull()?.takeIf { it.isNotBlank() }
            ?: intent.getStringExtra("extra_device_name_override")?.takeIf { it.isNotBlank() }
            ?: "Bluetooth Device"

        if (action == android.bluetooth.BluetoothDevice.ACTION_ACL_CONNECTED) {
            if (lvl in 0..100) {
                islandController.updateEarbudsBattery(devName, lvl)
            }
            if (latestSettings.batteryEnabled) {
                val titleText = if (lvl in 0..100) "$devName · $lvl%" else devName
                islandController.upsertActivity(
                    IslandActivity.Alert(
                        id = "alert_bt_connect_${devName.hashCode()}",
                        kind = AlertKind.BLUETOOTH_CONNECTED,
                        title = titleText,
                        subtitle = "Bluetooth connected"
                    ),
                    autoShowCompact = true,
                    autoDismissMs = 2500L
                )
            }
            return
        }

        if (lvl in 0..100) {
            islandController.updateEarbudsBattery(devName, lvl)
            if (latestSettings.batteryEnabled) {
                islandController.upsertActivity(
                    IslandActivity.Alert(
                        id = "alert_earbuds_${devName.hashCode()}",
                        kind = AlertKind.EARBUDS_BATTERY,
                        title = "$devName · $lvl%",
                        subtitle = "Bluetooth audio connected"
                    ),
                    autoShowCompact = true,
                    autoDismissMs = 2000L
                )
            }
        }
    }

    fun start() {
        if (registered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_POWER_CONNECTED)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
            addAction("android.bluetooth.device.action.BATTERY_LEVEL_CHANGED")
            addAction(android.bluetooth.BluetoothDevice.ACTION_ACL_CONNECTED)
        }
        val sticky = context.registerReceiver(receiver, filter)
        registered = true
        sticky?.let { handleBatteryChanged(it) }
    }

    fun stop() {
        stopSamplingLoop()
        unplugDebounceJob?.cancel()
        plugDebounceJob?.cancel()
        if (!registered) return
        runCatching { context.unregisterReceiver(receiver) }
        registered = false
    }

    private fun ensureSamplingLoop() {
        if (samplingJob?.isActive == true) return
        samplingJob = scope.launch {
            while (isActive) {
                delay(SAMPLE_INTERVAL_MS)
                val cur = _state.value
                if (!cur.isCharging) break
                val chargingVisible = islandController.state.value.activityQueue.any { it.id == "battery_charging" } ||
                    islandController.state.value.mode.name != "IDLE"
                if (chargingVisible) {
                    sampleLivePowerAndUpdate(cur.levelPercent, cur.isFull, cur.pluggedLabel)
                }
            }
        }
    }

    private fun stopSamplingLoop() {
        samplingJob?.cancel()
        samplingJob = null
    }

    private fun sampleLivePowerAndUpdate(pct: Int, isFull: Boolean, pluggedLabel: String) {
        val now = System.currentTimeMillis()
        val currentUa = batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: Int.MIN_VALUE
        val instantWatts = computeWatts(currentUa, lastVoltageMv)
        if (instantWatts != null) {
            smoothedWatts = if (smoothedWatts == null) {
                instantWatts
            } else {
                smoothedWatts!! * (1f - EMA_ALPHA) + instantWatts * EMA_ALPHA
            }
            lastValidWattsAtMs = now
        } else if (now - lastValidWattsAtMs > STALE_WATTS_MS) {
            smoothedWatts = null
        }

        val wattsOut = smoothedWatts
        val trickle = wattsOut != null && wattsOut < 0.5f
        val displayWatts = if (trickle) null else wattsOut
        val (etaMin, estimating) = computeEtaMinutes(pct, isFull, displayWatts, now)
        val speedLabel = resolveSpeedLabel(
            pluggedLabel = _state.value.pluggedLabel,
            watts = displayWatts,
            isTrickle = trickle
        )

        _state.value = _state.value.copy(
            pluggedLabel = speedLabel,
            wattageWatts = displayWatts,
            isTrickleCharging = trickle,
            estimatedMinutesToFull = etaMin,
            isEstimatingChargeTime = estimating
        )
        if (islandController.state.value.activityQueue.any { it.id == "battery_charging" }) {
            emitChargingCapsule(
                pct = pct,
                isFull = isFull,
                wattage = displayWatts,
                isTrickle = trickle,
                pluggedLabel = speedLabel,
                etaMin = etaMin,
                isEstimating = estimating,
                isFreshConnect = false
            )
        }
    }

    private fun resolveSpeedLabel(pluggedLabel: String, watts: Float?, isTrickle: Boolean): String = when {
        isTrickle -> "Slow charging"
        watts != null && watts >= 15f -> "Fast charging"
        watts != null && watts < 7.5f -> "Slow charging"
        watts != null -> "Charging"
        pluggedLabel.equals("Wireless", ignoreCase = true) -> "Wireless"
        pluggedLabel.equals("USB", ignoreCase = true) -> "USB"
        else -> "Charging"
    }

    private fun computeEtaMinutes(
        pct: Int,
        isFull: Boolean,
        watts: Float?,
        nowMs: Long
    ): Pair<Int?, Boolean> {
        if (isFull || pct >= 100) return null to false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && batteryManager != null) {
            val sysMs = runCatching { batteryManager?.computeChargeTimeRemaining() ?: -1L }.getOrDefault(-1L)
            if (sysMs > 0L) {
                val mins = (sysMs / 60_000f).roundToInt().coerceIn(1, 999)
                return mins to false
            }
        }
        val elapsedSincePlug = if (chargeStartedAtMs > 0L) nowMs - chargeStartedAtMs else 0L
        if (elapsedSincePlug < CALCULATING_WINDOW_MS) {
            return null to true
        }
        val gainedPct = (pct - chargeStartPercent).coerceAtLeast(0)
        if (gainedPct >= 2 && elapsedSincePlug > 30_000L) {
            val minsElapsed = elapsedSincePlug / 60_000f
            val ratePctPerMin = gainedPct / minsElapsed
            if (ratePctPerMin > 0.05f) {
                return ((100 - pct) / ratePctPerMin).roundToInt().coerceIn(1, 999) to false
            }
        }
        if (watts != null && watts >= 2f) {
            // Rough 18Wh nominal battery fallback estimate
            val estHours = ((100 - pct) / 100f) * (18f / watts)
            return (estHours * 60f).roundToInt().coerceIn(1, 999) to false
        }
        return null to true
    }

    private fun handleBatteryChanged(intent: Intent) {
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
        val pct = if (level >= 0) ((level * 100f) / scale).toInt().coerceIn(0, 100) else _state.value.levelPercent

        val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val isFull = status == BatteryManager.BATTERY_STATUS_FULL || (isCharging && pct >= 100)
        val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        val rawPlugged = when (plugged) {
            BatteryManager.BATTERY_PLUGGED_AC -> "Charging"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
            else -> "Battery"
        }

        val voltageMv = intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)
        if (voltageMv > 0) lastVoltageMv = voltageMv

        val now = System.currentTimeMillis()
        if (isCharging && chargeStartedAtMs == 0L) {
            chargeStartedAtMs = now
            chargeStartPercent = pct
        } else if (!isCharging) {
            chargeStartedAtMs = 0L
        }

        val currentUa = batteryManager?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: Int.MIN_VALUE
        val instantWatts = if (isCharging) computeWatts(currentUa, lastVoltageMv) else null
        if (instantWatts != null) {
            smoothedWatts = if (smoothedWatts == null) instantWatts else smoothedWatts!! * (1f - EMA_ALPHA) + instantWatts * EMA_ALPHA
            lastValidWattsAtMs = now
        } else if (!isCharging || now - lastValidWattsAtMs > STALE_WATTS_MS) {
            smoothedWatts = null
        }

        val wattsOut = if (isCharging) smoothedWatts else null
        val isTrickle = isCharging && wattsOut != null && wattsOut < 0.5f
        val displayWatts = if (isTrickle) null else wattsOut
        val pluggedLabel = if (isCharging) resolveSpeedLabel(rawPlugged, displayWatts, isTrickle) else rawPlugged
        val (etaMin, estimating) = if (isCharging) computeEtaMinutes(pct, isFull, displayWatts, now) else (null to false)

        val lowWarningActive = !isCharging && pct <= 15
        _state.value = BatteryUiState(
            levelPercent = pct,
            isCharging = isCharging,
            isFull = isFull,
            pluggedLabel = pluggedLabel,
            wattageWatts = displayWatts,
            isTrickleCharging = isTrickle,
            estimatedMinutesToFull = etaMin,
            isEstimatingChargeTime = estimating
        )
        islandController.updateBatteryTelemetry(
            levelPercent = pct,
            isCharging = isCharging,
            isLowBatteryWarning = lowWarningActive
        )

        val wasCharging = lastChargingState
        lastChargingState = isCharging

        if (isCharging) {
            unplugDebounceJob?.cancel()
            shownLow20 = false
            shownLow15 = false
            shownLow10 = false
            ensureSamplingLoop()
            if (wasCharging == false) {
                emitChargingCapsule(pct, isFull, displayWatts, isTrickle, pluggedLabel, etaMin, estimating, isFreshConnect = true)
            } else if (islandController.state.value.activityQueue.any { it.id == "battery_charging" }) {
                emitChargingCapsule(pct, isFull, displayWatts, isTrickle, pluggedLabel, etaMin, estimating, isFreshConnect = false)
            }
        } else {
            stopSamplingLoop()
            if (pct > 22) {
                shownLow20 = false
                shownLow15 = false
                shownLow10 = false
            } else {
                val cfg = latestSettings.eventConfig(EventKind.LOW_BATTERY)
                if (latestSettings.batteryEnabled && cfg.enabled) {
                    when {
                        pct <= 10 && !shownLow10 -> {
                            shownLow10 = true
                            shownLow15 = true
                            shownLow20 = true
                            emitLowBatteryCapsule(pct, cfg.autoExpand)
                        }
                        pct <= 15 && !shownLow15 -> {
                            shownLow15 = true
                            shownLow20 = true
                            emitLowBatteryCapsule(pct, cfg.autoExpand)
                        }
                        pct <= 20 && !shownLow20 -> {
                            shownLow20 = true
                            emitLowBatteryCapsule(pct, cfg.autoExpand)
                        }
                    }
                }
            }
        }

        if (isFull && !lastFullNotified) {
            lastFullNotified = true
            val cfg = latestSettings.eventConfig(EventKind.CHARGING)
            if (latestSettings.batteryEnabled && cfg.enabled) {
                islandController.upsertActivity(
                    IslandActivity.Alert(
                        id = "alert_charging_full",
                        kind = AlertKind.CHARGING_FULL,
                        title = "Battery Full (100%)",
                        subtitle = "Unplug charger to preserve battery health"
                    ),
                    autoShowCompact = true,
                    autoDismissMs = 2000L,
                    autoExpandToFull = cfg.autoExpand
                )
            }
        } else if (!isCharging) {
            lastFullNotified = false
        }
    }

    private fun emitLowBatteryCapsule(pct: Int, autoExpand: Boolean) {
        onLowBatterySound()
        islandController.upsertActivity(
            IslandActivity.Alert(
                id = "alert_low_battery_$pct",
                kind = AlertKind.LOW_BATTERY,
                title = "Low Battery · $pct%",
                subtitle = if (pct <= 15) "Connect charger soon" else "20% battery remaining"
            ),
            autoShowCompact = true,
            autoDismissMs = 2000L,
            autoExpandToFull = autoExpand
        )
    }

    private fun emitChargingCapsule(
        pct: Int,
        isFull: Boolean,
        wattage: Float?,
        isTrickle: Boolean,
        pluggedLabel: String,
        etaMin: Int?,
        isEstimating: Boolean,
        isFreshConnect: Boolean
    ) {
        val cfg = latestSettings.eventConfig(EventKind.CHARGING)
        if (!latestSettings.batteryEnabled || !cfg.enabled) return
        if (isFreshConnect) onChargingSound()
        val capsuleDuration = 2800L
        islandController.upsertActivity(
            IslandActivity.Charging(
                levelPercent = pct,
                isCharging = true,
                isFull = isFull,
                wattageWatts = wattage,
                isTrickleCharging = isTrickle,
                pluggedLabel = pluggedLabel,
                estimatedMinutesToFull = etaMin,
                isEstimatingChargeTime = isEstimating
            ),
            autoShowCompact = isFreshConnect,
            autoDismissMs = if (isFreshConnect) capsuleDuration else null,
            autoExpandToFull = isFreshConnect && cfg.autoExpand
        )
    }
}
