/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): Live Background. Re-implemented from recorded
 * parameters; no Obsidian source copied. Obsidian extracts its four colours from an
 * androidx Palette; MetroLoop v1 maps the artwork gradient it already caches instead.
 */

package com.metrolist.shared.ui.obsidian.background

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/** Number of colour slots the mesh blends. */
internal const val MESH_SLOT_COUNT = 4

/** Each padded slot is the previous slot scaled to this fraction of its brightness. */
internal const val MESH_PAD_BRIGHTNESS = 0.6f

/** Gradient stops whose brightest channel is at or below this are the gradient's black end stop, not a colour. */
internal const val MESH_NEAR_BLACK = 0.04f

/** The four colours of one mesh, in the order the shader weights them. All opaque. */
@Immutable
internal data class MeshPalette(
    val c1: Color,
    val c2: Color,
    val c3: Color,
    val c4: Color,
) {
    operator fun get(slot: Int): Color =
        when (slot) {
            0 -> c1
            1 -> c2
            2 -> c3
            else -> c4
        }

    /** Writes the 12 sRGB components (r, g, b per slot) into [out] starting at [offset]. */
    fun writeTo(
        out: FloatArray,
        offset: Int = 0,
    ) {
        for (slot in 0 until MESH_SLOT_COUNT) {
            val c = get(slot)
            out[offset + slot * 3] = c.red
            out[offset + slot * 3 + 1] = c.green
            out[offset + slot * 3 + 2] = c.blue
        }
    }
}

/** Neutral grey set shown when the artwork gives no colour at all. */
internal val MonoMeshPalette =
    MeshPalette(
        c1 = Color(0xFF2E2E36),
        c2 = Color(0xFF50505A),
        c3 = Color(0xFF1E1E24),
        c4 = Color(0xFF121216),
    )

private fun Color.opaque(): Color = if (alpha == 1f) this else copy(alpha = 1f)

private fun Color.isNearBlack(): Boolean = maxOf(red, green, blue) <= MESH_NEAR_BLACK

private fun Color.dimmed(factor: Float): Color = Color(red * factor, green * factor, blue * factor)

/**
 * Maps the cached artwork gradient (`PlayerArtworkColors.gradient`) to the four mesh slots.
 *
 * - Near-black stops are dropped: the gradient ends in black for the vertical backdrop, which would
 *   otherwise take a whole blob of the mesh.
 * - The first four remaining colours keep their order.
 * - Missing slots are padded with a darker copy of the previous slot ([MESH_PAD_BRIGHTNESS]).
 * - No usable colour at all gives [MonoMeshPalette].
 */
internal fun meshPaletteFromGradient(gradient: List<Color>): MeshPalette {
    val colors = ArrayList<Color>(MESH_SLOT_COUNT)
    for (color in gradient) {
        if (colors.size == MESH_SLOT_COUNT) break
        if (!color.isNearBlack()) colors.add(color.opaque())
    }
    if (colors.isEmpty()) return MonoMeshPalette
    while (colors.size < MESH_SLOT_COUNT) colors.add(colors.last().dimmed(MESH_PAD_BRIGHTNESS))
    return MeshPalette(colors[0], colors[1], colors[2], colors[3])
}

/**
 * Blends 12 components of [from] into [to] at [fraction] (0..1), writing into [out]. Plain sRGB
 * interpolation, allocation free, so it can run in a draw lambda.
 */
internal fun blendMeshComponents(
    from: FloatArray,
    to: FloatArray,
    fraction: Float,
    out: FloatArray,
) {
    val f = fraction.coerceIn(0f, 1f)
    for (i in 0 until MESH_SLOT_COUNT * 3) out[i] = from[i] + (to[i] - from[i]) * f
}
