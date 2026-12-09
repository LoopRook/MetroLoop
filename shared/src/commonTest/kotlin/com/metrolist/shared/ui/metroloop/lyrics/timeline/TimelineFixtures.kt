// MetroLoop (Metrolist fork), GPL-3.0.
// Behaviour after Obsidian Music v3.5.1 by Varun (github.com/Varun7009): Timeline test fixtures, built in code.
package com.metrolist.shared.ui.metroloop.lyrics.timeline

import com.metrolist.shared.ui.metroloop.lyrics.core.LineAlign
import com.metrolist.shared.ui.metroloop.lyrics.core.LineTiming
import com.metrolist.shared.ui.metroloop.lyrics.core.StyledLine
import com.metrolist.shared.ui.metroloop.lyrics.core.StyledRow
import com.metrolist.shared.ui.metroloop.lyrics.core.StyledWord

internal fun sw(
    text: String,
    start: Long,
    end: Long,
    space: Boolean = true,
    estimated: Boolean = false,
) = StyledWord(text, start, end, space, estimated)

/** A row for the planner. With no [words] it is a line-only row. */
internal fun lineRow(
    start: Long,
    end: Long,
    text: String,
    words: List<StyledWord> = emptyList(),
    index: Int = 0,
    background: Boolean = false,
    timing: LineTiming = if (words.isEmpty()) LineTiming.LINE else LineTiming.WORD,
): StyledRow.Line =
    StyledRow.Line(
        StyledLine(
            index = index,
            startMs = start,
            endMs = end,
            text = text,
            words = words,
            timing = timing,
            agent = null,
            align = LineAlign.START,
            isBackground = background,
            backing = null,
            translation = null,
            romanized = null,
        ),
    )

/** A word-synced row whose words share the line evenly. */
internal fun evenRow(
    start: Long,
    end: Long,
    text: String,
    index: Int = 0,
): StyledRow.Line {
    val tokens = text.split(' ')
    val step = (end - start) / tokens.size
    val words =
        tokens.mapIndexed { i, t ->
            sw(t, start + step * i, if (i == tokens.lastIndex) end else start + step * (i + 1), space = i != tokens.lastIndex)
        }
    return lineRow(start, end, text, words, index)
}

internal fun gapRow(
    start: Long,
    end: Long,
) = StyledRow.Gap(start, end)

internal fun tword(
    text: String,
    start: Long,
    end: Long,
    index: Int,
) = TimelineWord(text, start, end, index, estimated = false)

/** A lyric phrase whose [wordCount] words share [start]..[end] evenly. */
internal fun lyric(
    index: Int,
    start: Long,
    end: Long,
    wordCount: Int = 3,
    rtl: Boolean = false,
): TimelinePhrase {
    val step = (end - start) / wordCount
    val words =
        List(wordCount) { i ->
            tword("w$index$i", start + step * i, if (i == wordCount - 1) end else start + step * (i + 1), i)
        }
    return TimelinePhrase(
        index = index,
        startMs = start,
        endMs = end,
        text = words.joinToString(" ") { it.text },
        words = words,
        kind = TimelinePhraseKind.LYRIC,
        timing = LineTiming.WORD,
        isBackground = false,
        isRtl = rtl,
        sourceIndex = index,
    )
}

/** An instrumental phrase with three equal dots. */
internal fun instrumental(
    index: Int,
    start: Long,
    end: Long,
): TimelinePhrase {
    val n = 3
    val len = end - start
    val words =
        List(n) { i ->
            TimelineWord("", start + len * i / n, if (i == n - 1) end else start + len * (i + 1) / n, i, estimated = true)
        }
    return TimelinePhrase(index, start, end, "", words, TimelinePhraseKind.INSTRUMENTAL, null, false, false, null)
}

internal fun planOf(vararg phrases: TimelinePhrase) = TimelinePlan(phrases.toList())

internal fun widthsOf(
    plan: TimelinePlan,
    width: Float = 60f,
): List<List<Float>> = plan.phrases.map { p -> p.words.map { width } }

internal val PhoneMetrics = resolveTimelineMetrics(widthDp = 390f, heightDp = 844f, statusTopDp = 24f, navBottomDp = 24f)

/** The invariants every plan must keep, whatever the input. */
internal fun assertPlanInvariants(plan: TimelinePlan) {
    val p = plan.phrases
    p.forEachIndexed { i, phrase ->
        kotlin.test.assertEquals(i, phrase.index, "index of phrase $i")
        kotlin.test.assertTrue(phrase.words.isNotEmpty(), "phrase $i has words")
        kotlin.test.assertTrue(phrase.endMs >= phrase.startMs, "phrase $i ends after it starts")
        kotlin.test.assertTrue(phrase.durationMs >= TimelinePlanner.MIN_PHRASE_MS, "phrase $i lasts at least the minimum")
        if (i > 0) {
            kotlin.test.assertTrue(p[i - 1].endMs <= phrase.startMs, "phrase ${i - 1} ends before phrase $i starts")
            kotlin.test.assertTrue(p[i - 1].startMs < phrase.startMs, "starts are strictly increasing at $i")
        }
        var previous = phrase.startMs
        phrase.words.forEachIndexed { w, word ->
            kotlin.test.assertEquals(w, word.indexInPhrase)
            kotlin.test.assertTrue(word.startMs >= previous, "word $w of phrase $i starts in order")
            kotlin.test.assertTrue(word.endMs >= word.startMs, "word $w of phrase $i has a length")
            kotlin.test.assertTrue(word.endMs <= phrase.endMs, "word $w of phrase $i ends inside the phrase")
            previous = word.startMs
        }
    }
}
