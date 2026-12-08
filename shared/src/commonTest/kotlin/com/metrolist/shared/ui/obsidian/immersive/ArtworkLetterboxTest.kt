// MetroLoop (Metrolist fork), GPL-3.0.
// Behaviour after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): letterbox strip of the full-bleed cover.
package com.metrolist.shared.ui.obsidian.immersive

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ArtworkLetterboxTest {
    private val gridSize = 96
    private val black = 0xFF000000.toInt()
    private val picture = 0xFF8844AA.toInt()

    private fun near(
        expected: Float,
        actual: Float,
        message: String = "",
    ) = assertEquals(expected, actual, 0.015f, message)

    /** A grid with [top], [bottom] black rows and [left], [right] black columns around a picture. */
    private fun grid(
        top: Int = 0,
        bottom: Int = 0,
        left: Int = 0,
        right: Int = 0,
        fill: Int = picture,
    ) = IntArray(gridSize * gridSize) { i ->
        val x = i % gridSize
        val y = i / gridSize
        if (y < top || y >= gridSize - bottom || x < left || x >= gridSize - right) black else fill
    }

    private fun detect(
        grid: IntArray,
        width: Int = 480,
        height: Int = 360,
    ) = detectLetterbox(width, height, grid, gridSize, gridSize)

    @Test
    fun aCoverWithoutBarsIsLeftAlone() {
        assertTrue(detect(grid()).isFull)
    }

    @Test
    fun blackBarsAtTheTopAndBottomAreStripped() {
        // 12 of 96 rows is the 12.5 percent bar of a 16:9 frame in a 4:3 image.
        val content = detect(grid(top = 12, bottom = 12))
        // One cell is cut off each stripped side on top of the bar, so no blended row is left.
        near(13f / 96f, content.top)
        near(1f - 13f / 96f, content.bottom)
        near(0f, content.left)
        near(1f, content.right)
    }

    @Test
    fun barsOnOneSideOnlyAreStrippedOnThatSideOnly() {
        val content = detect(grid(top = 10))
        near(11f / 96f, content.top)
        near(1f, content.bottom)
    }

    @Test
    fun pillarboxColumnsAreStrippedToo() {
        val content = detect(grid(left = 14, right = 14), width = 360, height = 480)
        near(15f / 96f, content.left)
        near(1f - 15f / 96f, content.right)
        near(0f, content.top)
        near(1f, content.bottom)
    }

    @Test
    fun aSquareImageIsNeverStrippedEvenWithBlackRows() {
        assertTrue(detect(grid(top = 12, bottom = 12), width = 500, height = 500).isFull)
        // Within 2 percent of square counts as square.
        assertTrue(detect(grid(top = 12, bottom = 12), width = 500, height = 491).isFull)
        // Just outside it does not.
        assertTrue(!detect(grid(top = 12, bottom = 12), width = 500, height = 489).isFull)
    }

    @Test
    fun aBarThatFillsTheWholeScanIsDarkArtNotABar() {
        // Scanning stops 26 percent from the edge (24 rows of 96). A black area that long is the cover itself.
        assertTrue(detect(grid(top = 40)).isFull)
        assertTrue(detect(grid(top = 24)).isFull)
        // One row short of the scan limit is still a bar.
        assertTrue(!detect(grid(top = 23)).isFull)
    }

    @Test
    fun aCompletelyBlackCoverIsLeftAlone() {
        assertTrue(detect(grid(fill = black)).isFull)
    }

    @Test
    fun aNoisyBarStillCounts() {
        val noisy = grid(top = 12)
        // A couple of off-black pixels in the bar rows (JPEG noise) must not hide it.
        noisy[3 * gridSize + 5] = 0xFF303030.toInt()
        val content = detect(noisy)
        near(13f / 96f, content.top)
    }

    @Test
    fun aDarkButNotBlackEdgeIsNotABar() {
        val dim = grid(top = 12)
        for (i in 0 until 12 * gridSize) dim[i] = 0xFF505050.toInt()
        assertTrue(detect(dim).isFull)
    }

    @Test
    fun badInputIsFull() {
        assertTrue(detectLetterbox(0, 0, IntArray(0), gridSize, gridSize).isFull)
        assertTrue(detectLetterbox(480, 360, IntArray(10), gridSize, gridSize).isFull)
    }

    @Test
    fun theStrippedPictureNeverLeavesABarInTheTopOfTheBoxOnAPhone() {
        // End to end for the top-gap case: a letterboxed 4:3 cover into a portrait phone box.
        val content = detect(grid(top = 12, bottom = 12))
        val crop = ImmersiveCrop()
        crop.fill(480f, 360f, 1080f, 1700f, content)
        // Bars occupy image rows 0 to 45 and 315 to 360. The first row the box shows is below the bar.
        assertTrue(crop.top >= 45f, "top row ${crop.top}")
        assertTrue(crop.top + crop.height <= 315f, "bottom row ${crop.top + crop.height}")
        // Without the strip the same box would have shown the bar at its top.
        crop.fill(480f, 360f, 1080f, 1700f)
        assertEquals(0f, crop.top, 0.001f)
    }
}
