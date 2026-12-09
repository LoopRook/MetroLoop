/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): Live Background (a four colour mesh that drifts behind the
 * player). Re-implemented from recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.background

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import coil3.compose.LocalPlatformContext
import com.metrolist.shared.ui.metroloop.motionEnabled
import com.metrolist.shared.ui.theme.rememberReducedMotion
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

/** Colour retarget easing, recovered from Obsidian's `AnimatedMeshBackground`: CubicBezier(0.35, 0, 0.25, 1). */
private val MeshColorEasing = CubicBezierEasing(0.35f, 0f, 0.25f, 1f)

/**
 * The Live Background: a full-size, opaque, slowly drifting blend of four colours taken from the artwork.
 *
 * Nothing here recomposes per frame. The mesh clock and the colour blend are read in the draw lambda only,
 * and the draw lambda reuses preallocated arrays. The colours come from [extractMeshPalette], off the main
 * thread and cached per URL.
 *
 * @param artworkUrl the current song's artwork. A new palette starts a 1400 ms colour tween from whatever is on
 * screen; the first one is shown at once when it is already cached, otherwise it tweens in from grey.
 * @param nextArtworkUrl the incoming song's artwork during a crossfade, else null.
 * @param crossfadeProgress crossfade progress 0..1, read outside composition. The mesh keeps the outgoing
 * colours until it passes [MESH_CROSSFADE_SWITCH].
 * @param playing true while music plays. The clock runs only while playing or while the sheet is moving.
 * @param visible false freezes the clock (player hidden or covered by the queue).
 * @param occluded true while an opaque video cover hides the background; freezes the clock.
 * @param sheetProgress the bottom sheet expansion 0..1, read outside composition; a value strictly
 * between collapsed and expanded counts as "moving" so a drag keeps the mesh alive while paused.
 *
 * With reduced motion or a zero animation scale the clock never runs and colour changes snap.
 */
@Composable
internal fun MetroLoopMeshBackground(
    artworkUrl: String?,
    nextArtworkUrl: String?,
    crossfadeProgress: () -> Float,
    playing: Boolean,
    visible: Boolean,
    occluded: Boolean,
    sheetProgress: () -> Float,
    modifier: Modifier = Modifier,
) {
    val shader = rememberMetroLoopMeshShader()
    val scaleFactor = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    val motionOn = motionEnabled(scaleFactor, rememberReducedMotion())
    val state = remember { MeshState(MeshPaletteCache[artworkUrl] ?: MonoMeshPalette) }
    val context = LocalPlatformContext.current

    val currentMotionOn by rememberUpdatedState(motionOn)
    val currentArtworkUrl by rememberUpdatedState(artworkUrl)
    val currentNextUrl by rememberUpdatedState(nextArtworkUrl)
    val currentCrossfade by rememberUpdatedState(crossfadeProgress)
    LaunchedEffect(Unit) {
        snapshotFlow { resolveMeshArtworkUrl(currentArtworkUrl, currentNextUrl, currentCrossfade()) }
            .distinctUntilChanged()
            .collectLatest { url ->
                val palette =
                    if (url == null) {
                        MonoMeshPalette
                    } else {
                        MeshPaletteCache[url] ?: extractMeshPalette(context, url)?.also { MeshPaletteCache[url] = it }
                    }
                // A failed extraction keeps the colours on screen.
                if (palette == null || state.targetApplied == palette) return@collectLatest
                state.retarget(palette)
                if (currentMotionOn) {
                    state.blend.snapTo(0f)
                    state.blend.animateTo(1f, tween(MESH_COLOR_TWEEN_MS, easing = MeshColorEasing))
                } else {
                    state.blend.snapTo(1f)
                }
            }
    }

    val currentVisible by rememberUpdatedState(visible)
    val currentOccluded by rememberUpdatedState(occluded)
    val currentPlaying by rememberUpdatedState(playing)
    val currentSheetProgress by rememberUpdatedState(sheetProgress)
    LaunchedEffect(Unit) {
        snapshotFlow {
            shouldAnimateMeshBackground(
                live = true, // This composable only exists while Live Background is on.
                reducedMotion = !currentMotionOn,
                playerVisible = currentVisible,
                occluded = currentOccluded,
                playing = currentPlaying,
                sheetProgress = currentSheetProgress(),
            )
        }.distinctUntilChanged()
            .collectLatest { running ->
                if (!running) return@collectLatest
                var last = 0L
                while (true) {
                    withFrameNanos { now ->
                        if (last != 0L) state.time.floatValue += meshTimeStepSeconds(now - last)
                        last = now
                    }
                }
            }
    }

    Canvas(modifier.fillMaxSize()) {
        blendMeshComponents(state.from, state.to, state.blend.value, state.current, 1f - MESH_SCRIM_ALPHA)
        val t = state.time.floatValue
        if (shader != null) {
            meshShaderPoints(t, state.points)
            shader.draw(this, t, state.points, state.current)
        } else {
            state.drawFallback(this, t)
        }
    }
}

/** Everything the draw lambda touches, allocated once per composition. */
private class MeshState(
    initial: MeshPalette,
) {
    val from = FloatArray(MESH_SLOT_COUNT * 3)
    val to = FloatArray(MESH_SLOT_COUNT * 3)
    val current = FloatArray(MESH_SLOT_COUNT * 3)
    val points = FloatArray(8)
    val time = mutableFloatStateOf(0f)
    val blend = Animatable(1f)
    var targetApplied: MeshPalette = initial
        private set

    private val fallbackKey = FloatArray(MESH_SLOT_COUNT * 3)
    private val fallbackTints = arrayOfNulls<ColorFilter>(MESH_FALLBACK_CIRCLES)
    private var fallbackBrush: Brush? = null
    private var fallbackRadius = -1f

    init {
        initial.writeTo(from)
        initial.writeTo(to)
        initial.writeTo(current)
    }

    /** Starts the next blend from the colours on screen right now (before the scrim, which is applied at draw). */
    fun retarget(next: MeshPalette) {
        blendMeshComponents(from, to, blend.value, current)
        current.copyInto(from)
        next.writeTo(to)
        targetApplied = next
    }

    /**
     * Compose-only look for API < 33 and desktop: the fourth colour with three drifting soft circles. One white
     * gradient is built per radius and tinted per colour, so a colour tween only swaps three small filters.
     */
    fun drawFallback(
        scope: DrawScope,
        t: Float,
    ) = with(scope) {
        val radius = meshFallbackRadius(size.width, size.height)
        if (radius != fallbackRadius) {
            fallbackBrush =
                Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = MESH_FALLBACK_CENTER_ALPHA), Color.White.copy(alpha = 0f)),
                    center = Offset.Zero,
                    radius = radius,
                )
            fallbackRadius = radius
            fallbackKey.fill(Float.NaN)
        }
        if (!current.contentEquals(fallbackKey)) {
            for (i in 0 until MESH_FALLBACK_CIRCLES) {
                fallbackTints[i] = ColorFilter.tint(Color(current[i * 3], current[i * 3 + 1], current[i * 3 + 2]), BlendMode.SrcIn)
            }
            current.copyInto(fallbackKey)
        }
        drawRect(Color(current[9], current[10], current[11]))
        val brush = fallbackBrush ?: return@with
        for (i in 0 until MESH_FALLBACK_CIRCLES) {
            val center = meshFallbackCenter(i, t, size.width, size.height)
            translate(center.x, center.y) {
                drawRect(
                    brush,
                    topLeft = Offset(-radius, -radius),
                    size = Size(radius * 2f, radius * 2f),
                    colorFilter = fallbackTints[i],
                )
            }
        }
    }
}
