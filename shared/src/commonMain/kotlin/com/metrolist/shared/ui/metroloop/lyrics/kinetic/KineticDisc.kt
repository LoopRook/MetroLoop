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
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import coil3.compose.LocalPlatformContext
import coil3.compose.rememberAsyncImagePainter
import coil3.request.ImageRequest
import coil3.size.Precision
import com.metrolist.shared.ui.metroloop.background.MeshPaletteCache
import com.metrolist.shared.ui.metroloop.background.extractMeshPalette
import com.metrolist.shared.ui.metroloop.lyrics.core.LyricsMotionTokens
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
 * The Kinetic style's own backdrop, for the player to draw full screen behind the controls in place of the Live Background mesh and
 * the lyrics contrast scrim, while [com.metrolist.shared.ui.metroloop.lyrics.lyricsOwnsBackdropNow] is true and Kinetic is the style
 * (T31 wires it). Opaque near-black with a soft wash of the artwork's own hue around where the disc sits.
 */
@Composable
internal fun KineticLyricsBackdrop(
    artworkUrl: String?,
    reducedMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    val palette = rememberKineticPalette(artworkUrl, reducedMotion)
    Box(
        modifier
            .fillMaxSize()
            .drawWithCache {
                val tint = palette.backdropTint
                val wash =
                    Brush.radialGradient(
                        colors = listOf(tint, tint.copy(alpha = 0.55f), Color.Transparent),
                        center = Offset(size.width / 2f, size.height * BACKDROP_WASH_CENTER_Y),
                        radius = maxOf(size.width, size.height) * BACKDROP_WASH_RADIUS,
                    )
                onDrawBehind {
                    drawRect(KineticBackdropBase)
                    drawRect(wash)
                }
            },
    )
}

private const val BACKDROP_WASH_CENTER_Y = 0.4f
private const val BACKDROP_WASH_RADIUS = 0.75f

/**
 * The rotating artwork disc and its halo, centred at ([centerXPx], [centerYPx]) of this box. The disc is laid out once at
 * [maxDiameterPx] and scaled to [diameterPx] in the layer, so a size change never rebuilds the mask or re-measures. It rotates at
 * 12 degrees a second while [rotating]; the angle is read in the draw phase only.
 *
 * The artwork is loaded at [KineticViewSpec.DISC_ARTWORK_PX] and scaled up with filtering, which softens it like a blur without a
 * per-frame blur pass.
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
                    angle.floatValue = (angle.floatValue + (now - last) / 1_000_000_000f * KineticViewSpec.DISC_DEGREES_PER_SECOND) % 360f
                }
                last = now
            }
        }
    }

    val context = LocalPlatformContext.current
    val request =
        remember(artworkUrl, context) {
            ImageRequest
                .Builder(context)
                .data(artworkUrl)
                .size(KineticViewSpec.DISC_ARTWORK_PX, KineticViewSpec.DISC_ARTWORK_PX)
                .precision(Precision.INEXACT)
                .build()
        }
    val painter = rememberAsyncImagePainter(model = request, filterQuality = FilterQuality.High)

    Box(
        modifier
            .fillMaxSize()
            .drawWithCache {
                // Halo: rebuilt only when the glow colour changes (the 720 ms palette ease), never per frame otherwise.
                val glow = palette.secondaryGlow
                val radius = maxDiameterPx / 2f * KineticViewSpec.HALO_RADIUS_FACTOR
                val halo =
                    Brush.radialGradient(
                        colors = listOf(glow.copy(alpha = KineticViewSpec.HALO_ALPHA), glow.copy(alpha = 0.18f), Color.Transparent),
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
        DiscLayer(painter, centerXPx, centerYPx, maxDiameterPx, { diameter }, { angle.floatValue })
    }
}

@Composable
private fun DiscLayer(
    painter: Painter,
    centerXPx: Float,
    centerYPx: Float,
    maxDiameterPx: Float,
    diameter: () -> Float,
    angle: () -> Float,
) {
    val density = LocalDensity.current
    val radius = maxDiameterPx / 2f
    Box(
        Modifier
            .offset { IntOffset((centerXPx - radius).roundToInt(), (centerYPx - radius).roundToInt()) }
            .size(with(density) { maxDiameterPx.toDp() })
            .graphicsLayer {
                // Offscreen (the disc's own size), so the soft mask (DstIn) cuts only the disc. Scale and rotation are layer
                // properties: turning the disc never redraws its content.
                compositingStrategy = CompositingStrategy.Offscreen
                val s = if (maxDiameterPx > 0f) diameter() / maxDiameterPx else 0f
                scaleX = s
                scaleY = s
                rotationZ = angle()
            }.drawWithCache {
                // Soft edge: opaque to 62% of the radius, 46% at 86%, gone at the rim.
                val mask =
                    Brush.radialGradient(
                        0f to Color.Black,
                        0.62f to Color.Black,
                        0.86f to Color.Black.copy(alpha = 0.46f),
                        1f to Color.Transparent,
                        center = Offset(size.width / 2f, size.height / 2f),
                        radius = size.minDimension / 2f,
                    )
                onDrawBehind {
                    if (size.minDimension <= 0f) return@onDrawBehind
                    drawRect(KineticBackdropBase)
                    with(painter) { draw(size, alpha = DISC_ART_ALPHA) }
                    drawRect(mask, blendMode = BlendMode.DstIn)
                }
            },
    )
}

private const val DISC_ART_ALPHA = 0.85f
