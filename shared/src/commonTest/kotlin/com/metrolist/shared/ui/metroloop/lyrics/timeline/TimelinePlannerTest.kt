// MetroLoop (Metrolist fork), GPL-3.0.
// Behaviour after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): the Timeline phrase planner.
package com.metrolist.shared.ui.metroloop.lyrics.timeline

import com.metrolist.shared.model.LyricsEntry
import com.metrolist.shared.model.WordTimestamp
import com.metrolist.shared.ui.metroloop.lyrics.core.LineTiming
import com.metrolist.shared.ui.metroloop.lyrics.core.StyledRow
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TimelinePlannerTest {
    private fun plan(
        vararg rows: StyledRow,
        config: TimelinePlannerConfig = TimelinePlannerConfig(),
    ) = planTimeline(rows.toList(), config).also(::assertPlanInvariants)

    @Test
    fun wordSyncedLineKeepsProviderTimes() {
        val p = plan(evenRow(1000, 4000, "Hello big world")).phrases.single()
        assertEquals(TimelinePhraseKind.LYRIC, p.kind)
        assertEquals(LineTiming.WORD, p.timing)
        assertTrue(p.hasGenuineWordSync)
        assertEquals(listOf("Hello", "big", "world"), p.words.map { it.text })
        assertEquals(listOf(1000L, 2000L, 3000L), p.words.map { it.startMs })
        assertEquals(4000L, p.endMs)
        assertTrue(p.words.none { it.estimated })
    }

    @Test
    fun touchingSyllablesAreMergedIntoOneWord() {
        val words =
            listOf(
                sw("won", 1000, 1300, space = false),
                sw("der", 1300, 1600, space = false),
                sw("ful", 1600, 2000, space = true),
                sw("day", 2000, 2500, space = false),
            )
        val p = plan(lineRow(1000, 2500, "wonderful day", words)).phrases.single()
        assertEquals(listOf("wonderful", "day"), p.words.map { it.text })
        assertEquals(1000L, p.words[0].startMs)
        assertEquals(2000L, p.words[0].endMs)
    }

    @Test
    fun unspacedScriptsKeepTheProviderPieces() {
        val words =
            listOf(
                sw("我", 1000, 1500, space = false),
                sw("爱", 1500, 2000, space = false),
                sw("你", 2000, 2500, space = false),
            )
        val p = plan(lineRow(1000, 2500, "我爱你", words)).phrases.single()
        assertEquals(3, p.words.size)
    }

    @Test
    fun lineOnlyRowGetsEstimatedWordsThatTileTheLine() {
        val rows = arrayOf(lineRow(1000, 4000, "Hello there wide world"), lineRow(5000, 8000, "Next line here"))
        val p = plan(*rows).phrases
        val first = p[0]
        assertEquals(LineTiming.ESTIMATED, first.timing)
        assertFalse(first.hasGenuineWordSync)
        assertEquals(4, first.words.size)
        assertTrue(first.words.all { it.estimated })
        assertEquals(1000L, first.words.first().startMs)
        assertEquals(first.words.last().endMs, first.endMs)
        first.words.zipWithNext().forEach { (a, b) -> assertEquals(a.endMs, b.startMs) }
    }

    @Test
    fun estimatedWordsNeverPassTheNextLine() {
        val p =
            plan(lineRow(1000, 6000, "one two three four five six seven eight nine ten"), lineRow(1900, 4000, "next"))
                .phrases
        assertTrue(p[0].endMs <= p[1].startMs)
        assertTrue(p[0].words.all { it.endMs <= p[1].startMs })
    }

    @Test
    fun gapRowsBecomeInstrumentalPhrasesWithThreeDots() {
        val p =
            plan(evenRow(0, 1000, "first line"), gapRow(1000, 7000), evenRow(7000, 9000, "second line")).phrases
        val gap = p[1]
        assertTrue(gap.isInstrumental)
        assertEquals("", gap.text)
        assertNull(gap.timing)
        assertNull(gap.sourceIndex)
        assertEquals(1000L, gap.startMs)
        assertEquals(7000L, gap.endMs)
        assertEquals(3, gap.words.size)
        assertEquals(listOf(1000L, 3000L, 5000L), gap.words.map { it.startMs })
        assertEquals(7000L, gap.words.last().endMs)
    }

    @Test
    fun dotsLinesAreDroppedAndTheHoleIsFilledWhenLongEnough() {
        val long =
            plan(evenRow(0, 1000, "first line"), lineRow(1000, 6000, ". . ."), evenRow(6000, 8000, "second line")).phrases
        assertEquals(listOf(false, true, false), long.map { it.isInstrumental })
        assertEquals(1000L, long[1].startMs)
        assertEquals(6000L, long[1].endMs)

        val short =
            plan(evenRow(0, 1000, "first line"), lineRow(1000, 2500, "..."), evenRow(3000, 5000, "second line")).phrases
        assertEquals(listOf(false, false), short.map { it.isInstrumental })
    }

    @Test
    fun aHoleOfExactlyTheThresholdIsFilledAndOneMsLessIsNot() {
        val exact = plan(evenRow(0, 1000, "a b"), evenRow(5000, 6000, "c d")).phrases
        assertEquals(3, exact.size)
        assertTrue(exact[1].isInstrumental)
        val shorter = plan(evenRow(0, 1000, "a b"), evenRow(4999, 6000, "c d")).phrases
        assertEquals(2, shorter.size)
    }

    @Test
    fun neighbouringInstrumentalsMerge() {
        val p =
            plan(
                evenRow(0, 1000, "a b"),
                gapRow(1000, 5000),
                lineRow(5000, 9000, "..."),
                gapRow(9000, 12000),
                evenRow(12000, 13000, "c d"),
            ).phrases
        assertEquals(listOf(false, true, false), p.map { it.isInstrumental })
        assertEquals(1000L, p[1].startMs)
        assertEquals(12000L, p[1].endMs)
    }

    @Test
    fun blankLinesAreDropped() {
        val p = plan(evenRow(0, 1000, "a b"), lineRow(1000, 1500, "   "), evenRow(1500, 2500, "c d")).phrases
        assertEquals(listOf("a b", "c d"), p.map { it.text })
    }

    @Test
    fun overlappingLinesBecomeASequenceWithNoOverlap() {
        val p = plan(evenRow(1000, 5000, "first line here"), evenRow(3000, 6000, "second line here")).phrases
        assertEquals(1000L, p[0].startMs)
        assertEquals(3000L, p[0].endMs)
        assertEquals(3000L, p[1].startMs)
        assertTrue(p[0].words.all { it.endMs <= 3000L })
    }

    @Test
    fun linesThatStartTogetherAreSpreadSoBothAreVisited() {
        val p = plan(evenRow(2000, 5000, "left voice"), evenRow(2000, 5000, "right voice")).phrases
        assertEquals(2000L, p[0].startMs)
        assertEquals(2000L + TimelinePlanner.MIN_PHRASE_MS, p[1].startMs)
        assertTrue(p[0].durationMs >= TimelinePlanner.MIN_PHRASE_MS)
    }

    @Test
    fun wordsOutsideTheirLineAreClampedIn() {
        val words =
            listOf(
                sw("early", 500, 900),
                sw("late", 2500, 4000, space = false),
            )
        val p = plan(lineRow(1000, 3000, "early late", words), evenRow(3000, 4000, "next one")).phrases[0]
        assertTrue(p.words.all { it.startMs >= p.startMs && it.endMs <= p.endMs })
    }

    @Test
    fun aLineEndsAtItsLastWordWhenThatIsLaterThanTheLineEnd() {
        val words = listOf(sw("one", 1000, 1500), sw("two", 1500, 2600, space = false))
        val p = plan(lineRow(1000, 2000, "one two", words)).phrases.single()
        assertEquals(2600L, p.endMs)
    }

    @Test
    fun aVeryLongLineIsCutIntoBalancedAbuttingPhrases() {
        val text = (1..40).joinToString(" ") { "word$it" }
        val p = plan(evenRow(0, 40_000, text)).phrases
        assertTrue(p.size > 1)
        assertEquals(text, p.joinToString(" ") { it.text })
        p.zipWithNext().forEach { (a, b) -> assertEquals(a.endMs, b.startMs) }
        val sizes = p.map { it.words.size }
        assertTrue(sizes.max() - sizes.min() <= 2, "balanced chunks $sizes")
        assertTrue(p.all { it.sourceIndex == 0 })
    }

    @Test
    fun cuttingCanBeTurnedOff() {
        val text = (1..40).joinToString(" ") { "word$it" }
        val p = plan(evenRow(0, 40_000, text), config = TimelinePlannerConfig(maxPhraseUnits = 0)).phrases
        assertEquals(1, p.size)
    }

    @Test
    fun aThreeHundredCharacterLineAndAFortyCharacterWordDoNotBreakThePlan() {
        val line = "la ".repeat(100).trim()
        val longWord = "x".repeat(40)
        val p =
            plan(evenRow(0, 20_000, line), evenRow(20_000, 24_000, "$longWord end"), evenRow(24_000, 25_000, longWord)).phrases
        assertTrue(p.size >= 3)
        assertEquals(longWord, p.last().words.joinToString("") { it.text }, "the pieces still spell the word")
    }

    @Test
    fun aWordWiderThanTheLimitIsCutIntoBalancedPiecesThatShareItsTime() {
        val word = "y".repeat(100)
        val p =
            plan(lineRow(1000, 5000, word, listOf(sw(word, 1000, 5000, space = false))), config = TimelinePlannerConfig(maxPhraseUnits = 0))
                .phrases
                .single()
        assertEquals(3, p.words.size, "100 cells over a 36 cell limit")
        assertEquals(word, p.words.joinToString("") { it.text })
        assertTrue(p.words.all { it.text.length <= 36 })
        assertTrue(p.words.maxOf { it.text.length } - p.words.minOf { it.text.length } <= 1)
        p.words.zipWithNext().forEach { (a, b) -> assertEquals(a.endMs, b.startMs) }
        assertEquals(1000L, p.words.first().startMs)
        assertEquals(5000L, p.words.last().endMs)
    }

    @Test
    fun aWordAtTheLimitIsLeftAloneAndOneOverIsCut() {
        val at = "z".repeat(36)
        val over = "z".repeat(37)
        assertEquals(
            1,
            plan(evenRow(0, 3000, at))
                .phrases
                .single()
                .words.size,
        )
        assertEquals(
            2,
            plan(evenRow(0, 3000, over))
                .phrases
                .single()
                .words.size,
        )
        assertEquals(
            1,
            plan(evenRow(0, 3000, over), config = TimelinePlannerConfig(maxWordUnits = 0))
                .phrases
                .single()
                .words.size,
        )
    }

    @Test
    fun cuttingALongLineHappensAtExactlyTheLimit() {
        val sixty = (1..30).joinToString(" ") { "a" }
        val sixtyOne = (1..31).joinToString(" ") { "a" }
        assertEquals(1, plan(evenRow(0, 30_000, sixty)).phrases.size, "30 words of 2 cells is 60")
        assertEquals(2, plan(evenRow(0, 31_000, sixtyOne)).phrases.size, "31 words is 62")
    }

    @Test
    fun rightToLeftFollowsTheLineAndInstrumentalsFollowTheLyricBefore() {
        val arabic = "مرحبا بالعالم"
        val p = plan(evenRow(0, 2000, arabic), gapRow(2000, 8000), evenRow(8000, 9000, "hello world")).phrases
        assertTrue(p[0].isRtl)
        assertTrue(p[1].isRtl)
        assertFalse(p[2].isRtl)
    }

    @Test
    fun aLeadingInstrumentalTakesTheDirectionOfTheFirstLyric() {
        val arabic = "مرحبا بالعالم"
        val p = plan(gapRow(0, 6000), evenRow(6000, 8000, arabic)).phrases
        assertTrue(p[0].isRtl)
    }

    @Test
    fun emojiAndCombiningMarksSurvive() {
        val p = plan(evenRow(0, 3000, "hi 😀😀 café"), evenRow(3000, 5000, "नमस्ते दुनिया")).phrases
        assertEquals(2, p.size)
    }

    @Test
    fun everyPhraseLastsAtLeastTheMinimumIncludingInstrumentals() {
        val p =
            plan(
                evenRow(1000, 1050, "a b"),
                gapRow(1050, 1100),
                evenRow(1100, 1160, "c d"),
                gapRow(1160, 1200),
                evenRow(1200, 4000, "e f"),
                gapRow(4000, 4100),
                gapRow(4100, 9000),
                evenRow(9000, 9500, "g h"),
            ).phrases
        p.forEach { assertTrue(it.durationMs >= TimelinePlanner.MIN_PHRASE_MS, "phrase ${it.index} lasts ${it.durationMs}") }
        assertTrue(p.none { it.isInstrumental && it.durationMs < 1000 }, "the 50 ms and 40 ms gap rows are dropped")
    }

    @Test
    fun aZeroOrNegativeGapThresholdMeansNoInstrumentalsAtAll() {
        val rows = arrayOf(gapRow(0, 6000), evenRow(6000, 8000, "a b"), gapRow(8000, 20_000), evenRow(20_000, 22_000, "c d"))
        for (min in listOf(0L, -1L)) {
            val p = plan(*rows, config = TimelinePlannerConfig(minGapMs = min)).phrases
            assertTrue(p.none { it.isInstrumental }, "minGapMs=$min")
            assertEquals(2, p.size)
        }
    }

    @Test
    fun aLoneEllipsisIsALyricButSeveralDotsAreNot() {
        assertEquals(1, plan(evenRow(0, 3000, "…")).phrases.count { !it.isInstrumental })
        assertEquals(0, plan(lineRow(0, 3000, "..")).phrases.count { !it.isInstrumental })
        assertEquals(0, plan(lineRow(0, 3000, ". . .")).phrases.count { !it.isInstrumental })
    }

    @Test
    fun aLineWhoseProviderWordsAreAllBlankIsEstimatedFromItsText() {
        val p = plan(lineRow(1000, 4000, "hello big world", listOf(sw(" ", 1000, 2000), sw("  ", 2000, 3000)))).phrases.single()
        assertEquals(LineTiming.ESTIMATED, p.timing)
        assertEquals(listOf("hello", "big", "world"), p.words.map { it.text })
    }

    @Test
    fun emptyInputGivesAnEmptyPlan() {
        assertTrue(planTimeline(emptyList()).isEmpty)
    }

    @Test
    fun aBackgroundLineIsAPhraseOfItsOwnAndInlineBackingIsNotDrawn() {
        val p = plan(evenRow(1000, 3000, "main line"), lineRow(3000, 4000, "(ooh)", background = true)).phrases
        assertEquals(listOf(false, true), p.map { it.isBackground })
    }

    @Test
    fun theSamePlanComesOutTwice() {
        val rows =
            arrayOf(
                lineRow(0, 3000, "one two three"),
                gapRow(3000, 9000),
                evenRow(9000, 12000, "four five"),
                lineRow(12500, 14000, "..."),
                evenRow(20000, 22000, "six seven eight"),
            )
        assertEquals(plan(*rows), plan(*rows))
    }

    @Test
    fun invariantsHoldOnMessyInput() {
        val rows =
            listOf(
                evenRow(5000, 9000, "a b c d"),
                evenRow(5000, 5050, "short"),
                lineRow(5100, 5200, "x y z w v u"),
                lineRow(5100, 5100, "zero length"),
                evenRow(4000, 4500, "out of order"),
                gapRow(9000, 9500),
                gapRow(9400, 20_000),
                lineRow(19_999, 40_000, "مرحبا a b c"),
            )
        assertPlanInvariants(planTimeline(rows))
    }

    // --- through buildStyledRows ---

    @Test
    fun entriesGoThroughTheWholePipeline() {
        val entries =
            listOf(
                LyricsEntry(time = 10_000, text = "Hello there my friend"),
                LyricsEntry(time = 14_000, text = "Sing along now"),
            )
        val plan =
            buildTimelinePlan(
                entries = entries,
                agents = emptyMap(),
                songOffsetMs = 0,
                globalOffsetMs = 0,
                trackDurationMs = 60_000,
            ).also(::assertPlanInvariants)
        val kinds = plan.phrases.map { it.kind }
        assertEquals(TimelinePhraseKind.INSTRUMENTAL, kinds.first())
        assertEquals(0L, plan.phrases.first().startMs)
        assertEquals(10_000L, plan.phrases.first().endMs)
        assertEquals(TimelinePhraseKind.INSTRUMENTAL, kinds.last())
        assertEquals(60_000L, plan.phrases.last().endMs)
        val lyric = plan.phrases.filter { !it.isInstrumental }
        assertTrue(lyric.all { it.timing == LineTiming.ESTIMATED && it.words.all { w -> w.estimated } })
    }

    @Test
    fun noTrackDurationMeansNoTrailingInstrumental() {
        val entries = listOf(LyricsEntry(time = 1000, text = "one two"), LyricsEntry(time = 3000, text = "three four"))
        val plan = buildTimelinePlan(entries, emptyMap(), 0, 0, trackDurationMs = null)
        assertFalse(plan.phrases.last().isInstrumental)
    }

    @Test
    fun theOffsetsMoveEveryPhraseOnceAndOnlyOnce() {
        val entries = listOf(LyricsEntry(time = 5000, text = "one two"), LyricsEntry(time = 8000, text = "three four"))
        val base = buildTimelinePlan(entries, emptyMap(), 0, 0, null).phrases.first { !it.isInstrumental }
        val shifted = buildTimelinePlan(entries, emptyMap(), songOffsetMs = 500, globalOffsetMs = 250, trackDurationMs = null)
        val moved = shifted.phrases.first { !it.isInstrumental }
        assertEquals(base.startMs - 750, moved.startMs)
    }

    @Test
    fun wordSyncedEntriesKeepTheirWords() {
        val entries =
            listOf(
                LyricsEntry(
                    time = 1000,
                    text = "Hello world",
                    words = listOf(WordTimestamp("Hello", 1.0, 1.5, true), WordTimestamp("world", 1.5, 2.2, false)),
                    endTime = 2200,
                ),
                LyricsEntry(
                    time = 3000,
                    text = "Again now",
                    words = listOf(WordTimestamp("Again", 3.0, 3.5, true), WordTimestamp("now", 3.5, 4.0, false)),
                    endTime = 4000,
                ),
            )
        val plan = buildTimelinePlan(entries, emptyMap(), 0, 0, null).also(::assertPlanInvariants)
        assertEquals(LineTiming.WORD, plan.phrases[0].timing)
        assertEquals(1500L, plan.phrases[0].words[1].startMs)
    }

    @Test
    fun unsyncedAndPlaceholderLyricsGiveAnEmptyPlan() {
        assertTrue(buildTimelinePlan(listOf(LyricsEntry(time = 0, text = "just one line")), emptyMap(), 0, 0, 100_000).isEmpty)
        assertTrue(buildTimelinePlan(emptyList(), emptyMap(), 0, 0, 100_000).isEmpty)
        val localised = listOf(LyricsEntry(time = 1000, text = "Aucune parole"), LyricsEntry(time = 2000, text = "Aucune parole"))
        assertTrue(buildTimelinePlan(localised, emptyMap(), 0, 0, 100_000, placeholderTexts = listOf("Aucune parole")).isEmpty)
    }
}
