/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): word progress inputs of the Kinetic view.
 * Re-implemented from recorded parameters; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.lyrics.kinetic

/**
 * The numbers the Kinetic view needs each frame, all 0..1 unless noted.
 *
 * A block with real word times ([KineticBlock.isEstimated] false) lights word by word. A block with guessed words
 * (a line-only song) never claims that a word was reached: the whole line lights together and only the trailing
 * cursor moves, at a steady speed. Estimated words are not shown as sung one by one.
 */
object KineticProgress {
    /** Word progress starts this long before the word, so the highlight is already moving when the sound arrives. */
    const val LEAD_IN_MS = 95L
    const val MIN_WORD_SPAN_MS = 160L
    const val MAX_WORD_PROGRESS = 1.35f
    const val MIN_FILL_MS = 140L
    const val MAX_FILL_MS = 260L

    /** How long a whole estimated line takes to light up when it becomes active. */
    const val LINE_LIGHT_MS = 400L

    /** The cursor of a block shorter than this still takes this long to grow. */
    const val MIN_CURSOR_MS = 300L

    /** Cursor growth for real words: how much of it follows the whole block, the rest follows the last word. */
    private const val BLOCK_SHARE = 0.18f

    /**
     * How far through the word the singer is, 0 up to 1.35 (it overshoots so a word can ease out). Drives the
     * text colour switch and the outline colour. Estimated blocks use [lineLight] for every word.
     */
    fun wordProgress(
        block: KineticBlock,
        token: KineticToken,
        positionMs: Long,
    ): Float {
        if (block.isEstimated) return lineLight(block, positionMs)
        val from = token.startMs - LEAD_IN_MS
        val span = maxOf(token.endMs - from, MIN_WORD_SPAN_MS)
        return ((positionMs - from).toFloat() / span).coerceIn(0f, MAX_WORD_PROGRESS)
    }

    /** How much of the boxed fill is drawn: a quick fill over 140..260 ms from the word's start. Estimated: [lineLight]. */
    fun fillProgress(
        block: KineticBlock,
        token: KineticToken,
        positionMs: Long,
    ): Float {
        if (block.isEstimated) return lineLight(block, positionMs)
        val span = (token.endMs - token.startMs).coerceIn(MIN_FILL_MS, MAX_FILL_MS)
        return ((positionMs - token.startMs).toFloat() / span).coerceIn(0f, 1f)
    }

    /** 0 before the block starts, then rises to 1 over [LINE_LIGHT_MS], so a whole estimated line fades its accents in together. */
    fun lineLight(
        block: KineticBlock,
        positionMs: Long,
    ): Float = ((positionMs - block.startMs).toFloat() / LINE_LIGHT_MS).coerceIn(0f, 1f)

    /** How far through the block, by time. */
    fun blockProgress(
        block: KineticBlock,
        positionMs: Long,
    ): Float {
        val span = maxOf(block.durationMs, MIN_CURSOR_MS)
        return ((positionMs - block.startMs).toFloat() / span).coerceIn(0f, 1f)
    }

    /**
     * Growth of the trailing cursor pill. Estimated block: the steady [blockProgress]. Real words: an ease-out of a
     * little of the block progress plus the progress of the last word, so the pill swells as the line ends.
     */
    fun cursorProgress(
        block: KineticBlock,
        positionMs: Long,
    ): Float {
        val overall = blockProgress(block, positionMs)
        val last = block.tokens.lastOrNull()
        if (block.isEstimated || last == null) return overall
        val lastTerm = wordProgress(block, last, positionMs).coerceAtMost(1f)
        return easeOutCubic(BLOCK_SHARE * overall + (1f - BLOCK_SHARE) * lastTerm)
    }

    /**
     * The index in [KineticBlock.tokens] of the word being sung at [positionMs] (the last one that has started), or -1 before
     * the first word. For an estimated block this is only a position, not a "word reached" signal.
     */
    fun activeTokenIndex(
        block: KineticBlock,
        positionMs: Long,
    ): Int {
        val tokens = block.tokens
        var found = -1
        for (i in tokens.indices) {
            if (tokens[i].startMs <= positionMs) found = i else break
        }
        return found
    }

    fun easeOutCubic(t: Float): Float {
        val inverse = 1f - t.coerceIn(0f, 1f)
        return 1f - inverse * inverse * inverse
    }
}
