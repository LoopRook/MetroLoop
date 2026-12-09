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
            val progress = kineticWordProgress(guessed, first, pos, live = true)
            val fill = kineticWordFill(guessed, first, pos, active = true, done = false)
            for (token in tokens) {
                // Every word has the same look at every moment: no word is "reached" before another.
                assertEquals(progress, kineticWordProgress(guessed, token, pos, live = true), 1e-6f, "progress of ${token.rawText} at $pos")
                assertEquals(fill, kineticWordFill(guessed, token, pos, active = true, done = false), 1e-6f)
                assertEquals(kineticPopScale(progress, true), kineticPopScale(kineticWordProgress(guessed, token, pos, true), true))
            }
            val width = kineticBoxWidth(estimated = true, fill = fill)
            val alpha = kineticBoxAlpha(estimated = true, fill = fill)
            // The box is whole or absent: it never sweeps across the word.
            assertTrue(width == 0f || width == 1f, "box width $width at $pos")
            assertTrue(alpha >= previousAlpha, "fade went back at $pos")
            previousAlpha = alpha
        }
        assertEquals(0f, kineticBoxAlpha(true, kineticWordFill(guessed, tokens.first(), 1000, active = true, done = false)))
        assertEquals(1f, kineticBoxAlpha(true, kineticWordFill(guessed, tokens.first(), 1400, active = true, done = false)))
    }

    @Test
    fun aTimedBoxGrowsWithTheEasedFillAndIsOpaque() {
        for (step in 0..20) {
            val fill = step / 20f
            val eased = KineticProgress.easeOutCubic(fill)
            assertEquals(eased, kineticBoxWidth(estimated = false, fill = fill), 1e-6f)
            assertEquals(if (eased > 0.01f) 1f else 0f, kineticBoxAlpha(estimated = false, fill = fill))
        }
        assertEquals(1f, kineticBoxWidth(false, 3f))
        assertEquals(0f, kineticBoxWidth(false, -1f))
    }

    @Test
    fun settledBlocksAreDoneAboveTheFocusAndWaitingBelowIt() {
        for (token in real.tokens) {
            for (pos in listOf(0L, 2500L, 99_000L)) {
                // Outside the live blocks the progress is fixed, so the look does not follow the clock.
                val p = kineticWordProgress(real, token, pos, live = false)
                assertEquals(KineticViewSpec.PROGRESS_AT_REST, p)
                assertEquals(1f, kineticPopScale(p, live = false))
                assertEquals(0f, kineticPopAmount(p, live = false, dip = 1f))
                val doneFill = kineticWordFill(real, token, pos, active = false, done = true)
                assertEquals(1f, doneFill)
                assertTrue(KineticProgress.boxedTextOnAccent(p, doneFill))
                assertTrue(KineticProgress.outlineLit(p, doneFill))
                assertEquals(1f, kineticBoxWidth(false, doneFill))
                val waitingFill = kineticWordFill(real, token, pos, active = false, done = false)
                assertEquals(0f, waitingFill)
                assertFalse(KineticProgress.boxedTextOnAccent(p, waitingFill))
                assertFalse(KineticProgress.outlineLit(p, waitingFill))
                assertEquals(0f, kineticBoxAlpha(false, waitingFill))
            }
        }
    }

    @Test
    fun realWordsMoveOneAfterAnother() {
        val (river, carries) = real.tokens
        val at = 1500L
        assertTrue(kineticWordProgress(real, river, at, live = true) > KineticViewSpec.POP_SCALE_END)
        assertEquals(0f, kineticWordProgress(real, carries, at, live = true))
        assertEquals(1f, kineticWordFill(real, river, at, active = true, done = false))
        assertEquals(0f, kineticWordFill(real, carries, at, active = true, done = false))
    }

    @Test
    fun aWordPopsFrom95To102OverTheFirst35PercentThenSits() {
        assertEquals(1f, kineticPopScale(0f, live = true))
        assertEquals(1f, kineticPopScale(0.009f, live = true))
        assertEquals(0.95f + 0.07f * (0.01f / 0.35f), kineticPopScale(0.01f, live = true), 1e-6f)
        assertEquals(1.02f, kineticPopScale(0.35f, live = true), 1e-6f)
        assertEquals(1f, kineticPopScale(0.36f, live = true))
        assertEquals(1f, kineticPopScale(0.2f, live = false))
        // The dip and the rise are scaled by the pre-beat factor; for a synced lyric that factor is 0.
        assertEquals(0f, kineticPopAmount(0f, live = true, dip = KineticViewSpec.PRE_BEAT_DIP_SYNCED))
        assertEquals(1f, kineticPopAmount(0f, live = true, dip = 1f))
        assertEquals(0f, kineticPopAmount(1.2f, live = true, dip = 1f))
        assertEquals(1f - 0.48f, kineticPopAlpha(1f), 1e-6f)
        assertEquals(10f, kineticPopRiseDp(1f, connector = false))
        assertEquals(6f, kineticPopRiseDp(1f, connector = true))
    }

    @Test
    fun theCursorFollowsTheRecordedRule() {
        // Settled blocks: full behind the focus, a 7 dp stub ahead of it.
        assertEquals(1f, kineticCursorProgress(real, 0L, active = false, done = true))
        assertEquals(0f, kineticCursorProgress(real, 99_000L, active = false, done = false))
        // Active timed block: creeps with the line, opens out over the 420 ms after the last word.
        val atStart = kineticCursorProgress(real, 1000L, active = true, done = false)
        assertEquals(0f, atStart)
        val midLine = kineticCursorProgress(real, 2500L, active = true, done = false)
        assertEquals(KineticProgress.easeOutCubic(0.18f * 0.5f), midLine, 1e-5f)
        assertEquals(1f, kineticCursorProgress(real, 4000L + 420L, active = true, done = false), 1e-6f)
        var previous = 0f
        for (pos in 1000L..5000L step 20L) {
            val t = kineticCursorProgress(real, pos, active = true, done = false)
            assertTrue(t >= previous - 1e-6f && t in 0f..1f, "cursor at $pos")
            previous = t
        }
        // Active guessed block: the steady time through the line.
        assertEquals(0.5f, kineticCursorProgress(guessed, 3500L, active = true, done = false), 1e-5f)
    }

    @Test
    fun theCascadeTrailsByDistanceAheadOfTheStartingFocusPlusOne() {
        assertEquals(1, kineticCascadeSteps(5, 5, true))
        assertEquals(0, kineticCascadeSteps(4, 5, true))
        assertEquals(0, kineticCascadeSteps(3, 5, true))
        assertEquals(3, kineticCascadeSteps(7, 5, true))
        assertEquals(LyricsMotionTokens.KINETIC_STAGGER_STEPS, kineticCascadeSteps(20, 5, true))
        assertEquals(1, kineticCascadeSteps(5, 5, false))
        assertEquals(0, kineticCascadeSteps(6, 5, false))
        assertEquals(4, kineticCascadeSteps(2, 5, false))
    }

    @Test
    fun browseReturnsAfterFourAndAHalfSecondsOnlyWhilePlaying() {
        assertFalse(kineticBrowseShouldEnd(4499, playing = true))
        assertTrue(kineticBrowseShouldEnd(4500, playing = true))
        assertFalse(kineticBrowseShouldEnd(60_000, playing = false))
    }

    @Test
    fun theAnchorIsTheMiddleOfTheFreeHeight() {
        val phone = resolveKineticMetrics(360f, 800f)
        // 112 dp top clearance, 108 dp bottom: 112 + (800 - 220) / 2.
        assertEquals(402f, kineticAnchorYDp(phone, 800f), 1e-4f)
        // A very short window keeps at least 180 dp of free height.
        assertEquals(112f + 90f, kineticAnchorYDp(phone, 300f), 1e-4f)
    }

    @Test
    fun edgeFadeStopsFollowTheInsetsAndAlwaysRise() {
        val stops = kineticEdgeFadeStops(800f, 24f + 34f, 112f + 64f, 108f + 68f, 48f + 36f)
        assertEquals(58f / 800f, stops[0], 1e-6f)
        assertEquals(176f / 800f, stops[1], 1e-6f)
        assertEquals(1f - 176f / 800f, stops[2], 1e-6f)
        assertEquals(1f - 84f / 800f, stops[3], 1e-6f)
        for (h in listOf(1f, 100f, 300f, 2000f)) {
            val s = kineticEdgeFadeStops(h, 500f, 500f, 500f, 500f)
            assertTrue(s[0] < s[1] && s[1] < s[2] && s[2] < s[3] && s[3] <= 0.99f, "stops at $h: ${s.toList()}")
        }
    }

    @Test
    fun theLastRowKeepsRoomForTheCursorButNotBelow110() {
        assertEquals(308f - 62f, kineticLastRowWidthDp(308f, 62f))
        assertEquals(110f, kineticLastRowWidthDp(150f, 62f))
    }

    @Test
    fun instrumentalBarsStayInRangeAndRepeatEvery1600Ms() {
        for (bar in 0 until KineticViewSpec.INSTRUMENTAL_BARS) {
            for (t in 0L..4000L step 25L) {
                for (fill in listOf(0f, 0.5f, 1f)) {
                    val h = kineticInstrumentalBarHeight(bar, t, fill, moving = true)
                    assertTrue(h in KineticViewSpec.INSTRUMENTAL_MIN..1f, "bar $bar at $t: $h")
                    assertEquals(h, kineticInstrumentalBarHeight(bar, t + 1600, fill, moving = true), 1e-4f)
                }
            }
        }
        // At the start of the cycle with no fill: 0.32 + (sin(-0.72 bar) / 2 + 0.5) x 0.42.
        assertEquals(0.32f + 0.5f * 0.42f, kineticInstrumentalBarHeight(0, 0L, 0f, moving = true), 1e-5f)
    }

    @Test
    fun instrumentalBarsFillInTurnAndBrighten() {
        assertEquals(1f, kineticInstrumentalBarFill(0, 0.5f))
        assertEquals(0.5f, kineticInstrumentalBarFill(2, 0.5f), 1e-6f)
        assertEquals(0f, kineticInstrumentalBarFill(4, 0.5f))
        assertEquals(0.28f, kineticInstrumentalBarAlpha(0f), 1e-6f)
        assertEquals(1f, kineticInstrumentalBarAlpha(1f), 1e-6f)
        // Reduced motion: the bars do not follow the clock.
        assertEquals(kineticInstrumentalBarHeight(2, 0L, 0.3f, false), kineticInstrumentalBarHeight(2, 777L, 0.3f, false))
        // An 88 dp box: (88 - 4 x 8) / 5 = 11.2 dp bars.
        assertEquals(11.2f, kineticInstrumentalBarWidthDp(88f), 1e-5f)
        assertEquals(4f, kineticInstrumentalBarWidthDp(30f))
        assertTrue(kineticInstrumentalOpen(active = false, focus = false, browsing = true))
        assertFalse(kineticInstrumentalOpen(active = false, focus = false, browsing = false))
    }

    @Test
    fun theDiscTurnsTwelveDegreesASecondAndNeverJumps() {
        assertEquals(12f, kineticDiscStepDegrees(1f / 60f) * 60f, 1e-4f)
        assertEquals(1.2f, kineticDiscStepDegrees(5f), 1e-6f)
        assertEquals(0f, kineticDiscStepDegrees(-1f))
    }

    @Test
    fun trackMorphHandsTheDiscOver() {
        assertEquals(1f, kineticMorphOutAlpha(0f))
        assertEquals(0f, kineticMorphOutAlpha(0.48f))
        assertEquals(1f, kineticMorphOutPhase(0.6f))
        assertEquals(0f, kineticMorphInAlpha(0.34f))
        assertEquals(1f, kineticMorphInAlpha(1f))
        assertEquals(1f, kineticMorphInProgress(1f))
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
