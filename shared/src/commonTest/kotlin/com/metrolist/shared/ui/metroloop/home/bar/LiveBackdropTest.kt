/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T41: when the live backdrop is on, and the blur and saturation Frosted and Acrylic get from it.
 */

package com.metrolist.shared.ui.metroloop.home.bar

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.metrolist.shared.settings.HomeBarMaterial
import com.metrolist.shared.settings.HomeStyle
import com.metrolist.shared.settings.HomeThemeChoice
import com.metrolist.shared.ui.metroloop.home.HomeLookInput
import com.metrolist.shared.ui.metroloop.home.resolveHomeLook
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LiveBackdropTest {
    private val looks =
        listOf(
            resolveHomeLook(HomeLookInput(HomeStyle.HOME_A, themeA = HomeThemeChoice.LIGHT)),
            resolveHomeLook(HomeLookInput(HomeStyle.HOME_A, themeA = HomeThemeChoice.DARK)),
            resolveHomeLook(HomeLookInput(HomeStyle.HOME_B, themeB = HomeThemeChoice.LIGHT)),
            resolveHomeLook(HomeLookInput(HomeStyle.HOME_B, themeB = HomeThemeChoice.DARK)),
            resolveHomeLook(HomeLookInput(HomeStyle.HOME_A, themeA = HomeThemeChoice.FROM_COVER, cover = Color(0xFFE4354A))),
        )

    private fun assertBlur(
        paint: HomeBarPaint,
        radius: Dp,
        saturation: Float,
        tag: String,
    ) {
        assertEquals(radius, paint.liveBlur, "$tag radius")
        assertEquals(saturation, paint.saturation, "$tag saturation")
    }

    @Test
    fun backdropIsOnForFrostedAndAcrylicOnly() {
        var checked = 0
        for (material in HomeBarMaterial.entries) {
            for (blurSupported in listOf(false, true)) {
                for (barVisible in listOf(false, true)) {
                    for (playerOpen in listOf(false, true)) {
                        val expected =
                            (material == HomeBarMaterial.FROSTED || material == HomeBarMaterial.ACRYLIC) &&
                                blurSupported &&
                                barVisible &&
                                !playerOpen
                        assertEquals(
                            expected,
                            backdropActive(material, blurSupported, barVisible, playerOpen),
                            "$material supported=$blurSupported visible=$barVisible open=$playerOpen",
                        )
                        checked++
                    }
                }
            }
        }
        assertEquals(32, checked)
    }

    @Test
    fun liveBlurGivesThePicturesBlurAndSaturation() {
        for (look in looks) {
            assertBlur(
                homeBarPaint(look, HomeBarMaterial.FROSTED, cover = null, liveBlur = true),
                26.dp,
                1.5f,
                "$look frosted",
            )
            assertBlur(
                homeBarPaint(look, HomeBarMaterial.ACRYLIC, cover = null, liveBlur = true),
                44.dp,
                1.7f,
                "$look acrylic",
            )
        }
    }

    @Test
    fun micaAndSolidDoNotBlurThePage() {
        for (look in looks) {
            for (material in listOf(HomeBarMaterial.MICA, HomeBarMaterial.SOLID)) {
                assertBlur(homeBarPaint(look, material, cover = null, liveBlur = true), 0.dp, 1f, "$look $material")
            }
        }
    }

    @Test
    fun withoutBlurSupportFrostedAndAcrylicStaySolid() {
        val look = looks.first()
        val solid = homeBarPaint(look, HomeBarMaterial.SOLID, cover = null, liveBlur = false)
        assertEquals(solid, homeBarPaint(look, HomeBarMaterial.FROSTED, cover = null, liveBlur = false))
        assertEquals(solid, homeBarPaint(look, HomeBarMaterial.ACRYLIC, cover = null, liveBlur = false))
        assertFalse(backdropActive(HomeBarMaterial.FROSTED, blurSupported = false, barVisible = true, playerOpen = false))
        assertTrue(backdropActive(HomeBarMaterial.ACRYLIC, blurSupported = true, barVisible = true, playerOpen = false))
    }

    @Test
    fun theCopyCoversTheBarAndTheBlursReach() {
        val bar = Size(1016f, 368f)
        for (scale in listOf(1f, 0.25f)) {
            val copy = backdropCopy(bar, barOrigin = Offset(32f, 1850f), pageOrigin = Offset(0f, 100f), margin = 100f, scale = scale)
            // Smaller scale, smaller recording.
            assertEquals(IntSize((1216 * scale).toInt(), (568 * scale).toInt()), copy.size)
            // The page point under the bar's corner lands one margin in from the copy's corner.
            assertEquals(Offset(100f, 100f), Offset(32f, 1750f) + copy.pageOffset)
        }
    }
}
