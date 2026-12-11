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
import kotlin.math.ceil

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

/** Blur radius and saturation of the live backdrop, from the `.bar0.frost` and `.bar0.acr` rules of the pictures. */
private val FrostedBlur = 26.dp
private val AcrylicBlur = 44.dp
private const val FROSTED_SATURATION = 1.5f
private const val ACRYLIC_SATURATION = 1.7f

/**
 * Colours for the live backdrop. Where the tint is too thin for the ink the bar was designed with on a pure white or
 * pure black page, its alpha is raised by 1/255 steps until that ink reads, keeping its colour and mixture.
 */
private fun tintAndInkOverTheBlurredPage(
    look: HomeLook,
    material: HomeBarMaterial,
    tint: Color,
    preferredInk: Color,
    darkInk: Color,
    lightInk: Color,
): Pair<Color, Color> {
    val candidates = listOf(preferredInk, darkInk, lightInk).distinct()
    var alphaStep = ceil(tint.alpha * 255f).toInt().coerceIn(0, 255)
    while (true) {
        val candidate = tint.copy(alpha = alphaStep / 255f)
        val surfaces = homeBarTextSurfaces(look, material, candidate, liveBlur = true)
        val passing = candidates.firstOrNull { ink -> surfaces.all { contrastRatio(ink, it) >= TEXT_CONTRAST } }
        if (passing != null) return candidate to passing
        if (alphaStep >= 255) return candidate to readableInkOn(surfaces, preferredInk, darkInk, lightInk)
        alphaStep++
    }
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
    val rawBase =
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
    val preferredInk = if (look.isDark) spec.lightInk else spec.darkInk
    val overTheBlurredPage =
        liveBlur && (effectiveMaterial == HomeBarMaterial.FROSTED || effectiveMaterial == HomeBarMaterial.ACRYLIC)
    val base: Color
    val ink: Color
    if (overTheBlurredPage) {
        val (tint, readable) =
            tintAndInkOverTheBlurredPage(look, effectiveMaterial, rawBase, preferredInk, spec.darkInk, spec.lightInk)
        base = tint
        ink = readable
    } else {
        base = rawBase
        ink = readableInkOn(homeBarTextSurfaces(look, effectiveMaterial, base), preferredInk, spec.darkInk, spec.lightInk)
    }
    val surfaces = homeBarTextSurfaces(look, effectiveMaterial, base, liveBlur = overTheBlurredPage)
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
        liveBlur =
            when (effectiveMaterial) {
                HomeBarMaterial.FROSTED -> FrostedBlur
                HomeBarMaterial.ACRYLIC -> AcrylicBlur
                HomeBarMaterial.MICA, HomeBarMaterial.SOLID -> 0.dp
            },
        saturation =
            when (effectiveMaterial) {
                HomeBarMaterial.FROSTED -> FROSTED_SATURATION
                HomeBarMaterial.ACRYLIC -> ACRYLIC_SATURATION
                HomeBarMaterial.MICA, HomeBarMaterial.SOLID -> 1f
            },
    )
}

/**
 * Surfaces the bar's text sits on: its own tint over the page, plus for Mica the veil over pure white and pure black
 * and for the live blur the tint over those same extremes, the lightest and darkest a blurred page can be.
 */
internal fun homeBarTextSurfaces(
    look: HomeLook,
    material: HomeBarMaterial,
    base: Color,
    liveBlur: Boolean = false,
): List<Color> {
    val surfaces = mutableListOf(base.compositeOver(look.background))
    if (material == HomeBarMaterial.MICA) {
        val veil = homeBarMicaVeil(look)
        surfaces += veil.compositeOver(Color.White)
        surfaces += veil.compositeOver(Color.Black)
    }
    if (liveBlur && (material == HomeBarMaterial.FROSTED || material == HomeBarMaterial.ACRYLIC)) {
        surfaces += base.compositeOver(Color.White)
        surfaces += base.compositeOver(Color.Black)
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
    val surfaces = homeBarTextSurfaces(look, material, paint.base, liveBlur = paint.liveBlur > 0.dp)
    return readableOnAll(surfaces, look.accent, TEXT_CONTRAST)
}

private const val BAR_SOFT_INK_SHARE = 0.72f
private const val BAR_SOFT_INK_CONTRAST = 3.0
