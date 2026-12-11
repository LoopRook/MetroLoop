/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T39: a home look as a Material colour scheme, so Metrolist's own screens and menus draw in the style's colours.
 * Only screens that read the wrapped theme see this; the player keeps the app's theme.
 */

package com.metrolist.shared.ui.metroloop.home

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.metrolist.shared.settings.HomeStyle

// The two inks the scheme's on-colours pick from. They match Style A's; on a coloured control the difference from
// Style B's near-white is invisible, and readableInk falls back to pure black or white where neither reaches 4.5.
private val SchemeDarkInk = Color(0xFF141416)
private val SchemeLightInk = Color(0xFFFFFFFF)

/**
 * Maps [this] look onto a complete Material colour scheme, overriding every role so nothing from [base] can vanish
 * when the app is dark and the page is light (or the reverse):
 * - the surface family steps from the page's own colour towards its ink, so text stays readable on every container;
 * - the panel is the inverse surface (the light card on a dark page, and the reverse);
 * - `onSurface` and `onBackground` are the ink, and `onSurfaceVariant` the soft ink;
 * - `primary` is the accent in Style A and the ink in Style B, so red means play and nothing else, with the containers
 *   mixed from `primary` into the page;
 * - outlines, secondary, tertiary, error, tint and fixed roles are all derived from the look and [isDark].
 */
fun HomeLook.toColorScheme(base: ColorScheme): ColorScheme {
    val baseline = if (isDark) darkColorScheme() else lightColorScheme()
    val primary = if (style == HomeStyle.HOME_A) accent else ink
    val onPrimary = readableInk(primary, SchemeDarkInk, SchemeLightInk)
    val primaryContainer = mixSrgb(primary, background, PRIMARY_CONTAINER_SHARE)
    val onPrimaryContainer = readableInk(primaryContainer, SchemeDarkInk, SchemeLightInk)
    val secondary = inkSoft
    val onSecondary = readableInk(secondary, SchemeDarkInk, SchemeLightInk)
    val secondaryContainer = mixSrgb(primary, background, SECONDARY_CONTAINER_SHARE)
    val onSecondaryContainer = readableInk(secondaryContainer, SchemeDarkInk, SchemeLightInk)
    val inverseOnSurface = readableInk(panel, SchemeDarkInk, SchemeLightInk)
    val inversePrimary = moveUntilReadable(primary, panel, TEXT_CONTRAST).color
    return base.copy(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        inversePrimary = inversePrimary,
        secondary = secondary,
        onSecondary = onSecondary,
        secondaryContainer = secondaryContainer,
        onSecondaryContainer = onSecondaryContainer,
        tertiary = inkSoft,
        onTertiary = onSecondary,
        tertiaryContainer = secondaryContainer,
        onTertiaryContainer = onSecondaryContainer,
        background = background,
        onBackground = ink,
        surface = background,
        onSurface = ink,
        surfaceVariant = mixSrgb(ink, background, SURFACE_VARIANT_SHARE),
        onSurfaceVariant = inkSoft,
        surfaceTint = primary,
        inverseSurface = panel,
        inverseOnSurface = inverseOnSurface,
        error = baseline.error,
        onError = baseline.onError,
        errorContainer = baseline.errorContainer,
        onErrorContainer = baseline.onErrorContainer,
        outline = mixSrgb(ink, background, OUTLINE_SHARE),
        outlineVariant = mixSrgb(ink, background, OUTLINE_VARIANT_SHARE),
        scrim = baseline.scrim,
        surfaceContainerLowest = mixSrgb(ink, background, CONTAINER_LOWEST_SHARE),
        surfaceContainerLow = mixSrgb(ink, background, CONTAINER_LOW_SHARE),
        surfaceContainer = mixSrgb(ink, background, CONTAINER_SHARE),
        surfaceContainerHigh = mixSrgb(ink, background, CONTAINER_HIGH_SHARE),
        surfaceContainerHighest = mixSrgb(ink, background, CONTAINER_HIGHEST_SHARE),
        surfaceDim = mixSrgb(Color.Black, background, SURFACE_DIM_SHARE),
        surfaceBright = mixSrgb(Color.White, background, SURFACE_BRIGHT_SHARE),
        primaryFixed = primaryContainer,
        primaryFixedDim = primaryContainer,
        onPrimaryFixed = onPrimaryContainer,
        onPrimaryFixedVariant = onPrimaryContainer,
        secondaryFixed = secondaryContainer,
        secondaryFixedDim = secondaryContainer,
        onSecondaryFixed = onSecondaryContainer,
        onSecondaryFixedVariant = onSecondaryContainer,
        tertiaryFixed = secondaryContainer,
        tertiaryFixedDim = secondaryContainer,
        onTertiaryFixed = onSecondaryContainer,
        onTertiaryFixedVariant = onSecondaryContainer,
    )
}

private const val PRIMARY_CONTAINER_SHARE = 0.20f
private const val SECONDARY_CONTAINER_SHARE = 0.14f
private const val OUTLINE_SHARE = 0.45f
private const val OUTLINE_VARIANT_SHARE = 0.18f
private const val SURFACE_VARIANT_SHARE = 0.10f
private const val CONTAINER_LOWEST_SHARE = 0.03f
private const val CONTAINER_LOW_SHARE = 0.05f
private const val CONTAINER_SHARE = 0.07f
private const val CONTAINER_HIGH_SHARE = 0.10f
private const val CONTAINER_HIGHEST_SHARE = 0.13f
private const val SURFACE_DIM_SHARE = 0.08f
private const val SURFACE_BRIGHT_SHARE = 0.08f
