/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): Live Background. Re-implemented from recorded
 * parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.obsidian.background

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

/** The four shader points in clip space (-1..1), as `x1 y1 x2 y2 x3 y3 x4 y4`, for mesh time [t]. */
internal fun meshShaderPoints(
    t: Float,
    out: FloatArray,
) {
    for (i in 0 until 4) {
        val phase = t * MESH_POINT_SPEEDS[i] + MESH_POINT_PHASES[i]
        out[i * 2] = MESH_POINT_CORNERS[i * 2] + MESH_POINT_ORBIT * cos(phase)
        out[i * 2 + 1] = MESH_POINT_CORNERS[i * 2 + 1] + MESH_POINT_ORBIT * sin(phase)
    }
}

internal const val MESH_POINT_ORBIT = 0.3f
private val MESH_POINT_CORNERS = floatArrayOf(-0.8f, -0.8f, 0.8f, -0.8f, -0.8f, 0.8f, 0.8f, 0.8f)
private val MESH_POINT_SPEEDS = floatArrayOf(0.4f, 0.5f, 0.6f, 0.7f)
private val MESH_POINT_PHASES = floatArrayOf(0f, 1.7f, 3.1f, 4.6f)
