package com.example.media

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.system.TimerEngine
import com.example.ui.theme.IslandColors
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.WavyProgressBar
import kotlinx.coroutines.delay

/**
 * Pure-Canvas visualizer bars for the short music pill (no title text, zero layout passes).
 */
@Composable
fun MusicCompactWaveform(isPlaying: Boolean, accentColor: Color, positionMs: Long = 0L) {
    val step = ((positionMs / 150L).toInt() and 0x7FFFFFFF)
    val t0 = if (isPlaying) 0.34f + 0.66f * (((step * 3 + 1) % 7) / 6f) else 0.28f
    val t1 = if (isPlaying) 0.30f + 0.70f * (((step * 5 + 3) % 7) / 6f) else 0.36f
    val t2 = if (isPlaying) 0.36f + 0.64f * (((step * 2 + 5) % 7) / 6f) else 0.30f
    val t3 = if (isPlaying) 0.28f + 0.72f * (((step * 4 + 2) % 7) / 6f) else 0.24f

    val f0 by animateFloatAsState(targetValue = t0, animationSpec = MotionTokens.spatialFast(), label = "cw0")
    val f1 by animateFloatAsState(targetValue = t1, animationSpec = MotionTokens.spatialFast(), label = "cw1")
    val f2 by animateFloatAsState(targetValue = t2, animationSpec = MotionTokens.spatialFast(), label = "cw2")
    val f3 by animateFloatAsState(targetValue = t3, animationSpec = MotionTokens.spatialFast(), label = "cw3")

    Canvas(
        modifier = Modifier
            .width(22.dp)
            .height(14.dp)
    ) {
        val barW = 2.6.dp.toPx()
        val gap = (size.width - barW * 4f) / 3f
        val heights = floatArrayOf(f0, f1, f2, f3)
        val color = if (isPlaying) accentColor else accentColor.copy(alpha = 0.55f)
        for (i in 0 until 4) {
            val h = (size.height * heights[i]).coerceAtLeast(3.dp.toPx())
            val x = i * (barW + gap)
            val y = (size.height - h) / 2f
            drawRoundRect(
                color = color,
                topLeft = Offset(x, y),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f)
            )
        }
    }
}

/**
 * Staggered visualizer bars appearing 95ms after panel handover with per-bar staggered reveal.
 */
@Composable
private fun StaggeredLiquidEqualizer(
    isPlaying: Boolean,
    accentColor: Color,
    positionMs: Long,
    revealTrigger: Any
) {
    val barReveal0 = remember { Animatable(0f) }
    val barReveal1 = remember { Animatable(0f) }
    val barReveal2 = remember { Animatable(0f) }
    val barReveal3 = remember { Animatable(0f) }

    LaunchedEffect(revealTrigger) {
        barReveal0.snapTo(0f)
        barReveal1.snapTo(0f)
        barReveal2.snapTo(0f)
        barReveal3.snapTo(0f)
        delay(95L)
        barReveal0.animateTo(1f, tween(130))
        delay(22L)
        barReveal1.animateTo(1f, tween(130))
        delay(22L)
        barReveal2.animateTo(1f, tween(130))
        delay(22L)
        barReveal3.animateTo(1f, tween(130))
    }

    val step = ((positionMs / 150L).toInt() and 0x7FFFFFFF)
    val t0 = if (isPlaying) 0.30f + 0.66f * (((step * 3 + 0) % 8) / 7f) else 0.24f
    val t1 = if (isPlaying) 0.36f + 0.64f * (((step * 5 + 2) % 8) / 7f) else 0.30f
    val t2 = if (isPlaying) 0.32f + 0.68f * (((step * 7 + 4) % 8) / 7f) else 0.26f
    val t3 = if (isPlaying) 0.28f + 0.66f * (((step * 2 + 6) % 8) / 7f) else 0.22f

    val f0 by animateFloatAsState(targetValue = t0, animationSpec = MotionTokens.spatialFast(), label = "eq_s0")
    val f1 by animateFloatAsState(targetValue = t1, animationSpec = MotionTokens.spatialFast(), label = "eq_s1")
    val f2 by animateFloatAsState(targetValue = t2, animationSpec = MotionTokens.spatialFast(), label = "eq_s2")
    val f3 by animateFloatAsState(targetValue = t3, animationSpec = MotionTokens.spatialFast(), label = "eq_s3")

    Canvas(
        modifier = Modifier
            .width(20.dp)
            .height(16.dp)
    ) {
        val barW = 2.6.dp.toPx()
        val gap = (size.width - barW * 4f) / 3f
        val heights = floatArrayOf(f0, f1, f2, f3)
        val reveals = floatArrayOf(barReveal0.value, barReveal1.value, barReveal2.value, barReveal3.value)
        val baseColor = if (isPlaying) accentColor else IslandColors.TextSecondary
        for (i in 0 until 4) {
            val r = reveals[i].coerceIn(0f, 1f)
            val h = (size.height * heights[i] * r).coerceAtLeast(2.5.dp.toPx())
            val x = i * (barW + gap)
            val y = (size.height - h) / 2f
            drawRoundRect(
                color = baseColor.copy(alpha = (if (isPlaying) 0.94f else 0.45f) * (0.25f + 0.75f * r)),
                topLeft = Offset(x, y),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f)
            )
        }
    }
}

/**
 * Rebuilt Expanded Music Stage in Liquid Glass language:
 * - Hero album-art shared corner-to-disc transition with radial aura & spin settle
 * - Staggered visualizer bars (95ms post-handover)
 * - Wavy seekbar by default; LRCLIB synced lyrics strictly on Lyrics button tap
 * - Luminous halo Play/Pause orb + frosted transport deck within 216dp budget
 */
@Composable
fun MusicExpandedView(
    state: MediaUiState,
    accentColor: Color,
    rotateAlbumArt: Boolean = true,
    expandedMarqueeEnabled: Boolean = false,
    lyricsOffsetMs: Int = 0,
    useGlass: Boolean = true,
    onTogglePlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleLike: () -> Unit,
    onOpenPlayer: () -> Unit,
    onOpenLyricsSettings: () -> Unit = {}
) {
    val trackAccent = remember(state.artworkAccentArgb, accentColor) {
        state.artworkAccentArgb?.let { Color(it) } ?: accentColor
    }
    var showLyricsPane by remember(state.hasActiveSession) { mutableStateOf(false) }
    var showLyricsInfo by remember { mutableStateOf(false) }
    var holdingTitle by remember { mutableStateOf(false) }

    val introSpin = remember(state.title, state.isPlaying) { Animatable(if (state.isPlaying) -12f else 0f) }
    LaunchedEffect(state.title, state.isPlaying) {
        if (state.isPlaying) {
            introSpin.animateTo(0f, animationSpec = MotionTokens.appleSpring())
        } else {
            introSpin.snapTo(0f)
        }
    }

    var accumulatedRotation by remember(state.title) { mutableFloatStateOf(0f) }
    if (state.isPlaying && rotateAlbumArt) {
        accumulatedRotation = state.positionMs / 35f
    }
    val artRotation by animateFloatAsState(
        targetValue = if (rotateAlbumArt) (accumulatedRotation + introSpin.value) else introSpin.value,
        animationSpec = MotionTokens.effectsDefault(),
        label = "music_art_spin"
    )
    val artScale by animateFloatAsState(
        targetValue = if (state.isPlaying) 1.0f else 0.93f,
        animationSpec = MotionTokens.spatialDefault(),
        label = "music_art_scale"
    )
    val artCornerRadiusDp by animateFloatAsState(
        targetValue = if (rotateAlbumArt && state.isPlaying) 27f else 13f,
        animationSpec = MotionTokens.spatialFast(),
        label = "music_art_corner_morph"
    )
    val artCornerRadius = artCornerRadiusDp.dp
    val playScale by animateFloatAsState(
        targetValue = if (state.isPlaying) 1.04f else 1.0f,
        animationSpec = MotionTokens.spatialFast(),
        label = "music_play_scale"
    )

    val heroShape = RoundedCornerShape(18.dp)
    val heroFill = if (!useGlass) {
        Brush.verticalGradient(colors = listOf(Color(0xFF1F222A), Color(0xFF151820)))
    } else {
        Brush.linearGradient(
            colors = listOf(
                Color(0x1CFFFFFF),
                trackAccent.copy(alpha = if (state.isPlaying) 0.18f else 0.10f),
                Color(0x1E0D111A)
            )
        )
    }
    val heroBorder = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.34f),
            trackAccent.copy(alpha = if (state.hasActiveSession) 0.54f else 0.22f),
            Color.White.copy(alpha = 0.10f)
        )
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 216.dp)
            .drawBehind {
                if (useGlass && state.hasActiveSession) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                trackAccent.copy(alpha = if (state.isPlaying) 0.20f else 0.08f),
                                Color.Transparent
                            ),
                            center = Offset(size.width * 0.18f, size.height * 0.28f),
                            radius = size.width * 0.48f
                        ),
                        center = Offset(size.width * 0.18f, size.height * 0.28f),
                        radius = size.width * 0.48f
                    )
                }
            }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        // Hero Album Art + Metadata + Staggered Visualizer + Like Orb
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(heroShape)
                .background(heroFill)
                .border(0.85.dp, heroBorder, heroShape)
                .clickable(onClick = onOpenPlayer)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val artMorphShape = RoundedCornerShape(artCornerRadius)
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(56.dp)
                    .drawBehind {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    trackAccent.copy(alpha = if (state.isPlaying) 0.42f else 0.16f),
                                    Color.Transparent
                                )
                            ),
                            radius = size.minDimension * 0.72f
                        )
                    }
            ) {
                AnimatedContent(
                    targetState = state.title to (state.albumArt != null),
                    transitionSpec = {
                        (fadeIn(tween(150)) + scaleIn(initialScale = 0.78f))
                            .togetherWith(fadeOut(tween(90)) + scaleOut(targetScale = 0.85f))
                    },
                    label = "hero_art_transition"
                ) { _ ->
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .graphicsLayer {
                                scaleX = artScale
                                scaleY = artScale
                                rotationZ = artRotation % 360f
                            }
                            .clip(artMorphShape)
                            .background(Color.White.copy(alpha = 0.10f))
                            .border(1.1.dp, trackAccent.copy(alpha = 0.78f), artMorphShape),
                        contentAlignment = Alignment.Center
                    ) {
                        if (state.albumArt != null) {
                            Image(
                                bitmap = state.albumArt.asImageBitmap(),
                                contentDescription = "Album art",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.size(52.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.MusicNote,
                                contentDescription = "Music",
                                tint = trackAccent,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.width(10.dp))

            Column(
                modifier = Modifier
                    .weight(1f)
                    .pointerInput(state.title) {
                        awaitPointerEventScope {
                            while (true) {
                                val ev = awaitPointerEvent()
                                holdingTitle = ev.changes.any { it.pressed }
                            }
                        }
                    },
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                ExpandedTitleText(
                    title = if (state.hasActiveSession) state.title else "No Active Music Session",
                    marqueeEnabled = expandedMarqueeEnabled && state.hasActiveSession && state.isPlaying && !holdingTitle
                )
                Text(
                    text = when {
                        !state.hasNotificationAccess -> "Tap to allow Notification Access"
                        state.hasActiveSession -> listOf(state.artist, state.appLabel)
                            .filter { it.isNotBlank() }
                            .joinToString(" · ")
                        else -> "Tap to open player"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    fontSize = 12.sp,
                    color = Color.White.copy(alpha = 0.76f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 16.sp
                )
            }

            Spacer(Modifier.width(6.dp))
            StaggeredLiquidEqualizer(
                isPlaying = state.isPlaying,
                accentColor = trackAccent,
                positionMs = state.positionMs,
                revealTrigger = state.title to state.hasActiveSession
            )

            if (state.supportsLike) {
                Spacer(Modifier.width(6.dp))
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(
                            if (state.isLiked) IslandColors.CrimsonBright.copy(alpha = 0.24f)
                            else Color.White.copy(alpha = 0.12f)
                        )
                        .border(
                            0.8.dp,
                            if (state.isLiked) IslandColors.CrimsonBright.copy(alpha = 0.75f)
                            else Color.White.copy(alpha = 0.24f),
                            CircleShape
                        )
                        .clickable(onClick = onToggleLike)
                        .testTag("music_like_button")
                ) {
                    Icon(
                        imageVector = if (state.isLiked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        contentDescription = "Like track",
                        tint = if (state.isLiked) IslandColors.CrimsonBright else Color.White.copy(alpha = 0.84f),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        // AnimatedContent swap between Seekbar & on-demand LRCLIB Lyrics
        AnimatedContent(
            targetState = showLyricsPane,
            transitionSpec = { fadeIn(tween(150)).togetherWith(fadeOut(tween(100))) },
            label = "music_middle_swap"
        ) { showingLyrics ->
            if (showingLyrics) {
                if (state.lyrics.isNotEmpty()) {
                    SyncedLyricsPanel(
                        lyrics = state.lyrics,
                        positionMs = (state.positionMs + lyricsOffsetMs).coerceAtLeast(0L),
                        accentColor = trackAccent,
                        onSeekTo = onSeekTo,
                        onClose = { showLyricsPane = false }
                    )
                } else {
                    val (statusMessage, showLearnMore) = when (state.lyricsStatus) {
                        LyricsLookupStatus.LOADING -> "Checking synced lyrics..." to false
                        LyricsLookupStatus.NEEDS_INTERNET_STREAMED ->
                            "Lyrics need internet — fetches from LRCLIB" to true
                        LyricsLookupStatus.RATE_LIMITED ->
                            "LRCLIB busy — try again in a moment" to false
                        else -> "No synced lyrics for this track" to false
                    }
                    val lyricsBoxShape = RoundedCornerShape(14.dp)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(lyricsBoxShape)
                            .background(Color.White.copy(alpha = 0.09f))
                            .border(0.75.dp, Color.White.copy(alpha = 0.18f), lyricsBoxShape)
                            .clickable { showLyricsPane = false }
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Filled.Lyrics, contentDescription = null, tint = trackAccent, modifier = Modifier.size(15.dp))
                            Text(
                                text = statusMessage,
                                color = Color.White.copy(alpha = 0.88f),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (showLearnMore) {
                                Text(
                                    text = "Settings",
                                    color = trackAccent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(trackAccent.copy(alpha = 0.18f))
                                        .clickable {
                                            showLyricsInfo = !showLyricsInfo
                                            onOpenLyricsSettings()
                                        }
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                        if (showLyricsInfo) {
                            Text(
                                text = "Only title, artist, album & length are sent to lrclib.net when \"Lyrics from internet\" is enabled.",
                                color = Color.White.copy(alpha = 0.72f),
                                fontSize = 11.sp,
                                lineHeight = 14.sp
                            )
                        }
                    }
                }
            } else {
                KnobSeekBar(
                    positionMs = state.positionMs,
                    durationMs = state.durationMs,
                    isPlaying = state.isPlaying,
                    accentColor = trackAccent,
                    onSeekTo = onSeekTo
                )
            }
        }

        // Frosted Liquid Glass Transport Deck + Lyrics Capsule
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (state.supportsShuffle) {
                MusicGlassOrb(
                    active = state.isShuffled,
                    accentColor = trackAccent,
                    useGlass = useGlass,
                    sizeDp = 34f,
                    testTag = "music_shuffle_button",
                    onClick = onToggleShuffle
                ) {
                    Icon(
                        imageVector = Icons.Filled.Shuffle,
                        contentDescription = "Toggle shuffle",
                        tint = if (state.isShuffled) Color.White else Color.White.copy(alpha = 0.76f),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            MusicGlassOrb(
                active = false,
                accentColor = trackAccent,
                useGlass = useGlass,
                sizeDp = 38f,
                testTag = "music_prev_button",
                onClick = onPrevious
            ) {
                Icon(
                    imageVector = Icons.Filled.SkipPrevious,
                    contentDescription = "Previous track",
                    tint = Color.White,
                    modifier = Modifier.size(21.dp)
                )
            }

            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(48.dp)
                    .drawBehind {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    trackAccent.copy(alpha = if (state.isPlaying) 0.50f else 0.24f),
                                    Color.Transparent
                                )
                            ),
                            radius = size.minDimension * 0.74f
                        )
                    }
                    .graphicsLayer {
                        scaleX = playScale
                        scaleY = playScale
                    }
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(trackAccent, trackAccent.copy(alpha = 0.74f))
                        )
                    )
                    .border(
                        1.2.dp,
                        Brush.linearGradient(
                            colors = listOf(Color.White.copy(alpha = 0.72f), trackAccent.copy(alpha = 0.90f))
                        ),
                        CircleShape
                    )
                    .clickable(onClick = onTogglePlayPause)
                    .testTag("music_play_pause_button"),
                contentAlignment = Alignment.Center
            ) {
                AnimatedContent(
                    targetState = state.isPlaying,
                    transitionSpec = {
                        (fadeIn(tween(140)) + scaleIn(initialScale = 0.72f, animationSpec = MotionTokens.appleDetentPopSpec()))
                            .togetherWith(fadeOut(tween(90)) + scaleOut(targetScale = 0.72f))
                    },
                    label = "play_pause_morph"
                ) { playing ->
                    Icon(
                        imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (playing) "Pause" else "Play",
                        tint = Color.White,
                        modifier = Modifier.size(25.dp)
                    )
                }
            }

            MusicGlassOrb(
                active = false,
                accentColor = trackAccent,
                useGlass = useGlass,
                sizeDp = 38f,
                testTag = "music_next_button",
                onClick = onNext
            ) {
                Icon(
                    imageVector = Icons.Filled.SkipNext,
                    contentDescription = "Next track",
                    tint = Color.White,
                    modifier = Modifier.size(21.dp)
                )
            }

            if (state.supportsRepeat) {
                MusicGlassOrb(
                    active = state.repeatModeLabel != "Off",
                    accentColor = trackAccent,
                    useGlass = useGlass,
                    sizeDp = 34f,
                    testTag = "music_repeat_button",
                    onClick = onCycleRepeat
                ) {
                    Icon(
                        imageVector = Icons.Filled.Repeat,
                        contentDescription = "Cycle repeat (${state.repeatModeLabel})",
                        tint = if (state.repeatModeLabel != "Off") Color.White else Color.White.copy(alpha = 0.76f),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .height(34.dp)
                    .clip(CircleShape)
                    .background(
                        if (showLyricsPane) trackAccent.copy(alpha = 0.28f)
                        else if (!useGlass) Color(0xFF232630)
                        else Color(0x20FFFFFF)
                    )
                    .border(
                        0.85.dp,
                        if (showLyricsPane) trackAccent.copy(alpha = 0.75f)
                        else Color.White.copy(alpha = 0.24f),
                        CircleShape
                    )
                    .clickable { showLyricsPane = !showLyricsPane }
                    .padding(horizontal = 10.dp)
                    .testTag("music_lyrics_toggle")
            ) {
                Icon(
                    imageVector = Icons.Filled.Lyrics,
                    contentDescription = "Toggle lyrics",
                    tint = if (showLyricsPane) trackAccent else Color.White.copy(alpha = 0.88f),
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "Lyrics",
                    color = Color.White,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun MusicGlassOrb(
    active: Boolean,
    accentColor: Color,
    useGlass: Boolean,
    sizeDp: Float,
    testTag: String,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(sizeDp.dp)
            .clip(CircleShape)
            .background(
                when {
                    active -> accentColor.copy(alpha = 0.30f)
                    !useGlass -> Color(0xFF22252F)
                    else -> Color(0x20FFFFFF)
                }
            )
            .border(
                width = 0.85.dp,
                brush = Brush.linearGradient(
                    colors = if (active) {
                        listOf(Color.White.copy(alpha = 0.56f), accentColor.copy(alpha = 0.84f))
                    } else {
                        listOf(Color.White.copy(alpha = 0.32f), Color.White.copy(alpha = 0.10f))
                    }
                ),
                shape = CircleShape
            )
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        content()
    }
}

@Composable
private fun ExpandedTitleText(
    title: String,
    marqueeEnabled: Boolean
) {
    if (!marqueeEnabled || title.length <= 26) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 19.sp
        )
        return
    }

    val density = LocalDensity.current
    val scrollOffset = remember(title) { Animatable(0f) }
    var viewportWidthPx by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(title, marqueeEnabled, viewportWidthPx) {
        scrollOffset.snapTo(0f)
        if (!marqueeEnabled || viewportWidthPx <= 0f) return@LaunchedEffect
        val travelDp = ((title.length - 20).coerceIn(6, 48)) * 7f
        val travelPx = with(density) { travelDp.dp.toPx() }
        val durationMs = ((travelDp / 40f) * 1000f).toInt().coerceIn(800, 4500)
        delay(1500L)
        scrollOffset.animateTo(-travelPx, tween(durationMillis = durationMs, easing = LinearEasing))
        delay(2000L)
        scrollOffset.animateTo(0f, tween(durationMillis = 450))
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clipToBounds()
            .onSizeChanged { viewportWidthPx = it.width.toFloat() }
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.graphicsLayer { translationX = scrollOffset.value }
        )
    }
}

@Composable
private fun SyncedLyricsPanel(
    lyrics: List<LyricLine>,
    positionMs: Long,
    accentColor: Color,
    onSeekTo: (Long) -> Unit,
    onClose: () -> Unit
) {
    val activeIndex = remember(lyrics, positionMs) {
        val timed = lyrics.indexOfLast { it.timestampMs in 0..positionMs }
        if (timed >= 0) timed else 0
    }
    val listState = rememberLazyListState()
    LaunchedEffect(activeIndex) {
        if (activeIndex in lyrics.indices) {
            listState.animateScrollToItem((activeIndex - 1).coerceAtLeast(0))
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .border(0.75.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(14.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClose
            )
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                drawRect(
                    brush = Brush.verticalGradient(
                        0.0f to Color.Transparent,
                        0.18f to Color.Black,
                        0.82f to Color.Black,
                        1.0f to Color.Transparent
                    ),
                    blendMode = BlendMode.DstIn
                )
            }
            .padding(horizontal = 12.dp, vertical = 4.dp)
    ) {
        LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            itemsIndexed(lyrics) { index, line ->
                val isCurrent = index == activeIndex
                Text(
                    text = line.text,
                    color = if (isCurrent) accentColor else Color.White.copy(alpha = 0.66f),
                    fontSize = if (isCurrent) 13.sp else 11.sp,
                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (line.timestampMs >= 0L) onSeekTo(line.timestampMs) else onClose()
                        }
                )
            }
        }
    }
}

@Composable
fun KnobSeekBar(
    positionMs: Long,
    durationMs: Long,
    accentColor: Color,
    isPlaying: Boolean = true,
    onSeekTo: (Long) -> Unit
) {
    val safeDuration = durationMs.coerceAtLeast(1L)
    val liveFraction = (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(22.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = TimerEngine.formatDuration(positionMs),
            style = TextStyle(fontSize = 11.sp, color = Color.White.copy(alpha = 0.78f), fontFeatureSettings = "tnum")
        )
        WavyProgressBar(
            progress = liveFraction,
            isActiveWave = isPlaying,
            accentColor = accentColor,
            height = 16.dp,
            interactive = true,
            onSeekFraction = { frac -> onSeekTo((frac * safeDuration).toLong()) },
            modifier = Modifier
                .weight(1f)
                .testTag("music_knob_seekbar")
        )
        Text(
            text = TimerEngine.formatDuration(durationMs),
            style = TextStyle(fontSize = 11.sp, color = Color.White.copy(alpha = 0.78f), fontFeatureSettings = "tnum")
        )
    }
}
