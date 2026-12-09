// MetroLoop (Metrolist fork), GPL-3.0.
// Behaviour after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): the Kinetic planner.
package com.metrolist.shared.ui.metroloop.lyrics.kinetic

import com.metrolist.shared.model.LyricsEntry
import com.metrolist.shared.model.WordTimestamp
import com.metrolist.shared.ui.metroloop.lyrics.core.LineAlign
import com.metrolist.shared.ui.metroloop.lyrics.core.LineTiming
import com.metrolist.shared.ui.metroloop.lyrics.core.ScriptProfile
import com.metrolist.shared.ui.metroloop.lyrics.core.StyledLine
import com.metrolist.shared.ui.metroloop.lyrics.core.StyledRow
import com.metrolist.shared.ui.metroloop.lyrics.core.StyledWord
import com.metrolist.shared.ui.metroloop.lyrics.core.buildStyledRows
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class KineticPlannerTest {
    // fixtures

    private fun words(
        text: String,
        start: Long,
        each: Long = 400L,
    ): List<StyledWord> {
        val parts = text.split(" ").filter { it.isNotEmpty() }
        return parts.mapIndexed { i, part ->
            StyledWord(part, start + i * each, start + (i + 1) * each, trailingSpace = i < parts.lastIndex, estimated = false)
        }
    }

    private fun wordLine(
        index: Int,
        start: Long,
        text: String,
        backing: StyledLine? = null,
        isBackground: Boolean = false,
    ): StyledLine {
        val w = words(text, start)
        return StyledLine(
            index = index,
            startMs = start,
            endMs = w.lastOrNull()?.endMs ?: (start + 1000),
            text = text,
            words = w,
            timing = LineTiming.WORD,
            agent = null,
            align = LineAlign.START,
            isBackground = isBackground,
            backing = backing,
            translation = null,
            romanized = null,
        )
    }

    private fun lineOnly(
        index: Int,
        start: Long,
        end: Long,
        text: String,
    ) = StyledLine(index, start, end, text, emptyList(), LineTiming.LINE, null, LineAlign.START, false, null, null, null)

    private fun row(line: StyledLine) = StyledRow.Line(line)

    private fun plan(
        vararg lines: StyledLine,
        maxChars: Int = 15,
    ): List<KineticBlock> = KineticPlanner.plan(lines.map(::row), maxChars)

    private fun planOne(
        text: String,
        seed: Int = 0,
        maxChars: Int = 15,
    ): KineticBlock {
        // The seed is the lyric block's position, so put the line after `seed` filler lines.
        val fillers = (0 until seed).map { wordLine(it, it * 10_000L, "filler") }
        val target = wordLine(seed, seed * 10_000L, text)
        return KineticPlanner.plan((fillers + target).map(::row), maxChars).last()
    }

    private fun roles(block: KineticBlock) = block.tokens.map { it.role }

    private fun entry(
        time: Long,
        text: String,
    ) = LyricsEntry(time = time, text = text)

    // roles

    @Test
    fun oneWordIsSolid() {
        assertEquals(listOf(KineticRole.DISPLAY_SOLID), roles(planOne("Hello")))
    }

    @Test
    fun interiorConnectorsBecomeItalicInThreeOrMoreWords() {
        val block = planOne("love the way you are")
        assertEquals(KineticRole.CONNECTOR_ITALIC, block.tokens[1].role)
        assertTrue(block.tokens.filterIndexed { i, _ -> i != 1 }.none { it.role == KineticRole.CONNECTOR_ITALIC })
    }

    @Test
    fun noConnectorsInTwoWordBlocks() {
        val block = planOne("love the")
        assertTrue(block.tokens.none { it.role == KineticRole.CONNECTOR_ITALIC })
    }

    @Test
    fun firstAndLastWordAreNeverConnectors() {
        val block = planOne("the way of the")
        assertNotEquals(KineticRole.CONNECTOR_ITALIC, block.tokens.first().role)
        assertNotEquals(KineticRole.CONNECTOR_ITALIC, block.tokens.last().role)
    }

    @Test
    fun connectorsAreNeverAdjacent() {
        val block = planOne("run to the of in sea")
        val r = roles(block)
        for (i in 1 until r.size) {
            assertFalse(r[i] == KineticRole.CONNECTOR_ITALIC && r[i - 1] == KineticRole.CONNECTOR_ITALIC, "adjacent connectors at $i: $r")
        }
        assertEquals(KineticRole.CONNECTOR_ITALIC, r[1])
        assertNotEquals(KineticRole.CONNECTOR_ITALIC, r[2])
    }

    @Test
    fun connectorMatchIgnoresPunctuationCaseAndCurlyApostrophe() {
        val block = planOne("Hold, The way I’m gone")
        assertEquals(KineticRole.CONNECTOR_ITALIC, block.tokens[1].role) // "The"
        assertEquals("the", block.tokens[1].displayText)
    }

    @Test
    fun boxedWordRotatesWithTheBlockIndex() {
        // No connectors; candidates are every word but the first: bravo, charlie, delta, echo.
        val text = "alpha bravo charlie delta echo"
        val expected = listOf("BRAVO", "CHARLIE", "DELTA", "ECHO", "BRAVO", "CHARLIE")
        expected.forEachIndexed { seed, boxed ->
            val block = planOne(text, seed)
            val boxedWords = block.tokens.filter { it.role == KineticRole.DISPLAY_BOXED }.map { it.displayText }
            assertEquals(listOf(boxed), boxedWords, "seed $seed")
        }
    }

    @Test
    fun twoWordBlockBoxesTheSecondWhenEvenAndTheFirstWhenOdd() {
        assertEquals(KineticRole.DISPLAY_BOXED, planOne("alpha bravo", seed = 0).tokens[1].role)
        assertEquals(KineticRole.DISPLAY_BOXED, planOne("alpha bravo", seed = 1).tokens[0].role)
        assertEquals(KineticRole.DISPLAY_SOLID, planOne("alpha bravo", seed = 1).tokens[1].role)
    }

    @Test
    fun aVeryLongWordIsNeverBoxed() {
        val long = "x".repeat(30)
        val even = planOne("hello $long", seed = 0)
        assertEquals(KineticRole.DISPLAY_BOXED, even.tokens[0].role, "the other word is tried instead")
        assertEquals(KineticRole.DISPLAY_SOLID, even.tokens[1].role)
        val none = planOne("$long $long", seed = 0)
        assertTrue(none.tokens.none { it.role == KineticRole.DISPLAY_BOXED })
    }

    @Test
    fun atMostOneBoxedAndOneOutlinedPerBlockForEveryShape() {
        val texts =
            listOf(
                "a",
                "hi",
                "hello world",
                "love the way you are",
                "alpha bravo charlie delta echo foxtrot golf hotel",
                "the of the of the of",
                "to be or not to be that is the question",
                "I I I I I",
                "x ".repeat(40).trim(),
            )
        for (text in texts) {
            for (seed in 0..9) {
                val block = planOne(text, seed)
                assertTrue(block.tokens.count { it.role == KineticRole.DISPLAY_BOXED } <= 1, "$text seed $seed")
                assertTrue(block.tokens.count { it.role == KineticRole.DISPLAY_OUTLINED } <= 1, "$text seed $seed")
                assertTrue(block.tokens.any { it.role == KineticRole.DISPLAY_SOLID } || block.tokens.size > 1, "$text seed $seed")
                assertNotEquals(KineticRole.CONNECTOR_ITALIC, block.tokens.first().role)
                assertNotEquals(KineticRole.CONNECTOR_ITALIC, block.tokens.last().role)
            }
        }
    }

    @Test
    fun outlinedWordComesAfterTheBoxedOneAndNeverFirst() {
        // seed 0 boxes "bravo" (index 1); the first later word of 4..10 letters is "charlie".
        val block = planOne("alpha bravo charlie delta echo", 0)
        assertEquals(KineticRole.DISPLAY_OUTLINED, block.tokens[2].role)
        for (seed in 0..7) {
            assertNotEquals(KineticRole.DISPLAY_OUTLINED, planOne("alpha bravo charlie delta echo", seed).tokens[0].role)
        }
        // seed 3 boxes the last word, so nothing is later: the last other word of 4+ letters is used.
        assertEquals(KineticRole.DISPLAY_OUTLINED, planOne("alpha bravo charlie delta echo", 3).tokens[3].role)
    }

    @Test
    fun outlinedNeedsThreeOtherSolidWords() {
        assertTrue(planOne("alpha bravo charlie", 0).tokens.none { it.role == KineticRole.DISPLAY_OUTLINED })
    }

    @Test
    fun rolesAreDeterministic() {
        val rows = (0 until 12).map { row(wordLine(it, it * 5000L, "I want to hold your hand tonight")) }
        assertEquals(KineticPlanner.plan(rows), KineticPlanner.plan(rows))
        // And independent of the instrumental breaks around the line.
        val withGap = listOf(StyledRow.Gap(0, 4000)) + rows
        assertEquals(
            KineticPlanner.plan(rows).map { b ->
                b.tokens.map { it.role }
            },
            KineticPlanner.plan(withGap).filter { !it.isInstrumental }.map { b ->
                b.tokens.map { it.role }
            },
        )
    }

    // casing and scripts

    @Test
    fun latinIsUpperCaseAndConnectorsLowerCase() {
        val block = planOne("Love the way")
        assertEquals(listOf("LOVE", "the", "WAY"), block.tokens.map { it.displayText })
        assertEquals(listOf("Love", "the", "way"), block.tokens.map { it.rawText })
    }

    @Test
    fun cyrillicAlsoGetsCapitals() {
        assertEquals("ПРИВЕТ", planOne("привет").tokens.single().displayText)
    }

    @Test
    fun japaneseIsLeftAsWrittenWithNoConnectorsOrOutline() {
        val block = planOne("こんにちは 世界 ありがとう 今日は", 2)
        assertEquals(ScriptProfile.CJK_HANGUL, block.script)
        assertEquals(listOf("こんにちは", "世界", "ありがとう", "今日は"), block.tokens.map { it.displayText })
        assertTrue(block.tokens.none { it.role == KineticRole.CONNECTOR_ITALIC || it.role == KineticRole.DISPLAY_OUTLINED })
        assertFalse(block.isRtl)
    }

    @Test
    fun arabicIsRightToLeft() {
        val block = planOne("مرحبا بالعالم")
        assertEquals(ScriptProfile.RTL_COMPLEX, block.script)
        assertTrue(block.isRtl)
        assertEquals(listOf("مرحبا", "بالعالم"), block.tokens.map { it.displayText })
    }

    @Test
    fun devanagariUsesTheIndicProfile() {
        val block = planOne("मेरा दिल तेरे पास")
        assertEquals(ScriptProfile.COMPLEX_INDIC_SEA, block.script)
        assertTrue(block.tokens.all { it.hasCombiningMarks })
    }

    @Test
    fun mixedLatinAndCjkLeavesTheLatinWordsAlone() {
        val block = planOne("hello 世界")
        assertEquals(ScriptProfile.CJK_HANGUL, block.script)
        assertEquals("hello", block.tokens[0].displayText)
    }

    // rows

    @Test
    fun latinRowsHoldAtMostFourWords() {
        val block = planOne("one two six ten two six ten one two six", maxChars = 28)
        assertTrue(block.rows.all { it.tokens.size <= KineticPlanner.MAX_TOKENS_LATIN })
        assertEquals(
            KineticPlanner.MAX_TOKENS_LATIN,
            block.rows
                .first()
                .tokens.size,
        )
    }

    @Test
    fun otherScriptsHoldFiveWordsPerRow() {
        val text = (1..12).joinToString(" ") { "世界" }
        val block = planOne(text, maxChars = 28)
        assertEquals(
            KineticPlanner.MAX_TOKENS_OTHER,
            block.rows
                .first()
                .tokens.size,
        )
    }

    @Test
    fun rowsRespectTheWidthLimit() {
        val block = planOne("hello world this is a rather long line of words to wrap", maxChars = 12)
        for (r in block.rows) {
            if (r.tokens.size > 1) assertTrue(r.widthUnits <= 12, "row ${r.rowIndex} is ${r.widthUnits} wide")
        }
        assertEquals(block.tokens.map { it.id }, block.rows.flatMap { it.tokens }.map { it.id })
    }

    @Test
    fun maxCharsIsClampedToTenAndTwentyEight() {
        val narrow = planOne("abcdefgh ijklmnop", maxChars = 1)
        assertEquals(2, narrow.rows.size) // 8 + 1 + 8 = 17 > 10
        val wide = planOne("abcdefgh ijklmnop", maxChars = 500)
        assertEquals(1, wide.rows.size) // 17 <= 28
    }

    @Test
    fun aFortyCharacterWordSitsAloneAndDoesNotBreakThePlanner() {
        val block = planOne("hello ${"x".repeat(40)} bye")
        assertEquals(3, block.rows.size)
        assertEquals(
            40,
            block.rows[1]
                .tokens
                .single()
                .widthUnits,
        )
        assertEquals(3, block.tokens.size)
    }

    @Test
    fun aThreeHundredCharacterLineKeepsEveryWordInOrder() {
        val text = (1..60).joinToString(" ") { "word$it" }
        val block = planOne(text)
        assertTrue(text.length >= 300)
        assertEquals(60, block.tokens.size)
        assertEquals((1..60).map { "word$it" }, block.tokens.map { it.rawText })
        assertTrue(block.rows.all { it.tokens.size <= 4 })
        assertEquals(block.tokens.indices.toList(), block.tokens.map { it.indexInBlock })
    }

    @Test
    fun aVeryShortLineStillGetsABlock() {
        val line =
            StyledLine(
                0,
                1000,
                1000,
                "Hey",
                listOf(StyledWord("Hey", 1000, 1000, false, false)),
                LineTiming.WORD,
                null,
                LineAlign.START,
                false,
                null,
                null,
                null,
            )
        val block = KineticPlanner.plan(listOf(row(line))).single()
        assertEquals(1000L, block.startMs)
        assertEquals(1000L, block.endMs)
        assertEquals(0L, block.durationMs)
    }

    @Test
    fun connectorsTakeLessRoomThanSolidWords() {
        val block = planOne("love the way")
        assertEquals(2, block.tokens[1].widthUnits)
    }

    // syllables

    @Test
    fun syllablesAreMergedIntoWholeWords() {
        val syllables =
            listOf(
                StyledWord("Hel", 1000, 1200, trailingSpace = false, estimated = false),
                StyledWord("lo", 1200, 1500, trailingSpace = true, estimated = false),
                StyledWord("world", 1500, 2000, trailingSpace = false, estimated = false),
            )
        val line = wordLine(0, 1000, "Hello world").copy(words = syllables, endMs = 2000)
        val block = KineticPlanner.plan(listOf(row(line))).single()
        assertEquals(listOf("Hello", "world"), block.tokens.map { it.rawText })
        assertEquals(1000L, block.tokens[0].startMs)
        assertEquals(1500L, block.tokens[0].endMs)
    }

    @Test
    fun theLineTextDecidesWordBoundariesWhenTheSpaceFlagIsMissing() {
        val syllables =
            listOf("Hel" to 1000L, "lo" to 1200L, "wor" to 1400L, "ld" to 1700L).map { (text, start) ->
                StyledWord(text, start, start + 200, trailingSpace = false, estimated = false)
            }
        val line = wordLine(0, 1000, "Hello world").copy(words = syllables, endMs = 1900)
        assertEquals(
            listOf("Hello", "world"),
            KineticPlanner
                .plan(listOf(row(line)))
                .single()
                .tokens
                .map { it.rawText },
        )
    }

    @Test
    fun singleCharacterSyllablesOfAnUnspacedLineAreJoinedInPairs() {
        val text = "ありがとうございます"
        val syllables =
            text.mapIndexed {
                i,
                c,
                ->
                StyledWord(c.toString(), 1000L + i * 100, 1100L + i * 100, trailingSpace = false, estimated = false)
            }
        val line = wordLine(0, 1000, text).copy(words = syllables, endMs = 2000)
        val block = KineticPlanner.plan(listOf(row(line))).single()
        assertEquals(5, block.tokens.size) // 10 characters in pieces of two
        assertTrue(block.tokens.all { it.rawText.length == 2 })
        assertEquals(text, block.tokens.joinToString("") { it.rawText })
        assertEquals(1000L, block.tokens.first().startMs)
        assertEquals(2000L, block.tokens.last().endMs)
    }

    // timing kinds

    @Test
    fun aLineWithNoWordTimesGetsEstimatedWordsThatTileTheBlock() {
        val block = KineticPlanner.plan(listOf(row(lineOnly(0, 1000, 4000, "Just a line of text")))).single()
        assertEquals(LineTiming.ESTIMATED, block.timing)
        assertTrue(block.isEstimated)
        assertTrue(block.tokens.all { it.estimated })
        assertEquals(1000L, block.tokens.first().startMs)
        assertEquals(4000L, block.tokens.last().endMs)
        block.tokens.zipWithNext().forEach { (a, b) -> assertEquals(a.endMs, b.startMs) }
    }

    @Test
    fun wordSyncedBlocksAreNotEstimated() {
        val block = planOne("real words here")
        assertEquals(LineTiming.WORD, block.timing)
        assertTrue(block.tokens.none { it.estimated })
    }

    @Test
    fun estimatedLinesNeverOverlapTheNextLine() {
        val rows = listOf(row(lineOnly(0, 1000, 5000, "a b c d e f g h i j")), row(lineOnly(1, 1900, 5000, "next")))
        val first = KineticPlanner.plan(rows).first()
        assertTrue(first.tokens.last().endMs <= 1900, "ends at ${first.tokens.last().endMs}")
    }

    // gaps and structure

    @Test
    fun gapRowsBecomeInstrumentalBlocksAtTheStartAndBetweenLines() {
        val rows =
            listOf(
                StyledRow.Gap(0, 5000),
                row(wordLine(0, 5000, "first line")),
                StyledRow.Gap(5800, 12000),
                row(wordLine(1, 12000, "second line")),
            )
        val blocks = KineticPlanner.plan(rows)
        assertEquals(listOf(true, false, true, false), blocks.map { it.isInstrumental })
        assertEquals(blocks.indices.toList(), blocks.map { it.index })
        assertTrue(blocks[0].rows.isEmpty() && blocks[0].tokens.isEmpty())
        assertEquals(-1, blocks[0].sourceIndex)
    }

    @Test
    fun thereIsNoTrailingInstrumentalBlock() {
        val rows = listOf(row(wordLine(0, 0, "only line")), StyledRow.Gap(5000, 90_000))
        val blocks = KineticPlanner.plan(rows)
        assertEquals(1, blocks.size)
        assertFalse(blocks.last().isInstrumental)
    }

    @Test
    fun onlyGapsOrNoRowsGiveAnEmptyPlan() {
        assertTrue(KineticPlanner.plan(emptyList()).isEmpty())
        assertTrue(KineticPlanner.plan(listOf(StyledRow.Gap(0, 9000))).isEmpty())
    }

    @Test
    fun blankLinesAreDropped() {
        val blank = wordLine(1, 3000, "   ").copy(words = emptyList(), timing = LineTiming.LINE, endMs = 4000)
        val blocks = KineticPlanner.plan(listOf(row(wordLine(0, 0, "one")), row(blank), row(wordLine(2, 5000, "two"))))
        assertEquals(listOf(0, 2), blocks.map { it.sourceIndex })
    }

    @Test
    fun aBackingVocalBecomesItsOwnBackgroundBlockAfterItsLine() {
        val backing = wordLine(1, 1500, "ooh ooh", isBackground = true)
        val main = wordLine(1, 1000, "main words", backing = backing)
        val blocks = KineticPlanner.plan(listOf(row(main), row(wordLine(2, 6000, "next"))))
        assertEquals(listOf(false, true, false), blocks.map { it.isBackground })
        assertEquals(listOf(1, 1, 2), blocks.map { it.sourceIndex })
        assertEquals(1500L, blocks[1].startMs)
        assertEquals(blocks.map { it.index }, blocks.indices.toList())
    }

    @Test
    fun tokenIdsAreUniqueAcrossThePlan() {
        val backing = wordLine(0, 1500, "ooh ooh", isBackground = true)
        val blocks =
            KineticPlanner.plan(
                listOf(row(wordLine(0, 1000, "main words here", backing = backing)), row(wordLine(1, 9000, "next one"))),
            )
        val ids = blocks.flatMap { b -> b.tokens.map { it.id } }
        assertEquals(ids.size, ids.toSet().size)
    }

    // through buildStyledRows

    @Test
    fun entriesGiveBlocksWithAGapAtTheLeadingEdgeAndBetweenLines() {
        val blocks = planKineticFromEntries(listOf(entry(5000, "Hello there"), entry(12000, "Second line")), emptyMap(), 0, 0)
        assertEquals(listOf(true, false, true, false), blocks.map { it.isInstrumental })
        assertTrue(blocks.filter { !it.isInstrumental }.all { it.isEstimated })
    }

    @Test
    fun aGapOfExactlyFourSecondsIsAnInstrumentalBlockAndLessIsNot() {
        // Line 1 is guessed to end 1500 ms after it starts (two short words), so the next line at 1000 + 1500 + 4000 leaves 4000.
        val exact = planKineticFromEntries(listOf(entry(1000, "Hi"), entry(1000 + 1500 + 4000, "There")), emptyMap(), 0, 0)
        assertEquals(1, exact.count { it.isInstrumental })
        val shorter = planKineticFromEntries(listOf(entry(1000, "Hi"), entry(1000 + 1500 + 3999, "There")), emptyMap(), 0, 0)
        assertEquals(0, shorter.count { it.isInstrumental })
    }

    @Test
    fun noTrailingBlockEvenWhenTheRowsHaveATrailingGap() {
        val rows =
            buildStyledRows(
                entries = listOf(entry(1000, "Hi"), entry(9000, "There")),
                agents = emptyMap(),
                songOffsetMs = 0,
                globalOffsetMs = 0,
                trackDurationMs = 120_000,
                estimateWords = true,
            )
        assertTrue(rows.last() is StyledRow.Gap, "the builder adds a trailing gap when asked")
        assertFalse(KineticPlanner.plan(rows).last().isInstrumental)
    }

    @Test
    fun offsetsMoveEveryBlockOnce() {
        val entries = listOf(entry(2000, "Hello there"), entry(9000, "Second line"))
        val plain = planKineticFromEntries(entries, emptyMap(), 0, 0).filter { !it.isInstrumental }
        val shifted = planKineticFromEntries(entries, emptyMap(), 300, 200).filter { !it.isInstrumental }
        assertEquals(plain.map { it.startMs - 500 }, shifted.map { it.startMs })
        assertEquals(plain.flatMap { b -> b.tokens.map { it.startMs - 500 } }, shifted.flatMap { b -> b.tokens.map { it.startMs } })
    }

    @Test
    fun wordSyncedEntriesKeepTheirTimesAndAreNotEstimated() {
        val word =
            { text: String, s: Double, e: Double, space: Boolean -> WordTimestamp(text, s, e, hasTrailingSpace = space) }
        val entries =
            listOf(
                LyricsEntry(
                    time = 1000,
                    text = "Hello world",
                    words = listOf(word("Hel", 1.0, 1.2, false), word("lo", 1.2, 1.5, true), word("world", 1.5, 2.0, false)),
                    endTime = 2000,
                ),
                entry(9000, "later"),
            )
        val first = planKineticFromEntries(entries, emptyMap(), 0, 0).first { !it.isInstrumental }
        assertEquals(LineTiming.WORD, first.timing)
        assertEquals(listOf("Hello", "world"), first.tokens.map { it.rawText })
        assertEquals(listOf(1000L, 1500L), first.tokens.map { it.startMs })
    }

    @Test
    fun unsyncedEmptyAndPlaceholderLyricsGiveNoPlan() {
        assertTrue(planKineticFromEntries(emptyList(), emptyMap(), 0, 0).isEmpty())
        assertTrue(planKineticFromEntries(listOf(entry(0, "Just some plain text")), emptyMap(), 0, 0).isEmpty())
        assertTrue(planKineticFromEntries(listOf(entry(1000, "Lyrics not found"), entry(5000, "")), emptyMap(), 0, 0).isEmpty())
        assertTrue(
            planKineticFromEntries(
                listOf(entry(1000, "Aucune parole"), entry(5000, "")),
                emptyMap(),
                0,
                0,
                placeholderTexts = listOf("Aucune parole"),
            ).isEmpty(),
        )
    }

    @Test
    fun startsOfTheNonBackgroundBlocksNeverGoBackwards() {
        val entries = (0 until 30).map { entry(1000L + it * 3500L, "line number $it goes here") }
        val starts = planKineticFromEntries(entries, emptyMap(), 0, 0).filter { !it.isBackground }.map { it.startMs }
        assertEquals(starts.sorted(), starts)
    }
}
