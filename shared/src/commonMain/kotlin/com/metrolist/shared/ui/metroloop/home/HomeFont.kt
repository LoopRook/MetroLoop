/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T39: the single place that names the home styles' typeface (Inter today). Replacing the font means editing this file
 * and the font files. A font picked in the app's own font setting wins over it.
 */

package com.metrolist.shared.ui.metroloop.home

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
import com.metrolist.shared.settings.FontOption
import org.jetbrains.compose.resources.Font

private const val SYSTEM_FONT_ID = "SYSTEM"

/** The typeface the home styles use when the app's own font setting is still System. */
@Composable
fun homeFontFamily(): FontFamily {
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

/**
 * True when the user picked a font other than System in the app's own font setting, in which case that font wins over
 * [homeFontFamily].
 */
fun appUsesCustomFont(
    appFont: FontOption,
    androidActiveFontId: String,
    androidCustomFontFile: String,
): Boolean {
    if (androidActiveFontId.isNotEmpty()) return androidActiveFontId != SYSTEM_FONT_ID
    return appFont != FontOption.SYSTEM || androidCustomFontFile.isNotBlank()
}
