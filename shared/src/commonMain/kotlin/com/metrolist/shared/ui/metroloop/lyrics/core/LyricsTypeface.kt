/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): the display typeface. Obsidian bundles SF Pro, which Apple's licence
 * does not let an app embed, so MetroLoop uses Inter (SIL Open Font License 1.1, (c) The Inter Project
 * Authors) instead. The bundled files are static, Latin-only subsets of Inter 4.1; see docs/metroloop/NOTICE.md.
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
