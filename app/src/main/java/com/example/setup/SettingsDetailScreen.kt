package com.example.setup

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.DocumentsContract
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.BuildConfig
import com.example.DynamicIslandApp
import com.example.ocr.OcrPrivacyGate
import com.example.search.LaunchableApp
import com.example.system.AccentTheme
import com.example.system.AnimationStyle
import com.example.system.CompactPreference
import com.example.system.CompanionPosition
import com.example.system.ContentEffect
import com.example.system.EventGroup
import com.example.system.EventKind
import com.example.system.ExpandedSwipeAction
import com.example.system.HapticsStrength
import com.example.system.IdleWidgetType
import com.example.system.IslandGesture
import com.example.system.IslandSettings
import com.example.system.LockScreenPreset
import com.example.system.MiniCapsuleSize
import com.example.system.OpeningEffect
import com.example.ui.theme.LocalAppBackdrop
import com.example.system.PillSizePreset
import com.example.system.PillStyle
import com.example.system.PillSwipeAction
import com.example.system.WhenIdleMode
import com.example.ui.theme.CrimsonPillButton
import com.example.ui.theme.IslandColors
import com.example.ui.theme.MockupScreenHeader
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.ObsidianCrimsonBackground
import com.example.ui.theme.ObsidianGlassCard
import com.example.ui.theme.ObsidianPillButton
import com.example.ui.theme.islandGlassChrome
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import kotlinx.coroutines.launch

@Composable
fun SettingsGroupDetailScreen(
    app: DynamicIslandApp,
    group: SettingsGroup,
    onBack: () -> Unit,
    onOpenCalibration: () -> Unit,
    onOpenFeaturePicker: () -> Unit,
    onOpenNotificationHistory: () -> Unit,
    onOpenWizard: () -> Unit
) {
    val settings by app.settingsRepository.settingsFlow.collectAsState(initial = IslandSettings())
    val islandState by app.islandController.state.collectAsState()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var showOcrDisclosure by remember { mutableStateOf(false) }
    var showResetConfirm by remember { mutableStateOf(false) }
    var showDeleteAllConfirm by remember { mutableStateOf(false) }
    var showBackupDialog by remember { mutableStateOf(false) }
    var showMotionDemoDialog by remember { mutableStateOf(false) }
    var motionSubSection by remember { mutableIntStateOf(0) }
    var backupText by remember { mutableStateOf("") }
    var showAppMultiPickerFor by remember { mutableStateOf<String?>(null) }
    var testLandscapeLocked by remember { mutableStateOf(false) }

    val calendarPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        scope.launch {
            app.calendarMonitor.refreshNow()
        }
        if (!granted) {
            Toast.makeText(context, "Calendar permission needed for upcoming meeting pills", Toast.LENGTH_SHORT).show()
        }
    }

    val screenshotsFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { treeUri ->
        if (treeUri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            scope.launch {
                app.settingsRepository.update { it.copy(vaultScreenshotsTreeUri = treeUri.toString()) }
                Toast.makeText(context, "Screenshots folder linked for 10-min Auto-Shelf", Toast.LENGTH_SHORT).show()
            }
        }
    }

    ObsidianCrimsonBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 600.dp)
                .align(Alignment.TopCenter)
        ) {
            MockupScreenHeader(
                title = group.title,
                subtitle = group.subtitle,
                icon = group.icon,
                onBack = onBack,
                backTestTag = "settings_detail_back"
            )

            LazyColumn(
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .navigationBarsPadding()
                    .testTag("settings_detail_list")
            ) {
                when (group) {
                    SettingsGroup.LOOK -> {
                        val lookAccent = IslandColors.resolveAccentColor(context, settings.accentTheme)
                        val selectPillStyle: (PillStyle) -> Unit = { style ->
                            app.soundManager.playTap()
                            scope.launch { app.settingsRepository.update { it.copy(pillStyle = style) } }
                        }
                        item {
                            ObsidianGlassCard(accentColor = lookAccent) {
                                SettingsSectionHeader("Pill Style & Live Preview")
                                Spacer(Modifier.height(6.dp))
                                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                    PillStyle.entries.forEachIndexed { idx, style ->
                                        SegmentedButton(
                                            selected = settings.pillStyle == style,
                                            onClick = { selectPillStyle(style) },
                                            shape = SegmentedButtonDefaults.itemShape(idx, PillStyle.entries.size),
                                            modifier = Modifier.testTag("look_style_${style.name.lowercase()}")
                                        ) {
                                            Text(style.label, fontSize = 11.sp, maxLines = 1)
                                        }
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                // S12: Preview strip uses the exact same LIQUID_EDGE_AGSL shader path as the overlay
                                val previewAgslSnapshot = com.example.ui.theme.rememberAgslPreviewBackdropSnapshot(lookAccent)
                                val previewStripBackdrop = rememberLayerBackdrop()
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(18.dp))
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .matchParentSize()
                                            .layerBackdrop(previewStripBackdrop)
                                            .background(
                                                Brush.horizontalGradient(
                                                    colors = listOf(
                                                        lookAccent.copy(alpha = 0.62f),
                                                        Color(0xFF1F2B44),
                                                        lookAccent.copy(alpha = 0.72f),
                                                        Color(0xFF182236)
                                                    )
                                                )
                                            )
                                    )
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(8.dp)
                                    ) {
                                        PillStyle.entries.forEach { style ->
                                            val selected = settings.pillStyle == style
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(44.dp)
                                                    .islandGlassChrome(
                                                        shape = CircleShape,
                                                        pillStyle = style,
                                                        glassDensity = settings.glassDensity,
                                                        reduceGlass = settings.reduceGlass,
                                                        solidFallback = false,
                                                        accentColor = lookAccent,
                                                        isHighlighted = selected,
                                                        backdrop = if (style == PillStyle.APPLE_GLASS) previewStripBackdrop else null,
                                                        liveBackdrop = if (style == PillStyle.LIQUID_GLASS || style == PillStyle.BLACK) previewAgslSnapshot else null
                                                    )
                                                    .clickable { selectPillStyle(style) }
                                                    .padding(horizontal = 8.dp)
                                                    .testTag("look_preview_${style.name.lowercase()}"),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .size(9.dp)
                                                            .clip(CircleShape)
                                                            .background(if (selected) lookAccent else Color.White.copy(alpha = 0.30f))
                                                    )
                                                    Text(
                                                        text = style.label,
                                                        color = Color.White,
                                                        fontSize = 11.sp,
                                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                                        maxLines = 1
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                // §3-7 / S12 / #18.8 §1a: Honest live-bend status (loop-liveness-aware)
                                val liveSnap by app.liveBackdropManager.snapshot.collectAsState()
                                val islandState by app.islandController.state.collectAsState()
                                val nowElapsedMs = android.os.SystemClock.elapsedRealtime()
                                val isFrameFresh = app.liveBackdropManager.isLiveFrameUsableNow()
                                val lastFrameAgeMs = if (liveSnap.frameTimestampMs > 0L) {
                                    (nowElapsedMs - liveSnap.frameTimestampMs).coerceAtLeast(0L)
                                } else {
                                    0L
                                }
                                val heldStatusText = resolveHeldBackdropStatusText(islandState)
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(Color(0x16FFFFFF))
                                        .padding(horizontal = 10.dp, vertical = 7.dp)
                                        .testTag("look_live_bend_status")
                                ) {
                                    Text(
                                        text = resolveLiveBendStatusText(
                                            pillStyle = settings.pillStyle,
                                            solidFallback = settings.solidFallback,
                                            isSessionActive = liveSnap.isProjectionSessionActive,
                                            hasBitmap = liveSnap.bitmap != null,
                                            fallbackReason = liveSnap.fallbackReason,
                                            isFrameFresh = isFrameFresh,
                                            lastFrameAgeMs = lastFrameAgeMs,
                                            isStale = liveSnap.isStale,
                                            watchdogRecoveries = liveSnap.watchdogRecoveries,
                                            watchdogExhausted = liveSnap.watchdogExhausted,
                                            watchdogRestarting = liveSnap.watchdogRestarting,
                                            watchdogRegranting = liveSnap.watchdogRegranting,
                                            watchdogLastLoopPassMs = liveSnap.watchdogLastLoopPassMs,
                                            nowElapsedMs = nowElapsedMs,
                                            heldStatusText = heldStatusText
                                        ),
                                        color = Color.White.copy(alpha = 0.84f),
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (
                                        shouldShowGrantLiveBendAction(
                                            pillStyle = settings.pillStyle,
                                            solidFallback = settings.solidFallback,
                                            isSessionActive = liveSnap.isProjectionSessionActive,
                                            hasBitmap = liveSnap.bitmap != null,
                                            isFrameFresh = isFrameFresh,
                                            isStale = liveSnap.isStale,
                                            watchdogExhausted = liveSnap.watchdogExhausted,
                                            watchdogLastLoopPassMs = liveSnap.watchdogLastLoopPassMs,
                                            nowElapsedMs = nowElapsedMs
                                        )
                                    ) {
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = "Grant capture",
                                            color = Color.Black,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(lookAccent)
                                                .clickable {
                                                    app.soundManager.playTap()
                                                    val currentState = app.islandController.state.value
                                                    val tapNowMs = android.os.SystemClock.elapsedRealtime()
                                                    val loopDeadNow = liveSnap.isProjectionSessionActive &&
                                                        liveSnap.watchdogLastLoopPassMs > 0L &&
                                                        (tapNowMs - liveSnap.watchdogLastLoopPassMs).coerceAtLeast(0L) >
                                                        com.example.ocr.MediaProjectionCaptureService.LIVE_LOOP_WATCHDOG_THRESHOLD_MS
                                                    val isStalled = loopDeadNow || liveSnap.watchdogExhausted ||
                                                        (liveSnap.isProjectionSessionActive && (liveSnap.isStale || !isFrameFresh))
                                                    if (isStalled) {
                                                        scope.launch {
                                                            handleLiveBendGrantTap(
                                                                context = context,
                                                                app = app,
                                                                isStalledSession = true,
                                                                currentState = currentState,
                                                                settings = settings
                                                            )
                                                        }
                                                    } else if (!com.example.ocr.MediaProjectionCaptureService.isSafeIdleCaptureState(currentState, settings)) {
                                                        android.util.Log.i(
                                                            com.example.ocr.MediaProjectionCaptureService.LIVE_BACKDROP_LOOP_TAG,
                                                            "live-grant-tap sessionActive=false loopAlive=false mode=${currentState.mode.name}"
                                                        )
                                                        val msg = "Close the island panel first, then grant capture"
                                                        app.islandController.showTransientBanner(msg)
                                                        android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
                                                    } else {
                                                        android.util.Log.i(
                                                            com.example.ocr.MediaProjectionCaptureService.LIVE_BACKDROP_LOOP_TAG,
                                                            "live-grant-tap sessionActive=false loopAlive=false mode=${currentState.mode.name}"
                                                        )
                                                        com.example.ocr.MediaProjectionPromptActivity.launchForLiveBackdrop(context)
                                                    }
                                                }
                                                .padding(horizontal = 10.dp, vertical = 4.dp)
                                                .testTag("look_grant_live_bend")
                                        )
                                    }
                                    if (settings.pillStyle != PillStyle.LIQUID_GLASS && !settings.solidFallback) {
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = "Switch",
                                            color = lookAccent,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(lookAccent.copy(alpha = 0.18f))
                                                .clickable { selectPillStyle(PillStyle.LIQUID_GLASS) }
                                                .padding(horizontal = 10.dp, vertical = 4.dp)
                                                .testTag("look_switch_to_liquid_glass")
                                        )
                                    }
                                }
                                // Follow-up #18.7 §1a.4: UI-visible watchdog diagnostics row (updates every 1 s).
                                if (liveSnap.isProjectionSessionActive || liveSnap.watchdogExhausted) {
                                    @Suppress("UNUSED_VARIABLE")
                                    val tickSeq = liveSnap.diagnosticsTickSeq
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        text = formatWatchdogDiagnosticsText(
                                            snapshot = liveSnap,
                                            nowElapsedMs = android.os.SystemClock.elapsedRealtime()
                                        ),
                                        color = Color.White.copy(alpha = 0.62f),
                                        fontSize = 10.sp,
                                        maxLines = 2,
                                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .then(
                                                if (com.example.BuildConfig.DEBUG) {
                                                    // Follow-up #18.8 §1b.1: Hidden debug-only long-press seam
                                                    // (tap does nothing; no menu entry / no visible label).
                                                    Modifier.pointerInput(Unit) {
                                                        detectTapGestures(
                                                            onLongPress = {
                                                                com.example.ocr.MediaProjectionCaptureService
                                                                    .triggerDebugWatchdogLoopKill("diagnostics-row")
                                                            }
                                                        )
                                                    }
                                                } else {
                                                    Modifier
                                                }
                                            )
                                            .padding(horizontal = 10.dp, vertical = 2.dp)
                                            .testTag("look_watchdog_state")
                                    )
                                }
                            }
                        }
                        item {
                            ObsidianGlassCard(accentColor = lookAccent) {
                                SettingsSectionHeader("Pill Size")
                                Spacer(Modifier.height(6.dp))
                                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                    PillSizePreset.entries.forEachIndexed { idx, preset ->
                                        SegmentedButton(
                                            selected = settings.pillSizePreset == preset,
                                            onClick = {
                                                app.soundManager.playTap()
                                                scope.launch { app.settingsRepository.update { it.copy(pillSizePreset = preset) } }
                                            },
                                            shape = SegmentedButtonDefaults.itemShape(idx, PillSizePreset.entries.size),
                                            modifier = Modifier.testTag("look_size_${preset.name.lowercase()}")
                                        ) {
                                            Text(preset.label, fontSize = 12.sp, maxLines = 1)
                                        }
                                    }
                                }
                                Spacer(Modifier.height(12.dp))
                                // Item #4: Adjustable Pill / Bar Length (clamped to keep status bar icons clear)
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Pill Length", color = Color.White, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            text = if (settings.pillLengthDp <= 0f) "Auto" else "${settings.pillLengthDp.toInt()} dp",
                                            color = lookAccent,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 12.sp,
                                            style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")
                                        )
                                        if (settings.pillLengthDp > 0f) {
                                            Text(
                                                text = "Auto",
                                                color = Color.White.copy(alpha = 0.85f),
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier
                                                    .clip(CircleShape)
                                                    .background(Color(0x22FFFFFF))
                                                    .clickable {
                                                        app.soundManager.playTap()
                                                        scope.launch { app.settingsRepository.update { it.copy(pillLengthDp = 0f) } }
                                                    }
                                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                                                    .testTag("look_pill_length_auto")
                                            )
                                        }
                                    }
                                }
                                Slider(
                                    value = if (settings.pillLengthDp <= 0f) 196f else settings.pillLengthDp.coerceIn(
                                        com.example.system.SettingsRepository.MIN_PILL_LENGTH_DP,
                                        com.example.system.SettingsRepository.MAX_PILL_LENGTH_DP
                                    ),
                                    onValueChange = { v ->
                                        scope.launch { app.settingsRepository.update { it.copy(pillLengthDp = v) } }
                                    },
                                    valueRange = com.example.system.SettingsRepository.MIN_PILL_LENGTH_DP..com.example.system.SettingsRepository.MAX_PILL_LENGTH_DP,
                                    colors = SliderDefaults.colors(thumbColor = lookAccent, activeTrackColor = lookAccent),
                                    modifier = Modifier.testTag("look_pill_length_slider")
                                )
                                Text(
                                    text = "Automatically stays clear of the camera cutout and left/right status bar icons.",
                                    color = Color.White.copy(alpha = 0.62f),
                                    fontSize = 11.sp
                                )
                                Spacer(Modifier.height(10.dp))
                                // Item #9: Adjustable Expanded Panel Corner Radius
                                Row(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text("Expanded Corner Radius", color = Color.White, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                                    Text(
                                        text = "${settings.expandedCornerRadiusDp.toInt()} dp",
                                        color = lookAccent,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp,
                                        style = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")
                                    )
                                }
                                Slider(
                                    value = settings.expandedCornerRadiusDp.coerceIn(
                                        com.example.system.SettingsRepository.MIN_EXPANDED_CORNER_RADIUS_DP,
                                        com.example.system.SettingsRepository.MAX_EXPANDED_CORNER_RADIUS_DP
                                    ),
                                    onValueChange = { v ->
                                        scope.launch { app.settingsRepository.update { it.copy(expandedCornerRadiusDp = v) } }
                                    },
                                    valueRange = com.example.system.SettingsRepository.MIN_EXPANDED_CORNER_RADIUS_DP..com.example.system.SettingsRepository.MAX_EXPANDED_CORNER_RADIUS_DP,
                                    colors = SliderDefaults.colors(thumbColor = lookAccent, activeTrackColor = lookAccent),
                                    modifier = Modifier.testTag("look_corner_radius_slider")
                                )
                            }
                        }
                        item {
                            ObsidianGlassCard(accentColor = lookAccent) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Glass Density", color = Color.White, fontWeight = FontWeight.Medium)
                                    Text(
                                        if (settings.glassDensity < 0.35f) "Clear" else if (settings.glassDensity > 0.72f) "Tinted" else "Balanced",
                                        color = lookAccent,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Slider(
                                    value = settings.glassDensity,
                                    onValueChange = { v -> scope.launch { app.settingsRepository.update { it.copy(glassDensity = v) } } },
                                    enabled = settings.pillStyle != PillStyle.BLACK && !settings.solidFallback,
                                    colors = SliderDefaults.colors(
                                        thumbColor = lookAccent,
                                        activeTrackColor = lookAccent
                                    )
                                )
                            }
                        }
                        item {
                            SwitchRow(
                                title = "Reduce Glass",
                                helper = "Softer tint and lighter specular highlights for low power & clarity.",
                                checked = settings.reduceGlass,
                                onCheckedChange = { c -> scope.launch { app.settingsRepository.update { it.copy(reduceGlass = c) } } }
                            )
                        }
                        item {
                            SwitchRow(
                                title = "Solid Fallback",
                                helper = "Use solid black background instead of translucent glass on floating chrome.",
                                checked = settings.solidFallback,
                                onCheckedChange = { c -> scope.launch { app.settingsRepository.update { it.copy(solidFallback = c) } } }
                            )
                        }
                        item {
                            ObsidianGlassCard(accentColor = lookAccent) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    SettingsSectionHeader("Accent Colour")
                                    Text(settings.accentTheme.label, color = lookAccent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                }
                                Spacer(Modifier.height(10.dp))
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    AccentTheme.entries.forEach { theme ->
                                        val swatchColor = if (theme == AccentTheme.DYNAMIC) {
                                            IslandColors.extractMaterialYouAccent(context)
                                        } else {
                                            Color(theme.swatchHex)
                                        }
                                        val active = settings.accentTheme == theme
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(4.dp),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(12.dp))
                                                .clickable {
                                                    app.soundManager.playTap()
                                                    scope.launch { app.settingsRepository.update { it.copy(accentTheme = theme) } }
                                                }
                                                .padding(horizontal = 4.dp, vertical = 2.dp)
                                                .testTag("accent_swatch_${theme.name.lowercase()}")
                                        ) {
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier
                                                    .size(36.dp)
                                                    .clip(CircleShape)
                                                    .background(swatchColor)
                                                    .border(
                                                        width = if (active) 2.5.dp else 1.dp,
                                                        color = if (active) Color.White else Color.White.copy(alpha = 0.28f),
                                                        shape = CircleShape
                                                    )
                                            ) {
                                                if (active) {
                                                    Icon(Icons.Filled.Check, contentDescription = theme.label, tint = Color.White, modifier = Modifier.size(18.dp))
                                                }
                                            }
                                            Text(
                                                text = theme.label,
                                                color = if (active) Color.White else IslandColors.TextSecondary,
                                                fontSize = 11.sp,
                                                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        item {
                            SwitchRow(
                                title = "Apple-width idle pill (125 dp)",
                                helper = "Use 125 dp Apple capsule width when idle instead of compact 56 dp camera-hug pill.",
                                checked = settings.appleWidthIdlePill,
                                onCheckedChange = { c -> scope.launch { app.settingsRepository.update { it.copy(appleWidthIdlePill = c) } } }
                            )
                        }
                        item {
                            SwitchRow(
                                title = "Energy Ring around camera",
                                helper = "Battery arc hugging the punch-hole camera cutout.",
                                checked = settings.energyRingEnabled,
                                testTag = "look_idle_ring_switch",
                                onCheckedChange = { c -> scope.launch { app.settingsRepository.update { it.copy(energyRingEnabled = c) } } }
                            )
                        }
                        item {
                            SwitchRow(
                                title = "Idle Ring colour ON",
                                helper = "ON draws the ring in your chosen colour (default green); OFF keeps the ring drawn in black.",
                                checked = settings.idleRingOn,
                                testTag = "look_idle_ring_on_switch",
                                onCheckedChange = { c -> scope.launch { app.settingsRepository.update { it.copy(idleRingOn = c) } } }
                            )
                        }
                        item {
                            var showCustomRingDialog by remember { mutableStateOf(false) }
                            val ringPresets = remember {
                                listOf(
                                    Triple("green", "Green", 0xFF34C759L),
                                    Triple("blue", "Blue", 0xFF0A84FFL),
                                    Triple("purple", "Purple", 0xFFAB7DF8L),
                                    Triple("amber", "Amber", 0xFFFF9F0AL),
                                    Triple("rose", "Rose", 0xFFFF375FL)
                                )
                            }
                            ObsidianGlassCard(accentColor = lookAccent) {
                                Text("Idle Ring Colour", color = Color.White, fontWeight = FontWeight.Medium)
                                Spacer(Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    ringPresets.forEach { (key, label, argb) ->
                                        val selected = settings.idleRingColorArgb == argb
                                        Box(
                                            modifier = Modifier
                                                .size(32.dp)
                                                .clip(CircleShape)
                                                .background(Color(argb.toInt()))
                                                .border(
                                                    width = if (selected) 2.5.dp else 1.dp,
                                                    color = if (selected) Color.White else Color.White.copy(alpha = 0.25f),
                                                    shape = CircleShape
                                                )
                                                .clickable {
                                                    scope.launch {
                                                        app.settingsRepository.update { it.copy(idleRingColorArgb = argb, idleRingOn = true) }
                                                    }
                                                }
                                                .semantics { contentDescription = "Idle ring colour $label" }
                                                .testTag("idle_ring_color_$key")
                                        )
                                    }
                                    Spacer(Modifier.weight(1f))
                                    TextButton(
                                        onClick = { showCustomRingDialog = true },
                                        modifier = Modifier.testTag("idle_ring_color_custom_btn")
                                    ) {
                                        Text("Custom", color = lookAccent, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                            if (showCustomRingDialog) {
                                val initColor = Color(settings.idleRingColorArgb.toInt())
                                var rVal by remember(showCustomRingDialog) { mutableFloatStateOf(initColor.red * 255f) }
                                var gVal by remember(showCustomRingDialog) { mutableFloatStateOf(initColor.green * 255f) }
                                var bVal by remember(showCustomRingDialog) { mutableFloatStateOf(initColor.blue * 255f) }
                                val previewArgb = remember(rVal, gVal, bVal) {
                                    (0xFF000000L) or
                                        ((rVal.toInt().coerceIn(0, 255).toLong()) shl 16) or
                                        ((gVal.toInt().coerceIn(0, 255).toLong()) shl 8) or
                                        (bVal.toInt().coerceIn(0, 255).toLong())
                                }
                                AlertDialog(
                                    onDismissRequest = { showCustomRingDialog = false },
                                    modifier = Modifier.testTag("idle_ring_custom_dialog"),
                                    title = { Text("Custom Ring Colour") },
                                    text = {
                                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(28.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(Color(previewArgb.toInt()))
                                            )
                                            Text("Red: ${rVal.toInt()}")
                                            Slider(value = rVal, onValueChange = { rVal = it }, valueRange = 0f..255f)
                                            Text("Green: ${gVal.toInt()}")
                                            Slider(value = gVal, onValueChange = { gVal = it }, valueRange = 0f..255f)
                                            Text("Blue: ${bVal.toInt()}")
                                            Slider(value = bVal, onValueChange = { bVal = it }, valueRange = 0f..255f)
                                        }
                                    },
                                    confirmButton = {
                                        TextButton(
                                            onClick = {
                                                showCustomRingDialog = false
                                                scope.launch {
                                                    app.settingsRepository.update {
                                                        it.copy(idleRingColorArgb = previewArgb, idleRingOn = true)
                                                    }
                                                }
                                            },
                                            modifier = Modifier.testTag("idle_ring_custom_apply")
                                        ) {
                                            Text("Apply")
                                        }
                                    },
                                    dismissButton = {
                                        TextButton(onClick = { showCustomRingDialog = false }) {
                                            Text("Cancel")
                                        }
                                    }
                                )
                            }
                        }
                        item {
                            SwitchRow(
                                title = "Island eye",
                                helper = "An occasional animated blue eye peeking from the idle island (blinks & looks around; long-press to hide).",
                                checked = settings.islandEyeEnabled,
                                testTag = "look_island_eye_switch",
                                onCheckedChange = { c -> scope.launch { app.settingsRepository.update { it.copy(islandEyeEnabled = c) } } }
                            )
                        }
                        item {
                            ObsidianGlassCard(accentColor = lookAccent) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Idle Ring Size", color = Color.White, fontWeight = FontWeight.Medium)
                                    Text("${settings.idleRingDiameterDp.toInt()} dp", color = lookAccent, fontWeight = FontWeight.Bold)
                                }
                                Slider(
                                    value = settings.idleRingDiameterDp.coerceIn(18f, 44f),
                                    onValueChange = { v -> scope.launch { app.settingsRepository.update { it.copy(idleRingDiameterDp = v) } } },
                                    valueRange = 18f..44f,
                                    enabled = !settings.appleWidthIdlePill,
                                    colors = SliderDefaults.colors(
                                        thumbColor = lookAccent,
                                        activeTrackColor = lookAccent
                                    ),
                                    modifier = Modifier.testTag("look_idle_ring_slider")
                                )
                            }
                        }
                        item {
                            SwitchRow(
                                title = "Privacy Dots",
                                helper = "Show subtle live dot when another app uses Camera, Mic, or Location.",
                                checked = settings.privacyDotsEnabled,
                                onCheckedChange = { c -> scope.launch { app.settingsRepository.update { it.copy(privacyDotsEnabled = c) } } }
                            )
                        }
                        item {
                            SwitchRow(
                                title = "Rotate Vinyl Album Art",
                                helper = "Gently spin album art in Expanded Music while audio plays.",
                                checked = settings.rotateAlbumArt,
                                onCheckedChange = { c -> scope.launch { app.settingsRepository.update { it.copy(rotateAlbumArt = c) } } }
                            )
                        }
                        item {
                            SwitchRow(
                                title = "Adaptive App Accent",
                                helper = "Tint incoming notification pills & rings from the posting app's icon color.",
                                checked = settings.adaptiveAppAccentEnabled,
                                onCheckedChange = { c -> scope.launch { app.settingsRepository.update { it.copy(adaptiveAppAccentEnabled = c) } } },
                                testTag = "look_adaptive_accent_switch"
                            )
                        }
                    }

                    SettingsGroup.MOTION -> {
                        item {
                            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                listOf("All", "Background", "Animations", "Gestures").forEachIndexed { idx, label ->
                                    SegmentedButton(
                                        selected = motionSubSection == idx,
                                        onClick = {
                                            app.soundManager.playTap()
                                            motionSubSection = idx
                                        },
                                        shape = SegmentedButtonDefaults.itemShape(idx, 4),
                                        modifier = Modifier.testTag("motion_subtab_${label.lowercase()}")
                                    ) {
                                        Text(label, fontSize = 11.sp, maxLines = 1)
                                    }
                                }
                            }
                        }

                        if (motionSubSection == 1) {
                            item {
                                ObsidianGlassCard {
                                    SettingsSectionHeader("Background & Surface")
                                    Spacer(Modifier.height(6.dp))
                                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                        PillStyle.entries.forEachIndexed { idx, style ->
                                            SegmentedButton(
                                                selected = settings.pillStyle == style,
                                                onClick = { scope.launch { app.settingsRepository.update { it.copy(pillStyle = style) } } },
                                                shape = SegmentedButtonDefaults.itemShape(idx, PillStyle.entries.size)
                                            ) {
                                                Text(style.label, fontSize = 11.sp, maxLines = 1)
                                            }
                                        }
                                    }
                                    Spacer(Modifier.height(8.dp))
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("Glass Density", color = Color.White, fontWeight = FontWeight.Medium)
                                        Text("${(settings.glassDensity * 100).toInt()}%", color = MaterialTheme.colorScheme.primary)
                                    }
                                    Slider(
                                        value = settings.glassDensity,
                                        onValueChange = { v -> scope.launch { app.settingsRepository.update { it.copy(glassDensity = v) } } },
                                        enabled = settings.pillStyle != PillStyle.BLACK && !settings.solidFallback
                                    )
                                }
                            }
                        }

                        if (motionSubSection == 0 || motionSubSection == 2) {
                            item {
                                ObsidianGlassCard {
                                    SettingsSectionHeader("Motion Style (Springy / Standard / Calm)")
                                    Spacer(Modifier.height(6.dp))
                                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                        AnimationStyle.entries.forEachIndexed { idx, style ->
                                            SegmentedButton(
                                                selected = settings.animationStyle == style,
                                                onClick = {
                                                    app.soundManager.playTap()
                                                    scope.launch { app.settingsRepository.update { it.copy(animationStyle = style) } }
                                                },
                                                shape = SegmentedButtonDefaults.itemShape(idx, AnimationStyle.entries.size),
                                                modifier = Modifier.testTag("motion_style_${style.name.lowercase()}")
                                            ) {
                                                Text(style.label, fontSize = 11.sp, maxLines = 1)
                                            }
                                        }
                                    }
                                }
                            }
                            item {
                                ObsidianGlassCard {
                                    SettingsSectionHeader("Capsule Opening Effect")
                                    Spacer(Modifier.height(6.dp))
                                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                        OpeningEffect.entries.forEachIndexed { idx, eff ->
                                            SegmentedButton(
                                                selected = settings.openingEffect == eff,
                                                onClick = {
                                                    app.soundManager.playTap()
                                                    scope.launch { app.settingsRepository.update { it.copy(openingEffect = eff) } }
                                                },
                                                shape = SegmentedButtonDefaults.itemShape(idx, OpeningEffect.entries.size),
                                                modifier = Modifier.testTag("opening_effect_${eff.name.lowercase()}")
                                            ) {
                                                Text(eff.label, fontSize = 11.sp, maxLines = 1)
                                            }
                                        }
                                    }
                                }
                            }
                            item {
                                ObsidianGlassCard {
                                    SettingsSectionHeader("Inner Content Effect")
                                    Spacer(Modifier.height(6.dp))
                                    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                        ContentEffect.entries.forEachIndexed { idx, eff ->
                                            SegmentedButton(
                                                selected = settings.contentEffect == eff,
                                                onClick = {
                                                    app.soundManager.playTap()
                                                    scope.launch { app.settingsRepository.update { it.copy(contentEffect = eff) } }
                                                },
                                                shape = SegmentedButtonDefaults.itemShape(idx, ContentEffect.entries.size),
                                                modifier = Modifier.testTag("content_effect_${eff.name.lowercase()}")
                                            ) {
                                                Text(eff.label, fontSize = 11.sp, maxLines = 1)
                                            }
                                        }
                                    }
                                }
                            }
                            item {
                                ObsidianGlassCard {
                                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Text("Speed", color = Color.White, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                                                Text("${String.format("%.1f", settings.animationSpeed)}x", color = MaterialTheme.colorScheme.primary, fontSize = 12.sp)
                                            }
                                            Slider(
                                                value = settings.animationSpeed,
                                                valueRange = 0.6f..1.6f,
                                                onValueChange = { v -> scope.launch { app.settingsRepository.update { it.copy(animationSpeed = v) } } },
                                                modifier = Modifier.testTag("motion_speed_slider")
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f)) {
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Text("Elasticity", color = Color.White, fontWeight = FontWeight.Medium, fontSize = 13.sp)
                                                Text("${(settings.animationElasticity * 100).toInt()}%", color = MaterialTheme.colorScheme.primary, fontSize = 12.sp)
                                            }
                                            Slider(
                                                value = settings.animationElasticity,
                                                valueRange = 0f..1f,
                                                enabled = settings.animationStyle == AnimationStyle.FRUIT || settings.animationStyle == AnimationStyle.SPRING,
                                                onValueChange = { v -> scope.launch { app.settingsRepository.update { it.copy(animationElasticity = v) } } },
                                                modifier = Modifier.testTag("motion_elasticity_slider")
                                            )
                                        }
                                    }
                                }
                            }
                            item {
                                SwitchRow(
                                    title = "Metaball Glass Effect",
                                    helper = "Liquid RenderEffect blur+threshold merge on Android 13+.",
                                    checked = settings.metaballRenderEffect,
                                    onCheckedChange = { c -> scope.launch { app.settingsRepository.update { it.copy(metaballRenderEffect = c) } } }
                                )
                            }
                        }

                        if (motionSubSection == 0 || motionSubSection == 3) {
                            item {
                                SettingsSectionHeader("4-Way Pill Swipes & Gestures")
                                EnumPickerRow(
                                    title = "Collapsed Pill Swipe Left",
                                    helper = "Next track, cycle notifications, adjust volume, torch, or search.",
                                    selectedLabel = settings.pillSwipeLeftGesture.label,
                                    options = PillSwipeAction.entries.map { it.label to it },
                                    onSelect = { a -> scope.launch { app.settingsRepository.update { it.copy(pillSwipeLeftGesture = a) } } }
                                )
                            }
                            item {
                                EnumPickerRow(
                                    title = "Collapsed Pill Swipe Right",
                                    helper = "Previous track, volume up, torch, or open search.",
                                    selectedLabel = settings.pillSwipeRightGesture.label,
                                    options = PillSwipeAction.entries.map { it.label to it },
                                    onSelect = { a -> scope.launch { app.settingsRepository.update { it.copy(pillSwipeRightGesture = a) } } }
                                )
                            }
                            item {
                                EnumPickerRow(
                                    title = "Collapsed Pill Swipe Up",
                                    helper = "Collapse or dismiss active glimpse.",
                                    selectedLabel = settings.pillSwipeUpGesture.label,
                                    options = PillSwipeAction.entries.map { it.label to it },
                                    onSelect = { a -> scope.launch { app.settingsRepository.update { it.copy(pillSwipeUpGesture = a) } } }
                                )
                            }
                            item {
                                EnumPickerRow(
                                    title = "Collapsed Pill Swipe Down",
                                    helper = "Expand card, open Shelf, or toggle Torch.",
                                    selectedLabel = settings.pillSwipeDownGesture.label,
                                    options = PillSwipeAction.entries.map { it.label to it },
                                    onSelect = { a -> scope.launch { app.settingsRepository.update { it.copy(pillSwipeDownGesture = a) } } }
                                )
                            }
                            item {
                                ObsidianGlassCard {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text("Gesture Sensitivity", color = Color.White, fontWeight = FontWeight.Medium)
                                        Text("${String.format("%.1f", settings.gestureSensitivity)}x", color = MaterialTheme.colorScheme.primary)
                                    }
                                    Slider(
                                        value = settings.gestureSensitivity,
                                        valueRange = 0.6f..1.6f,
                                        onValueChange = { v -> scope.launch { app.settingsRepository.update { it.copy(gestureSensitivity = v) } } }
                                    )
                                }
                            }
                            item {
                                var playgroundStatus by remember { mutableStateOf("Swipe Left, Right, Up, or Down here to test") }
                                var dragAccX by remember { mutableStateOf(0f) }
                                var dragAccY by remember { mutableStateOf(0f) }
                                ObsidianGlassCard(highlighted = true) {
                                    Text("Gesture Playground", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    Spacer(Modifier.height(4.dp))
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(72.dp)
                                            .clip(RoundedCornerShape(18.dp))
                                            .background(IslandColors.ObsidianBg)
                                            .border(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                                            .pointerInput(settings.gestureSensitivity) {
                                                val threshold = (48f / settings.gestureSensitivity.coerceIn(0.6f, 1.6f))
                                                detectDragGestures(
                                                    onDragStart = { dragAccX = 0f; dragAccY = 0f },
                                                    onDrag = { change, dragAmount ->
                                                        change.consume()
                                                        dragAccX += dragAmount.x
                                                        dragAccY += dragAmount.y
                                                    },
                                                    onDragEnd = {
                                                        playgroundStatus = when {
                                                            kotlin.math.abs(dragAccX) >= kotlin.math.abs(dragAccY) && dragAccX < -threshold ->
                                                                "Swipe Left -> ${settings.pillSwipeLeftGesture.label}"
                                                            kotlin.math.abs(dragAccX) >= kotlin.math.abs(dragAccY) && dragAccX > threshold ->
                                                                "Swipe Right -> ${settings.pillSwipeRightGesture.label}"
                                                            dragAccY < -threshold ->
                                                                "Swipe Up -> ${settings.pillSwipeUpGesture.label}"
                                                            dragAccY > threshold ->
                                                                "Swipe Down -> ${settings.pillSwipeDownGesture.label}"
                                                            else -> "Swipe further to trigger gesture"
                                                        }
                                                        app.soundManager.playTap()
                                                    }
                                                )
                                            }
                                            .padding(horizontal = 12.dp)
                                    ) {
                                        Text(playgroundStatus, color = IslandColors.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                    }
                                }
                            }
                            item {
                                EnumPickerRow(
                                    title = "Expanded Card Swipe Left",
                                    helper = "Dismiss active notification or collapse card.",
                                    selectedLabel = settings.expandedSwipeLeftGesture.label,
                                    options = ExpandedSwipeAction.entries.map { it.label to it },
                                    onSelect = { a -> scope.launch { app.settingsRepository.update { it.copy(expandedSwipeLeftGesture = a) } } }
                                )
                            }
                            item {
                                EnumPickerRow(
                                    title = "Expanded Card Swipe Right",
                                    helper = "Cycle to next notification or collapse.",
                                    selectedLabel = settings.expandedSwipeRightGesture.label,
                                    options = ExpandedSwipeAction.entries.map { it.label to it },
                                    onSelect = { a -> scope.launch { app.settingsRepository.update { it.copy(expandedSwipeRightGesture = a) } } }
                                )
                            }
                            item {
                                EnumPickerRow(
                                    title = "Pill Long-Press Action",
                                    helper = "Expand island, trigger Select Mode OCR, or open Customise.",
                                    selectedLabel = settings.longPressGesture.name.replace("_", " "),
                                    options = IslandGesture.entries.map { it.name.replace("_", " ") to it },
                                    onSelect = { g -> scope.launch { app.settingsRepository.update { it.copy(longPressGesture = g) } } }
                                )
                            }
                        }

                        item {
                            ObsidianGlassCard {
                                SettingsSectionHeader("Haptics Strength")
                                Spacer(Modifier.height(6.dp))
                                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                    HapticsStrength.entries.forEachIndexed { idx, h ->
                                        SegmentedButton(
                                            selected = settings.hapticsStrength == h,
                                            onClick = { scope.launch { app.settingsRepository.update { it.copy(hapticsStrength = h) } } },
                                            shape = SegmentedButtonDefaults.itemShape(idx, HapticsStrength.entries.size)
                                        ) {
                                            Text(h.name.lowercase().replaceFirstChar { it.uppercase() })
                                        }
                                    }
                                }
                            }
                        }
                        item {
                            SwitchRow(
                                title = "Two-Stage Open",
                                helper = "First tap reveals Stage 1 compact preview; second tap opens Stage 2 full card.",
                                checked = settings.twoStageOpen,
                                onCheckedChange = { c -> scope.launch { app.settingsRepository.update { it.copy(twoStageOpen = c) } } }
                            )
                        }
                        item {
                            SwitchRow(
                                title = "Reduced Motion",
                                helper = "Uses calm critically-damped transitions (also respects system animation scale).",
                                checked = settings.reducedMotion,
                                onCheckedChange = { c -> scope.launch { app.settingsRepository.update { it.copy(reducedMotion = c) } } }
                            )
                        }
                        item {
                            ObsidianGlassCard {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Sound Effects", color = Color.White, fontWeight = FontWeight.Medium)
                                        Text(
                                            "Short UI chimes for expand, collapse, taps, timer finish, and switches.",
                                            color = IslandColors.TextSecondary,
                                            fontSize = 12.sp
                                        )
                                    }
                                    Spacer(Modifier.width(10.dp))
                                    Switch(
                                        checked = settings.soundEnabled,
                                        onCheckedChange = { enabled ->
                                            if (enabled) {
                                                app.soundManager.updateCachedAudioSettings(true, settings.soundVolume)
                                                app.soundManager.playToggle(isOn = true)
                                            } else {
                                                app.soundManager.playToggle(isOn = false)
                                                app.soundManager.updateCachedAudioSettings(false, settings.soundVolume)
                                            }
                                            scope.launch { app.settingsRepository.update { it.copy(soundEnabled = enabled) } }
                                        },
                                        colors = crimsonSwitchColors(),
                                        modifier = Modifier.testTag("motion_sound_switch")
                                    )
                                }
                            }
                        }
                        item {
                            ObsidianGlassCard {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Sound Volume", color = Color.White, fontWeight = FontWeight.Medium)
                                    Text("${(settings.soundVolume * 100).toInt()}%", color = MaterialTheme.colorScheme.primary)
                                }
                                Slider(
                                    value = settings.soundVolume,
                                    valueRange = 0f..1f,
                                    enabled = settings.soundEnabled,
                                    onValueChange = { v ->
                                        app.soundManager.updateCachedAudioSettings(settings.soundEnabled, v)
                                        scope.launch { app.settingsRepository.update { it.copy(soundVolume = v) } }
                                    },
                                    onValueChangeFinished = { app.soundManager.playTap() },
                                    modifier = Modifier.testTag("motion_sound_volume_slider")
                                )
                            }
                        }
                        item {
                            ObsidianPillButton(
                                text = "Play test sound",
                                icon = Icons.Filled.PlayArrow,
                                enabled = settings.soundEnabled,
                                onClick = {
                                    app.soundManager.playTestSound()
                                    Toast.makeText(context, "Playing test UI chime over media stream", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.fillMaxWidth().testTag("motion_test_sound_btn")
                            )
                        }
                        item {
                            SwitchRow(
                                title = "Extra Morph Sound",
                                helper = "Optional subtle swoosh when the pill morphs sizes (default OFF).",
                                checked = settings.sfxMorphEnabled,
                                enabled = settings.soundEnabled,
                                onCheckedChange = { c -> scope.launch { app.settingsRepository.update { it.copy(sfxMorphEnabled = c) } } }
                            )
                        }
                        item {
                            CrimsonPillButton(
                                text = "Try It · Interactive Motion Demo",
                                icon = Icons.Filled.PlayArrow,
                                onClick = {
                                    app.soundManager.playExpand()
                                    showMotionDemoDialog = true
                                },
                                modifier = Modifier.fillMaxWidth().testTag("motion_try_it_btn")
                            )
                        }
                    }

                    SettingsGroup.MEDIA_PET -> {
                        item {
                            SettingsSectionHeader("Lyrics & Music Playback")
                        }
                        item {
                            SwitchRow(
                                title = "Lyrics download from LRCLIB (lrclib.net)",
                                helper = "Embedded local LRC files load first; fetches synced lyrics from lrclib.net only when missing and toggled ON.",
                                checked = settings.lyricsFromInternet,
                                onCheckedChange = { c -> scope.launch { app.settingsRepository.update { it.copy(lyricsFromInternet = c) } } }
                            )
                        }
                        item {
                            ObsidianGlassCard {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Lyrics Timing Offset", color = Color.White, fontWeight = FontWeight.Medium)
                                    Text(
                                        "${if (settings.lyricsOffsetMs >= 0) "+" else ""}${settings.lyricsOffsetMs} ms",
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Slider(
                                    value = settings.lyricsOffsetMs.toFloat().coerceIn(-5000f, 5000f),
                                    valueRange = -5000f..5000f,
                                    steps = 19,
                                    onValueChange = { v ->
                                        val snapped = (v / 250f).toInt() * 250
                                        scope.launch { app.settingsRepository.update { it.copy(lyricsOffsetMs = snapped) } }
                                    }
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                    OutlinedButton(
                                        onClick = { scope.launch { app.settingsRepository.update { it.copy(lyricsOffsetMs = (it.lyricsOffsetMs - 500).coerceIn(-5000, 5000)) } } },
                                        shape = CircleShape,
                                        modifier = Modifier.weight(1f).height(40.dp)
                                    ) { Text("-500 ms", fontSize = 12.sp) }
                                    OutlinedButton(
                                        onClick = { scope.launch { app.settingsRepository.update { it.copy(lyricsOffsetMs = 0) } } },
                                        shape = CircleShape,
                                        modifier = Modifier.weight(1f).height(40.dp)
                                    ) { Text("Reset", fontSize = 12.sp) }
                                    OutlinedButton(
                                        onClick = { scope.launch { app.settingsRepository.update { it.copy(lyricsOffsetMs = (it.lyricsOffsetMs + 500).coerceIn(-5000, 5000)) } } },
                                        shape = CircleShape,
                                        modifier = Modifier.weight(1f).height(40.dp)
                                    ) { Text("+500 ms", fontSize = 12.sp) }
                                }
                            }
                        }
                        item {
                            SwitchRow(
                                title = "Scroll Long Song Titles in Expanded Card",
                                helper = "Opt-in marquee inside the expanded Music card only (compact pill never scrolls titles).",
                                checked = settings.expandedLyricsMarquee,
                                onCheckedChange = { c -> scope.launch { app.settingsRepository.update { it.copy(expandedLyricsMarquee = c) } } }
                            )
                        }
                    }

                    SettingsGroup.PILL -> {
                        item {
                            ActionRow(
                                title = "Camera Calibration",
                                helper = "Nudge X (${settings.cutoutXOffsetDp.toInt()}dp), Y (${settings.cutoutYOffsetDp.toInt()}dp), W (${settings.cutoutWidthDp.toInt()}dp), H (${settings.cutoutHeightDp.toInt()}dp)",
                                onClick = onOpenCalibration
                            )
                        }
                        item {
                            ObsidianGlassCard {
                                SettingsSectionHeader("When Idle Mode")
                                Spacer(Modifier.height(6.dp))
                                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                    WhenIdleMode.entries.forEachIndexed { idx, mode ->
                                        SegmentedButton(
                                            selected = settings.whenIdleMode == mode,
                                            onClick = {
                                                app.soundManager.playTap()
                                                scope.launch { app.settingsRepository.update { it.copy(whenIdleMode = mode) } }
                                            },
                                            shape = SegmentedButtonDefaults.itemShape(idx, WhenIdleMode.entries.size),
                                            modifier = Modifier.testTag("pill_idle_mode_${mode.name.lowercase()}")
                                        ) {
                                            Text(mode.label, fontSize = 11.sp, maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }
                        if (settings.whenIdleMode == WhenIdleMode.INFO_PILL) {
                            item {
                                EnumPickerRow(
                                    title = "Left Idle Slot Widget",
                                    helper = "Quiet readout left of the camera in Info Pill mode.",
                                    selectedLabel = settings.idleLeftWidget.label,
                                    options = IdleWidgetType.entries.map { it.label to it },
                                    onSelect = { w -> scope.launch { app.settingsRepository.update { it.copy(idleLeftWidget = w) } } }
                                )
                            }
                            item {
                                EnumPickerRow(
                                    title = "Right Idle Slot Widget",
                                    helper = "Quiet readout right of the camera in Info Pill mode.",
                                    selectedLabel = settings.idleRightWidget.label,
                                    options = IdleWidgetType.entries.map { it.label to it },
                                    onSelect = { w -> scope.launch { app.settingsRepository.update { it.copy(idleRightWidget = w) } } }
                                )
                            }
                        }
                        item {
                            ObsidianGlassCard {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                    Text("Alerts Dwell Timer", color = Color.White, fontWeight = FontWeight.Medium)
                                    Text("${String.format("%.1f", settings.alertsDwellMs / 1000f)} s", color = MaterialTheme.colorScheme.primary)
                                }
                                Slider(
                                    value = settings.alertsDwellMs.toFloat().coerceIn(1500f, 10000f),
                                    valueRange = 1500f..10000f,
                                    steps = 16,
                                    onValueChange = { v -> scope.launch { app.settingsRepository.update { it.copy(alertsDwellMs = v.toLong()) } } },
                                    modifier = Modifier.testTag("pill_alerts_dwell_slider")
                                )
                            }
                        }
                        item {
                            ObsidianGlassCard {
                                SettingsSectionHeader("Split Companion Circle Side")
                                Spacer(Modifier.height(6.dp))
                                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                    CompanionPosition.entries.forEachIndexed { idx, side ->
                                        SegmentedButton(
                                            selected = settings.companionPosition == side,
                                            onClick = {
                                                app.soundManager.playTap()
                                                scope.launch { app.settingsRepository.update { it.copy(companionPosition = side) } }
                                            },
                                            shape = SegmentedButtonDefaults.itemShape(idx, CompanionPosition.entries.size),
                                            modifier = Modifier.testTag("pill_companion_${side.name.lowercase()}")
                                        ) {
                                            Text(if (side == CompanionPosition.LEFT) "Left of Camera" else "Right of Camera")
                                        }
                                    }
                                }
                            }
                        }
                        item {
                            ObsidianGlassCard {
                                SettingsSectionHeader("Mini Capsule")
                                Spacer(Modifier.height(6.dp))
                                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                    MiniCapsuleSize.entries.forEachIndexed { idx, sz ->
                                        SegmentedButton(
                                            selected = settings.miniCapsuleSize == sz,
                                            onClick = {
                                                app.soundManager.playTap()
                                                scope.launch { app.settingsRepository.update { it.copy(miniCapsuleSize = sz) } }
                                            },
                                            shape = SegmentedButtonDefaults.itemShape(idx, MiniCapsuleSize.entries.size)
                                        ) {
                                            Text(sz.label, fontSize = 11.sp, maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }
                        item {
                            EnumPickerRow(
                                title = "Compact Pill Priority",
                                helper = "Choose what the compact pill prefers when multiple activities run.",
                                selectedLabel = settings.compactPreference.name.lowercase().replaceFirstChar { it.uppercase() },
                                options = CompactPreference.entries.map { it.name.lowercase().replaceFirstChar { c -> c.uppercase() } to it },
                                onSelect = { pref -> scope.launch { app.settingsRepository.update { it.copy(compactPreference = pref) } } }
                            )
                        }
                        item {
                            EnumPickerRow(
                                title = "Lock-Screen Preset",
                                helper = "Controls island visibility and text redaction while locked.",
                                selectedLabel = settings.lockScreenPreset.name.replace("_", " ").lowercase().replaceFirstChar { it.uppercase() },
                                options = LockScreenPreset.entries.map { it.name.replace("_", " ").lowercase().replaceFirstChar { c -> c.uppercase() } to it },
                                onSelect = { p -> scope.launch { app.settingsRepository.update { it.copy(lockScreenPreset = p) } } }
                            )
                        }
                        item {
                            SwitchRow(
                                title = "Reels / Shorts Shelf Shortcut",
                                helper = "Show a quick Save to Shelf pill when watching Instagram, TikTok, or YouTube.",
                                checked = settings.reelOverlayEnabled,
                                onCheckedChange = { c -> scope.launch { app.settingsRepository.update { it.copy(reelOverlayEnabled = c) } } }
                            )
                        }
                        item {
                            SwitchRow(
                                title = "Swipe Up to Dismiss",
                                helper = "Swipe up on the compact or expanded island to dismiss alerts or collapse.",
                                checked = settings.swipeUpDismissEnabled,
                                onCheckedChange = { c -> scope.launch { app.settingsRepository.update { it.copy(swipeUpDismissEnabled = c) } } }
                            )
                        }
                        item {
                            SwitchRow(
                                title = "Hide Notification When App Is Open",
                                helper = "Suppress banner pop-ups from whichever app is already open on screen.",
                                checked = settings.hideNotifInForegroundApp,
                                onCheckedChange = { c -> scope.launch { app.settingsRepository.update { it.copy(hideNotifInForegroundApp = c) } } }
                            )
                        }
                        item {
                            SwitchRow(
                                title = "Smart Anti-Spam Cooldown",
                                helper = "Suppressed ${islandState.suppressedLastHourCount} noisy bursts in the last hour. OTPs & calls stay exempt.",
                                checked = settings.antiSpamEnabled,
                                onCheckedChange = { c -> scope.launch { app.settingsRepository.update { it.copy(antiSpamEnabled = c) } } },
                                testTag = "pill_antispam_switch"
                            )
                        }
                        item {
                            ActionRow(
                                title = "Never Suppress Apps (${settings.neverSuppressPackages.size})",
                                helper = "Choose apps exempt from Smart Anti-Spam cooldown.",
                                onClick = { showAppMultiPickerFor = "NEVER_SUPPRESS" },
                                testTag = "pill_never_suppress_row"
                            )
                        }
                        item {
                            SwitchRow(
                                title = "Hide Island in Landscape",
                                helper = "Automatically hide the island & popups when watching landscape video or games, draining recent alerts on return.",
                                checked = settings.hideInLandscape,
                                onCheckedChange = { c -> scope.launch { app.settingsRepository.update { it.copy(hideInLandscape = c) } } },
                                testTag = "pill_hide_landscape_switch"
                            )
                        }
                        item {
                            ActionRow(
                                title = if (testLandscapeLocked) "Restore Portrait Orientation" else "Test Landscape Mode",
                                helper = "Quickly rotate this window to landscape to verify F14 hide/drain behavior.",
                                onClick = {
                                    testLandscapeLocked = !testLandscapeLocked
                                    (context as? com.example.MainActivity)?.setRequestedLandscape(testLandscapeLocked)
                                },
                                testTag = "pill_test_landscape_btn"
                            )
                        }
                    }

                    SettingsGroup.FEATURES -> {
                        item {
                            ActionRow(
                                title = "Customise Island (${settings.enabledTabs.size} / 8)",
                                helper = "Choose and reorder up to 8 active modules on the island chooser.",
                                onClick = onOpenFeaturePicker,
                                testTag = "settings_customise_island_row"
                            )
                        }
                        item {
                            ActionRow(
                                title = "Notification Source Apps & History",
                                helper = "View notification inbox and toggle per-app island previews.",
                                onClick = onOpenNotificationHistory
                            )
                        }
                        item {
                            ActionRow(
                                title = "Pinned Quick Launch Shortcuts (${settings.pinnedAppPackages.size})",
                                helper = "Apps shown in the Quick Launch strip inside the expanded island.",
                                onClick = { showAppMultiPickerFor = "PINNED" }
                            )
                        }
                        item {
                            EnumPickerRow(
                                title = "Tap Gesture",
                                helper = "Action when tapping the compact island pill.",
                                selectedLabel = settings.tapGesture.name.replace("_", " "),
                                options = IslandGesture.entries.map { it.name.replace("_", " ") to it },
                                onSelect = { g -> scope.launch { app.settingsRepository.update { it.copy(tapGesture = g) } } }
                            )
                        }
                        item {
                            EnumPickerRow(
                                title = "Long-Press Gesture",
                                helper = "Action when long-pressing the compact island pill.",
                                selectedLabel = settings.longPressGesture.name.replace("_", " "),
                                options = IslandGesture.entries.map { it.name.replace("_", " ") to it },
                                onSelect = { g -> scope.launch { app.settingsRepository.update { it.copy(longPressGesture = g) } } }
                            )
                        }
                        item { SettingsSectionHeader("Master Feature Toggles") }
                        item {
                            SwitchRow("Music (PixelMusic-first)", "Media controls, lyrics & knob seek bar", settings.musicEnabled) { c ->
                                scope.launch { app.settingsRepository.update { it.copy(musicEnabled = c) } }
                            }
                        }
                        item {
                            SwitchRow("Timer & Stopwatch", "Apple Clock ring, wheel pickers & Clock mirror", settings.timerEnabled) { c ->
                                scope.launch { app.settingsRepository.update { it.copy(timerEnabled = c) } }
                            }
                        }
                        item {
                            SwitchRow("Search Launcher", "Apps, pinned apps, contacts, notes & Google handoff", settings.searchEnabled) { c ->
                                scope.launch { app.settingsRepository.update { it.copy(searchEnabled = c) } }
                            }
                        }
                        item {
                            SwitchRow("Notifications & Alerts", "Compact notification previews & event alerts", settings.notificationsEnabled) { c ->
                                scope.launch { app.settingsRepository.update { it.copy(notificationsEnabled = c, alertsEnabled = c) } }
                            }
                        }
                        item {
                            SwitchRow("Charging & Battery", "Charging animation & 100% alert", settings.batteryEnabled) { c ->
                                scope.launch { app.settingsRepository.update { it.copy(batteryEnabled = c) } }
                            }
                        }
                        item {
                            SwitchRow("Quick Toggles", "Torch, DND, brightness, Wi-Fi & Bluetooth panels", settings.togglesEnabled) { c ->
                                scope.launch { app.settingsRepository.update { it.copy(togglesEnabled = c) } }
                            }
                        }
                        item {
                            SwitchRow("10-Minute Photo Shelf", "Auto-expiring screenshots & shared images", settings.vaultEnabled) { c ->
                                scope.launch { app.settingsRepository.update { it.copy(vaultEnabled = c) } }
                            }
                        }
                        item {
                            SwitchRow("Notes, Voice Memo & Clips", "Quick notes, microphone memos & foreground clips", settings.notesEnabled) { c ->
                                scope.launch { app.settingsRepository.update { it.copy(notesEnabled = c, memoEnabled = c, clipsEnabled = c) } }
                            }
                        }
                        item {
                            SwitchRow("OCR Text Copy Feature", "Allows Select Mode (still gated by Privacy toggle)", settings.ocrFeatureEnabled) { c ->
                                scope.launch { app.settingsRepository.update { it.copy(ocrFeatureEnabled = c) } }
                            }
                        }
                        item {
                            SwitchRow(
                                title = "Lock screen action",
                                helper = "Adds a one-tap Lock tile in Tools (uses AccessibilityService, no extra permission).",
                                checked = settings.lockScreenActionEnabled,
                                testTag = "features_lock_screen_switch",
                                onCheckedChange = { c -> scope.launch { app.settingsRepository.update { it.copy(lockScreenActionEnabled = c) } } }
                            )
                        }
                        item {
                            SwitchRow(
                                title = "Focus timer",
                                helper = "Pomodoro 25 min focus / 5 min break cycles inside the Timer panel.",
                                checked = settings.focusTimerEnabled,
                                testTag = "features_focus_timer_switch",
                                onCheckedChange = { c -> scope.launch { app.settingsRepository.update { it.copy(focusTimerEnabled = c) } } }
                            )
                        }
                        item {
                            val calGranted by app.calendarMonitor.hasPermission.collectAsState()
                            SwitchRow(
                                title = "Calendar Next Event (≤60m)",
                                helper = if (calGranted) "Shows upcoming calendar meetings with Join ≤5 min before start." else "Requires Calendar permission to read upcoming meetings.",
                                checked = settings.calendarEventsEnabled,
                                onCheckedChange = { c ->
                                    scope.launch { app.settingsRepository.update { it.copy(calendarEventsEnabled = c) } }
                                    if (c && !app.calendarMonitor.checkPermission()) {
                                        calendarPermissionLauncher.launch(Manifest.permission.READ_CALENDAR)
                                    }
                                },
                                testTag = "features_calendar_switch"
                            )
                        }
                        item {
                            val canWriteSys = remember(settings.autoRotateButtonEnabled) { app.tiltRotateMonitor.canWriteSettings() }
                            SwitchRow(
                                title = "Tilt-to-Rotate Suggestion Chip",
                                helper = "Shows a floating rotate button when you tilt the phone while system Auto-rotate is OFF.",
                                checked = settings.autoRotateButtonEnabled,
                                onCheckedChange = { c -> scope.launch { app.settingsRepository.update { it.copy(autoRotateButtonEnabled = c) } } },
                                testTag = "features_tilt_rotate_switch"
                            )
                            if (settings.autoRotateButtonEnabled && !canWriteSys) {
                                Spacer(Modifier.height(6.dp))
                                ActionRow(
                                    title = "Allow Modify System Settings",
                                    helper = "Required for one-tap landscape lock from the Tilt-to-Rotate chip.",
                                    onClick = { app.tiltRotateMonitor.openWriteSettingsScreen() },
                                    testTag = "features_tilt_write_settings_row"
                                )
                            }
                        }
                        item { SettingsSectionHeader("Event Group Master Switches") }
                        items(EventGroup.entries, key = { "grp_${it.name}" }) { grp ->
                            SwitchRow(
                                title = "${grp.label} Events",
                                helper = "Master switch for all ${grp.label.lowercase()} events in this group.",
                                checked = settings.isGroupEnabled(grp),
                                onCheckedChange = { next ->
                                    scope.launch { app.settingsRepository.setEventGroupEnabled(grp, next) }
                                }
                            )
                        }
                        item { SettingsSectionHeader("Per-Event Behavior Switches") }
                        items(EventKind.entries, key = { it.name }) { kind ->
                            val cfg = settings.eventConfig(kind)
                            ObsidianGlassCard {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(kind.label, color = Color.White, fontWeight = FontWeight.Medium)
                                        Text(kind.subtitle, color = IslandColors.TextSecondary, fontSize = 12.sp)
                                    }
                                    Switch(
                                        checked = cfg.enabled,
                                        onCheckedChange = { next ->
                                            app.soundManager.playToggle(isOn = next)
                                            scope.launch {
                                                app.settingsRepository.update { s ->
                                                    val map = s.perEventConfig.toMutableMap()
                                                    map[kind.name] = cfg.copy(enabled = next)
                                                    s.copy(perEventConfig = map)
                                                }
                                            }
                                        },
                                        colors = crimsonSwitchColors(),
                                        modifier = Modifier.testTag("event_enable_${kind.name.lowercase()}")
                                    )
                                }
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                                ) {
                                    Text("Auto-expand when event arrives", fontSize = 12.sp, color = IslandColors.TextSecondary)
                                    Switch(
                                        checked = cfg.autoExpand,
                                        enabled = cfg.enabled,
                                        onCheckedChange = { nextAuto ->
                                            app.soundManager.playToggle(isOn = nextAuto)
                                            scope.launch {
                                                app.settingsRepository.update { s ->
                                                    val map = s.perEventConfig.toMutableMap()
                                                    map[kind.name] = cfg.copy(autoExpand = nextAuto)
                                                    s.copy(perEventConfig = map)
                                                }
                                            }
                                        },
                                        colors = crimsonSwitchColors(),
                                        modifier = Modifier.testTag("event_autoexpand_${kind.name.lowercase()}")
                                    )
                                }
                            }
                        }
                    }

                    SettingsGroup.PRIVACY -> {
                        item {
                            ObsidianGlassCard(highlighted = settings.screenReadingEnabled) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Screen Reading / OCR (Select Mode)", color = Color.White, fontWeight = FontWeight.Bold)
                                        Text(
                                            "OFF by default. Reads ONLY the exact node you long-press in Select Mode. Never reads passwords or FLAG_SECURE.",
                                            color = IslandColors.TextSecondary,
                                            fontSize = 12.sp
                                        )
                                    }
                                    Switch(
                                        checked = settings.screenReadingEnabled,
                                        onCheckedChange = { wantsOn ->
                                            app.soundManager.playToggle(isOn = wantsOn)
                                            if (wantsOn) {
                                                showOcrDisclosure = true
                                            } else {
                                                scope.launch {
                                                    app.settingsRepository.update {
                                                        it.copy(screenReadingEnabled = false, ocrTierBEnabled = false)
                                                    }
                                                }
                                            }
                                        },
                                        colors = crimsonSwitchColors(),
                                        modifier = Modifier.testTag("privacy_screen_reading_switch")
                                    )
                                }
                            }
                        }
                        item {
                            SwitchRow(
                                title = "OCR Tier B (On-Device ML Kit Crop)",
                                helper = "Opt-in fallback only if Tier A finds no text. Captures one frame, crops to pressed element only, discards immediately.",
                                checked = settings.ocrTierBEnabled,
                                enabled = settings.screenReadingEnabled,
                                onCheckedChange = { c -> scope.launch { app.settingsRepository.update { it.copy(ocrTierBEnabled = c) } } }
                            )
                        }
                        item {
                            SwitchRow(
                                title = "3-Finger Screenshot Auto-Shelf",
                                helper = "Auto-store new screenshots in app-private Shelf for 10 min (24h Trash).",
                                checked = settings.vaultAutoCapture3Finger,
                                onCheckedChange = { c -> scope.launch { app.settingsRepository.update { it.copy(vaultAutoCapture3Finger = c) } } }
                            )
                        }
                        item {
                            ActionRow(
                                title = "Screenshots Folder (SAF Access)",
                                helper = if (settings.vaultScreenshotsTreeUri.isNullOrBlank()) {
                                    "Not linked yet · Tap to select DCIM/Screenshots for automatic 10m Shelf capture"
                                } else {
                                    "Linked · Automatic screenshot Shelf capture active"
                                },
                                onClick = {
                                    app.soundManager.playTap()
                                    val initial = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                        DocumentsContract.buildDocumentUri(
                                            "com.android.externalstorage.documents",
                                            "primary:DCIM/Screenshots"
                                        )
                                    } else null
                                    screenshotsFolderPicker.launch(initial)
                                }
                            )
                        }
                        item {
                            SwitchRow(
                                title = "Foreground Clipboard History",
                                helper = "Captures clipboard only when app/island is in foreground (Android 13 rule).",
                                checked = settings.clipboardHistoryEnabled,
                                onCheckedChange = { c -> scope.launch { app.settingsRepository.update { it.copy(clipboardHistoryEnabled = c) } } }
                            )
                        }
                        item {
                            ObsidianGlassCard(highlighted = true, accentColor = IslandColors.AccentGreen) {
                                Text(
                                    text = "On-Device Privacy Guarantee: Notes, Shelf photos, memos, clips, notification inbox, and OCR stay 100% on your phone. Network access is used ONLY for optional lyrics download from lrclib.net when enabled.",
                                    color = Color.White,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }

                    SettingsGroup.ABOUT -> {
                        item {
                            var permSnap by remember { mutableStateOf(readPermissionStatus(context)) }
                            val lifecycleOwner = LocalLifecycleOwner.current
                            DisposableEffect(lifecycleOwner) {
                                val observer = LifecycleEventObserver { _, event ->
                                    if (event == Lifecycle.Event.ON_RESUME) {
                                        permSnap = readPermissionStatus(context)
                                    }
                                }
                                lifecycleOwner.lifecycle.addObserver(observer)
                                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                            }
                            val islandStateDiag by app.islandController.state.collectAsState()
                            val diag = islandStateDiag.diagnostics
                            ObsidianGlassCard {
                                Text("Dynamic Island v${BuildConfig.VERSION_NAME}", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                Text("Application ID: ${BuildConfig.APPLICATION_ID}", color = IslandColors.TextSecondary, fontSize = 12.sp)
                                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = Color.White.copy(alpha = 0.14f))
                                Text("Live Permissions Status:", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Spacer(Modifier.height(4.dp))
                                Text("• Accessibility Overlay: ${if (permSnap.accessibilityGranted) "Granted" else "Not granted"}", color = IslandColors.TextSecondary, fontSize = 12.sp)
                                Text("• Draw Over Other Apps: ${if (permSnap.overlayGranted) "Granted" else "Not granted"}", color = IslandColors.TextSecondary, fontSize = 12.sp)
                                Text("• Notification Listener: ${if (permSnap.notificationListenerGranted) "Granted" else "Not granted"}", color = IslandColors.TextSecondary, fontSize = 12.sp)
                                Text("• Notifications (Android 13): ${if (permSnap.postNotificationsGranted) "Granted" else "Not granted"}", color = IslandColors.TextSecondary, fontSize = 12.sp)
                                Text("• Do Not Disturb Policy: ${if (permSnap.dndPolicyGranted) "Granted" else "Not granted"}", color = IslandColors.TextSecondary, fontSize = 12.sp)
                                Text("• Microphone: ${if (permSnap.microphoneGranted) "Granted" else "In-context"}", color = IslandColors.TextSecondary, fontSize = 12.sp)
                                Text("• Exact Alarms: ${if (permSnap.exactAlarmGranted) "Granted" else "Not granted"}", color = IslandColors.TextSecondary, fontSize = 12.sp)
                                Text("• Battery Unrestricted: ${if (permSnap.batteryUnrestricted) "Granted" else "Restricted"}", color = IslandColors.TextSecondary, fontSize = 12.sp)
                                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = Color.White.copy(alpha = 0.14f))
                                Text("Runtime Diagnostics:", color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Spacer(Modifier.height(4.dp))
                                Text("• Island Status: ${diag.hiddenReason}", color = IslandColors.TextSecondary, fontSize = 12.sp)
                                Text("• Keep-Alive Service: ${if (diag.serviceAlive) "Running" else "Stopped"}", color = IslandColors.TextSecondary, fontSize = 12.sp)
                                Text("• Last Notification: ${diag.lastNotificationApp}", color = IslandColors.TextSecondary, fontSize = 12.sp)
                                Text("• Last Suppression Reason: ${diag.lastSuppressionReason}", color = IslandColors.TextSecondary, fontSize = 12.sp)
                                Text("• Dead-Zone Collisions: ${diag.deadZoneCollisionCount}", color = IslandColors.TextSecondary, fontSize = 12.sp)
                            }
                        }
                        item {
                            ActionRow("Open Setup Wizard & MIUI Checklist", "Verify all permissions and MIUI keep-alive steps", onClick = onOpenWizard)
                        }
                        item {
                            ActionRow("Backup / Restore Settings", "Export or import settings JSON on-device", onClick = {
                                scope.launch {
                                    backupText = app.settingsRepository.exportBackupJson()
                                    showBackupDialog = true
                                }
                            })
                        }
                        item {
                            Text("Danger Zone", color = IslandColors.CrimsonBright, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        }
                        item {
                            OutlinedButton(
                                onClick = { showResetConfirm = true },
                                shape = CircleShape,
                                border = BorderStroke(1.dp, IslandColors.CrimsonBorder),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = IslandColors.CrimsonBright),
                                modifier = Modifier.fillMaxWidth().height(48.dp)
                            ) {
                                Text("Reset Settings to Default")
                            }
                        }
                        item {
                            Button(
                                onClick = { showDeleteAllConfirm = true },
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(containerColor = IslandColors.CrimsonPrimary, contentColor = Color.White),
                                modifier = Modifier.fillMaxWidth().height(48.dp).testTag("danger_delete_all_btn")
                            ) {
                                Text("Delete All App Data")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showOcrDisclosure) {
        AlertDialog(
            onDismissRequest = { showOcrDisclosure = false },
            containerColor = IslandColors.ObsidianCardElevated,
            titleContentColor = Color.White,
            textContentColor = Color.White,
            title = { Text(OcrPrivacyGate.DISCLOSURE_TITLE) },
            text = { Text(OcrPrivacyGate.DISCLOSURE_BODY) },
            confirmButton = {
                Button(
                    onClick = {
                        showOcrDisclosure = false
                        app.soundManager.playToggle(isOn = true)
                        scope.launch { app.settingsRepository.update { it.copy(screenReadingEnabled = true) } }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = IslandColors.CrimsonPrimary)
                ) { Text("I Understand, Turn ON") }
            },
            dismissButton = { TextButton(onClick = { showOcrDisclosure = false }) { Text("Cancel") } }
        )
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            containerColor = IslandColors.ObsidianCardElevated,
            titleContentColor = Color.White,
            textContentColor = Color.White,
            title = { Text("Reset Settings?") },
            text = { Text("Restores Look, Motion, Pill calibration, and Privacy toggles to defaults.") },
            confirmButton = {
                Button(
                    onClick = {
                        showResetConfirm = false
                        scope.launch { app.settingsRepository.resetSettings() }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = IslandColors.CrimsonPrimary)
                ) { Text("Reset") }
            },
            dismissButton = { TextButton(onClick = { showResetConfirm = false }) { Text("Cancel") } }
        )
    }

    if (showDeleteAllConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteAllConfirm = false },
            containerColor = IslandColors.ObsidianCardElevated,
            titleContentColor = Color.White,
            textContentColor = Color.White,
            title = { Text("Delete All App Data?") },
            text = { Text("Permanently erases all Shelf photos, Notes, Voice Memos, Clipboard history, Notification inbox, and Settings.") },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteAllConfirm = false
                        scope.launch {
                            app.deleteAllUserData()
                            Toast.makeText(context, "All app data deleted", Toast.LENGTH_SHORT).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = IslandColors.CrimsonPrimary)
                ) { Text("Delete Everything") }
            },
            dismissButton = { TextButton(onClick = { showDeleteAllConfirm = false }) { Text("Cancel") } }
        )
    }

    if (showBackupDialog) {
        AlertDialog(
            onDismissRequest = { showBackupDialog = false },
            containerColor = IslandColors.ObsidianCardElevated,
            titleContentColor = Color.White,
            textContentColor = Color.White,
            title = { Text("Backup / Restore Settings JSON") },
            text = {
                OutlinedTextField(
                    value = backupText,
                    onValueChange = { backupText = it },
                    modifier = Modifier.fillMaxWidth().height(180.dp)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        scope.launch {
                            val res = app.settingsRepository.importBackupJson(backupText)
                            Toast.makeText(context, if (res.isSuccess) "Settings restored" else "Invalid JSON", Toast.LENGTH_SHORT).show()
                            showBackupDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = IslandColors.CrimsonPrimary)
                ) { Text("Restore JSON") }
            },
            dismissButton = {
                TextButton(onClick = {
                    app.clipboardMonitor.copyToClipboard(backupText)
                    Toast.makeText(context, "Backup JSON copied", Toast.LENGTH_SHORT).show()
                }) { Text("Copy JSON") }
            }
        )
    }

    if (showAppMultiPickerFor != null) {
        val isNeverSuppressMode = showAppMultiPickerFor == "NEVER_SUPPRESS"
        var allApps by remember { mutableStateOf<List<LaunchableApp>>(emptyList()) }
        LaunchedEffect(Unit) { allApps = app.searchEngine.getInstalledApps() }
        val currentSelection: Set<String> = if (isNeverSuppressMode) {
            settings.neverSuppressPackages
        } else {
            settings.pinnedAppPackages.toSet()
        }

        AlertDialog(
            onDismissRequest = { showAppMultiPickerFor = null },
            containerColor = IslandColors.ObsidianCardElevated,
            titleContentColor = Color.White,
            textContentColor = Color.White,
            title = { Text(if (isNeverSuppressMode) "Never Suppress Apps" else "Pin Quick Launch Shortcuts") },
            text = {
                LazyColumn(modifier = Modifier.height(300.dp)) {
                    items(allApps, key = { it.packageName }) { item ->
                        val isChecked = item.packageName in currentSelection
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch {
                                        app.settingsRepository.update { s ->
                                            if (isNeverSuppressMode) {
                                                val nextSet = s.neverSuppressPackages.toMutableSet()
                                                if (item.packageName in nextSet) nextSet.remove(item.packageName) else nextSet.add(item.packageName)
                                                s.copy(neverSuppressPackages = nextSet)
                                            } else {
                                                val list = s.pinnedAppPackages.toMutableList()
                                                if (item.packageName in list) list.remove(item.packageName) else list.add(item.packageName)
                                                s.copy(pinnedAppPackages = list)
                                            }
                                        }
                                    }
                                }
                                .padding(vertical = 10.dp)
                        ) {
                            Text(item.label, color = Color.White, modifier = Modifier.weight(1f))
                            if (isChecked) {
                                Icon(Icons.Filled.Check, contentDescription = "Selected", tint = IslandColors.CrimsonBright)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { showAppMultiPickerFor = null },
                    colors = ButtonDefaults.buttonColors(containerColor = IslandColors.CrimsonPrimary)
                ) { Text("Done") }
            }
        )
    }

    if (showMotionDemoDialog) {
        InteractiveMotionDemoDialog(
            settings = settings,
            app = app,
            onDismiss = { showMotionDemoDialog = false }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InteractiveMotionDemoDialog(
    settings: IslandSettings,
    app: DynamicIslandApp,
    onDismiss: () -> Unit
) {
    var demoStage by remember { mutableIntStateOf(0) }
    val style = if (settings.reducedMotion) AnimationStyle.NONE else settings.animationStyle
    val targetScaleX = when (demoStage) { 0 -> 0.34f; 1 -> 0.72f; 2 -> 0.90f; 3 -> 1.00f; else -> 0.84f }
    val targetScaleY = when (demoStage) { 0 -> 0.38f; 1 -> 0.44f; 2 -> 0.68f; 3 -> 1.00f; else -> 0.44f }
    val animScaleXState = animateFloatAsState(
        targetValue = targetScaleX,
        animationSpec = MotionTokens.openingEffectSpec(settings.openingEffect, style, settings.animationElasticity, settings.animationSpeed),
        label = "demo_sx"
    )
    val animScaleYState = animateFloatAsState(
        targetValue = targetScaleY,
        animationSpec = MotionTokens.openingEffectSpec(settings.openingEffect, style, settings.animationElasticity, settings.animationSpeed),
        label = "demo_sy"
    )
    var demoEvent by remember { mutableStateOf("Music · Starlight") }
    var demoColor by remember { mutableStateOf(IslandColors.CrimsonBright) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = IslandColors.ObsidianCardElevated,
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = { Text("Try It · ${style.label} (${settings.openingEffect.label})") },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(IslandColors.ObsidianBg),
                    contentAlignment = Alignment.TopCenter
                ) {
                    Box(
                        modifier = Modifier
                            .padding(top = 12.dp, start = 12.dp, end = 12.dp)
                            .widthIn(max = 320.dp)
                            .fillMaxWidth()
                            .height(92.dp)
                            .graphicsLayer { scaleX = animScaleXState.value; scaleY = animScaleYState.value }
                            .clip(RoundedCornerShape(36.dp))
                            .background(IslandColors.ObsidianCard)
                            .border(1.dp, demoColor.copy(alpha = 0.72f), RoundedCornerShape(36.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        AnimatedContent(targetState = demoStage to demoEvent, label = "demo_text") { (st, ev) ->
                            val label = when (st) {
                                0 -> "Idle Ring"
                                1 -> "Compact · $ev"
                                2 -> "Stage 1 · $ev"
                                3 -> "Stage 2 · Expanded"
                                else -> "Split Bubble +1"
                            }
                            Text(label, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        }
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0 to "Idle", 1 to "Compact", 2 to "Stage 1", 3 to "Stage 2", 4 to "Split +1").forEach { (st, title) ->
                        FilterChip(
                            selected = demoStage == st,
                            onClick = {
                                if (st > demoStage) app.soundManager.playExpand() else app.soundManager.playCollapse()
                                demoStage = st
                            },
                            label = { Text(title, fontSize = 11.sp) }
                        )
                    }
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(
                        Triple("Music", "Music · Starlight", IslandColors.CrimsonBright),
                        Triple("Timer", "Timer · 04:30", IslandColors.AccentOrange),
                        Triple("Charging", "Charging · 75%", IslandColors.AccentGreen),
                        Triple("Low Bat", "Low Battery · 15%", IslandColors.AccentRed),
                        Triple("Notif", "Message · Alex", IslandColors.AccentCyan)
                    ).forEach { (chipLabel, evText, color) ->
                        FilterChip(
                            selected = demoEvent == evText,
                            onClick = {
                                app.soundManager.playTap()
                                demoEvent = evText
                                demoColor = color
                                if (demoStage == 0) demoStage = 1
                            },
                            label = { Text(chipLabel, fontSize = 11.sp) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) { Text("Close") }
        }
    )
}

@Composable
private fun SettingsSectionHeader(title: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
        Box(Modifier.width(3.dp).height(14.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(text = title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}

@Composable
private fun SwitchRow(
    title: String,
    helper: String,
    checked: Boolean,
    enabled: Boolean = true,
    testTag: String? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    val app = LocalContext.current.applicationContext as? DynamicIslandApp
    ObsidianGlassCard(contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = Color.White, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                Text(helper, color = IslandColors.TextSecondary, fontSize = 12.sp)
            }
            Spacer(Modifier.width(10.dp))
            Switch(
                checked = checked,
                enabled = enabled,
                onCheckedChange = { next ->
                    app?.soundManager?.playToggle(isOn = next)
                    onCheckedChange(next)
                },
                colors = crimsonSwitchColors(),
                modifier = Modifier.let { if (testTag != null) it.testTag(testTag) else it }
            )
        }
    }
}

@Composable
private fun ActionRow(
    title: String,
    helper: String,
    onClick: () -> Unit,
    testTag: String? = null
) {
    ObsidianGlassCard(
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .let { if (testTag != null) it.testTag(testTag) else it }
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = Color.White, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                Text(helper, color = IslandColors.TextSecondary, fontSize = 12.sp)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = IslandColors.TextSecondary)
        }
    }
}

@Composable
private fun <T> EnumPickerRow(
    title: String,
    helper: String,
    selectedLabel: String,
    options: List<Pair<String, T>>,
    onSelect: (T) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    ObsidianGlassCard(
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        onClick = { expanded = true },
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, color = Color.White, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                Text(helper, color = IslandColors.TextSecondary, fontSize = 12.sp)
            }
            Text(selectedLabel, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { (label, value) ->
                    DropdownMenuItem(
                        text = { Text(label) },
                        onClick = {
                            expanded = false
                            onSelect(value)
                        }
                    )
                }
            }
        }
    }
}

/**
 * Follow-up #18.7 §1a.4: Formats the UI-visible watchdog diagnostics row collected from
 * [com.example.ui.theme.LiveBackdropManager.snapshot] (`look_watchdog_state`).
 */
internal fun formatWatchdogDiagnosticsText(
    snapshot: com.example.ui.theme.LiveBackdropSnapshot,
    nowElapsedMs: Long = android.os.SystemClock.elapsedRealtime()
): String {
    val stateLabel = when {
        snapshot.watchdogExhausted -> "exhausted"
        snapshot.watchdogArmed -> "armed"
        else -> "disarmed"
    }
    val tickTimeStr = if (snapshot.watchdogLastTickWallMs > 0L) {
        java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
            .format(java.util.Date(snapshot.watchdogLastTickWallMs))
    } else {
        "--:--:--"
    }
    val passAgeSec = if (snapshot.watchdogLastLoopPassMs > 0L) {
        ((nowElapsedMs - snapshot.watchdogLastLoopPassMs).coerceAtLeast(0L)) / 1000L
    } else {
        0L
    }
    val recSuffix = if (snapshot.watchdogExhausted) {
        "recoveries ${snapshot.watchdogRecoveries}/${snapshot.watchdogMaxRecoveries} — exhausted"
    } else {
        "recoveries ${snapshot.watchdogRecoveries}/${snapshot.watchdogMaxRecoveries}"
    }
    return "Watchdog: $stateLabel • last tick $tickTimeStr • last loop pass ${passAgeSec}s ago • $recSuffix"
}

/**
 * Follow-up #18.7 §1b (SUPERSEDES #18.6 stalled-Grant safe-idle gate):
 * When the session is stalled, bypasses `isSafeIdleCaptureState` completely and drives
 * [com.example.ocr.MediaProjectionCaptureService.requestStalledGrantRecovery] (in-process
 * restart first with 5 s pass wait, then teardown + fresh consent launch).
 */
internal suspend fun handleLiveBendGrantTap(
    context: android.content.Context,
    app: DynamicIslandApp,
    isStalledSession: Boolean,
    currentState: com.example.island.IslandState,
    settings: IslandSettings,
    waitMs: Long = com.example.ocr.MediaProjectionCaptureService.STALLED_GRANT_RESTART_WAIT_MS,
    launchConsent: () -> Unit = { com.example.ocr.MediaProjectionPromptActivity.launchForLiveBackdrop(context) }
): String {
    if (isStalledSession) {
        val outcome = com.example.ocr.MediaProjectionCaptureService.requestStalledGrantRecovery(
            context = context,
            app = app,
            modeName = currentState.mode.name,
            waitMs = waitMs,
            launchConsent = launchConsent
        )
        if (outcome == "failed") {
            val msg = "Live capture restart failed — tap Grant to try again"
            app.islandController.showTransientBanner(msg)
            android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
        }
        return outcome
    }

    android.util.Log.i(
        com.example.ocr.MediaProjectionCaptureService.LIVE_BACKDROP_LOOP_TAG,
        "live-grant-tap sessionActive=false loopAlive=false mode=${currentState.mode.name}"
    )
    return if (!com.example.ocr.MediaProjectionCaptureService.isSafeIdleCaptureState(currentState, settings)) {
        val msg = "Close the island panel first, then grant capture"
        app.islandController.showTransientBanner(msg)
        android.widget.Toast.makeText(context, msg, android.widget.Toast.LENGTH_SHORT).show()
        "blocked-not-idle"
    } else {
        launchConsent()
        "initial-grant-launched"
    }
}

/**
 * Follow-up #18.8 §1a.2: Resolves the held-backdrop status copy when the live loop is healthy
 * (`loopAlive == true`) while capture is gated or the screen is static (`!isFrameFresh`).
 */
internal fun resolveHeldBackdropStatusText(state: com.example.island.IslandState?): String {
    if (state == null) return "Live capture running — backdrop held."
    return when (state.mode) {
        com.example.island.IslandMode.SPLIT -> "Live — backdrop held for alert."
        com.example.island.IslandMode.COMPACT -> when (state.primaryActivity) {
            is com.example.island.IslandActivity.Timer -> "Live — backdrop held while timer runs."
            is com.example.island.IslandActivity.Music -> "Live — backdrop held during playback."
            else -> "Live capture running — backdrop held."
        }
        else -> "Live capture running — backdrop held."
    }
}

/**
 * Follow-up #18.6 §1c + #18.7 §1a.4/§1b.5 + #18.8 §1a (SUPERSEDES #18.7 frame-freshness-only
 * stalled predicate): Distinguishes a genuinely dead loop (`watchdogLastLoopPassMs > 0` with no
 * pass for > [LIVE_LOOP_WATCHDOG_THRESHOLD_MS]) from a healthy loop whose frame is stale while
 * gated (COMPACT timer/music, SPLIT alert, or static screen). Appends ` • recovered n×` when
 * `watchdogRecoveries > 0`.
 */
internal fun resolveLiveBendStatusText(
    pillStyle: PillStyle,
    solidFallback: Boolean,
    isSessionActive: Boolean,
    hasBitmap: Boolean,
    fallbackReason: String?,
    isFrameFresh: Boolean = true,
    lastFrameAgeMs: Long = 0L,
    isStale: Boolean = false,
    watchdogRecoveries: Int = 0,
    watchdogExhausted: Boolean = false,
    watchdogRestarting: Boolean = false,
    watchdogRegranting: Boolean = false,
    watchdogLastLoopPassMs: Long = -1L,
    nowElapsedMs: Long = 0L,
    heldStatusText: String? = null
): String {
    val recoveredSuffix = if (watchdogRecoveries > 0) " • recovered ${watchdogRecoveries}×" else ""
    val hasLoopSignal = watchdogLastLoopPassMs >= 0L
    val loopPassAgeMs = if (watchdogLastLoopPassMs > 0L) {
        (nowElapsedMs - watchdogLastLoopPassMs).coerceAtLeast(0L)
    } else {
        0L
    }
    val loopAlive = hasLoopSignal && isSessionActive && watchdogLastLoopPassMs > 0L &&
        loopPassAgeMs <= com.example.ocr.MediaProjectionCaptureService.LIVE_LOOP_WATCHDOG_THRESHOLD_MS
    val loopDead = hasLoopSignal && isSessionActive && watchdogLastLoopPassMs > 0L &&
        loopPassAgeMs > com.example.ocr.MediaProjectionCaptureService.LIVE_LOOP_WATCHDOG_THRESHOLD_MS
    val legacyStalled = !hasLoopSignal && isSessionActive && (isStale || (hasBitmap && !isFrameFresh))
    return when {
        solidFallback -> "Solid fallback ON — real bend paused."
        pillStyle == PillStyle.LIQUID_GLASS || pillStyle == PillStyle.BLACK -> when {
            !isSessionActive -> when {
                watchdogExhausted -> "Live bend stalled — recoveries 3/3 — exhausted. Tap Grant to restart.$recoveredSuffix"
                !fallbackReason.isNullOrBlank() -> fallbackReason
                else -> "Ready — grant screen capture for live bend."
            }
            watchdogRestarting -> "Restarting live capture…"
            watchdogRegranting -> "Re-granting screen capture…"
            watchdogExhausted -> "Live bend stalled — recoveries 3/3 — exhausted. Tap Grant to restart.$recoveredSuffix"
            loopDead || legacyStalled -> {
                val ageSec = (lastFrameAgeMs / 1000L).coerceAtLeast(1L)
                "Live bend stalled — last frame ${ageSec}s ago. Tap Grant to restart.$recoveredSuffix"
            }
            hasLoopSignal && loopAlive && isFrameFresh && hasBitmap -> {
                val base = if (pillStyle == PillStyle.BLACK) {
                    "Live AGSL rim bend active (Dark tint)."
                } else {
                    "Live AGSL rim bend active."
                }
                base + recoveredSuffix
            }
            hasLoopSignal && loopAlive && (!isFrameFresh || isStale || !hasBitmap) -> {
                (heldStatusText ?: "Live capture running — backdrop held.") + recoveredSuffix
            }
            hasLoopSignal && watchdogLastLoopPassMs == 0L -> {
                "Screen capture active — awaiting idle frame.$recoveredSuffix"
            }
            hasBitmap -> {
                val base = if (pillStyle == PillStyle.BLACK) {
                    "Live AGSL rim bend active (Dark tint)."
                } else {
                    "Live AGSL rim bend active."
                }
                base + recoveredSuffix
            }
            else -> "Screen capture active — awaiting idle frame.$recoveredSuffix"
        }
        else -> "Real optical bend runs on Liquid Glass or Dark."
    }
}

/**
 * Follow-up #18.6 §1c + #18.8 §1a.3 (SUPERSEDES #18.7): When loop liveness is supplied
 * (`watchdogLastLoopPassMs >= 0L`), shows "Grant capture" ONLY when `!isSessionActive`,
 * `loopDead` (no loop pass for > 15 s), or `watchdogExhausted` — never on mere frame staleness
 * while the loop is healthy and gated.
 */
internal fun shouldShowGrantLiveBendAction(
    pillStyle: PillStyle,
    solidFallback: Boolean,
    isSessionActive: Boolean,
    hasBitmap: Boolean,
    isFrameFresh: Boolean = true,
    isStale: Boolean = false,
    watchdogExhausted: Boolean = false,
    watchdogLastLoopPassMs: Long = -1L,
    nowElapsedMs: Long = 0L
): Boolean {
    if (solidFallback || (pillStyle != PillStyle.LIQUID_GLASS && pillStyle != PillStyle.BLACK)) {
        return false
    }
    if (watchdogLastLoopPassMs >= 0L) {
        val loopDead = isSessionActive && watchdogLastLoopPassMs > 0L &&
            (nowElapsedMs - watchdogLastLoopPassMs).coerceAtLeast(0L) >
            com.example.ocr.MediaProjectionCaptureService.LIVE_LOOP_WATCHDOG_THRESHOLD_MS
        return !isSessionActive || loopDead || watchdogExhausted
    }
    return !isSessionActive || isStale || watchdogExhausted || (hasBitmap && !isFrameFresh)
}



