/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): the Timeline style's phrase planner. Re-implemented from
 * recorded parameters (4000 ms instrumental threshold, 3 dot words, 90 ms word floor); no Obsidian
 * source copied.
 */

package com.metrolist.shared.ui.metroloop.lyrics.timeline

import com.metrolist.shared.model.AgentInfo
import com.metrolist.shared.model.LyricsEntry
import com.metrolist.shared.ui.metroloop.lyrics.core.CodePointScript
import com.metrolist.shared.ui.metroloop.lyrics.core.DEFAULT_MIN_GAP_MS
import com.metrolist.shared.ui.metroloop.lyrics.core.EstimatedWordTiming
import com.metrolist.shared.ui.metroloop.lyrics.core.LineTiming
import com.metrolist.shared.ui.metroloop.lyrics.core.StyledLine
import com.metrolist.shared.ui.metroloop.lyrics.core.StyledRow
import com.metrolist.shared.ui.metroloop.lyrics.core.StyledWord
import com.metrolist.shared.ui.metroloop.lyrics.core.WordWeighting
import com.metrolist.shared.ui.metroloop.lyrics.core.buildStyledRows
import com.metrolist.shared.ui.metroloop.lyrics.core.codePointsOf
import com.metrolist.shared.ui.metroloop.lyrics.core.graphemeClusters
import com.metrolist.shared.ui.metroloop.lyrics.core.isRtlDominant
import com.metrolist.shared.ui.metroloop.lyrics.core.scriptOfCodePoint
import com.metrolist.shared.ui.metroloop.lyrics.core.visualWidthUnits

/** Knobs of [planTimeline]. The defaults are what the Timeline style ships with. */
data class TimelinePlannerConfig(
    /** A pause of at least this long between two phrases becomes an instrumental phrase. */
    val minGapMs: Long = DEFAULT_MIN_GAP_MS,
    /**
     * A line wider than this ([visualWidthUnits] summed over its words, spaces included) is cut into
     * balanced phrases at word boundaries, so the ring never crosses a whole screen of text in one go.
     * `0` or less turns cutting off.
     */
    val maxPhraseUnits: Int = TimelinePlanner.DEFAULT_MAX_PHRASE_UNITS,
    /**
     * A single word wider than this ([visualWidthUnits]) is cut into balanced pieces (by grapheme), each a word of its
     * own with a share of the time, so no slot is wider than a stage. `0` or less turns it off.
     */
    val maxWordUnits: Int = TimelinePlanner.DEFAULT_MAX_WORD_UNITS,
)

object TimelinePlanner {
    /** Every phrase lasts at least this long, so the ring always visits it (also for two lines that start together). */
    const val MIN_PHRASE_MS = 120L

    /** An instrumental phrase is made of this many dots. */
    const val INSTRUMENTAL_DOTS = 3

    const val DEFAULT_MAX_PHRASE_UNITS = 60
    const val DEFAULT_MAX_WORD_UNITS = 36
}

/**
 * Builds the Timeline's phrases from the shared row model.
 *
 * Use rows from `buildStyledRows(estimateWords = true, weighting = WordWeighting.ACOUSTIC)` (see
 * [buildTimelinePlan]). A line that arrives with no words is estimated here, so the planner also works with
 * rows built without it.
 *
 * Rules, each covered by a test:
 * - Blank lines and "..." lines (dots only, at least two characters) are dropped. A hole of at least [TimelinePlannerConfig.minGapMs] left by
 *   that (or by anything else) becomes an instrumental phrase, and neighbouring instrumentals are merged.
 * - Syllables a provider split inside one word are merged back into the word. CJK and other unspaced
 *   scripts keep the provider's pieces.
 * - Phrases are sorted, never overlap, and last at least [TimelinePlanner.MIN_PHRASE_MS]. A phrase that starts
 *   with the one before is pushed later by up to that much. Words are clamped into their phrase.
 * - A phrase ends at the later of its line end and its last word end, cut at the next phrase start.
 * - An instrumental phrase has three dot words of equal length and, like every phrase, lasts at least that long. A
 *   `minGapMs` of 0 or less means no instrumentals at all.
 * - Inline backing vocals are not drawn (the style shows the original text only); a standalone background
 *   line is a phrase of its own with `isBackground = true`.
 * - Right-to-left follows each line's own script ([isRtlDominant]). An instrumental phrase takes the
 *   direction of the lyric before it.
 *
 * The result is a pure function of the input: the same rows always give the same plan.
 */
fun planTimeline(
    rows: List<StyledRow>,
    config: TimelinePlannerConfig = TimelinePlannerConfig(),
): TimelinePlan {
    val ordered = rows.sortedBy { it.startMs }
    val drafts = ArrayList<Draft>(ordered.size)
    ordered.forEachIndexed { i, row ->
        when (row) {
            is StyledRow.Gap -> {
                if (config.minGapMs > 0 && row.endMs - row.startMs >= TimelinePlanner.MIN_PHRASE_MS) {
                    drafts += Draft.instrumental(row.startMs, row.endMs)
                }
            }

            is StyledRow.Line -> {
                lineDrafts(row.line, ordered.getOrNull(i + 1)?.startMs, config)?.let { drafts += it }
            }
        }
    }
    val withGaps = mergeInstrumentals(fillHoles(spreadStarts(drafts), config.minGapMs))
    return TimelinePlan(finish(withGaps))
}

/**
 * The whole pipeline from lyric entries: `buildStyledRows` with the settings the Timeline style needs
 * (estimated words with acoustic weights, a trailing instrumental up to [trackDurationMs]), then [planTimeline].
 * An empty plan means: use another view (unsynced, empty or placeholder lyrics).
 *
 * [songOffsetMs] and [globalOffsetMs] must be the values the other styles get (`uiState.lyricsOffsetMs` and
 * `Settings.shared.globalLyricsOffsetMs`).
 */
fun buildTimelinePlan(
    entries: List<LyricsEntry>,
    agents: Map<String, AgentInfo>,
    songOffsetMs: Int,
    globalOffsetMs: Int,
    trackDurationMs: Long?,
    placeholderTexts: Collection<String> = emptyList(),
    config: TimelinePlannerConfig = TimelinePlannerConfig(),
): TimelinePlan =
    planTimeline(
        buildStyledRows(
            entries = entries,
            agents = agents,
            songOffsetMs = songOffsetMs,
            globalOffsetMs = globalOffsetMs,
            trackDurationMs = trackDurationMs,
            minGapMs = config.minGapMs,
            estimateWords = true,
            weighting = WordWeighting.ACOUSTIC,
            respectAgents = false,
            placeholderTexts = placeholderTexts,
            trailingGap = true,
        ),
        config,
    )

// ---------------------------------------------------------------------------------------------
// Internals
// ---------------------------------------------------------------------------------------------

private class RawWord(
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val trailingSpace: Boolean,
    val estimated: Boolean,
)

/** A phrase before the sort-out passes: times may still overlap and words may lie outside the phrase. */
private class Draft(
    val startMs: Long,
    val rawEndMs: Long,
    val text: String,
    val words: List<RawWord>,
    val instrumental: Boolean,
    val timing: LineTiming?,
    val isBackground: Boolean,
    val isRtl: Boolean,
    val sourceIndex: Int?,
) {
    fun copyTimes(
        start: Long,
        end: Long,
    ) = Draft(start, end, text, words, instrumental, timing, isBackground, isRtl, sourceIndex)

    companion object {
        fun instrumental(
            start: Long,
            end: Long,
        ) = Draft(start, end, "", emptyList(), true, null, false, false, null)
    }
}

private val DotCharacters = setOf('.', '…', '·', '•', '⋯')

internal fun isDotsOnly(text: String): Boolean {
    val trimmed = text.filterNot { it.isWhitespace() }
    return trimmed.length >= 2 && trimmed.all { it in DotCharacters }
}

private fun lineDrafts(
    line: StyledLine,
    nextStartMs: Long?,
    config: TimelinePlannerConfig,
): List<Draft>? {
    if (line.text.isBlank() || isDotsOnly(line.text)) return null
    val provided = if (line.words.isNotEmpty()) mergeSyllables(line.words) else emptyList()
    val timing: LineTiming
    val words: List<RawWord>
    if (provided.isNotEmpty()) {
        timing = line.timing
        words = splitHugeWords(provided, config.maxWordUnits)
    } else {
        // No usable provider words (a line-only row, or only blank words): guess them from the text.
        timing = LineTiming.ESTIMATED
        words =
            splitHugeWords(
                EstimatedWordTiming
                    .estimate(line.text, line.startMs, line.endMs, WordWeighting.ACOUSTIC, nextStartMs)
                    .map { RawWord(it.text, it.startMs, it.endMs, it.trailingSpace, true) },
                config.maxWordUnits,
            )
    }
    if (words.isEmpty()) return null
    val rtl = isRtlDominant(line.text)
    val chunks = splitLongLine(words, config.maxPhraseUnits)
    return chunks.mapIndexed { i, chunk ->
        val start = if (i == 0) minOf(line.startMs, chunk.first().startMs) else chunk.first().startMs
        val end = if (i == chunks.lastIndex) maxOf(line.endMs, chunk.last().endMs) else chunk.last().endMs
        Draft(
            startMs = start,
            rawEndMs = end,
            text = if (chunks.size == 1) line.text.trim() else textOf(chunk),
            words = chunk,
            instrumental = false,
            timing = timing,
            isBackground = line.isBackground,
            isRtl = rtl,
            sourceIndex = line.index,
        )
    }
}

private fun textOf(words: List<RawWord>): String =
    buildString {
        words.forEachIndexed { i, w ->
            append(w.text)
            if (w.trailingSpace && i != words.lastIndex) append(' ')
        }
    }

private fun boundaryIsPlain(
    text: String,
    first: Boolean,
): Boolean {
    val cps = codePointsOf(text)
    if (cps.isEmpty()) return false
    return scriptOfCodePoint(if (first) cps.first() else cps.last()) == CodePointScript.OTHER
}

/** Joins provider syllables that touch ("won" "der" "ful") into whole words. Unspaced scripts stay as given. */
private fun mergeSyllables(words: List<StyledWord>): List<RawWord> {
    val out = ArrayList<RawWord>()
    var previousTrailing = true
    var previousEstimated = false
    for (w in words) {
        if (w.text.isBlank()) {
            previousTrailing = true
            continue
        }
        val last = out.lastOrNull()
        val joins =
            last != null && !previousTrailing && !previousEstimated && !w.estimated &&
                boundaryIsPlain(last.text, first = false) && boundaryIsPlain(w.text, first = true)
        if (joins) {
            out[out.lastIndex] =
                RawWord(
                    last.text + w.text,
                    last.startMs,
                    maxOf(last.endMs, w.endMs),
                    w.trailingSpace,
                    estimated = false,
                )
        } else {
            out += RawWord(w.text, w.startMs, w.endMs, w.trailingSpace, w.estimated)
        }
        previousTrailing = w.trailingSpace
        previousEstimated = w.estimated
    }
    return out
}

/** Cuts a word wider than [maxUnits] into balanced pieces by grapheme, sharing its time. */
private fun splitHugeWords(
    words: List<RawWord>,
    maxUnits: Int,
): List<RawWord> {
    if (maxUnits <= 0 || words.none { visualWidthUnits(it.text) > maxUnits }) return words
    val out = ArrayList<RawWord>(words.size + 4)
    for (w in words) {
        val units = visualWidthUnits(w.text)
        val clusters = graphemeClusters(w.text)
        if (units <= maxUnits || clusters.size < 2) {
            out += w
            continue
        }
        val pieces = ((units + maxUnits - 1) / maxUnits).coerceAtMost(clusters.size)
        val span = w.endMs - w.startMs
        var from = 0
        for (p in 1..pieces) {
            val to = if (p == pieces) clusters.size else clusters.size * p / pieces
            val start = w.startMs + span * from / clusters.size
            val end = if (p == pieces) w.endMs else w.startMs + span * to / clusters.size
            out += RawWord(clusters.subList(from, to).joinToString(""), start, end, p == pieces && w.trailingSpace, w.estimated)
            from = to
        }
    }
    return out
}

/** Cuts a very long line into balanced chunks at word boundaries. */
private fun splitLongLine(
    words: List<RawWord>,
    maxUnits: Int,
): List<List<RawWord>> {
    if (maxUnits <= 0 || words.size < 2) return listOf(words)
    val units = words.map { visualWidthUnits(it.text) + 1 }
    val total = units.sum()
    if (total <= maxUnits) return listOf(words)
    val pieces = ((total + maxUnits - 1) / maxUnits).coerceAtMost(words.size)
    val chunks = ArrayList<List<RawWord>>()
    var from = 0
    var consumed = 0
    for (p in 1 until pieces) {
        val target = total.toDouble() * p / pieces
        var to = from
        var running = consumed
        // Take words until the running total reaches the target, keeping at least one word per remaining chunk.
        while (to < words.size - (pieces - p) && running + units[to] / 2.0 <= target) {
            running += units[to]
            to++
        }
        if (to == from) {
            running += units[to]
            to++
        }
        chunks += words.subList(from, to)
        from = to
        consumed = running
    }
    chunks += words.subList(from, words.size)
    return chunks
}

/** Every phrase starts at least [TimelinePlanner.MIN_PHRASE_MS] after the one before. */
private fun spreadStarts(drafts: List<Draft>): List<Draft> {
    val out = ArrayList<Draft>(drafts.size)
    var previousStart = Long.MIN_VALUE
    for (d in drafts) {
        val start = if (out.isEmpty()) d.startMs else maxOf(d.startMs, previousStart + TimelinePlanner.MIN_PHRASE_MS)
        out += if (start == d.startMs) d else d.copyTimes(start, d.rawEndMs)
        previousStart = start
    }
    return out
}

private fun effectiveEnd(d: Draft): Long {
    val lastWordEnd = d.words.lastOrNull()?.endMs ?: d.startMs
    return maxOf(d.rawEndMs, lastWordEnd, d.startMs + TimelinePlanner.MIN_PHRASE_MS)
}

/** Adds an instrumental phrase wherever [minGapMs] or more passes with nothing sung. */
private fun fillHoles(
    drafts: List<Draft>,
    minGapMs: Long,
): List<Draft> {
    val out = ArrayList<Draft>(drafts.size)
    for (i in drafts.indices) {
        val d = drafts[i]
        out += d
        val next = drafts.getOrNull(i + 1) ?: continue
        val end = minOf(effectiveEnd(d), next.startMs)
        if (minGapMs > 0 && next.startMs - end >= maxOf(minGapMs, TimelinePlanner.MIN_PHRASE_MS) && !d.instrumental && !next.instrumental) {
            out += Draft.instrumental(end, next.startMs)
        }
    }
    return out
}

private fun mergeInstrumentals(drafts: List<Draft>): List<Draft> {
    val out = ArrayList<Draft>(drafts.size)
    for (d in drafts) {
        val last = out.lastOrNull()
        if (last != null && last.instrumental && d.instrumental) {
            out[out.lastIndex] = Draft.instrumental(last.startMs, maxOf(last.rawEndMs, d.rawEndMs))
        } else {
            out += d
        }
    }
    return out
}

private fun finish(drafts: List<Draft>): List<TimelinePhrase> {
    val phrases = ArrayList<TimelinePhrase>(drafts.size)
    var lastLyricRtl: Boolean? = null
    drafts.forEachIndexed { i, d ->
        val nextStart = drafts.getOrNull(i + 1)?.startMs
        var end = if (d.instrumental) maxOf(d.rawEndMs, d.startMs + TimelinePlanner.MIN_PHRASE_MS) else effectiveEnd(d)
        if (nextStart != null) end = minOf(end, nextStart)
        end = maxOf(end, d.startMs)
        val rtl = if (d.instrumental) lastLyricRtl ?: drafts.firstOrNull { !it.instrumental }?.isRtl ?: false else d.isRtl
        if (!d.instrumental) lastLyricRtl = d.isRtl
        phrases +=
            TimelinePhrase(
                index = i,
                startMs = d.startMs,
                endMs = end,
                text = d.text,
                words = if (d.instrumental) dotWords(d.startMs, end) else clampWords(d.words, d.startMs, end),
                kind = if (d.instrumental) TimelinePhraseKind.INSTRUMENTAL else TimelinePhraseKind.LYRIC,
                timing = d.timing,
                isBackground = d.isBackground,
                isRtl = rtl,
                sourceIndex = d.sourceIndex,
            )
    }
    return phrases
}

private fun dotWords(
    startMs: Long,
    endMs: Long,
): List<TimelineWord> {
    val n = TimelinePlanner.INSTRUMENTAL_DOTS
    val length = endMs - startMs
    return List(n) { i ->
        TimelineWord(
            text = "",
            startMs = startMs + length * i / n,
            endMs = if (i == n - 1) endMs else startMs + length * (i + 1) / n,
            indexInPhrase = i,
            estimated = true,
        )
    }
}

private fun clampWords(
    words: List<RawWord>,
    startMs: Long,
    endMs: Long,
): List<TimelineWord> {
    var previousStart = startMs
    return words.mapIndexed { i, w ->
        val s = w.startMs.coerceIn(previousStart, endMs)
        val e = w.endMs.coerceIn(s, endMs)
        previousStart = s
        TimelineWord(w.text, s, e, i, w.estimated)
    }
}
