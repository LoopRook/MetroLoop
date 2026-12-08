/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Visual design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): Immersive Player Mode artwork. Re-implemented from recorded
 * parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.obsidian.immersive

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.metrolist.shared.ui.obsidian.transition.ObsidianArtworkTransition
import com.metrolist.shared.ui.player.PlayerArtworkCrossfade
import com.metrolist.shared.ui.player.PlayerBackgroundArtwork
import kotlin.math.abs
import kotlin.math.roundToInt

/** Where the square card sits, in this layer's coordinates. Written by the card's layout callback, read while drawing. */
internal class ImmersiveCardBounds {
    val rect = ImmersiveRect()
    var known = false
        private set

    /** The card's bottom edge, as state: the expanded art is never shorter than this (the card floor of spec 2.1). */
    var bottomPx by mutableFloatStateOf(0f)
        private set

    fun update(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
    ) {
        rect.set(left, top, right, bottom)
        known = right > left && bottom > top
        if (abs(bottomPx - bottom) > 0.5f) bottomPx = bottom
    }
}

/**
 * Records where the square card sits (in the player's own coordinates, so the sheet's translation is excluded) while the
 * art is collapsed, and fades the card out as the expanded art takes over. A no-op unless [enabled].
 */
internal fun Modifier.immersiveCardBounds(
    enabled: Boolean,
    immersive: ObsidianImmersive,
    card: ImmersiveCardBounds,
    root: () -> LayoutCoordinates?,
): Modifier =
    if (!enabled) {
        this
    } else {
        onGloballyPositioned { coordinates ->
            // Frozen while the art is expanded: the card reflows when the top bar leaves, but the animation ends where it started.
            if (immersive.progress.value <= 0.001f) {
                root()?.let { rootCoordinates ->
                    val bounds = rootCoordinates.localBoundingBoxOf(coordinates, clipBounds = false)
                    card.update(bounds.left, bounds.top, bounds.right, bounds.bottom)
                }
            }
        }.graphicsLayer { alpha = immersiveCardAlpha(immersive.progress.value) }
    }

/** Any touch on the player restarts the idle timer. Watches the initial pass and consumes nothing. */
internal fun Modifier.immersiveInteractions(
    enabled: Boolean,
    immersive: ObsidianImmersive,
): Modifier =
    if (!enabled) {
        this
    } else {
        pointerInput(immersive) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                immersive.onInteraction()
            }
        }
    }

/**
 * The expanded artwork. One box as wide as the player and [artHeightPx] tall, drawn behind the controls. Each
 * pane draws its cover into a rectangle that grows from the card's bounds to the whole box while the corner radius
 * goes to zero, so it reads as the card growing into the full-bleed art. A mask fades the bottom into the
 * background (the Live Background mesh or the blurred art). The song-change transition runs on this box.
 *
 * The state is read in draw and layer blocks only, so an animation recomposes nothing.
 *
 * [transitionOn] is the full-bleed transition gate ([fullBleedTransitionRuns]), the same answer the swipe gate uses. When
 * it is false (a video or animated cover on either side of a change, the style, motion off) the panes are drawn by
 * Metrolist's own cover cross-fade and no session is ever mounted, so none can be aborted.
 */
@Composable
internal fun ObsidianImmersiveArtworkLayer(
    immersive: ObsidianImmersive,
    source: FullBleedTransitionSource,
    thumbnailUrl: String,
    crossfade: PlayerArtworkCrossfade,
    card: ImmersiveCardBounds,
    artHeightPx: Float,
    cornerRadiusPx: Float,
    transitionOn: Boolean,
) {
    val heightDp = with(LocalDensity.current) { artHeightPx.toDp() }
    Box(
        Modifier
            .fillMaxWidth()
            .height(heightDp)
            .graphicsLayer { alpha = immersiveLayerAlpha(immersive.progress.value) },
    ) {
        val pane: @Composable (String?, Modifier) -> Unit = { url, modifier ->
            ImmersiveArtworkPane(url, modifier, immersive, card, cornerRadiusPx)
        }
        val metrolist: @Composable () -> Unit = {
            PlayerBackgroundArtwork(thumbnailUrl, crossfade) { url -> pane(url, Modifier.fillMaxSize()) }
        }
        if (transitionOn) {
            ObsidianArtworkTransition(
                tracker = source.tracker,
                enabled = source.enabled,
                uiState = source.uiState,
                artworkUrl = thumbnailUrl,
                artworkReady = source.artworkReady,
                crossfade = crossfade,
                positionFlow = source.positionFlow,
                cover = pane,
                metrolist = metrolist,
            )
        } else {
            metrolist()
        }
    }
}

@Composable
private fun ImmersiveArtworkPane(
    url: String?,
    modifier: Modifier,
    immersive: ObsidianImmersive,
    card: ImmersiveCardBounds,
    cornerRadiusPx: Float,
) {
    if (url == null) {
        Box(modifier)
        return
    }
    // The player's prepared artwork is used when it matches; otherwise the cover loads at about the size of the expanded art.
    val window = LocalWindowInfo.current.containerSize
    val bitmap = rememberHeldArtworkBitmap(url, IntSize(window.width, window.height * 2 / 3))
    val scratch = remember { ImmersiveDrawScratch() }
    Canvas(modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        val image = bitmap ?: return@Canvas
        val s = scratch
        val p = immersive.progress.value.coerceIn(0f, 1f)
        s.full.set(0f, 0f, size.width, size.height)
        // Before the card has been measured, start from a centred square.
        if (card.known) {
            s.card.set(card.rect.left, card.rect.top, card.rect.right, card.rect.bottom)
        } else {
            s.card.set(0f, 0f, size.width, size.width)
        }
        lerpRect(s.card, s.full, p, s.rect)
        val r = s.rect
        if (r.width <= 0f || r.height <= 0f) return@Canvas
        s.crop.fill(image.width.toFloat(), image.height.toFloat(), r.width, r.height)
        val radius = cornerRadiusPx * (1f - p)
        if (radius > 0.5f) {
            s.clip.reset()
            s.clip.addRoundRect(RoundRect(r.left, r.top, r.right, r.bottom, CornerRadius(radius)))
            clipPath(s.clip) { drawCover(image, s.crop, r) }
        } else {
            drawCover(image, s.crop, r)
        }
        // The mask is a unit gradient stretched over the art, so it follows the animated height.
        withTransform({
            translate(r.left, r.top)
            scale(r.width, r.height, pivot = Offset.Zero)
        }) {
            drawRect(s.fade, size = Size(1f, 1f), blendMode = BlendMode.DstIn)
        }
    }
}

private fun DrawScope.drawCover(
    image: ImageBitmap,
    crop: ImmersiveCrop,
    rect: ImmersiveRect,
) {
    drawImage(
        image = image,
        srcOffset = IntOffset(crop.left.roundToInt(), crop.top.roundToInt()),
        srcSize = IntSize(crop.width.roundToInt().coerceAtLeast(1), crop.height.roundToInt().coerceAtLeast(1)),
        dstOffset = IntOffset(rect.left.roundToInt(), rect.top.roundToInt()),
        dstSize = IntSize(rect.width.roundToInt().coerceAtLeast(1), rect.height.roundToInt().coerceAtLeast(1)),
        filterQuality = FilterQuality.High,
    )
}

private class ImmersiveDrawScratch {
    val full = ImmersiveRect()
    val card = ImmersiveRect()
    val rect = ImmersiveRect()
    val crop = ImmersiveCrop()
    val clip = Path()
    val fade: Brush =
        Brush.verticalGradient(
            colorStops =
                Array(ImmersiveFadePositions.size) { i -> ImmersiveFadePositions[i] to Color.Black.copy(alpha = ImmersiveFadeAlphas[i]) },
            startY = 0f,
            endY = 1f,
        )
}
