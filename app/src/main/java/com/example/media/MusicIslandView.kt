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

@Composable
private fun MusicLiveEqualizer(isPlaying: Boolean, accentColor: Color, positionMs: Long = 0L) {
    val step = ((positionMs / 160L).toInt() and 0x7FFFFFFF)
    val t0 = if (isPlaying) 0.30f + 0.64f * (((step * 3 + 0) % 8) / 7f) else 0.22f
    val t1 = if (isPlaying) 0.36f + 0.64f * (((step * 5 + 2) % 8) / 7f) else 0.28f
    val t2 = if (isPlaying) 0.32f + 0.68f * (((step * 7 + 4) % 8) / 7f) else 0.24f
    val t3 = if (isPlaying) 0.28f + 0.66f * (((step * 2 + 6) % 8) / 7f) else 0.20f

    val f0 by animateFloatAsState(targetValue = t0, animationSpec = MotionTokens.spatialFast(), label = "eq0")
    val f1 by animateFloatAsState(targetValue = t1, animationSpec = MotionTokens.spatialFast(), label = "eq1")
    val f2 by animateFloatAsState(targetValue = t2, animationSpec = MotionTokens.spatialFast(), label = "eq2")
    val f3 by animateFloatAsState(targetValue = t3, animationSpec = MotionTokens.spatialFast(), label = "eq3")

    Canvas(
        modifier = Modifier
            .width(18.dp)
            .height(14.dp)
    ) {
        val barW = 2.4.dp.toPx()
        val gap = (size.width - barW * 4f) / 3f
        val heights = floatArrayOf(f0, f1, f2, f3)
        val color = (if (isPlaying) accentColor else IslandColors.TextSecondary)
            .copy(alpha = if (isPlaying) 0.94f else 0.45f)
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
 * Rebuilt Batch-3 Liquid Glass Expanded Music Card:
 * - Translucent rimmed Hero Track Stage with backlit album disc halo & opt-in marquee
 * - Interactive hazy WavySeekBar or frosted LRCLIB synced lyrics viewport
 * - Glowing halo Play/Pause orb, frosted transport orbs, and Lyrics action capsule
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
    val effectiveAccent = remember(state.artworkAccentArgb, accentColor) {
        state.artworkAccentArgb?.let { Color(it) } ?: accentColor
    }
    var showLyricsPane by remember(state.hasActiveSession) { mutableStateOf(false) }
    var showLearnMoreDialog by remember { mutableStateOf(false) }
    var userTouchingTitle by remember { mutableStateOf(false) }

    // Track-start -12° -> 0° spin-settle + optional continuous disc rotation
    val introSpin = remember(state.title, state.isPlaying) { Animatable(if (state.isPlaying) -12f else 0f) }
    LaunchedEffect(state.title, state.isPlaying) {
        if (state.isPlaying) {
            introSpin.animateTo(0f, animationSpec = MotionTokens.appleSpring())
        } else {
            introSpin.snapTo(0f)
        }
    }

    var lastArtDegrees by remember(state.title) { mutableFloatStateOf(0f) }
    if (state.isPlaying && rotateAlbumArt) {
        lastArtDegrees = (state.positionMs / 35f)
    }
    val artRotationState = animateFloatAsState(
        targetValue = if (rotateAlbumArt) (lastArtDegrees + introSpin.value) else introSpin.value,
        animationSpec = MotionTokens.effectsDefault(),
        label = "art_rotation"
    )
    val artScaleState = animateFloatAsState(
        targetValue = if (state.isPlaying) 1.0f else 0.94f,
        animationSpec = MotionTokens.spatialDefault(),
        label = "art_scale"
    )
    val playBtnScaleState = animateFloatAsState(
        targetValue = if (state.isPlaying) 1.05f else 1.0f,
        animationSpec = MotionTokens.spatialFast(),
        label = "play_btn_scale"
    )

    val heroShape = RoundedCornerShape(18.dp)
    val heroFill = if (!useGlass) {
        Brush.verticalGradient(colors = listOf(Color(0xFF20222A), Color(0xFF161820)))
    } else {
        Brush.linearGradient(
            colors = listOf(
                effectiveAccent.copy(alpha = if (state.isPlaying) 0.22f else 0.12f),
                Color(0x16FFFFFF),
                Color(0x200E111B)
            )
        )
    }
    val heroBorder = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.36f),
            effectiveAccent.copy(alpha = if (state.hasActiveSession) 0.56f else 0.22f),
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
                                effectiveAccent.copy(alpha = if (state.isPlaying) 0.24f else 0.10f),
                                Color.Transparent
                            ),
                            center = Offset(size.width * 0.22f, size.height * 0.28f),
                            radius = size.width * 0.52f
                        ),
                        center = Offset(size.width * 0.22f, size.height * 0.28f),
                        radius = size.width * 0.52f
                    )
                }
            }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Hero Track Stage Card
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(heroShape)
                .background(heroFill)
                .border(0.9.dp, heroBorder, heroShape)
                .clickable(onClick = onOpenPlayer)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val artShape = if (rotateAlbumArt && state.isPlaying) CircleShape else RoundedCornerShape(14.dp)
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .drawBehind {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    effectiveAccent.copy(alpha = if (state.isPlaying) 0.48f else 0.20f),
                                    Color.Transparent
                                )
                            ),
                            radius = size.minDimension * 0.72f
                        )
                    },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .graphicsLayer {
                            scaleX = artScaleState.value
                            scaleY = artScaleState.value
                            rotationZ = artRotationState.value % 360f
                        }
                        .clip(artShape)
                        .background(Color.White.copy(alpha = 0.12f))
                        .border(1.1.dp, effectiveAccent.copy(alpha = 0.78f), artShape),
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
                            tint = effectiveAccent,
                            modifier = Modifier.size(24.dp)
                        )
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
                                userTouchingTitle = ev.changes.any { it.pressed }
                            }
                        }
                    },
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                ExpandedTitleText(
                    title = if (state.hasActiveSession) state.title else "No Active Music Session",
                    marqueeEnabled = expandedMarqueeEnabled && state.hasActiveSession && state.isPlaying && !userTouchingTitle
                )
                Text(
                    text = when {
                        !state.hasNotificationAccess -> "Tap to allow Notification Access"
                        state.hasActiveSession -> listOf(state.artist, state.appLabel)
                            .filter { it.isNotBlank() }
                            .joinToString(" · ")
                        else -> "Tap to open PixelMusic"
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
            MusicLiveEqualizer(isPlaying = state.isPlaying, accentColor = effectiveAccent, positionMs = state.positionMs)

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

        // Interactive Seekbar or Frosted Synced Lyrics Viewport
        if (showLyricsPane) {
            if (state.lyrics.isNotEmpty()) {
                SyncedLyricsPanel(
                    lyrics = state.lyrics,
                    positionMs = (state.positionMs + lyricsOffsetMs).coerceAtLeast(0L),
                    accentColor = effectiveAccent,
                    onSeekTo = onSeekTo,
                    onClose = { showLyricsPane = false }
                )
            } else {
                val (statusMessage, showLearnMore) = when (state.lyricsStatus) {
                    LyricsLookupStatus.LOADING -> "Checking synced lyrics..." to false
                    LyricsLookupStatus.NEEDS_INTERNET_STREAMED ->
                        "Lyrics need internet — PixelMusic fetches from LRCLIB" to true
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
                        Icon(
                            Icons.Filled.Lyrics,
                            contentDescription = null,
                            tint = effectiveAccent,
                            modifier = Modifier.size(15.dp)
                        )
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
                                color = effectiveAccent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(effectiveAccent.copy(alpha = 0.18f))
                                    .clickable {
                                        showLearnMoreDialog = !showLearnMoreDialog
                                        onOpenLyricsSettings()
                                    }
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                    if (showLearnMoreDialog) {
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
                accentColor = effectiveAccent,
                onSeekTo = onSeekTo
            )
        }

        // Batch-3 Transport Orb Deck + Frosted Lyrics Action Capsule
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (state.supportsShuffle) {
                MusicGlassOrb(
                    active = state.isShuffled,
                    accentColor = effectiveAccent,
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
                accentColor = effectiveAccent,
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

            // Backlit Glowing Halo Play/Pause Orb
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(48.dp)
                    .drawBehind {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    effectiveAccent.copy(alpha = if (state.isPlaying) 0.54f else 0.28f),
                                    Color.Transparent
                                )
                            ),
                            radius = size.minDimension * 0.74f
                        )
                    }
                    .graphicsLayer {
                        scaleX = playBtnScaleState.value
                        scaleY = playBtnScaleState.value
                    }
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(effectiveAccent, effectiveAccent.copy(alpha = 0.74f))
                        )
                    )
                    .border(
                        1.2.dp,
                        Brush.linearGradient(
                            colors = listOf(Color.White.copy(alpha = 0.72f), effectiveAccent.copy(alpha = 0.90f))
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
                accentColor = effectiveAccent,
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
                    accentColor = effectiveAccent,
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

            // Frosted Lyrics Action Capsule matching Batch-3 new-07 mockup
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .height(34.dp)
                    .clip(CircleShape)
                    .background(
                        if (showLyricsPane) effectiveAccent.copy(alpha = 0.28f)
                        else if (!useGlass) Color(0xFF232630)
                        else Color(0x20FFFFFF)
                    )
                    .border(
                        0.85.dp,
                        if (showLyricsPane) effectiveAccent.copy(alpha = 0.75f)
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
                    tint = if (showLyricsPane) effectiveAccent else Color.White.copy(alpha = 0.88f),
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
            .height(54.dp)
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
