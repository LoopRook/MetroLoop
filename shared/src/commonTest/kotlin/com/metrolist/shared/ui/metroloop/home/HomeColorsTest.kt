/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T39: the colour arithmetic the home styles are built from, and the ready colours' promises.
 */

package com.metrolist.shared.ui.metroloop.home

import androidx.compose.ui.graphics.Color
import com.metrolist.shared.ui.theme.contrastRatio
import com.metrolist.shared.ui.theme.parseThemeSeedColor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HomeColorsTest {
    private fun hex(value: String): Color = Color(("ff${value.removePrefix("#")}").toLong(16))

    @Test
    fun mixesInSrgbLikeThePictures() = assertEquals(hex("#e7e7e8"), mixSrgb(hex("#c9cacb"), Color.White, 0.45f))

    @Test
    fun readableLetteringIsLeftAlone() =
        assertEquals(AdjustedColor(hex("#1c6b45"), false), moveUntilReadable(hex("#1c6b45"), hex("#f6efe2"), 4.5))

    @Test
    fun hardLetteringIsMovedAndSaysSo() {
        assertEquals(AdjustedColor(hex("#a74e18"), true), moveUntilReadable(hex("#b4541a"), hex("#f6efe2"), 4.5))
        assertEquals(AdjustedColor(hex("#ce736d"), true), moveUntilReadable(hex("#b3261e"), hex("#1d2433"), 4.5))
    }

    @Test
    fun accentsKeepAwayFromTheWall() {
        assertEquals(hex("#b59124"), moveUntilReadable(hex("#f2c230"), hex("#c9cacb"), 1.7).color)
        assertEquals(hex("#5c5c5e"), moveUntilReadable(hex("#141517"), hex("#2c3a55"), 1.7).color)
    }

    @Test
    fun midGreyStillGetsReadableText() {
        for (v in 0..255) {
            val bg = Color(v, v, v)
            assertTrue(contrastRatio(readableInk(bg, hex("#141416"), Color.White), bg) >= 4.5, "grey $v")
            assertTrue(contrastRatio(moveUntilReadable(hex("#b4541a"), bg, 4.5).color, bg) >= 4.5, "grey $v")
        }
    }

    @Test
    fun everyReadyColourPairIsReadable() {
        for (background in BACKGROUNDS_A) {
            assertTrue(contrastRatio(readableInk(background, hex("#141416"), Color.White), background) >= 4.5, "ink on $background")
            for (lettering in LETTERING_A) {
                assertTrue(
                    contrastRatio(moveUntilReadable(lettering, background, 4.5).color, background) >= 4.5,
                    "$lettering on $background",
                )
            }
        }
        for (wall in WALLS_B) {
            assertTrue(contrastRatio(readableInk(wall, hex("#141517"), hex("#f3f3f1")), wall) >= 4.5, "ink on $wall")
            for (accent in ACCENTS_B) {
                assertTrue(
                    contrastRatio(moveUntilReadable(accent, wall, 1.7).color, wall) >= 1.7,
                    "$accent on $wall",
                )
            }
        }
    }

    @Test
    fun colorAdjustmentReportsDarkerLighterAndNone() {
        assertEquals(ColorAdjustment.NONE, colorAdjustment(hex("#1c6b45"), hex("#f6efe2"), TEXT_CONTRAST))
        assertEquals(ColorAdjustment.DARKER, colorAdjustment(hex("#b4541a"), hex("#f6efe2"), TEXT_CONTRAST))
        assertEquals(ColorAdjustment.LIGHTER, colorAdjustment(hex("#b3261e"), hex("#1d2433"), TEXT_CONTRAST))
        assertEquals(ColorAdjustment.DARKER, colorAdjustment(hex("#f2c230"), hex("#c9cacb"), CONTROL_CONTRAST))
        assertEquals(ColorAdjustment.LIGHTER, colorAdjustment(hex("#141517"), hex("#2c3a55"), CONTROL_CONTRAST))
    }

    @Test
    fun readyColorsRoundTripThroughStoredRgbLongs() {
        for (color in BACKGROUNDS_A + LETTERING_A + WALLS_B + ACCENTS_B) {
            assertEquals(color, parseThemeSeedColor(colorToRgbLong(color)), "$color")
        }
    }
}
