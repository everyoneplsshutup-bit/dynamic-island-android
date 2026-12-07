package com.example.media

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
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
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.system.TimerEngine
import com.example.ui.theme.IslandColors
import com.example.ui.theme.MotionTokens
import com.example.ui.theme.WavyProgressBar
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalSharedTransitionApi::class)
val LocalIslandSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }

val LocalIslandAnimatedVisibilityScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun musicHeroSharedElementModifier(key: String = "music_hero_album_art"): Modifier {
    val sharedScope = LocalIslandSharedTransitionScope.current ?: return Modifier
    val animScope = LocalIslandAnimatedVisibilityScope.current ?: return Modifier
    return with(sharedScope) {
        Modifier.sharedElement(
            sharedContentState = rememberSharedContentState(key = key),
            animatedVisibilityScope = animScope,
            boundsTransform = { _, _ -> MotionTokens.appleSpring() }
        )
    }
}

/**
 * Pure-Canvas visualizer bars for the short music pill (zero layout passes).
 */
@Composable
fun MusicCompactWaveform(isPlaying: Boolean, accentColor: Color, positionMs: Long = 0L) {
    // Item #6: Actively animate compact pill visualizer bars while playing (zero ticks when paused)
    var liveTick by remember { androidx.compose.runtime.mutableIntStateOf(0) }
    LaunchedEffect(isPlaying) {
        if (!isPlaying) return@LaunchedEffect
        while (true) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                delay(140L)
            }
            liveTick = (liveTick + 1) and 0x7FFFFFFF
        }
    }
    val step = computeCompactWaveformStep(isPlaying = isPlaying, positionMs = positionMs, liveTick = liveTick)
    val targets = remember(isPlaying, step) {
        computeCompactWaveformTargets(isPlaying = isPlaying, step = step)
    }

    val b0 by animateFloatAsState(targets[0], MotionTokens.spatialFast(), label = "mw0")
    val b1 by animateFloatAsState(targets[1], MotionTokens.spatialFast(), label = "mw1")
    val b2 by animateFloatAsState(targets[2], MotionTokens.spatialFast(), label = "mw2")
    val b3 by animateFloatAsState(targets[3], MotionTokens.spatialFast(), label = "mw3")

    Canvas(modifier = Modifier.width(22.dp).height(14.dp)) {
        val barWidthPx = 2.6.dp.toPx()
        val gapPx = (size.width - barWidthPx * 4f) / 3f
        val barColor = if (isPlaying) accentColor else accentColor.copy(alpha = 0.55f)
        val heights = floatArrayOf(b0, b1, b2, b3)
        for (idx in heights.indices) {
            val h = (size.height * heights[idx]).coerceAtLeast(3.dp.toPx())
            val x = idx * (barWidthPx + gapPx)
            drawRoundRect(
                color = barColor,
                topLeft = Offset(x, (size.height - h) / 2f),
                size = Size(barWidthPx, h),
                cornerRadius = CornerRadius(barWidthPx / 2f, barWidthPx / 2f)
            )
        }
    }
}

internal const val DISC_DEGREES_PER_SECOND = 28.5f

internal fun advanceDiscAngleDeg(currentDeg: Float, deltaSec: Float, speedDegPerSec: Float = DISC_DEGREES_PER_SECOND): Float {
    val safeDelta = deltaSec.coerceAtLeast(0f)
    val raw = currentDeg + (safeDelta * speedDegPerSec)
    val modded = raw % 360f
    return if (modded < 0f) modded + 360f else modded
}

internal fun computeCompactWaveformStep(isPlaying: Boolean, positionMs: Long, liveTick: Int): Int {
    if (!isPlaying) return 0
    return (((positionMs / 150L).toInt() + liveTick) and 0x7FFFFFFF)
}

internal fun computeCompactWaveformTargets(isPlaying: Boolean, step: Int): FloatArray =
    if (isPlaying) {
        floatArrayOf(
            0.32f + 0.68f * (((step * 3 + 1) % 7) / 6f),
            0.28f + 0.72f * (((step * 5 + 3) % 7) / 6f),
            0.34f + 0.66f * (((step * 2 + 5) % 7) / 6f),
            0.26f + 0.74f * (((step * 4 + 2) % 7) / 6f)
        )
    } else {
        floatArrayOf(0.28f, 0.36f, 0.30f, 0.24f)
    }

internal fun computeDiscMorphValues(progress: Float, rotateAlbumArt: Boolean): Pair<Float, Float> {
    val p = progress.coerceIn(0f, 1f)
    val scale = 0.92f + (0.08f * p)
    val cornerDp = if (rotateAlbumArt) 13f + (14f * p) else 13f
    return scale to cornerDp
}

/**
 * Rebuilt Liquid Glass Music Expanded Stage:
 * - Real Compose SharedTransitionLayout + sharedElement hero album-art morph
 *   (bridged from Compact/Line pill via CompositionLocal AND between Deck <-> Lyrics Focus)
 * - Staggered visualizer bars appearing 95ms after panel handover
 * - Interactive Wavy seekbar by default; LRCLIB/local synced lyrics strictly on Lyrics tap
 * - Modular Liquid Glass deck & transport rail constrained cleanly inside 216dp height budget
 */
@OptIn(ExperimentalSharedTransitionApi::class)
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
    val activeAccent = remember(state.artworkAccentArgb, accentColor) {
        state.artworkAccentArgb?.let(::Color) ?: accentColor
    }
    var lyricsDrawerOpen by remember(state.hasActiveSession) { mutableStateOf(false) }
    var lyricsNoticeExpanded by remember { mutableStateOf(false) }
    var titleHoldPaused by remember { mutableStateOf(false) }

    // Item #7: Debounce brief MediaSession isPlaying=false dips during track skips so the
    // album-art disc stays round and spinning without shrinking/jumping mid-change.
    var stableDiscPlaying by remember { mutableStateOf(state.isPlaying) }
    LaunchedEffect(state.isPlaying, state.title) {
        if (state.isPlaying) {
            stableDiscPlaying = true
        } else {
            kotlinx.coroutines.delay(350L)
            stableDiscPlaying = false
        }
    }

    // §2 Smooth constant-rate frame-clock spin (bounded mod 360 at source; zero positionMs stepping, zero -14° wobble)
    var discAngleDeg by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(stableDiscPlaying, rotateAlbumArt) {
        if (!stableDiscPlaying || !rotateAlbumArt) return@LaunchedEffect
        var lastFrameNanos = 0L
        while (true) {
            androidx.compose.runtime.withFrameNanos { frameNanos ->
                if (lastFrameNanos != 0L) {
                    val deltaSec = ((frameNanos - lastFrameNanos).coerceIn(0L, 100_000_000L)) / 1_000_000_000f
                    discAngleDeg = advanceDiscAngleDeg(discAngleDeg, deltaSec)
                }
                lastFrameNanos = frameNanos
            }
        }
    }
    // Single unified spring driving both scale and corner radius together with identical timing (§2-3)
    val discMorphProgress by animateFloatAsState(
        targetValue = if (stableDiscPlaying) 1f else 0f,
        animationSpec = MotionTokens.discMorphSpec(),
        label = "deck_disc_morph"
    )
    val (discScale, discCornerDp) = computeDiscMorphValues(discMorphProgress, rotateAlbumArt)
    val smoothDiscAngle = discAngleDeg

    val pillToPanelArtMod = musicHeroSharedElementModifier("music_hero_album_art")

    val renderDeckStage: @Composable (SharedTransitionScope) -> Unit = { localSharedScope ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 216.dp)
                .drawBehind {
                    if (useGlass && state.hasActiveSession) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    activeAccent.copy(alpha = if (state.isPlaying) 0.22f else 0.09f),
                                    Color.Transparent
                                ),
                                center = Offset(size.width * 0.22f, size.height * 0.26f),
                                radius = size.width * 0.52f
                            ),
                            center = Offset(size.width * 0.22f, size.height * 0.26f),
                            radius = size.width * 0.52f
                        )
                    }
                }
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            AnimatedContent(
                targetState = lyricsDrawerOpen,
                transitionSpec = {
                    fadeIn(tween(150)) togetherWith fadeOut(tween(100))
                },
                label = "music_deck_lyrics_morph"
            ) { isLyricsFocus ->
                val stageArtSharedMod = with(localSharedScope) {
                    Modifier.sharedElement(
                        sharedContentState = rememberSharedContentState(key = "music_stage_art"),
                        animatedVisibilityScope = this@AnimatedContent,
                        boundsTransform = { _, _ -> MotionTokens.appleSpring() }
                    )
                }

                if (!isLyricsFocus) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        // Top Showcase: Shared-element Hero Artwork + Track Marquee + Staggered Equalizer + Heart Orb
                        GlassTrackHeaderCard(
                            state = state,
                            accentColor = activeAccent,
                            useGlass = useGlass,
                            discScale = discScale,
                            discAngle = smoothDiscAngle,
                            discCornerDp = discCornerDp,
                            marqueeEnabled = expandedMarqueeEnabled && state.hasActiveSession && state.isPlaying && !titleHoldPaused,
                            heroSharedModifier = pillToPanelArtMod.then(stageArtSharedMod),
                            onTitleHoldChanged = { titleHoldPaused = it },
                            onOpenPlayer = onOpenPlayer,
                            onToggleLike = onToggleLike
                        )

                        // Middle Row: Interactive Liquid Wave Seekbar
                        KnobSeekBar(
                            positionMs = state.positionMs,
                            durationMs = state.durationMs,
                            accentColor = activeAccent,
                            isPlaying = state.isPlaying,
                            onSeekTo = onSeekTo
                        )

                        // Bottom Rail: Frosted Liquid Transport Orbs & Lyrics Capsule
                        GlassTransportDock(
                            state = state,
                            accentColor = activeAccent,
                            useGlass = useGlass,
                            lyricsActive = false,
                            onToggleShuffle = onToggleShuffle,
                            onPrevious = onPrevious,
                            onTogglePlayPause = onTogglePlayPause,
                            onNext = onNext,
                            onCycleRepeat = onCycleRepeat,
                            onToggleLyrics = { lyricsDrawerOpen = true }
                        )
                    }
                } else {
                    // Lyrics Focus View (only visible after tapping Lyrics toggle)
                    LyricsFocusStage(
                        state = state,
                        accentColor = activeAccent,
                        useGlass = useGlass,
                        lyricsOffsetMs = lyricsOffsetMs,
                        showInfoBanner = lyricsNoticeExpanded,
                        artSharedModifier = pillToPanelArtMod.then(stageArtSharedMod),
                        onSeekTo = onSeekTo,
                        onTogglePlayPause = onTogglePlayPause,
                        onToggleLyricsInfo = {
                            lyricsNoticeExpanded = !lyricsNoticeExpanded
                            onOpenLyricsSettings()
                        },
                        onCloseLyrics = { lyricsDrawerOpen = false }
                    )
                }
            }
        }
    }

    val outerSharedScope = LocalIslandSharedTransitionScope.current
    if (outerSharedScope != null) {
        renderDeckStage(outerSharedScope)
    } else {
        SharedTransitionLayout {
            CompositionLocalProvider(LocalIslandSharedTransitionScope provides this) {
                renderDeckStage(this)
            }
        }
    }
}

@Composable
private fun GlassTrackHeaderCard(
    state: MediaUiState,
    accentColor: Color,
    useGlass: Boolean,
    discScale: Float,
    discAngle: Float,
    discCornerDp: Float,
    marqueeEnabled: Boolean,
    heroSharedModifier: Modifier,
    onTitleHoldChanged: (Boolean) -> Unit,
    onOpenPlayer: () -> Unit,
    onToggleLike: () -> Unit
) {
    val cardShape = RoundedCornerShape(18.dp)
    val fillBrush = if (!useGlass) {
        Brush.verticalGradient(listOf(Color(0xFF1E212B), Color(0xFF14171F)))
    } else {
        Brush.linearGradient(
            listOf(
                Color(0x22FFFFFF),
                accentColor.copy(alpha = if (state.isPlaying) 0.19f else 0.10f),
                Color(0x1E0D111A)
            )
        )
    }
    val rimBrush = Brush.linearGradient(
        listOf(
            Color.White.copy(alpha = 0.36f),
            accentColor.copy(alpha = if (state.hasActiveSession) 0.56f else 0.22f),
            Color.White.copy(alpha = 0.10f)
        )
    )

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(fillBrush)
            .border(0.85.dp, rimBrush, cardShape)
            .clickable(onClick = onOpenPlayer)
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        HeroArtworkDisc(
            state = state,
            accentColor = accentColor,
            discScale = discScale,
            discAngle = discAngle,
            discCornerDp = discCornerDp,
            sharedModifier = heroSharedModifier
        )

        Spacer(Modifier.width(10.dp))

        Column(
            modifier = Modifier
                .weight(1f)
                .pointerInput(state.title) {
                    awaitPointerEventScope {
                        while (true) {
                            val ev = awaitPointerEvent()
                            onTitleHoldChanged(ev.changes.any { it.pressed })
                        }
                    }
                },
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            TrackMarqueeHeading(
                title = if (state.hasActiveSession) state.title else "No Active Music Session",
                marqueeActive = marqueeEnabled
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
                fontSize = 11.5.sp,
                color = Color.White.copy(alpha = 0.76f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                lineHeight = 15.sp
            )
        }

        Spacer(Modifier.width(6.dp))

        StaggeredDeckEqualizer(
            isPlaying = state.isPlaying,
            accentColor = accentColor,
            positionMs = state.positionMs,
            handoverKey = state.title to state.hasActiveSession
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
                        if (state.isLiked) IslandColors.CrimsonBright.copy(alpha = 0.26f)
                        else Color.White.copy(alpha = 0.12f)
                    )
                    .border(
                        0.8.dp,
                        if (state.isLiked) IslandColors.CrimsonBright.copy(alpha = 0.76f)
                        else Color.White.copy(alpha = 0.24f),
                        CircleShape
                    )
                    .clickable(onClick = onToggleLike)
                    .testTag("music_like_button")
            ) {
                Icon(
                    imageVector = if (state.isLiked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                    contentDescription = "Like track",
                    tint = if (state.isLiked) IslandColors.CrimsonBright else Color.White.copy(alpha = 0.86f),
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

@Composable
private fun HeroArtworkDisc(
    state: MediaUiState,
    accentColor: Color,
    discScale: Float,
    discAngle: Float,
    discCornerDp: Float,
    sharedModifier: Modifier
) {
    val cornerShape = RoundedCornerShape(discCornerDp.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(56.dp)
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(
                            accentColor.copy(alpha = if (state.isPlaying) 0.44f else 0.16f),
                            Color.Transparent
                        )
                    ),
                    radius = size.minDimension * 0.74f
                )
            }
    ) {
        // Item #7: Keep sharedModifier + spinning disc container STABLE outside AnimatedContent
        // so track changes never duplicate sharedElement keys or shrink/glitch the disc.
        Box(
            contentAlignment = Alignment.Center,
            modifier = sharedModifier
                .size(52.dp)
                .graphicsLayer {
                    scaleX = discScale
                    scaleY = discScale
                    rotationZ = discAngle % 360f
                }
                .clip(cornerShape)
                .background(Color.White.copy(alpha = 0.10f))
                .border(1.1.dp, accentColor.copy(alpha = 0.80f), cornerShape)
        ) {
            AnimatedContent(
                targetState = state.albumArt,
                transitionSpec = {
                    fadeIn(tween(180)).togetherWith(fadeOut(tween(140)))
                },
                label = "music_art_swap"
            ) { art ->
                if (art != null && !art.isRecycled) {
                    Image(
                        bitmap = art.asImageBitmap(),
                        contentDescription = "Album art",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        Icon(
                            imageVector = Icons.Filled.MusicNote,
                            contentDescription = "Music",
                            tint = accentColor,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StaggeredDeckEqualizer(
    isPlaying: Boolean,
    accentColor: Color,
    positionMs: Long,
    handoverKey: Any
) {
    val reveal0 = remember { Animatable(0f) }
    val reveal1 = remember { Animatable(0f) }
    val reveal2 = remember { Animatable(0f) }
    val reveal3 = remember { Animatable(0f) }

    LaunchedEffect(handoverKey) {
        val anims = listOf(reveal0, reveal1, reveal2, reveal3)
        anims.forEach { it.snapTo(0f) }
        delay(95L)
        anims.forEachIndexed { i, anim ->
            launch {
                delay(i * 22L)
                anim.animateTo(1f, tween(130))
            }
        }
    }

    val step = ((positionMs / 150L).toInt() and 0x7FFFFFFF)
    val t0 = if (isPlaying) 0.30f + 0.66f * (((step * 3 + 0) % 8) / 7f) else 0.24f
    val t1 = if (isPlaying) 0.36f + 0.64f * (((step * 5 + 2) % 8) / 7f) else 0.30f
    val t2 = if (isPlaying) 0.32f + 0.68f * (((step * 7 + 4) % 8) / 7f) else 0.26f
    val t3 = if (isPlaying) 0.28f + 0.66f * (((step * 2 + 6) % 8) / 7f) else 0.22f

    val f0 by animateFloatAsState(t0, MotionTokens.spatialFast(), label = "deck_eq0")
    val f1 by animateFloatAsState(t1, MotionTokens.spatialFast(), label = "deck_eq1")
    val f2 by animateFloatAsState(t2, MotionTokens.spatialFast(), label = "deck_eq2")
    val f3 by animateFloatAsState(t3, MotionTokens.spatialFast(), label = "deck_eq3")

    Canvas(modifier = Modifier.width(20.dp).height(16.dp)) {
        val barW = 2.6.dp.toPx()
        val gap = (size.width - barW * 4f) / 3f
        val heights = floatArrayOf(f0, f1, f2, f3)
        val reveals = floatArrayOf(reveal0.value, reveal1.value, reveal2.value, reveal3.value)
        val baseColor = if (isPlaying) accentColor else IslandColors.TextSecondary
        for (i in 0 until 4) {
            val r = reveals[i].coerceIn(0f, 1f)
            val h = (size.height * heights[i] * r).coerceAtLeast(2.5.dp.toPx())
            val x = i * (barW + gap)
            drawRoundRect(
                color = baseColor.copy(alpha = (if (isPlaying) 0.94f else 0.45f) * (0.25f + 0.75f * r)),
                topLeft = Offset(x, (size.height - h) / 2f),
                size = Size(barW, h),
                cornerRadius = CornerRadius(barW / 2f, barW / 2f)
            )
        }
    }
}

@Composable
private fun GlassTransportDock(
    state: MediaUiState,
    accentColor: Color,
    useGlass: Boolean,
    lyricsActive: Boolean,
    onToggleShuffle: () -> Unit,
    onPrevious: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleLyrics: () -> Unit
) {
    val playScale by animateFloatAsState(
        targetValue = if (state.isPlaying) 1.04f else 1.0f,
        animationSpec = MotionTokens.spatialFast(),
        label = "deck_play_scale"
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (state.supportsShuffle) {
            DeckOrbControl(
                active = state.isShuffled,
                accentColor = accentColor,
                useGlass = useGlass,
                sizeDp = 34.dp,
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

        DeckOrbControl(
            active = false,
            accentColor = accentColor,
            useGlass = useGlass,
            sizeDp = 38.dp,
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
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .size(48.dp)
                .drawBehind {
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(
                                accentColor.copy(alpha = if (state.isPlaying) 0.52f else 0.24f),
                                Color.Transparent
                            )
                        ),
                        radius = size.minDimension * 0.76f
                    )
                }
                .graphicsLayer {
                    scaleX = playScale
                    scaleY = playScale
                }
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(listOf(accentColor, accentColor.copy(alpha = 0.72f)))
                )
                .border(
                    1.2.dp,
                    Brush.linearGradient(listOf(Color.White.copy(alpha = 0.74f), accentColor.copy(alpha = 0.90f))),
                    CircleShape
                )
                .clickable(onClick = onTogglePlayPause)
                .testTag("music_play_pause_button")
        ) {
            AnimatedContent(
                targetState = state.isPlaying,
                transitionSpec = {
                    (fadeIn(tween(140)) + scaleIn(initialScale = 0.72f, animationSpec = MotionTokens.appleDetentPopSpec()))
                        .togetherWith(fadeOut(tween(90)) + scaleOut(targetScale = 0.72f))
                },
                label = "deck_play_pause_morph"
            ) { playing ->
                Icon(
                    imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (playing) "Pause" else "Play",
                    tint = Color.White,
                    modifier = Modifier.size(25.dp)
                )
            }
        }

        DeckOrbControl(
            active = false,
            accentColor = accentColor,
            useGlass = useGlass,
            sizeDp = 38.dp,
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
            DeckOrbControl(
                active = state.repeatModeLabel != "Off",
                accentColor = accentColor,
                useGlass = useGlass,
                sizeDp = 34.dp,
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

        LyricsTogglePill(
            active = lyricsActive,
            accentColor = accentColor,
            useGlass = useGlass,
            onClick = onToggleLyrics
        )
    }
}

@Composable
private fun LyricsTogglePill(
    active: Boolean,
    accentColor: Color,
    useGlass: Boolean,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier
            .height(34.dp)
            .clip(CircleShape)
            .background(
                when {
                    active -> accentColor.copy(alpha = 0.30f)
                    !useGlass -> Color(0xFF232630)
                    else -> Color(0x20FFFFFF)
                }
            )
            .border(
                0.85.dp,
                if (active) accentColor.copy(alpha = 0.78f) else Color.White.copy(alpha = 0.24f),
                CircleShape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp)
            .testTag("music_lyrics_toggle")
    ) {
        Icon(
            imageVector = Icons.Filled.Lyrics,
            contentDescription = "Toggle lyrics",
            tint = if (active) accentColor else Color.White.copy(alpha = 0.88f),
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

@Composable
private fun LyricsFocusStage(
    state: MediaUiState,
    accentColor: Color,
    useGlass: Boolean,
    lyricsOffsetMs: Int,
    showInfoBanner: Boolean,
    artSharedModifier: Modifier,
    onSeekTo: (Long) -> Unit,
    onTogglePlayPause: () -> Unit,
    onToggleLyricsInfo: () -> Unit,
    onCloseLyrics: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Mini-header with shared hero artwork + live play/pause + Lyrics active pill
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = artSharedModifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White.copy(alpha = 0.10f))
                    .border(0.9.dp, accentColor.copy(alpha = 0.74f), RoundedCornerShape(10.dp))
            ) {
                if (state.albumArt != null) {
                    Image(
                        bitmap = state.albumArt.asImageBitmap(),
                        contentDescription = "Album art",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(Icons.Filled.MusicNote, contentDescription = null, tint = accentColor, modifier = Modifier.size(16.dp))
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.title.ifBlank { "No Active Music Session" },
                    color = Color.White,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = state.artist.ifBlank { state.appLabel },
                    color = Color.White.copy(alpha = 0.68f),
                    fontSize = 10.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            DeckOrbControl(
                active = state.isPlaying,
                accentColor = accentColor,
                useGlass = useGlass,
                sizeDp = 32.dp,
                testTag = "music_play_pause_button",
                onClick = onTogglePlayPause
            ) {
                Icon(
                    imageVector = if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (state.isPlaying) "Pause" else "Play",
                    tint = Color.White,
                    modifier = Modifier.size(17.dp)
                )
            }

            LyricsTogglePill(
                active = true,
                accentColor = accentColor,
                useGlass = useGlass,
                onClick = onCloseLyrics
            )
        }

        // Synced lyrics list or informative status surface
        if (state.lyrics.isNotEmpty()) {
            LyricStreamViewport(
                lyrics = state.lyrics,
                positionMs = (state.positionMs + lyricsOffsetMs).coerceAtLeast(0L),
                accentColor = accentColor,
                onSeekTo = onSeekTo,
                onClose = onCloseLyrics
            )
        } else {
            val (statusLabel, hasSettingsLink) = when (state.lyricsStatus) {
                LyricsLookupStatus.LOADING -> "Checking synced lyrics..." to false
                LyricsLookupStatus.NEEDS_INTERNET_STREAMED -> "Lyrics need internet — fetches from LRCLIB" to true
                LyricsLookupStatus.RATE_LIMITED -> "LRCLIB busy — try again in a moment" to false
                else -> "No synced lyrics for this track" to false
            }
            val boxShape = RoundedCornerShape(14.dp)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(92.dp)
                    .clip(boxShape)
                    .background(Color.White.copy(alpha = 0.08f))
                    .border(0.75.dp, Color.White.copy(alpha = 0.16f), boxShape)
                    .clickable(onClick = onCloseLyrics)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Filled.Lyrics, contentDescription = null, tint = accentColor, modifier = Modifier.size(16.dp))
                    Text(
                        text = statusLabel,
                        color = Color.White.copy(alpha = 0.88f),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (hasSettingsLink) {
                        Text(
                            text = "Settings",
                            color = accentColor,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(accentColor.copy(alpha = 0.18f))
                                .clickable(onClick = onToggleLyricsInfo)
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
                if (showInfoBanner) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Only title, artist, album & length are sent to lrclib.net when \"Lyrics from internet\" is enabled.",
                        color = Color.White.copy(alpha = 0.70f),
                        fontSize = 10.5.sp,
                        lineHeight = 13.5.sp
                    )
                }
            }
        }

        KnobSeekBar(
            positionMs = state.positionMs,
            durationMs = state.durationMs,
            accentColor = accentColor,
            isPlaying = state.isPlaying,
            onSeekTo = onSeekTo
        )
    }
}

@Composable
private fun DeckOrbControl(
    active: Boolean,
    accentColor: Color,
    useGlass: Boolean,
    sizeDp: Dp,
    testTag: String,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(sizeDp)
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
private fun TrackMarqueeHeading(
    title: String,
    marqueeActive: Boolean
) {
    if (!marqueeActive || title.length <= 26) {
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
    val panAnim = remember(title) { Animatable(0f) }
    var containerPx by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(title, marqueeActive, containerPx) {
        panAnim.snapTo(0f)
        if (!marqueeActive || containerPx <= 0f) return@LaunchedEffect
        val travelDp = (title.length - 20).coerceIn(6, 48) * 7f
        val travelPx = with(density) { travelDp.dp.toPx() }
        val durationMs = ((travelDp / 40f) * 1000f).toInt().coerceIn(800, 4500)
        delay(1500L)
        panAnim.animateTo(-travelPx, tween(durationMillis = durationMs, easing = LinearEasing))
        delay(2000L)
        panAnim.animateTo(0f, tween(durationMillis = 450))
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clipToBounds()
            .onSizeChanged { containerPx = it.width.toFloat() }
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.graphicsLayer { translationX = panAnim.value }
        )
    }
}

@Composable
private fun LyricStreamViewport(
    lyrics: List<LyricLine>,
    positionMs: Long,
    accentColor: Color,
    onSeekTo: (Long) -> Unit,
    onClose: () -> Unit
) {
    val activeIdx = remember(lyrics, positionMs) {
        val match = lyrics.indexOfLast { it.timestampMs in 0..positionMs }
        if (match >= 0) match else 0
    }
    val scrollState = rememberLazyListState()
    LaunchedEffect(activeIdx) {
        if (activeIdx in lyrics.indices) {
            scrollState.animateScrollToItem((activeIdx - 1).coerceAtLeast(0))
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(92.dp)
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
                        0.16f to Color.Black,
                        0.84f to Color.Black,
                        1.0f to Color.Transparent
                    ),
                    blendMode = BlendMode.DstIn
                )
            }
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        LazyColumn(
            state = scrollState,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            itemsIndexed(lyrics) { index, line ->
                val active = index == activeIdx
                Text(
                    text = line.text,
                    color = if (active) accentColor else Color.White.copy(alpha = 0.66f),
                    fontSize = if (active) 13.5.sp else 11.5.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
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
    val safeTotalMs = durationMs.coerceAtLeast(1L)
    val progressFrac = (positionMs.toFloat() / safeTotalMs.toFloat()).coerceIn(0f, 1f)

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
            progress = progressFrac,
            isActiveWave = isPlaying,
            accentColor = accentColor,
            height = 16.dp,
            interactive = true,
            onSeekFraction = { frac -> onSeekTo((frac * safeTotalMs).toLong()) },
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
