/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T34: which word Kinetic is on, shown by contrast alone. A deliberate difference from the recorded Kinetic view, where every word of
 * the active line is drawn at full ink and only the small pop and the box fill mark the sung word. Here, on lines with real word
 * timing, the words not sung yet are dimmer, the current word is the brightest (with a soft glow), and sung words sit in between.
 * Nothing moves more than before: the layout, the pop, the box fill and every timing are the recorded ones. Lines whose words are
 * guesses (line-only lyrics) keep one continuous light, so nothing suggests a word is tracked. New design; pure maths, tested on
 * the JVM.
 */

package com.metrolist.shared.ui.metroloop.lyrics.kinetic

import com.metrolist.shared.ui.metroloop.lyrics.core.LineTiming
import com.metrolist.shared.ui.metroloop.lyrics.core.LyricsMotionTokens

/** The chosen numbers of the word focus (none is from the recording; see the T34 report). */
internal object KineticFocusSpec {
    /** A word not sung yet, as a share of its recorded ink: about the brightness of the next line, so a line change does not flicker. */
    const val UPCOMING_LEVEL = 0.5f

    /** The word being sung: full recorded ink. */
    const val CURRENT_LEVEL = 1f

    /** A word already sung: between the two, so the line still reads as one line. */
    const val SUNG_LEVEL = 0.75f

    /** The current word lights over the same 95 ms lead the recorded word progress uses, ending as the word starts. */
    const val LIGHT_IN_MS = KineticProgress.LEAD_IN_MS

    /** A word that is no longer current settles to [SUNG_LEVEL] over the recorded highlight exit while a word is active. */
    const val SETTLE_MS = KineticProgress.HIGHLIGHT_EXIT_ACTIVE_MS.toLong()

    /** The contrast comes in as the line becomes active, over the recorded active-line alpha time, so it blends with that fade. */
    const val CONTRAST_IN_MS = LyricsMotionTokens.KINETIC_ACTIVE_ALPHA_MS.toLong()

    /** And leaves with the line, over the recorded falloff time, so passed lines look exactly as before. */
    const val CONTRAST_OUT_MS = LyricsMotionTokens.KINETIC_ALPHA_MS.toLong()

    /** The current word's glow: a white text shadow at this alpha (times the word's current-ness) and this blur radius. */
    const val GLOW_ALPHA = 0.55f
    const val GLOW_RADIUS_DP = 10f
}

/**
 * How much the word focus applies to [block] at [positionMs], 0..1: 0 for any line without real word times, before the line (it
 * comes in over [KineticFocusSpec.CONTRAST_IN_MS] from the first word's lead-in) and after it (it leaves over
 * [KineticFocusSpec.CONTRAST_OUT_MS] from the line's end). Outside a line every word keeps its recorded ink.
 */
internal fun kineticFocusContrast(
    block: KineticBlock,
    positionMs: Long,
): Float {
    if (block.timing != LineTiming.WORD || block.tokens.isEmpty()) return 0f
    val firstStart = block.tokens.minOf { it.startMs }
    val from = minOf(block.startMs, firstStart) - KineticFocusSpec.LIGHT_IN_MS
    val rise = ((positionMs - from).toFloat() / KineticFocusSpec.CONTRAST_IN_MS).coerceIn(0f, 1f)
    val end = maxOf(block.endMs, block.tokens.maxOf { it.endMs })
    val fall = ((positionMs - end).toFloat() / KineticFocusSpec.CONTRAST_OUT_MS).coerceIn(0f, 1f)
    return rise * (1f - fall)
}

/**
 * When word [index] of [block] stops being the current word: the start of the first word that starts after it (by time, not by
 * position in the line, so word times that run backwards still give one current word), or, for the last word sung, its own end.
 * A word that starts together with a later one in the line gives way to it at once.
 */
internal fun kineticWordHandOffMs(
    block: KineticBlock,
    index: Int,
): Long {
    val tokens = block.tokens
    val token = tokens[index]
    var next = Long.MAX_VALUE
    for (j in tokens.indices) {
        if (j == index) continue
        val start = tokens[j].startMs
        val later = start > token.startMs || (start == token.startMs && j > index)
        if (later && start < next) next = start
    }
    return if (next == Long.MAX_VALUE) maxOf(token.endMs, token.startMs) else next
}

/** How much word [index] of [block] is the current word at [positionMs], 0..1: lights over the lead-in, settles at the hand-off. */
internal fun kineticWordCurrentness(
    block: KineticBlock,
    index: Int,
    positionMs: Long,
): Float {
    val token = block.tokens[index]
    val lit = ((positionMs - (token.startMs - KineticFocusSpec.LIGHT_IN_MS)).toFloat() / KineticFocusSpec.LIGHT_IN_MS).coerceIn(0f, 1f)
    if (lit <= 0f) return 0f
    val handOff = kineticWordHandOffMs(block, index)
    val settled = ((positionMs - handOff).toFloat() / KineticFocusSpec.SETTLE_MS).coerceIn(0f, 1f)
    return lit * (1f - settled)
}

/**
 * The share of its recorded ink word [index] of [block] is drawn with at [positionMs]: 1 wherever the focus does not apply (see
 * [kineticFocusContrast]); otherwise [KineticFocusSpec.UPCOMING_LEVEL] before the word, [KineticFocusSpec.CURRENT_LEVEL] while it is
 * the current word and [KineticFocusSpec.SUNG_LEVEL] after it. Multiplies everything drawn for the word: text, outline and box.
 */
internal fun kineticWordLevel(
    block: KineticBlock,
    index: Int,
    positionMs: Long,
): Float {
    val contrast = kineticFocusContrast(block, positionMs)
    if (contrast <= 0f) return 1f
    val token = block.tokens[index]
    val started = positionMs >= token.startMs - KineticFocusSpec.LIGHT_IN_MS
    val current = kineticWordCurrentness(block, index, positionMs)
    val lighting = current > 0f && positionMs < kineticWordHandOffMs(block, index)
    val level =
        when {
            !started -> KineticFocusSpec.UPCOMING_LEVEL
            lighting -> lerp(KineticFocusSpec.UPCOMING_LEVEL, KineticFocusSpec.CURRENT_LEVEL, current)
            else -> lerp(KineticFocusSpec.SUNG_LEVEL, KineticFocusSpec.CURRENT_LEVEL, current)
        }
    return lerp(1f, level, contrast)
}

/** The glow of word [index] of [block] at [positionMs], 0..1 (times [KineticFocusSpec.GLOW_ALPHA]): only the current word glows. */
internal fun kineticWordGlow(
    block: KineticBlock,
    index: Int,
    positionMs: Long,
): Float {
    val contrast = kineticFocusContrast(block, positionMs)
    if (contrast <= 0f) return 0f
    return contrast * kineticWordCurrentness(block, index, positionMs)
}

private fun lerp(
    from: Float,
    to: Float,
    t: Float,
): Float = from + (to - from) * t
