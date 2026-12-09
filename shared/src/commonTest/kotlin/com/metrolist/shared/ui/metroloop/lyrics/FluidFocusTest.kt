// MetroLoop (Metrolist fork), GPL-3.0.
// Behaviour after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): the Fluid lyrics style's pure rules.
package com.metrolist.shared.ui.metroloop.lyrics

import com.metrolist.shared.ui.metroloop.lyrics.core.LineAlign
import com.metrolist.shared.ui.metroloop.lyrics.core.LineTiming
import com.metrolist.shared.ui.metroloop.lyrics.core.LyricsMotionTokens
import com.metrolist.shared.ui.metroloop.lyrics.core.StyledLine
import com.metrolist.shared.ui.metroloop.lyrics.core.StyledRow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class FluidFocusTest {
    private fun line(
        index: Int,
        start: Long,
        end: Long,
        align: LineAlign = LineAlign.START,
    ): StyledRow =
        StyledRow.Line(
            StyledLine(
                index = index,
                startMs = start,
                endMs = end,
                text = "line $index",
                words = emptyList(),
                timing = LineTiming.LINE,
                agent = null,
                align = align,
                isBackground = false,
                backing = null,
                translation = null,
                romanized = null,
            ),
        )

    private fun gap(
        start: Long,
        end: Long,
    ): StyledRow = StyledRow.Gap(start, end)

    // lines with short pauses, then a gap, then a last line
    private val song =
        listOf(
            line(0, 1000, 2000),
            line(1, 2400, 3400),
            gap(3400, 8000),
            line(2, 8000, 9000),
        )

    // ---- active rows

    @Test
    fun nothingIsLitBeforeTheFirstRow() {
        assertEquals(emptyList(), fluidActiveRows(song, 500))
        assertEquals(-1, fluidLatestStarted(song, 500))
    }

    @Test
    fun theLatestStartedRowStaysLitThroughAPauseUntilTheNextStarts() {
        // line 0 ended at 2000, line 1 starts at 2400
        assertEquals(listOf(0), fluidActiveRows(song, 2200))
        assertEquals(listOf(1), fluidActiveRows(song, 2400))
    }

    @Test
    fun anOverlappingEarlierLineStaysLitOnlyWhileInsideItsOwnSpan() {
        val overlap = listOf(line(0, 1000, 5000), line(1, 2000, 3000), line(2, 4000, 4500))
        assertEquals(listOf(0, 1), fluidActiveRows(overlap, 2500))
        // line 1 has ended, line 0 still runs, line 2 started last
        assertEquals(listOf(0, 2), fluidActiveRows(overlap, 4200))
        // everything but the last started has ended
        assertEquals(listOf(2), fluidActiveRows(overlap, 5200))
    }

    @Test
    fun aGapRowIsLitInsideItsSpanAndItsLineTakesOverAtTheEnd() {
        assertEquals(listOf(2), fluidActiveRows(song, 5000))
        assertEquals(listOf(3), fluidActiveRows(song, 8000))
        assertEquals(listOf(1), fluidActiveRows(song, 3399))
    }

    @Test
    fun anEarlierRowFarBackIsNotConsidered() {
        // a very long first line followed by ten short ones: past the look-back window it is no longer lit
        val rows = listOf(line(0, 0, 100_000)) + (1..10).map { line(it, it * 1000L, it * 1000L + 500) }
        assertFalse(0 in fluidActiveRows(rows, 10_200))
    }

    @Test
    fun theActiveRowsAreRecomputedFromThePositionAloneSoASeekBackLeavesNoStaleLine() {
        assertEquals(listOf(3), fluidActiveRows(song, 8500))
        assertEquals(listOf(0), fluidActiveRows(song, 1200))
        assertEquals(emptyList(), fluidActiveRows(song, 10))
        assertEquals(listOf(3), fluidActiveRows(song, 8500))
    }

    @Test
    fun theLitLineIsTheFirstRowBeforeAnythingStarts() {
        assertEquals(0, fluidPrimaryIndex(song, 0))
        assertEquals(1, fluidPrimaryIndex(song, 2500))
    }

    // ---- scroll lead and focus

    @Test
    fun theScrollLeadIsTheSilenceToTheNextRowKeptInThe350To500Window() {
        fun leadFor(gapMs: Long): Int = fluidScrollLeadMs(listOf(line(0, 0, 1000), line(1, 1000 + gapMs, 3000 + gapMs)), 0)
        assertEquals(350, leadFor(0))
        assertEquals(350, leadFor(349))
        assertEquals(420, leadFor(420))
        assertEquals(500, leadFor(500))
        assertEquals(500, leadFor(2000))
    }

    @Test
    fun theLastRowAnOverlapAndAMissingRowUseTheDefault350() {
        assertEquals(350, fluidScrollLeadMs(song, 3))
        assertEquals(350, fluidScrollLeadMs(listOf(line(0, 0, 5000), line(1, 2000, 3000)), 0))
        assertEquals(350, fluidScrollLeadMs(song, -1))
        assertEquals(350, fluidScrollLeadMs(emptyList(), 0))
    }

    @Test
    fun theFocusMovesToTheNextRowOneScrollLeadBeforeItStarts() {
        // line 0 ends 2000, line 1 starts 2400: lead 400, so the list moves at 2000
        assertEquals(0, fluidFocusIndex(song, 1999))
        assertEquals(1, fluidFocusIndex(song, 2000))
        // before the first row the focus is the first row from the start
        assertEquals(0, fluidFocusIndex(song, 0))
    }

    @Test
    fun theFocusPassesAGapAndItsLineInOrder() {
        // line 1 ends 3400, the gap starts 3400: lead 350 so the gap is focused at 3050
        assertEquals(1, fluidFocusIndex(song, 3049))
        assertEquals(2, fluidFocusIndex(song, 3050))
        // the gap ends 8000, line 2 starts 8000: lead 350
        assertEquals(2, fluidFocusIndex(song, 7600))
        assertEquals(3, fluidFocusIndex(song, 7650))
    }

    @Test
    fun rapidSeeksBackAndForthAlwaysGiveTheFocusForThePositionAlone() {
        val positions = listOf(9000L, 100L, 5000L, 2300L, 9500L, 0L)
        val first = positions.map { fluidFocusIndex(song, it) }
        val second = positions.map { fluidFocusIndex(song, it) }
        assertEquals(first, second)
        assertEquals(listOf(3, 0, 2, 1, 3, 0), first)
    }

    @Test
    fun anEmptyListHasFocusZero() {
        assertEquals(0, fluidFocusIndex(emptyList(), 1234))
        assertEquals(emptyList(), fluidActiveRows(emptyList(), 1234))
    }

    // ---- scroll chase

    @Test
    fun theChaseStepsAddUpToTheRemainingDistanceEvenWhenTheTargetMoves() {
        val easing = LyricsMotionTokens.FluidEasing
        var remaining = 120f
        var previous = 0f
        val frames = 40
        for (frame in 1..frames) {
            val eased = easing.transform(frame / frames.toFloat())
            val step = fluidChaseStep(remaining, previous, eased)
            remaining -= step
            if (frame == 20) remaining -= 56f // a gap row above collapses: the target moves 56 px closer
            previous = eased
        }
        assertEquals(0f, remaining, 0.001f)
    }

    @Test
    fun theChaseNeverOvershootsAndFinishesInOneStepOnceTheCurveIsDone() {
        assertEquals(30f, fluidChaseStep(30f, 1f, 1f))
        assertEquals(30f, fluidChaseStep(30f, 0.4f, 1f))
        assertEquals(0f, fluidChaseStep(0f, 0.2f, 0.5f))
        val half = fluidChaseStep(100f, 0f, 0.5f)
        assertEquals(50f, half, 0.001f)
    }

    // ---- cascade

    @Test
    fun rowsTrailByTheirStepsAheadOfTheFocusUpToThree() {
        assertEquals(0, fluidCascadeSteps(index = 4, focusIndex = 5, forward = true))
        assertEquals(0, fluidCascadeSteps(index = 5, focusIndex = 5, forward = true))
        assertEquals(1, fluidCascadeSteps(index = 6, focusIndex = 5, forward = true))
        assertEquals(3, fluidCascadeSteps(index = 20, focusIndex = 5, forward = true))
        // scrolling back: the rows above the focus trail
        assertEquals(2, fluidCascadeSteps(index = 3, focusIndex = 5, forward = false))
        assertEquals(0, fluidCascadeSteps(index = 7, focusIndex = 5, forward = false))
    }

    @Test
    fun theCascadeOffsetIsZeroAtTheStartAndAtTheEndOfTheSpan() {
        val delay =
            LyricsMotionTokens.staggerDelayFraction(
                3,
                LyricsMotionTokens.FLUID_STAGGER_STEPS,
                LyricsMotionTokens.FLUID_STAGGER_STEP,
            )
        val easing = LyricsMotionTokens.FluidEasing
        val duration = 400f
        val span = LyricsMotionTokens.cascadeSpanMs(duration, LyricsMotionTokens.FLUID_STAGGER_STEPS, LyricsMotionTokens.FLUID_STAGGER_STEP)
        assertEquals(0f, LyricsMotionTokens.cascadeOffset(80f, 0f, duration, delay, easing), 0.0001f)
        assertEquals(0f, LyricsMotionTokens.cascadeOffset(80f, span, duration, delay, easing), 0.0001f)
        assertTrue(LyricsMotionTokens.cascadeOffset(80f, duration * 0.5f, duration, delay, easing) > 0f)
    }

    // ---- snap

    @Test
    fun theScrollSnapsWhenMotionIsReducedOrTheTargetIsOffScreen() {
        assertTrue(fluidShouldSnap(reducedMotion = true, targetVisible = true))
        assertTrue(fluidShouldSnap(reducedMotion = false, targetVisible = false))
        assertFalse(fluidShouldSnap(reducedMotion = false, targetVisible = true))
    }

    // ---- blur selection

    @Test
    fun blurFollowsTheRecordedStepsForInactiveRows() {
        fun blur(distance: Int) = fluidBlurDp(distance, active = false, blurEnabled = true, browsing = false, platformBlur = true)
        assertEquals(listOf(0f, 1f, 1f, 1.7f, 2.4f, 2.4f, 2.4f), (0..6).map { blur(it) })
    }

    @Test
    fun blurIsOffForTheLitRowBrowsingTheSettingAndAPlatformWithoutBlur() {
        assertEquals(0f, fluidBlurDp(0, active = true, blurEnabled = true, browsing = false, platformBlur = true))
        assertEquals(0f, fluidBlurDp(2, active = false, blurEnabled = true, browsing = true, platformBlur = true))
        assertEquals(0f, fluidBlurDp(2, active = false, blurEnabled = false, browsing = false, platformBlur = true))
        assertEquals(0f, fluidBlurDp(2, active = false, blurEnabled = true, browsing = false, platformBlur = false))
    }

    @Test
    fun blurStopsBeyondTheNearRowsSoOnlyAFewBlursAreEverDrawn() {
        assertEquals(2.4f, fluidBlurDp(FLUID_BLUR_MAX_DISTANCE, active = false, blurEnabled = true, browsing = false, platformBlur = true))
        assertEquals(
            0f,
            fluidBlurDp(FLUID_BLUR_MAX_DISTANCE + 1, active = false, blurEnabled = true, browsing = false, platformBlur = true),
        )
    }

    @Test
    fun aLitRowHasVisualDistanceZeroWhateverItsIndex() {
        assertEquals(0, fluidVisualDistance(index = 7, primaryIndex = 5, active = true))
        assertEquals(2, fluidVisualDistance(index = 7, primaryIndex = 5, active = false))
        assertEquals(3, fluidVisualDistance(index = 2, primaryIndex = 5, active = false))
    }

    // ---- browse

    @Test
    fun browseEndsAfter600MsWithTheLitRowOnScreenOr5SecondsWithout() {
        assertFalse(fluidBrowseShouldEnd(599, litRowVisible = true))
        assertTrue(fluidBrowseShouldEnd(600, litRowVisible = true))
        assertFalse(fluidBrowseShouldEnd(4999, litRowVisible = false))
        assertTrue(fluidBrowseShouldEnd(5000, litRowVisible = false))
    }

    // ---- gap

    @Test
    fun theGapFillRunsFromZeroToOneAndTheDotsFillInTurn() {
        assertEquals(0f, fluidGapFill(1000, 5000, 500))
        assertEquals(0.5f, fluidGapFill(1000, 5000, 3000))
        assertEquals(1f, fluidGapFill(1000, 5000, 9000))
        assertEquals(1f, fluidGapFill(1000, 1000, 1000))
        // at rest every dot is at 0.25, at half the first dot is full, the second is half and the third is still dim
        assertEquals(listOf(0.25f, 0.25f, 0.25f), (0..2).map { fluidGapDotAlpha(0f, it) })
        assertEquals(1f, fluidGapDotAlpha(0.5f, 0), 0.0001f)
        assertEquals(0.625f, fluidGapDotAlpha(0.5f, 1), 0.0001f)
        assertEquals(0.25f, fluidGapDotAlpha(0.5f, 2), 0.0001f)
        assertEquals(listOf(1f, 1f, 1f), (0..2).map { fluidGapDotAlpha(1f, it) })
    }

    // ---- backing vocals and lanes

    @Test
    fun theBackingVoiceOpens250MsBeforeItStartsAndClosesAtItsEnd() {
        val backing = (line(0, 5000, 6000) as StyledRow.Line).line
        assertFalse(fluidBackingOpen(backing, 4749))
        assertTrue(fluidBackingOpen(backing, 4750))
        assertTrue(fluidBackingOpen(backing, 5999))
        assertFalse(fluidBackingOpen(backing, 6000))
    }

    @Test
    fun duetPaddingOnlyAppliesWhenTheSongHasAnEndLane() {
        assertEquals(FluidLanePadding(0, 0), fluidLanePadding(LineAlign.END, songHasEndLane = false))
        assertEquals(FluidLanePadding(44, 0), fluidLanePadding(LineAlign.END, songHasEndLane = true))
        assertEquals(FluidLanePadding(0, 44), fluidLanePadding(LineAlign.START, songHasEndLane = true))
        assertEquals(FluidLanePadding(0, 0), fluidLanePadding(LineAlign.CENTER, songHasEndLane = true))
        assertTrue(fluidSongHasEndLane(listOf(line(0, 0, 1, LineAlign.END))))
        assertFalse(fluidSongHasEndLane(song))
    }

    // ---- fix round: the allocation-free lit-row mask, on-screen test, edge room

    @Test
    fun theLitRowMaskAgreesWithTheListOfLitRowsAtEveryPosition() {
        val overlap = listOf(line(0, 1000, 5000), line(1, 2000, 3000), line(2, 4000, 4500), gap(4500, 9000), line(3, 9000, 9500))
        for (rows in listOf(song, overlap)) {
            for (position in 0L..10_000L step 50L) {
                val mask = fluidActiveMask(rows, position)
                val fromMask = rows.indices.filter { fluidIsActive(mask, it) }
                assertEquals(fluidActiveRows(rows, position), fromMask, "position $position")
            }
        }
    }

    @Test
    fun theMaskIsTheSameWhileTheLitRowsAreTheSame() {
        assertEquals(fluidActiveMask(song, 1100), fluidActiveMask(song, 1900))
        assertTrue(fluidActiveMask(song, 1900) != fluidActiveMask(song, 2400))
        assertEquals(0L, fluidActiveMask(song, 10))
        assertFalse(fluidIsActive(fluidActiveMask(song, 10), 0))
    }

    @Test
    fun aRowThatOnlySitsInTheEmptyPaddingIsNotOnScreen() {
        // list 1000 px high with 300 px of top padding: content offset 0 is at y = 300
        assertTrue(fluidRowOnScreen(offset = 0, size = 100, beforeContentPadding = 300, viewportHeight = 1000))
        assertTrue(fluidRowOnScreen(offset = -350, size = 100, beforeContentPadding = 300, viewportHeight = 1000))
        assertFalse(fluidRowOnScreen(offset = -400, size = 100, beforeContentPadding = 300, viewportHeight = 1000))
        assertTrue(fluidRowOnScreen(offset = 699, size = 100, beforeContentPadding = 300, viewportHeight = 1000))
        assertFalse(fluidRowOnScreen(offset = 700, size = 100, beforeContentPadding = 300, viewportHeight = 1000))
    }

    @Test
    fun aLineKeepsGlowRoomOnTheSideItIsAlignedTo() {
        assertEquals(FluidLanePadding(10, 0), fluidEdgeRoom(LineAlign.START))
        assertEquals(FluidLanePadding(0, 10), fluidEdgeRoom(LineAlign.END))
        assertEquals(FluidLanePadding(10, 10), fluidEdgeRoom(LineAlign.CENTER))
    }
}
