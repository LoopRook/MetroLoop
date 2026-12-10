/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): the Kinetic colours, the full-screen backdrop and the rotating artwork disc (T27).
 * Re-implemented from recorded parameters; no Obsidian source copied. The colours come from MetroLoop's own mesh colour
 * extraction (the Live Background's), so the artwork is decoded once for both.
 */

@file:Suppress("FunctionName")

package com.metrolist.shared.ui.metroloop.lyrics.kinetic

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.EaseIn
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import coil3.compose.LocalPlatformContext
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.size.Precision
import com.metrolist.shared.ui.metroloop.background.MeshPaletteCache
import com.metrolist.shared.ui.metroloop.background.extractMeshPalette
import com.metrolist.shared.ui.metroloop.lyrics.LyricsBackdrop
import com.metrolist.shared.ui.metroloop.lyrics.core.LyricsMotionTokens
import com.metrolist.shared.ui.metroloop.lyrics.kineticBackdropAlpha
import com.metrolist.shared.ui.metroloop.lyrics.kineticWashCentreFraction
import kotlin.math.roundToInt

/** The near-black the Kinetic style draws on, as recorded. */
internal val KineticBackdropBase = Color(0xFF050507)

/** The five Kinetic colours as states that ease over 720 ms when the artwork changes (they snap with reduced motion). */
@Stable
internal class KineticPaletteState(
    accent: State<Color>,
    onAccent: State<Color>,
    secondaryGlow: State<Color>,
    outlineStroke: State<Color>,
    backdropTint: State<Color>,
) {
    val accent by accent
    val onAccent by onAccent
    val secondaryGlow by secondaryGlow
    val outlineStroke by outlineStroke
    val backdropTint by backdropTint
}

/**
 * The Kinetic palette of [artworkUrl]: read from the mesh colour cache, or extracted off the main thread (the same 128 px decode the
 * Live Background uses, then cached for both). Before the colours arrive, and when the artwork cannot be read, the default palette.
 */
@Composable
internal fun rememberKineticPalette(
    artworkUrl: String?,
    reducedMotion: Boolean,
): KineticPaletteState {
    val context = LocalPlatformContext.current
    var target by remember { mutableStateOf(KineticPaletteResolver.resolve(MeshPaletteCache[artworkUrl])) }
    LaunchedEffect(artworkUrl) {
        val url = artworkUrl ?: return@LaunchedEffect
        val mesh = MeshPaletteCache[url] ?: extractMeshPalette(context, url)?.also { MeshPaletteCache[url] = it }
        // A failed read keeps the colours on screen.
        if (mesh != null) target = KineticPaletteResolver.resolve(mesh)
    }
    val spec = if (reducedMotion) snap() else tween<Color>(KineticPaletteResolver.COLOR_ANIM_MS)
    val accent = animateColorAsState(target.accent, spec, label = "kineticAccent")
    val onAccent = animateColorAsState(target.onAccent, spec, label = "kineticOnAccent")
    val glow = animateColorAsState(target.secondaryGlow, spec, label = "kineticGlow")
    val outline = animateColorAsState(target.outlineStroke, spec, label = "kineticOutline")
    val tint = animateColorAsState(target.backdropTint, spec, label = "kineticTint")
    return remember { KineticPaletteState(accent, onAccent, glow, outline, tint) }
}

/**
 * The Kinetic style's own backdrop, drawn by the player full window behind the controls in place of the Live Background mesh and the
 * lyrics contrast scrim while Kinetic draws with the lyrics open (T31, `MetroLoopLyricsBackdropLayer`). As recorded: opaque
 * near-black, and a wash of the artwork's tint (0.5) into the accent (0.14) and out to nothing, 0.52 x the longer side in radius,
 * centred on the disc (each axis kept within 15%..85% of the window); over it the dark edges behind the status and navigation bars.
 * The whole layer follows the open progress, fully drawn at 48% of it. It must cover the whole window.
 */
@Composable
internal fun KineticLyricsBackdrop(
    artworkUrl: String?,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
    openProgress: () -> Float = { 1f },
) {
    val palette = rememberKineticPalette(artworkUrl, reducedMotion)
    val density = LocalDensity.current
    val window = LocalWindowInfo.current.containerSize
    val windowWidthDp = window.width / density.density
    val windowHeightDp = window.height / density.density
    val statusTopDp = WindowInsets.statusBars.getTop(density) / density.density
    val navBottomDp = WindowInsets.navigationBars.getBottom(density) / density.density
    val metrics =
        remember(windowWidthDp, windowHeightDp, statusTopDp, navBottomDp) {
            resolveKineticMetrics(windowWidthDp, windowHeightDp, statusTopDp, navBottomDp)
        }
    // The stage publishes where it put the disc; before it has, the recorded anchor (the same point while it is not clamped).
    val centreYDp = LyricsBackdrop.kineticDiscCenterYDp ?: kineticAnchorYDp(metrics, windowHeightDp)
    val centreX = kineticWashCentreFraction(windowWidthDp / 2f, windowWidthDp)
    val centreY = kineticWashCentreFraction(centreYDp, windowHeightDp)
    val shadows = kineticEdgeShadows(statusTopDp, navBottomDp, metrics.topClearanceDp, metrics.bottomClearanceDp)
    Box(
        modifier
            .fillMaxSize()
            .graphicsLayer { alpha = kineticBackdropAlpha(openProgress()) }
            .drawWithCache {
                val wash =
                    Brush.radialGradient(
                        colors =
                            listOf(
                                palette.backdropTint.copy(alpha = KineticViewSpec.WASH_TINT_ALPHA),
                                palette.accent.copy(alpha = KineticViewSpec.WASH_ACCENT_ALPHA),
                                Color.Transparent,
                            ),
                        center = Offset(size.width * centreX, size.height * centreY),
                        radius = maxOf(size.width, size.height) * KineticViewSpec.WASH_RADIUS,
                    )
                val topPx = shadows.topHeightDp * density.density
                val bottomPx = shadows.bottomHeightDp * density.density
                val top =
                    Brush.verticalGradient(
                        0f to Color.Black,
                        shadows.topSolidEnd to Color.Black,
                        shadows.topSoftEnd to Color.Black.copy(alpha = KineticViewSpec.EDGE_SHADOW_SOFT_ALPHA),
                        1f to Color.Transparent,
                        startY = 0f,
                        endY = topPx,
                    )
                val bottom =
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        shadows.bottomSoftStart to Color.Black.copy(alpha = KineticViewSpec.EDGE_SHADOW_SOFT_ALPHA),
                        shadows.bottomSolidStart to Color.Black,
                        1f to Color.Black,
                        startY = size.height - bottomPx,
                        endY = size.height,
                    )
                onDrawBehind {
                    drawRect(KineticBackdropBase)
                    drawRect(wash)
                    drawRect(top, size = Size(size.width, topPx))
                    drawRect(bottom, topLeft = Offset(0f, size.height - bottomPx), size = Size(size.width, bottomPx))
                }
            },
    )
}

/**
 * The rotating artwork disc and its halo, centred at ([centerXPx], [centerYPx]) of this box. The disc is laid out once at
 * [maxDiameterPx] and scaled to [diameterPx] in the layer, so a size change never rebuilds the mask or re-measures. While [rotating]
 * it turns 12 degrees a second (a frame step never counts for more than 0.1 s); the angle is read in the draw phase only.
 *
 * As recorded: the halo is a box 1.24 x the disc, accent (0.28) into the secondary glow (0.16) and out to nothing; the art is scaled
 * 1.04, blurred 8 dp where native blur is on, and covered by a tint wash (tint 0.4, tint 0.28, black 0.14); the soft mask keeps it
 * opaque to 62% of the radius, 46% at 86%, gone at the rim. On a track change the old disc shrinks and fades while the new one grows
 * in, over 720 ms.
 */
@Composable
internal fun KineticArtworkDisc(
    artworkUrl: String?,
    palette: KineticPaletteState,
    centerXPx: Float,
    centerYPx: Float,
    diameterPx: Float,
    maxDiameterPx: Float,
    rotating: Boolean,
    reducedMotion: Boolean,
    blurOn: Boolean,
    modifier: Modifier = Modifier,
) {
    val diameter by animateFloatAsState(
        diameterPx,
        if (reducedMotion) snap() else tween(LyricsMotionTokens.KINETIC_SETTLE_MS, easing = LyricsMotionTokens.KineticScrollEasing),
        label = "kineticDisc",
    )
    val angle = remember { mutableFloatStateOf(0f) }
    val spin by rememberUpdatedState(rotating && !reducedMotion)
    LaunchedEffect(spin) {
        if (!spin) return@LaunchedEffect
        var last = 0L
        while (true) {
            withFrameNanos { now ->
                if (last != 0L) {
                    angle.floatValue = (angle.floatValue + kineticDiscStepDegrees((now - last) / 1_000_000_000f)) % 360f
                }
                last = now
            }
        }
    }

    // Track change: the outgoing art and a 0..1 morph.
    var shown by remember { mutableStateOf(artworkUrl) }
    var previous by remember { mutableStateOf<String?>(null) }
    val morph = remember { Animatable(1f) }
    LaunchedEffect(artworkUrl) {
        if (artworkUrl == shown) return@LaunchedEffect
        previous = shown
        shown = artworkUrl
        if (reducedMotion || previous == null) {
            morph.snapTo(1f)
        } else {
            morph.snapTo(0f)
            morph.animateTo(1f, tween(KineticViewSpec.MORPH_MS, easing = LyricsMotionTokens.KineticScrollEasing))
        }
        previous = null
    }

    val sizePx = maxDiameterPx.roundToInt().coerceAtLeast(1)
    val current = rememberDiscPainter(shown, sizePx)
    val outgoing = rememberDiscPainter(previous, sizePx)

    Box(
        modifier
            .fillMaxSize()
            .drawWithCache {
                // Halo: rebuilt only when the colours change (the 720 ms palette ease), never per frame otherwise.
                val radius = maxDiameterPx * KineticViewSpec.HALO_SIZE_FACTOR / 2f
                val halo =
                    Brush.radialGradient(
                        colors =
                            listOf(
                                palette.accent.copy(alpha = KineticViewSpec.HALO_ACCENT_ALPHA),
                                palette.secondaryGlow.copy(alpha = KineticViewSpec.HALO_GLOW_ALPHA),
                                Color.Transparent,
                            ),
                        center = Offset(centerXPx, centerYPx),
                        radius = radius,
                    )
                onDrawBehind {
                    val s = if (maxDiameterPx > 0f) diameter / maxDiameterPx else 0f
                    // The halo follows the disc's size through the scale of its radius.
                    scale(s, Offset(centerXPx, centerYPx)) { drawRect(halo) }
                }
            },
    ) {
        if (previous != null && outgoing != null) {
            DiscLayer(
                outgoing,
                palette,
                centerXPx,
                centerYPx,
                maxDiameterPx,
                blurOn,
                { diameter },
                { angle.floatValue },
                scale = { 1f - EaseIn.transform(kineticMorphOutPhase(morph.value)) },
                alpha = { kineticMorphOutAlpha(morph.value) },
            )
        }
        DiscLayer(
            current,
            palette,
            centerXPx,
            centerYPx,
            maxDiameterPx,
            blurOn,
            { diameter },
            { angle.floatValue },
            scale = { if (morph.value >= 1f) 1f else FastOutSlowInEasing.transform(kineticMorphInProgress(morph.value)) },
            alpha = { if (morph.value >= 1f) 1f else kineticMorphInAlpha(morph.value) },
        )
    }
}

@Composable
private fun rememberDiscPainter(
    url: String?,
    sizePx: Int,
): Painter? {
    if (url == null) return null
    val context = LocalPlatformContext.current
    val request =
        remember(url, context, sizePx) {
            ImageRequest
                .Builder(context)
                .data(url)
                .size(sizePx, sizePx)
                .precision(Precision.INEXACT)
                .build()
        }
    return rememberAsyncImagePainter(model = request, filterQuality = FilterQuality.High)
}

@Composable
private fun DiscLayer(
    painter: Painter?,
    palette: KineticPaletteState,
    centerXPx: Float,
    centerYPx: Float,
    maxDiameterPx: Float,
    blurOn: Boolean,
    diameter: () -> Float,
    angle: () -> Float,
    scale: () -> Float,
    alpha: () -> Float,
) {
    val density = LocalDensity.current
    val radius = maxDiameterPx / 2f
    val blur = remember(blurOn, density) { if (blurOn) BlurEffect(blurPx(density), blurPx(density), TileMode.Decal) else null }
    Box(
        Modifier
            .offset { IntOffset((centerXPx - radius).roundToInt(), (centerYPx - radius).roundToInt()) }
            .size(with(density) { maxDiameterPx.toDp() })
            .graphicsLayer {
                // Offscreen (the disc's own size), so the soft mask (DstIn) cuts only the disc.
                compositingStrategy = CompositingStrategy.Offscreen
                val s = (if (maxDiameterPx > 0f) diameter() / maxDiameterPx else 0f) * scale()
                scaleX = s
                scaleY = s
                this.alpha = alpha()
            }.drawWithCache {
                val center = Offset(size.width / 2f, size.height / 2f)
                val tint =
                    Brush.radialGradient(
                        colors =
                            listOf(
                                palette.backdropTint.copy(alpha = KineticViewSpec.DISC_TINT_INNER),
                                palette.backdropTint.copy(alpha = KineticViewSpec.DISC_TINT_MIDDLE),
                                Color.Black.copy(alpha = KineticViewSpec.DISC_SHADE_OUTER),
                            ),
                        center = center,
                        radius = size.minDimension / 2f,
                    )
                val mask =
                    Brush.radialGradient(
                        0f to Color.Black,
                        0.62f to Color.Black,
                        0.86f to Color.Black.copy(alpha = 0.46f),
                        1f to Color.Transparent,
                        center = center,
                        radius = size.minDimension / 2f,
                    )
                onDrawWithContent {
                    if (size.minDimension <= 0f) return@onDrawWithContent
                    drawContent()
                    drawRect(tint)
                    drawRect(mask, blendMode = BlendMode.DstIn)
                }
            },
    ) {
        if (painter != null) {
            // The art turns and is blurred in its own layer; the blur is cached with the layer, the turn is a layer property.
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        rotationZ = angle()
                        scaleX = KineticViewSpec.DISC_ART_SCALE
                        scaleY = KineticViewSpec.DISC_ART_SCALE
                        renderEffect = blur
                    }.drawBehind { with(painter) { draw(size) } },
            )
        }
    }
}

private fun blurPx(density: androidx.compose.ui.unit.Density): Float = with(density) { KineticViewSpec.DISC_BLUR_DP.dp.toPx() }
