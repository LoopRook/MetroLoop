// MetroLoop (Metrolist fork), GPL-3.0.
// Behaviour after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): Kinetic focus and scroll lead.
package com.metrolist.shared.ui.metroloop.lyrics.kinetic

import com.metrolist.shared.ui.metroloop.lyrics.core.LineAlign
import com.metrolist.shared.ui.metroloop.lyrics.core.LineTiming
import com.metrolist.shared.ui.metroloop.lyrics.core.StyledLine
import com.metrolist.shared.ui.metroloop.lyrics.core.StyledRow
import com.metrolist.shared.ui.metroloop.lyrics.core.StyledWord
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KineticTimelineTest {
    private fun line(
        index: Int,
        start: Long,
        end: Long,
        text: String,
        backing: StyledLine? = null,
        isBackground: Boolean = false,
    ): StyledLine {
        val parts = text.split(" ")
        val each = (end - start) / parts.size
        val words = parts.mapIndexed { i, p -> StyledWord(p, start + i * each, start + (i + 1) * each, i < parts.lastIndex, false) }
        return StyledLine(index, start, end, text, words, LineTiming.WORD, null, LineAlign.START, isBackground, backing, null, null)
    }

    // 0: line 1000..3000   1: line 5000..7000   2: backing 5500..6500   3: instrumental 7000..12000   4: line 12000..14000
    private val blocks =
        KineticPlanner.plan(
            listOf(
                StyledRow.Line(line(0, 1000, 3000, "first line here")),
                StyledRow.Line(line(1, 5000, 7000, "second line here", backing = line(1, 5500, 6500, "ooh aah", isBackground = true))),
                StyledRow.Gap(7000, 12000),
                StyledRow.Line(line(2, 12000, 14000, "third line here")),
            ),
        )
    private val timeline = KineticTimeline(blocks)

    @Test
    fun theFixtureHasTheExpectedShape() {
        assertEquals(listOf(false, false, true, false, false), blocks.map { it.isBackground })
        assertEquals(listOf(false, false, false, true, false), blocks.map { it.isInstrumental })
        assertEquals(listOf(0, 1, 1, -1, 2), blocks.map { it.sourceIndex })
    }

    @Test
    fun thereIsNoActiveBlockBeforeTheFirstOneAndTheStageShowsTheFirst() {
        assertEquals(KineticTimeline.NONE, timeline.activeBlockIndex(0))
        assertEquals(KineticTimeline.NONE, timeline.activeBlockIndex(999))
        assertEquals(0, timeline.focusIndex(0))
        assertFalse(timeline.isActive(0, 500))
    }

    @Test
    fun theLastStartedBlockStaysActiveUntilTheNextStarts() {
        assertEquals(0, timeline.activeBlockIndex(1000))
        assertEquals(0, timeline.activeBlockIndex(3500)) // after its end, no gap block between: stays
        assertEquals(0, timeline.activeBlockIndex(4999))
        assertEquals(1, timeline.activeBlockIndex(5000))
        assertEquals(3, timeline.activeBlockIndex(7000))
        assertEquals(3, timeline.activeBlockIndex(11_999))
        assertEquals(4, timeline.activeBlockIndex(12_000))
        assertEquals(4, timeline.activeBlockIndex(9_999_999))
    }

    @Test
    fun aBackingVocalIsLitOnlyWhileSungAndNeverTheFocus() {
        assertEquals(1, timeline.activeBlockIndex(6000))
        assertTrue(timeline.isActive(1, 6000))
        assertTrue(timeline.isActive(2, 6000))
        assertFalse(timeline.isActive(2, 5499))
        assertFalse(timeline.isActive(2, 6500))
        assertTrue(timeline.isActive(1, 6600))
    }

    @Test
    fun seekingBackwardsGivesTheSameAnswerAsAFreshLookup() {
        val path = listOf(13_000L, 6000L, 12_500L, 100L, 4000L, 7000L, 1000L, 999L, 14_000L, 5000L)
        val fresh = path.map { KineticTimeline(blocks).activeBlockIndex(it) }
        val reused = path.map { timeline.activeBlockIndex(it) }
        assertEquals(fresh, reused)
        assertEquals(listOf(4, 1, 4, -1, 0, 3, 0, -1, 4, 1), reused)
        assertEquals(listOf(4, 1, 4, 0, 0, 3, 0, 0, 4, 1), path.map { timeline.focusIndex(it) })
    }

    @Test
    fun stateGivesDistanceAndUpcoming() {
        val at = 5200L // focus is block 1
        assertEquals(KineticBlockState(distance = 1, active = false, upcoming = false), timeline.stateOf(0, at))
        assertEquals(KineticBlockState(distance = 0, active = true, upcoming = false), timeline.stateOf(1, at))
        assertEquals(KineticBlockState(distance = 2, active = false, upcoming = true), timeline.stateOf(3, at))
        assertEquals(KineticBlockState(distance = 3, active = false, upcoming = true), timeline.stateOf(4, at))
        // Lead-in: block 0 is the focus but not yet active.
        assertEquals(KineticBlockState(distance = 0, active = false, upcoming = false), timeline.stateOf(0, 0))
        assertEquals(KineticBlockState(distance = 4, active = false, upcoming = true), timeline.stateOf(4, 0))
    }

    @Test
    fun scrollLeadIsTheGapToTheNextBlockKeptBetween460And600() {
        assertEquals(600, timeline.scrollLeadMs(0)) // 3000 -> 5000: 2000 ms, clamped down
        assertEquals(460, timeline.scrollLeadMs(1)) // ends 7000, gap block starts 7000
        assertEquals(460, timeline.scrollLeadMs(4)) // last block
        assertEquals(460, timeline.scrollLeadMs(KineticTimeline.NONE))
        val tight =
            KineticTimeline(
                KineticPlanner.plan(listOf(StyledRow.Line(line(0, 0, 1000, "a b")), StyledRow.Line(line(1, 1530, 3000, "c d")))),
            )
        assertEquals(530, tight.scrollLeadMs(0))
        val overlap =
            KineticTimeline(
                KineticPlanner.plan(listOf(StyledRow.Line(line(0, 0, 2000, "a b")), StyledRow.Line(line(1, 1000, 3000, "c d")))),
            )
        assertEquals(460, overlap.scrollLeadMs(0))
    }

    @Test
    fun theScrollTargetLooksAheadByTheLead() {
        assertEquals(0, timeline.scrollTargetIndex(4300)) // lead 600 -> 4900, still block 0
        assertEquals(1, timeline.scrollTargetIndex(4400)) // 5000
        assertEquals(1, timeline.scrollTargetIndex(6000))
        assertEquals(3, timeline.scrollTargetIndex(6600)) // lead 460 -> 7060
        assertEquals(0, timeline.scrollTargetIndex(0)) // lead-in: the first block
    }

    @Test
    fun anEmptyPlanHasNothingActive() {
        val empty = KineticTimeline(emptyList())
        assertEquals(KineticTimeline.NONE, empty.activeBlockIndex(5000))
        assertEquals(KineticTimeline.NONE, empty.focusIndex(5000))
        assertEquals(KineticTimeline.NONE, empty.scrollTargetIndex(5000))
        assertFalse(empty.isActive(0, 0))
    }

    // review fixes

    @Test
    fun focusAtGivesTheSameAnswerAsTheSingleLookups() {
        for (p in listOf(0L, 999L, 1000L, 4999L, 5000L, 6000L, 7000L, 12_000L, 99_999L)) {
            val focus = timeline.focusAt(p)
            assertEquals(timeline.activeBlockIndex(p), focus.active)
            assertEquals(timeline.focusIndex(p), focus.focus)
            for (i in blocks.indices) assertEquals(timeline.stateOf(i, p), timeline.stateOf(i, focus, p), "block $i at $p")
        }
    }

    @Test
    fun aLitBackingVocalIsNeverUpcoming() {
        val state = timeline.stateOf(2, 6000)
        assertTrue(state.active)
        assertFalse(state.upcoming, "it comes after the focus line but it is lit")
        assertEquals(1, state.distance)
        // Before it is sung it is upcoming and unlit.
        val before = timeline.stateOf(2, 5200)
        assertFalse(before.active)
        assertTrue(before.upcoming)
        // No block is ever both.
        for (p in 0L..15_000L step 250L) {
            for (i in blocks.indices) {
                val s = timeline.stateOf(i, p)
                assertFalse(s.active && s.upcoming, "block $i at $p")
            }
        }
    }

    @Test
    fun aLeadingInstrumentalBlockIsTheFocusBeforeTheFirstLine() {
        val tl =
            KineticTimeline(
                KineticPlanner.plan(listOf(StyledRow.Gap(0, 6000), StyledRow.Line(line(0, 6000, 8000, "late start here")))),
            )
        assertEquals(0, tl.activeBlockIndex(0), "the gap starts at 0")
        assertEquals(0, tl.focusIndex(0))
        assertEquals(1, tl.activeBlockIndex(6000))
        assertEquals(1, tl.scrollTargetIndex(5700), "scrolls to the line a lead before it starts")
    }

    @Test
    fun aPlanOfOnlyBackgroundBlocksHasNoFocus() {
        val onlyBackground =
            KineticTimeline(
                KineticPlanner.plan(listOf(StyledRow.Line(line(0, 1000, 2000, "ooh ooh", isBackground = true)))),
            )
        assertEquals(1, onlyBackground.blocks.size)
        assertEquals(KineticTimeline.NONE, onlyBackground.focusIndex(1500))
        assertEquals(KineticTimeline.NONE, onlyBackground.scrollTarget(1500).index)
        assertTrue(onlyBackground.isActive(0, 1500))
    }

    @Test
    fun scrollTargetGivesTheIndexAndTheLeadTogether() {
        assertEquals(KineticScrollTarget(0, 600), timeline.scrollTarget(4300))
        assertEquals(KineticScrollTarget(1, 600), timeline.scrollTarget(4400))
        assertEquals(KineticScrollTarget(3, 460), timeline.scrollTarget(6600))
        assertEquals(KineticScrollTarget(0, 460), timeline.scrollTarget(0))
    }
}
