// MetroLoop (Metrolist fork), GPL-3.0.
// Behaviour after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): the shared lyric row model.
package com.metrolist.shared.ui.metroloop.lyrics.core

import androidx.compose.ui.text.style.TextAlign
import com.metrolist.shared.api.lyrics.LyricsUtils
import com.metrolist.shared.model.AgentInfo
import com.metrolist.shared.model.AgentType
import com.metrolist.shared.model.LyricsEntry
import com.metrolist.shared.model.WordTimestamp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LyricsRowBuilderTest {
    private fun build(
        entries: List<LyricsEntry>,
        agents: Map<String, AgentInfo> = emptyMap(),
        offsetMs: Long = 0L,
        trackDurationMs: Long? = null,
        minGapMs: Long = DEFAULT_MIN_GAP_MS,
        estimateWords: Boolean = false,
        weighting: WordWeighting = WordWeighting.VISUAL_WIDTH,
        placeholders: List<String> = emptyList(),
    ): List<StyledRow> = buildStyledRows(entries, agents, offsetMs, trackDurationMs, minGapMs, estimateWords, weighting, true, placeholders)

    private fun lines(rows: List<StyledRow>): List<StyledLine> = rows.filterIsInstance<StyledRow.Line>().map { it.line }

    private fun gaps(rows: List<StyledRow>): List<StyledRow.Gap> = rows.filterIsInstance<StyledRow.Gap>()

    /** A line with a time and an end, no words. The end is explicit, so it is neither the next start nor start + 10 s. */
    private fun lineOnly(
        time: Long,
        text: String,
        endTime: Long? = null,
        agent: String? = null,
    ) = LyricsEntry(time = time, text = text, endTime = endTime, agent = agent)

    private fun word(
        text: String,
        start: Double,
        end: Double,
        space: Boolean = true,
        background: Boolean = false,
    ) = WordTimestamp(text, start, end, hasTrailingSpace = space, isBackground = background)

    // timing classification

    @Test
    fun wordSyncedEntryIsWord() {
        val entry =
            LyricsEntry(
                time = 1000,
                text = "Hello world",
                words = listOf(word("Hello", 1.0, 1.5), word("world", 1.5, 2.0, space = false)),
                endTime = 2000,
            )
        val line = lines(build(listOf(entry))).single()
        assertEquals(LineTiming.WORD, line.timing)
        assertEquals(listOf("Hello", "world"), line.words.map { it.text })
        assertEquals(listOf(1000L, 1500L), line.words.map { it.startMs })
        assertTrue(line.words.none { it.estimated })
        assertEquals(1000L, line.startMs)
        assertEquals(2000L, line.endMs)
        assertEquals(listOf(true, false), line.words.map { it.trailingSpace })
    }

    @Test
    fun lineOnlyEntryIsLineWithNoWords() {
        val rows = build(listOf(lineOnly(1000, "Hello there"), lineOnly(5000, "Second line")))
        val first = lines(rows).first()
        assertEquals(LineTiming.LINE, first.timing)
        assertTrue(first.words.isEmpty(), "no word timing may be invented for a line-only line")
    }

    @Test
    fun lineOnlyEntryBecomesEstimatedWhenAsked() {
        val rows = build(listOf(lineOnly(1000, "Hello there"), lineOnly(5000, "Second line")), estimateWords = true)
        val first = lines(rows).first()
        assertEquals(LineTiming.ESTIMATED, first.timing)
        assertEquals(listOf("Hello", "there"), first.words.map { it.text })
        assertTrue(first.words.all { it.estimated })
        assertEquals(first.startMs, first.words.first().startMs)
        assertEquals(first.endMs, first.words.last().endMs)
    }

    @Test
    fun wordSyncedLinesAreNeverEstimated() {
        val entry = LyricsEntry(1000, "Hi you", words = listOf(word("Hi", 1.0, 1.4), word("you", 1.4, 2.0)), endTime = 2000)
        val line = lines(build(listOf(entry, lineOnly(9000, "next")), estimateWords = true)).first()
        assertEquals(LineTiming.WORD, line.timing)
        assertTrue(line.words.none { it.estimated })
    }

    @Test
    fun lineTimedWordsDoNotCountAsWordSync() {
        val entry = LyricsEntry(1000, "Hi you", words = listOf(WordTimestamp("Hi you", 1.0, 2.0, isLineTimed = true)), endTime = 2000)
        val line = lines(build(listOf(entry, lineOnly(5000, "later")))).first()
        assertEquals(LineTiming.LINE, line.timing)
    }

    @Test
    fun parserFilledEndTimeIsNotTreatedAsASungEnd() {
        // Metrolist's parser fills a missing end with the next line's start, and with +10 s for the last line.
        val rows = build(listOf(lineOnly(1000, "Hi", endTime = 12000), lineOnly(12000, "Next", endTime = 22000)))
        val all = lines(rows)
        assertEquals(1000L + 1500L, all[0].endMs)
        assertEquals(12000L + 1500L, all[1].endMs)
        assertEquals(1, gaps(rows).size, "the long silence after the first line is still a gap")
    }

    @Test
    fun blankLineMarksTheEndOfTheLineBeforeIt() {
        val long = "one two three four five six seven eight nine ten eleven twelve"
        val rows = build(listOf(lineOnly(1000, long), lineOnly(3000, ""), lineOnly(12000, "Next")))
        assertEquals(2, lines(rows).size, "the blank line itself is not a row")
        assertEquals(3000L, lines(rows).first().endMs)
    }

    // gaps

    @Test
    fun gapOfExactlyTheThresholdIsInserted() {
        val rows = build(listOf(lineOnly(1000, "A", endTime = 2000), lineOnly(6000, "B", endTime = 7000)))
        assertEquals(listOf(StyledRow.Gap(2000, 6000)), gaps(rows))
        assertTrue(rows[1] is StyledRow.Gap)
    }

    @Test
    fun gapOneMillisecondShortIsNotInserted() {
        val rows = build(listOf(lineOnly(1000, "A", endTime = 2000), lineOnly(5999, "B", endTime = 7000)))
        assertTrue(gaps(rows).isEmpty())
    }

    @Test
    fun leadingGapRunsFromZeroToTheFirstLine() {
        val rows = build(listOf(lineOnly(4000, "A", endTime = 5000), lineOnly(5500, "B", endTime = 6000)))
        assertEquals(StyledRow.Gap(0, 4000), rows.first())
        assertTrue(build(listOf(lineOnly(3999, "A", endTime = 5000), lineOnly(5500, "B", endTime = 6000))).first() is StyledRow.Line)
    }

    @Test
    fun trailingGapNeedsATrackDuration() {
        val entries = listOf(lineOnly(1000, "A", endTime = 2000), lineOnly(3000, "B", endTime = 8000))
        assertTrue(gaps(build(entries)).isEmpty(), "no duration, no trailing gap")
        assertEquals(StyledRow.Gap(8000, 12000), build(entries, trackDurationMs = 12000).last())
        assertTrue(gaps(build(entries, trackDurationMs = 11999)).isEmpty())
    }

    @Test
    fun theGapThresholdCanBeInjected() {
        val entries = listOf(lineOnly(1000, "A", endTime = 2000), lineOnly(3500, "B", endTime = 4000))
        assertTrue(gaps(build(entries)).isEmpty())
        assertEquals(1, gaps(build(entries, minGapMs = 1500)).size)
    }

    @Test
    fun overlappingLinesDoNotMakeAGap() {
        val entries =
            listOf(lineOnly(1000, "A", endTime = 20000), lineOnly(3000, "B", endTime = 4000), lineOnly(30000, "C", endTime = 31000))
        val rows = build(entries)
        assertEquals(listOf(StyledRow.Gap(20000, 30000)), gaps(rows))
    }

    // offsets

    @Test
    fun offsetIsAppliedOnceToLinesAndWords() {
        val entry = LyricsEntry(10000, "Hi you", words = listOf(word("Hi", 10.0, 10.5), word("you", 10.5, 11.0)), endTime = 11000)
        val line = lines(build(listOf(entry), offsetMs = 500)).single()
        // Metrolist's lyric position is playback + offset, so a positive offset moves a line earlier on the playback clock.
        assertEquals(9500L, line.startMs)
        assertEquals(10500L, line.endMs)
        assertEquals(listOf(9500L, 10000L), line.words.map { it.startMs })
        val later = lines(build(listOf(entry), offsetMs = -500)).single()
        assertEquals(10500L, later.startMs)
    }

    @Test
    fun offsetNeverMovesALineBeforeZero() {
        val rows = build(listOf(lineOnly(1000, "A", endTime = 2000), lineOnly(2500, "B", endTime = 3000)), offsetMs = 5000)
        assertTrue(lines(rows).all { it.startMs >= 0 && it.endMs >= it.startMs })
    }

    // background vocals

    @Test
    fun inlineBackgroundWordsBecomeTheBackingLine() {
        val entry =
            LyricsEntry(
                time = 1000,
                text = "Main line",
                words =
                    listOf(
                        word("Main", 1.0, 1.5),
                        word("line", 1.5, 2.0),
                        word("(oh", 1.8, 2.2, background = true),
                        word("oh)", 2.2, 2.6, space = false, background = true),
                    ),
                endTime = 2000,
            )
        val line = lines(build(listOf(entry))).single()
        assertEquals(listOf("Main", "line"), line.words.map { it.text })
        val backing = assertNotNull(line.backing)
        assertTrue(backing.isBackground)
        assertEquals("oh oh", backing.text)
        assertEquals(LineTiming.WORD, backing.timing)
        assertEquals(1800L, backing.startMs)
        assertEquals(2600L, backing.endMs)
    }

    @Test
    fun inlineBackgroundTextWithoutTimesIsLineTimed() {
        val entry = LyricsEntry(1000, "Main", endTime = 3000, backgroundText = "(echo)", backgroundTranslatedText = "eco")
        val backing = assertNotNull(lines(build(listOf(entry, lineOnly(9000, "x")))).first().backing)
        assertEquals("echo", backing.text)
        assertEquals(LineTiming.LINE, backing.timing)
        assertEquals("eco", backing.translation)
        assertTrue(backing.words.isEmpty())
    }

    @Test
    fun standaloneBackgroundEntryAttachesToTheLineBeforeIt() {
        val main = lineOnly(1000, "Main", endTime = 3000)
        val background = LyricsEntry(time = 1500, text = "(echo)", endTime = 2500, isBackground = true)
        val rows = build(listOf(main, background, lineOnly(9000, "Next")))
        val first = lines(rows).first()
        assertEquals("echo", assertNotNull(first.backing).text)
        assertEquals(2, lines(rows).size, "the background entry is not a row of its own")
    }

    @Test
    fun standaloneBackgroundFarFromItsLineStandsAlone() {
        val main = lineOnly(1000, "Main", endTime = 2000)
        val background = LyricsEntry(time = 9000, text = "(echo)", endTime = 10000, isBackground = true)
        val all = lines(build(listOf(main, background, lineOnly(15000, "Next"))))
        assertEquals(listOf("Main", "echo", "Next"), all.map { it.text })
        assertTrue(all[1].isBackground)
        assertNull(all[0].backing)
    }

    @Test
    fun backgroundBeforeTheFirstLineStandsAloneUnlessItRepeatsTheInlineOne() {
        val background = LyricsEntry(time = 500, text = "(ah)", endTime = 900, isBackground = true)
        val alone = lines(build(listOf(background, lineOnly(1000, "Main", endTime = 2000), lineOnly(5000, "Next"))))
        assertEquals(listOf("ah", "Main", "Next"), alone.map { it.text })

        val repeated = LyricsEntry(1000, "Main", endTime = 2000, backgroundText = "ah")
        val merged = lines(build(listOf(background, repeated, lineOnly(5000, "Next"))))
        assertEquals(listOf("Main", "Next"), merged.map { it.text })
        assertEquals("ah", merged.first().backing?.text)
    }

    @Test
    fun aLineWithOnlyBackgroundContentIsDrawnAsABackgroundLine() {
        val entry = LyricsEntry(1000, "", endTime = 2500, backgroundText = "(la la)")
        val all = lines(build(listOf(entry, lineOnly(9000, "Next"))))
        assertEquals("la la", all.first().text)
        assertTrue(all.first().isBackground)
        assertNull(all.first().backing)
    }

    // duets

    private val agents =
        mapOf(
            "v1" to AgentInfo("v1", AgentType.PERSON),
            "v2" to AgentInfo("v2", AgentType.PERSON),
            "v1000" to AgentInfo("v1000", AgentType.GROUP),
        )

    @Test
    fun duetSingersAlternateBetweenLanes() {
        val entries =
            listOf(
                lineOnly(1000, "a", endTime = 1800, agent = "v1"),
                lineOnly(2000, "b", endTime = 2800, agent = "v2"),
                lineOnly(3000, "c", endTime = 3800, agent = "v1"),
                lineOnly(4000, "d", endTime = 4800, agent = "v1000"),
            )
        assertEquals(
            listOf(LineAlign.START, LineAlign.END, LineAlign.START, LineAlign.CENTER),
            lines(build(entries, agents)).map { it.align },
        )
    }

    @Test
    fun linesWithoutASingerStayOnTheStartLane() {
        val rows = build(listOf(lineOnly(1000, "a", endTime = 1800), lineOnly(2000, "b", endTime = 2800)))
        assertTrue(lines(rows).all { it.align == LineAlign.START })
    }

    @Test
    fun aSongSungMostlyOnTheEndLaneIsMirrored() {
        // v2 is the first singer and is marked OTHER, so it starts on the end lane; 6 of 7 lines end up there.
        val withOther = agents + ("v2" to AgentInfo("v2", AgentType.OTHER))
        val entries =
            (0 until 6).map { lineOnly(1000L + it * 1000, "l$it", endTime = 1800L + it * 1000, agent = "v2") } +
                lineOnly(7000, "x", endTime = 7800, agent = "v1")
        val aligns = lines(build(entries, withOther)).map { it.align }
        assertEquals(LineAlign.START, aligns.first())
        assertEquals(LineAlign.END, aligns.last())
    }

    @Test
    fun alignmentMatchesMetrolistsOwnForTheSameDuet() {
        val duet =
            listOf(
                lineOnly(1000, "a", endTime = 1800, agent = "v2"),
                lineOnly(2000, "b", endTime = 2800, agent = "v1"),
                lineOnly(3000, "c", endTime = 3800, agent = "v1"),
                lineOnly(4000, "d", endTime = 4800, agent = "v2"),
                lineOnly(5000, "e", endTime = 5800),
                lineOnly(6000, "f", endTime = 6800, agent = "v1000"),
            )
        val metrolist = LyricsUtils.assignLineAlignments(duet, agents, respectAgentPositioning = true, lyricsTextPosition = "LEFT")
        val expected =
            duet.indices.map {
                when (metrolist.getValue(it)) {
                    TextAlign.End -> LineAlign.END
                    TextAlign.Center -> LineAlign.CENTER
                    else -> LineAlign.START
                }
            }
        assertEquals(expected, lines(build(duet, agents)).map { it.align })
    }

    @Test
    fun backingLineSharesTheLineLane() {
        val entry = LyricsEntry(2000, "b", endTime = 2800, agent = "v2", backgroundText = "echo")
        val first = lineOnly(1000, "a", endTime = 1800, agent = "v1")
        val second = lines(build(listOf(first, entry), agents))[1]
        assertEquals(LineAlign.END, second.align)
        assertEquals(LineAlign.END, second.backing?.align)
    }

    // translation, romanization

    @Test
    fun translationAndRomanizationAreCarriedOnlyWhenPresent() {
        val with = LyricsEntry(1000, "Hola", endTime = 2000, translatedText = "Hello", romanizedText = "ola")
        val blank = LyricsEntry(5000, "Adios", endTime = 6000, translatedText = "  ", romanizedText = "")
        val all = lines(build(listOf(with, blank)))
        assertEquals("Hello", all[0].translation)
        assertEquals("ola", all[0].romanized)
        assertNull(all[1].translation)
        assertNull(all[1].romanized)
    }

    // empty and placeholder input

    @Test
    fun emptyAndPlaceholderInputGivesNoRows() {
        assertTrue(build(emptyList()).isEmpty())
        assertTrue(build(listOf(LyricsEntry(0, "Lyrics not found"))).isEmpty())
        assertTrue(build(listOf(LyricsEntry(5000, "Lyrics not found."))).isEmpty())
        assertTrue(build(listOf(LyricsEntry(0, "LYRICS_NOT_FOUND_V2"))).isEmpty())
        assertTrue(build(listOf(LyricsEntry(0, ""))).isEmpty())
        assertTrue(build(listOf(LyricsEntry(0, "   "), LyricsEntry(3000, ""))).isEmpty())
        assertTrue(build(listOf(LyricsEntry(1000, "Test line 1"), LyricsEntry(2000, "Test line 2"))).isEmpty())
    }

    @Test
    fun localisedPlaceholderIsRecognisedWhenGiven() {
        val entries = listOf(LyricsEntry(1000, "Paroles introuvables"))
        assertEquals(1, build(entries).size)
        assertTrue(build(entries, placeholders = listOf("Paroles introuvables")).isEmpty())
    }

    @Test
    fun unsyncedLyricsGiveNoRows() {
        val plain = listOf(LyricsEntry(0, "one"), LyricsEntry(0, "two"), LyricsEntry(0, "three"))
        assertTrue(build(plain).isEmpty())
        assertTrue(build(listOf(LyricsEntry(0, "just one untimed line"))).isEmpty())
    }

    @Test
    fun aSingleTimedLineIsStillARow() {
        assertEquals(1, lines(build(listOf(lineOnly(2000, "Only line")))).size)
    }

    @Test
    fun rowsKeepTheSourceEntryIndex() {
        val entries = listOf(lineOnly(1000, "A", endTime = 2000), lineOnly(2500, "", endTime = 2800), lineOnly(3000, "C", endTime = 3500))
        assertEquals(listOf(0, 2), lines(build(entries)).map { it.index })
    }

    @Test
    fun estimatedWordsUseTheChosenWeighting() {
        val entries = listOf(lineOnly(1000, "I strengths", endTime = 5000), lineOnly(9000, "x"))
        val visual = lines(build(entries, estimateWords = true, weighting = WordWeighting.VISUAL_WIDTH)).first().words
        val acoustic = lines(build(entries, estimateWords = true, weighting = WordWeighting.ACOUSTIC)).first().words
        assertEquals(4000L, visual.sumOf { it.endMs - it.startMs })
        assertEquals(4000L, acoustic.sumOf { it.endMs - it.startMs })
        assertTrue(visual.first().endMs - visual.first().startMs != acoustic.first().endMs - acoustic.first().startMs)
    }
}
