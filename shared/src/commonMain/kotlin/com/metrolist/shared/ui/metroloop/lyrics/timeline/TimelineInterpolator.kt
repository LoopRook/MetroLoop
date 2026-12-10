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
 * Differences from the recorded behaviour (each deliberate, each tested):
 * - Two phrases that are less than [TIGHT_GAP_MS] apart are joined by a connector that runs inside the last word
 *   and holds at 1 until the next phrase starts, so the ring never snaps back at the boundary.
 * - The connector at the end of a phrase starts at 0.72 of the last *word*. A short last word keeps its dwell: the travel is
 *   compressed (at most 30% of the word) rather than the ring leaving early. The rail runs on into the connector
 *   instead of jumping to 1.
 * - The glide of the ring between two words runs until the next word starts (not until the word ends), so it
 *   moves through the pause between words.
 */
class TimelineInterpolator(
    private val phrases: List<TimelinePhrase>,
) {
    private val starts = LongArray(phrases.size) { phrases[it].startMs }

    fun sample(positionMs: Long): TimelinePlaybackSample = sample(positionMs.toDouble())

    fun sample(positionMs: Double): TimelinePlaybackSample {
        if (phrases.isEmpty()) return TimelinePlaybackSample.LeadIn
        val pos = if (positionMs.isNaN()) 0.0 else positionMs
        if (pos < starts[0]) return TimelinePlaybackSample.LeadIn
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
        val nextWord = words.getOrNull(wordIndex + 1)
        val glideEnd =
            when {
                nextWord != null -> nextWord.startMs.toDouble()
                word.endMs > word.startMs -> word.endMs.toDouble()
                else -> start + FALLBACK_WORD_MS
            }
        val glide = clamp01((pos - start) / max(glideEnd - start, 1.0))
        val connector = if (wordIndex == words.lastIndex && next != null) tailConnector(phrase, word, next, pos) else 0.0
        val baseRail = if (words.size == 1) glide else (wordIndex + glide) / words.size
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
        )
    }

    /**
     * The connector at the end of a phrase that is followed at once by another phrase (the gap is under [TIGHT_GAP_MS]).
     *
     * - A lyric phrase: the ring dwells on the last word until 72% of the *word* has been sung, then travels until the
     *   phrase ends. A line whose end lies long after its last word (a provider tail) does not make the ring wait for it:
     *   the travel is at most [TAIL_TRAVEL_MAX_MS] long and ends at the phrase end.
     * - A short last word keeps its dwell: the travel takes at most [MAX_BORROW_SHARE] of the time from the word's start to the
     *   phrase end (and up to [MIN_CONNECTOR_WINDOW_MS] when that fits), so it is compressed instead of the ring leaving the
     *   word early.
     * - An instrumental phrase: the window is `min(900, max(0.3 dur, 180))` before the end.
     */
    private fun tailConnector(
        phrase: TimelinePhrase,
        word: TimelineWord,
        next: TimelinePhrase,
        pos: Double,
    ): Double {
        val phraseEnd = phrase.endMs.toDouble()
        if (next.startMs - phraseEnd >= TIGHT_GAP_MS) return 0.0
        val duration = max(phraseEnd - word.startMs, 1.0)
        if (phrase.isInstrumental) {
            val window = min(INSTRUMENTAL_WINDOW_MAX_MS, max(INSTRUMENTAL_WINDOW_SHARE * duration, MIN_CONNECTOR_WINDOW_MS))
            return 1.0 - (phraseEnd - pos) / min(window, duration)
        }
        val wordLength = max(word.endMs - word.startMs, 1L).toDouble()
        val dwellEnd = word.startMs + CONNECTOR_START_FRACTION * wordLength
        val longestTravelStart = phraseEnd - TAIL_TRAVEL_MAX_MS
        val shortestTravelStart = phraseEnd - min(MIN_CONNECTOR_WINDOW_MS, MAX_BORROW_SHARE * duration)
        val start = min(max(dwellEnd, longestTravelStart), shortestTravelStart).coerceAtLeast(word.startMs.toDouble())
        return (pos - start) / max(phraseEnd - start, 1.0)
    }

    private fun activeWordIndexAt(
        words: List<TimelineWord>,
        pos: Double,
    ): Int {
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

    companion object {
        /** Phrases closer than this have no gap: the connector runs inside the last word. */
        const val TIGHT_GAP_MS = 120.0

        /** A gap up to this long is crossed by the connector over its whole length. */
        const val SHORT_GAP_MS = 1800.0
        const val LONG_GAP_WINDOW_MS = 1600.0
        const val CONNECTOR_START_FRACTION = 0.72
        const val MIN_CONNECTOR_WINDOW_MS = 180.0

        /** A short last word gives at most this share of itself to the connector. */
        const val MAX_BORROW_SHARE = 0.30

        /** The connector at the end of a phrase never takes longer than this. */
        const val TAIL_TRAVEL_MAX_MS = 1600.0
        const val INSTRUMENTAL_WINDOW_MAX_MS = 900.0
        const val INSTRUMENTAL_WINDOW_SHARE = 0.3
        const val MIN_WORD_SPAN_MS = 80.0
        const val FALLBACK_WORD_MS = 120.0

        private fun clamp01(v: Double): Double = if (v.isNaN()) 0.0 else v.coerceIn(0.0, 1.0)
    }
}
