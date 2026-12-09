// MetroLoop (Metrolist fork), GPL-3.0.
// Behaviour after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): proportional word timing.
package com.metrolist.shared.ui.metroloop.lyrics.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class EstimatedWordTimingTest {
    private fun estimate(
        text: String,
        start: Long = 1000,
        end: Long = 5000,
        weighting: WordWeighting = WordWeighting.VISUAL_WIDTH,
    ) = EstimatedWordTiming.estimate(text, start, end, weighting)

    private fun assertTiles(
        words: List<StyledWord>,
        start: Long,
        end: Long,
    ) {
        assertEquals(start, words.first().startMs)
        assertEquals(end, words.last().endMs)
        words.zipWithNext { a, b -> assertEquals(a.endMs, b.startMs, "words must follow each other with no hole") }
    }

    @Test
    fun wordsSumToTheLineSpan() {
        val words = estimate("I love you baby")
        assertEquals(4, words.size)
        assertEquals(4000L, words.sumOf { it.endMs - it.startMs })
        assertTiles(words, 1000, 5000)
        assertTrue(words.all { it.estimated })
    }

    @Test
    fun everyWordGetsAtLeastTheMinimum() {
        val words = estimate("I a supercalifragilisticexpialidocious b c", 0, 1500)
        assertTrue(words.all { it.endMs - it.startMs >= EstimatedWordTiming.MIN_WORD_MS }, words.toString())
        assertTiles(words, 0, 1500)
    }

    @Test
    fun theSharesFollowTheWidth() {
        val words = estimate("I love")
        assertTrue(words[0].endMs - words[0].startMs < words[1].endMs - words[1].startMs)
    }

    @Test
    fun theLastWordTakesTheRemainder() {
        val words = estimate("one two three", 0, 1000)
        val first = words[0].endMs - words[0].startMs
        val second = words[1].endMs - words[1].startMs
        assertEquals(1000L - first - second, words[2].endMs - words[2].startMs)
    }

    @Test
    fun aOneWordLineGetsTheWholeSpan() {
        val words = estimate("Hallelujah", 2000, 4000)
        assertEquals(1, words.size)
        assertEquals(2000L, words[0].startMs)
        assertEquals(4000L, words[0].endMs)
        assertEquals(false, words[0].trailingSpace)
    }

    @Test
    fun aVeryLongWordStaysOneWordAndLeavesRoomForTheOthers() {
        val long = "x".repeat(40)
        val alone = estimate(long, 0, 3000)
        assertEquals(1, alone.size)
        val mixed = estimate("a $long b", 0, 3000)
        assertEquals(3, mixed.size)
        assertTrue(mixed.all { it.endMs - it.startMs >= EstimatedWordTiming.MIN_WORD_MS })
        assertTiles(mixed, 0, 3000)
    }

    @Test
    fun aTooShortLineIsStretchedToFitItsWords() {
        val words = estimate("a b c d", 1000, 1100)
        assertEquals(1000L, words.first().startMs)
        assertEquals(1000L + 4 * EstimatedWordTiming.MIN_BUDGET_PER_WORD_MS, words.last().endMs)
        assertTrue(words.all { it.endMs - it.startMs >= EstimatedWordTiming.MIN_WORD_MS })
    }

    @Test
    fun blankTextGivesNoWords() {
        assertTrue(estimate("").isEmpty())
        assertTrue(estimate("   \t ").isEmpty())
    }

    @Test
    fun spacingIsKept() {
        val words = estimate("one  two")
        assertEquals(listOf("one", "two"), words.map { it.text })
        assertEquals(listOf(true, false), words.map { it.trailingSpace })
    }

    @Test
    fun strayPunctuationJoinsTheWordBeforeIt() {
        assertEquals(listOf("hello -", "world"), EstimatedWordTiming.tokenize("hello - world").map { it.text })
        assertEquals(listOf("- hello"), EstimatedWordTiming.tokenize("- hello").map { it.text })
        assertEquals(listOf("hello ..."), EstimatedWordTiming.tokenize("hello ...").map { it.text })
    }

    @Test
    fun acousticWeightFollowsVowelGroupsAndLength() {
        // groups * 3 + length (1..16) + 4
        assertEquals(3 + 1 + 4, EstimatedWordTiming.acousticWordWeight("a"))
        assertEquals(3 + 9 + 4, EstimatedWordTiming.acousticWordWeight("strengths"))
        assertEquals(9 + 9 + 4, EstimatedWordTiming.acousticWordWeight("beautiful"))
        assertEquals(3 + 2 + 4, EstimatedWordTiming.acousticWordWeight("hm"), "no vowel still counts one group")
        assertEquals(3 + 16 + 4, EstimatedWordTiming.acousticWordWeight("x".repeat(40)), "length is capped at 16")
    }

    @Test
    fun everyIdeographIsItsOwnSyllable() {
        assertEquals(3 * 3 + 3 + 4, EstimatedWordTiming.acousticWordWeight("你好吗"))
    }

    @Test
    fun allocationAlwaysTilesAndRespectsTheMinimum() {
        val cases =
            listOf(
                intArrayOf(1, 1, 1),
                intArrayOf(50, 1, 1, 1),
                intArrayOf(1, 1, 1, 50),
                intArrayOf(7),
                intArrayOf(3, 9, 2, 14, 1, 1, 6),
                IntArray(30) { it % 5 + 1 },
            )
        for (weights in cases) {
            for (total in listOf(weights.size * 90L, weights.size * 120L, 5000L, 60_000L)) {
                if (total < weights.size * EstimatedWordTiming.MIN_WORD_MS) continue
                val shares = EstimatedWordTiming.allocate(weights, total)
                assertEquals(total, shares.sum(), "weights ${weights.toList()} total $total")
                val detail = "weights ${weights.toList()} total $total: ${shares.toList()}"
                assertTrue(shares.all { it >= EstimatedWordTiming.MIN_WORD_MS }, detail)
            }
        }
    }

    @Test
    fun theSameInputGivesTheSameWords() {
        assertEquals(estimate("Same input every time"), estimate("Same input every time"))
    }

    @Test
    fun unspacedScriptGivesWordsThatRejoinToTheOriginal() {
        val text = "今日は天気がいいですね"
        val words = estimate(text, 0, 4000)
        assertTrue(words.isNotEmpty())
        assertEquals(text, words.joinToString("") { it.text })
        assertTiles(words, 0, 4000)
    }

    @Test
    fun aCeilingStopsTheStretchRule() {
        val words = EstimatedWordTiming.estimate("a b c d e f g h i j", 10_000, 10_900, WordWeighting.VISUAL_WIDTH, ceilingMs = 10_900)
        assertEquals(10, words.size)
        assertEquals(10_900L, words.last().endMs)
        assertTiles(words, 10_000, 10_900)
        assertTrue(words.all { it.endMs > it.startMs })
    }

    @Test
    fun aCeilingTooTightForTheMinimumSharesEvenly() {
        val words = EstimatedWordTiming.estimate("a b c d e f", 0, 300, WordWeighting.VISUAL_WIDTH, ceilingMs = 300)
        assertEquals(300L, words.last().endMs)
        assertTrue(words.all { it.endMs - it.startMs >= 50 }, words.toString())
        val none = EstimatedWordTiming.estimate("a b", 500, 500, WordWeighting.VISUAL_WIDTH, ceilingMs = 500)
        assertTrue(none.all { it.endMs == 500L })
    }

    @Test
    fun aRoomyCeilingChangesNothing() {
        assertEquals(
            estimate("I love you baby"),
            EstimatedWordTiming.estimate("I love you baby", 1000, 5000, WordWeighting.VISUAL_WIDTH, ceilingMs = 9000),
        )
    }
}
