/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Visual design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): Immersive Player Mode artwork. Re-implemented from recorded
 * parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.immersive

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.metrolist.shared.ui.metroloop.transition.MetroLoopArtworkTransition
import com.metrolist.shared.ui.player.PlayerArtworkCrossfade
import com.metrolist.shared.ui.player.PlayerBackgroundArtwork
import kotlin.math.roundToInt

/**
 * Hides the compact card for good. With Immersive the full-bleed layer is the only artwork host, so the card is never seen and
 * never plays the animated cover; it stays composed only as the layout and gesture carrier (the swipe box and the title
 * position depend on its slot). A no-op unless [enabled].
 */
internal fun Modifier.immersiveCardHidden(enabled: Boolean): Modifier = if (!enabled) this else graphicsLayer { alpha = 0f }

/**
 * The full-bleed artwork. One box as wide as the player and [artHeightPx] tall, anchored at the very top of the screen
 * and drawn behind the controls. Each pane draws its cover centre-cropped to fill the whole box, taken from inside the
 * letterbox bars of the image, so the cover reaches the top edge with no gap. A mask fades the bottom into the background
 * (the Live Background mesh or the blurred art). The song-change transition runs on this box.
 *
 * A moving cover ([video], an Apple animated cover) is drawn over the still cover in the same box with the same fade,
 * cover-fitted like the still. The still stays underneath as the poster and as the fallback while the video loads, and
 * leaves ([posterAlpha] 0) once the video is showing, so the art is never blank and a poster never covers the animation.
 *
 * The state is read in draw and layer blocks only, so an animation recomposes nothing.
 *
 * [transitionOn] is the full-bleed transition gate ([fullBleedTransitionRuns]), the same answer the swipe gate uses. When
 * it is false (a video or animated cover on either side of a change, the style, motion off) the panes are drawn by
 * Metrolist's own cover cross-fade and no session is ever mounted, so none can be aborted.
 */
@Composable
internal fun MetroLoopImmersiveArtworkLayer(
    immersive: MetroLoopImmersive,
    source: FullBleedTransitionSource,
    thumbnailUrl: String,
    crossfade: PlayerArtworkCrossfade,
    artHeightPx: Float,
    transitionOn: Boolean,
    posterAlpha: () -> Float,
    video: (@Composable () -> Unit)?,
) {
    val heightDp = with(LocalDensity.current) { artHeightPx.toDp() }
    Box(
        Modifier
            .fillMaxWidth()
            .height(heightDp)
            .graphicsLayer { alpha = immersiveLayerAlpha(immersive.progress.value) },
    ) {
        val pane: @Composable (String?, Modifier) -> Unit = { url, modifier -> ImmersiveArtworkPane(url, modifier) }
        val metrolist: @Composable () -> Unit = {
            PlayerBackgroundArtwork(thumbnailUrl, crossfade) { url -> pane(url, Modifier.fillMaxSize()) }
        }
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = posterAlpha() }) {
            if (transitionOn) {
                MetroLoopArtworkTransition(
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
        if (video != null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        drawFade()
                    },
            ) { video() }
        }
    }
}

@Composable
private fun ImmersiveArtworkPane(
    url: String?,
    modifier: Modifier,
) {
    if (url == null) {
        Box(modifier)
        return
    }
    // The player's prepared artwork is used when it matches; otherwise the cover loads at about the size of the full-bleed art.
    val window = LocalWindowInfo.current.containerSize
    val bitmap = rememberHeldArtworkBitmap(url, IntSize(window.width, window.height * 2 / 3))
    // Where the picture is inside the image, worked out off the main thread and cached by URL: a letterboxed cover is cropped to
    // its picture, never its bars. Until it is known the whole cover is drawn, never nothing.
    val content = rememberArtworkContent(url)
    val crop = remember { ImmersiveCrop() }
    // The picture is measured on the source; the bitmap may be a centre crop of it, so it is mapped into the bitmap's own space.
    val picture =
        remember(content, bitmap?.width, bitmap?.height) {
            (content ?: ArtworkContent.Full).inBitmap(bitmap?.width ?: 0, bitmap?.height ?: 0)
        }
    Canvas(modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }) {
        val image = bitmap ?: return@Canvas
        if (size.width <= 0f || size.height <= 0f) return@Canvas
        crop.fill(image.width.toFloat(), image.height.toFloat(), size.width, size.height, picture)
        drawCover(image, crop, size)
        drawFade()
    }
}

private fun DrawScope.drawCover(
    image: ImageBitmap,
    crop: ImmersiveCrop,
    size: Size,
) {
    drawImage(
        image = image,
        srcOffset = IntOffset(crop.left.roundToInt(), crop.top.roundToInt()),
        srcSize = IntSize(crop.width.roundToInt().coerceAtLeast(1), crop.height.roundToInt().coerceAtLeast(1)),
        dstOffset = IntOffset.Zero,
        dstSize = IntSize(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1)),
        filterQuality = FilterQuality.High,
    )
}

/** The mask is a unit gradient stretched over the whole box. Immutable, so one is shared by every pane. */
private val ImmersiveFade: Brush =
    Brush.verticalGradient(
        colorStops =
            Array(ImmersiveFadePositions.size) { i -> ImmersiveFadePositions[i] to Color.Black.copy(alpha = ImmersiveFadeAlphas[i]) },
        startY = 0f,
        endY = 1f,
    )

/** Fades the bottom of what was drawn into the background. Needs an offscreen layer. */
private fun DrawScope.drawFade() {
    withTransform({ scale(size.width, size.height, pivot = Offset.Zero) }) {
        drawRect(ImmersiveFade, size = Size(1f, 1f), blendMode = BlendMode.DstIn)
    }
}
