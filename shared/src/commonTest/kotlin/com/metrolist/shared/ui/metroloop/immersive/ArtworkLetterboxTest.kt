// MetroLoop (Metrolist fork), GPL-3.0.
// Behaviour after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): letterbox strip of the full-bleed cover.
package com.metrolist.shared.ui.metroloop.immersive

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ArtworkLetterboxTest {
    // A 4:3 source sampled to 128 x 96, as the detector gets it.
    private val gridWidth = 128
    private val gridHeight = 96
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
        width: Int = gridWidth,
        height: Int = gridHeight,
    ) = IntArray(width * height) { i ->
        val x = i % width
        val y = i / width
        if (y < top || y >= height - bottom || x < left || x >= width - right) black else fill
    }

    private fun detect(
        grid: IntArray,
        width: Int = 480,
        height: Int = 360,
        gridW: Int = gridWidth,
        gridH: Int = gridHeight,
    ) = detectLetterbox(width, height, grid, gridW, gridH)

    @Test
    fun aCoverWithoutBarsIsLeftAlone() {
        assertTrue(detect(grid()).isFull)
    }

    @Test
    fun matchingBlackBarsAtTheTopAndBottomAreStripped() {
        // 12 of 96 rows is the 12.5 percent bar of a 16:9 frame in a 4:3 image.
        val content = detect(grid(top = 12, bottom = 12))
        // One cell is cut off each stripped side on top of the bar, so no blended row is left.
        near(13f / 96f, content.top)
        near(1f - 13f / 96f, content.bottom)
        near(0f, content.left)
        near(1f, content.right)
    }

    @Test
    fun barsThatDifferByACellOrTwoStillMatch() {
        val content = detect(grid(top = 12, bottom = 13))
        near(13f / 96f, content.top)
        near(1f - 14f / 96f, content.bottom)
    }

    @Test
    fun pillarboxColumnsAreStrippedWhenBothSidesMatch() {
        val content = detect(grid(left = 18, right = 18, width = 96, height = 128), width = 360, height = 480, gridW = 96, gridH = 128)
        near(19f / 96f, content.left)
        near(1f - 19f / 96f, content.right)
        near(0f, content.top)
        near(1f, content.bottom)
    }

    @Test
    fun aBandOnOneEdgeOnlyIsArtworkNotABar() {
        // A black sky, a dark title band: no opposite bar, so nothing is cut.
        assertTrue(detect(grid(top = 12)).isFull)
        assertTrue(detect(grid(bottom = 12)).isFull)
        assertTrue(detect(grid(left = 20), width = 480, height = 360).isFull)
    }

    @Test
    fun twoBandsOfVeryDifferentThicknessAreArtworkNotALetterbox() {
        // A real letterbox is even; 5 rows against 20 is a design, not a bar.
        assertTrue(detect(grid(top = 5, bottom = 20)).isFull)
        assertTrue(detect(grid(top = 3, bottom = 12)).isFull)
    }

    @Test
    fun aDarkBandWithBrightSpecksIsArtworkNotABar() {
        // A night sky at both edges with stars: a few bright cells in every row break the flat black.
        val sky = grid(top = 12, bottom = 12)
        for (y in listOf(2, 5, 8, 10)) for (x in listOf(10, 60, 100)) sky[y * gridWidth + x] = 0xFFFFFFFF.toInt()
        for (y in listOf(86, 90)) for (x in listOf(20, 70, 110)) sky[y * gridWidth + x] = 0xFFFFFFFF.toInt()
        val content = detect(sky)
        // The starry rows are not bars, so the bar is cut short or not at all; it never reaches into the stars' rows.
        assertTrue(content.top <= 2f / 96f, "top ${content.top}")
        assertTrue(content.bottom >= 1f - 6f / 96f, "bottom ${content.bottom}")
    }

    @Test
    fun aDarkButNotBlackBandIsArtwork() {
        val dim = grid(top = 12, bottom = 12)
        for (i in 0 until 12 * gridWidth) dim[i] = 0xFF505050.toInt()
        for (i in (gridHeight - 12) * gridWidth until gridHeight * gridWidth) dim[i] = 0xFF505050.toInt()
        assertTrue(detect(dim).isFull)
    }

    @Test
    fun aRealCoverWithBlackBandsOnBothEdgesButNotUniformIsKept() {
        // Dark bands that are gradients (a vignette) rise above black within a few rows, so only the flat part would count,
        // and that is below the symmetric-bar test here: top is flat for 3 rows, bottom for 12.
        val g = grid(top = 12, bottom = 12)
        for (y in 3 until 12) for (x in 0 until gridWidth) g[y * gridWidth + x] = 0xFF303030.toInt()
        assertTrue(detect(g).isFull)
    }

    @Test
    fun aSquareSourceIsNeverStrippedEvenWithBlackBars() {
        assertTrue(detect(grid(top = 12, bottom = 12), width = 500, height = 500).isFull)
        // Within 2 percent of square counts as square.
        assertTrue(detect(grid(top = 12, bottom = 12), width = 500, height = 491).isFull)
        // Just outside it does not.
        assertFalse(detect(grid(top = 12, bottom = 12), width = 500, height = 489).isFull)
    }

    @Test
    fun aBandThatFillsTheWholeScanIsDarkArtNotABar() {
        // Scanning stops 26 percent from the edge (24 rows of 96). A black area that long is the cover itself.
        assertTrue(detect(grid(top = 40, bottom = 40)).isFull)
        assertTrue(detect(grid(top = 24, bottom = 24)).isFull)
        // One row short of the scan limit is still a bar.
        assertFalse(detect(grid(top = 23, bottom = 23)).isFull)
    }

    @Test
    fun aCompletelyBlackCoverIsLeftAlone() {
        assertTrue(detect(grid(fill = black)).isFull)
    }

    @Test
    fun aSingleOffBlackPixelInABarRowStillCounts() {
        val noisy = grid(top = 12, bottom = 12)
        // One off-black pixel in a 128 cell row (JPEG noise) must not hide it.
        noisy[3 * gridWidth + 5] = 0xFF303030.toInt()
        near(13f / 96f, detect(noisy).top)
    }

    @Test
    fun badInputIsFull() {
        assertTrue(detectLetterbox(0, 0, IntArray(0), gridWidth, gridHeight).isFull)
        assertTrue(detectLetterbox(480, 360, IntArray(10), gridWidth, gridHeight).isFull)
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

    // region keying and the cache

    private val barred = ArtworkContent(0f, 13f / 96f, 1f, 1f - 13f / 96f)

    @Test
    fun aResultIsOnlyEverUsedForTheUrlItWasComputedFor() {
        // The pane is kept while its URL changes from A to B. A's result must not be handed to B.
        assertEquals(barred, resolveLetterbox("a", cached = null, computedUrl = "a", computed = barred))
        assertNull(resolveLetterbox("b", cached = null, computedUrl = "a", computed = barred))
        // Nothing computed yet: unknown, which the pane draws as the whole cover.
        assertNull(resolveLetterbox("a", cached = null, computedUrl = null, computed = null))
    }

    @Test
    fun theCachedResultForTheNewUrlWinsOverWhatWasComputedForTheOldOne() {
        val full = ArtworkContent.Full
        assertEquals(full, resolveLetterbox("b", cached = full, computedUrl = "a", computed = barred))
        // And a cached result for the same URL wins over a stale computed one.
        assertEquals(barred, resolveLetterbox("a", cached = barred, computedUrl = "a", computed = full))
    }

    @Test
    fun theCacheKeepsOneResultPerUrlAndForgetsTheOldest() {
        val cache = LetterboxCache(capacity = 2)
        assertNull(cache.peek("a"))
        cache.put("a", barred)
        cache.put("b", ArtworkContent.Full)
        assertEquals(barred, cache.peek("a"))
        // Reading does not refresh: a is still the oldest, so the third entry evicts it.
        cache.put("c", ArtworkContent.Full)
        assertNull(cache.peek("a"))
        assertEquals(ArtworkContent.Full, cache.peek("b"))
        // Putting a URL again replaces its result and makes it the newest.
        cache.put("b", barred)
        cache.put("d", ArtworkContent.Full)
        assertNull(cache.peek("c"))
        assertEquals(barred, cache.peek("b"))
    }

    @Test
    fun aSkipSequenceCropsEachCoverWithItsOwnBars() {
        // Normal, letterboxed, normal: the pane's URL changes twice. Each cover gets exactly its own result.
        val cache = LetterboxCache()
        cache.put("normal1", ArtworkContent.Full)
        cache.put("video", barred)
        cache.put("normal2", ArtworkContent.Full)
        var computedUrl: String? = null
        var computed: ArtworkContent? = null
        for ((url, expected) in listOf("normal1" to ArtworkContent.Full, "video" to barred, "normal2" to ArtworkContent.Full)) {
            val shown = resolveLetterbox(url, cache.peek(url), computedUrl, computed)
            assertEquals(expected, shown, url)
            computedUrl = url
            computed = shown
        }
    }

    // endregion

    // region the prepared bitmap is not the source

    @Test
    fun aBitmapWithTheSourceAspectKeepsTheFractions() {
        val content = ArtworkContent(0f, 0.125f, 1f, 0.875f, sourceAspect = 4f / 3f)
        val mapped = content.inBitmap(1600, 1200)
        near(0.125f, mapped.top)
        near(0.875f, mapped.bottom)
        near(0f, mapped.left)
    }

    @Test
    fun aPillarboxedCoverIsNotZoomedWhenTheBitmapIsCentreCroppedNarrower() {
        // A 16:9 source with 4:3 content between bars at 0.125 and 0.875. The player's bitmap shows only the middle 31.6 percent
        // of its width (a 9:16 crop), which lies entirely inside the picture, so nothing more may be cut from it.
        val content = ArtworkContent(0.125f, 0f, 0.875f, 1f, sourceAspect = 16f / 9f)
        val mapped = content.inBitmap(1080, 1920)
        near(0f, mapped.left)
        near(1f, mapped.right)
        near(0f, mapped.top)
        near(1f, mapped.bottom)
    }

    @Test
    fun pillarBarsThatReachIntoTheVisibleMiddleAreCutInTheBitmapsOwnSpace() {
        // A 4:3 source with bars 0.3 each side; the bitmap is a 2:3 crop, so it shows [0.25, 0.75] of the width.
        val content = ArtworkContent(0.3f, 0f, 0.7f, 1f, sourceAspect = 4f / 3f)
        val mapped = content.inBitmap(1000, 1500)
        near(0.1f, mapped.left)
        near(0.9f, mapped.right)
    }

    @Test
    fun aBitmapCroppedShorterMapsTheLetterboxRowsIntoItsOwnSpace() {
        // A 4:3 source with bars 0.125 top and bottom; a 2:1 bitmap shows the middle [0.1667, 0.8333] of the height,
        // inside the picture, so it needs no further cut.
        val content = ArtworkContent(0f, 0.125f, 1f, 0.875f, sourceAspect = 4f / 3f)
        val mapped = content.inBitmap(2000, 1000)
        near(0f, mapped.top)
        near(1f, mapped.bottom)
    }

    @Test
    fun anUnknownSourceOrBitmapIsLeftAlone() {
        val content = ArtworkContent(0.1f, 0f, 0.9f, 1f)
        near(0.1f, content.inBitmap(1080, 1920).left)
        val known = ArtworkContent(0.1f, 0f, 0.9f, 1f, sourceAspect = 16f / 9f)
        near(0.1f, known.inBitmap(0, 0).left)
        assertTrue(ArtworkContent.Full.inBitmap(1080, 1920).isFull)
    }

    @Test
    fun aDetectedPillarboxCarriesTheSourceAspectSoItCanBeMapped() {
        val g = grid(left = 18, right = 18, width = 96, height = 128)
        val content = detect(g, width = 360, height = 480, gridW = 96, gridH = 128)
        near(360f / 480f, content.sourceAspect)
    }

    // endregion
}
