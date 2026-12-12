/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T39: one resolved home look. Pure: settings plus a cover colour in, every colour the hidden styles draw with out.
 * The values are the approved round 15 ones; the arithmetic they are built from is in HomeColors.kt.
 */

package com.metrolist.shared.ui.metroloop.home

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.metrolist.shared.settings.HomeLettering
import com.metrolist.shared.settings.HomeStyle
import com.metrolist.shared.settings.HomeThemeChoice
import com.metrolist.shared.ui.metroloop.home.a.fromCoverInk
import com.metrolist.shared.ui.theme.contrastRatio

/** Style A's two inks. */
private val InkA = Color(0xFF141416)
private val InkALight = Color(0xFFFFFFFF)

/** Style B's two inks. */
private val InkB = Color(0xFF141517)
private val InkBLight = Color(0xFFF3F3F1)

// Style A, from round 15.
private val PageLightA = Color(0xFFF3F3F5)
private val TintLightA = Color(0xFFF6F6F8)
private val PageDarkA = Color(0xFF0D0D0F)
private val TintDarkA = Color(0xFF2A2B30)
private val PanelLightA = Color(0xFFFFFFFF)
private val PanelDarkA = Color(0xFF1C1C20)

// Style B, from round 15.
private val WallLightB = Color(0xFFC9CACB)
private val WallLightHiB = Color(0xFFE9EAEA)
private val FloorLightB = Color(0xFFB4B5B7)
private val DeepLightB = Color(0xFFD3D4D5)
private val PanelLightB = Color(0xFFF5F5F3)
private val PanelLightDarkB = Color(0xFF33353A)
private val WallDarkB = Color(0xFF3A3B3F)
private val WallDarkHiB = Color(0xFF54565B)
private val FloorDarkB = Color(0xFF2A2B2E)
private val DeepDarkB = Color(0xFF1D1E20)
private val PanelDarkB = Color(0xFFE6E6E4)
private val PanelDarkDarkB = Color(0xFF2B2C30)

// Style B's "From cover" mixes, all over the cover.
private val CoverWallB = Color(0xFF2B2C30)
private val CoverWallHiB = Color(0xFF85878C)
private val CoverFloorB = Color(0xFF1C1D20)
private val CoverDeepB = Color(0xFF17181A)

/** The look of one home style, everything the pages, menus and the bar draw with. All colours are opaque. */
data class HomeLook(
    val style: HomeStyle,
    val isDark: Boolean,
    val background: Color,
    /** The tint at the top of the page; equals [background] when there is none. */
    val backgroundTop: Color,
    /** Style B only; equal to [background] in Style A. */
    val wallLight: Color,
    val floor: Color,
    val deep: Color,
    val ink: Color,
    val inkSoft: Color,
    val panel: Color,
    val panelDark: Color,
    val accent: Color,
    val onAccent: Color,
    val heart: Color,
    /** True when a colour the owner chose had to be moved to be readable. */
    val adjusted: Boolean,
    /** True when the resolved look came from the Custom theme choice (used by custom bar material rules). */
    val isCustom: Boolean = false,
)

/** Everything [resolveHomeLook] reads: the stored settings of one style, the phone, and the current cover. */
data class HomeLookInput(
    val style: HomeStyle,
    val themeA: HomeThemeChoice = HomeThemeChoice.LIGHT,
    val themeB: HomeThemeChoice = HomeThemeChoice.LIGHT,
    val backgroundA: Color = Color(0xFFF6EFE2),
    val letteringA: HomeLettering = HomeLettering.PLAIN,
    val letteringColorA: Color = Color(0xFF1C6B45),
    val wallB: Color = Color(0xFFB9C8DA),
    val accentB: Color = Color(0xFFE4354A),
    val systemDark: Boolean = false,
    val cover: Color? = null,
)

/**
 * The style that is actually drawn: a stored style only counts in a debug build, on an upright phone. Everything else
 * is Metrolist, so release builds and tablets, TVs, cars and landscape are untouched.
 */
fun activeHomeStyle(
    stored: HomeStyle,
    debugBuild: Boolean,
    uprightPhone: Boolean,
): HomeStyle = if (debugBuild && uprightPhone) stored else HomeStyle.METROLIST

/**
 * Resolves one style's colours. Pure: the same input always gives the same look. Metrolist never reads the result; it
 * resolves Style A's light page so callers stay total.
 */
fun resolveHomeLook(input: HomeLookInput): HomeLook =
    when (input.style) {
        HomeStyle.HOME_B -> resolveStyleB(input)
        HomeStyle.METROLIST, HomeStyle.HOME_A -> resolveStyleA(input)
    }

/** The theme after SYSTEM and an absent cover are settled. */
private fun effectiveTheme(
    choice: HomeThemeChoice,
    systemDark: Boolean,
    cover: Color?,
): HomeThemeChoice =
    when (choice) {
        HomeThemeChoice.SYSTEM -> if (systemDark) HomeThemeChoice.DARK else HomeThemeChoice.LIGHT
        HomeThemeChoice.FROM_COVER -> if (cover == null) HomeThemeChoice.DARK else HomeThemeChoice.FROM_COVER
        else -> choice
    }

private fun resolveStyleA(input: HomeLookInput): HomeLook {
    val theme = effectiveTheme(input.themeA, input.systemDark, input.cover)
    val background =
        when (theme) {
            HomeThemeChoice.LIGHT -> PageLightA
            HomeThemeChoice.CUSTOM -> input.backgroundA
            else -> PageDarkA
        }
    val ink =
        when (theme) {
            HomeThemeChoice.CUSTOM -> readableInk(background, InkA, InkALight)
            HomeThemeChoice.LIGHT -> InkA
            else -> InkALight
        }
    val isDark = ink.luminance() > background.luminance()
    // A bright cover would swallow white text; the pictures show the tint darkened until it does not.
    val darkenedTop = darkenUntilReadable(input.cover ?: TintDarkA, InkALight, TEXT_CONTRAST)
    val backgroundTop =
        when (theme) {
            HomeThemeChoice.LIGHT -> input.cover?.let { mixSrgb(it, TintLightA, COVER_SHARE_TOP_A) } ?: TintLightA
            HomeThemeChoice.FROM_COVER -> darkenedTop
            HomeThemeChoice.CUSTOM -> background
            else -> TintDarkA
        }
    val accent =
        when (theme) {
            HomeThemeChoice.CUSTOM -> letteringAccentA(input, background, ink)
            else -> AdjustedColor(ink, false)
        }
    val panel = if (isDark) PanelDarkA else PanelLightA
    return HomeLook(
        style = HomeStyle.HOME_A,
        isDark = isDark,
        background = background,
        backgroundTop = backgroundTop,
        wallLight = background,
        floor = background,
        deep = background,
        ink = ink,
        inkSoft = softInk(ink, background, backgroundTop),
        panel = panel,
        panelDark = PanelDarkA,
        accent = accent.color,
        onAccent = readableInk(accent.color, InkA, InkALight),
        heart = heartOn(background, ink),
        adjusted = theme == HomeThemeChoice.CUSTOM && accent.changed,
        isCustom = theme == HomeThemeChoice.CUSTOM,
    )
}

/** Style A's Custom accent: the ink, the cover through the readability walk, or the colour the owner picked. */
private fun letteringAccentA(
    input: HomeLookInput,
    background: Color,
    ink: Color,
): AdjustedColor =
    when (input.letteringA) {
        HomeLettering.PLAIN -> {
            AdjustedColor(ink, false)
        }

        // MetroLoop: T59 the mockup's OKLab rule, moved until it reads
        HomeLettering.FROM_COVER -> {
            input.cover?.let { fromCoverInk(it, background) } ?: AdjustedColor(ink, false)
        }

        HomeLettering.OWN -> {
            moveUntilReadable(input.letteringColorA, background, TEXT_CONTRAST)
        }
    }

private fun resolveStyleB(input: HomeLookInput): HomeLook {
    val theme = effectiveTheme(input.themeB, input.systemDark, input.cover)
    val room = styleBRoom(theme, input)
    val ink = readableInk(room.wall, InkB, InkBLight)
    val isDark = ink.luminance() > room.wall.luminance()
    val chosen =
        when (theme) {
            HomeThemeChoice.CUSTOM -> input.accentB
            else -> StyleBRed
        }
    // An accent only has to stand away from the wall, not be text on it; the pictures kept it at 1.7:1.
    val accent = moveUntilReadable(chosen, room.wall, CONTROL_CONTRAST)
    return HomeLook(
        style = HomeStyle.HOME_B,
        isDark = isDark,
        background = room.wall,
        backgroundTop = room.wall,
        wallLight = room.wallLight,
        floor = room.floor,
        deep = room.deep,
        ink = ink,
        inkSoft = softInk(ink, room.wall),
        panel = room.panel,
        panelDark = room.panelDark,
        accent = accent.color,
        onAccent = if (contrastRatio(Color.White, accent.color) >= WHITE_ON_ACCENT_CONTRAST) Color.White else InkB,
        heart = heartOn(room.wall, ink),
        adjusted = theme == HomeThemeChoice.CUSTOM && accent.changed,
        isCustom = theme == HomeThemeChoice.CUSTOM,
    )
}

/** Style B's wall, light, floor, deep, panel and dark panel: one of the four rows of the round 15 table. */
private class Room(
    val wall: Color,
    val wallLight: Color,
    val floor: Color,
    val deep: Color,
    val panel: Color,
    val panelDark: Color,
)

private fun styleBRoom(
    theme: HomeThemeChoice,
    input: HomeLookInput,
): Room =
    when (theme) {
        HomeThemeChoice.LIGHT -> Room(WallLightB, WallLightHiB, FloorLightB, DeepLightB, PanelLightB, PanelLightDarkB)
        HomeThemeChoice.DARK -> Room(WallDarkB, WallDarkHiB, FloorDarkB, DeepDarkB, PanelDarkB, PanelDarkDarkB)
        HomeThemeChoice.FROM_COVER -> fromCoverRoom(input.cover ?: WallDarkB)
        HomeThemeChoice.CUSTOM -> customRoom(input.wallB)
        HomeThemeChoice.SYSTEM -> Room(WallLightB, WallLightHiB, FloorLightB, DeepLightB, PanelLightB, PanelLightDarkB)
    }

private fun fromCoverRoom(cover: Color): Room {
    // Darken the cover itself so wall, wallLight, floor and deep all keep light ink readable on bright covers.
    val safeCover =
        walkTowards(cover, Color.Black) { candidate ->
            contrastRatio(InkBLight, mixSrgb(candidate, CoverWallB, COVER_WALL_B)) >= TEXT_CONTRAST &&
                contrastRatio(InkBLight, mixSrgb(candidate, CoverWallHiB, COVER_WALL_HI_B)) >= TEXT_CONTRAST
        }
    return Room(
        wall = mixSrgb(safeCover, CoverWallB, COVER_WALL_B),
        wallLight = mixSrgb(safeCover, CoverWallHiB, COVER_WALL_HI_B),
        floor = mixSrgb(safeCover, CoverFloorB, COVER_FLOOR_B),
        deep = mixSrgb(safeCover, CoverDeepB, COVER_DEEP_B),
        panel = PanelDarkB,
        panelDark = PanelDarkDarkB,
    )
}

/** A wall the owner picked gets its own depth, choosing the row from the resolved ink and keeping every layer readable. */
private fun customRoom(wall: Color): Room {
    val ink = readableInk(wall, InkB, InkBLight)
    val darkWall = ink.luminance() > wall.luminance()
    val awayFromInk = if (darkWall) Color.Black else Color.White

    fun readable(surface: Color): Color = walkTowards(surface, awayFromInk) { contrastRatio(ink, it) >= TEXT_CONTRAST }
    return if (!darkWall) {
        Room(
            wall = wall,
            wallLight = readable(mixSrgb(wall, Color.White, CUSTOM_LIGHT_WALL_HI)),
            floor = readable(mixSrgb(wall, Color.Black, CUSTOM_LIGHT_WALL_FLOOR)),
            deep = readable(mixSrgb(wall, Color.White, CUSTOM_LIGHT_WALL_DEEP)),
            panel = PanelLightB,
            panelDark = PanelLightDarkB,
        )
    } else {
        Room(
            wall = wall,
            wallLight = readable(mixSrgb(wall, Color.White, CUSTOM_DARK_WALL_HI)),
            floor = readable(mixSrgb(wall, Color.Black, CUSTOM_DARK_WALL_FLOOR)),
            deep = readable(mixSrgb(wall, Color.Black, CUSTOM_DARK_WALL_DEEP)),
            panel = PanelDarkB,
            panelDark = PanelDarkDarkB,
        )
    }
}

/** The soft ink: 72% of the ink over the background, moved until it reads on [background] and reaches 3:1 on [backgroundTop]. */
internal fun softInk(
    ink: Color,
    background: Color,
    backgroundTop: Color = background,
): Color {
    val onBackground = moveUntilReadable(mixSrgb(ink, background, SOFT_INK_SHARE), background, TEXT_CONTRAST).color
    return walkTowards(onBackground, ink) {
        contrastRatio(it, background) >= TEXT_CONTRAST &&
            contrastRatio(it, backgroundTop) >= SOFT_INK_TOP_CONTRAST
    }
}

/** The heart stays the style's red unless the page hides it, in which case it takes the ink. */
private fun heartOn(
    background: Color,
    ink: Color,
): Color = if (contrastRatio(StyleBRed, background) >= CONTROL_CONTRAST) StyleBRed else ink

/**
 * Whether the phone's status and navigation icons are dark over the page. While no style is on, or while the player is
 * open, they follow the app's own theme as they always did.
 */
fun pageIconsAreDark(
    look: HomeLook?,
    appDark: Boolean,
    playerOpen: Boolean,
): Boolean {
    if (look == null || playerOpen) return !appDark
    return !look.isDark
}

private const val COVER_SHARE_TOP_A = 0.40f
private const val COVER_WALL_B = 0.62f
private const val COVER_WALL_HI_B = 0.70f
private const val COVER_FLOOR_B = 0.34f
private const val COVER_DEEP_B = 0.22f
private const val CUSTOM_LIGHT_WALL_HI = 0.45f
private const val CUSTOM_LIGHT_WALL_FLOOR = 0.91f
private const val CUSTOM_LIGHT_WALL_DEEP = 0.94f
private const val CUSTOM_DARK_WALL_HI = 0.78f
private const val CUSTOM_DARK_WALL_FLOOR = 0.80f
private const val CUSTOM_DARK_WALL_DEEP = 0.92f
private const val SOFT_INK_SHARE = 0.72f
private const val SOFT_INK_TOP_CONTRAST = 3.0
private const val WHITE_ON_ACCENT_CONTRAST = 3.0
