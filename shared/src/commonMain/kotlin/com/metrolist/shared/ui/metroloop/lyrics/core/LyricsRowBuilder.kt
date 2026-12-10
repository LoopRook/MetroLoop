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

import com.metrolist.shared.api.lyrics.LyricsUtils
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

/**
 * [words] in reading order with their times made non-decreasing: a word that starts before the word before it starts with it, and a
 * word that ends before it starts lasts zero. Words already in order are returned unchanged (T34).
 */
internal fun repairWordOrder(words: List<WordTimestamp>): List<WordTimestamp> {
    var floor = Double.NEGATIVE_INFINITY
    return words.map { word ->
        val start = maxOf(word.startTime, floor)
        floor = start
        val end = maxOf(word.endTime, start)
        if (start == word.startTime && end == word.endTime) word else word.copy(startTime = start, endTime = end)
    }
}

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
 * - All times become milliseconds on the playback clock: the entry time minus the combined offset
 *   (Metrolist's lyric position is playback plus offset). The offset is applied here once and nowhere else.
 *   Pass the **two** offsets, [songOffsetMs] (the per-song one, `uiState.lyricsOffsetMs`) and [globalOffsetMs]
 *   (`Settings.shared.globalLyricsOffsetMs`); they are combined here with `LyricsUtils.combinedLyricsOffsetMs`,
 *   as Metrolist's own `LyricsView` does, so neither can be forgotten.
 * - Returns an empty list when the lyrics are not time-synced, empty or a placeholder. The caller then uses
 *   Metrolist's own view; a style never draws half a song.
 * - A line with real word times is [LineTiming.WORD]. A line with only a time is [LineTiming.LINE] with no
 *   words, or [LineTiming.ESTIMATED] with guessed words when [estimateWords] is set (weighted by [weighting]).
 *   Nothing is invented for [LineTiming.LINE]. An ESTIMATED row never ends after the next line starts, and its
 *   words are squeezed to fit (below 90 ms each if they must be), so two guessed rows are never active at once.
 *   Ends the provider gave are kept as given.
 * - Gaps: a [StyledRow.Gap] is added where no line is sung for [minGapMs] or more, at the start of the song and
 *   between lines. After the last line one is added up to [trackDurationMs] only when [trailingGap] is on and the
 *   duration is known (Timeline wants it, Kinetic does not).
 * - Background vocals (separate entries, inline text, or background-flagged words) are attached to the main
 *   line before them as [StyledLine.backing]. One that starts a gap or more after the line ends, or has no
 *   line before it, stands alone with [StyledLine.isBackground] set.
 * - Duets: [StyledLine.align] follows the singer of each line (see [assignLineAligns]).
 * - [StyledWord] and [StyledLine] times can be equal (`endMs == startMs`) when a positive offset pushes a word
 *   before the start of the song, so a style must guard a division by the word length.
 * - The entries must be in time order, as the parser returns them.
 */
fun buildStyledRows(
    entries: List<LyricsEntry>,
    agents: Map<String, AgentInfo>,
    songOffsetMs: Int,
    globalOffsetMs: Int,
    trackDurationMs: Long?,
    minGapMs: Long = DEFAULT_MIN_GAP_MS,
    estimateWords: Boolean = false,
    weighting: WordWeighting = WordWeighting.VISUAL_WIDTH,
    respectAgents: Boolean = true,
    placeholderTexts: Collection<String> = emptyList(),
    trailingGap: Boolean = true,
): List<StyledRow> {
    if (entries.isEmpty() || isPlaceholderLyrics(entries, placeholderTexts)) return emptyList()
    if (lyricsTimingKind(entries) == LyricsTimingKind.UNSYNCED) return emptyList()
    val offsetMs = LyricsUtils.combinedLyricsOffsetMs(songOffsetMs, globalOffsetMs).toLong()
    val lines =
        RowBuilder(offsetMs, minGapMs, estimateWords, weighting)
            .buildLines(entries)
            .let { assignLineAligns(it, agents, respectAgents) }
    return insertGaps(lines, minGapMs, trackDurationMs.takeIf { trailingGap })
}

/**
 * Lanes for duets, the same rules as Metrolist's own alignment but without a Compose type: a group is
 * centred, a person sits on one side and the side flips when the singer changes, and a song that would
 * sit almost entirely on the right is mirrored. Lines with no singer are [LineAlign.START]. With
 * [respectAgents] off the lanes are gone (every person is [LineAlign.START], no mirroring) but a group is still
 * [LineAlign.CENTER], exactly as Metrolist's own view does for group lines with the same setting, so switching the lyrics style
 * does not change which group lines are centred (T25). For people and lines with no singer Metrolist uses the user's alignment
 * row, which the fork styles lock, so those are always [LineAlign.START] here.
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

    /**
     * The timed words of a line, in the order they are read. A line counts as word-timed when at least one word has a real span.
     * Times that run backwards (T34: a word that starts before the word before it, or ends before it starts, as some TTML from
     * lrc.red does) are repaired forwards: such a word starts with the word before it and lasts at least zero. It used to be dropped
     * (end before start) or moved to the front of the line (sorted by start), so the line lost a word or read in the wrong order.
     */
    private fun realWords(
        entry: LyricsEntry,
        background: Boolean?,
    ): List<WordTimestamp> {
        val timed = entry.words.orEmpty().filter { (background == null || it.isBackground == background) && !it.isLineTimed }
        if (timed.none { it.endTime > it.startTime }) return emptyList()
        return repairWordOrder(timed)
    }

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
        nextGreaterRaw = nextGreaterTimes(entries)
        val mainStarts = mains.map { startOf(it.entry, false) }
        val nextStarts = nextGreaterStarts(mainStarts)
        val lines = ArrayList<StyledLine>()
        val orphans = ArrayList<BackgroundSource>()

        mains.forEachIndexed { position, main ->
            val line = buildMainLine(main, mainStarts[position], nextStarts[position], orphans)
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
        val standaloneNextStart = standaloneNextStarts(entries)
        for (source in orphans) {
            buildStandaloneBackground(source, standaloneNextStart(source)).let { line -> if (line != null) lines += line }
        }
        return lines.sortedBy { it.startMs }
    }

    /** The raw time of the next entry that starts later than this one: what the parser fills a missing end with. */
    private var nextGreaterRaw = LongArray(0)

    private fun nextGreaterTimes(entries: List<LyricsEntry>): LongArray {
        val out = LongArray(entries.size) { NO_TIME }
        for (i in entries.size - 2 downTo 0) {
            out[i] = if (entries[i + 1].time > entries[i].time) entries[i + 1].time else out[i + 1]
        }
        return out
    }

    /** For each start, the first later start that is greater (null for none). One reverse pass; starts are in order. */
    private fun nextGreaterStarts(starts: List<Long>): List<Long?> {
        val out = arrayOfNulls<Long>(starts.size)
        for (i in starts.size - 2 downTo 0) {
            out[i] = if (starts[i + 1] > starts[i]) starts[i + 1] else out[i + 1]
        }
        return out.asList()
    }

    /** The start of the next main line after a standalone background entry, for the end of that entry. */
    private fun standaloneNextStarts(entries: List<LyricsEntry>): (BackgroundSource) -> Long? {
        val mainStartAt = LongArray(entries.size) { NO_TIME }
        entries.forEachIndexed { i, e -> if (!e.isBackground) mainStartAt[i] = startOf(e, false) }
        return { source ->
            val start = startOf(source.entry, null)
            var next: Long? = null
            for (i in source.index + 1 until entries.size) {
                if (mainStartAt[i] != NO_TIME && mainStartAt[i] > start) {
                    next = mainStartAt[i]
                    break
                }
            }
            next
        }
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

    /** 320 ms a word and 40 ms a grapheme, 1500 to 4500 ms. Unspaced scripts count words by segment (see [EstimatedWordTiming.speechWordCount]). */
    private fun estimatedSungMs(text: String): Long {
        val trimmed = text.trim()
        val wordCount = EstimatedWordTiming.speechWordCount(trimmed)
        return (wordCount * WORD_MS + graphemeCount(trimmed) * CHAR_MS).coerceIn(MIN_SUNG_MS, MAX_SUNG_MS)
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
            end = lineOnlyEnd(entry, main.index, start, nextStart, text)
            words = emptyList()
            timing = LineTiming.LINE
        }
        val backing = buildBacking(main, start, end, nextStart, orphans)
        if (text.isBlank()) {
            // A line with only background content is drawn as that background line.
            return backing
        }
        val lineTiming: LineTiming
        if (timing == LineTiming.LINE && estimateWords) {
            // Guessed words never run past the next line, so two guessed rows are never active at once.
            end = cappedAt(end, nextStart, start)
            words = EstimatedWordTiming.estimate(text, start, end, weighting, ceilingMs = end)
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

    /** [end] limited to [ceiling] when there is one, but never before [start]. */
    private fun cappedAt(
        end: Long,
        ceiling: Long?,
        start: Long,
    ): Long = maxOf(start, if (ceiling != null) minOf(end, ceiling) else end)

    /**
     * The end of a line with no word times. Metrolist's parser fills a missing end with the time of the next
     * entry that starts later (any entry, background ones included), or with ten seconds after the entry's own
     * time when there is none, so that value says nothing about when singing stops. The test is on the raw
     * entry values, before any offset or clamping, so it holds for every offset. Only an end that is not such a
     * fill counts; otherwise the end is a guess from the text, never past the next main line.
     */
    private fun lineOnlyEnd(
        entry: LyricsEntry,
        entryIndex: Int,
        start: Long,
        nextStart: Long?,
        text: String,
    ): Long {
        val given = entry.endTime
        val parserFill = given != null && (given == nextGreaterRaw[entryIndex] || given == entry.time + PARSER_DEFAULT_END_MS)
        if (given != null && !parserFill) {
            val end = entryTimeMs(given)
            if (end > start) return end
        }
        val guess = start + estimatedSungMs(text)
        return if (nextStart != null) minOf(nextStart, guess) else guess
    }

    private fun buildBacking(
        main: MainSource,
        mainStart: Long,
        mainEnd: Long,
        nextMainStart: Long?,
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
        val finalEnd = if (estimated) cappedAt(end, nextMainStart, start) else maxOf(end, start)
        val finalWords = if (estimated) EstimatedWordTiming.estimate(text, start, finalEnd, weighting, ceilingMs = finalEnd) else words
        val timing =
            when {
                words.isNotEmpty() -> LineTiming.WORD
                estimated -> LineTiming.ESTIMATED
                else -> LineTiming.LINE
            }
        return StyledLine(
            index = attached.firstOrNull()?.index ?: main.index,
            startMs = start,
            endMs = finalEnd,
            text = text,
            words = finalWords,
            timing = timing,
            agent = entry.agent,
            align = LineAlign.START,
            isBackground = true,
            backing = null,
            translation =
                (entry.backgroundTranslatedText ?: attached.firstNotNullOfOrNull { it.entry.translatedText })
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() },
            romanized = null,
        )
    }

    private fun buildStandaloneBackground(
        source: BackgroundSource,
        nextStart: Long?,
    ): StyledLine? {
        val entry = source.entry
        val start = startOf(entry, null)
        val real = realWords(entry, null)
        val words = styledWords(real, stripParentheses = true)
        val text = if (words.isNotEmpty()) joinWords(words) else backgroundTextOf(entry)
        if (text.isBlank()) return null
        val rawEnd = entry.endTime?.let(::entryTimeMs)
        val end =
            when {
                words.isNotEmpty() -> maxOf(words.maxOf { it.endMs }, rawEnd ?: 0L)
                else -> lineOnlyEnd(entry, source.index, start, nextStart, text)
            }
        val estimated = words.isEmpty() && estimateWords
        val finalEnd = if (estimated) cappedAt(end, nextStart, start) else maxOf(end, start)
        val finalWords = if (estimated) EstimatedWordTiming.estimate(text, start, finalEnd, weighting, ceilingMs = finalEnd) else words
        val timing =
            when {
                words.isNotEmpty() -> LineTiming.WORD
                estimated -> LineTiming.ESTIMATED
                else -> LineTiming.LINE
            }
        return StyledLine(
            index = source.index,
            startMs = start,
            endMs = finalEnd,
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
        const val NO_TIME = Long.MIN_VALUE
    }
}
