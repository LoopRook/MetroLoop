/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): the Timeline style's colours from the artwork. Re-implemented from the
 * original's numbers (score weights, 34/42/54 degree separations, lightness bands, the contrast fallback and the deep tint of
 * the washes); no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.lyrics.timeline

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.metrolist.shared.ui.metroloop.background.hslToColor
import com.metrolist.shared.ui.metroloop.background.hueDistance
import com.metrolist.shared.ui.metroloop.background.rgbToHsl
import kotlin.math.abs

/** The colours of the Timeline stage. Fade between two palettes over [TimelinePaletteResolver.ANIMATION_MS]. */
data class TimelinePalette(
    val accentStart: Color,
    val accentEnd: Color,
    val accentTertiary: Color,
    val nodeRing: Color,
    val nodeCore: Color,
    val haloGlow: Color,
    val ambientWashTop: Color,
    val ambientWashBottom: Color,
) {
    /** The track colour of phrase [index]: the three accents in turn (start, end, tertiary), as the original's ribbon. */
    fun phraseColor(index: Int): Color =
        when (((index % 3) + 3) % 3) {
            0 -> accentStart
            1 -> accentEnd
            else -> accentTertiary
        }

    /**
     * The accent the words of phrase [index] are tinted with. The original's word layer takes the accents in a different order
     * from its ribbon (start, tertiary, end), so the tint of phrase 1 and 2 is not their track colour; kept as it is.
     */
    fun wordAccent(index: Int): Color =
        when (((index % 3) + 3) % 3) {
            0 -> accentStart
            1 -> accentTertiary
            else -> accentEnd
        }
}

object TimelinePaletteResolver {
    const val ANIMATION_MS = 720

    val Default =
        TimelinePalette(
            accentStart = Color(0xFFFF3B8B),
            accentEnd = Color(0xFF47F57A),
            accentTertiary = Color(0xFF4AD2FF),
            nodeRing = Color(0xFF69FF96),
            nodeCore = Color(0xFF0A0D10),
            haloGlow = Color(0xFF39D97A),
            ambientWashTop = Color(0xFF14111E),
            ambientWashBottom = Color(0xFF07090D),
        )

    private const val MIN_SATURATION = 0.1f
    private const val SECOND_HUE_SEPARATION = 34f
    private const val TERTIARY_HUE_SEPARATION = 42f
    private const val GRADIENT_HUE_SEPARATION = 54f
    private const val GRADIENT_LUMINANCE_GAP = 0.18f
    private const val YELLOW_FROM = 38f
    private const val YELLOW_TO = 66f
    private const val YELLOW_PENALTY = 0.4f
    private const val FALLBACK_HUE_STEP = 84f
    private const val TERTIARY_FALLBACK_HUE_STEP = 148f
    private const val GREY_SATURATION = 0.08f
    private val NodeCore = Color(0xFF090B0F)

    private class Slot(
        val color: Color,
        val hue: Float,
        val saturation: Float,
        val lightness: Float,
    )

    private fun slotOf(color: Color): Slot {
        val hsl = rgbToHsl(color.toArgb())
        return Slot(color, hsl[0], hsl[1], hsl[2])
    }

    /**
     * Resolves the palette from the artwork's four mesh colours (`MeshPalette`, in order). Fewer than four are padded
     * with the last one; none gives [Default].
     *
     * - No colourful swatch (saturation under 0.1): a neutral grey palette with a white ring.
     * - Otherwise the best-scoring swatch (saturation, nearness to mid lightness, distance in hue from the first mesh
     *   colour, minus 0.4 for yellows) becomes the end accent; the next one at least 34 degrees away becomes the start
     *   accent, nudged by 84 degrees when the two would not contrast; the tertiary is the first swatch 42 degrees from both,
     *   else the end hue plus 148 degrees.
     */
    fun fromMeshColors(mesh: List<Color>): TimelinePalette {
        if (mesh.isEmpty()) return Default
        val colors = List(4) { mesh[minOf(it, mesh.lastIndex)] }
        val slots = colors.map(::slotOf)
        val colourful = slots.filter { it.saturation >= MIN_SATURATION }
        if (colourful.isEmpty()) return greyPalette(slots)
        val anchorHue = slots[0].hue
        val scored =
            colourful
                .map { it to score(it, anchorHue) }
                .sortedByDescending { it.second }
                .map { it.first }
        val best = scored.first()
        val second =
            scored.drop(1).firstOrNull { hueDistance(it.hue, best.hue) >= SECOND_HUE_SEPARATION }
                ?: scored.getOrNull(1)
                ?: slots[1]
        val endAccent = boostVibrant(best, 0.64f, 0.78f)
        val startAccent = ensureGradientContrast(boostVibrant(second, 0.6f, 0.76f), endAccent)
        val startHue = rgbToHsl(startAccent.toArgb())[0]
        val endHsl = rgbToHsl(endAccent.toArgb())
        val tertiary =
            scored
                .firstOrNull {
                    hueDistance(it.hue, endHsl[0]) >= TERTIARY_HUE_SEPARATION && hueDistance(it.hue, startHue) >= TERTIARY_HUE_SEPARATION
                }?.let { boostVibrant(it, 0.62f, 0.78f) }
                ?: hslToColor(endHsl[0] + TERTIARY_FALLBACK_HUE_STEP, endHsl[1].coerceIn(0.82f, 0.96f), endHsl[2].coerceIn(0.6f, 0.76f))
        return TimelinePalette(
            accentStart = startAccent,
            accentEnd = endAccent,
            accentTertiary = tertiary,
            nodeRing = hslToColor(endHsl[0], endHsl[1] * 0.94f, minOf(0.92f, endHsl[2] + 0.18f)),
            nodeCore = NodeCore,
            haloGlow = hslToColor(endHsl[0], endHsl[1] * 0.96f, 0.64f),
            ambientWashTop = deepTint(slots[2], best, 0.05f, 0.12f),
            ambientWashBottom = deepTint(slots[0], slots[2], 0.03f, 0.08f),
        )
    }

    /** The backdrop's base colour, which every accent is checked against. */
    private val Backdrop = Color(TimelineBackdropSpec.BASE)

    /** The least contrast an accent keeps against [Backdrop] (chosen; the WCAG figure for graphics). */
    const val MIN_ACCENT_CONTRAST = 3.0f

    /**
     * The colours from the app's colour scheme (T33, ours): the ribbon, word-tint, ring and halo colours come from [primary],
     * [secondary] and [tertiary], while the washes stay [base]'s (the artwork's), so the backdrop stays dark. Light and dark
     * themes give the same result. Each colour is made vivid and light enough for the dark stage and kept at
     * [MIN_ACCENT_CONTRAST] against the backdrop. Colours too close to tell apart are spread: the start accent turns 84 degrees
     * from the end accent, and the tertiary takes the middle of the widest gap between the other two. An all-grey scheme gives
     * three light greys of different lightness.
     */
    fun fromThemeColors(
        primary: Color,
        secondary: Color,
        tertiary: Color,
        base: TimelinePalette,
    ): TimelinePalette {
        val p0 = slotOf(primary)
        val s0 = slotOf(secondary)
        val t0 = slotOf(tertiary)
        if (p0.saturation < GREY_SATURATION && s0.saturation < GREY_SATURATION && t0.saturation < GREY_SATURATION) {
            val grey = greyPalette(listOf(p0, s0, t0, t0))
            return grey.copy(ambientWashTop = base.ambientWashTop, ambientWashBottom = base.ambientWashBottom)
        }
        // A grey primary gives the end accent to the more colourful of the other two.
        val ordered =
            if (p0.saturation >= GREY_SATURATION) {
                listOf(p0, s0, t0)
            } else if (s0.saturation >= t0.saturation) {
                listOf(s0, t0, p0)
            } else {
                listOf(t0, s0, p0)
            }
        val p = ordered[0]
        val s = ordered[1]
        val t = ordered[2]
        val endAccent = legible(boostVibrant(p, 0.64f, 0.78f))
        val startAccent = legible(ensureGradientContrast(boostVibrant(s, 0.6f, 0.76f), endAccent))
        val endHsl = rgbToHsl(endAccent.toArgb())
        val startHue = rgbToHsl(startAccent.toArgb())[0]
        val tertiaryAccent =
            if (t.saturation >= GREY_SATURATION &&
                hueDistance(t.hue, endHsl[0]) >= TERTIARY_HUE_SEPARATION &&
                hueDistance(t.hue, startHue) >= TERTIARY_HUE_SEPARATION
            ) {
                boostVibrant(t, 0.62f, 0.78f)
            } else {
                hslToColor(widestGapMiddle(endHsl[0], startHue), endHsl[1].coerceIn(0.82f, 0.96f), endHsl[2].coerceIn(0.6f, 0.76f))
            }
        return TimelinePalette(
            accentStart = startAccent,
            accentEnd = endAccent,
            accentTertiary = legible(tertiaryAccent),
            nodeRing = hslToColor(endHsl[0], endHsl[1] * 0.94f, minOf(0.92f, endHsl[2] + 0.18f)),
            nodeCore = NodeCore,
            haloGlow = hslToColor(endHsl[0], endHsl[1] * 0.96f, 0.64f),
            ambientWashTop = base.ambientWashTop,
            ambientWashBottom = base.ambientWashBottom,
        )
    }

    /** The app scheme's colours as the rest of the app shows them (T38, ours): not spread apart and not made more vivid. */
    fun fromAppColors(
        primary: Color,
        secondary: Color,
        tertiary: Color,
        base: TimelinePalette,
    ): TimelinePalette = quiet(natural(slotOf(primary)), natural(slotOf(secondary)), natural(slotOf(tertiary)), base)

    /** One [color] in three shades (T38, ours). */
    fun fromOneColor(
        color: Color,
        base: TimelinePalette,
    ): TimelinePalette {
        val slot = slotOf(color)
        val shades = shadesOf(slot)
        return quiet(natural(slot), shades[1], shades[2], base)
    }

    private fun quiet(
        end: Color,
        start: Color,
        tertiary: Color,
        base: TimelinePalette,
    ): TimelinePalette {
        val e = rgbToHsl(end.toArgb())
        return base.copy(
            accentStart = start,
            accentEnd = end,
            accentTertiary = tertiary,
            nodeRing = hslToColor(e[0], e[1], minOf(0.92f, e[2] + 0.14f)),
            haloGlow = hslToColor(e[0], e[1], 0.64f),
        )
    }

    /** [slot] at its own hue and saturation, light enough for the dark stage. */
    private fun natural(slot: Slot): Color = legible(hslToColor(slot.hue, slot.saturation, slot.lightness.coerceIn(0.6f, 0.82f)))

    /** [slot]'s readable colour, a lighter shade and a deeper one. */
    private fun shadesOf(slot: Slot): List<Color> {
        val l = slot.lightness.coerceIn(0.6f, 0.82f)
        return listOf(
            natural(slot),
            legible(hslToColor(slot.hue, slot.saturation * 0.7f, minOf(0.88f, l + 0.16f))),
            legible(hslToColor(slot.hue, slot.saturation * 0.85f, l - 0.14f)),
        )
    }

    /** The contrast ratio of [color] against the backdrop's base colour. */
    fun backdropContrast(color: Color): Float = (color.luminance() + 0.05f) / (Backdrop.luminance() + 0.05f)

    /** [color] lightened, keeping its hue and saturation, until it reaches [MIN_ACCENT_CONTRAST] against the backdrop. */
    private fun legible(color: Color): Color {
        if (backdropContrast(color) >= MIN_ACCENT_CONTRAST) return color
        val hsl = rgbToHsl(color.toArgb())
        var l = hsl[2]
        var c = color
        while (backdropContrast(c) < MIN_ACCENT_CONTRAST && l < 0.95f) {
            l = minOf(0.95f, l + 0.02f)
            c = hslToColor(hsl[0], hsl[1], l)
        }
        return c
    }

    /** The hue in the middle of the wider of the two arcs between hues [a] and [b] (at least 90 degrees from both). */
    private fun widestGapMiddle(
        a: Float,
        b: Float,
    ): Float {
        val from = ((a % 360f) + 360f) % 360f
        val arc = ((((b - a) % 360f) + 360f) % 360f)
        // The arc from a to b going up is `arc`; the other way round is 360 - arc. Take the middle of the larger.
        return if (arc >= 180f) (from + arc / 2f) % 360f else (from + arc + (360f - arc) / 2f) % 360f
    }

    private fun greyPalette(slots: List<Slot>): TimelinePalette =
        TimelinePalette(
            accentStart = hslToColor(0f, 0f, 0.58f),
            accentEnd = hslToColor(0f, 0f, 0.84f),
            accentTertiary = hslToColor(0f, 0f, 0.72f),
            nodeRing = Color.White,
            nodeCore = NodeCore,
            haloGlow = Color(0xFFDCE2ED),
            ambientWashTop = deepTint(slots[2], slots[0], 0.05f, 0.11f),
            ambientWashBottom = deepTint(slots[0], slots[2], 0.03f, 0.07f),
        )

    private fun isYellow(hue: Float) = hue in YELLOW_FROM..YELLOW_TO

    private fun score(
        slot: Slot,
        anchorHue: Float,
    ): Float {
        val base =
            slot.saturation * 0.65f +
                (1f - abs(slot.lightness - 0.52f)) * 0.35f +
                hueDistance(slot.hue, anchorHue) / 180f * 0.45f
        return if (isYellow(slot.hue)) base - YELLOW_PENALTY else base
    }

    /** A saturated, bright version of [slot]; a grey stays grey (light, so it still reads on a dark stage). */
    private fun boostVibrant(
        slot: Slot,
        lightnessMin: Float,
        lightnessMax: Float,
    ): Color =
        if (slot.saturation < 0.08f) {
            hslToColor(slot.hue, 0f, slot.lightness.coerceIn(0.76f, 0.9f))
        } else {
            hslToColor(slot.hue, slot.saturation.coerceIn(0.82f, 1f), slot.lightness.coerceIn(lightnessMin, lightnessMax))
        }

    /**
     * [start] stays when it differs from [end] by 54 degrees of hue or 0.18 of luminance. Otherwise it becomes [end]'s hue plus
     * 84 degrees, with [end]'s saturation kept to 0.82..0.98 and its lightness minus 0.03 kept to 0.56..0.74. A grey [end]
     * (saturation under 0.08) gives a mid grey.
     */
    private fun ensureGradientContrast(
        start: Color,
        end: Color,
    ): Color {
        val s = rgbToHsl(start.toArgb())
        val e = rgbToHsl(end.toArgb())
        if (e[1] < GREY_SATURATION) return hslToColor(0f, 0f, 0.58f)
        if (hueDistance(s[0], e[0]) >= GRADIENT_HUE_SEPARATION ||
            abs(start.luminance() - end.luminance()) >= GRADIENT_LUMINANCE_GAP
        ) {
            return start
        }
        return hslToColor(e[0] + FALLBACK_HUE_STEP, e[1].coerceIn(0.82f, 0.98f), (e[2] - 0.03f).coerceIn(0.56f, 0.74f))
    }

    /**
     * A very dark wash from [raw]: its hue, its saturation capped at 0.55 and its lightness kept to
     * [minLightness]..[maxLightness]; a nearly grey [raw] (saturation under 0.06) takes [fallback]'s hue, saturation and
     * lightness instead.
     */
    private fun deepTint(
        raw: Slot,
        fallback: Slot,
        minLightness: Float,
        maxLightness: Float,
    ): Color {
        val source = if (raw.saturation < 0.06f) fallback else raw
        return hslToColor(source.hue, minOf(source.saturation, 0.55f), source.lightness.coerceIn(minLightness, maxLightness))
    }
}
