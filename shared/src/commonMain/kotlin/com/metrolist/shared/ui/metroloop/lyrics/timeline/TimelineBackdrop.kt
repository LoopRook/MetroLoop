/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): the Timeline style's own backdrop and its colours. The original backdrop was not
 * recovered, so this is a new design: the artwork blurred under two dark washes and two soft accent glows. Colours come from
 * the Live Background's artwork palette (MeshPaletteCache) through TimelinePaletteResolver; no Obsidian source copied.
 */

@file:Suppress("FunctionName")

package com.metrolist.shared.ui.metroloop.lyrics.timeline

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import coil3.compose.LocalPlatformContext
import com.metrolist.shared.settings.MetroLoopLyricsStyle
import com.metrolist.shared.ui.components.BlurredArtworkBackground
import com.metrolist.shared.ui.metroloop.background.MeshPalette
import com.metrolist.shared.ui.metroloop.background.MeshPaletteCache
import com.metrolist.shared.ui.metroloop.background.extractMeshPalette
import com.metrolist.shared.ui.metroloop.motionEnabled
import com.metrolist.shared.ui.theme.rememberReducedMotion

/** The Timeline palette of the artwork's Live Background colours, or the default palette while there are none. */
internal fun timelinePaletteOf(mesh: MeshPalette?): TimelinePalette =
    if (mesh ==
        null
    ) {
        TimelinePaletteResolver.Default
    } else {
        TimelinePaletteResolver.fromMeshColors(listOf(mesh.c1, mesh.c2, mesh.c3, mesh.c4))
    }

/**
 * Two palettes and the progress between them. Every colour is blended on read, so a palette change animates without making
 * a palette object per frame. [progress] is a state, so a draw that reads a colour redraws while it moves.
 */
@Stable
internal class TimelinePaletteBlend(
    initial: TimelinePalette,
) {
    var from: TimelinePalette by mutableStateOf(initial)
        private set
    var to: TimelinePalette by mutableStateOf(initial)
        private set
    val progress = Animatable(1f)

    private val t: Float get() = progress.value

    fun phraseColor(index: Int): Color = lerp(from.phraseColor(index), to.phraseColor(index), t)

    val nodeRing: Color get() = lerp(from.nodeRing, to.nodeRing, t)
    val nodeCore: Color get() = lerp(from.nodeCore, to.nodeCore, t)
    val haloGlow: Color get() = lerp(from.haloGlow, to.haloGlow, t)
    val washTop: Color get() = lerp(from.ambientWashTop, to.ambientWashTop, t)
    val washBottom: Color get() = lerp(from.ambientWashBottom, to.ambientWashBottom, t)
    val accentStart: Color get() = lerp(from.accentStart, to.accentStart, t)
    val accentEnd: Color get() = lerp(from.accentEnd, to.accentEnd, t)

    /** Starts a move to [target] from the colours on screen now. */
    suspend fun retarget(
        target: TimelinePalette,
        animate: Boolean,
    ) {
        if (target == to) return
        from =
            TimelinePalette(
                accentStart = accentStart,
                accentEnd = accentEnd,
                accentTertiary = lerp(from.accentTertiary, to.accentTertiary, t),
                nodeRing = nodeRing,
                nodeCore = nodeCore,
                haloGlow = haloGlow,
                ambientWashTop = washTop,
                ambientWashBottom = washBottom,
            )
        to = target
        if (animate) {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(TimelinePaletteResolver.ANIMATION_MS, easing = FastOutSlowInEasing))
        } else {
            progress.snapTo(1f)
        }
    }
}

/**
 * The Timeline colours for [artworkUrl], from the same per-URL palette cache the Live Background fills (extracted here when
 * it is missing). A new artwork fades over 720 ms; with reduced motion or a zero animation scale it snaps. A failed extraction
 * keeps the colours on screen.
 */
@Composable
internal fun rememberTimelinePalette(artworkUrl: String?): TimelinePaletteBlend {
    val context = LocalPlatformContext.current
    val scale = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    val motionOn = motionEnabled(scale, rememberReducedMotion())
    val blend = remember { TimelinePaletteBlend(timelinePaletteOf(MeshPaletteCache[artworkUrl])) }
    LaunchedEffect(artworkUrl, motionOn) {
        val mesh =
            if (artworkUrl == null) {
                null
            } else {
                MeshPaletteCache[artworkUrl] ?: extractMeshPalette(context, artworkUrl)?.also { MeshPaletteCache[artworkUrl] = it }
                    ?: return@LaunchedEffect
            }
        blend.retarget(timelinePaletteOf(mesh), animate = motionOn)
    }
    return blend
}

/**
 * Which fork lyrics style wants to draw its own backdrop behind the player right now, or null. The style's view sets it while
 * it draws and the lyrics are open ([request], released when the view leaves), and the player's Live Background helper
 * ([MetroLoopLyricsBackdropSwap]) reads it. A snapshot state, so the backdrop follows without any other wiring.
 */
internal object LyricsBackdropSignal {
    var style: MetroLoopLyricsStyle? by mutableStateOf(null)
        private set
    private var owners = 0

    fun request(owner: MetroLoopLyricsStyle) {
        owners++
        style = owner
    }

    fun release() {
        owners = (owners - 1).coerceAtLeast(0)
        if (owners == 0) style = null
    }
}

private const val BACKDROP_FADE_MS = 400

/**
 * The Live Background slot of the player (MetroLoopScene.background): draws [mesh], or, while a lyrics style that owns its
 * backdrop is drawing ([LyricsBackdropSignal]), that style's backdrop instead, with a 400 ms crossfade (a snap with reduced
 * motion). While the style's backdrop fully covers it the mesh is not composed at all, so it costs nothing.
 */
@Composable
internal fun MetroLoopLyricsBackdropSwap(
    artworkUrl: String?,
    mesh: @Composable () -> Unit,
) {
    val requested = LyricsBackdropSignal.style == MetroLoopLyricsStyle.TIMELINE
    val scale = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    val motionOn = motionEnabled(scale, rememberReducedMotion())
    val cover = remember { Animatable(if (requested) 1f else 0f) }
    LaunchedEffect(requested, motionOn) {
        val target = if (requested) 1f else 0f
        if (motionOn) cover.animateTo(target, tween(BACKDROP_FADE_MS, easing = FastOutSlowInEasing)) else cover.snapTo(target)
    }
    val shown = cover.value
    if (shown < 1f) mesh()
    if (shown > 0f) {
        TimelineBackdrop(
            artworkUrl = artworkUrl,
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = cover.value },
        )
    }
}

/**
 * The Timeline backdrop, opaque and full size: a dark wash in the artwork's colours, the artwork itself blurred and faint on
 * top, and two soft accent glows. Static: it only redraws while its palette fades to a new song.
 */
@Composable
internal fun TimelineBackdrop(
    artworkUrl: String?,
    modifier: Modifier = Modifier,
) {
    val palette = rememberTimelinePalette(artworkUrl)
    val blurPx = with(LocalDensity.current) { BACKDROP_BLUR_DP.dp.toPx() }
    Box(
        modifier.drawBehind {
            drawRect(
                Brush.verticalGradient(
                    0f to palette.washTop,
                    1f to palette.washBottom,
                ),
            )
        },
    ) {
        if (artworkUrl != null) {
            BlurredArtworkBackground(
                url = artworkUrl,
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = BACKDROP_ART_ALPHA },
                blurRadiusPx = blurPx,
            )
        }
        Box(
            Modifier.fillMaxSize().drawWithCache {
                val radius = size.maxDimension * 0.7f
                val topLeft = Offset(size.width * 0.12f, size.height * 0.18f)
                val bottomRight = Offset(size.width * 0.9f, size.height * 0.82f)
                val start = palette.accentStart
                val end = palette.accentEnd
                val top = palette.washTop
                val bottom = palette.washBottom
                val glowA = Brush.radialGradient(listOf(start.copy(alpha = GLOW_ALPHA), Color.Transparent), topLeft, radius)
                val glowB = Brush.radialGradient(listOf(end.copy(alpha = GLOW_ALPHA * 0.8f), Color.Transparent), bottomRight, radius)
                val veil =
                    Brush.verticalGradient(
                        0f to top.copy(alpha = 0.55f),
                        0.45f to Color.Transparent,
                        1f to bottom.copy(alpha = 0.8f),
                    )
                onDrawBehind {
                    drawRect(veil)
                    drawRect(glowA)
                    drawRect(glowB)
                }
            },
        )
    }
}

private const val BACKDROP_BLUR_DP = 38f
private const val BACKDROP_ART_ALPHA = 0.3f
private const val GLOW_ALPHA = 0.16f
