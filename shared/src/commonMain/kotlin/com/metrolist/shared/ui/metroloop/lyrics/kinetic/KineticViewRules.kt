/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): the pure rules of the Kinetic view (T27): text fitting in pixels, the word
 * colours, the box fill, the pop-in, the cascade, browse, the instrumental bars and the disc. Re-implemented from
 * recorded parameters; no Obsidian source copied. Everything here is plain maths, tested on the JVM.
 */

package com.metrolist.shared.ui.metroloop.lyrics.kinetic

import com.metrolist.shared.model.LyricsEntry
import com.metrolist.shared.ui.components.lyrics.words.isSameLyricsText
import com.metrolist.shared.ui.components.lyrics.words.romanizedSyllableText
import com.metrolist.shared.ui.metroloop.lyrics.core.LyricsMotionTokens
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Constants of the Kinetic view that the recording does not give. Each one is a design choice of T27. */
internal object KineticViewSpec {
    /** Where the focus block's centre (and the disc's centre) sits, as a fraction of the lyrics area's height. */
    const val ANCHOR_FRACTION = 0.42f

    /** Space between two blocks. The recording has no block spacing (T26 report), so this is chosen. */
    const val BLOCK_SPACING_DP = 22f

    /** Letter spacing of solid Latin display words, as recorded. */
    const val DISPLAY_LETTER_SPACING_SP = -1.1f

    /** Padding of the accent box around a boxed word, and its corner radius. */
    const val BOX_PAD_X_DP = 7f
    const val BOX_PAD_Y_DP = 1f
    const val BOX_CORNER_DP = 7f

    /** The thin accent outline a boxed word shows before it fills. */
    const val BOX_IDLE_STROKE_DP = 1.5f
    const val BOX_IDLE_ALPHA = 0.55f

    /** Unsung words are drawn at this alpha; a sung word reaches 1. */
    const val INK_REST_ALPHA = 0.45f

    /** An outlined word's stroke before it is sung. */
    const val OUTLINE_REST_ALPHA = 0.6f

    /** Pop-in of a block that becomes active: from 0.95 up to 1.02, then back to 1, and up from 10 dp below. */
    const val POP_FROM_SCALE = 0.95f
    const val POP_PEAK_SCALE = 1.02f
    const val POP_PEAK_AT = 0.45f
    const val POP_RISE_DP = 10f

    /** Text size: Metrolist's text-size setting divided by its default, kept in this range. */
    const val TEXT_SIZE_REFERENCE_SP = 36f
    const val MIN_SIZE_SCALE = 0.6f
    const val MAX_SIZE_SCALE = 1.6f

    /** The instrumental row: five bars over a 1600 ms period. */
    const val INSTRUMENTAL_BARS = 5
    const val INSTRUMENTAL_PERIOD_MS = 1600f
    const val INSTRUMENTAL_ROW_DP = 52f
    const val INSTRUMENTAL_BAR_WIDTH_DP = 7f
    const val INSTRUMENTAL_BAR_GAP_DP = 6f
    const val INSTRUMENTAL_BAR_MAX_DP = 30f
    const val INSTRUMENTAL_BAR_MIN_FRACTION = 0.22f

    /** Disc rotation, as recorded: 12 degrees per second. */
    const val DISC_DEGREES_PER_SECOND = 12f

    /** The halo reaches this far beyond the disc, as a multiple of its radius. */
    const val HALO_RADIUS_FACTOR = 1.5f
    const val HALO_ALPHA = 0.5f

    /** The artwork is loaded this small and scaled up, which softens it like a blur at no per-frame cost. */
    const val DISC_ARTWORK_PX = 72
}

/** Text size scale from Metrolist's lyrics text size (default 36 sp gives 1). */
internal fun kineticSizeScale(lyricsTextSizeSp: Float): Float =
    (lyricsTextSizeSp / KineticViewSpec.TEXT_SIZE_REFERENCE_SP).coerceIn(KineticViewSpec.MIN_SIZE_SCALE, KineticViewSpec.MAX_SIZE_SCALE)

/**
 * Cells per row for the planner at a text size: bigger text breaks rows sooner, so rows still fit without shrinking. The planner
 * clamps the result to 10..28.
 */
internal fun kineticMaxCharsPerRow(
    presetMaxChars: Int,
    sizeScale: Float,
): Int = (presetMaxChars / sizeScale.coerceAtLeast(0.1f)).roundToInt()

/**
 * The same two-step fit as [KineticRowFit.of], on measured pixels: shrink to fit, never below [KineticRowFit.MIN_SCALE]; a row that
 * is still too wide at that size wraps over [KineticRowFit.lines] lines. For whole-number inputs it equals [KineticRowFit.of].
 */
internal fun kineticRowFitPx(
    rowWidthPx: Float,
    availablePx: Float,
): KineticRowFit {
    if (availablePx <= 0f || rowWidthPx <= availablePx) return KineticRowFit(1f, 1)
    val scale = (availablePx / rowWidthPx).coerceAtLeast(KineticRowFit.MIN_SCALE)
    val lines = ceil(rowWidthPx * scale / availablePx - 1e-4f).toInt().coerceAtLeast(1)
    return KineticRowFit(scale, lines)
}

private fun ramp(
    value: Float,
    from: Float,
    span: Float,
): Float = ((value - from) / span).coerceIn(0f, 1f)

private fun smooth(t: Float): Float = t * t * (3f - 2f * t)

/** How sung a word looks, 0..1, from its word progress: rises over the first 35% of the word (which starts 95 ms early). */
internal fun kineticInk(progress: Float): Float = smooth(ramp(progress, 0f, 0.35f))

/** The alpha of a word's text: [KineticViewSpec.INK_REST_ALPHA] unsung, 1 sung. */
internal fun kineticInkAlpha(progress: Float): Float =
    KineticViewSpec.INK_REST_ALPHA + (1f - KineticViewSpec.INK_REST_ALPHA) * kineticInk(progress)

/**
 * How far a boxed word's text has turned to the on-accent colour, 0..1. It is above 0 exactly when
 * [KineticProgress.boxedTextOnAccent] is true, and then eases in instead of switching in one frame.
 */
internal fun kineticOnAccentAmount(
    progress: Float,
    fill: Float,
): Float =
    smooth(ramp(progress, KineticProgress.BOXED_TEXT_MIN_PROGRESS, 0.2f)) *
        smooth(ramp(fill, KineticProgress.BOXED_TEXT_MIN_FILL, 0.25f))

/** How far an outlined word has turned to the outline colour, 0..1. Above 0 exactly when [KineticProgress.outlineLit] is true. */
internal fun kineticOutlineAmount(
    progress: Float,
    fill: Float,
): Float =
    smooth(ramp(progress, KineticProgress.OUTLINE_MIN_PROGRESS, 0.2f)) *
        smooth(ramp(fill, KineticProgress.OUTLINE_MIN_FILL, 0.2f))

/*
 * How a boxed word's fill is drawn (two numbers, so the draw pass allocates nothing). A word with real timing wipes in from its
 * start edge: the width follows the fill and the fill is opaque. A block of guessed words (line-only lyrics) never wipes: the box
 * is whole from the start and only fades in, together with the rest of the line, so no word looks as if the singer reached it.
 */

/** The share of a boxed word's width that is filled, from its start edge. */
internal fun kineticBoxFillWidth(
    estimated: Boolean,
    fill: Float,
): Float {
    val f = fill.coerceIn(0f, 1f)
    return if (estimated && f > 0f) 1f else f
}

/** The alpha of a boxed word's fill. */
internal fun kineticBoxFillAlpha(
    estimated: Boolean,
    fill: Float,
): Float {
    val f = fill.coerceIn(0f, 1f)
    return if (estimated) {
        f
    } else if (f > 0f) {
        1f
    } else {
        0f
    }
}

/** Width of the trailing cursor pill in dp, from 7 dp to [maxDp] as [progress] goes 0..1. */
internal fun kineticCursorWidthDp(
    progress: Float,
    maxDp: Float,
): Float = KineticMetrics.CURSOR_MIN_WIDTH_DP + (maxDp - KineticMetrics.CURSOR_MIN_WIDTH_DP) * progress.coerceIn(0f, 1f)

private fun easeOutCubic(t: Float): Float = KineticProgress.easeOutCubic(t)

/** Pop-in scale at [t] (0..1 of the settle time): 0.95 up to 1.02 by 45%, then down to exactly 1. */
internal fun kineticPopScale(t: Float): Float {
    val p = t.coerceIn(0f, 1f)
    return if (p < KineticViewSpec.POP_PEAK_AT) {
        val k = easeOutCubic(p / KineticViewSpec.POP_PEAK_AT)
        KineticViewSpec.POP_FROM_SCALE + (KineticViewSpec.POP_PEAK_SCALE - KineticViewSpec.POP_FROM_SCALE) * k
    } else {
        val k = smooth((p - KineticViewSpec.POP_PEAK_AT) / (1f - KineticViewSpec.POP_PEAK_AT))
        KineticViewSpec.POP_PEAK_SCALE + (1f - KineticViewSpec.POP_PEAK_SCALE) * k
    }
}

/** Pop-in rise at [t], as a fraction of [KineticViewSpec.POP_RISE_DP]: 1 (10 dp low) at the start, 0 at the end. */
internal fun kineticPopRise(t: Float): Float = 1f - easeOutCubic(t)

/** How many stagger steps block [index] trails behind the scroll to [focusIndex] (0..4). Only blocks ahead of the move trail. */
internal fun kineticCascadeSteps(
    index: Int,
    focusIndex: Int,
    forward: Boolean,
): Int {
    val ahead = if (forward) index - focusIndex else focusIndex - index
    return ahead.coerceIn(0, LyricsMotionTokens.KINETIC_STAGGER_STEPS)
}

/** Browse ends this long after the last touch or scroll, wherever the list is. */
internal fun kineticBrowseShouldEnd(sinceInteractionMs: Long): Boolean = sinceInteractionMs >= LyricsMotionTokens.KINETIC_RESUME_MS

/**
 * Height of instrumental bar [bar] (0..4) as a fraction of the tallest, at [elapsedMs] into the break of [durationMs].
 * With motion each bar swings on a 1600 ms sine, offset from its neighbour. Without motion ([moving] false) the bars stand still
 * and fill in turn as the break passes, so the row still shows progress.
 */
internal fun kineticInstrumentalBar(
    bar: Int,
    elapsedMs: Long,
    durationMs: Long,
    moving: Boolean,
): Float {
    val minFraction = KineticViewSpec.INSTRUMENTAL_BAR_MIN_FRACTION
    if (!moving) {
        val passed = if (durationMs <= 0L) 1f else (elapsedMs.toFloat() / durationMs).coerceIn(0f, 1f)
        val lit = ramp(passed * KineticViewSpec.INSTRUMENTAL_BARS, bar.toFloat(), 1f)
        return minFraction + (1f - minFraction) * 0.6f * lit
    }
    val phase = (elapsedMs.coerceAtLeast(0L) % KineticViewSpec.INSTRUMENTAL_PERIOD_MS.toLong()) / KineticViewSpec.INSTRUMENTAL_PERIOD_MS
    val wave = 0.5f + 0.5f * sin((2.0 * PI * (phase + bar * 0.17)).toFloat())
    return minFraction + (1f - minFraction) * wave
}

/** The disc diameter in dp that fits the lyrics area: never wider than it, never above its top or below its bottom. */
internal fun kineticDiscFitDp(
    diameterDp: Float,
    areaWidthDp: Float,
    areaHeightDp: Float,
    anchorDp: Float,
): Float = min(min(diameterDp, areaWidthDp), 2f * min(anchorDp, areaHeightDp - anchorDp)).coerceAtLeast(0f)

/**
 * The entries Kinetic plans, with Metrolist's "romanize as main" honoured as Fluid does: when romanization is on, the setting is on
 * and an entry has a romanization that differs from its text, the romanization replaces the text, and its timed words (when there
 * are any) replace the words. Otherwise the entry is unchanged. Kinetic draws no second line (plan Q6), so nothing else changes.
 */
internal fun kineticDisplayEntries(
    entries: List<LyricsEntry>,
    romanizationOn: Boolean,
    romanizeAsMain: Boolean,
): List<LyricsEntry> {
    if (!romanizationOn || !romanizeAsMain) return entries
    return entries.map { entry ->
        val romanWords = entry.romanizedWords.orEmpty()
        val roman =
            if (romanWords.isNotEmpty()) {
                romanWords.filter { !it.isBackground }.joinToString("") { romanizedSyllableText(it) }.trim()
            } else {
                entry.romanizedText?.trim()
            }
        if (roman.isNullOrBlank() || isSameLyricsText(roman, entry.text)) {
            entry
        } else {
            entry.copy(text = roman, words = romanWords.takeIf { it.isNotEmpty() })
        }
    }
}
