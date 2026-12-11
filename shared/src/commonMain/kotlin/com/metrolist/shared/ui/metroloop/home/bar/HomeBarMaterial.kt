/*
 * MetroLoop (Metrolist fork), GPL-3.0.
 * T40: pure material colours for the unified home bottom bar, matching the `.bar0` rules in round 15's pictures
 * (`home15-a.html` and `home15-b.html`). Note the mockup class names: `.mica` is Solid, `.wsh`/`.wash` is Mica.
 */

package com.metrolist.shared.ui.metroloop.home.bar

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.metrolist.shared.settings.HomeBarMaterial
import com.metrolist.shared.settings.HomeStyle
import com.metrolist.shared.ui.metroloop.home.BADGE_CONTRAST
import com.metrolist.shared.ui.metroloop.home.HomeLook
import com.metrolist.shared.ui.metroloop.home.TEXT_CONTRAST
import com.metrolist.shared.ui.metroloop.home.mixSrgb
import com.metrolist.shared.ui.metroloop.home.walkTowards
import com.metrolist.shared.ui.theme.contrastRatio

/** Resolved paint for the bottom bar surface and the text/icons drawn over it. */
data class HomeBarPaint(
    val base: Color,
    val ink: Color,
    val inkSoft: Color,
    /** The filled heart: the look's red, moved towards the ink until it shows on the bar. */
    val heart: Color,
    val liveBlur: Dp,
    val saturation: Float,
)

/**
 * One row per (style, dark) pair holding every `.bar0` colour from the round 15 pictures, including Custom (`.cu`).
 */
private data class BarMaterialSpec(
    val solidBase: Color,
    val solidCoverShare: Float,
    val micaBase: Color,
    val micaVeil: Color,
    val frostedBase: Color,
    val frostedCustomBase: Color? = null,
    val frostedCustomBgShare: Float = 0f,
    val acrylicBase: Color,
    val acrylicCoverShare: Float,
    val acrylicCustomBase: Color? = null,
    val acrylicCustomWallShare: Float = 0f,
    val darkInk: Color,
    val lightInk: Color,
)

private val StyleALightSpec =
    BarMaterialSpec(
        solidBase = Color(0xFFEFEFF1),
        solidCoverShare = 0.15f,
        micaBase = Color(0xFFEFEFF1),
        micaVeil = Color(0xB4F4F4F6),
        frostedBase = Color(0xB8F6F6F8),
        frostedCustomBase = Color(0xB0FFFFFF),
        frostedCustomBgShare = 0.60f,
        acrylicBase = Color(0xB0F6F6F8),
        acrylicCoverShare = 0.20f,
        darkInk = Color(0xFF141416),
        lightInk = Color(0xFFFFFFFF),
    )

private val StyleADarkSpec =
    BarMaterialSpec(
        solidBase = Color(0xFF17171B),
        solidCoverShare = 0.30f,
        micaBase = Color(0xFF17171B),
        micaVeil = Color(0x9515151A),
        frostedBase = Color(0x9E1A1A1E),
        frostedCustomBase = Color(0xB01A1A1E),
        frostedCustomBgShare = 0.55f,
        acrylicBase = Color(0x9915151A),
        acrylicCoverShare = 0.34f,
        darkInk = Color(0xFF141416),
        lightInk = Color(0xFFFFFFFF),
    )

private val StyleBLightSpec =
    BarMaterialSpec(
        solidBase = Color(0xFFECECEB),
        solidCoverShare = 0.14f,
        micaBase = Color(0xFFECECEB),
        micaVeil = Color(0xB8F1F1F0),
        frostedBase = Color(0xB8F4F4F3),
        acrylicBase = Color(0xB0F4F4F3),
        acrylicCoverShare = 0.18f,
        acrylicCustomBase = Color(0xA8F4F4F3),
        acrylicCustomWallShare = 0.45f,
        darkInk = Color(0xFF141517),
        lightInk = Color(0xFFF3F3F1),
    )

private val StyleBDarkSpec =
    BarMaterialSpec(
        solidBase = Color(0xFF17171B),
        solidCoverShare = 0.30f,
        micaBase = Color(0xFF17171B),
        micaVeil = Color(0x9D15151A),
        frostedBase = Color(0xC91A1A1E),
        acrylicBase = Color(0x9915151A),
        acrylicCoverShare = 0.34f,
        acrylicCustomBase = Color(0xA015151A),
        acrylicCustomWallShare = 0.62f,
        darkInk = Color(0xFF141517),
        lightInk = Color(0xFFF3F3F1),
    )

private fun barMaterialSpec(look: HomeLook): BarMaterialSpec =
    when (look.style) {
        HomeStyle.HOME_B -> if (look.isDark) StyleBDarkSpec else StyleBLightSpec
        HomeStyle.METROLIST, HomeStyle.HOME_A -> if (look.isDark) StyleADarkSpec else StyleALightSpec
    }

/**
 * Resolves the bar's surface colour and readable ink colours for [look], [material] and [cover].
 * Without [liveBlur], Frosted and Acrylic fall back to Solid's opaque paint.
 * Where a picture's colour misses text contrast, the ink is moved rather than the bar surface.
 */
fun homeBarPaint(
    look: HomeLook,
    material: HomeBarMaterial,
    cover: Color?,
    liveBlur: Boolean,
): HomeBarPaint {
    val spec = barMaterialSpec(look)
    val effectiveMaterial =
        if (!liveBlur && (material == HomeBarMaterial.FROSTED || material == HomeBarMaterial.ACRYLIC)) {
            HomeBarMaterial.SOLID
        } else {
            material
        }
    val base =
        when (effectiveMaterial) {
            HomeBarMaterial.SOLID -> {
                cover?.let { mixSrgb(it, spec.solidBase, spec.solidCoverShare) } ?: spec.solidBase
            }

            HomeBarMaterial.MICA -> {
                spec.micaBase
            }

            HomeBarMaterial.FROSTED -> {
                if (look.isCustom && spec.frostedCustomBase != null) {
                    mixSrgb(look.background, spec.frostedCustomBase, spec.frostedCustomBgShare)
                } else {
                    spec.frostedBase
                }
            }

            HomeBarMaterial.ACRYLIC -> {
                if (look.isCustom && spec.acrylicCustomBase != null) {
                    mixSrgb(look.background, spec.acrylicCustomBase, spec.acrylicCustomWallShare)
                } else {
                    cover?.let { mixSrgb(it, spec.acrylicBase, spec.acrylicCoverShare) } ?: spec.acrylicBase
                }
            }
        }
    val surface = base.compositeOver(look.background)
    val surfaces = homeBarTextSurfaces(look, effectiveMaterial, surface)
    val preferredInk = if (look.isDark) spec.lightInk else spec.darkInk
    val ink = readableInkOn(surfaces, preferredInk, spec.darkInk, spec.lightInk)
    val worstSurface = surfaces.minBy { contrastRatio(ink, it) }
    val inkSoft =
        walkTowards(mixSrgb(ink, worstSurface, BAR_SOFT_INK_SHARE), ink) { candidate ->
            surfaces.all { contrastRatio(candidate, it) >= BAR_SOFT_INK_CONTRAST }
        }
    return HomeBarPaint(
        base = base,
        ink = ink,
        inkSoft = inkSoft,
        heart =
            walkTowards(look.heart, ink) { candidate ->
                surfaces.all { contrastRatio(candidate, it) >= BADGE_CONTRAST }
            },
        liveBlur = 0.dp,
        saturation = 1f,
    )
}

/**
 * Surfaces the bar's text sits on: its own base, plus for Mica the veil over pure white and pure black, the extremes a
 * blurred cover can reach.
 */
internal fun homeBarTextSurfaces(
    look: HomeLook,
    material: HomeBarMaterial,
    baseSurface: Color,
): List<Color> {
    val surfaces = mutableListOf(baseSurface)
    if (material == HomeBarMaterial.MICA) {
        val veil = homeBarMicaVeil(look)
        surfaces += veil.compositeOver(Color.White)
        surfaces += veil.compositeOver(Color.Black)
    }
    return surfaces
}

private fun readableInkOn(
    surfaces: List<Color>,
    preferred: Color,
    darkInk: Color,
    lightInk: Color,
): Color {
    if (surfaces.all { contrastRatio(preferred, it) >= TEXT_CONTRAST }) return preferred
    val chosen = if (minContrast(darkInk, surfaces) >= minContrast(lightInk, surfaces)) darkInk else lightInk
    return readableOnAll(surfaces, chosen, TEXT_CONTRAST)
}

private fun minContrast(
    color: Color,
    surfaces: List<Color>,
): Double = surfaces.minOf { contrastRatio(color, it) }

private fun readableOnAll(
    surfaces: List<Color>,
    color: Color,
    minimum: Double,
): Color {
    if (surfaces.all { contrastRatio(color, it) >= minimum }) return color
    val target = if (minContrast(Color.Black, surfaces) >= minContrast(Color.White, surfaces)) Color.Black else Color.White
    return walkTowards(color, target) { candidate ->
        surfaces.all { contrastRatio(candidate, it) >= minimum }
    }
}

/** Veil drawn over the blurred cover artwork in Mica mode (`.wash:after`). */
internal fun homeBarMicaVeil(look: HomeLook): Color = barMaterialSpec(look).micaVeil

/** Colour for the active navigation tab inside the bar (Custom Style A uses its lettering accent when readable). */
internal fun homeBarActiveTabColor(
    look: HomeLook,
    paint: HomeBarPaint,
    material: HomeBarMaterial,
): Color {
    if (look.style != HomeStyle.HOME_A || !look.isCustom || look.accent == look.ink) return paint.ink
    val surface = paint.base.compositeOver(look.background)
    val surfaces = homeBarTextSurfaces(look, material, surface)
    return readableOnAll(surfaces, look.accent, TEXT_CONTRAST)
}

private const val BAR_SOFT_INK_SHARE = 0.72f
private const val BAR_SOFT_INK_CONTRAST = 3.0
