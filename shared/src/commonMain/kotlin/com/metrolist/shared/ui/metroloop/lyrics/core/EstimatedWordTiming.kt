/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): proportional word timing for lines with no word data.
 * Re-implemented from recorded parameters (weights, 90 ms floor, 120 ms per word budget);
 * no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.lyrics.core

/** What a word's share of its line is proportional to. */
enum class WordWeighting {
    /** Kinetic: the width the word takes on screen ([visualWidthUnits]). */
    VISUAL_WIDTH,

    /** Timeline: roughly how long it takes to say (vowel groups and length). */
    ACOUSTIC,
}

/**
 * Splits a line that has only a start and end into words with guessed times. The result is always marked
 * `estimated`; a style must draw it as continuous motion and never as a word being reached.
 */
object EstimatedWordTiming {
    /** No word is shorter than this. */
    const val MIN_WORD_MS = 90L

    /** A line is given at least this long per word, even if its own span is shorter. */
    const val MIN_BUDGET_PER_WORD_MS = 120L

    private const val ACOUSTIC_VOWEL_WEIGHT = 3
    private const val ACOUSTIC_LENGTH_MAX = 16
    private const val ACOUSTIC_BASE = 4

    /** A word and the space (if any) that follows it, before times are assigned. */
    data class Token(
        val text: String,
        val trailingSpace: Boolean,
    )

    /**
     * Splits [text] on whitespace. Long unspaced tokens (CJK, Thai, ...) are cut with [UnspacedSegmenter],
     * and stray punctuation is joined to the neighbouring word. Blank text gives an empty list.
     */
    fun tokenize(text: String): List<Token> {
        val whitespaceTokens = splitOnWhitespace(text)
        val tokens = ArrayList<Token>()
        for (token in whitespaceTokens) {
            val pieces = UnspacedSegmenter.segment(token.text)
            pieces.forEachIndexed { pieceIndex, piece ->
                tokens += Token(piece, trailingSpace = pieceIndex == pieces.lastIndex && token.trailingSpace)
            }
        }
        return attachOrphans(tokens)
    }

    private fun splitOnWhitespace(text: String): List<Token> {
        val out = ArrayList<Token>()
        var i = 0
        while (i < text.length) {
            while (i < text.length && text[i].isWhitespace()) i++
            if (i >= text.length) break
            val start = i
            while (i < text.length && !text[i].isWhitespace()) i++
            out += Token(text.substring(start, i), trailingSpace = i < text.length)
        }
        return out
    }

    /**
     * How many words a line has to sing, for guessing how long it lasts. A spaced token is one word. A long
     * unspaced token (CJK, Thai, ...) counts one word per segment, but at least one per two graphemes, so the
     * answer does not depend on what the platform's word breaker returns (iOS has none).
     */
    fun speechWordCount(text: String): Int =
        splitOnWhitespace(text).sumOf { token ->
            if (UnspacedSegmenter.needsSegmentation(token.text)) {
                maxOf(UnspacedSegmenter.segment(token.text).size, (graphemeCount(token.text) + 1) / 2)
            } else {
                1
            }
        }

    // A token with no letter or digit ("-", "...", "&") joins the word before it, or after it at the start.
    private fun attachOrphans(tokens: List<Token>): List<Token> {
        if (tokens.size < 2) return tokens
        val out = ArrayList<Token>(tokens.size)
        var carry: Token? = null
        for (token in tokens) {
            val orphan = token.text.none { it.isLetterOrDigit() || it.isSurrogate() }
            if (orphan) {
                val last = out.lastOrNull()
                if (last != null) {
                    out[out.lastIndex] = Token(last.text + (if (last.trailingSpace) " " else "") + token.text, token.trailingSpace)
                } else {
                    carry = carry?.let { Token(it.text + " " + token.text, token.trailingSpace) } ?: token
                }
            } else {
                val joined = carry
                out += if (joined != null) Token(joined.text + " " + token.text, token.trailingSpace) else token
                carry = null
            }
        }
        carry?.let { out += it }
        return out
    }

    /** The weight of a word by its share of the line. At least 1. */
    fun weightOf(
        word: String,
        weighting: WordWeighting,
    ): Int =
        when (weighting) {
            WordWeighting.VISUAL_WIDTH -> visualWidthUnits(word)
            WordWeighting.ACOUSTIC -> acousticWordWeight(word)
        }

    /** Vowel groups times 3, plus the length (1 to 16) and 4. A group is a vowel or a CJK character. */
    fun acousticWordWeight(word: String): Int {
        var groups = 0
        var inVowel = false
        var length = 0
        for (cluster in graphemeClusters(word)) {
            length++
            val cp = codePointsOf(cluster)[0]
            val ideographic = scriptOfCodePoint(cp) == CodePointScript.CJK
            val vowel = ideographic || isVowelCodePoint(cp)
            if (vowel && (ideographic || !inVowel)) groups++
            inVowel = vowel && !ideographic
        }
        return groups.coerceAtLeast(1) * ACOUSTIC_VOWEL_WEIGHT + length.coerceIn(1, ACOUSTIC_LENGTH_MAX) + ACOUSTIC_BASE
    }

    // Latin a e i o u y, Devanagari 2308..2384 and Arabic 1569..1611, as recorded.
    private fun isVowelCodePoint(codePoint: Int): Boolean =
        codePoint in 0x0904..0x0950 ||
            codePoint in 0x0621..0x064B ||
            (codePoint <= 0x7F && codePoint.toChar().lowercaseChar() in "aeiouy")

    /**
     * Gives every word of [text] a start and end inside [startMs]..[endMs]. The line gets at least
     * 120 ms per word, so a very short line is stretched; each word gets at least 90 ms; the shares follow
     * [weighting]; the last word takes the remainder, so the words always tile the span with no gap.
     *
     * With a [ceilingMs] the words never end after it, whatever the stretch rule says. When the room left is
     * too small for 90 ms a word, every word gets an equal minimum of what fits instead (possibly 0 ms).
     */
    fun estimate(
        text: String,
        startMs: Long,
        endMs: Long,
        weighting: WordWeighting,
        ceilingMs: Long? = null,
    ): List<StyledWord> {
        val tokens = tokenize(text)
        if (tokens.isEmpty()) return emptyList()
        val stretched = maxOf(endMs - startMs, tokens.size * MIN_BUDGET_PER_WORD_MS)
        val total = if (ceilingMs != null) minOf(stretched, maxOf(ceilingMs - startMs, 0L)) else stretched
        val floor = minOf(MIN_WORD_MS, total / tokens.size)
        val durations = allocate(IntArray(tokens.size) { weightOf(tokens[it].text, weighting) }, total, floor)
        var cursor = startMs
        return tokens.mapIndexed { index, token ->
            val end = cursor + durations[index]
            StyledWord(token.text, cursor, end, token.trailingSpace, estimated = true).also { cursor = end }
        }
    }

    /**
     * Shares [totalMs] by [weights]. Each share is at least [minMs], and all but the last are capped so
     * the rest can still reach their minimum. The last share is the remainder. Needs
     * `totalMs >= weights.size * minMs`.
     */
    internal fun allocate(
        weights: IntArray,
        totalMs: Long,
        minMs: Long = MIN_WORD_MS,
    ): LongArray {
        val count = weights.size
        val out = LongArray(count)
        val sum = weights.sum().coerceAtLeast(1).toLong()
        var remaining = totalMs
        for (i in 0 until count) {
            if (i == count - 1) {
                out[i] = remaining
                break
            }
            val ideal = (totalMs * weights[i] + sum / 2) / sum
            val ceiling = remaining - minMs * (count - 1 - i)
            out[i] = ideal.coerceAtLeast(minMs).coerceAtMost(ceiling)
            remaining -= out[i]
        }
        return out
    }
}
