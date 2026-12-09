/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): the shared row model. Re-implemented from
 * recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.lyrics.core

/**
 * How trustworthy a line's timing is. The styles use it to decide what they may draw:
 * only [WORD] lines get a per-word highlight that claims to follow the singer.
 */
enum class LineTiming {
    /** The provider timed real words (or syllables). */
    WORD,

    /** The provider gave a line start (and maybe an end) but no word times. Words are empty. */
    LINE,

    /**
     * Line time only, but the caller asked for words anyway ([StyledLine.words] are proportional guesses,
     * every [StyledWord.estimated] is true). Draw them as continuous motion, never as "word reached".
     */
    ESTIMATED,
}

/** Which side of the screen a line sits on. Only the Fluid style uses [START] / [END] as duet lanes. */
enum class LineAlign { START, CENTER, END }

/** One word or syllable. Times are in milliseconds on the playback clock (offsets already applied). */
data class StyledWord(
    val text: String,
    val startMs: Long,
    val endMs: Long,
    val trailingSpace: Boolean,
    /** True when the time is a proportional guess, not provider data. */
    val estimated: Boolean,
)

/**
 * One lyric line. Times are in milliseconds on the playback clock: the global and per-song offset
 * has been applied once, so a style compares them with the player position directly.
 *
 * [index] is the index of the source entry in the list given to [buildStyledRows]. A [backing] line
 * keeps the index of the entry its content came from (the parent's index for inline background text).
 */
data class StyledLine(
    val index: Int,
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val words: List<StyledWord>,
    val timing: LineTiming,
    val agent: String?,
    val align: LineAlign,
    val isBackground: Boolean,
    val backing: StyledLine?,
    val translation: String?,
    val romanized: String?,
)

sealed interface StyledRow {
    val startMs: Long
    val endMs: Long

    data class Line(
        val line: StyledLine,
    ) : StyledRow {
        override val startMs: Long get() = line.startMs
        override val endMs: Long get() = line.endMs
    }

    /** An instrumental break: no line is sung between [startMs] and [endMs]. */
    data class Gap(
        override val startMs: Long,
        override val endMs: Long,
    ) : StyledRow
}
