/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): the Kinetic stage model (blocks, rows, word roles).
 * Re-implemented from recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.lyrics.kinetic

import com.metrolist.shared.ui.metroloop.lyrics.core.LineTiming
import com.metrolist.shared.ui.metroloop.lyrics.core.ScriptProfile

/** How a word is drawn. A block always has at least one [DISPLAY_SOLID] word. */
enum class KineticRole {
    /** Bold block capitals (Latin) or heavy sans (other scripts), solid white. */
    DISPLAY_SOLID,

    /** Sits in an accent-coloured box that fills as the word is sung. At most one per block. */
    DISPLAY_BOXED,

    /** Outline only (Latin text only); the outline changes colour as the word is sung. At most one per block. */
    DISPLAY_OUTLINED,

    /** A small italic serif joining word (the, of, with ...). Never first, last or next to another connector. */
    CONNECTOR_ITALIC,
}

/**
 * One word of a block. Times are milliseconds on the playback clock (offsets already applied by `buildStyledRows`).
 * [startMs] can equal [endMs]: a positive offset can push a word to the start of the song, so guard divisions.
 */
data class KineticToken(
    /** Stable across re-plans of the same lyrics: use it as a Compose key. */
    val id: String,
    /** What to draw: upper case for Latin blocks (connectors lower case), untouched for other scripts. */
    val displayText: String,
    /** The word as sung, with its punctuation. */
    val rawText: String,
    val role: KineticRole,
    val startMs: Long,
    val endMs: Long,
    /** Position in [KineticBlock.tokens] (the whole block, not the row). */
    val indexInBlock: Int,
    val script: ScriptProfile,
    val hasCombiningMarks: Boolean,
    /** True when the time is a proportional guess (a line with no word data). */
    val estimated: Boolean,
    /** Width in "character cells" (see `visualWidthUnits`; a connector counts about 65%). Used to break rows and to shrink long words. */
    val widthUnits: Int,
)

/** One visual row of 1 to 4 words (5 for non-Latin text). */
data class KineticRow(
    val rowIndex: Int,
    val tokens: List<KineticToken>,
    val startMs: Long,
    val endMs: Long,
) {
    /** Cells the row takes, with one cell between words. */
    val widthUnits: Int get() = tokens.sumOf { it.widthUnits } + (tokens.size - 1).coerceAtLeast(0)
}

/**
 * One stage item: a lyric line, a backing vocal, or an instrumental break.
 *
 * [index] is the position in the plan. [sourceIndex] is the index of the entry in the list given to
 * `buildStyledRows` (-1 for an instrumental break); a backing vocal shares its parent's index.
 */
data class KineticBlock(
    val index: Int,
    val sourceIndex: Int,
    val startMs: Long,
    val endMs: Long,
    val rawText: String,
    val rows: List<KineticRow>,
    /** A backing vocal (drawn smaller, never the scroll focus) or a standalone background line. */
    val isBackground: Boolean,
    val isInstrumental: Boolean,
    /** [LineTiming.WORD] when the provider timed real words, [LineTiming.ESTIMATED] when the words are guesses. */
    val timing: LineTiming,
    val script: ScriptProfile,
    /** Draw the block right to left. */
    val isRtl: Boolean,
) {
    /** Every word of the block in reading order. */
    val tokens: List<KineticToken> = rows.flatMap { it.tokens }

    /** Draw this block as one lit line with continuous motion only: no per-word "reached" emphasis. */
    val isEstimated: Boolean get() = timing == LineTiming.ESTIMATED

    val durationMs: Long get() = (endMs - startMs).coerceAtLeast(0L)
}
