// MetroLoop (Metrolist fork), GPL-3.0.
// Behaviour after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): playback position to ring state.
package com.metrolist.shared.ui.metroloop.lyrics.timeline

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TimelineInterpolatorTest {
    private val eps = 1e-4f

    private fun interpolator(vararg phrases: TimelinePhrase) = TimelineInterpolator(phrases.toList())

    @Test
    fun beforeTheFirstPhraseIsALeadIn() {
        val s = interpolator(lyric(0, 5000, 8000)).sample(1200)
        assertTrue(s.isLeadInBeforeStart)
        assertEquals(0, s.activePhraseIndex)
        assertEquals(0f, s.connectorFraction)
        assertEquals(0f, s.phraseRailFraction)
    }

    @Test
    fun anEmptyPlanAndOddPositionsDoNotCrash() {
        assertTrue(TimelineInterpolator(emptyList()).sample(1234).isLeadInBeforeStart)
        val i = interpolator(lyric(0, 0, 3000))
        assertTrue(i.sample(Double.NaN).activePhraseIndex == 0)
        assertEquals(0, i.sample(-5_000_000L).activePhraseIndex)
        assertEquals(0, i.sample(Long.MAX_VALUE / 4).activePhraseIndex)
    }

    @Test
    fun theActivePhraseIsTheLastOneStarted() {
        val i = interpolator(lyric(0, 0, 3000), lyric(1, 3000, 6000), lyric(2, 6000, 9000))
        assertEquals(0, i.sample(2999).activePhraseIndex)
        assertEquals(1, i.sample(3000).activePhraseIndex)
        assertEquals(1, i.sample(5999).activePhraseIndex)
        assertEquals(2, i.sample(6000).activePhraseIndex)
        assertEquals(2, i.sample(99_000).activePhraseIndex)
    }

    @Test
    fun theWordFractionIsMeasuredInsideTheActiveWord() {
        val i = interpolator(lyric(0, 0, 3000))
        val s = i.sample(1500)
        assertEquals(1, s.activeWordIndex)
        assertEquals(0.5f, s.activeWordFraction, eps)
    }

    @Test
    fun aShortWordUsesAnEightyMillisecondFloor() {
        val words = listOf(tword("a", 0, 10, 0), tword("b", 100, 1100, 1))
        val phrase = lyric(0, 0, 1100).copy(words = words)
        assertEquals(0.5f, interpolator(phrase).sample(40).activeWordFraction, eps)
    }

    @Test
    fun theGlideRunsUntilTheNextWordStartsEvenIfTheWordEndedEarlier() {
        val words = listOf(tword("a", 0, 500, 0), tword("b", 1000, 2000, 1))
        val phrase = lyric(0, 0, 2000).copy(words = words)
        val s = interpolator(phrase).sample(750)
        assertEquals(1f, s.activeWordFraction)
        assertEquals(0.75f, s.wordGlideFraction, eps)
    }

    @Test
    fun theRailCountsWordsAndRunsOnDuringAConnector() {
        val i = interpolator(lyric(0, 0, 3000), lyric(1, 3000, 6000))
        assertEquals((1 + 0.5f) / 3f, i.sample(1500).phraseRailFraction, eps)
        assertEquals(1f, i.sample(2990).phraseRailFraction, eps)
    }

    @Test
    fun aSingleWordPhraseHasARailThatFollowsTheGlide() {
        val phrase = lyric(0, 0, 2000, wordCount = 1)
        assertEquals(0.5f, interpolator(phrase).sample(1000).phraseRailFraction, eps)
    }

    // --- connectors over a gap ---

    @Test
    fun aGapUpTo1800MsIsCrossedOverItsWholeLength() {
        val i = interpolator(lyric(0, 0, 3000), lyric(1, 4800, 7000))
        assertEquals(0f, i.sample(3000).connectorFraction, eps)
        assertEquals(0.5f, i.sample(3900).connectorFraction, eps)
        assertEquals(1f, i.sample(4799).connectorFraction, 1e-3f)
        val s = i.sample(3900)
        assertEquals(0, s.activePhraseIndex)
        assertEquals(1f, s.activeWordFraction)
        assertEquals(2, s.activeWordIndex)
    }

    @Test
    fun aLongGapOnlyMovesTheRingInTheWindowBeforeTheNextPhrase() {
        // gap 5000: window = min(1600, 5000 - min(320, 1250)) = 1600
        val i = interpolator(lyric(0, 0, 3000), lyric(1, 8000, 10_000))
        assertEquals(0f, i.sample(3000).connectorFraction)
        assertEquals(0f, i.sample(6400).connectorFraction, eps)
        assertEquals(0.5f, i.sample(7200).connectorFraction, eps)
        assertEquals(1f, i.sample(7999).connectorFraction, 1e-3f)
    }

    @Test
    fun theWindowOfAGapJustOver1800KeepsTheTravelShorterThanTheGap() {
        // gap 2000: window = min(1600, 2000 - min(320, 500)) = 1600
        val i = interpolator(lyric(0, 0, 3000), lyric(1, 5000, 7000))
        assertEquals(0f, i.sample(3400).connectorFraction, eps)
        assertEquals(0.5f, i.sample(4200).connectorFraction, eps)
    }

    @Test
    fun aGapUnder120MsHoldsTheConnectorAtOne() {
        val i = interpolator(lyric(0, 0, 3000), lyric(1, 3060, 6000))
        assertEquals(1f, i.sample(3030).connectorFraction)
    }

    // --- connectors inside the last word ---

    @Test
    fun theConnectorInsideALongLastWordStartsAtSeventyTwoPercent() {
        val words = listOf(tword("a", 0, 1000, 0))
        val i = interpolator(lyric(0, 0, 1000).copy(words = words), lyric(1, 1000, 2000))
        assertEquals(0f, i.sample(719).connectorFraction)
        assertEquals(0f, i.sample(720).connectorFraction, eps)
        assertEquals(0.5f, i.sample(860).connectorFraction, 1e-3f)
        assertEquals(1f, i.sample(999).connectorFraction, 0.01f)
        assertEquals(0f, i.sample(1000).connectorFraction)
        assertEquals(1, i.sample(1000).activePhraseIndex)
    }

    @Test
    fun aShortLastWordStillGetsAWindowToTravelIn() {
        val words = listOf(tword("a", 0, 200, 0))
        val i = interpolator(lyric(0, 0, 200).copy(words = words), lyric(1, 200, 2000))
        assertEquals(0f, i.sample(0).connectorFraction)
        assertTrue(i.sample(100).connectorFraction in 0.4f..0.6f)
    }

    @Test
    fun theInstrumentalWindowIsThirtyPercentOfTheLastDotBetween180And900() {
        // three 1000 ms dots, window = min(900, max(300, 180)) = 300
        val i = interpolator(instrumental(0, 0, 3000), lyric(1, 3000, 5000))
        assertEquals(0f, i.sample(2699).connectorFraction)
        assertEquals(0.5f, i.sample(2850).connectorFraction, 1e-3f)
        // dots of 200 ms: window = max(60, 180) = 180
        val short = interpolator(instrumental(0, 0, 600), lyric(1, 600, 2000))
        assertEquals(0f, short.sample(400).connectorFraction, eps)
        assertEquals(0.5f, short.sample(510).connectorFraction, 1e-3f)
        // very long dots: window capped at 900
        val long = interpolator(instrumental(0, 0, 30_000), lyric(1, 30_000, 32_000))
        assertEquals(0f, long.sample(29_099).connectorFraction)
        assertEquals(0.5f, long.sample(29_550).connectorFraction, 1e-3f)
    }

    @Test
    fun noConnectorInsideALastWordWhenTheNextPhraseIsFarAway() {
        val i = interpolator(lyric(0, 0, 1000), lyric(1, 1500, 2500))
        assertEquals(0f, i.sample(990).connectorFraction)
    }

    @Test
    fun theLastPhraseHoldsItsEndForever() {
        val s = interpolator(lyric(0, 0, 1000)).sample(50_000)
        assertEquals(0f, s.connectorFraction)
        assertEquals(1f, s.activeWordFraction)
    }

    // --- structural properties ---

    @Test
    fun everyFractionStaysInRangeOnARandomPlan() {
        val random = Random(7)
        val phrases = ArrayList<TimelinePhrase>()
        var t = 0L
        repeat(60) { i ->
            val len = 100L + random.nextLong(4000)
            phrases +=
                if (random.nextInt(5) ==
                    0
                ) {
                    instrumental(i, t, t + 600 + random.nextLong(9000))
                } else {
                    lyric(i, t, t + len, 1 + random.nextInt(6))
                }
            t = phrases.last().endMs + (if (random.nextBoolean()) 0L else random.nextLong(3000))
        }
        val interp = TimelineInterpolator(phrases)
        for (pos in -500L..t + 5000L step 7L) {
            val s = interp.sample(pos)
            assertTrue(s.activeWordFraction in 0f..1f && s.wordGlideFraction in 0f..1f)
            assertTrue(s.phraseRailFraction in 0f..1f && s.connectorFraction in 0f..1f)
            assertTrue(s.activePhraseIndex in phrases.indices)
            assertTrue(s.activeWordIndex in phrases[s.activePhraseIndex].words.indices)
        }
    }

    @Test
    fun seekingBackAndForthGivesTheSameAnswerAsPlaying() {
        val phrases = (0 until 20).map { lyric(it, it * 3000L, it * 3000L + 2500) }
        val interp = TimelineInterpolator(phrases)
        val played = (0L..60_000L step 137L).map { interp.sample(it) }
        val shuffled = (0L..60_000L step 137L).toList().shuffled(Random(3)).associateWith { interp.sample(it) }
        (0L..60_000L step 137L).forEachIndexed { n, pos -> assertEquals(played[n], shuffled[pos]) }
    }

    @Test
    fun aVeryLongSongStaysCorrect() {
        val phrases = (0 until 20_000).map { lyric(it, it * 1000L, it * 1000L + 900, wordCount = 2) }
        val interp = TimelineInterpolator(phrases)
        for (k in listOf(0, 1, 7_777, 19_998, 19_999)) {
            val s = interp.sample(k * 1000L + 450)
            assertEquals(k, s.activePhraseIndex)
        }
        assertEquals(19_999, interp.sample(Long.MAX_VALUE / 2).activePhraseIndex)
        assertFalse(interp.sample(10_000_000).isLeadInBeforeStart)
    }

    @Test
    fun fractionalPositionsAgreeWithWholeOnes() {
        val interp = interpolator(lyric(0, 0, 3000), lyric(1, 4800, 7000))
        assertEquals(interp.sample(3900L), interp.sample(3900.0))
        assertTrue(interp.sample(3900.5).connectorFraction > interp.sample(3900.0).connectorFraction)
    }
}
