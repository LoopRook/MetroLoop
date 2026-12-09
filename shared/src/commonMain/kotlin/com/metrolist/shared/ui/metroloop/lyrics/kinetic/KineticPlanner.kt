/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): the Kinetic planner (row breaking, word roles, casing).
 * Re-implemented from recorded rules; no Obsidian source copied. Where a recorded rule looked odd
 * it was changed to read well; each such place says so.
 */

package com.metrolist.shared.ui.metroloop.lyrics.kinetic

import com.metrolist.shared.model.AgentInfo
import com.metrolist.shared.model.LyricsEntry
import com.metrolist.shared.ui.metroloop.lyrics.core.DEFAULT_MIN_GAP_MS
import com.metrolist.shared.ui.metroloop.lyrics.core.EstimatedWordTiming
import com.metrolist.shared.ui.metroloop.lyrics.core.LineTiming
import com.metrolist.shared.ui.metroloop.lyrics.core.ScriptProfile
import com.metrolist.shared.ui.metroloop.lyrics.core.StyledLine
import com.metrolist.shared.ui.metroloop.lyrics.core.StyledRow
import com.metrolist.shared.ui.metroloop.lyrics.core.StyledWord
import com.metrolist.shared.ui.metroloop.lyrics.core.UnspacedSegmenter
import com.metrolist.shared.ui.metroloop.lyrics.core.WordWeighting
import com.metrolist.shared.ui.metroloop.lyrics.core.buildStyledRows
import com.metrolist.shared.ui.metroloop.lyrics.core.classifyScript
import com.metrolist.shared.ui.metroloop.lyrics.core.graphemeCount
import com.metrolist.shared.ui.metroloop.lyrics.core.hasCombiningMarks
import com.metrolist.shared.ui.metroloop.lyrics.core.isRtlDominant
import com.metrolist.shared.ui.metroloop.lyrics.core.visualWidthUnits

/**
 * The one call the Kinetic view makes: Metrolist's entries in, stage blocks out.
 *
 * It fixes the arguments Kinetic needs so no caller can get them wrong: words are estimated for line-only
 * songs (weighted by visual width), there is **no trailing gap** after the last line, and duet lanes are off.
 * [songOffsetMs] is `uiState.lyricsOffsetMs` and [globalOffsetMs] is `Settings.shared.globalLyricsOffsetMs`;
 * the offset is applied once, here. An empty result means "not drawable" (unsynced, empty or placeholder
 * lyrics): the host then shows Metrolist's own view.
 *
 * [agents] is accepted so the call site matches the other styles, but **Kinetic ignores it**: it has no duet lanes.
 * [minGapMs] is raised to at least [MIN_ALLOWED_GAP_MS], so a stray 0 cannot turn the stage into a column of breaks.
 *
 * **This builds every token, row and width, so build it once.** In Compose, `remember(entries, songOffsetMs,
 * globalOffsetMs, maxCharsPerRow, placeholderTexts)` (`maxCharsPerRow` must be a key, or a rotation keeps the old
 * row breaks), then `remember(blocks) { KineticTimeline(blocks) }`. Per frame only the cheap lookups of
 * [KineticTimeline] and [KineticProgress] run.
 */
fun planKineticFromEntries(
    entries: List<LyricsEntry>,
    agents: Map<String, AgentInfo>,
    songOffsetMs: Int,
    globalOffsetMs: Int,
    maxCharsPerRow: Int = KineticPlanner.DEFAULT_MAX_CHARS,
    minGapMs: Long = DEFAULT_MIN_GAP_MS,
    placeholderTexts: Collection<String> = emptyList(),
): List<KineticBlock> =
    KineticPlanner.plan(
        rows =
            buildStyledRows(
                entries = entries,
                agents = agents,
                songOffsetMs = songOffsetMs,
                globalOffsetMs = globalOffsetMs,
                trackDurationMs = null,
                minGapMs = minGapMs.coerceAtLeast(MIN_ALLOWED_GAP_MS),
                estimateWords = true,
                weighting = WordWeighting.VISUAL_WIDTH,
                respectAgents = false,
                placeholderTexts = placeholderTexts,
                trailingGap = false,
            ),
        maxCharsPerRow = maxCharsPerRow,
    )

/** The shortest instrumental-break threshold [planKineticFromEntries] accepts. */
const val MIN_ALLOWED_GAP_MS = 1000L

/** Turns styled rows into Kinetic blocks. Pure and deterministic: the same rows always give the same roles. */
object KineticPlanner {
    const val DEFAULT_MAX_CHARS = 15
    const val MIN_MAX_CHARS = 10
    const val MAX_MAX_CHARS = 28

    /** A row holds at most this many words in Latin text, and [MAX_TOKENS_OTHER] in other scripts. */
    const val MAX_TOKENS_LATIN = 4
    const val MAX_TOKENS_OTHER = 5

    private const val CONNECTOR_WIDTH_FACTOR = 0.65f
    private const val CONNECTOR_MIN_WIDTH = 2
    private const val BOXED_MIN_GRAPHEMES = 2
    private const val BOXED_MAX_GRAPHEMES = 11
    private const val OUTLINED_MIN_GRAPHEMES = 4
    private const val OUTLINED_MAX_GRAPHEMES = 10
    private const val MIN_SOLIDS_FOR_PICK = 3
    private const val MIN_SOLIDS_FOR_OUTLINE = 3
    private const val MIN_WORDS_FOR_CONNECTORS = 3

    /** Words that become small italic connectors when they sit inside a block of three or more words. */
    val ConnectorWords: Set<String> =
        setOf(
            "into",
            "with",
            "the",
            "a",
            "an",
            "to",
            "of",
            "on",
            "in",
            "for",
            "and",
            "or",
            "but",
            "by",
            "at",
            "from",
            "as",
            "my",
            "her",
            "his",
            "our",
            "your",
            "their",
            "it",
            "is",
            "are",
            "was",
            "were",
            "be",
            "im",
            "i'm",
        )

    /**
     * Plans [rows] (from `buildStyledRows`, ideally with `estimateWords = true` and `trailingGap = false`; use
     * [planKineticFromEntries]).
     *
     * - Blank lines are dropped. A [StyledRow.Gap] becomes an instrumental block, at the start or between lines;
     *   one after the last line is dropped (Kinetic has no trailing instrumental block).
     * - A backing vocal becomes its own background block right after its line.
     * - A line with no word times is split into guessed words ([KineticToken.estimated]) so the layout works.
     * - [maxCharsPerRow] is limited to 10..28.
     * - Roles are seeded by the lyric block's position among the lyric blocks (instrumental breaks do not count),
     *   so the look of a line does not change when the gap threshold does.
     */
    fun plan(
        rows: List<StyledRow>,
        maxCharsPerRow: Int = DEFAULT_MAX_CHARS,
    ): List<KineticBlock> {
        val maxChars = maxCharsPerRow.coerceIn(MIN_MAX_CHARS, MAX_MAX_CHARS)
        val out = ArrayList<KineticBlock>()
        var seed = 0
        val nextStarts = nextLineStarts(rows)
        for ((rowIndex, row) in rows.withIndex()) {
            when (row) {
                is StyledRow.Gap -> {
                    if (row.endMs > row.startMs) out += instrumentalBlock(row)
                }

                is StyledRow.Line -> {
                    val main = buildBlock(row.line, seed, maxChars, isBackground = row.line.isBackground, ceilingMs = nextStarts[rowIndex])
                    if (main != null) {
                        out += main
                        seed++
                    }
                    val backing = row.line.backing?.let { buildBlock(it, seed, maxChars, isBackground = true, ceilingMs = null) }
                    if (backing != null) {
                        out += backing.copy(parentBlockIndex = if (main != null) out.lastIndex else KineticBlock.NO_PARENT)
                        seed++
                    }
                }
            }
        }
        while (out.isNotEmpty() && out.last().isInstrumental) out.removeAt(out.lastIndex)
        if (out.none { !it.isInstrumental }) return emptyList()
        return out.mapIndexed { index, block -> block.copy(index = index) }
    }

    /** For each row, the start of the next main line after it (null when none, or when it starts earlier; equal is kept). */
    private fun nextLineStarts(rows: List<StyledRow>): Array<Long?> {
        val result = arrayOfNulls<Long>(rows.size)
        var next: Long? = null
        for (i in rows.indices.reversed()) {
            val row = rows[i]
            if (row is StyledRow.Line && !row.line.isBackground) {
                result[i] = next?.takeIf { it >= row.line.startMs }
                next = row.line.startMs
            }
        }
        return result
    }

    private fun instrumentalBlock(gap: StyledRow.Gap) =
        KineticBlock(
            index = 0,
            sourceIndex = -1,
            parentBlockIndex = KineticBlock.NO_PARENT,
            startMs = gap.startMs,
            endMs = gap.endMs,
            rawText = "",
            rows = emptyList(),
            isBackground = false,
            isInstrumental = true,
            timing = LineTiming.LINE,
            script = ScriptProfile.LATIN,
            isRtl = false,
        )

    private fun buildBlock(
        line: StyledLine,
        seed: Int,
        maxChars: Int,
        isBackground: Boolean,
        ceilingMs: Long?,
    ): KineticBlock? {
        val words = wordsOf(line, ceilingMs)
        if (words.isEmpty()) return null
        val estimated = words.any { it.estimated }
        val spaced = words.joinToString(" ") { it.text.trim() }
        val text = line.text.trim().ifBlank { spaced }
        val script = classifyScript(text)
        val raw = words.map { it.text.trim() }
        val roles = assignRoles(raw, script, seed)
        val latinBlock = script == ScriptProfile.LATIN
        val idPrefix = "${line.index}${if (isBackground) "b" else ""}"
        val tokens =
            words.mapIndexed { i, word ->
                val role = roles[i]
                val display = formatDisplayText(raw[i], role, latinBlock)
                KineticToken(
                    id = "$idPrefix:$i",
                    displayText = display,
                    rawText = raw[i],
                    role = role,
                    startMs = word.startMs,
                    endMs = word.endMs.coerceAtLeast(word.startMs),
                    indexInBlock = i,
                    script = classifyScript(raw[i]),
                    hasCombiningMarks = hasCombiningMarks(raw[i]),
                    estimated = word.estimated,
                    widthUnits = tokenWidth(display, role),
                )
            }
        val start = line.startMs
        val lastTokenEnd = tokens.maxOf { it.endMs }
        val lineEnd = if (estimated && ceilingMs != null) minOf(line.endMs, maxOf(ceilingMs, lastTokenEnd)) else line.endMs
        val end = maxOf(lineEnd, lastTokenEnd, start)
        return KineticBlock(
            index = 0,
            sourceIndex = line.index,
            parentBlockIndex = KineticBlock.NO_PARENT,
            startMs = start,
            endMs = end,
            rawText = text,
            rows = groupIntoRows(tokens, maxChars, if (latinBlock) MAX_TOKENS_LATIN else MAX_TOKENS_OTHER),
            isBackground = isBackground,
            isInstrumental = false,
            timing = if (estimated) LineTiming.ESTIMATED else LineTiming.WORD,
            script = script,
            isRtl = isRtlDominant(text),
        )
    }

    /** The words of [line]: provider words merged into whole words, or guessed words for a line with none. */
    private fun wordsOf(
        line: StyledLine,
        ceilingMs: Long?,
    ): List<StyledWord> {
        val usable = line.words.filter { it.text.isNotBlank() }
        return when {
            usable.isEmpty() -> {
                val own = line.endMs
                // A line that starts together with the next one (some duets) gets the shortest span the words allow.
                val cap =
                    when {
                        ceilingMs == null -> {
                            own
                        }

                        ceilingMs <= line.startMs -> {
                            line.startMs +
                                EstimatedWordTiming.tokenize(line.text).size * EstimatedWordTiming.MIN_WORD_MS
                        }

                        else -> {
                            minOf(own, ceilingMs)
                        }
                    }
                EstimatedWordTiming.estimate(
                    text = line.text,
                    startMs = line.startMs,
                    endMs = line.endMs,
                    weighting = WordWeighting.VISUAL_WIDTH,
                    ceilingMs = cap,
                )
            }

            line.timing == LineTiming.WORD -> {
                mergeSyllables(line.words, line.text)
            }

            else -> {
                usable
            }
        }
    }

    /**
     * Joins syllables into whole words. A word ends at a syllable that has a trailing space, or where the line text
     * has a space (some providers leave the flag off). Blank syllables only separate. A joined word of an unspaced script
     * (CJK, Thai ...) is cut into pieces of at least two characters, built from the provider's own syllable times,
     * so the result does not depend on the platform's word breaker.
     */
    internal fun mergeSyllables(
        syllables: List<StyledWord>,
        lineText: String = "",
    ): List<StyledWord> {
        val boundaries = boundariesAfter(syllables, lineText)
        val out = ArrayList<StyledWord>()
        var group = ArrayList<StyledWord>()

        fun flush() {
            if (group.isEmpty()) return
            val joined = group.joinToString("") { it.text }
            if (group.size > 1 && UnspacedSegmenter.needsSegmentation(joined)) {
                out += chunkSyllables(group)
            } else {
                out += joinGroup(group)
            }
            group = ArrayList()
        }
        syllables.forEachIndexed { i, syllable ->
            if (syllable.text.isBlank()) {
                flush()
            } else {
                group += syllable
                if (boundaries[i]) flush()
            }
        }
        flush()
        return out
    }

    private fun joinGroup(group: List<StyledWord>) =
        StyledWord(
            text = group.joinToString("") { it.text },
            startMs = group.first().startMs,
            endMs = group.maxOf { it.endMs },
            trailingSpace = group.last().trailingSpace,
            estimated = false,
        )

    /** Pieces of two or more characters; a lone character at the end joins the piece before it. */
    private fun chunkSyllables(group: List<StyledWord>): List<StyledWord> {
        val pieces = ArrayList<MutableList<StyledWord>>()
        var current = ArrayList<StyledWord>()
        var graphemes = 0
        for (syllable in group) {
            current += syllable
            graphemes += graphemeCount(syllable.text)
            if (graphemes >= 2) {
                pieces += current
                current = ArrayList()
                graphemes = 0
            }
        }
        if (current.isNotEmpty()) {
            if (pieces.isEmpty()) pieces += current else pieces.last() += current
        }
        return pieces.mapIndexed { i, piece ->
            joinGroup(piece).let { if (i == pieces.lastIndex) it else it.copy(trailingSpace = false) }
        }
    }

    /** For each syllable: does a word end after it? Uses the trailing-space flag, and the line text where it agrees. */
    private fun boundariesAfter(
        syllables: List<StyledWord>,
        lineText: String,
    ): BooleanArray {
        val result = BooleanArray(syllables.size) { syllables[it].trailingSpace }
        var cursor = 0
        for ((i, syllable) in syllables.withIndex()) {
            if (syllable.text.isBlank()) continue
            while (cursor < lineText.length && lineText[cursor].isWhitespace()) cursor++
            if (!lineText.startsWith(syllable.text, cursor)) return result
            cursor += syllable.text.length
            if (cursor < lineText.length && lineText[cursor].isWhitespace()) result[i] = true
        }
        return result
    }

    // roles

    /** A word without the punctuation around it: for connector matching and for counting letters. */
    internal fun trimmedOf(word: String): String {
        val trimmed = word.trim { !(it.isLetterOrDigit() || it.isSurrogate()) }
        return trimmed.ifEmpty { word }
    }

    private fun isConnectorWord(word: String): Boolean = trimmedOf(word).lowercase().replace('’', '\'') in ConnectorWords

    /**
     * The role of each word, from the position of the block ([seed]) only.
     *
     * 1. One word: solid.
     * 2. Latin, three or more words: an inside word from [ConnectorWords] is a connector, unless the word before it
     *    already is one (so connectors are never next to each other, and never first or last).
     * 3. Among the other (solid) words: with three or more, leave out the first and box the word at
     *    `seed mod count` of those with 2 to 11 letters (none if no word qualifies). With exactly two, an even seed boxes the second and an odd
     *    seed the first. **Change:** the recorded rule can box a word of any length in the two-word case; here a word
     *    outside 2..11 letters is not boxed (the other one is tried, else none), so a 30-letter word is never put in a box.
     * 4. Latin, three or more solid words left over: the first word after the boxed one with 4 to 10 letters is
     *    outlined, else the last such word with 4 or more letters (never the first word).
     *    **Change:** only Latin blocks are outlined (the stroke is drawn for Latin only anyway).
     */
    internal fun assignRoles(
        words: List<String>,
        script: ScriptProfile,
        seed: Int,
    ): Array<KineticRole> {
        val n = words.size
        val roles = Array(n) { KineticRole.DISPLAY_SOLID }
        if (n <= 1) return roles
        val latin = script == ScriptProfile.LATIN
        if (latin && n >= MIN_WORDS_FOR_CONNECTORS) {
            for (i in 1 until n - 1) {
                if (roles[i - 1] != KineticRole.CONNECTOR_ITALIC && isConnectorWord(words[i])) {
                    roles[i] = KineticRole.CONNECTOR_ITALIC
                }
            }
        }
        val solids = words.indices.filter { roles[it] == KineticRole.DISPLAY_SOLID }
        val letters = IntArray(n) { graphemeCount(trimmedOf(words[it])) }

        fun boxable(i: Int) = letters[i] in BOXED_MIN_GRAPHEMES..BOXED_MAX_GRAPHEMES
        val safeSeed = if (seed < 0) 0 else seed
        val boxed: Int? =
            when {
                solids.size >= MIN_SOLIDS_FOR_PICK -> {
                    val candidates = solids.drop(1).filter(::boxable)
                    if (candidates.isEmpty()) null else candidates[safeSeed % candidates.size]
                }

                solids.size == 2 -> {
                    val order = if (safeSeed % 2 == 0) listOf(solids[1], solids[0]) else listOf(solids[0], solids[1])
                    order.firstOrNull(::boxable)
                }

                else -> {
                    solids.firstOrNull()?.takeIf(::boxable)
                }
            }
        if (boxed != null) roles[boxed] = KineticRole.DISPLAY_BOXED
        if (latin) {
            val rest = solids.filter { it != boxed }
            if (rest.size >= MIN_SOLIDS_FOR_OUTLINE) {
                val after = boxed ?: 0
                val outlined =
                    rest.firstOrNull { it > after && letters[it] in OUTLINED_MIN_GRAPHEMES..OUTLINED_MAX_GRAPHEMES }
                        ?: rest.lastOrNull { it != 0 && letters[it] >= OUTLINED_MIN_GRAPHEMES }
                if (outlined != null) roles[outlined] = KineticRole.DISPLAY_OUTLINED
            }
        }
        return roles
    }

    /** Latin blocks are shown in capitals, connectors in lower case. Other scripts are drawn as sung. */
    internal fun formatDisplayText(
        word: String,
        role: KineticRole,
        latinBlock: Boolean,
    ): String =
        when {
            !latinBlock -> word
            role == KineticRole.CONNECTOR_ITALIC -> word.lowercase()
            else -> word.uppercase()
        }

    private fun tokenWidth(
        display: String,
        role: KineticRole,
    ): Int {
        val width = visualWidthUnits(display)
        return if (role == KineticRole.CONNECTOR_ITALIC) maxOf((width * CONNECTOR_WIDTH_FACTOR).toInt(), CONNECTOR_MIN_WIDTH) else width
    }

    // rows

    /**
     * Fills rows left to right. A new row starts when the next word would pass [maxChars] cells (one cell between
     * words) or the row already has [maxTokens] words. A word wider than a row sits alone in its row; the view shrinks it.
     */
    internal fun groupIntoRows(
        tokens: List<KineticToken>,
        maxChars: Int,
        maxTokens: Int,
    ): List<KineticRow> {
        val rows = ArrayList<KineticRow>()
        var current = ArrayList<KineticToken>()
        var width = 0

        fun flush() {
            if (current.isEmpty()) return
            rows += KineticRow(rows.size, current, current.first().startMs, current.maxOf { it.endMs }, capacityUnits = maxChars)
            current = ArrayList()
            width = 0
        }
        for (token in tokens) {
            if (current.isNotEmpty() && (width + 1 + token.widthUnits > maxChars || current.size >= maxTokens)) flush()
            width = if (current.isEmpty()) token.widthUnits else width + 1 + token.widthUnits
            current += token
        }
        flush()
        return rows
    }
}
