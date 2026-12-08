package com.example.ui.theme

import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.system.PillStyle
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur as backdropBlur
import com.kyant.backdrop.effects.lens
import kotlin.math.PI
import kotlin.math.sin

val LocalAppBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }
val LocalLiveBackdropSnapshot = staticCompositionLocalOf<LiveBackdropSnapshot?> { null }

internal const val LIQUID_REFRACT_PANEL_PX = 24f
internal const val LIQUID_REFRACT_PILL_PX = 18f
internal const val LIQUID_BEND_SCALE = -140f
internal const val LIQUID_CHROMA = 8.0f
internal const val DARK_STYLE_TOP_SHEEN_ALPHA = 0.09f
/** Follow-up #18 §3: smoked dark tint drawn OVER the refracted live backdrop in Dark style. */
internal const val DARK_STYLE_BEND_TINT_ALPHA = 0.72f

/**
 * Single source of truth for whether the AGSL [LIQUID_EDGE_AGSL] rim-bend path should compose
 * for a given style and flags. Enabled for both [PillStyle.LIQUID_GLASS] and [PillStyle.BLACK]
 * (Dark applies [DARK_STYLE_BEND_TINT_ALPHA] over the refracted backdrop so text stays legible).
 */
internal fun shouldComposeAgslBend(
    pillStyle: PillStyle,
    reduceGlass: Boolean,
    solidFallback: Boolean,
    hasUsableSnapshot: Boolean
): Boolean = !solidFallback &&
    !reduceGlass &&
    hasUsableSnapshot &&
    (pillStyle == PillStyle.LIQUID_GLASS || pillStyle == PillStyle.BLACK)

/**
 * Generates a luminous horizontal wallpaper bitmap wrapped in a [LiveBackdropSnapshot]
 * so Settings preview cards execute the exact same [LIQUID_EDGE_AGSL] shader path as the overlay (S12).
 */
@Composable
fun rememberAgslPreviewBackdropSnapshot(accentColor: Color): LiveBackdropSnapshot {
    val accentArgb = accentColor.hashCode()
    return remember(accentArgb) {
        val w = 360
        val h = 96
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        val r = (accentColor.red * 255f).toInt().coerceIn(0, 255)
        val g = (accentColor.green * 255f).toInt().coerceIn(0, 255)
        val b = (accentColor.blue * 255f).toInt().coerceIn(0, 255)
        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        p.shader = android.graphics.LinearGradient(
            0f, 0f, w.toFloat(), h.toFloat(),
            intArrayOf(
                android.graphics.Color.argb(255, (r * 0.72f).toInt(), (g * 0.72f).toInt(), (b * 0.72f).toInt()),
                android.graphics.Color.rgb(31, 43, 68),
                android.graphics.Color.argb(255, (r * 0.85f).toInt(), (g * 0.85f).toInt(), (b * 0.85f).toInt()),
                android.graphics.Color.rgb(24, 34, 54)
            ),
            null,
            android.graphics.Shader.TileMode.CLAMP
        )
        c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), p)
        // High-contrast vertical luminous bands so rim bending is unmistakable in preview
        p.shader = null
        p.color = android.graphics.Color.argb(110, 255, 255, 255)
        for (x in 24 until w step 48) {
            c.drawRect(x.toFloat(), 0f, (x + 6).toFloat(), h.toFloat(), p)
        }
        LiveBackdropSnapshot(
            bitmap = bmp,
            frameTimestampMs = android.os.SystemClock.elapsedRealtime(),
            downscaleWidthPx = w,
            downscaleHeightPx = h,
            screenWidthPx = w,
            screenHeightPx = h,
            isProjectionSessionActive = true,
            capturedWhileIdle = true,
            isFrozenForOpenPanel = true
        )
    }
}

/**
 * deepika-builds/liquid-glass AGSL shader:
 * - Samples ONLY the captured live background bitmap (never the pill's own foreground/gradient/border).
 * - Confines refraction to the superellipse rim band (~22px), leaving the center sharp/legible.
 * - Fades the lens across short-pill centers so top/bottom rim rings never form a hard seam.
 * - Keeps deepika defaults: iBendScale = -112f, iChroma = 6.0f.
 * - Outputs fully opaque, premultiplied-safe refracted background pixels behind the glass tint layer.
 */
internal const val LIQUID_EDGE_AGSL = """
    uniform shader backgroundTex;
    uniform float2 iResolution;
    uniform float2 iLightPos;
    uniform float iRefractStrength;
    uniform float iBendScale;
    uniform float iChroma;
    uniform float iCornerRadius;

    float sdRoundedBox(float2 p, float2 b, float r) {
        float cr = clamp(r, 1.0, min(b.x, b.y));
        float2 q = abs(p) - b + float2(cr);
        return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - cr;
    }

    half4 main(float2 fragCoord) {
        float2 center = iResolution * 0.5;
        float2 p = fragCoord - center;
        float minHalf = max(min(center.x, center.y), 2.0);
        float2 halfSize = max(center - float2(1.0), float2(2.0));
        float r = clamp(iCornerRadius, 1.0, min(halfSize.x, halfSize.y));

        float dist = sdRoundedBox(p, halfSize, r);
        float rimWidth = clamp(minHalf * 0.22, 28.0, 72.0);
        float t = clamp((dist + rimWidth) / max(rimWidth, 1.0), 0.0, 1.0);
        float lensMask = t * t * (3.0 - 2.0 * t);

        float eps = 1.5;
        float gx = sdRoundedBox(p + float2(eps, 0.0), halfSize, r) - sdRoundedBox(p - float2(eps, 0.0), halfSize, r);
        float gy = sdRoundedBox(p + float2(0.0, eps), halfSize, r) - sdRoundedBox(p - float2(0.0, eps), halfSize, r);
        float2 norm = normalize(float2(gx, gy) + float2(0.0001));

        float bendMagnitude = (-iBendScale / 112.0);
        float refractPx = iRefractStrength * bendMagnitude * lensMask;
        float2 disp = norm * refractPx;

        float chromaScale = clamp(iChroma * 0.008, 0.0, 0.05) * lensMask;
        float2 uvCenter = clamp(fragCoord - disp, float2(0.5), iResolution - float2(0.5));
        float2 uvRed = clamp(fragCoord - disp * (1.0 + chromaScale), float2(0.5), iResolution - float2(0.5));
        float2 uvBlue = clamp(fragCoord - disp * (1.0 - chromaScale), float2(0.5), iResolution - float2(0.5));

        half4 baseCol = backgroundTex.eval(uvCenter);
        half4 redCol = backgroundTex.eval(uvRed);
        half4 blueCol = backgroundTex.eval(uvBlue);
        half3 refracted = half3(redCol.r, baseCol.g, blueCol.b);

        float2 lightDir = normalize(iLightPos - center + float2(0.001));
        float rimDot = clamp(dot(norm, lightDir) * 0.5 + 0.5, 0.0, 1.0);
        float specBand = max(rimWidth * 0.45, 14.0);
        float specular = smoothstep(-specBand, -1.0, dist) * (0.08 + 0.22 * rimDot);

        return half4(clamp(refracted + half3(specular), 0.0, 1.0), 1.0);
    }
"""

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
class ReusableLiquidRefractionPainter {
    private val runtimeShader: RuntimeShader? = runCatching { RuntimeShader(LIQUID_EDGE_AGSL) }.getOrNull()
    private val shaderMatrix = Matrix()
    private var cachedBitmapRef: Any? = null
    private var cachedBitmapShader: BitmapShader? = null
    private var cachedBrush: ShaderBrush? = null
    private var cachedW: Float = -1f
    private var cachedH: Float = -1f
    private var cachedOx: Float = Float.NaN
    private var cachedOy: Float = Float.NaN
    private var cachedRadius: Float = -1f

    fun createBrush(
        snapshot: LiveBackdropSnapshot,
        originInScreenPx: Offset,
        widthPx: Float,
        heightPx: Float,
        localOffsetX: Float = 0f,
        localOffsetY: Float = 0f,
        cornerRadiusPx: Float = minOf(widthPx, heightPx) * 0.25f
    ): ShaderBrush? {
        val shader = runtimeShader ?: return null
        val bmp = snapshot.bitmap ?: return null
        if (bmp.isRecycled || widthPx < 8f || heightPx < 8f) return null

        val ox = originInScreenPx.x + localOffsetX
        val oy = originInScreenPx.y + localOffsetY
        val clampedRadius = cornerRadiusPx.coerceAtLeast(4f)
        val sameBitmap = cachedBitmapRef === bmp && cachedBitmapShader != null
        val existingBrush = cachedBrush
        if (sameBitmap &&
            existingBrush != null &&
            kotlin.math.abs(cachedW - widthPx) < 0.5f &&
            kotlin.math.abs(cachedH - heightPx) < 0.5f &&
            kotlin.math.abs(cachedOx - ox) < 0.5f &&
            kotlin.math.abs(cachedOy - oy) < 0.5f &&
            kotlin.math.abs(cachedRadius - clampedRadius) < 0.5f
        ) {
            return existingBrush
        }

        val bmpShader = if (sameBitmap) {
            cachedBitmapShader!!
        } else {
            BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).also {
                cachedBitmapRef = bmp
                cachedBitmapShader = it
            }
        }

        val scaleX = snapshot.downscaleWidthPx.toFloat() / snapshot.screenWidthPx.coerceAtLeast(1)
        val scaleY = snapshot.downscaleHeightPx.toFloat() / snapshot.screenHeightPx.coerceAtLeast(1)
        shaderMatrix.reset()
        shaderMatrix.setScale(1f / scaleX.coerceAtLeast(0.01f), 1f / scaleY.coerceAtLeast(0.01f))
        shaderMatrix.postTranslate(-ox, -oy)
        bmpShader.setLocalMatrix(shaderMatrix)

        return runCatching {
            shader.setInputShader("backgroundTex", bmpShader)
            shader.setFloatUniform("iResolution", widthPx, heightPx)
            shader.setFloatUniform("iLightPos", widthPx * 0.24f, heightPx * 0.11f)
            // Stronger optical rim refraction (§3-2): 24/18 px, -140f bend, 8.0f chroma
            val refractStrengthPx = if (minOf(widthPx, heightPx) >= 240f) {
                LIQUID_REFRACT_PANEL_PX
            } else {
                LIQUID_REFRACT_PILL_PX
            }
            shader.setFloatUniform("iRefractStrength", refractStrengthPx)
            shader.setFloatUniform("iBendScale", LIQUID_BEND_SCALE)
            shader.setFloatUniform("iChroma", LIQUID_CHROMA)
            shader.setFloatUniform("iCornerRadius", clampedRadius)
            ShaderBrush(shader).also {
                cachedBrush = it
                cachedW = widthPx
                cachedH = heightPx
                cachedOx = ox
                cachedOy = oy
                cachedRadius = clampedRadius
            }
        }.getOrNull()
    }
}

/**
 * Optional API 31+ RenderEffect metaball chain (gaussian soften + alpha threshold)
 * applied STRICTLY to the background-only pill shell layer so companion circles merge/split
 * smoothly while foreground text and icons stay razor sharp (§1).
 */
fun Modifier.metaballParentLayer(enabled: Boolean): Modifier {
    if (!enabled || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return this
    return this.graphicsLayer {
        runCatching {
            val blurEffect = AndroidRenderEffect.createBlurEffect(
                9f,
                9f,
                Shader.TileMode.CLAMP
            )
            val matrix = android.graphics.ColorMatrix(
                floatArrayOf(
                    1f, 0f, 0f, 0f, 0f,
                    0f, 1f, 0f, 0f, 0f,
                    0f, 0f, 1f, 0f, 0f,
                    0f, 0f, 0f, 32f, -3100f
                )
            )
            val thresholdEffect = AndroidRenderEffect.createColorFilterEffect(
                android.graphics.ColorMatrixColorFilter(matrix),
                blurEffect
            )
            renderEffect = thresholdEffect.asComposeRenderEffect()
        }
    }
}

/**
 * Optical Liquid Glass chrome modifier:
 * - PillStyle.LIQUID_GLASS:
 *   1) In overlay windows: when a fresh live MediaProjection backdrop bitmap is available, samples
 *      ONLY the real captured background behind the pill via LIQUID_EDGE_AGSL (iBendScale = -112f).
 *      Zero self-refraction over the pill's own gradient/border/content. When live capture is
 *      declined/locked/stale/FLAG_SECURE, falls back cleanly to blur-only.
 *   2) Inside Activity previews (Settings): uses Kyant LayerBackdrop over the populated preview
 *      background layer (strictly behind the pill).
 * - PillStyle.APPLE_GLASS: strictly blur-only, no bend shader, untouched.
 */
fun Modifier.islandGlassChrome(
    shape: Shape,
    pillStyle: PillStyle,
    glassDensity: Float,
    reduceGlass: Boolean,
    solidFallback: Boolean,
    accentColor: Color,
    isHighlighted: Boolean = false,
    backdrop: LayerBackdrop? = null,
    crossWindowBlurActive: Boolean = false,
    allowDarkBorder: Boolean = true,
    liveBackdrop: LiveBackdropSnapshot? = null,
    isCompactDwell: Boolean = false
): Modifier = composed {
    val effectiveStyle = if (solidFallback) PillStyle.BLACK else pillStyle
    if (effectiveStyle == PillStyle.BLACK) {
        val activeLiveSnapshot = liveBackdrop ?: LocalLiveBackdropSnapshot.current
        val nowElapsed = android.os.SystemClock.elapsedRealtime()
        val snapshotUsable = activeLiveSnapshot != null &&
            if (isCompactDwell) activeLiveSnapshot.isUsableForCompactAt(nowElapsed) else activeLiveSnapshot.isUsableAt(nowElapsed)
        val hasDarkBend = shouldComposeAgslBend(
            pillStyle = pillStyle,
            reduceGlass = reduceGlass,
            solidFallback = solidFallback,
            hasUsableSnapshot = snapshotUsable
        )
        val darkOriginRef = remember { floatArrayOf(0f, 0f) }
        val darkPainter = remember {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) ReusableLiquidRefractionPainter() else null
        }
        val darkBendMod = if (hasDarkBend && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Modifier
                .onGloballyPositioned { coords ->
                    val p = coords.positionInWindow()
                    darkOriginRef[0] = p.x
                    darkOriginRef[1] = p.y
                }
                .drawBehind {
                    val snap = activeLiveSnapshot ?: return@drawBehind
                    val radiusPx = if (shape == CircleShape) {
                        minOf(size.width, size.height) * 0.5f
                    } else {
                        minOf(size.width, size.height) * 0.24f
                    }
                    val brush = darkPainter?.createBrush(
                        snapshot = snap,
                        originInScreenPx = Offset(darkOriginRef[0], darkOriginRef[1]),
                        widthPx = size.width,
                        heightPx = size.height,
                        cornerRadiusPx = radiusPx
                    )
                    if (brush != null) {
                        drawRect(brush = brush)
                    }
                }
        } else {
            Modifier
        }
        // Dark identity: smoked tint over refracted live wallpaper when available, opaque PillBlack otherwise
        val tintAlpha = if (hasDarkBend) DARK_STYLE_BEND_TINT_ALPHA else 1.0f
        val darkSheenBrush = Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to Color.White.copy(alpha = if (hasDarkBend) 0.14f else DARK_STYLE_TOP_SHEEN_ALPHA),
                0.28f to Color.White.copy(alpha = 0.03f),
                1.0f to Color.Transparent
            )
        )
        val base = this
            .clip(shape)
            .then(darkBendMod)
            .background(IslandColors.PillBlack.copy(alpha = tintAlpha))
            .background(darkSheenBrush)
        if (!allowDarkBorder && !isHighlighted) return@composed base
        val darkRimBrush = Brush.verticalGradient(
            colors = if (isHighlighted) {
                listOf(
                    Color.White.copy(alpha = 0.42f),
                    accentColor.copy(alpha = 0.65f),
                    Color.White.copy(alpha = 0.14f)
                )
            } else {
                listOf(
                    Color.White.copy(alpha = if (hasDarkBend) 0.34f else 0.24f),
                    Color.White.copy(alpha = if (hasDarkBend) 0.13f else 0.09f),
                    Color.White.copy(alpha = 0.05f)
                )
            }
        )
        return@composed base.border(if (isHighlighted) 1.4.dp else 0.9.dp, darkRimBrush, shape)
    }

    val density = glassDensity.coerceIn(0f, 1f)
    val isLiquid = effectiveStyle == PillStyle.LIQUID_GLASS
    val activeLiveSnapshot = liveBackdrop ?: LocalLiveBackdropSnapshot.current
    val nowElapsed = android.os.SystemClock.elapsedRealtime()
    val hasLiveBitmap = isLiquid &&
        !reduceGlass &&
        activeLiveSnapshot != null &&
        if (isCompactDwell) activeLiveSnapshot.isUsableForCompactAt(nowElapsed) else activeLiveSnapshot.isUsableAt(nowElapsed)

    val glassBrush = IslandColors.blendGlassBase(
        materialYouColor = accentColor,
        density = density,
        pillStyle = effectiveStyle,
        reduceGlass = reduceGlass
    )
    val borderBrush = IslandColors.liquidBorderBrush(
        useGlass = true,
        isHighlighted = isHighlighted,
        accentColor = accentColor,
        isLiquidStyle = isLiquid
    )

    val kyantBackdropMod = if (backdrop != null && !isLiquid && !reduceGlass && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        Modifier.drawBackdrop(
            backdrop = backdrop,
            shape = { shape },
            effects = {
                backdropBlur(radius = 20.dp.toPx())
            }
        )
    } else {
        Modifier
    }

    // Plain non-snapshot position holder: avoids Compose state write / recomposition storm during morphs & drags (§1-6, §8-2)
    val originRef = remember { floatArrayOf(0f, 0f) }
    val painter = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) ReusableLiquidRefractionPainter() else null
    }

    val positionTrackMod = if (hasLiveBitmap && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        Modifier
            .onGloballyPositioned { coords ->
                val p = coords.positionInWindow()
                originRef[0] = p.x
                originRef[1] = p.y
            }
            .drawBehind {
                val snap = activeLiveSnapshot ?: return@drawBehind
                val radiusPx = if (shape == CircleShape) {
                    minOf(size.width, size.height) * 0.5f
                } else {
                    minOf(size.width, size.height) * 0.24f
                }
                val brush = painter?.createBrush(
                    snapshot = snap,
                    originInScreenPx = Offset(originRef[0], originRef[1]),
                    widthPx = size.width,
                    heightPx = size.height,
                    cornerRadiusPx = radiusPx
                )
                if (brush != null) {
                    drawRect(brush = brush)
                }
            }
    } else {
        Modifier
    }

    this
        .clip(shape)
        .then(kyantBackdropMod)
        .then(positionTrackMod)
        .background(glassBrush)
        .drawWithContent {
            drawContent()
            // Crisper optical specular rim highlight (§8-3)
            val topAlpha = if (isLiquid) 0.68f else 0.36f
            val botAlpha = if (isLiquid) 0.34f else 0.16f
            drawLine(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.Transparent, Color.White.copy(alpha = topAlpha), Color.Transparent)
                ),
                start = Offset(size.width * 0.08f, 1.dp.toPx()),
                end = Offset(size.width * 0.92f, 1.dp.toPx()),
                strokeWidth = (if (isLiquid) 1.25 else 1.0).dp.toPx(),
                cap = StrokeCap.Round
            )
            drawLine(
                brush = Brush.horizontalGradient(
                    colors = listOf(Color.Transparent, Color.White.copy(alpha = botAlpha), Color.Transparent)
                ),
                start = Offset(size.width * 0.14f, size.height - 1.dp.toPx()),
                end = Offset(size.width * 0.86f, size.height - 1.dp.toPx()),
                strokeWidth = 0.9.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
        .border(
            width = when {
                isHighlighted -> 1.5.dp
                isLiquid -> 1.1.dp
                else -> 0.9.dp
            },
            brush = borderBrush,
            shape = shape
        )
}

fun DrawScope.drawLiveMorphBackdrop(
    painter: ReusableLiquidRefractionPainter?,
    snapshot: LiveBackdropSnapshot?,
    originInScreenPx: Offset,
    left: Float,
    widthPx: Float,
    heightPx: Float,
    cornerRadius: CornerRadius
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || painter == null || snapshot == null) return
    if (!snapshot.isUsableAt(android.os.SystemClock.elapsedRealtime())) return
    val brush = painter.createBrush(
        snapshot = snapshot,
        originInScreenPx = originInScreenPx,
        widthPx = widthPx,
        heightPx = heightPx,
        localOffsetX = left,
        localOffsetY = 0f,
        cornerRadiusPx = cornerRadius.x
    ) ?: return
    translate(left = left, top = 0f) {
        drawRoundRect(
            brush = brush,
            topLeft = Offset.Zero,
            size = Size(widthPx, heightPx),
            cornerRadius = cornerRadius
        )
    }
}

@Composable
fun WavyProgressBar(
    progress: Float,
    isActiveWave: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier,
    height: Dp = 18.dp,
    interactive: Boolean = false,
    onSeekFraction: ((Float) -> Unit)? = null
) {
    val clamped = progress.coerceIn(0f, 1f)
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(clamped) }
    var widthPx by remember { mutableFloatStateOf(1f) }

    val displayFraction = if (isDragging) dragFraction else clamped
    val wavePhase = if (isActiveWave) (displayFraction * 6f * PI.toFloat()) else 0f
    val waveAmpDp by animateFloatAsState(
        targetValue = when {
            isDragging && isActiveWave -> 3.0f
            isActiveWave -> 2.4f
            else -> 0f
        },
        animationSpec = MotionTokens.appleDetentPopSpec(),
        label = "wavy_amp"
    )
    val knobRadiusDp by animateFloatAsState(
        targetValue = if (isDragging) 6.5f else if (interactive) 5f else 3.5f,
        animationSpec = MotionTokens.appleTouchCushionSpec(),
        label = "wavy_knob"
    )

    val wavePath = remember { Path() }

    val interactionMod = if (interactive && onSeekFraction != null) {
        Modifier
            .onSizeChanged { widthPx = it.width.toFloat().coerceAtLeast(1f) }
            .pointerInput(onSeekFraction) {
                detectTapGestures { offset ->
                    val frac = (offset.x / widthPx).coerceIn(0f, 1f)
                    onSeekFraction(frac)
                }
            }
            .pointerInput(onSeekFraction) {
                detectDragGestures(
                    onDragStart = { offset ->
                        isDragging = true
                        dragFraction = (offset.x / widthPx).coerceIn(0f, 1f)
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        dragFraction = (change.position.x / widthPx).coerceIn(0f, 1f)
                    },
                    onDragEnd = {
                        onSeekFraction(dragFraction)
                        isDragging = false
                    },
                    onDragCancel = { isDragging = false }
                )
            }
    } else {
        Modifier
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .then(interactionMod)
    ) {
        val cy = size.height / 2f
        val pad = 7.dp.toPx()
        val trackStart = pad
        val trackEnd = (size.width - pad).coerceAtLeast(pad + 1f)
        val knobX = trackStart + (trackEnd - trackStart) * displayFraction

        drawLine(
            color = Color.White.copy(alpha = 0.18f),
            start = Offset(knobX, cy),
            end = Offset(trackEnd, cy),
            strokeWidth = 3.dp.toPx(),
            cap = StrokeCap.Round
        )

        val activeLen = (knobX - trackStart).coerceAtLeast(0f)
        if (activeLen > 2f) {
            val amplitude = waveAmpDp.dp.toPx()
            if (amplitude > 0.1f) {
                wavePath.reset()
                val wavelengthPx = 18.dp.toPx()
                val step = 4f
                var x = trackStart
                var first = true
                while (x <= knobX) {
                    val norm = (x - trackStart) / wavelengthPx
                    val y = cy + sin(norm * (2f * PI.toFloat()) - wavePhase) * amplitude
                    if (first) {
                        wavePath.moveTo(x, y)
                        first = false
                    } else {
                        wavePath.lineTo(x, y)
                    }
                    x += step
                }
                val endY = cy + sin(((knobX - trackStart) / wavelengthPx) * (2f * PI.toFloat()) - wavePhase) * amplitude
                wavePath.lineTo(knobX, endY)
                drawPath(
                    path = wavePath,
                    color = accentColor,
                    style = Stroke(width = if (isDragging) 4.dp.toPx() else 3.2.dp.toPx(), cap = StrokeCap.Round)
                )
            } else {
                drawLine(
                    color = accentColor,
                    start = Offset(trackStart, cy),
                    end = Offset(knobX, cy),
                    strokeWidth = if (isDragging) 4.dp.toPx() else 3.2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }

        if (isDragging) {
            drawCircle(
                color = accentColor.copy(alpha = 0.28f),
                radius = 11.dp.toPx(),
                center = Offset(knobX, cy)
            )
        }
        drawCircle(
            color = Color.White,
            radius = knobRadiusDp.dp.toPx(),
            center = Offset(knobX, cy)
        )
    }
}
