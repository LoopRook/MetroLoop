// MetroLoop (Metrolist fork), GPL-3.0.
// T34: the current word shown by contrast alone, and the sync checks from the owner's report.
package com.metrolist.shared.ui.metroloop.lyrics.kinetic

import com.metrolist.shared.api.lyrics.LyricsUtils
import com.metrolist.shared.model.LyricsEntry
import com.metrolist.shared.model.WordTimestamp
import com.metrolist.shared.ui.metroloop.lyrics.core.LineAlign
import com.metrolist.shared.ui.metroloop.lyrics.core.LineTiming
import com.metrolist.shared.ui.metroloop.lyrics.core.StyledLine
import com.metrolist.shared.ui.metroloop.lyrics.core.StyledRow
import com.metrolist.shared.ui.metroloop.lyrics.core.StyledWord
import com.metrolist.shared.ui.metroloop.lyrics.core.repairWordOrder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KineticWordFocusTest {
    private fun line(
        text: String,
        times: List<Pair<Long, Long>>,
        timing: LineTiming = LineTiming.WORD,
    ): StyledLine {
        val parts = text.split(" ")
        val words =
            parts.mapIndexed { i, p ->
                StyledWord(
                    p,
                    times[i].first,
                    times[i].second,
                    i < parts.lastIndex,
                    timing == LineTiming.ESTIMATED,
                )
            }
        return StyledLine(
            index = 0,
            startMs = times.minOf { it.first },
            endMs = times.maxOf { it.second },
            text = text,
            words = words,
            timing = timing,
            agent = null,
            align = LineAlign.START,
            isBackground = false,
            backing = null,
            translation = null,
            romanized = null,
        )
    }

    private fun even(
        count: Int,
        start: Long = 1000L,
        each: Long = 400L,
    ) = (0 until count).map { start + it * each to start + (it + 1) * each }

    private fun block(line: StyledLine) = KineticPlanner.plan(listOf(StyledRow.Line(line))).single()

    private fun levels(
        block: KineticBlock,
        positionMs: Long,
    ) = block.tokens.indices.map { kineticWordLevel(block, it, positionMs) }

    private val near = 1e-4f

    @Test
    fun notSungYetIsDimmestTheCurrentWordBrightestSungInBetween() {
        val b = block(line("one two three four", even(4)))
        // 1600: "two" (1400..1800) is sung, "one" handed over at 1400 and settled by 1560, "three" not started.
        val l = levels(b, 1600L)
        assertEquals(KineticFocusSpec.SUNG_LEVEL, l[0], near)
        assertEquals(KineticFocusSpec.CURRENT_LEVEL, l[1], near)
        assertEquals(KineticFocusSpec.UPCOMING_LEVEL, l[2], near)
        assertEquals(KineticFocusSpec.UPCOMING_LEVEL, l[3], near)
        assertTrue(
            KineticFocusSpec.UPCOMING_LEVEL < KineticFocusSpec.SUNG_LEVEL && KineticFocusSpec.SUNG_LEVEL < KineticFocusSpec.CURRENT_LEVEL,
        )
        // Only the current word glows.
        assertEquals(1f, kineticWordGlow(b, 1, 1600L), near)
        assertEquals(listOf(0f, 0f), listOf(0, 2).map { kineticWordGlow(b, it, 1600L) })
    }

    @Test
    fun atEveryMomentOfALineOneWordIsTheBrightestAndItIsTheOneBeingSung() {
        val b = block(line("I can see it in your eyes", even(7, each = 300L)))
        // Sampled between the word starts (at a start two words are both full for that one instant).
        for (p in 1005L until 3100L step 10L) {
            val l = levels(b, p)
            val sung = b.tokens.indexOfLast { it.startMs <= p }
            val top = l.indices.maxBy { l[it] }
            assertEquals(sung, top, "at $p: $l")
            assertTrue(l.count { it > KineticFocusSpec.SUNG_LEVEL + 0.1f } <= 2, "at $p only the word lighting and the one leaving: $l")
        }
    }

    @Test
    fun theLastWordStaysCurrentUntilItEnds() {
        val b = block(line("one two", even(2)))
        assertEquals(KineticFocusSpec.CURRENT_LEVEL, kineticWordLevel(b, 1, 1750L), near)
        assertEquals(1f, kineticWordGlow(b, 1, 1750L), near)
        // Then it settles while the line's contrast leaves, so it no longer stands out.
        val after = 1800L + KineticFocusSpec.SETTLE_MS
        assertEquals(0f, kineticWordGlow(b, 1, after))
        assertTrue(kineticWordLevel(b, 1, after) < 0.9f)
    }

    @Test
    fun outsideItsLineEveryWordKeepsTheRecordedInk() {
        val b = block(line("one two three", even(3)))
        // Long before the line and after it has left (the contrast follows the line's own fade in and out).
        for (p in listOf(0L, 600L, 2200L + KineticFocusSpec.CONTRAST_OUT_MS, 9000L)) {
            assertEquals(listOf(1f, 1f, 1f), levels(b, p), "at $p")
            assertEquals(0f, kineticWordGlow(b, 0, p))
        }
        // It comes in smoothly: halfway through the line's fade in, the upcoming words are halfway to their level.
        val half = 1000L - KineticFocusSpec.LIGHT_IN_MS + KineticFocusSpec.CONTRAST_IN_MS / 2
        assertEquals((1f + KineticFocusSpec.UPCOMING_LEVEL) / 2f, kineticWordLevel(b, 2, half), 0.01f)
    }

    @Test
    fun aLineWithGuessedWordsKeepsOneContinuousLight() {
        val b = block(line("these words were guessed", even(4), LineTiming.ESTIMATED))
        assertTrue(b.isEstimated)
        for (p in 0L until 4000L step 25L) {
            assertEquals(List(4) { 1f }, levels(b, p), "at $p")
            assertTrue(b.tokens.indices.all { kineticWordGlow(b, it, p) == 0f })
        }
    }

    @Test
    fun aConnectorOrABoxedWordIsJustAsClearWhenItIsTheCurrentWord() {
        val b = block(line("love the way you are tonight", even(6)))
        val connector = b.tokens.indexOfFirst { it.role == KineticRole.CONNECTOR_ITALIC }
        val boxed = b.tokens.indexOfFirst { it.role == KineticRole.DISPLAY_BOXED }
        assertTrue(connector >= 0, "roles: ${b.tokens.map { it.role }}")
        for (i in listOf(connector, boxed).filter { it >= 0 }) {
            val p = b.tokens[i].startMs + 200L
            val l = levels(b, p)
            assertEquals(KineticFocusSpec.CURRENT_LEVEL, l[i], near)
            assertTrue(l.indices.filter { it != i }.all { l[it] <= KineticFocusSpec.SUNG_LEVEL + near }, "at $p: $l")
            assertEquals(1f, kineticWordGlow(b, i, p), near)
        }
    }

    @Test
    fun wordTimesThatRunBackwardsStillGiveOneCurrentWord() {
        // The planner is handed words whose starts go back ("three" starts before "two"): each moment still has one brightest
        // word, and it is a word that has started.
        val b = block(line("one two three four", listOf(1000L to 1400L, 1600L to 1900L, 1500L to 1700L, 1900L to 2300L)))
        for (p in 1005L until 2400L step 10L) {
            val l = levels(b, p)
            val top = l.indices.maxBy { l[it] }
            assertTrue(b.tokens[top].startMs - KineticFocusSpec.LIGHT_IN_MS <= p, "at $p: $l")
            assertTrue(l.count { it >= KineticFocusSpec.CURRENT_LEVEL - near } <= 1, "at $p: $l")
        }
    }

    // ---- the sync report -------------------------------------------------------------------------------------------------------

    private fun entry(
        time: Long,
        vararg words: Triple<String, Double, Double>,
    ) = LyricsEntry(
        time = time,
        text = words.joinToString(" ") { it.first },
        words = words.mapIndexed { i, w -> WordTimestamp(w.first, w.second, w.third, hasTrailingSpace = i < words.lastIndex) },
    )

    private fun plan(
        entries: List<LyricsEntry>,
        songOffsetMs: Int = 0,
    ) = planKineticFromEntries(entries, emptyMap(), songOffsetMs, globalOffsetMs = 0).filter { !it.isInstrumental }

    @Test
    fun aWordThatEndsBeforeItStartsIsKeptInItsPlace() {
        // Before T34 the row builder dropped it, so Kinetic and Timeline showed the line without that word.
        val lines =
            plan(
                listOf(
                    entry(1000, Triple("hold", 1.0, 1.4), Triple("me", 1.6, 1.5), Triple("close", 1.6, 2.0)),
                    entry(3000, Triple("now", 3.0, 3.5)),
                ),
            )
        assertEquals(listOf("hold", "me", "close"), lines.first().tokens.map { it.rawText })
        assertTrue(lines.first().tokens.all { it.endMs >= it.startMs })
    }

    @Test
    fun aWordThatStartsBeforeTheWordBeforeItStaysInReadingOrder() {
        // Before T34 the row builder sorted words by start, so this line read "me hold close".
        val lines =
            plan(
                listOf(
                    entry(1000, Triple("hold", 1.0, 1.4), Triple("me", 0.9, 1.6), Triple("close", 1.6, 2.0)),
                    entry(3000, Triple("now", 3.0, 3.5)),
                ),
            )
        val tokens = lines.first().tokens
        assertEquals(listOf("hold", "me", "close"), tokens.map { it.rawText })
        assertEquals(tokens.map { it.startMs }.sorted(), tokens.map { it.startMs }, "starts repaired forwards")
        assertEquals(1000L, tokens[1].startMs, "the early word starts with the word before it")
    }

    @Test
    fun wordsAlreadyInOrderAreNotTouched() {
        val words = listOf(WordTimestamp("a", 1.0, 1.5), WordTimestamp("b", 1.5, 2.0), WordTimestamp("c", 2.0, 2.0))
        assertEquals(words, repairWordOrder(words))
    }

    @Test
    fun aLineWhoseWordsAllHaveNoSpanIsStillLineTimed() {
        val lines = plan(listOf(entry(1000, Triple("all", 1.0, 1.0), Triple("flat", 1.0, 1.0)), entry(3000, Triple("now", 3.0, 3.5))))
        assertTrue(lines.first().isEstimated, "no real word span, so its words are guesses as before")
    }

    @Test
    fun theOffsetMovesTheWordsTheWayMetrolistsViewDoes() {
        // A +500 ms offset shows the lyrics 500 ms earlier: Metrolist reads position + offset, Kinetic moves the words back.
        val lines = plan(listOf(entry(10_000, Triple("late", 10.0, 10.5)), entry(12_000, Triple("now", 12.0, 12.5))), songOffsetMs = 500)
        val word = lines.first().tokens.single()
        assertEquals(9_500L, word.startMs)
        assertEquals(10_000L, LyricsUtils.lyricsPositionForOffset(word.startMs, 500))
    }

    @Test
    fun aLineOnlySongNeverLightsSingleWords() {
        // Paxsenix and LrcLib often have line times only: Kinetic guesses the words and lights the whole line at once, with only the
        // trailing cursor moving. That can look like "no sync" next to a word-timed song.
        val entries =
            listOf(LyricsEntry(time = 1000, text = "a line with no word times"), LyricsEntry(time = 4000, text = "and another one"))
        val blocks = plan(entries)
        assertTrue(blocks.all { it.isEstimated })
        for (b in blocks) {
            for (p in listOf(b.startMs, b.startMs + 500L, b.endMs)) assertTrue(levels(b, p).all { it == 1f })
        }
    }

    @Test
    fun theActiveLineAnywhereInTheSongDependsOnlyOnThePosition() {
        // Opening the lyrics mid-song, skipping with them open, or lyrics arriving late all ask the same stateless question.
        val entries =
            (0 until 20).map { i ->
                entry(i * 3000L + 1000L, Triple("w$i", (i * 3000 + 1000) / 1000.0, (i * 3000 + 1500) / 1000.0))
            }
        val timeline = KineticTimeline(plan(entries))
        val fresh = (0 until 20).map { i -> timeline.focusAt(i * 3000L + 1200L).active }
        val walked = (0 until 20).reversed().map { i -> timeline.focusAt(i * 3000L + 1200L).active }.reversed()
        assertEquals(fresh, walked)
        assertEquals(20, fresh.distinct().size, "every line is the active one in its own time")
    }
}
