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

/** Horizontal room kept on both sides of the card (28 dp each). */
private const val CARD_SIDE_MARGIN_DP = 56f
private const val CARD_SIDE_MIN_DP = 320f
private const val CARD_SIDE_MAX_DP = 500f

/** Chrome under the art: the title block, progress, controls and the action row. */
private const val EXPANDED_CHROME_DP = 332f

/** The expanded art runs this far behind the title row so the title sits inside the fade. */
const val IMMERSIVE_ART_OVERLAP_DP = 36f
private const val COLLAPSED_TOP_MIN_DP = 70f
private const val COLLAPSED_CHROME_DP = 312f
private const val EXPANDED_MIN_DP = 320f

/** The card's corner radius while collapsed. */
const val IMMERSIVE_CARD_RADIUS_DP = 32f

/** Artwork box targets at one end of the expand animation, in dp. */
internal data class ImmersiveTargets(
    val heightDp: Float,
    val horizontalPaddingDp: Float,
    val topPaddingDp: Float,
    val cornerRadiusDp: Float,
    val borderAlpha: Float,
)

internal fun immersiveCardSide(widthDp: Float): Float = (widthDp - CARD_SIDE_MARGIN_DP).coerceIn(CARD_SIDE_MIN_DP, CARD_SIDE_MAX_DP)

/** The square card of the player layout: the state the art collapses to. */
internal fun collapsedTargets(
    widthDp: Float,
    heightDp: Float,
): ImmersiveTargets {
    val side = immersiveCardSide(widthDp)
    return ImmersiveTargets(
        heightDp = side,
        horizontalPaddingDp = (widthDp - side) / 2f,
        topPaddingDp = max((heightDp - side - COLLAPSED_CHROME_DP) / 2f, COLLAPSED_TOP_MIN_DP),
        cornerRadiusDp = IMMERSIVE_CARD_RADIUS_DP,
        borderAlpha = 1f,
    )
}

/** Full width, from the top edge (under the hidden status bar), square corners, no border. About `H - nav - 296 dp` tall. */
internal fun expandedTargets(
    widthDp: Float,
    heightDp: Float,
    navigationBarDp: Float,
): ImmersiveTargets =
    ImmersiveTargets(
        heightDp =
            max(
                max(heightDp - navigationBarDp - EXPANDED_CHROME_DP, EXPANDED_MIN_DP) + IMMERSIVE_ART_OVERLAP_DP,
                immersiveCardSide(widthDp),
            ),
        horizontalPaddingDp = 0f,
        topPaddingDp = 0f,
        cornerRadiusDp = 0f,
        borderAlpha = 0f,
    )

internal fun lerpTargets(
    from: ImmersiveTargets,
    to: ImmersiveTargets,
    fraction: Float,
): ImmersiveTargets =
    ImmersiveTargets(
        heightDp = lerpFloat(from.heightDp, to.heightDp, fraction),
        horizontalPaddingDp = lerpFloat(from.horizontalPaddingDp, to.horizontalPaddingDp, fraction),
        topPaddingDp = lerpFloat(from.topPaddingDp, to.topPaddingDp, fraction),
        cornerRadiusDp = lerpFloat(from.cornerRadiusDp, to.cornerRadiusDp, fraction),
        borderAlpha = lerpFloat(from.borderAlpha, to.borderAlpha, fraction),
    )

/**
 * How tall the expanded art is in this layout: it ends [IMMERSIVE_ART_OVERLAP_DP] below the top of the title, which
 * is measured. Before the title has been measured the recorded `H - nav - 296 dp` is used.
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

/** A rectangle in pixels. A plain class so the animation does not allocate geometry objects per frame. */
internal class ImmersiveRect(
    var left: Float = 0f,
    var top: Float = 0f,
    var right: Float = 0f,
    var bottom: Float = 0f,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top

    fun set(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
    ) {
        this.left = left
        this.top = top
        this.right = right
        this.bottom = bottom
    }
}

/** Writes the rectangle [fraction] of the way from [from] to [to] into [out]. */
internal fun lerpRect(
    from: ImmersiveRect,
    to: ImmersiveRect,
    fraction: Float,
    out: ImmersiveRect,
) {
    out.set(
        lerpFloat(from.left, to.left, fraction),
        lerpFloat(from.top, to.top, fraction),
        lerpFloat(from.right, to.right, fraction),
        lerpFloat(from.bottom, to.bottom, fraction),
    )
}

/** The part of an image that fills a destination without stretching: centred, cropped on one axis. Reused, so drawing allocates nothing. */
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
    ) {
        if (imageWidth <= 0f || imageHeight <= 0f || dstWidth <= 0f || dstHeight <= 0f) {
            left = 0f
            top = 0f
            width = max(imageWidth, 0f)
            height = max(imageHeight, 0f)
            return
        }
        val scale = max(dstWidth / imageWidth, dstHeight / imageHeight)
        width = dstWidth / scale
        height = dstHeight / scale
        left = (imageWidth - width) / 2f
        top = (imageHeight - height) / 2f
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

/** The expanded art is fully opaque by the time the card has barely started to leave. */
internal fun immersiveLayerAlpha(progress: Float): Float = (progress / LAYER_FULL_AT).coerceIn(0f, 1f)

/** The card fades out on top of the already opaque art, so no background shows through during the hand-off. */
internal fun immersiveCardAlpha(progress: Float): Float = 1f - ((progress - CARD_FADE_START) / CARD_FADE_SPAN).coerceIn(0f, 1f)

private const val LAYER_FULL_AT = 0.2f
private const val CARD_FADE_START = 0.1f
private const val CARD_FADE_SPAN = 0.5f

private fun lerpFloat(
    from: Float,
    to: Float,
    fraction: Float,
): Float = from + (to - from) * fraction
