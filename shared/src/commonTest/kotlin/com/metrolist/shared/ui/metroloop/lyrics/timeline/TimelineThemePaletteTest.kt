package com.metrolist.shared.ui.metroloop.lyrics.timeline

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.metrolist.shared.ui.metroloop.background.hueDistance
import com.metrolist.shared.ui.metroloop.background.rgbToHsl
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** "Bright" (T33's App theme), then "App theme" and "One colour" (T38). Readable and varied over the dark backdrop, whatever the scheme. */
class TimelineThemePaletteTest {
    private val art =
        TimelinePaletteResolver.fromMeshColors(
            listOf(Color(0xFF3A1F5C), Color(0xFFE0457B), Color(0xFF1B2A4A), Color(0xFF7FD1C7)),
        )

    /** Schemes as apps ship them: Material baseline light and dark, dynamic ones, and the awkward cases. */
    private val schemes =
        mapOf(
            "baseline light" to listOf(0xFF6750A4, 0xFF625B71, 0xFF7D5260),
            "baseline dark" to listOf(0xFFD0BCFF, 0xFFCCC2DC, 0xFFEFB8C8),
            "dynamic blue light" to listOf(0xFF0061A4, 0xFF535F70, 0xFF6B5778),
            "dynamic blue dark" to listOf(0xFF9ECAFF, 0xFFBBC7DB, 0xFFD7BEE4),
            "three close blues" to listOf(0xFF1E3A8A, 0xFF1D4ED8, 0xFF2563EB),
            "one colour three times" to listOf(0xFF0061A4, 0xFF0061A4, 0xFF0061A4),
            "pure blue" to listOf(0xFF0000FF, 0xFF0000CC, 0xFF000099),
            "near-black navy" to listOf(0xFF0A0F2C, 0xFF111733, 0xFF0D1226),
            "yellows" to listOf(0xFFFFD600, 0xFFFFC400, 0xFFFFEA00),
            "grey primary, colourful others" to listOf(0xFF777777, 0xFF00897B, 0xFFE91E63),
            "red and its neighbours" to listOf(0xFFB3261E, 0xFFC2412D, 0xFFA8323E),
        )

    private fun paletteOf(colors: List<Long>) =
        TimelinePaletteResolver.fromThemeColors(Color(colors[0]), Color(colors[1]), Color(colors[2]), art)

    private fun hue(c: Color) = rgbToHsl(c.toArgb())[0]

    private fun saturation(c: Color) = rgbToHsl(c.toArgb())[1]

    /** Two accents can be told apart: by hue, or (for greys or one hue) by lightness. */
    private fun distinct(
        a: Color,
        b: Color,
    ): Boolean {
        val coloured = saturation(a) >= 0.08f && saturation(b) >= 0.08f
        return (coloured && hueDistance(hue(a), hue(b)) >= 34f) || abs(a.luminance() - b.luminance()) >= 0.1f
    }

    @Test
    fun everyAccentReadsOverTheDarkBackdrop() {
        for ((name, colors) in schemes + ("greys" to listOf(0xFF000000, 0xFF444444, 0xFF888888))) {
            val p = paletteOf(colors)
            for ((part, c) in listOf(
                "start" to p.accentStart,
                "end" to p.accentEnd,
                "tertiary" to p.accentTertiary,
                "ring" to p.nodeRing,
            )) {
                val ratio = TimelinePaletteResolver.backdropContrast(c)
                assertTrue(ratio >= TimelinePaletteResolver.MIN_ACCENT_CONTRAST, "$name: $part contrast $ratio")
            }
        }
    }

    @Test
    fun theRibbonIsVariedEvenWhenTheThemeColoursAreClose() {
        for ((name, colors) in schemes) {
            val p = paletteOf(colors)
            assertTrue(distinct(p.accentStart, p.accentEnd), "$name: start and end alike")
            assertTrue(distinct(p.accentTertiary, p.accentEnd), "$name: tertiary and end alike")
            assertTrue(distinct(p.accentTertiary, p.accentStart), "$name: tertiary and start alike")
        }
    }

    @Test
    fun anAllGreyThemeGivesThreeDifferentLightGreys() {
        val p = paletteOf(listOf(0xFF000000, 0xFF444444, 0xFF888888))
        val accents = listOf(p.accentStart, p.accentEnd, p.accentTertiary)
        for (c in accents) assertTrue(saturation(c) < 0.05f, "a grey theme stays grey")
        assertEquals(3, accents.map { it.toArgb() }.distinct().size)
    }

    @Test
    fun lightAndDarkVariantsOfOneSchemeGiveTheSameHues() {
        // The light scheme's primary is dark and the dark scheme's is light; both land in the same vivid band.
        val light = paletteOf(listOf(0xFF0061A4, 0xFF535F70, 0xFF6B5778))
        val dark = paletteOf(listOf(0xFF9ECAFF, 0xFFBBC7DB, 0xFFD7BEE4))
        assertTrue(hueDistance(hue(light.accentEnd), hue(dark.accentEnd)) < 12f)
        assertTrue(abs(rgbToHsl(light.accentEnd.toArgb())[2] - rgbToHsl(dark.accentEnd.toArgb())[2]) < 0.15f)
    }

    @Test
    fun theWashesStayTheArtworksSoTheBackdropStaysDark() {
        for ((_, colors) in schemes) {
            val p = paletteOf(colors)
            assertEquals(art.ambientWashTop, p.ambientWashTop)
            assertEquals(art.ambientWashBottom, p.ambientWashBottom)
        }
    }

    @Test
    fun albumArtKeepsTheArtworkPalette() {
        assertSame(art, timelinePaletteFor(art, null))
        val themed = timelinePaletteFor(art, TimelineInk.Bright(Color(0xFF6750A4), Color(0xFF625B71), Color(0xFF7D5260)))
        assertEquals(paletteOf(listOf(0xFF6750A4, 0xFF625B71, 0xFF7D5260)), themed)
    }

    private fun app(c: List<Long>) = timelinePaletteFor(art, TimelineInk.App(Color(c[0]), Color(c[1]), Color(c[2])))

    @Test
    fun appThemeAddsNoHueAndNoSaturation() {
        for ((name, colors) in schemes) {
            val p = app(colors)
            for ((from, to) in colors.map { Color(it) }.zip(listOf(p.accentEnd, p.accentStart, p.accentTertiary))) {
                if (saturation(from) >= 0.08f) assertTrue(hueDistance(hue(from), hue(to)) < 3f, "$name: hue moved")
                assertTrue(saturation(to) <= saturation(from) + 0.03f, "$name: more vivid than the app")
            }
        }
    }

    @Test
    fun appThemeAndOneColourReadOverTheDarkBackdropAndKeepTheWashes() {
        val picked = listOf(0xFF000000, 0xFFFFFFFF, 0xFF0000FF, 0xFF765A00, 0xFF8C4A60)
        val palettes = schemes.values.map(::app) + picked.map { timelinePaletteFor(art, TimelineInk.One(Color(it))) }
        for (p in palettes) {
            for (c in listOf(p.accentStart, p.accentEnd, p.accentTertiary, p.nodeRing)) {
                assertTrue(TimelinePaletteResolver.backdropContrast(c) >= TimelinePaletteResolver.MIN_ACCENT_CONTRAST)
            }
            assertEquals(art.ambientWashTop, p.ambientWashTop)
            assertEquals(art.ambientWashBottom, p.ambientWashBottom)
        }
    }

    @Test
    fun oneColourGivesThreeShadesOfItsOwnHue() {
        val p = timelinePaletteFor(art, TimelineInk.One(Color(0xFFE8A33D)))
        val accents = listOf(p.accentStart, p.accentEnd, p.accentTertiary)
        for (c in accents) assertTrue(hueDistance(hue(c), hue(Color(0xFFE8A33D))) < 3f)
        assertEquals(3, accents.map { it.toArgb() }.distinct().size)
    }
}
