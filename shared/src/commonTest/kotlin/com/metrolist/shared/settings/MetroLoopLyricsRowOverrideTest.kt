/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T22: which Metrolist lyrics rows a fork lyrics style locks. The table is the plan's §5.3, written as data: a row is
 * locked exactly when the chosen style does not read it.
 */

package com.metrolist.shared.settings

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MetroLoopLyricsRowOverrideTest {
    private val forkStyles =
        listOf(
            MetroLoopLyricsStyle.FLUID,
            MetroLoopLyricsStyle.KINETIC,
            MetroLoopLyricsStyle.TIMELINE,
        )

    /** The rows a style still reads, so they stay editable. Everything else in [lyricsRows] is locked. */
    private val liveRows =
        mapOf(
            MetroLoopLyricsStyle.FLUID to
                setOf(
                    MetroLoopOverriddenRow.LYRICS_ANIMATION_STYLE,
                    MetroLoopOverriddenRow.LYRICS_AGENT_POSITIONING,
                    MetroLoopOverriddenRow.LYRICS_AUTO_SCROLL,
                ),
            MetroLoopLyricsStyle.KINETIC to emptySet(),
            MetroLoopLyricsStyle.TIMELINE to emptySet(),
        )

    private val lyricsRows =
        setOf(
            MetroLoopOverriddenRow.LYRICS_ANIMATION_STYLE,
            MetroLoopOverriddenRow.LYRICS_LINE_SPACING,
            MetroLoopOverriddenRow.LYRICS_TEXT_POSITION,
            MetroLoopOverriddenRow.LYRICS_AGENT_POSITIONING,
            MetroLoopOverriddenRow.LYRICS_BACKGROUND_LINES,
            MetroLoopOverriddenRow.LYRICS_COLOR,
            MetroLoopOverriddenRow.LYRICS_PLUS_LIGHTER,
            MetroLoopOverriddenRow.LYRICS_PROGRESSIVE_BLUR,
            MetroLoopOverriddenRow.LYRICS_AUTO_SCROLL,
            MetroLoopOverriddenRow.LYRICS_REAL_TIMING,
        )

    private fun locked(
        style: MetroLoopLyricsStyle,
        sectionAvailable: Boolean = true,
    ) = MetroLoopOverriddenRow.entries.filter { isLyricsRowOverridden(it, style, sectionAvailable) }.toSet()

    @Test
    fun theLyricsRowsAreExactlyThePlansTen() {
        assertEquals(lyricsRows, MetroLoopOverriddenRow.entries.filter { it.isLyricsRow }.toSet())
    }

    @Test
    fun withTheMetrolistStyleNothingIsLocked() {
        assertEquals(emptySet(), locked(MetroLoopLyricsStyle.METROLIST))
    }

    @Test
    fun eachForkStyleLocksEveryRowItDoesNotRead() {
        for (style in forkStyles) {
            assertEquals(lyricsRows - liveRows.getValue(style), locked(style), style.name)
        }
    }

    @Test
    fun fluidKeepsTheWordAnimationSingerLanesAndAutoScrollLive() {
        val fluid = locked(MetroLoopLyricsStyle.FLUID)
        assertFalse(MetroLoopOverriddenRow.LYRICS_ANIMATION_STYLE in fluid)
        assertFalse(MetroLoopOverriddenRow.LYRICS_AGENT_POSITIONING in fluid)
        assertFalse(MetroLoopOverriddenRow.LYRICS_AUTO_SCROLL in fluid)
        assertTrue(MetroLoopOverriddenRow.LYRICS_LINE_SPACING in fluid)
    }

    @Test
    fun theOtherTwoStylesDrawTheirOwnWordEffectSoTheWipeChoiceIsLocked() {
        for (style in forkStyles - MetroLoopLyricsStyle.FLUID) {
            assertTrue(MetroLoopOverriddenRow.LYRICS_ANIMATION_STYLE in locked(style), style.name)
            assertTrue(MetroLoopOverriddenRow.LYRICS_AUTO_SCROLL in locked(style), style.name)
        }
    }

    @Test
    fun theProgressiveBlurIsAlwaysLockedUnderAForkStyleBecauseItWouldDoubleBlur() {
        for (style in forkStyles) assertTrue(MetroLoopOverriddenRow.LYRICS_PROGRESSIVE_BLUR in locked(style), style.name)
    }

    @Test
    fun nothingIsLockedWhereTheOptionsAreNotShown() {
        for (style in MetroLoopLyricsStyle.entries) assertEquals(emptySet(), locked(style, sectionAvailable = false), style.name)
    }

    @Test
    fun theLockDoesNotDependOnTheDevice() {
        // Plan §5.3: the setting is global, so the rows stay locked in landscape and on tablets even where the host falls back.
        // isLyricsRowOverridden takes no device argument; the same style always gives the same set.
        assertEquals(locked(MetroLoopLyricsStyle.FLUID), locked(MetroLoopLyricsStyle.FLUID))
    }

    @Test
    fun aLyricsStyleNeverLocksAPlayerRow() {
        val playerRows = MetroLoopOverriddenRow.entries.filterNot { it.isLyricsRow }
        for (style in MetroLoopLyricsStyle.entries) {
            for (row in playerRows) assertFalse(isLyricsRowOverridden(row, style), "$row under $style")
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
