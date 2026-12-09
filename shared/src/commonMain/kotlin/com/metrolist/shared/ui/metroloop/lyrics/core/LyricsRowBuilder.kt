/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): the row list every style draws (gap threshold, backing vocals,
 * duet lanes). Re-implemented from recorded parameters; no Obsidian source copied. Obsidian's
 * invented per-word timings for plain LRC lines are deliberately not reproduced.
 */

package com.metrolist.shared.ui.metroloop.lyrics.core

import com.metrolist.shared.api.lyrics.lyricsTimingKind
import com.metrolist.shared.model.AgentInfo
import com.metrolist.shared.model.AgentType
import com.metrolist.shared.model.LyricsEntry
import com.metrolist.shared.model.LyricsTimingKind
import com.metrolist.shared.model.WordTimestamp
import com.metrolist.shared.repository.usableProviderLyrics
import kotlin.math.roundToLong

/** An instrumental break is shown when no line is sung for at least this long. */
const val DEFAULT_MIN_GAP_MS = 4000L

/** Line texts no style should draw (the app's own "no lyrics" and "loading" messages), compared in lower case. */
private val KnownPlaceholders =
    setOf(
        "lyrics not found",
        "no lyrics found",
        "no lyrics available",
        "loading lyrics",
        "synced lyrics disabled",
        "lyrics_not_found",
        "lyrics_not_found_v2",
    )

private fun normalizePlaceholder(text: String): String = text.trim().trimEnd('.', '…', ' ').lowercase()

private fun normalizeForCompare(text: String): String = text.filter { it.isLetterOrDigit() }.lowercase()

/**
 * True when [entries] hold nothing a style could draw: blank text only, the app's own messages, or
 * provider test text. [extraPlaceholders] adds the localised messages.
 */
internal fun isPlaceholderLyrics(
    entries: List<LyricsEntry>,
    extraPlaceholders: Collection<String> = emptyList(),
): Boolean {
    val texts =
        entries
            .flatMap { entry ->
                listOf(entry.text.ifBlank { entry.words.orEmpty().joinToString("") { it.text } }, entry.backgroundText.orEmpty())
            }.map { it.trim() }
            .filter { it.isNotEmpty() }
    if (texts.isEmpty()) return true
    val known = KnownPlaceholders + extraPlaceholders.map(::normalizePlaceholder)
    if (texts.all { normalizePlaceholder(it) in known }) return true
    return !usableProviderLyrics(entries)
}

/**
 * Turns Metrolist's lyric entries into the rows a style draws.
 *
 * - All times become milliseconds on the playback clock: the entry time minus [offsetMs] (Metrolist's lyric
 *   position is playback plus offset). The offset is applied here once and nowhere else.
 * - Returns an empty list when the lyrics are not time-synced, empty or a placeholder. The caller then uses
 *   Metrolist's own view; a style never draws half a song.
 * - A line with real word times is [LineTiming.WORD]. A line with only a time is [LineTiming.LINE] with no
 *   words, or [LineTiming.ESTIMATED] with guessed words when [estimateWords] is set (weighted by [weighting]).
 *   Nothing is invented for [LineTiming.LINE].
 * - Gaps: a [StyledRow.Gap] is added where no line is sung for [minGapMs] or more, at the start of the song,
 *   between lines, and after the last line up to [trackDurationMs] when that is known.
 * - Background vocals (separate entries, inline text, or background-flagged words) are attached to the main
 *   line before them as [StyledLine.backing]. One that starts a gap or more after the line ends, or has no
 *   line before it, stands alone with [StyledLine.isBackground] set.
 * - Duets: [StyledLine.align] follows the singer of each line (see [assignLineAligns]).
 */
fun buildStyledRows(
    entries: List<LyricsEntry>,
    agents: Map<String, AgentInfo>,
    offsetMs: Long,
    trackDurationMs: Long?,
    minGapMs: Long = DEFAULT_MIN_GAP_MS,
    estimateWords: Boolean = false,
    weighting: WordWeighting = WordWeighting.VISUAL_WIDTH,
    respectAgents: Boolean = true,
    placeholderTexts: Collection<String> = emptyList(),
): List<StyledRow> {
    if (entries.isEmpty() || isPlaceholderLyrics(entries, placeholderTexts)) return emptyList()
    if (lyricsTimingKind(entries) == LyricsTimingKind.UNSYNCED) return emptyList()
    val lines =
        RowBuilder(offsetMs, minGapMs, estimateWords, weighting)
            .buildLines(entries)
            .let { assignLineAligns(it, agents, respectAgents) }
    return insertGaps(lines, minGapMs, trackDurationMs)
}

/**
 * Lanes for duets, the same rules as Metrolist's own alignment but without a Compose type: a group is
 * centred, a person sits on one side and the side flips when the singer changes, and a song that would
 * sit almost entirely on the right is mirrored. Lines with no singer are [LineAlign.START]. With
 * [respectAgents] off only groups stay centred.
 */
internal fun assignLineAligns(
    lines: List<StyledLine>,
    agents: Map<String, AgentInfo>,
    respectAgents: Boolean,
): List<StyledLine> {
    var onStartSide = true
    var lastPerson: String? = null
    var sided = 0
    var ended = 0
    val aligns =
        lines.map { line ->
            val id = line.agent
            val align =
                if (id == null) {
                    LineAlign.START
                } else {
                    val info = agents[id]
                    val type =
                        when {
                            info?.type == AgentType.GROUP -> AgentType.GROUP
                            info?.type == AgentType.OTHER -> AgentType.OTHER
                            info != null -> AgentType.PERSON
                            id == "v1000" || id.startsWith("g") -> AgentType.GROUP
                            id == "v2000" || id.startsWith("o") -> AgentType.OTHER
                            else -> AgentType.PERSON
                        }
                    when {
                        type == AgentType.GROUP -> {
                            LineAlign.CENTER
                        }

                        !respectAgents -> {
                            LineAlign.START
                        }

                        else -> {
                            if (lastPerson == null) {
                                onStartSide = type != AgentType.OTHER
                            } else if (id != lastPerson) {
                                onStartSide = !onStartSide
                            }
                            lastPerson = id
                            if (onStartSide) LineAlign.START else LineAlign.END
                        }
                    }
                }
            if (align != LineAlign.CENTER) {
                sided++
                if (align == LineAlign.END) ended++
            }
            align
        }
    val mirror = respectAgents && sided > 0 && ended.toFloat() / sided >= MIRROR_RATIO
    return lines.mapIndexed { index, line ->
        val align =
            if (!mirror) {
                aligns[index]
            } else {
                when (aligns[index]) {
                    LineAlign.START -> LineAlign.END
                    LineAlign.END -> LineAlign.START
                    LineAlign.CENTER -> LineAlign.CENTER
                }
            }
        line.copy(align = align, backing = line.backing?.copy(align = align))
    }
}

private const val MIRROR_RATIO = 0.85f

private fun insertGaps(
    lines: List<StyledLine>,
    minGapMs: Long,
    trackDurationMs: Long?,
): List<StyledRow> {
    if (lines.isEmpty()) return emptyList()
    val rows = ArrayList<StyledRow>(lines.size * 2)
    var sungUntil = 0L
    for (line in lines) {
        if (line.startMs - sungUntil >= minGapMs) {
            rows += StyledRow.Gap(sungUntil, line.startMs)
        }
        rows += StyledRow.Line(line)
        sungUntil = maxOf(sungUntil, line.endMs, line.backing?.endMs ?: 0L)
    }
    if (trackDurationMs != null && trackDurationMs - sungUntil >= minGapMs) {
        rows += StyledRow.Gap(sungUntil, trackDurationMs)
    }
    return rows
}

private class BackgroundSource(
    val index: Int,
    val entry: LyricsEntry,
)

private class MainSource(
    val index: Int,
    val entry: LyricsEntry,
) {
    val background = ArrayList<BackgroundSource>()
}

private class RowBuilder(
    private val offsetMs: Long,
    private val minGapMs: Long,
    private val estimateWords: Boolean,
    private val weighting: WordWeighting,
) {
    private fun secondsToPlaybackMs(seconds: Double): Long = (seconds * 1000.0).roundToLong() - offsetMs

    private fun entryTimeMs(time: Long): Long = time - offsetMs

    private fun realWords(
        entry: LyricsEntry,
        background: Boolean?,
    ): List<WordTimestamp> =
        entry.words
            .orEmpty()
            .filter { (background == null || it.isBackground == background) && !it.isLineTimed && it.endTime > it.startTime }
            .sortedBy { it.startTime }

    /** Start of a line: its time, or an earlier real word, never before the start of the song. */
    private fun startOf(
        entry: LyricsEntry,
        background: Boolean?,
    ): Long {
        val wordStart = realWords(entry, background).minOfOrNull { secondsToPlaybackMs(it.startTime) }
        return maxOf(0L, minOf(entryTimeMs(entry.time), wordStart ?: Long.MAX_VALUE))
    }

    fun buildLines(entries: List<LyricsEntry>): List<StyledLine> {
        val mains = ArrayList<MainSource>()
        val leading = ArrayList<BackgroundSource>()
        entries.forEachIndexed { index, entry ->
            when {
                !entry.isBackground -> mains += MainSource(index, entry)
                entry.text.isBlank() && entry.words.isNullOrEmpty() && entry.backgroundText.isNullOrBlank() -> Unit
                else -> (mains.lastOrNull()?.background ?: leading).add(BackgroundSource(index, entry))
            }
        }
        val mainStarts = mains.map { startOf(it.entry, false) }
        val lines = ArrayList<StyledLine>()
        val orphans = ArrayList<BackgroundSource>()

        mains.forEachIndexed { position, main ->
            val start = mainStarts[position]
            val nextStart = (position + 1 until mains.size).map { mainStarts[it] }.firstOrNull { it > start }
            val line = buildMainLine(main, start, nextStart, orphans)
            if (line != null) lines += line
        }
        // A background entry before the first line that repeats that line's own inline background is a duplicate.
        val firstInline = mains.firstOrNull()?.let { inlineBackgroundText(it.entry) }
        for (source in leading) {
            val duplicate =
                firstInline != null &&
                    normalizeForCompare(backgroundTextOf(source.entry)) == normalizeForCompare(firstInline)
            if (!duplicate) orphans += source
        }
        for (source in orphans) {
            buildStandaloneBackground(source, entries)?.let { lines += it }
        }
        return lines.sortedBy { it.startMs }
    }

    private fun inlineBackgroundText(entry: LyricsEntry): String? {
        val words = entry.words.orEmpty().filter { it.isBackground }
        val fromWords = words.joinToString("") { it.text + if (it.hasTrailingSpace) " " else "" }
        return listOf(fromWords, entry.backgroundText.orEmpty())
            .map { cleanBackground(it) }
            .filter { it.isNotBlank() }
            .distinctBy(::normalizeForCompare)
            .joinToString(" ")
            .takeIf { it.isNotBlank() }
    }

    private fun backgroundTextOf(entry: LyricsEntry): String {
        val fromWords = entry.words.orEmpty().joinToString("") { it.text + if (it.hasTrailingSpace) " " else "" }
        return listOf(entry.text, entry.backgroundText.orEmpty(), fromWords)
            .map { cleanBackground(it) }
            .filter { it.isNotBlank() }
            .distinctBy(::normalizeForCompare)
            .joinToString(" ")
    }

    private fun cleanBackground(text: String): String = text.trim().trim('(', ')', '[', ']').trim()

    private fun estimatedSungMs(text: String): Long {
        val trimmed = text.trim()
        val wordCount = trimmed.split(Regex("\\s+")).count { it.isNotEmpty() }
        return (wordCount * WORD_MS + trimmed.length * CHAR_MS).coerceIn(MIN_SUNG_MS, MAX_SUNG_MS)
    }

    private fun styledWords(
        words: List<WordTimestamp>,
        stripParentheses: Boolean,
    ): List<StyledWord> =
        words
            .mapNotNull { word ->
                val text = if (stripParentheses) word.text.trim('(', ')') else word.text
                if (text.isBlank()) {
                    null
                } else {
                    StyledWord(
                        text = text,
                        startMs = maxOf(0L, secondsToPlaybackMs(word.startTime)),
                        endMs = maxOf(0L, secondsToPlaybackMs(word.endTime)),
                        trailingSpace = word.hasTrailingSpace,
                        estimated = false,
                    )
                }
            }.map { if (it.endMs < it.startMs) it.copy(endMs = it.startMs) else it }

    private fun joinWords(words: List<StyledWord>): String = words.joinToString("") { it.text + if (it.trailingSpace) " " else "" }.trim()

    private fun buildMainLine(
        main: MainSource,
        start: Long,
        nextStart: Long?,
        orphans: MutableList<BackgroundSource>,
    ): StyledLine? {
        val entry = main.entry
        val real = realWords(entry, false)
        val timing: LineTiming
        var words: List<StyledWord>
        val text: String
        var end: Long
        if (real.isNotEmpty()) {
            words = styledWords(real, stripParentheses = false)
            text = entry.text.trim().ifBlank { joinWords(words) }
            val wordsEnd = words.maxOf { it.endMs }
            end = maxOf(wordsEnd, entry.endTime?.let(::entryTimeMs) ?: 0L)
            timing = LineTiming.WORD
        } else {
            text = entry.text.trim()
            end = lineOnlyEnd(entry, start, nextStart, text)
            words = emptyList()
            timing = LineTiming.LINE
        }
        val backing = buildBacking(main, start, end, orphans)
        if (text.isBlank()) {
            // A line with only background content is drawn as that background line.
            return backing
        }
        val lineTiming: LineTiming
        if (timing == LineTiming.LINE && estimateWords) {
            words = EstimatedWordTiming.estimate(text, start, maxOf(end, start), weighting)
            end = maxOf(end, words.lastOrNull()?.endMs ?: end)
            lineTiming = LineTiming.ESTIMATED
        } else {
            lineTiming = timing
        }
        return StyledLine(
            index = main.index,
            startMs = start,
            endMs = maxOf(end, start),
            text = text,
            words = words,
            timing = lineTiming,
            agent = entry.agent,
            align = LineAlign.START,
            isBackground = false,
            backing = backing,
            translation = entry.translatedText?.trim()?.takeIf { it.isNotEmpty() },
            romanized = entry.romanizedText?.trim()?.takeIf { it.isNotEmpty() },
        )
    }

    /**
     * The end of a line with no word times. Metrolist's parser fills a missing end with the next line's start
     * (or ten seconds after the last), so that value says nothing about when singing stops. Only an end that
     * differs from both counts; otherwise the end is a guess from the text length, never past the next line.
     */
    private fun lineOnlyEnd(
        entry: LyricsEntry,
        start: Long,
        nextStart: Long?,
        text: String,
    ): Long {
        val given = entry.endTime?.let(::entryTimeMs)
        val parserFill = given != null && (given == nextStart || given == start + PARSER_DEFAULT_END_MS)
        if (given != null && given > start && !parserFill) return given
        val guess = start + estimatedSungMs(text)
        return if (nextStart != null) minOf(nextStart, guess) else guess
    }

    private fun buildBacking(
        main: MainSource,
        mainStart: Long,
        mainEnd: Long,
        orphans: MutableList<BackgroundSource>,
    ): StyledLine? {
        val attached = ArrayList<BackgroundSource>()
        for (source in main.background) {
            if (startOf(source.entry, null) - mainEnd >= minGapMs) orphans += source else attached += source
        }
        val entry = main.entry
        val inlineWords = styledWords(realWords(entry, true), stripParentheses = true)
        val standaloneWords = attached.flatMap { styledWords(realWords(it.entry, null), stripParentheses = true) }
        val words = (inlineWords + standaloneWords).sortedBy { it.startMs }
        val texts =
            listOfNotNull(
                inlineBackgroundText(entry),
                *attached.map { backgroundTextOf(it.entry) }.toTypedArray(),
            ).distinctBy(::normalizeForCompare)
        val text = if (words.isNotEmpty()) joinWords(words) else texts.joinToString(" ")
        if (text.isBlank()) return null
        val start: Long
        val end: Long
        if (words.isNotEmpty()) {
            start = words.minOf { it.startMs }
            end = words.maxOf { it.endMs }
        } else {
            start = attached.minOfOrNull { startOf(it.entry, null) } ?: mainStart
            end = attached.mapNotNull { it.entry.endTime?.let(::entryTimeMs) }.maxOrNull()?.takeIf { it > start } ?: mainEnd
        }
        val estimated = words.isEmpty() && estimateWords
        val finalWords = if (estimated) EstimatedWordTiming.estimate(text, start, maxOf(end, start), weighting) else words
        val timing =
            when {
                words.isNotEmpty() -> LineTiming.WORD
                estimated -> LineTiming.ESTIMATED
                else -> LineTiming.LINE
            }
        return StyledLine(
            index = attached.firstOrNull()?.index ?: main.index,
            startMs = start,
            endMs = maxOf(end, finalWords.lastOrNull()?.endMs ?: end, start),
            text = text,
            words = finalWords,
            timing = timing,
            agent = entry.agent,
            align = LineAlign.START,
            isBackground = true,
            backing = null,
            translation = entry.backgroundTranslatedText?.trim()?.takeIf { it.isNotEmpty() },
            romanized = null,
        )
    }

    private fun buildStandaloneBackground(
        source: BackgroundSource,
        entries: List<LyricsEntry>,
    ): StyledLine? {
        val entry = source.entry
        val start = startOf(entry, null)
        val real = realWords(entry, null)
        val words = styledWords(real, stripParentheses = true)
        val text = if (words.isNotEmpty()) joinWords(words) else backgroundTextOf(entry)
        if (text.isBlank()) return null
        val rawEnd = entry.endTime?.let(::entryTimeMs)
        val nextStart =
            entries
                .asSequence()
                .drop(source.index + 1)
                .filter { !it.isBackground }
                .map { startOf(it, false) }
                .firstOrNull { it > start }
        val end =
            when {
                words.isNotEmpty() -> maxOf(words.maxOf { it.endMs }, rawEnd ?: 0L)
                else -> lineOnlyEnd(entry, start, nextStart, text)
            }
        val estimated = words.isEmpty() && estimateWords
        val finalWords = if (estimated) EstimatedWordTiming.estimate(text, start, maxOf(end, start), weighting) else words
        val timing =
            when {
                words.isNotEmpty() -> LineTiming.WORD
                estimated -> LineTiming.ESTIMATED
                else -> LineTiming.LINE
            }
        return StyledLine(
            index = source.index,
            startMs = start,
            endMs = maxOf(end, finalWords.lastOrNull()?.endMs ?: end, start),
            text = text,
            words = finalWords,
            timing = timing,
            agent = entry.agent,
            align = LineAlign.START,
            isBackground = true,
            backing = null,
            translation = entry.translatedText?.trim()?.takeIf { it.isNotEmpty() },
            romanized = entry.romanizedText?.trim()?.takeIf { it.isNotEmpty() },
        )
    }

    private companion object {
        const val WORD_MS = 320L
        const val CHAR_MS = 40L
        const val MIN_SUNG_MS = 1500L
        const val MAX_SUNG_MS = 4500L
        const val PARSER_DEFAULT_END_MS = 10_000L
    }
}
