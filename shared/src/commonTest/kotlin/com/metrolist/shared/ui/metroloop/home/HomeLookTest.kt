/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T39: the values each home style resolves to, and the Material scheme built from them.
 */

package com.metrolist.shared.ui.metroloop.home

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.metrolist.shared.settings.FontOption
import com.metrolist.shared.settings.HomeLettering
import com.metrolist.shared.settings.HomeStyle
import com.metrolist.shared.settings.HomeThemeChoice
import com.metrolist.shared.ui.theme.contrastRatio
import com.metrolist.shared.ui.theme.isLegible
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HomeLookTest {
    private fun hex(value: String): Color = Color(("ff${value.removePrefix("#")}").toLong(16))

    private val base = lightColorScheme()

    private fun input(
        style: HomeStyle,
        themeA: HomeThemeChoice = HomeThemeChoice.LIGHT,
        themeB: HomeThemeChoice = HomeThemeChoice.LIGHT,
        backgroundA: Color = hex("#f6efe2"),
        letteringA: HomeLettering = HomeLettering.PLAIN,
        letteringColorA: Color = hex("#1c6b45"),
        wallB: Color = hex("#b9c8da"),
        accentB: Color = hex("#e4354a"),
        systemDark: Boolean = false,
        cover: Color? = null,
    ) = HomeLookInput(
        style = style,
        themeA = themeA,
        themeB = themeB,
        backgroundA = backgroundA,
        letteringA = letteringA,
        letteringColorA = letteringColorA,
        wallB = wallB,
        accentB = accentB,
        systemDark = systemDark,
        cover = cover,
    )

    @Test
    fun lightIsTheDefaultForBoth() {
        val styleA = resolveHomeLook(input(HomeStyle.HOME_A))
        val styleB = resolveHomeLook(input(HomeStyle.HOME_B))
        assertEquals(hex("#f3f3f5"), styleA.background)
        assertEquals(hex("#c9cacb"), styleB.background)
        assertFalse(styleA.isDark)
        assertFalse(styleB.isDark)
    }

    @Test
    fun systemFollowsThePhone() {
        for (style in listOf(HomeStyle.HOME_A, HomeStyle.HOME_B)) {
            for (systemDark in listOf(true, false)) {
                val chosen = if (systemDark) HomeThemeChoice.DARK else HomeThemeChoice.LIGHT
                val explicit = resolveHomeLook(input(style, themeA = chosen, themeB = chosen))
                val system =
                    resolveHomeLook(
                        input(style, themeA = HomeThemeChoice.SYSTEM, themeB = HomeThemeChoice.SYSTEM, systemDark = systemDark),
                    )
                assertEquals(explicit, system, "$style, systemDark $systemDark")
            }
        }
    }

    @Test
    fun fromCoverWithNothingPlayingUsesDark() {
        for (style in listOf(HomeStyle.HOME_A, HomeStyle.HOME_B)) {
            assertEquals(
                resolveHomeLook(input(style, themeA = HomeThemeChoice.DARK, themeB = HomeThemeChoice.DARK)),
                resolveHomeLook(input(style, themeA = HomeThemeChoice.FROM_COVER, themeB = HomeThemeChoice.FROM_COVER, cover = null)),
                "$style",
            )
        }
    }

    @Test
    fun brightCoversAreDarkenedUntilTextReads() {
        for (style in listOf(HomeStyle.HOME_A, HomeStyle.HOME_B)) {
            for (cover in listOf(hex("#ffffff"), hex("#f2ff00"), hex("#00ffd0"))) {
                val look =
                    resolveHomeLook(input(style, themeA = HomeThemeChoice.FROM_COVER, themeB = HomeThemeChoice.FROM_COVER, cover = cover))
                val page = if (style == HomeStyle.HOME_A) look.backgroundTop else look.background
                assertTrue(contrastRatio(look.ink, page) >= 4.5, "$style, cover $cover")
            }
        }
    }

    @Test
    fun customLightWallMakesItsOwnDepth() {
        val look = resolveHomeLook(input(HomeStyle.HOME_B, themeB = HomeThemeChoice.CUSTOM, wallB = hex("#b9c8da")))
        assertEquals(hex("#e0e6ee"), look.wallLight)
        assertEquals(hex("#a8b6c6"), look.floor)
        assertEquals(hex("#bdcbdc"), look.deep)
        assertEquals(hex("#141517"), look.ink)
    }

    @Test
    fun customDarkWallMakesItsOwnDepth() {
        val look = resolveHomeLook(input(HomeStyle.HOME_B, themeB = HomeThemeChoice.CUSTOM, wallB = hex("#2c3a55")))
        assertEquals(hex("#5a657a"), look.wallLight)
        assertEquals(hex("#232e44"), look.floor)
        assertEquals(hex("#28354e"), look.deep)
        assertEquals(hex("#f3f3f1"), look.ink)
    }

    @Test
    fun heartStaysRedUnlessTheWallHidesIt() {
        val blue =
            resolveHomeLook(
                input(HomeStyle.HOME_B, themeB = HomeThemeChoice.CUSTOM, wallB = hex("#b9c8da"), accentB = hex("#2462d6")),
            )
        assertEquals(hex("#e4354a"), blue.heart)
        val red =
            resolveHomeLook(
                input(HomeStyle.HOME_B, themeB = HomeThemeChoice.CUSTOM, wallB = hex("#e4354a"), accentB = hex("#2462d6")),
            )
        assertEquals(red.ink, red.heart)
    }

    @Test
    fun adjustedIsReported() {
        val look =
            resolveHomeLook(
                input(
                    HomeStyle.HOME_A,
                    themeA = HomeThemeChoice.CUSTOM,
                    backgroundA = hex("#f6efe2"),
                    letteringA = HomeLettering.OWN,
                    letteringColorA = hex("#b4541a"),
                ),
            )
        assertTrue(look.adjusted)
        assertEquals(hex("#a74e18"), look.accent)
    }

    @Test
    fun releaseBuildsAndWideScreensStayMetrolist() {
        assertEquals(HomeStyle.METROLIST, activeHomeStyle(HomeStyle.HOME_A, debugBuild = false, uprightPhone = true))
        assertEquals(HomeStyle.METROLIST, activeHomeStyle(HomeStyle.HOME_A, debugBuild = true, uprightPhone = false))
        assertEquals(HomeStyle.HOME_A, activeHomeStyle(HomeStyle.HOME_A, debugBuild = true, uprightPhone = true))
    }

    @Test
    fun schemeIsLegibleForEveryReadyColour() {
        for (background in BACKGROUNDS_A) {
            val look = resolveHomeLook(input(HomeStyle.HOME_A, themeA = HomeThemeChoice.CUSTOM, backgroundA = background))
            assertTrue(look.toColorScheme(base).isLegible(look.isDark), "style A on ${background.value.toString(16)}")
        }
        for (wall in WALLS_B) {
            val look = resolveHomeLook(input(HomeStyle.HOME_B, themeB = HomeThemeChoice.CUSTOM, wallB = wall))
            assertTrue(look.toColorScheme(base).isLegible(look.isDark), "style B on ${wall.value.toString(16)}")
        }
    }

    @Test
    fun redMeansPlayOnly() {
        val look = resolveHomeLook(input(HomeStyle.HOME_B))
        val scheme = look.toColorScheme(base)
        assertEquals(look.ink, scheme.primary)
        assertFalse(scheme.primary == look.accent)
    }

    @Test
    fun statusIconsFollowThePageUntilThePlayerOpens() {
        val light = resolveHomeLook(input(HomeStyle.HOME_A))
        assertTrue(pageIconsAreDark(light, appDark = true, playerOpen = false))
        assertFalse(pageIconsAreDark(light, appDark = true, playerOpen = true))
        assertFalse(pageIconsAreDark(null, appDark = true, playerOpen = false))
        assertFalse(pageIconsAreDark(null, appDark = true, playerOpen = true))
        assertTrue(pageIconsAreDark(null, appDark = false, playerOpen = false))
        assertTrue(pageIconsAreDark(null, appDark = false, playerOpen = true))
    }

    @Test
    fun fromCoverStyleBDarkensAllSurfacesForBrightCovers() {
        for (cover in listOf(hex("#ffffff"), hex("#f2ff00"), hex("#00ffd0"), hex("#808080"))) {
            val look = resolveHomeLook(input(HomeStyle.HOME_B, themeB = HomeThemeChoice.FROM_COVER, cover = cover))
            assertTrue(contrastRatio(look.ink, look.background) >= 4.5, "background, cover $cover")
            assertTrue(contrastRatio(look.ink, look.wallLight) >= 4.5, "wallLight, cover $cover")
            assertTrue(contrastRatio(look.ink, look.floor) >= 4.5, "floor, cover $cover")
            assertTrue(contrastRatio(look.ink, look.deep) >= 4.5, "deep, cover $cover")
        }
    }

    @Test
    fun customStyleBWallIsReadableAcrossEveryGrey() {
        for (v in 0..255) {
            val wall = Color(v, v, v)
            val look = resolveHomeLook(input(HomeStyle.HOME_B, themeB = HomeThemeChoice.CUSTOM, wallB = wall))
            assertTrue(contrastRatio(look.ink, look.background) >= 4.5, "grey $v background")
            assertTrue(contrastRatio(look.ink, look.wallLight) >= 4.5, "grey $v wallLight")
            assertTrue(contrastRatio(look.ink, look.floor) >= 4.5, "grey $v floor")
            assertTrue(contrastRatio(look.ink, look.deep) >= 4.5, "grey $v deep")
        }
    }

    @Test
    fun softInkReadsOverStyleATintedTop() {
        for (theme in listOf(HomeThemeChoice.LIGHT, HomeThemeChoice.FROM_COVER)) {
            for (cover in listOf(Color.Black, Color.White, hex("#e4354a"), hex("#2462d6"))) {
                val look = resolveHomeLook(input(HomeStyle.HOME_A, themeA = theme, cover = cover))
                assertTrue(contrastRatio(look.inkSoft, look.background) >= 4.5, "$theme, cover $cover background")
                assertTrue(contrastRatio(look.inkSoft, look.backgroundTop) >= 3.0, "$theme, cover $cover backgroundTop")
            }
        }
    }

    @Test
    fun schemeRolesDoNotLeakFromOppositeBase() {
        val cases =
            listOf(
                resolveHomeLook(input(HomeStyle.HOME_A, themeA = HomeThemeChoice.LIGHT)) to darkColorScheme(),
                resolveHomeLook(input(HomeStyle.HOME_B, themeB = HomeThemeChoice.LIGHT)) to darkColorScheme(),
                resolveHomeLook(input(HomeStyle.HOME_A, themeA = HomeThemeChoice.DARK)) to lightColorScheme(),
                resolveHomeLook(input(HomeStyle.HOME_B, themeB = HomeThemeChoice.DARK)) to lightColorScheme(),
            )
        for ((look, oppositeBase) in cases) {
            val scheme = look.toColorScheme(oppositeBase)
            val tag = "${look.style} dark=${look.isDark}"
            assertEquals(scheme.primary, scheme.surfaceTint, "$tag surfaceTint")
            assertEquals(look.inkSoft, scheme.tertiary, "$tag tertiary")
            assertTrue(contrastRatio(scheme.outline, scheme.surface) >= 1.7, "$tag outline")
            assertTrue(contrastRatio(scheme.error, scheme.surface) >= 3.0, "$tag error")
            assertTrue(contrastRatio(scheme.tertiary, scheme.surface) >= 3.0, "$tag tertiary on surface")
            assertTrue(contrastRatio(scheme.inversePrimary, scheme.inverseSurface) >= 4.5, "$tag inversePrimary")
            val onPairs =
                listOf(
                    "onPrimary" to (scheme.onPrimary to scheme.primary),
                    "onPrimaryContainer" to (scheme.onPrimaryContainer to scheme.primaryContainer),
                    "onSecondary" to (scheme.onSecondary to scheme.secondary),
                    "onSecondaryContainer" to (scheme.onSecondaryContainer to scheme.secondaryContainer),
                    "onTertiary" to (scheme.onTertiary to scheme.tertiary),
                    "onTertiaryContainer" to (scheme.onTertiaryContainer to scheme.tertiaryContainer),
                    "onBackground" to (scheme.onBackground to scheme.background),
                    "onSurface" to (scheme.onSurface to scheme.surface),
                    "onSurfaceVariant" to (scheme.onSurfaceVariant to scheme.surfaceVariant),
                    "inverseOnSurface" to (scheme.inverseOnSurface to scheme.inverseSurface),
                    "onError" to (scheme.onError to scheme.error),
                    "onErrorContainer" to (scheme.onErrorContainer to scheme.errorContainer),
                    "onPrimaryFixed" to (scheme.onPrimaryFixed to scheme.primaryFixed),
                    "onPrimaryFixedVariant" to (scheme.onPrimaryFixedVariant to scheme.primaryFixedDim),
                    "onSecondaryFixed" to (scheme.onSecondaryFixed to scheme.secondaryFixed),
                    "onSecondaryFixedVariant" to (scheme.onSecondaryFixedVariant to scheme.secondaryFixedDim),
                    "onTertiaryFixed" to (scheme.onTertiaryFixed to scheme.tertiaryFixed),
                    "onTertiaryFixedVariant" to (scheme.onTertiaryFixedVariant to scheme.tertiaryFixedDim),
                )
            for ((name, pair) in onPairs) {
                assertTrue(contrastRatio(pair.first, pair.second) >= 4.5, "$tag $name")
            }
        }
    }

    @Test
    fun appFontSettingWinsOverHomeFontWhenNotSystem() {
        assertFalse(appUsesCustomFont(FontOption.SYSTEM, androidActiveFontId = "", androidCustomFontFile = ""))
        assertFalse(appUsesCustomFont(FontOption.GOOGLE_SANS, androidActiveFontId = "SYSTEM", androidCustomFontFile = "custom.ttf"))
        assertTrue(appUsesCustomFont(FontOption.SYSTEM, androidActiveFontId = "google_sans", androidCustomFontFile = ""))
        assertTrue(appUsesCustomFont(FontOption.SYSTEM, androidActiveFontId = "CUSTOM", androidCustomFontFile = "custom.ttf"))
        assertTrue(appUsesCustomFont(FontOption.GOOGLE_SANS, androidActiveFontId = "", androidCustomFontFile = ""))
        assertTrue(appUsesCustomFont(FontOption.SYSTEM, androidActiveFontId = "", androidCustomFontFile = "custom.ttf"))
    }

    private fun everyLook(): List<HomeLook> =
        buildList {
            val walls = listOf("#f6efe2", "#b9c8da", "#1c6b45", "#808080", "#e4354a", "#ffffff", "#000000", "#2f3a52").map(::hex)
            for (theme in listOf(HomeThemeChoice.LIGHT, HomeThemeChoice.DARK)) {
                add(resolveHomeLook(input(HomeStyle.HOME_A, themeA = theme)))
                add(resolveHomeLook(input(HomeStyle.HOME_B, themeB = theme)))
            }
            for (wall in walls) {
                add(resolveHomeLook(input(HomeStyle.HOME_A, themeA = HomeThemeChoice.CUSTOM, backgroundA = wall)))
                add(resolveHomeLook(input(HomeStyle.HOME_B, themeB = HomeThemeChoice.CUSTOM, wallB = wall)))
                add(resolveHomeLook(input(HomeStyle.HOME_B, themeB = HomeThemeChoice.FROM_COVER, cover = wall)))
            }
            for (background in BACKGROUNDS_A + walls) {
                for (lettering in LETTERING_A) {
                    add(
                        resolveHomeLook(
                            input(
                                HomeStyle.HOME_A,
                                themeA = HomeThemeChoice.CUSTOM,
                                backgroundA = background,
                                letteringA = HomeLettering.OWN,
                                letteringColorA = lettering,
                            ),
                        ),
                    )
                }
            }
        }

    @Test
    fun songMarksReadOnThePageEveryCardAndTheCurrentSong() {
        for (look in everyLook()) {
            val scheme = look.toColorScheme(base)
            val surfaces =
                listOf(
                    scheme.surface,
                    scheme.surfaceContainerLow,
                    scheme.surfaceContainer,
                    scheme.surfaceContainerHigh,
                    scheme.surfaceContainerHighest,
                    scheme.primaryContainer,
                )
            for (surface in surfaces) {
                for (liked in listOf(true, false)) {
                    val ratio = contrastRatio(look.badgeTint(liked), surface)
                    assertTrue(ratio >= BADGE_CONTRAST, "${look.style} ${look.background} on $surface liked=$liked: $ratio")
                }
            }
        }
    }

    @Test
    fun aSliderTrackShowsOnTheRowItSitsOn() {
        for (look in everyLook()) {
            val scheme = look.toColorScheme(base)
            for (row in listOf(scheme.surfaceContainerHigh, scheme.surfaceContainerHighest)) {
                val ratio = contrastRatio(scheme.secondaryContainer, row)
                assertTrue(ratio >= 1.15, "${look.style} ${look.background} accent ${look.accent} on $row: $ratio")
            }
        }
    }
}
