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
        offsetMs: Int = 0,
        globalOffsetMs: Int = 0,
        trackDurationMs: Long? = null,
        minGapMs: Long = DEFAULT_MIN_GAP_MS,
        estimateWords: Boolean = false,
        weighting: WordWeighting = WordWeighting.VISUAL_WIDTH,
        placeholders: List<String> = emptyList(),
        respectAgents: Boolean = true,
        trailingGap: Boolean = true,
    ): List<StyledRow> =
        buildStyledRows(
            entries = entries,
            agents = agents,
            songOffsetMs = offsetMs,
            globalOffsetMs = globalOffsetMs,
            trackDurationMs = trackDurationMs,
            minGapMs = minGapMs,
            estimateWords = estimateWords,
            weighting = weighting,
            respectAgents = respectAgents,
            placeholderTexts = placeholders,
            trailingGap = trailingGap,
        )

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
        assertEquals(listOf("I", "strengths"), visual.map { it.text })
        assertTrue(visual.last().endMs - visual.last().startMs < 4000L, "the last word must not swallow the whole line")
    }

    // fix round: estimated length of unspaced scripts (H1)

    private val japaneseLine = "今日は天気がいいので公園へ散歩に行って美味しいものを食べたい"
    private val thaiLine = "สวัสดีครับวันนี้อากาศดีมากเราไปเดินเล่นที่สวนสาธารณะกันเถอะ"

    @Test
    fun longUnspacedLinesAreNotAssumedToStopAfterOneAndAHalfSeconds() {
        for (text in listOf(japaneseLine, thaiLine)) {
            assertTrue(graphemeCount(text) >= 30, "fixture is a long line: $text")
            val rows = build(listOf(lineOnly(1000, text), lineOnly(7000, "next")))
            assertTrue(gaps(rows).isEmpty(), "singing is continuous for $text: ${gaps(rows)}")
            assertTrue(lines(rows).first().endMs >= 4000, "end was ${lines(rows).first().endMs}")
        }
    }

    @Test
    fun speechWordCountDoesNotDependOnTheWordBreaker() {
        assertEquals(3, EstimatedWordTiming.speechWordCount("one two three"))
        assertEquals(0, EstimatedWordTiming.speechWordCount("  "))
        assertTrue(EstimatedWordTiming.speechWordCount(japaneseLine) >= graphemeCount(japaneseLine) / 2)
        assertTrue(EstimatedWordTiming.speechWordCount("$japaneseLine hello") >= graphemeCount(japaneseLine) / 2 + 1)
    }

    // fix round: guessed rows never overlap the next line (H2)

    @Test
    fun estimatedWordsNeverRunPastTheNextLine() {
        val ten = "one two three four five six seven eight nine ten"
        val rows = build(listOf(lineOnly(10_000, ten), lineOnly(10_900, "next line here")), estimateWords = true)
        val first = lines(rows).first()
        assertEquals(LineTiming.ESTIMATED, first.timing)
        assertEquals(10, first.words.size)
        assertEquals(10_900L, first.endMs)
        assertEquals(10_900L, first.words.last().endMs)
        assertTrue(first.words.all { it.endMs >= it.startMs })
    }

    @Test
    fun noTwoGuessedRowsAreEverActiveAtOnce() {
        val fixtures =
            listOf(
                listOf(lineOnly(1000, "a b c d e f g h"), lineOnly(1300, "i j k l m n"), lineOnly(1500, "o p q"), lineOnly(6000, "r s")),
                listOf(lineOnly(5000, japaneseLine), lineOnly(5400, japaneseLine), lineOnly(9000, "end")),
                listOf(lineOnly(0, "x"), lineOnly(1, "y z"), lineOnly(2, "w"), lineOnly(500, "v u t s r q")),
            )
        for (entries in fixtures) {
            for (estimate in listOf(false, true)) {
                val all = lines(build(entries, estimateWords = estimate))
                all.zipWithNext { a, b ->
                    assertTrue(a.endMs <= b.startMs, "estimate=$estimate: line ending ${a.endMs} overlaps the next starting ${b.startMs}")
                }
                for (line in all) {
                    assertTrue(line.words.all { it.startMs >= line.startMs && it.endMs <= line.endMs }, "words inside the line: $line")
                }
            }
        }
    }

    @Test
    fun anEstimatedBackingLineStaysBeforeTheNextMainLine() {
        val entry = LyricsEntry(10_000, "Main line here", endTime = 14_000, backgroundText = "one two three four five six")
        val rows = build(listOf(entry, lineOnly(10_500, "next")), estimateWords = true)
        val backing = assertNotNull(lines(rows).first().backing)
        assertTrue(backing.endMs <= 10_500, "backing ended at ${backing.endMs}")
        assertTrue(backing.words.all { it.endMs <= 10_500 })
    }

    // fix round: trailing gap (M1)

    @Test
    fun trailingGapCanBeLeftOut() {
        val entries = listOf(lineOnly(1000, "A", endTime = 2000), lineOnly(3000, "B", endTime = 8000))
        assertEquals(StyledRow.Gap(8000, 60_000), build(entries, trackDurationMs = 60_000).last())
        val kinetic = build(entries, trackDurationMs = 60_000, trailingGap = false)
        assertTrue(kinetic.last() is StyledRow.Line)
        assertTrue(gaps(kinetic).isEmpty())
        val leading = build(listOf(lineOnly(9000, "A", endTime = 9500), lineOnly(9600, "B")), trackDurationMs = 90_000, trailingGap = false)
        assertEquals(StyledRow.Gap(0, 9000), leading.first())
    }

    // fix round: the parser-fill check (M2, M3)

    @Test
    fun anEndFilledFromABackgroundEntryIsStillAFill() {
        // The parser filled 25 000, the time of the background entry, not of the next main line (30 000).
        val main = lineOnly(10_000, "Hello there", endTime = 25_000)
        val background = LyricsEntry(time = 25_000, text = "(ooh)", endTime = 26_000, isBackground = true)
        val rows = build(listOf(main, background, lineOnly(30_000, "Next line")))
        assertEquals(11_500L, lines(rows).first().endMs)
        assertTrue(StyledRow.Gap(11_500, 25_000) in gaps(rows), "gaps: ${gaps(rows)}")
    }

    @Test
    fun anEndFilledFromAWordSyncedLineThatStartsEarlyIsStillAFill() {
        val first = lineOnly(10_000, "Hello there", endTime = 12_000)
        val second = LyricsEntry(12_000, "Next", words = listOf(word("Next", 11.8, 12.6, space = false)), endTime = 12_600)
        val all = lines(build(listOf(first, second)))
        assertTrue(all[0].endMs <= all[1].startMs, "first ends ${all[0].endMs}, next starts ${all[1].startMs}")
        assertEquals(11_500L, all[0].endMs)
    }

    @Test
    fun aGenuineEndIsKept() {
        val rows = build(listOf(lineOnly(10_000, "Hello there", endTime = 12_300), lineOnly(30_000, "Next")))
        assertEquals(12_300L, lines(rows).first().endMs)
    }

    @Test
    fun theTenSecondFillIsRecognisedEvenWhenAPositiveOffsetClampsTheStart() {
        // Last line at 2000 with the parser's +10 s fill (12 000); a +3000 offset clamps its start to 0.
        val entry = lineOnly(2000, "Only line", endTime = 12_000)
        val line = lines(build(listOf(entry), offsetMs = 3000)).single()
        assertEquals(0L, line.startMs)
        assertEquals(1500L, line.endMs, "the fill is not a sung end")
        val withGlobal = lines(build(listOf(entry), offsetMs = 1000, globalOffsetMs = 2000)).single()
        assertEquals(1500L, withGlobal.endMs)
    }

    // fix round: alignment with the lanes off (M5)

    @Test
    fun withLanesOffPeopleStayOnTheStartLaneButAGroupIsStillCentred() {
        val duet =
            listOf(
                lineOnly(1000, "a", endTime = 1800, agent = "v2"),
                lineOnly(2000, "b", endTime = 2800, agent = "v1"),
                lineOnly(3000, "c", endTime = 3800, agent = "v1000"),
                lineOnly(4000, "d", endTime = 4800),
            )
        val off = lines(build(duet, agents, respectAgents = false)).map { it.align }
        assertEquals(listOf(LineAlign.START, LineAlign.START, LineAlign.CENTER, LineAlign.START), off)
        assertEquals(LineAlign.CENTER, lines(build(duet, agents, respectAgents = true))[2].align)
    }

    @Test
    fun withLanesOffAlignmentMatchesMetrolistsOwnForTheSameSetting() {
        // The owner's rule (T25): switching the lyrics style must not change which lines are centred.
        val duet =
            listOf(
                lineOnly(1000, "a", endTime = 1800, agent = "v2"),
                lineOnly(2000, "b", endTime = 2800, agent = "v1"),
                lineOnly(3000, "c", endTime = 3800, agent = "v1000"),
                lineOnly(4000, "d", endTime = 4800, agent = "v2"),
                lineOnly(5000, "e", endTime = 5800),
            )
        val metrolist = LyricsUtils.assignLineAlignments(duet, agents, respectAgentPositioning = false, lyricsTextPosition = "LEFT")
        val expected = duet.indices.map { if (metrolist.getValue(it) == TextAlign.Center) LineAlign.CENTER else LineAlign.START }
        assertEquals(expected, lines(build(duet, agents, respectAgents = false)).map { it.align })
    }

    // fix round: both offsets (M6)

    @Test
    fun theSongOffsetAndTheGlobalOffsetAreCombined() {
        val entry = lineOnly(10_000, "Hello", endTime = 11_000)
        val next = lineOnly(20_000, "Next")

        fun startWith(
            song: Int,
            global: Int,
        ) = lines(build(listOf(entry, next), offsetMs = song, globalOffsetMs = global)).first().startMs
        assertEquals(10_000L, startWith(0, 0))
        assertEquals(9_700L, startWith(300, 0))
        assertEquals(9_800L, startWith(0, 200))
        assertEquals(9_500L, startWith(300, 200))
        assertEquals(10_500L, startWith(-300, -200))
    }

    // fix round: a background entry's own translation (L1)

    @Test
    fun aBackgroundEntrysOwnTranslationReachesTheBackingLine() {
        val main = lineOnly(1000, "Main", endTime = 3000)
        val background = LyricsEntry(1500, "(echo)", endTime = 2500, isBackground = true, translatedText = "eco")
        val first = lines(build(listOf(main, background, lineOnly(9000, "Next")))).first()
        assertEquals("eco", first.backing?.translation)
    }
}
