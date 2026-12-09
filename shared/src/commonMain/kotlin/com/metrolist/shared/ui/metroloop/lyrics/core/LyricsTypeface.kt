/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): the display typeface. Obsidian bundles SF Pro, which Apple's licence
 * does not let an app embed, so MetroLoop uses Inter (SIL Open Font License 1.1, (c) The Inter Project
 * Authors) instead. The bundled files are static, Latin-only subsets of Inter 4.1; see docs/metroloop/NOTICE.md.
 *
 * The rule for text Inter cannot draw: a line is set in Inter only when every letter in it is in the subset
 * ([LyricsTypeRules.faceFor]). Any other line (CJK, Hangul, Indic, Thai, Arabic, Hebrew, but also Cyrillic or
 * Greek, which the subset leaves out) is set in the platform sans-serif at ExtraBold, or Bold for CJK and Hangul
 * ([LyricsTypeRules.systemWeightFor]), as the design asks. This is chosen per line on purpose: letting the
 * platform fill in missing glyphs inside the Inter family would mix Inter Black with a fallback face of another
 * weight and size in one line.
 */

package com.metrolist.shared.ui.metroloop.lyrics.core

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.metrolist.shared.generated.resources.Res
import com.metrolist.shared.generated.resources.inter_black
import com.metrolist.shared.generated.resources.inter_bold
import com.metrolist.shared.generated.resources.inter_extrabold
import com.metrolist.shared.generated.resources.inter_medium
import com.metrolist.shared.generated.resources.inter_regular
import com.metrolist.shared.generated.resources.inter_semibold
import org.jetbrains.compose.resources.Font

/** Which family draws a line. */
enum class LyricsFace { INTER, SYSTEM }

/** Pure rules for choosing the face and the weight of a line. */
object LyricsTypeRules {
    // Code-point ranges (inclusive) the bundled Inter subset covers.
    internal val InterSubsetRanges: List<IntRange> =
        listOf(
            0x0020..0x007E,
            0x00A0..0x0148,
            0x014A..0x017F,
            0x0218..0x021B,
            0x1EA0..0x1EF9,
            0x2010..0x2027,
            0x2030..0x203A,
            0x20AC..0x20AC,
            0x2122..0x2122,
            0x2190..0x2193,
            0x2212..0x2212,
        )

    private fun covered(codePoint: Int): Boolean = InterSubsetRanges.any { codePoint in it }

    /**
     * [LyricsFace.INTER] when every letter of [text] is in the Inter subset. Digits, punctuation, symbols and
     * emoji do not decide it (a stray note sign still falls back, but one glyph at a time is harmless).
     */
    fun faceFor(text: String): LyricsFace {
        for (codePoint in codePointsOf(text)) {
            if (codePoint > 0xFFFF || !codePoint.toChar().isLetter()) continue
            if (!covered(codePoint)) return LyricsFace.SYSTEM
        }
        return LyricsFace.INTER
    }

    /** The weight for a [LyricsFace.SYSTEM] line: Bold for CJK and Hangul, ExtraBold for the other scripts. */
    fun systemWeightFor(text: String): FontWeight =
        if (classifyScript(text) ==
            ScriptProfile.CJK_HANGUL
        ) {
            FontWeight.Bold
        } else {
            FontWeight.ExtraBold
        }
}

/** The family for a [LyricsFace]: the bundled Inter, or the platform sans-serif. Pair [LyricsFace.SYSTEM] with [LyricsTypeRules.systemWeightFor]. */
@Composable
fun rememberLyricsFontFamily(face: LyricsFace): FontFamily {
    val inter = rememberInterFontFamily()
    return if (face == LyricsFace.INTER) inter else FontFamily.SansSerif
}

/** The weights the bundled Inter files provide. Other weights resolve to the nearest one. */
val InterWeights: List<FontWeight> =
    listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold, FontWeight.ExtraBold, FontWeight.Black)

/**
 * Inter in weights 400 to 900, for the Kinetic and Timeline styles (Latin text only; other scripts use the
 * system font). The family is built once per composition.
 */
@Composable
fun rememberInterFontFamily(): FontFamily {
    val regular = Font(Res.font.inter_regular, FontWeight.Normal)
    val medium = Font(Res.font.inter_medium, FontWeight.Medium)
    val semiBold = Font(Res.font.inter_semibold, FontWeight.SemiBold)
    val bold = Font(Res.font.inter_bold, FontWeight.Bold)
    val extraBold = Font(Res.font.inter_extrabold, FontWeight.ExtraBold)
    val black = Font(Res.font.inter_black, FontWeight.Black)
    return remember(regular, medium, semiBold, bold, extraBold, black) {
        FontFamily(regular, medium, semiBold, bold, extraBold, black)
    }
}
