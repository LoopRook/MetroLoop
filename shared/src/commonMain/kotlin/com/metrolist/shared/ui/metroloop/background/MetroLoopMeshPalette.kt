/**
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): Live Background. Re-implemented from recorded
 * parameters; no Obsidian source copied. The colour choice itself is in MeshColorSelection.kt.
 */

package com.metrolist.shared.ui.metroloop.background

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/** Number of colour slots the mesh blends. */
internal const val MESH_SLOT_COUNT = 4

/**
 * Black scrim over the mesh, as a fraction. The Metrolist blurred-artwork background this replaces draws a 0.3
 * black scrim, and the white title, time labels and status bar icons sit directly on the mesh. A black scrim over
 * an opaque colour is that colour times (1 - scrim), so it is applied to the colours and costs no extra draw.
 */
internal const val MESH_SCRIM_ALPHA = 0.3f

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

/** Neutral grey set shown when the artwork gives no colour, and before the first extraction finishes. */
internal val MonoMeshPalette =
    MeshPalette(
        c1 = Color(0xFF2E2E36),
        c2 = Color(0xFF50505A),
        c3 = Color(0xFF1E1E24),
        c4 = Color(0xFF121216),
    )

/**
 * Blends 12 components of [from] into [to] at [fraction] (0..1) and multiplies the result by [brightness],
 * writing into [out]. Plain sRGB interpolation, allocation free, so it can run in a draw lambda.
 */
internal fun blendMeshComponents(
    from: FloatArray,
    to: FloatArray,
    fraction: Float,
    out: FloatArray,
    brightness: Float = 1f,
) {
    val f = fraction.coerceIn(0f, 1f)
    for (i in 0 until MESH_SLOT_COUNT * 3) out[i] = (from[i] + (to[i] - from[i]) * f) * brightness
}
