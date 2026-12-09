/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): the Kinetic accent colours. Re-implemented from the recorded
 * thresholds; no Obsidian source copied. The colours come from MetroLoop's own mesh colour choice
 * (MeshColorSelection), not from Obsidian's palette code.
 */

package com.metrolist.shared.ui.metroloop.lyrics.kinetic

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.metrolist.shared.ui.metroloop.background.MeshPalette
import com.metrolist.shared.ui.metroloop.background.hslToColor
import com.metrolist.shared.ui.metroloop.background.rgbToHsl

/** The five colours the Kinetic style draws with. All opaque. */
@Immutable
data class KineticPalette(
    /** The boxed word's fill, the cursor and the "Resume" pill. */
    val accent: Color,
    /** Text on top of [accent]. Always reaches a contrast of 4.5 against it. */
    val onAccent: Color,
    /** The soft glow of the artwork disc's halo. */
    val secondaryGlow: Color,
    /** The outlined word's colour once it is sung. */
    val outlineStroke: Color,
    /** The very dark wash behind the disc. */
    val backdropTint: Color,
) {
    companion object {
        /** Pink, used before the artwork is read and when it gives no colour. */
        val Default =
            KineticPalette(
                accent = Color(0xFFFF6EC7),
                onAccent = Color(0xFF0A0B0E),
                secondaryGlow = Color(0xFF8B1D68),
                outlineStroke = Color(0xFFFAD0EC),
                backdropTint = Color(0xFF1A0814),
            )
    }
}

/**
 * Chooses the five colours from the first two colours of the artwork's 4-colour mesh. Pure: the same colours always give
 * the same palette. Colour changes are animated by the view over [COLOR_ANIM_MS].
 */
object KineticPaletteResolver {
    const val COLOR_ANIM_MS = 720

    private const val GREY_BELOW_SATURATION = 0.08f
    private val DarkInk = Color(0xFF090A0D)
    private val LightInk = Color(0xFFFFFFFF)
    private val Black = Color(0xFF000000)
    const val MIN_TEXT_CONTRAST = 4.5f

    /** [colors] are the artwork colours, most important first. Fewer than one gives [KineticPalette.Default]. */
    fun resolve(colors: List<Color>): KineticPalette {
        val first = colors.firstOrNull() ?: return KineticPalette.Default
        val second = colors.getOrNull(1) ?: first
        val firstHsl = hsl(first)
        val hue = firstHsl[0]
        val saturation = firstHsl[1]
        val lightness = firstHsl[2]
        val accent =
            if (saturation < GREY_BELOW_SATURATION) {
                hslToColor(hue, 0f, lightness.coerceIn(0.74f, 0.88f))
            } else {
                hslToColor(hue, saturation.coerceIn(0.62f, 0.96f), lightness.coerceIn(0.56f, 0.72f))
            }
        val accentHue = hsl(accent)[0]
        val secondHsl = hsl(second)
        val secondHue = secondHsl[0]
        val secondSaturation = secondHsl[1]
        val secondLightness = secondHsl[2]
        val glow =
            hslToColor(
                if (secondSaturation < 0.06f) accentHue else secondHue,
                (secondSaturation * 0.9f).coerceAtMost(0.85f),
                secondLightness.coerceIn(0.24f, 0.42f),
            )
        // The recorded rule says only "saturation up to 0.6, lightness 0.05..0.13". The lightness follows the artwork's own
        // lightness (a quarter of it), so a bright cover gets a slightly lighter wash. This is a design choice.
        val tint =
            hslToColor(
                if (saturation <
                    GREY_BELOW_SATURATION
                ) {
                    accentHue
                } else {
                    hue
                },
                saturation.coerceAtMost(0.6f),
                (lightness * 0.25f).coerceIn(0.05f, 0.13f),
            )
        return KineticPalette(
            accent = accent,
            onAccent = inkFor(accent),
            secondaryGlow = glow,
            outlineStroke = lerp(accent, Color.White, 0.45f),
            backdropTint = tint,
        )
    }

    internal fun resolve(mesh: MeshPalette?): KineticPalette =
        if (mesh ==
            null
        ) {
            KineticPalette.Default
        } else {
            resolve(listOf(mesh.c1, mesh.c2))
        }

    /**
     * The text colour on [background]: the dark ink or white, whichever reaches 4.5. Neither can for a middle colour
     * (the best of the two peaks at 4.45), so then pure black or white is used: one of them always reaches it.
     */
    internal fun inkFor(background: Color): Color =
        listOf(DarkInk, LightInk, Black, Color.White).firstOrNull { contrastRatio(it, background) >= MIN_TEXT_CONTRAST }
            ?: listOf(Black, Color.White).maxBy { contrastRatio(it, background) }

    internal fun contrastRatio(
        a: Color,
        b: Color,
    ): Float {
        val la = a.luminance()
        val lb = b.luminance()
        return (maxOf(la, lb) + 0.05f) / (minOf(la, lb) + 0.05f)
    }

    private fun hsl(color: Color): FloatArray = rgbToHsl(color.toArgb())
}
