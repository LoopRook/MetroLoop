/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 *
 * MetroLoop (Metrolist fork), GPL-3.0. Lyric styles after Obsidian Music v3.5.1
 * by Varun (github.com/Varun7009): the Timeline style's own backdrop and its colours, re-implemented from the original's
 * numbers (the artwork blurred 38 px at 72% and scaled 1.12, a three-stop wash, one halo). Colours come from the Live
 * Background's artwork palette (MeshPaletteCache) through TimelinePaletteResolver; no Obsidian source copied.
 */

@file:Suppress("FunctionName")

package com.metrolist.shared.ui.metroloop.lyrics.timeline

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import coil3.compose.LocalPlatformContext
import com.metrolist.shared.settings.MetroLoopLyricsStyle
import com.metrolist.shared.settings.MetroLoopToggle
import com.metrolist.shared.settings.Settings
import com.metrolist.shared.settings.TimelineColorSource
import com.metrolist.shared.ui.components.BlurredArtworkBackground
import com.metrolist.shared.ui.components.LocalPlayerAppColorScheme
import com.metrolist.shared.ui.metroloop.background.MeshPalette
import com.metrolist.shared.ui.metroloop.background.MeshPaletteCache
import com.metrolist.shared.ui.metroloop.background.extractMeshPalette
import com.metrolist.shared.ui.metroloop.lyrics.timelineWashAlphas
import com.metrolist.shared.ui.metroloop.motionEnabled
import com.metrolist.shared.ui.theme.parseThemeSeedColor
import com.metrolist.shared.ui.theme.rememberReducedMotion
import com.metrolist.shared.ui.utils.supportsNativeBlur

/** The Timeline palette of the artwork's Live Background colours, or the default palette while there are none. */
internal fun timelinePaletteOf(mesh: MeshPalette?): TimelinePalette =
    if (mesh ==
        null
    ) {
        TimelinePaletteResolver.Default
    } else {
        TimelinePaletteResolver.fromMeshColors(listOf(mesh.c1, mesh.c2, mesh.c3, mesh.c4))
    }

/**
 * Two palettes and the progress between them. Every colour is blended on read, so a palette change animates without making
 * a palette object per frame. [progress] is a state, so a draw that reads a colour redraws while it moves.
 */
@Stable
internal class TimelinePaletteBlend(
    initial: TimelinePalette,
) {
    var from: TimelinePalette by mutableStateOf(initial)
        private set
    var to: TimelinePalette by mutableStateOf(initial)
        private set
    val progress = Animatable(1f)

    private val t: Float get() = progress.value

    fun phraseColor(index: Int): Color = lerp(from.phraseColor(index), to.phraseColor(index), t)

    fun wordAccent(index: Int): Color = lerp(from.wordAccent(index), to.wordAccent(index), t)

    val nodeRing: Color get() = lerp(from.nodeRing, to.nodeRing, t)
    val nodeCore: Color get() = lerp(from.nodeCore, to.nodeCore, t)
    val haloGlow: Color get() = lerp(from.haloGlow, to.haloGlow, t)
    val washTop: Color get() = lerp(from.ambientWashTop, to.ambientWashTop, t)
    val washBottom: Color get() = lerp(from.ambientWashBottom, to.ambientWashBottom, t)
    val accentStart: Color get() = lerp(from.accentStart, to.accentStart, t)
    val accentEnd: Color get() = lerp(from.accentEnd, to.accentEnd, t)

    /** Starts a move to [target] from the colours on screen now. */
    suspend fun retarget(
        target: TimelinePalette,
        animate: Boolean,
    ) {
        if (target == to) return
        from =
            TimelinePalette(
                accentStart = accentStart,
                accentEnd = accentEnd,
                accentTertiary = lerp(from.accentTertiary, to.accentTertiary, t),
                nodeRing = nodeRing,
                nodeCore = nodeCore,
                haloGlow = haloGlow,
                ambientWashTop = washTop,
                ambientWashBottom = washBottom,
            )
        to = target
        if (animate) {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(TimelinePaletteResolver.ANIMATION_MS, easing = FastOutSlowInEasing))
        } else {
            progress.snapTo(1f)
        }
    }
}

/**
 * The Timeline colours for [artworkUrl], from the same per-URL palette cache the Live Background fills (extracted here when
 * it is missing). A new artwork fades over 720 ms; with reduced motion or a zero animation scale it snaps. A failed extraction
 * keeps the colours on screen. The other colour sources replace the ribbon, word, ring and halo colours ([timelinePaletteFor]);
 * changing the source, the theme or the picked colour fades the same way.
 */
@Composable
internal fun rememberTimelinePalette(artworkUrl: String?): TimelinePaletteBlend {
    val context = LocalPlatformContext.current
    val scale = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    val motionOn = motionEnabled(scale, rememberReducedMotion())
    // The app's own scheme, as the player keeps it under its artwork-tinted one (T33).
    val scheme = LocalPlayerAppColorScheme.current ?: MaterialTheme.colorScheme
    val theme =
        when (Settings.shared.metroLoopTimelineColors) {
            TimelineColorSource.ALBUM_ART -> null
            TimelineColorSource.APP_THEME -> TimelineInk.App(scheme.primary, scheme.secondary, scheme.tertiary)
            TimelineColorSource.BRIGHT -> TimelineInk.Bright(scheme.primary, scheme.secondary, scheme.tertiary)
            TimelineColorSource.ONE_COLOR -> TimelineInk.One(parseThemeSeedColor(Settings.shared.metroLoopTimelineOneColor))
        }
    val blend = remember { TimelinePaletteBlend(timelinePaletteFor(timelinePaletteOf(MeshPaletteCache[artworkUrl]), theme)) }
    LaunchedEffect(artworkUrl, motionOn, theme) {
        val art =
            if (artworkUrl == null) {
                TimelinePaletteResolver.Default
            } else {
                (MeshPaletteCache[artworkUrl] ?: extractMeshPalette(context, artworkUrl)?.also { MeshPaletteCache[artworkUrl] = it })
                    ?.let(::timelinePaletteOf)
                    // A failed extraction keeps the artwork colours on screen.
                    ?: blend.to
            }
        blend.retarget(timelinePaletteFor(art, theme), animate = motionOn)
    }
    return blend
}

/** Colours that replace the artwork's on the ribbon, the words, the rings and the halo. */
internal sealed interface TimelineInk {
    /** The app scheme's colours as the rest of the app shows them. */
    data class App(
        val primary: Color,
        val secondary: Color,
        val tertiary: Color,
    ) : TimelineInk

    /** The app scheme's colours made vivid and spread apart. */
    data class Bright(
        val primary: Color,
        val secondary: Color,
        val tertiary: Color,
    ) : TimelineInk

    /** One picked colour in three shades. */
    data class One(
        val color: Color,
    ) : TimelineInk
}

/** The palette to show: the artwork's [art], or [art]'s washes with the ribbon, word, ring and halo colours of [ink]. */
internal fun timelinePaletteFor(
    art: TimelinePalette,
    ink: TimelineInk?,
): TimelinePalette =
    when (ink) {
        null -> art
        is TimelineInk.App -> TimelinePaletteResolver.fromAppColors(ink.primary, ink.secondary, ink.tertiary, art)
        is TimelineInk.Bright -> TimelinePaletteResolver.fromThemeColors(ink.primary, ink.secondary, ink.tertiary, art)
        is TimelineInk.One -> TimelinePaletteResolver.fromOneColor(ink.color, art)
    }

/**
 * Which fork lyrics style wants to draw its own backdrop behind the player right now, or null, and whether the player's backdrop
 * layer that shows it (`MetroLoopLyricsBackdropLayer`, T31) is on screen. A style's view requests it while it draws and the lyrics
 * are open and releases it when it leaves; every requester is kept, so one leaving never clears another's request (the most
 * recent one shows). Snapshot state, so the backdrop follows without any other wiring.
 */
internal object LyricsBackdropSignal {
    private val owners = mutableStateListOf<MetroLoopLyricsStyle>()
    private var layerCount by mutableIntStateOf(0)

    /** The style whose backdrop shows: the most recent requester still holding a request. */
    val style: MetroLoopLyricsStyle? get() = owners.lastOrNull()

    /** True while the player's backdrop layer is composed (not on desktop, not in the fullscreen sheet or picture-in-picture). */
    val layerPresent: Boolean get() = layerCount > 0

    fun request(owner: MetroLoopLyricsStyle) {
        owners.add(owner)
    }

    /** Drops one request of [owner] (a release with no matching request does nothing). */
    fun release(owner: MetroLoopLyricsStyle) {
        val at = owners.lastIndexOf(owner)
        if (at >= 0) owners.removeAt(at)
    }

    fun layerEntered() {
        layerCount++
    }

    fun layerLeft() {
        layerCount = (layerCount - 1).coerceAtLeast(0)
    }

    /** Test hook: forget every request and host. */
    internal fun resetForTest() {
        owners.clear()
        layerCount = 0
    }
}

/** The recorded numbers of the original backdrop (the spec test pins them). */
internal object TimelineBackdropSpec {
    /** The artwork with a native blur: 38 px (pixels, not dp), 72% alpha, scaled 1.12. */
    const val BLUR_PX = 38f
    const val BLURRED_ALPHA = 0.72f
    const val BLURRED_SCALE = 1.12f

    /** The artwork unblurred (the blur setting off, or no native blur): 44% alpha, scaled 1.08. */
    const val PLAIN_ALPHA = 0.44f
    const val PLAIN_SCALE = 1.08f

    /** The wash: the top wash colour at 62%, this fixed near-black at 48% down at 42%, the bottom wash colour at 74%. */
    const val WASH_TOP_ALPHA = 0.62f
    const val WASH_MIDDLE = 0xFF07090F
    const val WASH_MIDDLE_STOP = 0.48f
    const val WASH_MIDDLE_ALPHA = 0.42f
    const val WASH_BOTTOM_ALPHA = 0.74f

    /** The halo: the halo colour at 16% to the start accent at 7% to clear, centred at (0.5, 0.48), radius 0.72 x the longer side. */
    const val HALO_ALPHA = 0.16f
    const val HALO_ACCENT_ALPHA = 0.07f
    const val HALO_X = 0.5f
    const val HALO_Y = 0.48f
    const val HALO_RADIUS = 0.72f

    /** A new artwork fades in over 680 ms while the old one fades out over 520 ms. */
    const val ART_FADE_IN_MS = 680
    const val ART_FADE_OUT_MS = 520

    /**
     * Under everything, an opaque base. The body is not decompiled, but its bytecode shows the order: a full-size box with this
     * background, then the artwork, then a sibling full-size box whose drawBehind paints the wash and the halo over it.
     */
    const val BASE = 0xFF06070A
}

/** How the backdrop draws the artwork: blur radius (pixels), alpha and scale. */
internal data class TimelineArtworkLook(
    val blurPx: Float,
    val alpha: Float,
    val scale: Float,
)

/**
 * The original blurs the artwork only when its lyrics-blur setting is on and the platform blurs natively (A:51); Timeline has
 * no blurred lines, so this is all the "Blur unfocused lines" setting changes here. Otherwise the artwork is plain and fainter.
 */
internal fun timelineArtworkLook(
    blurSetting: MetroLoopToggle,
    nativeBlur: Boolean,
): TimelineArtworkLook =
    if (blurSetting != MetroLoopToggle.OFF && nativeBlur) {
        TimelineArtworkLook(TimelineBackdropSpec.BLUR_PX, TimelineBackdropSpec.BLURRED_ALPHA, TimelineBackdropSpec.BLURRED_SCALE)
    } else {
        TimelineArtworkLook(0f, TimelineBackdropSpec.PLAIN_ALPHA, TimelineBackdropSpec.PLAIN_SCALE)
    }

/**
 * The Timeline backdrop, opaque and full size, as the original: the base colour, the artwork (blurred when the blur setting
 * is on and the platform blurs natively, else plain and fainter), then the three-stop wash and one soft halo over it. Static: it only redraws while its palette fades to a new
 * song or a new artwork fades in.
 */
@Composable
internal fun TimelineBackdrop(
    artworkUrl: String?,
    modifier: Modifier = Modifier,
    openProgress: () -> Float = { 1f },
    baseAlpha: () -> Float = { 1f },
) {
    val palette = rememberTimelinePalette(artworkUrl)
    val look = timelineArtworkLook(Settings.shared.metroLoopLyricsBlur, supportsNativeBlur())
    val scale = rememberCoroutineScope().coroutineContext[MotionDurationScale]?.scaleFactor ?: 1f
    val motionOn = motionEnabled(scale, rememberReducedMotion())
    Box(modifier) {
        // The opaque base and the artwork: fully drawn, or fading with the player's open progress ([baseAlpha]).
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = baseAlpha() }.background(Color(TimelineBackdropSpec.BASE))) {
            AnimatedContent(
                targetState = artworkUrl,
                transitionSpec = {
                    if (motionOn) {
                        fadeIn(tween(TimelineBackdropSpec.ART_FADE_IN_MS, easing = FastOutSlowInEasing)) togetherWith
                            fadeOut(tween(TimelineBackdropSpec.ART_FADE_OUT_MS, easing = FastOutSlowInEasing))
                    } else {
                        fadeIn(snap()) togetherWith fadeOut(snap())
                    }
                },
                modifier = Modifier.fillMaxSize(),
                label = "timelineArtwork",
            ) { url ->
                if (url != null) {
                    BlurredArtworkBackground(
                        url = url,
                        modifier =
                            Modifier.fillMaxSize().graphicsLayer {
                                scaleX = look.scale
                                scaleY = look.scale
                                alpha = look.alpha
                            },
                        blurRadiusPx = look.blurPx,
                    )
                } else {
                    Box(Modifier.fillMaxSize())
                }
            }
        }
        Box(
            Modifier.fillMaxSize().drawBehind {
                // As recorded, every stop is multiplied by the open progress once, and at or below 0.4% nothing is drawn.
                val a = timelineWashAlphas(openProgress())
                if (a[0] == 0f) return@drawBehind
                drawRect(
                    Brush.verticalGradient(
                        0f to palette.washTop.copy(alpha = a[0]),
                        TimelineBackdropSpec.WASH_MIDDLE_STOP to Color(TimelineBackdropSpec.WASH_MIDDLE).copy(alpha = a[1]),
                        1f to palette.washBottom.copy(alpha = a[2]),
                    ),
                )
                drawRect(
                    Brush.radialGradient(
                        listOf(
                            palette.haloGlow.copy(alpha = a[3]),
                            palette.accentStart.copy(alpha = a[4]),
                            Color.Transparent,
                        ),
                        center = Offset(size.width * TimelineBackdropSpec.HALO_X, size.height * TimelineBackdropSpec.HALO_Y),
                        radius = TimelineBackdropSpec.HALO_RADIUS * size.maxDimension,
                    ),
                )
            },
        )
    }
}
