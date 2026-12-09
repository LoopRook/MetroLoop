// MetroLoop (Metrolist fork), GPL-3.0. Live Background colour choice (spec 4.2); pure logic over swatch lists.
package com.metrolist.shared.ui.metroloop.background

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MeshColorSelectionTest {
    private fun swatch(
        h: Float,
        s: Float,
        l: Float,
        pop: Int,
    ) = MeshSwatch(hslToColor(h, s, l).toArgb(), pop)

    private fun grey(
        v: Int,
        pop: Int = 10,
    ) = MeshSwatch((0xFF shl 24) or (v shl 16) or (v shl 8) or v, pop)

    private fun assertColor(
        expected: Color,
        actual: Color,
        message: String? = null,
    ) {
        assertEquals(expected.red, actual.red, 2e-3f, message)
        assertEquals(expected.green, actual.green, 2e-3f, message)
        assertEquals(expected.blue, actual.blue, 2e-3f, message)
        assertEquals(1f, actual.alpha)
    }

    // --- HSL maths ---

    @Test
    fun rgbToHslKnownColours() {
        val red = rgbToHsl(0xFFFF0000.toInt())
        assertEquals(listOf(0f, 1f, 0.5f), red.toList())
        val green = rgbToHsl(0xFF00FF00.toInt())
        assertEquals(120f, green[0], 1e-3f)
        val grey = rgbToHsl(0xFF808080.toInt())
        assertEquals(0f, grey[1])
        assertEquals(128 / 255f, grey[2], 1e-4f)
    }

    @Test
    fun hslRoundTripsThroughArgb() {
        for (h in listOf(0f, 25f, 90f, 200f, 275f, 330f)) {
            val back = rgbToHsl(hslToColor(h, 0.7f, 0.45f).toArgb())
            assertEquals(h, back[0], 1.5f, "hue $h")
            assertEquals(0.7f, back[1], 0.02f)
            assertEquals(0.45f, back[2], 0.01f)
        }
    }

    @Test
    fun hueDistanceWrapsAround() {
        assertEquals(20f, hueDistance(350f, 10f))
        assertEquals(180f, hueDistance(0f, 180f))
        assertEquals(0f, hueDistance(77f, 77f))
    }

    // --- distinctness thresholds ---

    @Test
    fun farHuesAreAlwaysDistinct() {
        assertTrue(isDistinctMeshColor(10f, 0.5f, 40f, 0.5f))
        assertTrue(isDistinctMeshColor(10f, 0.5f, 36f, 0.5f)) // 26 degrees exactly
    }

    @Test
    fun hueJustUnder26NeedsALightnessGap() {
        assertFalse(isDistinctMeshColor(10f, 0.5f, 35.9f, 0.5f))
        assertFalse(isDistinctMeshColor(10f, 0.5f, 25f, 0.60f)) // 15 degrees, gap .10
        assertTrue(isDistinctMeshColor(10f, 0.5f, 25f, 0.73f)) // 15 degrees, gap .23
        assertFalse(isDistinctMeshColor(10f, 0.5f, 25f, 0.71f)) // 15 degrees, gap .21
    }

    @Test
    fun hueUnder14NeedsTheBigLightnessGap() {
        assertFalse(isDistinctMeshColor(10f, 0.5f, 20f, 0.75f)) // 10 degrees, gap .25
        assertTrue(isDistinctMeshColor(10f, 0.5f, 20f, 0.83f)) // 10 degrees, gap .33
        assertFalse(isDistinctMeshColor(10f, 0.5f, 10f, 0.81f)) // same hue, gap .31
        assertTrue(isDistinctMeshColor(10f, 0.5f, 10f, 0.17f)) // same hue, gap .33
    }

    @Test
    fun hueDifferenceUsesTheShortWayRound() {
        assertFalse(isDistinctMeshColor(350f, 0.5f, 10f, 0.55f)) // 20 degrees apart, gap .05
        assertTrue(isDistinctMeshColor(350f, 0.5f, 10f, 0.75f)) // 20 degrees apart, gap .25
    }

    // --- scoring ---

    @Test
    fun lightnessWeightTable() {
        assertEquals(0.15f, meshLightnessWeight(0.05f))
        assertEquals(0.65f, meshLightnessWeight(0.10f))
        assertEquals(0.65f, meshLightnessWeight(0.24f))
        assertEquals(1f, meshLightnessWeight(0.25f))
        assertEquals(1f, meshLightnessWeight(0.75f))
        assertEquals(0.65f, meshLightnessWeight(0.80f))
        assertEquals(0.65f, meshLightnessWeight(0.92f))
        assertEquals(0.20f, meshLightnessWeight(0.95f))
    }

    @Test
    fun scoreIsPopulationTimesSaturationTermTimesWeight() {
        val s = swatch(120f, 0.5f, 0.5f, 100)
        assertEquals(100 * (s.saturation * s.saturation + 0.15f) * 1f, meshSwatchScore(s), 1e-3f)
    }

    // --- Palette's vibrant / dominant picks ---

    @Test
    fun vibrantPrefersASaturatedMidLightnessSwatchOverABiggerDullOne() {
        val dull = swatch(30f, 0.2f, 0.5f, 900)
        val vivid = swatch(200f, 0.8f, 0.5f, 100)
        assertEquals(vivid.argb, vibrantSwatch(listOf(dull, vivid))?.argb)
    }

    @Test
    fun vibrantIsNullWhenNothingQualifies() {
        assertNull(vibrantSwatch(emptyList()))
        // Too dull, too dark, and a grey: none is saturated with mid lightness.
        assertNull(vibrantSwatch(listOf(swatch(30f, 0.2f, 0.5f, 10), swatch(200f, 0.9f, 0.1f, 10), grey(30))))
    }

    @Test
    fun aLightVibrantSwatchIsNotReusedAsTheVibrantOne() {
        // L .62 qualifies for both targets; light vibrant takes it first, so vibrant has nothing left.
        assertNull(vibrantSwatch(listOf(swatch(10f, 0.9f, 0.62f, 100))))
        val other = swatch(220f, 0.7f, 0.45f, 50)
        assertEquals(other.argb, vibrantSwatch(listOf(swatch(10f, 0.9f, 0.62f, 100), other))?.argb)
    }

    @Test
    fun dominantIsTheMostPopulous() {
        val a = swatch(10f, 0.5f, 0.5f, 10)
        val b = swatch(100f, 0.5f, 0.5f, 99)
        assertEquals(b.argb, dominantSwatch(listOf(a, b))?.argb)
        assertNull(dominantSwatch(emptyList()))
    }

    // --- selection ---

    @Test
    fun emptyListGivesTheGreySet() {
        assertEquals(MonoMeshPalette, selectMeshColors(emptyList()))
    }

    @Test
    fun monochromeCoverBuildsALightnessRamp() {
        // L = .078 .275 .471 .667 .863: targets .7765 -> 220, .54 -> 120, .3137 -> 70, .0863 -> 20.
        val palette = selectMeshColors(listOf(grey(120), grey(220), grey(20), grey(170), grey(70)))
        assertColor(Color(220 / 255f, 220 / 255f, 220 / 255f), palette.c1)
        assertColor(Color(120 / 255f, 120 / 255f, 120 / 255f), palette.c2)
        assertColor(Color(70 / 255f, 70 / 255f, 70 / 255f), palette.c3)
        assertColor(Color(20 / 255f, 20 / 255f, 20 / 255f), palette.c4)
    }

    @Test
    fun monochromeKeepsTheSwatchesRealTint() {
        // A faintly blue grey: saturation about .05, still the mono branch, and the colour is not replaced by a grey.
        val tinted = MeshSwatch((0xFF shl 24) or (128 shl 16) or (128 shl 8) or 140, 10)
        val palette = selectMeshColors(listOf(tinted))
        assertColor(Color(128 / 255f, 128 / 255f, 140 / 255f), palette.c1)
        assertColor(Color(128 / 255f, 128 / 255f, 140 / 255f), palette.c4)
    }

    @Test
    fun aCoverJustPastTheMonochromeLimitTakesTheColourfulBranch() {
        // (128,128,160) has HSL saturation about .144 > .14: not mono. One swatch, so slot 2 is synthesised.
        val tinted = MeshSwatch((0xFF shl 24) or (128 shl 16) or (128 shl 8) or 160, 10)
        assertTrue(tinted.saturation > MONO_MAX_SATURATION)
        val palette = selectMeshColors(listOf(tinted))
        assertColor(Color(tinted.argb), palette.c1)
        val expectedC2 = hslToColor(tinted.hue, maxOf(tinted.saturation, 0.40f), (tinted.lightness + 0.25f).coerceIn(0.45f, 0.75f))
        assertColor(expectedC2, palette.c2)
    }

    @Test
    fun twoHueCoverGivesTwoHuesNotOneHueFourTimes() {
        val orange = swatch(25f, 0.85f, 0.5f, 500)
        val blue = swatch(215f, 0.8f, 0.45f, 300)
        val navy = swatch(220f, 0.6f, 0.10f, 200)
        val cream = swatch(50f, 0.3f, 0.85f, 100)
        val palette = selectMeshColors(listOf(cream, navy, blue, orange))
        assertColor(Color(orange.argb), palette.c1, "vibrant first")
        assertColor(Color(blue.argb), palette.c2, "next best score and distinct")
        assertColor(Color(navy.argb), palette.c3, "same hue as blue but a big lightness gap")
        assertColor(Color(cream.argb), palette.c4, "25 degrees from orange with a big lightness gap")
    }

    @Test
    fun theFirstColourIsTheVibrantSwatchNotTheTopScore() {
        val bigDull = swatch(30f, 0.15f, 0.5f, 5000)
        val vivid = swatch(200f, 0.9f, 0.5f, 100)
        assertTrue(meshSwatchScore(bigDull) > meshSwatchScore(vivid))
        val palette = selectMeshColors(listOf(bigDull, vivid))
        assertColor(Color(vivid.argb), palette.c1)
    }

    @Test
    fun withNoVibrantSwatchTheDominantOneLeads() {
        val dominant = swatch(30f, 0.2f, 0.5f, 500)
        val other = swatch(200f, 0.25f, 0.3f, 50)
        val palette = selectMeshColors(listOf(other, dominant))
        assertColor(Color(dominant.argb), palette.c1)
    }

    @Test
    fun swatchesTooCloseToAChosenColourAreSkipped() {
        val a = swatch(100f, 0.8f, 0.5f, 500)
        val nearA = swatch(105f, 0.8f, 0.55f, 400) // 5 degrees, gap .05: not distinct from a
        val far = swatch(300f, 0.7f, 0.5f, 100)
        val palette = selectMeshColors(listOf(a, nearA, far))
        assertColor(Color(a.argb), palette.c1)
        assertColor(Color(far.argb), palette.c2)
    }

    @Test
    fun oneSwatchIsPaddedInHslWithAHueShiftOnSlotThree() {
        val only = swatch(200f, 0.6f, 0.4f, 100)
        val palette = selectMeshColors(listOf(only))
        assertColor(Color(only.argb), palette.c1)

        val h1 = only.hue
        val s2 = maxOf(only.saturation, 0.40f)
        val l2 = (only.lightness + 0.25f).coerceIn(0.45f, 0.75f)
        assertColor(hslToColor(h1, s2, l2), palette.c2, "slot 2")
        assertColor(hslToColor(h1 + 18f, s2.coerceIn(0.35f, 0.85f), (l2 * 0.75f).coerceIn(0.20f, 0.45f)), palette.c3, "slot 3")
        assertColor(hslToColor(h1, only.saturation.coerceIn(0.25f, 0.65f), 0.12f), palette.c4, "slot 4")
    }

    @Test
    fun twoSwatchesPadSlotsThreeAndFourFromTheSecondAndFirst() {
        val a = swatch(10f, 0.8f, 0.5f, 300)
        val b = swatch(190f, 0.7f, 0.6f, 200)
        val palette = selectMeshColors(listOf(a, b))
        assertColor(Color(a.argb), palette.c1)
        assertColor(Color(b.argb), palette.c2)
        assertColor(
            hslToColor(b.hue + 18f, b.saturation.coerceIn(0.35f, 0.85f), (b.lightness * 0.75f).coerceIn(0.20f, 0.45f)),
            palette.c3,
        )
        assertColor(hslToColor(a.hue, a.saturation.coerceIn(0.25f, 0.65f), 0.12f), palette.c4)
    }

    @Test
    fun paddedColoursAreOpaqueAndInRange() {
        val palette = selectMeshColors(listOf(swatch(355f, 0.9f, 0.5f, 10)))
        for (slot in 0 until MESH_SLOT_COUNT) {
            val c = palette[slot]
            assertEquals(1f, c.alpha)
            assertTrue(c.red in 0f..1f && c.green in 0f..1f && c.blue in 0f..1f)
        }
    }

    // --- crossfade url ---

    @Test
    fun theMeshKeepsTheOutgoingArtworkUntilTheMixPassesThirtyFivePercent() {
        assertEquals("a", resolveMeshArtworkUrl("a", "b", 0f))
        assertEquals("a", resolveMeshArtworkUrl("a", "b", 0.35f))
        assertEquals("b", resolveMeshArtworkUrl("a", "b", 0.351f))
        assertEquals("b", resolveMeshArtworkUrl("a", "b", 1f))
    }

    @Test
    fun noCrossfadeOrSameArtworkKeepsTheCurrentOne() {
        assertEquals("a", resolveMeshArtworkUrl("a", null, 0.9f))
        assertEquals("a", resolveMeshArtworkUrl("a", "a", 0.9f))
        assertNull(resolveMeshArtworkUrl(null, null, 0.9f))
    }
}
