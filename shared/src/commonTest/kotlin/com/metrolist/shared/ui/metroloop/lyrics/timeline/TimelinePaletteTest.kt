// MetroLoop (Metrolist fork), GPL-3.0.
// Behaviour after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): Timeline colours from the artwork.
package com.metrolist.shared.ui.metroloop.lyrics.timeline

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.metrolist.shared.ui.metroloop.background.hslToColor
import com.metrolist.shared.ui.metroloop.background.hueDistance
import com.metrolist.shared.ui.metroloop.background.rgbToHsl
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TimelinePaletteTest {
    private fun hsl(
        h: Float,
        s: Float,
        l: Float,
    ) = hslToColor(h, s, l)

    private fun hueOf(c: Color) = rgbToHsl(c.toArgb())[0]

    private fun satOf(c: Color) = rgbToHsl(c.toArgb())[1]

    private fun lightOf(c: Color) = rgbToHsl(c.toArgb())[2]

    private fun all(p: TimelinePalette) =
        listOf(p.accentStart, p.accentEnd, p.accentTertiary, p.nodeRing, p.nodeCore, p.haloGlow, p.ambientWashTop, p.ambientWashBottom)

    @Test
    fun noArtworkColoursGiveTheDefaultPalette() {
        assertEquals(TimelinePaletteResolver.Default, TimelinePaletteResolver.fromMeshColors(emptyList()))
    }

    @Test
    fun greyArtworkGivesGreyAccentsAndAWhiteRing() {
        val p = TimelinePaletteResolver.fromMeshColors(listOf(hsl(0f, 0f, 0.3f), hsl(0f, 0f, 0.5f), hsl(0f, 0f, 0.2f), hsl(0f, 0f, 0.7f)))
        listOf(p.accentStart, p.accentEnd, p.accentTertiary).forEach { assertTrue(satOf(it) < 0.02f, "grey accent") }
        assertEquals(Color.White, p.nodeRing)
        assertTrue(lightOf(p.accentEnd) > lightOf(p.accentTertiary) && lightOf(p.accentTertiary) > lightOf(p.accentStart))
    }

    @Test
    fun aColourfulArtworkGivesVividBrightAccents() {
        val p =
            TimelinePaletteResolver.fromMeshColors(
                listOf(hsl(210f, 0.7f, 0.5f), hsl(330f, 0.6f, 0.5f), hsl(260f, 0.4f, 0.25f), hsl(30f, 0.5f, 0.4f)),
            )
        for (c in listOf(p.accentStart, p.accentEnd, p.accentTertiary)) {
            assertTrue(satOf(c) >= 0.8f, "saturated")
            assertTrue(lightOf(c) in 0.58f..0.8f, "bright enough for a dark stage, got ${lightOf(c)}")
        }
    }

    @Test
    fun aYellowIsPassedOverForAnEqualColour() {
        val yellow = hsl(52f, 0.9f, 0.52f)
        val teal = hsl(185f, 0.8f, 0.52f)
        val p = TimelinePaletteResolver.fromMeshColors(listOf(hsl(52f, 0.9f, 0.52f), yellow, teal, yellow))
        assertTrue(hueDistance(hueOf(p.accentEnd), 185f) < 6f, "the teal wins, hue ${hueOf(p.accentEnd)}")
    }

    @Test
    fun yellowStillWinsWhenItIsTheOnlyColourfulSwatch() {
        val yellow = hsl(52f, 0.9f, 0.52f)
        val g = hsl(0f, 0f, 0.3f)
        val p = TimelinePaletteResolver.fromMeshColors(listOf(g, yellow, g, g))
        assertTrue(hueDistance(hueOf(p.accentEnd), 52f) < 6f)
    }

    @Test
    fun theStartAccentKeepsItsOwnHueWhenItAlreadyContrasts() {
        // 310 scores best (it is far from the first colour's hue 200), so it is the end accent; the start is the 200 swatch
        val p =
            TimelinePaletteResolver.fromMeshColors(
                listOf(hsl(200f, 0.8f, 0.5f), hsl(200f, 0.8f, 0.5f), hsl(310f, 0.8f, 0.5f), hsl(200f, 0.8f, 0.5f)),
            )
        assertTrue(hueDistance(hueOf(p.accentEnd), 310f) < 6f, "end hue ${hueOf(p.accentEnd)}")
        assertTrue(hueDistance(hueOf(p.accentStart), 200f) < 6f, "start keeps its own hue, got ${hueOf(p.accentStart)}")
    }

    @Test
    fun theStartAccentIsTurnedEightyFourDegreesFromTheEndWhenItWouldNotContrast() {
        val same = hsl(200f, 0.8f, 0.5f)
        val p = TimelinePaletteResolver.fromMeshColors(listOf(same, same, same, same))
        assertTrue(
            hueDistance(hueOf(p.accentStart), (hueOf(p.accentEnd) + 84f) % 360f) < 6f,
            "start ${hueOf(p.accentStart)} end ${hueOf(p.accentEnd)}",
        )
    }

    @Test
    fun theTertiaryIsFarInHueFromBothOthersEvenWhenTheArtworkHasOneHue() {
        val one = hsl(120f, 0.8f, 0.5f)
        val p = TimelinePaletteResolver.fromMeshColors(listOf(one, one, one, one))
        assertTrue(hueDistance(hueOf(p.accentTertiary), hueOf(p.accentEnd)) >= 42f)
        assertTrue(hueDistance(hueOf(p.accentTertiary), hueOf(p.accentStart)) >= 42f)
    }

    @Test
    fun theTertiaryTakesAFarSwatchWhenTheArtworkHasOne() {
        val p =
            TimelinePaletteResolver.fromMeshColors(
                listOf(hsl(10f, 0.8f, 0.5f), hsl(10f, 0.8f, 0.5f), hsl(130f, 0.8f, 0.5f), hsl(250f, 0.8f, 0.5f)),
            )
        val hues = listOf(hueOf(p.accentStart), hueOf(p.accentEnd), hueOf(p.accentTertiary))
        for (a in hues.indices) for (b in hues.indices) if (a < b) assertTrue(hueDistance(hues[a], hues[b]) >= 42f, "hues $hues")
    }

    @Test
    fun theRingAndHaloShareTheEndAccentsHue() {
        val p =
            TimelinePaletteResolver.fromMeshColors(
                listOf(hsl(280f, 0.7f, 0.5f), hsl(280f, 0.7f, 0.4f), hsl(280f, 0.5f, 0.3f), hsl(280f, 0.6f, 0.45f)),
            )
        assertTrue(hueDistance(hueOf(p.nodeRing), hueOf(p.accentEnd)) < 6f)
        assertTrue(hueDistance(hueOf(p.haloGlow), hueOf(p.accentEnd)) < 6f)
        assertTrue(lightOf(p.nodeRing) <= 0.93f)
    }

    @Test
    fun theWashesAreDarkAndNotTooSaturated() {
        val p =
            TimelinePaletteResolver.fromMeshColors(
                listOf(hsl(20f, 1f, 0.6f), hsl(40f, 1f, 0.6f), hsl(60f, 1f, 0.7f), hsl(80f, 1f, 0.6f)),
            )
        for (c in listOf(p.ambientWashTop, p.ambientWashBottom)) {
            assertTrue(lightOf(c) <= 0.14f, "dark wash")
            assertTrue(satOf(c) <= 0.6f, "saturation cap")
        }
    }

    @Test
    fun everyColourIsOpaqueAndFewerThanFourMeshColoursWork() {
        for (mesh in listOf(
            listOf(hsl(10f, 0.7f, 0.5f)),
            listOf(hsl(10f, 0.7f, 0.5f), hsl(100f, 0.7f, 0.5f)),
            listOf(Color.Black, Color.White, Color.Black),
        )) {
            all(TimelinePaletteResolver.fromMeshColors(mesh)).forEach { assertEquals(1f, it.alpha) }
        }
    }

    @Test
    fun theSameArtworkAlwaysGivesTheSamePalette() {
        val mesh = listOf(hsl(10f, 0.7f, 0.5f), hsl(100f, 0.7f, 0.5f), hsl(200f, 0.7f, 0.5f), hsl(300f, 0.7f, 0.5f))
        assertEquals(TimelinePaletteResolver.fromMeshColors(mesh), TimelinePaletteResolver.fromMeshColors(mesh))
    }

    @Test
    fun theTrackColourCyclesThroughTheThreeAccents() {
        val p = TimelinePaletteResolver.Default
        assertEquals(p.accentStart, p.phraseColor(0))
        assertEquals(p.accentEnd, p.phraseColor(1))
        assertEquals(p.accentTertiary, p.phraseColor(2))
        assertEquals(p.accentStart, p.phraseColor(3))
        assertEquals(p.accentTertiary, p.phraseColor(-1))
    }

    @Test
    fun theWordTintCyclesInItsOwnOrder() {
        // The original tints the words start, tertiary, end (the tracks go start, end, tertiary).
        val p = TimelinePaletteResolver.Default
        assertEquals(p.accentStart, p.wordAccent(0))
        assertEquals(p.accentTertiary, p.wordAccent(1))
        assertEquals(p.accentEnd, p.wordAccent(2))
        assertEquals(p.accentStart, p.wordAccent(3))
        assertEquals(p.accentEnd, p.wordAccent(-1))
    }
}
