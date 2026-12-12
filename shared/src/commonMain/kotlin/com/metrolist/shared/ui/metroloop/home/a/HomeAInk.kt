/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T59: style A's Custom ink rules (research/style-a-measurements.md section 11), pure. "--ik" is the big lettering and the
 * buttons, "--io" is the icon or text on it. [homeAInk] is the whole rule; HomeLook takes its From the cover colour from
 * [fromCoverInk] so the page and the settings row agree.
 */

package com.metrolist.shared.ui.metroloop.home.a

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.metrolist.shared.settings.HomeLettering
import com.metrolist.shared.ui.metroloop.home.AdjustedColor
import com.metrolist.shared.ui.metroloop.home.TEXT_CONTRAST
import com.metrolist.shared.ui.metroloop.home.moveUntilReadable
import com.metrolist.shared.ui.theme.contrastRatio
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

private val InkDark = Color(0xFF141416)
private val InkLight = Color.White

/** The lettering colour [ik], what is drawn on it [io], and whether [ik] had to move to read ([adjusted]). */
data class HomeAInk(
    val ik: Color,
    val io: Color,
    val adjusted: Boolean,
)

/** True when black-ish text reads at least as well as white on [background]: the "light" set of colours. */
fun homeABackgroundIsLight(background: Color): Boolean = contrastRatio(InkDark, background) >= contrastRatio(InkLight, background)

/**
 * The OKLab lightness the From the cover lettering takes: .42 on a light background over .6 luminance, .28 on a lighter
 * one that is darker than that, .8 on a very dark one (under .06) and .93 on a dark one.
 */
fun fromCoverLightness(background: Color): Float {
    val y = background.luminance()
    return if (homeABackgroundIsLight(background)) {
        if (y > 0.6f) 0.42f else 0.28f
    } else {
        if (y < 0.06f) 0.8f else 0.93f
    }
}

/**
 * The cover's hue at [fromCoverLightness], with chroma twice the cover's kept between .07 and .16, and then moved until
 * it reads 4.5:1 on [background] (the mockup does not, but big words must never vanish).
 */
fun fromCoverInk(
    cover: Color,
    background: Color,
): AdjustedColor {
    val lab = toOklab(cover)
    val chroma = sqrt(lab[1] * lab[1] + lab[2] * lab[2])
    val hue = atan2(lab[2], lab[1])
    val c = (chroma * 2f).coerceIn(0.07f, 0.16f)
    val picked = fromOklab(fromCoverLightness(background), c * cos(hue), c * sin(hue))
    return moveUntilReadable(picked, background, TEXT_CONTRAST)
}

/**
 * The ink for a Custom page on [background]. Plain is black on light and white on dark. Own is [own] moved 7% at a time
 * (up to 40 steps) towards black or white until it reads. From the cover is [fromCoverInk], with the icon on it white on
 * a light page and dark on a dark one.
 */
fun homeAInk(
    background: Color,
    lettering: HomeLettering,
    own: Color,
    cover: Color?,
): HomeAInk {
    val light = homeABackgroundIsLight(background)
    val plain = if (light) InkDark else InkLight
    return when (lettering) {
        HomeLettering.PLAIN -> {
            HomeAInk(plain, onInk(plain), false)
        }

        HomeLettering.OWN -> {
            val moved = moveUntilReadable(own, background, TEXT_CONTRAST)
            HomeAInk(moved.color, onInk(moved.color), moved.changed)
        }

        HomeLettering.FROM_COVER -> {
            val moved = cover?.let { fromCoverInk(it, background) } ?: AdjustedColor(plain, false)
            HomeAInk(moved.color, if (light) InkLight else InkDark, moved.changed)
        }
    }
}

private fun onInk(ik: Color): Color = if (contrastRatio(InkLight, ik) >= contrastRatio(InkDark, ik)) InkLight else InkDark

// sRGB <-> OKLab (Bjorn Ottosson's matrices), channels 0..1.
private fun toLinear(c: Float): Float = if (c <= 0.04045f) c / 12.92f else ((c + 0.055f) / 1.055f).pow(2.4f)

private fun fromLinear(c: Float): Float {
    val v = c.coerceIn(0f, 1f)
    return if (v <= 0.0031308f) v * 12.92f else 1.055f * v.pow(1f / 2.4f) - 0.055f
}

private fun cbrt(x: Float): Float = x.sign * abs(x).pow(1f / 3f)

private fun toOklab(color: Color): FloatArray {
    val r = toLinear(color.red)
    val g = toLinear(color.green)
    val b = toLinear(color.blue)
    val l = cbrt(0.4122214708f * r + 0.5363325363f * g + 0.0514459929f * b)
    val m = cbrt(0.2119034982f * r + 0.6806995451f * g + 0.1073969566f * b)
    val s = cbrt(0.0883024619f * r + 0.2817188376f * g + 0.6299787005f * b)
    return floatArrayOf(
        0.2104542553f * l + 0.7936177850f * m - 0.0040720468f * s,
        1.9779984951f * l - 2.4285922050f * m + 0.4505937099f * s,
        0.0259040371f * l + 0.7827717662f * m - 0.8086757660f * s,
    )
}

private fun fromOklab(
    lightness: Float,
    a: Float,
    b: Float,
): Color {
    val l = (lightness + 0.3963377774f * a + 0.2158037573f * b).let { it * it * it }
    val m = (lightness - 0.1055613458f * a - 0.0638541728f * b).let { it * it * it }
    val s = (lightness - 0.0894841775f * a - 1.2914855480f * b).let { it * it * it }
    return Color(
        fromLinear(4.0767416621f * l - 3.3077115913f * m + 0.2309699292f * s),
        fromLinear(-1.2684380046f * l + 2.6097574011f * m - 0.3413193965f * s),
        fromLinear(-0.0041960863f * l - 0.7034186147f * m + 1.7076147010f * s),
    )
}
