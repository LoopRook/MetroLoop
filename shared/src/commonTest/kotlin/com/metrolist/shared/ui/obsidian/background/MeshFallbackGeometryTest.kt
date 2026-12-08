// MetroLoop (Metrolist fork), GPL-3.0. Live Background fallback circles and shader points; pure maths.
package com.metrolist.shared.ui.obsidian.background

import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MeshFallbackGeometryTest {
    private val w = 200f
    private val h = 400f

    private fun assertCenter(
        expectedFractionX: Float,
        expectedFractionY: Float,
        index: Int,
        t: Float,
    ) {
        val c = meshFallbackCenter(index, t, w, h)
        assertEquals(expectedFractionX * w, c.x, 0.01f, "x of circle $index at t=$t")
        assertEquals(expectedFractionY * h, c.y, 0.01f, "y of circle $index at t=$t")
    }

    @Test
    fun centresAtTimeZero() {
        assertCenter(0.5f, 1f, 0, 0f)
        assertCenter(1f, 0.5f, 1, 0f)
        assertCenter(0.5f, 0f, 2, 0f)
    }

    @Test
    fun centresAtTimeOne() {
        // Hand evaluated: sin(.3)=.29552 cos(.4)=.92106 cos(.5)=.87758 sin(.2)=.19867 sin(.4)=.38942 cos(.6)=.82534
        assertCenter(0.64776f, 0.96053f, 0, 1f)
        assertCenter(0.93879f, 0.59933f, 1, 1f)
        assertCenter(0.30529f, 0.08733f, 2, 1f)
    }

    @Test
    fun centresStayInsideTheArea() {
        var t = 0f
        while (t < 60f) {
            for (i in 0 until MESH_FALLBACK_CIRCLES) {
                val c = meshFallbackCenter(i, t, w, h)
                assertTrue(c.x in 0f..w && c.y in 0f..h, "circle $i at t=$t is at $c")
            }
            t += 0.37f
        }
    }

    @Test
    fun radiusFollowsTheLongerSide() {
        assertEquals(320f, meshFallbackRadius(w, h), 1e-4f)
        assertEquals(320f, meshFallbackRadius(h, w), 1e-4f)
    }

    @Test
    fun shaderPointsStartOnTheirOrbits() {
        val out = FloatArray(8)
        meshShaderPoints(0f, out)
        // Point 1: corner (-0.8, -0.8) plus 0.3 * (cos 0, sin 0).
        assertEquals(-0.5f, out[0], 1e-5f)
        assertEquals(-0.8f, out[1], 1e-5f)
    }

    @Test
    fun shaderPointsStayOnAnOrbitAroundTheirCorner() {
        val corners = floatArrayOf(-0.8f, -0.8f, 0.8f, -0.8f, -0.8f, 0.8f, 0.8f, 0.8f)
        val out = FloatArray(8)
        var t = 0f
        while (t < 120f) {
            meshShaderPoints(t, out)
            for (i in 0 until 4) {
                val r = hypot(out[i * 2] - corners[i * 2], out[i * 2 + 1] - corners[i * 2 + 1])
                assertEquals(0.3f, r, 1e-4f, "point $i at t=$t")
            }
            t += 1.3f
        }
    }
}
