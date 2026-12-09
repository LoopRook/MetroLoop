/**
 * MetroLoop (Metrolist fork), GPL-3.0. Effect design after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): Live Background colour extraction. Re-implemented from the thresholds
 * recorded in plans/piece1b-spec.md section 4.2 and reports/review-t13.md appendix A; no Obsidian source
 * copied. Obsidian feeds this from androidx Palette (32 colours, no filters); MetroLoop feeds it from
 * MeshQuantizer.kt, so the choice below is identical on every platform.
 */

package com.metrolist.shared.ui.metroloop.background

import androidx.compose.ui.graphics.Color
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** One quantised colour of the artwork and how many pixels it stands for. */
internal class MeshSwatch(
    argb: Int,
    val population: Int,
) {
    val argb: Int = argb or OPAQUE
    val hue: Float
    val saturation: Float
    val lightness: Float

    init {
        val hsl = rgbToHsl(this.argb)
        hue = hsl[0]
        saturation = hsl[1]
        lightness = hsl[2]
    }

    private companion object {
        const val OPAQUE = 0xFF000000.toInt()
    }
}

// Near-monochrome test and the lightness ramp it targets.
internal const val MONO_AVG_SATURATION = 0.08f
internal const val MONO_MAX_SATURATION = 0.14f

// Distinct-hue rules for choosing colours 2..4.
internal const val DISTINCT_HUE_DEGREES = 26f
internal const val DISTINCT_HUE_WITH_LIGHTNESS_DEGREES = 14f
internal const val DISTINCT_LIGHTNESS_WITH_HUE = 0.22f
internal const val DISTINCT_LIGHTNESS = 0.32f

/** Converts an ARGB int to `[hue 0..360, saturation 0..1, lightness 0..1]` (HSL, not HSV). */
internal fun rgbToHsl(argb: Int): FloatArray {
    val r = ((argb shr 16) and 0xFF) / 255f
    val g = ((argb shr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f
    val maxC = max(r, max(g, b))
    val minC = min(r, min(g, b))
    val delta = maxC - minC
    val l = (maxC + minC) / 2f
    if (delta == 0f) return floatArrayOf(0f, 0f, l)
    val s = delta / (1f - abs(2f * l - 1f))
    var h =
        when (maxC) {
            r -> ((g - b) / delta) % 6f
            g -> (b - r) / delta + 2f
            else -> (r - g) / delta + 4f
        }
    h = (h * 60f) % 360f
    if (h < 0f) h += 360f
    return floatArrayOf(h, s.coerceIn(0f, 1f), l.coerceIn(0f, 1f))
}

/** HSL to an opaque sRGB colour. Hue wraps. */
internal fun hslToColor(
    hue: Float,
    saturation: Float,
    lightness: Float,
): Color {
    val h = ((hue % 360f) + 360f) % 360f
    val c = (1f - abs(2f * lightness - 1f)) * saturation
    val m = lightness - 0.5f * c
    val x = c * (1f - abs((h / 60f) % 2f - 1f))
    val (r, g, b) =
        when ((h / 60f).toInt()) {
            0 -> Triple(c, x, 0f)
            1 -> Triple(x, c, 0f)
            2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c)
            4 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
    return Color((r + m).coerceIn(0f, 1f), (g + m).coerceIn(0f, 1f), (b + m).coerceIn(0f, 1f))
}

/** Hue distance on the colour wheel, 0..180 degrees. */
internal fun hueDistance(
    a: Float,
    b: Float,
): Float = abs(a - b).let { min(it, 360f - it) }

/**
 * Whether two colours are different enough to share a mesh. Same-ish hue needs a lightness gap; a hue gap
 * of [DISTINCT_HUE_DEGREES] or more is always enough.
 */
internal fun isDistinctMeshColor(
    hueA: Float,
    lightnessA: Float,
    hueB: Float,
    lightnessB: Float,
): Boolean {
    val dHue = hueDistance(hueA, hueB)
    val dL = abs(lightnessA - lightnessB)
    return if (dHue < DISTINCT_HUE_DEGREES) {
        (dHue >= DISTINCT_HUE_WITH_LIGHTNESS_DEGREES && dL >= DISTINCT_LIGHTNESS_WITH_HUE) || dL >= DISTINCT_LIGHTNESS
    } else {
        true
    }
}

/** How much a swatch of this lightness is worth: near-black and near-white count little. */
internal fun meshLightnessWeight(lightness: Float): Float =
    when {
        lightness < 0.08f -> 0.15f
        lightness > 0.92f -> 0.20f
        lightness < 0.25f || lightness > 0.75f -> 0.65f
        else -> 1f
    }

internal fun meshSwatchScore(swatch: MeshSwatch): Float =
    swatch.population * (swatch.saturation * swatch.saturation + 0.15f) * meshLightnessWeight(swatch.lightness)

/** The most populous swatch (Palette's dominant swatch). Null for an empty list. */
internal fun dominantSwatch(swatches: List<MeshSwatch>): MeshSwatch? = swatches.maxByOrNull { it.population }

/**
 * Palette's "vibrant" swatch, reproduced from its published target definition: among swatches with
 * saturation >= 0.35 and lightness 0.3..0.7, the best weighted match to saturation 1 / lightness 0.5 /
 * high population (weights 0.24 / 0.52 / 0.24). Palette picks "light vibrant" first and does not reuse
 * its swatch, so that is done here too. Null when nothing qualifies.
 */
internal fun vibrantSwatch(swatches: List<MeshSwatch>): MeshSwatch? {
    val highest = swatches.maxOfOrNull { it.population } ?: return null

    fun pick(
        minL: Float,
        targetL: Float,
        maxL: Float,
        exclude: MeshSwatch?,
    ): MeshSwatch? {
        var best: MeshSwatch? = null
        var bestScore = 0f
        for (s in swatches) {
            if (s === exclude) continue
            if (s.saturation < 0.35f || s.lightness < minL || s.lightness > maxL) continue
            val score =
                0.24f * (1f - abs(s.saturation - 1f)) +
                    0.52f * (1f - abs(s.lightness - targetL)) +
                    0.24f * (s.population / highest.toFloat())
            if (best == null || score > bestScore) {
                best = s
                bestScore = score
            }
        }
        return best
    }
    val lightVibrant = pick(minL = 0.55f, targetL = 0.74f, maxL = 1f, exclude = null)
    return pick(minL = 0.3f, targetL = 0.5f, maxL = 0.7f, exclude = lightVibrant)
}

private data class Slot(
    val color: Color,
    val hue: Float,
    val saturation: Float,
    val lightness: Float,
)

private fun MeshSwatch.toSlot() = Slot(Color(argb), hue, saturation, lightness)

private fun hslSlot(
    hue: Float,
    saturation: Float,
    lightness: Float,
): Slot {
    val h = ((hue % 360f) + 360f) % 360f
    return Slot(hslToColor(h, saturation, lightness), h, saturation, lightness)
}

/**
 * Picks the four mesh colours from an artwork's swatches (up to 32, population and HSL each).
 *
 * - No swatches: [MonoMeshPalette].
 * - Near monochrome (average saturation < 0.08 and max < 0.14): four swatches nearest in lightness to a
 *   ramp scaled to the cover's own lightness range. Their real colours are kept.
 * - Otherwise: colour 1 is the vibrant swatch, else the dominant one, else the best scored. Then swatches
 *   in score order are added while they are distinct from everything chosen so far. Missing slots are
 *   synthesised in HSL from colours 1 and 2.
 */
internal fun selectMeshColors(swatches: List<MeshSwatch>): MeshPalette {
    if (swatches.isEmpty()) return MonoMeshPalette

    val totalPopulation = max(1L, swatches.sumOf { it.population.toLong() })
    val averageSaturation = swatches.sumOf { it.saturation.toDouble() * it.population } / totalPopulation
    val maxSaturation = swatches.maxOf { it.saturation }
    if (averageSaturation < MONO_AVG_SATURATION && maxSaturation < MONO_MAX_SATURATION) {
        return monochromePalette(swatches)
    }

    val ranked = swatches.sortedByDescending { meshSwatchScore(it) }
    val first = vibrantSwatch(swatches) ?: dominantSwatch(swatches) ?: ranked.first()
    val chosen = ArrayList<Slot>(MESH_SLOT_COUNT)
    chosen.add(first.toSlot())
    for (s in ranked) {
        if (chosen.size == MESH_SLOT_COUNT) break
        if (chosen.all { isDistinctMeshColor(it.hue, it.lightness, s.hue, s.lightness) }) chosen.add(s.toSlot())
    }

    val h1 = chosen[0]
    while (chosen.size < MESH_SLOT_COUNT) {
        val next =
            when (chosen.size) {
                1 -> {
                    hslSlot(h1.hue, max(h1.saturation, 0.40f), (h1.lightness + 0.25f).coerceIn(0.45f, 0.75f))
                }

                2 -> {
                    val h2 = chosen[1]
                    hslSlot(h2.hue + 18f, h2.saturation.coerceIn(0.35f, 0.85f), (h2.lightness * 0.75f).coerceIn(0.20f, 0.45f))
                }

                else -> {
                    hslSlot(h1.hue, h1.saturation.coerceIn(0.25f, 0.65f), 0.12f)
                }
            }
        chosen.add(next)
    }
    return MeshPalette(chosen[0].color, chosen[1].color, chosen[2].color, chosen[3].color)
}

private fun monochromePalette(swatches: List<MeshSwatch>): MeshPalette {
    val byLightness = swatches.sortedBy { it.lightness }
    val lMin = byLightness.first().lightness
    val lMax = byLightness.last().lightness
    val span = lMax - lMin

    fun nearest(target: Float): Color = Color(byLightness.minBy { abs(it.lightness - target) }.argb)
    return MeshPalette(
        c1 = nearest((0.9f * lMax).coerceIn(0.55f, 0.82f)),
        c2 = nearest((0.6f * span + lMin).coerceIn(0.38f, 0.54f)),
        c3 = nearest((0.3f * span + lMin).coerceIn(0.20f, 0.35f)),
        c4 = nearest((1.1f * lMin).coerceIn(0.08f, 0.18f)),
    )
}

/** Crossfade progress after which the mesh follows the incoming song, as in Obsidian. */
internal const val MESH_CROSSFADE_SWITCH = 0.35f

/**
 * The artwork the mesh should take its colours from. During a crossfade or Automix mix it stays on the
 * outgoing artwork until the mix is past [MESH_CROSSFADE_SWITCH], then moves to the incoming one.
 */
internal fun resolveMeshArtworkUrl(
    current: String?,
    next: String?,
    crossfadeProgress: Float,
): String? = if (next != null && next != current && crossfadeProgress > MESH_CROSSFADE_SWITCH) next else current
