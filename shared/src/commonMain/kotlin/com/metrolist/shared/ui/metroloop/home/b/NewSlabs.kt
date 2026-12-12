/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T51: pure two-speed parallax numbers for "New this week" (measurements section 6).
 */

package com.metrolist.shared.ui.metroloop.home.b

/** Card width (312) plus gap (26) in design units. */
const val NEW_SLAB_PITCH = 338f

private const val GIANT_CLAMP_EPSILON = 0.001f
private const val PICTURE_SHIFT = 20f
private const val CAPTION_SHIFT = 46f

/**
 * Horizontal translation (design units) of the giant "new this week" words at horizontal [scroll]. Each card slides
 * one word into place until the last word is reached.
 */
fun giantOffset(
    scroll: Float,
    wordStarts: List<Float>,
    pitch: Float = NEW_SLAB_PITCH,
): Float {
    if (wordStarts.size < 2 || pitch <= 0f) return 0f
    val maxT = (wordStarts.size - 1) - GIANT_CLAMP_EPSILON
    val t = (scroll / pitch).coerceIn(0f, maxT)
    val k = t.toInt().coerceIn(0, wordStarts.lastIndex - 1)
    val pos = wordStarts[k] + (wordStarts[k + 1] - wordStarts[k]) * (t - k)
    return noNegZero(-pos)
}

/** Picture parallax offset (design units) for card [index] at horizontal [scroll]; moves slower than the finger. */
fun slabPictureShift(
    index: Int,
    scroll: Float,
    pitch: Float = NEW_SLAB_PITCH,
): Float {
    if (pitch <= 0f) return 0f
    val o = index - scroll / pitch
    return noNegZero(-o * PICTURE_SHIFT)
}

/** Caption parallax offset (design units) for card [index] at horizontal [scroll]; moves faster than the finger. */
fun slabCaptionShift(
    index: Int,
    scroll: Float,
    pitch: Float = NEW_SLAB_PITCH,
): Float {
    if (pitch <= 0f) return 0f
    val o = index - scroll / pitch
    return noNegZero(o * CAPTION_SHIFT)
}

/**
 * Per-card parallax offsets (picture, caption) in design units at horizontal [scroll]. The picture moves slower than
 * the finger and the caption moves faster.
 */
fun slabShift(
    index: Int,
    scroll: Float,
    pitch: Float = NEW_SLAB_PITCH,
): Pair<Float, Float> = slabPictureShift(index, scroll, pitch) to slabCaptionShift(index, scroll, pitch)

private fun noNegZero(value: Float): Float = if (value == 0f) 0f else value
