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
    fun expandingNeverMakesTheArtShorterThanTheCardItGrowsFrom() {
        // A short window: the title sits high, so the formula alone would give 300 px, below the card's bottom at 700 px.
        near(700f, expandedArtHeightPx(titleTopPx = 264f, overlapPx = 36f, fallbackPx = 900f, maxPx = 2000f, minPx = 700f))
        // The same floor applies to the fallback.
        near(700f, expandedArtHeightPx(Float.NaN, 36f, 500f, 2000f, minPx = 700f))
        // A taller formula is untouched.
        near(1200f, expandedArtHeightPx(1164f, 36f, 900f, 2000f, minPx = 700f))
        // The player height still wins over the floor.
        near(600f, expandedArtHeightPx(100f, 36f, 900f, 600f, minPx = 700f))
        // No floor measured yet.
        near(300f, expandedArtHeightPx(264f, 36f, 900f, 2000f))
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
    fun rectInterpolationWritesIntoTheOutputWithoutAllocating() {
        val from = ImmersiveRect(10f, 100f, 300f, 390f)
        val to = ImmersiveRect(0f, 0f, 411f, 600f)
        val out = ImmersiveRect()
        lerpRect(from, to, 0f, out)
        near(10f, out.left)
        near(390f, out.bottom)
        lerpRect(from, to, 1f, out)
        near(411f, out.right)
        near(600f, out.height)
        lerpRect(from, to, 0.5f, out)
        near(5f, out.left)
        near(50f, out.top)
    }

    @Test
    fun theCardLeavesAfterTheArtIsOpaque() {
        near(0f, immersiveLayerAlpha(0f))
        near(1f, immersiveLayerAlpha(0.2f))
        near(1f, immersiveLayerAlpha(1f))
        near(1f, immersiveCardAlpha(0f))
        near(1f, immersiveCardAlpha(0.1f))
        near(0f, immersiveCardAlpha(0.6f))
        near(0f, immersiveCardAlpha(1f))
        // Art and card together always cover at least 97 percent, so the background never shows through the hand-off.
        for (i in 0..100) {
            val p = i / 100f
            val covered = 1f - (1f - immersiveLayerAlpha(p)) * (1f - immersiveCardAlpha(p))
            assertTrue(covered >= 0.97f, "p=$p covered=$covered")
        }
    }
}
