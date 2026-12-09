// MetroLoop (Metrolist fork), GPL-3.0.
// Behaviour after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): Kinetic accent colours.
package com.metrolist.shared.ui.metroloop.lyrics.kinetic

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.metrolist.shared.ui.metroloop.background.MeshPalette
import com.metrolist.shared.ui.metroloop.background.MonoMeshPalette
import com.metrolist.shared.ui.metroloop.background.hslToColor
import com.metrolist.shared.ui.metroloop.background.rgbToHsl
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KineticPaletteTest {
    private fun hsl(color: Color) = rgbToHsl(color.toArgb())

    @Test
    fun noColoursGiveTheDefaultPink() {
        assertEquals(KineticPalette.Default, KineticPaletteResolver.resolve(emptyList()))
        assertEquals(KineticPalette.Default, KineticPaletteResolver.resolve(null as MeshPalette?))
        assertEquals(Color(0xFFFF6EC7), KineticPalette.Default.accent)
    }

    @Test
    fun greyArtworkGivesAGreyAccent() {
        for (grey in listOf(0xFF808080, 0xFF202020, 0xFFE0E0E0, 0xFF000000, 0xFFFFFFFF)) {
            val palette = KineticPaletteResolver.resolve(listOf(Color(grey), Color(0xFF404040)))
            val accent = hsl(palette.accent)
            assertTrue(accent[1] < 0.08f, "accent of ${grey.toString(16)} has saturation ${accent[1]}")
            assertTrue(accent[2] in 0.73f..0.89f, "lightness ${accent[2]}")
            assertTrue(hsl(palette.backdropTint)[1] < 0.08f)
        }
    }

    @Test
    fun aColourfulCoverGivesABrightSaturatedAccentOfTheSameHue() {
        val palette = KineticPaletteResolver.resolve(listOf(Color(0xFF2040C0), Color(0xFF30A060)))
        val accent = hsl(palette.accent)
        val source = hsl(Color(0xFF2040C0))
        assertTrue(accent[1] in 0.61f..0.97f, "saturation ${accent[1]}")
        assertTrue(accent[2] in 0.55f..0.73f, "lightness ${accent[2]}")
        assertEquals(source[0], accent[0], 3f)
    }

    @Test
    fun theOutlineIsLighterThanTheAccentAndTheWashIsVeryDark() {
        for (colour in listOf(0xFFC02040, 0xFF20C040, 0xFF4040C0, 0xFFC0C020)) {
            val palette = KineticPaletteResolver.resolve(listOf(Color(colour), Color(0xFF303030)))
            assertTrue(palette.outlineStroke.luminance() > palette.accent.luminance())
            val tint = hsl(palette.backdropTint)
            assertTrue(tint[2] in 0.04f..0.14f, "tint lightness ${tint[2]}")
            assertTrue(tint[1] <= 0.61f)
            val glow = hsl(palette.secondaryGlow)
            assertTrue(glow[2] in 0.23f..0.43f && glow[1] <= 0.86f, "glow $glow")
        }
    }

    @Test
    fun textOnTheAccentAlwaysReachesContrast4Point5() {
        var checked = 0
        for (hue in 0 until 360 step 3) {
            for (saturation in listOf(0f, 0.05f, 0.2f, 0.5f, 0.8f, 1f)) {
                for (lightness in listOf(0.05f, 0.2f, 0.4f, 0.5f, 0.6f, 0.7f, 0.85f, 0.95f)) {
                    val source = hslToColor(hue.toFloat(), saturation, lightness)
                    val palette = KineticPaletteResolver.resolve(listOf(source))
                    val contrast = KineticPaletteResolver.contrastRatio(palette.onAccent, palette.accent)
                    assertTrue(
                        contrast >= 4.5f,
                        "hue $hue s $saturation l $lightness: accent ${palette.accent} ink ${palette.onAccent} contrast $contrast",
                    )
                    checked++
                }
            }
        }
        assertTrue(checked > 2000)
    }

    @Test
    fun inkIsAlwaysFoundForAnyBackgroundEvenInTheMiddleWhereTheTwoInksFail() {
        var usedFallback = false
        for (v in 0..255) {
            val background = Color(v / 255f, v / 255f, v / 255f)
            val ink = KineticPaletteResolver.inkFor(background)
            assertTrue(KineticPaletteResolver.contrastRatio(ink, background) >= 4.5f, "grey $v")
            if (ink == Color(0xFF000000)) usedFallback = true
        }
        assertTrue(usedFallback, "some mid grey needs pure black")
    }

    @Test
    fun theSamePaletteComesBackForTheSameColours() {
        val colours = listOf(Color(0xFF7030A0), Color(0xFFA03070))
        assertEquals(KineticPaletteResolver.resolve(colours), KineticPaletteResolver.resolve(colours))
    }

    @Test
    fun aSingleColourIsUsedForTheGlowToo() {
        val palette = KineticPaletteResolver.resolve(listOf(Color(0xFFC03060)))
        assertEquals(hsl(Color(0xFFC03060))[0], hsl(palette.secondaryGlow)[0], 3f)
    }

    @Test
    fun theMeshPaletteIsReadFromItsFirstTwoColours() {
        val mesh = MeshPalette(Color(0xFFC03060), Color(0xFF30C060), Color(0xFF111111), Color(0xFF222222))
        assertEquals(KineticPaletteResolver.resolve(listOf(mesh.c1, mesh.c2)), KineticPaletteResolver.resolve(mesh))
        // The grey placeholder shown before the artwork is read must not crash and stays neutral.
        val placeholder = KineticPaletteResolver.resolve(MonoMeshPalette)
        assertTrue(KineticPaletteResolver.contrastRatio(placeholder.onAccent, placeholder.accent) >= 4.5f)
    }

    @Test
    fun colourChangesAreAnimatedOver720Milliseconds() {
        assertEquals(720, KineticPaletteResolver.COLOR_ANIM_MS)
    }

    @Test
    fun aBluishGreyCoverKeepsItsHueInTheWashAndTheGlow() {
        val bluishGrey = hslToColor(210f, 0.07f, 0.6f)
        val palette = KineticPaletteResolver.resolve(listOf(bluishGrey, bluishGrey))
        assertTrue(hsl(palette.accent)[1] < 0.08f, "the accent is neutral")
        val tint = hsl(palette.backdropTint)
        val glow = hsl(palette.secondaryGlow)
        assertEquals(210f, tint[0], 25f) // 8-bit rounding of a very dark, barely tinted colour moves the hue a little
        assertEquals(210f, glow[0], 25f)
    }
}
