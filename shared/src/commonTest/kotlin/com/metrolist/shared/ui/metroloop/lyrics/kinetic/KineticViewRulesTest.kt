// MetroLoop (Metrolist fork), GPL-3.0.
// Behaviour after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): the pure rules of the Kinetic view (T27).
package com.metrolist.shared.ui.metroloop.lyrics.kinetic

import com.metrolist.shared.model.LyricsEntry
import com.metrolist.shared.model.WordTimestamp
import com.metrolist.shared.ui.metroloop.lyrics.core.LineAlign
import com.metrolist.shared.ui.metroloop.lyrics.core.LineTiming
import com.metrolist.shared.ui.metroloop.lyrics.core.LyricsMotionTokens
import com.metrolist.shared.ui.metroloop.lyrics.core.StyledLine
import com.metrolist.shared.ui.metroloop.lyrics.core.StyledRow
import com.metrolist.shared.ui.metroloop.lyrics.core.StyledWord
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class KineticViewRulesTest {
    private fun styled(
        words: List<StyledWord>,
        timing: LineTiming,
        start: Long,
        end: Long,
        text: String,
    ) = StyledLine(0, start, end, text, words, timing, null, LineAlign.START, false, null, null, null)

    // A line-only line: the planner guesses its words. Long enough to hold a boxed word.
    private val guessed =
        KineticPlanner
            .plan(
                listOf(
                    StyledRow.Line(
                        styled(emptyList(), LineTiming.LINE, 1000, 6000, "the river carries nothing home tonight again"),
                    ),
                ),
            ).single()

    private val real =
        KineticPlanner
            .plan(
                listOf(
                    StyledRow.Line(
                        styled(
                            listOf(
                                StyledWord("river", 1000, 2000, true, false),
                                StyledWord("carries", 2000, 3000, true, false),
                                StyledWord("home", 3000, 4000, false, false),
                            ),
                            LineTiming.WORD,
                            1000,
                            4000,
                            "river carries home",
                        ),
                    ),
                ),
            ).single()

    @Test
    fun pixelFitMatchesTheCellFitForWholeNumbers() {
        for (capacity in 1..30) {
            for (width in 0..90) {
                val cells = KineticRowFit.of(width, capacity)
                val px = kineticRowFitPx(width.toFloat(), capacity.toFloat())
                assertEquals(cells.lines, px.lines, "lines for $width in $capacity")
                assertEquals(cells.scale, px.scale, 1e-5f, "scale for $width in $capacity")
            }
        }
    }

    @Test
    fun pixelFitShrinksFirstThenWrapsAndNeverGoesBelowTheFloor() {
        assertEquals(KineticRowFit(1f, 1), kineticRowFitPx(300f, 300f))
        val slight = kineticRowFitPx(330f, 300f)
        assertEquals(1, slight.lines)
        assertEquals(300f / 330f, slight.scale, 1e-5f)
        val huge = kineticRowFitPx(2000f, 300f)
        assertEquals(KineticRowFit.MIN_SCALE, huge.scale)
        assertEquals(4, huge.lines) // 2000 x 0.55 = 1100 px over 300 px lines
        assertTrue(huge.scale * 2000f / huge.lines <= 300f + 0.01f)
    }

    @Test
    fun aGuessedLineLightsAsOneAndTheBoxNeverWipes() {
        val tokens = guessed.tokens
        assertTrue(guessed.isEstimated)
        assertTrue(tokens.any { it.role == KineticRole.DISPLAY_BOXED }, "the fixture needs a boxed word")
        var previousAlpha = 0f
        for (pos in 900L..1600L step 10L) {
            val first = tokens.first()
            val ink = kineticInkAlpha(KineticProgress.wordProgress(guessed, first, pos))
            val fill = KineticProgress.fillProgress(guessed, first, pos)
            for (token in tokens) {
                // Every word has the same look at every moment: no word is "reached" before another.
                assertEquals(
                    ink,
                    kineticInkAlpha(KineticProgress.wordProgress(guessed, token, pos)),
                    1e-6f,
                    "ink of ${token.rawText} at $pos",
                )
                assertEquals(fill, KineticProgress.fillProgress(guessed, token, pos), 1e-6f)
            }
            val width = kineticBoxFillWidth(estimated = true, fill = fill)
            val alpha = kineticBoxFillAlpha(estimated = true, fill = fill)
            // The box is whole or absent: it never sweeps across the word.
            assertTrue(width == 0f || width == 1f, "box width $width at $pos")
            // It fades in smoothly over the 400 ms line light: at most 10 ms / 400 ms more per 10 ms frame.
            assertTrue(alpha - previousAlpha <= 0.0251f && alpha >= previousAlpha, "fade step at $pos")
            previousAlpha = alpha
        }
        assertEquals(0f, kineticBoxFillAlpha(true, KineticProgress.fillProgress(guessed, tokens.first(), 1000)))
        assertEquals(1f, kineticBoxFillAlpha(true, KineticProgress.fillProgress(guessed, tokens.first(), 1400)))
    }

    @Test
    fun aRealWordWipesItsBoxFromTheStartEdge() {
        for (step in 0..20) {
            val fill = step / 20f
            assertEquals(fill, kineticBoxFillWidth(estimated = false, fill = fill), 1e-6f)
            assertEquals(if (fill > 0f) 1f else 0f, kineticBoxFillAlpha(estimated = false, fill = fill))
        }
        assertEquals(1f, kineticBoxFillWidth(false, 3f))
        assertEquals(0f, kineticBoxFillWidth(false, -1f))
    }

    @Test
    fun realWordsInkOneAfterAnother() {
        val (river, carries) = real.tokens
        val at = 1500L
        assertEquals(1f, kineticInkAlpha(KineticProgress.wordProgress(real, river, at)), 1e-6f)
        assertEquals(KineticViewSpec.INK_REST_ALPHA, kineticInkAlpha(KineticProgress.wordProgress(real, carries, at)), 1e-6f)
    }

    @Test
    fun colourAmountsAreAboveZeroExactlyWhenTheRecordedSwitchesAreOn() {
        for (p in 0..135) {
            val progress = p / 100f
            for (f in 0..100) {
                val fill = f / 100f
                assertEquals(
                    KineticProgress.boxedTextOnAccent(progress, fill),
                    kineticOnAccentAmount(progress, fill) > 0f,
                    "on-accent at $progress, $fill",
                )
                assertEquals(
                    KineticProgress.outlineLit(progress, fill),
                    kineticOutlineAmount(progress, fill) > 0f,
                    "outline at $progress, $fill",
                )
                assertTrue(kineticOnAccentAmount(progress, fill) in 0f..1f)
                assertTrue(kineticOutlineAmount(progress, fill) in 0f..1f)
            }
        }
        assertEquals(1f, kineticOnAccentAmount(1.35f, 1f), 1e-6f)
        assertEquals(1f, kineticOutlineAmount(1.35f, 1f), 1e-6f)
    }

    @Test
    fun inkRisesSmoothlyAndStaysUp() {
        var previous = kineticInk(0f)
        assertEquals(0f, previous)
        for (i in 1..135) {
            val value = kineticInk(i / 100f)
            assertTrue(value >= previous && value - previous < 0.07f, "ink step at $i")
            previous = value
        }
        assertEquals(1f, previous)
    }

    @Test
    fun popInRisesOvershootsAndSettlesAtOne() {
        assertEquals(KineticViewSpec.POP_FROM_SCALE, kineticPopScale(0f), 1e-6f)
        assertEquals(KineticViewSpec.POP_PEAK_SCALE, kineticPopScale(KineticViewSpec.POP_PEAK_AT), 1e-6f)
        assertEquals(1f, kineticPopScale(1f), 1e-6f)
        assertEquals(1f, kineticPopRise(0f), 1e-6f)
        assertEquals(0f, kineticPopRise(1f), 1e-6f)
        var previous = kineticPopScale(0f)
        for (i in 1..1000) {
            val value = kineticPopScale(i / 1000f)
            assertTrue(abs(value - previous) < 0.002f, "pop jump at $i")
            assertTrue(value in 0.95f..1.0201f)
            previous = value
        }
        assertEquals(1f, kineticPopScale(5f), 1e-6f)
    }

    @Test
    fun onlyBlocksAheadOfTheMoveTrailAndAtMostFourSteps() {
        assertEquals(0, kineticCascadeSteps(5, 5, true))
        assertEquals(0, kineticCascadeSteps(3, 5, true))
        assertEquals(2, kineticCascadeSteps(7, 5, true))
        assertEquals(LyricsMotionTokens.KINETIC_STAGGER_STEPS, kineticCascadeSteps(20, 5, true))
        assertEquals(0, kineticCascadeSteps(7, 5, false))
        assertEquals(3, kineticCascadeSteps(2, 5, false))
    }

    @Test
    fun browseReturnsAfterFourAndAHalfSeconds() {
        assertFalse(kineticBrowseShouldEnd(4499))
        assertTrue(kineticBrowseShouldEnd(4500))
    }

    @Test
    fun instrumentalBarsStayInRangeAndRepeatEvery1600Ms() {
        for (bar in 0 until KineticViewSpec.INSTRUMENTAL_BARS) {
            for (t in 0L..4000L step 25L) {
                val h = kineticInstrumentalBar(bar, t, 8000, moving = true)
                assertTrue(h in KineticViewSpec.INSTRUMENTAL_BAR_MIN_FRACTION..1f, "bar $bar at $t: $h")
                assertEquals(h, kineticInstrumentalBar(bar, t + 1600, 8000, moving = true), 1e-4f)
            }
        }
    }

    @Test
    fun stillInstrumentalBarsFillInTurnAndNeverMove() {
        for (bar in 0 until KineticViewSpec.INSTRUMENTAL_BARS) {
            var previous = 0f
            for (t in 0L..8000L step 100L) {
                val h = kineticInstrumentalBar(bar, t, 8000, moving = false)
                assertTrue(h >= previous, "bar $bar went down at $t")
                previous = h
            }
        }
        // Halfway through, the first bars are lit and the last ones are not.
        assertTrue(kineticInstrumentalBar(0, 4000, 8000, false) > kineticInstrumentalBar(4, 4000, 8000, false))
        val end = kineticInstrumentalBar(0, 8000, 8000, false)
        for (bar in 1 until KineticViewSpec.INSTRUMENTAL_BARS) assertEquals(end, kineticInstrumentalBar(bar, 8000, 8000, false), 1e-6f)
    }

    @Test
    fun theDiscFitsTheLyricsArea() {
        assertEquals(250f, kineticDiscFitDp(250f, 360f, 600f, 250f))
        assertEquals(300f, kineticDiscFitDp(400f, 300f, 600f, 250f))
        assertEquals(200f, kineticDiscFitDp(400f, 360f, 600f, 100f))
        assertEquals(100f, kineticDiscFitDp(400f, 360f, 300f, 250f))
        assertEquals(0f, kineticDiscFitDp(400f, 360f, 200f, 250f))
    }

    @Test
    fun textSizeScalesAndBreaksRowsSooner() {
        assertEquals(1f, kineticSizeScale(36f))
        assertEquals(KineticViewSpec.MAX_SIZE_SCALE, kineticSizeScale(200f))
        assertEquals(KineticViewSpec.MIN_SIZE_SCALE, kineticSizeScale(4f))
        assertEquals(16, kineticMaxCharsPerRow(16, 1f))
        assertEquals(12, kineticMaxCharsPerRow(16, 1.333f))
        assertEquals(20, kineticMaxCharsPerRow(16, 0.8f))
    }

    @Test
    fun theCursorGrowsFromSevenToItsMaximum() {
        assertEquals(7f, kineticCursorWidthDp(0f, 52f))
        assertEquals(52f, kineticCursorWidthDp(1f, 52f))
        assertEquals(29.5f, kineticCursorWidthDp(0.5f, 52f), 1e-5f)
        assertEquals(52f, kineticCursorWidthDp(2f, 52f))
    }

    private fun word(
        text: String,
        start: Double,
        end: Double,
    ) = WordTimestamp(text, start, end, hasTrailingSpace = true)

    private val japanese =
        LyricsEntry(
            time = 1000,
            text = "夜の川",
            words = listOf(word("夜の", 1.0, 1.5), word("川", 1.5, 2.0)),
            romanizedText = "yoru no kawa",
            romanizedWords = listOf(word("yoru no", 1.0, 1.5), WordTimestamp("kawa", 1.5, 2.0, hasTrailingSpace = false)),
        )

    @Test
    fun romanizeAsMainSwapsTheTextAndTheTimedWords() {
        val shown = kineticDisplayEntries(listOf(japanese), romanizationOn = true, romanizeAsMain = true).single()
        assertEquals("yoru no kawa", shown.text)
        assertEquals(japanese.romanizedWords, shown.words)
        assertEquals(japanese.time, shown.time)
    }

    @Test
    fun romanizationWithoutTimedWordsBecomesALineOnlyLine() {
        val entry = japanese.copy(romanizedWords = null)
        val shown = kineticDisplayEntries(listOf(entry), romanizationOn = true, romanizeAsMain = true).single()
        assertEquals("yoru no kawa", shown.text)
        assertEquals(null, shown.words)
    }

    @Test
    fun entriesStayAsTheyAreUnlessRomanizeAsMainApplies() {
        val list = listOf(japanese)
        assertSame(list, kineticDisplayEntries(list, romanizationOn = false, romanizeAsMain = true))
        assertSame(list, kineticDisplayEntries(list, romanizationOn = true, romanizeAsMain = false))
        val plain = LyricsEntry(time = 0, text = "hello", romanizedText = "hello")
        assertSame(plain, kineticDisplayEntries(listOf(plain), true, true).single())
        val none = LyricsEntry(time = 0, text = "hello")
        assertSame(none, kineticDisplayEntries(listOf(none), true, true).single())
    }
}
