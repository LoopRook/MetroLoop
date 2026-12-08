package com.metrolist.shared.ui.obsidian.transition

import com.metrolist.shared.ui.obsidian.morph.PRISM_SHADER_SOURCE
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SketchRendererSelectionTest {
    private fun select(
        sdk: Int,
        compiled: Boolean,
        motion: Boolean = true,
        software: Boolean = false,
    ) = selectSketchRenderer(sdk, compiled, motion, software)

    @Test
    fun api32UsesCompat() {
        assertEquals(SketchRenderer.COMPAT, select(32, compiled = false))
        assertEquals(SketchRenderer.COMPAT, select(32, compiled = true))
    }

    @Test
    fun api33CompiledUsesShader() {
        assertEquals(SketchRenderer.SHADER, select(33, compiled = true))
        assertEquals(SketchRenderer.SHADER, select(36, compiled = true))
    }

    @Test
    fun compileFailureUsesCompat() {
        assertEquals(SketchRenderer.COMPAT, select(34, compiled = false))
    }

    @Test
    fun softwareRenderingUsesCompat() {
        assertEquals(SketchRenderer.COMPAT, select(34, compiled = true, software = true))
    }

    @Test
    fun motionOffUsesNone() {
        assertEquals(SketchRenderer.NONE, select(34, compiled = true, motion = false))
        assertEquals(SketchRenderer.NONE, select(30, compiled = false, motion = false))
    }
}

class SketchWaveCompatTest {
    @Test
    fun maskHidesAtStartAndShowsAtEnd() {
        for (dir in listOf(1, -1)) {
            for (x in listOf(0f, 0.5f, 1f)) {
                assertEquals(0f, sketchWaveCompatMask(x, 0f, dir), 1e-6f)
                assertEquals(1f, sketchWaveCompatMask(x, 1f, dir), 1e-6f)
            }
        }
    }

    @Test
    fun maskSweepsInTheGivenDirection() {
        assertTrue(sketchWaveCompatMask(0.1f, 0.5f, 1) > sketchWaveCompatMask(0.9f, 0.5f, 1))
        assertTrue(sketchWaveCompatMask(0.9f, 0.5f, -1) > sketchWaveCompatMask(0.1f, 0.5f, -1))
    }

    @Test
    fun stateEndsOnFullyShownIncomingArt() {
        val end = sketchWaveCompatState(mode = 3, progress = 1f)
        assertEquals(0f, end.outgoingReveal)
        assertEquals(1f, end.incomingReveal)
        assertEquals(1f, end.incomingAlpha, 1e-6f)
        assertEquals(1f, sketchWaveCompatState(0, 0f).outgoingReveal)
    }

    @Test
    fun shaderSourcesDeclareTheirUniforms() {
        for (name in listOf("uArt", "uSize", "uProgress", "uMode", "uDir", "uBand", "uGlow")) {
            assertTrue(SKETCH_WAVE_SHADER_SOURCE.contains(name), name)
        }
        for (name in listOf("uSize", "uOrigin", "uProgress", "uColorPrimary", "uColorAccent", "uIntensity")) {
            assertTrue(PRISM_SHADER_SOURCE.contains(name), name)
        }
    }
}
