// MetroLoop (Metrolist fork), GPL-3.0.
// Behaviour after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): Kinetic word progress.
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

class KineticProgressTest {
    private fun styled(
        words: List<StyledWord>,
        timing: LineTiming,
        start: Long,
        end: Long,
        text: String,
    ) = StyledLine(0, start, end, text, words, timing, null, LineAlign.START, false, null, null, null)

    // "one two three" at 1000..4000, one second each, real timing
    private val real =
        KineticPlanner
            .plan(
                listOf(
                    StyledRow.Line(
                        styled(
                            listOf(
                                StyledWord("one", 1000, 2000, true, false),
                                StyledWord("two", 2000, 3000, true, false),
                                StyledWord("three", 3000, 4000, false, false),
                            ),
                            LineTiming.WORD,
                            1000,
                            4000,
                            "one two three",
                        ),
                    ),
                ),
            ).single()

    private val guessed =
        KineticPlanner
            .plan(listOf(StyledRow.Line(styled(emptyList(), LineTiming.LINE, 1000, 4000, "one two three"))))
            .single()

    private fun near(
        expected: Float,
        actual: Float,
    ) = assertEquals(expected, actual, 0.001f)

    @Test
    fun wordProgressStartsNinetyFiveMillisecondsEarlyAndOvershoots() {
        val two = real.tokens[1]
        near(0f, KineticProgress.wordProgress(real, two, 1905))
        near(95f / 1095f, KineticProgress.wordProgress(real, two, 2000))
        near(1f, KineticProgress.wordProgress(real, two, 3000))
        near(KineticProgress.MAX_WORD_PROGRESS, KineticProgress.wordProgress(real, two, 9000))
    }

    @Test
    fun aVeryShortWordUsesTheMinimumSpan() {
        val block =
            KineticPlanner
                .plan(
                    listOf(StyledRow.Line(styled(listOf(StyledWord("hi", 1000, 1010, false, false)), LineTiming.WORD, 1000, 1010, "hi"))),
                ).single()
        // span = max(1010 - 905, 160) = 160
        near(80f / 160f, KineticProgress.wordProgress(block, block.tokens.single(), 985))
    }

    @Test
    fun fillRunsOverTheWordLengthKeptBetween140And260() {
        val two = real.tokens[1] // 1000 ms word: the fill takes 260 ms
        near(0f, KineticProgress.fillProgress(real, two, 2000))
        near(0.5f, KineticProgress.fillProgress(real, two, 2130))
        near(1f, KineticProgress.fillProgress(real, two, 2260))
        near(1f, KineticProgress.fillProgress(real, two, 2900))
        val quick =
            KineticPlanner
                .plan(
                    listOf(StyledRow.Line(styled(listOf(StyledWord("hi", 1000, 1050, false, false)), LineTiming.WORD, 1000, 1050, "hi"))),
                ).single()
        near(0.5f, KineticProgress.fillProgress(quick, quick.tokens.single(), 1070)) // 50 ms word: 140 ms fill
    }

    @Test
    fun aZeroLengthWordDoesNotDivideByZero() {
        val block =
            KineticPlanner
                .plan(
                    listOf(StyledRow.Line(styled(listOf(StyledWord("hi", 0, 0, false, false)), LineTiming.WORD, 0, 0, "hi"))),
                ).single()
        val token = block.tokens.single()
        assertTrue(KineticProgress.wordProgress(block, token, 0).isFinite())
        assertTrue(KineticProgress.fillProgress(block, token, 0).isFinite())
        assertTrue(KineticProgress.cursorProgress(block, 0).isFinite())
        assertTrue(KineticProgress.blockProgress(block, 0).isFinite())
    }

    @Test
    fun anEstimatedLineLightsAsOneWithNoPerWordEmphasis() {
        assertTrue(guessed.isEstimated)
        for (position in listOf(900L, 1000L, 1200L, 1400L, 2500L, 5000L)) {
            val fills = guessed.tokens.map { KineticProgress.fillProgress(guessed, it, position) }
            val progress = guessed.tokens.map { KineticProgress.wordProgress(guessed, it, position) }
            assertEquals(1, fills.toSet().size, "every word fills together at $position")
            assertEquals(1, progress.toSet().size, "every word progresses together at $position")
        }
        near(0f, KineticProgress.fillProgress(guessed, guessed.tokens[0], 1000))
        near(0.5f, KineticProgress.fillProgress(guessed, guessed.tokens[2], 1200))
        near(1f, KineticProgress.fillProgress(guessed, guessed.tokens[1], 1400))
    }

    @Test
    fun theCursorOfAnEstimatedLineGrowsAtASteadySpeed() {
        near(0f, KineticProgress.cursorProgress(guessed, 1000))
        near(0.25f, KineticProgress.cursorProgress(guessed, 1750))
        near(0.5f, KineticProgress.cursorProgress(guessed, 2500))
        near(0.75f, KineticProgress.cursorProgress(guessed, 3250))
        near(1f, KineticProgress.cursorProgress(guessed, 4000))
        near(1f, KineticProgress.cursorProgress(guessed, 9000))
    }

    @Test
    fun theCursorOfARealLineMovesSmoothlyFromStartToEnd() {
        near(0f, KineticProgress.cursorProgress(real, 500))
        near(0f, KineticProgress.cursorProgress(real, 1000))
        near(0.5f, KineticProgress.cursorProgress(real, 2500)) // halfway through the line, halfway along the pill
        near(1f, KineticProgress.cursorProgress(real, 4000))
        near(1f, KineticProgress.cursorProgress(real, 9000))
        var previous = 0f
        var windowStart = 0f
        for (position in 1000L..4000L step 50L) {
            val value = KineticProgress.cursorProgress(real, position)
            assertTrue(value >= previous - 1e-6f, "dips at $position")
            assertTrue(value - previous <= 0.04f, "jumps ${value - previous} at $position")
            if ((position - 1000L) % 500L == 0L) {
                if (position > 1000L) assertTrue(value - windowStart >= 0.1f, "stalls before $position")
                windowStart = value
            }
            previous = value
        }
    }

    @Test
    fun wordFlowCountsFinishedWordsPlusThePartOfTheCurrentOne() {
        near(0f, KineticProgress.wordFlow(real, 999))
        near(0f, KineticProgress.wordFlow(real, 1000))
        near(1f / 6f, KineticProgress.wordFlow(real, 1500))
        near(1f / 3f, KineticProgress.wordFlow(real, 2000))
        near(5f / 6f, KineticProgress.wordFlow(real, 3500))
        near(1f, KineticProgress.wordFlow(real, 5000))
    }

    @Test
    fun theRecordedWordLookThresholdsAreExposed() {
        assertTrue(KineticProgress.boxedTextOnAccent(0.36f, 0.43f))
        assertFalse(KineticProgress.boxedTextOnAccent(0.35f, 0.9f))
        assertFalse(KineticProgress.boxedTextOnAccent(0.9f, 0.42f))
        assertTrue(KineticProgress.outlineLit(0.21f, 0.16f))
        assertFalse(KineticProgress.outlineLit(0.2f, 0.9f))
        assertFalse(KineticProgress.outlineLit(0.9f, 0.15f))
        assertEquals(160, KineticProgress.HIGHLIGHT_EXIT_ACTIVE_MS)
        assertEquals(360, KineticProgress.HIGHLIGHT_EXIT_IDLE_MS)
    }

    @Test
    fun blockProgressUsesAMinimumLengthForVeryShortBlocks() {
        val tiny =
            KineticPlanner
                .plan(
                    listOf(StyledRow.Line(styled(listOf(StyledWord("hi", 0, 50, false, false)), LineTiming.WORD, 0, 50, "hi"))),
                ).single()
        near(0.5f, KineticProgress.blockProgress(tiny, 150))
    }

    @Test
    fun theActiveWordIsTheLastOneThatHasStarted() {
        assertEquals(-1, KineticProgress.activeTokenIndex(real, 999))
        assertEquals(0, KineticProgress.activeTokenIndex(real, 1000))
        assertEquals(1, KineticProgress.activeTokenIndex(real, 2500))
        assertEquals(2, KineticProgress.activeTokenIndex(real, 99_000))
    }

    @Test
    fun easeOutCubicIsClampedAndMonotone() {
        near(0f, KineticProgress.easeOutCubic(-1f))
        near(1f, KineticProgress.easeOutCubic(2f))
        near(0.875f, KineticProgress.easeOutCubic(0.5f))
    }

    @Test
    fun seekingBackwardsGivesTheSameNumbersAsGoingForward() {
        val token = real.tokens[1]
        val forward = listOf(1500L, 2100L, 2600L, 3200L).map { KineticProgress.wordProgress(real, token, it) }
        val shuffled = listOf(3200L, 1500L, 2600L, 2100L).map { KineticProgress.wordProgress(real, token, it) }
        assertEquals(forward[3], shuffled[0])
        assertEquals(forward[0], shuffled[1])
        assertEquals(forward[2], shuffled[2])
        assertEquals(forward[1], shuffled[3])
    }
}
