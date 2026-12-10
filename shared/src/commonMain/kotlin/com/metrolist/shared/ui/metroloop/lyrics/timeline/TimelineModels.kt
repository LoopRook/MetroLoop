/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): the Timeline style's data model. Re-implemented from
 * recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.lyrics.timeline

import com.metrolist.shared.ui.metroloop.lyrics.core.LineTiming

/**
 * One word of a [TimelinePhrase]. Times are milliseconds on the playback clock (offsets already applied by
 * `buildStyledRows`). `endMs >= startMs`, and the words of a phrase are in time order.
 *
 * Syllables the provider split inside one word ("won", "der", "ful") are already merged into one word.
 */
data class TimelineWord(
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val indexInPhrase: Int,
    /** True when the time is a proportional guess: draw continuous motion, never "word reached". */
    val estimated: Boolean,
) {
    val durationMs: Long get() = endMs - startMs
}

enum class TimelinePhraseKind {
    /** A sung line (or a piece of a very long line). */
    LYRIC,

    /** An instrumental break: three dot "words" the ring passes through. [TimelinePhrase.text] is empty. */
    INSTRUMENTAL,
}

/**
 * One node of the ribbon. Phrases are sorted by [startMs] and never overlap: `phrases[i].endMs <=
 * phrases[i + 1].startMs`. [words] is never empty.
 */
data class TimelinePhrase(
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val words: List<TimelineWord>,
    val kind: TimelinePhraseKind,
    /** How much to trust the word times; `null` for an instrumental phrase. */
    val timing: LineTiming?,
    val isBackground: Boolean,
    /** Words run right to left in this phrase and the ring moves leftwards through it. */
    val isRtl: Boolean,
    /** Index of the source entry (`StyledLine.index`); `null` for an instrumental phrase. */
    val sourceIndex: Int?,
) {
    val isInstrumental: Boolean get() = kind == TimelinePhraseKind.INSTRUMENTAL

    /** True when the provider timed real words (the ring may claim to follow the singer). */
    val hasGenuineWordSync: Boolean get() = timing == LineTiming.WORD
    val durationMs: Long get() = endMs - startMs
}

/** The planner's result: the whole ribbon in time order. Empty means "use another view". */
data class TimelinePlan(
    val phrases: List<TimelinePhrase>,
) {
    val isEmpty: Boolean get() = phrases.isEmpty()
    val size: Int get() = phrases.size
}

/**
 * What the ring and the track are doing at one playback position. See [TimelineInterpolator].
 *
 * All fractions are 0..1. At a phrase boundary every field is continuous in the sense that matters to the
 * view: the node point built from it (see `TimelineCamera`) has no jump, even where the fields themselves
 * switch phrase.
 */
data class TimelinePlaybackSample(
    /** The phrase the ring belongs to. While the ring crosses a connector this is the phrase it leaves. */
    val activePhraseIndex: Int,
    val activeWordIndex: Int,
    /** How far through the active word the singer is (0..1, by the word's own start and end). */
    val activeWordFraction: Float,
    /**
     * How far along the active word's slot the ring is, 0..1. Unlike [activeWordFraction] it runs until the
     * next word starts, so the ring keeps gliding through the pause between two words.
     */
    val wordGlideFraction: Float,
    /** The share of the phrase's track that is lit, 0..1 (1 while a connector runs). */
    val phraseRailFraction: Float,
    /** How far the ring is along the connector to the next phrase, 0..1 (0 when it is not on one). */
    val connectorFraction: Float,
    /** The position is before the first phrase: the ring waits on the first word. */
    val isLeadInBeforeStart: Boolean,
    /**
     * The word the ring glides to and the glow hands to: the next word, or, when several words start together (T34 keeps
     * reversed word times in reading order, so a word can start with the one before it or last zero), the last of them, the
     * one that becomes active. The words it passes over count as sung once the ring passes their dots.
     */
    val nextWordIndex: Int = activeWordIndex + 1,
    /**
     * The word of the next phrase the ring arrives at over the connector: its first word, or the last of the words it starts
     * with when several start together (T34). In the lead-in, [activeWordIndex] is the same word of the first phrase.
     */
    val entryWordIndex: Int = 0,
) {
    companion object {
        val LeadIn =
            TimelinePlaybackSample(
                activePhraseIndex = 0,
                activeWordIndex = 0,
                activeWordFraction = 0f,
                wordGlideFraction = 0f,
                phraseRailFraction = 0f,
                connectorFraction = 0f,
                isLeadInBeforeStart = true,
            )
    }
}
