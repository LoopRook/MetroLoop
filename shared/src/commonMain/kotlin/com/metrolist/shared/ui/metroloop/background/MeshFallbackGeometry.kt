/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): Live Background. Re-implemented from recorded
 * parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.background

import androidx.compose.ui.geometry.Offset
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/** Radius of each fallback circle, as a fraction of the longer side. */
internal const val MESH_FALLBACK_RADIUS_FRACTION = 0.8f

/** Alpha of a circle's centre colour; it fades to transparent at the edge. */
internal const val MESH_FALLBACK_CENTER_ALPHA = 0.8f

/** Number of drifting circles the fallback draws on top of the fourth colour. */
internal const val MESH_FALLBACK_CIRCLES = 3

internal fun meshFallbackRadius(
    width: Float,
    height: Float,
): Float = MESH_FALLBACK_RADIUS_FRACTION * max(width, height)

/**
 * Centre of fallback circle [index] (0..2, colours 1..3) at mesh time [t] seconds, inside a [width] x [height] area.
 * Each centre drifts over the whole area on slow sine and cosine paths.
 */
internal fun meshFallbackCenter(
    index: Int,
    t: Float,
    width: Float,
    height: Float,
): Offset =
    when (index) {
        0 -> Offset(width * (sin(0.3f * t) * 0.5f + 0.5f), height * (cos(0.4f * t) * 0.5f + 0.5f))
        1 -> Offset(width * (cos(0.5f * t) * 0.5f + 0.5f), height * (sin(0.2f * t) * 0.5f + 0.5f))
        else -> Offset(width * (0.5f - sin(0.4f * t) * 0.5f), height * (0.5f - cos(0.6f * t) * 0.5f))
    }

/**
 * The four shader points in clip space (-1..1), as `x1 y1 x2 y2 x3 y3 x4 y4`, for mesh time [t]. Each point drifts
 * around a corner at +-0.8 on a 0.3 radius path whose x and y use different speeds, so the paths are ellipses
 * that precess, not circles.
 */
internal fun meshShaderPoints(
    t: Float,
    out: FloatArray,
) {
    out[0] = -0.8f + MESH_POINT_ORBIT * sin(0.5f * t)
    out[1] = -0.8f + MESH_POINT_ORBIT * cos(0.4f * t)
    out[2] = 0.8f + MESH_POINT_ORBIT * cos(0.6f * t)
    out[3] = -0.8f + MESH_POINT_ORBIT * sin(0.5f * t)
    out[4] = -0.8f + MESH_POINT_ORBIT * cos(0.7f * t)
    out[5] = 0.8f + MESH_POINT_ORBIT * sin(0.6f * t)
    out[6] = 0.8f + MESH_POINT_ORBIT * sin(0.4f * t)
    out[7] = 0.8f + MESH_POINT_ORBIT * cos(0.7f * t)
}

internal const val MESH_POINT_ORBIT = 0.3f
