/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T50: the faces of a cube cover, back to front.
 */

package com.metrolist.shared.ui.metroloop.home.b

import com.metrolist.shared.settings.HomeCubeSides
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MixCubeTest {
    @Test
    fun cubeShowsThreeFacesAtRest() {
        val plain = cubeFaces(66f, -8f, 24f, 900f, HomeCubeSides.PLAIN).map { it.kind }
        assertEquals(3, plain.size, "$plain")
        assertTrue(FaceKind.FRONT in plain && FaceKind.TOP in plain && FaceKind.LEFT in plain, "$plain")
        val right = cubeFaces(66f, -8f, -30f, 900f, HomeCubeSides.PLAIN).map { it.kind }
        assertTrue(FaceKind.RIGHT in right && FaceKind.LEFT !in right, "$right")
        val acrylic = cubeFaces(66f, -8f, 24f, 900f, HomeCubeSides.ACRYLIC).map { it.kind }
        assertTrue(FaceKind.BACK in acrylic && FaceKind.GLASS in acrylic, "$acrylic")
        assertEquals(FaceKind.GLASS, acrylic.last(), "glass is drawn on top")
        assertEquals(FaceKind.BACK, acrylic.first(), "back is drawn first")
    }

    @Test
    fun cubeFrontIsAboutItsSize() {
        val front = cubeFaces(66f, 0f, 0f, 900f, HomeCubeSides.PLAIN).first { it.kind == FaceKind.FRONT }
        val xs = front.corners.map { it.x }
        val ys = front.corners.map { it.y }
        assertEquals(4, front.corners.size)
        assertTrue(abs((xs.max() - xs.min()) - 66f) <= 1f, "width ${xs.max() - xs.min()}")
        assertTrue(abs((ys.max() - ys.min()) - 66f) <= 1f, "height ${ys.max() - ys.min()}")
        assertTrue(abs(xs.max() + xs.min()) <= 1f, "centred")
    }

    @Test
    fun coverArtDrawsTheSameFacesAsPlain() {
        val plain = cubeFaces(66f, -8f, 24f, 900f, HomeCubeSides.PLAIN).map { it.kind }
        val art = cubeFaces(66f, -8f, 24f, 900f, HomeCubeSides.COVER_ART).map { it.kind }
        assertEquals(plain, art)
    }

    @Test
    fun theScratchGivesTheSameFacesAsTheList() {
        val scratch = CubeScratch()
        for (sides in HomeCubeSides.entries) {
            for ((rx, ry) in listOf(-8f to 24f, -8f to -30f, 0f to 0f, -4f to 10f)) {
                val list = cubeFaces(66f, rx, ry, 900f, sides)
                cubeFacesInto(scratch, 66f, rx, ry, 900f, sides)
                assertEquals(list.size, scratch.count, "$sides $rx $ry")
                list.forEachIndexed { i, face ->
                    assertEquals(face.kind, scratch.kind(i))
                    face.corners.forEachIndexed { c, corner ->
                        assertEquals(corner.x, scratch.x(i, c), 0.0001f)
                        assertEquals(corner.y, scratch.y(i, c), 0.0001f)
                    }
                }
            }
        }
    }
}
