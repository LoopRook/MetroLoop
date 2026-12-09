/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): splitting of unspaced scripts into words. Re-implemented
 * from recorded rules; no Obsidian source copied.
 */

package com.metrolist.shared.ui.metroloop.lyrics.core

/**
 * Word breaks for text a platform's [java.text.BreakIterator] equivalent can find (JVM and Android),
 * or a plain two-grapheme chunking where there is none (iOS). Returns the pieces of [text] in order.
 * The shared rules around it (when to segment, orphan punctuation, the chunk fallback) are in
 * [UnspacedSegmenter].
 */
internal expect fun platformWordSegments(
    text: String,
    languageTag: String,
): List<String>

/** Splits a long token of an unspaced script (CJK, Thai, Lao, Khmer, Myanmar) into word-sized pieces. */
object UnspacedSegmenter {
    /** Tokens shorter than this are left whole. */
    const val MIN_TOKEN_GRAPHEMES = 5

    /** When every piece is one grapheme and there are at least this many, the pieces are paired up. */
    private const val MANY_SINGLES = 6
    private const val CHUNK_SIZE = 2

    private val breakRanges =
        intArrayOf(
            // Thai, Lao
            0x0E00,
            0x0F00,
            // Myanmar
            0x1000,
            0x10A0,
            // Khmer
            0x1780,
            0x1800,
        )

    private fun isBreakScript(codePoint: Int): Boolean {
        if (scriptOfCodePoint(codePoint) == CodePointScript.CJK) return true
        var i = 0
        while (i < breakRanges.size) {
            if (codePoint >= breakRanges[i] && codePoint < breakRanges[i + 1]) return true
            i += 2
        }
        return false
    }

    /** True when [token] is long enough and holds characters that spaces do not separate. */
    fun needsSegmentation(token: String): Boolean = graphemeCount(token) >= MIN_TOKEN_GRAPHEMES && codePointsOf(token).any(::isBreakScript)

    /** The language the word-break rules should use: `ja` for kana, then Thai, Lao, Myanmar, Khmer, else `zh`. */
    fun languageTagFor(token: String): String {
        var tag = "zh"
        for (cp in codePointsOf(token)) {
            when (cp) {
                in 0x3040..0x30FF, in 0x31F0..0x31FF, in 0xFF66..0xFF9F -> return "ja"
                in 0x0E00..0x0E7F -> tag = "th"
                in 0x0E80..0x0EFF -> tag = "lo"
                in 0x1000..0x109F -> tag = "my"
                in 0x1780..0x17FF -> tag = "km"
            }
        }
        return tag
    }

    /** Splits [token], or returns it whole when it does not need splitting. Never returns an empty list for a non-empty token. */
    fun segment(token: String): List<String> {
        if (!needsSegmentation(token)) return listOf(token)
        val language = languageTagFor(token)
        val pieces = attachOrphanPunctuation(platformWordSegments(token, language))
        if (pieces.isEmpty()) return listOf(token)
        // A word breaker that returns single characters for Chinese or Japanese has not found words, so pair them.
        // Thai, Lao, Myanmar and Khmer words are often one grapheme, so those are left as the breaker gave them.
        val perCharacter = language == "zh" || language == "ja"
        return if (perCharacter && pieces.size >= MANY_SINGLES && pieces.all { graphemeCount(it) == 1 }) {
            chunkGraphemes(token, CHUNK_SIZE)
        } else {
            pieces
        }
    }

    /** Pieces without a letter or digit (stray punctuation) are joined to the piece before, or after when first. */
    internal fun attachOrphanPunctuation(rawPieces: List<String>): List<String> {
        val pieces = rawPieces.filter { it.isNotEmpty() && it.any { c -> !c.isWhitespace() } }
        val out = ArrayList<String>(pieces.size)
        var carry = ""
        for (piece in pieces) {
            if (!hasWordCharacter(piece)) {
                if (out.isEmpty()) carry += piece else out[out.lastIndex] = out.last() + piece
            } else {
                out += carry + piece
                carry = ""
            }
        }
        if (carry.isNotEmpty()) out += carry
        return out
    }

    private fun hasWordCharacter(piece: String): Boolean = piece.any { it.isLetterOrDigit() || it.isSurrogate() }
}

/** Cuts [text] into pieces of [size] graphemes; the last piece may be shorter. */
internal fun chunkGraphemes(
    text: String,
    size: Int,
): List<String> =
    graphemeClusters(text)
        .chunked(size)
        .map { it.joinToString("") }
