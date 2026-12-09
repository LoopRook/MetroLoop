/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): script classes and width units. Re-implemented
 * from recorded parameters (Unicode ranges and width weights); no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.lyrics.core

import kotlin.math.ceil

/** The script family of a line. It picks the font and the layout rules of a style. */
enum class ScriptProfile {
    LATIN,
    COMPLEX_INDIC_SEA,
    RTL_COMPLEX,
    CJK_HANGUL,
}

/** The class of one code point. Kept apart from [ScriptProfile] so mixed text can be weighed. */
internal enum class CodePointScript { OTHER, CJK, INDIC_SEA, RTL }

// Half-open [start, end) code-point ranges, as recorded.
private val CjkRanges =
    intArrayOf(4352, 4608, 11904, 13312, 13312, 40960, 44032, 55216, 63744, 64256, 65072, 65104, 65280, 65520)
private val IndicSeaRanges =
    intArrayOf(2304, 4256, 6016, 6144, 7376, 7424, 43232, 43264, 43616, 43648, 43776, 43824, 4608, 4992)
private val RtlRanges = intArrayOf(1424, 2304, 64285, 65280)

private fun inRanges(
    codePoint: Int,
    ranges: IntArray,
): Boolean {
    var i = 0
    while (i < ranges.size) {
        if (codePoint >= ranges[i] && codePoint < ranges[i + 1]) return true
        i += 2
    }
    return false
}

internal fun scriptOfCodePoint(codePoint: Int): CodePointScript =
    when {
        inRanges(codePoint, RtlRanges) -> CodePointScript.RTL
        inRanges(codePoint, IndicSeaRanges) -> CodePointScript.INDIC_SEA
        inRanges(codePoint, CjkRanges) -> CodePointScript.CJK
        else -> CodePointScript.OTHER
    }

/** Splits [text] into Unicode code points (surrogate pairs joined). */
internal fun codePointsOf(text: String): IntArray {
    val out = IntArray(text.length)
    var count = 0
    var i = 0
    while (i < text.length) {
        val c = text[i]
        if (c.isHighSurrogate() && i + 1 < text.length && text[i + 1].isLowSurrogate()) {
            out[count++] = 0x10000 + ((c.code - 0xD800) shl 10) + (text[i + 1].code - 0xDC00)
            i += 2
        } else {
            out[count++] = c.code
            i++
        }
    }
    return out.copyOf(count)
}

// Variation selectors, emoji skin tones, tag characters and the variation selectors supplement.
private fun isExtenderCodePoint(codePoint: Int): Boolean =
    codePoint in 0xFE00..0xFE0F ||
        codePoint in 0x1F3FB..0x1F3FF ||
        codePoint in 0xE0020..0xE007F ||
        codePoint in 0xE0100..0xE01EF

private fun isMarkCodePoint(codePoint: Int): Boolean {
    if (isExtenderCodePoint(codePoint)) return true
    if (codePoint > 0xFFFF) return false
    val category = codePoint.toChar().category
    return category == CharCategory.NON_SPACING_MARK ||
        category == CharCategory.COMBINING_SPACING_MARK ||
        category == CharCategory.ENCLOSING_MARK
}

private const val ZERO_WIDTH_JOINER = 0x200D

private fun isRegionalIndicator(codePoint: Int): Boolean = codePoint in 0x1F1E6..0x1F1FF

private fun appendCodePoint(
    builder: StringBuilder,
    codePoint: Int,
) {
    if (codePoint <= 0xFFFF) {
        builder.append(codePoint.toChar())
    } else {
        val v = codePoint - 0x10000
        builder.append((0xD800 + (v shr 10)).toChar())
        builder.append((0xDC00 + (v and 0x3FF)).toChar())
    }
}

/**
 * Approximate grapheme clusters: a base code point with its combining marks, joiner sequences (emoji)
 * and regional-indicator pairs. Good enough for chunking and width weights; it is not full UAX #29.
 */
internal fun graphemeClusters(text: String): List<String> {
    val points = codePointsOf(text)
    val out = ArrayList<String>(points.size)
    val current = StringBuilder()
    var previous = -1
    var joinNext = false
    var regionalCount = 0
    for (cp in points) {
        val extends =
            current.isNotEmpty() &&
                (
                    isMarkCodePoint(cp) ||
                        cp == ZERO_WIDTH_JOINER ||
                        joinNext ||
                        (isRegionalIndicator(cp) && isRegionalIndicator(previous) && regionalCount % 2 == 1)
                )
        if (!extends && current.isNotEmpty()) {
            out += current.toString()
            current.clear()
            regionalCount = 0
        }
        appendCodePoint(current, cp)
        regionalCount = if (isRegionalIndicator(cp)) regionalCount + 1 else 0
        joinNext = cp == ZERO_WIDTH_JOINER
        previous = cp
    }
    if (current.isNotEmpty()) out += current.toString()
    return out
}

internal fun graphemeCount(text: String): Int = graphemeClusters(text).size

/**
 * The script family of [text]. Any right-to-left letter wins, then Indic and South-East Asian,
 * then CJK and Hangul, otherwise [ScriptProfile.LATIN] (recorded priority order).
 */
fun classifyScript(text: String): ScriptProfile {
    var hasIndic = false
    var hasCjk = false
    for (cp in codePointsOf(text)) {
        when (scriptOfCodePoint(cp)) {
            CodePointScript.RTL -> return ScriptProfile.RTL_COMPLEX
            CodePointScript.INDIC_SEA -> hasIndic = true
            CodePointScript.CJK -> hasCjk = true
            CodePointScript.OTHER -> Unit
        }
    }
    return when {
        hasIndic -> ScriptProfile.COMPLEX_INDIC_SEA
        hasCjk -> ScriptProfile.CJK_HANGUL
        else -> ScriptProfile.LATIN
    }
}

/**
 * True when [text] has right-to-left letters and either the first letter is right-to-left or at least
 * half of the letters are.
 */
fun isRtlDominant(text: String): Boolean {
    var strong = 0
    var rtl = 0
    var firstIsRtl: Boolean? = null
    for (cp in codePointsOf(text)) {
        if (cp > 0xFFFF || !cp.toChar().isLetter()) continue
        val isRtl = scriptOfCodePoint(cp) == CodePointScript.RTL
        strong++
        if (isRtl) rtl++
        if (firstIsRtl == null) firstIsRtl = isRtl
    }
    if (rtl == 0 || strong == 0) return false
    return firstIsRtl == true || rtl * 2 >= strong
}

/** True when [text] has combining marks (they need a font and layout that shape clusters). */
fun hasCombiningMarks(text: String): Boolean = codePointsOf(text).any { isMarkCodePoint(it) || it in 7680 until 7936 }

private const val CJK_WIDTH = 1.85
private const val COMPLEX_WIDTH = 1.32
private const val WIDTH_EPSILON = 1e-9

/**
 * The width of [text] in "character cells", to weigh words and break rows. Each grapheme counts 1.85
 * for CJK and Hangul, 1.32 for Indic, South-East Asian and right-to-left scripts, 1 otherwise. The sum is
 * rounded up and is at least 1.
 */
fun visualWidthUnits(text: String): Int {
    var sum = 0.0
    for (cluster in graphemeClusters(text)) {
        sum +=
            when (scriptOfCodePoint(codePointsOf(cluster)[0])) {
                CodePointScript.CJK -> CJK_WIDTH
                CodePointScript.INDIC_SEA, CodePointScript.RTL -> COMPLEX_WIDTH
                CodePointScript.OTHER -> 1.0
            }
    }
    return ceil(sum - WIDTH_EPSILON).toInt().coerceAtLeast(1)
}
