/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T59: Custom colours in style A: the big lettering and the buttons never fall below 4.5:1 on the background (measurements
 * section 11). Every check goes through resolveHomeLook, so it tests the colour the page draws (HomeLook.accent).
 */

package com.metrolist.shared.ui.metroloop.home.a

import androidx.compose.ui.graphics.Color
import com.metrolist.shared.settings.HomeLettering
import com.metrolist.shared.settings.HomeStyle
import com.metrolist.shared.settings.HomeThemeChoice
import com.metrolist.shared.ui.metroloop.home.BACKGROUNDS_A
import com.metrolist.shared.ui.metroloop.home.HomeLook
import com.metrolist.shared.ui.metroloop.home.HomeLookInput
import com.metrolist.shared.ui.metroloop.home.LETTERING_A
import com.metrolist.shared.ui.metroloop.home.resolveHomeLook
import com.metrolist.shared.ui.theme.contrastRatio
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HomeAInkTest {
    private val cream = Color(0xFFF6EFE2)
    private val navy = Color(0xFF1D2433)
    private val green = Color(0xFF1C6B45)
    private val black = Color(0xFF141416)
    private val cover = Color(0xFF5E6A7F)

    private fun look(
        background: Color,
        lettering: HomeLettering,
        own: Color = green,
        cover: Color? = this.cover,
    ): HomeLook =
        resolveHomeLook(
            HomeLookInput(
                style = HomeStyle.HOME_A,
                themeA = HomeThemeChoice.CUSTOM,
                backgroundA = background,
                letteringA = lettering,
                letteringColorA = own,
                cover = cover,
            ),
        )

    @Test
    fun creamAndGreenStayUnchanged() {
        val look = look(cream, HomeLettering.OWN)
        assertEquals(green, look.accent)
        assertFalse(look.adjusted)
        // The icon on green is white.
        assertEquals(Color.White, look.onAccent)
    }

    @Test
    fun navyAndBlackAreMovedLighterUntilTheyRead() {
        val look = look(navy, HomeLettering.OWN, own = black)
        assertTrue(look.adjusted)
        assertTrue(contrastRatio(look.accent, navy) >= 4.5)
        // It moved towards white, so it is lighter than what was asked for.
        assertTrue(look.accent.red > black.red)
    }

    @Test
    fun plainIsBlackOnLightAndWhiteOnDark() {
        assertEquals(black, look(cream, HomeLettering.PLAIN).accent)
        assertEquals(Color.White, look(navy, HomeLettering.PLAIN).accent)
    }

    @Test
    fun fromCoverLightnessPicksByTheBackground() {
        assertEquals(0.42f, fromCoverLightness(cream))
        assertEquals(0.42f, fromCoverLightness(Color.White))
        // Light enough for black text but not over 0.6 luminance.
        assertEquals(0.28f, fromCoverLightness(Color(0xFF999999)))
        assertEquals(0.8f, fromCoverLightness(navy))
        assertEquals(0.8f, fromCoverLightness(Color(0xFF0D0D0F)))
        // Dark but not very dark.
        assertEquals(0.93f, fromCoverLightness(Color(0xFF555555)))
    }

    @Test
    fun fromCoverTakesTheCoversHueAtThatLightness() {
        val look = look(cream, HomeLettering.FROM_COVER)
        assertTrue(contrastRatio(look.accent, cream) >= 4.5)
        // A blue-grey cover gives a bluish ink: blue is the largest channel.
        assertTrue(look.accent.blue > look.accent.red)
        assertEquals(Color.White, look.onAccent)
        // On a dark background the icon on it is dark.
        assertEquals(black, look(navy, HomeLettering.FROM_COVER).onAccent)
    }

    @Test
    fun customInkAlwaysReads() {
        val covers = listOf(cover, Color(0xFFFFE066), Color(0xFF111111), Color(0xFFFFFFFF), Color(0xFFE4354A), null)
        val extra = listOf(Color(0xFF999999), Color(0xFF555555), Color(0xFF7F7F7F))
        for (background in BACKGROUNDS_A + extra) {
            for (own in LETTERING_A) {
                val look = look(background, HomeLettering.OWN, own)
                assertTrue(contrastRatio(look.accent, background) >= 4.5, "own $own on $background")
            }
            assertTrue(contrastRatio(look(background, HomeLettering.PLAIN).accent, background) >= 4.5, "plain on $background")
            for (c in covers) {
                val look = look(background, HomeLettering.FROM_COVER, cover = c)
                assertTrue(contrastRatio(look.accent, background) >= 4.5, "cover $c on $background")
            }
        }
    }
}
