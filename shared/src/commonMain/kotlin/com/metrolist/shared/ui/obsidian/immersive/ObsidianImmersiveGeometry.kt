/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Numbers after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): Immersive Player Mode artwork geometry.
 * Re-implemented from recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.obsidian.immersive

import kotlin.math.max

/** The full-bleed art runs this far behind the title row so the title sits inside the fade. */
const val IMMERSIVE_ART_OVERLAP_DP = 36f

/**
 * How tall the full-bleed art is in this layout: it ends [IMMERSIVE_ART_OVERLAP_DP] below the top of the title, which
 * is measured. Before the title has been measured the recorded `H - nav - 296 dp` is used. It always starts at the very top.
 */
internal fun expandedArtHeightPx(
    titleTopPx: Float,
    overlapPx: Float,
    fallbackPx: Float,
    maxPx: Float,
): Float {
    val measured = if (titleTopPx.isNaN() || titleTopPx <= 0f) fallbackPx else titleTopPx + overlapPx
    return measured.coerceIn(0f, maxPx)
}

/**
 * The part of an image that fills a destination without stretching: centred, cropped on one axis, taken from inside the
 * image's [ArtworkContent] (the picture without its letterbox bars) so a bar can never reach the destination.
 * Reused, so drawing allocates nothing.
 */
internal class ImmersiveCrop {
    var left = 0f
        private set
    var top = 0f
        private set
    var width = 0f
        private set
    var height = 0f
        private set

    fun fill(
        imageWidth: Float,
        imageHeight: Float,
        dstWidth: Float,
        dstHeight: Float,
        content: ArtworkContent = ArtworkContent.Full,
    ) {
        if (imageWidth <= 0f || imageHeight <= 0f || dstWidth <= 0f || dstHeight <= 0f) {
            left = 0f
            top = 0f
            width = max(imageWidth, 0f)
            height = max(imageHeight, 0f)
            return
        }
        val contentLeft = imageWidth * content.left
        val contentTop = imageHeight * content.top
        val contentWidth = imageWidth * (content.right - content.left)
        val contentHeight = imageHeight * (content.bottom - content.top)
        val scale = max(dstWidth / contentWidth, dstHeight / contentHeight)
        width = dstWidth / scale
        height = dstHeight / scale
        left = contentLeft + (contentWidth - width) / 2f
        top = contentTop + (contentHeight - height) / 2f
    }
}

/** Stops of the mask that fades the bottom of the art into the background: vertical position, then opacity. */
internal val ImmersiveFadePositions = floatArrayOf(0f, 0.5f, 0.68f, 0.8f, 0.9f, 1f)
internal val ImmersiveFadeAlphas = floatArrayOf(1f, 1f, 0.9f, 0.6f, 0.25f, 0f)

/** Opacity of the fade mask at [fraction] (0 = top of the art, 1 = bottom), linear between the stops. */
internal fun immersiveFadeAlpha(fraction: Float): Float {
    val f = fraction.coerceIn(0f, 1f)
    for (i in 1 until ImmersiveFadePositions.size) {
        if (f <= ImmersiveFadePositions[i]) {
            val span = ImmersiveFadePositions[i] - ImmersiveFadePositions[i - 1]
            val t = if (span <= 0f) 1f else (f - ImmersiveFadePositions[i - 1]) / span
            return lerpFloat(ImmersiveFadeAlphas[i - 1], ImmersiveFadeAlphas[i], t)
        }
    }
    return ImmersiveFadeAlphas.last()
}

/** The art fades with its progress (lyrics open or close); the card of the earlier rounds is gone. */
internal fun immersiveLayerAlpha(progress: Float): Float = progress.coerceIn(0f, 1f)

/** The compact card is only drawn where Immersive hides the full-bleed art (the lyrics line on the player): the complement. */
internal fun immersiveCardAlpha(progress: Float): Float = 1f - progress.coerceIn(0f, 1f)

private fun lerpFloat(
    from: Float,
    to: Float,
    fraction: Float,
): Float = from + (to - from) * fraction
