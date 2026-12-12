/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T59: Custom colours in style A: the big lettering and the buttons never fall below 4.5:1 on the background (measurements
 * section 11).
 */

package com.metrolist.shared.ui.metroloop.home.a

import androidx.compose.ui.graphics.Color
import com.metrolist.shared.settings.HomeLettering
import com.metrolist.shared.ui.metroloop.home.BACKGROUNDS_A
import com.metrolist.shared.ui.metroloop.home.LETTERING_A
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

    @Test
    fun creamAndGreenStayUnchanged() {
        val ink = homeAInk(cream, HomeLettering.OWN, green, cover)
        assertEquals(green, ink.ik)
        assertFalse(ink.adjusted)
        // The icon on green is white.
        assertEquals(Color.White, ink.io)
    }

    @Test
    fun navyAndBlackAreMovedLighterUntilTheyRead() {
        val ink = homeAInk(navy, HomeLettering.OWN, black, cover)
        assertTrue(ink.adjusted)
        assertTrue(contrastRatio(ink.ik, navy) >= 4.5)
        assertTrue(ink.ik != black)
        // It moved towards white, so it is lighter than what was asked for.
        assertTrue(ink.ik.red > black.red)
    }

    @Test
    fun plainIsBlackOnLightAndWhiteOnDark() {
        assertEquals(black, homeAInk(cream, HomeLettering.PLAIN, green, cover).ik)
        assertEquals(Color.White, homeAInk(navy, HomeLettering.PLAIN, green, cover).ik)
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
        val ink = homeAInk(cream, HomeLettering.FROM_COVER, green, cover)
        assertTrue(contrastRatio(ink.ik, cream) >= 4.5)
        // A blue-grey cover gives a bluish ink: blue is the largest channel.
        assertTrue(ink.ik.blue > ink.ik.red)
        assertEquals(Color.White, ink.io)
        // On a dark background the icon on it is dark.
        assertEquals(black, homeAInk(navy, HomeLettering.FROM_COVER, green, cover).io)
    }

    @Test
    fun customInkAlwaysReads() {
        val covers = listOf(cover, Color(0xFFFFE066), Color(0xFF111111), Color(0xFFFFFFFF), Color(0xFFE4354A))
        val extra = listOf(Color(0xFF999999), Color(0xFF555555), Color(0xFF7F7F7F))
        for (background in BACKGROUNDS_A + extra) {
            for (own in LETTERING_A) {
                val ink = homeAInk(background, HomeLettering.OWN, own, cover)
                assertTrue(contrastRatio(ink.ik, background) >= 4.5, "own $own on $background")
            }
            assertTrue(contrastRatio(homeAInk(background, HomeLettering.PLAIN, green, cover).ik, background) >= 4.5, "plain on $background")
            for (c in covers) {
                val ink = homeAInk(background, HomeLettering.FROM_COVER, green, c)
                assertTrue(contrastRatio(ink.ik, background) >= 4.5, "cover $c on $background")
            }
        }
    }
}
