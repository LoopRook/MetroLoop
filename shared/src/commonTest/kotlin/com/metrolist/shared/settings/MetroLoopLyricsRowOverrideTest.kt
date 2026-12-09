/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T22: which Metrolist lyrics rows a fork lyrics style locks. A row is locked only when the style is really drawing (its
 * renderer is ready) and nothing that survives the fork, such as the one-line lyric caption, still reads the value.
 */

package com.metrolist.shared.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MetroLoopLyricsRowOverrideTest {
    private val forkStyles = listOf(MetroLoopLyricsStyle.FLUID, MetroLoopLyricsStyle.KINETIC, MetroLoopLyricsStyle.TIMELINE)
    private val allReady = MetroLoopLyricsStyle.entries.toSet()

    /** The rows only Metrolist's own lyrics view reads. */
    private val lyricsRows =
        setOf(
            MetroLoopOverriddenRow.LYRICS_LINE_SPACING,
            MetroLoopOverriddenRow.LYRICS_TEXT_POSITION,
            MetroLoopOverriddenRow.LYRICS_AGENT_POSITIONING,
            MetroLoopOverriddenRow.LYRICS_BACKGROUND_LINES,
            MetroLoopOverriddenRow.LYRICS_PLUS_LIGHTER,
            MetroLoopOverriddenRow.LYRICS_PROGRESSIVE_BLUR,
            MetroLoopOverriddenRow.LYRICS_AUTO_SCROLL,
            MetroLoopOverriddenRow.LYRICS_REAL_TIMING,
        )

    /** The rows Fluid still reads (singer lanes, Metrolist's auto-scroll rule), so they stay editable there. */
    private val fluidLiveRows = setOf(MetroLoopOverriddenRow.LYRICS_AGENT_POSITIONING, MetroLoopOverriddenRow.LYRICS_AUTO_SCROLL)

    private fun locked(
        style: MetroLoopLyricsStyle,
        ready: Set<MetroLoopLyricsStyle> = allReady,
        sectionAvailable: Boolean = true,
    ) = MetroLoopOverriddenRow.entries.filter { isLyricsRowOverridden(it, style, ready, sectionAvailable) }.toSet()

    @Test
    fun theLyricsRowsAreExactlyTheEightOnlyTheViewReads() {
        assertEquals(lyricsRows, MetroLoopOverriddenRow.entries.filter { it.isLyricsRow }.toSet())
    }

    @Test
    fun theRowsTheCaptionOrTheScrimStillReadAreNotLockableRows() {
        // Word animation, text colour and active-line alignment are read by ActiveLyricsLineContent (the caption) and the
        // contrast scrim, which a fork style does not replace. They have no row here, so no style can lock them.
        val names = MetroLoopOverriddenRow.entries.map { it.name }
        assertTrue(names.none { "ANIMATION" in it || "COLOR" in it || "ACTIVE" in it }, names.toString())
    }

    @Test
    fun withTheMetrolistStyleNothingIsLocked() {
        assertEquals(emptySet(), locked(MetroLoopLyricsStyle.METROLIST))
    }

    @Test
    fun aStyleWhoseRendererIsNotReadyLocksNothing() {
        for (style in forkStyles) {
            assertEquals(emptySet(), locked(style, ready = emptySet()), style.name)
            // Another style being ready does not lock this one.
            val other = forkStyles.first { it != style }
            assertEquals(emptySet(), locked(style, ready = setOf(other)), style.name)
        }
    }

    @Test
    fun aReadyKineticOrTimelineLocksEveryRowOnlyTheViewReads() {
        for (style in listOf(MetroLoopLyricsStyle.KINETIC, MetroLoopLyricsStyle.TIMELINE)) {
            assertEquals(lyricsRows, locked(style), style.name)
        }
    }

    @Test
    fun aReadyFluidKeepsSingerLanesAndAutoScrollLive() {
        assertEquals(lyricsRows - fluidLiveRows, locked(MetroLoopLyricsStyle.FLUID))
        assertFalse(MetroLoopOverriddenRow.LYRICS_AGENT_POSITIONING in locked(MetroLoopLyricsStyle.FLUID))
        assertFalse(MetroLoopOverriddenRow.LYRICS_AUTO_SCROLL in locked(MetroLoopLyricsStyle.FLUID))
    }

    @Test
    fun theProgressiveBlurIsLockedUnderEveryReadyForkStyleBecauseItWouldDoubleBlur() {
        for (style in forkStyles) assertTrue(MetroLoopOverriddenRow.LYRICS_PROGRESSIVE_BLUR in locked(style), style.name)
    }

    @Test
    fun nothingIsLockedWhereTheOptionsAreNotShown() {
        for (style in MetroLoopLyricsStyle.entries) assertEquals(emptySet(), locked(style, sectionAvailable = false), style.name)
    }

    @Test
    fun aLyricsStyleNeverLocksAPlayerRow() {
        val playerRows = MetroLoopOverriddenRow.entries.filterNot { it.isLyricsRow }
        for (style in MetroLoopLyricsStyle.entries) {
            for (row in playerRows) assertFalse(isLyricsRowOverridden(row, style, allReady), "$row under $style")
        }
    }

    @Test
    fun thePlayerOptionsNeverLockALyricsRow() {
        // The two sets of locks are independent: even the MetroLoop preset (all player rows locked) leaves lyrics rows alone.
        for (options in listOf(MetroLoopPresets.Metrolist, MetroLoopPresets.MetroLoop)) {
            for (row in lyricsRows) assertFalse(isOverriddenByMetroLoop(row, options), "$row")
        }
    }
}
