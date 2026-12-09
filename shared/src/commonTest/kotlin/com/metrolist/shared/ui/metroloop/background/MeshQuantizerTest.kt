// MetroLoop (Metrolist fork), GPL-3.0. Live Background quantiser; pure logic.
package com.metrolist.shared.ui.metroloop.background

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MeshQuantizerTest {
    private fun argb(
        r: Int,
        g: Int,
        b: Int,
        a: Int = 255,
    ) = (a shl 24) or (r shl 16) or (g shl 8) or b

    private fun rgbOf(swatch: MeshSwatch) = Triple((swatch.argb shr 16) and 0xFF, (swatch.argb shr 8) and 0xFF, swatch.argb and 0xFF)

    @Test
    fun emptyAndFullyTransparentGiveNoSwatches() {
        assertTrue(quantizeMeshSwatches(IntArray(0)).isEmpty())
        assertTrue(quantizeMeshSwatches(IntArray(50) { argb(200, 10, 10, a = 0) }).isEmpty())
    }

    @Test
    fun solidImageIsOneSwatchWithAllPixels() {
        val swatches = quantizeMeshSwatches(IntArray(400) { argb(255, 128, 0) })
        assertEquals(1, swatches.size)
        assertEquals(400, swatches[0].population)
        val (r, g, b) = rgbOf(swatches[0])
        assertEquals(255, r)
        assertEquals(132, g) // 128 lands in 5 bit bucket 16, widened back to 132
        assertEquals(0, b)
    }

    @Test
    fun twoColoursKeepTheirPopulationsAndAreOrderedByThem() {
        val pixels = IntArray(100) { if (it < 30) argb(0, 0, 255) else argb(255, 0, 0) }
        val swatches = quantizeMeshSwatches(pixels)
        assertEquals(listOf(70, 30), swatches.map { it.population })
        assertEquals(Triple(255, 0, 0), rgbOf(swatches[0]))
        assertEquals(Triple(0, 0, 255), rgbOf(swatches[1]))
    }

    @Test
    fun noColourIsFilteredOut() {
        // The two traps: near black / near white must survive (no Palette filters), and so must warm oranges.
        val pixels =
            IntArray(300) {
                when (it % 3) {
                    0 -> argb(2, 2, 2)
                    1 -> argb(253, 253, 253)
                    else -> argb(230, 120, 30)
                }
            }
        val swatches = quantizeMeshSwatches(pixels)
        assertEquals(3, swatches.size)
        assertTrue(swatches.any { it.lightness < 0.05f })
        assertTrue(swatches.any { it.lightness > 0.95f })
        val orange = swatches.single { it.saturation > 0.5f }
        assertTrue(orange.hue in 10f..37f, "orange hue is ${orange.hue}")
    }

    @Test
    fun manyColoursAreCutDownToTheLimitWithoutLosingPixels() {
        // 64 x 64 distinct-ish colours: a smooth ramp in all three channels.
        val pixels = IntArray(64 * 64) { argb((it % 64) * 4, (it / 64) * 4, (it % 17) * 15) }
        val swatches = quantizeMeshSwatches(pixels)
        assertTrue(swatches.size in 2..MESH_MAX_SWATCHES, "got ${swatches.size}")
        assertEquals(pixels.size, swatches.sumOf { it.population })
    }

    @Test
    fun theLimitIsHonoured() {
        val pixels = IntArray(64 * 64) { argb((it % 64) * 4, (it / 64) * 4, (it % 17) * 15) }
        assertEquals(8, quantizeMeshSwatches(pixels, maxColors = 8).size)
    }

    @Test
    fun theResultIsDeterministic() {
        val pixels = IntArray(2000) { argb((it * 7) % 256, (it * 13) % 256, (it * 29) % 256) }
        val first = quantizeMeshSwatches(pixels).map { it.argb to it.population }
        val second = quantizeMeshSwatches(pixels).map { it.argb to it.population }
        assertEquals(first, second)
    }
}
