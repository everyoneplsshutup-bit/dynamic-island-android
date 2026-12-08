package com.example.ui.theme

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import com.example.system.AnimationStyle
import com.example.system.OpeningEffect

/**
 * Exact Material 3 Expressive spring motion specification for the Dynamic Island.
 *
 * M3 Expressive table:
 * - Island expand/collapse = spatial default (damping = 0.8f, stiffness = 380f, ~460 ms, 1.5% overshoot)
 * - Small pops             = spatial fast    (damping = 0.6f, stiffness = 800f, ~380 ms)
 * - Fades / glass          = effects default (damping = 1.0f, stiffness = 1600f, never overshoots)
 * - Pill morph             = StiffnessLow (200f), dampingRatio = 0.6f
 * - Collapse               = critically damped (1.0f, never overshoots on large surfaces), ~240 ms (faster than expand)
 * - Tap squish             = 0.97f at 0 ms
 * - Content enter          = fadeIn(tween(300, delayMillis = 300)), stagger step 200 ms, glass fades in 180 ms
 */
object MotionTokens {

    // Exact M3 Expressive Spring Table
    const val SPATIAL_DEFAULT_DAMPING = 0.8f
    const val SPATIAL_DEFAULT_STIFFNESS = 380f

    const val SPATIAL_FAST_DAMPING = 0.6f
    const val SPATIAL_FAST_STIFFNESS = 800f

    const val EFFECTS_DEFAULT_DAMPING = Spring.DampingRatioNoBouncy // 1.0f
    const val EFFECTS_DEFAULT_STIFFNESS = 1600f

    const val PILL_MORPH_DAMPING = 0.6f
    const val PILL_MORPH_STIFFNESS = Spring.StiffnessLow // 200f

    // Collapse settles in ~240 ms cleanly with zero overshoot on large surfaces
    const val COLLAPSE_DAMPING = Spring.DampingRatioNoBouncy // 1.0f
    const val COLLAPSE_STIFFNESS = 950f

    // Choreography timing constants
    const val TAP_SQUISH_SCALE = 0.97f
    const val BUTTON_PRESS_SCALE = TAP_SQUISH_SCALE
    const val GLASS_FADE_MS = 180
    const val CONTENT_ENTER_MS = 300
    const val CONTENT_ENTER_DELAY_MS = 300
    const val CONTENT_FADE_DELAY_MS = 150
    const val CONTENT_EXIT_MS = 80
    const val CONTENT_STAGGER_MS = 200
    const val TILE_STAGGER_MS = 40
    const val COLLAPSE_MS = 240
    const val CONTENT_CROSSFADE_MS = 180
    const val TIMER_TICK_CROSSFADE_MS = 140
    val ContentCrossfadeEasing = CubicBezierEasing(0.16f, 1.0f, 0.30f, 1.0f)
    val AppleEase = CubicBezierEasing(0.32f, 0.72f, 0f, 1f)

    // Round 3 Apple / per-feature spring constants
    const val APPLE_EXPAND_DAMPING = 0.75f
    const val APPLE_EXPAND_STIFFNESS = 400f
    const val ALERT_BOUNCE_DAMPING = 0.8f
    const val ALERT_BOUNCE_STIFFNESS = 800f
    const val TILE_POP_DAMPING = 0.6f
    const val TILE_POP_STIFFNESS = 800f

    // Round 7 Dynamic Island Signature Springs (§5)
    const val ROUND7_OPEN_DAMPING = 0.74f
    const val ROUND7_OPEN_STIFFNESS = 247f
    const val ROUND7_CLOSE_DAMPING = Spring.DampingRatioNoBouncy // 1.0f
    // Follow-up #18 §4a A2: raise close stiffness to documented collapse target (~240ms settle at 1.0x)
    const val ROUND7_CLOSE_STIFFNESS = COLLAPSE_STIFFNESS // 950f
    const val ROUND7_HANDOVER_DAMPING = Spring.DampingRatioNoBouncy // 1.0f
    const val ROUND7_HANDOVER_STIFFNESS = 438f
    const val HANDOVER_FRACTION_THRESHOLD = 0.85f
    // Follow-up #18 §4a A1: staggered panel reveal delays so header -> body -> chooser cascade smoothly
    const val HEADER_REVEAL_DELAY_MS = 0
    const val BODY_REVEAL_DELAY_MS = 70
    const val CHOOSER_REVEAL_DELAY_MS = 140
    // Retained for legacy reference; live close fades use closeContentFadeDurationMs() (coupled single clock)
    const val CLOSE_CONTENT_FADE_MS = 300

    /**
     * Follow-up #18 §2: Computes critically-damped close-spring settle duration (ms) from
     * [ROUND7_CLOSE_STIFFNESS] scaled by [durationScale] so content fade, stage swap, and
     * deferred window relayout all run on ONE coupled clock (~240 ms at 1.0x).
     * For zeta = 1.0, residual displacement drops below ~1% around t ≈ 7.4 / sqrt(k) s.
     */
    fun closeSettleDurationMs(
        style: AnimationStyle = AnimationStyle.FRUIT,
        durationScale: Float = 1.0f
    ): Int {
        if (style == AnimationStyle.NONE) return 0
        val effectiveStiffness = ROUND7_CLOSE_STIFFNESS * durationScale.coerceIn(0.5f, 1.8f)
        val settleMs = (7400.0 / kotlin.math.sqrt(effectiveStiffness.toDouble())).toInt()
        return settleMs.coerceIn(140, 420)
    }

    /** Coupled content-fade duration during close (~75% of close-spring settle, never drifting). */
    fun closeContentFadeDurationMs(
        style: AnimationStyle = AnimationStyle.FRUIT,
        durationScale: Float = 1.0f
    ): Int {
        if (style == AnimationStyle.NONE) return 0
        return (closeSettleDurationMs(style, durationScale) * 0.75f).toInt().coerceAtLeast(100)
    }

    /** Coupled AnimatedContent stage-swap duration during close (matches close-spring settle). */
    fun closeStageSwapDurationMs(
        style: AnimationStyle = AnimationStyle.FRUIT,
        durationScale: Float = 1.0f
    ): Int = closeSettleDurationMs(style, durationScale)

    /** Scales a reveal stagger delay inversely with [durationScale] (0 ms when AnimationStyle.NONE). */
    fun scaledRevealDelayMs(
        baseDelayMs: Int,
        style: AnimationStyle = AnimationStyle.FRUIT,
        durationScale: Float = 1.0f
    ): Long {
        if (style == AnimationStyle.NONE || baseDelayMs <= 0) return 0L
        return (baseDelayMs / durationScale.coerceIn(0.5f, 1.8f)).toLong().coerceAtLeast(1L)
    }

    fun <T> round7OpenSpec(
        style: AnimationStyle = AnimationStyle.FRUIT,
        durationScale: Float = 1.0f
    ): FiniteAnimationSpec<T> {
        if (style == AnimationStyle.NONE) return snap()
        val damping = if (style == AnimationStyle.SMOOTH) Spring.DampingRatioNoBouncy else ROUND7_OPEN_DAMPING
        return spring(
            dampingRatio = damping,
            stiffness = ROUND7_OPEN_STIFFNESS * durationScale.coerceIn(0.5f, 1.8f)
        )
    }

    fun <T> round7CloseSpec(
        style: AnimationStyle = AnimationStyle.FRUIT,
        durationScale: Float = 1.0f
    ): FiniteAnimationSpec<T> {
        if (style == AnimationStyle.NONE) return snap()
        val damping = if (style == AnimationStyle.SMOOTH) Spring.DampingRatioNoBouncy else ROUND7_CLOSE_DAMPING
        return spring(
            dampingRatio = damping,
            stiffness = ROUND7_CLOSE_STIFFNESS * durationScale.coerceIn(0.5f, 1.8f)
        )
    }

    fun <T> round7HandoverSpec(
        style: AnimationStyle = AnimationStyle.FRUIT,
        durationScale: Float = 1.0f
    ): FiniteAnimationSpec<T> {
        if (style == AnimationStyle.NONE) return snap()
        return spring(
            dampingRatio = ROUND7_HANDOVER_DAMPING,
            stiffness = ROUND7_HANDOVER_STIFFNESS * durationScale.coerceIn(0.5f, 1.8f)
        )
    }

    /** Critically-damped alert entrance: zero overshoot, zero wobble (§4-2). */
    fun <T> alertEntranceSpec(
        style: AnimationStyle = AnimationStyle.FRUIT,
        durationScale: Float = 1.0f
    ): FiniteAnimationSpec<T> {
        if (style == AnimationStyle.NONE) return snap()
        return spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 460f * durationScale.coerceIn(0.5f, 1.8f)
        )
    }

    /** Crisp low-overshoot entrance for compact LINE stage bar (S9). */
    fun <T> lineEntranceSpec(
        style: AnimationStyle = AnimationStyle.FRUIT,
        durationScale: Float = 1.0f
    ): FiniteAnimationSpec<T> {
        if (style == AnimationStyle.NONE) return snap()
        val damping = if (style == AnimationStyle.SMOOTH) Spring.DampingRatioNoBouncy else 0.86f
        return spring(
            dampingRatio = damping,
            stiffness = 340f * durationScale.coerceIn(0.5f, 1.8f)
        )
    }

    /** Balanced tactile entrance for MEDIUM Live Home / card stage (S9). */
    fun <T> mediumEntranceSpec(
        style: AnimationStyle = AnimationStyle.FRUIT,
        durationScale: Float = 1.0f
    ): FiniteAnimationSpec<T> {
        if (style == AnimationStyle.NONE) return snap()
        val damping = if (style == AnimationStyle.SMOOTH) Spring.DampingRatioNoBouncy else 0.80f
        return spring(
            dampingRatio = damping,
            stiffness = 290f * durationScale.coerceIn(0.5f, 1.8f)
        )
    }

    /** Snappy horizontal stretch-X entrance for compact music pill (S9). */
    fun <T> musicCompactEntranceSpec(
        style: AnimationStyle = AnimationStyle.FRUIT,
        durationScale: Float = 1.0f
    ): FiniteAnimationSpec<T> {
        if (style == AnimationStyle.NONE) return snap()
        return spring(
            dampingRatio = 0.78f,
            stiffness = 330f * durationScale.coerceIn(0.5f, 1.8f)
        )
    }

    /** Critically-damped default fallback morph spec (S9). */
    fun <T> fallbackMorphSpec(
        style: AnimationStyle = AnimationStyle.FRUIT,
        durationScale: Float = 1.0f
    ): FiniteAnimationSpec<T> {
        if (style == AnimationStyle.NONE) return snap()
        return spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 360f * durationScale.coerceIn(0.5f, 1.8f)
        )
    }

    /** Dramatic Bluetooth connect bloom with soft overshoot (§5). */
    fun <T> bluetoothBloomSpec(
        style: AnimationStyle = AnimationStyle.FRUIT,
        durationScale: Float = 1.0f
    ): FiniteAnimationSpec<T> {
        if (style == AnimationStyle.NONE) return snap()
        val damping = if (style == AnimationStyle.SMOOTH) Spring.DampingRatioNoBouncy else 0.66f
        return spring(
            dampingRatio = damping,
            stiffness = 320f * durationScale.coerceIn(0.5f, 1.8f)
        )
    }

    /** Unified single spring for song disk scale + corner morph (§2-3). */
    fun <T> discMorphSpec(
        style: AnimationStyle = AnimationStyle.FRUIT,
        durationScale: Float = 1.0f
    ): FiniteAnimationSpec<T> {
        if (style == AnimationStyle.NONE) return snap()
        return spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = 380f * durationScale.coerceIn(0.5f, 1.8f)
        )
    }

    /** Springy elastic snap-back for drag / ring arc stretch (§9). */
    fun <T> dragSnapBackSpec(
        style: AnimationStyle = AnimationStyle.FRUIT,
        durationScale: Float = 1.0f
    ): FiniteAnimationSpec<T> {
        if (style == AnimationStyle.NONE) return snap()
        val damping = if (style == AnimationStyle.SMOOTH) Spring.DampingRatioNoBouncy else 0.68f
        return spring(
            dampingRatio = damping,
            stiffness = 360f * durationScale.coerceIn(0.5f, 1.8f)
        )
    }

    fun <T> appleSpring(durationScale: Float = 1.0f): SpringSpec<T> = spring(
        dampingRatio = APPLE_EXPAND_DAMPING,
        stiffness = APPLE_EXPAND_STIFFNESS * durationScale.coerceIn(0.5f, 1.8f)
    )

    fun <T> alertBounceSpring(): SpringSpec<T> = spring(
        dampingRatio = ALERT_BOUNCE_DAMPING,
        stiffness = ALERT_BOUNCE_STIFFNESS
    )

    fun <T> tilePopSpring(): SpringSpec<T> = spring(
        dampingRatio = TILE_POP_DAMPING,
        stiffness = TILE_POP_STIFFNESS
    )

    fun <T> m3SpatialDefault(): SpringSpec<T> = spring(
        dampingRatio = SPATIAL_DEFAULT_DAMPING,
        stiffness = SPATIAL_DEFAULT_STIFFNESS
    )

    fun <T> m3SpatialFast(): SpringSpec<T> = spring(
        dampingRatio = SPATIAL_FAST_DAMPING,
        stiffness = SPATIAL_FAST_STIFFNESS
    )

    fun <T> m3EffectsDefault(): SpringSpec<T> = spring(
        dampingRatio = EFFECTS_DEFAULT_DAMPING,
        stiffness = EFFECTS_DEFAULT_STIFFNESS
    )

    fun <T> m3PillMorph(): SpringSpec<T> = spring(
        dampingRatio = PILL_MORPH_DAMPING,
        stiffness = PILL_MORPH_STIFFNESS
    )

    fun <T> liquidOpenSpec(
        style: AnimationStyle = AnimationStyle.FRUIT,
        elasticity: Float = 0.65f,
        durationScale: Float = 1.0f
    ): SpringSpec<T> {
        val scale = durationScale.coerceIn(0.5f, 1.8f)
        val damping = if (style == AnimationStyle.SMOOTH || style == AnimationStyle.NONE) {
            Spring.DampingRatioNoBouncy
        } else {
            (0.76f - elasticity * 0.14f).coerceIn(0.58f, 0.85f)
        }
        return spring(
            dampingRatio = damping,
            stiffness = 320f * scale
        )
    }

    fun <T> swipeDismissSpec(style: AnimationStyle = AnimationStyle.SPRING): FiniteAnimationSpec<T> =
        if (style == AnimationStyle.NONE) snap()
        else spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 1250f)

    fun <T> spatialDefault(
        style: AnimationStyle = AnimationStyle.SPRING,
        @Suppress("UNUSED_PARAMETER") elasticity: Float = 0.65f,
        durationScale: Float = 1.0f
    ): SpringSpec<T> {
        val scale = durationScale.coerceIn(0.5f, 1.8f)
        val damping = if (style == AnimationStyle.SMOOTH || style == AnimationStyle.NONE) {
            Spring.DampingRatioNoBouncy
        } else {
            SPATIAL_DEFAULT_DAMPING
        }
        return spring(
            dampingRatio = damping,
            stiffness = SPATIAL_DEFAULT_STIFFNESS * scale
        )
    }

    fun <T> spatialFast(
        style: AnimationStyle = AnimationStyle.SPRING,
        @Suppress("UNUSED_PARAMETER") elasticity: Float = 0.65f,
        durationScale: Float = 1.0f
    ): SpringSpec<T> {
        val scale = durationScale.coerceIn(0.5f, 1.8f)
        val damping = if (style == AnimationStyle.SMOOTH || style == AnimationStyle.NONE) {
            Spring.DampingRatioNoBouncy
        } else {
            SPATIAL_FAST_DAMPING
        }
        return spring(
            dampingRatio = damping,
            stiffness = SPATIAL_FAST_STIFFNESS * scale
        )
    }

    fun <T> effectsDefault(durationScale: Float = 1.0f): SpringSpec<T> = spring(
        dampingRatio = EFFECTS_DEFAULT_DAMPING,
        stiffness = EFFECTS_DEFAULT_STIFFNESS * durationScale.coerceIn(0.5f, 1.8f)
    )

    fun <T> effectsFast(durationScale: Float = 1.0f): SpringSpec<T> =
        effectsDefault(durationScale)

    fun <T> pillMorphSpring(
        style: AnimationStyle = AnimationStyle.SPRING,
        durationScale: Float = 1.0f
    ): SpringSpec<T> {
        val damping = if (style == AnimationStyle.SMOOTH || style == AnimationStyle.NONE) {
            Spring.DampingRatioNoBouncy
        } else {
            PILL_MORPH_DAMPING
        }
        return spring(
            dampingRatio = damping,
            stiffness = PILL_MORPH_STIFFNESS * durationScale.coerceIn(0.5f, 1.8f)
        )
    }

    fun <T> pillMorphSpec(
        style: AnimationStyle,
        durationScale: Float = 1.0f
    ): FiniteAnimationSpec<T> = if (style == AnimationStyle.NONE) {
        snap()
    } else {
        pillMorphSpring(style, durationScale)
    }

    fun <T> idleToMediumSpec(
        style: AnimationStyle,
        elasticity: Float,
        durationScale: Float
    ): FiniteAnimationSpec<T> = if (style == AnimationStyle.NONE) {
        snap()
    } else {
        spatialDefault(style, elasticity, durationScale)
    }

    fun <T> mediumToFullSpec(
        style: AnimationStyle,
        elasticity: Float,
        durationScale: Float
    ): FiniteAnimationSpec<T> = if (style == AnimationStyle.NONE) {
        snap()
    } else {
        spatialDefault(style, elasticity, durationScale)
    }

    fun <T> openingEffectSpec(
        openingEffect: OpeningEffect,
        style: AnimationStyle,
        elasticity: Float,
        durationScale: Float
    ): FiniteAnimationSpec<T> {
        if (style == AnimationStyle.NONE) return snap()
        return when (openingEffect) {
            OpeningEffect.POP -> spatialFast(style, elasticity, durationScale)
            OpeningEffect.SMOOTH -> spatialDefault(AnimationStyle.SMOOTH, elasticity, durationScale)
            OpeningEffect.LIQUID -> liquidOpenSpec(style, elasticity, durationScale)
            OpeningEffect.SPRING -> spatialDefault(style, elasticity, durationScale)
        }
    }

    fun <T> collapseSpec(
        style: AnimationStyle,
        durationScale: Float
    ): FiniteAnimationSpec<T> = if (style == AnimationStyle.NONE) {
        snap()
    } else {
        spring(
            dampingRatio = COLLAPSE_DAMPING,
            stiffness = COLLAPSE_STIFFNESS * durationScale.coerceIn(0.5f, 1.8f)
        )
    }

    fun <T> buttonPressSpec(style: AnimationStyle): FiniteAnimationSpec<T> =
        if (style == AnimationStyle.NONE) snap() else spatialFast(AnimationStyle.SMOOTH)

    fun <T> buttonReleaseSpec(style: AnimationStyle, elasticity: Float): FiniteAnimationSpec<T> =
        if (style == AnimationStyle.NONE) snap() else spatialFast(style, elasticity)

    fun contentEnterTransition(style: AnimationStyle): EnterTransition =
        if (style == AnimationStyle.NONE) {
            fadeIn(tween(0))
        } else {
            fadeIn(tween(durationMillis = CONTENT_ENTER_MS, delayMillis = CONTENT_ENTER_DELAY_MS))
        }

    fun contentExitTransition(style: AnimationStyle): ExitTransition =
        if (style == AnimationStyle.NONE) {
            fadeOut(tween(0))
        } else {
            fadeOut(tween(durationMillis = COLLAPSE_MS / 2))
        }

    fun tabSwitchEnterTransition(style: AnimationStyle): EnterTransition =
        if (style == AnimationStyle.NONE) {
            fadeIn(tween(0))
        } else {
            fadeIn(tween(durationMillis = GLASS_FADE_MS, easing = ContentCrossfadeEasing)) +
                androidx.compose.animation.scaleIn(
                    initialScale = 0.94f,
                    animationSpec = appleHoldBloomSpec()
                )
        }

    // Follow-up #18 §4a A3: match exit duration & easing to enter (180 ms) to eliminate 80 ms gap
    fun tabSwitchExitTransition(style: AnimationStyle): ExitTransition =
        if (style == AnimationStyle.NONE) {
            fadeOut(tween(0))
        } else {
            fadeOut(tween(durationMillis = GLASS_FADE_MS, easing = ContentCrossfadeEasing)) +
                androidx.compose.animation.scaleOut(
                    targetScale = 1.02f,
                    animationSpec = tween(durationMillis = GLASS_FADE_MS, easing = ContentCrossfadeEasing)
                )
        }

    fun contentCrossfadeTween(style: AnimationStyle, durationScale: Float): TweenSpec<Float> =
        tween(
            durationMillis = if (style == AnimationStyle.NONE) 0 else (GLASS_FADE_MS / durationScale).toInt().coerceIn(80, 300),
            easing = ContentCrossfadeEasing
        )

    // Apple-grade 120Hz Live Touch Cushion, Hold-Bloom & Rubber-Band Drag Physics
    const val APPLE_TOUCH_CUSHION_SCALE = 0.945f
    const val HOLD_BLOOM_THRESHOLD_MS = 310L
    const val HOLD_BLOOM_DELAY_MS = 85L

    fun <T> appleTouchCushionSpec(durationScale: Float = 1.0f): SpringSpec<T> = spring(
        dampingRatio = 0.72f,
        stiffness = 1150f * durationScale.coerceIn(0.6f, 1.8f)
    )

    fun <T> appleHoldBloomSpec(durationScale: Float = 1.0f): SpringSpec<T> = spring(
        dampingRatio = 0.78f,
        stiffness = 520f * durationScale.coerceIn(0.6f, 1.8f)
    )

    fun <T> appleDetentPopSpec(durationScale: Float = 1.0f): SpringSpec<T> = spring(
        dampingRatio = 0.62f,
        stiffness = 580f * durationScale.coerceIn(0.6f, 1.8f)
    )

    fun <T> appleRubberSnapBackSpec(durationScale: Float = 1.0f): SpringSpec<T> = spring(
        dampingRatio = 0.64f,
        stiffness = 390f * durationScale.coerceIn(0.6f, 1.8f)
    )

    /**
     * Hyperbolic rubber-band displacement matching iOS tactile elastic resistance:
     * zero at rest, smooth linear response near origin, asymptotic bound at +/- maxRange.
     */
    fun rubberBandDrag(offset: Float, maxRange: Float): Float {
        if (offset == 0f || maxRange <= 0f) return 0f
        val absOff = kotlin.math.abs(offset)
        val c = 0.55f
        val range = maxRange.coerceAtLeast(1f)
        val damped = (1f - (1f / ((absOff * c / range) + 1f))) * range
        return if (offset >= 0f) damped else -damped
    }
}

