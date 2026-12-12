/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T51: pure parallax numbers for "New this week".
 */

package com.metrolist.shared.ui.metroloop.home.b

import kotlin.test.Test
import kotlin.test.assertEquals

class NewSlabsTest {
    private val starts = listOf(0f, 146.3f, 271.1f)

    @Test
    fun giantWordsSlideOneWordPerCard() {
        assertEquals(0f, giantOffset(0f, starts), 0.001f)
        assertEquals(0f, giantOffset(-50f, starts), 0.001f)
        assertEquals(-146.3f, giantOffset(338f, starts), 0.01f)
        assertEquals(-208.7f, giantOffset(507f, starts), 0.01f)
        assertEquals(-271f, giantOffset(2000f, starts), 0.2f)
        assertEquals(0f, giantOffset(338f, emptyList()))
        assertEquals(0f, giantOffset(338f, listOf(0f)))
    }

    @Test
    fun picturesSlowCaptionsFast() {
        assertEquals(-20f to 46f, slabShift(1, 0f))
        assertEquals(0f to 0f, slabShift(1, 338f))
        assertEquals(20f to -46f, slabShift(0, 338f))
        assertEquals(0f to 0f, slabShift(0, 0f))

        assertEquals(-20f, slabPictureShift(1, 0f))
        assertEquals(46f, slabCaptionShift(1, 0f))
        assertEquals(0f.toBits(), slabPictureShift(1, 338f).toBits())
        assertEquals(0f.toBits(), slabCaptionShift(1, 338f).toBits())
    }
}
