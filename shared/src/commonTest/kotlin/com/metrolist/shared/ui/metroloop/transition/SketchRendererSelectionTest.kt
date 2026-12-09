// MetroLoop (Metrolist fork), GPL-3.0.
// Effect design after Obsidian Music v3.5.1 by Varun (github.com/Varun7009); platform plumbing for the
// shaders ported in SketchWaveShaderSource.kt / PrismShaderSource.kt.
package com.metrolist.shared.ui.metroloop.transition

import com.metrolist.shared.ui.metroloop.morph.PRISM_SHADER_SOURCE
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
    fun incomingCoverStaysUnderOutgoingWipe() {
        for (mode in 1..3) {
            for (p in listOf(0f, 0.25f, 0.5f, 1f)) {
                val state = sketchWaveCompatState(mode, p)
                assertEquals(1f, state.incomingReveal, "mode $mode p $p")
                assertTrue(state.incomingAlpha >= COMPAT_INCOMING_START_ALPHA, "mode $mode p $p")
            }
        }
        assertEquals(1f, sketchWaveCompatState(1, 0f).outgoingReveal)
        assertEquals(0f, sketchWaveCompatState(1, 1f).outgoingReveal)
    }

    @Test
    fun geometryDirectionAndEdges() {
        val f = SKETCH_COMPAT_FEATHER
        val ltrStart = sketchWaveCompatGeometry(0f, 1)
        assertTrue(ltrStart.opaqueOnLeft)
        assertEquals(-f, ltrStart.featherLeft, 1e-6f)
        assertEquals(0f, ltrStart.featherRight, 1e-6f)
        val ltrEnd = sketchWaveCompatGeometry(1f, 1)
        assertEquals(1f, ltrEnd.featherLeft, 1e-6f)
        assertEquals(1f + f, ltrEnd.featherRight, 1e-6f)

        val rtlStart = sketchWaveCompatGeometry(0f, -1)
        assertTrue(!rtlStart.opaqueOnLeft)
        assertEquals(1f, rtlStart.featherLeft, 1e-6f)
        assertEquals(1f + f, rtlStart.featherRight, 1e-6f)
        val rtlEnd = sketchWaveCompatGeometry(1f, -1)
        assertEquals(-f, rtlEnd.featherLeft, 1e-6f)
        assertEquals(0f, rtlEnd.featherRight, 1e-6f)
    }

    @Test
    fun geometryStopsAreOrderedAndMatchMask() {
        for (dir in listOf(1, -1)) {
            for (p in listOf(0f, 0.05f, 0.3f, 0.5f, 0.8f, 1f)) {
                val g = sketchWaveCompatGeometry(p, dir)
                assertTrue(g.featherRight > g.featherLeft)
                assertEquals(SKETCH_COMPAT_FEATHER, g.featherRight - g.featherLeft, 1e-5f)
                // Opaque side is the revealing side: left for +1, right for -1.
                val kept = if (dir > 0) g.maskAt(g.featherLeft - 1f) else g.maskAt(g.featherRight + 1f)
                val cleared = if (dir > 0) g.maskAt(g.featherRight + 1f) else g.maskAt(g.featherLeft - 1f)
                assertEquals(1f, kept)
                assertEquals(0f, cleared)
                for (x in listOf(0f, 0.2f, 0.5f, 0.9f, 1f)) {
                    assertEquals(sketchWaveCompatMask(x, p, dir), g.maskAt(x), 1e-6f)
                }
            }
        }
    }

    @Test
    fun shaderSourcesDeclareTheirUniforms() {
        val sketch =
            mapOf(
                "uArt" to "shader",
                "uSize" to "float2",
                "uProgress" to "float",
                "uMode" to "float",
                "uDir" to "float",
                "uBand" to "float",
                "uGlow" to "float",
            )
        for ((name, type) in sketch) {
            assertTrue(SKETCH_WAVE_SHADER_SOURCE.contains("uniform $type $name;"), name)
        }
        val prism =
            mapOf(
                "uSize" to "float2",
                "uOrigin" to "float2",
                "uProgress" to "float",
                "uColorPrimary" to "half4",
                "uColorAccent" to "half4",
                "uIntensity" to "float",
            )
        for ((name, type) in prism) {
            assertTrue(PRISM_SHADER_SOURCE.contains("uniform $type $name;"), name)
        }
    }
}
