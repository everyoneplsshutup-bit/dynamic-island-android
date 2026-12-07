package com.example.system

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.IslandColors
import com.example.ui.theme.MotionTokens
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Rebuilt Batch-3 Liquid Glass Timer / Stopwatch / Sleep Dial Panel (new-14-timer mockup):
 * - Frosted segmented mode bar with luminous active pill
 * - Glowing neon Canvas countdown & stopwatch gauge rings with ambient radial halos
 * - Recessed frosted tumbler wheels & orbital Sleep Dial + backlit action capsules/orbs
 */
@Composable
fun TimerStopwatchPanel(
    state: TimerUiState,
    accentColor: Color,
    useGlass: Boolean = true,
    onPickerChanged: (Int, Int, Int) -> Unit,
    onStartTimer: () -> Unit,
    onPauseTimer: () -> Unit,
    onResumeTimer: () -> Unit,
    onCancelTimer: () -> Unit,
    onStartStopwatch: () -> Unit,
    onPauseStopwatch: () -> Unit,
    onResetStopwatch: () -> Unit,
    onLapStopwatch: () -> Unit,
    onHaptic: () -> Unit = {},
    onTimerSetSound: () -> Unit = {},
    onStartSleepTimer: (Long) -> Unit = {},
    focusTimerEnabled: Boolean = true,
    onStartFocusTimer: () -> Unit = {},
    onAddTime: (Long) -> Unit = {}
) {
    var modeIndex by remember { mutableIntStateOf(0) } // 0 = Timer, 1 = Stopwatch, 2 = Sleep, 3 = Focus
    val stageShape = RoundedCornerShape(18.dp)
    val stageFill = if (!useGlass) {
        Brush.verticalGradient(colors = listOf(Color(0xFF1F222A), Color(0xFF15171F)))
    } else {
        Brush.linearGradient(
            colors = listOf(
                accentColor.copy(alpha = 0.14f),
                Color(0x16FFFFFF),
                Color(0x1C0E111B)
            )
        )
    }
    val stageBorder = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.34f),
            accentColor.copy(alpha = 0.42f),
            Color.White.copy(alpha = 0.10f)
        )
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Frosted Segmented Mode Selector
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .clip(CircleShape)
                .background(if (!useGlass) Color(0xFF1E212B) else Color(0x18FFFFFF))
                .border(
                    0.85.dp,
                    Brush.linearGradient(
                        colors = listOf(Color.White.copy(alpha = 0.30f), accentColor.copy(alpha = 0.34f))
                    ),
                    CircleShape
                )
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val modes = if (focusTimerEnabled) {
                listOf("Timer", "Stopwatch", "Sleep", "Focus")
            } else {
                listOf("Timer", "Stopwatch", "Sleep")
            }
            modes.forEachIndexed { idx, label ->
                val selected = modeIndex == idx
                val segColor = when (idx) {
                    2 -> IslandColors.AccentPurple
                    3 -> IslandColors.AccentGreen
                    else -> accentColor
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(28.dp)
                        .clip(CircleShape)
                        .background(
                            if (selected) {
                                Brush.radialGradient(
                                    colors = listOf(segColor.copy(alpha = 0.46f), segColor.copy(alpha = 0.22f))
                                )
                            } else {
                                Brush.verticalGradient(colors = listOf(Color.Transparent, Color.Transparent))
                            }
                        )
                        .border(
                            width = if (selected) 0.75.dp else 0.dp,
                            color = if (selected) segColor.copy(alpha = 0.72f) else Color.Transparent,
                            shape = CircleShape
                        )
                        .clickable {
                            onHaptic()
                            onTimerSetSound()
                            if (idx == 3) {
                                onStartFocusTimer()
                                modeIndex = 0
                            } else {
                                modeIndex = idx
                            }
                        }
                        .testTag("timer_mode_${label.lowercase()}"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        fontSize = if (focusTimerEnabled) 11.sp else 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) Color.White else Color.White.copy(alpha = 0.74f),
                        maxLines = 1
                    )
                }
            }
        }

        // Frosted Hero Mode Stage
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(stageShape)
                .background(stageFill)
                .border(0.85.dp, stageBorder, stageShape)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            AnimatedContent(
                targetState = modeIndex,
                transitionSpec = {
                    (fadeIn(tween(180)) + scaleIn(initialScale = 0.94f, animationSpec = MotionTokens.appleHoldBloomSpec()))
                        .togetherWith(fadeOut(tween(100)) + scaleOut(targetScale = 1.02f))
                },
                label = "timer_mode_transition"
            ) { currentMode ->
                when (currentMode) {
                    0 -> {
                        if (state.isActive) {
                            ActiveTimerRingView(
                                state = state,
                                accentColor = accentColor,
                                useGlass = useGlass,
                                onPause = { onHaptic(); onTimerSetSound(); onPauseTimer() },
                                onResume = { onHaptic(); onTimerSetSound(); onResumeTimer() },
                                onCancel = { onHaptic(); onCancelTimer() },
                                onAddTime = { deltaMs -> onHaptic(); onTimerSetSound(); onAddTime(deltaMs) }
                            )
                        } else {
                            WheelTimerPickerView(
                                state = state,
                                accentColor = accentColor,
                                onPickerChanged = { h, m, s ->
                                    onHaptic()
                                    onPickerChanged(h, m, s)
                                },
                                onStart = {
                                    onHaptic()
                                    onTimerSetSound()
                                    onStartTimer()
                                }
                            )
                        }
                    }

                    1 -> {
                        StopwatchView(
                            state = state,
                            accentColor = accentColor,
                            useGlass = useGlass,
                            onStart = { onHaptic(); onTimerSetSound(); onStartStopwatch() },
                            onPause = { onHaptic(); onTimerSetSound(); onPauseStopwatch() },
                            onReset = { onHaptic(); onResetStopwatch() },
                            onLap = { onHaptic(); onTimerSetSound(); onLapStopwatch() }
                        )
                    }

                    else -> {
                        SleepDialView(
                            accentColor = accentColor,
                            onHaptic = onHaptic,
                            onStartSleepTimer = { durationMs ->
                                onHaptic()
                                onTimerSetSound()
                                onStartSleepTimer(durationMs)
                                modeIndex = 0
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SleepDialView(
    accentColor: Color,
    onHaptic: () -> Unit,
    onStartSleepTimer: (Long) -> Unit
) {
    var bedtimeMin by remember { mutableIntStateOf(23 * 60) }
    var wakeMin by remember { mutableIntStateOf(7 * 60) }
    var draggingKnob by remember { mutableIntStateOf(0) } // 1 = bedtime, 2 = wake

    val sleepMinutes = remember(bedtimeMin, wakeMin) {
        val diff = wakeMin - bedtimeMin
        if (diff > 0) diff else diff + 24 * 60
    }
    val sleepHours = sleepMinutes / 60
    val sleepRemMin = sleepMinutes % 60
    val durationMs = sleepMinutes * 60_000L

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(92.dp)
            .testTag("sleep_dial_panel"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(84.dp)
                .drawBehind {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(IslandColors.AccentPurple.copy(alpha = 0.28f), Color.Transparent)
                        ),
                        radius = size.minDimension * 0.65f
                    )
                }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { start ->
                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            val r = (minOf(size.width, size.height) / 2f) - 7.dp.toPx()
                            val bedRad = minutesToRad(bedtimeMin)
                            val wakeRad = minutesToRad(wakeMin)
                            val bedPos = Offset(cx + cos(bedRad).toFloat() * r, cy + sin(bedRad).toFloat() * r)
                            val wakePos = Offset(cx + cos(wakeRad).toFloat() * r, cy + sin(wakeRad).toFloat() * r)
                            val dBed = hypot(start.x - bedPos.x, start.y - bedPos.y)
                            val dWake = hypot(start.x - wakePos.x, start.y - wakePos.y)
                            draggingKnob = if (dBed <= dWake) 1 else 2
                            onHaptic()
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            val cx = size.width / 2f
                            val cy = size.height / 2f
                            val angleDeg = (atan2(change.position.y - cy, change.position.x - cx) * 180.0 / PI) + 90.0
                            val normDeg = ((angleDeg % 360.0) + 360.0) % 360.0
                            val snappedMin = (((normDeg / 360.0) * 1440.0) / 15.0).roundToInt() * 15 % 1440
                            if (draggingKnob == 1 && snappedMin != bedtimeMin) {
                                bedtimeMin = snappedMin
                                onHaptic()
                            } else if (draggingKnob == 2 && snappedMin != wakeMin) {
                                wakeMin = snappedMin
                                onHaptic()
                            }
                        },
                        onDragEnd = { draggingKnob = 0 },
                        onDragCancel = { draggingKnob = 0 }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.size(80.dp)) {
                val strokeW = 7.dp.toPx()
                val r = (size.minDimension - strokeW - 6.dp.toPx()) / 2f
                val cx = size.width / 2f
                val cy = size.height / 2f

                drawCircle(
                    color = Color.White.copy(alpha = 0.14f),
                    radius = r,
                    style = Stroke(width = strokeW)
                )

                val startDeg = (bedtimeMin / 1440f) * 360f - 90f
                val sweepDeg = (sleepMinutes / 1440f) * 360f
                drawArc(
                    brush = Brush.sweepGradient(
                        0.0f to IslandColors.AccentPurple,
                        0.5f to accentColor,
                        1.0f to IslandColors.AccentPurple
                    ),
                    startAngle = startDeg,
                    sweepAngle = sweepDeg,
                    useCenter = false,
                    topLeft = Offset(cx - r, cy - r),
                    size = Size(r * 2f, r * 2f),
                    style = Stroke(width = strokeW, cap = StrokeCap.Round)
                )

                val bedRad = minutesToRad(bedtimeMin)
                val wakeRad = minutesToRad(wakeMin)
                val bedPos = Offset(cx + cos(bedRad).toFloat() * r, cy + sin(bedRad).toFloat() * r)
                val wakePos = Offset(cx + cos(wakeRad).toFloat() * r, cy + sin(wakeRad).toFloat() * r)

                drawCircle(color = Color.White, radius = 6.dp.toPx(), center = bedPos)
                drawCircle(color = IslandColors.AccentPurple, radius = 4.2.dp.toPx(), center = bedPos)
                drawCircle(color = Color.White, radius = 6.dp.toPx(), center = wakePos)
                drawCircle(color = accentColor, radius = 4.2.dp.toPx(), center = wakePos)
            }

            Text(
                text = "${sleepHours}h${sleepRemMin}m",
                style = TextStyle(
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    fontFeatureSettings = "tnum"
                ),
                modifier = Modifier.testTag("sleep_dial_duration_text")
            )
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(Icons.Filled.Bedtime, contentDescription = null, tint = IslandColors.AccentPurple, modifier = Modifier.size(16.dp))
                Text(
                    text = "${formatClockMinutes(bedtimeMin)} → ${formatClockMinutes(wakeMin)}",
                    style = TextStyle(
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum"
                    ),
                    maxLines = 1
                )
            }
            Text(
                text = "Drag handles · ${sleepHours}h ${sleepRemMin}m sleep",
                color = Color.White.copy(alpha = 0.72f),
                fontSize = 11.sp,
                maxLines = 1
            )
        }

        TimerGlassActionCapsule(
            text = "Start",
            accentColor = IslandColors.AccentPurple,
            enabled = sleepMinutes > 0,
            testTag = "sleep_start_button",
            onClick = { onStartSleepTimer(durationMs) }
        )
    }
}

private fun minutesToRad(minutesFromMidnight: Int): Double {
    val deg = (minutesFromMidnight / 1440.0) * 360.0 - 90.0
    return deg * PI / 180.0
}

private fun formatClockMinutes(minutesFromMidnight: Int): String {
    val norm = ((minutesFromMidnight % 1440) + 1440) % 1440
    return String.format("%02d:%02d", norm / 60, norm % 60)
}

@Composable
internal fun ActiveTimerRingView(
    state: TimerUiState,
    accentColor: Color,
    useGlass: Boolean,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onAddTime: (Long) -> Unit = {}
) {
    val progress = if (state.totalMs > 0L) {
        (state.remainingMs.toFloat() / state.totalMs.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val isUrgent = state.isRunning && state.remainingMs in 1L..5_000L
    val urgentPulseState = animateFloatAsState(
        targetValue = if (isUrgent) 1.05f else 1.0f,
        animationSpec = MotionTokens.spatialFast(),
        label = "urgent_scale"
    )
    val formattedText = TimerEngine.formatDuration(state.remainingMs)
    val ringColor by animateColorAsState(
        targetValue = if (isUrgent) IslandColors.AccentRed else accentColor,
        animationSpec = tween(durationMillis = 220),
        label = "timer_ring_color"
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(84.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.weight(1f)
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .drawBehind {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(ringColor.copy(alpha = 0.34f), Color.Transparent)
                            ),
                            radius = size.minDimension * 0.68f
                        )
                    }
                    .graphicsLayer {
                        scaleX = urgentPulseState.value
                        scaleY = urgentPulseState.value
                    },
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.size(58.dp)) {
                    val strokeW = 5.dp.toPx()
                    val stroke = Stroke(width = strokeW, cap = StrokeCap.Round)
                    drawArc(
                        color = Color.White.copy(alpha = 0.14f),
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        style = stroke
                    )
                    drawArc(
                        brush = Brush.sweepGradient(
                            colors = listOf(ringColor, Color.White.copy(alpha = 0.90f), ringColor)
                        ),
                        startAngle = -90f,
                        sweepAngle = 360f * progress,
                        useCenter = false,
                        style = stroke
                    )
                }
                Text(
                    text = "${(progress * 100).roundToInt()}%",
                    color = Color.White.copy(alpha = 0.86f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                AnimatedContent(
                    targetState = formattedText,
                    transitionSpec = {
                        fadeIn(tween(MotionTokens.TIMER_TICK_CROSSFADE_MS)) togetherWith
                            fadeOut(tween(MotionTokens.TIMER_TICK_CROSSFADE_MS))
                    },
                    label = "timer_tick_crossfade"
                ) { textVal ->
                    Text(
                        text = textVal,
                        style = TextStyle(
                            color = if (isUrgent) IslandColors.AccentRed else Color.White,
                            fontSize = 32.sp,
                            fontWeight = FontWeight.Bold,
                            fontFeatureSettings = "tnum"
                        ),
                        maxLines = 1,
                        modifier = Modifier.testTag("timer_remaining_text")
                    )
                }
                if (state.mirroredClockLabel != null && state.mirroredRemainingMs != null) {
                    Text(
                        text = "${state.mirroredClockLabel} ${TimerEngine.formatDuration(state.mirroredRemainingMs)}",
                        color = ringColor,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                } else {
                    Text(
                        text = if (state.isRunning) state.label.ifBlank { "Counting down" } else "Paused",
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 12.sp,
                        maxLines = 1
                    )
                }
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(46.dp)
                    .drawBehind {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(ringColor.copy(alpha = 0.45f), Color.Transparent)
                            ),
                            radius = size.minDimension * 0.72f
                        )
                    }
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(ringColor, ringColor.copy(alpha = 0.74f))
                        )
                    )
                    .border(1.1.dp, Color.White.copy(alpha = 0.54f), CircleShape)
                    .clickable(onClick = if (state.isRunning) onPause else onResume)
                    .testTag("timer_pause_resume_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (state.isRunning) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (state.isRunning) "Pause timer" else "Resume timer",
                    tint = Color.White,
                    modifier = Modifier.size(23.dp)
                )
            }

            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(if (!useGlass) Color(0xFF232630) else Color(0x20FFFFFF))
                    .border(
                        0.9.dp,
                        Brush.linearGradient(
                            colors = listOf(Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0.12f))
                        ),
                        CircleShape
                    )
                    .clickable(onClick = onCancel)
                    .testTag("timer_cancel_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = "Cancel timer", tint = Color.White, modifier = Modifier.size(20.dp))
            }
        }
    }

        // §4 Quick timer boost chips (+30s / +1m / +5m / +10m), >=44dp accessible tap targets
        TimerBoostChipRow(
            accentColor = ringColor,
            useGlass = useGlass,
            onAddTime = onAddTime
        )
    }
}

@Composable
internal fun TimerBoostChipRow(
    accentColor: Color,
    useGlass: Boolean,
    onAddTime: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val chips = remember {
        listOf(
            30_000L to "30s",
            60_000L to "1m",
            300_000L to "5m",
            600_000L to "10m"
        )
    }
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        chips.forEach { (deltaMs, suffix) ->
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .clip(CircleShape)
                    .background(if (!useGlass) Color(0xFF222530) else accentColor.copy(alpha = 0.18f))
                    .border(0.85.dp, accentColor.copy(alpha = 0.50f), CircleShape)
                    .clickable { onAddTime(deltaMs) }
                    .testTag("timer_boost_$suffix")
            ) {
                Text(
                    text = "+$suffix",
                    style = TextStyle(
                        color = Color.White,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFeatureSettings = "tnum"
                    ),
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun WheelTimerPickerView(
    state: TimerUiState,
    accentColor: Color,
    onPickerChanged: (Int, Int, Int) -> Unit,
    onStart: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(92.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0x16000000))
                .border(
                    0.8.dp,
                    Brush.linearGradient(
                        colors = listOf(Color.White.copy(alpha = 0.24f), accentColor.copy(alpha = 0.30f))
                    ),
                    RoundedCornerShape(16.dp)
                )
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            NumberWheelColumn(
                label = "h",
                range = 0..23,
                selected = state.selectedHours,
                accentColor = accentColor,
                testTag = "wheel_hours",
                onSelected = { h -> onPickerChanged(h, state.selectedMinutes, state.selectedSeconds) }
            )
            NumberWheelColumn(
                label = "m",
                range = 0..59,
                selected = state.selectedMinutes,
                accentColor = accentColor,
                testTag = "wheel_minutes",
                onSelected = { m -> onPickerChanged(state.selectedHours, m, state.selectedSeconds) }
            )
            NumberWheelColumn(
                label = "s",
                range = 0..59,
                selected = state.selectedSeconds,
                accentColor = accentColor,
                testTag = "wheel_seconds",
                onSelected = { s -> onPickerChanged(state.selectedHours, state.selectedMinutes, s) }
            )
        }

        TimerGlassActionCapsule(
            text = "Start",
            accentColor = accentColor,
            enabled = (state.selectedHours + state.selectedMinutes + state.selectedSeconds) > 0,
            testTag = "timer_start_button",
            onClick = onStart
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NumberWheelColumn(
    label: String,
    range: IntRange,
    selected: Int,
    accentColor: Color,
    testTag: String,
    onSelected: (Int) -> Unit
) {
    val values = remember(range) { range.toList() }
    val itemHeight = 26.dp
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = selected.coerceIn(0, values.lastIndex))
    val flingBehavior = rememberSnapFlingBehavior(lazyListState = listState)

    val centerIndex by remember {
        derivedStateOf {
            val offset = listState.firstVisibleItemScrollOffset
            val idx = listState.firstVisibleItemIndex + if (offset > 22) 1 else 0
            idx.coerceIn(0, values.lastIndex)
        }
    }

    LaunchedEffect(centerIndex) {
        val v = values[centerIndex]
        if (v != selected) onSelected(v)
    }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .width(42.dp)
                .height(itemHeight * 3)
                .testTag(testTag),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(itemHeight)
                    .clip(RoundedCornerShape(8.dp))
                    .background(accentColor.copy(alpha = 0.16f))
                    .border(0.6.dp, accentColor.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
            )

            LazyColumn(
                state = listState,
                flingBehavior = flingBehavior,
                contentPadding = PaddingValues(vertical = itemHeight),
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.height(itemHeight * 3)
            ) {
                items(values.size, key = { values[it] }) { idx ->
                    val num = values[idx]
                    val isCenter = num == values[centerIndex]
                    Box(
                        modifier = Modifier
                            .height(itemHeight)
                            .fillMaxWidth()
                            .clickable { onSelected(num) },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = String.format("%02d", num),
                            fontSize = if (isCenter) 20.sp else 12.sp,
                            fontWeight = if (isCenter) FontWeight.Bold else FontWeight.Normal,
                            color = if (isCenter) Color.White else Color.White.copy(alpha = 0.46f)
                        )
                    }
                }
            }
        }
        Spacer(Modifier.width(3.dp))
        Text(label, fontSize = 12.sp, color = Color.White.copy(alpha = 0.72f), fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun StopwatchView(
    state: TimerUiState,
    accentColor: Color,
    useGlass: Boolean,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onReset: () -> Unit,
    onLap: () -> Unit
) {
    val sweepFrac = ((state.stopwatchElapsedMs % 60_000L) / 60_000f).coerceIn(0f, 1f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(92.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.weight(1f)
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .drawBehind {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(accentColor.copy(alpha = if (state.isStopwatchRunning) 0.34f else 0.14f), Color.Transparent)
                            ),
                            radius = size.minDimension * 0.68f
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.size(50.dp)) {
                    val strokeW = 4.5.dp.toPx()
                    val stroke = Stroke(width = strokeW, cap = StrokeCap.Round)
                    drawArc(
                        color = Color.White.copy(alpha = 0.14f),
                        startAngle = -90f,
                        sweepAngle = 360f,
                        useCenter = false,
                        style = stroke
                    )
                    drawArc(
                        color = accentColor,
                        startAngle = -90f,
                        sweepAngle = 360f * sweepFrac.coerceAtLeast(if (state.stopwatchElapsedMs > 0L) 0.04f else 0f),
                        useCenter = false,
                        style = stroke
                    )
                }
                Text(
                    text = if (state.laps.isNotEmpty()) "L${state.laps.size}" else "SW",
                    color = Color.White.copy(alpha = 0.86f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = TimerEngine.formatStopwatch(state.stopwatchElapsedMs),
                    style = TextStyle(
                        color = Color.White,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Light,
                        fontFeatureSettings = "tnum"
                    ),
                    maxLines = 1,
                    modifier = Modifier.testTag("stopwatch_display")
                )
                Text(
                    text = if (state.laps.isNotEmpty()) {
                        "Lap ${state.laps.size} · ${TimerEngine.formatStopwatch(state.laps.first())}"
                    } else {
                        if (state.isStopwatchRunning) "Running" else "Tap Start to time"
                    },
                    style = TextStyle(color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp, fontFeatureSettings = "tnum")
                )
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(if (!useGlass) Color(0xFF232630) else Color(0x20FFFFFF))
                    .border(
                        0.9.dp,
                        Brush.linearGradient(
                            colors = listOf(Color.White.copy(alpha = 0.34f), Color.White.copy(alpha = 0.12f))
                        ),
                        CircleShape
                    )
                    .clickable(onClick = if (state.isStopwatchRunning) onLap else onReset)
                    .testTag("stopwatch_lap_reset_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (state.isStopwatchRunning) Icons.Filled.Flag else Icons.Filled.Refresh,
                    contentDescription = if (state.isStopwatchRunning) "Lap" else "Reset",
                    tint = Color.White,
                    modifier = Modifier.size(20.dp)
                )
            }

            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(48.dp)
                    .drawBehind {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(accentColor.copy(alpha = 0.45f), Color.Transparent)
                            ),
                            radius = size.minDimension * 0.72f
                        )
                    }
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(accentColor, accentColor.copy(alpha = 0.74f))
                        )
                    )
                    .border(1.1.dp, Color.White.copy(alpha = 0.54f), CircleShape)
                    .clickable(onClick = if (state.isStopwatchRunning) onPause else onStart)
                    .testTag("stopwatch_start_pause_button"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (state.isStopwatchRunning) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (state.isStopwatchRunning) "Pause stopwatch" else "Start stopwatch",
                    tint = Color.White,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
    }
}

@Composable
private fun TimerGlassActionCapsule(
    text: String,
    accentColor: Color,
    enabled: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    val activeBrush = if (enabled) {
        Brush.radialGradient(colors = listOf(accentColor, accentColor.copy(alpha = 0.72f)))
    } else {
        Brush.verticalGradient(colors = listOf(Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0.08f)))
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .height(44.dp)
            .drawBehind {
                if (enabled) {
                    drawCircle(
                        brush = Brush.radialGradient(colors = listOf(accentColor.copy(alpha = 0.36f), Color.Transparent)),
                        radius = size.maxDimension * 0.70f
                    )
                }
            }
            .clip(CircleShape)
            .background(activeBrush)
            .border(
                1.dp,
                if (enabled) Color.White.copy(alpha = 0.54f) else Color.White.copy(alpha = 0.18f),
                CircleShape
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 18.dp)
            .testTag(testTag)
    ) {
        Text(
            text = text,
            color = if (enabled) Color.White else Color.White.copy(alpha = 0.45f),
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold
        )
    }
}
