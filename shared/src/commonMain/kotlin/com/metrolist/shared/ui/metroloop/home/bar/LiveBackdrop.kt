/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T41: the live backdrop. The page is recorded into a graphics layer and drawn again, blurred and saturated, in the
 * Frosted and Acrylic bar. Recording and the bar's copy are read in draw only, so scrolling costs one record and one
 * blurred draw and nothing recomposes per frame.
 */

package com.metrolist.shared.ui.metroloop.home.bar

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.metrolist.shared.settings.HomeBarMaterial
import kotlin.math.roundToInt

/**
 * How much smaller than the page the backdrop is recorded. 1 records it at full size; the measurement fallback in the
 * plan records it at a quarter (`0.25f`) and the bar scales the blurred copy back up.
 */
internal const val BACKDROP_RECORD_SCALE: Float = 1f

/**
 * The page recorded for the bar's blurred copy. [layer] holds the last recorded page, [pageOrigin] and [barOrigin] are
 * where the page and the bar sit in the window (read in layout), and [isActive] says whether the page is being recorded
 * right now. Built by [rememberLiveBackdrop]; read only from draw and layout.
 */
class LiveBackdrop internal constructor(
    internal val layer: GraphicsLayer,
    private val activeNow: () -> Boolean,
) {
    internal var pageOrigin: Offset = Offset.Zero
    internal var barOrigin: Offset = Offset.Zero

    /** True while [Modifier.recordBackdrop] records the page: the brief's [backdropActive], read in draw. */
    val isActive: Boolean get() = activeNow()
}

/** True when the bar is a blur material, the phone can blur and the bar is on screen with the player closed. */
fun backdropActive(
    material: HomeBarMaterial,
    blurSupported: Boolean,
    barVisible: Boolean,
    playerOpen: Boolean,
): Boolean =
    blurSupported &&
        barVisible &&
        !playerOpen &&
        (material == HomeBarMaterial.FROSTED || material == HomeBarMaterial.ACRYLIC)

/**
 * Creates the backdrop for the active bar, or null where the phone cannot blur. [playerOpen] is read in draw, so the
 * sheet's progress never recomposes anything.
 */
@Composable
fun rememberLiveBackdrop(
    material: HomeBarMaterial,
    blurSupported: Boolean,
    barVisible: Boolean,
    playerOpen: () -> Boolean,
): LiveBackdrop? {
    if (!blurSupported) return null
    val layer = rememberGraphicsLayer()
    val openNow = rememberUpdatedState(playerOpen)
    return remember(layer, material, blurSupported, barVisible) {
        LiveBackdrop(layer) { backdropActive(material, blurSupported, barVisible, openNow.value()) }
    }
}

/**
 * Records the page into [backdrop] while it is active and draws it normally; while it is not, the page draws as it
 * always did, with no layer. A null backdrop adds no modifier at all.
 */
fun Modifier.recordBackdrop(backdrop: LiveBackdrop?): Modifier =
    if (backdrop == null) {
        this
    } else {
        this
            .onGloballyPositioned { backdrop.pageOrigin = it.positionInWindow() }
            .drawWithContent {
                val width = (size.width / BACKDROP_RECORD_SCALE).roundToInt()
                val height = (size.height / BACKDROP_RECORD_SCALE).roundToInt()
                if (!backdrop.isActive || width <= 0 || height <= 0) {
                    this@drawWithContent.drawContent()
                } else {
                    val layer = backdrop.layer
                    layer.preparePageDraw()
                    layer.record(size = IntSize(width, height)) {
                        if (BACKDROP_RECORD_SCALE == 1f) {
                            this@drawWithContent.drawContent()
                        } else {
                            withTransform(
                                {
                                    val factor = 1f / BACKDROP_RECORD_SCALE
                                    scale(factor, factor, pivot = Offset.Zero)
                                },
                            ) {
                                this@drawWithContent.drawContent()
                            }
                        }
                    }
                    drawLayer(layer)
                }
            }
    }

/**
 * Draws the recorded page behind the bar, moved to the bar's place and through the material's blur and saturation.
 * The page must have been recorded first; without live blur this adds nothing. The last recorded page stays in the bar
 * while the sheet lifts (recording stops as soon as the player opens), so the bar's raised material keeps its blur and
 * its colour until the sheet's fill takes over.
 */
fun Modifier.drawBackdrop(
    backdrop: LiveBackdrop?,
    paint: HomeBarPaint,
): Modifier {
    if (backdrop == null || paint.liveBlur <= 0.dp) return this
    val filter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(paint.saturation) })
    return this
        .onGloballyPositioned { backdrop.barOrigin = it.positionInWindow() }
        .drawBehind {
            val layer = backdrop.layer
            if (layer.size.width <= 0 || layer.size.height <= 0) return@drawBehind
            val offset = backdrop.barOrigin - backdrop.pageOrigin
            val radius = paint.liveBlur.toPx() * BACKDROP_RECORD_SCALE
            layer.pivotOffset = Offset.Zero
            layer.scaleX = BACKDROP_RECORD_SCALE
            layer.scaleY = BACKDROP_RECORD_SCALE
            layer.topLeft = IntOffset(-offset.x.roundToInt(), -offset.y.roundToInt())
            layer.renderEffect = BlurEffect(radius, radius, TileMode.Clamp)
            layer.colorFilter = filter
            drawLayer(layer)
        }
}

/** Clears what the bar's copy sets on the layer so the page draws sharp, at its own place. */
private fun GraphicsLayer.preparePageDraw() {
    pivotOffset = Offset.Zero
    scaleX = 1f
    scaleY = 1f
    topLeft = IntOffset.Zero
    renderEffect = null
    colorFilter = null
}
