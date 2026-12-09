/**
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): Live Background colour extraction. This is a plain median-cut colour
 * quantiser over a 5 bits per channel histogram, the same published technique androidx Palette uses
 * (Apache-2.0); written from the technique, not copied. It exists so the swatches are identical on
 * Android, iOS and desktop, with no platform library and none of the filters that
 * PlayerColorExtractor applies (those drop warm oranges and near-black/near-white).
 */

package com.metrolist.shared.ui.metroloop.background

/** Colours kept after quantising, as in Obsidian's `maximumColorCount(32)`. */
internal const val MESH_MAX_SWATCHES = 32

private const val CHANNEL_BITS = 5
private const val CHANNEL_MASK = (1 shl CHANNEL_BITS) - 1
private const val MIN_ALPHA = 128

private fun red(color: Int) = (color shr (2 * CHANNEL_BITS)) and CHANNEL_MASK

private fun green(color: Int) = (color shr CHANNEL_BITS) and CHANNEL_MASK

private fun blue(color: Int) = color and CHANNEL_MASK

private fun channel(
    color: Int,
    dimension: Int,
): Int =
    when (dimension) {
        0 -> red(color)
        1 -> green(color)
        else -> blue(color)
    }

/** 5-bit channel back to 8 bits, filling the low bits from the high ones so 31 becomes 255. */
private fun widen(value: Int): Int = (value shl 3) or (value shr 2)

/**
 * Reduces [pixels] (ARGB ints) to at most [maxColors] swatches, most populous first. Pixels that are mostly
 * transparent are ignored. No other colour is filtered out: black, white and warm oranges all survive.
 */
internal fun quantizeMeshSwatches(
    pixels: IntArray,
    maxColors: Int = MESH_MAX_SWATCHES,
): List<MeshSwatch> {
    val histogram = IntArray(1 shl (3 * CHANNEL_BITS))
    for (pixel in pixels) {
        if ((pixel ushr 24) < MIN_ALPHA) continue
        val r = (pixel shr 16 and 0xFF) shr 3
        val g = (pixel shr 8 and 0xFF) shr 3
        val b = (pixel and 0xFF) shr 3
        histogram[(r shl (2 * CHANNEL_BITS)) or (g shl CHANNEL_BITS) or b]++
    }
    var distinct = 0
    for (count in histogram) if (count > 0) distinct++
    if (distinct == 0) return emptyList()
    val colors = IntArray(distinct)
    var next = 0
    for (color in histogram.indices) if (histogram[color] > 0) colors[next++] = color

    val swatches =
        if (distinct <= maxColors) {
            colors.map { MeshSwatch(rgb(widen(red(it)), widen(green(it)), widen(blue(it))), histogram[it]) }
        } else {
            medianCut(colors, histogram, maxColors)
        }
    return swatches.sortedWith(compareByDescending<MeshSwatch> { it.population }.thenBy { it.argb })
}

private fun rgb(
    r: Int,
    g: Int,
    b: Int,
): Int = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

/** A run `lower..upper` of the colour array, with its bounds and population. */
private class Box(
    val colors: IntArray,
    val histogram: IntArray,
    var lower: Int,
    var upper: Int,
) {
    private val min = IntArray(3)
    private val max = IntArray(3)
    var population = 0
        private set

    init {
        fit()
    }

    fun fit() {
        for (d in 0 until 3) {
            min[d] = Int.MAX_VALUE
            max[d] = Int.MIN_VALUE
        }
        population = 0
        for (i in lower..upper) {
            val color = colors[i]
            for (d in 0 until 3) {
                val v = channel(color, d)
                if (v < min[d]) min[d] = v
                if (v > max[d]) max[d] = v
            }
            population += histogram[color]
        }
    }

    val volume: Int get() = (max[0] - min[0] + 1) * (max[1] - min[1] + 1) * (max[2] - min[2] + 1)

    val canSplit: Boolean get() = upper > lower

    private fun longestDimension(): Int {
        val r = max[0] - min[0]
        val g = max[1] - min[1]
        val b = max[2] - min[2]
        return when {
            r >= g && r >= b -> 0
            g >= r && g >= b -> 1
            else -> 2
        }
    }

    /** Sorts the run along its longest dimension, cuts it at the population midpoint and returns the upper half. */
    fun split(): Box {
        val dimension = longestDimension()
        val sorted = (lower..upper).map { colors[it] }.sortedWith(compareBy({ channel(it, dimension) }, { it }))
        for ((offset, color) in sorted.withIndex()) colors[lower + offset] = color
        val midPoint = population / 2
        var count = 0
        var splitPoint = lower
        for (i in lower..upper) {
            count += histogram[colors[i]]
            if (count >= midPoint) {
                splitPoint = minOf(upper - 1, i)
                break
            }
        }
        val other = Box(colors, histogram, splitPoint + 1, upper)
        upper = splitPoint
        fit()
        return other
    }

    fun average(): MeshSwatch {
        var rSum = 0L
        var gSum = 0L
        var bSum = 0L
        var total = 0L
        for (i in lower..upper) {
            val color = colors[i]
            val pop = histogram[color].toLong()
            total += pop
            rSum += pop * red(color)
            gSum += pop * green(color)
            bSum += pop * blue(color)
        }

        fun mean(sum: Long) = ((sum.toDouble() / total) + 0.5).toInt().coerceIn(0, CHANNEL_MASK)

        return MeshSwatch(rgb(widen(mean(rSum)), widen(mean(gSum)), widen(mean(bSum))), total.toInt())
    }
}

private fun medianCut(
    colors: IntArray,
    histogram: IntArray,
    maxColors: Int,
): List<MeshSwatch> {
    val boxes = arrayListOf(Box(colors, histogram, 0, colors.size - 1))
    while (boxes.size < maxColors) {
        val biggest = boxes.maxByOrNull { it.volume }?.takeIf { it.canSplit } ?: break
        boxes.add(biggest.split())
    }
    return boxes.map { it.average() }
}
