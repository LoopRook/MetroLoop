/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T40: pure material colours and text contrast checks for the unified home bottom bar.
 */

package com.metrolist.shared.ui.metroloop.home.bar

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.unit.dp
import com.metrolist.shared.settings.HomeBarMaterial
import com.metrolist.shared.settings.HomeStyle
import com.metrolist.shared.settings.HomeThemeChoice
import com.metrolist.shared.ui.metroloop.home.BACKGROUNDS_A
import com.metrolist.shared.ui.metroloop.home.BADGE_CONTRAST
import com.metrolist.shared.ui.metroloop.home.HomeLook
import com.metrolist.shared.ui.metroloop.home.HomeLookInput
import com.metrolist.shared.ui.metroloop.home.WALLS_B
import com.metrolist.shared.ui.metroloop.home.mixSrgb
import com.metrolist.shared.ui.metroloop.home.resolveHomeLook
import com.metrolist.shared.ui.theme.contrastRatio
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class HomeBarMaterialTest {
    private fun hex(value: String): Color = Color(("ff${value.removePrefix("#")}").toLong(16))

    private val testCovers: List<Color> =
        listOf(
            Color.Black,
            Color.White,
            hex("#e4354a"),
            hex("#f2c230"),
            hex("#2462d6"),
        )

    private fun allLooks(cover: Color?): List<Pair<String, HomeLook>> =
        buildList {
            for (style in listOf(HomeStyle.HOME_A, HomeStyle.HOME_B)) {
                for (theme in HomeThemeChoice.entries) {
                    if (theme == HomeThemeChoice.CUSTOM) {
                        val samples =
                            if (style == HomeStyle.HOME_A) {
                                BACKGROUNDS_A + hex("#777777")
                            } else {
                                WALLS_B + hex("#777777")
                            }
                        for (customColor in samples) {
                            add(
                                "$style CUSTOM ${customColor.value.toString(16)}" to
                                    resolveHomeLook(
                                        HomeLookInput(
                                            style = style,
                                            themeA = HomeThemeChoice.CUSTOM,
                                            themeB = HomeThemeChoice.CUSTOM,
                                            backgroundA = customColor,
                                            wallB = customColor,
                                            cover = cover,
                                        ),
                                    ),
                            )
                        }
                    } else if (theme == HomeThemeChoice.SYSTEM) {
                        for (systemDark in listOf(false, true)) {
                            add(
                                "$style SYSTEM dark=$systemDark" to
                                    resolveHomeLook(
                                        HomeLookInput(
                                            style = style,
                                            themeA = HomeThemeChoice.SYSTEM,
                                            themeB = HomeThemeChoice.SYSTEM,
                                            systemDark = systemDark,
                                            cover = cover,
                                        ),
                                    ),
                            )
                        }
                    } else {
                        add(
                            "$style $theme" to
                                resolveHomeLook(
                                    HomeLookInput(
                                        style = style,
                                        themeA = theme,
                                        themeB = theme,
                                        cover = cover,
                                    ),
                                ),
                        )
                    }
                }
            }
        }

    @Test
    fun textIsReadableOnEveryMaterial() {
        for (cover in testCovers + null) {
            for ((tag, look) in allLooks(cover)) {
                for (material in HomeBarMaterial.entries) {
                    val paint = homeBarPaint(look, material, cover, liveBlur = false)
                    val surface = paint.base.compositeOver(look.background)
                    val label = "$tag $material cover=$cover"
                    assertTrue(contrastRatio(paint.ink, surface) >= 4.5, "$label ink")
                    assertTrue(contrastRatio(paint.inkSoft, surface) >= 3.0, "$label inkSoft")
                }
            }
        }
    }

    /** The pages a blurred bar can sit over, at their lightest and darkest and at one bright hue. */
    private val livePages: List<Color> = listOf(Color.White, Color.Black, hex("#e4354a"))

    @Test
    fun textIsReadableOverTheBlurredPage() {
        for (page in livePages) {
            for (cover in testCovers + null) {
                for ((tag, look) in allLooks(cover)) {
                    for (material in HomeBarMaterial.entries) {
                        val paint = homeBarPaint(look, material, cover, liveBlur = true)
                        val surface = paint.base.compositeOver(page)
                        val selected = homeBarActiveTabColor(look, paint, material)
                        val label = "$tag $material cover=$cover page=$page"
                        assertTrue(contrastRatio(paint.ink, surface) >= 4.5, "$label ink")
                        assertTrue(contrastRatio(paint.inkSoft, surface) >= 3.0, "$label inkSoft")
                        assertTrue(contrastRatio(selected, surface) >= 4.5, "$label selected")
                    }
                }
            }
        }
    }

    @Test
    fun theHeartShowsOnTheBlurredBar() {
        for (page in livePages) {
            for (cover in testCovers + null) {
                for ((tag, look) in allLooks(cover)) {
                    for (material in listOf(HomeBarMaterial.FROSTED, HomeBarMaterial.ACRYLIC)) {
                        val paint = homeBarPaint(look, material, cover, liveBlur = true)
                        val surface = paint.base.compositeOver(page)
                        assertTrue(
                            contrastRatio(paint.heart, surface) >= BADGE_CONTRAST,
                            "$tag $material cover=$cover page=$page on $surface",
                        )
                    }
                }
            }
        }
    }

    @Test
    fun micaTextReadsOnTheBlurredCover() {
        for ((tag, look) in allLooks(cover = null)) {
            val paint = homeBarPaint(look, HomeBarMaterial.MICA, cover = null, liveBlur = false)
            val veil = homeBarMicaVeil(look)
            val surfaces = listOf(veil.compositeOver(Color.White), veil.compositeOver(Color.Black))
            val selected = homeBarActiveTabColor(look, paint, HomeBarMaterial.MICA)
            for (surface in surfaces) {
                assertTrue(contrastRatio(paint.ink, surface) >= 4.5, "$tag ink on $surface")
                assertTrue(contrastRatio(paint.inkSoft, surface) >= 3.0, "$tag inkSoft on $surface")
                assertTrue(contrastRatio(selected, surface) >= 4.5, "$tag selected on $surface")
            }
        }
    }

    @Test
    fun micaAndSolidAreOpaque() {
        for (cover in testCovers + null) {
            for ((tag, look) in allLooks(cover)) {
                for (material in listOf(HomeBarMaterial.MICA, HomeBarMaterial.SOLID)) {
                    val paint = homeBarPaint(look, material, cover, liveBlur = false)
                    assertEquals(1f, paint.base.alpha, "$tag $material cover=$cover")
                    assertEquals(0.dp, paint.liveBlur, "$tag $material liveBlur")
                    assertEquals(1f, paint.saturation, "$tag $material saturation")
                }
            }
        }
    }

    @Test
    fun withoutLiveBlurFrostedAndAcrylicMatchSolid() {
        for (cover in testCovers + null) {
            for ((tag, look) in allLooks(cover)) {
                val solid = homeBarPaint(look, HomeBarMaterial.SOLID, cover, liveBlur = false)
                assertEquals(solid, homeBarPaint(look, HomeBarMaterial.FROSTED, cover, liveBlur = false), "$tag FROSTED")
                assertEquals(solid, homeBarPaint(look, HomeBarMaterial.ACRYLIC, cover, liveBlur = false), "$tag ACRYLIC")
            }
        }
    }

    @Test
    fun noCoverStillGivesABar() {
        val aLight = resolveHomeLook(HomeLookInput(HomeStyle.HOME_A, themeA = HomeThemeChoice.LIGHT))
        val aDark = resolveHomeLook(HomeLookInput(HomeStyle.HOME_A, themeA = HomeThemeChoice.DARK))
        val bLight = resolveHomeLook(HomeLookInput(HomeStyle.HOME_B, themeB = HomeThemeChoice.LIGHT))
        val bDark = resolveHomeLook(HomeLookInput(HomeStyle.HOME_B, themeB = HomeThemeChoice.DARK))

        assertEquals(hex("#efeff1"), homeBarPaint(aLight, HomeBarMaterial.SOLID, cover = null, liveBlur = false).base)
        assertEquals(hex("#17171b"), homeBarPaint(aDark, HomeBarMaterial.SOLID, cover = null, liveBlur = false).base)
        assertEquals(hex("#ececeb"), homeBarPaint(bLight, HomeBarMaterial.SOLID, cover = null, liveBlur = false).base)
        assertEquals(hex("#17171b"), homeBarPaint(bDark, HomeBarMaterial.SOLID, cover = null, liveBlur = false).base)

        val cover = hex("#2462d6")
        assertEquals(
            mixSrgb(cover, hex("#efeff1"), 0.15f),
            homeBarPaint(aLight, HomeBarMaterial.SOLID, cover = cover, liveBlur = false).base,
        )
        assertEquals(
            mixSrgb(cover, hex("#17171b"), 0.30f),
            homeBarPaint(aDark, HomeBarMaterial.SOLID, cover = cover, liveBlur = false).base,
        )
        assertEquals(
            mixSrgb(cover, hex("#ececeb"), 0.14f),
            homeBarPaint(bLight, HomeBarMaterial.SOLID, cover = cover, liveBlur = false).base,
        )
        assertEquals(
            mixSrgb(cover, hex("#17171b"), 0.30f),
            homeBarPaint(bDark, HomeBarMaterial.SOLID, cover = cover, liveBlur = false).base,
        )
    }

    @Test
    fun theHeartShowsOnEveryBar() {
        for (cover in testCovers + null) {
            for ((tag, look) in allLooks(cover)) {
                for (material in listOf(HomeBarMaterial.SOLID, HomeBarMaterial.MICA)) {
                    val paint = homeBarPaint(look, material, cover, liveBlur = false)
                    for (surface in homeBarTextSurfaces(look, material, paint.base)) {
                        assertTrue(contrastRatio(paint.heart, surface) >= BADGE_CONTRAST, "$tag $material cover=$cover on $surface")
                    }
                }
            }
        }
    }
}
