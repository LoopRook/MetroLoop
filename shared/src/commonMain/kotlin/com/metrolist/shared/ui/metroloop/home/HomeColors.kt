/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T39: the colour arithmetic behind the home styles. Everything here is pure and mixes in sRGB, so the results match the
 * approved pictures: Compose's lerp(Color, Color) mixes in Oklab and gives different colours.
 */

package com.metrolist.shared.ui.metroloop.home

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.metrolist.shared.ui.theme.contrastRatio

/** Text contrast the styles promise (WCAG AA for normal text). */
internal const val TEXT_CONTRAST = 4.5

/** Control contrast: an accent has to stand away from the wall, not be readable as text on it. */
internal const val CONTROL_CONTRAST = 1.7

// Each step of a readability walk moves every channel 7% of the remaining way; 40 steps is what the pictures used.
private const val WALK_STEPS = 40
private const val WALK_SHARE = 0.07f

/** A colour a rule had to move so the owner's choice could be used, and whether it moved at all. */
data class AdjustedColor(
    val color: Color,
    val changed: Boolean,
)

/** Mixes two colours channel by channel in sRGB; [firstShare] is the share of [first] (0 gives [second], 1 gives [first]). */
fun mixSrgb(
    first: Color,
    second: Color,
    firstShare: Float,
): Color {
    val other = 1f - firstShare
    return Color(
        red = first.red * firstShare + second.red * other,
        green = first.green * firstShare + second.green * other,
        blue = first.blue * firstShare + second.blue * other,
        alpha = first.alpha * firstShare + second.alpha * other,
    )
}

/**
 * The text colour on [background]: whichever of the two style inks reads better, or pure black or white on the middle
 * greys where neither named ink reaches [TEXT_CONTRAST] (one of pure black and white always does).
 */
fun readableInk(
    background: Color,
    darkInk: Color,
    lightInk: Color,
): Color {
    val better = if (contrastRatio(darkInk, background) >= contrastRatio(lightInk, background)) darkInk else lightInk
    if (contrastRatio(better, background) >= TEXT_CONTRAST) return better
    return if (contrastRatio(Color.Black, background) >= contrastRatio(Color.White, background)) Color.Black else Color.White
}

/**
 * Moves [color] until it reaches [minContrast] against [background], saying whether it had to. The walk goes towards
 * pure black when black contrasts with the background at least as much as white does, else towards pure white: up to
 * [WALK_STEPS] steps, each moving every sRGB channel 7% of the remaining way. Channels are kept unrounded between steps
 * and rounded only to test and to return, so the result is the same colour the pictures were approved with.
 */
fun moveUntilReadable(
    color: Color,
    background: Color,
    minContrast: Double,
): AdjustedColor {
    if (contrastRatio(color, background) >= minContrast) return AdjustedColor(color, false)
    val end = if (contrastRatio(Color.Black, background) >= contrastRatio(Color.White, background)) 0f else 1f
    var red = color.red
    var green = color.green
    var blue = color.blue
    repeat(WALK_STEPS) {
        red += (end - red) * WALK_SHARE
        green += (end - green) * WALK_SHARE
        blue += (end - blue) * WALK_SHARE
        val moved = Color(red, green, blue, color.alpha)
        if (contrastRatio(moved, background) >= minContrast) return AdjustedColor(moved, true)
    }
    return AdjustedColor(Color(end, end, end, color.alpha), true)
}

/**
 * Walks [color] towards [target] in up to [WALK_STEPS] steps of [WALK_SHARE] per sRGB channel until [satisfied] holds,
 * keeping unrounded channels between steps and rounding only to test and return.
 */
internal fun walkTowards(
    color: Color,
    target: Color,
    satisfied: (Color) -> Boolean,
): Color {
    if (satisfied(color)) return color
    var red = color.red
    var green = color.green
    var blue = color.blue
    repeat(WALK_STEPS) {
        red += (target.red - red) * WALK_SHARE
        green += (target.green - green) * WALK_SHARE
        blue += (target.blue - blue) * WALK_SHARE
        val moved = Color(red, green, blue, color.alpha)
        if (satisfied(moved)) return moved
    }
    return Color(target.red, target.green, target.blue, color.alpha)
}

/**
 * Darkens [color] until [ink] reaches [minContrast] on it, for a page whose top tint is a cover: the walk is the one
 * [moveUntilReadable] uses, always towards black, and it tests [ink] against the moving colour.
 */
fun darkenUntilReadable(
    color: Color,
    ink: Color,
    minContrast: Double,
): Color = walkTowards(color, Color.Black) { contrastRatio(ink, it) >= minContrast }

/**
 * Style A's backgrounds, in the order the settings row lists them: light grey, white, cream, sage, pale blue, pale pink,
 * navy, forest, near black.
 */
val BACKGROUNDS_A: List<Color> =
    listOf(
        Color(0xFFF3F3F5),
        Color(0xFFFFFFFF),
        Color(0xFFF6EFE2),
        Color(0xFFDFE8DC),
        Color(0xFFDBE4F2),
        Color(0xFFF3DCDC),
        Color(0xFF1D2433),
        Color(0xFF20281F),
        Color(0xFF0D0D0F),
    )

/** Style A's lettering colours, in the order the settings row lists them: black, red, blue, green, purple, orange, white. */
val LETTERING_A: List<Color> =
    listOf(
        Color(0xFF141416),
        Color(0xFFB3261E),
        Color(0xFF1F4AA8),
        Color(0xFF1C6B45),
        Color(0xFF6A35B0),
        Color(0xFFB4541A),
        Color(0xFFFFFFFF),
    )

/** Style B's walls, in the order the settings row lists them: grey, sand, sage, blue, rose, lilac, navy, forest, wine, charcoal. */
val WALLS_B: List<Color> =
    listOf(
        Color(0xFFC9CACB),
        Color(0xFFD6CFC2),
        Color(0xFFBFCABB),
        Color(0xFFB9C8DA),
        Color(0xFFDCC0C0),
        Color(0xFFC6BFD8),
        Color(0xFF2C3A55),
        Color(0xFF2C4036),
        Color(0xFF4A2C33),
        Color(0xFF3A3B3F),
    )

/** Style B's accents, in the order the settings row lists them: red, orange, yellow, green, blue, purple, black, white. */
val ACCENTS_B: List<Color> =
    listOf(
        Color(0xFFE4354A),
        Color(0xFFF07A1F),
        Color(0xFFF2C230),
        Color(0xFF1F8A56),
        Color(0xFF2462D6),
        Color(0xFF7A3FD0),
        Color(0xFF141517),
        Color(0xFFF7F6F4),
    )

/** The accent Style B shares: the red heart and the red accent both start here. */
internal val StyleBRed: Color = Color(0xFFE4354A)

/** Which way [moveUntilReadable] had to push a chosen colour, if at all. */
internal enum class ColorAdjustment {
    NONE,
    DARKER,
    LIGHTER,
}

/** Reports whether [chosen] had to move darker or lighter to reach [minContrast] on [background]. */
internal fun colorAdjustment(
    chosen: Color,
    background: Color,
    minContrast: Double,
): ColorAdjustment {
    val moved = moveUntilReadable(chosen, background, minContrast)
    if (!moved.changed) return ColorAdjustment.NONE
    return if (moved.color.luminance() < chosen.luminance()) ColorAdjustment.DARKER else ColorAdjustment.LIGHTER
}

/** Encodes an opaque colour as the 24-bit RGB [Long] format stored in `selectedThemeColor` and the home colour keys. */
internal fun colorToRgbLong(color: Color): Long = (color.toArgb() and 0xFFFFFF).toLong()
