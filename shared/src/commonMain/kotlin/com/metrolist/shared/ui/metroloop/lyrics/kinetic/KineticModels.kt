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

/**
 * One visual row of 1 to 4 words (5 for non-Latin text). [capacityUnits] is the width the planner broke rows at
 * (`maxCharsPerRow`, in cells).
 */
data class KineticRow(
    val rowIndex: Int,
    val tokens: List<KineticToken>,
    val startMs: Long,
    val endMs: Long,
    val capacityUnits: Int,
) {
    /** Cells the row takes, with one cell between words. */
    val widthUnits: Int get() = tokens.sumOf { it.widthUnits } + (tokens.size - 1).coerceAtLeast(0)

    /** How many cells the row is wider than [capacityUnits]. Only a single very long word can be (0 otherwise). */
    val overflowUnits: Int get() = (widthUnits - capacityUnits).coerceAtLeast(0)

    /** True for a lone word wider than a row: it must shrink and, if that is not enough, wrap. See [fit]. */
    val isOverwide: Boolean get() = overflowUnits > 0

    /** How to draw the row so it stays inside the stage. */
    val fit: KineticRowFit get() = KineticRowFit.of(widthUnits, capacityUnits)
}

/**
 * How a row fits the stage: draw the text at [scale] (a fraction of the normal size) and allow [lines] lines.
 * A row that fits has `scale = 1` and `lines = 1`. A word that is a little too wide only shrinks (down to
 * [MIN_SCALE], 0.55). A word that is still too wide at that size is also **wrapped**: the view lets the text break
 * inside the word (character wrap) and reserves [lines] lines. So nothing is ever wider than the stage, and nothing is
 * smaller than 55% of the normal size. These are cell-based estimates; the view may measure real pixels and apply the
 * same two steps (shrink to the floor, then wrap).
 */
data class KineticRowFit(
    val scale: Float,
    val lines: Int,
) {
    companion object {
        const val MIN_SCALE = 0.55f

        fun of(
            widthUnits: Int,
            capacityUnits: Int,
        ): KineticRowFit {
            if (capacityUnits <= 0 || widthUnits <= capacityUnits) return KineticRowFit(1f, 1)
            val scale = (capacityUnits.toFloat() / widthUnits).coerceAtLeast(MIN_SCALE)
            val lines =
                kotlin.math
                    .ceil(widthUnits * scale / capacityUnits - 1e-4f)
                    .toInt()
                    .coerceAtLeast(1)
            return KineticRowFit(scale, lines)
        }
    }
}

/**
 * One stage item: a lyric line, a backing vocal, or an instrumental break.
 *
 * [index] is the position in the plan. [sourceIndex] is the index of the entry in the list given to
 * `buildStyledRows` that the block's text came from (-1 for an instrumental break). A backing vocal that the provider
 * sent as its own entry has **that entry's** index, not its line's: use [parentBlockIndex] to link a backing block to
 * its line. [parentBlockIndex] is the plan index of the line a backing vocal belongs to, or [NO_PARENT].
 */
data class KineticBlock(
    val index: Int,
    val sourceIndex: Int,
    val parentBlockIndex: Int,
    val startMs: Long,
    val endMs: Long,
    /** The line as sung (the source line's text), not the words joined with spaces. */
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

    companion object {
        const val NO_PARENT = -1
    }
}
