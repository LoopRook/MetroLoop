// MetroLoop (Metrolist fork), GPL-3.0. Live Background palette container and blend; pure logic.
package com.metrolist.shared.ui.metroloop.background

import androidx.compose.ui.graphics.Color
import kotlin.test.Test
import kotlin.test.assertEquals

class MetroLoopMeshPaletteTest {
    @Test
    fun slotAccessFollowsTheFieldOrder() {
        val palette = MeshPalette(Color.Red, Color.Green, Color.Blue, Color.White)
        assertEquals(listOf(Color.Red, Color.Green, Color.Blue, Color.White), (0 until MESH_SLOT_COUNT).map { palette[it] })
    }

    @Test
    fun writeToUsesThreeComponentsPerSlot() {
        val out = FloatArray(12)
        MeshPalette(Color.Red, Color.Green, Color.Blue, Color.White).writeTo(out)
        assertEquals(listOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f, 1f, 1f, 1f), out.toList())
    }

    @Test
    fun writeToHonoursTheOffset() {
        val out = FloatArray(14)
        MonoMeshPalette.writeTo(out, offset = 2)
        assertEquals(0f, out[0])
        assertEquals(MonoMeshPalette.c1.red, out[2])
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

    @Test
    fun scrimDarkensByTheSameFractionAsABlackOverlay() {
        val from = FloatArray(12) { 0.5f }
        val out = FloatArray(12)
        blendMeshComponents(from, from, 1f, out, brightness = 1f - MESH_SCRIM_ALPHA)
        assertEquals(0.5f * 0.7f, out[0], 1e-6f)
        assertEquals(0.3f, MESH_SCRIM_ALPHA)
    }
}
