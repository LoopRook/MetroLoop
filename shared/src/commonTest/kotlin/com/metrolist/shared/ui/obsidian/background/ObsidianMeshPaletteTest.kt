// MetroLoop (Metrolist fork), GPL-3.0. Live Background colour slots; pure logic.
package com.metrolist.shared.ui.obsidian.background

import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals

class ObsidianMeshPaletteTest {
    private val red = Color(0.8f, 0.2f, 0.1f)

    private fun assertColor(
        expected: Color,
        actual: Color,
    ) {
        assertEquals(expected.red, actual.red, 2e-3f)
        assertEquals(expected.green, actual.green, 2e-3f)
        assertEquals(expected.blue, actual.blue, 2e-3f)
        assertEquals(1f, actual.alpha)
    }

    @Test
    fun emptyListGivesTheGreySet() {
        assertEquals(MonoMeshPalette, meshPaletteFromGradient(emptyList()))
    }

    @Test
    fun onlyBlackStopsGiveTheGreySet() {
        assertEquals(MonoMeshPalette, meshPaletteFromGradient(listOf(Color.Black, Color(0.02f, 0.02f, 0.03f))))
    }

    @Test
    fun playerGradientDropsItsBlackEndStopAndPadsDarker() {
        val dim = Color(red.red * 0.6f, red.green * 0.6f, red.blue * 0.6f)
        val palette = meshPaletteFromGradient(listOf(red, dim, Color.Black))
        assertColor(red, palette.c1)
        assertColor(dim, palette.c2)
        assertColor(Color(dim.red * 0.6f, dim.green * 0.6f, dim.blue * 0.6f), palette.c3)
        assertColor(Color(dim.red * 0.36f, dim.green * 0.36f, dim.blue * 0.36f), palette.c4)
    }

    @Test
    fun oneColourPadsThreeDarkerSlots() {
        val palette = meshPaletteFromGradient(listOf(red))
        assertColor(red, palette.c1)
        for (slot in 1..3) {
            val before = palette[slot - 1]
            val after = palette[slot]
            assertEquals(before.red * 0.6f, after.red, 2e-3f)
            assertEquals(before.green * 0.6f, after.green, 2e-3f)
            assertEquals(before.blue * 0.6f, after.blue, 2e-3f)
        }
    }

    @Test
    fun fourColoursKeepTheirOrderAndExtrasAreIgnored() {
        val colors = listOf(Color.Red, Color.Green, Color.Blue, Color.Yellow, Color.Cyan)
        val palette = meshPaletteFromGradient(colors)
        assertEquals(listOf(Color.Red, Color.Green, Color.Blue, Color.Yellow), (0 until MESH_SLOT_COUNT).map { palette[it] })
    }

    @Test
    fun translucentColoursBecomeOpaque() {
        val palette = meshPaletteFromGradient(listOf(red.copy(alpha = 0.3f), Color.Green, Color.Blue, Color.Yellow))
        assertEquals(1f, palette.c1.alpha)
        assertEquals(red.red, palette.c1.red, 2e-3f)
    }

    @Test
    fun writeToUsesThreeComponentsPerSlot() {
        val out = FloatArray(12)
        MeshPalette(Color.Red, Color.Green, Color.Blue, Color.White).writeTo(out)
        assertEquals(listOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 1f, 1f, 1f), out.toList())
    }

    @Test
    fun blendEndpointsMidpointAndClamp() {
        val from = FloatArray(12) { 0.2f }
        val to = FloatArray(12) { 0.8f }
        val out = FloatArray(12)
        blendMeshComponents(from, to, 0f, out)
        assertEquals(0.2f, out[0], 1e-6f)
        blendMeshComponents(from, to, 1f, out)
        assertEquals(0.8f, out[11], 1e-6f)
        blendMeshComponents(from, to, 0.5f, out)
        assertEquals(0.5f, out[5], 1e-6f)
        blendMeshComponents(from, to, 2f, out)
        assertEquals(0.8f, out[0], 1e-6f)
        blendMeshComponents(from, to, -1f, out)
        assertEquals(0.2f, out[0], 1e-6f)
    }
}
