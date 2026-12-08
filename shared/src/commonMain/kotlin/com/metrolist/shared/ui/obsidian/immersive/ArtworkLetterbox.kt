/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Behaviour after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): letterbox strip of the full-bleed cover (spec 2.1).
 * Re-implemented from recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.obsidian.immersive

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

/** How far from each edge a letterbox bar is looked for. A bar that fills this whole span is dark art, not a bar. */
const val LETTERBOX_SCAN_FRACTION = 0.26f

/** Images within this share of their width of square are never stripped: a square cover has no bars to find. */
const val LETTERBOX_ASPECT_TOLERANCE = 0.02f

/** A pixel at or below this brightness (0 to 255) counts as black. */
internal const val LETTERBOX_BLACK_LEVEL = 24

/** The share of a row or column that must be black for it to belong to a bar (a little noise is allowed). */
internal const val LETTERBOX_BLACK_SHARE = 0.98f

/** The cover is looked at on a grid this many cells on a side, which is plenty for bars and cheap to read. */
internal const val LETTERBOX_GRID = 96

/**
 * The picture inside an image, as fractions of its width and height: the image without black letterbox rows or pillarbox
 * columns. [Full] means nothing was stripped.
 */
internal class ArtworkContent(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val isFull: Boolean get() = left <= 0f && top <= 0f && right >= 1f && bottom >= 1f

    companion object {
        val Full = ArtworkContent(0f, 0f, 1f, 1f)
    }
}

/**
 * Finds the black bars of a letterboxed cover (a 16:9 video frame in a 4:3 or square image) from [grid], the image
 * sampled to [gridWidth] by [gridHeight] ARGB pixels, and returns the picture between them. Bars are looked for up to
 * [LETTERBOX_SCAN_FRACTION] from each edge, and only when the image is not square (see [LETTERBOX_ASPECT_TOLERANCE]).
 * One grid cell is cut off each stripped side so a blended edge row cannot show as a dark line.
 */
internal fun detectLetterbox(
    imageWidth: Int,
    imageHeight: Int,
    grid: IntArray,
    gridWidth: Int,
    gridHeight: Int,
): ArtworkContent {
    if (imageWidth <= 0 || imageHeight <= 0 || gridWidth <= 0 || gridHeight <= 0 || grid.size < gridWidth * gridHeight) {
        return ArtworkContent.Full
    }
    if (abs(imageWidth - imageHeight) <= LETTERBOX_ASPECT_TOLERANCE * imageWidth) return ArtworkContent.Full
    val rowLimit = floor(gridHeight * LETTERBOX_SCAN_FRACTION).toInt()
    val columnLimit = floor(gridWidth * LETTERBOX_SCAN_FRACTION).toInt()
    val rowNeed = ceil(gridWidth * LETTERBOX_BLACK_SHARE).toInt()
    val columnNeed = ceil(gridHeight * LETTERBOX_BLACK_SHARE).toInt()

    fun rowIsBlack(y: Int): Boolean {
        var black = 0
        for (x in 0 until gridWidth) if (isBlack(grid[y * gridWidth + x])) black++
        return black >= rowNeed
    }

    fun columnIsBlack(x: Int): Boolean {
        var black = 0
        for (y in 0 until gridHeight) if (isBlack(grid[y * gridWidth + x])) black++
        return black >= columnNeed
    }

    var top = 0
    while (top < rowLimit && rowIsBlack(top)) top++
    var bottom = 0
    while (bottom < rowLimit && rowIsBlack(gridHeight - 1 - bottom)) bottom++
    var left = 0
    while (left < columnLimit && columnIsBlack(left)) left++
    var right = 0
    while (right < columnLimit && columnIsBlack(gridWidth - 1 - right)) right++
    // A bar that runs the whole scan is a dark cover, not a bar.
    if (top >= rowLimit) top = 0
    if (bottom >= rowLimit) bottom = 0
    if (left >= columnLimit) left = 0
    if (right >= columnLimit) right = 0
    if (top + bottom + left + right == 0) return ArtworkContent.Full
    if (top > 0) top++
    if (bottom > 0) bottom++
    if (left > 0) left++
    if (right > 0) right++
    return ArtworkContent(
        left = left / gridWidth.toFloat(),
        top = top / gridHeight.toFloat(),
        right = 1f - right / gridWidth.toFloat(),
        bottom = 1f - bottom / gridHeight.toFloat(),
    )
}

private fun isBlack(argb: Int): Boolean {
    val red = (argb shr 16) and 0xFF
    val green = (argb shr 8) and 0xFF
    val blue = argb and 0xFF
    return (299 * red + 587 * green + 114 * blue) / 1000 <= LETTERBOX_BLACK_LEVEL
}

/**
 * The picture inside [this] cover, without its letterbox bars. Reads a [LETTERBOX_GRID] square copy of the cover, so it is
 * cheap and never touches a pixel of the full-size image; any failure answers [ArtworkContent.Full].
 */
internal fun ImageBitmap.letterboxContent(): ArtworkContent =
    runCatching {
        val sample = ImageBitmap(LETTERBOX_GRID, LETTERBOX_GRID)
        CanvasDrawScope().draw(
            Density(1f),
            LayoutDirection.Ltr,
            Canvas(sample),
            Size(LETTERBOX_GRID.toFloat(), LETTERBOX_GRID.toFloat()),
        ) {
            drawImage(this@letterboxContent, dstSize = IntSize(LETTERBOX_GRID, LETTERBOX_GRID), filterQuality = FilterQuality.Low)
        }
        val pixels = IntArray(LETTERBOX_GRID * LETTERBOX_GRID)
        sample.readPixels(pixels)
        detectLetterbox(width, height, pixels, LETTERBOX_GRID, LETTERBOX_GRID)
    }.getOrDefault(ArtworkContent.Full)
