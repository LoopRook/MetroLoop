/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T22: which lyrics renderer the host uses. A fork style only ever applies on the portrait phone host, with synced lyrics,
 * and once its renderer has landed; everything else is Metrolist's own view.
 */

package com.metrolist.shared.ui.metroloop.lyrics

import com.metrolist.shared.model.LyricsEntry
import com.metrolist.shared.model.WordTimestamp
import com.metrolist.shared.settings.MetroLoopLyricsStyle
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LyricsHostGateTest {
    private val allReady = MetroLoopLyricsStyle.entries.toSet()

    private fun renderer(
        style: MetroLoopLyricsStyle,
        portraitPhone: Boolean = true,
        synced: Boolean = true,
        ready: Set<MetroLoopLyricsStyle> = allReady,
    ) = resolveLyricsRenderer(style, portraitPhone, synced, ready)

    @Test
    fun eachForkStyleGetsItsOwnRendererOnThePortraitPhoneWithSyncedLyrics() {
        assertEquals(LyricsRenderer.FLUID, renderer(MetroLoopLyricsStyle.FLUID))
        assertEquals(LyricsRenderer.KINETIC, renderer(MetroLoopLyricsStyle.KINETIC))
        assertEquals(LyricsRenderer.TIMELINE, renderer(MetroLoopLyricsStyle.TIMELINE))
    }

    @Test
    fun theMetrolistStyleAlwaysKeepsMetrolistsView() {
        assertEquals(LyricsRenderer.METROLIST, renderer(MetroLoopLyricsStyle.METROLIST))
    }

    @Test
    fun landscapeTabletsAndTheFullscreenSheetKeepMetrolistsView() {
        for (style in MetroLoopLyricsStyle.entries) {
            assertEquals(LyricsRenderer.METROLIST, renderer(style, portraitPhone = false), style.name)
        }
    }

    @Test
    fun unsyncedPlaceholderOrEmptyLyricsKeepMetrolistsView() {
        for (style in MetroLoopLyricsStyle.entries) {
            assertEquals(LyricsRenderer.METROLIST, renderer(style, synced = false), style.name)
        }
    }

    @Test
    fun aStyleWhoseRendererHasNotLandedBehavesAsMetrolist() {
        assertEquals(LyricsRenderer.METROLIST, renderer(MetroLoopLyricsStyle.FLUID, ready = emptySet()))
        assertEquals(LyricsRenderer.METROLIST, renderer(MetroLoopLyricsStyle.KINETIC, ready = setOf(MetroLoopLyricsStyle.FLUID)))
        assertEquals(LyricsRenderer.FLUID, renderer(MetroLoopLyricsStyle.FLUID, ready = setOf(MetroLoopLyricsStyle.FLUID)))
    }

    // ---- what counts as synced lyrics --------------------------------------------------------------------------------

    private fun line(
        time: Long,
        text: String,
    ) = LyricsEntry(time = time, text = text)

    @Test
    fun lineSyncedLyricsCanUseAForkStyle() {
        assertTrue(lyricsCanUseForkStyle(listOf(line(0, "a"), line(4000, "b")), isLoading = false))
    }

    @Test
    fun wordSyncedLyricsCanUseAForkStyle() {
        val words = listOf(WordTimestamp("hi", startTime = 1.0, endTime = 1.5))
        assertTrue(lyricsCanUseForkStyle(listOf(LyricsEntry(time = 1000, text = "hi", words = words)), isLoading = false))
    }

    @Test
    fun emptyBlankAndSingleUntimedLinesFallBack() {
        assertFalse(lyricsCanUseForkStyle(emptyList(), isLoading = false))
        assertFalse(lyricsCanUseForkStyle(listOf(line(0, "")), isLoading = false))
        assertFalse(lyricsCanUseForkStyle(listOf(line(0, "Lyrics not found")), isLoading = false))
        assertFalse(lyricsCanUseForkStyle(listOf(line(0, "a"), line(0, "b")), isLoading = false))
    }

    @Test
    fun lyricsStillLoadingFallBackEvenWhenTheOldOnesWereSynced() {
        assertFalse(lyricsCanUseForkStyle(listOf(line(0, "a"), line(4000, "b")), isLoading = true))
    }

    // ---- the backdrop: only a style that really draws owns it -----------------------------------------------------------

    private fun ownsBackdrop(
        style: MetroLoopLyricsStyle,
        portraitPhone: Boolean = true,
        synced: Boolean = true,
        ready: Set<MetroLoopLyricsStyle> = allReady,
    ) = lyricsOwnsBackdrop(style, portraitPhone, synced, ready)

    @Test
    fun aDrawingKineticOrTimelineOwnsTheBackdropFluidDoesNot() {
        assertTrue(ownsBackdrop(MetroLoopLyricsStyle.KINETIC))
        assertTrue(ownsBackdrop(MetroLoopLyricsStyle.TIMELINE))
        assertFalse(ownsBackdrop(MetroLoopLyricsStyle.FLUID))
    }

    @Test
    fun aStubOrAnyFallbackNeverHidesTheBackdrop() {
        assertFalse(ownsBackdrop(MetroLoopLyricsStyle.KINETIC, ready = emptySet()))
        assertFalse(ownsBackdrop(MetroLoopLyricsStyle.KINETIC, portraitPhone = false))
        assertFalse(ownsBackdrop(MetroLoopLyricsStyle.KINETIC, synced = false))
        assertFalse(ownsBackdrop(MetroLoopLyricsStyle.METROLIST))
    }

    @Test
    fun theDrawnStyleIsNullWhereMetrolistDraws() {
        assertEquals(MetroLoopLyricsStyle.FLUID, drawnForkStyle(MetroLoopLyricsStyle.FLUID, true, true, allReady))
        assertEquals(null, drawnForkStyle(MetroLoopLyricsStyle.FLUID, true, true, emptySet()))
        assertEquals(null, drawnForkStyle(MetroLoopLyricsStyle.FLUID, false, true, allReady))
    }

    // ---- the portrait phone host ---------------------------------------------------------------------------------------

    @Test
    fun aPhoneInPortraitIsTheHost() {
        assertTrue(isLyricsPhonePortraitHost(isTv = false, smallestWidthDp = 411f, isPortrait = true))
    }

    @Test
    fun landscapeTabletsAndTvsAreNot() {
        assertFalse(isLyricsPhonePortraitHost(isTv = false, smallestWidthDp = 411f, isPortrait = false))
        assertFalse(isLyricsPhonePortraitHost(isTv = false, smallestWidthDp = 600f, isPortrait = true))
        assertFalse(isLyricsPhonePortraitHost(isTv = false, smallestWidthDp = 800f, isPortrait = true))
        assertFalse(isLyricsPhonePortraitHost(isTv = true, smallestWidthDp = 411f, isPortrait = true))
    }
}
