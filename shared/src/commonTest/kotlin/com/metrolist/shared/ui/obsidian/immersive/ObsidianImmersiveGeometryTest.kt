// MetroLoop (Metrolist fork), GPL-3.0.
// Numbers after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): Immersive Player Mode geometry.
package com.metrolist.shared.ui.obsidian.immersive

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ObsidianImmersiveGeometryTest {
    private fun near(
        expected: Float,
        actual: Float,
        message: String = "",
    ) = assertEquals(expected, actual, 0.001f, message)

    @Test
    fun theFadeFollowsTheRecordedStops() {
        val expected = listOf(0f to 1f, 0.5f to 1f, 0.68f to 0.9f, 0.8f to 0.6f, 0.9f to 0.25f, 1f to 0f)
        for ((at, alpha) in expected) near(alpha, immersiveFadeAlpha(at), "at $at")
    }

    @Test
    fun theFadeIsLinearBetweenStopsAndNeverIncreases() {
        near(0.95f, immersiveFadeAlpha(0.59f))
        near(0.75f, immersiveFadeAlpha(0.74f))
        near(0.425f, immersiveFadeAlpha(0.85f))
        var last = 1f
        for (i in 0..100) {
            val a = immersiveFadeAlpha(i / 100f)
            assertTrue(a <= last + 1e-6f, "i=$i")
            last = a
        }
        near(1f, immersiveFadeAlpha(-1f))
        near(0f, immersiveFadeAlpha(2f))
    }

    @Test
    fun theFadeTableHasMatchingLengthsAndStartsAtTheTopEndsAtTheBottom() {
        assertEquals(ImmersiveFadePositions.size, ImmersiveFadeAlphas.size)
        near(0f, ImmersiveFadePositions.first())
        near(1f, ImmersiveFadePositions.last())
    }

    @Test
    fun theMeasuredTitleSetsTheArtHeight() {
        near(536f, expandedArtHeightPx(titleTopPx = 500f, overlapPx = 36f, fallbackPx = 900f, maxPx = 2000f))
        // Not measured yet, or nonsense: the recorded formula.
        near(900f, expandedArtHeightPx(Float.NaN, 36f, 900f, 2000f))
        near(900f, expandedArtHeightPx(0f, 36f, 900f, 2000f))
        // Never taller than the player.
        near(2000f, expandedArtHeightPx(1990f, 36f, 900f, 2000f))
    }

    @Test
    fun cropFillCentresAndKeepsTheAspectRatio() {
        val crop = ImmersiveCrop()
        // A square cover into a tall box: the sides are cropped, the full height is used.
        crop.fill(imageWidth = 1000f, imageHeight = 1000f, dstWidth = 400f, dstHeight = 800f)
        near(500f, crop.width)
        near(1000f, crop.height)
        near(250f, crop.left)
        near(0f, crop.top)
        assertEquals(400f / 800f, crop.width / crop.height, 0.0001f)
        // Into a wide box: the top and bottom are cropped.
        crop.fill(1000f, 1000f, 800f, 400f)
        near(1000f, crop.width)
        near(500f, crop.height)
        near(0f, crop.left)
        near(250f, crop.top)
        // The same aspect ratio uses the whole image.
        crop.fill(1000f, 500f, 400f, 200f)
        near(1000f, crop.width)
        near(500f, crop.height)
    }

    @Test
    fun cropFillSurvivesEmptyInputs() {
        val crop = ImmersiveCrop()
        crop.fill(0f, 0f, 100f, 100f)
        near(0f, crop.width)
        crop.fill(100f, 100f, 0f, 0f)
        near(100f, crop.width)
    }

    @Test
    fun cropFillStaysInsideThePictureAndStillFillsTheWholeBox() {
        // A 4:3 frame (480 x 360) with the picture between rows 45 and 315 (a 16:9 video with bars), into a tall phone box.
        val content = ArtworkContent(0f, 45f / 360f, 1f, 315f / 360f)
        val crop = ImmersiveCrop()
        crop.fill(480f, 360f, dstWidth = 1080f, dstHeight = 1700f, content = content)
        // The box is taller than the picture, so the whole picture height is used and the sides are cropped.
        near(45f, crop.top)
        near(270f, crop.height)
        assertEquals(1080f / 1700f, crop.width / crop.height, 0.0001f)
        // The crop never leaves the picture, so no bar row can reach the box.
        assertTrue(crop.top >= 45f - 0.001f)
        assertTrue(crop.top + crop.height <= 315f + 0.001f)
        assertTrue(crop.left >= 0f)
        assertTrue(crop.left + crop.width <= 480f + 0.001f)
    }

    @Test
    fun aWideBoxCropsTheTopAndBottomOfThePictureNotTheBars() {
        val content = ArtworkContent(0f, 0.125f, 1f, 0.875f)
        val crop = ImmersiveCrop()
        crop.fill(400f, 400f, dstWidth = 800f, dstHeight = 200f, content = content)
        // Picture is 400 x 300; a 4:1 box takes 400 x 100 from its centre, rows 150 to 250.
        near(100f, crop.height)
        near(150f, crop.top)
        assertTrue(crop.top >= 50f && crop.top + crop.height <= 350f)
    }

    @Test
    fun theLayerFadesWithItsProgressAndTheCardIsItsComplement() {
        near(0f, immersiveLayerAlpha(0f))
        near(0.5f, immersiveLayerAlpha(0.5f))
        near(1f, immersiveLayerAlpha(1f))
        near(1f, immersiveLayerAlpha(1.3f))
        for (i in 0..100) {
            val p = i / 100f
            near(1f, immersiveLayerAlpha(p) + immersiveCardAlpha(p), "p=$p")
        }
        // Fully shown art: the card is not seen.
        near(0f, immersiveCardAlpha(1f))
    }
}
