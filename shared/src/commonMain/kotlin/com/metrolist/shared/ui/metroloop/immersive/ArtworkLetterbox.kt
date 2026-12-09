/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Behaviour after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): letterbox strip of the full-bleed cover (spec 2.1).
 * Re-implemented from recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.immersive

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import coil3.SingletonImageLoader
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.size.Scale
import com.metrolist.shared.ui.utils.configurePreparedArtwork
import com.metrolist.shared.ui.utils.toImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max

/** How far from each edge a letterbox bar is looked for. A bar that fills this whole span is dark art, not a bar. */
const val LETTERBOX_SCAN_FRACTION = 0.26f

/** Images within this share of their width of square are never stripped: a square cover has no bars to find. */
const val LETTERBOX_ASPECT_TOLERANCE = 0.02f

/** A pixel at or below this brightness (0 to 255) counts as black. */
internal const val LETTERBOX_BLACK_LEVEL = 24

/** The share of a row or column that must be black for it to belong to a bar. Bars are flat: almost no exceptions. */
internal const val LETTERBOX_BLACK_SHARE = 0.99f

/** How much two opposite bars may differ in thickness (a share of the thicker one, at least two cells). Real bars are even. */
internal const val LETTERBOX_SYMMETRY = 0.25f

/** The cover is sampled to fit this many pixels on its long side, which is plenty for bars and cheap to decode and read. */
internal const val LETTERBOX_SAMPLE_EDGE = 128

/**
 * The picture inside an image, as fractions of its width and height: the image without black letterbox rows or pillarbox
 * columns. [Full] means nothing was stripped. The fractions are in the space of the cover that was measured, which has the
 * source's aspect ratio ([sourceAspect], width over height, or 0 when unknown).
 */
internal class ArtworkContent(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val sourceAspect: Float = 0f,
) {
    val isFull: Boolean get() = left <= 0f && top <= 0f && right >= 1f && bottom >= 1f

    /**
     * The same picture in the space of a bitmap of [bitmapWidth] by [bitmapHeight]. The player's prepared cover can be a
     * centre crop of the source (a different aspect ratio); then a fraction of the source is not a fraction of the bitmap, and
     * applying it as is would zoom a pillarboxed cover by the width of its bars. The part of the source the bitmap shows is
     * [visibleStart, visibleEnd] on the axis it was cropped on, and the picture is re-expressed inside it. A bitmap with the
     * source's aspect ratio (or an unknown source) is returned as is.
     */
    fun inBitmap(
        bitmapWidth: Int,
        bitmapHeight: Int,
    ): ArtworkContent {
        if (sourceAspect <= 0f || bitmapWidth <= 0 || bitmapHeight <= 0 || isFull) return this
        val bitmapAspect = bitmapWidth.toFloat() / bitmapHeight
        val ratio = bitmapAspect / sourceAspect
        if (abs(ratio - 1f) <= ASPECT_MATCH) return this
        // Narrower than the source: the sides were cropped, so only the middle [start, end] of the width is there.
        if (ratio < 1f) {
            val start = (1f - ratio) / 2f
            return ArtworkContent(
                left = ((left - start) / ratio).coerceIn(0f, 1f),
                top = top,
                right = ((right - start) / ratio).coerceIn(0f, 1f),
                bottom = bottom,
                sourceAspect = bitmapAspect,
            )
        }
        // Wider than the source: the top and bottom were cropped.
        val visible = 1f / ratio
        val start = (1f - visible) / 2f
        return ArtworkContent(
            left = left,
            top = ((top - start) / visible).coerceIn(0f, 1f),
            right = right,
            bottom = ((bottom - start) / visible).coerceIn(0f, 1f),
            sourceAspect = bitmapAspect,
        )
    }

    companion object {
        val Full = ArtworkContent(0f, 0f, 1f, 1f)
        private const val ASPECT_MATCH = 0.01f
    }
}

/**
 * Finds the black bars of a letterboxed cover (a 16:9 video frame in a 4:3 or square image) from [grid], the cover at its
 * own aspect ratio sampled to [gridWidth] by [gridHeight] ARGB pixels, and returns the picture between them.
 *
 * Only real letterbox bars are cut, never a dark band that belongs to the artwork:
 * - the image is not square (see [LETTERBOX_ASPECT_TOLERANCE]; [imageWidth] and [imageHeight] are the source's);
 * - the band is flat near-black across the whole width (or height), up to [LETTERBOX_SCAN_FRACTION] from the edge;
 * - the opposite edge has a band of about the same thickness ([LETTERBOX_SYMMETRY]): top and bottom, or left and right.
 *   A band on one edge only, or two unequal ones, is artwork;
 * - a band that fills the whole scan is a dark cover, not a bar.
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
    // A band that runs the whole scan is a dark cover, not a bar; an unmatched or uneven pair is artwork.
    if (top >= rowLimit || bottom >= rowLimit || !barsMatch(top, bottom)) {
        top = 0
        bottom = 0
    }
    if (left >= columnLimit || right >= columnLimit || !barsMatch(left, right)) {
        left = 0
        right = 0
    }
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
        sourceAspect = imageWidth.toFloat() / imageHeight,
    )
}

/** Two opposite bars belong to one letterbox when both exist and are about equally thick. */
private fun barsMatch(
    first: Int,
    second: Int,
): Boolean = first > 0 && second > 0 && abs(first - second) <= max(2, (max(first, second) * LETTERBOX_SYMMETRY).toInt())

private fun isBlack(argb: Int): Boolean {
    val red = (argb shr 16) and 0xFF
    val green = (argb shr 8) and 0xFF
    val blue = argb and 0xFF
    return (299 * red + 587 * green + 114 * blue) / 1000 <= LETTERBOX_BLACK_LEVEL
}

/**
 * The last few covers' results, by URL, so a remount (lyrics closing, a cover coming back) does not scan again. A plain
 * read ([peek]) never changes it, so composition can look a URL up without side effects. Main thread only.
 */
internal class LetterboxCache(
    private val capacity: Int = 24,
) {
    private val entries = LinkedHashMap<String, ArtworkContent>()

    fun peek(url: String): ArtworkContent? = entries[url]

    fun put(
        url: String,
        content: ArtworkContent,
    ) {
        entries.remove(url)
        entries[url] = content
        while (entries.size > capacity) entries.remove(entries.keys.first())
    }
}

private val letterboxCache = LetterboxCache()

/**
 * What a pane for [url] knows about its cover: the cached result, or the result it computed for exactly this URL, or nothing.
 * A result computed for another URL is never used: panes of the song-change transition are keyed by slot, so one pane shows
 * several covers in turn and must not carry the last cover's bars over to the next.
 */
internal fun resolveLetterbox(
    url: String,
    cached: ArtworkContent?,
    computedUrl: String?,
    computed: ArtworkContent?,
): ArtworkContent? = cached ?: computed?.takeIf { computedUrl == url }

/**
 * The picture inside the cover at [url], without its letterbox bars, or null while it is still being worked out (the caller
 * draws the whole cover meanwhile). The cover is decoded again at a small size that keeps its own aspect ratio (not the
 * window-sized copy the player draws), off the main thread, so the near-square guard sees the source and no frame pays for
 * it. Results are cached by URL and keyed strictly by it. A failure answers [ArtworkContent.Full].
 */
@Composable
internal fun rememberArtworkContent(url: String): ArtworkContent? {
    val context = LocalPlatformContext.current
    var computedUrl by remember { mutableStateOf<String?>(null) }
    var computed by remember { mutableStateOf<ArtworkContent?>(null) }
    val known = resolveLetterbox(url, letterboxCache.peek(url), computedUrl, computed)
    LaunchedEffect(url) {
        if (letterboxCache.peek(url) == null) {
            val found =
                withContext(Dispatchers.IO) {
                    runCatching {
                        val request =
                            ImageRequest
                                .Builder(context)
                                .data(url)
                                .size(LETTERBOX_SAMPLE_EDGE, LETTERBOX_SAMPLE_EDGE)
                                .scale(Scale.FIT)
                                .configurePreparedArtwork()
                                .build()
                        val bitmap = (SingletonImageLoader.get(context).execute(request) as? SuccessResult)?.image?.toImageBitmap()
                        if (bitmap == null) {
                            ArtworkContent.Full
                        } else {
                            val pixels = IntArray(bitmap.width * bitmap.height)
                            bitmap.readPixels(pixels)
                            detectLetterbox(bitmap.width, bitmap.height, pixels, bitmap.width, bitmap.height)
                        }
                    }.getOrDefault(ArtworkContent.Full)
                }
            letterboxCache.put(url, found)
            computed = found
            computedUrl = url
        }
    }
    return known
}
