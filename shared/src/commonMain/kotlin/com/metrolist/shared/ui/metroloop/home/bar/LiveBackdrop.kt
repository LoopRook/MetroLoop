/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T41: the live backdrop. The page is recorded into a graphics layer and drawn again, blurred and saturated, in the
 * Frosted and Acrylic bar. Recording and the bar's copy are read in draw only, so scrolling costs one record and one
 * blurred draw and nothing recomposes per frame.
 */

package com.metrolist.shared.ui.metroloop.home.bar

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.metrolist.shared.settings.HomeBarMaterial
import kotlin.math.ceil

/**
 * Size of the bar's blurred copy against the bar itself. 1 draws it at full size; the measurement fallback in the plan
 * uses a quarter (`0.25f`), blurred by a quarter of the radius and scaled back up.
 */
internal const val BACKDROP_RECORD_SCALE: Float = 1f

/**
 * The page recorded for the bar's blurred copy. [page] holds the page and is drawn sharp, at its own place. [copy] is the
 * size of the bar, draws [page] moved to the bar's place, and carries the blur and the saturation.
 *
 * They must be two layers: Android keeps one set of properties for each layer, read when the frame is rendered, so a blur
 * set on [page] for the bar would blur the page as well.
 *
 * [pageOrigin] and [barOrigin] are where the page and the bar sit in the window: written in layout, read in draw. Built by
 * [rememberLiveBackdrop].
 */
class LiveBackdrop internal constructor(
    internal val page: GraphicsLayer,
    internal val copy: GraphicsLayer,
    private val activeNow: () -> Boolean,
) {
    internal var pageOrigin by mutableStateOf(Offset.Zero)
    internal var barOrigin by mutableStateOf(Offset.Zero)

    /** True while [Modifier.recordBackdrop] records the page: the brief's [backdropActive], read in draw. */
    val isActive: Boolean get() = activeNow()
}

/** Where the bar's copy starts in the page, and how large it is recorded: the bar with [margin] on every side. */
internal data class BackdropCopy(
    val size: IntSize,
    val pageOffset: Offset,
)

/** The copy is wider than the bar by the blur's reach, so colours just outside the bar bleed in and no edge shows. */
internal fun backdropCopy(
    barSize: Size,
    barOrigin: Offset,
    pageOrigin: Offset,
    margin: Float,
    scale: Float,
): BackdropCopy =
    BackdropCopy(
        size =
            IntSize(
                ceil((barSize.width + 2 * margin) * scale).toInt(),
                ceil((barSize.height + 2 * margin) * scale).toInt(),
            ),
        pageOffset = pageOrigin - barOrigin + Offset(margin, margin),
    )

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
    val page = rememberGraphicsLayer()
    val copy = rememberGraphicsLayer()
    val openNow = rememberUpdatedState(playerOpen)
    // One backdrop throughout, so the places measured in layout survive a new material or a bar that comes and goes.
    val wanted = rememberUpdatedState(backdropActive(material, blurSupported, barVisible, playerOpen = false))
    return remember(page, copy) { LiveBackdrop(page, copy) { wanted.value && !openNow.value() } }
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
                if (!backdrop.isActive || size.width < 1f || size.height < 1f) {
                    this@drawWithContent.drawContent()
                } else {
                    backdrop.page.record { this@drawWithContent.drawContent() }
                    drawLayer(backdrop.page)
                }
            }
    }

/**
 * Draws the recorded page behind the bar, moved to the bar's place and through the material's blur and saturation.
 * The page must have been recorded first; without live blur this adds nothing. The last recorded page stays in the bar
 * while the sheet lifts (recording stops as soon as the player opens), so the bar's raised material keeps its blur and
 * its colour until the sheet's fill takes over. [pageColor] is the colour the page is drawn on.
 */
fun Modifier.drawBackdrop(
    backdrop: LiveBackdrop?,
    paint: HomeBarPaint,
    pageColor: Color,
): Modifier {
    if (backdrop == null || paint.liveBlur <= 0.dp) return this
    val filter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(paint.saturation) })
    return this
        .onGloballyPositioned { backdrop.barOrigin = it.positionInWindow() }
        .drawBehind {
            val page = backdrop.page
            if (page.size.width <= 0 || page.size.height <= 0 || size.width < 1f || size.height < 1f) return@drawBehind
            val scale = BACKDROP_RECORD_SCALE
            val radius = paint.liveBlur.toPx()
            val margin = radius * 2
            val target = backdropCopy(size, backdrop.barOrigin, backdrop.pageOrigin, margin, scale)
            val copy = backdrop.copy
            copy.record(size = target.size) {
                // The page has no background of its own; without this the sharp page shows through the gaps in the copy.
                drawRect(pageColor)
                withTransform({
                    scale(scale, scale, pivot = Offset.Zero)
                    translate(target.pageOffset.x, target.pageOffset.y)
                }) {
                    drawLayer(page)
                }
            }
            copy.renderEffect = BlurEffect(radius * scale, radius * scale, TileMode.Clamp)
            copy.colorFilter = filter
            withTransform({
                translate(-margin, -margin)
                scale(1f / scale, 1f / scale, pivot = Offset.Zero)
            }) {
                drawLayer(copy)
            }
        }
}
