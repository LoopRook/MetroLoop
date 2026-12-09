// MetroLoop (Metrolist fork), GPL-3.0. Live Background fallback circles and shader points; pure maths.
package com.metrolist.shared.ui.metroloop.background

import kotlin.math.abs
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
    fun shaderPointsAtTimeZero() {
        val out = FloatArray(8)
        meshShaderPoints(0f, out)
        // x = corner + 0.3 * sin or cos of its own speed; y likewise with the other function, so t = 0 puts sin terms
        // on the corner and cos terms 0.3 away.
        assertEquals(listOf(-0.8f, -0.5f, 1.1f, -0.8f, -0.5f, 0.8f, 0.8f, 1.1f), out.toList())
    }

    @Test
    fun shaderPointsAtTimeOne() {
        val out = FloatArray(8)
        meshShaderPoints(1f, out)
        // Hand evaluated with each point's own x and y speeds: sin(.5)=.47943 cos(.4)=.92106 cos(.6)=.82534
        // cos(.7)=.76484 sin(.6)=.56464 sin(.4)=.38942.
        val expected =
            floatArrayOf(
                -0.8f + 0.3f * 0.47943f,
                -0.8f + 0.3f * 0.92106f,
                0.8f + 0.3f * 0.82534f,
                -0.8f + 0.3f * 0.47943f,
                -0.8f + 0.3f * 0.76484f,
                0.8f + 0.3f * 0.56464f,
                0.8f + 0.3f * 0.38942f,
                0.8f + 0.3f * 0.76484f,
            )
        for (i in expected.indices) assertEquals(expected[i], out[i], 1e-4f, "component $i")
    }

    @Test
    fun shaderPointsStayWithinTheirOrbitBox() {
        val corners = floatArrayOf(-0.8f, -0.8f, 0.8f, -0.8f, -0.8f, 0.8f, 0.8f, 0.8f)
        val out = FloatArray(8)
        var t = 0f
        while (t < 120f) {
            meshShaderPoints(t, out)
            for (i in 0 until 8) assertTrue(abs(out[i] - corners[i]) <= 0.3f + 1e-5f, "component $i at t=$t")
            t += 1.3f
        }
    }

    @Test
    fun pointsDoNotMoveOnACircle() {
        // x and y of a point run at different speeds, so the distance from the corner is not constant.
        val out = FloatArray(8)
        val distances = HashSet<Int>()
        var t = 0f
        while (t < 30f) {
            meshShaderPoints(t, out)
            distances.add(((hypot(out[0] + 0.8f, out[1] + 0.8f)) * 1000).toInt())
            t += 0.5f
        }
        assertTrue(distances.size > 10)
    }
}
