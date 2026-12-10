/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * Fluid lyrics style (T25): the recorded layout numbers in one place. Style design after Obsidian Music v3.5.1 by Varun
 * (github.com/Varun7009); re-implemented from recorded parameters, no source copied. The alpha, blur and scale steps and the
 * easings live in the shared core (`FluidFalloff`, `LyricsMotionTokens`).
 */

package com.metrolist.shared.ui.metroloop.lyrics

internal object FluidSpec {
    /** Where the lit line sits, from the top of the list, in portrait. */
    const val FOCUS_TOP_DP = 140

    /** The list never puts the focus lower than this fraction of its own height (a short window). */
    const val FOCUS_TOP_MAX_FRACTION = 0.3f

    /** Space under the last line, as a fraction of the list height, so the last line can reach the focus position. */
    const val BOTTOM_PADDING_FRACTION = 0.75f

    /**
     * A line's start inset is 24 dp: 14 dp on the list and 10 dp of room for the glow and the blur to spill into. Every line also has that
     * room above and below its text, so the text of two neighbours is 10 + 4 + 10 = 24 dp apart.
     */
    const val LIST_START_PADDING_DP = 14
    const val LIST_END_PADDING_DP = 14
    const val GLOW_ROOM_DP = 10
    const val ITEM_GAP_DP = 4

    /** The text size of Metrolist's lyric size setting that these sizes were drawn for (36 sp is Metrolist's default). */
    const val TEXT_SIZE_REFERENCE_SP = 36f

    const val TEXT_SIZE_SP = 32f
    const val LINE_HEIGHT_SP = 39f
    const val BACKING_SIZE_SP = 23f
    const val BACKING_LINE_HEIGHT_SP = 29f
    const val SECONDARY_SIZE_SP = 18f
    const val SECONDARY_LINE_HEIGHT_SP = 24f
    const val SECONDARY_ALPHA = 0.7f

    /** The unsung part of a word-synced line. */
    const val DIM_BASE_ALPHA = 0.45f

    const val LANE_PADDING_DP = 44

    const val BACKING_ALPHA = 0.72f
    const val BACKING_REST_SCALE = 0.94f
    const val BACKING_RISE_DP = 6
    const val BACKING_OPEN_MS = 400
    const val BACKING_CLOSE_MS = 450
    const val BACKING_LEAD_MS = 250L

    const val GAP_ROW_HEIGHT_DP = 56
    const val GAP_DOT_DP = 13
    const val GAP_DOT_SPACING_DP = 5
    const val GAP_OPEN_MS = 400
    const val GAP_CLOSE_MS = 350
    const val GAP_REST_SCALE = 0.76f

    /** The soft edges of the list: opaque from [FADE_TOP_END] to [FADE_BOTTOM_START] of its height, clear at both ends. */
    const val FADE_TOP_END = 0.12f
    const val FADE_BOTTOM_START = 0.86f
}
