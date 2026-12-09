/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T22: the per-style traits the later tasks (backdrop gating, translation) read.
 */

package com.metrolist.shared.ui.metroloop.lyrics

import com.metrolist.shared.settings.MetroLoopLyricsStyle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LyricsStyleTraitsTest {
    @Test
    fun kineticAndTimelineDrawTheirOwnBackdropFluidKeepsTheMesh() {
        assertFalse(traitsOf(MetroLoopLyricsStyle.FLUID).ownsBackdrop)
        for (style in listOf(MetroLoopLyricsStyle.KINETIC, MetroLoopLyricsStyle.TIMELINE)) {
            assertTrue(traitsOf(style).ownsBackdrop, style.name)
        }
    }

    @Test
    fun onlyFluidDrawsATranslationLine() {
        for (style in MetroLoopLyricsStyle.entries) {
            assertEquals(style == MetroLoopLyricsStyle.FLUID, traitsOf(style).showsTranslation, style.name)
        }
    }

    @Test
    fun everyForkStyleOwnsItsLineBlurSoMetrolistsProgressiveBlurIsLocked() {
        for (style in MetroLoopLyricsStyle.entries - MetroLoopLyricsStyle.METROLIST) {
            assertTrue(traitsOf(style).ownsLineBlur, style.name)
        }
    }

    @Test
    fun metrolistsOwnViewOwnsNothing() {
        val traits = traitsOf(MetroLoopLyricsStyle.METROLIST)
        assertFalse(traits.ownsBackdrop)
        assertFalse(traits.ownsLineBlur)
        assertFalse(traits.showsTranslation)
    }

    @Test
    fun everyForkStyleHasItsOwnBrowseAndResume() {
        for (style in MetroLoopLyricsStyle.entries - MetroLoopLyricsStyle.METROLIST) {
            assertTrue(traitsOf(style).supportsBrowse, style.name)
        }
    }
}
