/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): playback position to ring state for the Timeline style.
 * Re-implemented from recorded parameters (1800 ms gap rule, 0.72 word fraction, instrumental window);
 * no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.lyrics.timeline

import kotlin.math.max
import kotlin.math.min

/**
 * Turns a playback position into a [TimelinePlaybackSample]: which phrase and word the ring is on, how far it
 * has glided, and how far along the connector to the next phrase it is.
 *
 * Pure and allocation-light: one binary search per call, so a song with thousands of phrases costs the same as one
 * with ten. Every output depends only on [phrases] and the position, so it is safe to call from any frame, in any
 * order (seeking back and forth gives the same answers as playing).
 *
 * Matches the original's interpolator (TimelinePlaybackInterpolator.sample), including the end of a phrase: when the next
 * phrase follows within [TIGHT_GAP_MS], the connector runs inside the last word from 72% of it. One deliberate difference:
 * the rail runs on into the connector instead of jumping to 1 (nothing drawn reads the rail during a connector, so it only
 * keeps the value continuous).
 */
class TimelineInterpolator(
    private val phrases: List<TimelinePhrase>,
) {
    private val starts = LongArray(phrases.size) { phrases[it].startMs }

    // Before the first phrase the ring waits on the word it will start on.
    private val leadIn =
        phrases.firstOrNull()?.let { first ->
            val entry = entryWordIndex(first.words)
            TimelinePlaybackSample.LeadIn.copy(activeWordIndex = entry, nextWordIndex = entry + 1)
        } ?: TimelinePlaybackSample.LeadIn

    fun sample(positionMs: Long): TimelinePlaybackSample = sample(positionMs.toDouble())

    fun sample(positionMs: Double): TimelinePlaybackSample {
        if (phrases.isEmpty()) return TimelinePlaybackSample.LeadIn
        val pos = if (positionMs.isNaN()) 0.0 else positionMs
        if (pos < starts[0]) return leadIn
        val index = activePhraseIndexAt(pos)
        val phrase = phrases[index]
        val next = phrases.getOrNull(index + 1)
        val phraseEnd = phrase.endMs.toDouble()
        if (next != null && pos >= phraseEnd) return gapSample(index, phrase, next, pos)
        return phraseSample(index, phrase, next, pos)
    }

    /** The last phrase that has started at [positionMs] (0 before the first one). */
    fun activePhraseIndexAt(positionMs: Double): Int {
        var lo = 0
        var hi = starts.size - 1
        var found = 0
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (starts[mid] <= positionMs) {
                found = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return found
    }

    private fun gapSample(
        index: Int,
        phrase: TimelinePhrase,
        next: TimelinePhrase,
        pos: Double,
    ): TimelinePlaybackSample {
        val phraseEnd = phrase.endMs.toDouble()
        val gap = next.startMs - phraseEnd
        val connector =
            when {
                gap < TIGHT_GAP_MS -> {
                    1.0
                }

                gap <= SHORT_GAP_MS -> {
                    (pos - phraseEnd) / gap
                }

                else -> {
                    val window = min(LONG_GAP_WINDOW_MS, gap - min(320.0, gap / 4.0))
                    (pos - (next.startMs - window)) / window
                }
            }
        return TimelinePlaybackSample(
            activePhraseIndex = index,
            activeWordIndex = phrase.words.lastIndex,
            activeWordFraction = 1f,
            wordGlideFraction = 1f,
            phraseRailFraction = 1f,
            connectorFraction = clamp01(connector).toFloat(),
            isLeadInBeforeStart = false,
            entryWordIndex = entryWordIndex(next.words),
        )
    }

    private fun phraseSample(
        index: Int,
        phrase: TimelinePhrase,
        next: TimelinePhrase?,
        pos: Double,
    ): TimelinePlaybackSample {
        val words = phrase.words
        val wordIndex = activeWordIndexAt(words, pos)
        val word = words[wordIndex]
        val start = word.startMs.toDouble()
        val fraction = clamp01((pos - start) / (max(word.endMs.toDouble(), start + MIN_WORD_SPAN_MS) - start))
        // The glide runs from the word's start to the next word's start, across any gap between them, as the original's ring
        // does (its glide input is the phrase rail fraction, made from this span, not the word's own fraction). A next word
        // that starts no later than this one does not count.
        val nextWord = words.getOrNull(wordIndex + 1)?.takeIf { it.startMs > word.startMs }
        val glideEnd =
            when {
                nextWord != null -> nextWord.startMs.toDouble()
                word.endMs > word.startMs -> word.endMs.toDouble()
                else -> start + FALLBACK_WORD_MS
            }
        val glide = clamp01((pos - start) / max(glideEnd - start, 1.0))
        // The word that becomes active when the next start comes: the last of the words starting then (T34).
        val target = if (nextWord != null) activeWordIndexAt(words, nextWord.startMs.toDouble()) else wordIndex + 1
        val connector = if (wordIndex == words.lastIndex && next != null) tailConnector(phrase, word, next, pos, glide) else 0.0
        val baseRail = if (words.size == 1) glide else (wordIndex + glide * (target - wordIndex).coerceAtLeast(1)) / words.size
        // The rail runs on into the connector instead of jumping to 1, so the lit track never snaps.
        val rail = (baseRail + (1.0 - baseRail) * clamp01(connector)).toFloat()
        return TimelinePlaybackSample(
            activePhraseIndex = index,
            activeWordIndex = wordIndex,
            activeWordFraction = fraction.toFloat(),
            wordGlideFraction = glide.toFloat(),
            phraseRailFraction = rail,
            connectorFraction = clamp01(connector).toFloat(),
            isLeadInBeforeStart = false,
            nextWordIndex = target,
            entryWordIndex = if (next != null) entryWordIndex(next.words) else 0,
        )
    }

    /**
     * The connector at the end of a phrase that is followed at once by another phrase (the gap is under [TIGHT_GAP_MS]), as in
     * the original:
     * - a lyric phrase: 0 until 72% of the last word (its start to its end, or to start + 120 ms when it has no length), then
     *   linear to 1 at the word's end, where it holds until the next phrase starts;
     * - an instrumental phrase: the last `min(900, max(0.3 x the last dot's length, 180))` ms before the phrase end.
     */
    private fun tailConnector(
        phrase: TimelinePhrase,
        word: TimelineWord,
        next: TimelinePhrase,
        pos: Double,
        glide: Double,
    ): Double {
        val phraseEnd = phrase.endMs.toDouble()
        if (next.startMs - phraseEnd >= TIGHT_GAP_MS) return 0.0
        if (phrase.isInstrumental) {
            val window =
                min(INSTRUMENTAL_WINDOW_MAX_MS, max(INSTRUMENTAL_WINDOW_SHARE * (word.endMs - word.startMs), MIN_CONNECTOR_WINDOW_MS))
            val remaining = phraseEnd - pos
            return if (remaining < 0.0 || remaining >= window) 0.0 else 1.0 - remaining / window
        }
        return (glide - CONNECTOR_START_FRACTION) / (1.0 - CONNECTOR_START_FRACTION)
    }

    /**
     * The word sung at [pos]: the last word that has started. Before the first word starts it is the word the phrase starts
     * on ([entryWordIndex]), so the ring does not wait on a word that is passed over the moment singing begins.
     */
    private fun activeWordIndexAt(
        words: List<TimelineWord>,
        pos: Double,
    ): Int {
        if (words.isEmpty()) return 0
        if (pos < words[0].startMs) return entryWordIndex(words)
        var lo = 0
        var hi = words.size - 1
        var found = 0
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (words[mid].startMs <= pos) {
                found = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return found
    }

    /** The word a phrase starts on: its first word, or the last of the words that start with it (T34 keeps such words in order). */
    private fun entryWordIndex(words: List<TimelineWord>): Int {
        if (words.isEmpty()) return 0
        var k = 0
        while (k + 1 < words.size && words[k + 1].startMs <= words[0].startMs) k++
        return k
    }

    companion object {
        /** Phrases closer than this have no gap: the connector runs inside the last word. */
        const val TIGHT_GAP_MS = 120.0

        /** A gap up to this long is crossed by the connector over its whole length. */
        const val SHORT_GAP_MS = 1800.0
        const val LONG_GAP_WINDOW_MS = 1600.0
        const val CONNECTOR_START_FRACTION = 0.72
        const val MIN_CONNECTOR_WINDOW_MS = 180.0
        const val INSTRUMENTAL_WINDOW_MAX_MS = 900.0
        const val INSTRUMENTAL_WINDOW_SHARE = 0.3
        const val MIN_WORD_SPAN_MS = 80.0
        const val FALLBACK_WORD_MS = 120.0

        private fun clamp01(v: Double): Double = if (v.isNaN()) 0.0 else v.coerceIn(0.0, 1.0)
    }
}
