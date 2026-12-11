/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T39: a home look as a Material colour scheme, so Metrolist's own screens and menus draw in the style's colours.
 * Only screens that read the wrapped theme see this; the player keeps the app's theme.
 */

@file:Suppress("FunctionName")

package com.metrolist.shared.ui.metroloop.home

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.ProvidedValue
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import com.metrolist.shared.BuildConfig
import com.metrolist.shared.settings.HomeStyle
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.ui.theme.contrastRatio
import com.metrolist.shared.ui.theme.parseThemeSeedColor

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
    val primary = schemePrimary
    val onPrimary = readableInk(primary, SchemeDarkInk, SchemeLightInk)
    val primaryContainer = mixSrgb(primary, background, PRIMARY_CONTAINER_SHARE)
    val onPrimaryContainer = readableInk(primaryContainer, SchemeDarkInk, SchemeLightInk)
    val secondary = inkSoft
    val onSecondary = readableInk(secondary, SchemeDarkInk, SchemeLightInk)
    val containerHigh = mixSrgb(ink, background, CONTAINER_HIGH_SHARE)
    val containerHighest = mixSrgb(ink, background, CONTAINER_HIGHEST_SHARE)
    // A slider's empty track is this colour on a settings row; a mid-tone accent alone can land on the row's own colour.
    val secondaryContainer =
        walkTowards(mixSrgb(primary, background, SECONDARY_CONTAINER_SHARE), ink) {
            contrastRatio(it, containerHigh) >= TRACK_CONTRAST && contrastRatio(it, containerHighest) >= TRACK_CONTRAST
        }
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
        surfaceContainerHigh = containerHigh,
        surfaceContainerHighest = containerHighest,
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

/** The scheme's `primary`: the accent in Style A, the ink in Style B. */
internal val HomeLook.schemePrimary: Color
    get() = if (style == HomeStyle.HOME_A) accent else ink

/** What a slider's empty track needs against the row it sits on to be made out. */
private const val TRACK_CONTRAST = 1.15

internal const val PRIMARY_CONTAINER_SHARE = 0.20f
private const val SECONDARY_CONTAINER_SHARE = 0.22f
private const val OUTLINE_SHARE = 0.45f
private const val OUTLINE_VARIANT_SHARE = 0.18f
private const val SURFACE_VARIANT_SHARE = 0.10f
private const val CONTAINER_LOWEST_SHARE = 0.03f
private const val CONTAINER_LOW_SHARE = 0.05f
private const val CONTAINER_SHARE = 0.07f
private const val CONTAINER_HIGH_SHARE = 0.10f
internal const val CONTAINER_HIGHEST_SHARE = 0.13f
private const val SURFACE_DIM_SHARE = 0.08f
private const val SURFACE_BRIGHT_SHARE = 0.08f

/** The active home style's resolved look, or null when Metrolist is active (or inside the player). */
val LocalHomeLook: ProvidableCompositionLocal<HomeLook?> = compositionLocalOf { null }

/**
 * Resolves the active [HomeLook] from [Settings.shared], or returns null when Metrolist is active, on non-phone
 * layouts, or in release builds.
 */
@Composable
fun rememberHomeLook(
    uprightPhone: Boolean,
    cover: Color?,
    systemDark: Boolean = isSystemInDarkTheme(),
): HomeLook? {
    val settings = Settings.shared
    val style = activeHomeStyle(settings.metroLoopHomeStyle, BuildConfig.DEBUG, uprightPhone)
    if (style == HomeStyle.METROLIST) return null
    val input =
        HomeLookInput(
            style = style,
            themeA = settings.metroLoopHomeThemeA,
            themeB = settings.metroLoopHomeThemeB,
            backgroundA = parseThemeSeedColor(settings.metroLoopHomeBackgroundA),
            letteringA = settings.metroLoopHomeLetteringA,
            letteringColorA = parseThemeSeedColor(settings.metroLoopHomeLetteringColorA),
            wallB = parseThemeSeedColor(settings.metroLoopHomeWallB),
            accentB = parseThemeSeedColor(settings.metroLoopHomeAccentB),
            systemDark = systemDark,
            cover = cover,
        )
    return remember(input) { resolveHomeLook(input) }
}

/**
 * Provides [LocalHomeLook] and wraps [content] in a [MaterialTheme] carrying [look]'s mapped colour scheme, the app's
 * type sizes in the style's font (unless the user chose another font), and the current shapes. When [look] is null it
 * passes the existing theme values through at the same place in the tree so switching styles never resets screens.
 */
@Composable
fun HomeLookTheme(
    look: HomeLook?,
    content: @Composable () -> Unit,
) {
    val baseScheme = MaterialTheme.colorScheme
    val baseTypography = MaterialTheme.typography
    val baseShapes = MaterialTheme.shapes
    val settings = Settings.shared
    val keepAppFont =
        appUsesCustomFont(
            appFont = settings.appFont,
            androidActiveFontId = settings.androidActiveFontId,
            androidCustomFontFile = settings.androidCustomFontFile,
        )
    val styleFont = if (look != null && !keepAppFont) homeFontFamily() else null
    val colorScheme = remember(look, baseScheme) { look?.toColorScheme(baseScheme) ?: baseScheme }
    val typography = remember(baseTypography, styleFont) { styleFont?.let { baseTypography.withFontFamily(it) } ?: baseTypography }
    CompositionLocalProvider(LocalHomeLook provides look) {
        MaterialTheme(
            colorScheme = colorScheme,
            motionScheme = MaterialTheme.motionScheme,
            typography = typography,
            shapes = baseShapes,
            content = content,
        )
    }
}

/**
 * Convenience overload that combines an outer [CompositionLocalProvider] with [HomeLookTheme] so callers can wrap a
 * large scaffold without re-indenting upstream code.
 */
@Composable
fun HomeLookTheme(
    look: HomeLook?,
    vararg values: ProvidedValue<*>,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(*values) {
        HomeLookTheme(look = look, content = content)
    }
}

private fun Typography.withFontFamily(font: FontFamily): Typography =
    Typography(
        fontFamily = font,
        displayLarge = displayLarge.copy(fontFamily = font),
        displayMedium = displayMedium.copy(fontFamily = font),
        displaySmall = displaySmall.copy(fontFamily = font),
        headlineLarge = headlineLarge.copy(fontFamily = font),
        headlineMedium = headlineMedium.copy(fontFamily = font),
        headlineSmall = headlineSmall.copy(fontFamily = font),
        titleLarge = titleLarge.copy(fontFamily = font),
        titleMedium = titleMedium.copy(fontFamily = font),
        titleSmall = titleSmall.copy(fontFamily = font),
        bodyLarge = bodyLarge.copy(fontFamily = font),
        bodyMedium = bodyMedium.copy(fontFamily = font),
        bodySmall = bodySmall.copy(fontFamily = font),
        labelLarge = labelLarge.copy(fontFamily = font),
        labelMedium = labelMedium.copy(fontFamily = font),
        labelSmall = labelSmall.copy(fontFamily = font),
    )
