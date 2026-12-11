/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T39: the values each home style resolves to, and the Material scheme built from them.
 */

package com.metrolist.shared.ui.metroloop.home

import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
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
}
